package io.github.haukist.moodyou.ui.navigation

import android.util.Log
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
import androidx.compose.material3.AlertDialog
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
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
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
import io.github.haukist.moodyou.ui.screens.editor.EditorDraftStatus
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
import io.github.haukist.moodyou.ui.screens.more.DaylioImportScreen
import io.github.haukist.moodyou.ui.screens.more.MoreScreen
import io.github.haukist.moodyou.ui.screens.reports.ReportsScreen
import io.github.haukist.moodyou.ui.screens.search.SearchScreen
import io.github.haukist.moodyou.ui.screens.stats.StatsScreen
import io.github.haukist.moodyou.ui.screens.widgets.WidgetsScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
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

@Serializable
sealed interface MoodYouRoute {
  @Serializable
  @SerialName("main_tabs")
  data object MainTabs : MoodYouRoute

  @Serializable
  @SerialName("editor")
  data class Editor(
    val entryId: Long? = null,
    @Serializable(with = LocalDateEpochDaySerializer::class)
    val initialDate: LocalDate = LocalDate.now(),
    val preselectedActivityIds: Set<Long> = emptySet(),
    val preselectedMoodId: Long? = null,
    val requestNonce: Long = 0L,
  ) : MoodYouRoute

  @Serializable
  @SerialName("search")
  data class Search(val initialActivityId: Long? = null) : MoodYouRoute

  @Serializable
  @SerialName("edit_moods")
  data object EditMoods : MoodYouRoute

  @Serializable
  @SerialName("edit_activities")
  data object EditActivities : MoodYouRoute

  @Serializable
  @SerialName("edit_scales")
  data object EditScales : MoodYouRoute

  @Serializable
  @SerialName("writing_templates")
  data object WritingTemplates : MoodYouRoute

  @Serializable
  @SerialName("photo_gallery")
  data object PhotoGallery : MoodYouRoute

  @Serializable
  @SerialName("reports")
  data object Reports : MoodYouRoute

  @Serializable
  @SerialName("year_in_pixels")
  data object YearInPixels : MoodYouRoute

  @Serializable
  @SerialName("reminders")
  data object Reminders : MoodYouRoute

  @Serializable
  @SerialName("milestones")
  data object Milestones : MoodYouRoute

  @Serializable
  @SerialName("memories")
  data object Memories : MoodYouRoute

  @Serializable
  @SerialName("achievements")
  data object Achievements : MoodYouRoute

  @Serializable
  @SerialName("widgets")
  data object Widgets : MoodYouRoute

  @Serializable
  @SerialName("pdf_export")
  data class PdfExport(
    @Serializable(with = LocalDateEpochDaySerializer::class)
    val initialStartDate: LocalDate = YearMonth.now().atDay(1),
    @Serializable(with = LocalDateEpochDaySerializer::class)
    val initialEndDate: LocalDate = YearMonth.now().atEndOfMonth(),
    val initialPeriodLabel: String = "今月",
  ) : MoodYouRoute

  @Serializable
  @SerialName("daylio_import")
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
  val editorSaveStates by viewModel.editorSaveStates.collectAsStateWithLifecycle()
  val scalesById = remember(allScales) { allScales.associateBy { it.id } }

  var currentTab by rememberSaveable { mutableStateOf(MainTab.ENTRIES) }
  var backStackState by rememberSaveable(stateSaver = MoodYouBackStackSaver) {
    mutableStateOf(initialMoodYouBackStackState())
  }
  val routeSaveableStateHolder = rememberSaveableStateHolder()
  val currentEntry = backStackState.entries.lastOrNull() ?: initialMoodYouBackStackState().entries.first()
  val currentRoute = currentEntry.route
  var fabExpanded by rememberSaveable { mutableStateOf(false) }
  var showOtherDayPicker by remember { mutableStateOf(false) }
  val editorStatuses = remember { mutableStateMapOf<Long, EditorDraftStatus>() }
  var pendingExternalNav by rememberSaveable(stateSaver = PendingExternalNavigationSaver) {
    mutableStateOf<PendingExternalNavigation?>(null)
  }
  var externalDiscardNonce by rememberSaveable { mutableLongStateOf(0L) }
  var isExecutingExternalDiscard by remember { mutableStateOf(false) }

