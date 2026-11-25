package io.github.haukist.moodyou.data.backup

import androidx.annotation.VisibleForTesting
import io.github.haukist.moodyou.data.media.MediaPathValidator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.util.UUID
import java.util.logging.Level
import java.util.logging.Logger

/**
 * Coordinates crash-safe, mutually-exclusive media replacement and database commit for backup restores.
 *
 * Commit boundary: Room DB transaction commit followed by writing `COMMITTED|<runId>` to `.restore_journal`.
 * Any failure before `COMMITTED` rolls back swapped media directories; if rollback partially fails,
 * the `.restore_backup_<runId>` directory and `.restore_journal` are preserved for recovery on next startup.
 */
internal object MediaRestoreTransaction {
  private const val RESTORE_STAGING_PREFIX = ".restore_staging_"
  private const val RESTORE_BACKUP_PREFIX = ".restore_backup_"
  private const val RESTORE_JOURNAL_FILE = ".restore_journal"
  private const val RESTORE_JOURNAL_TMP = ".restore_journal.tmp"

  /** Process-wide lock serializing backup exports, restores, and crash recovery. */
  val processLock = Mutex()

  private data class RestoreWorkspace(
    val filesDir: File,
    val runId: String,
    val stagingDir: File,
    val backupDir: File,
  )

  private data class RollbackOutcome(
    val allSucceeded: Boolean,
    val suppressedError: Throwable?,
  )

  private class MediaRestorePlan(
    val plainFile: File,
    val filesDir: File,
    val payload: MoodYouBackupV1,
    val limits: ArchiveLimits,
    val cancelled: () -> Boolean,
  )

  @VisibleForTesting
  suspend fun execute(
    plainBytes: ByteArray,
    filesDir: File?,
    limits: ArchiveLimits = ArchiveLimits.DEFAULT,
    commitDatabase: suspend (MoodYouBackupV1) -> BackupImportSummary,
  ): BackupImportSummary = withContext(Dispatchers.IO) {
    val workDir = filesDir?.let { File(it, BackupManager.BACKUP_WORK_SUBDIR) }
    val tempDir = BoundedArchiveIo.resolveTempDir(workDir)
    val tempPlain = File.createTempFile(".restore_in_", ".tmp", tempDir)
    try {
      tempPlain.writeBytes(plainBytes)
      execute(tempPlain, filesDir, limits, commitDatabase)
    } finally {
      tempPlain.delete()
    }
  }

  suspend fun execute(
    plainFile: File,
    filesDir: File?,
    limits: ArchiveLimits = ArchiveLimits.DEFAULT,
    commitDatabase: suspend (MoodYouBackupV1) -> BackupImportSummary,
  ): BackupImportSummary = withContext(Dispatchers.IO) {
    val cancelled = BoundedArchiveIo.cancellationProbe()
    val isZip = BackupManager.isZipArchive(plainFile)
    val options = BackupManager.ExtractOptions(limits = limits, isCancelled = cancelled)
    val payload = try {
      BackupManager.decodePayloadFromArchive(plainFile, options)
    } catch (oom: OutOfMemoryError) {
      throw ArchiveLimitExceededException(
        "バックアップの復元に十分な空きメモリがありません。",
        LimitKind.OUT_OF_MEMORY,
        oom,
      )
    }
    if (filesDir == null || !isZip) {
      return@withContext commitDatabase(payload)
    }
    restoreWithMedia(
      MediaRestorePlan(plainFile, filesDir, payload, limits, cancelled),
      commitDatabase,
    )
  }

  private suspend fun restoreWithMedia(
    plan: MediaRestorePlan,
    commitDatabase: suspend (MoodYouBackupV1) -> BackupImportSummary,
  ): BackupImportSummary {
    recoverInterruptedRestore(plan.filesDir)
    val workspace = createWorkspace(plan.filesDir)
    var canDeleteBackup = false
    return try {
      val referencedPaths = collectSanitizedReferencedPaths(plan.payload)
      if (referencedPaths.isNotEmpty()) {
        BackupManager.extractMediaEntries(
          plan.plainFile,
          BackupManager.ExtractOptions(
            targetMediaDir = workspace.stagingDir,
            allowedPaths = referencedPaths,
            limits = plan.limits,
            isCancelled = plan.cancelled,
          ),
        )
      }
      val summary = commitWithJournal(workspace, plan.payload, commitDatabase)
      canDeleteBackup = true
      summary
    } finally {
      workspace.stagingDir.deleteRecursively()
      if (canDeleteBackup) {
        workspace.backupDir.deleteRecursively()
        File(plan.filesDir, RESTORE_JOURNAL_FILE).delete()
      }
    }
  }

