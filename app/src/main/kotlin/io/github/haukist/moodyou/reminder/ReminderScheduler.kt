package io.github.haukist.moodyou.reminder

import android.app.AlarmManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import java.time.DayOfWeek
import java.time.ZonedDateTime

object ReminderScheduler {
  const val EXTRA_REMINDER_ID = "io.github.haukist.moodyou.EXTRA_REMINDER_ID"

  fun schedule(context: Context, reminder: ReminderEntity) {
    if (!reminder.isEnabled || reminder.daysMask == 0) {
      cancel(context, reminder.id)
      return
    }
    val nextTriggerMillis = computeNextTriggerMillis(reminder, ZonedDateTime.now()) ?: return
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
    val pendingIntent = createPendingIntent(context, reminder.id)

    val canExact = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
      alarmManager.canScheduleExactAlarms()
    } else {
      true
    }
    if (canExact) {
      alarmManager.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis, pendingIntent)
    } else {
      alarmManager.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, nextTriggerMillis, pendingIntent)
    }
  }

  fun cancel(context: Context, reminderId: Long) {
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
    alarmManager.cancel(createPendingIntent(context, reminderId))
  }

  fun rescheduleAll(context: Context, reminders: List<ReminderEntity>) {
    for (reminder in reminders) {
      if (reminder.isEnabled) {
        schedule(context, reminder)
      } else {
        cancel(context, reminder.id)
      }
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
