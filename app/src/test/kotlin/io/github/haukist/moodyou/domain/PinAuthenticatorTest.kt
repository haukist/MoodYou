package io.github.haukist.moodyou.domain

import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException
import java.security.MessageDigest
import java.util.Base64

@OptIn(ExperimentalCoroutinesApi::class)
class PinAuthenticatorTest {

  private class FakePinAuthStore(
    var credentials: PinLockConfig = PinLockConfig(pinHash = null, pinSalt = null),
    var lockout: PinLockoutState = PinLockoutState(),
  ) : PinAuthStore {
    var readLockoutError: Exception? = null
    var readCredentialsError: Exception? = null
    var incrementError: Exception? = null
    var reanchorError: Exception? = null
    var clearError: Exception? = null
    var replaceError: Exception? = null
    var simulateExternalCredentialChange: (() -> Unit)? = null

    var readCredentialsCount = 0
    var reanchorCount = 0
    var clearCount = 0
    var clearFailuresRemaining = 0
    var replaceCount = 0
    var firstReadLockoutGate: CompletableDeferred<Unit>? = null
    var activeReads = 0
    var maxConcurrentReads = 0

    override suspend fun readPinCredentialsStrict(): PinLockConfig {
      readCredentialsCount++
      readCredentialsError?.let { throw it }
      return credentials
    }

    override suspend fun readPinLockoutStrict(): PinLockoutState {
      activeReads++
      if (activeReads > maxConcurrentReads) maxConcurrentReads = activeReads
      try {
        firstReadLockoutGate?.await()
        readLockoutError?.let { throw it }
        return lockout
      } finally {
        activeReads--
      }
    }

    override suspend fun incrementPinFailure(clock: LockClockReading): PinLockoutState {
      incrementError?.let { throw it }
      lockout = AppLockPolicy.nextLockoutOnFailure(lockout, clock)
      return lockout
    }

    override suspend fun reanchorPinLockout(clock: LockClockReading): PinLockoutState {
      reanchorError?.let { throw it }
      reanchorCount++
      lockout = AppLockPolicy.reanchorToClock(lockout, clock)
      return lockout
    }

    override suspend fun clearPinLockout() {
      clearCount++
      if (clearFailuresRemaining > 0) {
        clearFailuresRemaining--
        throw IOException("transient clear failure")
      }
      clearError?.let { throw it }
      lockout = PinLockoutState()
    }

    override suspend fun replacePinCredentialsIfMatches(
      expectedHash: String,
      newHash: String,
      newSalt: String,
    ): Boolean {
      simulateExternalCredentialChange?.invoke()
      replaceError?.let { throw it }
      if (credentials.pinHash != expectedHash) return false
      replaceCount++
      credentials = PinLockConfig(pinHash = newHash, pinSalt = newSalt)
      return true
    }
  }

  private fun authenticator(
    store: PinAuthStore,
    clock: () -> LockClockReading,
    rehashScope: CoroutineScope? = null,
    rehashIterations: Int = 1_000,
    onFailure: (String, Throwable) -> Unit = { _, _ -> },
  ): PinAuthenticator = PinAuthenticator(
    store = store,
    clock = clock,
    rehashPolicy = PinRehashPolicy(
      scope = rehashScope,
      iterations = rehashIterations,
      computeDispatcher = Dispatchers.Unconfined,
    ),
    onFailure = onFailure,
  )

  private fun fastConfig(pin: String = "4829"): PinLockConfig {
    val salt = PinSecurityHelper.generateSalt()
    val hash = PinSecurityHelper.hashPinWithIterations(pin, salt, iterations = 1_000)
    return PinLockConfig(pinHash = hash, pinSalt = salt)
  }

  private fun legacySha256Config(pin: String = "4829"): PinLockConfig {
    val salt = PinSecurityHelper.generateSalt()
    val bytes = MessageDigest.getInstance("SHA-256").digest("$salt:$pin".toByteArray(Charsets.UTF_8))
    val hash = Base64.getEncoder().encodeToString(bytes)
    return PinLockConfig(pinHash = hash, pinSalt = salt)
  }