  /** Deletes leftover temp files in [workDir] last modified strictly before [olderThanMillis]. */
  fun cleanupWorkDir(workDir: File, olderThanMillis: Long = Long.MAX_VALUE) {
    if (!workDir.exists()) return
    runCatching {
      workDir.listFiles()?.forEach { child ->
        if (child.lastModified() < olderThanMillis) {
          child.deleteRecursively()
        }
      }
    }.onFailure { err ->
      Logger.getLogger("MediaRestoreTransaction").log(Level.WARNING, "Failed to clean backup work dir", err)
    }
  }

  fun recoverInterruptedRestore(filesDir: File) {
    File(filesDir, RESTORE_JOURNAL_TMP).delete()
    cleanupStagingDirs(filesDir)
    val journalFile = File(filesDir, RESTORE_JOURNAL_FILE)
    if (!journalFile.exists()) return

    val content = runCatching { journalFile.readText(Charsets.UTF_8).trim() }.getOrNull() ?: return
    val parts = content.split('|')
    val state = parts.getOrNull(0)
    val runId = parts.getOrNull(1)?.takeIf { isValidRunId(it) } ?: return

    when (state) {
      "COMMITTED" -> {
        File(filesDir, "$RESTORE_BACKUP_PREFIX$runId").deleteRecursively()
        File(filesDir, "$RESTORE_STAGING_PREFIX$runId").deleteRecursively()
        journalFile.delete()
      }
      "SWAPPING" -> {
        val liveExistingDirs = parts.getOrNull(2).orEmpty()
          .split(',').filter { it.isNotBlank() }.toSet()
        if (recoverFromSwappingState(filesDir, runId, liveExistingDirs)) {
          File(filesDir, "$RESTORE_BACKUP_PREFIX$runId").deleteRecursively()
          File(filesDir, "$RESTORE_STAGING_PREFIX$runId").deleteRecursively()
          journalFile.delete()
        }
      }
    }
  }

  fun collectSanitizedReferencedPaths(payload: MoodYouBackupV1): Set<String> =
    buildSet {
      payload.entryPhotos.mapNotNullTo(this) { item ->
        MediaPathValidator.normalizeRelativeMediaPath(item.relativePath)
      }
      payload.entryVoiceMemos.mapNotNullTo(this) { item ->
        MediaPathValidator.normalizeRelativeMediaPath(item.relativePath)
      }
      payload.milestones.mapNotNullTo(this) { item ->
        item.coverPhotoPath?.let { MediaPathValidator.normalizeRelativeMediaPath(it) }
      }
    }

  private fun createWorkspace(filesDir: File): RestoreWorkspace {
    val runId = UUID.randomUUID().toString()
    val stagingDir = File(filesDir, "$RESTORE_STAGING_PREFIX$runId")
    val backupDir = File(filesDir, "$RESTORE_BACKUP_PREFIX$runId")
    check(stagingDir.mkdirs() || stagingDir.isDirectory) {
      "復元の作業ディレクトリを作成できませんでした。"
    }
    return RestoreWorkspace(filesDir, runId, stagingDir, backupDir)
  }

  private suspend fun commitWithJournal(
    workspace: RestoreWorkspace,
    payload: MoodYouBackupV1,
    commitDatabase: suspend (MoodYouBackupV1) -> BackupImportSummary,
  ): BackupImportSummary = withContext(NonCancellable) {
    val liveExistingDirs = MediaPathValidator.ALLOWED_MEDIA_DIRS.filter {
      File(workspace.filesDir, it).exists()
    }
    writeJournal(workspace.filesDir, "SWAPPING|${workspace.runId}|${liveExistingDirs.joinToString(",")}")
    val movedToBackup = mutableListOf<String>()
    val movedFromStaging = mutableListOf<String>()
    try {
      swapMediaDirectories(workspace, movedToBackup, movedFromStaging)
      val summary = commitDatabase(payload)
      writeJournal(workspace.filesDir, "COMMITTED|${workspace.runId}")
      summary
    } catch (t: Throwable) {
      val rollback = rollbackSwappedMediaDirs(workspace, movedFromStaging, movedToBackup)
      rollback.suppressedError?.let { t.addSuppressed(it) }
      if (rollback.allSucceeded) {
        File(workspace.filesDir, RESTORE_JOURNAL_FILE).delete()
        workspace.backupDir.deleteRecursively()
      }
      throw t
    }
  }

