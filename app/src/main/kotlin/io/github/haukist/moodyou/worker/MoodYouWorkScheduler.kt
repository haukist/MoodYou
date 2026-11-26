package io.github.haukist.moodyou.worker

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.haukist.moodyou.data.preferences.AutoBackupFrequency
import java.util.concurrent.TimeUnit

object MoodYouWorkScheduler {
  private const val WORK_AUTO_BACKUP = "moodyou_auto_backup_work"
  private const val WORK_DAILY_INSIGHTS = "moodyou_daily_insights_notification_work"
  private const val WORK_REMINDER_RESCHEDULE = "moodyou_reminder_reschedule_work"
  private const val WORK_REMINDER_WATCHDOG = "moodyou_reminder_watchdog_work"

  /**
   * Revoking the exact-alarm permission (Android 12+) kills the app and cancels its exact alarms
   * without any broadcast, so nothing else would re-arm reminders until the app is opened again.
   * The watchdog bounds that gap: each run re-arms every enabled reminder (inexact when exact
   * alarms are no longer allowed). Re-arming is idempotent and never repeats a delivered
   * occurrence, so running it periodically is safe.
   */
  internal const val REMINDER_WATCHDOG_INTERVAL_HOURS = 3L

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
      .setConstraints(
        Constraints.Builder()
          .setRequiresBatteryNotLow(true)
          .setRequiresStorageNotLow(true)
          .build(),
      )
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

  fun ensureReminderWatchdog(context: Context) {
    val request = PeriodicWorkRequestBuilder<ReminderRescheduleWorker>(
      REMINDER_WATCHDOG_INTERVAL_HOURS,
      TimeUnit.HOURS,
    ).build()
    // UPDATE keeps the original enqueue time, so calling this on every process start is cheap.
    WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
      WORK_REMINDER_WATCHDOG,
      ExistingPeriodicWorkPolicy.UPDATE,
      request,
    )
  }

  /**
   * Retries re-arming all reminders after a receiver failed to. KEEP leaves an already pending retry
   * (and its backoff) alone; that run re-reads every reminder anyway.
   */
  fun enqueueReminderReschedule(context: Context) {
    val request = OneTimeWorkRequestBuilder<ReminderRescheduleWorker>()
      .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30L, TimeUnit.SECONDS)
      .build()
    WorkManager.getInstance(context.applicationContext)
      .enqueueUniqueWork(WORK_REMINDER_RESCHEDULE, ExistingWorkPolicy.KEEP, request)
  }
}
