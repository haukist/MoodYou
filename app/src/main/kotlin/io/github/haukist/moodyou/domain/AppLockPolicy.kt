package io.github.haukist.moodyou.domain

enum class AppLockState {
  LOADING,
  LOCKED,
  UNLOCKED,
  ERROR,
  CREDENTIALS_CORRUPTED,
}

enum class PinCredentialStatus {
  ENABLED,
  DISABLED,
  INCONSISTENT,
  UNKNOWN,
}

data class PinLockConfig(
  val pinHash: String?,
  val pinSalt: String?,
) {
  val status: PinCredentialStatus
    get() = when {
      !pinHash.isNullOrBlank() && !pinSalt.isNullOrBlank() -> PinCredentialStatus.ENABLED
      pinHash.isNullOrBlank() && pinSalt.isNullOrBlank() -> PinCredentialStatus.DISABLED
      else -> PinCredentialStatus.INCONSISTENT
    }

  val isPinLockEnabled: Boolean
    get() = status == PinCredentialStatus.ENABLED

  override fun toString(): String = "PinLockConfig(status=$status)"
}

data class LockClockReading(
  val wallClockMillis: Long,
  val elapsedRealtimeMillis: Long,
  val bootCount: Int,
)

data class PinLockoutState(
  val failedAttempts: Int = 0,
  val lockoutUntilEpochMillis: Long = 0L,
  val lockoutUntilElapsedMillis: Long = 0L,
  val lockoutBootCount: Int = -1,
)

sealed interface PinVerificationResult {
  data object Success : PinVerificationResult

  data class Invalid(
    val failedAttempts: Int,
    val remainingAttemptsBeforeLockout: Int,
  ) : PinVerificationResult

  data class LockedOut(val remainingMillis: Long) : PinVerificationResult

  data object Unavailable : PinVerificationResult

  data object CredentialsCorrupted : PinVerificationResult

  data object Stale : PinVerificationResult

  data object Error : PinVerificationResult
}

sealed interface PinRemovalResult {
  data object Removed : PinRemovalResult
  data object AlreadyOff : PinRemovalResult
  data object SaveFailed : PinRemovalResult
  data class VerificationFailed(val result: PinVerificationResult) : PinRemovalResult
}

data class ScreenCaptureContext(
  val allowScreenshots: Boolean,
  val lockState: AppLockState,
  val isPinLockEnabled: Boolean,
  val isPaused: Boolean,
)

/**
 * Pure state-transition, stepped lockout, and fail-closed verification rules for app PIN locking.
 */
object AppLockPolicy {
  const val PIN_LENGTH = 4
  const val MAX_ATTEMPTS_BEFORE_LOCKOUT = 5

  // Stepped lockout durations indexed by (failedAttempts - MAX_ATTEMPTS_BEFORE_LOCKOUT).
  private val LOCKOUT_STEPS_MS = longArrayOf(30_000L, 60_000L, 120_000L, 300_000L, 900_000L)

  /** Resolves initial lock state fail-closed when credentials are half-corrupt or unreadable. */
  fun resolveInitialLockState(status: PinCredentialStatus): AppLockState = when (status) {
    PinCredentialStatus.ENABLED -> AppLockState.LOCKED
    PinCredentialStatus.DISABLED -> AppLockState.UNLOCKED
    PinCredentialStatus.INCONSISTENT -> AppLockState.CREDENTIALS_CORRUPTED
    PinCredentialStatus.UNKNOWN -> AppLockState.ERROR
  }

  /**
   * Screen capture is allowed only when opted in AND confirmed [AppLockState.UNLOCKED] (fail-closed).
   * While paused with PIN lock active, capture is re-blocked immediately so pre-`onStop` Recents
   * task snapshots (especially on API 29-32) cannot expose unlocked diary content.
   */
  fun allowsScreenCapture(context: ScreenCaptureContext): Boolean =
    isUnlockedWithOptIn(context) && !(context.isPinLockEnabled && context.isPaused)

