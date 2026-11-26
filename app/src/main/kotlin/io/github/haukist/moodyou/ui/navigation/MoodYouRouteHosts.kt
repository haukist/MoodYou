package io.github.haukist.moodyou.ui.navigation

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.preferences.UserPreferences
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import io.github.haukist.moodyou.ui.MoodYouViewModel
import io.github.haukist.moodyou.ui.screens.achievements.AchievementsScreen
import io.github.haukist.moodyou.ui.screens.calendar.CalendarScreen
import io.github.haukist.moodyou.ui.screens.calendar.YearInPixelsScreen
import io.github.haukist.moodyou.ui.screens.editor.EditorExternalControl
import io.github.haukist.moodyou.ui.screens.editor.EditorSaveState
import io.github.haukist.moodyou.ui.screens.editor.EditorSessionParams
import io.github.haukist.moodyou.ui.screens.editor.EntryEditorScreen
import io.github.haukist.moodyou.ui.screens.editor.buildEditorSessionKey
import io.github.haukist.moodyou.ui.screens.entries.EntriesScreen
import io.github.haukist.moodyou.ui.screens.export.PdfExportScreen
import io.github.haukist.moodyou.ui.screens.goals.GoalsScreen
import io.github.haukist.moodyou.ui.screens.manage.EditActivitiesScreen
import io.github.haukist.moodyou.ui.screens.manage.EditMoodsScreen
import io.github.haukist.moodyou.ui.screens.manage.EditScalesScreen
import io.github.haukist.moodyou.ui.screens.manage.PhotoGalleryScreen
import io.github.haukist.moodyou.ui.screens.manage.RemindersScreen
import io.github.haukist.moodyou.ui.screens.manage.WritingTemplatesScreen
import io.github.haukist.moodyou.ui.screens.memories.MemoriesScreen
import io.github.haukist.moodyou.ui.screens.milestones.MilestonesScreen
import io.github.haukist.moodyou.ui.screens.more.AutoBackupEncryptionUi
import io.github.haukist.moodyou.ui.screens.more.MoreScreen
import io.github.haukist.moodyou.ui.screens.more.PinSettingsBindings
import io.github.haukist.moodyou.ui.screens.reports.ReportsScreen
import io.github.haukist.moodyou.ui.screens.search.SearchScreen
import io.github.haukist.moodyou.ui.screens.stats.StatsScreen
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import java.time.LocalDate

/**
 * Screen-scoped StateFlow collection hosts so emissions only recompose the active screen or tab.
 * Screen composables themselves remain stateless.
 *
 * ViewModel flows use `SharingStarted.WhileSubscribed(5_000)` with the default infinite
 * `replayExpirationMillis` (`Long.MAX_VALUE`), preserving cached values across resubscriptions.
 * Stateless destinations (`WidgetsScreen`, `DaylioImportScreen`) collect no extra flows and stay
 * directly in [MoodYouApp].
 */
@Immutable
internal class HostCallbacks(
  val onNavigate: (MoodYouRoute) -> Unit,
  val onShowMessage: (String) -> Unit,
)

@Composable
private fun rememberScalesById(viewModel: MoodYouViewModel): Map<Long, ScaleEntity> {
  val allScales by viewModel.allScales.collectAsStateWithLifecycle()
  return remember(allScales) { allScales.associateBy { it.id } }
}

@Composable
private fun rememberEditorSessionKey(
  route: MoodYouRoute.Editor,
  stackEntryId: Long,
): String = remember(
  stackEntryId,
  route.entryId,
  route.initialDate,
  route.preselectedActivityIds,
  route.preselectedMoodId,
  route.requestNonce,
) {
  buildEditorSessionKey(
    EditorSessionParams(
      entryId = route.entryId,
      initialDate = route.initialDate,
      preselectedActivityIds = route.preselectedActivityIds,
      preselectedMoodId = route.preselectedMoodId,
      requestNonce = route.requestNonce,
      stackEntryId = stackEntryId,
    )
  )
}

@Composable
private fun rememberEditorSaveState(
  viewModel: MoodYouViewModel,
  sessionKey: String,
): EditorSaveState {
  // Narrow collection to this editor's sessionKey so unrelated saves do not recompose it.
  val flow = remember(viewModel, sessionKey) {
    viewModel.editorSaveStates
      .map { it[sessionKey] ?: EditorSaveState.IDLE }
      .distinctUntilChanged()
  }
  return flow.collectAsStateWithLifecycle(
    initialValue = viewModel.editorSaveStates.value[sessionKey] ?: EditorSaveState.IDLE,
  ).value
}

