package io.github.haukist.moodyou.data.backup

import android.content.ContentResolver
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.DocumentsContract
import android.util.Log
import androidx.core.net.toUri
import androidx.documentfile.provider.DocumentFile
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.io.OutputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter

/**
 * Outcome of one SAF auto-backup attempt.
 *
 * @property retryable true only for failures that may succeed on a near-term retry (I/O hiccups).
 *   Configuration/permission problems (missing folder, revoked grant, unrecoverable passphrase) are
 *   permanent until the user acts, so background workers must not spin on them.
 */
data class SafBackupResult(
  val success: Boolean,
  val fileName: String? = null,
  val entryCount: Int = 0,
  val encrypted: Boolean = false,
  val message: String,
  val retryable: Boolean = false,
)

private data class CreatedSafBackup(
  val fileName: String,
  val exportResult: BackupExportResult,
)

private data class SafBackupTarget(
  val folder: DocumentFile,
  val fileName: String,
  val mimeType: String,
)

private class SafBackupDeps(
  val context: Context,
  val backupManager: BackupManager,
  val preferencesRepository: UserPreferencesRepository,
)

object SafBackupManager {
  private const val TAG = "SafBackupManager"
  private const val FILE_PREFIX = "moodyou_auto_"
  private const val TMP_PREFIX = ".tmp_moodyou_auto_"
  private const val STALE_TMP_AGE_MS = 60L * 60L * 1000L
  private const val MAX_GENERATIONS = 5
  private val TIMESTAMP_FMT = DateTimeFormatter.ofPattern("yyyyMMdd_HHmmss")

  // Some providers append an extension derived from the MIME type ("application/octet-stream").
  private val AUTO_BACKUP_SUFFIXES = listOf(".zip", ".moodyou.enc", ".moodyou.enc.bin")

  /**
   * Takes a persisted read/write grant for [folder]. Grants other than [current] and [folder] are
   * released first so stale grants left by earlier selections cannot exhaust the OS quota and make
   * the new grant fail. Returns false when the provider refuses a persistable grant.
   */
  fun takeFolderPermission(resolver: ContentResolver, folder: Uri, current: Uri?): Boolean {
    releaseOtherPersistedPermissions(resolver, keep = setOfNotNull(folder, current))
    return try {
      resolver.takePersistableUriPermission(
        folder,
        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
      )
      true
    } catch (e: SecurityException) {
      Log.w(TAG, "Provider refused a persistable grant for the auto-backup folder", e)
      false
    } catch (e: IllegalArgumentException) {
      Log.w(TAG, "Auto-backup folder URI does not support persistable grants", e)
      false
    } catch (e: UnsupportedOperationException) {
      Log.w(TAG, "Auto-backup folder provider does not support persistable grants", e)
      false
    }
  }

  /**
   * Releases every persisted URI grant except [keep]. The auto-backup folder is the only grant this
   * app persists, so grants for previously selected folders would otherwise accumulate towards the
   * OS limit.
   */
  fun releaseOtherPersistedPermissions(resolver: ContentResolver, keep: Set<Uri>) {
    resolver.persistedUriPermissions
      .filter { it.uri !in keep }
      .forEach { permission ->
        val flags = (if (permission.isReadPermission) Intent.FLAG_GRANT_READ_URI_PERMISSION else 0) or
          (if (permission.isWritePermission) Intent.FLAG_GRANT_WRITE_URI_PERMISSION else 0)
        if (flags == 0) return@forEach
        try {
          resolver.releasePersistableUriPermission(permission.uri, flags)
        } catch (e: SecurityException) {
          Log.w(TAG, "Failed to release a persisted URI grant", e)
        }
      }
  }

  suspend fun performBackup(
    context: Context,
    backupManager: BackupManager,
    preferencesRepository: UserPreferencesRepository,
  ): SafBackupResult = withContext(Dispatchers.IO) {
    val prefs = preferencesRepository.getCurrent()
    val rawUri = prefs.autoBackupFolderUri
    if (rawUri.isNullOrBlank()) {
      return@withContext SafBackupResult(false, message = "バックアップ先フォルダが未設定です")
    }

    val treeUri = runCatching { rawUri.toUri() }.getOrNull()
      ?: return@withContext SafBackupResult(false, message = "フォルダURIが不正です")
    val folder = DocumentFile.fromTreeUri(context, treeUri)
    if (folder == null || !folder.exists() || !folder.canWrite()) {
      return@withContext recordFailure(preferencesRepository, "選択されたフォルダへの書き込み権限がありません")
    }

    val deps = SafBackupDeps(context, backupManager, preferencesRepository)
    executeArchiveBackup(deps, folder)
  }

