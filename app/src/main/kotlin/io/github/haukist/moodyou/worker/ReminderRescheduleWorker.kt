package io.github.haukist.moodyou.worker

import android.content.Context
import android.util.Log
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.reminder.ReminderScheduler
import kotlin.coroutines.cancellation.CancellationException

/**
 * Re-arms every enabled reminder. Reminders are one-shot alarms that re-arm themselves when they
 * fire, so a transient failure there (DB lock, AlarmManager hiccup, receiver timeout) or a silent
 * cancellation by the OS (exact-alarm permission revoked) would otherwise stop a reminder until the
 * next boot or app launch. Runs as a one-off retry enqueued by the receivers and as the periodic
 * watchdog (see [MoodYouWorkScheduler.ensureReminderWatchdog]).
 */
class ReminderRescheduleWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val failures = try {
      val reminders = MoodYouDatabase.getInstance(applicationContext).reminderDao().getEnabledReminders()
      ReminderScheduler.rescheduleAll(applicationContext, reminders)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(TAG, "Reminder reschedule attempt $runAttemptCount failed", e)
      return retryOrFail()
    }
    return if (failures == 0) Result.success() else retryOrFail()
  }

  private fun retryOrFail(): Result =
    if (runAttemptCount + 1 < MAX_ATTEMPTS) Result.retry() else Result.failure()

  private companion object {
    const val TAG = "ReminderRescheduleWork"
    const val MAX_ATTEMPTS = 5
  }
}
