package io.github.haukist.moodyou.ui.navigation

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.BarChart
import androidx.compose.material.icons.rounded.CalendarMonth
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DateRange
import androidx.compose.material.icons.rounded.Flag
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.Today
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FloatingActionButtonMenu
import androidx.compose.material3.FloatingActionButtonMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleFloatingActionButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.haukist.moodyou.domain.AppLockState
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.ui.MoodYouViewModel
import io.github.haukist.moodyou.ui.components.PinLockScreen
import io.github.haukist.moodyou.ui.screens.achievements.AchievementsScreen
import io.github.haukist.moodyou.ui.screens.calendar.CalendarScreen
import io.github.haukist.moodyou.ui.screens.calendar.YearInPixelsScreen
import io.github.haukist.moodyou.ui.screens.editor.EntryEditorScreen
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
import io.github.haukist.moodyou.ui.screens.more.DaylioImportScreen
import io.github.haukist.moodyou.ui.screens.more.MoreScreen
import io.github.haukist.moodyou.ui.screens.reports.ReportsScreen
import io.github.haukist.moodyou.ui.screens.search.SearchScreen
import io.github.haukist.moodyou.ui.screens.stats.StatsScreen
import io.github.haukist.moodyou.ui.screens.widgets.WidgetsScreen
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset

enum class MainTab(val label: String, val icon: ImageVector) {
  ENTRIES("記録", Icons.AutoMirrored.Rounded.ListAlt),
  STATS("統計", Icons.Rounded.BarChart),
  GOALS("目標", Icons.Rounded.Flag),
  CALENDAR("カレンダー", Icons.Rounded.CalendarMonth),
  MORE("その他", Icons.Rounded.MoreHoriz),
}