  val updateBackStack: ((MoodYouBackStackState) -> MoodYouBackStackState) -> Unit = { transform ->
    val oldIds = backStackState.entries.map { it.id }.toSet()
    val next = transform(backStackState)
    backStackState = next
    val keptIds = next.entries.map { it.id }.toSet()
    (oldIds - keptIds).forEach { removedId ->
      editorStatuses.remove(removedId)
      routeSaveableStateHolder.removeState("route_$removedId")
      viewModel.clearEditorSaveStatesForEntry(removedId)
    }
  }
  val navigateTo: (MoodYouRoute) -> Unit = { route ->
    fabExpanded = false
    updateBackStack { pushMoodYouRoute(it, route) }
  }
  val navigateBackFrom: (Long) -> Unit = { entryId ->
    updateBackStack { popMoodYouRoute(it, expectedEntryId = entryId) }
  }
  val applyExternalNavigation: (PendingExternalNavigation) -> Unit = { nav ->
    fabExpanded = false
    when (nav) {
      is PendingExternalNavigation.QuickEntry -> {
        updateBackStack {
          pushMoodYouRoute(
            it,
            MoodYouRoute.Editor(
              entryId = null,
              initialDate = LocalDate.now(),
              preselectedMoodId = nav.preselectedMoodId,
              requestNonce = nav.requestNonce,
            ),
          )
        }
      }
      is PendingExternalNavigation.TargetRoute -> {
        val (tab, targetRoute) = resolveExternalTarget(nav.target)
        if (tab != null) currentTab = tab
        updateBackStack { resetMoodYouBackStack(it, targetRoute) }
      }
    }
  }
  val latestApplyExternalNav by rememberUpdatedState(applyExternalNavigation)

  val activeEditorStatus = if (currentRoute is MoodYouRoute.Editor) {
    editorStatuses[currentEntry.id] ?: EditorDraftStatus.UNKNOWN
  } else {
    EditorDraftStatus.CLEAN
  }

  LaunchedEffect(currentEntry.id, activeEditorStatus, pendingExternalNav, isExecutingExternalDiscard) {
    if (pendingExternalNav != null && !isExecutingExternalDiscard) {
      if (currentRoute !is MoodYouRoute.Editor || activeEditorStatus == EditorDraftStatus.CLEAN) {
        val nav = pendingExternalNav
        pendingExternalNav = null
        if (nav != null) applyExternalNavigation(nav)
      }
    }
    if (currentRoute !is MoodYouRoute.Editor) {
      isExecutingExternalDiscard = false
    }
  }

  LaunchedEffect(openQuickEntryTrigger, quickEntryRequestNonce, isReady, lockState) {
    if (openQuickEntryTrigger && isReady && lockState == AppLockState.UNLOCKED) {
      val nav = PendingExternalNavigation.QuickEntry(
        preselectedMoodId = preselectedMoodIdTrigger,
        requestNonce = quickEntryRequestNonce,
      )
      if (currentRoute is MoodYouRoute.Editor) {
        pendingExternalNav = nav
      } else {
        applyExternalNavigation(nav)
      }
      onConsumeQuickEntryTrigger()
    }
  }