  private suspend fun executeArchiveBackup(
    deps: SafBackupDeps,
    folder: DocumentFile,
  ): SafBackupResult {
    return try {
      val encryptionConfig = deps.preferencesRepository.getAutoBackupEncryptionConfigStrict()
      if (encryptionConfig.enabled && encryptionConfig.encryptedPassphrase.isNullOrBlank()) {
        return recordFailure(deps.preferencesRepository, "自動暗号化パスフレーズが未設定です")
      }
      val passphrase = if (encryptionConfig.enabled) {
        KeystorePassphraseVault.unwrap(encryptionConfig.encryptedPassphrase)?.takeIf { it.isNotEmpty() }
          ?: return recordFailure(deps.preferencesRepository, "自動暗号化パスフレーズが復号できませんでした")
      } else {
        null
      }
      try {
        streamAndRecordBackup(deps, folder, passphrase)
      } finally {
        passphrase?.fill('\u0000')
      }
    } catch (e: CancellationException) {
      throw e
    } catch (e: SecurityException) {
      // Persisted SAF grant revoked or provider refused access: retrying cannot fix this.
      Log.w(TAG, "Auto-backup folder access denied", e)
      recordFailure(deps.preferencesRepository, "自動バックアップ失敗: フォルダへのアクセスが拒否されました")
    } catch (e: Exception) {
      recordFailure(
        deps.preferencesRepository,
        "自動バックアップ失敗: ${e.message ?: "不明なエラー"}",
        retryable = true,
      )
    }
  }

  private suspend fun streamAndRecordBackup(
    deps: SafBackupDeps,
    folder: DocumentFile,
    passphrase: CharArray?,
  ): SafBackupResult {
    val isEncrypted = passphrase != null
    val stamp = LocalDateTime.now().format(TIMESTAMP_FMT)
    val fileName = if (isEncrypted) "${FILE_PREFIX}$stamp.moodyou.enc" else "${FILE_PREFIX}$stamp.zip"
    val mimeType = if (isEncrypted) "application/octet-stream" else "application/zip"
    val target = SafBackupTarget(folder, fileName, mimeType)
    val createdBackup = streamDocumentArchive(deps.context, target) { openOutput ->
      deps.backupManager.exportArchive(passphrase = passphrase, markCreated = false, openOutput = openOutput)
    }

    runCatching { pruneOldGenerations(folder) }
      .onFailure { Log.w(TAG, "Failed to prune old auto-backup generations", it) }

    val baseStatus = "${if (isEncrypted) "暗号化" else "ZIP"}保存済み (${createdBackup.exportResult.entryCount} 件)"
    val status = buildString {
      append(baseStatus)
      if (createdBackup.exportResult.skippedMediaCount > 0) {
        append("・画像等 ${createdBackup.exportResult.skippedMediaCount} 件スキップ")
      }
      if (createdBackup.exportResult.exceedsLocalRestoreLimit) {
        append("・低メモリ端末では復元不可サイズ")
      }
    }
    deps.preferencesRepository.recordAutoBackupResult(System.currentTimeMillis(), status, success = true)
    return SafBackupResult(
      success = true,
      fileName = createdBackup.fileName,
      entryCount = createdBackup.exportResult.entryCount,
      encrypted = isEncrypted,
      message = "SAFフォルダに自動バックアップを保存しました（$status）",
    )
  }

  private suspend fun streamDocumentArchive(
    context: Context,
    target: SafBackupTarget,
    runExport: suspend (openOutput: () -> OutputStream) -> BackupExportResult,
  ): CreatedSafBackup {
    val tempDoc = target.folder.createFile(target.mimeType, "$TMP_PREFIX${target.fileName}")
    if (tempDoc != null && supportsRename(context, tempDoc.uri)) {
      return writeViaTempAndRename(context, tempDoc, target.fileName, runExport)
    }
    runCatching { tempDoc?.delete() }
    return writeDirectly(context, target, runExport)
  }

  internal fun openOutputStreamTruncating(resolver: ContentResolver, uri: Uri): OutputStream? =
    try {
      resolver.openOutputStream(uri, "wt")
    } catch (_: UnsupportedOperationException) {
      openWithBestEffortTruncate(resolver, uri)
    } catch (_: IllegalArgumentException) {
      openWithBestEffortTruncate(resolver, uri)
    } catch (_: FileNotFoundException) {
      openWithBestEffortTruncate(resolver, uri)
    }

  private fun openWithBestEffortTruncate(resolver: ContentResolver, uri: Uri): OutputStream? {
    val stream = resolver.openOutputStream(uri, "w") ?: return null
    if (stream is FileOutputStream) {
      runCatching { stream.channel.truncate(0L) }
    }
    return stream
  }

