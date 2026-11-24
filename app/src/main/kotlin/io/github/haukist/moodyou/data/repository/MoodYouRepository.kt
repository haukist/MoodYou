package io.github.haukist.moodyou.data.repository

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
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.MoodGroupEntity
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.ScalePreset
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import io.github.haukist.moodyou.domain.LogicalDateHelper
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.LocalDate
import java.time.YearMonth

class MoodYouRepository(private val database: MoodYouDatabase) {
  private val moodDao = database.moodDao()
  private val activityDao = database.activityDao()
  private val entryDao = database.entryDao()
  private val reminderDao = database.reminderDao()
  private val scaleDao = database.scaleDao()
  private val templateDao = database.writingTemplateDao()
  private val goalDao = database.goalDao()
  private val milestoneDao = database.milestoneDao()

  suspend fun ensureInitialized() {
    DefaultSeedData.ensureSeeded(database)
  }

  fun observeMoodGroups(): Flow<List<MoodGroupEntity>> = moodDao.observeMoodGroups()
  fun observeActiveMoods(): Flow<List<MoodEntity>> = moodDao.observeActiveMoods()
  fun observeAllMoods(): Flow<List<MoodEntity>> = moodDao.observeAllMoods()

  fun observeActiveActivityGroups(): Flow<List<ActivityGroupEntity>> = activityDao.observeActiveGroups()
  fun observeAllActivityGroups(): Flow<List<ActivityGroupEntity>> = activityDao.observeAllGroups()
  fun observeActiveActivities(): Flow<List<ActivityEntity>> = activityDao.observeActiveActivities()
  fun observeAllActivities(): Flow<List<ActivityEntity>> = activityDao.observeAllActivities()

  fun observeAllEntries(): Flow<List<EntryWithDetails>> = entryDao.observeAllEntriesWithDetails()

  fun observeEntriesForMonth(yearMonth: YearMonth): Flow<List<EntryWithDetails>> =
    entryDao.observeEntriesForMonth(LogicalDateHelper.monthPrefix(yearMonth))

  fun observeEntriesForDate(date: LocalDate): Flow<List<EntryWithDetails>> =
    entryDao.observeEntriesForDate(LogicalDateHelper.toDateString(date))

  fun observeAllLoggedDates(): Flow<Set<LocalDate>> =
    entryDao.observeAllLoggedDates().map { rawList ->
      rawList.mapNotNull { runCatching { LogicalDateHelper.parseDate(it) }.getOrNull() }.toSet()
    }

  fun observeReminders(): Flow<List<ReminderEntity>> = reminderDao.observeReminders()

  fun observeActiveScales(): Flow<List<ScaleEntity>> = scaleDao.observeActiveScales()
  fun observeAllScales(): Flow<List<ScaleEntity>> = scaleDao.observeAllScales()
  fun observeWritingTemplates(): Flow<List<WritingTemplateEntity>> = templateDao.observeTemplates()
  fun observeAllGoals(): Flow<List<GoalEntity>> = goalDao.observeAllGoals()
  fun observeActiveGoals(): Flow<List<GoalEntity>> = goalDao.observeActiveGoals()
  fun observeAllPhotos(): Flow<List<EntryPhotoEntity>> = entryDao.observeAllPhotos()
  fun observeAllMilestones(): Flow<List<MilestoneEntity>> = milestoneDao.observeAllMilestones()
  suspend fun getAllMilestones(): List<MilestoneEntity> = milestoneDao.getAllMilestones()

  suspend fun getEntryWithDetails(entryId: Long): EntryWithDetails? =
    entryDao.getEntryWithDetails(entryId)