  @Test
  fun activeLockout_shortCircuitsWithoutReadingCredentials() = runTest {
    val clock = LockClockReading(wallClockMillis = 1_000_000L, elapsedRealtimeMillis = 500_000L, bootCount = 2)
    val store = FakePinAuthStore(
      credentials = fastConfig("4829"),
      lockout = PinLockoutState(
        failedAttempts = 5,
        lockoutUntilEpochMillis = clock.wallClockMillis + 25_000L,
        lockoutUntilElapsedMillis = clock.elapsedRealtimeMillis + 25_000L,
        lockoutBootCount = 2,
      ),
    )
    val auth = authenticator(store, { clock })

    val result = auth.verify("4829")
    assertEquals(PinVerificationResult.LockedOut(25_000L), result)
    assertEquals(0, store.readCredentialsCount)
    assertEquals(5, store.lockout.failedAttempts)
  }

  @Test
  fun steppedLockout_fourInvalidThenFifthThenExpiredSixthEscalates() = runTest {
    var wall = 1_000_000L
    var elapsed = 200_000L
    val boot = 4
    val store = FakePinAuthStore(credentials = fastConfig("4829"))
    val auth = authenticator(store, { LockClockReading(wall, elapsed, boot) })

    for (attempt in 1..4) {
      assertEquals(
        PinVerificationResult.Invalid(attempt, 5 - attempt),
        auth.verify("0000"),
      )
    }

    assertEquals(PinVerificationResult.LockedOut(30_000L), auth.verify("0000"))

    wall += 30_001L
    elapsed += 30_001L
    assertEquals(PinVerificationResult.LockedOut(60_000L), auth.verify("0000"))
  }

  @Test
  fun validPin_clearsPreIncrementedLockoutState() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val store = FakePinAuthStore(
      credentials = fastConfig("4829"),
      lockout = PinLockoutState(failedAttempts = 4),
    )
    val auth = authenticator(store, { clock })

