package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.temporal.TemporalAdjusters

enum class GoalRank(val label: String, val minCompletions: Int) {
  ROOKIE("ルーキー", 0),
  TALENT("タレント", 3),
  SKILLED("熟練", 7),
  SEASONED("ベテラン", 14),
  PRODIGY("達人", 30),
  EXPERT("エキスパート", 60),
  GURU("グル", 100),
  ;

  companion object {
    fun forCompletions(totalCompleted: Int): GoalRank {
      return entries.lastOrNull { totalCompleted >= it.minCompletions } ?: ROOKIE
    }
  }
}

data class GoalProgress(
  val goal: GoalEntity,
  val activity: ActivityEntity?,
  val currentPeriodCount: Int,
  val targetCount: Int,
  val periodLabel: String,
  val isCurrentPeriodMet: Boolean,
  val currentStreak: Int,
  val longestStreak: Int,
  val totalCompletedPeriods: Int,
  val rank: GoalRank,
  val recent7Days: List<Boolean>,
) {
  val fraction: Float
    get() = if (targetCount <= 0) 0f else (currentPeriodCount.toFloat() / targetCount).coerceIn(0f, 1f)
}

data class GoalPreset(
  val category: String,
  val title: String,
  val activityName: String,
  val iconKey: String,
  val repeatType: String,
  val targetCount: Int,
)

object GoalPresets {
  val all: List<GoalPreset> = listOf(
    GoalPreset(
      category = "体を鍛える",
      title = "毎日運動する",
      activityName = "運動",
      iconKey = "fitness",
      repeatType = GoalEntity.REPEAT_DAILY,
      targetCount = 1,
    ),
    GoalPreset(
      category = "睡眠を改善",
      title = "毎日早寝を心がける",
      activityName = "早寝",
      iconKey = "sleep",
      repeatType = GoalEntity.REPEAT_DAILY,
      targetCount = 1,
    ),
    GoalPreset(
      category = "ストレスを低減",
      title = "毎日瞑想で整える",
      activityName = "瞑想",
      iconKey = "meditation",
      repeatType = GoalEntity.REPEAT_DAILY,
      targetCount = 1,
    ),
    GoalPreset(
      category = "自己成長",
      title = "週に3回読書する",
      activityName = "読書",
      iconKey = "book",
      repeatType = GoalEntity.REPEAT_WEEKLY_X,
      targetCount = 3,
    ),
    GoalPreset(
      category = "健康的な生活",
      title = "週に4回自炊する",
      activityName = "自炊",
      iconKey = "cook",
      repeatType = GoalEntity.REPEAT_WEEKLY_X,
      targetCount = 4,
    ),
    GoalPreset(
      category = "リフレッシュ",
      title = "週に3回散歩する",
      activityName = "散歩",
      iconKey = "walk",
      repeatType = GoalEntity.REPEAT_WEEKLY_X,
      targetCount = 3,
    ),
  )
}

object GoalCalculator {

  fun repeatSummaryLabel(goal: GoalEntity): String = when (goal.repeatType) {
    GoalEntity.REPEAT_DAILY -> if (goal.targetCount <= 1) "毎日" else "毎日 ${goal.targetCount}回"
    GoalEntity.REPEAT_WEEKLY_X -> "週 ${goal.targetCount}回"
    GoalEntity.REPEAT_MONTHLY_X -> "月 ${goal.targetCount}回"
    else -> "毎日"
  }

