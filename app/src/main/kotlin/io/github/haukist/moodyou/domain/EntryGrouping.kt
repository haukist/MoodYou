package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.EntryWithDetails

/** Entries belonging to the same logical calendar date (`yyyy-MM-dd`). */
data class DayEntryGroup(
  val logicalDate: String,
  val entries: List<EntryWithDetails>,
)

/**
 * Groups entries by [io.github.haukist.moodyou.data.local.entity.EntryEntity.logicalDate] while preserving
 * the input ordering of dates and entries within each date.
 */
fun groupEntriesByLogicalDate(entries: List<EntryWithDetails>): List<DayEntryGroup> {
  if (entries.isEmpty()) return emptyList()
  return entries
    .groupBy { it.entry.logicalDate }
    .map { (logicalDate, items) -> DayEntryGroup(logicalDate = logicalDate, entries = items) }
}