    assertEquals(PinVerificationResult.Success, auth.verify("4829", allowRehash = false))
    assertEquals(1, store.clearCount)
    assertEquals(PinLockoutState(), store.lockout)
  }

  @Test
  fun incrementFailure_abortsBeforeComparingEvenValidPin() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val store = FakePinAuthStore(credentials = fastConfig("4829")).apply {
      incrementError = IOException("storage full")
    }
    val logged = mutableListOf<String>()
    val auth = authenticator(store, { clock }) { m, _ -> logged.add(m) }

    assertEquals(PinVerificationResult.Error, auth.verify("4829"))
    assertEquals(0, store.clearCount)
    assertEquals(1, logged.size)
  }

  @Test
  fun legacySha256Pin_skipsRehashWhenDisallowed() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val readOnlyStore = FakePinAuthStore(credentials = legacySha256Config("4829"))
    val auth = authenticator(readOnlyStore, { clock }, rehashScope = this)

    assertEquals(PinVerificationResult.Success, auth.verify("4829", allowRehash = false))
    runCurrent()
    assertEquals(0, readOnlyStore.replaceCount)
  }

  @Test
  fun legacySha256Pin_rehashesAsynchronouslyWhenAllowed() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val upgradeStore = FakePinAuthStore(credentials = legacySha256Config("4829"))
    val auth = authenticator(
      upgradeStore,
      { clock },
      rehashScope = this,
      rehashIterations = PinSecurityHelper.DEFAULT_PBKDF2_ITERATIONS,
    )

    assertEquals(PinVerificationResult.Success, auth.verify("4829", allowRehash = true))
    runCurrent()
    assertEquals(1, upgradeStore.replaceCount)
    val upgradedHash = upgradeStore.credentials.pinHash!!
    assertTrue(upgradedHash.startsWith("pbkdf2_sha256\$210000\$"))
    assertFalse(PinSecurityHelper.needsRehash(upgradedHash))
  }

  @Test
  fun legacySha256Pin_casSkipsOverwriteOnConcurrentChange() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val conflictNew = fastConfig("9999")
    val raceStore = FakePinAuthStore(credentials = legacySha256Config("4829")).apply {
      simulateExternalCredentialChange = { credentials = conflictNew }
    }
    val auth = authenticator(raceStore, { clock }, rehashScope = this)

    assertEquals(PinVerificationResult.Success, auth.verify("4829", allowRehash = true))
    runCurrent()
    assertEquals(0, raceStore.replaceCount)
    assertEquals(conflictNew, raceStore.credentials)
  }

  @Test
  fun bestEffortClearOrRehashFailure_stillReturnsSuccess() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val logged = mutableListOf<String>()
    val store = FakePinAuthStore(
      credentials = legacySha256Config("4829"),
      lockout = PinLockoutState(failedAttempts = 2),
    ).apply {
      clearError = IOException("disk full on clear")
      replaceError = IOException("disk full on rehash")
    }
    val auth = authenticator(store, { clock }) { msg, _ -> logged.add(msg) }

    assertEquals(PinVerificationResult.Success, auth.verify("4829", allowRehash = true))
    assertEquals(3, logged.size)
  }

  @Test
  fun wallClockTampering_doesNotBypassSameBootOrRebootLockout() = runTest {
    var wall = 1_000_000L
    var elapsed = 500_000L
    var boot = 10
    val store = FakePinAuthStore(credentials = fastConfig("4829"))
    val auth = authenticator(store, { LockClockReading(wall, elapsed, boot) })

    repeat(4) { auth.verify("0000") }
    assertEquals(PinVerificationResult.LockedOut(30_000L), auth.verify("0000"))

    wall += 86_400_000L
    elapsed += 5_000L
    assertEquals(PinVerificationResult.LockedOut(25_000L), auth.verify("4829"))

    boot += 1
    wall += 86_400_000L
    elapsed = 1_000L
    assertEquals(PinVerificationResult.LockedOut(30_000L), auth.verify("4829"))
    assertEquals(1, store.reanchorCount)
    assertEquals(5, store.readCredentialsCount)

    elapsed += 30_000L
    assertEquals(PinVerificationResult.Success, auth.verify("4829", allowRehash = false))
  }

  @Test
  fun missingCredentials_returnUnavailable() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val auth = authenticator(FakePinAuthStore(), { clock })
    assertEquals(PinVerificationResult.Unavailable, auth.verify("4829"))
  }

  @Test
  fun strictStorageIoFailures_returnErrorFailClosed() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val logged = mutableListOf<String>()

    val lockoutFailStore = FakePinAuthStore(credentials = fastConfig("4829")).apply {
      readLockoutError = IOException("corrupt lockout store")
    }
    assertEquals(
      PinVerificationResult.Error,
      authenticator(lockoutFailStore, { clock }) { m, _ -> logged.add(m) }.verify("4829"),
    )

    val credFailStore = FakePinAuthStore().apply {
      readCredentialsError = IOException("corrupt cred store")
    }
    assertEquals(
      PinVerificationResult.Error,
      authenticator(credFailStore, { clock }) { m, _ -> logged.add(m) }.verify("4829"),
    )

    val reanchorFailStore = FakePinAuthStore(
      credentials = fastConfig("4829"),
      lockout = PinLockoutState(failedAttempts = 5, lockoutUntilElapsedMillis = 10_000L, lockoutBootCount = 0),
    ).apply {
      reanchorError = IOException("reanchor write failed")
    }
    assertEquals(
      PinVerificationResult.Error,
      authenticator(reanchorFailStore, { clock }) { m, _ -> logged.add(m) }.verify("4829"),
    )
    assertEquals(3, logged.size)
  }

  @Test
  fun malformedHash_doesNotThrowAndCountsAsInvalid() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val store = FakePinAuthStore(
      credentials = PinLockConfig(pinHash = "pbkdf2_sha256\$bad\$!!!", pinSalt = "s"),
    )
    val auth = authenticator(store, { clock })
    assertEquals(PinVerificationResult.Invalid(1, 4), auth.verify("4829"))
  }

  @Test
  fun concurrentVerify_callsAreSerializedByMutex() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val gate = CompletableDeferred<Unit>()
    val store = FakePinAuthStore(credentials = fastConfig("4829")).apply {
      firstReadLockoutGate = gate
    }
    val auth = authenticator(store, { clock })

    val first = async { auth.verify("0000") }
    val second = async { auth.verify("0000") }
    runCurrent()
    assertEquals(1, store.activeReads)

    store.firstReadLockoutGate = null
    gate.complete(Unit)

    val r1 = first.await()
    val r2 = second.await()
    assertEquals(1, store.maxConcurrentReads)
    assertEquals(PinVerificationResult.Invalid(1, 4), r1)
    assertEquals(PinVerificationResult.Invalid(2, 3), r2)
  }

  @Test
  fun externalAuthSuccess_and_clearRetry_clearLockoutCleanly() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val store = FakePinAuthStore(
      credentials = fastConfig("4829"),
      lockout = PinLockoutState(failedAttempts = 5, lockoutUntilElapsedMillis = 530_000L, lockoutBootCount = 1),
    ).apply {
      clearFailuresRemaining = 1
    }
    val auth = authenticator(store, { clock })

    auth.onExternalAuthSuccess()
    assertEquals(2, store.clearCount)
    assertEquals(PinLockoutState(), store.lockout)
  }

  @Test
  fun nonFourDigitCandidate_returnsInvalidWithoutIncrementingFailures() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val store = FakePinAuthStore(credentials = fastConfig("4829"))
    val auth = authenticator(store, { clock })

    assertEquals(PinVerificationResult.Invalid(0, 5), auth.verify("12"))
    assertEquals(PinVerificationResult.Invalid(0, 5), auth.verify("abcd"))
    assertEquals(0, store.lockout.failedAttempts)
  }

  @Test
  fun reanchorLockoutIfBootChanged_isNoOpWhenBootMatches_andReanchorsOnBootChange() = runTest {
    var boot = 3
    var elapsed = 500_000L
    val store = FakePinAuthStore(
      credentials = fastConfig("4829"),
      lockout = PinLockoutState(failedAttempts = 5, lockoutUntilElapsedMillis = 530_000L, lockoutBootCount = 3),
    )
    val auth = authenticator(store, { LockClockReading(1_000_000L, elapsed, boot) })

    auth.reanchorLockoutIfBootChanged()
    assertEquals(0, store.reanchorCount)

    boot = 4
    elapsed = 1_500L
    val reanchored = auth.reanchorLockoutIfBootChanged()
    assertEquals(1, store.reanchorCount)
    assertEquals(31_500L, reanchored?.lockoutUntilElapsedMillis)
  }

  @Test
  fun inconsistentCredentials_returnCredentialsCorruptedNeverUnavailable() = runTest {
    val clock = LockClockReading(1_000_000L, 500_000L, 1)
    val hashOnlyStore = FakePinAuthStore(credentials = PinLockConfig(pinHash = "onlyHash", pinSalt = null))
    val saltOnlyStore = FakePinAuthStore(credentials = PinLockConfig(pinHash = null, pinSalt = "onlySalt"))

    assertEquals(PinVerificationResult.CredentialsCorrupted, authenticator(hashOnlyStore, { clock }).verify("4829"))
    assertEquals(PinVerificationResult.CredentialsCorrupted, authenticator(saltOnlyStore, { clock }).verify("4829"))
  }

  @Test
  fun reanchorLockoutIfBootChanged_returnsNullOnIoFailureWithoutThrowing() = runTest {
    val store = FakePinAuthStore(
      lockout = PinLockoutState(failedAttempts = 5, lockoutUntilElapsedMillis = 10_000L, lockoutBootCount = 1),
    ).apply { readLockoutError = IOException("read fail") }
    val auth = authenticator(store, { LockClockReading(1_000_000L, 2_000L, 2) })
    assertEquals(null, auth.reanchorLockoutIfBootChanged())
  }
}
