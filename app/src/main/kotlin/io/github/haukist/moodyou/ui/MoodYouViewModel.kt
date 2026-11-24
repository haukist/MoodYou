package io.github.haukist.moodyou.ui

import android.app.Application
import android.content.Context
import android.net.Uri
import android.util.Log
import androidx.compose.ui.graphics.toArgb
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.data.backup.BackupImportSummary
import io.github.haukist.moodyou.data.backup.KeystorePassphraseVault
import io.github.haukist.moodyou.data.backup.SafBackupManager
import io.github.haukist.moodyou.data.backup.SafBackupResult
import io.github.haukist.moodyou.data.export.CsvExporter
import io.github.haukist.moodyou.data.export.PdfExportOptions
import io.github.haukist.moodyou.data.export.PdfExporter
import io.github.haukist.moodyou.data.importer.DaylioImportPreview
import io.github.haukist.moodyou.data.importer.DaylioImportResult
import io.github.haukist.moodyou.data.importer.DaylioImporter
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
import io.github.haukist.moodyou.domain.MemoriesCalculator
import io.github.haukist.moodyou.domain.MemoriesSnapshot
import io.github.haukist.moodyou.domain.PinLockConfig
import io.github.haukist.moodyou.domain.PinSecurityHelper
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
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.OutputStream
import java.time.LocalDate
import java.time.YearMonth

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

  private val lockConfig: StateFlow<PinLockConfig?> = prefsRepo.preferences
    .map { PinLockConfig(it.isPinLockEnabled, it.pinHash, it.pinSalt) }
    .distinctUntilChanged()
    .stateIn(viewModelScope, SharingStarted.Eagerly, null)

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
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), MemoriesSnapshot())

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
  }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), AchievementsSummary())

  init {
    viewModelScope.launch {
      lockConfig.collect { cfg ->
        if (cfg != null) {
          _lockState.update { AppLockPolicy.onPinConfigChanged(it, cfg) }
        }
      }
    }
    initializeApp()
  }

  fun retryInitialization() {
    if (_lockState.value == AppLockState.ERROR) {
      _lockState.value = AppLockState.LOADING
      initializeApp()
    }
  }

  private fun initializeApp() {
    viewModelScope.launch {
      try {
        val initialPrefs = prefsRepo.preferences.first()
        _lockState.value = AppLockPolicy.resolveInitialLockState(initialPrefs.isPinLockEnabled)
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

  // Reminders
  fun saveReminder(context: Context, reminder: ReminderEntity) {
    viewModelScope.launch {
      val id = repository.saveReminder(reminder)
      val saved = repository.getReminderById(id) ?: reminder.copy(id = id)
      ReminderScheduler.schedule(context, saved)
    }
  }

  fun toggleReminder(context: Context, reminder: ReminderEntity, enabled: Boolean) {
    viewModelScope.launch {
      repository.setReminderEnabled(reminder.id, enabled)
      ReminderScheduler.schedule(context, reminder.copy(isEnabled = enabled))
    }
  }

  fun deleteReminder(context: Context, reminderId: Long) {
    viewModelScope.launch {
      ReminderScheduler.cancel(context, reminderId)
      repository.deleteReminder(reminderId)
    }
  }

  fun sendTestReminderNotification(context: Context, message: String) {
    viewModelScope.launch(Dispatchers.IO) {
      NotificationHelper.showReminderNotification(
        context = context.applicationContext,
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

  fun setWidgetQuickLogInstant(instant: Boolean) {
    viewModelScope.launch {
      prefsRepo.setWidgetQuickLogInstant(instant)
      MoodYouWidgetUpdater.refreshAll(app)
    }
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
    voiceMemoController.releaseAll()
  }

  fun setStartOfWeek(day: WeekStartDay) {
    viewModelScope.launch { prefsRepo.setStartOfWeek(day) }
  }

  fun setAskAfterMidnight(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.setAskAfterMidnight(enabled) }
  }

  fun setPin(pin: String) {
    val salt = PinSecurityHelper.generateSalt()
    val hash = PinSecurityHelper.hashPin(pin, salt)
    viewModelScope.launch {
      prefsRepo.setPin(hash, salt)
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun clearPin() {
    viewModelScope.launch {
      prefsRepo.clearPin()
      _lockState.value = AppLockState.UNLOCKED
      MoodYouWidgetUpdater.refreshAll(app)
    }
  }

  fun setBiometricEnabled(enabled: Boolean) {
    viewModelScope.launch { prefsRepo.setBiometricEnabled(enabled) }
  }

  fun acknowledgeCorruptionRecovery() {
    viewModelScope.launch { prefsRepo.clearCorruptionRecoveryFlag() }
  }

  fun verifyPin(candidate: String): Boolean {
    val cfg = lockConfig.value ?: return false
    return AppLockPolicy.verifyPinFailClosed(candidate, cfg.pinHash, cfg.pinSalt)
  }

  fun verifyAndUnlockPin(candidate: String): Boolean {
    val ok = verifyPin(candidate)
    if (ok) {
      _lockState.update { AppLockPolicy.nextStateOnUnlockSuccess(it) }
    }
    return ok
  }

  fun unlockWithBiometrics() {
    _lockState.update { AppLockPolicy.nextStateOnUnlockSuccess(it) }
  }

  fun lockIfPinEnabled() {
    val enabled = lockConfig.value?.isPinLockEnabled ?: return
    _lockState.update { AppLockPolicy.nextStateOnBackground(it, enabled) }
  }

  // SAF Auto-Backup
  fun setAutoBackupFolder(uri: String?) {
    viewModelScope.launch {
      prefsRepo.setAutoBackupFolderUri(uri)
      val current = prefsRepo.getCurrent()
      MoodYouWorkScheduler.syncAutoBackupSchedule(
        context = app,
        frequency = current.autoBackupFrequency,
        hasFolder = !uri.isNullOrBlank(),
      )
    }
  }

  fun setAutoBackupFrequency(frequency: AutoBackupFrequency) {
    viewModelScope.launch {
      prefsRepo.setAutoBackupFrequency(frequency)
      val current = prefsRepo.getCurrent()
      MoodYouWorkScheduler.syncAutoBackupSchedule(
        context = app,
        frequency = frequency,
        hasFolder = !current.autoBackupFolderUri.isNullOrBlank(),
      )
    }
  }

  fun setAutoBackupEncryption(enabled: Boolean, passphrase: String?) {
    viewModelScope.launch {
      val wrapped = if (enabled && !passphrase.isNullOrBlank()) {
        withContext(Dispatchers.IO) { KeystorePassphraseVault.wrap(passphrase) }
      } else {
        null
      }
      prefsRepo.setAutoBackupEncryption(enabled && wrapped != null, wrapped)
    }
  }

  suspend fun runSafAutoBackupNow(): SafBackupResult =
    SafBackupManager.performBackup(app, backupManager, prefsRepo)

  // Backup, Encryption, Daylio Import & Export (CSV / PDF)
  suspend fun exportBackupZip(outputStream: OutputStream): Int =
    backupManager.exportZipToStream(outputStream)

  suspend fun exportEncryptedBackup(outputStream: OutputStream, passphrase: CharArray): Int =
    backupManager.exportEncryptedBackup(outputStream, passphrase)

  fun isEncryptedBackupBytes(bytes: ByteArray): Boolean =
    backupManager.isEncryptedBackup(bytes)

  suspend fun importBackupBytes(
    context: Context,
    rawBytes: ByteArray,
    passphrase: CharArray? = null,
  ): BackupImportSummary {
    val summary = backupManager.importBackupBytes(rawBytes, passphrase)
    clearLocalPhotoBitmapCache()
    val enabled = repository.getEnabledReminders()
    ReminderScheduler.rescheduleAll(context, enabled)
    val current = prefsRepo.getCurrent()
    MoodYouWorkScheduler.syncAutoBackupSchedule(
      context = context,
      frequency = current.autoBackupFrequency,
      hasFolder = !current.autoBackupFolderUri.isNullOrBlank(),
    )
    refreshWidgetsAsync()
    return summary
  }

  suspend fun previewDaylioImport(rawBytes: ByteArray): DaylioImportPreview =
    withContext(Dispatchers.IO) {
      val existingEntries = app.database.entryDao().getAllEntriesWithDetailsOnce()
      val existingMoods = app.database.moodDao().getAllMoods()
      val existingActivities = app.database.activityDao().getAllActivities()
      DaylioImporter.previewImport(
        rawBytes = rawBytes,
        existingEntries = existingEntries,
        existingMoods = existingMoods,
        existingActivities = existingActivities,
      )
    }

  suspend fun executeDaylioMergeImport(preview: DaylioImportPreview): DaylioImportResult {
    val result = DaylioImporter.executeMergeImport(
      preview = preview,
      database = app.database,
      filesDir = app.filesDir,
    )
    MoodYouWidgetUpdater.refreshAll(app)
    return result
  }

  suspend fun exportCsvToStream(outputStream: OutputStream): Int {
    val items = allEntries.value.ifEmpty {
      app.database.entryDao().getAllEntriesWithDetailsOnce()
    }
    CsvExporter.writeCsvToStream(items, outputStream)
    return items.size
  }

  suspend fun prepareCsvShareUri(context: Context): Pair<Uri, Int> {
    val items = allEntries.value.ifEmpty {
      app.database.entryDao().getAllEntriesWithDetailsOnce()
    }
    val uri = CsvExporter.writeTempCsvForShare(context, items)
    return uri to items.size
  }

  private fun paletteArgbMap(): Map<Int, Int> {
    val prefs = preferences.value
    val p = moodPaletteFor(prefs.paletteId, prefs.customPaletteHexes)
    return (1..5).associateWith { tier -> p.colorForLevel(tier).toArgb() }
  }

  suspend fun exportPdfToStream(outputStream: OutputStream, options: PdfExportOptions): Int =
    withContext(Dispatchers.IO) {
      val items = app.database.entryDao().getAllEntriesWithDetailsOnce()
      val moods = app.database.moodDao().getAllMoods()
      val scales = app.database.scaleDao().getAllScales()
      PdfExporter.writePdfToStream(
        outputStream = outputStream,
        allEntries = items,
        moods = moods,
        scales = scales,
        paletteHexArgb = paletteArgbMap(),
        filesDir = app.filesDir,
        options = options,
      )
    }

  suspend fun preparePdfShareUri(context: Context, options: PdfExportOptions): Pair<Uri, Int> =
    withContext(Dispatchers.IO) {
      val items = app.database.entryDao().getAllEntriesWithDetailsOnce()
      val moods = app.database.moodDao().getAllMoods()
      val scales = app.database.scaleDao().getAllScales()
      PdfExporter.writeTempPdfForShare(
        context = context,
        allEntries = items,
        moods = moods,
        scales = scales,
        paletteHexArgb = paletteArgbMap(),
        options = options,
      )
    }
}
