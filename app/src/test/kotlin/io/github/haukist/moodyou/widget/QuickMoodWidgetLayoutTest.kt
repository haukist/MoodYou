package io.github.haukist.moodyou.widget

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class QuickMoodWidgetLayoutTest {

  @Test
  fun fourByOneMinWidth_capsIconSizeToFitFiveMoodsHorizontally() {
    val metrics = computeQuickMoodLayoutMetrics(
      widthDp = 220f,
      heightDp = 68f,
      moodCount = 5,
      fontScale = 1.0f,
    )

    assertFalse(metrics.showHeader)
    assertTrue(metrics.showLabels)
    // Inner width = 220 - 24 = 196dp -> 39.2dp/col; with 4dp gap, exact icon size is 35.2dp.
    assertEquals(35.2f, metrics.iconSizeDp, 0.01f)
  }

  @Test
  fun headerThresholdBoundary_switchesAt116dp() {
    val below = computeQuickMoodLayoutMetrics(widthDp = 280f, heightDp = 115.99f, moodCount = 5, fontScale = 1.0f)
    val atThreshold = computeQuickMoodLayoutMetrics(widthDp = 280f, heightDp = 116f, moodCount = 5, fontScale = 1.0f)

    assertFalse(below.showHeader)
    assertTrue(below.showLabels)
    assertTrue(atThreshold.showHeader)
    assertEquals(38f, atThreshold.iconSizeDp, 0.01f)
  }

  @Test
  fun largeFontScale_shrinksIconToAvoidVerticalOverflowInFullLayout() {
    val normal = computeQuickMoodLayoutMetrics(widthDp = 280f, heightDp = 116f, moodCount = 5, fontScale = 1.0f)
    val large = computeQuickMoodLayoutMetrics(widthDp = 280f, heightDp = 116f, moodCount = 5, fontScale = 1.3f)

    assertTrue(normal.showHeader)
    assertTrue(large.showHeader)
    assertEquals(31.2f, large.iconSizeDp, 0.05f)
  }

  @Test
  fun minimumHeightFourByOne_hidesLabelsAndFitsWithoutClipping() {
    val metrics = computeQuickMoodLayoutMetrics(
      widthDp = 220f,
      heightDp = 40f,
      moodCount = 5,
      fontScale = 1.0f,
    )

    assertFalse(metrics.showHeader)
    assertFalse(metrics.showLabels)
    assertEquals(28f, metrics.iconSizeDp, 0.01f)
  }

  @Test
  fun extremeFontScale_dropsHeaderWhenInsufficientRoomRemains() {
    val metrics = computeQuickMoodLayoutMetrics(
      widthDp = 260f,
      heightDp = 116f,
      moodCount = 5,
      fontScale = 2.0f,
    )

    assertFalse(metrics.showHeader)
    assertTrue(metrics.showLabels)
  }

  @Test
  fun edgeInputs_zeroWidthZeroCountSubUnitAndNanFontScale_staySafe() {
    val zeroWidth = computeQuickMoodLayoutMetrics(widthDp = 0f, heightDp = 68f, moodCount = 5, fontScale = 1.0f)
    assertEquals(39f, zeroWidth.iconSizeDp, 0.01f)

    val zeroCount = computeQuickMoodLayoutMetrics(widthDp = 220f, heightDp = 68f, moodCount = 0, fontScale = 1.0f)
    assertEquals(39f, zeroCount.iconSizeDp, 0.01f)

    val subScale = computeQuickMoodLayoutMetrics(widthDp = 280f, heightDp = 116f, moodCount = 5, fontScale = 0.85f)
    val nanScale = computeQuickMoodLayoutMetrics(widthDp = 280f, heightDp = 116f, moodCount = 5, fontScale = Float.NaN)
    assertEquals(38f, subScale.iconSizeDp, 0.01f)
    assertEquals(38f, nanScale.iconSizeDp, 0.01f)
  }
}