  /**
   * Recents thumbnails are allowed only when opted in, confirmed [AppLockState.UNLOCKED], and PIN
   * lock is disabled. Intentionally independent of `isPaused` so Recents visibility does not
   * flicker when PIN lock is off.
   */
  fun allowsRecentsScreenshot(context: ScreenCaptureContext): Boolean =
    isUnlockedWithOptIn(context) && !context.isPinLockEnabled

  private fun isUnlockedWithOptIn(context: ScreenCaptureContext): Boolean =
    context.allowScreenshots && context.lockState == AppLockState.UNLOCKED

  fun isValidPinFormat(candidate: String): Boolean =
    candidate.length == PIN_LENGTH && candidate.all { it.isDigit() }

  fun verifyPinFailClosed(
    candidate: String,
    expectedHash: String?,
    salt: String?,
  ): Boolean {
    if (!isValidPinFormat(candidate)) return false
    val hash = expectedHash?.takeIf { it.isNotBlank() } ?: return false
    val pinSalt = salt?.takeIf { it.isNotBlank() } ?: return false
    return PinSecurityHelper.verifyPin(candidate, hash, pinSalt)
  }

  fun computeLockoutDurationMillis(failedAttempts: Int): Long {
    val step = failedAttempts - MAX_ATTEMPTS_BEFORE_LOCKOUT
    if (step < 0) return 0L
    return LOCKOUT_STEPS_MS[step.coerceAtMost(LOCKOUT_STEPS_MS.lastIndex)]
  }

  fun remainingAttemptsBeforeLockout(failedAttempts: Int): Int =
    (MAX_ATTEMPTS_BEFORE_LOCKOUT - failedAttempts.coerceAtLeast(0)).coerceAtLeast(0)

  /**
   * Computes remaining lockout duration using monotonic elapsed time rather than wall clock so
   * users cannot bypass or extend lockouts by changing system time.
   *
   * Security tradeoff (fail-closed): if the device rebooted or monotonic session identity cannot be
   * verified (including when `failedAttempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT` has not yet been
   * cleared by a successful unlock), returns the full step duration (`maxForAttempts`) so
   * [PinAuthenticator] re-anchors the lockout to the new boot's monotonic clock.
   */
  fun remainingLockoutMillis(
    state: PinLockoutState,
    clock: LockClockReading,
  ): Long {
    val maxForAttempts = computeLockoutDurationMillis(state.failedAttempts)
    if (maxForAttempts <= 0L) return 0L
    if (!isSameBootSession(state, clock, maxForAttempts)) {
      return maxForAttempts
    }
    return (state.lockoutUntilElapsedMillis - clock.elapsedRealtimeMillis).coerceIn(0L, maxForAttempts)
  }

  fun lockoutDeadlineElapsed(
    state: PinLockoutState,
    clock: LockClockReading,
  ): Long {
    val remaining = remainingLockoutMillis(state, clock)
    return if (remaining > 0L) saturatingAdd(clock.elapsedRealtimeMillis, remaining) else 0L
  }

  /**
   * Returns true whenever an un-cleared lockout (`failedAttempts >= MAX_ATTEMPTS_BEFORE_LOCKOUT`)
   * lacks a verified monotonic anchor for the current boot session, including expired lockouts
   * from an earlier boot (fail-closed policy; cleared only upon successful authentication).
   */
  fun needsBootReanchor(
    state: PinLockoutState,
    clock: LockClockReading,
  ): Boolean {
    val maxForAttempts = computeLockoutDurationMillis(state.failedAttempts)
    return maxForAttempts > 0L && !isSameBootSession(state, clock, maxForAttempts)
  }

  fun reanchorToClock(
    state: PinLockoutState,
    clock: LockClockReading,
  ): PinLockoutState {
    val duration = computeLockoutDurationMillis(state.failedAttempts)
    if (duration <= 0L) return state
    return PinLockoutState(
      failedAttempts = state.failedAttempts.coerceAtLeast(0),
      // Kept for diagnostic parity / legacy schema inspection; never trusted for enforcement.
      lockoutUntilEpochMillis = saturatingAdd(clock.wallClockMillis, duration),
      lockoutUntilElapsedMillis = saturatingAdd(clock.elapsedRealtimeMillis, duration),
      lockoutBootCount = clock.bootCount,
    )
  }

