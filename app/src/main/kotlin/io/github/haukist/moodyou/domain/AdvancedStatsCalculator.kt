package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class WeekdayMoodAverage(
  val dayOfWeek: DayOfWeek,
  val averageLevel: Float,
  val entryCount: Int,
  val isBest: Boolean,
)

data class MoodStabilityResult(
  val score: Int,
  val label: String,
  val sampleCount: Int,
)

data class ActivityMoodInfluence(
  val activity: ActivityEntity,
  val averageWith: Float,
  val averageWithout: Float,
  val delta: Float,
  val entryCount: Int,
)

data class CoOccurrencePair(
  val first: ActivityEntity,
  val second: ActivityEntity,
  val count: Int,
)

data class ScaleDailyPoint(
  val date: LocalDate,
  val dayOfMonth: Int,
  val averageValue: Float,
  val entryCount: Int,
)

data class MonthlyMoodAverageBar(
  val month: Int,
  val averageLevel: Float,
  val entryCount: Int,
)

data class WeeklyReportSummary(
  val weekStart: LocalDate,
  val weekEnd: LocalDate,
  val entryCount: Int,
  val activeDays: Int,
  val averageMood: Float?,
  val deltaFromPreviousWeek: Float?,
  val weekdayAverages: List<WeekdayMoodAverage>,
  val topActivities: List<ActivityCountItem>,
)

data class MonthlyReportSummary(
  val yearMonth: YearMonth,
  val entryCount: Int,
  val activeDays: Int,
  val averageMood: Float?,
  val deltaFromPreviousMonth: Float?,
  val longestStreakInMonth: Int,
  val totalNoteChars: Int,
  val moodCounts: Map<Int, Int>,
  val topActivities: List<ActivityCountItem>,
)

data class YearlyReportSummary(
  val year: Int,
  val entryCount: Int,
  val activeDays: Int,
  val averageMood: Float?,
  val totalNoteChars: Int,
  val monthlyAverages: List<MonthlyMoodAverageBar>,
  val moodCounts: Map<Int, Int>,
  val topActivities: List<ActivityCountItem>,
)

object AdvancedStatsCalculator {

  fun calculateWeekdayMoodAverages(
    entries: List<EntryWithDetails>,
    startOfWeek: WeekStartDay,
  ): List<WeekdayMoodAverage> {
    val orderedDays = if (startOfWeek == WeekStartDay.MONDAY) {
      listOf(
        DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY,
      )
    } else {
      listOf(
        DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY,
      )
    }

    val grouped = entries.mapNotNull { item ->
      val d = parseDateOrNull(item.entry.logicalDate) ?: return@mapNotNull null
      d.dayOfWeek to item.mood.groupId.toFloat()
    }.groupBy(keySelector = { it.first }, valueTransform = { it.second })

    val raw = orderedDays.map { dow ->
      val values = grouped[dow].orEmpty()
      val avg = if (values.isEmpty()) 0f else values.sum() / values.size
      Triple(dow, avg, values.size)
    }

    val maxAvg = raw.filter { it.third > 0 }.maxOfOrNull { it.second }
    val bestDay = if (maxAvg != null) raw.firstOrNull { it.third > 0 && it.second == maxAvg }?.first else null

    return raw.map { (dow, avg, count) ->
      WeekdayMoodAverage(
        dayOfWeek = dow,
        averageLevel = avg,
        entryCount = count,
        isBest = dow == bestDay && count > 0,
      )
    }
  }

  fun calculateMoodStability(entries: List<EntryWithDetails>): MoodStabilityResult {
    if (entries.size < 2) {
      return MoodStabilityResult(score = 0, label = "データ不足", sampleCount = entries.size)
    }
    val values = entries.map { it.mood.groupId.toDouble() }
    val mean = values.average()
    val variance = values.sumOf { (it - mean) * (it - mean) } / values.size
    val stdDev = sqrt(variance)
    // Scale 0..2.0 stdDev cleanly into 0..100 (0 stdDev -> 100, ~1.6+ stdDev -> 0)
    val score = ((1.0 - (stdDev / 1.6)).coerceIn(0.0, 1.0) * 100.0).roundToInt()
    val label = when {
      score >= 80 -> "とても安定"
      score >= 60 -> "安定"
      score >= 40 -> "やや変動あり"
      else -> "変化が大きい"
    }
    return MoodStabilityResult(score = score, label = label, sampleCount = entries.size)
  }

