package io.github.haukist.moodyou.domain

enum class AppLockState {
  LOADING,
  LOCKED,
  UNLOCKED,
  ERROR,
}

data class PinLockConfig(
  val isPinLockEnabled: Boolean,
  val pinHash: String?,
  val pinSalt: String?,
)

/**
 * Pure state-transition and fail-closed verification rules for app PIN locking.
 */
object AppLockPolicy {
  const val PIN_LENGTH = 4

  fun resolveInitialLockState(isPinLockEnabled: Boolean): AppLockState =
    if (isPinLockEnabled) AppLockState.LOCKED else AppLockState.UNLOCKED

  fun verifyPinFailClosed(
    candidate: String,
    expectedHash: String?,
    salt: String?,
  ): Boolean {
    if (candidate.length != PIN_LENGTH || !candidate.all { it.isDigit() }) return false
    val hash = expectedHash?.takeIf { it.isNotBlank() } ?: return false
    val pinSalt = salt?.takeIf { it.isNotBlank() } ?: return false
    return PinSecurityHelper.verifyPin(candidate, hash, pinSalt)
  }

  /**
   * Transitions to [AppLockState.LOCKED] when backgrounded only if initialization succeeded
   * (`current != LOADING && current != ERROR`) and PIN lock is enabled.
   */
  fun nextStateOnBackground(
    current: AppLockState,
    isPinLockEnabled: Boolean,
  ): AppLockState =
    if ((current == AppLockState.UNLOCKED || current == AppLockState.LOCKED) && isPinLockEnabled) {
      AppLockState.LOCKED
    } else {
      current
    }

  fun nextStateOnUnlockSuccess(current: AppLockState): AppLockState =
    if (current == AppLockState.LOCKED) AppLockState.UNLOCKED else current

  /**
   * Unlocks only when PIN lock is confirmed disabled (both hash and salt absent) to prevent
   * permanent lockout if PIN credentials are cleared while locked, without ever failing open.
   */
  fun onPinConfigChanged(current: AppLockState, config: PinLockConfig): AppLockState {
    if (current != AppLockState.LOCKED) return current
    val confirmedDisabled = !config.isPinLockEnabled &&
      config.pinHash.isNullOrBlank() &&
      config.pinSalt.isNullOrBlank()
    return if (confirmedDisabled) AppLockState.UNLOCKED else current
  }
}
