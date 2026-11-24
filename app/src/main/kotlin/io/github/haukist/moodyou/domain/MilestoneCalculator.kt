package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import java.time.LocalDate
import java.time.Month
import java.time.temporal.ChronoUnit

enum class MilestoneReminderKind(val label: String) {
  ON_DAY("当日"),
  ONE_DAY_BEFORE("前日"),
  ONE_WEEK_BEFORE("1週間前"),
  ONE_MONTH_BEFORE("1ヶ月前"),
}

data class MilestoneStatus(
  val milestone: MilestoneEntity,
  val baseDate: LocalDate,
  val nextOccurrence: LocalDate,
  val daysUntil: Long,
  val daysSinceBase: Long,
  val isToday: Boolean,
  val anniversaryNumber: Int?,
)

data class DueMilestoneAlert(
  val status: MilestoneStatus,
  val kind: MilestoneReminderKind,
)

object MilestoneCalculator {

  fun evaluateAll(
    milestones: List<MilestoneEntity>,
    today: LocalDate = LocalDate.now(),
  ): List<MilestoneStatus> {
    return milestones.mapNotNull { entity ->
      evaluate(entity, today)
    }.sortedWith(
      compareBy<MilestoneStatus> { if (it.daysUntil >= 0) 0 else 1 }
        .thenBy { kotlin.math.abs(it.daysUntil) }
        .thenBy { it.milestone.sortOrder }
    )
  }

  fun evaluate(
    entity: MilestoneEntity,
    today: LocalDate = LocalDate.now(),
  ): MilestoneStatus? {
    val baseDate = runCatching { LogicalDateHelper.parseDate(entity.targetDate) }.getOrNull() ?: return null
    val nextOccurrence = if (entity.repeatYearly) {
      nextYearlyOccurrence(baseDate, today)
    } else {
      baseDate
    }
    val daysUntil = ChronoUnit.DAYS.between(today, nextOccurrence)
    val daysSinceBase = ChronoUnit.DAYS.between(baseDate, today)
    val anniversaryNumber = if (entity.repeatYearly && nextOccurrence.year > baseDate.year) {
      nextOccurrence.year - baseDate.year
    } else {
      null
    }
    return MilestoneStatus(
      milestone = entity,
      baseDate = baseDate,
      nextOccurrence = nextOccurrence,
      daysUntil = daysUntil,
      daysSinceBase = daysSinceBase,
      isToday = daysUntil == 0L,
      anniversaryNumber = anniversaryNumber,
    )
  }

  fun findDueAlerts(
    milestones: List<MilestoneEntity>,
    today: LocalDate = LocalDate.now(),
  ): List<DueMilestoneAlert> {
    val alerts = mutableListOf<DueMilestoneAlert>()
    for (status in evaluateAll(milestones, today)) {
      val m = status.milestone
      val target = status.nextOccurrence
      when {
        m.notifyOnDay && target == today -> alerts.add(DueMilestoneAlert(status, MilestoneReminderKind.ON_DAY))
        m.notifyOneDayBefore && target == today.plusDays(1) ->
          alerts.add(DueMilestoneAlert(status, MilestoneReminderKind.ONE_DAY_BEFORE))
        m.notifyOneWeekBefore && target == today.plusWeeks(1) ->
          alerts.add(DueMilestoneAlert(status, MilestoneReminderKind.ONE_WEEK_BEFORE))
        m.notifyOneMonthBefore && target == today.plusMonths(1) ->
          alerts.add(DueMilestoneAlert(status, MilestoneReminderKind.ONE_MONTH_BEFORE))
      }
    }
    return alerts
  }

  private fun nextYearlyOccurrence(baseDate: LocalDate, today: LocalDate): LocalDate {
    var candidate = safeDateInYear(baseDate.month, baseDate.dayOfMonth, today.year)
    if (candidate.isBefore(today)) {
      candidate = safeDateInYear(baseDate.month, baseDate.dayOfMonth, today.year + 1)
    }
    return candidate
  }

  private fun safeDateInYear(month: Month, dayOfMonth: Int, year: Int): LocalDate {
    val maxDay = month.length(LocalDate.of(year, 1, 1).isLeapYear)
    return LocalDate.of(year, month, dayOfMonth.coerceAtMost(maxDay))
  }
}
