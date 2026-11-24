package io.github.haukist.moodyou.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.worker.MoodYouWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class BootReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val action = intent.action ?: return
    if (
      action != Intent.ACTION_BOOT_COMPLETED &&
      action != Intent.ACTION_TIMEZONE_CHANGED &&
      action != Intent.ACTION_TIME_CHANGED
    ) {
      return
    }
    val pendingResult = goAsync()
    CoroutineScope(Dispatchers.IO).launch {
      try {
        val db = MoodYouDatabase.getInstance(context)
        val enabled = db.reminderDao().getEnabledReminders()
        ReminderScheduler.rescheduleAll(context, enabled)

        val prefs = UserPreferencesRepository(context).getCurrent()
        MoodYouWorkScheduler.syncAutoBackupSchedule(
          context = context,
          frequency = prefs.autoBackupFrequency,
          hasFolder = !prefs.autoBackupFolderUri.isNullOrBlank(),
        )
        MoodYouWorkScheduler.ensureDailyInsightsSchedule(context)
      } finally {
        pendingResult.finish()
      }
    }
  }
}
