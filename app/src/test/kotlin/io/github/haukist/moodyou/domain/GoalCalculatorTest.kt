package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class GoalCalculatorTest {
  private val moodGood = MoodEntity(id = 1L, groupId = 4, name = "良い", iconKey = "mood_4", sortOrder = 0)
  private val runActivity = ActivityEntity(id = 10L, groupId = 1L, name = "運動", iconKey = "fitness", sortOrder = 0)

  @Test
  fun dailyGoal_computesStreakRankAndRecent7Days() {
    val goal = GoalEntity(
      id = 1L,
      activityId = 10L,
      title = "毎日運動する",
      repeatType = GoalEntity.REPEAT_DAILY,
      targetCount = 1,
    )
    val today = LocalDate.of(2026, 11, 23)
    val entries = listOf(
      entryWithActivity(1L, "2026-11-23"),
      entryWithActivity(2L, "2026-11-22"),
      entryWithActivity(3L, "2026-11-21"),
      entryWithActivity(4L, "2026-11-18"), // gap before 21
    )

    val progress = GoalCalculator.calculateProgress(goal, runActivity, entries, today)
    assertTrue(progress.isCurrentPeriodMet)
    assertEquals(1, progress.currentPeriodCount)
    assertEquals(3, progress.currentStreak)
    assertEquals(3, progress.longestStreak)
    assertEquals(4, progress.totalCompletedPeriods)
    assertEquals(GoalRank.TALENT, progress.rank)
    assertEquals(7, progress.recent7Days.size)
    assertTrue(progress.recent7Days.last()) // today
    assertFalse(progress.recent7Days[0]) // Nov 17
  }

  @Test
  fun weeklyGoal_tracksWeeklyTargetsAndWeekBoundaries() {
    val goal = GoalEntity(
      id = 2L,
      activityId = 10L,
      title = "週に2回運動する",
      repeatType = GoalEntity.REPEAT_WEEKLY_X,
      targetCount = 2,
    )
    // Mon 2026-11-23 (new week) vs prev week (Mon 2026-11-16..Sun 2026-11-22)
    val today = LocalDate.of(2026, 11, 23)
    val entries = listOf(
      entryWithActivity(1L, "2026-11-23"), // 1 of 2 in current week
      entryWithActivity(2L, "2026-11-20"), // prev week #1
      entryWithActivity(3L, "2026-11-18"), // prev week #2 -> prev week met!
      entryWithActivity(4L, "2026-11-12"), // 2 weeks ago #1
      entryWithActivity(5L, "2026-11-10"), // 2 weeks ago #2 -> met!
    )

    val progress = GoalCalculator.calculateProgress(
      goal = goal,
      activity = runActivity,
      entries = entries,
      today = today,
      startOfWeek = WeekStartDay.MONDAY,
    )
    assertFalse(progress.isCurrentPeriodMet)
    assertEquals(1, progress.currentPeriodCount)
    assertEquals(2, progress.currentStreak) // 2 consecutive previous weeks stay alive!
    assertEquals(2, progress.longestStreak)
    assertEquals("今週", progress.periodLabel)
    // A weekly goal marks any day with the activity, even below the weekly target.
    assertTrue(progress.recent7Days.last())
  }

  @Test
  fun monthlyGoal_countsEntriesAcrossMonth() {
    val goal = GoalEntity(
      id = 3L,
      activityId = 10L,
      title = "月2回以上",
      repeatType = GoalEntity.REPEAT_MONTHLY_X,
      targetCount = 2,
    )
    val today = LocalDate.of(2026, 11, 23)
    val entries = listOf(
      entryWithActivity(1L, "2026-11-05"),
      entryWithActivity(2L, "2026-11-20"),
      entryWithActivity(3L, "2026-10-02"),
      entryWithActivity(4L, "2026-10-15"),
    )

    val progress = GoalCalculator.calculateProgress(goal, runActivity, entries, today)
    assertTrue(progress.isCurrentPeriodMet)
    assertEquals(2, progress.currentPeriodCount)
    assertEquals(2, progress.currentStreak)
    assertEquals(GoalRank.ROOKIE, progress.rank)
  }

  @Test
  fun dailyGoalWithHigherTarget_marksOnlyDaysThatMetTheTarget() {
    val goal = GoalEntity(
      id = 2L,
      activityId = 10L,
      title = "1日2回運動する",
      repeatType = GoalEntity.REPEAT_DAILY,
      targetCount = 2,
    )
    val today = LocalDate.of(2026, 11, 23)
    val entries = listOf(
      entryWithActivity(1L, "2026-11-23"),
      entryWithActivity(2L, "2026-11-23"),
      entryWithActivity(3L, "2026-11-22"), // only once: not met
    )

    val progress = GoalCalculator.calculateProgress(goal, runActivity, entries, today)

    assertTrue(progress.recent7Days.last()) // Nov 23: 2 of 2
    assertFalse(progress.recent7Days[5]) // Nov 22: 1 of 2
    assertEquals(1, progress.currentStreak)
  }

  private fun entryWithActivity(id: Long, date: String): EntryWithDetails {
    return EntryWithDetails(
      entry = EntryEntity(
        id = id,
        moodId = moodGood.id,
        timestampUtc = 1_795_000_000_000L + id,
        logicalDate = date,
        createdAt = 1_795_000_000_000L,
        updatedAt = 1_795_000_000_000L,
      ),
      mood = moodGood,
      activities = listOf(runActivity),
    )
  }
}
