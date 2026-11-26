package io.github.haukist.moodyou.ui.components

import android.content.ComponentCallbacks2
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

@Suppress("DEPRECATION")
class PhotoCacheTrimTest {

  @Test
  fun uiHidden_halvesCurrentUsageEvenWhenBelowHalfOfMax() {
    // A cache using 28 MiB of a 64 MiB budget must still shrink (trimming to maxSize/2 would not).
    assertEquals(14 * 1024, photoCacheTrimTarget(ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN, 28 * 1024))
  }

  @Test
  fun runningModerate_halvesCurrentUsage() {
    assertEquals(500, photoCacheTrimTarget(ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE, 1000))
  }

  @Test
  fun backgroundAndRunningLow_evictEverything() {
    assertEquals(0, photoCacheTrimTarget(ComponentCallbacks2.TRIM_MEMORY_BACKGROUND, 1000))
    assertEquals(0, photoCacheTrimTarget(ComponentCallbacks2.TRIM_MEMORY_COMPLETE, 1000))
    assertEquals(0, photoCacheTrimTarget(ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW, 1000))
    assertEquals(0, photoCacheTrimTarget(ComponentCallbacks2.TRIM_MEMORY_RUNNING_CRITICAL, 1000))
  }

  @Test
  fun levelsBelowRunningModerate_leaveCacheUntouched() {
    assertNull(photoCacheTrimTarget(0, 1000))
  }
}
