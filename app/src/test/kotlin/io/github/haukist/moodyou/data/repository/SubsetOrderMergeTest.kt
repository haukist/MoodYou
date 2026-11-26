package io.github.haukist.moodyou.data.repository

import org.junit.Assert.assertEquals
import org.junit.Test

class SubsetOrderMergeTest {

  @Test
  fun mergeSubsetOrder_preservesUntouchedPartitionAcrossSequentialPartitionReorders() {
    val initial = listOf(1L, 2L, 3L, 4L) // active: [1, 2], archived: [3, 4]

    val afterActiveReorder = mergeSubsetOrder(initial, listOf(2L, 1L))
    assertEquals(listOf(2L, 1L, 3L, 4L), afterActiveReorder)

    val afterArchivedReorder = mergeSubsetOrder(afterActiveReorder, listOf(4L, 3L))
    assertEquals(listOf(2L, 1L, 4L, 3L), afterArchivedReorder)
  }

  @Test
  fun mergeSubsetOrder_ignoresUnknownAndDuplicateIds() {
    val current = listOf(10L, 20L, 30L, 40L)
    val merged = mergeSubsetOrder(current, listOf(30L, 999L, 10L, 30L))
    assertEquals(listOf(30L, 20L, 10L, 40L), merged)
  }

  @Test
  fun mergeSubsetOrder_preservesInterleavedUntouchedItemsAtTheirSlots() {
    val interleaved = listOf(1L, 2L, 3L) // active: [1, 3], archived: [2]
    assertEquals(listOf(3L, 2L, 1L), mergeSubsetOrder(interleaved, listOf(3L, 1L)))
  }

  @Test
  fun mergeSubsetOrder_handlesFullReorderAndNoOpCases() {
    val current = listOf(1L, 2L, 3L)
    assertEquals(listOf(3L, 1L, 2L), mergeSubsetOrder(current, listOf(3L, 1L, 2L)))
    assertEquals(current, mergeSubsetOrder(current, emptyList()))
    assertEquals(current, mergeSubsetOrder(current, listOf(2L)))
  }
}
