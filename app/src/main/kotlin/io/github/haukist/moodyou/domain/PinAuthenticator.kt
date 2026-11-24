package io.github.haukist.moodyou.domain

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.util.concurrent.atomic.AtomicBoolean

interface PinAuthStore {
  suspend fun readPinCredentialsStrict(): PinLockConfig
  suspend fun readPinLockoutStrict(): PinLockoutState
  suspend fun incrementPinFailure(clock: LockClockReading): PinLockoutState
  suspend fun reanchorPinLockout(clock: LockClockReading): PinLockoutState
  suspend fun clearPinLockout()
  suspend fun replacePinCredentialsIfMatches(
    expectedHash: String,
    newHash: String,
    newSalt: String,
  ): Boolean
}

data class PinRehashPolicy(
  val scope: CoroutineScope? = null,
  val iterations: Int = PinSecurityHelper.DEFAULT_PBKDF2_ITERATIONS,
  val computeDispatcher: CoroutineDispatcher = Dispatchers.Default,
)

/**
 * Coordinates serialized PIN verification, tamper-resistant lockout checks, pre-increment
 * failure tracking, and non-blocking CAS-guarded PBKDF2 rehashing of legacy SHA-256 credentials.
 */
class PinAuthenticator(
  private val store: PinAuthStore,
  private val clock: () -> LockClockReading,
  private val rehashPolicy: PinRehashPolicy = PinRehashPolicy(),
  private val onFailure: (String, Throwable) -> Unit = { _, _ -> },
) {
  private val mutex = Mutex()
  private val rehashInFlight = AtomicBoolean(false)

  private sealed interface CredentialLoad {
    data class Ready(val config: PinLockConfig) : CredentialLoad
    data class Immediate(val result: PinVerificationResult) : CredentialLoad
  }

  /**
   * Re-anchors an active lockout from a previous boot to the current boot's monotonic clock so UI
   * countdowns align with the fail-closed reboot penalty without forcing double waits.
   */
  suspend fun reanchorLockoutIfBootChanged(): PinLockoutState? = mutex.withLock {
    loadEffectiveLockout(readClockOffMain())
  }

  /**
   * Clears lockout state under [mutex] after strong external authentication (such as biometrics)
   * so clearing cannot race with an in-flight PIN verification attempt.
   */
  suspend fun onExternalAuthSuccess(): Unit = mutex.withLock {
    clearLockoutBestEffort()
  }

  /**
   * Verifies [candidate] against stored PIN credentials. Pass `allowRehash = false` when confirming
   * credentials in settings (before deletion) to avoid mutating outgoing credentials.
   */
  suspend fun verify(
    candidate: String,
    allowRehash: Boolean = true,
  ): PinVerificationResult = mutex.withLock {
    val now = readClockOffMain()
    val lockout = loadEffectiveLockout(now)
      ?: return@withLock PinVerificationResult.Error

    AppLockPolicy.remainingLockoutMillis(lockout, now)
      .takeIf { it > 0L }
      ?.let { return@withLock PinVerificationResult.LockedOut(it) }

    val config = when (val loaded = loadEnabledCredentials()) {
      is CredentialLoad.Ready -> loaded.config
      is CredentialLoad.Immediate -> return@withLock loaded.result
    }

    if (!AppLockPolicy.isValidPinFormat(candidate)) {
      return@withLock PinVerificationResult.Invalid(
        failedAttempts = lockout.failedAttempts,
        remainingAttemptsBeforeLockout =
          AppLockPolicy.remainingAttemptsBeforeLockout(lockout.failedAttempts),
      )
    }

    // Commit attempt count before comparing hashes so storage errors or kill cannot create an oracle.
    val reserved = runCatchingNonCancellable("reserve PIN failure attempt") {
      store.incrementPinFailure(now)
    }.getOrElse { return@withLock PinVerificationResult.Error }

    val matched = runCatchingNonCancellable("verify PIN digest") {
      withContext(rehashPolicy.computeDispatcher) {
        AppLockPolicy.verifyPinFailClosed(candidate, config.pinHash, config.pinSalt)
      }
    }.getOrElse { return@withLock PinVerificationResult.Error }

    if (matched) onMatched(candidate, config, allowRehash) else toFailureResult(reserved)
  }

  private suspend fun loadEffectiveLockout(now: LockClockReading): PinLockoutState? {
    val initialLockout = runCatchingNonCancellable("read PIN lockout state") {
      store.readPinLockoutStrict()
    }.getOrNull() ?: return null
    if (!AppLockPolicy.needsBootReanchor(initialLockout, now)) return initialLockout
    return runCatchingNonCancellable("re-anchor PIN lockout state") {
      store.reanchorPinLockout(now)
    }.getOrNull()
  }

  private suspend fun loadEnabledCredentials(): CredentialLoad {
    val config = runCatchingNonCancellable("read PIN credentials") {
      store.readPinCredentialsStrict()
    }.getOrNull() ?: return CredentialLoad.Immediate(PinVerificationResult.Error)

    return when (config.status) {
      PinCredentialStatus.DISABLED -> CredentialLoad.Immediate(PinVerificationResult.Unavailable)
      PinCredentialStatus.INCONSISTENT, PinCredentialStatus.UNKNOWN -> {
        onFailure("PIN credentials are in state ${config.status}", IllegalStateException(config.status.name))
        CredentialLoad.Immediate(PinVerificationResult.CredentialsCorrupted)
      }
      PinCredentialStatus.ENABLED -> CredentialLoad.Ready(config)
    }
  }

  private suspend fun onMatched(
    candidate: String,
    config: PinLockConfig,
    allowRehash: Boolean,
  ): PinVerificationResult {
    clearLockoutBestEffort()
    maybeRehash(candidate, config.pinHash, allowRehash)
    return PinVerificationResult.Success
  }

  private suspend fun maybeRehash(
    candidate: String,
    expectedHash: String?,
    allowRehash: Boolean,
  ) {
    if (!allowRehash || expectedHash == null || !PinSecurityHelper.needsRehash(expectedHash)) return
    val scope = rehashPolicy.scope ?: return executeCasRehash(candidate, expectedHash, lockMutex = false)
    if (!rehashInFlight.compareAndSet(false, true)) return
    scope.launch {
      executeCasRehash(candidate, expectedHash, lockMutex = true)
    }.invokeOnCompletion {
      rehashInFlight.set(false)
    }
  }

  private suspend fun executeCasRehash(
    candidate: String,
    expectedHash: String,
    lockMutex: Boolean,
  ) {
    runCatchingNonCancellable("rehash legacy PIN credentials") {
      val newSalt = PinSecurityHelper.generateSalt()
      val newHash = withContext(rehashPolicy.computeDispatcher) {
        PinSecurityHelper.hashPinWithIterations(candidate, newSalt, rehashPolicy.iterations)
      }
      val replaced = if (lockMutex) {
        mutex.withLock { store.replacePinCredentialsIfMatches(expectedHash, newHash, newSalt) }
      } else {
        store.replacePinCredentialsIfMatches(expectedHash, newHash, newSalt)
      }
      if (!replaced) {
        onFailure(
          "Skipped PIN rehash because stored credentials changed concurrently",
          IllegalStateException("CAS mismatch"),
        )
      }
    }
  }

  private suspend fun clearLockoutBestEffort() {
    if (runCatchingNonCancellable("clear PIN lockout state") { store.clearPinLockout() }.isFailure) {
      runCatchingNonCancellable("retry clear PIN lockout state") { store.clearPinLockout() }
    }
  }

  private suspend fun toFailureResult(reserved: PinLockoutState): PinVerificationResult {
    val backoff = AppLockPolicy.remainingLockoutMillis(reserved, readClockOffMain())
    return if (backoff > 0L) {
      PinVerificationResult.LockedOut(backoff)
    } else {
      PinVerificationResult.Invalid(
        failedAttempts = reserved.failedAttempts,
        remainingAttemptsBeforeLockout =
          AppLockPolicy.remainingAttemptsBeforeLockout(reserved.failedAttempts),
      )
    }
  }

  private suspend fun readClockOffMain(): LockClockReading =
    withContext(rehashPolicy.computeDispatcher) { clock() }

  private suspend fun <T> runCatchingNonCancellable(
    action: String,
    block: suspend () -> T,
  ): Result<T> = try {
    Result.success(block())
  } catch (e: CancellationException) {
    throw e
  } catch (e: Exception) {
    onFailure("Failed to $action", e)
    Result.failure(e)
  }
}