@Composable
internal fun EntriesTabHost(
  viewModel: MoodYouViewModel,
  bottomContentPadding: PaddingValues,
  onNavigate: (MoodYouRoute) -> Unit,
) {
  val selectedMonth by viewModel.selectedMonth.collectAsStateWithLifecycle()
  val monthEntries by viewModel.entriesForSelectedMonth.collectAsStateWithLifecycle()
  val scalesById = rememberScalesById(viewModel)
  val memoriesSnapshot by viewModel.memoriesSnapshot.collectAsStateWithLifecycle()

  EntriesScreen(
    yearMonth = selectedMonth,
    entries = monthEntries,
    onPreviousMonth = viewModel::previousMonth,
    onNextMonth = viewModel::nextMonth,
    onSearchClick = { onNavigate(MoodYouRoute.Search()) },
    onEntryClick = { id -> onNavigate(MoodYouRoute.Editor(entryId = id)) },
    onToggleFavorite = { item ->
      viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
    },
    onDeleteEntry = viewModel::deleteEntry,
    onCreateTodayEntry = {
      onNavigate(MoodYouRoute.Editor(entryId = null, initialDate = LocalDate.now()))
    },
    bottomContentPadding = bottomContentPadding,
    scalesById = scalesById,
    voiceMemoController = viewModel.voiceMemoController,
    memoriesSnapshot = memoriesSnapshot,
    onOpenMemories = { onNavigate(MoodYouRoute.Memories) },
  )
}

@Composable
internal fun StatsTabHost(
  viewModel: MoodYouViewModel,
  startOfWeek: WeekStartDay,
  bottomContentPadding: PaddingValues,
  onNavigate: (MoodYouRoute) -> Unit,
) {
  val selectedMonth by viewModel.selectedMonth.collectAsStateWithLifecycle()
  val monthEntries by viewModel.entriesForSelectedMonth.collectAsStateWithLifecycle()
  val loggedDates by viewModel.loggedDates.collectAsStateWithLifecycle()
  val activeMoods by viewModel.activeMoods.collectAsStateWithLifecycle()
  val activeScales by viewModel.activeScales.collectAsStateWithLifecycle()
  val achievementsSummary by viewModel.achievementsSummary.collectAsStateWithLifecycle()

  StatsScreen(
    yearMonth = selectedMonth,
    monthEntries = monthEntries,
    allLoggedDates = loggedDates,
    moods = activeMoods,
    onPreviousMonth = viewModel::previousMonth,
    onNextMonth = viewModel::nextMonth,
    onSearchClick = { onNavigate(MoodYouRoute.Search()) },
    onCreateEntryForDate = { date ->
      onNavigate(MoodYouRoute.Editor(entryId = null, initialDate = date))
    },
    onActivityClick = { activityId ->
      onNavigate(MoodYouRoute.Search(initialActivityId = activityId))
    },
    bottomContentPadding = bottomContentPadding,
    scales = activeScales,
    startOfWeek = startOfWeek,
    onOpenReports = { onNavigate(MoodYouRoute.Reports) },
    onOpenYearInPixels = { onNavigate(MoodYouRoute.YearInPixels) },
    achievementsSummary = achievementsSummary,
    onOpenAchievements = { onNavigate(MoodYouRoute.Achievements) },
  )
}

@Composable
internal fun GoalsTabHost(
  viewModel: MoodYouViewModel,
  startOfWeek: WeekStartDay,
  bottomContentPadding: PaddingValues,
  onQuickLogGoal: (GoalEntity) -> Unit,
  callbacks: HostCallbacks,
) {
  val allGoals by viewModel.allGoals.collectAsStateWithLifecycle()
  val allActivities by viewModel.allActivities.collectAsStateWithLifecycle()
  val allEntries by viewModel.allEntries.collectAsStateWithLifecycle()

  GoalsScreen(
    goals = allGoals,
    activities = allActivities,
    allEntries = allEntries,
    startOfWeek = startOfWeek,
    onAddGoalExistingActivity = viewModel::addGoal,
    onAddGoalNewActivity = viewModel::addGoalWithNewActivity,
    onAdoptPreset = { preset ->
      val matched = allActivities.firstOrNull { !it.isArchived && it.name == preset.activityName }
      if (matched != null) {
        viewModel.addGoal(matched.id, preset.title, preset.repeatType, preset.targetCount)
      } else {
        viewModel.addGoalWithNewActivity(
          activityName = preset.activityName,
          iconKey = preset.iconKey,
          goalTitle = preset.title,
          repeatType = preset.repeatType,
          targetCount = preset.targetCount,
        )
      }
    },
    onQuickLogGoal = onQuickLogGoal,
    onLogGoalWithEditor = { goal ->
      callbacks.onNavigate(
        MoodYouRoute.Editor(
          entryId = null,
          initialDate = LocalDate.now(),
          preselectedActivityIds = setOf(goal.activityId),
        )
      )
    },
    onSetGoalArchived = viewModel::setGoalArchived,
    onDeleteGoal = viewModel::deleteGoal,
    bottomContentPadding = bottomContentPadding,
  )
}

