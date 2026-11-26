package io.github.haukist.moodyou.data.repository

import android.util.Log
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale

internal fun interface MediaReferenceLookup {
  /** Returns the subset of [paths] that are still referenced by any persisted DB row. */
  suspend fun findStillReferenced(paths: List<String>): Set<String>
}

class MoodYouRepository internal constructor(
  private val database: MoodYouDatabase,
  deleteMediaFile: (String) -> Unit,
  mediaReferenceLookup: MediaReferenceLookup?,
  private val mediaFileExists: (String) -> Boolean = { true },
) {
  // deleteMediaFile stays last so existing `MoodYouRepository(db) { ... }` call sites keep working.
  constructor(
    database: MoodYouDatabase,
    mediaFileExists: (String) -> Boolean = { true },
    deleteMediaFile: (String) -> Unit,
  ) : this(database, deleteMediaFile, null, mediaFileExists)

  private val moodDao = database.moodDao()
  private val activityDao = database.activityDao()
  private val entryDao = database.entryDao()
  private val reminderDao = database.reminderDao()
  private val scaleDao = database.scaleDao()
  private val templateDao = database.writingTemplateDao()
  private val goalDao = database.goalDao()
  private val milestoneDao = database.milestoneDao()
  private val mediaMutationLock = Mutex()
  private val orphanCleaner = OrphanMediaCleaner(
    findStillReferenced = { paths ->
      mediaReferenceLookup?.findStillReferenced(paths) ?: findStillReferencedMediaPaths(paths)
    },
    deleteFile = deleteMediaFile,
    onDeleteError = { _, err -> Log.w(TAG, "Failed to delete orphaned media file", err) },
  )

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
    entryDao.observeEntriesForDateRange(
      LogicalDateHelper.toDateString(yearMonth.atDay(1)),
      LogicalDateHelper.toDateString(yearMonth.atEndOfMonth()),
    )

  fun observeEntriesForDate(date: LocalDate): Flow<List<EntryWithDetails>> =
    entryDao.observeEntriesForDate(LogicalDateHelper.toDateString(date))

  // Room re-emits on every entries write (e.g. a favorite toggle); only emit when the dates change.
  fun observeAllLoggedDates(): Flow<Set<LocalDate>> =
    entryDao.observeAllLoggedDates()
      .distinctUntilChanged()
      .map { rawList ->
        rawList.mapNotNull { runCatching { LogicalDateHelper.parseDate(it) }.getOrNull() }.toSet()
      }
      .distinctUntilChanged()
      .flowOn(Dispatchers.Default)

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

  /** Logical dates of the entries tagged with [activityId], without loading entry details. */
  suspend fun getLoggedDatesForActivity(activityId: Long): List<LocalDate> =
    entryDao.getLogicalDatesForActivity(activityId).mapNotNull {
      runCatching { LogicalDateHelper.parseDate(it) }.getOrNull()
    }

  /**
   * Entries from any year on [today]'s month and day (plus Feb 29 on Feb 28 of a common year), the
   * only candidates for "on this day" memories.
   */
  suspend fun getEntriesOnThisDay(today: LocalDate): List<EntryWithDetails> {
    val monthDays = buildList {
      add(String.format(Locale.ROOT, "%02d-%02d", today.monthValue, today.dayOfMonth))
      if (today.monthValue == 2 && today.dayOfMonth == 28 && !today.isLeapYear) add("02-29")
    }
    return entryDao.getEntriesOnMonthDays(monthDays)
  }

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
  ): Long = mutateWithMediaCleanup {
    val now = System.currentTimeMillis()
    val dateStr = LogicalDateHelper.toDateString(logicalDate)
    // An entry deleted while its editor was open (another screen, a widget, a restore) is saved as a
    // new entry instead of updating zero rows and failing on the children's foreign keys. Its media
    // files may already have been cleaned up as orphans, so only attachments still on disk are kept.
    val existingDetails = entryId?.takeIf { it > 0L }?.let { entryDao.getEntryWithDetails(it) }
    val recreated = entryId != null && entryId > 0L && existingDetails == null
    val keptPhotos = if (recreated) photos.filter { mediaFileExists(it.relativePath) } else photos
    val keptMemos = if (recreated) voiceMemos.filter { mediaFileExists(it.relativePath) } else voiceMemos
    val entity = EntryEntity(
      id = existingDetails?.entry?.id ?: 0L,
      moodId = moodId,
      timestampUtc = timestampUtc,
      logicalDate = dateStr,
      noteTitle = noteTitle.trim(),
      noteText = noteText.trim(),
      isFavorite = isFavorite,
      createdAt = existingDetails?.entry?.createdAt ?: now,
      updatedAt = now,
    )
    val finalId = if (entity.id == 0L) {
      entryDao.insertEntry(entity)
    } else {
      entryDao.updateEntry(entity)
      entity.id
    }

    // Optimization: retained paths still exist in DB so resolved orphans are identical.
    val candidateOrphans = collectRemovedMediaPaths(existingDetails, keptPhotos, keptMemos)
    replaceEntryChildren(finalId, EntryChildren(activityIds, scaleValues, keptPhotos, keptMemos))
    MediaMutation(finalId, orphanCleaner.resolveOrphanedPaths(candidateOrphans))
  }

  private fun collectRemovedMediaPaths(
    existingDetails: EntryWithDetails?,
    newPhotos: List<EntryPhotoEntity>,
    newVoiceMemos: List<EntryVoiceMemoEntity>,
  ): List<String> {
    if (existingDetails == null) return emptyList()
    val retainedPhotos = newPhotos.mapTo(hashSetOf()) { it.relativePath }
    val retainedMemos = newVoiceMemos.mapTo(hashSetOf()) { it.relativePath }
    return existingDetails.photos.map { it.relativePath }.filter { it !in retainedPhotos } +
      existingDetails.voiceMemos.map { it.relativePath }.filter { it !in retainedMemos }
  }

  private suspend fun replaceEntryChildren(
    entryId: Long,
    children: EntryChildren,
  ) {
    entryDao.deleteCrossRefsForEntry(entryId)
    if (children.activityIds.isNotEmpty()) {
      entryDao.insertCrossRefs(
        children.activityIds.map { actId -> EntryActivityCrossRef(entryId = entryId, activityId = actId) },
      )
    }

    entryDao.deleteScaleValuesForEntry(entryId)
    if (children.scaleValues.isNotEmpty()) {
      entryDao.insertScaleValues(
        children.scaleValues.map { (scaleId, value) ->
          EntryScaleValueEntity(entryId = entryId, scaleId = scaleId, value = value)
        },
      )
    }

    entryDao.deletePhotosForEntry(entryId)
    if (children.photos.isNotEmpty()) {
      entryDao.insertPhotos(
        children.photos.mapIndexed { idx, photo -> photo.copy(id = 0, entryId = entryId, sortOrder = idx) },
      )
    }

    entryDao.deleteVoiceMemosForEntry(entryId)
    if (children.voiceMemos.isNotEmpty()) {
      entryDao.insertVoiceMemos(children.voiceMemos.map { memo -> memo.copy(id = 0, entryId = entryId) })
    }
  }

  suspend fun toggleFavorite(entryId: Long, isFavorite: Boolean) {
    entryDao.setFavorite(entryId, isFavorite, System.currentTimeMillis())
  }

  suspend fun deleteEntry(entryId: Long): Unit = mutateWithMediaCleanup {
    val existing = entryDao.getEntryWithDetails(entryId)
      ?: return@mutateWithMediaCleanup MediaMutation(Unit)
    entryDao.deleteEntryById(entryId)
    val candidates = existing.photos.map { it.relativePath } +
      existing.voiceMemos.map { it.relativePath }
    MediaMutation(Unit, orphanCleaner.resolveOrphanedPaths(candidates))
  }

  // Mood CRUD
  suspend fun addCustomMood(groupId: Int, name: String): Long = database.withTransaction {
    val existing = moodDao.getAllMoods().filter { it.groupId == groupId }
    val nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
    moodDao.insertMood(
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
  suspend fun addActivityGroup(name: String): Long = database.withTransaction {
    val nextSort = (activityDao.getAllGroups().maxOfOrNull { it.sortOrder } ?: -1) + 1
    activityDao.insertGroup(ActivityGroupEntity(name = name.trim(), sortOrder = nextSort))
  }

  // Field-level updates: writing a whole (possibly stale) UI snapshot could undo a reorder or an
  // archive toggle that landed after the snapshot was taken.
  suspend fun updateActivityGroupName(group: ActivityGroupEntity, newName: String) {
    activityDao.updateGroupName(group.id, newName.trim())
  }

  suspend fun setActivityGroupArchived(groupId: Long, archived: Boolean) {
    activityDao.setGroupArchived(groupId, archived)
  }

  suspend fun setActivityGroupCollapsed(groupId: Long, collapsed: Boolean) {
    activityDao.setGroupCollapsed(groupId, collapsed)
  }

  /** Persists [orderedGroupIds] as the new group order (index becomes the sort order). */
  suspend fun reorderActivityGroups(orderedGroupIds: List<Long>) {
    database.withTransaction {
      orderedGroupIds.forEachIndexed { index, id -> activityDao.setGroupSortOrder(id, index) }
    }
  }

  /** Number of entries that would lose activity links if [groupId] were deleted. */
  suspend fun countEntriesUsingActivityGroup(groupId: Long): Int =
    activityDao.countEntriesUsingGroup(groupId)

  /** Deletes the group together with its activities, their entry links, and their goals. */
  suspend fun deleteActivityGroup(groupId: Long) {
    activityDao.deleteGroupById(groupId)
  }

  suspend fun addActivity(groupId: Long, name: String, iconKey: String): Long = database.withTransaction {
    val existing = activityDao.getAllActivities().filter { it.groupId == groupId }
    val nextSort = (existing.maxOfOrNull { it.sortOrder } ?: -1) + 1
    activityDao.insertActivity(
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
    activityDao.updateActivityDetails(activity.id, name.trim(), iconKey)
  }

  suspend fun setActivityArchived(id: Long, archived: Boolean) {
    activityDao.setActivityArchived(id, archived)
  }

  /**
   * Persists the relative order of [orderedActivityIds] within each affected group while preserving
   * the latest DB order of untouched items (e.g. the opposite active/archived partition).
   */
  suspend fun reorderActivities(orderedActivityIds: List<Long>) {
    if (orderedActivityIds.isEmpty()) return
    database.withTransaction {
      val subset = orderedActivityIds.toHashSet()
      val allByGroup = activityDao.getAllActivities().groupBy { it.groupId }
      allByGroup.values.forEach { groupItems ->
        if (groupItems.none { it.id in subset }) return@forEach
        persistMergedSortOrders(
          currentIds = groupItems.map { it.id },
          currentSortOrders = groupItems.associate { it.id to it.sortOrder },
          reorderedSubset = orderedActivityIds,
          writeSortOrder = activityDao::setActivitySortOrder,
        )
      }
    }
  }

  /**
   * Moves [activityIds] into [targetGroupId], appended after the group's current activities in the
   * given order. Activities already in the target group are left untouched. Does nothing when the
   * target group no longer exists (e.g. it was deleted meanwhile), instead of failing on the FK.
   */
  suspend fun moveActivitiesToGroup(activityIds: List<Long>, targetGroupId: Long) {
    if (activityIds.isEmpty()) return
    database.withTransaction {
      if (activityDao.getAllGroups().none { it.id == targetGroupId }) return@withTransaction
      val all = activityDao.getAllActivities()
      var nextSort = (all.filter { it.groupId == targetGroupId }.maxOfOrNull { it.sortOrder } ?: -1) + 1
      val byId = all.associateBy { it.id }
      activityIds.distinct().forEach { id ->
        val activity = byId[id] ?: return@forEach
        if (activity.groupId == targetGroupId) return@forEach
        activityDao.moveActivity(id, targetGroupId, nextSort++)
      }
    }
  }

  /** Number of entries that would lose their link if [id] were deleted. */
  suspend fun countEntriesUsingActivity(id: Long): Int = activityDao.countEntriesUsingActivity(id)

  /** Deletes the activity together with its entry links and goals. */
  suspend fun deleteActivity(id: Long) {
    activityDao.deleteActivityById(id)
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
  suspend fun addScale(
    name: String,
    iconKey: String,
    scaleType: String,
    labels: List<String>,
  ): Long = database.withTransaction {
    val nextSort = (scaleDao.getAllScales().maxOfOrNull { it.sortOrder } ?: -1) + 1
    scaleDao.insertScale(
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

  /**
   * Updates a scale's name, icon, and (for text scales) its step labels. The scale type is kept, so
   * values already recorded stay valid.
   */
  suspend fun updateScaleDetails(scale: ScaleEntity, name: String, iconKey: String, labels: List<String>) {
    // Only the edited columns are written, so sort order and archive state are never rolled back.
    database.withTransaction {
      scaleDao.updateNameAndIcon(scale.id, name.trim(), iconKey)
      if (scale.scaleType == ScaleEntity.TYPE_TEXT_5) {
        scaleDao.updateLabels(scale.id, ScaleEntity.encodeLabels(labels))
      }
    }
  }

  /**
   * Persists the relative order of [orderedScaleIds] while preserving the latest DB order of
   * untouched scales (e.g. the opposite active/archived partition).
   */
  suspend fun reorderScales(orderedScaleIds: List<Long>) {
    if (orderedScaleIds.isEmpty()) return
    database.withTransaction {
      val currentScales = scaleDao.getAllScales()
      persistMergedSortOrders(
        currentIds = currentScales.map { it.id },
        currentSortOrders = currentScales.associate { it.id to it.sortOrder },
        reorderedSubset = orderedScaleIds,
        writeSortOrder = scaleDao::setSortOrder,
      )
    }
  }

  /** Number of entries that would lose a recorded value if [id] were deleted. */
  suspend fun countEntriesUsingScale(id: Long): Int = scaleDao.countEntriesUsingScale(id)

  /** Deletes the scale together with every value recorded for it. */
  suspend fun deleteScale(id: Long) {
    scaleDao.deleteScaleById(id)
  }

  // Writing Template CRUD
  suspend fun addWritingTemplate(title: String, bodyMarkdown: String, iconKey: String): Long =
    database.withTransaction {
      val nextSort = (templateDao.getAllTemplates().maxOfOrNull { it.sortOrder } ?: -1) + 1
      templateDao.insertTemplate(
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

  suspend fun restoreBuiltinTemplates(): Unit = database.withTransaction {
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
  ): Long = database.withTransaction {
    val nextSort = (goalDao.getAllGoals().maxOfOrNull { it.sortOrder } ?: -1) + 1
    goalDao.insertGoal(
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
  suspend fun saveMilestone(milestone: MilestoneEntity): Long = mutateWithMediaCleanup {
    if (milestone.id <= 0L) {
      val nextSort = (milestoneDao.getAllMilestones().maxOfOrNull { it.sortOrder } ?: -1) + 1
      MediaMutation(milestoneDao.insert(milestone.copy(sortOrder = nextSort)))
    } else {
      val oldCover = milestoneDao.getById(milestone.id)?.coverPhotoPath
      milestoneDao.update(milestone)
      val candidates = listOfNotNull(oldCover?.takeIf { it != milestone.coverPhotoPath })
      MediaMutation(milestone.id, orphanCleaner.resolveOrphanedPaths(candidates))
    }
  }

  suspend fun deleteMilestone(id: Long): Unit = mutateWithMediaCleanup {
    val existing = milestoneDao.getById(id)
      ?: return@mutateWithMediaCleanup MediaMutation(Unit)
    milestoneDao.deleteById(id)
    val candidates = listOfNotNull(existing.coverPhotoPath)
    MediaMutation(Unit, orphanCleaner.resolveOrphanedPaths(candidates))
  }

  /**
   * Serializes a DB mutation with its post-commit orphan cleanup via [mediaMutationLock].
   *
   * Never call from inside an active DB transaction (even across dispatcher switches where
   * [RoomDatabase.inTransaction] on the calling thread cannot observe it), because Room
   * reuses the outer transaction while cleanup runs immediately upon return. Waiting for
   * [mediaMutationLock] is cancellable; once acquired, commit and unlink run under
   * [NonCancellable] and cancellation is re-checked after lock release—so callers cancelled
   * mid-save may still observe committed changes before receiving `CancellationException`.
   * Only hard process termination between commit and unlink can leave unreferenced files.
   */
  private suspend fun <T> mutateWithMediaCleanup(
    block: suspend () -> MediaMutation<T>,
  ): T {
    if (database.isOpen) {
      check(!database.inTransaction()) {
        "mutateWithMediaCleanup cannot be nested inside an active transaction"
      }
    }
    val result = mediaMutationLock.withLock {
      withContext(NonCancellable) {
        val mutation = database.withTransaction { block() }
        orphanCleaner.deleteOrphanedFiles(mutation.orphanedPaths)
        mutation.value
      }
    }
    currentCoroutineContext().ensureActive()
    return result
  }

  private data class MediaMutation<T>(
    val value: T,
    val orphanedPaths: Set<String> = emptySet(),
  )

  private data class EntryChildren(
    val activityIds: Set<Long>,
    val scaleValues: Map<Long, Int>,
    val photos: List<EntryPhotoEntity>,
    val voiceMemos: List<EntryVoiceMemoEntity>,
  )

  private suspend fun findStillReferencedMediaPaths(paths: List<String>): Set<String> =
    buildSet {
      addAll(entryDao.findReferencedPhotoPaths(paths))
      addAll(entryDao.findReferencedVoiceMemoPaths(paths))
      addAll(milestoneDao.findReferencedCoverPhotoPaths(paths))
    }

  companion object {
    private const val TAG = "MoodYouRepository"
  }
}

/**
 * Replaces the positions currently occupied by [reorderedSubset] inside [currentOrder] with the
 * new relative order of [reorderedSubset], leaving untouched items at their exact slots.
 * Unknown or duplicate IDs in [reorderedSubset] are ignored.
 */
internal fun mergeSubsetOrder(
  currentOrder: List<Long>,
  reorderedSubset: List<Long>,
): List<Long> {
  if (reorderedSubset.size <= 1) return currentOrder
  val currentSet = currentOrder.toHashSet()
  val validSubset = reorderedSubset.distinct().filter { it in currentSet }
  if (validSubset.size <= 1) return currentOrder
  val subsetSet = validSubset.toHashSet()
  val remaining = ArrayDeque(validSubset)
  return currentOrder.map { id -> if (id in subsetSet) remaining.removeFirst() else id }
}

private suspend fun persistMergedSortOrders(
  currentIds: List<Long>,
  currentSortOrders: Map<Long, Int>,
  reorderedSubset: List<Long>,
  writeSortOrder: suspend (id: Long, sortOrder: Int) -> Unit,
) {
  val merged = mergeSubsetOrder(currentIds, reorderedSubset)
  merged.forEachIndexed { index, id ->
    if (currentSortOrders[id] != index) {
      writeSortOrder(id, index)
    }
  }
}
