package io.github.haukist.moodyou

import android.app.Application
import io.github.haukist.moodyou.data.backup.BackupManager
import io.github.haukist.moodyou.data.backup.MediaRestoreTransaction
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.data.repository.MoodYouRepository
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.worker.MoodYouWorkScheduler

class MoodYouApplication : Application() {
  val database: MoodYouDatabase by lazy { MoodYouDatabase.getInstance(this) }
  val preferencesRepository: UserPreferencesRepository by lazy { UserPreferencesRepository(this) }
  val repository: MoodYouRepository by lazy { MoodYouRepository(database) }
  val backupManager: BackupManager by lazy {
    BackupManager(database, preferencesRepository, filesDir)
  }

  override fun onCreate() {
    super.onCreate()
    runCatching { MediaRestoreTransaction.recoverInterruptedRestore(filesDir) }
    NotificationHelper.ensureChannel(this)
    MoodYouWorkScheduler.ensureDailyInsightsSchedule(this)
  }
}
