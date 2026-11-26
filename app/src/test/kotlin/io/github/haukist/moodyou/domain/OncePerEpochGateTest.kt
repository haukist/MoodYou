package io.github.haukist.moodyou.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class OncePerEpochGateTest {
  @Test
  fun tryEnter_allowsOncePerEpochAndAgainAfterEpochChanges() {
    val gate = OncePerEpochGate()

    assertTrue(gate.tryEnter(0L))
    // Same lock, e.g. the composition is recreated by a rotation.
    assertFalse(gate.tryEnter(0L))
    // Re-locked after going to the background.
    assertTrue(gate.tryEnter(1L))
    assertFalse(gate.tryEnter(1L))
  }
}
