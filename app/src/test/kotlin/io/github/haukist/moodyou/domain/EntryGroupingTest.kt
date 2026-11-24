package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryGroupingTest {

  @Test
  fun groupEntriesByLogicalDate_returnsEmptyForEmptyInput() {
    assertTrue(groupEntriesByLogicalDate(emptyList()).isEmpty())
  }

  @Test
  fun groupEntriesByLogicalDate_groupsSameDateEntriesAndPreservesOrder() {
    val rad = MoodEntity(id = 1, groupId = 5, name = "最高", iconKey = "mood_5", sortOrder = 0)
    val good = MoodEntity(id = 2, groupId = 4, name = "良い", iconKey = "mood_4", sortOrder = 0)
    val meh = MoodEntity(id = 3, groupId = 3, name = "普通", iconKey = "mood_3", sortOrder = 0)

    val entries = listOf(
      entry(id = 10L, date = "2026-11-23", ts = 3000L, mood = rad),
      entry(id = 11L, date = "2026-11-23", ts = 2000L, mood = good),
      entry(id = 12L, date = "2026-11-22", ts = 1000L, mood = meh),
      entry(id = 13L, date = "2026-11-21", ts = 500L, mood = rad),
      entry(id = 14L, date = "2026-11-21", ts = 100L, mood = meh),
    )

    val groups = groupEntriesByLogicalDate(entries)
    assertEquals(3, groups.size)

    assertEquals("2026-11-23", groups[0].logicalDate)
    assertEquals(listOf(10L, 11L), groups[0].entries.map { it.entry.id })

    assertEquals("2026-11-22", groups[1].logicalDate)
    assertEquals(listOf(12L), groups[1].entries.map { it.entry.id })

    assertEquals("2026-11-21", groups[2].logicalDate)
    assertEquals(listOf(13L, 14L), groups[2].entries.map { it.entry.id })
  }

  private fun entry(id: Long, date: String, ts: Long, mood: MoodEntity): EntryWithDetails {
    return EntryWithDetails(
      entry = EntryEntity(
        id = id,
        moodId = mood.id,
        timestampUtc = ts,
        logicalDate = date,
        createdAt = ts,
        updatedAt = ts,
      ),
      mood = mood,
      activities = emptyList(),
    )
  }
}
