package io.github.haukist.moodyou.ui.screens.editor

import android.Manifest
import android.content.pm.PackageManager
import android.util.Log
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalActivity
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.ExpandLess
import androidx.compose.material.icons.rounded.ExpandMore
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatStrikethrough
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Schedule
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderState
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.data.media.VoiceMemoController
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MarkdownFormatter
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.FullScreenPhotoDialog
import io.github.haukist.moodyou.ui.components.LocalPhotoImage
import io.github.haukist.moodyou.ui.components.MoodBadge
import io.github.haukist.moodyou.ui.components.VoiceMemoPlayerBar
import io.github.haukist.moodyou.ui.components.rememberExternalFlowLauncher
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneOffset
import kotlin.math.abs
import kotlin.math.roundToInt

private const val TAG = "EntryEditorScreen"

@OptIn(
  ExperimentalMaterial3Api::class,
  ExperimentalMaterial3ExpressiveApi::class,
  ExperimentalLayoutApi::class,
)
@Composable
fun EntryEditorScreen(
  entryId: Long?,
  initialDate: LocalDate,
  askAfterMidnight: Boolean,
  moods: List<MoodEntity>,
  activityGroups: List<ActivityGroupEntity>,
  activities: List<ActivityEntity>,
  loadExisting: suspend (Long) -> EntryWithDetails?,
  onToggleGroupCollapsed: (Long, Boolean) -> Unit,
  onQuickAddActivity: (Long, String, String) -> Unit,
  onSubmitSave: (sessionKey: String, request: EntrySaveRequest) -> Unit,
  onBack: () -> Unit,
  /** Leaves the editor after a successful save; defaults to the same exit as [onBack]. */
  onSaved: () -> Unit = onBack,
  preselectedActivityIds: Set<Long> = emptySet(),
  preselectedMoodId: Long? = null,
  requestNonce: Long = 0L,
  stackEntryId: Long = 0L,
  scales: List<ScaleEntity> = emptyList(),
  templates: List<WritingTemplateEntity> = emptyList(),
  voiceMemoController: VoiceMemoController? = null,
  saveState: EditorSaveState = EditorSaveState.IDLE,
  onConsumeSaveState: (sessionKey: String) -> Unit = {},
  onDeleteDraftMedia: (Collection<String>) -> Unit = {},
  externalControl: EditorExternalControl = EditorExternalControl(),
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  val palette = LocalMoodPalette.current
  val editingEntryId = entryId?.takeIf { it > 0L }
  val isEditing = editingEntryId != null
  val sessionKey = remember(stackEntryId, entryId, initialDate, preselectedActivityIds, preselectedMoodId, requestNonce) {
    buildEditorSessionKey(
      EditorSessionParams(
        entryId = entryId,
        initialDate = initialDate,
        preselectedActivityIds = preselectedActivityIds,
        preselectedMoodId = preselectedMoodId,
        requestNonce = requestNonce,
        stackEntryId = stackEntryId,
      )
    )
  }
  val latestLoadExisting by rememberUpdatedState(loadExisting)
  val latestOnStatusChanged by rememberUpdatedState(externalControl.onStatusChanged)
  val latestOnDiscardResult by rememberUpdatedState(externalControl.onDiscardResult)
  val latestOnConsumeSaveState by rememberUpdatedState(onConsumeSaveState)
  val latestOnDeleteDraftMedia by rememberUpdatedState(onDeleteDraftMedia)
  val latestOnBack by rememberUpdatedState(onBack)
  val latestOnSaved by rememberUpdatedState(onSaved)
  val initialExternalDiscardNonce = remember(sessionKey) { externalControl.discardNonce }
  var lastHandledDiscardNonce by remember(sessionKey) {
    mutableLongStateOf(initialExternalDiscardNonce)
  }

  val nowTime = remember(sessionKey) { LocalTime.now() }
  var logicalDate by rememberSaveable(sessionKey, stateSaver = LocalDateSaver) {
    mutableStateOf(initialDate)
  }
  var hour by rememberSaveable(sessionKey) { mutableIntStateOf(nowTime.hour) }
  var minute by rememberSaveable(sessionKey) { mutableIntStateOf(nowTime.minute) }
  var selectedMoodId by rememberSaveable(sessionKey) { mutableStateOf(preselectedMoodId) }
  var selectedActivityIds by rememberSaveable(sessionKey, stateSaver = LongSetSaver) {
    mutableStateOf(preselectedActivityIds)
  }
  var scaleValues by rememberSaveable(sessionKey, stateSaver = LongIntMapSaver) {
    mutableStateOf(emptyMap())
  }
  var attachedPhotos by rememberSaveable(sessionKey, stateSaver = EntryPhotoListSaver) {
    mutableStateOf(emptyList())
  }
  var attachedVoiceMemos by rememberSaveable(sessionKey, stateSaver = EntryVoiceMemoListSaver) {
    mutableStateOf(emptyList())
  }
  var newlyCreatedMediaPaths by rememberSaveable(sessionKey, stateSaver = StringListSaver) {
    mutableStateOf(emptyList())
  }
  var isRecordingAudio by remember(sessionKey) { mutableStateOf(false) }
  var noteTitle by rememberSaveable(sessionKey) { mutableStateOf("") }
  var noteText by rememberSaveable(sessionKey) { mutableStateOf("") }
  var isFavorite by rememberSaveable(sessionKey) { mutableStateOf(false) }
  var hasLoadedExisting by rememberSaveable(sessionKey) { mutableStateOf(!isEditing) }
  var loadState by rememberSaveable(sessionKey) {
    mutableStateOf(if (isEditing) EditorLoadState.LOADING else EditorLoadState.READY)
  }
  var initialSnapshot by rememberSaveable(sessionKey, stateSaver = EditorDraftSnapshotSaver) {
    mutableStateOf(
      if (isEditing) {
        null
      } else {
        EditorDraft(
          logicalDate = initialDate,
          hour = hour,
          minute = minute,
          moodId = preselectedMoodId,
          activityIds = preselectedActivityIds,
          scaleValues = emptyMap(),
          photos = emptyList(),
          voiceMemos = emptyList(),
          noteTitle = "",
          noteText = "",
          isFavorite = false,
        ).toSnapshot()
      }
    )
  }
  var showAfterMidnightBanner by rememberSaveable(sessionKey) {
    mutableStateOf(
      !isEditing &&
        askAfterMidnight &&
        initialDate == LocalDate.now() &&
        LogicalDateHelper.isAfterMidnightWindow(nowTime)
    )
  }

  var showDatePicker by remember { mutableStateOf(false) }
  var showTimePicker by remember { mutableStateOf(false) }
  var showTemplatePicker by remember { mutableStateOf(false) }
  var pendingTemplateConfirm by remember { mutableStateOf<WritingTemplateEntity?>(null) }
  var previewPhotoPath by remember { mutableStateOf<String?>(null) }
  var quickAddGroup by remember { mutableStateOf<ActivityGroupEntity?>(null) }
  var showDiscardConfirm by rememberSaveable(sessionKey) { mutableStateOf(false) }
  var isImportingPhotos by remember(sessionKey) { mutableStateOf(false) }
  var importJob by remember(sessionKey) { mutableStateOf<Job?>(null) }
  var recordingStartJob by remember(sessionKey) { mutableStateOf<Job?>(null) }
  var loadAttempt by remember(sessionKey) { mutableIntStateOf(0) }
  var isDiscarding by remember(sessionKey) { mutableStateOf(false) }
  var hasExited by rememberSaveable(sessionKey) { mutableStateOf(false) }
  val isSaving = saveState == EditorSaveState.SAVING || saveState == EditorSaveState.SUCCEEDED

  val canEditContent = !isSaving &&
    !hasExited &&
    !isDiscarding &&
    !isImportingPhotos &&
    loadState == EditorLoadState.READY

  val currentDraft: () -> EditorDraft = {
    EditorDraft(
      logicalDate = logicalDate,
      hour = hour,
      minute = minute,
      moodId = selectedMoodId,
      activityIds = selectedActivityIds,
      scaleValues = scaleValues,
      photos = attachedPhotos,
      voiceMemos = attachedVoiceMemos,
      noteTitle = noteTitle,
      noteText = noteText,
      isFavorite = isFavorite,
    )
  }

  val finishActiveRecording: () -> Unit = {
    if (isRecordingAudio && voiceMemoController != null) {
      voiceMemoController.stopRecording(discard = false)?.let { (relPath, dur) ->
        attachedVoiceMemos = attachedVoiceMemos + EntryVoiceMemoEntity(
          entryId = editingEntryId ?: 0L,
          relativePath = relPath,
          durationMs = dur,
          createdAt = System.currentTimeMillis(),
        )
        newlyCreatedMediaPaths = newlyCreatedMediaPaths + relPath
      }
      isRecordingAudio = false
    }
  }

  // A recording that hit the length limit has already stopped: attach it like a manual stop.
  val latestFinishActiveRecording by rememberUpdatedState(finishActiveRecording)
  LaunchedEffect(voiceMemoController) {
    val controller = voiceMemoController ?: return@LaunchedEffect
    // drop(1): the controller outlives this screen, so ignore the count it already had.
    controller.recordingAutoStopCount.drop(1).collect {
      if (isRecordingAudio) {
        latestFinishActiveRecording()
        // Not awaited here so a showing snackbar never delays handling the next event.
        launch {
          snackbarHostState.showSnackbar("録音は最長${controller.maxRecordingMs / 60_000}分のため自動で停止しました")
        }
      }
    }
  }

  // MediaRecorder setup runs off the main thread; guard against overlapping start requests.
  val beginRecording: () -> Unit = beginRecording@{
    val controller = voiceMemoController ?: return@beginRecording
    if (isRecordingAudio || recordingStartJob?.isActive == true) return@beginRecording
    recordingStartJob = scope.launch {
      val started = try {
        controller.startRecording() != null
      } finally {
        // Re-enable the record button before the (suspending) failure snackbar is shown.
        recordingStartJob = null
      }
      if (started) {
        isRecordingAudio = true
      } else {
        snackbarHostState.showSnackbar("録音を開始できませんでした")
      }
    }
  }

  val deleteIfNewlyCreated: (String) -> Unit = { relativePath ->
    if (relativePath in newlyCreatedMediaPaths) {
      newlyCreatedMediaPaths = newlyCreatedMediaPaths - relativePath
      latestOnDeleteDraftMedia(listOf(relativePath))
    }
  }

  suspend fun performDiscard(): Boolean {
    return try {
      importJob?.cancelAndJoin()
      recordingStartJob?.cancelAndJoin()
      if (isRecordingAudio) {
        voiceMemoController?.stopRecording(discard = true)
        isRecordingAudio = false
      }
      voiceMemoController?.stopPlayback()
      val paths = newlyCreatedMediaPaths.toSet()
      if (paths.isNotEmpty()) {
        withContext(NonCancellable + Dispatchers.IO) {
          paths.forEach { MediaStorageHelper.deleteRelativeFile(context, it) }
        }
      }
      attachedPhotos = attachedPhotos.filterNot { it.relativePath in paths }
      attachedVoiceMemos = attachedVoiceMemos.filterNot { it.relativePath in paths }
      newlyCreatedMediaPaths = emptyList()
      true
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(TAG, "Failed to discard draft media", e)
      false
    }
  }

  val launchPhotoPicker = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.PickMultipleVisualMedia(5),
    actionLabel = "写真ピッカー",
    onLaunchError = { message ->
      scope.launch { snackbarHostState.showSnackbar(message) }
    },
  ) { uris ->
    if (uris.isEmpty() || !canEditContent) return@rememberExternalFlowLauncher
    isImportingPhotos = true
    val job = scope.launch {
      var failedCount = 0
      val added = mutableListOf<EntryPhotoEntity>()
      val createdInBatch = mutableListOf<String>()
      var committed = false
      try {
        val baseOrder = attachedPhotos.size
        uris.forEach { uri ->
          ensureActive()
          val imported = withContext(NonCancellable + Dispatchers.IO) {
            runCatching { MediaStorageHelper.importPhotoFromUri(context, uri) }
              .onFailure { Log.w(TAG, "Failed to import photo", it) }
              .getOrNull()
          }
          if (!isActive) {
            if (imported != null) {
              withContext(NonCancellable + Dispatchers.IO) {
                MediaStorageHelper.deleteRelativeFile(context, imported.relativePath)
              }
            }
            ensureActive()
          }
          if (imported == null) {
            failedCount++
          } else {
            added += EntryPhotoEntity(
              entryId = editingEntryId ?: 0L,
              relativePath = imported.relativePath,
              width = imported.width,
              height = imported.height,
              sortOrder = baseOrder + added.size,
              createdAt = System.currentTimeMillis(),
            )
            createdInBatch += imported.relativePath
          }
        }
        if (added.isNotEmpty()) {
          attachedPhotos = attachedPhotos + added
          newlyCreatedMediaPaths = newlyCreatedMediaPaths + createdInBatch
        }
        committed = true
        if (failedCount > 0) {
          snackbarHostState.showSnackbar("${failedCount}件の写真の読み込みに失敗しました")
        }
      } catch (e: CancellationException) {
        if (!committed && createdInBatch.isNotEmpty()) {
          withContext(NonCancellable + Dispatchers.IO) {
            createdInBatch.forEach { MediaStorageHelper.deleteRelativeFile(context, it) }
          }
        }
        throw e
      } finally {
        isImportingPhotos = false
      }
    }
    importJob = job
  }

  val launchAudioPermission = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.RequestPermission(),
    actionLabel = "録音権限の確認",
    onLaunchError = { message ->
      scope.launch { snackbarHostState.showSnackbar(message) }
    },
    suppressAutoLock = false,
  ) { granted ->
    if (granted) {
      beginRecording()
    }
  }

  // Leaving the app (not a configuration change) finalizes an in-progress recording so the memo is
  // kept, and stops playback; background mic capture would otherwise record silence behind the lock.
  val hostActivity = LocalActivity.current
  LifecycleEventEffect(Lifecycle.Event.ON_STOP) {
    if (hostActivity?.isChangingConfigurations != true) {
      recordingStartJob?.cancel()
      finishActiveRecording()
      voiceMemoController?.stopPlayback()
    }
  }

  DisposableEffect(voiceMemoController) {
    onDispose {
      if (isRecordingAudio) {
        voiceMemoController?.stopRecording(discard = true)
      }
      voiceMemoController?.stopPlayback()
    }
  }

  LaunchedEffect(sessionKey, loadAttempt) {
    if (editingEntryId != null && !hasLoadedExisting) {
      loadState = EditorLoadState.LOADING
      val loadedDraft = try {
        latestLoadExisting(editingEntryId)?.toEditorDraft()
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w(TAG, "Failed to load entry $editingEntryId", e)
        loadState = EditorLoadState.FAILED
        return@LaunchedEffect
      }
      if (loadedDraft == null) {
        loadState = EditorLoadState.NOT_FOUND
        return@LaunchedEffect
      }
      logicalDate = loadedDraft.logicalDate
      hour = loadedDraft.hour
      minute = loadedDraft.minute
      selectedMoodId = loadedDraft.moodId
      selectedActivityIds = loadedDraft.activityIds
      scaleValues = loadedDraft.scaleValues
      attachedPhotos = loadedDraft.photos
      attachedVoiceMemos = loadedDraft.voiceMemos
      noteTitle = loadedDraft.noteTitle
      noteText = loadedDraft.noteText
      isFavorite = loadedDraft.isFavorite
      initialSnapshot = loadedDraft.toSnapshot()
      hasLoadedExisting = true
      loadState = EditorLoadState.READY
    } else if (hasLoadedExisting && loadState == EditorLoadState.LOADING) {
      loadState = EditorLoadState.READY
    }
  }

  val hasUnsavedChanges by remember(sessionKey) {
    derivedStateOf {
      hasUnsavedEditorChanges(
        initial = initialSnapshot,
        current = currentDraft().toSnapshot(),
        isRecordingAudio = isRecordingAudio,
        isImportingMedia = isImportingPhotos,
        loadState = loadState,
      )
    }
  }

  val draftStatus = when {
    isSaving -> EditorDraftStatus.SAVING
    hasUnsavedChanges -> EditorDraftStatus.DIRTY
    else -> EditorDraftStatus.CLEAN
  }

  SideEffect {
    latestOnStatusChanged(draftStatus)
  }

  LaunchedEffect(sessionKey, saveState) {
    when (saveState) {
      EditorSaveState.SUCCEEDED -> {
        newlyCreatedMediaPaths = emptyList()
        hasExited = true
        voiceMemoController?.stopPlayback()
        latestOnConsumeSaveState(sessionKey)
        latestOnSaved()
      }
      EditorSaveState.FAILED -> {
        latestOnConsumeSaveState(sessionKey)
        scope.launch {
          snackbarHostState.showSnackbar("保存に失敗しました。もう一度お試しください。")
        }
      }
      EditorSaveState.IDLE, EditorSaveState.SAVING -> Unit
    }
  }

  LaunchedEffect(externalControl.discardNonce) {
    if (externalControl.discardNonce <= lastHandledDiscardNonce) {
      if (externalControl.discardNonce > initialExternalDiscardNonce) {
        latestOnDiscardResult(false)
      }
      return@LaunchedEffect
    }
    lastHandledDiscardNonce = externalControl.discardNonce
    if (hasExited || isDiscarding || isSaving) {
      latestOnDiscardResult(false)
      return@LaunchedEffect
    }
    isDiscarding = true
    showDiscardConfirm = false
    scope.launch {
      val ok = performDiscard()
      if (ok) {
        hasExited = true
      } else {
        isDiscarding = false
      }
      latestOnDiscardResult(ok)
    }
  }

  val discardAndExit: () -> Unit = discard@{
    if (hasExited || isDiscarding || isSaving) return@discard
    showDiscardConfirm = false
    isDiscarding = true
    scope.launch {
      if (performDiscard()) {
        hasExited = true
        latestOnBack()
      } else {
        isDiscarding = false
      }
    }
  }

  val handleBackRequest: () -> Unit = handle@{
    if (isSaving || hasExited || isDiscarding) return@handle
    if (hasUnsavedChanges) {
      showDiscardConfirm = true
    } else {
      discardAndExit()
    }
  }

  BackHandler(enabled = !hasExited, onBack = handleBackRequest)

  // Default to "良い" (group 4) or first available mood if not yet picked
  val activeMoodSelection = selectedMoodId?.let { id -> moods.firstOrNull { it.id == id } }
    ?: moods.firstOrNull { it.groupId == 4 }
    ?: moods.firstOrNull()

  val selectedMoodLevel = activeMoodSelection?.groupId ?: 4
  val accentColor by animateColorAsState(
    targetValue = palette.colorForLevel(selectedMoodLevel),
    animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
    label = "editorAccent",
  )

  val canSave = canEditContent && activeMoodSelection != null

  val triggerSave: () -> Unit = save@{
    if (!canEditContent) return@save
    val moodToSave = activeMoodSelection ?: return@save
    // A recorder still being prepared would start after the draft is submitted and leave an
    // unreferenced memo file; cancel it (startRecording discards it) before finalizing.
    recordingStartJob?.cancel()
    finishActiveRecording()
    val ts = LogicalDateHelper.combineToEpochMillis(logicalDate, hour, minute)
    onSubmitSave(
      sessionKey,
      EntrySaveRequest(
        entryId = editingEntryId,
        moodId = moodToSave.id,
        timestampUtc = ts,
        draft = currentDraft(),
      ),
    )
  }

  Scaffold(
    snackbarHost = { SnackbarHost(snackbarHostState) },
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = handleBackRequest) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = {
          Text(
            text = if (isEditing) "記録を編集" else "気分を記録",
            fontWeight = FontWeight.Bold,
          )
        },
        actions = {
          IconButton(
            enabled = canEditContent,
            onClick = { isFavorite = !isFavorite },
          ) {
            Icon(
              imageVector = if (isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
              contentDescription = "お気に入り",
              tint = if (isFavorite) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Button(
            enabled = canSave,
            onClick = triggerSave,
            modifier = Modifier
              .padding(end = 12.dp)
              .springPressScale(),
          ) {
            Icon(Icons.Rounded.Check, contentDescription = null, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(6.dp))
            Text("保存")
          }
        },
      )
    },
  ) { innerPadding ->
    when (loadState) {
      EditorLoadState.LOADING -> {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding),
          contentAlignment = Alignment.Center,
        ) {
          CircularProgressIndicator()
        }
      }
      EditorLoadState.NOT_FOUND, EditorLoadState.FAILED -> {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .padding(32.dp),
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.Center,
        ) {
          Text(
            text = if (loadState == EditorLoadState.NOT_FOUND) {
              "記録が見つかりませんでした"
            } else {
              "記録の読み込みに失敗しました"
            },
            style = MaterialTheme.typography.titleMedium,
          )
          Spacer(Modifier.height(12.dp))
          Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            if (loadState == EditorLoadState.FAILED) {
              OutlinedButton(onClick = { loadAttempt++ }) {
                Text("再読み込み")
              }
            }
            Button(
              onClick = {
                if (!hasExited) {
                  hasExited = true
                  onBack()
                }
              }
            ) {
              Text("戻る")
            }
          }
        }
      }
      EditorLoadState.READY -> LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .imePadding()
        .testTag("editor_list"),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // After-midnight logical date prompt
      item {
        AnimatedVisibility(
          visible = showAfterMidnightBanner,
          enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleIn(initialScale = 0.94f, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
          exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
            scaleOut(targetScale = 0.94f, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
        ) {
          Surface(
            shape = RoundedCornerShape(24.dp),
            color = MaterialTheme.colorScheme.tertiaryContainer,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.NightsStay,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onTertiaryContainer,
              )
              Spacer(Modifier.width(10.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "深夜の記録ですか？",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
                Text(
                  text = "昨日の出来事として保存することもできます。",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onTertiaryContainer,
                )
              }
              FilledTonalButton(
                onClick = {
                  logicalDate = LocalDate.now().minusDays(1)
                  showAfterMidnightBanner = false
                }
              ) {
                Text("昨日にする")
              }
            }
          }
        }
      }

      // Date & Time selector pills
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          Surface(
            onClick = { showDatePicker = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier
              .weight(1f)
              .springPressScale(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.Center,
            ) {
              Icon(
                imageVector = Icons.Rounded.CalendarToday,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = LogicalDateHelper.formatEntryDateLabel(logicalDate),
                style = MaterialTheme.typography.labelLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }

          Surface(
            onClick = { showTimePicker = true },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.springPressScale(),
          ) {
            Row(
              modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.Schedule,
                contentDescription = null,
                tint = accentColor,
                modifier = Modifier.size(18.dp),
              )
              Spacer(Modifier.width(8.dp))
              Text(
                text = LogicalDateHelper.formatLocalTime(hour, minute),
                style = MaterialTheme.typography.labelLarge,
              )
            }
          }
        }
      }

      // Mood selection card
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
          ) {
            Text(
              text = "今の気分は？",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(14.dp))

            // Primary mood per tier (5..1)
            val primaryByGroup = (5 downTo 1).mapNotNull { tier ->
              moods.firstOrNull { it.groupId == tier && it.isDefault }
                ?: moods.firstOrNull { it.groupId == tier }
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              primaryByGroup.forEach { mood ->
                val isSelected = activeMoodSelection?.id == mood.id
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(18.dp))
                    .clickable { selectedMoodId = mood.id }
                    .springPressScale(pressedScale = 0.90f)
                    .padding(vertical = 6.dp),
                ) {
                  MoodBadge(
                    moodLevel = mood.groupId,
                    size = 52.dp,
                    selected = isSelected,
                  )
                  Spacer(Modifier.height(6.dp))
                  Text(
                    text = mood.name,
                    style = MaterialTheme.typography.labelMedium,
                    fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                    color = if (isSelected) {
                      palette.colorForLevel(mood.groupId)
                    } else {
                      MaterialTheme.colorScheme.onSurfaceVariant
                    },
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }

            // Custom moods if user added extras
            val primaryIds = primaryByGroup.map { it.id }.toSet()
            val customMoods = moods.filter { it.id !in primaryIds }
            if (customMoods.isNotEmpty()) {
              Spacer(Modifier.height(12.dp))
              Text(
                text = "カスタム気分",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Spacer(Modifier.height(8.dp))
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                customMoods.forEach { custom ->
                  val isSelected = activeMoodSelection?.id == custom.id
                  val cColor = palette.colorForLevel(custom.groupId)
                  Surface(
                    onClick = { selectedMoodId = custom.id },
                    shape = CircleShape,
                    color = if (isSelected) cColor.copy(alpha = 0.2f) else MaterialTheme.colorScheme.surfaceContainerLowest,
                    modifier = Modifier
                      .border(
                        width = if (isSelected) 1.5.dp else 1.dp,
                        color = if (isSelected) cColor else MaterialTheme.colorScheme.outlineVariant,
                        shape = CircleShape,
                      )
                      .springPressScale(),
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    ) {
                      MoodBadge(moodLevel = custom.groupId, size = 20.dp, selected = isSelected)
                      Spacer(Modifier.width(6.dp))
                      Text(
                        text = custom.name,
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = if (isSelected) FontWeight.Bold else FontWeight.Medium,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      // Activity groups
      item {
        Text(
          text = "何をしましたか？",
          style = MaterialTheme.typography.titleMedium,
          fontWeight = FontWeight.Bold,
          modifier = Modifier.padding(horizontal = 4.dp),
        )
      }

      activityGroups.forEach { group ->
        val groupActivities = activities.filter { it.groupId == group.id }
        item(key = "group_${group.id}") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
                .padding(14.dp),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .clip(RoundedCornerShape(12.dp))
                  .clickable { onToggleGroupCollapsed(group.id, !group.isCollapsed) }
                  .padding(vertical = 2.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = group.name,
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.weight(1f),
                )
                IconButton(
                  onClick = { quickAddGroup = group },
                  modifier = Modifier.size(32.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.Add,
                    contentDescription = "${group.name}にアクティビティを追加",
                    modifier = Modifier.size(18.dp),
                  )
                }
                Icon(
                  imageVector = if (group.isCollapsed) Icons.Rounded.ExpandMore else Icons.Rounded.ExpandLess,
                  contentDescription = if (group.isCollapsed) "展開" else "折りたたむ",
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }

              if (!group.isCollapsed) {
                Spacer(Modifier.height(10.dp))
                if (groupActivities.isEmpty()) {
                  Text(
                    text = "右上の＋からアクティビティを追加できます",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                } else {
                  FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    groupActivities.forEach { activity ->
                      val checked = activity.id in selectedActivityIds
                      val chipBg by animateColorAsState(
                        targetValue = if (checked) accentColor.copy(alpha = 0.2f)
                        else MaterialTheme.colorScheme.surfaceContainerLowest,
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        label = "chipBg",
                      )
                      val borderColor by animateColorAsState(
                        targetValue = if (checked) accentColor else MaterialTheme.colorScheme.outlineVariant,
                        animationSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
                        label = "chipBorder",
                      )
                      Box(
                        modifier = Modifier
                          .clip(RoundedCornerShape(if (checked) 14.dp else 20.dp))
                          .background(chipBg)
                          .border(
                            width = if (checked) 1.5.dp else 1.dp,
                            color = borderColor,
                            shape = RoundedCornerShape(if (checked) 14.dp else 20.dp),
                          )
                          .clickable {
                            selectedActivityIds = if (checked) {
                              selectedActivityIds - activity.id
                            } else {
                              selectedActivityIds + activity.id
                            }
                          }
                          .springPressScale(pressedScale = 0.92f)
                          .padding(horizontal = 12.dp, vertical = 8.dp),
                      ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                          Icon(
                            imageVector = ActivityIconCatalog.resolve(activity.iconKey),
                            contentDescription = null,
                            tint = if (checked) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                          )
                          Spacer(Modifier.width(6.dp))
                          Text(
                            text = activity.name,
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = if (checked) FontWeight.Bold else FontWeight.Medium,
                            color = MaterialTheme.colorScheme.onSurface,
                          )
                        }
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      // Scales (TEXT_5 or NUMBER_10)
      if (scales.isNotEmpty()) {
        item(key = "scales_card") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
              Text(
                text = "尺度・コンディション",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(horizontal = 4.dp),
              )
              scales.forEach { scale ->
                key(scale.id) {
                  val recordedVal = scaleValues[scale.id]
                  val maxVal = scale.maxValue()
                  val labels = scale.parsedLabels()
                  val defaultVal = (maxVal + 1) / 2
                  val sliderState = remember(scale.id, maxVal) {
                    SliderState(
                      (recordedVal ?: defaultVal).toFloat(),
                      (maxVal - 2).coerceAtLeast(0),
                      1f..maxVal.toFloat(),
                    )
                  }
                  LaunchedEffect(recordedVal, maxVal) {
                    val target = (recordedVal ?: defaultVal).toFloat()
                    if (!sliderState.isDragging && abs(sliderState.value - target) > 0.01f) {
                      sliderState.value = target
                    }
                  }
                  Surface(
                    shape = RoundedCornerShape(14.dp),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                  ) {
                    Column(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                    ) {
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        modifier = Modifier.fillMaxWidth(),
                      ) {
                        Icon(
                          imageVector = ActivityIconCatalog.resolve(scale.iconKey),
                          contentDescription = null,
                          tint = if (recordedVal != null) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                          modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                          text = scale.name,
                          style = MaterialTheme.typography.bodyMedium,
                          fontWeight = FontWeight.SemiBold,
                          modifier = Modifier.weight(1f),
                        )
                        Text(
                          text = if (recordedVal != null) scale.labelForValue(recordedVal) else "未記録",
                          style = MaterialTheme.typography.labelLarge,
                          fontWeight = FontWeight.Bold,
                          color = if (recordedVal != null) accentColor else MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        if (recordedVal != null) {
                          IconButton(
                            onClick = { scaleValues = scaleValues - scale.id },
                            modifier = Modifier.size(28.dp),
                          ) {
                            Icon(
                              imageVector = Icons.Rounded.Close,
                              contentDescription = "${scale.name}をクリア",
                              modifier = Modifier.size(16.dp),
                            )
                          }
                        }
                      }
                      Slider(
                        state = sliderState,
                        onValueChange = { raw ->
                          sliderState.value = raw
                          scaleValues = scaleValues + (scale.id to raw.roundToInt().coerceIn(1, maxVal))
                        },
                      )
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                      ) {
                        Text(
                          text = labels.firstOrNull().orEmpty(),
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        Text(
                          text = labels.lastOrNull().orEmpty(),
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      // Photos & Voice memos
      item(key = "media_card") {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
              .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "写真・音声メモ",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.padding(horizontal = 4.dp),
            )
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              FilledTonalButton(
                enabled = canEditContent,
                onClick = {
                  launchPhotoPicker(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)
                  )
                },
                modifier = Modifier
                  .weight(1f)
                  .springPressScale(),
              ) {
                Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("写真を追加")
              }

              OutlinedButton(
                enabled = (canEditContent || isRecordingAudio) && recordingStartJob == null,
                onClick = {
                  if (voiceMemoController == null) return@OutlinedButton
                  if (isRecordingAudio) {
                    finishActiveRecording()
                  } else {
                    val granted = ContextCompat.checkSelfPermission(
                      context,
                      Manifest.permission.RECORD_AUDIO,
                    ) == PackageManager.PERMISSION_GRANTED
                    if (granted) {
                      beginRecording()
                    } else {
                      launchAudioPermission(Manifest.permission.RECORD_AUDIO)
                    }
                  }
                },
                modifier = Modifier
                  .weight(1f)
                  .springPressScale(),
              ) {
                Icon(
                  imageVector = if (isRecordingAudio) Icons.Rounded.Stop else Icons.Rounded.Mic,
                  contentDescription = null,
                  tint = if (isRecordingAudio) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.width(6.dp))
                Text(if (isRecordingAudio) "録音停止" else "音声メモ")
              }
            }

            if (attachedPhotos.isNotEmpty()) {
              LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(attachedPhotos, key = { it.relativePath }) { photo ->
                  Box(modifier = Modifier.size(84.dp)) {
                    LocalPhotoImage(
                      relativePath = photo.relativePath,
                      contentDescription = "添付写真",
                      maxDecodeSize = 400,
                      modifier = Modifier
                        .fillMaxSize()
                        .clip(RoundedCornerShape(14.dp))
                        .clickable { previewPhotoPath = photo.relativePath },
                    )
                    Surface(
                      enabled = canEditContent,
                      onClick = {
                        attachedPhotos = attachedPhotos - photo
                        deleteIfNewlyCreated(photo.relativePath)
                      },
                      shape = CircleShape,
                      color = Color.Black.copy(alpha = 0.65f),
                      modifier = Modifier
                        .align(Alignment.TopEnd)
                        .padding(4.dp)
                        .size(22.dp),
                    ) {
                      Box(contentAlignment = Alignment.Center) {
                        Icon(
                          imageVector = Icons.Rounded.Close,
                          contentDescription = "写真を削除",
                          tint = Color.White,
                          modifier = Modifier.size(14.dp),
                        )
                      }
                    }
                  }
                }
              }
            }

            attachedVoiceMemos.forEach { memo ->
              VoiceMemoPlayerBar(
                relativePath = memo.relativePath,
                durationMs = memo.durationMs,
                controller = voiceMemoController,
                onRemove = {
                  if (canEditContent) {
                    if (voiceMemoController?.playingPath == memo.relativePath) {
                      voiceMemoController.stopPlayback()
                    }
                    attachedVoiceMemos = attachedVoiceMemos - memo
                    deleteIfNewlyCreated(memo.relativePath)
                  }
                },
              )
            }
          }
        }
      }

      // Note title & body
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = "メモ",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
              )
              if (templates.isNotEmpty()) {
                TextButton(onClick = { showTemplatePicker = true }) {
                  Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
                  Spacer(Modifier.width(4.dp))
                  Text("テンプレート")
                }
              }
            }
            OutlinedTextField(
              value = noteTitle,
              onValueChange = { noteTitle = it },
              label = { Text("タイトル（任意）") },
              singleLine = true,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth(),
            )
            // Markdown formatting bar
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              FormatToolButton(
                icon = Icons.Rounded.FormatBold,
                label = "太字",
                onClick = { noteText = MarkdownFormatter.applyBold(noteText) },
              )
              FormatToolButton(
                icon = Icons.Rounded.FormatItalic,
                label = "斜体",
                onClick = { noteText = MarkdownFormatter.applyItalic(noteText) },
              )
              FormatToolButton(
                icon = Icons.Rounded.FormatStrikethrough,
                label = "取消",
                onClick = { noteText = MarkdownFormatter.applyStrikethrough(noteText) },
              )
              FormatToolButton(
                icon = Icons.AutoMirrored.Rounded.FormatListBulleted,
                label = "箇条書",
                onClick = { noteText = MarkdownFormatter.applyBulletList(noteText) },
              )
              FormatToolButton(
                icon = Icons.Rounded.FormatListNumbered,
                label = "番号",
                onClick = { noteText = MarkdownFormatter.applyNumberedList(noteText) },
              )
            }
            OutlinedTextField(
              value = noteText,
              onValueChange = { noteText = it },
              label = { Text("出来事や思ったこと（任意・Markdown対応）") },
              minLines = 3,
              maxLines = 8,
              shape = RoundedCornerShape(14.dp),
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }

      item {
        Button(
          enabled = canSave,
          onClick = triggerSave,
          shape = CircleShape,
          modifier = Modifier
            .fillMaxWidth()
            .height(54.dp)
            .springPressScale(),
        ) {
          Icon(Icons.Rounded.Check, contentDescription = null)
          Spacer(Modifier.width(8.dp))
          Text(
            text = if (isEditing) "変更を保存する" else "この内容で記録する",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
          )
        }
        Spacer(Modifier.height(16.dp))
      }
      }
    }
  }

  if (showDatePicker) {
    val initialMillis = logicalDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
    val datePickerState = rememberDatePickerState(initialSelectedDateMillis = initialMillis)
    DatePickerDialog(
      onDismissRequest = { showDatePicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            datePickerState.selectedDateMillis?.let { millis ->
              logicalDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
              showAfterMidnightBanner = false
            }
            showDatePicker = false
          }
        ) { Text("決定") }
      },
      dismissButton = {
        TextButton(onClick = { showDatePicker = false }) { Text("キャンセル") }
      },
    ) {
      DatePicker(state = datePickerState)
    }
  }

  if (showTimePicker) {
    val timePickerState = rememberTimePickerState(initialHour = hour, initialMinute = minute, is24Hour = true)
    AlertDialog(
      onDismissRequest = { showTimePicker = false },
      title = { Text("時刻を選択") },
      text = { TimePicker(state = timePickerState) },
      confirmButton = {
        TextButton(
          onClick = {
            hour = timePickerState.hour
            minute = timePickerState.minute
            showTimePicker = false
          }
        ) { Text("決定") }
      },
      dismissButton = {
        TextButton(onClick = { showTimePicker = false }) { Text("キャンセル") }
      },
    )
  }

  quickAddGroup?.let { group ->
    var newName by remember { mutableStateOf("") }
    var selectedIconKey by remember { mutableStateOf("star") }
    AlertDialog(
      onDismissRequest = { quickAddGroup = null },
      title = { Text("「${group.name}」に追加") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          OutlinedTextField(
            value = newName,
            onValueChange = { newName = it },
            label = { Text("アクティビティ名") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            ActivityIconCatalog.options.forEach { opt ->
              val picked = opt.key == selectedIconKey
              Surface(
                onClick = { selectedIconKey = opt.key },
                shape = CircleShape,
                color = if (picked) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.size(40.dp),
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = opt.icon,
                    contentDescription = opt.label,
                    tint = if (picked) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(
          enabled = newName.isNotBlank(),
          onClick = {
            onQuickAddActivity(group.id, newName, selectedIconKey)
            quickAddGroup = null
          },
        ) { Text("追加") }
      },
      dismissButton = {
        TextButton(onClick = { quickAddGroup = null }) { Text("キャンセル") }
      },
    )
  }

  if (showTemplatePicker) {
    AlertDialog(
      onDismissRequest = { showTemplatePicker = false },
      title = { Text("文章テンプレート") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(2.dp),
        ) {
          templates.forEachIndexed { idx, tpl ->
            Surface(
              onClick = {
                showTemplatePicker = false
                if (noteText.isBlank()) {
                  if (noteTitle.isBlank()) noteTitle = tpl.title
                  noteText = tpl.bodyMarkdown
                } else {
                  pendingTemplateConfirm = tpl
                }
              },
              shape = groupedCardShape(
                index = idx,
                count = templates.size,
                outerRadius = 14.dp,
                innerRadius = 4.dp,
              ),
              color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 12.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = ActivityIconCatalog.resolve(tpl.iconKey),
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                Text(
                  text = tpl.title,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = FontWeight.SemiBold,
                )
              }
            }
          }
        }
      },
      confirmButton = {},
      dismissButton = {
        TextButton(onClick = { showTemplatePicker = false }) { Text("閉じる") }
      },
    )
  }

  pendingTemplateConfirm?.let { tpl ->
    AlertDialog(
      onDismissRequest = { pendingTemplateConfirm = null },
      title = { Text("テンプレートを適用") },
      text = { Text("すでに入力されているメモがあります。「${tpl.title}」を置き換えますか、末尾に追記しますか？") },
      confirmButton = {
        TextButton(
          onClick = {
            noteTitle = tpl.title
            noteText = tpl.bodyMarkdown
            pendingTemplateConfirm = null
          }
        ) { Text("置き換える") }
      },
      dismissButton = {
        Row {
          TextButton(
            onClick = {
              if (noteTitle.isBlank()) noteTitle = tpl.title
              noteText = noteText.trimEnd() + "\n\n" + tpl.bodyMarkdown
              pendingTemplateConfirm = null
            }
          ) { Text("追記する") }
          TextButton(onClick = { pendingTemplateConfirm = null }) { Text("キャンセル") }
        }
      },
    )
  }

  previewPhotoPath?.let { path ->
    FullScreenPhotoDialog(
      relativePath = path,
      onDismiss = { previewPhotoPath = null },
    )
  }

  if (showDiscardConfirm) {
    AlertDialog(
      onDismissRequest = { showDiscardConfirm = false },
      title = { Text("変更を破棄しますか？") },
      text = { Text("保存されていない変更内容があります。このまま戻ると変更は失われます。") },
      confirmButton = {
        TextButton(onClick = discardAndExit) {
          Text("破棄して戻る", color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = {
        TextButton(onClick = { showDiscardConfirm = false }) { Text("編集を続ける") }
      },
    )
  }
}

@Composable
private fun FormatToolButton(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = CircleShape,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
    ) {
      Icon(
        imageVector = icon,
        contentDescription = label,
        modifier = Modifier.size(16.dp),
        tint = MaterialTheme.colorScheme.primary,
      )
      Spacer(Modifier.width(4.dp))
      Text(
        text = label,
        style = MaterialTheme.typography.labelSmall,
        fontWeight = FontWeight.Medium,
      )
    }
  }
}
