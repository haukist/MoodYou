package io.github.haukist.moodyou.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.haukist.moodyou.data.local.DefaultSeedData
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val reminderId = intent.getLongExtra(ReminderScheduler.EXTRA_REMINDER_ID, -1L)
    if (reminderId <= 0L) return

    val pendingResult = goAsync()
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
      try {
        val db = MoodYouDatabase.getInstance(appContext)
        runCatching { DefaultSeedData.ensureSeeded(db) }
          .onFailure { e -> Log.w(TAG, "Seed check failed before reminder delivery", e) }
        val reminder = db.reminderDao().getReminderById(reminderId)
        if (reminder != null && reminder.isEnabled) {
          // Re-arm first and independently of notification rendering so a notification failure
          // can never permanently stop this reminder from firing again.
          runCatching { ReminderScheduler.scheduleAfterFiring(appContext, reminder) }
            .onFailure { e -> Log.e(TAG, "Failed to reschedule reminder $reminderId", e) }
          runCatching { NotificationHelper.showReminderNotification(appContext, reminder.id, reminder.message) }
            .onFailure { e -> Log.w(TAG, "Failed to show reminder notification $reminderId", e) }
        }
      } catch (e: Exception) {
        Log.e(TAG, "Reminder delivery failed for $reminderId", e)
      } finally {
        pendingResult.finish()
      }
    }
  }

  private companion object {
    const val TAG = "ReminderReceiver"
  }
}
