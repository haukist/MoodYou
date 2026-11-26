package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryScaleValueEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

class AdvancedStatsCalculatorTest {
  private val rad = MoodEntity(1L, 5, "最高", "mood_5", 0)
  private val good = MoodEntity(2L, 4, "良い", "mood_4", 0)
  private val bad = MoodEntity(3L, 2, "悪い", "mood_2", 0)

  private val exercise = ActivityEntity(10L, 1L, "運動", "fitness", 0)
  private val book = ActivityEntity(11L, 1L, "読書", "book", 0)
  private val tired = ActivityEntity(12L, 1L, "疲れ", "tired", 0)

  @Test
  fun stability_returnsHighScoreForConsistentMoodsAndLowerForSwings() {
    val stableEntries = listOf(
      entry(1L, "2026-11-20", good),
      entry(2L, "2026-11-21", good),
      entry(3L, "2026-11-22", rad),
    )
    val swingEntries = listOf(
      entry(1L, "2026-11-20", rad),
      entry(2L, "2026-11-21", bad),
      entry(3L, "2026-11-22", rad),
      entry(4L, "2026-11-23", bad),
    )

    val stable = AdvancedStatsCalculator.calculateMoodStability(stableEntries)
    val swing = AdvancedStatsCalculator.calculateMoodStability(swingEntries)
    assertTrue(stable.score > swing.score)
    assertTrue(stable.score >= 70)
  }

  @Test
  fun influenceAndOftenTogether_computePositiveAndNegativeDeltasAndPairs() {
    val entries = listOf(
      entry(1L, "2026-11-18", rad, listOf(exercise, book)),
      entry(2L, "2026-11-19", rad, listOf(exercise, book)),
      entry(3L, "2026-11-20", bad, listOf(tired)),
      entry(4L, "2026-11-21", bad, listOf(tired)),
    )

    val influences = AdvancedStatsCalculator.calculateActivityMoodInfluence(entries, minOccurrences = 2)
    val exInf = influences.first { it.activity.id == exercise.id }
    val tiredInf = influences.first { it.activity.id == tired.id }
    assertTrue(exInf.delta > 2f)
    assertTrue(tiredInf.delta < -2f)
    // The single-pass "without" average matches the definition: mean mood of entries lacking it.
    val withoutExercise = entries.filter { e -> e.activities.none { it.id == exercise.id } }
    assertEquals(
      withoutExercise.map { it.mood.groupId.toFloat() }.average().toFloat(),
      exInf.averageWithout,
      1e-4f,
    )
    // An activity present in every entry has no "without" baseline and is skipped.
    val everywhere = entries.map { e -> e.copy(activities = e.activities + book) }
    assertTrue(
      AdvancedStatsCalculator.calculateActivityMoodInfluence(everywhere, minOccurrences = 1)
        .none { it.activity.id == book.id },
    )

    val pairs = AdvancedStatsCalculator.calculateOftenTogether(entries, minPairCount = 2)
    assertEquals(1, pairs.size)
    assertEquals(2, pairs[0].count)
  }

  @Test
  fun weekdayAveragesAndYearInPixelsAndReports_aggregateCorrectly() {
    // 2026-11-22 is Sunday, 2026-11-23 is Monday
    val entries = listOf(
      entry(1L, "2026-11-22", good, listOf(book), scaleVal = 4),
      entry(2L, "2026-11-23", rad, listOf(exercise), scaleVal = 5),
    )

    val weekdays = AdvancedStatsCalculator.calculateWeekdayMoodAverages(entries, WeekStartDay.SUNDAY)
    assertEquals(DayOfWeek.SUNDAY, weekdays.first().dayOfWeek)
    val monday = weekdays.first { it.dayOfWeek == DayOfWeek.MONDAY }
    assertEquals(5f, monday.averageLevel, 0.01f)
    assertTrue(monday.isBest)

    val pixels = AdvancedStatsCalculator.calculateYearInPixels(entries, 2026)
    assertEquals(4f, pixels[LocalDate.of(2026, 11, 22)] ?: 0f, 0.01f)
    assertEquals(5f, pixels[LocalDate.of(2026, 11, 23)] ?: 0f, 0.01f)

    val scaleSeries = AdvancedStatsCalculator.calculateMonthlyScaleSeries(
      entries = entries,
      scaleId = 1L,
      yearMonth = YearMonth.of(2026, 11),
    )
    assertEquals(2, scaleSeries.size)
    assertEquals(5f, scaleSeries[1].averageValue, 0.01f)

    val monthly = AdvancedStatsCalculator.calculateMonthlyReport(entries, YearMonth.of(2026, 11))
    assertEquals(2, monthly.entryCount)
    assertEquals(2, monthly.activeDays)
    assertNotNull(monthly.averageMood)

    val yearly = AdvancedStatsCalculator.calculateYearlyReport(entries, 2026)
    assertEquals(2, yearly.entryCount)
    assertEquals(12, yearly.monthlyAverages.size)
    assertEquals(4.5f, yearly.monthlyAverages[10].averageLevel, 0.01f) // November index 10
  }

  private fun entry(
    id: Long,
    date: String,
    mood: MoodEntity,
    activities: List<ActivityEntity> = emptyList(),
    scaleVal: Int? = null,
  ): EntryWithDetails = EntryWithDetails(
    entry = EntryEntity(
      id = id,
      moodId = mood.id,
      timestampUtc = 1_795_000_000_000L + id,
      logicalDate = date,
      noteTitle = "Title$id",
      noteText = "Note$id",
      createdAt = 1_795_000_000_000L,
      updatedAt = 1_795_000_000_000L,
    ),
    mood = mood,
    activities = activities,
    scaleValues = if (scaleVal != null) listOf(EntryScaleValueEntity(id, 1L, scaleVal)) else emptyList(),
  )
}
