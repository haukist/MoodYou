package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class MilestoneCalculatorTest {

  @Test
  fun evaluate_yearlyMilestoneRollsForwardToNextYearAndComputesAnniversary() {
    val birthday = MilestoneEntity(
      id = 1L,
      category = "BIRTHDAY",
      title = "友人Aの誕生日",
      targetDate = "2000-03-10",
      iconKey = "cake",
      repeatYearly = true,
      notifyOnDay = true,
      notifyOneDayBefore = true,
      notifyOneWeekBefore = true,
      notifyOneMonthBefore = false,
    )

    val today = LocalDate.of(2026, 11, 23)
    val status = MilestoneCalculator.evaluate(birthday, today)!!
    assertEquals(LocalDate.of(2027, 3, 10), status.nextOccurrence)
    assertEquals(27, status.anniversaryNumber)
    assertTrue(status.daysUntil > 0)
  }

  @Test
  fun evaluate_leapDayRolloverMapsToFeb28InNonLeapYearAndTriggersDueAlerts() {
    val leapEvent = MilestoneEntity(
      id = 2L,
      category = "RELATIONSHIP",
      title = "記念日",
      targetDate = "2024-02-29",
      iconKey = "heart",
      repeatYearly = true,
      notifyOnDay = true,
      notifyOneDayBefore = true,
      notifyOneWeekBefore = false,
      notifyOneMonthBefore = false,
    )

    val status = MilestoneCalculator.evaluate(leapEvent, LocalDate.of(2026, 2, 27))!!
    assertEquals(LocalDate.of(2026, 2, 28), status.nextOccurrence)
    assertEquals(1L, status.daysUntil)

    val alerts = MilestoneCalculator.findDueAlerts(listOf(leapEvent), LocalDate.of(2026, 2, 27))
    assertEquals(1, alerts.size)
    assertEquals(MilestoneReminderKind.ONE_DAY_BEFORE, alerts.single().kind)

    val oneShotPast = leapEvent.copy(repeatYearly = false)
    val pastStatus = MilestoneCalculator.evaluate(oneShotPast, LocalDate.of(2026, 3, 1))!!
    assertNull(pastStatus.anniversaryNumber)
    assertTrue(pastStatus.daysUntil < 0)
  }
}
