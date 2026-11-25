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

  @Test
  fun rescheduleAfterSlightlyEarlyDelivery_doesNotFireTheSameOccurrenceTwice() {
    val zone = ZoneId.of("Asia/Tokyo")
    val everyDay = 0b1111111
    val reminder = ReminderEntity(
      id = 2L,
      hour = 21,
      minute = 0,
      daysMask = everyDay,
      message = "毎日",
      isEnabled = true,
    )
    // Alarm delivered 10 ms before its nominal 21:00 trigger.
    val firedAt = ZonedDateTime.of(2026, 11, 23, 20, 59, 59, 990_000_000, zone)

    // Without a buffer the same 21:00 occurrence would be scheduled again (double fire).
    val naive = Instant.ofEpochMilli(ReminderScheduler.computeNextTriggerMillis(reminder, firedAt)!!).atZone(zone)
    assertEquals(23, naive.dayOfMonth)

    val buffered = Instant.ofEpochMilli(
      ReminderScheduler.computeNextTriggerMillis(
        reminder,
        firedAt.plus(ReminderScheduler.RESCHEDULE_AFTER_FIRE_BUFFER),
      )!!,
    ).atZone(zone)
    assertEquals(ZonedDateTime.of(2026, 11, 24, 21, 0, 0, 0, zone), buffered)
  }
}
