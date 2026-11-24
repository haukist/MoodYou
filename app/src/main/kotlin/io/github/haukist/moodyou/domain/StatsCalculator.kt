package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import java.time.LocalDate
import java.time.YearMonth

data class DayStreakStatus(
  val date: LocalDate,
  val hasEntry: Boolean,
  val isToday: Boolean,
)

data class DailyMoodPoint(
  val date: LocalDate,
  val dayOfMonth: Int,
  val averageLevel: Float,
  val entryCount: Int,
)

data class ActivityCountItem(
  val activity: ActivityEntity,
  val count: Int,
)

object StatsCalculator {

  /** Counts consecutive logged days ending at [today], or yesterday if [today] has no entry yet. */
  fun calculateCurrentStreak(dates: Set<LocalDate>, today: LocalDate): Int {
    if (dates.isEmpty()) return 0
    var cursor = when {
      today in dates -> today
      today.minusDays(1) in dates -> today.minusDays(1)
      else -> return 0
    }
    var streak = 0
    while (cursor in dates) {
      streak++
      cursor = cursor.minusDays(1)
    }
    return streak
  }

  /** Finds the longest uninterrupted sequence of consecutive dates in [dates]. */
  fun calculateLongestStreak(dates: Set<LocalDate>): Int {
    if (dates.isEmpty()) return 0
    val sorted = dates.sorted()
    var best = 1
    var current = 1
    for (i in 1 until sorted.size) {
      if (sorted[i] == sorted[i - 1].plusDays(1)) {
        current++
        if (current > best) best = current
      } else {
        current = 1
      }
    }
    return best
  }

  /** Builds a trailing [count]-day strip ending at [today]. */
  fun recentDaysStatus(
    dates: Set<LocalDate>,
    today: LocalDate,
    count: Int = 7,
  ): List<DayStreakStatus> {
    return (count - 1 downTo 0).map { offset ->
      val d = today.minusDays(offset.toLong())
      DayStreakStatus(date = d, hasEntry = d in dates, isToday = d == today)
    }
  }

  /** Aggregates average mood level (1f..5f) per logged day within [yearMonth]. */
  fun calculateMonthlyMoodSeries(
    entries: List<EntryWithDetails>,
    yearMonth: YearMonth,
  ): List<DailyMoodPoint> {
    return entries
      .mapNotNull { item ->
        val parsedDate = runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }.getOrNull()
        if (parsedDate != null && YearMonth.from(parsedDate) == yearMonth) {
          parsedDate to item.mood.groupId.toFloat()
        } else {
          null
        }
      }
      .groupBy(keySelector = { it.first }, valueTransform = { it.second })
      .entries
      .sortedBy { it.key }
      .map { (date, levels) ->
        DailyMoodPoint(
          date = date,
          dayOfMonth = date.dayOfMonth,
          averageLevel = levels.sum() / levels.size,
          entryCount = levels.size,
        )
      }
  }

  /** Counts entries per mood tier (5 down to 1). */
  fun calculateMoodGroupCounts(entries: List<EntryWithDetails>): Map<Int, Int> {
    val counts = (5 downTo 1).associateWith { 0 }.toMutableMap()
    for (item in entries) {
      val group = item.mood.groupId.coerceIn(1, 5)
      counts[group] = (counts[group] ?: 0) + 1
    }
    return counts
  }

  /** Aggregates activity occurrence counts across [entries], sorted highest count first. */
  fun calculateActivityCounts(entries: List<EntryWithDetails>): List<ActivityCountItem> {
    val map = linkedMapOf<Long, Pair<ActivityEntity, Int>>()
    for (entry in entries) {
      for (activity in entry.activities) {
        val current = map[activity.id]
        map[activity.id] = if (current == null) {
          activity to 1
        } else {
          current.first to (current.second + 1)
        }
      }
    }
    return map.values
      .map { ActivityCountItem(activity = it.first, count = it.second) }
      .sortedWith(compareByDescending<ActivityCountItem> { it.count }.thenBy { it.activity.name })
  }
}
