package io.github.haukist.moodyou.data.backup

import androidx.room.withTransaction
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
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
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

class BackupManager(
  private val database: MoodYouDatabase,
  private val preferencesRepository: UserPreferencesRepository,
  private val filesDir: File? = null,
) {
  suspend fun createBackupPayload(): MoodYouBackupV1 = withContext(Dispatchers.IO) {
    val moodDao = database.moodDao()
    val activityDao = database.activityDao()
    val entryDao = database.entryDao()
    val reminderDao = database.reminderDao()
    val scaleDao = database.scaleDao()
    val templateDao = database.writingTemplateDao()
    val goalDao = database.goalDao()
    val milestoneDao = database.milestoneDao()
    val prefs = preferencesRepository.getCurrent()

    MoodYouBackupV1(
      schemaVersion = CURRENT_BACKUP_SCHEMA_VERSION,
      appVersion = "0.3.0",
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
        widgetQuickLogInstant = prefs.widgetQuickLogInstant,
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

  suspend fun exportBackupZipBytes(): Pair<ByteArray, Int> = withContext(Dispatchers.IO) {
    val baos = ByteArrayOutputStream()
    val count = exportZipToStreamInternal(baos)
    baos.toByteArray() to count
  }

  suspend fun exportZipToStream(outputStream: OutputStream): Int = withContext(Dispatchers.IO) {
    val count = exportZipToStreamInternal(outputStream)
    preferencesRepository.markBackupCreated()
    count
  }

  suspend fun exportEncryptedBackup(
    outputStream: OutputStream,
    passphrase: CharArray,
  ): Int = withContext(Dispatchers.IO) {
    val (zipBytes, count) = exportBackupZipBytes()
    val encrypted = BackupCrypto.encrypt(zipBytes, passphrase)
    outputStream.use { it.write(encrypted) }
    preferencesRepository.markBackupCreated()
    count
  }

  private suspend fun exportZipToStreamInternal(outputStream: OutputStream): Int =
    MediaRestoreTransaction.processLock.withLock {
      val payload = createBackupPayload()
      val jsonBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
      val root = filesDir
      ZipOutputStream(outputStream).use { zos ->
        zos.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
        zos.write(jsonBytes)
        zos.closeEntry()

        if (root != null) {
          val rawPaths = payload.entryPhotos.map { it.relativePath } +
            payload.entryVoiceMemos.map { it.relativePath } +
            payload.milestones.mapNotNull { it.coverPhotoPath }
          writeSafeMediaToZip(zos, root, rawPaths)
        }
      }
      payload.entries.size
    }

  fun isEncryptedBackup(bytes: ByteArray): Boolean = BackupCrypto.isEncrypted(bytes)

  suspend fun importFromStream(
    inputStream: InputStream,
    passphrase: CharArray? = null,
  ): BackupImportSummary = withContext(Dispatchers.IO) {
    val rawBytes = inputStream.readBytes()
    importBackupBytes(rawBytes, passphrase)
  }

  suspend fun importBackupBytes(
    rawBytes: ByteArray,
    passphrase: CharArray? = null,
  ): BackupImportSummary = withContext(Dispatchers.IO) {
    val plainBytes = if (BackupCrypto.isEncrypted(rawBytes)) {
      val secret = passphrase ?: throw InvalidPassphraseException("暗号化バックアップのパスフレーズが必要です。")
      BackupCrypto.decrypt(rawBytes, secret)
    } else {
      rawBytes
    }
    var restoredPayload: MoodYouBackupV1? = null
    val dbSummary = MediaRestoreTransaction.processLock.withLock {
      MediaRestoreTransaction.execute(
        plainBytes = plainBytes,
        filesDir = filesDir,
        commitDatabase = { payload ->
          restoredPayload = payload
          commitDatabaseTables(payload)
        },
      )
    }
    val prefsOk = restoredPayload?.let { restorePreferencesSafely(it) } ?: true
    dbSummary.copy(preferencesRestored = prefsOk)
  }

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
        widgetQuickLogInstant = payload.preferences.widgetQuickLogInstant,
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

  companion object {
    internal const val CURRENT_BACKUP_SCHEMA_VERSION = 3
    private const val SCHEMA_VERSION_WITH_TEMPLATES_AND_SCALES = 2

    val json = Json {
      prettyPrint = true
      ignoreUnknownKeys = true
      encodeDefaults = true
    }
    private const val BACKUP_JSON_ENTRY = "backup.json"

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

    internal fun writeSafeMediaToZip(
      zos: ZipOutputStream,
      filesDir: File,
      rawPaths: List<String>,
    ) {
      val safePaths = rawPaths.mapNotNull { MediaPathValidator.normalizeRelativeMediaPath(it) }.distinct()
      for (safeRel in safePaths) {
        val file = MediaPathValidator.resolveSafeMediaFile(filesDir, safeRel) ?: continue
        if (file.isFile) {
          zos.putNextEntry(ZipEntry(safeRel))
          file.inputStream().use { it.copyTo(zos) }
          zos.closeEntry()
        }
      }
    }

    internal fun isZipArchive(rawBytes: ByteArray): Boolean =
      rawBytes.size >= 4 &&
        rawBytes[0] == 0x50.toByte() &&
        rawBytes[1] == 0x4B.toByte()

    internal fun extractArchiveEntries(
      rawBytes: ByteArray,
      targetMediaDir: File?,
      allowedPaths: Set<String>? = null,
    ): String {
      if (!isZipArchive(rawBytes)) {
        return rawBytes.toString(Charsets.UTF_8)
      }
      var jsonText: String? = null
      var hasExplicitBackupJson = false
      val seenMediaPaths = HashSet<String>()
      ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          if (entry.isDirectory) {
            entry = zis.nextEntry
            continue
          }
          val name = entry.name
          if (name == BACKUP_JSON_ENTRY) {
            if (hasExplicitBackupJson) {
              throw IllegalArgumentException("ZIPアーカイブ内に重複した backup.json が含まれています。")
            }
            hasExplicitBackupJson = true
            jsonText = zis.readBytes().toString(Charsets.UTF_8)
          } else if (jsonText == null && isRootJsonFallback(name)) {
            jsonText = zis.readBytes().toString(Charsets.UTF_8)
          } else if (targetMediaDir != null) {
            writeSafeMediaEntry(zis, targetMediaDir, name, seenMediaPaths, allowedPaths)
          }
          entry = zis.nextEntry
        }
      }
      return jsonText ?: throw IllegalArgumentException("ZIPアーカイブ内に backup.json が見つかりません。")
    }

    private fun isRootJsonFallback(name: String): Boolean =
      !name.contains('/') && !name.contains('\\') && name.endsWith(".json")

    private fun writeSafeMediaEntry(
      zis: ZipInputStream,
      targetMediaDir: File,
      entryName: String,
      seenMediaPaths: MutableSet<String>,
      allowedPaths: Set<String>?,
    ) {
      val normalized = MediaPathValidator.normalizeRelativeMediaPath(entryName) ?: return
      if (allowedPaths != null && normalized !in allowedPaths) return
      if (!seenMediaPaths.add(normalized)) return
      val outFile = MediaPathValidator.resolveSafeMediaFile(targetMediaDir, normalized) ?: return
      if (outFile.exists() && outFile.isDirectory) return
      val parent = outFile.parentFile
      if (parent != null && !parent.exists() && !parent.mkdirs() && !parent.isDirectory) return
      outFile.outputStream().use { zis.copyTo(it) }
    }

    internal fun decodeAndValidatePayload(jsonText: String): MoodYouBackupV1 {
      val payload = json.decodeFromString<MoodYouBackupV1>(jsonText)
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
