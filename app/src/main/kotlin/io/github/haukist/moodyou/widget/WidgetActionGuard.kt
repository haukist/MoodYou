package io.github.haukist.moodyou.widget

import android.os.SystemClock
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

internal const val WIDGET_ACTION_TAG = "MoodYouWidgetAction"

/**
 * Serializes widget write actions and drops repeated taps on the same target within
 * [debounceMillis]. Serialization lets a callback re-check state (e.g. "goal already met") after
 * the previous tap committed, so rapid taps cannot each insert an entry.
 */
internal class WidgetActionGuard(
  private val elapsedClock: () -> Long,
  private val debounceMillis: Long = DEFAULT_DEBOUNCE_MILLIS,
) {
  private val mutex = Mutex()
  private val lastAcceptedAt = HashMap<String, Long>()

  /** Runs [block] exclusively and returns its result, or null when the tap was debounced. */
  suspend fun <T> runExclusive(key: String, block: suspend () -> T): T? = mutex.withLock {
    val now = elapsedClock()
    val last = lastAcceptedAt[key]
    if (last != null && now - last in 0 until debounceMillis) return@withLock null
    lastAcceptedAt[key] = now
    block()
  }

  companion object {
    const val DEFAULT_DEBOUNCE_MILLIS = 1_500L

    /** Process-wide guard shared by all widget action callbacks. */
    val shared: WidgetActionGuard by lazy { WidgetActionGuard(SystemClock::elapsedRealtime) }
  }
}
