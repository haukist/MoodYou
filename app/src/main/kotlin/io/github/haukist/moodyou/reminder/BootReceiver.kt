package io.github.haukist.moodyou.reminder

import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.worker.MoodYouWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    if (action !in RESCHEDULE_ACTIONS) return
    val pendingResult = goAsync()
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
      try {
        runCatching {
          val db = MoodYouDatabase.getInstance(appContext)
          val enabled = db.reminderDao().getEnabledReminders()
          ReminderScheduler.rescheduleAll(appContext, enabled)
        }.onFailure { e -> Log.e(TAG, "Failed to reschedule reminders after $action", e) }

        runCatching {
          val prefs = UserPreferencesRepository(appContext).getCurrent()
          MoodYouWorkScheduler.syncAutoBackupSchedule(
            context = appContext,
            frequency = prefs.autoBackupFrequency,
            hasFolder = !prefs.autoBackupFolderUri.isNullOrBlank(),
          )
          MoodYouWorkScheduler.ensureDailyInsightsSchedule(appContext)
        }.onFailure { e -> Log.e(TAG, "Failed to resync background work after $action", e) }
      } finally {
        pendingResult.finish()
      }
    }
  }

  private companion object {
    const val TAG = "BootReceiver"

    /**
     * Boot and clock changes invalidate RTC alarms; app updates and exact-alarm permission grants
     * (Android 12+) are re-armed too so reminders survive upgrades and regain exact timing.
     */
    val RESCHEDULE_ACTIONS = setOf(
      Intent.ACTION_BOOT_COMPLETED,
      Intent.ACTION_TIMEZONE_CHANGED,
      Intent.ACTION_TIME_CHANGED,
      Intent.ACTION_MY_PACKAGE_REPLACED,
      AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
    )
  }
}
