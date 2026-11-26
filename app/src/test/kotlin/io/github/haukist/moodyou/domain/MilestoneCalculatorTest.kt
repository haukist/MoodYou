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

  private fun monthBeforeOnly(targetDate: String, repeatYearly: Boolean = false) = MilestoneEntity(
    id = 10L,
    category = "OTHER",
    title = "月末イベント",
    targetDate = targetDate,
    iconKey = "event",
    repeatYearly = repeatYearly,
    notifyOnDay = false,
    notifyOneDayBefore = false,
    notifyOneWeekBefore = false,
    notifyOneMonthBefore = true,
  )

  private fun monthBeforeAlertDays(milestone: MilestoneEntity, from: LocalDate, to: LocalDate): List<LocalDate> =
    generateSequence(from) { it.plusDays(1) }
      .takeWhile { !it.isAfter(to) }
      .filter { day ->
        MilestoneCalculator.findDueAlerts(listOf(milestone), day)
          .any { it.kind == MilestoneReminderKind.ONE_MONTH_BEFORE }
      }
      .toList()

  @Test
  fun oneMonthBefore_firesExactlyOnceForMonthEndTargets() {
    val start = LocalDate.of(2026, 1, 1)
    val end = LocalDate.of(2026, 12, 31)
    val expected = mapOf(
      "2026-03-29" to LocalDate.of(2026, 2, 28),
      "2026-03-30" to LocalDate.of(2026, 2, 28),
      "2026-03-31" to LocalDate.of(2026, 2, 28),
      "2026-05-31" to LocalDate.of(2026, 4, 30),
      "2026-07-31" to LocalDate.of(2026, 6, 30),
      "2026-10-31" to LocalDate.of(2026, 9, 30),
      "2026-12-31" to LocalDate.of(2026, 11, 30),
    )
    expected.forEach { (target, alertDay) ->
      assertEquals("target $target", listOf(alertDay), monthBeforeAlertDays(monthBeforeOnly(target), start, end))
    }
  }

  @Test
  fun oneMonthBefore_feb28InCommonYearIsNotRepeatedAcrossLateJanuary() {
    val days = monthBeforeAlertDays(
      monthBeforeOnly("2026-02-28"),
      LocalDate.of(2026, 1, 1),
      LocalDate.of(2026, 2, 28),
    )
    assertEquals(listOf(LocalDate.of(2026, 1, 28)), days)
  }

  @Test
  fun oneMonthBefore_leapYearMonthEndTargetsFireOnceOnFeb29() {
    val start = LocalDate.of(2024, 1, 1)
    val end = LocalDate.of(2024, 12, 31)
    listOf("2024-03-29", "2024-03-30", "2024-03-31").forEach { target ->
      assertEquals(
        "leap target $target",
        listOf(LocalDate.of(2024, 2, 29)),
        monthBeforeAlertDays(monthBeforeOnly(target), start, end),
      )
    }
    assertEquals(
      listOf(LocalDate.of(2024, 1, 29)),
      monthBeforeAlertDays(monthBeforeOnly("2024-02-29"), start, end),
    )
  }

  @Test
  fun oneMonthBefore_yearlyLeapDayFollowsFeb28InCommonYearsAndFeb29InLeapYears() {
    val yearlyLeapDay = monthBeforeOnly("2024-02-29", repeatYearly = true)
    assertEquals(
      listOf(LocalDate.of(2025, 1, 28)),
      monthBeforeAlertDays(yearlyLeapDay, LocalDate.of(2025, 1, 1), LocalDate.of(2025, 3, 1)),
    )
    assertEquals(
      listOf(LocalDate.of(2028, 1, 29)),
      monthBeforeAlertDays(yearlyLeapDay, LocalDate.of(2028, 1, 1), LocalDate.of(2028, 3, 1)),
    )
  }

  @Test
  fun oneMonthBefore_yearlyJanuaryTargetFiresOnceAcrossYearBoundary() {
    val yearly = monthBeforeOnly("2020-01-31", repeatYearly = true)
    assertEquals(
      listOf(LocalDate.of(2026, 12, 31)),
      monthBeforeAlertDays(yearly, LocalDate.of(2026, 12, 1), LocalDate.of(2027, 1, 31)),
    )
    val alert = MilestoneCalculator.findDueAlerts(listOf(yearly), LocalDate.of(2026, 12, 31)).single()
    assertEquals(LocalDate.of(2027, 1, 31), alert.status.nextOccurrence)
    assertEquals(7, alert.status.anniversaryNumber)
  }

  @Test
  fun yearlyMilestoneWithFutureBaseDate_remindersWaitForFirstOccurrenceThenRepeat() {
    val future = MilestoneEntity(
      id = 12L,
      category = "RELATIONSHIP",
      title = "結婚式",
      targetDate = "2027-08-15",
      iconKey = "heart",
      repeatYearly = true,
      notifyOnDay = true,
      notifyOneDayBefore = false,
      notifyOneWeekBefore = false,
      notifyOneMonthBefore = true,
    )
    val alerts = generateSequence(LocalDate.of(2026, 1, 1)) { it.plusDays(1) }
      .takeWhile { !it.isAfter(LocalDate.of(2027, 8, 15)) }
      .flatMap { day -> MilestoneCalculator.findDueAlerts(listOf(future), day).map { day to it } }
      .toList()
    assertEquals(
      listOf(
        LocalDate.of(2027, 7, 15) to MilestoneReminderKind.ONE_MONTH_BEFORE,
        LocalDate.of(2027, 8, 15) to MilestoneReminderKind.ON_DAY,
      ),
      alerts.map { (day, alert) -> day to alert.kind },
    )
    assertNull(alerts.last().second.status.anniversaryNumber)

    val afterFirst = MilestoneCalculator.evaluate(future, LocalDate.of(2027, 8, 16))!!
    assertEquals(LocalDate.of(2028, 8, 15), afterFirst.nextOccurrence)
    assertEquals(1, afterFirst.anniversaryNumber)
  }

  @Test
  fun evaluate_yearlyMilestoneWithFutureBaseDateDoesNotFireAYearEarly() {
    val future = MilestoneEntity(
      id = 11L,
      category = "RELATIONSHIP",
      title = "結婚式",
      targetDate = "2027-08-15",
      iconKey = "heart",
      repeatYearly = true,
      notifyOnDay = true,
      notifyOneDayBefore = false,
      notifyOneWeekBefore = false,
      notifyOneMonthBefore = false,
    )
    val today = LocalDate.of(2026, 8, 1)
    val status = MilestoneCalculator.evaluate(future, today)!!
    assertEquals(LocalDate.of(2027, 8, 15), status.nextOccurrence)
    assertNull(status.anniversaryNumber)
    assertTrue(MilestoneCalculator.findDueAlerts(listOf(future), LocalDate.of(2026, 8, 15)).isEmpty())
    assertEquals(1, MilestoneCalculator.findDueAlerts(listOf(future), LocalDate.of(2027, 8, 15)).size)
  }
}