  suspend fun saveEntry(
    entryId: Long?,
    moodId: Long,
    timestampUtc: Long,
    logicalDate: LocalDate,
    noteTitle: String,
    noteText: String,
    isFavorite: Boolean,
    activityIds: Set<Long>,
    scaleValues: Map<Long, Int> = emptyMap(),
    photos: List<EntryPhotoEntity> = emptyList(),
    voiceMemos: List<EntryVoiceMemoEntity> = emptyList(),
  ): Long {
    val now = System.currentTimeMillis()
    val dateStr = LogicalDateHelper.toDateString(logicalDate)
    return database.withTransaction {
      val finalId = if (entryId == null || entryId <= 0L) {
        entryDao.insertEntry(
          EntryEntity(
            moodId = moodId,
            timestampUtc = timestampUtc,
            logicalDate = dateStr,
            noteTitle = noteTitle.trim(),
            noteText = noteText.trim(),
            isFavorite = isFavorite,
            createdAt = now,
            updatedAt = now,
          )
        )
      } else {
        val existing = entryDao.getEntryWithDetails(entryId)?.entry
        entryDao.updateEntry(
          EntryEntity(
            id = entryId,
            moodId = moodId,
            timestampUtc = timestampUtc,
            logicalDate = dateStr,
            noteTitle = noteTitle.trim(),
            noteText = noteText.trim(),
            isFavorite = isFavorite,
            createdAt = existing?.createdAt ?: now,
            updatedAt = now,
          )
        )
        entryId
      }

      entryDao.deleteCrossRefsForEntry(finalId)
      if (activityIds.isNotEmpty()) {
        entryDao.insertCrossRefs(
          activityIds.map { actId -> EntryActivityCrossRef(entryId = finalId, activityId = actId) }
        )
      }

      entryDao.deleteScaleValuesForEntry(finalId)
      if (scaleValues.isNotEmpty()) {
        entryDao.insertScaleValues(
          scaleValues.map { (scaleId, value) ->
            EntryScaleValueEntity(entryId = finalId, scaleId = scaleId, value = value)
          }
        )
      }

      entryDao.deletePhotosForEntry(finalId)
      if (photos.isNotEmpty()) {
        entryDao.insertPhotos(
          photos.mapIndexed { idx, photo ->
            photo.copy(id = 0, entryId = finalId, sortOrder = idx)
          }
        )
      }

      entryDao.deleteVoiceMemosForEntry(finalId)
      if (voiceMemos.isNotEmpty()) {
        entryDao.insertVoiceMemos(
          voiceMemos.map { memo ->
            memo.copy(id = 0, entryId = finalId)
          }
        )
      }

      finalId
    }
  }

  suspend fun toggleFavorite(entryId: Long, isFavorite: Boolean) {
    entryDao.setFavorite(entryId, isFavorite, System.currentTimeMillis())
  }

  suspend fun deleteEntry(entryId: Long) {
    entryDao.deleteEntryById(entryId)
  }

  // Mood CRUD
  suspend fun addCustomMood(groupId: Int, name: String): Long {
    val existing = moodDao.getAllMoods().filter { it.groupId == groupId }
    val nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
    return moodDao.insertMood(
      MoodEntity(
        groupId = groupId,
        name = name.trim(),
        iconKey = "mood_$groupId",
        sortOrder = nextSort,
        isArchived = false,
        isDefault = false,
      )
    )
  }

  suspend fun updateMoodName(mood: MoodEntity, newName: String) {
    moodDao.updateMood(mood.copy(name = newName.trim()))
  }

  suspend fun setMoodArchived(id: Long, archived: Boolean) {
    moodDao.setArchived(id, archived)
  }

  // Activity Group & Activity CRUD
  suspend fun addActivityGroup(name: String): Long {
    val nextSort = (activityDao.getAllGroups().maxOfOrNull { it.sortOrder } ?: -1) + 1
    return activityDao.insertGroup(ActivityGroupEntity(name = name.trim(), sortOrder = nextSort))
  }

  suspend fun updateActivityGroupName(group: ActivityGroupEntity, newName: String) {
    activityDao.updateGroup(group.copy(name = newName.trim()))
  }

  suspend fun setActivityGroupArchived(groupId: Long, archived: Boolean) {
    activityDao.setGroupArchived(groupId, archived)
  }

  suspend fun setActivityGroupCollapsed(groupId: Long, collapsed: Boolean) {
    activityDao.setGroupCollapsed(groupId, collapsed)
  }

  suspend fun addActivity(groupId: Long, name: String, iconKey: String): Long {
    val existing = activityDao.getAllActivities().filter { it.groupId == groupId }
    val nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
    return activityDao.insertActivity(
      ActivityEntity(
        groupId = groupId,
        name = name.trim(),
        iconKey = iconKey,
        sortOrder = nextSort,
        isArchived = false,
      )
    )
  }

  suspend fun updateActivity(activity: ActivityEntity, name: String, iconKey: String) {
    activityDao.updateActivity(activity.copy(name = name.trim(), iconKey = iconKey))
  }

  suspend fun setActivityArchived(id: Long, archived: Boolean) {
    activityDao.setActivityArchived(id, archived)
  }

  // Reminder CRUD
  suspend fun saveReminder(reminder: ReminderEntity): Long {
    return if (reminder.id <= 0L) {
      reminderDao.insertReminder(reminder)
    } else {
      reminderDao.updateReminder(reminder)
      reminder.id
    }
  }

  suspend fun setReminderEnabled(id: Long, enabled: Boolean) {
    reminderDao.setEnabled(id, enabled)
  }

  suspend fun deleteReminder(id: Long) {
    reminderDao.deleteReminderById(id)
  }