  fun nextLockoutOnFailure(
    current: PinLockoutState,
    clock: LockClockReading,
  ): PinLockoutState {
    val baseAttempts = current.failedAttempts.coerceAtLeast(0)
    val nextAttempts = if (baseAttempts == Int.MAX_VALUE) Int.MAX_VALUE else baseAttempts + 1
    val duration = computeLockoutDurationMillis(nextAttempts)
    return if (duration > 0L) {
      PinLockoutState(
        failedAttempts = nextAttempts,
        // Kept for legacy compatibility; enforcement relies exclusively on elapsedRealtimeMillis.
        lockoutUntilEpochMillis = saturatingAdd(clock.wallClockMillis, duration),
        lockoutUntilElapsedMillis = saturatingAdd(clock.elapsedRealtimeMillis, duration),
        lockoutBootCount = clock.bootCount,
      )
    } else {
      PinLockoutState(failedAttempts = nextAttempts)
    }
  }

  private fun isSameBootSession(
    state: PinLockoutState,
    clock: LockClockReading,
    maxForAttempts: Long,
  ): Boolean {
    if (state.lockoutUntilElapsedMillis <= 0L) return false
    val startedElapsed = (state.lockoutUntilElapsedMillis - maxForAttempts).coerceAtLeast(0L)
    if (clock.elapsedRealtimeMillis < startedElapsed) return false
    if (state.lockoutBootCount >= 0 || clock.bootCount >= 0) {
      return state.lockoutBootCount >= 0 && clock.bootCount == state.lockoutBootCount
    }
    return true
  }

  internal fun saturatingAdd(base: Long, delta: Long): Long {
    require(delta >= 0L) { "delta must be non-negative: $delta" }
    return if (base > Long.MAX_VALUE - delta) Long.MAX_VALUE else base + delta
  }

  /**
   * Transitions to [AppLockState.LOCKED] (or [AppLockState.CREDENTIALS_CORRUPTED] if half-corrupted)
   * when backgrounded only if initialization succeeded (`current == UNLOCKED || current == LOCKED`).
   */
  fun nextStateOnBackground(
    current: AppLockState,
    status: PinCredentialStatus,
  ): AppLockState {
    if (current != AppLockState.UNLOCKED && current != AppLockState.LOCKED) return current
    return when (status) {
      PinCredentialStatus.DISABLED -> current
      PinCredentialStatus.INCONSISTENT -> AppLockState.CREDENTIALS_CORRUPTED
      PinCredentialStatus.ENABLED, PinCredentialStatus.UNKNOWN -> AppLockState.LOCKED
    }
  }

  fun nextStateOnBackground(
    current: AppLockState,
    isPinLockEnabled: Boolean,
  ): AppLockState = nextStateOnBackground(
    current,
    if (isPinLockEnabled) PinCredentialStatus.ENABLED else PinCredentialStatus.DISABLED,
  )

  fun nextStateOnUnlockSuccess(current: AppLockState): AppLockState =
    if (current == AppLockState.LOCKED) AppLockState.UNLOCKED else current

  /**
   * Transitions across observed PIN status changes fail-closed: only verified [PinCredentialStatus.DISABLED]
   * unlocks [AppLockState.LOCKED], confirmed [PinCredentialStatus.INCONSISTENT] enters
   * [AppLockState.CREDENTIALS_CORRUPTED], and recovery from corruption occurs when status becomes valid.
   */
  fun onPinStatusChanged(current: AppLockState, status: PinCredentialStatus): AppLockState = when {
    current == AppLockState.LOCKED && status == PinCredentialStatus.DISABLED -> AppLockState.UNLOCKED
    current == AppLockState.LOCKED && status == PinCredentialStatus.INCONSISTENT ->
      AppLockState.CREDENTIALS_CORRUPTED
    current == AppLockState.CREDENTIALS_CORRUPTED &&
      (status == PinCredentialStatus.ENABLED || status == PinCredentialStatus.DISABLED) ->
      resolveInitialLockState(status)
    else -> current
  }

  fun onPinConfigChanged(current: AppLockState, config: PinLockConfig): AppLockState =
    onPinStatusChanged(current, config.status)
}