@Composable
internal fun CalendarTabHost(
  viewModel: MoodYouViewModel,
  startOfWeek: WeekStartDay,
  bottomContentPadding: PaddingValues,
  onNavigate: (MoodYouRoute) -> Unit,
) {
  val selectedMonth by viewModel.selectedMonth.collectAsStateWithLifecycle()
  val monthEntries by viewModel.entriesForSelectedMonth.collectAsStateWithLifecycle()
  val activeMoods by viewModel.activeMoods.collectAsStateWithLifecycle()
  val activeActivities by viewModel.activeActivities.collectAsStateWithLifecycle()
  val milestones by viewModel.milestones.collectAsStateWithLifecycle()

  CalendarScreen(
    yearMonth = selectedMonth,
    entries = monthEntries,
    moods = activeMoods,
    activities = activeActivities,
    startOfWeek = startOfWeek,
    onPreviousMonth = viewModel::previousMonth,
    onNextMonth = viewModel::nextMonth,
    onSearchClick = { onNavigate(MoodYouRoute.Search()) },
    onCreateEntryForDate = { date ->
      onNavigate(MoodYouRoute.Editor(entryId = null, initialDate = date))
    },
    onEditEntry = { id -> onNavigate(MoodYouRoute.Editor(entryId = id)) },
    bottomContentPadding = bottomContentPadding,
    onOpenYearInPixels = { onNavigate(MoodYouRoute.YearInPixels) },
    milestones = milestones,
    onOpenMilestones = { onNavigate(MoodYouRoute.Milestones) },
  )
}

@Composable
internal fun MoreTabHost(
  viewModel: MoodYouViewModel,
  preferences: UserPreferences,
  bottomContentPadding: PaddingValues,
  callbacks: HostCallbacks,
) {
  val reminders by viewModel.reminders.collectAsStateWithLifecycle()
  val isUpdatingAutoBackupEncryption by
    viewModel.isUpdatingAutoBackupEncryption.collectAsStateWithLifecycle()

  MoreScreen(
    preferences = preferences,
    enabledReminderCount = reminders.count { it.isEnabled },
    onOpenEditMoods = { callbacks.onNavigate(MoodYouRoute.EditMoods) },
    onOpenEditActivities = { callbacks.onNavigate(MoodYouRoute.EditActivities) },
    onOpenReminders = { callbacks.onNavigate(MoodYouRoute.Reminders) },
    onThemeModeChange = viewModel::setThemeMode,
    onPaletteChange = viewModel::setPaletteId,
    onDynamicColorChange = viewModel::setUseDynamicColor,
    onStartOfWeekChange = viewModel::setStartOfWeek,
    onAskAfterMidnightChange = viewModel::setAskAfterMidnight,
    pinBindings = PinSettingsBindings(
      onSetPin = viewModel::setPin,
      onVerifyAndClearPin = viewModel::verifyAndClearPin,
      pinLockoutDeadlineFlow = viewModel.pinLockoutDeadlineElapsedMillis,
    ),
    onBiometricChange = viewModel::setBiometricEnabled,
    onAllowScreenshotsChange = viewModel::setAllowScreenshots,
    onExportBackupUri = viewModel::exportBackupToUri,
    onExportCsv = viewModel::exportCsvToUri,
    onShareCsv = viewModel::prepareCsvShareUri,
    onShowMessage = callbacks.onShowMessage,
    bottomContentPadding = bottomContentPadding,
    onOpenEditScales = { callbacks.onNavigate(MoodYouRoute.EditScales) },
    onOpenTemplates = { callbacks.onNavigate(MoodYouRoute.WritingTemplates) },
    onOpenPhotoGallery = { callbacks.onNavigate(MoodYouRoute.PhotoGallery) },
    onOpenReports = { callbacks.onNavigate(MoodYouRoute.Reports) },
    onOpenYearInPixels = { callbacks.onNavigate(MoodYouRoute.YearInPixels) },
    onAmoledDarkChange = viewModel::setAmoledDark,
    onSaveCustomPaletteHexes = viewModel::setCustomPaletteHexes,
    onOpenMemories = { callbacks.onNavigate(MoodYouRoute.Memories) },
    onOpenMilestones = { callbacks.onNavigate(MoodYouRoute.Milestones) },
    onOpenAchievements = { callbacks.onNavigate(MoodYouRoute.Achievements) },
    onOpenWidgets = { callbacks.onNavigate(MoodYouRoute.Widgets) },
    onOpenDaylioImport = { callbacks.onNavigate(MoodYouRoute.DaylioImport) },
    onOpenPdfExport = { callbacks.onNavigate(MoodYouRoute.PdfExport()) },
    isEncryptedBackupUri = viewModel::isEncryptedBackupUri,
    onImportBackupUri = viewModel::importBackupUri,
    onSelectAutoBackupFolder = viewModel::selectAutoBackupFolder,
    onAutoBackupFrequencyChange = viewModel::setAutoBackupFrequency,
    autoBackupEncryption = AutoBackupEncryptionUi(
      isUpdating = isUpdatingAutoBackupEncryption,
      onChange = viewModel::setAutoBackupEncryption,
    ),
    onRunSafBackupNow = viewModel::runSafAutoBackupNow,
  )
}