  suspend fun getEnabledReminders(): List<ReminderEntity> = reminderDao.getEnabledReminders()
  suspend fun getReminderById(id: Long): ReminderEntity? = reminderDao.getReminderById(id)

  // Scale CRUD
  suspend fun addScale(name: String, iconKey: String, scaleType: String, labels: List<String>): Long {
    val nextSort = (scaleDao.getAllScales().maxOfOrNull { it.sortOrder } ?: -1) + 1
    return scaleDao.insertScale(
      ScaleEntity(
        name = name.trim(),
        iconKey = iconKey,
        scaleType = scaleType,
        labelsJson = ScaleEntity.encodeLabels(labels),
        sortOrder = nextSort,
      )
    )
  }

  suspend fun addPresetScale(preset: ScalePreset): Long =
    addScale(preset.name, preset.iconKey, preset.scaleType, preset.labels)

  suspend fun updateScale(scale: ScaleEntity) {
    scaleDao.updateScale(scale)
  }

  suspend fun setScaleArchived(id: Long, archived: Boolean) {
    scaleDao.setArchived(id, archived)
  }

  // Writing Template CRUD
  suspend fun addWritingTemplate(title: String, bodyMarkdown: String, iconKey: String): Long {
    val nextSort = (templateDao.getAllTemplates().maxOfOrNull { it.sortOrder } ?: -1) + 1
    return templateDao.insertTemplate(
      WritingTemplateEntity(
        title = title.trim(),
        bodyMarkdown = bodyMarkdown,
        iconKey = iconKey,
        isBuiltin = false,
        sortOrder = nextSort,
      )
    )
  }

  suspend fun updateWritingTemplate(template: WritingTemplateEntity) {
    templateDao.updateTemplate(template)
  }

  suspend fun deleteWritingTemplate(id: Long) {
    templateDao.deleteTemplateById(id)
  }

  suspend fun restoreBuiltinTemplates() {
    val existing = templateDao.getAllTemplates().map { it.title }.toSet()
    val missing = DefaultSeedData.defaultWritingTemplates().filter { it.title !in existing }
    if (missing.isNotEmpty()) {
      templateDao.insertTemplates(missing)
    }
  }

  // Goal CRUD
  suspend fun addGoal(
    activityId: Long,
    title: String,
    repeatType: String,
    targetCount: Int,
  ): Long {
    val nextSort = (goalDao.getAllGoals().maxOfOrNull { it.sortOrder } ?: -1) + 1
    return goalDao.insertGoal(
      GoalEntity(
        activityId = activityId,
        title = title.trim(),
        repeatType = repeatType,
        targetCount = targetCount.coerceAtLeast(1),
        sortOrder = nextSort,
      )
    )
  }

  suspend fun addGoalWithNewActivity(
    activityName: String,
    iconKey: String,
    goalTitle: String,
    repeatType: String,
    targetCount: Int,
  ): Long = database.withTransaction {
    val groups = activityDao.getAllGroups()
    val targetGroupId = groups.firstOrNull { !it.isArchived }?.id
      ?: activityDao.insertGroup(ActivityGroupEntity(name = "習慣・目標", sortOrder = 0))
    val activityId = addActivity(targetGroupId, activityName, iconKey)
    addGoal(
      activityId = activityId,
      title = goalTitle.ifBlank { activityName },
      repeatType = repeatType,
      targetCount = targetCount,
    )
  }

  suspend fun updateGoal(goal: GoalEntity) {
    goalDao.updateGoal(goal)
  }

  suspend fun setGoalArchived(id: Long, archived: Boolean) {
    goalDao.setArchived(id, archived)
  }

  suspend fun setGoalCompleted(id: Long, completed: Boolean) {
    goalDao.setCompleted(id, completed)
  }

  suspend fun deleteGoal(id: Long) {
    goalDao.deleteGoalById(id)
  }

  // Milestone CRUD
  suspend fun saveMilestone(milestone: MilestoneEntity): Long {
    return if (milestone.id <= 0L) {
      val nextSort = (milestoneDao.getAllMilestones().maxOfOrNull { it.sortOrder } ?: -1) + 1
      milestoneDao.insert(milestone.copy(sortOrder = nextSort))
    } else {
      milestoneDao.update(milestone)
      milestone.id
    }
  }

  suspend fun deleteMilestone(id: Long) {
    milestoneDao.deleteById(id)
  }

  // Quick 1-tap mood log (used by QuickMoodWidget when instant mode is enabled)
  suspend fun createQuickEntryForMood(moodId: Long): Long {
    val now = System.currentTimeMillis()
    val prefsToday = LocalDate.now()
    return saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = now,
      logicalDate = prefsToday,
      noteTitle = "",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
    )
  }
}
