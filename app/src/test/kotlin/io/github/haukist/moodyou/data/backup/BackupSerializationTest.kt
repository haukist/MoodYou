package io.github.haukist.moodyou.data.backup

import org.junit.Assert.assertEquals
import org.junit.Test

class BackupSerializationTest {

  @Test
  fun backupPayload_roundTripsThroughJsonCleanly() {
    val payload = MoodYouBackupV1(
      exportedAtUtc = 1_795_000_000_000L,
      moodGroups = listOf(BackupMoodGroup(id = 5, defaultKey = "rad", sortOrder = 5)),
      moods = listOf(
        BackupMood(
          id = 1L,
          groupId = 5,
          name = "最高",
          iconKey = "mood_5",
          sortOrder = 0,
          isArchived = false,
          isDefault = true,
        )
      ),
      activityGroups = listOf(
        BackupActivityGroup(
          id = 1L,
          name = "健康",
          sortOrder = 0,
          isCollapsed = false,
          isArchived = false,
        )
      ),
      activities = listOf(
        BackupActivity(
          id = 10L,
          groupId = 1L,
          name = "運動",
          iconKey = "fitness",
          sortOrder = 0,
          isArchived = false,
        )
      ),
      entries = listOf(
        BackupEntry(
          id = 100L,
          moodId = 1L,
          timestampUtc = 1_795_000_000_000L,
          logicalDate = "2026-11-22",
          noteTitle = "良い1日",
          noteText = "よく眠れた",
          isFavorite = true,
          createdAt = 1_795_000_000_000L,
          updatedAt = 1_795_000_000_000L,
        )
      ),
      entryActivities = listOf(BackupEntryActivityCrossRef(entryId = 100L, activityId = 10L)),
      reminders = listOf(
        BackupReminder(
          id = 1L,
          hour = 21,
          minute = 30,
          daysMask = 0b1111111,
          message = "振り返りましょう",
          isEnabled = true,
        )
      ),
      preferences = BackupPreferences(
        themeMode = "DARK",
        paletteId = "WARM_SUNSET",
        useDynamicColor = false,
        startOfWeek = "MONDAY",
        askAfterMidnight = true,
        amoledDark = true,
        customPaletteHexes = listOf(0xFF00B894L, 0xFF6CC24AL, 0xFF3F9BF2L, 0xFFFF9F43L, 0xFFEE5253L),
        excludedMemoryMoodGroups = setOf(1, 2),
        memoriesNotificationEnabled = true,
        widgetQuickLogInstant = true,
      ),
      scales = listOf(
        BackupScale(1L, "エネルギー", "tired", "TEXT_5", "[\"低\",\"高\"]", 0, false)
      ),
      entryScaleValues = listOf(BackupEntryScaleValue(100L, 1L, 4)),
      writingTemplates = listOf(
        BackupWritingTemplate(1L, "感謝日記", "**感謝**\n- ", "heart", true, 0)
      ),
      goals = listOf(
        BackupGoal(1L, 10L, "毎日運動する", "DAILY", 1, null, null, false, false, 0, 1_795_000_000_000L)
      ),
      milestones = listOf(
        BackupMilestone(
          id = 1L,
          category = "BIRTHDAY",
          title = "誕生日",
          targetDate = "2000-05-01",
          iconKey = "cake",
          repeatYearly = true,
          notifyOnDay = true,
          notifyOneDayBefore = true,
          notifyOneWeekBefore = false,
          notifyOneMonthBefore = true,
          sortOrder = 0,
          createdAt = 1_795_000_000_000L,
        )
      ),
    )

    val encoded = BackupManager.json.encodeToString(payload)
    val decoded = BackupManager.json.decodeFromString<MoodYouBackupV1>(encoded)
    assertEquals(3, decoded.schemaVersion)
    assertEquals(payload, decoded)
  }

  @Test
  fun v1BackupPayloadJson_decodesSafelyWithPhase2And3Defaults() {
    val v1Json = """
      {
        "schemaVersion": 1,
        "appVersion": "0.1.0",
        "exportedAtUtc": 1795000000000,
        "moodGroups": [],
        "moods": [],
        "activityGroups": [],
        "activities": [],
        "entries": [],
        "entryActivities": [],
        "reminders": [],
        "preferences": {
          "themeMode": "SYSTEM",
          "paletteId": "FRESH_MINT",
          "useDynamicColor": false,
          "startOfWeek": "SUNDAY",
          "askAfterMidnight": true
        }
      }
    """.trimIndent()
    val decoded = BackupManager.json.decodeFromString<MoodYouBackupV1>(v1Json)
    assertEquals(1, decoded.schemaVersion)
    assertEquals(0, decoded.goals.size)
    assertEquals(0, decoded.milestones.size)
    assertEquals(false, decoded.preferences.amoledDark)
    assertEquals(emptySet<Int>(), decoded.preferences.excludedMemoryMoodGroups)
    assertEquals(false, decoded.preferences.widgetQuickLogInstant)
  }
}