  private fun openDocumentOutputOrThrow(context: Context, doc: DocumentFile): OutputStream =
    openOutputStreamTruncating(context.contentResolver, doc.uri)
      ?: throw IllegalStateException("ファイル出力ストリームを開けませんでした")

  private suspend fun writeViaTempAndRename(
    context: Context,
    tempDoc: DocumentFile,
    finalName: String,
    runExport: suspend (openOutput: () -> OutputStream) -> BackupExportResult,
  ): CreatedSafBackup {
    try {
      val result = runExport { openDocumentOutputOrThrow(context, tempDoc) }

      val renamedUri = runCatching {
        DocumentsContract.renameDocument(context.contentResolver, tempDoc.uri, finalName)
      }.getOrElse { err ->
        throw IllegalStateException("バックアップファイルの名前確定に失敗しました", err)
      } ?: throw IllegalStateException("バックアップファイルの名前確定に失敗しました")
      val finalized = DocumentFile.fromSingleUri(context, renamedUri)
      return CreatedSafBackup(finalized?.name ?: finalName, result)
    } catch (t: Throwable) {
      runCatching { tempDoc.delete() }
        .onFailure { Log.w(TAG, "Failed to delete incomplete auto-backup file", it) }
      throw t
    }
  }

  private suspend fun writeDirectly(
    context: Context,
    target: SafBackupTarget,
    runExport: suspend (openOutput: () -> OutputStream) -> BackupExportResult,
  ): CreatedSafBackup {
    val created = target.folder.createFile(target.mimeType, target.fileName)
      ?: throw IllegalStateException("バックアップファイルを作成できませんでした")
    try {
      val result = runExport { openDocumentOutputOrThrow(context, created) }
      return CreatedSafBackup(created.name ?: target.fileName, result)
    } catch (t: Throwable) {
      runCatching { created.delete() }
        .onFailure { Log.w(TAG, "Failed to delete incomplete direct auto-backup file", it) }
      throw t
    }
  }

  private fun supportsRename(context: Context, uri: Uri): Boolean = runCatching {
    context.contentResolver.query(
      uri,
      arrayOf(DocumentsContract.Document.COLUMN_FLAGS),
      null,
      null,
      null,
    )?.use { cursor ->
      if (cursor.moveToFirst() && !cursor.isNull(0)) {
        (cursor.getInt(0) and DocumentsContract.Document.FLAG_SUPPORTS_RENAME) != 0
      } else {
        false
      }
    } ?: false
  }.getOrDefault(false)

  private suspend fun recordFailure(
    preferencesRepository: UserPreferencesRepository,
    message: String,
    retryable: Boolean = false,
  ): SafBackupResult {
    preferencesRepository.recordAutoBackupResult(System.currentTimeMillis(), message, success = false)
    return SafBackupResult(false, message = message, retryable = retryable)
  }

  private fun isStaleTempFile(file: DocumentFile, name: String, now: Long): Boolean {
    if (!file.isFile || !name.startsWith(TMP_PREFIX)) return false
    val lastModified = file.lastModified()
    if (lastModified > 0L) {
      return now - lastModified > STALE_TMP_AGE_MS
    }
    val stampPart = name.removePrefix(TMP_PREFIX).removePrefix(FILE_PREFIX).take(15)
    val parsedMillis = runCatching {
      LocalDateTime.parse(stampPart, TIMESTAMP_FMT)
        .atZone(ZoneId.systemDefault())
        .toInstant()
        .toEpochMilli()
    }.getOrNull() ?: return false
    return now - parsedMillis > STALE_TMP_AGE_MS
  }

  private fun pruneOldGenerations(folder: DocumentFile) {
    val now = System.currentTimeMillis()
    val allFiles = folder.listFiles()
    allFiles
      .filter { file ->
        val name = file.name ?: return@filter false
        isStaleTempFile(file, name, now)
      }
      .forEach { stale ->
        runCatching { stale.delete() }
          .onFailure { Log.w(TAG, "Failed to delete stale temp backup ${stale.name}", it) }
      }

    val autoFiles = allFiles
      .filter { file ->
        val name = file.name ?: return@filter false
        file.isFile && file.length() > 0L && name.startsWith(FILE_PREFIX) &&
          AUTO_BACKUP_SUFFIXES.any { name.endsWith(it, ignoreCase = true) }
      }
      .sortedByDescending { it.name ?: "" }

    if (autoFiles.size > MAX_GENERATIONS) {
      autoFiles.drop(MAX_GENERATIONS).forEach { old ->
        runCatching { old.delete() }
          .onFailure { Log.w(TAG, "Failed to prune old backup ${old.name}", it) }
      }
    }
  }
}
