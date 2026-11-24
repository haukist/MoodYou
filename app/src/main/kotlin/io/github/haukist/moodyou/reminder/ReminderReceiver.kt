package io.github.haukist.moodyou.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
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
    CoroutineScope(Dispatchers.IO).launch {
      try {
        val db = MoodYouDatabase.getInstance(context)
        DefaultSeedData.ensureSeeded(db)
        val reminder = db.reminderDao().getReminderById(reminderId)
        if (reminder != null && reminder.isEnabled) {
          NotificationHelper.showReminderNotification(context, reminder.id, reminder.message)
          ReminderScheduler.schedule(context, reminder)
        }
      } finally {
        pendingResult.finish()
      }
    }
  }
}
