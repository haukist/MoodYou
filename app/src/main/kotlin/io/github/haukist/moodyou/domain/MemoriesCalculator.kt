package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import java.time.LocalDate
import java.time.Month

data class MemoryHighlightItem(
  val label: String,
  val entry: EntryWithDetails,
)

data class MemoriesSnapshot(
  val onThisDayItems: List<MemoryHighlightItem> = emptyList(),
  val recentThrowbacks: List<MemoryHighlightItem> = emptyList(),
  val favoriteHighlights: List<EntryWithDetails> = emptyList(),
)

object MemoriesCalculator {

  fun compute(
    allEntries: List<EntryWithDetails>,
    excludedMoodGroups: Set<Int> = emptySet(),
    today: LocalDate = LocalDate.now(),
  ): MemoriesSnapshot {
    val allowed = filterAllowed(allEntries, excludedMoodGroups)
    val onThisDay = onThisDayItems(allowed, today)

    val oneWeekAgo = today.minusWeeks(1)
    val oneMonthAgo = today.minusMonths(1)
    val recentThrowbacks = allowed.mapNotNull { item ->
      val date = runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }.getOrNull()
        ?: return@mapNotNull null
      when (date) {
        oneWeekAgo -> MemoryHighlightItem(label = "1週間前の記録", entry = item)
        oneMonthAgo -> MemoryHighlightItem(label = "1ヶ月前の記録", entry = item)
        else -> null
      }
    }.sortedByDescending { it.entry.entry.timestampUtc }

    val favorites = allowed
      .filter { it.entry.isFavorite }
      .sortedByDescending { it.entry.timestampUtc }
      .take(12)

    return MemoriesSnapshot(
      onThisDayItems = onThisDay,
      recentThrowbacks = recentThrowbacks,
      favoriteHighlights = favorites,
    )
  }

  /**
   * "N years ago today" memories only. [entries] may be just the candidates for [today]'s month and
   * day (see `MoodYouRepository.getEntriesOnThisDay`) instead of the full history.
   */
  fun onThisDay(
    entries: List<EntryWithDetails>,
    excludedMoodGroups: Set<Int> = emptySet(),
    today: LocalDate = LocalDate.now(),
  ): List<MemoryHighlightItem> = onThisDayItems(filterAllowed(entries, excludedMoodGroups), today)

  private fun filterAllowed(entries: List<EntryWithDetails>, excludedMoodGroups: Set<Int>): List<EntryWithDetails> {
    val effectiveExcluded = if (excludedMoodGroups.size >= 5) emptySet() else excludedMoodGroups
    return entries.filter { it.mood.groupId !in effectiveExcluded }
  }

  private fun onThisDayItems(allowed: List<EntryWithDetails>, today: LocalDate): List<MemoryHighlightItem> =
    allowed.mapNotNull { item ->
      val date = runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }.getOrNull()
        ?: return@mapNotNull null
      if (date.year >= today.year) return@mapNotNull null
      if (!matchesMonthDayForYear(date, today)) return@mapNotNull null
      val yearsAgo = today.year - date.year
      MemoryHighlightItem(label = "${yearsAgo}年前の今日", entry = item)
    }.sortedByDescending { it.entry.entry.timestampUtc }

  private fun matchesMonthDayForYear(pastDate: LocalDate, targetDate: LocalDate): Boolean {
    if (pastDate.month == targetDate.month && pastDate.dayOfMonth == targetDate.dayOfMonth) return true
    if (
      pastDate.month == Month.FEBRUARY &&
      pastDate.dayOfMonth == 29 &&
      targetDate.month == Month.FEBRUARY &&
      targetDate.dayOfMonth == 28 &&
      !targetDate.isLeapYear
    ) {
      return true
    }
    return false
  }
}
