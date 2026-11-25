package io.github.haukist.moodyou.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.haukist.moodyou.data.preferences.AutoBackupFrequency
import java.util.concurrent.TimeUnit

object MoodYouWorkScheduler {
  private const val WORK_AUTO_BACKUP = "moodyou_auto_backup_work"
  private const val WORK_DAILY_INSIGHTS = "moodyou_daily_insights_notification_work"

  /**
   * Daily insights run several times a day and the worker itself only delivers inside the local
   * daytime window (see [DailyInsightsWindow]) once per date. This keeps delivery anchored to the
   * user's clock instead of to whenever the 24 h period first happened to start (e.g. 2 AM).
   * With flex = interval, two consecutive runs are at most 2 x 4 h apart, which is shorter than
   * the delivery window, so every day gets an in-window run.
   */
  internal const val DAILY_INSIGHTS_INTERVAL_HOURS = 4L

  fun syncAutoBackupSchedule(
    context: Context,
    frequency: AutoBackupFrequency,
    hasFolder: Boolean,
  ) {
    val wm = WorkManager.getInstance(context.applicationContext)
    if (!hasFolder || frequency == AutoBackupFrequency.OFF) {
      wm.cancelUniqueWork(WORK_AUTO_BACKUP)
      return
    }
    val intervalHours = when (frequency) {
      AutoBackupFrequency.DAILY -> 24L
      AutoBackupFrequency.WEEKLY -> 24L * 7L
      AutoBackupFrequency.OFF -> return
    }
    val request = PeriodicWorkRequestBuilder<AutoBackupWorker>(intervalHours, TimeUnit.HOURS)
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 15L, TimeUnit.MINUTES)
      .build()
    wm.enqueueUniquePeriodicWork(
      WORK_AUTO_BACKUP,
      ExistingPeriodicWorkPolicy.UPDATE,
      request,
    )
  }

  fun ensureDailyInsightsSchedule(context: Context) {
    val wm = WorkManager.getInstance(context.applicationContext)
    val request = PeriodicWorkRequestBuilder<DailyInsightsNotificationWorker>(
      DAILY_INSIGHTS_INTERVAL_HOURS,
      TimeUnit.HOURS,
    ).build()
    // UPDATE migrates installs that still carry the old 24 h period while preserving the
    // original enqueue time, so calling this on every launch does not postpone the next run.
    wm.enqueueUniquePeriodicWork(
      WORK_DAILY_INSIGHTS,
      ExistingPeriodicWorkPolicy.UPDATE,
      request,
    )
  }
}
