package io.github.haukist.moodyou.reminder

import android.annotation.SuppressLint
import android.app.AlarmManager
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.widget.MoodYouWidgetUpdater
import io.github.haukist.moodyou.worker.MoodYouWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout

class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    if (action !in RESCHEDULE_ACTIONS) return
    val pendingResult = goAsync()
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
      try {
        withTimeout(RECEIVER_WORK_TIMEOUT_MILLIS) {
          runCatchingNonFatal {
            val db = MoodYouDatabase.getInstance(appContext)
            val enabled = db.reminderDao().getEnabledReminders()
            if (ReminderScheduler.rescheduleAll(appContext, enabled) > 0) requestReminderRetry(appContext)
          }.onFailure { e ->
            Log.e(TAG, "Failed to reschedule reminders after $action", e)
            requestReminderRetry(appContext)
          }

          runCatchingNonFatal {
            val prefs = UserPreferencesRepository(appContext).getCurrent()
            MoodYouWorkScheduler.syncAutoBackupSchedule(
              context = appContext,
              frequency = prefs.autoBackupFrequency,
              hasFolder = !prefs.autoBackupFolderUri.isNullOrBlank(),
            )
            MoodYouWorkScheduler.ensureDailyInsightsSchedule(appContext)
          }.onFailure { e -> Log.e(TAG, "Failed to resync background work after $action", e) }

          // Clock, time zone and app updates can change "today" for date-dependent widgets.
          MoodYouWidgetUpdater.refreshAll(appContext)
        }
      } catch (e: TimeoutCancellationException) {
        Log.w(TAG, "Rescheduling after $action timed out; retrying reminders in the background", e)
        requestReminderRetry(appContext)
      } finally {
        pendingResult.finish()
      }
    }
  }

  private fun requestReminderRetry(context: Context) {
    runCatchingNonFatal { MoodYouWorkScheduler.enqueueReminderReschedule(context) }
      .onFailure { e -> Log.e(TAG, "Failed to enqueue reminder reschedule retry", e) }
  }

  private companion object {
    const val TAG = "BootReceiver"

    /**
     * Boot and clock changes invalidate RTC alarms; app updates and exact-alarm permission grants
     * (Android 12+) are re-armed too so reminders survive upgrades and regain exact timing.
     *
     * The exact-alarm action is only broadcast when the permission is granted. Revocation kills the
     * app without a broadcast; the periodic reminder watchdog covers that case instead.
     * The constant is API 31+, but it is a compile-time String inlined into the set, so it is safe
     * on older releases, which simply never send it.
     */
    @SuppressLint("InlinedApi")
    val RESCHEDULE_ACTIONS = setOf(
      Intent.ACTION_BOOT_COMPLETED,
      Intent.ACTION_TIMEZONE_CHANGED,
      Intent.ACTION_TIME_CHANGED,
      Intent.ACTION_MY_PACKAGE_REPLACED,
      AlarmManager.ACTION_SCHEDULE_EXACT_ALARM_PERMISSION_STATE_CHANGED,
    )
  }
}