sealed interface MoodYouRoute {
  data object MainTabs : MoodYouRoute
  data class Editor(
    val entryId: Long? = null,
    val initialDate: LocalDate = LocalDate.now(),
    val preselectedActivityIds: Set<Long> = emptySet(),
    val preselectedMoodId: Long? = null,
    val requestNonce: Long = 0L,
  ) : MoodYouRoute
  data class Search(val initialActivityId: Long? = null) : MoodYouRoute
  data object EditMoods : MoodYouRoute
  data object EditActivities : MoodYouRoute
  data object EditScales : MoodYouRoute
  data object WritingTemplates : MoodYouRoute
  data object PhotoGallery : MoodYouRoute
  data object Reports : MoodYouRoute
  data object YearInPixels : MoodYouRoute
  data object Reminders : MoodYouRoute
  data object Milestones : MoodYouRoute
  data object Memories : MoodYouRoute
  data object Achievements : MoodYouRoute
  data object Widgets : MoodYouRoute
  data class PdfExport(
    val initialStartDate: LocalDate = YearMonth.now().atDay(1),
    val initialEndDate: LocalDate = YearMonth.now().atEndOfMonth(),
    val initialPeriodLabel: String = "今月",
  ) : MoodYouRoute
  data object DaylioImport : MoodYouRoute
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalMaterial3Api::class)
@Composable
fun MoodYouApp(
  viewModel: MoodYouViewModel,
  openQuickEntryTrigger: Boolean,
  onConsumeQuickEntryTrigger: () -> Unit,
  onRequestBiometricPrompt: () -> Unit,
  preselectedMoodIdTrigger: Long? = null,
  quickEntryRequestNonce: Long = 0L,
  targetRouteTrigger: String? = null,
  onConsumeTargetRouteTrigger: () -> Unit = {},
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  val isReady by viewModel.isReady.collectAsStateWithLifecycle()
  val lockState by viewModel.lockState.collectAsStateWithLifecycle()
  val preferences by viewModel.preferences.collectAsStateWithLifecycle()
  val selectedMonth by viewModel.selectedMonth.collectAsStateWithLifecycle()
  val monthEntries by viewModel.entriesForSelectedMonth.collectAsStateWithLifecycle()
  val allEntries by viewModel.allEntries.collectAsStateWithLifecycle()
  val loggedDates by viewModel.loggedDates.collectAsStateWithLifecycle()
  val activeMoods by viewModel.activeMoods.collectAsStateWithLifecycle()
  val allMoods by viewModel.allMoods.collectAsStateWithLifecycle()
  val activeGroups by viewModel.activeActivityGroups.collectAsStateWithLifecycle()
  val allGroups by viewModel.allActivityGroups.collectAsStateWithLifecycle()
  val activeActivities by viewModel.activeActivities.collectAsStateWithLifecycle()
  val allActivities by viewModel.allActivities.collectAsStateWithLifecycle()
  val reminders by viewModel.reminders.collectAsStateWithLifecycle()
  val activeScales by viewModel.activeScales.collectAsStateWithLifecycle()
  val allScales by viewModel.allScales.collectAsStateWithLifecycle()
  val writingTemplates by viewModel.writingTemplates.collectAsStateWithLifecycle()
  val allGoals by viewModel.allGoals.collectAsStateWithLifecycle()
  val allPhotos by viewModel.allPhotos.collectAsStateWithLifecycle()
  val milestones by viewModel.milestones.collectAsStateWithLifecycle()
  val memoriesSnapshot by viewModel.memoriesSnapshot.collectAsStateWithLifecycle()
  val achievementsSummary by viewModel.achievementsSummary.collectAsStateWithLifecycle()
  val scalesById = remember(allScales) { allScales.associateBy { it.id } }

  var currentTab by rememberSaveable { mutableStateOf(MainTab.ENTRIES) }
  var currentRoute by remember { mutableStateOf<MoodYouRoute>(MoodYouRoute.MainTabs) }
  var fabExpanded by rememberSaveable { mutableStateOf(false) }
  var showOtherDayPicker by remember { mutableStateOf(false) }

  LaunchedEffect(openQuickEntryTrigger, quickEntryRequestNonce, isReady, lockState) {
    if (openQuickEntryTrigger && isReady && lockState == AppLockState.UNLOCKED) {
      currentRoute = MoodYouRoute.Editor(
        entryId = null,
        initialDate = LocalDate.now(),
        preselectedMoodId = preselectedMoodIdTrigger,
        requestNonce = quickEntryRequestNonce,
      )
      onConsumeQuickEntryTrigger()
    }
  }

  LaunchedEffect(targetRouteTrigger, isReady, lockState) {
    val target = targetRouteTrigger
    if (!target.isNullOrBlank() && isReady && lockState == AppLockState.UNLOCKED) {
      when (target) {
        "STATS" -> {
          currentTab = MainTab.STATS
          currentRoute = MoodYouRoute.MainTabs
        }
        "GOALS" -> {
          currentTab = MainTab.GOALS
          currentRoute = MoodYouRoute.MainTabs
        }
        "MILESTONES" -> currentRoute = MoodYouRoute.Milestones
        "MEMORIES" -> currentRoute = MoodYouRoute.Memories
      }
      onConsumeTargetRouteTrigger()
    }
  }

  LaunchedEffect(lockState, preferences.biometricEnabled) {
    if (lockState == AppLockState.LOCKED && preferences.biometricEnabled) {
      onRequestBiometricPrompt()
    }
  }

  LaunchedEffect(lockState, preferences.recoveredFromCorruption) {
    if (lockState == AppLockState.UNLOCKED && preferences.recoveredFromCorruption) {
      snackbarHostState.showSnackbar("設定の破損を検出し初期化しました。PINや自動バックアップ設定をご確認ください。")
      viewModel.acknowledgeCorruptionRecovery()
    }
  }

  val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
  val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

  AppLockGate(
    lockState = lockState,
    biometricEnabled = preferences.biometricEnabled,
    onBiometricClick = onRequestBiometricPrompt,
    onPinEntered = viewModel::verifyAndUnlockPin,
    onRetryInit = viewModel::retryInitialization,
  ) {
    if (currentRoute !is MoodYouRoute.MainTabs) {
      BackHandler { currentRoute = MoodYouRoute.MainTabs }
    } else if (fabExpanded) {
      BackHandler { fabExpanded = false }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    AnimatedContent(
      targetState = currentRoute,
      transitionSpec = {
        if (targetState !is MoodYouRoute.MainTabs) {
          (fadeIn(effectsSpec) + scaleIn(initialScale = 0.96f, animationSpec = spatialSpec)) togetherWith
            fadeOut(effectsSpec)
        } else {
          fadeIn(effectsSpec) togetherWith
            (fadeOut(effectsSpec) + scaleOut(targetScale = 0.96f, animationSpec = spatialSpec))
        }
      },
      label = "rootNavigation",
    ) { route ->
      when (route) {
        MoodYouRoute.MainTabs -> {
          Scaffold(
            snackbarHost = { SnackbarHost(snackbarHostState) },
            bottomBar = {
              NavigationBar {
                MainTab.entries.forEach { tab ->
                  val selected = currentTab == tab
                  val iconScale by animateFloatAsState(
                    targetValue = if (selected) 1.12f else 1f,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "navIconScale",
                  )
                  NavigationBarItem(
                    selected = selected,
                    onClick = {
                      fabExpanded = false
                      currentTab = tab
                    },
                    icon = {
                      Icon(
                        imageVector = tab.icon,
                        contentDescription = tab.label,
                        modifier = Modifier.graphicsLayer {
                          scaleX = iconScale
                          scaleY = iconScale
                        },
                      )
                    },
                    label = { Text(tab.label, maxLines = 1) },
                  )
                }
              }
            },
            floatingActionButton = {
              if (currentTab != MainTab.MORE && currentTab != MainTab.GOALS) {
                FloatingActionButtonMenu(
                  expanded = fabExpanded,
                  button = {
                    ToggleFloatingActionButton(
                      checked = fabExpanded,
                      onCheckedChange = { fabExpanded = it },
                    ) {
                      Icon(
                        imageVector = if (fabExpanded) Icons.Rounded.Close else Icons.Rounded.Add,
                        contentDescription = if (fabExpanded) "メニューを閉じる" else "記録を追加",
                      )
                    }
                  },
                ) {
                  FloatingActionButtonMenuItem(
                    onClick = {
                      fabExpanded = false
                      currentRoute = MoodYouRoute.Editor(entryId = null, initialDate = LocalDate.now())
                    },
                    icon = { Icon(Icons.Rounded.Today, contentDescription = null) },
                    text = { Text("今日を記録") },
                  )
                  FloatingActionButtonMenuItem(
                    onClick = {
                      fabExpanded = false
                      currentRoute = MoodYouRoute.Editor(
                        entryId = null,
                        initialDate = LocalDate.now().minusDays(1),
                      )
                    },
                    icon = { Icon(Icons.Rounded.History, contentDescription = null) },
                    text = { Text("昨日を記録") },
                  )
                  FloatingActionButtonMenuItem(
                    onClick = {
                      fabExpanded = false
                      showOtherDayPicker = true
                    },
                    icon = { Icon(Icons.Rounded.DateRange, contentDescription = null) },
                    text = { Text("日付を選ぶ") },
                  )
                }
              }
            },
          ) { innerPadding ->
            AnimatedContent(
              targetState = currentTab,
              transitionSpec = { fadeIn(effectsSpec) togetherWith fadeOut(effectsSpec) },
              label = "tabContent",
            ) { tab ->
              when (tab) {
                MainTab.ENTRIES -> EntriesScreen(
                  yearMonth = selectedMonth,
                  entries = monthEntries,
                  onPreviousMonth = viewModel::previousMonth,
                  onNextMonth = viewModel::nextMonth,
                  onSearchClick = { currentRoute = MoodYouRoute.Search() },
                  onEntryClick = { id -> currentRoute = MoodYouRoute.Editor(entryId = id) },
                  onToggleFavorite = { item ->
                    viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
                  },
                  onDeleteEntry = viewModel::deleteEntry,
                  onCreateTodayEntry = {
                    currentRoute = MoodYouRoute.Editor(entryId = null, initialDate = LocalDate.now())
                  },
                  bottomContentPadding = innerPadding,
                  scalesById = scalesById,
                  voiceMemoController = viewModel.voiceMemoController,
                  memoriesSnapshot = memoriesSnapshot,
                  onOpenMemories = { currentRoute = MoodYouRoute.Memories },
                )

                MainTab.STATS -> StatsScreen(
                  yearMonth = selectedMonth,
                  monthEntries = monthEntries,
                  allLoggedDates = loggedDates,
                  moods = activeMoods,
                  onPreviousMonth = viewModel::previousMonth,
                  onNextMonth = viewModel::nextMonth,
                  onSearchClick = { currentRoute = MoodYouRoute.Search() },
                  onCreateEntryForDate = { date ->
                    currentRoute = MoodYouRoute.Editor(entryId = null, initialDate = date)
                  },
                  onActivityClick = { activityId ->
                    currentRoute = MoodYouRoute.Search(initialActivityId = activityId)
                  },
                  bottomContentPadding = innerPadding,
                  scales = activeScales,
                  startOfWeek = preferences.startOfWeek,
                  onOpenReports = { currentRoute = MoodYouRoute.Reports },
                  onOpenYearInPixels = { currentRoute = MoodYouRoute.YearInPixels },
                  achievementsSummary = achievementsSummary,
                  onOpenAchievements = { currentRoute = MoodYouRoute.Achievements },
                )

                MainTab.GOALS -> GoalsScreen(
                  goals = allGoals,
                  activities = allActivities,
                  allEntries = allEntries,
                  startOfWeek = preferences.startOfWeek,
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
                  onQuickLogGoal = { goal ->
                    scope.launch {
                      viewModel.quickLogGoalToday(goal)
                      snackbarHostState.showSnackbar("「${goal.title}」を達成記録しました")
                    }
                  },
                  onLogGoalWithEditor = { goal ->
                    currentRoute = MoodYouRoute.Editor(
                      entryId = null,
                      initialDate = LocalDate.now(),
                      preselectedActivityIds = setOf(goal.activityId),
                    )
                  },
                  onSetGoalArchived = viewModel::setGoalArchived,
                  onDeleteGoal = viewModel::deleteGoal,
                  bottomContentPadding = innerPadding,
                )

                MainTab.CALENDAR -> CalendarScreen(
                  yearMonth = selectedMonth,
                  entries = monthEntries,
                  moods = activeMoods,
                  activities = activeActivities,
                  startOfWeek = preferences.startOfWeek,
                  onPreviousMonth = viewModel::previousMonth,
                  onNextMonth = viewModel::nextMonth,
                  onSearchClick = { currentRoute = MoodYouRoute.Search() },
                  onCreateEntryForDate = { date ->
                    currentRoute = MoodYouRoute.Editor(entryId = null, initialDate = date)
                  },
                  onEditEntry = { id -> currentRoute = MoodYouRoute.Editor(entryId = id) },
                  bottomContentPadding = innerPadding,
                  onOpenYearInPixels = { currentRoute = MoodYouRoute.YearInPixels },
                  milestones = milestones,
                  onOpenMilestones = { currentRoute = MoodYouRoute.Milestones },
                )

                MainTab.MORE -> MoreScreen(
                  preferences = preferences,
                  enabledReminderCount = reminders.count { it.isEnabled },
                  onOpenEditMoods = { currentRoute = MoodYouRoute.EditMoods },
                  onOpenEditActivities = { currentRoute = MoodYouRoute.EditActivities },
                  onOpenReminders = { currentRoute = MoodYouRoute.Reminders },
                  onThemeModeChange = viewModel::setThemeMode,
                  onPaletteChange = viewModel::setPaletteId,
                  onDynamicColorChange = viewModel::setUseDynamicColor,
                  onStartOfWeekChange = viewModel::setStartOfWeek,
                  onAskAfterMidnightChange = viewModel::setAskAfterMidnight,
                  onSetPin = viewModel::setPin,
                  onClearPin = viewModel::clearPin,
                  onVerifyPin = viewModel::verifyPin,
                  onBiometricChange = viewModel::setBiometricEnabled,
                  onExportBackupZip = viewModel::exportBackupZip,
                  onImportBackup = { stream ->
                    viewModel.importBackupBytes(context, stream.readBytes(), null)
                  },
                  onExportCsv = viewModel::exportCsvToStream,
                  onShareCsv = { viewModel.prepareCsvShareUri(context) },
                  onShowMessage = { msg ->
                    scope.launch { snackbarHostState.showSnackbar(msg) }
                  },
                  bottomContentPadding = innerPadding,
                  onOpenEditScales = { currentRoute = MoodYouRoute.EditScales },
                  onOpenTemplates = { currentRoute = MoodYouRoute.WritingTemplates },
                  onOpenPhotoGallery = { currentRoute = MoodYouRoute.PhotoGallery },
                  onOpenReports = { currentRoute = MoodYouRoute.Reports },
                  onOpenYearInPixels = { currentRoute = MoodYouRoute.YearInPixels },
                  onAmoledDarkChange = viewModel::setAmoledDark,
                  onSaveCustomPaletteHexes = viewModel::setCustomPaletteHexes,
                  onOpenMemories = { currentRoute = MoodYouRoute.Memories },
                  onOpenMilestones = { currentRoute = MoodYouRoute.Milestones },
                  onOpenAchievements = { currentRoute = MoodYouRoute.Achievements },
                  onOpenWidgets = { currentRoute = MoodYouRoute.Widgets },
                  onOpenDaylioImport = { currentRoute = MoodYouRoute.DaylioImport },
                  onOpenPdfExport = { currentRoute = MoodYouRoute.PdfExport() },
                  onExportEncryptedBackup = viewModel::exportEncryptedBackup,
                  isEncryptedBackupBytes = viewModel::isEncryptedBackupBytes,
                  onImportBackupBytes = { bytes, pass ->
                    viewModel.importBackupBytes(context, bytes, pass)
                  },
                  onSelectAutoBackupFolder = viewModel::setAutoBackupFolder,
                  onAutoBackupFrequencyChange = viewModel::setAutoBackupFrequency,
                  onAutoBackupEncryptionChange = viewModel::setAutoBackupEncryption,
                  onRunSafBackupNow = viewModel::runSafAutoBackupNow,
                )
              }
            }
          }
        }

        is MoodYouRoute.Editor -> EntryEditorScreen(
          entryId = route.entryId,
          initialDate = route.initialDate,
          askAfterMidnight = preferences.askAfterMidnight,
          moods = activeMoods,
          activityGroups = activeGroups,
          activities = activeActivities,
          loadExisting = viewModel::getEntryForEdit,
          onToggleGroupCollapsed = viewModel::toggleGroupCollapsed,
          onQuickAddActivity = viewModel::addActivity,
          onSave = viewModel::saveEntry,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
          preselectedActivityIds = route.preselectedActivityIds,
          preselectedMoodId = route.preselectedMoodId,
          requestNonce = route.requestNonce,
          scales = activeScales,
          templates = writingTemplates,
          voiceMemoController = viewModel.voiceMemoController,
        )

        is MoodYouRoute.Search -> SearchScreen(
          allEntries = allEntries,
          moods = activeMoods,
          activities = activeActivities,
          initialActivityId = route.initialActivityId,
          onEntryClick = { id -> currentRoute = MoodYouRoute.Editor(entryId = id) },
          onToggleFavorite = { item ->
            viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
          },
          onDeleteEntry = viewModel::deleteEntry,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
          scalesById = scalesById,
          voiceMemoController = viewModel.voiceMemoController,
        )

        MoodYouRoute.EditMoods -> EditMoodsScreen(
          moods = allMoods,
          onAddMood = viewModel::addCustomMood,
          onRenameMood = viewModel::renameMood,
          onSetArchived = viewModel::setMoodArchived,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.EditActivities -> EditActivitiesScreen(
          groups = allGroups,
          activities = allActivities,
          onAddGroup = viewModel::addActivityGroup,
          onRenameGroup = viewModel::renameActivityGroup,
          onSetGroupArchived = viewModel::setActivityGroupArchived,
          onAddActivity = viewModel::addActivity,
          onUpdateActivity = viewModel::updateActivity,
          onSetActivityArchived = viewModel::setActivityArchived,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.EditScales -> EditScalesScreen(
          scales = allScales,
          onAddPreset = viewModel::addPresetScale,
          onAddCustom = viewModel::addScale,
          onSetArchived = viewModel::setScaleArchived,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.WritingTemplates -> WritingTemplatesScreen(
          templates = writingTemplates,
          onAddTemplate = viewModel::addWritingTemplate,
          onUpdateTemplate = viewModel::updateWritingTemplate,
          onDeleteTemplate = viewModel::deleteWritingTemplate,
          onRestoreDefaults = viewModel::restoreBuiltinTemplates,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.PhotoGallery -> PhotoGalleryScreen(
          photos = allPhotos,
          onOpenEntry = { entryId -> currentRoute = MoodYouRoute.Editor(entryId = entryId) },
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.Reports -> ReportsScreen(
          allEntries = allEntries,
          moods = activeMoods,
          startOfWeek = preferences.startOfWeek,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
          onOpenPdfExport = { start, end, label ->
            currentRoute = MoodYouRoute.PdfExport(
              initialStartDate = start,
              initialEndDate = end,
              initialPeriodLabel = label,
            )
          },
        )

        MoodYouRoute.YearInPixels -> YearInPixelsScreen(
          allEntries = allEntries,
          moods = activeMoods,
          onEditEntry = { id -> currentRoute = MoodYouRoute.Editor(entryId = id) },
          onCreateEntryForDate = { date ->
            currentRoute = MoodYouRoute.Editor(entryId = null, initialDate = date)
          },
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.Reminders -> RemindersScreen(
          reminders = reminders,
          onSaveReminder = { reminder -> viewModel.saveReminder(context, reminder) },
          onToggleReminder = { reminder, enabled -> viewModel.toggleReminder(context, reminder, enabled) },
          onDeleteReminder = { id -> viewModel.deleteReminder(context, id) },
          onSendTestNotification = { message -> viewModel.sendTestReminderNotification(context, message) },
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.Milestones -> MilestonesScreen(
          milestones = milestones,
          onSaveMilestone = viewModel::saveMilestone,
          onDeleteMilestone = viewModel::deleteMilestone,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.Memories -> MemoriesScreen(
          snapshot = memoriesSnapshot,
          excludedMoodGroups = preferences.excludedMemoryMoodGroups,
          memoriesNotificationEnabled = preferences.memoriesNotificationEnabled,
          scalesById = scalesById,
          voiceMemoController = viewModel.voiceMemoController,
          onExcludedGroupsChange = viewModel::setExcludedMemoryMoodGroups,
          onNotificationEnabledChange = viewModel::setMemoriesNotificationEnabled,
          onEntryClick = { id -> currentRoute = MoodYouRoute.Editor(entryId = id) },
          onToggleFavorite = { item ->
            viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
          },
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.Achievements -> AchievementsScreen(
          summary = achievementsSummary,
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.Widgets -> WidgetsScreen(
          widgetQuickLogInstant = preferences.widgetQuickLogInstant,
          onQuickLogInstantChange = viewModel::setWidgetQuickLogInstant,
          onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        is MoodYouRoute.PdfExport -> PdfExportScreen(
          allEntries = allEntries,
          initialStartDate = route.initialStartDate,
          initialEndDate = route.initialEndDate,
          initialPeriodLabel = route.initialPeriodLabel,
          onExportPdfStream = viewModel::exportPdfToStream,
          onPreparePdfShare = { opts -> viewModel.preparePdfShareUri(context, opts) },
          onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )

        MoodYouRoute.DaylioImport -> DaylioImportScreen(
          onPreviewImport = viewModel::previewDaylioImport,
          onExecuteMergeImport = viewModel::executeDaylioMergeImport,
          onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
          onBack = { currentRoute = MoodYouRoute.MainTabs },
        )
      }
    }

    if (showOtherDayPicker) {
      val pickerState = rememberDatePickerState(
        initialSelectedDateMillis = LocalDate.now().atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
      )
      DatePickerDialog(
        onDismissRequest = { showOtherDayPicker = false },
        confirmButton = {
          TextButton(
            onClick = {
              val picked = pickerState.selectedDateMillis?.let {
                Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
              } ?: LocalDate.now()
              showOtherDayPicker = false
              currentRoute = MoodYouRoute.Editor(entryId = null, initialDate = picked)
            }
          ) { Text("決定") }
        },
        dismissButton = {
          TextButton(onClick = { showOtherDayPicker = false }) { Text("キャンセル") }
        },
      ) {
        DatePicker(state = pickerState)
      }
    }
    }
  }
}

@Composable
private fun AppLockGate(
  lockState: AppLockState,
  biometricEnabled: Boolean,
  onBiometricClick: () -> Unit,
  onPinEntered: (String) -> Boolean,
  onRetryInit: () -> Unit,
  content: @Composable () -> Unit,
) {
  val saveableStateHolder = rememberSaveableStateHolder()
  when (lockState) {
    AppLockState.LOADING -> {
      Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
      ) {}
    }
    AppLockState.LOCKED -> {
      PinLockScreen(
        showBiometricButton = biometricEnabled,
        onBiometricClick = onBiometricClick,
        onPinEntered = onPinEntered,
      )
    }
    AppLockState.ERROR -> {
      Surface(
        modifier = Modifier.fillMaxSize(),
        color = MaterialTheme.colorScheme.background,
      ) {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(32.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Text(
            text = "データの読み込みに失敗しました",
            style = MaterialTheme.typography.titleMedium,
          )
          Spacer(Modifier.height(12.dp))
          Button(onClick = onRetryInit) {
            Text("再試行")
          }
        }
      }
    }
    AppLockState.UNLOCKED -> {
      saveableStateHolder.SaveableStateProvider("main") {
        content()
      }
    }
  }
}
