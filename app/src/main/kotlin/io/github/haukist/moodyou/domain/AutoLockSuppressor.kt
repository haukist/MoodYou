package io.github.haukist.moodyou.domain

enum class LockDecision {
  LOCK,
  NO_LOCK,
}

/**
 * Coordinates one-shot, lifecycle-aware auto-lock suppression when launching external system flows
 * (document pickers, share choosers, system media pickers).
 *
 * Lifecycle state machine:
 * 1. [armForExternalFlow] records an outgoing launch timestamp (within [ARM_TO_PAUSE_WINDOW_MS] = 2s).
 * 2. [onAppPaused] promotes a fresh arm to a pending pause anchor (capturing chooser dwell time).
 * 3. If a translucent overlay (canceled chooser / permission dialog) returns without stopping,
 *    [onAppResumed] disarms the pending/armed tokens immediately so a later Home press still locks.
 *    Note: permission prompts opt out of arming entirely, whereas chooser/picker flows intentionally
 *    allow pause-to-stop within [MAX_PENDING_PAUSE_MS] as an accepted, time-bounded residual tradeoff.
 * 4. If an external app takes focus ([consumeBackgroundDecision] on `Activity.onStop()`), suppression
 *    succeeds once only if the pending pause started within [MAX_PENDING_PAUSE_MS] (60s), anchoring
 *    grace at pause time so total chooser + external duration stays bounded by [MAX_EXTERNAL_FLOW_GRACE_MS] (120s).
 * 5. [consumeForegroundDecision] (on `Activity.onStart()`) returns [LockDecision.LOCK] fail-closed whenever the
 *    external flow exceeded [MAX_EXTERNAL_FLOW_GRACE_MS]; `Activity.onStart()` during cold launch returns
 *    [LockDecision.NO_LOCK].
 */
class AutoLockSuppressor(
  private val elapsedRealtimeClock: () -> Long,
) {
  private var armedAtElapsedMs: Long? = null
  private var pendingPauseSinceElapsedMs: Long? = null
  private var suppressedSinceElapsedMs: Long? = null

  /** Marks an imminent external Activity/picker launch. Expected on main thread right before launch. */
  @Synchronized
  fun armForExternalFlow() {
    armedAtElapsedMs = elapsedRealtimeClock()
    pendingPauseSinceElapsedMs = null
  }

  /** Cancels any pending or unused external-flow arm (e.g., launch failure or instant result callback). */
  @Synchronized
  fun disarm() {
    armedAtElapsedMs = null
    pendingPauseSinceElapsedMs = null
  }

  /** Called from `Activity.onPause()`. Promotes a fresh arm into a pending pause state. */
  @Synchronized
  fun onAppPaused() {
    val armedAt = armedAtElapsedMs ?: return
    armedAtElapsedMs = null
    val now = elapsedRealtimeClock()
    pendingPauseSinceElapsedMs = if ((now - armedAt) in 0L..ARM_TO_PAUSE_WINDOW_MS) {
      now
    } else {
      null
    }
  }

  /** Called from `Activity.onResume()`. Discards any arm/pending-pause that never reached `Activity.onStop()`. */
  @Synchronized
  fun onAppResumed() {
    armedAtElapsedMs = null
    pendingPauseSinceElapsedMs = null
  }

  /**
   * Called from `Activity.onStop()`. Consumes pending-pause state and returns [LockDecision.NO_LOCK]
   * once only if pause occurred within [MAX_PENDING_PAUSE_MS]; otherwise clears state and returns
   * [LockDecision.LOCK].
   */
  @Synchronized
  fun consumeBackgroundDecision(): LockDecision {
    val pauseSince = pendingPauseSinceElapsedMs
    armedAtElapsedMs = null
    pendingPauseSinceElapsedMs = null
    val now = elapsedRealtimeClock()
    if (pauseSince != null && (now - pauseSince) in 0L..MAX_PENDING_PAUSE_MS) {
      suppressedSinceElapsedMs = pauseSince
      return LockDecision.NO_LOCK
    }
    suppressedSinceElapsedMs = null
    return LockDecision.LOCK
  }

  /**
   * Called from `Activity.onStart()` (also on cold start / configuration change). Returns
   * [LockDecision.LOCK] only when an active external-flow grace window exceeded
   * [MAX_EXTERNAL_FLOW_GRACE_MS] or clock moved backward; returns [LockDecision.NO_LOCK] otherwise.
   */
  @Synchronized
  fun consumeForegroundDecision(): LockDecision {
    val suppressedSince = suppressedSinceElapsedMs ?: return LockDecision.NO_LOCK
    suppressedSinceElapsedMs = null
    val elapsedAway = elapsedRealtimeClock() - suppressedSince
    return if (elapsedAway < 0L || elapsedAway > MAX_EXTERNAL_FLOW_GRACE_MS) {
      LockDecision.LOCK
    } else {
      LockDecision.NO_LOCK
    }
  }

  /** Clears all arm, pending, and active suppression timestamps (e.g., on unlock or PIN removal). */
  @Synchronized
  fun reset() {
    armedAtElapsedMs = null
    pendingPauseSinceElapsedMs = null
    suppressedSinceElapsedMs = null
  }

  companion object {
    const val ARM_TO_PAUSE_WINDOW_MS = 2_000L
    const val MAX_PENDING_PAUSE_MS = 60_000L
    const val MAX_EXTERNAL_FLOW_GRACE_MS = 120_000L
  }
}
