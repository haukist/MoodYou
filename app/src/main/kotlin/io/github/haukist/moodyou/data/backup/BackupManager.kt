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
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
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
)

class BackupManager(
  private val database: MoodYouDatabase,
  private val preferencesRepository: UserPreferencesRepository,
  private val filesDir: File? = null,
) {
  companion object {
    val json = Json {
      prettyPrint = true
      ignoreUnknownKeys = true
      encodeDefaults = true
    }
    private const val BACKUP_JSON_ENTRY = "backup.json"
  }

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
      schemaVersion = 3,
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

  private suspend fun exportZipToStreamInternal(outputStream: OutputStream): Int {
    val payload = createBackupPayload()
    val jsonBytes = json.encodeToString(payload).toByteArray(Charsets.UTF_8)
    val root = filesDir
    ZipOutputStream(outputStream).use { zos ->
      zos.putNextEntry(ZipEntry(BACKUP_JSON_ENTRY))
      zos.write(jsonBytes)
      zos.closeEntry()

      if (root != null) {
        val mediaPaths = (
          payload.entryPhotos.map { it.relativePath } +
            payload.entryVoiceMemos.map { it.relativePath } +
            payload.milestones.mapNotNull { it.coverPhotoPath }
          ).distinct()
        for (relPath in mediaPaths) {
          val safeRel = relPath.trimStart('/', '\\').replace('\\', '/')
          val file = File(root, safeRel)
          if (file.exists() && file.isFile) {
            zos.putNextEntry(ZipEntry(safeRel))
            file.inputStream().use { it.copyTo(zos) }
            zos.closeEntry()
          }
        }
      }
    }
    return payload.entries.size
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
    val jsonText = extractJsonAndMedia(plainBytes)
    val payload = json.decodeFromString<MoodYouBackupV1>(jsonText)
    restorePayload(payload)
  }

  suspend fun restorePayload(payload: MoodYouBackupV1): BackupImportSummary = withContext(Dispatchers.IO) {
    require(payload.schemaVersion in 1..3) {
      "未対応のバックアップバージョンです: ${payload.schemaVersion}"
    }
    require(payload.moodGroups.isNotEmpty() && payload.moods.isNotEmpty()) {
      "バックアップデータに気分定義が含まれていません。"
    }

    database.withTransaction {
      val moodDao = database.moodDao()
      val activityDao = database.activityDao()
      val entryDao = database.entryDao()
      val reminderDao = database.reminderDao()
      val scaleDao = database.scaleDao()
      val templateDao = database.writingTemplateDao()
      val goalDao = database.goalDao()
      val milestoneDao = database.milestoneDao()

      entryDao.clearVoiceMemos()
      entryDao.clearPhotos()
      entryDao.clearScaleValues()
      entryDao.clearCrossRefs()
      entryDao.clearEntries()
      goalDao.clearGoals()
      milestoneDao.deleteAll()
      activityDao.clearActivities()
      activityDao.clearGroups()
      moodDao.clearMoods()
      moodDao.clearMoodGroups()
      reminderDao.clearReminders()
      scaleDao.clearScales()
      templateDao.clearTemplates()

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
      if (payload.scales.isNotEmpty()) {
        scaleDao.insertScales(
          payload.scales.map {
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
        )
      }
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
      if (payload.entryPhotos.isNotEmpty()) {
        entryDao.insertPhotos(
          payload.entryPhotos.map {
            EntryPhotoEntity(
              id = it.id,
              entryId = it.entryId,
              relativePath = it.relativePath,
              width = it.width,
              height = it.height,
              sortOrder = it.sortOrder,
              createdAt = it.createdAt,
            )
          }
        )
      }
      if (payload.entryVoiceMemos.isNotEmpty()) {
        entryDao.insertVoiceMemos(
          payload.entryVoiceMemos.map {
            EntryVoiceMemoEntity(
              id = it.id,
              entryId = it.entryId,
              relativePath = it.relativePath,
              durationMs = it.durationMs,
              createdAt = it.createdAt,
            )
          }
        )
      }
      if (payload.writingTemplates.isNotEmpty()) {
        templateDao.insertTemplates(
          payload.writingTemplates.map {
            WritingTemplateEntity(
              id = it.id,
              title = it.title,
              bodyMarkdown = it.bodyMarkdown,
              iconKey = it.iconKey,
              isBuiltin = it.isBuiltin,
              sortOrder = it.sortOrder,
            )
          }
        )
      } else {
        templateDao.insertTemplates(DefaultSeedData.defaultWritingTemplates())
      }
      if (payload.goals.isNotEmpty()) {
        goalDao.insertGoals(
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
      if (payload.milestones.isNotEmpty()) {
        milestoneDao.insertAll(
          payload.milestones.map {
            MilestoneEntity(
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
          }
        )
      }
      reminderDao.insertReminders(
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
    }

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

    BackupImportSummary(
      entryCount = payload.entries.size,
      moodCount = payload.moods.size,
      activityCount = payload.activities.size,
      goalCount = payload.goals.size,
      scaleCount = payload.scales.size,
      milestoneCount = payload.milestones.size,
    )
  }

  private fun extractJsonAndMedia(rawBytes: ByteArray): String {
    val isZip = rawBytes.size >= 4 &&
      rawBytes[0] == 0x50.toByte() &&
      rawBytes[1] == 0x4B.toByte()
    if (!isZip) {
      return rawBytes.toString(Charsets.UTF_8)
    }
    var jsonText: String? = null
    val root = filesDir
    val canonicalRoot = root?.canonicalPath
    ZipInputStream(ByteArrayInputStream(rawBytes)).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (!entry.isDirectory) {
          if (entry.name == BACKUP_JSON_ENTRY || entry.name.endsWith(".json")) {
            jsonText = zis.readBytes().toString(Charsets.UTF_8)
          } else if (root != null && canonicalRoot != null &&
            (entry.name.startsWith("photos/") ||
              entry.name.startsWith("voice_memos/") ||
              entry.name.startsWith("milestones/"))
          ) {
            val outFile = File(root, entry.name)
            if (outFile.canonicalPath.startsWith(canonicalRoot + File.separator)) {
              outFile.parentFile?.mkdirs()
              outFile.outputStream().use { zis.copyTo(it) }
            }
          }
        }
        entry = zis.nextEntry
      }
    }
    return jsonText ?: throw IllegalArgumentException("ZIPアーカイブ内に backup.json が見つかりません。")
  }
}
