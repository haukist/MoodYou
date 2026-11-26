package io.github.haukist.moodyou.ui.screens.entries

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasScrollAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performScrollToNode
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.ui.theme.MoodYouTheme
import java.time.LocalDate
import java.time.YearMonth
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class EntriesScreenScrollTest {

  @get:Rule
  val composeRule = createComposeRule()

  private val mood = MoodEntity(id = 1, groupId = 4, name = "Good", iconKey = "good", sortOrder = 0)
  private val today = LocalDate.of(2026, 11, 26)

  private fun entryOn(daysAgo: Long, title: String): EntryWithDetails {
    val date = today.minusDays(daysAgo)
    return EntryWithDetails(
      entry = EntryEntity(
        id = 1_000 - daysAgo,
        moodId = mood.id,
        timestampUtc = 0L,
        logicalDate = date.toString(),
        noteTitle = title,
        createdAt = 0L,
        updatedAt = 0L,
      ),
      mood = mood,
      activities = emptyList(),
    )
  }

  // Enough day groups that the list is taller than the viewport, so the list could stay anchored
  // on the old first group with the new one above it.
  private val olderEntries = (1L..20L).map { entryOn(it, "past-$it") }

  private fun setEntries(initial: List<EntryWithDetails>): (List<EntryWithDetails>) -> Unit {
    var entries by mutableStateOf(initial)
    composeRule.setContent {
      MoodYouTheme {
        EntriesScreen(
          yearMonth = YearMonth.from(today),
          entries = entries,
          onPreviousMonth = {},
          onNextMonth = {},
          onSearchClick = {},
          onEntryClick = {},
          onToggleFavorite = {},
          onDeleteEntry = {},
          onCreateTodayEntry = {},
          bottomContentPadding = PaddingValues(),
        )
      }
    }
    return { entries = it }
  }

  @Test
  fun newFirstDayGroup_staysVisible_whenListWasAtTop() {
    val update = setEntries(olderEntries)
    composeRule.onNodeWithText("past-1").assertIsDisplayed()

    update(listOf(entryOn(0, "today-entry")) + olderEntries)

    composeRule.onNodeWithText("today-entry").assertIsDisplayed()
  }

  @Test
  fun newFirstDayGroup_staysVisible_afterAnEmptyInterlude() {
    val update = setEntries(olderEntries)
    composeRule.onNodeWithText("past-1").assertIsDisplayed()

    update(emptyList())
    composeRule.onNodeWithText("この月の記録はまだありません").assertIsDisplayed()

    update(listOf(entryOn(0, "today-entry")) + olderEntries)

    composeRule.onNodeWithText("today-entry").assertIsDisplayed()
  }

  @Test
  fun newFirstDayGroup_doesNotYankList_whenUserScrolledAway() {
    val update = setEntries(olderEntries)
    composeRule.onNode(hasScrollAction()).performScrollToNode(hasText("past-15"))
    assertTrue(isOnScreen("past-15"))
    assertFalse(isOnScreen("past-1"))

    update(listOf(entryOn(0, "today-entry")) + olderEntries)

    composeRule.waitForIdle()
    assertFalse(isOnScreen("today-entry"))
    assertTrue(isOnScreen("past-15"))
  }

  /**
   * True when a node with [text] overlaps the list viewport. Items scrolled out of a lazy list may
   * have no semantics node at all, which counts as off screen rather than as an error.
   */
  private fun isOnScreen(text: String): Boolean {
    val viewport = composeRule.onNode(hasScrollAction()).fetchSemanticsNode().boundsInRoot
    return composeRule.onAllNodesWithText(text).fetchSemanticsNodes().any { node ->
      node.boundsInRoot.height > 0f && node.boundsInRoot.overlaps(viewport)
    }
  }
}
