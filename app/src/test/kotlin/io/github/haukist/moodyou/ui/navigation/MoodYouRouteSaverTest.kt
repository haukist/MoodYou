package io.github.haukist.moodyou.ui.navigation

import androidx.compose.runtime.saveable.SaverScope
import java.time.LocalDate
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class MoodYouRouteSaverTest {

  private val saverScope = SaverScope { true }

  @Test
  fun `encodeMoodYouBackStack and decodeMoodYouBackStack round-trip every route variant`() {
    val batches = listOf(
      listOf(
        MoodYouRoute.MainTabs,
        MoodYouRoute.Editor(
          entryId = 42L,
          initialDate = LocalDate.of(2026, 5, 10),
          preselectedActivityIds = setOf(1L, 3L),
          preselectedMoodId = 2L,
          requestNonce = 99L,
        ),
        MoodYouRoute.Editor(
          entryId = null,
          initialDate = LocalDate.of(2026, 5, 11),
        ),
        MoodYouRoute.Editor(
          entryId = null,
          initialDate = LocalDate.of(2026, 5, 12),
          preselectedMoodId = 5L,
          requestNonce = 3L,
          showEntriesAfterSave = true,
        ),
        MoodYouRoute.Search(initialActivityId = 7L),
        MoodYouRoute.Search(initialActivityId = null),
        MoodYouRoute.EditMoods,
        MoodYouRoute.EditActivities,
        MoodYouRoute.EditScales,
        MoodYouRoute.WritingTemplates,
        MoodYouRoute.PhotoGallery,
      ),
      listOf(
        MoodYouRoute.MainTabs,
        MoodYouRoute.Reports,
        MoodYouRoute.YearInPixels,
        MoodYouRoute.Reminders,
        MoodYouRoute.Milestones,
        MoodYouRoute.Memories,
        MoodYouRoute.Achievements,
        MoodYouRoute.Widgets,
        MoodYouRoute.PdfExport(
          initialStartDate = LocalDate.of(2026, 5, 1),
          initialEndDate = LocalDate.of(2026, 5, 31),
          initialPeriodLabel = "今月",
        ),
        MoodYouRoute.DaylioImport,
      ),
    )

    batches.forEach { routes ->
      val state = MoodYouBackStackState(
        entries = routes.mapIndexed { index, route -> MoodYouBackStackEntry(id = index.toLong(), route = route) },
        nextId = routes.size.toLong(),
      )

      val encoded = encodeMoodYouBackStack(state)
      val decoded = decodeMoodYouBackStack(encoded)

      assertEquals(state, decoded)
    }
  }

  @Test
  fun `editor saved by an older build without showEntriesAfterSave decodes as false`() {
    val state = MoodYouBackStackState(
      entries = listOf(
        MoodYouBackStackEntry(id = 0L, route = MoodYouRoute.MainTabs),
        MoodYouBackStackEntry(
          id = 1L,
          route = MoodYouRoute.Editor(entryId = null, initialDate = LocalDate.of(2026, 5, 12)),
        ),
      ),
      nextId = 2L,
    )
    val legacy = encodeMoodYouBackStack(state).replace(",\"showEntriesAfterSave\":false", "")
    assertTrue("fixture must drop the field", !legacy.contains("showEntriesAfterSave"))

    val decoded = decodeMoodYouBackStack(legacy)

    assertEquals(state, decoded)
  }

  @Test
  fun `MoodYouBackStackSaver round-trips state`() {
    var state = initialMoodYouBackStackState()
    state = pushMoodYouRoute(state, MoodYouRoute.Reports)
    state = pushMoodYouRoute(
      state,
      MoodYouRoute.PdfExport(
        initialStartDate = LocalDate.of(2026, 4, 1),
        initialEndDate = LocalDate.of(2026, 4, 30),
        initialPeriodLabel = "先月",
      ),
    )

    val saved = with(MoodYouBackStackSaver) { saverScope.save(state) }!!
    val restored = MoodYouBackStackSaver.restore(saved)

    assertEquals(state, restored)
  }

  @Test
  fun `decodeMoodYouBackStack falls back to initial state on empty malformed or unknown-type json`() {
    val expected = initialMoodYouBackStackState()
    val invalidInputs = listOf(
      "",
      "   ",
      "not-valid-json",
      "{}",
      "[]",
      """{"entries":[],"nextId":5}""",
      """{"entries":[{"id":0,"route":{"type":"unknown_route"}}],"nextId":1}""",
    )

    invalidInputs.forEach { raw ->
      assertEquals(
        "Expected initial state fallback for input: $raw",
        expected,
        decodeMoodYouBackStack(raw),
      )
    }
  }

  @Test
  fun `decodeMoodYouBackStack normalizes missing root middle MainTabs negative and duplicate ids small nextId and overflow`() {
    val manyEntries = (1..20).joinToString(",") { idx ->
      if (idx == 3) """{"id":-2,"route":{"type":"main_tabs"}}"""
      else """{"id":${if (idx % 2 == 0) 5 else idx},"route":{"type":"search","initialActivityId":$idx}}"""
    }
    val raw = """{"entries":[$manyEntries],"nextId":1}"""
    val decoded = decodeMoodYouBackStack(raw)

    assertEquals(MAX_BACK_STACK_DEPTH, decoded.entries.size)
    assertEquals(MoodYouRoute.MainTabs, decoded.entries.first().route)
    assertTrue(decoded.entries.drop(1).none { it.route == MoodYouRoute.MainTabs })
    assertTrue(decoded.entries.all { it.id >= 0L })
    assertEquals(decoded.entries.size, decoded.entries.map { it.id }.toSet().size)
    assertTrue(decoded.nextId > decoded.entries.maxOf { it.id })
  }

  @Test
  fun `pushMoodYouRoute ignores consecutive duplicate top route`() {
    val start = initialMoodYouBackStackState()
    val withSearch = pushMoodYouRoute(start, MoodYouRoute.Search(initialActivityId = 5L))
    assertEquals(listOf(MoodYouRoute.MainTabs, MoodYouRoute.Search(5L)), withSearch.entries.map { it.route })

    val duplicateSearch = pushMoodYouRoute(withSearch, MoodYouRoute.Search(initialActivityId = 5L))
    assertEquals(withSearch, duplicateSearch)
  }

  @Test
  fun `pushMoodYouRoute replaces top Editor instead of stacking two Editors`() {
    var state = pushMoodYouRoute(initialMoodYouBackStackState(), MoodYouRoute.Search(initialActivityId = 5L))
    val editor1 = MoodYouRoute.Editor(entryId = null, initialDate = LocalDate.of(2026, 5, 12), requestNonce = 1L)
    state = pushMoodYouRoute(state, editor1)
    val editor1Id = state.entries.last().id

    val editor2 = MoodYouRoute.Editor(
      entryId = null,
      initialDate = LocalDate.of(2026, 5, 13),
      preselectedMoodId = 4L,
      requestNonce = 2L,
    )
    val replaced = pushMoodYouRoute(state, editor2)

    assertEquals(
      listOf(MoodYouRoute.MainTabs, MoodYouRoute.Search(5L), editor2),
      replaced.entries.map { it.route },
    )
    assertNotEquals(editor1Id, replaced.entries.last().id)
  }

  @Test
  fun `pushMoodYouRoute retains non-consecutive revisits and does not reuse popped ids`() {
    val start = initialMoodYouBackStackState()
    val withSearch = pushMoodYouRoute(start, MoodYouRoute.Search(initialActivityId = 5L))
    val firstSearchId = withSearch.entries.last().id
    val withReports = pushMoodYouRoute(withSearch, MoodYouRoute.Reports)
    val revisitSearch = pushMoodYouRoute(withReports, MoodYouRoute.Search(initialActivityId = 5L))

    assertEquals(4, revisitSearch.entries.size)
    assertNotEquals(firstSearchId, revisitSearch.entries[3].id)

    val popped = popMoodYouRoute(revisitSearch)
    val pushedAgain = pushMoodYouRoute(popped, MoodYouRoute.Milestones)
    assertTrue(pushedAgain.entries.last().id > revisitSearch.entries[3].id)
  }

  @Test
  fun `pushMoodYouRoute resets stack on MainTabs and normalizes rootless state`() {
    val rootless = MoodYouBackStackState(
      entries = listOf(MoodYouBackStackEntry(id = 4L, route = MoodYouRoute.Reports)),
      nextId = 5L,
    )
    val withMemories = pushMoodYouRoute(rootless, MoodYouRoute.Memories)
    assertEquals(
      listOf(MoodYouRoute.MainTabs, MoodYouRoute.Reports, MoodYouRoute.Memories),
      withMemories.entries.map { it.route },
    )

    val reset = pushMoodYouRoute(withMemories, MoodYouRoute.MainTabs)
    assertEquals(listOf(MoodYouRoute.MainTabs), reset.entries.map { it.route })
    assertEquals(withMemories.nextId, reset.nextId)
  }

  @Test
  fun `pushMoodYouRoute caps depth at MAX_BACK_STACK_DEPTH and replaces Editor cleanly at cap`() {
    var state = initialMoodYouBackStackState()
    repeat(MAX_BACK_STACK_DEPTH + 4) { index ->
      state = pushMoodYouRoute(state, MoodYouRoute.Search(initialActivityId = index.toLong()))
    }
    assertEquals(MAX_BACK_STACK_DEPTH, state.entries.size)
    assertEquals(MoodYouRoute.MainTabs, state.entries.first().route)

    val editor1 = MoodYouRoute.Editor(entryId = 1L, initialDate = LocalDate.of(2026, 5, 1))
    val atCapWithEditor = pushMoodYouRoute(state, editor1)
    assertEquals(MAX_BACK_STACK_DEPTH, atCapWithEditor.entries.size)
    assertEquals(editor1, atCapWithEditor.entries.last().route)

    val editor2 = MoodYouRoute.Editor(entryId = 2L, initialDate = LocalDate.of(2026, 5, 2))
    val replacedAtCap = pushMoodYouRoute(atCapWithEditor, editor2)
    assertEquals(MAX_BACK_STACK_DEPTH, replacedAtCap.entries.size)
    assertEquals(editor2, replacedAtCap.entries.last().route)
  }

  @Test
  fun `resetMoodYouBackStack resets cleanly to root or single target route while preserving root id`() {
    var state = initialMoodYouBackStackState()
    state = pushMoodYouRoute(state, MoodYouRoute.Reports)
    state = pushMoodYouRoute(state, MoodYouRoute.PdfExport())

    val resetToRoot = resetMoodYouBackStack(state, null)
    assertEquals(listOf(MoodYouRoute.MainTabs), resetToRoot.entries.map { it.route })
    assertEquals(0L, resetToRoot.entries.first().id)

    val resetToMilestones = resetMoodYouBackStack(resetToRoot, MoodYouRoute.Milestones)
    assertEquals(
      listOf(MoodYouRoute.MainTabs, MoodYouRoute.Milestones),
      resetToMilestones.entries.map { it.route },
    )
    val resetAgain = resetMoodYouBackStack(resetToMilestones, MoodYouRoute.Milestones)
    assertNotEquals(resetToMilestones.entries.last().id, resetAgain.entries.last().id)
    assertTrue(resetAgain.nextId > resetToMilestones.nextId)
  }

  @Test
  fun `exitAfterEditorSave resets a flagged quick entry to the root tabs and selects Entries`() {
    var state = initialMoodYouBackStackState()
    val rootId = state.entries.single().id
    state = pushMoodYouRoute(state, MoodYouRoute.Search())
    state = pushMoodYouRoute(
      state,
      MoodYouRoute.Editor(initialDate = LocalDate.of(2026, 11, 26), requestNonce = 1L, showEntriesAfterSave = true),
    )
    val editorId = state.entries.last().id

    val exit = exitAfterEditorSave(state, editorEntryId = editorId)

    assertTrue(exit.selectEntriesTab)
    assertEquals(listOf(MoodYouBackStackEntry(id = rootId, route = MoodYouRoute.MainTabs)), exit.backStack.entries)
    assertEquals(state.nextId, exit.backStack.nextId)
  }

  @Test
  fun `exitAfterEditorSave pops an ordinary editor back to the screen underneath`() {
    var state = initialMoodYouBackStackState()
    state = pushMoodYouRoute(state, MoodYouRoute.Search())
    val beforeEditor = state
    state = pushMoodYouRoute(state, MoodYouRoute.Editor(entryId = 5L, initialDate = LocalDate.of(2026, 11, 26)))

    val exit = exitAfterEditorSave(state, editorEntryId = state.entries.last().id)

    assertEquals(false, exit.selectEntriesTab)
    assertEquals(beforeEditor.entries, exit.backStack.entries)
  }

  @Test
  fun `exitAfterEditorSave ignores a stale callback from an editor that is no longer on top`() {
    var state = initialMoodYouBackStackState()
    state = pushMoodYouRoute(
      state,
      MoodYouRoute.Editor(initialDate = LocalDate.of(2026, 11, 26), requestNonce = 1L, showEntriesAfterSave = true),
    )
    val staleEditorId = state.entries.last().id
    state = popMoodYouRoute(state, expectedEntryId = staleEditorId)
    state = pushMoodYouRoute(state, MoodYouRoute.Reports)

    val exit = exitAfterEditorSave(state, editorEntryId = staleEditorId)

    assertEquals(false, exit.selectEntriesTab)
    assertEquals(state, exit.backStack)
  }

  @Test
  fun `popMoodYouRoute is idempotent for expectedEntryId and retains monotonic nextId`() {
    var state = initialMoodYouBackStackState()
    state = pushMoodYouRoute(state, MoodYouRoute.Search())
    val searchEntryId = state.entries.last().id
    state = pushMoodYouRoute(state, MoodYouRoute.Editor(entryId = 10L, initialDate = LocalDate.of(2026, 5, 1)))
    val editorEntryId = state.entries.last().id

    val mismatch = popMoodYouRoute(state, expectedEntryId = searchEntryId)
    assertEquals(state, mismatch)

    val afterEditorPop = popMoodYouRoute(state, expectedEntryId = editorEntryId)
    assertEquals(listOf(MoodYouRoute.MainTabs, MoodYouRoute.Search()), afterEditorPop.entries.map { it.route })
    assertEquals(afterEditorPop, popMoodYouRoute(afterEditorPop, expectedEntryId = editorEntryId))

    val afterSearchPop = popMoodYouRoute(afterEditorPop, expectedEntryId = searchEntryId)
    assertEquals(listOf(MoodYouRoute.MainTabs), afterSearchPop.entries.map { it.route })
    assertEquals(afterSearchPop, popMoodYouRoute(afterSearchPop, expectedEntryId = 0L))

    val nonMainSingle = MoodYouBackStackState(
      entries = listOf(MoodYouBackStackEntry(id = 7L, route = MoodYouRoute.Reports)),
      nextId = 10L,
    )
    val normalizedPop = popMoodYouRoute(nonMainSingle)
    assertEquals(listOf(MoodYouRoute.MainTabs), normalizedPop.entries.map { it.route })
    assertTrue(normalizedPop.entries.first().id >= 10L)
    assertTrue(normalizedPop.nextId > normalizedPop.entries.first().id)
  }

  @Test
  fun `ExternalTarget parse handles known unknown blank and mixed-case inputs`() {
    assertEquals(ExternalTarget.STATS, ExternalTarget.parse("STATS"))
    assertEquals(ExternalTarget.GOALS, ExternalTarget.parse("GOALS"))
    assertEquals(ExternalTarget.MILESTONES, ExternalTarget.parse("MILESTONES"))
    assertEquals(ExternalTarget.MEMORIES, ExternalTarget.parse("MEMORIES"))

    assertNull(ExternalTarget.parse(null))
    assertNull(ExternalTarget.parse(""))
    assertNull(ExternalTarget.parse("   "))
    assertNull(ExternalTarget.parse("stats"))
    assertNull(ExternalTarget.parse("UNKNOWN"))
  }

  @Test
  fun `PendingExternalNavigationSaver round-trips variants and returns null on blank or corrupt input`() {
    val quickEntry = PendingExternalNavigation.QuickEntry(preselectedMoodId = 3L, requestNonce = 12L)
    val targetRoute = PendingExternalNavigation.TargetRoute(ExternalTarget.MEMORIES)

    assertEquals(
      quickEntry,
      PendingExternalNavigationSaver.restore(with(PendingExternalNavigationSaver) { saverScope.save(quickEntry) }!!),
    )
    assertEquals(
      targetRoute,
      PendingExternalNavigationSaver.restore(with(PendingExternalNavigationSaver) { saverScope.save(targetRoute) }!!),
    )
    assertNull(
      PendingExternalNavigationSaver.restore(with(PendingExternalNavigationSaver) { saverScope.save(null) }!!),
    )
    assertNull(PendingExternalNavigationSaver.restore("corrupt"))
  }

  @Test
  fun `resolveExternalTarget maps each ExternalTarget cleanly`() {
    assertEquals(MainTab.STATS to null, resolveExternalTarget(ExternalTarget.STATS))
    assertEquals(MainTab.GOALS to null, resolveExternalTarget(ExternalTarget.GOALS))
    assertEquals(null to MoodYouRoute.Milestones, resolveExternalTarget(ExternalTarget.MILESTONES))
    assertEquals(null to MoodYouRoute.Memories, resolveExternalTarget(ExternalTarget.MEMORIES))
  }

  @Test
  fun `normalizeBackStackEntries handles empty list with non-positive nextId and preserves exact tail order on overflow`() {
    val emptyNormalized = normalizeBackStackEntries(emptyList(), nextId = 0L)
    assertEquals(listOf(MoodYouBackStackEntry(0L, MoodYouRoute.MainTabs)), emptyNormalized.entries)
    assertEquals(1L, emptyNormalized.nextId)

    val overflowEntries = (1..20).map { idx ->
      MoodYouBackStackEntry(id = idx.toLong(), route = MoodYouRoute.Search(initialActivityId = idx.toLong()))
    }
    val trimmed = normalizeBackStackEntries(overflowEntries, nextId = 21L)
    assertEquals(MAX_BACK_STACK_DEPTH, trimmed.entries.size)
    assertEquals(MoodYouRoute.MainTabs, trimmed.entries.first().route)
    val expectedTailIds = (6..20).map { it.toLong() }
    assertEquals(
      expectedTailIds,
      trimmed.entries.drop(1).map { (it.route as MoodYouRoute.Search).initialActivityId },
    )
  }

  @Test
  fun `pushMoodYouRoute ignores identical Editor and popMoodYouRoute handles rootless multi-entry stack`() {
    val editor = MoodYouRoute.Editor(entryId = 3L, initialDate = LocalDate.of(2026, 5, 10), requestNonce = 1L)
    val state = pushMoodYouRoute(initialMoodYouBackStackState(), editor)
    assertEquals(state, pushMoodYouRoute(state, editor))

    val rootlessMulti = MoodYouBackStackState(
      entries = listOf(
        MoodYouBackStackEntry(id = 4L, route = MoodYouRoute.Reports),
        MoodYouBackStackEntry(id = 5L, route = MoodYouRoute.Memories),
      ),
      nextId = 6L,
    )
    val popped = popMoodYouRoute(rootlessMulti)
    assertEquals(listOf(MoodYouRoute.Reports), popped.entries.map { it.route })
    assertEquals(6L, popped.nextId)
  }
}
