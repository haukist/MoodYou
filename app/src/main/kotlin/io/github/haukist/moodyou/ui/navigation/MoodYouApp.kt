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
import androidx.compose.runtime.Immutable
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
import androidx.compose.runtime.snapshotFlow
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import io.github.haukist.moodyou.domain.AppLockState
import io.github.haukist.moodyou.ui.MoodYouViewModel
import io.github.haukist.moodyou.ui.components.PinEntryOutcome
import io.github.haukist.moodyou.ui.components.PinLockActions
import io.github.haukist.moodyou.ui.components.PinLockScreen
import io.github.haukist.moodyou.ui.components.toPinEntryOutcome
import io.github.haukist.moodyou.ui.screens.editor.EditorDraftStatus
import io.github.haukist.moodyou.ui.screens.editor.EditorExternalControl
import io.github.haukist.moodyou.ui.screens.more.DaylioImportScreen
import io.github.haukist.moodyou.ui.screens.widgets.WidgetsScreen
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.drop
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
    /**
     * Set for quick entries opened from a widget or notification: a successful save resets to the
     * Entries tab, whatever screen was open underneath. Cancelling still returns to that screen.
     * An external request that arrived while saving is still applied afterwards (latest wins).
     */
    val showEntriesAfterSave: Boolean = false,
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
  isBiometricAvailable: () -> Boolean = { true },
  preselectedMoodIdTrigger: Long? = null,
  preselectedActivityIdTrigger: Long? = null,
  quickEntryRequestNonce: Long = 0L,
  targetRouteTrigger: String? = null,
  onConsumeTargetRouteTrigger: () -> Unit = {},
) {
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  val showSnackbarMessage: (String) -> Unit = remember(scope, snackbarHostState) {
    { msg -> scope.launch { snackbarHostState.showSnackbar(msg) } }
  }

  val isReady by viewModel.isReady.collectAsStateWithLifecycle()
  val lockState by viewModel.lockState.collectAsStateWithLifecycle()
  val preferences by viewModel.preferences.collectAsStateWithLifecycle()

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
    val oldEntries = backStackState.entries
    val next = transform(backStackState)
    backStackState = next
    val keptIds = next.entries.map { it.id }.toSet()
    oldEntries.filter { it.id !in keptIds }.forEach { removed ->
      editorStatuses.remove(removed.id)
      routeSaveableStateHolder.removeState("route_${removed.id}")
      viewModel.clearEditorSaveStatesForEntry(removed.id)
      if (removed.route is MoodYouRoute.DaylioImport) {
        viewModel.clearDaylioPreview()
      }
    }
  }
  val navigateTo: (MoodYouRoute) -> Unit = remember(viewModel, routeSaveableStateHolder) {
    { route ->
      fabExpanded = false
      updateBackStack { pushMoodYouRoute(it, route) }
    }
  }
  val hostCallbacks = remember(navigateTo, showSnackbarMessage) {
    HostCallbacks(onNavigate = navigateTo, onShowMessage = showSnackbarMessage)
  }
  val navigateBackFrom: (Long) -> Unit = { entryId ->
    updateBackStack { popMoodYouRoute(it, expectedEntryId = entryId) }
  }
  val exitEditorAfterSave: (Long) -> Unit = { entryId ->
    val exit = exitAfterEditorSave(backStackState, editorEntryId = entryId)
    if (exit.selectEntriesTab) {
      fabExpanded = false
      currentTab = MainTab.ENTRIES
    }
    updateBackStack { exit.backStack }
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
              preselectedActivityIds = nav.preselectedActivityIds,
              requestNonce = nav.requestNonce,
              showEntriesAfterSave = true,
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
  val latestOnConsumeQuickEntryTrigger by rememberUpdatedState(onConsumeQuickEntryTrigger)
  val latestOnConsumeTargetRouteTrigger by rememberUpdatedState(onConsumeTargetRouteTrigger)
  val latestOnRequestBiometricPrompt by rememberUpdatedState(onRequestBiometricPrompt)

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
        if (nav != null) latestApplyExternalNav(nav)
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
        preselectedActivityIds = setOfNotNull(preselectedActivityIdTrigger),
      )
      if (currentRoute is MoodYouRoute.Editor) {
        pendingExternalNav = nav
      } else {
        latestApplyExternalNav(nav)
      }
      latestOnConsumeQuickEntryTrigger()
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
          latestApplyExternalNav(nav)
        }
      } else {
        Log.w("MoodYouApp", "Ignoring unknown external target: $rawTarget")
      }
      latestOnConsumeTargetRouteTrigger()
    }
  }

  val latestIsBiometricAvailable by rememberUpdatedState(isBiometricAvailable)
  var biometricAvailable by remember { mutableStateOf(isBiometricAvailable()) }
  val biometricUsable = preferences.biometricEnabled && biometricAvailable
  // Availability is re-read on every start because biometrics can be enrolled or removed while the
  // app is in the background. The automatic prompt runs once per lock (a ViewModel epoch that is
  // bumped each time the app locks in the background): returning to a locked app prompts again,
  // while a rotation, which recreates this composition without re-locking, does not.
  LifecycleStartEffect(lockState, preferences.biometricEnabled) {
    biometricAvailable = latestIsBiometricAvailable()
    val canAutoPrompt = preferences.biometricEnabled && biometricAvailable
    if (lockState == AppLockState.LOCKED && canAutoPrompt && viewModel.consumeBiometricAutoPrompt()) {
      latestOnRequestBiometricPrompt()
    }
    onStopOrDispose { }
  }

  LaunchedEffect(lockState, preferences.recoveredFromCorruption) {
    if (lockState == AppLockState.UNLOCKED && preferences.recoveredFromCorruption) {
      snackbarHostState.showSnackbar("設定の破損を検出し初期化しました。PINや自動バックアップ設定をご確認ください。")
      viewModel.acknowledgeCorruptionRecovery()
    }
  }

  // Stop voice memo playback when the visible screen (route entry or main tab) changes or the app
  // locks. drop(1) skips the initial emission so configuration changes do not interrupt playback.
  LaunchedEffect(viewModel) {
    snapshotFlow {
      Triple(backStackState.entries.lastOrNull()?.id, currentTab, lockState == AppLockState.UNLOCKED)
    }
      .drop(1)
      .collect { viewModel.voiceMemoController.stopPlayback() }
  }

  val lifecycleOwner = LocalLifecycleOwner.current
  LaunchedEffect(viewModel, lifecycleOwner, lockState) {
    if (lockState == AppLockState.UNLOCKED) {
      lifecycleOwner.repeatOnLifecycle(Lifecycle.State.STARTED) {
        viewModel.userMessages.collect { message ->
          snackbarHostState.showSnackbar(message)
        }
      }
    }
  }

  val effectsSpec = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
  val spatialSpec = MaterialTheme.motionScheme.fastSpatialSpec<Float>()

  AppLockGate(
    lockState = lockState,
    lockoutDeadlineFlow = viewModel.pinLockoutDeadlineElapsedMillis,
    callbacks = AppLockCallbacks(
      onBiometricClick = if (biometricUsable) onRequestBiometricPrompt else null,
      onPinEntered = { pin -> viewModel.verifyAndUnlockPin(pin).toPinEntryOutcome() },
      onRetryInit = viewModel::retryInitialization,
      lockStatusErrorFlow = viewModel.lockStatusError,
    ),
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
                MainTab.ENTRIES -> EntriesTabHost(
                  viewModel = viewModel,
                  bottomContentPadding = innerPadding,
                  onNavigate = navigateTo,
                )

                MainTab.STATS -> StatsTabHost(
                  viewModel = viewModel,
                  startOfWeek = preferences.startOfWeek,
                  bottomContentPadding = innerPadding,
                  onNavigate = navigateTo,
                )

                MainTab.GOALS -> GoalsTabHost(
                  viewModel = viewModel,
                  startOfWeek = preferences.startOfWeek,
                  bottomContentPadding = innerPadding,
                  onQuickLogGoal = { goal ->
                    scope.launch {
                      runCatching { viewModel.quickLogGoalToday(goal) }
                        .onSuccess { showSnackbarMessage("「${goal.title}」を達成記録しました") }
                        .onFailure { showSnackbarMessage("記録に失敗しました") }
                    }
                  },
                  callbacks = hostCallbacks,
                )

                MainTab.CALENDAR -> CalendarTabHost(
                  viewModel = viewModel,
                  startOfWeek = preferences.startOfWeek,
                  bottomContentPadding = innerPadding,
                  onNavigate = navigateTo,
                )

                MainTab.MORE -> MoreTabHost(
                  viewModel = viewModel,
                  preferences = preferences,
                  bottomContentPadding = innerPadding,
                  callbacks = hostCallbacks,
                )
              }
            }
          }
        }

        is MoodYouRoute.Editor -> {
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
          EditorRouteHost(
            viewModel = viewModel,
            route = route,
            stackEntryId = entry.id,
            askAfterMidnight = preferences.askAfterMidnight,
            externalControl = editorControl,
            onBack = { navigateBackFrom(entry.id) },
            onSaved = { exitEditorAfterSave(entry.id) },
          )
        }

        is MoodYouRoute.Search -> SearchRouteHost(
          viewModel = viewModel,
          route = route,
          onNavigate = navigateTo,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.EditMoods -> EditMoodsRouteHost(
          viewModel = viewModel,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.EditActivities -> EditActivitiesRouteHost(
          viewModel = viewModel,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.EditScales -> EditScalesRouteHost(
          viewModel = viewModel,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.WritingTemplates -> WritingTemplatesRouteHost(
          viewModel = viewModel,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.PhotoGallery -> PhotoGalleryRouteHost(
          viewModel = viewModel,
          onNavigate = navigateTo,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Reports -> ReportsRouteHost(
          viewModel = viewModel,
          startOfWeek = preferences.startOfWeek,
          onNavigate = navigateTo,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.YearInPixels -> YearInPixelsRouteHost(
          viewModel = viewModel,
          onNavigate = navigateTo,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Reminders -> RemindersRouteHost(
          viewModel = viewModel,
          onShowMessage = showSnackbarMessage,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Milestones -> MilestonesRouteHost(
          viewModel = viewModel,
          onShowMessage = showSnackbarMessage,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Memories -> MemoriesRouteHost(
          viewModel = viewModel,
          excludedMoodGroups = preferences.excludedMemoryMoodGroups,
          memoriesNotificationEnabled = preferences.memoriesNotificationEnabled,
          onNavigate = navigateTo,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Achievements -> AchievementsRouteHost(
          viewModel = viewModel,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.Widgets -> WidgetsScreen(
          onShowMessage = showSnackbarMessage,
          onBack = { navigateBackFrom(entry.id) },
        )

        is MoodYouRoute.PdfExport -> PdfExportRouteHost(
          viewModel = viewModel,
          route = route,
          onShowMessage = showSnackbarMessage,
          onBack = { navigateBackFrom(entry.id) },
        )

        MoodYouRoute.DaylioImport -> {
          val daylioPreview by viewModel.daylioPreview.collectAsStateWithLifecycle()
          val isDaylioImporting by viewModel.isDaylioImporting.collectAsStateWithLifecycle()
          DaylioImportScreen(
            preview = daylioPreview,
            isImporting = isDaylioImporting,
            onPreviewImport = viewModel::previewDaylioImport,
            onClearPreview = viewModel::clearDaylioPreview,
            onExecuteMergeImport = viewModel::executeDaylioMergeImport,
            onShowMessage = showSnackbarMessage,
            onBack = { navigateBackFrom(entry.id) },
          )
        }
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

@Immutable
private data class AppLockCallbacks(
  val onBiometricClick: (() -> Unit)?,
  val onPinEntered: suspend (String) -> PinEntryOutcome,
  val onRetryInit: () -> Unit,
  val lockStatusErrorFlow: StateFlow<String?>,
)

@Immutable
private data class LockStatusActions(
  val primaryLabel: String,
  val onPrimary: () -> Unit,
  val secondaryLabel: String? = null,
  val onSecondary: (() -> Unit)? = null,
)

@Composable
private fun AppLockGate(
  lockState: AppLockState,
  lockoutDeadlineFlow: StateFlow<Long>,
  callbacks: AppLockCallbacks,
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
      val lockoutDeadlineElapsedMs by lockoutDeadlineFlow.collectAsStateWithLifecycle()
      PinLockScreen(
        actions = PinLockActions(
          onPinEntered = callbacks.onPinEntered,
          onBiometricClick = callbacks.onBiometricClick,
        ),
        lockoutDeadlineElapsedMs = lockoutDeadlineElapsedMs,
      )
    }
    AppLockState.ERROR -> {
      LockStatusScreen(
        title = "データの読み込みに失敗しました",
        body = null,
        errorDetailFlow = callbacks.lockStatusErrorFlow,
        actions = LockStatusActions(
          primaryLabel = "再試行",
          onPrimary = callbacks.onRetryInit,
        ),
      )
    }
    AppLockState.CREDENTIALS_CORRUPTED -> {
      val onBiometric = callbacks.onBiometricClick
      val body = if (onBiometric != null) {
        "セキュリティ保護のためロックを維持しています。生体認証でPINをリセットできます。"
      } else {
        "セキュリティ保護のためロックを維持しています。再確認で解消しない場合は、端末の設定からアプリデータを消去してください（消去すると端末内のデータは初期化されます）。"
      }
      val actions = if (onBiometric != null) {
        LockStatusActions(
          primaryLabel = "生体認証でPINをリセット",
          onPrimary = onBiometric,
          secondaryLabel = "再確認",
          onSecondary = callbacks.onRetryInit,
        )
      } else {
        LockStatusActions(
          primaryLabel = "再確認",
          onPrimary = callbacks.onRetryInit,
        )
      }
      LockStatusScreen(
        title = "PIN設定に不整合が検出されました",
        body = body,
        errorDetailFlow = callbacks.lockStatusErrorFlow,
        actions = actions,
      )
    }
    AppLockState.UNLOCKED -> {
      saveableStateHolder.SaveableStateProvider("main") {
        content()
      }
    }
  }
}

@Composable
private fun LockStatusScreen(
  title: String,
  body: String?,
  errorDetailFlow: StateFlow<String?>,
  actions: LockStatusActions,
) {
  val errorDetail by errorDetailFlow.collectAsStateWithLifecycle()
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
        text = title,
        style = MaterialTheme.typography.titleMedium,
      )
      if (body != null) {
        Spacer(Modifier.height(8.dp))
        Text(
          text = body,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      val errorMsg = errorDetail
      if (!errorMsg.isNullOrBlank()) {
        Spacer(Modifier.height(10.dp))
        Text(
          text = errorMsg,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.error,
        )
      }
      Spacer(Modifier.height(16.dp))
      Button(onClick = actions.onPrimary) {
        Text(actions.primaryLabel)
      }
      val secondaryLabel = actions.secondaryLabel
      val onSecondary = actions.onSecondary
      if (secondaryLabel != null && onSecondary != null) {
        Spacer(Modifier.height(8.dp))
        TextButton(onClick = onSecondary) {
          Text(secondaryLabel)
        }
      }
    }
  }
}
