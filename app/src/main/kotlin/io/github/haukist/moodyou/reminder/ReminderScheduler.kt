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
   * Wall-clock trigger time the alarm was armed for. Lets [ReminderReceiver] identify exactly which
   * occurrence fired, independent of when it was actually delivered or of later clock changes.
   */
  const val EXTRA_TRIGGER_AT_MILLIS = "io.github.haukist.moodyou.EXTRA_TRIGGER_AT_MILLIS"

  /**
   * Fallback gap used when re-arming after a delivery whose trigger time is unknown (an alarm armed
   * by an older build without [EXTRA_TRIGGER_AT_MILLIS]). Alarms can arrive a few milliseconds early,
   * in which case "today at HH:MM" would still look like the future and fire twice.
   */
  internal val RESCHEDULE_AFTER_FIRE_BUFFER: Duration = Duration.ofSeconds(60)

  fun schedule(context: Context, reminder: ReminderEntity) {
    val lastFired = ReminderFireLog.lastFiredTriggerMillis(context, reminder.id)
    arm(context, reminder, computeNextTriggerMillis(reminder, ZonedDateTime.now(), skipTriggerMillis = lastFired))
  }

  /** Re-arms [reminder] from inside [ReminderReceiver] after the occurrence at [firedTriggerMillis]. */
  fun scheduleAfterFiring(context: Context, reminder: ReminderEntity, firedTriggerMillis: Long?) {
    arm(context, reminder, nextTriggerAfterFiring(reminder, ZonedDateTime.now(), firedTriggerMillis))
  }

  /**
   * Next occurrence after the one that fired at [firedTriggerMillis], evaluated at [now].
   *
   * Anchoring on the fired occurrence instead of on `now + buffer` keeps delivery timing out of the
   * decision: an early delivery or a clock moved back before delivery cannot re-arm the same
   * occurrence, and a delivery delayed into the next day does not skip that day's occurrence.
   */
  internal fun nextTriggerAfterFiring(
    reminder: ReminderEntity,
    now: ZonedDateTime,
    firedTriggerMillis: Long?,
  ): Long? = if (firedTriggerMillis != null) {
    computeNextTriggerMillis(reminder, now, skipTriggerMillis = firedTriggerMillis)
  } else {
    computeNextTriggerMillis(reminder, now.plus(RESCHEDULE_AFTER_FIRE_BUFFER))
  }

  private fun arm(context: Context, reminder: ReminderEntity, nextTriggerMillis: Long?) {
    // A null trigger also covers masks without any valid weekday bit: never leave a stale alarm.
    if (!reminder.isEnabled || nextTriggerMillis == null) {
      cancel(context, reminder.id)
      return
    }
    val alarmManager = context.getSystemService(AlarmManager::class.java) ?: return
    val pendingIntent = createPendingIntent(context, reminder.id, nextTriggerMillis)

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
    // FLAG_NO_CREATE: look up the existing alarm intent instead of registering a new one just to
    // cancel it, and drop the PendingIntent itself so it does not linger in the system.
    val existing = PendingIntent.getBroadcast(
      context,
      requestCode(reminderId),
      alarmIntent(context),
      PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
    ) ?: return
    alarmManager.cancel(existing)
    existing.cancel()
  }

  /**
   * Re-registers every reminder; one failing reminder never prevents the rest from scheduling.
   * Returns how many reminders failed so callers can retry later.
   */
  fun rescheduleAll(context: Context, reminders: List<ReminderEntity>): Int {
    var failures = 0
    for (reminder in reminders) {
      runCatchingNonFatal {
        if (reminder.isEnabled) {
          schedule(context, reminder)
        } else {
          cancel(context, reminder.id)
        }
      }.onFailure { e ->
        failures++
        Log.w(TAG, "Failed to reschedule reminder ${reminder.id}", e)
      }
    }
    return failures
  }

  /**
   * First enabled-weekday occurrence strictly after [now]. [skipTriggerMillis] names one occurrence
   * that was already delivered and must not be returned again (it is skipped, not used as a floor).
   */
  fun computeNextTriggerMillis(
    reminder: ReminderEntity,
    now: ZonedDateTime,
    skipTriggerMillis: Long? = null,
  ): Long? {
    if (reminder.daysMask == 0) return null
    for (dayOffset in 0..7) {
      val candidateDate = now.toLocalDate().plusDays(dayOffset.toLong())
      val bitIndex = dayOfWeekToBitIndex(candidateDate.dayOfWeek)
      if ((reminder.daysMask and (1 shl bitIndex)) == 0) continue

      val candidate = candidateDate
        .atTime(reminder.hour.coerceIn(0, 23), reminder.minute.coerceIn(0, 59))
        .atZone(now.zone)
      if (!candidate.isAfter(now)) continue
      val candidateMillis = candidate.toInstant().toEpochMilli()
      if (candidateMillis != skipTriggerMillis) return candidateMillis
    }
    return null
  }

  fun dayOfWeekToBitIndex(dayOfWeek: DayOfWeek): Int = dayOfWeek.value - 1 // Mon=0 .. Sun=6

  /** Extras do not take part in PendingIntent identity, so [cancel] matches the armed alarm. */
  // Shared by createPendingIntent and cancel: PendingIntent matching ignores extras, so the
  // component and request code must stay identical for cancel's FLAG_NO_CREATE lookup to work.
  private fun alarmIntent(context: Context): Intent = Intent(context, ReminderReceiver::class.java)

  private fun requestCode(reminderId: Long): Int = reminderId.toInt()

  private fun createPendingIntent(
    context: Context,
    reminderId: Long,
    triggerAtMillis: Long? = null,
  ): PendingIntent {
    val intent = alarmIntent(context).apply {
      putExtra(EXTRA_REMINDER_ID, reminderId)
      if (triggerAtMillis != null) putExtra(EXTRA_TRIGGER_AT_MILLIS, triggerAtMillis)
    }
    return PendingIntent.getBroadcast(
      context,
      requestCode(reminderId),
      intent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )
  }
}
