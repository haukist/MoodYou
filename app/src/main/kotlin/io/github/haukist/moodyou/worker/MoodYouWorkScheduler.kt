package io.github.haukist.moodyou.worker

import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import io.github.haukist.moodyou.data.preferences.AutoBackupFrequency
import java.util.concurrent.TimeUnit

object MoodYouWorkScheduler {
  private const val WORK_AUTO_BACKUP = "moodyou_auto_backup_work"
  private const val WORK_DAILY_INSIGHTS = "moodyou_daily_insights_notification_work"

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
      .build()
    wm.enqueueUniquePeriodicWork(
      WORK_AUTO_BACKUP,
      ExistingPeriodicWorkPolicy.UPDATE,
      request,
    )
  }

  fun ensureDailyInsightsSchedule(context: Context) {
    val wm = WorkManager.getInstance(context.applicationContext)
    val request = PeriodicWorkRequestBuilder<DailyInsightsNotificationWorker>(24L, TimeUnit.HOURS)
      .build()
    wm.enqueueUniquePeriodicWork(
      WORK_DAILY_INSIGHTS,
      ExistingPeriodicWorkPolicy.KEEP,
      request,
    )
  }
}
