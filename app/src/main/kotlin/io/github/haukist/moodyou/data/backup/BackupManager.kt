package io.github.haukist.moodyou.data.backup

import androidx.annotation.VisibleForTesting
import androidx.room.withTransaction
import io.github.haukist.moodyou.BuildConfig
import io.github.haukist.moodyou.data.local.DefaultSeedData
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.EntryActivityCrossRef
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryScaleValueEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.MoodGroupEntity
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import io.github.haukist.moodyou.data.media.MediaPathValidator
import io.github.haukist.moodyou.data.preferences.UserPreferences
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.ExperimentalSerializationApi
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.decodeFromStream
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.logging.Level
import java.util.logging.Logger
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

data class BackupImportSummary(
  val entryCount: Int,
  val moodCount: Int,
  val activityCount: Int,
  val goalCount: Int = 0,
  val scaleCount: Int = 0,
  val milestoneCount: Int = 0,
  val skippedMediaCount: Int = 0,
  val preferencesRestored: Boolean = true,
)

data class BackupStorageConfig(
  val filesDir: File? = null,
  val workDir: File? = null,
  val importLimits: ArchiveLimits = ArchiveLimits.DEFAULT,
  val exportLimits: ArchiveLimits = ArchiveLimits.EXPORT_DEFAULT,
)

data class BackupExportResult(
  val entryCount: Int,
  val skippedMediaCount: Int = 0,
  val exceedsLocalRestoreLimit: Boolean = false,
)