  private fun swapMediaDirectories(
    workspace: RestoreWorkspace,
    movedToBackup: MutableList<String>,
    movedFromStaging: MutableList<String>,
  ) {
    for (dirName in MediaPathValidator.ALLOWED_MEDIA_DIRS) {
      val liveSubDir = File(workspace.filesDir, dirName)
      if (liveSubDir.exists()) {
        moveDirAtomically(liveSubDir, File(workspace.backupDir, dirName))
        movedToBackup.add(dirName)
      }
    }
    for (dirName in MediaPathValidator.ALLOWED_MEDIA_DIRS) {
      val stagedSubDir = File(workspace.stagingDir, dirName)
      if (stagedSubDir.exists()) {
        moveDirAtomically(stagedSubDir, File(workspace.filesDir, dirName))
        movedFromStaging.add(dirName)
      }
    }
  }

  private fun rollbackSwappedMediaDirs(
    workspace: RestoreWorkspace,
    movedFromStaging: List<String>,
    movedToBackup: List<String>,
  ): RollbackOutcome {
    var allSucceeded = true
    var firstError: Throwable? = null
    for (dirName in movedFromStaging.asReversed()) {
      val liveSubDir = File(workspace.filesDir, dirName)
      if (liveSubDir.exists() && !liveSubDir.deleteRecursively()) {
        allSucceeded = false
      }
    }
    for (dirName in movedToBackup.asReversed()) {
      val backupSubDir = File(workspace.backupDir, dirName)
      if (!backupSubDir.exists()) continue
      val liveSubDir = File(workspace.filesDir, dirName)
      runCatching {
        if (liveSubDir.exists() && !liveSubDir.deleteRecursively()) {
          throw IOException("ロールバック先に既存ディレクトリが残っています: $dirName")
        }
        moveDirAtomically(backupSubDir, liveSubDir)
      }.onFailure { err ->
        allSucceeded = false
        val existing = firstError
        if (existing == null) firstError = err else existing.addSuppressed(err)
      }
    }
    return RollbackOutcome(allSucceeded, firstError)
  }

  private fun recoverFromSwappingState(
    filesDir: File,
    runId: String,
    liveExistingDirs: Set<String>,
  ): Boolean {
    val backupDir = File(filesDir, "$RESTORE_BACKUP_PREFIX$runId")
    var allOk = true
    for (dirName in MediaPathValidator.ALLOWED_MEDIA_DIRS) {
      val backupSubDir = File(backupDir, dirName)
      val liveSubDir = File(filesDir, dirName)
      if (backupSubDir.exists()) {
        val movedBack = runCatching {
          if (liveSubDir.exists() && !liveSubDir.deleteRecursively()) {
            throw IOException("復旧先の既存ディレクトリを削除できません: $dirName")
          }
          moveDirAtomically(backupSubDir, liveSubDir)
        }.isSuccess
        allOk = allOk && movedBack
      } else if (dirName !in liveExistingDirs && liveSubDir.exists()) {
        allOk = allOk && liveSubDir.deleteRecursively()
      }
    }
    return allOk
  }

  private fun moveDirAtomically(src: File, dst: File) {
    if (dst.exists()) {
      throw IOException("移動先が既に存在します: ${dst.name}")
    }
    val parent = dst.parentFile
    if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) {
      throw IOException("作業ディレクトリを作成できませんでした: ${parent.name}")
    }
    Files.move(src.toPath(), dst.toPath(), StandardCopyOption.ATOMIC_MOVE)
  }

  private fun writeJournal(filesDir: File, content: String) {
    val tmp = File(filesDir, RESTORE_JOURNAL_TMP)
    val target = File(filesDir, RESTORE_JOURNAL_FILE)
    tmp.writeText(content, Charsets.UTF_8)
    Files.move(
      tmp.toPath(),
      target.toPath(),
      StandardCopyOption.REPLACE_EXISTING,
      StandardCopyOption.ATOMIC_MOVE,
    )
  }

  private fun cleanupStagingDirs(filesDir: File) {
    runCatching {
      filesDir.listFiles { f -> f.isDirectory && f.name.startsWith(RESTORE_STAGING_PREFIX) }
        ?.forEach { it.deleteRecursively() }
    }
  }

  private fun isValidRunId(runId: String): Boolean =
    runId.isNotBlank() && !runId.contains('/') && !runId.contains('\\') && !runId.contains("..")
}
