package io.github.haukist.moodyou.data.export

import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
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

  @Test
  fun sliceExactlyFillingAvailableHeight_staysOnThatPage() {
    val (tops, bottoms) = uniformLines(count = 7, lineHeight = 10)
    val slices = PdfExporter.paginateTextLines(tops, bottoms, firstPageAvailable = 30f, fullPageAvailable = 40f)
    // 3 * 10 == 30 and 4 * 10 == 40: a slice whose height equals the space left must not spill.
    assertEquals(listOf(0..2, 3..6), slices)
  }

  @Test
  fun lineOnePixelTooTall_movesToNextPage() {
    val (tops, bottoms) = uniformLines(count = 4, lineHeight = 10)
    val slices = PdfExporter.paginateTextLines(tops, bottoms, firstPageAvailable = 29f, fullPageAvailable = 40f)
    assertEquals(listOf(0..1, 2..3), slices)
  }

  @Test
  fun unevenLineHeights_areMeasuredFromEachSliceTop() {
    // Lines of height 10, 30, 10, 25, 10 (e.g. headings or emoji-heavy lines mixed with body text).
    val tops = intArrayOf(0, 10, 40, 50, 75)
    val bottoms = intArrayOf(10, 40, 50, 75, 85)
    val slices = PdfExporter.paginateTextLines(tops, bottoms, firstPageAvailable = 45f, fullPageAvailable = 40f)
    // First page: 0..1 (40) fits 45 but adding line 2 (50) does not. Next page measures from y = 40.
    assertEquals(listOf(0..1, 2..3, 4..4), slices)
  }

  @Test
  fun lineTallerThanPageOnLaterPage_isEmittedAloneBetweenNormalSlices() {
    val tops = intArrayOf(0, 10, 900)
    val bottoms = intArrayOf(10, 900, 910)
    val slices = PdfExporter.paginateTextLines(tops, bottoms, firstPageAvailable = 100f, fullPageAvailable = 748f)
    assertEquals(listOf(0..0, 1..1, 2..2), slices)
  }

  @Test
  fun firstPageSmallerThanFirstLine_stillPlacesFirstLineThere() {
    // Callers ensure space for the first line beforehand; the helper itself only guarantees progress.
    val (tops, bottoms) = uniformLines(count = 3, lineHeight = 10)
    val slices = PdfExporter.paginateTextLines(tops, bottoms, firstPageAvailable = 0f, fullPageAvailable = 40f)
    assertEquals(listOf(0..0, 1..2), slices)
  }

  @Test
  fun mismatchedLineArrays_areRejected() {
    assertThrows(IllegalArgumentException::class.java) {
      PdfExporter.paginateTextLines(IntArray(2), IntArray(3), 100f, 748f)
    }
  }
}
