package io.github.haukist.moodyou.ui.components

import org.junit.Assert.assertEquals
import org.junit.Test

class PhotoSampleSizeTest {

  @Test
  fun smallerThanTarget_isNotSubsampled() {
    assertEquals(1, computePhotoSampleSize(width = 400, height = 300, maxSize = 800))
    assertEquals(1, computePhotoSampleSize(width = 1599, height = 900, maxSize = 800))
  }

  @Test
  fun landscape_reducesLongEdgeIntoTargetRange() {
    val sample = computePhotoSampleSize(width = 4000, height = 3000, maxSize = 800)
    assertEquals(4, sample)
    assertEquals(1000, 4000 / sample)
  }

  @Test
  fun tallPortrait_usesHeightNotJustWidth() {
    // Width alone (1200) would not trigger subsampling for 800, but the 4000px height must.
    val sample = computePhotoSampleSize(width = 1200, height = 4000, maxSize = 800)
    assertEquals(4, sample)
    assertEquals(1000, 4000 / sample)
  }

  @Test
  fun invalidBoundsOrTarget_fallBackToOne() {
    assertEquals(1, computePhotoSampleSize(width = -1, height = -1, maxSize = 800))
    assertEquals(1, computePhotoSampleSize(width = 0, height = 0, maxSize = 800))
    assertEquals(1, computePhotoSampleSize(width = 4000, height = 3000, maxSize = 0))
  }
}