@Composable
internal fun EditorRouteHost(
  viewModel: MoodYouViewModel,
  route: MoodYouRoute.Editor,
  stackEntryId: Long,
  askAfterMidnight: Boolean,
  externalControl: EditorExternalControl,
  onBack: () -> Unit,
  onSaved: () -> Unit = onBack,
) {
  val activeMoods by viewModel.activeMoods.collectAsStateWithLifecycle()
  val activeGroups by viewModel.activeActivityGroups.collectAsStateWithLifecycle()
  val activeActivities by viewModel.activeActivities.collectAsStateWithLifecycle()
  val activeScales by viewModel.activeScales.collectAsStateWithLifecycle()
  val writingTemplates by viewModel.writingTemplates.collectAsStateWithLifecycle()
  val editorSessionKey = rememberEditorSessionKey(route, stackEntryId)

  key(editorSessionKey) {
    val saveState = rememberEditorSaveState(viewModel, editorSessionKey)
    EntryEditorScreen(
      entryId = route.entryId,
      initialDate = route.initialDate,
      askAfterMidnight = askAfterMidnight,
      moods = activeMoods,
      activityGroups = activeGroups,
      activities = activeActivities,
      loadExisting = viewModel::getEntryForEdit,
      onToggleGroupCollapsed = viewModel::toggleGroupCollapsed,
      onQuickAddActivity = viewModel::addActivity,
      onSubmitSave = viewModel::submitEntrySave,
      onBack = onBack,
      onSaved = onSaved,
      preselectedActivityIds = route.preselectedActivityIds,
      preselectedMoodId = route.preselectedMoodId,
      requestNonce = route.requestNonce,
      stackEntryId = stackEntryId,
      scales = activeScales,
      templates = writingTemplates,
      voiceMemoController = viewModel.voiceMemoController,
      saveState = saveState,
      onConsumeSaveState = viewModel::clearEditorSaveState,
      onDeleteDraftMedia = viewModel::deleteDraftMediaPaths,
      externalControl = externalControl,
    )
  }
}

@Composable
internal fun SearchRouteHost(
  viewModel: MoodYouViewModel,
  route: MoodYouRoute.Search,
  onNavigate: (MoodYouRoute) -> Unit,
  onBack: () -> Unit,
) {
  val allEntries by viewModel.allEntries.collectAsStateWithLifecycle()
  val activeMoods by viewModel.activeMoods.collectAsStateWithLifecycle()
  val activeActivities by viewModel.activeActivities.collectAsStateWithLifecycle()
  val scalesById = rememberScalesById(viewModel)

  SearchScreen(
    allEntries = allEntries,
    moods = activeMoods,
    activities = activeActivities,
    initialActivityId = route.initialActivityId,
    onEntryClick = { id -> onNavigate(MoodYouRoute.Editor(entryId = id)) },
    onToggleFavorite = { item ->
      viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
    },
    onDeleteEntry = viewModel::deleteEntry,
    onBack = onBack,
    scalesById = scalesById,
    voiceMemoController = viewModel.voiceMemoController,
  )
}

