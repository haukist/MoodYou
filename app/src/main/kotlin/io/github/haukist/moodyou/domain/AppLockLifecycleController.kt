package io.github.haukist.moodyou.domain

/**
 * Mediates Activity lifecycle transitions with [AutoLockSuppressor] and invokes [onLockRequired]
 * whenever auto-lock policy requires locking the app.
 */
class AppLockLifecycleController(
  private val suppressor: AutoLockSuppressor,
  private val onLockRequired: () -> Unit,
) {
  /** Arms suppression right before starting an approved external picker or share chooser. */
  fun armForExternalFlow() = suppressor.armForExternalFlow()

  /** Cancels any pending external-flow suppression after inline completion or failure. */
  fun disarmExternalFlow() = suppressor.disarm()

  /** Notifies the controller that `Activity.onPause()` occurred. */
  fun onAppPaused() = suppressor.onAppPaused()

  /** Notifies the controller that `Activity.onResume()` occurred without reaching `onStop()`. */
  fun onAppResumed() = suppressor.onAppResumed()

  /** Evaluates `Activity.onStop()` background lock decisions unless recreating for config change. */
  fun onAppBackgrounded(isChangingConfigurations: Boolean = false) {
    if (!isChangingConfigurations && suppressor.consumeBackgroundDecision() == LockDecision.LOCK) {
      onLockRequired()
    }
  }

  /** Evaluates `Activity.onStart()` return lock decisions when returning after an external flow. */
  fun onAppForegrounded() {
    if (suppressor.consumeForegroundDecision() == LockDecision.LOCK) {
      onLockRequired()
    }
  }

  /** Clears all suppression state after unlock or PIN removal. */
  fun reset() = suppressor.reset()
}