  fun calculateActivityMoodInfluence(
    entries: List<EntryWithDetails>,
    minOccurrences: Int = 2,
  ): List<ActivityMoodInfluence> {
    if (entries.size < 2) return emptyList()
    val activityMap = linkedMapOf<Long, ActivityEntity>()
    // Mood levels are integers, so Long sums are exact; floats are used only for the averages.
    val withSums = linkedMapOf<Long, Long>()
    val withCounts = hashMapOf<Long, Int>()
    var totalSum = 0L

    // Single pass: the "without" average is derived from the overall totals, so each activity no
    // longer rescans every entry (O(N * K) instead of O(A * N * K)).
    for (entry in entries) {
      val moodScore = entry.mood.groupId.toLong()
      totalSum += moodScore
      for (act in entry.activities.distinctBy { it.id }) {
        activityMap[act.id] = act
        withSums[act.id] = (withSums[act.id] ?: 0L) + moodScore
        withCounts[act.id] = (withCounts[act.id] ?: 0) + 1
      }
    }

    return withSums.entries.mapNotNull { (actId, withSum) ->
      val withCount = withCounts.getValue(actId)
      val withoutCount = entries.size - withCount
      if (withCount < minOccurrences || withoutCount == 0) return@mapNotNull null
      val avgWith = withSum.toFloat() / withCount
      val avgWithout = (totalSum - withSum).toFloat() / withoutCount
      ActivityMoodInfluence(
        activity = activityMap.getValue(actId),
        averageWith = avgWith,
        averageWithout = avgWithout,
        delta = avgWith - avgWithout,
        entryCount = withCount,
      )
    }.sortedByDescending { abs(it.delta) }
  }

  fun calculateOftenTogether(
    entries: List<EntryWithDetails>,
    minPairCount: Int = 2,
    limit: Int = 8,
  ): List<CoOccurrencePair> {
    val pairCounts = linkedMapOf<Pair<Long, Long>, Triple<ActivityEntity, ActivityEntity, Int>>()
    for (entry in entries) {
      val acts = entry.activities.distinctBy { it.id }.sortedBy { it.id }
      for (i in 0 until acts.size) {
        for (j in i + 1 until acts.size) {
          val a = acts[i]
          val b = acts[j]
          val key = a.id to b.id
          val cur = pairCounts[key]
          pairCounts[key] = if (cur == null) {
            Triple(a, b, 1)
          } else {
            Triple(cur.first, cur.second, cur.third + 1)
          }
        }
      }
    }
    return pairCounts.values
      .filter { it.third >= minPairCount }
      .sortedWith(compareByDescending<Triple<ActivityEntity, ActivityEntity, Int>> { it.third }.thenBy { it.first.name })
      .take(limit)
      .map { CoOccurrencePair(first = it.first, second = it.second, count = it.third) }
  }

  fun calculateMonthlyScaleSeries(
    entries: List<EntryWithDetails>,
    scaleId: Long,
    yearMonth: YearMonth,
  ): List<ScaleDailyPoint> {
    return entries.mapNotNull { item ->
      val d = parseDateOrNull(item.entry.logicalDate) ?: return@mapNotNull null
      if (YearMonth.from(d) != yearMonth) return@mapNotNull null
      val scaleVal = item.scaleValues.firstOrNull { it.scaleId == scaleId } ?: return@mapNotNull null
      d to scaleVal.value.toFloat()
    }
      .groupBy(keySelector = { it.first }, valueTransform = { it.second })
      .entries
      .sortedBy { it.key }
      .map { (date, vals) ->
        ScaleDailyPoint(
          date = date,
          dayOfMonth = date.dayOfMonth,
          averageValue = vals.sum() / vals.size,
          entryCount = vals.size,
        )
      }
  }

  fun calculateYearInPixels(entries: List<EntryWithDetails>, year: Int): Map<LocalDate, Float> {
    return entries.mapNotNull { item ->
      val d = parseDateOrNull(item.entry.logicalDate) ?: return@mapNotNull null
      if (d.year != year) return@mapNotNull null
      d to item.mood.groupId.toFloat()
    }
      .groupBy(keySelector = { it.first }, valueTransform = { it.second })
      .mapValues { (_, vals) -> vals.sum() / vals.size }
  }

