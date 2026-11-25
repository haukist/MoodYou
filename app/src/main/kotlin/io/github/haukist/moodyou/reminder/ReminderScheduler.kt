package io.github.haukist.moodyou.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.util.Log
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import java.time.DayOfWeek
import java.time.Duration
import java.time.ZonedDateTime

object ReminderScheduler {
  const val EXTRA_REMINDER_ID = "io.github.haukist.moodyou.EXTRA_REMINDER_ID"
  private const val TAG = "ReminderScheduler"

  /**
   * Minimum gap applied when rescheduling from inside [ReminderReceiver]. Alarms can be delivered a
   * few milliseconds before their nominal minute (or the wall clock can be nudged), in which case
   * "today at HH:MM" would still look like the future and the same reminder would fire twice.
   */
  internal val RESCHEDULE_AFTER_FIRE_BUFFER: Duration = Duration.ofSeconds(60)

  fun schedule(context: Context, reminder: ReminderEntity) {
    scheduleFrom(context, reminder, ZonedDateTime.now())
  }

  /** Schedules the next occurrence strictly after the one that just fired. */
  fun scheduleAfterFiring(context: Context, reminder: ReminderEntity) {
    scheduleFrom(context, reminder, ZonedDateTime.now().plus(RESCHEDULE_AFTER_FIRE_BUFFER))
  }

  private fun scheduleFrom(context: Context, reminder: ReminderEntity, from: ZonedDateTime) {
    if (!reminder.isEnabled || reminder.daysMask == 0) {
      cancel(context, reminder.id)
      return
    }
    val nextTriggerMillis = computeNextTriggerMillis(reminder, from) ?: return
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
    val pendingIntent = createPendingIntent(context, reminder.id)

    val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      alarmManager.canScheduleExactAlarms()
    } else {
      true
    }
    if (canExact) {
      try {
        alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis, pendingIntent)
        return
      } catch (e: SecurityException) {
        // Exact-alarm access can be revoked between the check and the call; fall back to inexact.
        Log.w(TAG, "Exact alarm denied; falling back to an inexact reminder alarm", e)
      }
    }
    alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis, pendingIntent)
  }

  fun cancel(context: Context, reminderId: Long) {
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
    alarmManager.cancel(createPendingIntent(context, reminderId))
  }

  /** Re-registers every reminder; one failing reminder never prevents the rest from scheduling. */
  fun rescheduleAll(context: Context, reminders: List<ReminderEntity>) {
    for (reminder in reminders) {
      runCatching {
        if (reminder.isEnabled) {
          schedule(context, reminder)
        } else {
          cancel(context, reminder.id)
        }
      }.onFailure { e -> Log.w(TAG, "Failed to reschedule reminder ${reminder.id}", e) }
    }
  }

  fun computeNextTriggerMillis(reminder: ReminderEntity, now: ZonedDateTime): Long? {
    if (reminder.daysMask == 0) return null
    for (dayOffset in 0..7) {
      val candidateDate = now.toLocalDate().plusDays(dayOffset.toLong())
      val bitIndex = dayOfWeekToBitIndex(candidateDate.dayOfWeek)
      if ((reminder.daysMask and (1 shl bitIndex)) == 0) continue

      val candidate = candidateDate
        .atTime(reminder.hour.coerceIn(0, 23), reminder.minute.coerceIn(0, 59))
        .atZone(now.zone)
      if (candidate.isAfter(now)) {
        return candidate.toInstant().toEpochMilli()
      }
    }
    return null
  }

  fun dayOfWeekToBitIndex(dayOfWeek: DayOfWeek): Int = dayOfWeek.value - 1 // Mon=0 .. Sun=6

  private fun createPendingIntent(context: Context, reminderId: Long): PendingIntent {
    val intent = Intent(context, ReminderReceiver::class.java).apply {
      putExtra(EXTRA_REMINDER_ID, reminderId)
    }
    return PendingIntent.getBroadcast(
      context,
      reminderId.toInt(),
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }
}
