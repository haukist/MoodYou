package io.github.haukist.moodyou.widget

import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WidgetActionGuardTest {

  @Test
  fun repeatedTapWithinDebounceWindow_isDropped() = runTest {
    var now = 10_000L
    val guard = WidgetActionGuard(elapsedClock = { now }, debounceMillis = 1_500L)
    var runs = 0

    assertEquals(1, guard.runExclusive("goal:1") { ++runs })
    now += 400L
    assertNull(guard.runExclusive("goal:1") { ++runs })
    now += 1_200L
    assertEquals(2, guard.runExclusive("goal:1") { ++runs })
  }

  @Test
  fun differentTargetsAreNotDebouncedAgainstEachOther() = runTest {
    val guard = WidgetActionGuard(elapsedClock = { 0L })
    assertEquals("a", guard.runExclusive("goal:1") { "a" })
    assertEquals("b", guard.runExclusive("goal:2") { "b" })
  }

  @Test
  fun concurrentActionsRunOneAtATime() = runTest {
    var clock = 0L
    val guard = WidgetActionGuard(elapsedClock = { clock++ * 10_000L })
    var active = 0
    var maxActive = 0
    (1..5).map { i ->
      async {
        guard.runExclusive("goal:$i") {
          active++
          maxActive = maxOf(maxActive, active)
          delay(10)
          active--
        }
      }
    }.awaitAll()
    assertEquals(1, maxActive)
  }
}
