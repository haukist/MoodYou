package io.github.haukist.moodyou.reminder

import kotlin.coroutines.cancellation.CancellationException

/**
 * Upper bound for `goAsync()` work in the reminder receivers. Broadcast receivers are ANR'd after
 * roughly 10 s, so the work is cut short (and handed to WorkManager where it matters) before that.
 */
internal const val RECEIVER_WORK_TIMEOUT_MILLIS = 8_000L

/**
 * Like [runCatching], but only for recoverable failures: coroutine cancellation (including
 * `withTimeout` expiry) is rethrown so it can actually stop the work, and [Error]s such as
 * `OutOfMemoryError` are not swallowed.
 */
internal inline fun <T> runCatchingNonFatal(block: () -> T): Result<T> =
  try {
    Result.success(block())
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    Result.failure(e)
  }
