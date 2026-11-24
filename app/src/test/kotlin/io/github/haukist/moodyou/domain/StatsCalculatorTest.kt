package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class StatsCalculatorTest {

  @Test
  fun currentStreak_handlesTodayYesterdayAndGaps() {
    val today = LocalDate.of(2026, 11, 23)
    assertEquals(0, StatsCalculator.calculateCurrentStreak(emptySet(), today))

    // Ending today
    val activeDates = setOf(
      LocalDate.of(2026, 11, 20),
      LocalDate.of(2026, 11, 21),
      LocalDate.of(2026, 11, 22),
      LocalDate.of(2026, 11, 23),
    )
    assertEquals(4, StatsCalculator.calculateCurrentStreak(activeDates, today))

    // Ending yesterday still keeps streak alive
    val yesterdayDates = setOf(
      LocalDate.of(2026, 11, 21),
      LocalDate.of(2026, 11, 22),
    )
    assertEquals(2, StatsCalculator.calculateCurrentStreak(yesterdayDates, today))

    // Gap before yesterday resets current streak
    val staleDates = setOf(LocalDate.of(2026, 11, 20))
    assertEquals(0, StatsCalculator.calculateCurrentStreak(staleDates, today))
  }

  @Test
  fun longestStreak_findsLongestRunAcrossMultipleSegments() {
    val dates = setOf(
      LocalDate.of(2026, 11, 1),
      LocalDate.of(2026, 11, 2),
      LocalDate.of(2026, 11, 5),
      LocalDate.of(2026, 11, 6),
      LocalDate.of(2026, 11, 7),
      LocalDate.of(2026, 11, 8),
      LocalDate.of(2026, 11, 12),
    )
    assertEquals(4, StatsCalculator.calculateLongestStreak(dates))
  }

  @Test
  fun recentDaysStatus_returnsTrailingStripWithTodayMarked() {
    val today = LocalDate.of(2026, 11, 23)
    val logged = setOf(LocalDate.of(2026, 11, 21), LocalDate.of(2026, 11, 23))
    val strip = StatsCalculator.recentDaysStatus(logged, today, count = 5)
    assertEquals(5, strip.size)
    assertFalse(strip[0].hasEntry)
    assertTrue(strip[2].hasEntry)
    assertFalse(strip[2].isToday)
    assertTrue(strip[4].hasEntry)
    assertTrue(strip[4].isToday)
  }

  @Test
  fun monthlyMoodSeries_averagesSameDayAndFiltersMonth() {
    val rad = MoodEntity(id = 1, groupId = 5, name = "最高", iconKey = "mood_5", sortOrder = 0)
    val meh = MoodEntity(id = 2, groupId = 3, name = "普通", iconKey = "mood_3", sortOrder = 0)
    val good = MoodEntity(id = 3, groupId = 4, name = "良い", iconKey = "mood_4", sortOrder = 0)

    val entries = listOf(
      sampleEntry(1L, "2026-11-10", rad),
      sampleEntry(2L, "2026-11-10", meh), // avg = 4.0f
      sampleEntry(3L, "2026-11-05", good), // avg = 4.0f
      sampleEntry(4L, "2026-10-31", rad), // other month -> excluded
    )

    val series = StatsCalculator.calculateMonthlyMoodSeries(entries, YearMonth.of(2026, 11))
    assertEquals(2, series.size)
    assertEquals(5, series[0].dayOfMonth)
    assertEquals(4.0f, series[0].averageLevel, 0.001f)
    assertEquals(10, series[1].dayOfMonth)
    assertEquals(4.0f, series[1].averageLevel, 0.001f)
    assertEquals(2, series[1].entryCount)
  }

  @Test
  fun moodAndActivityCounts_aggregatesCorrectly() {
    val rad = MoodEntity(id = 1, groupId = 5, name = "最高", iconKey = "mood_5", sortOrder = 0)
    val bad = MoodEntity(id = 2, groupId = 2, name = "悪い", iconKey = "mood_2", sortOrder = 0)
    val walk = ActivityEntity(id = 10, groupId = 1, name = "散歩", iconKey = "walk", sortOrder = 0)
    val read = ActivityEntity(id = 11, groupId = 2, name = "読書", iconKey = "book", sortOrder = 1)

    val entries = listOf(
      sampleEntry(1L, "2026-11-01", rad, listOf(walk, read)),
      sampleEntry(2L, "2026-11-02", rad, listOf(walk)),
      sampleEntry(3L, "2026-11-03", bad, emptyList()),
    )

    val moodCounts = StatsCalculator.calculateMoodGroupCounts(entries)
    assertEquals(2, moodCounts[5])
    assertEquals(0, moodCounts[4])
    assertEquals(1, moodCounts[2])

    val actCounts = StatsCalculator.calculateActivityCounts(entries)
    assertEquals(2, actCounts.size)
    assertEquals("散歩", actCounts[0].activity.name)
    assertEquals(2, actCounts[0].count)
    assertEquals("読書", actCounts[1].activity.name)
    assertEquals(1, actCounts[1].count)
  }

  private fun sampleEntry(
    id: Long,
    logicalDate: String,
    mood: MoodEntity,
    activities: List<ActivityEntity> = emptyList(),
  ) = EntryWithDetails(
    entry = EntryEntity(
      id = id,
      moodId = mood.id,
      timestampUtc = 1_700_000_000_000L + id,
      logicalDate = logicalDate,
      createdAt = 1_700_000_000_000L,
      updatedAt = 1_700_000_000_000L,
    ),
    mood = mood,
    activities = activities,
  )
}
