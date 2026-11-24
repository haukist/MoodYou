package io.github.haukist.moodyou.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.data.backup.SafBackupManager
import io.github.haukist.moodyou.data.preferences.AutoBackupFrequency

class AutoBackupWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val app = applicationContext as MoodYouApplication
    val prefs = app.preferencesRepository.getCurrent()
    if (prefs.autoBackupFrequency == AutoBackupFrequency.OFF || prefs.autoBackupFolderUri.isNullOrBlank()) {
      return Result.success()
    }

    val outcome = SafBackupManager.performBackup(
      context = applicationContext,
      backupManager = app.backupManager,
      preferencesRepository = app.preferencesRepository,
    )
    return if (outcome.success) Result.success() else Result.retry()
  }
}
