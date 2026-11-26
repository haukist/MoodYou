package io.github.haukist.moodyou.data.preferences

import androidx.datastore.core.CorruptionException
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.emptyPreferences
import io.github.haukist.moodyou.domain.PinLockoutState
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

private class FakePreferencesDataStore(
  private val readException: Throwable? = null,
) : DataStore<Preferences> {
  private val state = MutableStateFlow(emptyPreferences())
  private val writeMutex = Mutex()

  override val data: Flow<Preferences> = flow {
    readException?.let { throw it }
    emitAll(state)
  }

  override suspend fun updateData(transform: suspend (t: Preferences) -> Preferences): Preferences =
    writeMutex.withLock {
      val updated = transform(state.value)
      state.value = updated
      updated
    }
}

class UserPreferencesRepositoryTest {

  @Test
  fun corruptionHandler_marksRecoveryAndResetsStoreToCleanMarker() = runTest {
    val mainHandler = createPreferencesCorruptionHandler(KEY_MAIN_RECOVERED_FROM_CORRUPTION)
    val mainReplacement = mainHandler.handleCorruption(CorruptionException("Invalid wire type"))
    assertEquals(true, mainReplacement[KEY_MAIN_RECOVERED_FROM_CORRUPTION])
    assertEquals(1, mainReplacement.asMap().size)

    val deviceHandler = createPreferencesCorruptionHandler(KEY_DEVICE_RECOVERED_FROM_CORRUPTION)
    val deviceReplacement = deviceHandler.handleCorruption(CorruptionException("Truncated proto"))
    assertEquals(true, deviceReplacement[KEY_DEVICE_RECOVERED_FROM_CORRUPTION])
    assertEquals(1, deviceReplacement.asMap().size)
  }

  @Test
  fun safeData_recoversPerStoreOnIoAndCorruptionExceptionsWithoutTouchingOtherStore() = runTest {
    val mainStore = FakePreferencesDataStore()
    val failingDeviceStore = FakePreferencesDataStore(readException = IOException("Device prefs I/O error"))
    val repo = UserPreferencesRepository(dataStore = mainStore, deviceDataStore = failingDeviceStore)

    repo.setPin("hash123", "salt456")
    val prefs = repo.preferences.first()
    // Device store IOException must NOT reset main store PIN lock (no fail-open)
    assertTrue(prefs.isPinLockEnabled)
    assertNull(prefs.autoBackupFolderUri)
    // Unreadable device store must keep screen capture blocked
    assertFalse(prefs.allowScreenshots)

    val corruptBothRepo = UserPreferencesRepository(
      dataStore = FakePreferencesDataStore(readException = CorruptionException("corrupt")),
      deviceDataStore = FakePreferencesDataStore(readException = IOException("io")),
    )
    assertEquals(
      UserPreferences(pinCredentialStatus = io.github.haukist.moodyou.domain.PinCredentialStatus.UNKNOWN),
      corruptBothRepo.preferences.first(),
    )
  }

  @Test(expected = IllegalStateException::class)
  fun safeData_doesNotSwallowNonIoExceptions() = runTest {
    val repo = UserPreferencesRepository(
      dataStore = FakePreferencesDataStore(readException = IllegalStateException("Unexpected bug")),
      deviceDataStore = FakePreferencesDataStore(),
    )
    repo.preferences.first()
  }

  @Test
  fun deviceSettings_stayIsolatedFromBackedUpMainStore() = runTest {
    val main = FakePreferencesDataStore()
    val device = FakePreferencesDataStore()
    val repo = UserPreferencesRepository(dataStore = main, deviceDataStore = device)

    repo.setAutoBackupFolderUri("content://tree/backup")
    repo.setAutoBackupFrequency(AutoBackupFrequency.DAILY)

    assertTrue(main.data.first().asMap().isEmpty())
    assertFalse(device.data.first().asMap().isEmpty())
    assertEquals("content://tree/backup", repo.getCurrent().autoBackupFolderUri)
    assertEquals(AutoBackupFrequency.DAILY, repo.getCurrent().autoBackupFrequency)
  }