  LaunchedEffect(targetRouteTrigger, isReady, lockState) {
    val rawTarget = targetRouteTrigger
    val parsedTarget = ExternalTarget.parse(rawTarget)
    if (!rawTarget.isNullOrBlank() && isReady && lockState == AppLockState.UNLOCKED) {
      if (parsedTarget != null) {
        val nav = PendingExternalNavigation.TargetRoute(parsedTarget)
        if (currentRoute is MoodYouRoute.Editor) {
          pendingExternalNav = nav
        } else {
          applyExternalNavigation(nav)
        }
      } else {
        Log.w("MoodYouApp", "Ignoring unknown external target: $rawTarget")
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
    // EntryEditorScreen registers its own BackHandler to guard unsaved drafts.
    when {
      currentRoute is MoodYouRoute.MainTabs && fabExpanded -> BackHandler { fabExpanded = false }
      currentRoute !is MoodYouRoute.MainTabs && currentRoute !is MoodYouRoute.Editor -> {
        BackHandler { navigateBackFrom(currentEntry.id) }
      }
    }

    Box(modifier = Modifier.fillMaxSize()) {
    AnimatedContent(
      targetState = currentEntry,
      contentKey = { it.id },
      transitionSpec = {
        if (targetState.id > initialState.id) {
          (fadeIn(effectsSpec) + scaleIn(initialScale = 0.96f, animationSpec = spatialSpec)) togetherWith
            fadeOut(effectsSpec)
        } else {
          fadeIn(effectsSpec) togetherWith
            (fadeOut(effectsSpec) + scaleOut(targetScale = 0.96f, animationSpec = spatialSpec))
        }
      },
      label = "rootNavigation",
    ) { entry ->
      routeSaveableStateHolder.SaveableStateProvider("route_${entry.id}") {
      when (val route = entry.route) {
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
                      navigateTo(MoodYouRoute.Editor(entryId = null, initialDate = LocalDate.now()))
                    },
                    icon = { Icon(Icons.Rounded.Today, contentDescription = null) },
                    text = { Text("今日を記録") },
                  )
                  FloatingActionButtonMenuItem(
                    onClick = {
                      navigateTo(
                        MoodYouRoute.Editor(
                          entryId = null,
                          initialDate = LocalDate.now().minusDays(1),
                        )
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
                  onSearchClick = { navigateTo(MoodYouRoute.Search()) },
                  onEntryClick = { id -> navigateTo(MoodYouRoute.Editor(entryId = id)) },
                  onToggleFavorite = { item ->
                    viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
                  },
                  onDeleteEntry = viewModel::deleteEntry,
                  onCreateTodayEntry = {
                    navigateTo(MoodYouRoute.Editor(entryId = null, initialDate = LocalDate.now()))
                  },
                  bottomContentPadding = innerPadding,
                  scalesById = scalesById,
                  voiceMemoController = viewModel.voiceMemoController,
                  memoriesSnapshot = memoriesSnapshot,
                  onOpenMemories = { navigateTo(MoodYouRoute.Memories) },
                )

                MainTab.STATS -> StatsScreen(
                  yearMonth = selectedMonth,
                  monthEntries = monthEntries,
                  allLoggedDates = loggedDates,
                  moods = activeMoods,
                  onPreviousMonth = viewModel::previousMonth,
                  onNextMonth = viewModel::nextMonth,
                  onSearchClick = { navigateTo(MoodYouRoute.Search()) },
                  onCreateEntryForDate = { date ->
                    navigateTo(MoodYouRoute.Editor(entryId = null, initialDate = date))
                  },
                  onActivityClick = { activityId ->
                    navigateTo(MoodYouRoute.Search(initialActivityId = activityId))
                  },
                  bottomContentPadding = innerPadding,
                  scales = activeScales,
                  startOfWeek = preferences.startOfWeek,
                  onOpenReports = { navigateTo(MoodYouRoute.Reports) },
                  onOpenYearInPixels = { navigateTo(MoodYouRoute.YearInPixels) },
                  achievementsSummary = achievementsSummary,
                  onOpenAchievements = { navigateTo(MoodYouRoute.Achievements) },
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
                    navigateTo(
                      MoodYouRoute.Editor(
                        entryId = null,
                        initialDate = LocalDate.now(),
                        preselectedActivityIds = setOf(goal.activityId),
                      )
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
                  onSearchClick = { navigateTo(MoodYouRoute.Search()) },
                  onCreateEntryForDate = { date ->
                    navigateTo(MoodYouRoute.Editor(entryId = null, initialDate = date))
                  },
                  onEditEntry = { id -> navigateTo(MoodYouRoute.Editor(entryId = id)) },
                  bottomContentPadding = innerPadding,
                  onOpenYearInPixels = { navigateTo(MoodYouRoute.YearInPixels) },
                  milestones = milestones,
                  onOpenMilestones = { navigateTo(MoodYouRoute.Milestones) },
                )

                MainTab.MORE -> MoreScreen(
                  preferences = preferences,
                  enabledReminderCount = reminders.count { it.isEnabled },
                  onOpenEditMoods = { navigateTo(MoodYouRoute.EditMoods) },
                  onOpenEditActivities = { navigateTo(MoodYouRoute.EditActivities) },
                  onOpenReminders = { navigateTo(MoodYouRoute.Reminders) },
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
                  onOpenEditScales = { navigateTo(MoodYouRoute.EditScales) },
                  onOpenTemplates = { navigateTo(MoodYouRoute.WritingTemplates) },
                  onOpenPhotoGallery = { navigateTo(MoodYouRoute.PhotoGallery) },
                  onOpenReports = { navigateTo(MoodYouRoute.Reports) },
                  onOpenYearInPixels = { navigateTo(MoodYouRoute.YearInPixels) },
                  onAmoledDarkChange = viewModel::setAmoledDark,
                  onSaveCustomPaletteHexes = viewModel::setCustomPaletteHexes,
                  onOpenMemories = { navigateTo(MoodYouRoute.Memories) },
                  onOpenMilestones = { navigateTo(MoodYouRoute.Milestones) },
                  onOpenAchievements = { navigateTo(MoodYouRoute.Achievements) },
                  onOpenWidgets = { navigateTo(MoodYouRoute.Widgets) },
                  onOpenDaylioImport = { navigateTo(MoodYouRoute.DaylioImport) },
                  onOpenPdfExport = { navigateTo(MoodYouRoute.PdfExport()) },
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

        is MoodYouRoute.Editor -> {
          val editorSessionKey = remember(
            entry.id,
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
                stackEntryId = entry.id,
              )
            )
          }
          val editorControl = remember(entry.id, externalDiscardNonce) {
            EditorExternalControl(
              discardNonce = externalDiscardNonce,
              onStatusChanged = { status ->
                if (backStackState.entries.any { it.id == entry.id } && editorStatuses[entry.id] != status) {
                  editorStatuses[entry.id] = status
                }
              },
              onDiscardResult = { applied ->
                isExecutingExternalDiscard = false
                if (applied) {
                  val nav = pendingExternalNav
                  pendingExternalNav = null
                  if (nav != null) latestApplyExternalNav(nav)
                }
              },
            )
          }
          EntryEditorScreen(
            entryId = route.entryId,
            initialDate = route.initialDate,
            askAfterMidnight = preferences.askAfterMidnight,
            moods = activeMoods,
            activityGroups = activeGroups,
            activities = activeActivities,
            loadExisting = viewModel::getEntryForEdit,
            onToggleGroupCollapsed = viewModel::toggleGroupCollapsed,
            onQuickAddActivity = viewModel::addActivity,
            onSubmitSave = viewModel::submitEntrySave,
            onBack = { navigateBackFrom(entry.id) },
            preselectedActivityIds = route.preselectedActivityIds,
            preselectedMoodId = route.preselectedMoodId,
            requestNonce = route.requestNonce,
            stackEntryId = entry.id,
            scales = activeScales,
            templates = writingTemplates,
            voiceMemoController = viewModel.voiceMemoController,
            saveState = editorSaveStates[editorSessionKey] ?: EditorSaveState.IDLE,
            onConsumeSaveState = viewModel::clearEditorSaveState,
            onDeleteDraftMedia = viewModel::deleteDraftMediaPaths,
            externalControl = editorControl,
          )
        }

        is MoodYouRoute.Search -> SearchScreen(
          allEntries = allEntries,
          moods = activeMoods,
          activities = activeActivities,
          initialActivityId = route.initialActivityId,
          onEntryClick = { id -> navigateTo(MoodYouRoute.Editor(entryId = id)) },
          onToggleFavorite = { item ->
            viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
          },
          onDeleteEntry = viewModel::deleteEntry,
          onBack = { navigateBackFrom(entry.id) },
          scalesById = scalesById,
          voiceMemoController = viewModel.voiceMemoController,
        )

        MoodYouRoute.EditMoods -> EditMoodsScreen(
          moods = allMoods,
          onAddMood = viewModel::addCustomMood,
          onRenameMood = viewModel::renameMood,
          onSetArchived = viewModel::setMoodArchived,
          onBack = { navigateBackFrom(entry.id) },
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
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.EditScales -> EditScalesScreen(
          scales = allScales,
          onAddPreset = viewModel::addPresetScale,
          onAddCustom = viewModel::addScale,
          onSetArchived = viewModel::setScaleArchived,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.WritingTemplates -> WritingTemplatesScreen(
          templates = writingTemplates,
          onAddTemplate = viewModel::addWritingTemplate,
          onUpdateTemplate = viewModel::updateWritingTemplate,
          onDeleteTemplate = viewModel::deleteWritingTemplate,
          onRestoreDefaults = viewModel::restoreBuiltinTemplates,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.PhotoGallery -> PhotoGalleryScreen(
          photos = allPhotos,
          onOpenEntry = { entryId -> navigateTo(MoodYouRoute.Editor(entryId = entryId)) },
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Reports -> ReportsScreen(
          allEntries = allEntries,
          moods = activeMoods,
          startOfWeek = preferences.startOfWeek,
          onBack = { navigateBackFrom(entry.id) },
          onOpenPdfExport = { start, end, label ->
            navigateTo(
              MoodYouRoute.PdfExport(
                initialStartDate = start,
                initialEndDate = end,
                initialPeriodLabel = label,
              )
            )
          },
        )

        MoodYouRoute.YearInPixels -> YearInPixelsScreen(
          allEntries = allEntries,
          moods = activeMoods,
          onEditEntry = { id -> navigateTo(MoodYouRoute.Editor(entryId = id)) },
          onCreateEntryForDate = { date ->
            navigateTo(MoodYouRoute.Editor(entryId = null, initialDate = date))
          },
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Reminders -> RemindersScreen(
          reminders = reminders,
          onSaveReminder = { reminder -> viewModel.saveReminder(context, reminder) },
          onToggleReminder = { reminder, enabled -> viewModel.toggleReminder(context, reminder, enabled) },
          onDeleteReminder = { id -> viewModel.deleteReminder(context, id) },
          onSendTestNotification = { message -> viewModel.sendTestReminderNotification(context, message) },
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Milestones -> MilestonesScreen(
          milestones = milestones,
          onSaveMilestone = viewModel::saveMilestone,
          onDeleteMilestone = viewModel::deleteMilestone,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Memories -> MemoriesScreen(
          snapshot = memoriesSnapshot,
          excludedMoodGroups = preferences.excludedMemoryMoodGroups,
          memoriesNotificationEnabled = preferences.memoriesNotificationEnabled,
          scalesById = scalesById,
          voiceMemoController = viewModel.voiceMemoController,
          onExcludedGroupsChange = viewModel::setExcludedMemoryMoodGroups,
          onNotificationEnabledChange = viewModel::setMemoriesNotificationEnabled,
          onEntryClick = { id -> navigateTo(MoodYouRoute.Editor(entryId = id)) },
          onToggleFavorite = { item ->
            viewModel.toggleFavorite(item.entry.id, !item.entry.isFavorite)
          },
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Achievements -> AchievementsScreen(
          summary = achievementsSummary,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Widgets -> WidgetsScreen(
          widgetQuickLogInstant = preferences.widgetQuickLogInstant,
          onQuickLogInstantChange = viewModel::setWidgetQuickLogInstant,
          onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
          onBack = { navigateBackFrom(entry.id) },
        )

        is MoodYouRoute.PdfExport -> PdfExportScreen(
          allEntries = allEntries,
          initialStartDate = route.initialStartDate,
          initialEndDate = route.initialEndDate,
          initialPeriodLabel = route.initialPeriodLabel,
          onExportPdfStream = viewModel::exportPdfToStream,
          onPreparePdfShare = { opts -> viewModel.preparePdfShareUri(context, opts) },
          onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.DaylioImport -> DaylioImportScreen(
          onPreviewImport = viewModel::previewDaylioImport,
          onExecuteMergeImport = viewModel::executeDaylioMergeImport,
          onShowMessage = { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } },
          onBack = { navigateBackFrom(entry.id) },
        )
      }
      }
    }

    if (pendingExternalNav != null &&
      !isExecutingExternalDiscard &&
      currentRoute is MoodYouRoute.Editor &&
      activeEditorStatus == EditorDraftStatus.DIRTY
    ) {
      AlertDialog(
        onDismissRequest = { pendingExternalNav = null },
        title = { Text("未保存の変更があります") },
        text = { Text("保存されていない編集内容を破棄して移動しますか？") },
        confirmButton = {
          TextButton(
            onClick = {
              if (!isExecutingExternalDiscard) {
                isExecutingExternalDiscard = true
                externalDiscardNonce++
              }
            }
          ) { Text("破棄して移動", color = MaterialTheme.colorScheme.error) }
        },
        dismissButton = {
          TextButton(onClick = { pendingExternalNav = null }) { Text("編集を続ける") }
        },
      )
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
              navigateTo(MoodYouRoute.Editor(entryId = null, initialDate = picked))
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