class BackupManager(
  private val database: MoodYouDatabase,
  private val preferencesRepository: UserPreferencesRepository,
  private val config: BackupStorageConfig = BackupStorageConfig(),
) {
  /**
   * Reads every table inside one transaction so a concurrent edit cannot produce a snapshot whose
   * child rows (photos, activities, scale values) reference an entry missing from the payload.
   */
  suspend fun createBackupPayload(): MoodYouBackupV1 = withContext(Dispatchers.IO) {
    val prefs = preferencesRepository.getCurrent()
    database.withTransaction { readBackupPayload(prefs) }
  }

  private suspend fun readBackupPayload(prefs: UserPreferences): MoodYouBackupV1 {
    val moodDao = database.moodDao()
    val activityDao = database.activityDao()
    val entryDao = database.entryDao()
    val reminderDao = database.reminderDao()
    val scaleDao = database.scaleDao()
    val templateDao = database.writingTemplateDao()
    val goalDao = database.goalDao()
    val milestoneDao = database.milestoneDao()

    return MoodYouBackupV1(
      schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
      appVersion = BuildConfig.VERSION_NAME,
      exportedAtUtc = System.currentTimeMillis(),
      moodGroups = moodDao.getMoodGroups().map {
        BackupMoodGroup(id = it.id, defaultKey = it.defaultKey, sortOrder = it.sortOrder)
      },
      moods = moodDao.getAllMoods().map {
        BackupMood(
          id = it.id,
          groupId = it.groupId,
          name = it.name,
          iconKey = it.iconKey,
          sortOrder = it.sortOrder,
          isArchived = it.isArchived,
          isDefault = it.isDefault,
        )
      },
      activityGroups = activityDao.getAllGroups().map {
        BackupActivityGroup(
          id = it.id,
          name = it.name,
          sortOrder = it.sortOrder,
          isCollapsed = it.isCollapsed,
          isArchived = it.isArchived,
        )
      },
      activities = activityDao.getAllActivities().map {
        BackupActivity(
          id = it.id,
          groupId = it.groupId,
          name = it.name,
          iconKey = it.iconKey,
          sortOrder = it.sortOrder,
          isArchived = it.isArchived,
        )
      },
      entries = entryDao.getAllEntriesRaw().map {
        BackupEntry(
          id = it.id,
          moodId = it.moodId,
          timestampUtc = it.timestampUtc,
          logicalDate = it.logicalDate,
          noteTitle = it.noteTitle,
          noteText = it.noteText,
          isFavorite = it.isFavorite,
          createdAt = it.createdAt,
          updatedAt = it.updatedAt,
        )
      },
      entryActivities = entryDao.getAllCrossRefs().map {
        BackupEntryActivityCrossRef(entryId = it.entryId, activityId = it.activityId)
      },
      reminders = reminderDao.getAllReminders().map {
        BackupReminder(
          id = it.id,
          hour = it.hour,
          minute = it.minute,
          daysMask = it.daysMask,
          message = it.message,
          isEnabled = it.isEnabled,
        )
      },
      preferences = BackupPreferences(
        themeMode = prefs.themeMode.name,
        paletteId = prefs.paletteId.name,
        useDynamicColor = prefs.useDynamicColor,
        startOfWeek = prefs.startOfWeek.name,
        askAfterMidnight = prefs.askAfterMidnight,
        amoledDark = prefs.amoledDark,
        customPaletteHexes = prefs.customPaletteHexes,
        excludedMemoryMoodGroups = prefs.excludedMemoryMoodGroups,
        memoriesNotificationEnabled = prefs.memoriesNotificationEnabled,
      ),
      scales = scaleDao.getAllScales().map {
        BackupScale(
          id = it.id,
          name = it.name,
          iconKey = it.iconKey,
          scaleType = it.scaleType,
          labelsJson = it.labelsJson,
          sortOrder = it.sortOrder,
          isArchived = it.isArchived,
        )
      },
      entryScaleValues = entryDao.getAllScaleValues().map {
        BackupEntryScaleValue(entryId = it.entryId, scaleId = it.scaleId, value = it.value)
      },
      entryPhotos = entryDao.getAllPhotos().map {
        BackupEntryPhoto(
          id = it.id,
          entryId = it.entryId,
          relativePath = it.relativePath,
          width = it.width,
          height = it.height,
          sortOrder = it.sortOrder,
          createdAt = it.createdAt,
        )
      },
      entryVoiceMemos = entryDao.getAllVoiceMemos().map {
        BackupEntryVoiceMemo(
          id = it.id,
          entryId = it.entryId,
          relativePath = it.relativePath,
          durationMs = it.durationMs,
          createdAt = it.createdAt,
        )
      },
      writingTemplates = templateDao.getAllTemplates().map {
        BackupWritingTemplate(
          id = it.id,
          title = it.title,
          bodyMarkdown = it.bodyMarkdown,
          iconKey = it.iconKey,
          isBuiltin = it.isBuiltin,
          sortOrder = it.sortOrder,
        )
      },
      goals = goalDao.getAllGoals().map {
        BackupGoal(
          id = it.id,
          activityId = it.activityId,
          title = it.title,
          repeatType = it.repeatType,
          targetCount = it.targetCount,
          reminderHour = it.reminderHour,
          reminderMinute = it.reminderMinute,
          isArchived = it.isArchived,
          isCompleted = it.isCompleted,
          sortOrder = it.sortOrder,
          createdAt = it.createdAt,
        )
      },
      milestones = milestoneDao.getAllMilestones().map {
        BackupMilestone(
          id = it.id,
          category = it.category,
          title = it.title,
          targetDate = it.targetDate,
          iconKey = it.iconKey,
          coverPhotoPath = it.coverPhotoPath,
          repeatYearly = it.repeatYearly,
          notifyOnDay = it.notifyOnDay,
          notifyOneDayBefore = it.notifyOneDayBefore,
          notifyOneWeekBefore = it.notifyOneWeekBefore,
          notifyOneMonthBefore = it.notifyOneMonthBefore,
          sortOrder = it.sortOrder,
          createdAt = it.createdAt,
        )
      },
    )
  }

  internal data class MediaArchiveItem(
    val entryName: String,
    val file: File,
    val sizeBytes: Long,
  )

  private class PreparedBackupSnapshot(
    val entryCount: Int,
    val jsonBytes: ByteArray,
    val mediaFiles: List<MediaArchiveItem>,
  )

  /**
   * Prepares and validates the backup snapshot before opening [openOutput], then streams the archive
   * (encrypted when [passphrase] is non-null). Owns closing the returned [OutputStream].
   */
  suspend fun exportArchive(
    passphrase: CharArray? = null,
    markCreated: Boolean = false,
    openOutput: () -> OutputStream,
  ): BackupExportResult = withContext(Dispatchers.IO) {
    val isCancelled = BoundedArchiveIo.cancellationProbe()
    val result = MediaRestoreTransaction.processLock.withLock {
      val snapshot = prepareBackupSnapshotLocked()
      val skippedMedia = openOutput().use { out ->
        writeSnapshotToStream(out, snapshot, passphrase, isCancelled)
      }
      BackupExportResult(
        entryCount = snapshot.entryCount,
        skippedMediaCount = skippedMedia,
        exceedsLocalRestoreLimit = snapshot.jsonBytes.size.toLong() > config.importLimits.maxJsonBytes,
      )
    }
    if (markCreated) {
      runCatching { preferencesRepository.markBackupCreated() }
        .onFailure { err -> Logger.getLogger("BackupManager").log(Level.WARNING, "Failed to mark backup created", err) }
    }
    result
  }

  /**
   * Writes a Mood You backup archive to [outputStream], optionally encrypted when [passphrase] is non-null.
   * Does NOT close [outputStream]; caller owns closing [outputStream] and zeroing [passphrase].
   */
  suspend fun exportArchiveToStream(
    outputStream: OutputStream,
    passphrase: CharArray? = null,
  ): Int = exportArchive(passphrase = passphrase, markCreated = false) {
    NonClosingOutputStream(outputStream)
  }.entryCount

  /** Writes a plaintext ZIP backup to [outputStream] without closing it; caller owns closing [outputStream]. */
  suspend fun exportZipToStream(outputStream: OutputStream): Int =
    exportArchive(passphrase = null, markCreated = true) {
      NonClosingOutputStream(outputStream)
    }.entryCount

  /** Writes an encrypted backup to [outputStream] without closing it; caller owns closing [outputStream] and zeroing [passphrase]. */
  suspend fun exportEncryptedBackup(
    outputStream: OutputStream,
    passphrase: CharArray,
  ): Int = exportArchive(passphrase = passphrase, markCreated = true) {
    NonClosingOutputStream(outputStream)
  }.entryCount

  private suspend fun prepareBackupSnapshotLocked(): PreparedBackupSnapshot {
    val payload = createBackupPayload()
    val jsonBytes = exportJson.encodeToString(payload).toByteArray(Charsets.UTF_8)
    val root = config.filesDir
    val rawPaths = if (root != null) {
      payload.entryPhotos.map { it.relativePath } +
        payload.entryVoiceMemos.map { it.relativePath } +
        payload.milestones.mapNotNull { it.coverPhotoPath }
    } else {
      emptyList()
    }
    val mediaFiles = root?.let { collectSafeMediaFiles(it, rawPaths) } ?: emptyList()
    validateExportBounds(jsonBytes.size.toLong(), mediaFiles, config.exportLimits)
    return PreparedBackupSnapshot(payload.entries.size, jsonBytes, mediaFiles)
  }

  private suspend fun writeSnapshotToStream(
    outputStream: OutputStream,
    snapshot: PreparedBackupSnapshot,
    passphrase: CharArray?,
    isCancelled: () -> Boolean,
  ): Int {
    var skippedMedia = 0
    if (passphrase == null) {
      skippedMedia = writeBackupZipToStream(outputStream, snapshot, isCancelled)
    } else {
      BackupCrypto.encryptStream(passphrase, outputStream) { cipherOut ->
        skippedMedia = writeBackupZipToStream(cipherOut, snapshot, isCancelled)
      }
    }
    return skippedMedia
  }

  private fun writeBackupZipToStream(
    outputStream: OutputStream,
    snapshot: PreparedBackupSnapshot,
    isCancelled: () -> Boolean,
  ): Int =
    ZipOutputStream(
      BufferedOutputStream(NonClosingOutputStream(outputStream), BoundedArchiveIo.IO_STREAM_BUFFER_SIZE),
    ).use { zos ->
      zos.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
      zos.write(snapshot.jsonBytes)
      zos.closeEntry()
      writeMediaFilesToZip(zos, snapshot.mediaFiles, isCancelled)
    }

  fun isEncryptedBackup(bytes: ByteArray): Boolean = BackupCrypto.isEncrypted(bytes)

  fun isEncryptedBackup(file: File): Boolean = BackupCrypto.isEncrypted(file)

  fun isEncryptedBackup(inputStream: InputStream): Boolean {
    val prefix = BoundedArchiveIo.readPrefix(inputStream, BackupCrypto.MAGIC_SIZE)
    return BackupCrypto.isEncryptedHeader(prefix, prefix.size)
  }

  suspend fun importFromStream(
    inputStream: InputStream,
    passphrase: CharArray? = null,
    limits: ArchiveLimits = config.importLimits,
  ): BackupImportSummary = withContext(Dispatchers.IO) {
    val cancelled = BoundedArchiveIo.cancellationProbe()
    val spooled = File.createTempFile(".import_spooled_", ".tmp", resolveWorkDir())
    try {
      BoundedArchiveIo.copyToFileBounded(
        input = inputStream,
        dest = spooled,
        bound = CopyBound(limits.maxArchiveBytes, limits.maxArchiveBytes, "バックアップアーカイブ"),
        isCancelled = cancelled,
      )
      importFromFile(spooled, passphrase, limits)
    } finally {
      spooled.delete()
    }
  }

  @VisibleForTesting
  suspend fun importBackupBytes(
    rawBytes: ByteArray,
    passphrase: CharArray? = null,
    limits: ArchiveLimits = config.importLimits,
  ): BackupImportSummary = importFromStream(ByteArrayInputStream(rawBytes), passphrase, limits)

  /** Restores from [sourceFile] (plaintext ZIP/JSON or encrypted), enforcing [limits]; caller owns zeroing [passphrase]. */
  suspend fun importFromFile(
    sourceFile: File,
    passphrase: CharArray? = null,
    limits: ArchiveLimits = config.importLimits,
  ): BackupImportSummary = withContext(Dispatchers.IO) {
    if (sourceFile.length() > limits.maxArchiveBytes) {
      throw BoundedArchiveIo.limitExceeded("バックアップアーカイブ", limits.maxArchiveBytes)
    }
    val cancelled = BoundedArchiveIo.cancellationProbe()
    if (BackupCrypto.isEncrypted(sourceFile)) {
      val secret = passphrase ?: throw InvalidPassphraseException("暗号化バックアップのパスフレーズが必要です。")
      val decryptedTemp = File.createTempFile(".import_plain_", ".tmp", resolveWorkDir())
      try {
        BackupCrypto.decryptToFile(
          encryptedFile = sourceFile,
          destinationFile = decryptedTemp,
          passphrase = secret,
          bounds = BackupCrypto.DecryptBounds(
            maxOutputBytes = limits.maxArchiveBytes,
            isCancelled = cancelled,
          ),
        )
        executeFileRestore(decryptedTemp, limits)
      } finally {
        decryptedTemp.delete()
      }
    } else {
      executeFileRestore(sourceFile, limits)
    }
  }

  private suspend fun executeFileRestore(plainFile: File, limits: ArchiveLimits): BackupImportSummary {
    var restoredPayload: MoodYouBackupV1? = null
    val dbSummary = MediaRestoreTransaction.processLock.withLock {
      MediaRestoreTransaction.execute(
        plainFile = plainFile,
        filesDir = config.filesDir,
        limits = limits,
        commitDatabase = { payload ->
          restoredPayload = payload
          commitDatabaseTables(payload)
        },
      )
    }
    val prefsOk = restoredPayload?.let {
      withContext(NonCancellable) { restorePreferencesSafely(it) }
    } ?: true
    return dbSummary.copy(preferencesRestored = prefsOk)
  }

  private fun resolveWorkDir(): File =
    config.workDir?.let { BoundedArchiveIo.resolveTempDir(it) }
      ?: config.filesDir?.let { BoundedArchiveIo.resolveTempDir(File(it, BACKUP_WORK_SUBDIR)) }
      ?: BoundedArchiveIo.resolveTempDir(null)

  suspend fun restorePayload(payload: MoodYouBackupV1): BackupImportSummary = withContext(Dispatchers.IO) {
    validatePayload(payload)
    val dbSummary = MediaRestoreTransaction.processLock.withLock {
      commitDatabaseTables(payload)
    }
    val prefsOk = restorePreferencesSafely(payload)
    dbSummary.copy(preferencesRestored = prefsOk)
  }

  private suspend fun commitDatabaseTables(payload: MoodYouBackupV1): BackupImportSummary {
    val skippedMediaCount = database.withTransaction {
      clearAllDatabaseTables()
      insertMoodsAndActivities(payload)
      insertWritingTemplatesAndScales(payload)
      val skipped = insertEntriesAndAttachments(payload) + insertGoalsMilestonesReminders(payload)
      // Persist seed marker inside the restore transaction so empty scales/reminders do not resurrect on restart.
      DefaultSeedData.markSeeded(database)
      skipped
    }
    return BackupImportSummary(
      entryCount = payload.entries.size,
      moodCount = payload.moods.size,
      activityCount = payload.activities.size,
      goalCount = payload.goals.size,
      scaleCount = payload.scales.size,
      milestoneCount = payload.milestones.size,
      skippedMediaCount = skippedMediaCount,
    )
  }

  private suspend fun restorePreferencesSafely(payload: MoodYouBackupV1): Boolean =
    try {
      preferencesRepository.restoreBackupPreferences(
        themeMode = payload.preferences.themeMode,
        paletteId = payload.preferences.paletteId,
        useDynamicColor = payload.preferences.useDynamicColor,
        startOfWeek = payload.preferences.startOfWeek,
        askAfterMidnight = payload.preferences.askAfterMidnight,
        amoledDark = payload.preferences.amoledDark,
        customPaletteHexes = payload.preferences.customPaletteHexes,
        excludedMemoryMoodGroups = payload.preferences.excludedMemoryMoodGroups,
        memoriesNotificationEnabled = payload.preferences.memoriesNotificationEnabled,
      )
      true
    } catch (_: IOException) {
      false
    }

  private suspend fun clearAllDatabaseTables() {
    val entryDao = database.entryDao()
    val activityDao = database.activityDao()
    val moodDao = database.moodDao()
    entryDao.clearVoiceMemos()
    entryDao.clearPhotos()
    entryDao.clearScaleValues()
    entryDao.clearCrossRefs()
    entryDao.clearEntries()
    database.goalDao().clearGoals()
    database.milestoneDao().deleteAll()
    activityDao.clearActivities()
    activityDao.clearGroups()
    moodDao.clearMoods()
    moodDao.clearMoodGroups()
    database.reminderDao().clearReminders()
    database.scaleDao().clearScales()
    database.writingTemplateDao().clearTemplates()
  }

  private suspend fun insertMoodsAndActivities(payload: MoodYouBackupV1) {
    val moodDao = database.moodDao()
    val activityDao = database.activityDao()
    moodDao.insertMoodGroups(
      payload.moodGroups.map {
        MoodGroupEntity(id = it.id, defaultKey = it.defaultKey, sortOrder = it.sortOrder)
      }
    )
    moodDao.insertMoods(
      payload.moods.map {
        MoodEntity(
          id = it.id,
          groupId = it.groupId,
          name = it.name,
          iconKey = it.iconKey,
          sortOrder = it.sortOrder,
          isArchived = it.isArchived,
          isDefault = it.isDefault,
        )
      }
    )
    activityDao.insertGroups(
      payload.activityGroups.map {
        ActivityGroupEntity(
          id = it.id,
          name = it.name,
          sortOrder = it.sortOrder,
          isCollapsed = it.isCollapsed,
          isArchived = it.isArchived,
        )
      }
    )
    activityDao.insertActivities(
      payload.activities.map {
        ActivityEntity(
          id = it.id,
          groupId = it.groupId,
          name = it.name,
          iconKey = it.iconKey,
          sortOrder = it.sortOrder,
          isArchived = it.isArchived,
        )
      }
    )
  }

  private suspend fun insertWritingTemplatesAndScales(payload: MoodYouBackupV1) {
    val templateDao = database.writingTemplateDao()
    val templates = when {
      payload.writingTemplates.isNotEmpty() -> payload.writingTemplates.map {
        WritingTemplateEntity(
          id = it.id,
          title = it.title,
          bodyMarkdown = it.bodyMarkdown,
          iconKey = it.iconKey,
          isBuiltin = it.isBuiltin,
          sortOrder = it.sortOrder,
        )
      }
      // v1 backups predate writing_templates and scales; v2+ backups with empty lists preserve deletions.
      payload.schemaVersion < SCHEMA_VERSION_WITH_TEMPLATES_AND_SCALES -> DefaultSeedData.defaultWritingTemplates()
      else -> emptyList()
    }
    if (templates.isNotEmpty()) {
      templateDao.insertTemplates(templates)
    }
    val scales = when {
      payload.scales.isNotEmpty() -> payload.scales.map {
        ScaleEntity(
          id = it.id,
          name = it.name,
          iconKey = it.iconKey,
          scaleType = it.scaleType,
          labelsJson = it.labelsJson,
          sortOrder = it.sortOrder,
          isArchived = it.isArchived,
        )
      }
      payload.schemaVersion < SCHEMA_VERSION_WITH_TEMPLATES_AND_SCALES -> listOf(DefaultSeedData.starterScale())
      else -> emptyList()
    }
    if (scales.isNotEmpty()) {
      database.scaleDao().insertScales(scales)
    }
  }

  private suspend fun insertEntriesAndAttachments(payload: MoodYouBackupV1): Int {
    val entryDao = database.entryDao()
    entryDao.insertEntries(
      payload.entries.map {
        EntryEntity(
          id = it.id,
          moodId = it.moodId,
          timestampUtc = it.timestampUtc,
          logicalDate = it.logicalDate,
          noteTitle = it.noteTitle,
          noteText = it.noteText,
          isFavorite = it.isFavorite,
          createdAt = it.createdAt,
          updatedAt = it.updatedAt,
        )
      }
    )
    entryDao.insertCrossRefs(
      payload.entryActivities.map {
        EntryActivityCrossRef(entryId = it.entryId, activityId = it.activityId)
      }
    )
    if (payload.entryScaleValues.isNotEmpty()) {
      entryDao.insertScaleValues(
        payload.entryScaleValues.map {
          EntryScaleValueEntity(entryId = it.entryId, scaleId = it.scaleId, value = it.value)
        }
      )
    }
    val (safePhotos, skippedPhotos) = sanitizePhotosForRestore(payload.entryPhotos)
    if (safePhotos.isNotEmpty()) {
      entryDao.insertPhotos(safePhotos)
    }
    val (safeMemos, skippedMemos) = sanitizeVoiceMemosForRestore(payload.entryVoiceMemos)
    if (safeMemos.isNotEmpty()) {
      entryDao.insertVoiceMemos(safeMemos)
    }
    return skippedPhotos + skippedMemos
  }

  private suspend fun insertGoalsMilestonesReminders(payload: MoodYouBackupV1): Int {
    if (payload.goals.isNotEmpty()) {
      database.goalDao().insertGoals(
        payload.goals.map {
          GoalEntity(
            id = it.id,
            activityId = it.activityId,
            title = it.title,
            repeatType = it.repeatType,
            targetCount = it.targetCount,
            reminderHour = it.reminderHour,
            reminderMinute = it.reminderMinute,
            isArchived = it.isArchived,
            isCompleted = it.isCompleted,
            sortOrder = it.sortOrder,
            createdAt = it.createdAt,
          )
        }
      )
    }
    val (safeMilestones, skippedCovers) = sanitizeMilestonesForRestore(payload.milestones)
    if (safeMilestones.isNotEmpty()) {
      database.milestoneDao().insertAll(safeMilestones)
    }
    database.reminderDao().insertReminders(
      payload.reminders.map {
        ReminderEntity(
          id = it.id,
          hour = it.hour,
          minute = it.minute,
          daysMask = it.daysMask,
          message = it.message,
          isEnabled = it.isEnabled,
        )
      }
    )
    return skippedCovers
  }

  internal class ExtractOptions(
    val targetMediaDir: File? = null,
    val allowedPaths: Set<String>? = null,
    val limits: ArchiveLimits = ArchiveLimits.DEFAULT,
    val isCancelled: () -> Boolean = { false },
  )

  companion object {
    internal const val CURRENT_BACKUP_SCHEMA_VERSION = 3
    internal const val BACKUP_WORK_SUBDIR = "backup_work"
    private const val SCHEMA_VERSION_WITH_TEMPLATES_AND_SCALES = 2

    val json = Json {
      prettyPrint = true
      ignoreUnknownKeys = true
      encodeDefaults = true
    }

    private val exportJson = Json {
      prettyPrint = false
      ignoreUnknownKeys = true
      encodeDefaults = true
    }
    private const val BACKUP_JSON_ENTRY = "backup.json"

    private class MediaExtractContext(
      val targetMediaDir: File,
      val allowedPaths: Set<String>?,
      val limits: ArchiveLimits,
      val seenPaths: MutableSet<String> = HashSet(),
    )

    private inline fun <T, R> sanitizeItems(
      items: List<T>,
      transform: (T) -> R?,
    ): Pair<List<R>, Int> {
      val accepted = ArrayList<R>(items.size)
      var skipped = 0
      for (item in items) {
        val mapped = transform(item)
        if (mapped != null) accepted.add(mapped) else skipped++
      }
      return accepted to skipped
    }

    internal fun sanitizePhotosForRestore(
      photos: List<BackupEntryPhoto>,
    ): Pair<List<EntryPhotoEntity>, Int> = sanitizeItems(photos) { photo ->
      val safePath = MediaPathValidator.normalizeRelativeMediaPath(photo.relativePath)
        ?: return@sanitizeItems null
      EntryPhotoEntity(
        id = photo.id,
        entryId = photo.entryId,
        relativePath = safePath,
        width = photo.width,
        height = photo.height,
        sortOrder = photo.sortOrder,
        createdAt = photo.createdAt,
      )
    }

    internal fun sanitizeVoiceMemosForRestore(
      memos: List<BackupEntryVoiceMemo>,
    ): Pair<List<EntryVoiceMemoEntity>, Int> = sanitizeItems(memos) { memo ->
      val safePath = MediaPathValidator.normalizeRelativeMediaPath(memo.relativePath)
        ?: return@sanitizeItems null
      EntryVoiceMemoEntity(
        id = memo.id,
        entryId = memo.entryId,
        relativePath = safePath,
        durationMs = memo.durationMs,
        createdAt = memo.createdAt,
      )
    }

    internal fun sanitizeMilestonesForRestore(
      milestones: List<BackupMilestone>,
    ): Pair<List<MilestoneEntity>, Int> {
      var skippedCovers = 0
      val mapped = milestones.map { m ->
        val sanitizedCover = m.coverPhotoPath?.let { raw ->
          MediaPathValidator.normalizeRelativeMediaPath(raw).also { normalized ->
            if (normalized == null) skippedCovers++
          }
        }
        MilestoneEntity(
          id = m.id,
          category = m.category,
          title = m.title,
          targetDate = m.targetDate,
          iconKey = m.iconKey,
          coverPhotoPath = sanitizedCover,
          repeatYearly = m.repeatYearly,
          notifyOnDay = m.notifyOnDay,
          notifyOneDayBefore = m.notifyOneDayBefore,
          notifyOneWeekBefore = m.notifyOneWeekBefore,
          notifyOneMonthBefore = m.notifyOneMonthBefore,
          sortOrder = m.sortOrder,
          createdAt = m.createdAt,
        )
      }
      return mapped to skippedCovers
    }

    internal fun collectSafeMediaFiles(
      filesDir: File,
      rawPaths: List<String>,
    ): List<MediaArchiveItem> {
      val safePaths = rawPaths.mapNotNull { MediaPathValidator.normalizeRelativeMediaPath(it) }.distinct()
      return safePaths.mapNotNull { safeRel ->
        val file = MediaPathValidator.resolveSafeMediaFile(filesDir, safeRel)
        if (file != null && file.isFile) MediaArchiveItem(safeRel, file, file.length()) else null
      }
    }

    private fun exportLimitExceeded(detail: String, limitBytes: Long, kind: LimitKind): ArchiveLimitExceededException =
      ArchiveLimitExceededException(
        "$detail のサイズがエクスポート上限 (${BoundedArchiveIo.formatLimitBytes(limitBytes)}) を超えています。" +
          "不要な写真や音声メモを削除してから再度お試しください。",
        kind,
      )

    internal fun validateExportBounds(
      jsonSize: Long,
      mediaFiles: List<MediaArchiveItem>,
      limits: ArchiveLimits,
    ) {
      if (jsonSize > limits.maxJsonBytes) {
        throw exportLimitExceeded(BACKUP_JSON_ENTRY, limits.maxJsonBytes, LimitKind.SINGLE_ENTRY)
      }
      val totalEntries = 1 + mediaFiles.size
      if (totalEntries > limits.maxEntries) {
        throw BoundedArchiveIo.entriesLimitExceeded(limits.maxEntries)
      }
      var totalBytes = jsonSize
      for (item in mediaFiles) {
        if (item.sizeBytes > limits.maxSingleMediaBytes) {
          throw exportLimitExceeded(item.entryName, limits.maxSingleMediaBytes, LimitKind.SINGLE_ENTRY)
        }
        totalBytes += item.sizeBytes
        if (totalBytes > limits.maxTotalBytes) {
          throw exportLimitExceeded("アーカイブ合計", limits.maxTotalBytes, LimitKind.TOTAL_ARCHIVE)
        }
      }
      if (estimateMaxArchiveBytes(jsonSize, mediaFiles) > limits.maxArchiveBytes) {
        throw exportLimitExceeded("アーカイブ出力予想", limits.maxArchiveBytes, LimitKind.TOTAL_ARCHIVE)
      }
    }

    private fun deflateUpperBound(uncompressedBytes: Long): Long =
      uncompressedBytes +
        (uncompressedBytes ushr 12) +
        (uncompressedBytes ushr 14) +
        (uncompressedBytes ushr 25) +
        13L

    internal fun estimateMaxArchiveBytes(
      jsonSize: Long,
      mediaFiles: List<MediaArchiveItem>,
    ): Long {
      val entryCount = 1L + mediaFiles.size
      val nameBytes = BACKUP_JSON_ENTRY.toByteArray(Charsets.UTF_8).size.toLong() +
        mediaFiles.sumOf { item -> item.entryName.toByteArray(Charsets.UTF_8).size.toLong() }
      val compressedPayloadBound = deflateUpperBound(jsonSize) +
        mediaFiles.sumOf { item -> deflateUpperBound(item.sizeBytes) }
      val zipFraming = entryCount * 256L + nameBytes * 2L + 256L
      val maxZipSize = compressedPayloadBound + zipFraming
      return maxZipSize + BackupCrypto.maxCiphertextOverhead(maxZipSize)
    }

    internal fun writeMediaFilesToZip(
      zos: ZipOutputStream,
      mediaFiles: List<MediaArchiveItem>,
      isCancelled: () -> Boolean = { false },
    ): Int {
      var skipped = 0
      for (item in mediaFiles) {
        val rawStream = try {
          FileInputStream(item.file)
        } catch (_: FileNotFoundException) {
          skipped++
          continue
        }
        BufferedInputStream(rawStream, BoundedArchiveIo.IO_STREAM_BUFFER_SIZE).use { input ->
          zos.putNextEntry(ZipEntry(item.entryName))
          try {
            BoundedArchiveIo.copyBounded(
              input = input,
              output = zos,
              bound = CopyBound(item.sizeBytes, item.sizeBytes, item.entryName),
              isCancelled = isCancelled,
            )
          } catch (e: ArchiveLimitExceededException) {
            throw ArchiveLimitExceededException(
              "エクスポート中にメディアファイル (${item.entryName}) が変更されました。再度お試しください。",
              LimitKind.CONCURRENT_MODIFICATION,
              e,
            )
          }
          zos.closeEntry()
        }
      }
      if (skipped > 0) {
        Logger.getLogger("BackupManager").log(Level.WARNING, "Skipped $skipped missing media files during export")
      }
      return skipped
    }

    internal fun writeSafeMediaToZip(
      zos: ZipOutputStream,
      filesDir: File,
      rawPaths: List<String>,
    ) {
      writeMediaFilesToZip(zos, collectSafeMediaFiles(filesDir, rawPaths))
    }

    internal fun isZipArchive(rawBytes: ByteArray): Boolean =
      BoundedArchiveIo.isZipHeader(rawBytes)

    internal fun isZipArchive(file: File): Boolean =
      BoundedArchiveIo.isZipArchive(file)

    internal fun decodePayloadFromArchive(
      sourceFile: File,
      options: ExtractOptions,
    ): MoodYouBackupV1 {
      val payload = if (isZipArchive(sourceFile)) {
        decodeZipPayload(sourceFile, options)
      } else {
        decodePlainJsonPayload(sourceFile, options)
      }
      validatePayload(payload)
      return payload
    }

    @OptIn(ExperimentalSerializationApi::class)
    private fun decodePlainJsonPayload(
      sourceFile: File,
      options: ExtractOptions,
    ): MoodYouBackupV1 =
      BufferedInputStream(FileInputStream(sourceFile), BoundedArchiveIo.IO_STREAM_BUFFER_SIZE).use { input ->
        val bounded = BoundedInputStream(
          delegate = input,
          bound = CopyBound(options.limits.maxJsonBytes, options.limits.maxJsonBytes, BACKUP_JSON_ENTRY),
          isCancelled = options.isCancelled,
        )
        val decoded = json.decodeFromStream<MoodYouBackupV1>(bounded)
        val remainingBudget = (options.limits.maxJsonBytes - bounded.bytesRead).coerceAtLeast(0L)
        try {
          BoundedArchiveIo.copyBounded(
            input = input,
            output = NullOutputStream,
            bound = CopyBound(remainingBudget, remainingBudget, BACKUP_JSON_ENTRY),
            isCancelled = options.isCancelled,
          )
        } catch (e: ArchiveLimitExceededException) {
          if (e.kind == LimitKind.SINGLE_ENTRY) {
            throw BoundedArchiveIo.limitExceeded(BACKUP_JSON_ENTRY, options.limits.maxJsonBytes)
          }
          throw e
        }
        decoded
      }

    @OptIn(ExperimentalSerializationApi::class)
    private fun decodeZipPayload(
      sourceFile: File,
      options: ExtractOptions,
    ): MoodYouBackupV1 {
      var payload: MoodYouBackupV1? = null
      var hasExplicitBackupJson = false
      var fallbackError: Exception? = null
      FileInputStream(sourceFile).use { input ->
        BoundedZipReader(options.limits, options.isCancelled).forEachEntry(input) { entry, entryStream ->
          val name = entry.name
          if (name == BACKUP_JSON_ENTRY) {
            require(!hasExplicitBackupJson) { "ZIPアーカイブ内に重複した backup.json が含まれています。" }
            hasExplicitBackupJson = true
            payload = entryStream.decodeStream(options.limits.maxJsonBytes, BACKUP_JSON_ENTRY) { stream ->
              json.decodeFromStream<MoodYouBackupV1>(stream)
            }
          } else if (payload == null && isRootJsonFallback(name)) {
            payload = try {
              entryStream.decodeStream(options.limits.maxJsonBytes, name) { stream ->
                json.decodeFromStream<MoodYouBackupV1>(stream)
              }
            } catch (e: CancellationException) {
              throw e
            } catch (e: ArchiveLimitExceededException) {
              throw e
            } catch (e: Exception) {
              if (fallbackError == null) fallbackError = e
              null
            }
          }
        }
      }
      return payload ?: fallbackError?.let { throw it }
        ?: throw IllegalArgumentException("ZIPアーカイブ内に backup.json が見つかりません。")
    }

    internal fun extractMediaEntries(
      sourceFile: File,
      options: ExtractOptions,
    ) {
      val targetMediaDir = options.targetMediaDir ?: return
      val mediaCtx = MediaExtractContext(targetMediaDir, options.allowedPaths, options.limits)
      FileInputStream(sourceFile).use { input ->
        BoundedZipReader(options.limits, options.isCancelled).forEachEntry(input) { entry, entryStream ->
          writeSafeMediaEntry(entryStream, entry.name, mediaCtx)
        }
      }
    }

    internal fun extractArchiveEntries(
      sourceFile: File,
      targetMediaDir: File? = null,
      allowedPaths: Set<String>? = null,
      limits: ArchiveLimits = ArchiveLimits.DEFAULT,
    ): String = extractArchiveEntries(sourceFile, ExtractOptions(targetMediaDir, allowedPaths, limits))

    internal fun extractArchiveEntries(
      sourceFile: File,
      options: ExtractOptions,
    ): String {
      if (!isZipArchive(sourceFile)) {
        return FileInputStream(sourceFile).use {
          BoundedArchiveIo.readBoundedBytes(it, options.limits.maxJsonBytes, BACKUP_JSON_ENTRY, options.isCancelled)
            .toString(Charsets.UTF_8)
        }
      }
      return FileInputStream(sourceFile).use { input ->
        extractZipInputStream(input, options)
      }
    }

    @VisibleForTesting
    internal fun extractArchiveEntries(
      rawBytes: ByteArray,
      targetMediaDir: File? = null,
      allowedPaths: Set<String>? = null,
      limits: ArchiveLimits = ArchiveLimits.DEFAULT,
    ): String {
      if (!isZipArchive(rawBytes)) {
        return BoundedArchiveIo.readBoundedBytes(
          ByteArrayInputStream(rawBytes),
          limits.maxJsonBytes,
          BACKUP_JSON_ENTRY,
        ).toString(Charsets.UTF_8)
      }
      return extractZipInputStream(
        ByteArrayInputStream(rawBytes),
        ExtractOptions(targetMediaDir, allowedPaths, limits),
      )
    }

    private fun extractZipInputStream(
      input: InputStream,
      options: ExtractOptions,
    ): String {
      var jsonText: String? = null
      var hasExplicitBackupJson = false
      val mediaCtx = options.targetMediaDir?.let { dir ->
        MediaExtractContext(dir, options.allowedPaths, options.limits)
      }

      BoundedZipReader(options.limits, options.isCancelled).forEachEntry(input) { entry, entryStream ->
        val name = entry.name
        if (name == BACKUP_JSON_ENTRY) {
          require(!hasExplicitBackupJson) { "ZIPアーカイブ内に重複した backup.json が含まれています。" }
          hasExplicitBackupJson = true
          jsonText = entryStream.readBytes(options.limits.maxJsonBytes, BACKUP_JSON_ENTRY).toString(Charsets.UTF_8)
        } else if (jsonText == null && isRootJsonFallback(name)) {
          jsonText = entryStream.readBytes(options.limits.maxJsonBytes, name).toString(Charsets.UTF_8)
        } else if (mediaCtx != null) {
          writeSafeMediaEntry(entryStream, name, mediaCtx)
        }
      }
      return jsonText ?: throw IllegalArgumentException("ZIPアーカイブ内に backup.json が見つかりません。")
    }

    private fun isRootJsonFallback(name: String): Boolean =
      !name.contains('/') && !name.contains('\\') && name.endsWith(".json")

    private fun writeSafeMediaEntry(
      entryStream: BoundedZipEntryStream,
      entryName: String,
      ctx: MediaExtractContext,
    ) {
      val normalized = MediaPathValidator.normalizeRelativeMediaPath(entryName) ?: return
      if (ctx.allowedPaths != null && normalized !in ctx.allowedPaths) return
      if (!ctx.seenPaths.add(normalized)) return
      val outFile = MediaPathValidator.resolveSafeMediaFile(ctx.targetMediaDir, normalized) ?: return
      if (outFile.exists() && outFile.isDirectory) return
      val parent = outFile.parentFile
      if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) return
      entryStream.copyToFile(outFile, ctx.limits.maxSingleMediaBytes, normalized)
    }

    internal fun decodeAndValidatePayload(jsonText: String): MoodYouBackupV1 {
      val payload = try {
        json.decodeFromString<MoodYouBackupV1>(jsonText)
      } catch (oom: OutOfMemoryError) {
        throw ArchiveLimitExceededException("バックアップJSONの解析に必要なメモリが不足しました。", LimitKind.OUT_OF_MEMORY, oom)
      }
      validatePayload(payload)
      return payload
    }

    internal fun validatePayload(payload: MoodYouBackupV1) {
      require(payload.schemaVersion in 1..CURRENT_BACKUP_SCHEMA_VERSION) {
        "未対応のバックアップバージョンです: ${payload.schemaVersion}"
      }
      require(payload.moodGroups.isNotEmpty() && payload.moods.isNotEmpty()) {
        "バックアップデータに気分定義が含まれていません。"
      }
    }
  }
}
