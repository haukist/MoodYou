package io.github.haukist.moodyou.ui.components

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReorderableColumnLogicTest {

  private data class Row(val id: Long, val label: String)

  @Test
  fun computeDragSwapStep_exactMidpointDoesNotOscillateBackInSameFrame() {
    val items = listOf(Row(1L, "A"), Row(2L, "B"), Row(3L, "C"))
    val heights = mapOf<Any, Int>(1L to 100, 2L to 100, 3L to 100)

    // step = 100 + 8 = 108; exact midpoint = 54f
    val result = computeDragSwapStep(
      currentOrder = items,
      input = DragSwapInput(itemKey = 1L, initialOffset = 54f, heights = heights, gap = 8f),
      key = Row::id,
    )

    assertNotNull(result)
    assertEquals(listOf(2L, 1L, 3L), result!!.order.map(Row::id))
    assertEquals(-54f, result.offset, 0.001f)
    assertEquals(listOf(DisplacedShift(2L, 108f)), result.displacedShifts)
  }

  @Test
  fun computeDragSwapStep_exactUpwardMidpointDoesNotOscillateBack() {
    val items = listOf(Row(1L, "A"), Row(2L, "B"), Row(3L, "C"))
    val heights = mapOf<Any, Int>(1L to 100, 2L to 100, 3L to 100)

    val result = computeDragSwapStep(
      currentOrder = items,
      input = DragSwapInput(itemKey = 2L, initialOffset = -54f, heights = heights, gap = 8f),
      key = Row::id,
    )

    assertNotNull(result)
    assertEquals(listOf(2L, 1L, 3L), result!!.order.map(Row::id))
    assertEquals(54f, result.offset, 0.001f)
    assertEquals(listOf(DisplacedShift(1L, -108f)), result.displacedShifts)
  }

  @Test
  fun computeDragSwapStep_multiStepSwapAndEdgeClamping() {
    val items = listOf(Row(1L, "A"), Row(2L, "B"), Row(3L, "C"))
    val heights = mapOf<Any, Int>(1L to 100, 2L to 100, 3L to 100)

    val down = computeDragSwapStep(
      currentOrder = items,
      input = DragSwapInput(itemKey = 1L, initialOffset = 300f, heights = heights, gap = 0f),
      key = Row::id,
    )!!
    assertEquals(listOf(2L, 3L, 1L), down.order.map(Row::id))
    assertEquals(0f, down.offset, 0.001f)
    assertEquals(listOf(DisplacedShift(2L, 100f), DisplacedShift(3L, 100f)), down.displacedShifts)

    val upClamped = computeDragSwapStep(
      currentOrder = items,
      input = DragSwapInput(itemKey = 1L, initialOffset = -40f, heights = heights, gap = 0f),
      key = Row::id,
    )!!
    assertEquals(listOf(1L, 2L, 3L), upClamped.order.map(Row::id))
    assertEquals(0f, upClamped.offset, 0.001f)
    assertFalse(upClamped.changed)
  }

  @Test
  fun computeDragSwapStep_stopsWhenNeighborHeightMissing() {
    val items = listOf(Row(1L, "A"), Row(2L, "B"))
    val result = computeDragSwapStep(
      currentOrder = items,
      input = DragSwapInput(itemKey = 1L, initialOffset = 200f, heights = mapOf(1L to 100), gap = 0f),
      key = Row::id,
    )!!
    assertEquals(listOf(1L, 2L), result.order.map(Row::id))
    assertFalse(result.changed)
  }

  @Test
  fun reconcileReorderList_dropsDeletedRefreshesExistingAndAppendsAdded() {
    val localOrder = listOf(Row(2L, "old-B"), Row(3L, "deleted-C"), Row(1L, "old-A"))
    val latest = listOf(Row(1L, "new-A"), Row(2L, "new-B"), Row(4L, "added-D"))

    val reconciled = reconcileReorderList(localOrder, latest, Row::id)

    assertEquals(
      listOf(Row(2L, "new-B"), Row(1L, "new-A"), Row(4L, "added-D")),
      reconciled,
    )
    assertEquals(emptyList<Row>(), reconcileReorderList(localOrder, emptyList(), Row::id))
  }

  @Test
  fun shouldSubmitReorder_emitsSecondDragRevertingBeforeFirstPersists() {
    val persisted = listOf<Any>(1L, 2L, 3L)
    val firstSubmitted = listOf<Any>(2L, 1L, 3L)
    val secondReverted = listOf<Any>(1L, 2L, 3L)

    assertTrue(shouldSubmitReorder(secondReverted, persisted, firstSubmitted))
    assertFalse(shouldSubmitReorder(firstSubmitted, persisted, firstSubmitted))
    assertFalse(shouldSubmitReorder(persisted, persisted, null))
  }

  @Test
  fun shouldClearLocalOrder_holdsOnlyWhileDifferentPermutationIsPending() {
    val pending = listOf<Any>(2L, 1L, 3L)
    assertTrue(shouldClearLocalOrder(listOf(1L, 2L, 3L), pendingKeys = null))
    assertTrue(shouldClearLocalOrder(listOf(2L, 1L, 3L), pendingKeys = pending))
    assertFalse(shouldClearLocalOrder(listOf(1L, 2L, 3L), pendingKeys = pending))
    assertTrue(shouldClearLocalOrder(listOf(1L, 2L), pendingKeys = pending))
    assertTrue(shouldClearLocalOrder(listOf(1L, 2L, 4L), pendingKeys = pending))
  }
}
