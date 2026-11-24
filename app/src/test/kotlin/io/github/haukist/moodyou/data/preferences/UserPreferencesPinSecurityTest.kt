package io.github.haukist.moodyou.data.preferences

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import io.github.haukist.moodyou.domain.LockClockReading
import io.github.haukist.moodyou.domain.PinCredentialStatus
import io.github.haukist.moodyou.domain.PinLockoutState
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.advanceTimeBy
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class UserPreferencesPinSecurityTest {

  private class InMemoryPreferencesStore(
    initial: Preferences = emptyPreferences(),
  ) : DataStore<Preferences> {
    val state = MutableStateFlow(initial)
    private val reloadTick = MutableStateFlow(0)
    private val writeMutex = Mutex()
    var readFailure: Throwable? = null
    var writeFailure: Throwable? = null

    fun triggerReadReload() {
      reloadTick.value += 1
    }

    override val data: Flow<Preferences> = combine(state, reloadTick) { prefs, _ ->
      readFailure?.let { throw it }
      prefs
    }

    override suspend fun updateData(
      transform: suspend (t: Preferences) -> Preferences,
    ): Preferences = writeMutex.withLock {
      writeFailure?.let { throw it }
      readFailure?.let { throw it }
      val next = transform(state.value)
      state.value = next
      next
    }
  }

  @Test
  fun setPin_and_incrementFailure_enforceStoreKeyIsolation() = runTest {
    val mainStore = InMemoryPreferencesStore()
    val deviceStore = InMemoryPreferencesStore()
    val repo = UserPreferencesRepository(mainStore, deviceStore)
    val clock = LockClockReading(wallClockMillis = 1_000_000L, elapsedRealtimeMillis = 50_000L, bootCount = 2)

    repo.setPin("hash_val", "salt_val")
    repeat(5) { repo.incrementPinFailure(clock) }

    val mainKeys = mainStore.state.value.asMap().keys.map { it.name }.toSet()
    val deviceKeys = deviceStore.state.value.asMap().keys.map { it.name }.toSet()

    assertTrue("pin_hash" in mainKeys)
    assertTrue("pin_salt" in mainKeys)
    assertFalse("pin_failed_attempts" in mainKeys)
    assertFalse("pin_lockout_until_utc" in mainKeys)
    assertFalse("pin_lockout_until_elapsed_ms" in mainKeys)
    assertFalse("pin_lockout_boot_count" in mainKeys)

    assertFalse("pin_hash" in deviceKeys)
    assertFalse("pin_salt" in deviceKeys)
    assertTrue("pin_failed_attempts" in deviceKeys)
    assertTrue("pin_lockout_until_utc" in deviceKeys)
    assertTrue("pin_lockout_until_elapsed_ms" in deviceKeys)
    assertTrue("pin_lockout_boot_count" in deviceKeys)
  }

  @Test
  fun negativeStoredLockoutValues_areClampedToZero() = runTest {
    val mainStore = InMemoryPreferencesStore()
    val deviceStore = InMemoryPreferencesStore(
      preferencesOf(
        intPreferencesKey("pin_failed_attempts") to -4,
        longPreferencesKey("pin_lockout_until_utc") to -500L,
        longPreferencesKey("pin_lockout_until_elapsed_ms") to -900L,
        intPreferencesKey("pin_lockout_boot_count") to -1,
      ),
    )
    val repo = UserPreferencesRepository(mainStore, deviceStore)

    val expected = PinLockoutState(
      failedAttempts = 0,
      lockoutUntilEpochMillis = 0L,
      lockoutUntilElapsedMillis = 0L,
      lockoutBootCount = -1,
    )
    assertEquals(expected, repo.readPinLockoutStrict())
    assertEquals(expected, repo.pinLockoutState.first())
  }

  @Test
  fun strictSecurityReads_propagateIoException() = runTest {
    val mainStore = InMemoryPreferencesStore(
      preferencesOf(
        stringPreferencesKey("pin_hash") to "h",
        stringPreferencesKey("pin_salt") to "s",
      ),
    )
    val deviceStore = InMemoryPreferencesStore()
    val repo = UserPreferencesRepository(mainStore, deviceStore)

    mainStore.readFailure = IOException("main read error")
    assertTrue(
      runCatching { repo.readPinCredentialsStrict() }.exceptionOrNull() is IOException,
    )
    // Non-strict preferences flow stays fail-closed (UNKNOWN / isPinLockEnabled = true) on mainStore IOException.
    val degradedPrefs = repo.preferences.first()
    assertEquals(PinCredentialStatus.UNKNOWN, degradedPrefs.pinCredentialStatus)
    assertTrue(degradedPrefs.isPinLockEnabled)

    mainStore.readFailure = null
    deviceStore.readFailure = IOException("device read error")
    assertTrue(
      runCatching { repo.readPinLockoutStrict() }.exceptionOrNull() is IOException,
    )
    // Non-strict preferences flow catches deviceStore IOException without throwing.
    assertTrue(repo.preferences.first().isPinLockEnabled)
    assertFalse(repo.preferences.first().hasAutoBackupPassphrase)
  }

  @Test
  fun incrementPinFailure_and_clearPinLockout_updateDeviceStoreAtomically() = runTest {
    val mainStore = InMemoryPreferencesStore()
    val deviceStore = InMemoryPreferencesStore()
    val repo = UserPreferencesRepository(mainStore, deviceStore)
    val clock = LockClockReading(wallClockMillis = 2_000_000L, elapsedRealtimeMillis = 100_000L, bootCount = 5)

    var lastState = PinLockoutState()
    repeat(5) {
      lastState = repo.incrementPinFailure(clock)
    }

    assertEquals(5, lastState.failedAttempts)
    assertEquals(2_030_000L, lastState.lockoutUntilEpochMillis)
    assertEquals(130_000L, lastState.lockoutUntilElapsedMillis)
    assertEquals(5, lastState.lockoutBootCount)

    repo.clearPinLockout()
    assertEquals(PinLockoutState(), repo.readPinLockoutStrict())
    assertTrue(deviceStore.state.value.asMap().isEmpty())
  }

  @Test
  fun reanchorPinLockout_and_replacePinCredentialsCas_workAtomically() = runTest {
    val mainStore = InMemoryPreferencesStore()
    val deviceStore = InMemoryPreferencesStore()
    val repo = UserPreferencesRepository(mainStore, deviceStore)

    repo.setPin("old_hash", "old_salt")
    assertFalse(repo.replacePinCredentialsIfMatches("wrong_hash", "new_hash", "new_salt"))
    assertEquals("old_hash", repo.readPinCredentialsStrict().pinHash)

    assertTrue(repo.replacePinCredentialsIfMatches("old_hash", "new_hash", "new_salt"))
    assertEquals("new_hash", repo.readPinCredentialsStrict().pinHash)
    assertEquals("new_salt", repo.readPinCredentialsStrict().pinSalt)

    val oldBootClock = LockClockReading(1_000_000L, 500_000L, 3)
    repeat(5) { repo.incrementPinFailure(oldBootClock) }
    val newBootClock = LockClockReading(1_500_000L, 2_000L, 4)
    val reanchored = repo.reanchorPinLockout(newBootClock)
    assertEquals(4, reanchored.lockoutBootCount)
    assertEquals(32_000L, reanchored.lockoutUntilElapsedMillis)
  }

  @Test
  fun pinLockConfigUpdates_emitsNullOnIoExceptionAndRecoversWithoutTerminating() = runTest {
    val mainStore = InMemoryPreferencesStore(
      preferencesOf(
        stringPreferencesKey("pin_hash") to "h",
        stringPreferencesKey("pin_salt") to "s",
      ),
    )
    val deviceStore = InMemoryPreferencesStore()
    val repo = UserPreferencesRepository(mainStore, deviceStore)

    val observed = mutableListOf<Boolean?>()
    val job = launch {
      repo.pinLockConfigUpdates.collect { observed.add(it?.isPinLockEnabled) }
    }
    runCurrent()
    assertEquals(listOf<Boolean?>(true), observed)

    // Transient IOException emits null (fail-closed) without terminating collection.
    mainStore.readFailure = IOException("transient read error")
    mainStore.triggerReadReload()
    runCurrent()
    assertEquals(listOf<Boolean?>(true, null), observed)

    // After backoff delay and storage recovery, the same collector observes updated credentials and clearPin.
    mainStore.readFailure = null
    advanceTimeBy(500L)
    runCurrent()
    assertEquals(listOf(true, null, true), observed)

    repo.clearPin()
    runCurrent()
    assertEquals(listOf(true, null, true, false), observed)
    job.cancel()
  }

  @Test
  fun halfCorruptedCredentials_produceInconsistentFailClosedUserPreferences() = runTest {
    val mainStore = InMemoryPreferencesStore(
      preferencesOf(stringPreferencesKey("pin_hash") to "dangling_hash_only"),
    )
    val repo = UserPreferencesRepository(mainStore, InMemoryPreferencesStore())
    val prefs = repo.getCurrent()
    assertEquals(PinCredentialStatus.INCONSISTENT, prefs.pinCredentialStatus)
    assertTrue(prefs.isPinLockEnabled)

    assertTrue(runCatching { repo.setPin("", "salt") }.exceptionOrNull() is IllegalArgumentException)
  }

  @Test
  fun pinLockoutState_recoversAcrossIoError_andBackoffResetsAfterSuccess() = runTest {
    val mainStore = InMemoryPreferencesStore()
    val deviceStore = InMemoryPreferencesStore(
      preferencesOf(
        intPreferencesKey("pin_failed_attempts") to 5,
        longPreferencesKey("pin_lockout_until_elapsed_ms") to 45_000L,
        intPreferencesKey("pin_lockout_boot_count") to 2,
      ),
    )
    val repo = UserPreferencesRepository(mainStore, deviceStore)

    val observed = mutableListOf<Int?>()
    val job = launch {
      repo.pinLockoutState.collect { observed.add(it?.failedAttempts) }
    }
    runCurrent()
    assertEquals(listOf<Int?>(5), observed)

    // 2 consecutive IOExceptions -> emit null fail-closed, wait 500ms, then 1000ms backoff
    deviceStore.readFailure = IOException("io-1")
    deviceStore.triggerReadReload()
    runCurrent()
    assertEquals(listOf<Int?>(5, null), observed)

    advanceTimeBy(500L)
    runCurrent()
    assertEquals(listOf<Int?>(5, null, null), observed)

    // Recover before 1000ms elapses -> must still wait full 1000ms for second consecutive retry
    deviceStore.readFailure = null
    advanceTimeBy(500L)
    runCurrent()
    assertEquals(listOf<Int?>(5, null, null), observed)
    advanceTimeBy(500L)
    runCurrent()
    assertEquals(listOf<Int?>(5, null, null, 5), observed)

    // After recovery, failure counter reset -> next error retries after 500ms (not 2000ms)
    deviceStore.readFailure = IOException("io-after-recovery")
    deviceStore.triggerReadReload()
    runCurrent()
    deviceStore.readFailure = null
    advanceTimeBy(500L)
    runCurrent()
    assertEquals(5, observed.last())
    job.cancel()
  }

  @Test
  fun setPin_and_clearPin_succeedEvenIfDeviceLockoutClearFails() = runTest {
    val mainStore = InMemoryPreferencesStore()
    val deviceStore = InMemoryPreferencesStore().apply {
      writeFailure = IOException("device store read-only")
    }
    val bestEffortFailures = mutableListOf<String>()
    val repo = UserPreferencesRepository(mainStore, deviceStore) { msg, _ ->
      bestEffortFailures.add(msg)
    }

    // Main store persistence succeeds even though device lockout clear fails.
    repo.setPin("hash_saved", "salt_saved")
    assertTrue(repo.readPinCredentialsStrict().isPinLockEnabled)
    assertEquals(1, bestEffortFailures.size)

    repo.clearPin()
    assertFalse(repo.readPinCredentialsStrict().isPinLockEnabled)
    assertEquals(2, bestEffortFailures.size)
  }

  @Test
  fun autoBackupEncryptionConfigStrict_propagatesIoErrorAndRedactsToString() = runTest {
    val mainStore = InMemoryPreferencesStore()
    val deviceStore = InMemoryPreferencesStore()
    val repo = UserPreferencesRepository(mainStore, deviceStore)

    repo.setAutoBackupEncryption(enabled = true, encryptedPassphrase = "wrapped-secret-blob")

    val config = repo.getAutoBackupEncryptionConfigStrict()
    assertEquals(AutoBackupEncryptionConfig(enabled = true, encryptedPassphrase = "wrapped-secret-blob"), config)
    assertFalse(config.toString().contains("wrapped-secret-blob"))

    val uiPrefs = repo.getCurrent()
    assertTrue(uiPrefs.autoBackupEncryptEnabled)
    assertTrue(uiPrefs.hasAutoBackupPassphrase)
    assertNull(mainStore.state.value[stringPreferencesKey("auto_backup_encrypted_passphrase")])

    deviceStore.readFailure = IOException("device store error")
    assertTrue(runCatching { repo.getAutoBackupEncryptionConfigStrict() }.exceptionOrNull() is IOException)

    deviceStore.readFailure = null
    repo.setAutoBackupEncryption(enabled = false, encryptedPassphrase = null)
    assertEquals(AutoBackupEncryptionConfig(enabled = false, encryptedPassphrase = null), repo.getAutoBackupEncryptionConfigStrict())
    assertFalse(repo.getCurrent().hasAutoBackupPassphrase)
  }
}
