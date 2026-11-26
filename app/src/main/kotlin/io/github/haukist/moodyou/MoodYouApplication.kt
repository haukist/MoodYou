package io.github.haukist.moodyou

import android.app.Application
import android.content.Context
import android.os.SystemClock
import android.provider.Settings
import android.util.Log
import io.github.haukist.moodyou.data.backup.BackupManager
import io.github.haukist.moodyou.data.backup.BackupStorageConfig
import io.github.haukist.moodyou.data.backup.MediaRestoreTransaction
import io.github.haukist.moodyou.data.export.ExportCache
import io.github.haukist.moodyou.data.importer.DaylioImporter
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.media.MediaPathValidator
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.data.repository.MoodYouRepository
import io.github.haukist.moodyou.domain.LockClockReading
import io.github.haukist.moodyou.domain.PinAuthenticator
import io.github.haukist.moodyou.domain.PinRehashPolicy
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.ui.components.trimLocalPhotoBitmapCache
import io.github.haukist.moodyou.worker.MoodYouWorkScheduler
import kotlinx.coroutines.CoroutineExceptionHandler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import java.io.File

internal fun readAndroidLockClock(context: Context): LockClockReading {
  val bootCount = runCatching {
    Settings.Global.getInt(context.contentResolver, Settings.Global.BOOT_COUNT, -1)
  }.getOrDefault(-1)
  return LockClockReading(
    wallClockMillis = System.currentTimeMillis(),
    elapsedRealtimeMillis = SystemClock.elapsedRealtime(),
    bootCount = bootCount,
  )
}

class MoodYouApplication : Application() {
  val applicationScope: CoroutineScope by lazy {
    val handler = CoroutineExceptionHandler { _, throwable ->
      Log.e("MoodYouApplication", "Uncaught applicationScope error", throwable)
    }
    CoroutineScope(SupervisorJob() + Dispatchers.Default + handler)
  }
  val database: MoodYouDatabase by lazy { MoodYouDatabase.getInstance(this) }
  val preferencesRepository: UserPreferencesRepository by lazy {
    UserPreferencesRepository(
      context = this,
      onBestEffortFailure = { msg, err -> Log.w("UserPreferencesRepo", msg, err) },
    )
  }
  val lockClockProvider: () -> LockClockReading = { readAndroidLockClock(this) }
  val pinAuthenticator: PinAuthenticator by lazy {
    PinAuthenticator(
      store = preferencesRepository,
      clock = lockClockProvider,
      rehashPolicy = PinRehashPolicy(scope = applicationScope, computeDispatcher = Dispatchers.Default),
      onFailure = { msg, err -> Log.w("PinAuthenticator", msg, err) },
    )
  }
  val repository: MoodYouRepository by lazy {
    MoodYouRepository(
      database = database,
      deleteMediaFile = { path -> MediaStorageHelper.deleteRelativeFile(filesDir, path) },
      mediaFileExists = { path -> MediaPathValidator.resolveSafeMediaFile(filesDir, path)?.isFile == true },
    )
  }
  private val backupWorkDir: File by lazy {
    File(noBackupFilesDir, BackupManager.BACKUP_WORK_SUBDIR)
  }
  val backupManager: BackupManager by lazy {
    BackupManager(
      database = database,
      preferencesRepository = preferencesRepository,
      config = BackupStorageConfig(filesDir = filesDir, workDir = backupWorkDir),
    )
  }

  override fun onCreate() {
    super.onCreate()
    val startupMillis = System.currentTimeMillis()
    runCatching { MediaRestoreTransaction.recoverInterruptedRestore(filesDir) }
    applicationScope.launch(Dispatchers.IO) {
      val cleanupCutoffMillis = (startupMillis - 5_000L).coerceAtLeast(0L)
      MediaRestoreTransaction.cleanupWorkDir(backupWorkDir, olderThanMillis = cleanupCutoffMillis)
      MediaRestoreTransaction.cleanupWorkDir(
        File(filesDir, BackupManager.BACKUP_WORK_SUBDIR),
        olderThanMillis = cleanupCutoffMillis,
      )
      DaylioImporter.cleanupStaleStagingDirs(cacheDir, olderThanMillis = cleanupCutoffMillis)
      ExportCache.pruneStale(cacheDir)
    }
    NotificationHelper.ensureChannel(this)
    MoodYouWorkScheduler.ensureDailyInsightsSchedule(this)
    MoodYouWorkScheduler.ensureReminderWatchdog(this)
  }

  override fun onTrimMemory(level: Int) {
    super.onTrimMemory(level)
    trimLocalPhotoBitmapCache(level)
  }
}
