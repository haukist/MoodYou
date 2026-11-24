package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import org.junit.Assert.assertEquals
import org.junit.Test
import java.time.LocalDate

class MemoriesCalculatorTest {

  private fun makeEntry(
    id: Long,
    logicalDate: String,
    moodGroup: Int,
    favorite: Boolean = false,
  ): EntryWithDetails {
    return EntryWithDetails(
      entry = EntryEntity(
        id = id,
        moodId = moodGroup.toLong(),
        timestampUtc = id * 1_000L,
        logicalDate = logicalDate,
        noteTitle = "Title-$id",
        noteText = "Note-$id",
        isFavorite = favorite,
        createdAt = 1L,
        updatedAt = 1L,
      ),
      mood = MoodEntity(
        id = moodGroup.toLong(),
        groupId = moodGroup,
        name = "Mood-$moodGroup",
        iconKey = "mood_$moodGroup",
        sortOrder = 0,
      ),
      activities = emptyList(),
    )
  }

  @Test
  fun compute_findsOnThisDayRecentThrowbacksAndFiltersExcludedMoodGroups() {
    val today = LocalDate.of(2026, 11, 23)
    val entries = listOf(
      makeEntry(1L, "2025-11-23", moodGroup = 5, favorite = true),
      makeEntry(2L, "2024-11-23", moodGroup = 1),
      makeEntry(3L, "2026-11-16", moodGroup = 4),
      makeEntry(4L, "2026-10-23", moodGroup = 3),
    )

    val filtered = MemoriesCalculator.compute(
      allEntries = entries,
      excludedMoodGroups = setOf(1),
      today = today,
    )

    assertEquals(1, filtered.onThisDayItems.size)
    assertEquals("1年前の今日", filtered.onThisDayItems.single().label)
    assertEquals(1L, filtered.onThisDayItems.single().entry.entry.id)
    assertEquals(2, filtered.recentThrowbacks.size)
    assertEquals(1, filtered.favoriteHighlights.size)

    // Guard against excluding all 5 tiers simultaneously
    val guarded = MemoriesCalculator.compute(
      allEntries = entries,
      excludedMoodGroups = setOf(1, 2, 3, 4, 5),
      today = today,
    )
    assertEquals(2, guarded.onThisDayItems.size)
  }
}