  fun calculateProgress(
    goal: GoalEntity,
    activity: ActivityEntity?,
    entries: List<EntryWithDetails>,
    today: LocalDate = LocalDate.now(),
    startOfWeek: WeekStartDay = WeekStartDay.SUNDAY,
  ): GoalProgress {
    val matchingDates = entries.mapNotNull { item ->
      if (item.activities.any { it.id == goal.activityId }) {
        runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }.getOrNull()
      } else {
        null
      }
    }
    return calculateProgressFromDates(goal, activity, matchingDates, today, startOfWeek)
  }

  /**
   * Same as [calculateProgress] for callers that already have the logical date of every entry
   * tagged with the goal's activity (one element per entry), e.g. from a narrow DB query.
   */
  fun calculateProgressFromDates(
    goal: GoalEntity,
    activity: ActivityEntity?,
    matchingDates: List<LocalDate>,
    today: LocalDate = LocalDate.now(),
    startOfWeek: WeekStartDay = WeekStartDay.SUNDAY,
  ): GoalProgress {
    val target = goal.targetCount.coerceAtLeast(1)
    val countsByDate = matchingDates.groupingBy { it }.eachCount()
    // For a daily goal a day is marked done only when it met the daily target (matching the
    // streak); weekly and monthly goals mark any day with the activity.
    val dayThreshold = when (goal.repeatType) {
      GoalEntity.REPEAT_WEEKLY_X, GoalEntity.REPEAT_MONTHLY_X -> 1
      else -> target
    }
    val recent7Days = (6 downTo 0).map { offset ->
      val d = today.minusDays(offset.toLong())
      (countsByDate[d] ?: 0) >= dayThreshold
    }

    return when (goal.repeatType) {
      GoalEntity.REPEAT_WEEKLY_X -> calculateWeekly(
        goal = goal,
        activity = activity,
        target = target,
        matchingDates = matchingDates,
        today = today,
        startOfWeek = startOfWeek,
        recent7Days = recent7Days,
      )
      GoalEntity.REPEAT_MONTHLY_X -> calculateMonthly(
        goal = goal,
        activity = activity,
        target = target,
        matchingDates = matchingDates,
        today = today,
        recent7Days = recent7Days,
      )
      else -> calculateDaily(
        goal = goal,
        activity = activity,
        target = target,
        countsByDate = countsByDate,
        today = today,
        recent7Days = recent7Days,
      )
    }
  }

  private fun calculateDaily(
    goal: GoalEntity,
    activity: ActivityEntity?,
    target: Int,
    countsByDate: Map<LocalDate, Int>,
    today: LocalDate,
    recent7Days: List<Boolean>,
  ): GoalProgress {
    val metDates = countsByDate.filterValues { it >= target }.keys
    val currentCount = countsByDate[today] ?: 0
    val isMet = currentCount >= target

    var currentStreak = 0
    var cursor = when {
      today in metDates -> today
      today.minusDays(1) in metDates -> today.minusDays(1)
      else -> null
    }
    while (cursor != null && cursor in metDates) {
      currentStreak++
      cursor = cursor.minusDays(1)
    }

    val longestStreak = computeLongestConsecutive(metDates.sorted()) { prev, curr ->
      curr == prev.plusDays(1)
    }

    return GoalProgress(
      goal = goal,
      activity = activity,
      currentPeriodCount = currentCount,
      targetCount = target,
      periodLabel = "今日",
      isCurrentPeriodMet = isMet,
      currentStreak = currentStreak,
      longestStreak = longestStreak,
      totalCompletedPeriods = metDates.size,
      rank = GoalRank.forCompletions(metDates.size),
      recent7Days = recent7Days,
    )
  }

  private fun calculateWeekly(
    goal: GoalEntity,
    activity: ActivityEntity?,
    target: Int,
    matchingDates: List<LocalDate>,
    today: LocalDate,
    startOfWeek: WeekStartDay,
    recent7Days: List<Boolean>,
  ): GoalProgress {
    val firstDay = if (startOfWeek == WeekStartDay.MONDAY) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
    val countsByWeek = matchingDates.groupingBy { it.with(TemporalAdjusters.previousOrSame(firstDay)) }.eachCount()
    val metWeeks = countsByWeek.filterValues { it >= target }.keys
    val currentWeek = today.with(TemporalAdjusters.previousOrSame(firstDay))
    val prevWeek = currentWeek.minusWeeks(1)
    val currentCount = countsByWeek[currentWeek] ?: 0
    val isMet = currentCount >= target

    var currentStreak = 0
    var cursor = when {
      currentWeek in metWeeks -> currentWeek
      prevWeek in metWeeks -> prevWeek
      else -> null
    }
    while (cursor != null && cursor in metWeeks) {
      currentStreak++
      cursor = cursor.minusWeeks(1)
    }

    val longestStreak = computeLongestConsecutive(metWeeks.sorted()) { prev, curr ->
      curr == prev.plusWeeks(1)
    }

    return GoalProgress(
      goal = goal,
      activity = activity,
      currentPeriodCount = currentCount,
      targetCount = target,
      periodLabel = "今週",
      isCurrentPeriodMet = isMet,
      currentStreak = currentStreak,
      longestStreak = longestStreak,
      totalCompletedPeriods = metWeeks.size,
      rank = GoalRank.forCompletions(metWeeks.size),
      recent7Days = recent7Days,
    )
  }

  private fun calculateMonthly(
    goal: GoalEntity,
    activity: ActivityEntity?,
    target: Int,
    matchingDates: List<LocalDate>,
    today: LocalDate,
    recent7Days: List<Boolean>,
  ): GoalProgress {
    val countsByMonth = matchingDates.groupingBy { YearMonth.from(it) }.eachCount()
    val metMonths = countsByMonth.filterValues { it >= target }.keys
    val currentMonth = YearMonth.from(today)
    val prevMonth = currentMonth.minusMonths(1)
    val currentCount = countsByMonth[currentMonth] ?: 0
    val isMet = currentCount >= target

    var currentStreak = 0
    var cursor = when {
      currentMonth in metMonths -> currentMonth
      prevMonth in metMonths -> prevMonth
      else -> null
    }
    while (cursor != null && cursor in metMonths) {
      currentStreak++
      cursor = cursor.minusMonths(1)
    }

    val longestStreak = computeLongestConsecutive(metMonths.sorted()) { prev, curr ->
      curr == prev.plusMonths(1)
    }

    return GoalProgress(
      goal = goal,
      activity = activity,
      currentPeriodCount = currentCount,
      targetCount = target,
      periodLabel = "今月",
      isCurrentPeriodMet = isMet,
      currentStreak = currentStreak,
      longestStreak = longestStreak,
      totalCompletedPeriods = metMonths.size,
      rank = GoalRank.forCompletions(metMonths.size),
      recent7Days = recent7Days,
    )
  }

  private fun <T> computeLongestConsecutive(
    sorted: List<T>,
    isAdjacent: (prev: T, curr: T) -> Boolean,
  ): Int {
    if (sorted.isEmpty()) return 0
    var best = 1
    var run = 1
    for (i in 1 until sorted.size) {
      if (isAdjacent(sorted[i - 1], sorted[i])) {
        run++
        if (run > best) best = run
      } else {
        run = 1
      }
    }
    return best
  }
}
