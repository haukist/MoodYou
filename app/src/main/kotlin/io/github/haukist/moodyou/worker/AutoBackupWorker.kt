package io.github.haukist.moodyou.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.data.backup.SafBackupManager
import io.github.haukist.moodyou.data.backup.SafBackupResult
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
    return when (resolveOutcome(outcome, runAttemptCount)) {
      Decision.SUCCESS -> Result.success()
      Decision.RETRY -> Result.retry()
      // For periodic work, failure ends only this run; the next period still executes.
      Decision.FAILURE -> Result.failure()
    }
  }

  internal enum class Decision { SUCCESS, RETRY, FAILURE }

  internal companion object {
    /** Retries allowed per period for transient failures (attempt counts start at 0). */
    const val MAX_RETRY_ATTEMPTS = 3

    fun resolveOutcome(outcome: SafBackupResult, runAttemptCount: Int): Decision = when {
      outcome.success -> Decision.SUCCESS
      outcome.retryable && runAttemptCount < MAX_RETRY_ATTEMPTS -> Decision.RETRY
      else -> Decision.FAILURE
    }
  }
}
