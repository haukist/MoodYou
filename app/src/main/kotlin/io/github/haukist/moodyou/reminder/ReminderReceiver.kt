package io.github.haukist.moodyou.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.worker.MoodYouWorkScheduler
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.cancellation.CancellationException

class ReminderReceiver : BroadcastReceiver() {
  override fun onReceive(context: Context, intent: Intent) {
    val reminderId = intent.getLongExtra(ReminderScheduler.EXTRA_REMINDER_ID, -1L)
    if (reminderId <= 0L) return
    val firedTriggerMillis = intent.getLongExtra(ReminderScheduler.EXTRA_TRIGGER_AT_MILLIS, -1L)
      .takeIf { it > 0L }

    val pendingResult = goAsync()
    val appContext = context.applicationContext
    CoroutineScope(Dispatchers.IO).launch {
      try {
        withTimeout(RECEIVER_WORK_TIMEOUT_MILLIS) { deliver(appContext, reminderId, firedTriggerMillis) }
      } catch (e: TimeoutCancellationException) {
        Log.w(TAG, "Reminder $reminderId delivery timed out; retrying re-arm in the background", e)
        requestReschedule(appContext)
      } catch (e: CancellationException) {
        throw e
      } catch (e: Exception) {
        Log.e(TAG, "Reminder delivery failed for $reminderId", e)
        requestReschedule(appContext)
      } finally {
        pendingResult.finish()
      }
    }
  }

  /**
   * Order matters: the fired occurrence is recorded and the next alarm armed before anything that
   * only affects this notification, so seeding or rendering can neither delay nor stop re-arming.
   * Seed data is ensured by [NotificationHelper.showReminderNotification] itself.
   */
  private suspend fun deliver(context: Context, reminderId: Long, firedTriggerMillis: Long?) {
    if (firedTriggerMillis != null) {
      runCatchingNonFatal { ReminderFireLog.record(context, reminderId, firedTriggerMillis) }
        .onFailure { e -> Log.w(TAG, "Failed to record delivery of reminder $reminderId", e) }
    }

    val reminder = runCatchingNonFatal {
      MoodYouDatabase.getInstance(context).reminderDao().getReminderById(reminderId)
    }.getOrElse { e ->
      Log.e(TAG, "Failed to load reminder $reminderId", e)
      requestReschedule(context)
      return
    }
    if (reminder == null || !reminder.isEnabled) return

    runCatchingNonFatal { ReminderScheduler.scheduleAfterFiring(context, reminder, firedTriggerMillis) }
      .onFailure { e ->
        Log.e(TAG, "Failed to reschedule reminder $reminderId", e)
        requestReschedule(context)
      }
    runCatchingNonFatal { NotificationHelper.showReminderNotification(context, reminder.id, reminder.message) }
      .onFailure { e -> Log.w(TAG, "Failed to show reminder notification $reminderId", e) }
  }

  private fun requestReschedule(context: Context) {
    runCatchingNonFatal { MoodYouWorkScheduler.enqueueReminderReschedule(context) }
      .onFailure { e -> Log.e(TAG, "Failed to enqueue reminder reschedule retry", e) }
  }

  private companion object {
    const val TAG = "ReminderReceiver"
  }
}