  fun calculateWeeklyReport(
    entries: List<EntryWithDetails>,
    weekStart: LocalDate,
    startOfWeek: WeekStartDay,
  ): WeeklyReportSummary {
    val weekEnd = weekStart.plusDays(6)
    val prevWeekStart = weekStart.minusWeeks(1)
    val prevWeekEnd = weekStart.minusDays(1)

    val currentEntries = entriesInRange(entries, weekStart, weekEnd)
    val prevEntries = entriesInRange(entries, prevWeekStart, prevWeekEnd)

    val curAvg = averageMoodOrNull(currentEntries)
    val prevAvg = averageMoodOrNull(prevEntries)
    val delta = if (curAvg != null && prevAvg != null) curAvg - prevAvg else null

    return WeeklyReportSummary(
      weekStart = weekStart,
      weekEnd = weekEnd,
      entryCount = currentEntries.size,
      activeDays = currentEntries.mapNotNull { parseDateOrNull(it.entry.logicalDate) }.toSet().size,
      averageMood = curAvg,
      deltaFromPreviousWeek = delta,
      weekdayAverages = calculateWeekdayMoodAverages(currentEntries, startOfWeek),
      topActivities = StatsCalculator.calculateActivityCounts(currentEntries).take(6),
    )
  }

  fun calculateMonthlyReport(
    entries: List<EntryWithDetails>,
    yearMonth: YearMonth,
  ): MonthlyReportSummary {
    val monthEntries = entries.filter {
      parseDateOrNull(it.entry.logicalDate)?.let { d -> YearMonth.from(d) == yearMonth } == true
    }
    val prevYm = yearMonth.minusMonths(1)
    val prevEntries = entries.filter {
      parseDateOrNull(it.entry.logicalDate)?.let { d -> YearMonth.from(d) == prevYm } == true
    }

    val curAvg = averageMoodOrNull(monthEntries)
    val prevAvg = averageMoodOrNull(prevEntries)
    val delta = if (curAvg != null && prevAvg != null) curAvg - prevAvg else null
    val activeDateSet = monthEntries.mapNotNull { parseDateOrNull(it.entry.logicalDate) }.toSet()

    return MonthlyReportSummary(
      yearMonth = yearMonth,
      entryCount = monthEntries.size,
      activeDays = activeDateSet.size,
      averageMood = curAvg,
      deltaFromPreviousMonth = delta,
      longestStreakInMonth = StatsCalculator.calculateLongestStreak(activeDateSet),
      totalNoteChars = monthEntries.sumOf { it.entry.noteTitle.length + it.entry.noteText.length },
      moodCounts = StatsCalculator.calculateMoodGroupCounts(monthEntries),
      topActivities = StatsCalculator.calculateActivityCounts(monthEntries).take(6),
    )
  }

  fun calculateYearlyReport(
    entries: List<EntryWithDetails>,
    year: Int,
  ): YearlyReportSummary {
    val yearEntries = entries.filter { parseDateOrNull(it.entry.logicalDate)?.year == year }
    val activeDates = yearEntries.mapNotNull { parseDateOrNull(it.entry.logicalDate) }.toSet()
    val byMonth = yearEntries.groupBy {
      parseDateOrNull(it.entry.logicalDate)?.monthValue ?: 0
    }
    val monthlyBars = (1..12).map { month ->
      val list = byMonth[month].orEmpty()
      val avg = if (list.isEmpty()) 0f else list.sumOf { it.mood.groupId }.toFloat() / list.size
      MonthlyMoodAverageBar(month = month, averageLevel = avg, entryCount = list.size)
    }

    return YearlyReportSummary(
      year = year,
      entryCount = yearEntries.size,
      activeDays = activeDates.size,
      averageMood = averageMoodOrNull(yearEntries),
      totalNoteChars = yearEntries.sumOf { it.entry.noteTitle.length + it.entry.noteText.length },
      monthlyAverages = monthlyBars,
      moodCounts = StatsCalculator.calculateMoodGroupCounts(yearEntries),
      topActivities = StatsCalculator.calculateActivityCounts(yearEntries).take(8),
    )
  }

  private fun entriesInRange(
    entries: List<EntryWithDetails>,
    start: LocalDate,
    end: LocalDate,
  ): List<EntryWithDetails> {
    return entries.filter { item ->
      val d = parseDateOrNull(item.entry.logicalDate) ?: return@filter false
      !d.isBefore(start) && !d.isAfter(end)
    }
  }

  private fun averageMoodOrNull(entries: List<EntryWithDetails>): Float? {
    if (entries.isEmpty()) return null
    return entries.sumOf { it.mood.groupId }.toFloat() / entries.size
  }

  private fun parseDateOrNull(raw: String): LocalDate? =
    runCatching { LogicalDateHelper.parseDate(raw) }.getOrNull()
}