@Composable
internal fun EditMoodsRouteHost(
  viewModel: MoodYouViewModel,
  onBack: () -> Unit,
) {
  val allMoods by viewModel.allMoods.collectAsStateWithLifecycle()
  EditMoodsScreen(
    moods = allMoods,
    onAddMood = viewModel::addCustomMood,
    onRenameMood = viewModel::renameMood,
    onSetArchived = viewModel::setMoodArchived,
    onBack = onBack,
  )
}

@Composable
internal fun EditActivitiesRouteHost(
  viewModel: MoodYouViewModel,
  onBack: () -> Unit,
) {
  val allGroups by viewModel.allActivityGroups.collectAsStateWithLifecycle()
  val allActivities by viewModel.allActivities.collectAsStateWithLifecycle()
  EditActivitiesScreen(
    groups = allGroups,
    activities = allActivities,
    onAddGroup = viewModel::addActivityGroup,
    onRenameGroup = viewModel::renameActivityGroup,
    onSetGroupArchived = viewModel::setActivityGroupArchived,
    onReorderGroups = viewModel::reorderActivityGroups,
    onDeleteGroup = viewModel::deleteActivityGroup,
    countEntriesUsingGroup = viewModel::countEntriesUsingActivityGroup,
    onAddActivity = viewModel::addActivity,
    onUpdateActivity = viewModel::updateActivity,
    onSetActivityArchived = viewModel::setActivityArchived,
    onReorderActivities = viewModel::reorderActivities,
    onMoveActivities = viewModel::moveActivitiesToGroup,
    onDeleteActivity = viewModel::deleteActivity,
    countEntriesUsingActivity = viewModel::countEntriesUsingActivity,
    onBack = onBack,
  )
}

@Composable
internal fun EditScalesRouteHost(
  viewModel: MoodYouViewModel,
  onBack: () -> Unit,
) {
  val allScales by viewModel.allScales.collectAsStateWithLifecycle()
  EditScalesScreen(
    scales = allScales,
    onAddPreset = viewModel::addPresetScale,
    onAddCustom = viewModel::addScale,
    onSetArchived = viewModel::setScaleArchived,
    onUpdate = viewModel::updateScale,
    onReorder = viewModel::reorderScales,
    onDelete = viewModel::deleteScale,
    countEntriesUsingScale = viewModel::countEntriesUsingScale,
    onBack = onBack,
  )
}

@Composable
internal fun WritingTemplatesRouteHost(
  viewModel: MoodYouViewModel,
  onBack: () -> Unit,
) {
  val writingTemplates by viewModel.writingTemplates.collectAsStateWithLifecycle()
  WritingTemplatesScreen(
    templates = writingTemplates,
    onAddTemplate = viewModel::addWritingTemplate,
    onUpdateTemplate = viewModel::updateWritingTemplate,
    onDeleteTemplate = viewModel::deleteWritingTemplate,
    onRestoreDefaults = viewModel::restoreBuiltinTemplates,
    onBack = onBack,
  )
}

@Composable
internal fun PhotoGalleryRouteHost(
  viewModel: MoodYouViewModel,
  onNavigate: (MoodYouRoute) -> Unit,
  onBack: () -> Unit,
) {
  val allPhotos by viewModel.allPhotos.collectAsStateWithLifecycle()
  PhotoGalleryScreen(
    photos = allPhotos,
    onOpenEntry = { entryId -> onNavigate(MoodYouRoute.Editor(entryId = entryId)) },
    onBack = onBack,
  )
}

@Composable
internal fun ReportsRouteHost(
  viewModel: MoodYouViewModel,
  startOfWeek: WeekStartDay,
  onNavigate: (MoodYouRoute) -> Unit,
  onBack: () -> Unit,
) {
  val allEntries by viewModel.allEntries.collectAsStateWithLifecycle()
  val activeMoods by viewModel.activeMoods.collectAsStateWithLifecycle()
  ReportsScreen(
    allEntries = allEntries,
    moods = activeMoods,
    startOfWeek = startOfWeek,
    onBack = onBack,
    onOpenPdfExport = { start, end, label ->
      onNavigate(
        MoodYouRoute.PdfExport(
          initialStartDate = start,
          initialEndDate = end,
          initialPeriodLabel = label,
        )
      )
    },
  )
}

