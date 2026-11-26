package io.github.haukist.moodyou.reminder

import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime

class ReminderSchedulerTest {

  @Test
  fun computeNextTrigger_skipsPastTimeAndRespectsDaysMask() {
    val zone = ZoneId.of("Asia/Tokyo")
    // 2026-11-23 is Monday (bit 0)
    val now = ZonedDateTime.of(2026, 11, 23, 21, 30, 0, 0, zone)
    val wednesdayOnlyMask = 1 shl 2 // Wednesday = bit 2

    val reminder = ReminderEntity(
      id = 1L,
      hour = 21,
      minute = 0,
      daysMask = wednesdayOnlyMask,
      message = "テスト",
      isEnabled = true,
    )

    val triggerMillis = ReminderScheduler.computeNextTriggerMillis(reminder, now)
    assertNotNull(triggerMillis)
    val scheduled = Instant.ofEpochMilli(triggerMillis!!).atZone(zone)
    assertEquals(2026, scheduled.year)
    assertEquals(11, scheduled.monthValue)
    assertEquals(25, scheduled.dayOfMonth) // Wednesday
    assertEquals(21, scheduled.hour)
    assertEquals(0, scheduled.minute)

    assertNull(
      ReminderScheduler.computeNextTriggerMillis(reminder.copy(daysMask = 0), now)
    )
  }

  private val tokyo = ZoneId.of("Asia/Tokyo")

  private fun reminder(hour: Int = 21, minute: Int = 0, daysMask: Int = 0b1111111) = ReminderEntity(
    id = 2L,
    hour = hour,
    minute = minute,
    daysMask = daysMask,
    message = "毎日",
    isEnabled = true,
  )

  private fun millis(dateTime: ZonedDateTime) = dateTime.toInstant().toEpochMilli()

  private fun nextAfterFiring(reminder: ReminderEntity, now: ZonedDateTime, fired: ZonedDateTime?) =
    ReminderScheduler.nextTriggerAfterFiring(reminder, now, fired?.let(::millis))
      ?.let { Instant.ofEpochMilli(it).atZone(now.zone) }

  @Test
  fun afterFiring_slightlyEarlyDelivery_armsTheNextDayNotTheSameOccurrence() {
    val fired = ZonedDateTime.of(2026, 11, 23, 21, 0, 0, 0, tokyo)
    val deliveredAt = ZonedDateTime.of(2026, 11, 23, 20, 59, 59, 990_000_000, tokyo)

    // Without knowing the fired occurrence, the same 21:00 would be armed again (double fire).
    val naive = Instant.ofEpochMilli(ReminderScheduler.computeNextTriggerMillis(reminder(), deliveredAt)!!)
    assertEquals(fired.toInstant(), naive)

    assertEquals(fired.plusDays(1), nextAfterFiring(reminder(), deliveredAt, fired))
  }

  @Test
  fun afterFiring_clockMovedBackMoreThanTheBufferBeforeDelivery_doesNotRefire() {
    val fired = ZonedDateTime.of(2026, 11, 23, 21, 0, 0, 0, tokyo)
    val deliveredAt = fired.minusMinutes(5)

    assertEquals(fired.plusDays(1), nextAfterFiring(reminder(), deliveredAt, fired))
  }

  @Test
  fun afterFiring_deliveryDelayedIntoTheNextDay_keepsThatDaysOccurrence() {
    val fired = ZonedDateTime.of(2026, 11, 22, 21, 0, 0, 0, tokyo)
    val deliveredAt = ZonedDateTime.of(2026, 11, 23, 20, 59, 30, 0, tokyo)

    assertEquals(fired.plusDays(1), nextAfterFiring(reminder(), deliveredAt, fired))
  }

  @Test
  fun afterFiring_unknownTriggerFromOlderAlarm_fallsBackToTheBuffer() {
    val deliveredAt = ZonedDateTime.of(2026, 11, 23, 20, 59, 59, 990_000_000, tokyo)

    assertEquals(
      ZonedDateTime.of(2026, 11, 24, 21, 0, 0, 0, tokyo),
      nextAfterFiring(reminder(), deliveredAt, fired = null),
    )
  }

  @Test
  fun afterFiring_midnightReminderDeliveredJustBeforeMidnight_armsTheFollowingMidnight() {
    val fired = ZonedDateTime.of(2026, 11, 24, 0, 0, 0, 0, tokyo)
    val deliveredAt = ZonedDateTime.of(2026, 11, 23, 23, 59, 59, 990_000_000, tokyo)

    assertEquals(fired.plusDays(1), nextAfterFiring(reminder(hour = 0), deliveredAt, fired))
  }

  @Test
  fun afterFiring_singleWeekdayReminder_armsTheSameWeekdayNextWeek() {
    val mondayOnly = 1 shl 0
    val fired = ZonedDateTime.of(2026, 11, 23, 21, 0, 0, 0, tokyo) // Monday
    val deliveredAt = fired.minusNanos(10_000_000)

    assertEquals(fired.plusWeeks(1), nextAfterFiring(reminder(daysMask = mondayOnly), deliveredAt, fired))
  }

  @Test
  fun afterFiring_dstFallBack_doesNotRefireInTheRepeatedHour() {
    val newYork = ZoneId.of("America/New_York")
    // 2026-11-01 01:30 occurs twice; the alarm is armed for the first (EDT) instance.
    val fired = ZonedDateTime.of(2026, 11, 1, 1, 30, 0, 0, newYork).withEarlierOffsetAtOverlap()
    val next = nextAfterFiring(reminder(hour = 1, minute = 30), fired, fired)

    assertEquals(ZonedDateTime.of(2026, 11, 2, 1, 30, 0, 0, newYork), next)
  }

  @Test
  fun skipTrigger_clockCorrectedBackwardsAfterFiring_doesNotRearmTheFiredOccurrence() {
    val fired = ZonedDateTime.of(2026, 11, 23, 21, 0, 0, 0, tokyo)
    // Fired at 21:00:00, then the clock is corrected 3 s back and everything is rescheduled.
    val afterCorrection = fired.minusSeconds(1)

    val next = ReminderScheduler.computeNextTriggerMillis(reminder(), afterCorrection, skipTriggerMillis = millis(fired))
    assertEquals(millis(fired.plusDays(1)), next)
  }

  @Test
  fun skipTrigger_onlyExcludesThatExactOccurrence() {
    val fired = ZonedDateTime.of(2026, 11, 24, 21, 0, 0, 0, tokyo)
    // The clock was set back a whole day on purpose: the previous day's occurrence still fires.
    val now = ZonedDateTime.of(2026, 11, 23, 10, 0, 0, 0, tokyo)

    val next = ReminderScheduler.computeNextTriggerMillis(reminder(), now, skipTriggerMillis = millis(fired))
    assertEquals(millis(ZonedDateTime.of(2026, 11, 23, 21, 0, 0, 0, tokyo)), next)
  }

  @Test
  fun computeNextTrigger_maskWithoutAnyWeekdayBit_returnsNull() {
    val now = ZonedDateTime.of(2026, 11, 23, 10, 0, 0, 0, tokyo)

    assertNull(ReminderScheduler.computeNextTriggerMillis(reminder(daysMask = 1 shl 7), now))
  }
}
