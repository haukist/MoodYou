package io.github.haukist.moodyou.data.backup

import kotlinx.serialization.Serializable

@Serializable
data class MoodYouBackupV1(
  val schemaVersion: Int = 3,
  val appVersion: String = "0.3.0",
  val exportedAtUtc: Long,
  val moodGroups: List<BackupMoodGroup>,
  val moods: List<BackupMood>,
  val activityGroups: List<BackupActivityGroup>,
  val activities: List<BackupActivity>,
  val entries: List<BackupEntry>,
  val entryActivities: List<BackupEntryActivityCrossRef>,
  val reminders: List<BackupReminder>,
  val preferences: BackupPreferences,
  val scales: List<BackupScale> = emptyList(),
  val entryScaleValues: List<BackupEntryScaleValue> = emptyList(),
  val entryPhotos: List<BackupEntryPhoto> = emptyList(),
  val entryVoiceMemos: List<BackupEntryVoiceMemo> = emptyList(),
  val writingTemplates: List<BackupWritingTemplate> = emptyList(),
  val goals: List<BackupGoal> = emptyList(),
  val milestones: List<BackupMilestone> = emptyList(),
)

@Serializable
data class BackupMoodGroup(
  val id: Int,
  val defaultKey: String,
  val sortOrder: Int,
)

@Serializable
data class BackupMood(
  val id: Long,
  val groupId: Int,
  val name: String,
  val iconKey: String,
  val sortOrder: Int,
  val isArchived: Boolean,
  val isDefault: Boolean,
)

@Serializable
data class BackupActivityGroup(
  val id: Long,
  val name: String,
  val sortOrder: Int,
  val isCollapsed: Boolean,
  val isArchived: Boolean,
)

@Serializable
data class BackupActivity(
  val id: Long,
  val groupId: Long,
  val name: String,
  val iconKey: String,
  val sortOrder: Int,
  val isArchived: Boolean,
)

@Serializable
data class BackupEntry(
  val id: Long,
  val moodId: Long,
  val timestampUtc: Long,
  val logicalDate: String,
  val noteTitle: String,
  val noteText: String,
  val isFavorite: Boolean,
  val createdAt: Long,
  val updatedAt: Long,
)

@Serializable
data class BackupEntryActivityCrossRef(
  val entryId: Long,
  val activityId: Long,
)

@Serializable
data class BackupReminder(
  val id: Long,
  val hour: Int,
  val minute: Int,
  val daysMask: Int,
  val message: String,
  val isEnabled: Boolean,
)

@Serializable
data class BackupScale(
  val id: Long,
  val name: String,
  val iconKey: String,
  val scaleType: String,
  val labelsJson: String,
  val sortOrder: Int,
  val isArchived: Boolean,
)

@Serializable
data class BackupEntryScaleValue(
  val entryId: Long,
  val scaleId: Long,
  val value: Int,
)

@Serializable
data class BackupEntryPhoto(
  val id: Long,
  val entryId: Long,
  val relativePath: String,
  val width: Int,
  val height: Int,
  val sortOrder: Int,
  val createdAt: Long,
)

@Serializable
data class BackupEntryVoiceMemo(
  val id: Long,
  val entryId: Long,
  val relativePath: String,
  val durationMs: Long,
  val createdAt: Long,
)

@Serializable
data class BackupWritingTemplate(
  val id: Long,
  val title: String,
  val bodyMarkdown: String,
  val iconKey: String,
  val isBuiltin: Boolean,
  val sortOrder: Int,
)

@Serializable
data class BackupGoal(
  val id: Long,
  val activityId: Long,
  val title: String,
  val repeatType: String,
  val targetCount: Int,
  val reminderHour: Int? = null,
  val reminderMinute: Int? = null,
  val isArchived: Boolean,
  val isCompleted: Boolean,
  val sortOrder: Int,
  val createdAt: Long,
)

@Serializable
data class BackupMilestone(
  val id: Long,
  val category: String,
  val title: String,
  val targetDate: String,
  val iconKey: String,
  val coverPhotoPath: String? = null,
  val repeatYearly: Boolean = false,
  val notifyOnDay: Boolean = true,
  val notifyOneDayBefore: Boolean = true,
  val notifyOneWeekBefore: Boolean = false,
  val notifyOneMonthBefore: Boolean = false,
  val sortOrder: Int = 0,
  val createdAt: Long,
)

@Serializable
data class BackupPreferences(
  val themeMode: String,
  val paletteId: String,
  val useDynamicColor: Boolean,
  val startOfWeek: String,
  val askAfterMidnight: Boolean,
  val amoledDark: Boolean = false,
  val customPaletteHexes: List<Long> = emptyList(),
  val excludedMemoryMoodGroups: Set<Int> = emptySet(),
  val memoriesNotificationEnabled: Boolean = false,
  val widgetQuickLogInstant: Boolean = false,
)