@Composable
internal fun YearInPixelsRouteHost(
  viewModel: MoodYouViewModel,
  onNavigate: (MoodYouRoute) -> Unit,
  onBack: () -> Unit,
) {
  val allEntries by viewModel.allEntries.collectAsStateWithLifecycle()
  val activeMoods by viewModel.activeMoods.collectAsStateWithLifecycle()
  YearInPixelsScreen(
    allEntries = allEntries,
    moods = activeMoods,
    onEditEntry = { id -> onNavigate(MoodYouRoute.Editor(entryId = id)) },
    onCreateEntryForDate = { date ->
      onNavigate(MoodYouRoute.Editor(entryId = null, initialDate = date))
    },
    onBack = onBack,
  )
}

@Composable
internal fun RemindersRouteHost(
  viewModel: MoodYouViewModel,
  onShowMessage: (String) -> Unit,
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  val reminders by viewModel.reminders.collectAsStateWithLifecycle()
  RemindersScreen(
    reminders = reminders,
    onSaveReminder = { reminder -> viewModel.saveReminder(context, reminder) },
    onToggleReminder = { reminder, enabled -> viewModel.toggleReminder(context, reminder, enabled) },
    onDeleteReminder = { id -> viewModel.deleteReminder(context, id) },
    onSendTestNotification = { message -> viewModel.sendTestReminderNotification(context, message) },
    onShowMessage = onShowMessage,
    onBack = onBack,
  )
}

@Composable
internal fun MilestonesRouteHost(
  viewModel: MoodYouViewModel,
  onShowMessage: (String) -> Unit,
  onBack: () -> Unit,
) {
  val milestones by viewModel.milestones.collectAsStateWithLifecycle()
  MilestonesScreen(
    milestones = milestones,
    onSaveMilestone = viewModel::saveMilestone,
    onDeleteMilestone = viewModel::deleteMilestone,
    onShowMessage = onShowMessage,
    onBack = onBack,
  )
}

@Composable
internal fun MemoriesRouteHost(
  viewModel: MoodYouViewModel,
  excludedMoodGroups: Set<Int>,
  memoriesNotificationEnabled: Boolean,
  onNavigate: (MoodYouRoute) -> Unit,
  onBack: () -> Unit,
) {
  val memoriesSnapshot by viewModel.memoriesSnapshot.collectAsStateWithLifecycle()
  val scalesById = rememberScalesById(viewModel)

  MemoriesScreen(
    snapshot = memoriesSnapshot,
    excludedMoodGroups = excludedMoodGroups,
    memoriesNotificationEnabled = memoriesNotificationEnabled,
    scalesById = scalesById,
    voiceMemoController = viewModel.voiceMemoController,
    onExcludedGroupsChange = viewModel::setExcludedMemoryMoodGroups,
    onNotificationEnabledChange = viewModel::setMemoriesNotificationEnabled,
    onEntryClick = { id -> onNavigate(MoodYouRoute.Editor(entryId = id)) },
    onToggleFavorite = { item ->
      viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
    },
    onBack = onBack,
  )
}

@Composable
internal fun AchievementsRouteHost(
  viewModel: MoodYouViewModel,
  onBack: () -> Unit,
) {
  val achievementsSummary by viewModel.achievementsSummary.collectAsStateWithLifecycle()
  AchievementsScreen(
    summary = achievementsSummary,
    onBack = onBack,
  )
}

@Composable
internal fun PdfExportRouteHost(
  viewModel: MoodYouViewModel,
  route: MoodYouRoute.PdfExport,
  onShowMessage: (String) -> Unit,
  onBack: () -> Unit,
) {
  val allEntries by viewModel.allEntries.collectAsStateWithLifecycle()
  PdfExportScreen(
    allEntries = allEntries,
    initialStartDate = route.initialStartDate,
    initialEndDate = route.initialEndDate,
    initialPeriodLabel = route.initialPeriodLabel,
    onExportPdf = viewModel::exportPdfToUri,
    onPreparePdfShare = viewModel::preparePdfShareUri,
    onShowMessage = onShowMessage,
    onBack = onBack,
  )
}
