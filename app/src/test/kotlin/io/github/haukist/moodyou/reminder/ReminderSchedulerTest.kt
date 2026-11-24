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
}
