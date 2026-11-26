package io.github.haukist.moodyou.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {

  private fun captureContext(
    allowScreenshots: Boolean = true,
    lockState: AppLockState = AppLockState.UNLOCKED,
    isPinLockEnabled: Boolean = false,
    isPaused: Boolean = false,
  ) = ScreenCaptureContext(
    allowScreenshots = allowScreenshots,
    lockState = lockState,
    isPinLockEnabled = isPinLockEnabled,
    isPaused = isPaused,
  )

  @Test
  fun allowsScreenCapture_onlyWhenOptedInAndUnlocked() {
    AppLockState.entries.forEach { state ->
      assertFalse(
        "opted out, $state",
        AppLockPolicy.allowsScreenCapture(captureContext(allowScreenshots = false, lockState = state)),
      )
      assertEquals(
        "opted in, $state",
        state == AppLockState.UNLOCKED,
        AppLockPolicy.allowsScreenCapture(captureContext(allowScreenshots = true, lockState = state)),
      )
    }
  }

  @Test
  fun allowsScreenCapture_blocksWhilePausedOnlyWhenPinEnabled() {
    assertFalse(
      AppLockPolicy.allowsScreenCapture(captureContext(isPinLockEnabled = true, isPaused = true)),
    )
    assertTrue(
      AppLockPolicy.allowsScreenCapture(captureContext(isPinLockEnabled = true, isPaused = false)),
    )
    assertTrue(
      AppLockPolicy.allowsScreenCapture(captureContext(isPinLockEnabled = false, isPaused = true)),
    )
  }

  @Test
  fun allowsRecentsScreenshot_blocksWheneverPinEnabledOrNotUnlocked() {
    AppLockState.entries.forEach { state ->
      assertFalse(
        "pin enabled, $state",
        AppLockPolicy.allowsRecentsScreenshot(captureContext(lockState = state, isPinLockEnabled = true)),
      )
      assertFalse(
        "opted out, $state",
        AppLockPolicy.allowsRecentsScreenshot(captureContext(allowScreenshots = false, lockState = state)),
      )
      assertEquals(
        "opted in without pin, $state",
        state == AppLockState.UNLOCKED,
        AppLockPolicy.allowsRecentsScreenshot(captureContext(lockState = state, isPaused = true)),
      )
    }
  }

  @Test
  fun resolveInitialLockState_locksWhenPinEnabled() {
    assertEquals(AppLockState.LOCKED, AppLockPolicy.resolveInitialLockState(PinCredentialStatus.ENABLED))
  }

  @Test
  fun resolveInitialLockState_unlocksWhenPinDisabled() {
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.resolveInitialLockState(PinCredentialStatus.DISABLED))
  }

  @Test
  fun verifyPinFailClosed_rejectsMissingOrBlankHashAndSalt() {
    val salt = PinSecurityHelper.generateSalt()
    val hash = PinSecurityHelper.hashPin("1234", salt)

    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = null, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = "", salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = "   ", salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = null))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = ""))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = "   "))
  }

  @Test
  fun verifyPinFailClosed_rejectsInvalidFormatAndWrongPin() {
    val salt = PinSecurityHelper.generateSalt()
    val hash = PinSecurityHelper.hashPin("1234", salt)

    assertFalse(AppLockPolicy.verifyPinFailClosed("", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("123", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("12345", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("12ab", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("9999", expectedHash = hash, salt = salt))
    assertTrue(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = salt))
  }

  @Test
  fun nextStateOnBackground_respectsLoadingErrorAndPinEnabled() {
    assertEquals(AppLockState.LOADING, AppLockPolicy.nextStateOnBackground(AppLockState.LOADING, true))
    assertEquals(AppLockState.ERROR, AppLockPolicy.nextStateOnBackground(AppLockState.ERROR, true))
    assertEquals(AppLockState.LOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.UNLOCKED, true))
    assertEquals(AppLockState.LOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.LOCKED, true))
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.UNLOCKED, false))
    assertEquals(AppLockState.LOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.LOCKED, false))
  }

  @Test
  fun nextStateOnUnlockSuccess_unlocksOnlyFromLocked() {
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.LOCKED))
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.UNLOCKED))
    assertEquals(AppLockState.LOADING, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.LOADING))
    assertEquals(AppLockState.ERROR, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.ERROR))
  }

  @Test
  fun onPinConfigChanged_unlocksOnlyWhenCredentialsConfirmedCleared() {
    assertEquals(
      AppLockState.UNLOCKED,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOCKED, PinLockConfig(null, null)),
    )
    assertEquals(
      AppLockState.CREDENTIALS_CORRUPTED,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOCKED, PinLockConfig("hash", null)),
    )
    assertEquals(
      AppLockState.CREDENTIALS_CORRUPTED,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOCKED, PinLockConfig(null, "salt")),
    )
    assertEquals(
      AppLockState.LOADING,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOADING, PinLockConfig(null, null)),
    )
  }

  @Test
  fun computeLockoutDurationMillis_appliesExponentialBackoffAndCapAfterFiveFailures() {
    assertEquals(0L, AppLockPolicy.computeLockoutDurationMillis(0))
    assertEquals(0L, AppLockPolicy.computeLockoutDurationMillis(4))
    assertEquals(30_000L, AppLockPolicy.computeLockoutDurationMillis(5))
    assertEquals(60_000L, AppLockPolicy.computeLockoutDurationMillis(6))
    assertEquals(120_000L, AppLockPolicy.computeLockoutDurationMillis(7))
    assertEquals(300_000L, AppLockPolicy.computeLockoutDurationMillis(8))
    assertEquals(900_000L, AppLockPolicy.computeLockoutDurationMillis(9))
    assertEquals(900_000L, AppLockPolicy.computeLockoutDurationMillis(20))
  }

  @Test
  fun nextLockoutOnFailure_and_remainingLockoutMillis_advanceStateProperly() {
    val wall = 1_000_000L
    val elapsed = 500_000L
    val boot = 3
    fun clock(deltaMs: Long = 0L, newBoot: Int = boot) = LockClockReading(
      wallClockMillis = wall + deltaMs,
      elapsedRealtimeMillis = elapsed + deltaMs,
      bootCount = newBoot,
    )

    var state = PinLockoutState()
    repeat(4) { attempt ->
      state = AppLockPolicy.nextLockoutOnFailure(state, clock())
      assertEquals(attempt + 1, state.failedAttempts)
      assertEquals(0L, state.lockoutUntilEpochMillis)
      assertEquals(0L, AppLockPolicy.remainingLockoutMillis(state, clock()))
    }

    // 5th failure activates 30s lockout
    state = AppLockPolicy.nextLockoutOnFailure(state, clock())
    assertEquals(5, state.failedAttempts)
    assertEquals(wall + 30_000L, state.lockoutUntilEpochMillis)
    assertEquals(elapsed + 30_000L, state.lockoutUntilElapsedMillis)
    assertEquals(boot, state.lockoutBootCount)
    assertEquals(30_000L, AppLockPolicy.remainingLockoutMillis(state, clock()))
    assertEquals(10_000L, AppLockPolicy.remainingLockoutMillis(state, clock(deltaMs = 20_000L)))
    assertEquals(0L, AppLockPolicy.remainingLockoutMillis(state, clock(deltaMs = 35_000L)))
  }

  @Test
  fun remainingAttemptsBeforeLockout_clampsNegativeAndOverflow() {
    assertEquals(5, AppLockPolicy.remainingAttemptsBeforeLockout(-10))
    assertEquals(5, AppLockPolicy.remainingAttemptsBeforeLockout(0))
    assertEquals(1, AppLockPolicy.remainingAttemptsBeforeLockout(4))
    assertEquals(0, AppLockPolicy.remainingAttemptsBeforeLockout(5))
    assertEquals(0, AppLockPolicy.remainingAttemptsBeforeLockout(Int.MAX_VALUE))
  }

  @Test
  fun remainingLockoutMillis_sameBootIgnoresWallClockRewindOrFastForward() {
    val base = LockClockReading(wallClockMillis = 1_000_000L, elapsedRealtimeMillis = 500_000L, bootCount = 7)
    var state = PinLockoutState(failedAttempts = 4)
    state = AppLockPolicy.nextLockoutOnFailure(state, base) // 5th failure -> 30s

    // Wall clock rewound or jumped +1 hour forward on SAME boot -> ignored; uses elapsedRealtime
    val spoofed = LockClockReading(
      wallClockMillis = base.wallClockMillis + 3_600_000L,
      elapsedRealtimeMillis = base.elapsedRealtimeMillis + 5_000L,
      bootCount = 7,
    )
    assertEquals(25_000L, AppLockPolicy.remainingLockoutMillis(state, spoofed))

    val rewound = LockClockReading(
      wallClockMillis = base.wallClockMillis - 3_600_000L,
      elapsedRealtimeMillis = base.elapsedRealtimeMillis + 10_000L,
      bootCount = 7,
    )
    assertEquals(20_000L, AppLockPolicy.remainingLockoutMillis(state, rewound))
  }

  @Test
  fun remainingLockoutMillis_crossBootRequiresReanchorOnRewindOrFastForward() {
    val base = LockClockReading(wallClockMillis = 1_000_000L, elapsedRealtimeMillis = 500_000L, bootCount = 7)
    val locked = AppLockPolicy.nextLockoutOnFailure(PinLockoutState(failedAttempts = 4), base) // 5th failure -> 30s

    // Across reboot, wall clock rewound by 10 hours -> returns full 30s step duration.
    val rebootRewound = LockClockReading(
      wallClockMillis = base.wallClockMillis - 36_000_000L,
      elapsedRealtimeMillis = 1_000L,
      bootCount = 8,
    )
    assertTrue(AppLockPolicy.needsBootReanchor(locked, rebootRewound))
    assertEquals(30_000L, AppLockPolicy.remainingLockoutMillis(locked, rebootRewound))

    // Across reboot, wall clock fast-forwarded +10 hours -> fail-closed still returns full 30s.
    val rebootFastForward = LockClockReading(
      wallClockMillis = base.wallClockMillis + 36_000_000L,
      elapsedRealtimeMillis = 1_000L,
      bootCount = 8,
    )
    assertTrue(AppLockPolicy.needsBootReanchor(locked, rebootFastForward))
    assertEquals(30_000L, AppLockPolicy.remainingLockoutMillis(locked, rebootFastForward))

    // Re-anchoring in the new boot counts down cleanly on elapsedRealtime.
    val reanchored = AppLockPolicy.reanchorToClock(locked, rebootFastForward)
    assertFalse(AppLockPolicy.needsBootReanchor(reanchored, rebootFastForward))
    assertEquals(30_000L, AppLockPolicy.remainingLockoutMillis(reanchored, rebootFastForward))
    assertEquals(
      0L,
      AppLockPolicy.remainingLockoutMillis(
        reanchored,
        rebootFastForward.copy(elapsedRealtimeMillis = rebootFastForward.elapsedRealtimeMillis + 30_000L),
      ),
    )
  }

  @Test
  fun missingBootCount_usesMonotonicElapsedAndReanchorsOnRebootReset() {
    val base = LockClockReading(wallClockMillis = 1_000_000L, elapsedRealtimeMillis = 500_000L, bootCount = -1)
    val locked = AppLockPolicy.nextLockoutOnFailure(PinLockoutState(failedAttempts = 4), base)

    // Same boot with bootCount = -1 ignores +10h wall-clock forward jump.
    val spoofedSameBoot = LockClockReading(
      wallClockMillis = base.wallClockMillis + 36_000_000L,
      elapsedRealtimeMillis = base.elapsedRealtimeMillis + 5_000L,
      bootCount = -1,
    )
    assertFalse(AppLockPolicy.needsBootReanchor(locked, spoofedSameBoot))
    assertEquals(25_000L, AppLockPolicy.remainingLockoutMillis(locked, spoofedSameBoot))

    // If elapsedRealtime reset below startedElapsed (rebooted without BOOT_COUNT), fail-closed re-anchor triggers.
    val rebootedNoBootCount = LockClockReading(
      wallClockMillis = base.wallClockMillis + 36_000_000L,
      elapsedRealtimeMillis = 2_000L,
      bootCount = -1,
    )
    assertTrue(AppLockPolicy.needsBootReanchor(locked, rebootedNoBootCount))
    assertEquals(30_000L, AppLockPolicy.remainingLockoutMillis(locked, rebootedNoBootCount))
  }

  @Test
  fun pinLockConfig_toStringRedactsSecretFields() {
    val cfg = PinLockConfig(pinHash = "secretHash", pinSalt = "secretSalt")
    val str = cfg.toString()
    assertFalse(str.contains("secretHash"))
    assertFalse(str.contains("secretSalt"))
  }

  @Test
  fun rebootReanchorSpec_appliesEvenIfPriorBootLockoutHadElapsed_andWhenBootCountFlickers() {
    val base = LockClockReading(wallClockMillis = 1_000_000L, elapsedRealtimeMillis = 500_000L, bootCount = 5)
    var state = PinLockoutState(failedAttempts = 8)
    state = AppLockPolicy.nextLockoutOnFailure(state, base) // 9th -> 900s, untilElapsed = 1_400_000L

    // Reboot even after 2 hours (simulated elapsed reset on boot 6): fail-closed re-anchors 900s.
    val rebootedLate = LockClockReading(wallClockMillis = base.wallClockMillis + 7_200_000L, elapsedRealtimeMillis = 10_000L, bootCount = 6)
    assertTrue(AppLockPolicy.needsBootReanchor(state, rebootedLate))
    assertEquals(900_000L, AppLockPolicy.remainingLockoutMillis(state, rebootedLate))

    // If bootCount flickers from valid (5) to unavailable (-1), fails closed safely.
    val flicker = base.copy(elapsedRealtimeMillis = base.elapsedRealtimeMillis + 5_000L, bootCount = -1)
    assertTrue(AppLockPolicy.needsBootReanchor(state, flicker))
    assertEquals(900_000L, AppLockPolicy.remainingLockoutMillis(state, flicker))

    // lockoutDeadlineElapsed, INCONSISTENT fail-closed status, and boundary helpers
    assertEquals(500_000L + 900_000L, AppLockPolicy.lockoutDeadlineElapsed(state, base))
    assertEquals(0L, AppLockPolicy.lockoutDeadlineElapsed(PinLockoutState(), base))
    assertEquals(0L, AppLockPolicy.computeLockoutDurationMillis(-1))
    assertFalse(AppLockPolicy.needsBootReanchor(PinLockoutState(failedAttempts = 4), rebootedLate))
    assertEquals(Long.MAX_VALUE, AppLockPolicy.saturatingAdd(Long.MAX_VALUE - 5L, 100L))
    assertTrue(
      runCatching { AppLockPolicy.saturatingAdd(10L, -1L) }.exceptionOrNull() is IllegalArgumentException,
    )
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.onPinStatusChanged(AppLockState.LOCKED, PinCredentialStatus.DISABLED))
    assertEquals(AppLockState.LOCKED, AppLockPolicy.onPinStatusChanged(AppLockState.LOCKED, PinCredentialStatus.ENABLED))
    assertEquals(
      AppLockState.CREDENTIALS_CORRUPTED,
      AppLockPolicy.onPinStatusChanged(AppLockState.LOCKED, PinCredentialStatus.INCONSISTENT),
    )
    assertEquals(
      AppLockState.UNLOCKED,
      AppLockPolicy.onPinStatusChanged(AppLockState.CREDENTIALS_CORRUPTED, PinCredentialStatus.DISABLED),
    )
    assertEquals(
      AppLockState.LOCKED,
      AppLockPolicy.onPinStatusChanged(AppLockState.CREDENTIALS_CORRUPTED, PinCredentialStatus.ENABLED),
    )
    assertEquals(AppLockState.CREDENTIALS_CORRUPTED, AppLockPolicy.resolveInitialLockState(PinCredentialStatus.INCONSISTENT))
    assertEquals(AppLockState.ERROR, AppLockPolicy.resolveInitialLockState(PinCredentialStatus.UNKNOWN))
    assertEquals(
      AppLockState.CREDENTIALS_CORRUPTED,
      AppLockPolicy.nextStateOnBackground(AppLockState.UNLOCKED, PinCredentialStatus.INCONSISTENT),
    )
    assertEquals(
      AppLockState.LOCKED,
      AppLockPolicy.nextStateOnBackground(AppLockState.UNLOCKED, PinCredentialStatus.UNKNOWN),
    )
  }

  @Test
  fun nextLockoutOnFailure_clampsIntMaxAttemptsSafely() {
    val base = LockClockReading(wallClockMillis = 1_000_000L, elapsedRealtimeMillis = 500_000L, bootCount = 2)
    val state = AppLockPolicy.nextLockoutOnFailure(
      PinLockoutState(failedAttempts = Int.MAX_VALUE),
      base,
    )
    assertEquals(Int.MAX_VALUE, state.failedAttempts)
    assertEquals(900_000L, AppLockPolicy.remainingLockoutMillis(state, base))
  }
}
