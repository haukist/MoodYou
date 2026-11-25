package io.github.haukist.moodyou.data.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PdfPaginationTest {

  /** Builds contiguous lines of uniform [lineHeight] starting at y = 0. */
  private fun uniformLines(count: Int, lineHeight: Int): Pair<IntArray, IntArray> {
    val tops = IntArray(count) { it * lineHeight }
    val bottoms = IntArray(count) { (it + 1) * lineHeight }
    return tops to bottoms
  }

  @Test
  fun longText_isSplitAcrossPagesWithoutDroppingLines() {
    val (tops, bottoms) = uniformLines(count = 120, lineHeight = 15)
    val slices = PdfExporter.paginateTextLines(
      lineTops = tops,
      lineBottoms = bottoms,
      firstPageAvailable = 100f,
      fullPageAvailable = 748f,
    )
    // 100 / 15 = 6 lines on the partial first page, then 748 / 15 = 49 lines per full page.
    assertEquals(listOf(0..5, 6..54, 55..103, 104..119), slices)
    assertEquals((0 until 120).toList(), slices.flatMap { it.toList() })
  }

  @Test
  fun everySliceFitsItsPageHeight() {
    val (tops, bottoms) = uniformLines(count = 200, lineHeight = 17)
    val slices = PdfExporter.paginateTextLines(tops, bottoms, firstPageAvailable = 40f, fullPageAvailable = 748f)
    slices.forEachIndexed { index, slice ->
      val height = bottoms[slice.last] - tops[slice.first]
      val limit = if (index == 0) 40f else 748f
      assertTrue("slice $index height $height exceeds $limit", height <= limit)
    }
  }

  @Test
  fun lineTallerThanPage_isStillEmittedSoLayoutProgresses() {
    val tops = intArrayOf(0, 900)
    val bottoms = intArrayOf(900, 910)
    val slices = PdfExporter.paginateTextLines(tops, bottoms, firstPageAvailable = 748f, fullPageAvailable = 748f)
    assertEquals(listOf(0..0, 1..1), slices)
  }

  @Test
  fun emptyLayout_producesNoSlices() {
    val slices = PdfExporter.paginateTextLines(IntArray(0), IntArray(0), 100f, 748f)
    assertEquals(emptyList<IntRange>(), slices)
  }
}
