package io.github.haukist.moodyou.ui

import android.app.Application
import android.net.Uri
import android.os.SystemClock
import android.provider.DocumentsContract
import android.provider.OpenableColumns
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import androidx.core.net.toUri
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.data.backup.AutoBackupEncryptionUpdater
import io.github.haukist.moodyou.data.backup.BackupExportResult
import io.github.haukist.moodyou.data.backup.BackupImportSummary
import io.github.haukist.moodyou.data.backup.KeystorePassphraseVault
import io.github.haukist.moodyou.data.backup.SafBackupManager
import io.github.haukist.moodyou.data.backup.SafBackupResult
import io.github.haukist.moodyou.data.export.CsvExporter
import io.github.haukist.moodyou.data.export.PdfExportOptions
import io.github.haukist.moodyou.data.export.PdfExporter
import io.github.haukist.moodyou.data.importer.DaylioExistingData
import io.github.haukist.moodyou.data.importer.DaylioImportPreview
import io.github.haukist.moodyou.data.importer.DaylioImportResult
import io.github.haukist.moodyou.data.importer.DaylioImporter
import io.github.haukist.moodyou.data.importer.DaylioPreviewConfig
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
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
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.data.media.VoiceMemoController
import io.github.haukist.moodyou.data.preferences.AutoBackupFrequency
import io.github.haukist.moodyou.data.preferences.MoodPaletteId
import io.github.haukist.moodyou.data.preferences.ThemeMode
import io.github.haukist.moodyou.data.preferences.UserPreferences
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import io.github.haukist.moodyou.domain.AchievementsCalculator
import io.github.haukist.moodyou.domain.AchievementsSummary
import io.github.haukist.moodyou.domain.AppLockPolicy
import io.github.haukist.moodyou.domain.AppLockState
import io.github.haukist.moodyou.domain.AppLockLifecycleController
import io.github.haukist.moodyou.domain.AutoLockSuppressor
import io.github.haukist.moodyou.domain.MemoriesCalculator
import io.github.haukist.moodyou.domain.MemoriesSnapshot
import io.github.haukist.moodyou.domain.OncePerEpochGate
import io.github.haukist.moodyou.domain.PinCredentialStatus
import io.github.haukist.moodyou.domain.PinRemovalResult
import io.github.haukist.moodyou.domain.PinSecurityHelper
import io.github.haukist.moodyou.domain.PinVerificationResult
import io.github.haukist.moodyou.ui.components.clearLocalPhotoBitmapCache
import io.github.haukist.moodyou.ui.screens.editor.EditorSaveState
import io.github.haukist.moodyou.ui.screens.editor.EntrySaveRequest
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.reminder.ReminderScheduler
import io.github.haukist.moodyou.ui.theme.moodPaletteFor
import io.github.haukist.moodyou.widget.MoodYouWidgetUpdater
import io.github.haukist.moodyou.worker.MoodYouWorkScheduler
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.async
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.getAndUpdate
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.flow.scan
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.IOException
import java.nio.charset.CharacterCodingException
import java.time.LocalDate
import java.time.YearMonth
import java.util.concurrent.atomic.AtomicLong

@OptIn(ExperimentalCoroutinesApi::class)
class MoodYouViewModel(application: Application) : AndroidViewModel(application) {
  private val app = application as MoodYouApplication
  private val repository = app.repository
  private val prefsRepo = app.preferencesRepository
  private val backupManager = app.backupManager
  val voiceMemoController = VoiceMemoController(application)

  private val _isReady = MutableStateFlow(false)
  val isReady: StateFlow<Boolean> = _isReady.asStateFlow()

  private val _lockState = MutableStateFlow(AppLockState.LOADING)
  val lockState: StateFlow<AppLockState> = _lockState.asStateFlow()

  private val _selectedMonth = MutableStateFlow(YearMonth.now())
  val selectedMonth: StateFlow<YearMonth> = _selectedMonth.asStateFlow()