  @Test
  fun setAndClearPin_updatesMainStoreAndClearsBiometrics() = runTest {
    val main = FakePreferencesDataStore()
    val device = FakePreferencesDataStore()
    val repo = UserPreferencesRepository(dataStore = main, deviceDataStore = device)
    val clock = io.github.haukist.moodyou.domain.LockClockReading(1_000_000L, 10_000L, 1)

    repo.setPin("hash123", "salt456")
    repo.setBiometricEnabled(true)
    repeat(3) { repo.incrementPinFailure(clock) }

    val credsAfterSet = repo.readPinCredentialsStrict()
    assertTrue(credsAfterSet.isPinLockEnabled)
    assertEquals("hash123", credsAfterSet.pinHash)
    assertEquals("salt456", credsAfterSet.pinSalt)

    val afterSet = repo.getCurrent()
    assertTrue(afterSet.isPinLockEnabled)
    assertTrue(afterSet.biometricEnabled)

    // clearPin intentionally disables biometrics alongside removing PIN credentials and lockout
    repo.clearPin()
    val credsAfterClear = repo.readPinCredentialsStrict()
    assertFalse(credsAfterClear.isPinLockEnabled)
    assertNull(credsAfterClear.pinHash)
    assertNull(credsAfterClear.pinSalt)
    assertEquals(PinLockoutState(), repo.pinLockoutState.first())

    val afterClear = repo.getCurrent()
    assertFalse(afterClear.isPinLockEnabled)
    assertFalse(afterClear.biometricEnabled)
  }

  @Test
  fun allowScreenshots_defaultsOffAndPersistsInDeviceStore() = runTest {
    val main = FakePreferencesDataStore()
    val device = FakePreferencesDataStore()
    val repo = UserPreferencesRepository(dataStore = main, deviceDataStore = device)

    assertFalse(repo.getCurrent().allowScreenshots)

    repo.setAllowScreenshots(true)
    assertTrue(repo.getCurrent().allowScreenshots)
    assertTrue(main.data.first().asMap().isEmpty())

    repo.setAllowScreenshots(false)
    assertFalse(repo.getCurrent().allowScreenshots)
  }

  @Test
  fun pinLockoutAndAutoBackupPassphrase_stayInDeviceStoreAndResetProperly() = runTest {
    val main = FakePreferencesDataStore()
    val device = FakePreferencesDataStore()
    val repo = UserPreferencesRepository(dataStore = main, deviceDataStore = device)
    val clock = io.github.haukist.moodyou.domain.LockClockReading(1_000_000L, 50_000L, 2)

    repeat(5) { repo.incrementPinFailure(clock) }
    assertEquals(
      PinLockoutState(
        failedAttempts = 5,
        lockoutUntilEpochMillis = 1_030_000L,
        lockoutUntilElapsedMillis = 80_000L,
        lockoutBootCount = 2,
      ),
      repo.pinLockoutState.first(),
    )
    assertTrue(main.data.first().asMap().isEmpty())

    repo.setPin("hashNew", "saltNew")
    assertEquals(PinLockoutState(), repo.pinLockoutState.first())

    repo.setAutoBackupEncryption(enabled = true, encryptedPassphrase = "wrapped-secret")
    assertTrue(repo.getCurrent().autoBackupEncryptEnabled)
    assertTrue(repo.getCurrent().hasAutoBackupPassphrase)
    assertEquals(
      AutoBackupEncryptionConfig(enabled = true, encryptedPassphrase = "wrapped-secret"),
      repo.getAutoBackupEncryptionConfigStrict(),
    )
  }

  @Test
  fun setExcludedMemoryMoodGroups_filtersInvalidGroupIds() = runTest {
    val repo = UserPreferencesRepository(
      dataStore = FakePreferencesDataStore(),
      deviceDataStore = FakePreferencesDataStore(),
    )

    // 99 is outside valid 1..5 mood group IDs and must be stripped before persisting
    repo.setExcludedMemoryMoodGroups(setOf(1, 2, 99))
    assertEquals(setOf(1, 2), repo.getCurrent().excludedMemoryMoodGroups)
  }
}
