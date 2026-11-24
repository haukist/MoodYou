package io.github.haukist.moodyou.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AutoLockSuppressorTest {

  @Test
  fun unarmedBackground_locksImmediately() {
    val suppressor = AutoLockSuppressor { 1_000L }
    suppressor.onAppPaused()
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeForegroundDecision())
  }

  @Test
  fun armedPauseAndStop_suppressesOnceAtExactBoundariesAndLocksAfterward() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    // Pause exactly at 2_000ms boundary -> promoted to pending pause
    suppressor.armForExternalFlow()
    now += AutoLockSuppressor.ARM_TO_PAUSE_WINDOW_MS
    suppressor.onAppPaused()

    // Chooser takes 5s before launching target app (onStop) -> no lock
    now += 5_000L
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())

    // Return at exact 120_000ms boundary from pause -> stays unlocked
    now = 12_000L + AutoLockSuppressor.MAX_EXTERNAL_FLOW_GRACE_MS
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeForegroundDecision())

    // Next background without re-arming locks immediately
    now += 1_000L
    suppressor.onAppPaused()
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
  }

  @Test
  fun zeroElapsedArmToPauseBoundary_succeedsOnce() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    suppressor.onAppPaused()
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
  }

  @Test
  fun resumeBeforeStop_disarmsTranslucentOverlayBypassHole() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    // Simulated runtime permission dialog or canceled chooser: arm -> pause -> resume (no stop)
    suppressor.armForExternalFlow()
    now += 100L
    suppressor.onAppPaused()
    now += 1_000L
    suppressor.onAppResumed()

    // Pressing Home 2s later triggers pause -> stop without re-arming -> must LOCK
    now += 2_000L
    suppressor.onAppPaused()
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
  }

  @Test
  fun disarmAfterInstantPermissionOrLaunchFailure_locksOnBackground() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    suppressor.disarm()
    now += 200L
    suppressor.onAppPaused()
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
  }

  @Test
  fun disarmAfterBackgroundSuppression_preservesSuppressedSinceForLateReturnCheck() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    suppressor.onAppPaused()
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())

    suppressor.disarm()
    now += AutoLockSuppressor.MAX_EXTERNAL_FLOW_GRACE_MS + 1L
    assertEquals(LockDecision.LOCK, suppressor.consumeForegroundDecision())
  }

  @Test
  fun immediateBackgroundAfterForegroundReturnWithoutReArm_locks() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    suppressor.onAppPaused()
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())
    now += 1_000L
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeForegroundDecision())

    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
  }

  @Test
  fun staleArmBeyondPauseWindow_locksFailClosed() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    now += AutoLockSuppressor.ARM_TO_PAUSE_WINDOW_MS + 1L
    suppressor.onAppPaused()
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
  }

  @Test
  fun chooserDwell_succeedsUpTo60s_andRejectsOver60s() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    now += 50L
    suppressor.onAppPaused()
    now += AutoLockSuppressor.MAX_PENDING_PAUSE_MS
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())
    suppressor.consumeForegroundDecision()

    // Exceeding 60s before leaving Activity rejects suppression
    suppressor.armForExternalFlow()
    now += 50L
    suppressor.onAppPaused()
    now += AutoLockSuppressor.MAX_PENDING_PAUSE_MS + 1L
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())
  }

  @Test
  fun lateReturnBeyondGraceWindow_locksFailClosed() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    now += 500L
    suppressor.onAppPaused()
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())

    now = 10_500L + AutoLockSuppressor.MAX_EXTERNAL_FLOW_GRACE_MS + 1L
    assertEquals(LockDecision.LOCK, suppressor.consumeForegroundDecision())
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeForegroundDecision())
  }

  @Test
  fun backwardClockJump_failsClosedToLock() {
    var now = 50_000L
    val suppressor = AutoLockSuppressor { now }

    // Arm clock rewind before pause
    suppressor.armForExternalFlow()
    now = 49_000L
    suppressor.onAppPaused()
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())

    // Clock rewind while away
    suppressor.armForExternalFlow()
    now = 50_100L
    suppressor.onAppPaused()
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())
    now = 50_000L
    assertEquals(LockDecision.LOCK, suppressor.consumeForegroundDecision())
  }

  @Test
  fun consecutiveArmsUseLatest_andReArmWhileSuppressedDoesNotExtendOldForeground() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    now += 3_000L
    suppressor.armForExternalFlow()
    now += 200L
    suppressor.onAppPaused()
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())

    now += AutoLockSuppressor.MAX_EXTERNAL_FLOW_GRACE_MS + 1L
    suppressor.armForExternalFlow()
    assertEquals(LockDecision.LOCK, suppressor.consumeForegroundDecision())
  }

  @Test
  fun reset_clearsArmedPendingPauseAndSuppressedState() {
    var now = 10_000L
    val suppressor = AutoLockSuppressor { now }

    suppressor.armForExternalFlow()
    suppressor.onAppPaused()
    suppressor.reset()
    assertEquals(LockDecision.LOCK, suppressor.consumeBackgroundDecision())

    suppressor.armForExternalFlow()
    suppressor.onAppPaused()
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeBackgroundDecision())
    suppressor.reset()
    now += AutoLockSuppressor.MAX_EXTERNAL_FLOW_GRACE_MS + 5_000L
    assertEquals(LockDecision.NO_LOCK, suppressor.consumeForegroundDecision())
  }
}