  val preferences: StateFlow<UserPreferences> = prefsRepo.preferences
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UserPreferences())

  @Volatile private var lastKnownPinEnabled: Boolean? = null
  private val lockEpoch = AtomicLong(0L)
  private val biometricAutoPromptGate = OncePerEpochGate()
  private val appLockLifecycle = AppLockLifecycleController(
    suppressor = AutoLockSuppressor(SystemClock::elapsedRealtime),
    onLockRequired = ::lockIfPinEnabled,
  )
  private val autoBackupEncryptionUpdater = AutoBackupEncryptionUpdater(
    wrapPassphrase = { chars -> withContext(Dispatchers.IO) { KeystorePassphraseVault.wrap(chars) } },
    saveConfig = prefsRepo::setAutoBackupEncryption,
  )
  private val inFlightEncryptionUpdates = MutableStateFlow(0)
  val isUpdatingAutoBackupEncryption: StateFlow<Boolean> = inFlightEncryptionUpdates
    .map { it > 0 }
    .stateIn(viewModelScope, SharingStarted.Eagerly, false)
  private val _userMessages = Channel<String>(Channel.BUFFERED)
  private val autoBackupSettingsMutex = Mutex()
  val userMessages: Flow<String> = _userMessages.receiveAsFlow()

  private val _lockStatusError = MutableStateFlow<String?>(null)
  val lockStatusError: StateFlow<String?> = _lockStatusError.asStateFlow()

  private val pinStatusUpdates: StateFlow<PinCredentialStatus?> = prefsRepo.pinLockConfigUpdates
    .map { it?.status }
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.Eagerly, null)

  /**
   * Monotonic elapsed-realtime deadline (`0L` when not locked out), computed off the main thread
   * using the shared application clock and retaining the prior deadline across transient I/O errors.
   */
  val pinLockoutDeadlineElapsedMillis: StateFlow<Long> = prefsRepo.pinLockoutState
    .map { state -> state?.let { AppLockPolicy.lockoutDeadlineElapsed(it, app.lockClockProvider()) } }
    .flowOn(Dispatchers.Default)
    .scan(0L) { previous, updated -> updated ?: previous }
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.Eagerly, 0L)

  private val pinAuthenticator = app.pinAuthenticator

  val moodGroups: StateFlow<List<MoodGroupEntity>> = repository.observeMoodGroups()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val activeMoods: StateFlow<List<MoodEntity>> = repository.observeActiveMoods()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val allMoods: StateFlow<List<MoodEntity>> = repository.observeAllMoods()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val activeActivityGroups: StateFlow<List<ActivityGroupEntity>> = repository.observeActiveActivityGroups()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val allActivityGroups: StateFlow<List<ActivityGroupEntity>> = repository.observeAllActivityGroups()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val activeActivities: StateFlow<List<ActivityEntity>> = repository.observeActiveActivities()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val allActivities: StateFlow<List<ActivityEntity>> = repository.observeAllActivities()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val entriesForSelectedMonth: StateFlow<List<EntryWithDetails>> = _selectedMonth
    .flatMapLatest { ym -> repository.observeEntriesForMonth(ym) }
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val allEntries: StateFlow<List<EntryWithDetails>> = repository.observeAllEntries()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val loggedDates: StateFlow<Set<LocalDate>> = repository.observeAllLoggedDates()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptySet())

  val reminders: StateFlow<List<ReminderEntity>> = repository.observeReminders()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val activeScales: StateFlow<List<ScaleEntity>> = repository.observeActiveScales()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val allScales: StateFlow<List<ScaleEntity>> = repository.observeAllScales()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val writingTemplates: StateFlow<List<WritingTemplateEntity>> = repository.observeWritingTemplates()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val allGoals: StateFlow<List<GoalEntity>> = repository.observeAllGoals()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val allPhotos: StateFlow<List<EntryPhotoEntity>> = repository.observeAllPhotos()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val milestones: StateFlow<List<MilestoneEntity>> = repository.observeAllMilestones()
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

  val memoriesSnapshot: StateFlow<MemoriesSnapshot> = combine(
    allEntries,
    preferences,
  ) { entries, prefs ->
    MemoriesCalculator.compute(
      allEntries = entries,
      excludedMoodGroups = prefs.excludedMemoryMoodGroups,
    )
  }.flowOn(Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MemoriesSnapshot())

  private data class AchievementDataCore(
    val entries: List<EntryWithDetails>,
    val moods: List<MoodEntity>,
    val goals: List<GoalEntity>,
    val milestones: List<MilestoneEntity>,
  )

  private data class AchievementMetaCore(
    val templates: List<WritingTemplateEntity>,
    val reminders: List<ReminderEntity>,
    val prefs: UserPreferences,
  )

  val achievementsSummary: StateFlow<AchievementsSummary> = combine(
    combine(allEntries, allMoods, allGoals, milestones) { e, m, g, ms ->
      AchievementDataCore(e, m, g, ms)
    },
    combine(writingTemplates, reminders, preferences) { t, r, p ->
      AchievementMetaCore(t, r, p)
    },
  ) { data, meta ->
    AchievementsCalculator.compute(
      allEntries = data.entries,
      moods = data.moods,
      goals = data.goals,
      milestones = data.milestones,
      templates = meta.templates,
      reminders = meta.reminders,
      preferences = meta.prefs,
    )
  }.flowOn(Dispatchers.Default)
    .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AchievementsSummary())

  init {
    viewModelScope.launch {
      pinStatusUpdates.collect { status ->
        if (status != null) {
          lastKnownPinEnabled = status != PinCredentialStatus.DISABLED
          _lockState.update { AppLockPolicy.onPinStatusChanged(it, status) }
        }
      }
    }
    initializeApp()
  }

  fun retryInitialization() {
    val current = _lockState.value
    if (current == AppLockState.ERROR || current == AppLockState.CREDENTIALS_CORRUPTED) {
      _lockStatusError.value = null
      _lockState.value = AppLockState.LOADING
      initializeApp()
    }
  }

  private fun initializeApp() {
    viewModelScope.launch {
      try {
        // Strict credential read before general preferences ensures storage errors fail closed.
        val initialCreds = prefsRepo.readPinCredentialsStrict()
        lastKnownPinEnabled = initialCreds.status != PinCredentialStatus.DISABLED
        _lockStatusError.value = null
        _lockState.value = AppLockPolicy.resolveInitialLockState(initialCreds.status)
        if (initialCreds.status == PinCredentialStatus.ENABLED) {
          pinAuthenticator.reanchorLockoutIfBootChanged()
        }
        val initialPrefs = prefsRepo.preferences.first()
        repository.ensureInitialized()
        _isReady.value = true
        val enabled = repository.getEnabledReminders()
        ReminderScheduler.rescheduleAll(app, enabled)
        MoodYouWorkScheduler.syncAutoBackupSchedule(
          context = app,
          frequency = initialPrefs.autoBackupFrequency,
          hasFolder = !initialPrefs.autoBackupFolderUri.isNullOrBlank(),
        )
        MoodYouWorkScheduler.ensureDailyInsightsSchedule(app)
        MoodYouWidgetUpdater.refreshAll(app)
      } catch (e: CancellationException) {
        throw e
      } catch (_: Exception) {
        _lockState.value = AppLockState.ERROR
      }
    }
  }

  private fun refreshWidgetsAsync() {
    viewModelScope.launch {
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun previousMonth() {
    _selectedMonth.value = _selectedMonth.value.minusMonths(1)
  }

  fun nextMonth() {
    _selectedMonth.value = _selectedMonth.value.plusMonths(1)
  }

  fun selectMonth(yearMonth: YearMonth) {
    _selectedMonth.value = yearMonth
  }

  suspend fun getEntryForEdit(entryId: Long): EntryWithDetails? =
    repository.getEntryWithDetails(entryId)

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
    val savedId = repository.saveEntry(
      entryId = entryId,
      moodId = moodId,
      timestampUtc = timestampUtc,
      logicalDate = logicalDate,
      noteTitle = noteTitle,
      noteText = noteText,
      isFavorite = isFavorite,
      activityIds = activityIds,
      scaleValues = scaleValues,
      photos = photos,
      voiceMemos = voiceMemos,
    )
    _selectedMonth.value = YearMonth.from(logicalDate)
    runCatching { MoodYouWidgetUpdater.refreshAll(app) }
      .onFailure { Log.w("MoodYouViewModel", "Widget refresh failed after save", it) }
    return savedId
  }

  private val _editorSaveStates = MutableStateFlow<Map<String, EditorSaveState>>(emptyMap())
  val editorSaveStates: StateFlow<Map<String, EditorSaveState>> = _editorSaveStates.asStateFlow()

  /** Submits an entry save on [viewModelScope] so configuration changes cannot abort persistence. */
  fun submitEntrySave(sessionKey: String, request: EntrySaveRequest) {
    var accepted = false
    _editorSaveStates.update { states ->
      val current = states[sessionKey]
      if (current == EditorSaveState.SAVING || current == EditorSaveState.SUCCEEDED) {
        accepted = false
        states
      } else {
        accepted = true
        states + (sessionKey to EditorSaveState.SAVING)
      }
    }
    if (!accepted) return
    viewModelScope.launch {
      var outcome = EditorSaveState.FAILED
      try {
        withContext(NonCancellable) {
          saveEntry(
            entryId = request.entryId,
            moodId = request.moodId,
            timestampUtc = request.timestampUtc,
            logicalDate = request.draft.logicalDate,
            noteTitle = request.draft.noteTitle,
            noteText = request.draft.noteText,
            isFavorite = request.draft.isFavorite,
            activityIds = request.draft.activityIds,
            scaleValues = request.draft.scaleValues,
            photos = request.draft.photos,
            voiceMemos = request.draft.voiceMemos,
          )
        }
        outcome = EditorSaveState.SUCCEEDED
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w("MoodYouViewModel", "Failed to save entry for session $sessionKey", e)
      } finally {
        _editorSaveStates.update { it + (sessionKey to outcome) }
      }
    }
  }

  fun clearEditorSaveState(sessionKey: String) {
    _editorSaveStates.update { it - sessionKey }
  }

  fun clearEditorSaveStatesForEntry(stackEntryId: Long) {
    val prefix = "${stackEntryId}_"
    _editorSaveStates.update { states -> states.filterKeys { !it.startsWith(prefix) } }
  }

  fun deleteDraftMediaPaths(paths: Collection<String>) {
    val snapshot = paths.toList()
    if (snapshot.isEmpty()) return
    voiceMemoController.stopPlaybackIfPlaying(snapshot)
    viewModelScope.launch(Dispatchers.IO) {
      snapshot.forEach { path ->
        runCatching { MediaStorageHelper.deleteRelativeFile(app, path) }
          .onFailure { Log.w("MoodYouViewModel", "Failed to delete draft media: $path", it) }
      }
    }
  }

  /** Quickly logs an entry for today to mark a habit goal done in 1 tap. */
  suspend fun quickLogGoalToday(goal: GoalEntity): Long {
    val defaultMood = activeMoods.value.firstOrNull { it.groupId == 4 }
      ?: activeMoods.value.firstOrNull()
      ?: repository.observeActiveMoods().first().first()
    return saveEntry(
      entryId = null,
      moodId = defaultMood.id,
      timestampUtc = System.currentTimeMillis(),
      logicalDate = LocalDate.now(),
      noteTitle = goal.title,
      noteText = "",
      isFavorite = false,
      activityIds = setOf(goal.activityId),
    )
  }

  fun toggleFavorite(entryId: Long, newFavorite: Boolean) {
    viewModelScope.launch {
      repository.toggleFavorite(entryId, newFavorite)
    }
  }

  fun deleteEntry(entryId: Long) {
    viewModelScope.launch {
      val memoPaths = runCatching {
        app.database.entryDao().getEntryWithDetails(entryId)?.voiceMemos?.map { it.relativePath }
      }.getOrNull().orEmpty()
      voiceMemoController.stopPlaybackIfPlaying(memoPaths)
      repository.deleteEntry(entryId)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  // Mood customization
  fun addCustomMood(groupId: Int, name: String) {
    if (name.isBlank()) return
    viewModelScope.launch {
      repository.addCustomMood(groupId, name)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun renameMood(mood: MoodEntity, newName: String) {
    if (newName.isBlank()) return
    viewModelScope.launch {
      repository.updateMoodName(mood, newName)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun setMoodArchived(id: Long, archived: Boolean) {
    viewModelScope.launch {
      repository.setMoodArchived(id, archived)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  // Activity customization
  fun addActivityGroup(name: String) {
    if (name.isBlank()) return
    viewModelScope.launch { repository.addActivityGroup(name) }
  }

  fun renameActivityGroup(group: ActivityGroupEntity, newName: String) {
    if (newName.isBlank()) return
    viewModelScope.launch { repository.updateActivityGroupName(group, newName) }
  }

  fun setActivityGroupArchived(id: Long, archived: Boolean) {
    viewModelScope.launch { repository.setActivityGroupArchived(id, archived) }
  }

  fun toggleGroupCollapsed(id: Long, collapsed: Boolean) {
    viewModelScope.launch { repository.setActivityGroupCollapsed(id, collapsed) }
  }

  fun reorderActivityGroups(orderedGroupIds: List<Long>) {
    viewModelScope.launch { repository.reorderActivityGroups(orderedGroupIds) }
  }

  suspend fun countEntriesUsingActivityGroup(id: Long): Int =
    repository.countEntriesUsingActivityGroup(id)

  fun deleteActivityGroup(id: Long) {
    viewModelScope.launch {
      repository.deleteActivityGroup(id)
      // Goals tied to the group's activities are cascaded away; keep the goals widget in sync.
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun addActivity(groupId: Long, name: String, iconKey: String) {
    if (name.isBlank()) return
    viewModelScope.launch { repository.addActivity(groupId, name, iconKey) }
  }

  fun updateActivity(activity: ActivityEntity, name: String, iconKey: String) {
    if (name.isBlank()) return
    viewModelScope.launch { repository.updateActivity(activity, name, iconKey) }
  }

  fun setActivityArchived(id: Long, archived: Boolean) {
    viewModelScope.launch { repository.setActivityArchived(id, archived) }
  }

  fun reorderActivities(orderedActivityIds: List<Long>) {
    viewModelScope.launch { repository.reorderActivities(orderedActivityIds) }
  }

  fun moveActivitiesToGroup(activityIds: List<Long>, targetGroupId: Long) {
    viewModelScope.launch { repository.moveActivitiesToGroup(activityIds, targetGroupId) }
  }

  suspend fun countEntriesUsingActivity(id: Long): Int = repository.countEntriesUsingActivity(id)

  fun deleteActivity(id: Long) {
    viewModelScope.launch {
      repository.deleteActivity(id)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  // Reminders
  // The application context is used so coroutines never keep a destroyed Activity alive.
  fun saveReminder(reminder: ReminderEntity) {
    viewModelScope.launch {
      val id = repository.saveReminder(reminder)
      val saved = repository.getReminderById(id) ?: reminder.copy(id = id)
      ReminderScheduler.schedule(app, saved)
    }
  }

  fun toggleReminder(reminder: ReminderEntity, enabled: Boolean) {
    viewModelScope.launch {
      repository.setReminderEnabled(reminder.id, enabled)
      ReminderScheduler.schedule(app, reminder.copy(isEnabled = enabled))
    }
  }

  fun deleteReminder(reminderId: Long) {
    viewModelScope.launch {
      ReminderScheduler.cancel(app, reminderId)
      repository.deleteReminder(reminderId)
    }
  }

  fun sendTestReminderNotification(message: String) {
    viewModelScope.launch(Dispatchers.IO) {
      NotificationHelper.showReminderNotification(
        context = app,
        reminderId = NotificationHelper.TEST_REMINDER_ID,
        message = message,
      )
    }
  }

  // Preferences & Security
  fun setThemeMode(mode: ThemeMode) {
    viewModelScope.launch { prefsRepo.setThemeMode(mode) }
  }

  fun setPaletteId(id: MoodPaletteId) {
    viewModelScope.launch {
      prefsRepo.setPaletteId(id)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun setUseDynamicColor(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.setUseDynamicColor(enabled) }
  }

  fun setAmoledDark(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.setAmoledDark(enabled) }
  }

  fun setCustomPaletteHexes(hexes: List<Long>) {
    viewModelScope.launch {
      prefsRepo.setCustomPaletteHexes(hexes)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun setExcludedMemoryMoodGroups(groupIds: Set<Int>) {
    viewModelScope.launch { prefsRepo.setExcludedMemoryMoodGroups(groupIds) }
  }

  fun setMemoriesNotificationEnabled(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.setMemoriesNotificationEnabled(enabled) }
  }

  // Milestones
  fun saveMilestone(milestone: MilestoneEntity) {
    if (milestone.title.isBlank()) return
    viewModelScope.launch {
      repository.saveMilestone(milestone)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun deleteMilestone(id: Long) {
    viewModelScope.launch {
      repository.deleteMilestone(id)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  // Scales
  fun addScale(name: String, iconKey: String, scaleType: String, labels: List<String>) {
    if (name.isBlank()) return
    viewModelScope.launch { repository.addScale(name, iconKey, scaleType, labels) }
  }

  fun addPresetScale(preset: ScalePreset) {
    viewModelScope.launch { repository.addPresetScale(preset) }
  }

  fun setScaleArchived(id: Long, archived: Boolean) {
    viewModelScope.launch { repository.setScaleArchived(id, archived) }
  }

  fun updateScale(scale: ScaleEntity, name: String, iconKey: String, labels: List<String>) {
    if (name.isBlank()) return
    viewModelScope.launch { repository.updateScaleDetails(scale, name, iconKey, labels) }
  }

  fun reorderScales(orderedScaleIds: List<Long>) {
    viewModelScope.launch { repository.reorderScales(orderedScaleIds) }
  }

  suspend fun countEntriesUsingScale(id: Long): Int = repository.countEntriesUsingScale(id)

  fun deleteScale(id: Long) {
    viewModelScope.launch { repository.deleteScale(id) }
  }

  // Writing Templates
  fun addWritingTemplate(title: String, bodyMarkdown: String, iconKey: String) {
    if (title.isBlank()) return
    viewModelScope.launch { repository.addWritingTemplate(title, bodyMarkdown, iconKey) }
  }

  fun updateWritingTemplate(template: WritingTemplateEntity) {
    viewModelScope.launch { repository.updateWritingTemplate(template) }
  }

  fun deleteWritingTemplate(id: Long) {
    viewModelScope.launch { repository.deleteWritingTemplate(id) }
  }

  fun restoreBuiltinTemplates() {
    viewModelScope.launch { repository.restoreBuiltinTemplates() }
  }

  // Goals
  fun addGoal(activityId: Long, title: String, repeatType: String, targetCount: Int) {
    if (title.isBlank()) return
    viewModelScope.launch {
      repository.addGoal(activityId, title, repeatType, targetCount)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun addGoalWithNewActivity(
    activityName: String,
    iconKey: String,
    goalTitle: String,
    repeatType: String,
    targetCount: Int,
  ) {
    if (activityName.isBlank()) return
    viewModelScope.launch {
      repository.addGoalWithNewActivity(activityName, iconKey, goalTitle, repeatType, targetCount)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun updateGoal(goal: GoalEntity) {
    viewModelScope.launch {
      repository.updateGoal(goal)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun setGoalArchived(id: Long, archived: Boolean) {
    viewModelScope.launch {
      repository.setGoalArchived(id, archived)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun setGoalCompleted(id: Long, completed: Boolean) {
    viewModelScope.launch {
      repository.setGoalCompleted(id, completed)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun deleteGoal(id: Long) {
    viewModelScope.launch {
      repository.deleteGoal(id)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  override fun onCleared() {
    super.onCleared()
    clearDaylioPreview()
    voiceMemoController.releaseAll()
  }

  fun setStartOfWeek(day: WeekStartDay) {
    viewModelScope.launch {
      prefsRepo.setStartOfWeek(day)
      // Weekly goal progress on the Goals widget depends on the start of the week.
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun setAskAfterMidnight(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.setAskAfterMidnight(enabled) }
  }

  // Detach from caller coroutine scope so dismissing a dialog or composition mid-hash/save
  // never aborts PIN verification or persistence in flight.
  private suspend fun <T> runDetached(block: suspend () -> T): T =
    viewModelScope.async { block() }.await()

  private suspend fun <T> runDetachedResult(block: suspend () -> T): Result<T> =
    runDetached {
      try {
        Result.success(block())
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.w("MoodYouViewModel", "PIN operation failed", e)
        Result.failure(e)
      }
    }

  private suspend fun refreshWidgetsBestEffort(contextTag: String) {
    try {
      MoodYouWidgetUpdater.refreshAll(app)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w("MoodYouViewModel", "Failed to refresh widgets $contextTag", e)
    }
  }

  suspend fun setPin(pin: String): Result<Unit> = runDetachedResult {
    require(AppLockPolicy.isValidPinFormat(pin)) { "PIN must be 4 digits" }
    val salt = PinSecurityHelper.generateSalt()
    val hash = withContext(Dispatchers.Default) {
      PinSecurityHelper.hashPin(pin, salt)
    }
    prefsRepo.setPin(hash, salt)
    lastKnownPinEnabled = true
    refreshWidgetsBestEffort("after PIN update")
  }

  private suspend fun clearPinInternal(): Result<Unit> = runDetachedResult {
    prefsRepo.clearPin()
    onCredentialsConfirmedDisabled()
    refreshWidgetsBestEffort("after PIN clear")
  }

  private fun onCredentialsConfirmedDisabled() {
    lastKnownPinEnabled = false
    appLockLifecycle.reset()
    _lockState.update { state ->
      if (state == AppLockState.CREDENTIALS_CORRUPTED) {
        AppLockState.UNLOCKED
      } else {
        AppLockPolicy.onPinStatusChanged(state, PinCredentialStatus.DISABLED)
      }
    }
  }

  /**
   * Verifies the current PIN for settings removal (without rehashing credentials about to be
   * deleted) and atomically clears the PIN inside [viewModelScope] so dismissing the dialog
   * cannot split verification from removal.
   */
  suspend fun verifyAndClearPin(candidate: String): PinRemovalResult = runDetached {
    when (val result = pinAuthenticator.verify(candidate, allowRehash = false)) {
      PinVerificationResult.Success -> {
        if (clearPinInternal().isSuccess) PinRemovalResult.Removed else PinRemovalResult.SaveFailed
      }
      PinVerificationResult.Unavailable -> {
        onCredentialsConfirmedDisabled()
        PinRemovalResult.AlreadyOff
      }
      PinVerificationResult.CredentialsCorrupted -> {
        _lockState.value = AppLockState.CREDENTIALS_CORRUPTED
        PinRemovalResult.VerificationFailed(result)
      }
      is PinVerificationResult.Invalid,
      is PinVerificationResult.LockedOut,
      PinVerificationResult.Stale,
      PinVerificationResult.Error,
      -> PinRemovalResult.VerificationFailed(result)
    }
  }

  fun setBiometricEnabled(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.setBiometricEnabled(enabled) }
  }

  fun setAllowScreenshots(allowed: Boolean) {
    viewModelScope.launch { prefsRepo.setAllowScreenshots(allowed) }
  }

  /**
   * True the first time it is called for the current lock (identified by [lockEpoch]); the
   * ViewModel outlives configuration changes, so a rotation does not prompt a second time.
   */
  fun consumeBiometricAutoPrompt(): Boolean = biometricAutoPromptGate.tryEnter(lockEpoch.get())

  fun acknowledgeCorruptionRecovery() {
    viewModelScope.launch { prefsRepo.clearCorruptionRecoveryFlag() }
  }

  /**
   * Verifies the lock-screen PIN (with non-blocking post-unlock PBKDF2 rehash) on [viewModelScope]
   * so leaving composition never cancels an in-flight failure increment.
   */
  suspend fun verifyAndUnlockPin(candidate: String): PinVerificationResult = runDetached {
    val startEpoch = lockEpoch.get()
    val result = pinAuthenticator.verify(candidate, allowRehash = true)
    when (result) {
      PinVerificationResult.Success -> {
        if (startEpoch == lockEpoch.get()) {
          appLockLifecycle.reset()
          _lockState.update { AppLockPolicy.nextStateOnUnlockSuccess(it) }
          PinVerificationResult.Success
        } else {
          PinVerificationResult.Stale
        }
      }
      PinVerificationResult.Unavailable -> {
        onCredentialsConfirmedDisabled()
        result
      }
      PinVerificationResult.CredentialsCorrupted -> {
        _lockState.value = AppLockState.CREDENTIALS_CORRUPTED
        result
      }
      is PinVerificationResult.Invalid,
      is PinVerificationResult.LockedOut,
      PinVerificationResult.Stale,
      PinVerificationResult.Error,
      -> result
    }
  }

  fun unlockWithBiometrics() {
    if (_lockState.value == AppLockState.CREDENTIALS_CORRUPTED) {
      viewModelScope.launch {
        val biometricAllowed = try {
          prefsRepo.getCurrent().biometricEnabled
        } catch (e: CancellationException) {
          throw e
        } catch (_: Exception) {
          false
        }
        if (!biometricAllowed) {
          _lockStatusError.value = "生体認証が無効のためPINをリセットできません"
          return@launch
        }
        if (clearPinInternal().isSuccess) {
          _lockStatusError.value = null
        } else {
          _lockStatusError.value = "PINのリセットに失敗しました。もう一度お試しください"
        }
      }
      return
    }
    appLockLifecycle.reset()
    viewModelScope.launch { pinAuthenticator.onExternalAuthSuccess() }
    _lockState.update { AppLockPolicy.nextStateOnUnlockSuccess(it) }
  }

  /** Arms a short-lived single-use auto-lock bypass for an outgoing system picker or share flow. */
  fun suppressNextAutoLock() {
    appLockLifecycle.armForExternalFlow()
  }

  /** Cancels any pending auto-lock suppression when the external launch failed or returned inline. */
  fun disarmAutoLockSuppression() {
    appLockLifecycle.disarmExternalFlow()
  }

  /** Promotes an active suppression arm into a pending pause timestamp from `Activity.onPause()`. */
  fun onAppPaused() {
    appLockLifecycle.onAppPaused()
  }

  /** Clears un-stopped suppression state from `Activity.onResume()` (e.g. translucent dialogs). */
  fun onAppResumed() {
    appLockLifecycle.onAppResumed()
  }

  /** Locks when backgrounded unless a fresh pause from an approved external flow is active. */
  fun onAppBackgrounded(isChangingConfigurations: Boolean = false) {
    if (!isChangingConfigurations) {
      // Never keep playing private voice memos behind the lock screen or while backgrounded.
      voiceMemoController.stopPlayback()
    }
    appLockLifecycle.onAppBackgrounded(isChangingConfigurations)
  }

  /**
   * Re-locks fail-closed if returning in `Activity.onStart()` after exceeding the external grace
   * window. Safe to call on cold start and configuration changes (returns NO_LOCK when inactive).
   */
  fun onAppForegrounded() {
    appLockLifecycle.onAppForegrounded()
  }

  private fun lockIfPinEnabled() {
    val resolvedStatus = when (val status = pinStatusUpdates.value) {
      null -> when (lastKnownPinEnabled) {
        true -> PinCredentialStatus.ENABLED
        false -> PinCredentialStatus.DISABLED
        null -> return
      }
      else -> status
    }
    if (resolvedStatus != PinCredentialStatus.DISABLED) {
      lockEpoch.incrementAndGet()
    }
    _lockState.update { AppLockPolicy.nextStateOnBackground(it, resolvedStatus) }
  }

  // SAF Auto-Backup
  /**
   * Persists [folder] as the SAF auto-backup destination. Folder and frequency changes share
   * [autoBackupSettingsMutex] so a slower, older change can never release the grant of a newer one
   * or reschedule work from stale settings; the outcome is reported through [userMessages] only
   * after it has been saved.
   */
  fun selectAutoBackupFolder(folder: Uri) {
    viewModelScope.launch {
      val message = autoBackupSettingsMutex.withLock {
        try {
          applyAutoBackupFolder(folder)
        } catch (e: CancellationException) {
          throw e
        } catch (e: Exception) {
          Log.w(TAG, "Failed to save the auto-backup folder", e)
          "自動バックアップ先フォルダを保存できませんでした"
        }
      }
      _userMessages.trySend(message)
    }
  }

  private suspend fun applyAutoBackupFolder(folder: Uri): String {
    // Strict read: a transient read error must not be mistaken for "no folder" and drop its grant.
    val settings = prefsRepo.getAutoBackupFolderSettingsStrict()
    val previous = settings.folderUri?.takeIf { it.isNotBlank() }?.toUri()
    val resolver = app.contentResolver
    val granted = withContext(Dispatchers.IO) {
      SafBackupManager.takeFolderPermission(resolver, folder, current = previous)
    }
    if (!granted) {
      return "このフォルダへの継続的なアクセス権を取得できませんでした。別のフォルダを選択してください"
    }
    try {
      prefsRepo.setAutoBackupFolderUri(folder.toString())
    } catch (e: IOException) {
      // Keep the folder that is still configured working and drop the unsaved new grant.
      withContext(Dispatchers.IO + NonCancellable) {
        SafBackupManager.releaseOtherPersistedPermissions(resolver, keep = setOfNotNull(previous))
      }
      throw e
    }
    withContext(Dispatchers.IO) {
      SafBackupManager.releaseOtherPersistedPermissions(resolver, keep = setOf(folder))
    }
    MoodYouWorkScheduler.syncAutoBackupSchedule(
      context = app,
      frequency = settings.frequency,
      hasFolder = true,
    )
    return "自動バックアップ先フォルダを設定しました"
  }

  fun setAutoBackupFrequency(frequency: AutoBackupFrequency) {
    viewModelScope.launch {
      autoBackupSettingsMutex.withLock {
        prefsRepo.setAutoBackupFrequency(frequency)
        val current = prefsRepo.getCurrent()
        MoodYouWorkScheduler.syncAutoBackupSchedule(
          context = app,
          frequency = frequency,
          hasFolder = !current.autoBackupFolderUri.isNullOrBlank(),
        )
      }
    }
  }

  /**
   * Enables or disables SAF auto-backup encryption on [viewModelScope], failing closed if Keystore
   * wrapping fails and emitting status notifications through [userMessages].
   *
   * Ownership of [passphrase] transfers to this method: the array is zeroed on completion,
   * failure, or cancellation (best-effort because UI `String` state still resides on the heap).
   */
  fun setAutoBackupEncryption(enabled: Boolean, passphrase: CharArray?) {
    inFlightEncryptionUpdates.update { it + 1 }
    val job = viewModelScope.launch {
      val result = autoBackupEncryptionUpdater.update(enabled, passphrase)
      result.onFailure { err ->
        Log.w(TAG, "Failed to update auto-backup encryption", err)
      }
      _userMessages.trySend(formatAutoBackupEncryptionMessage(enabled, result))
    }
    // Also clean up and release the busy flag if the job is cancelled before entering its body.
    job.invokeOnCompletion {
      passphrase?.fill('\u0000')
      inFlightEncryptionUpdates.update { count ->
        check(count > 0) { "inFlightEncryptionUpdates underflow" }
        count - 1
      }
    }
  }

  private fun formatAutoBackupEncryptionMessage(
    enabled: Boolean,
    result: Result<Unit>,
  ): String = when {
    enabled && result.isSuccess -> "自動バックアップのAES暗号化を有効にしました"
    !enabled && result.isSuccess -> "自動暗号化をオフにしました"
    enabled && result.exceptionOrNull() is CharacterCodingException ->
      "使用できない文字が含まれています"
    enabled -> "自動バックアップの暗号化設定に失敗しました"
    else -> "自動暗号化の設定変更に失敗しました"
  }

  suspend fun runSafAutoBackupNow(): SafBackupResult =
    SafBackupManager.performBackup(app, backupManager, prefsRepo)

  // Backup, Encryption, Daylio Import & Export (CSV / PDF)
  private val _daylioPreview = MutableStateFlow<DaylioImportPreview?>(null)
  val daylioPreview: StateFlow<DaylioImportPreview?> = _daylioPreview.asStateFlow()

  private val _isDaylioImporting = MutableStateFlow(false)
  val isDaylioImporting: StateFlow<Boolean> = _isDaylioImporting.asStateFlow()

  fun clearDaylioPreview() {
    val previous = _daylioPreview.getAndUpdate { null }
    if (previous != null) {
      app.applicationScope.launch(Dispatchers.IO) { previous.close() }
    }
  }

  suspend fun exportBackupToUri(uri: Uri, passphrase: CharArray? = null): BackupExportResult {
    val secretCopy = passphrase?.copyOf()
    return withContext(Dispatchers.IO) {
      var streamOpened = false
      var archiveWritten = false
      try {
        backupManager.exportArchive(passphrase = secretCopy, markCreated = true) {
          val stream = SafBackupManager.openOutputStreamTruncating(app.contentResolver, uri)
            ?: error("出力ストリームを開けませんでした")
          streamOpened = true
          stream
        }.also { archiveWritten = true }
      } catch (t: Throwable) {
        if (!archiveWritten && (streamOpened || queryDocumentSize(uri) == 0L)) {
          withContext(NonCancellable) {
            runCatching { DocumentsContract.deleteDocument(app.contentResolver, uri) }
          }
        }
        throw t
      } finally {
        secretCopy?.fill('\u0000')
      }
    }
  }

  private fun queryDocumentSize(uri: Uri): Long? = runCatching {
    app.contentResolver.query(uri, arrayOf(OpenableColumns.SIZE), null, null, null)?.use { cursor ->
      if (cursor.moveToFirst() && !cursor.isNull(0)) cursor.getLong(0) else null
    }
  }.getOrNull()

  suspend fun isEncryptedBackupUri(uri: Uri): Boolean = withContext(Dispatchers.IO) {
    app.contentResolver.openInputStream(uri)?.use { stream ->
      backupManager.isEncryptedBackup(stream)
    } ?: false
  }

  suspend fun importBackupUri(
    uri: Uri,
    passphrase: CharArray? = null,
  ): BackupImportSummary {
    val secretCopy = passphrase?.copyOf()
    return app.applicationScope.async(Dispatchers.IO) {
      try {
        val summary = app.contentResolver.openInputStream(uri)?.use { stream ->
          backupManager.importFromStream(stream, secretCopy)
        } ?: error("バックアップファイルを開けませんでした")
        withContext(NonCancellable) {
          runCatching {
            clearLocalPhotoBitmapCache()
            val enabled = repository.getEnabledReminders()
            ReminderScheduler.rescheduleAll(app, enabled)
            val current = prefsRepo.getCurrent()
            MoodYouWorkScheduler.syncAutoBackupSchedule(
              context = app,
              frequency = current.autoBackupFrequency,
              hasFolder = !current.autoBackupFolderUri.isNullOrBlank(),
            )
            refreshWidgetsAsync()
          }.onFailure { err ->
            Log.w(TAG, "Post-restore sync failed", err)
          }
        }
        summary
      } finally {
        secretCopy?.fill('\u0000')
      }
    }.await()
  }

  suspend fun previewDaylioImport(uri: Uri): DaylioImportPreview {
    var loaded: DaylioImportPreview? = null
    val preview = try {
      withContext(Dispatchers.IO) {
        app.contentResolver.openInputStream(uri)?.use { stream ->
          val existing = DaylioExistingData(
            entries = app.database.entryDao().getAllEntriesWithDetailsOnce(),
            moods = app.database.moodDao().getAllMoods(),
            activities = app.database.activityDao().getAllActivities(),
          )
          DaylioImporter.previewImportFromStream(
            inputStream = stream,
            existing = existing,
            config = DaylioPreviewConfig(stagingRoot = app.cacheDir),
          ).also { loaded = it }
        } ?: error("ファイルを読み込めませんでした")
      }
    } catch (t: Throwable) {
      app.applicationScope.launch(Dispatchers.IO) { loaded?.close() }
      throw t
    }
    val old = _daylioPreview.getAndUpdate { preview }
    if (old != null && old !== preview) {
      app.applicationScope.launch(Dispatchers.IO) { old.close() }
    }
    return preview
  }

  // Detach from caller UI scope on applicationScope so leaving DaylioImportScreen cannot abort DB commit or orphan staging files.
  suspend fun executeDaylioMergeImport(preview: DaylioImportPreview): DaylioImportResult =
    app.applicationScope.async(Dispatchers.IO) {
      _isDaylioImporting.value = true
      try {
        val result = DaylioImporter.executeMergeImport(
          preview = preview,
          database = app.database,
          filesDir = app.filesDir,
        )
        _daylioPreview.getAndUpdate { current -> if (current === preview) null else current }
        runCatching { MoodYouWidgetUpdater.refreshAll(app) }
          .onFailure { err -> Log.w(TAG, "Post-Daylio widget refresh failed", err) }
        result
      } finally {
        _isDaylioImporting.value = false
      }
    }.await()

  /** Writes all entries as CSV to the SAF document [uri]; stream open/format/write all run on IO. */
  suspend fun exportCsvToUri(uri: Uri): Int = withContext(Dispatchers.IO) {
    val items = loadEntriesForExport()
    val stream = SafBackupManager.openOutputStreamTruncating(app.contentResolver, uri)
      ?: error("CSV出力ストリームを開けませんでした")
    stream.use { CsvExporter.writeCsvToStream(items, it) }
    items.size
  }

  suspend fun prepareCsvShareUri(): Pair<Uri, Int> = withContext(Dispatchers.IO) {
    val items = loadEntriesForExport()
    val uri = CsvExporter.writeTempCsvForShare(app, items)
    uri to items.size
  }

  private suspend fun loadEntriesForExport(): List<EntryWithDetails> =
    allEntries.value.ifEmpty { app.database.entryDao().getAllEntriesWithDetailsOnce() }

  private fun paletteArgbMap(): Map<Int, Int> {
    val prefs = preferences.value
    val p = moodPaletteFor(prefs.paletteId, prefs.customPaletteHexes)
    return (1..5).associateWith { tier -> p.colorForLevel(tier).toArgb() }
  }

  /** Renders the PDF report into the SAF document [uri]; stream open and rendering run on IO. */
  suspend fun exportPdfToUri(uri: Uri, options: PdfExportOptions): Int =
    withContext(Dispatchers.IO) {
      val items = app.database.entryDao().getAllEntriesWithDetailsOnce()
      val moods = app.database.moodDao().getAllMoods()
      val scales = app.database.scaleDao().getAllScales()
      val outputStream = SafBackupManager.openOutputStreamTruncating(app.contentResolver, uri)
        ?: error("PDF出力ストリームを開けませんでした")
      outputStream.use { stream ->
        PdfExporter.writePdfToStream(
          outputStream = stream,
          allEntries = items,
          moods = moods,
          scales = scales,
          paletteHexArgb = paletteArgbMap(),
          filesDir = app.filesDir,
          options = options,
        )
      }
    }

  suspend fun preparePdfShareUri(options: PdfExportOptions): Pair<Uri, Int> =
    withContext(Dispatchers.IO) {
      val items = app.database.entryDao().getAllEntriesWithDetailsOnce()
      val moods = app.database.moodDao().getAllMoods()
      val scales = app.database.scaleDao().getAllScales()
      PdfExporter.writeTempPdfForShare(
        context = app,
        allEntries = items,
        moods = moods,
        scales = scales,
        paletteHexArgb = paletteArgbMap(),
        options = options,
      )
    }

  companion object {
    private const val TAG = "MoodYouViewModel"
  }
}
