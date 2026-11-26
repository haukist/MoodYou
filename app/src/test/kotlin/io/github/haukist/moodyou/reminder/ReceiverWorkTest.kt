package io.github.haukist.moodyou.reminder

import org.junit.Assert.assertEquals
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import kotlin.coroutines.cancellation.CancellationException

class ReceiverWorkTest {

  @Test
  fun returnsSuccessAndCapturesOrdinaryExceptions() {
    assertEquals(42, runCatchingNonFatal { 42 }.getOrThrow())

    val failure = IllegalStateException("db locked")
    assertSame(failure, runCatchingNonFatal<Unit> { throw failure }.exceptionOrNull())
  }

  @Test
  fun rethrowsCancellation() {
    val cancellation = CancellationException("cancelled")
    try {
      runCatchingNonFatal<Unit> { throw cancellation }
      fail("CancellationException must propagate")
    } catch (e: CancellationException) {
      assertSame(cancellation, e)
    }
  }

  @Test
  fun rethrowsErrors() {
    val error = OutOfMemoryError("oom")
    try {
      runCatchingNonFatal<Unit> { throw error }
      fail("Error must propagate")
    } catch (e: OutOfMemoryError) {
      assertSame(error, e)
    }
  }

  @Test
  fun timeoutIsNotSwallowedInsideWithTimeout() = runTest {
    var ranAfterTimeout = false
    try {
      withTimeout(10L) {
        runCatchingNonFatal { delay(1_000L) }
        ranAfterTimeout = true
      }
      fail("withTimeout must expire")
    } catch (e: TimeoutCancellationException) {
      // expected
    }
    assertTrue(!ranAfterTimeout)
  }
}
