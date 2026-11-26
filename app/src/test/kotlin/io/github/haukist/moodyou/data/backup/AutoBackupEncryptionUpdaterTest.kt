package io.github.haukist.moodyou.data.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class AutoBackupEncryptionUpdaterTest {

  @Test
  fun disableEncryption_writesDisabledNullWithoutWrapAndSucceeds() = runTest {
    var wrapCalls = 0
    val saved = mutableListOf<Pair<Boolean, String?>>()
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = {
        wrapCalls++
        Result.success("unexpected")
      },
      saveConfig = { enabled, blob -> saved += enabled to blob },
    )

    assertTrue(updater.update(enabled = false, passphrase = null).isSuccess)

    val passphrase = "secret".toCharArray()
    val result = updater.update(enabled = false, passphrase = passphrase)

    assertTrue(result.isSuccess)
    assertEquals(0, wrapCalls)
    assertEquals(listOf(false to null, false to null), saved)
    assertArrayEquals(CharArray(passphrase.size) { '\u0000' }, passphrase)
  }

  @Test
  fun enableWithNullEmptyShortOrWhitespace_failsWithIllegalArgumentAndZeroesInput() = runTest {
    var saveCalls = 0
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = { Result.success("blob") },
      saveConfig = { _, _ -> saveCalls++ },
    )

    val nullResult = updater.update(enabled = true, passphrase = null)
    assertTrue("Expected failure for null, got $nullResult", nullResult.exceptionOrNull() is IllegalArgumentException)

    val emptyResult = updater.update(enabled = true, passphrase = charArrayOf())
    assertTrue("Expected failure for empty, got $emptyResult", emptyResult.exceptionOrNull() is IllegalArgumentException)

    val shortChars = "abcdefg".toCharArray()
    val shortResult = updater.update(enabled = true, passphrase = shortChars)
    assertTrue("Expected failure for short, got $shortResult", shortResult.exceptionOrNull() is IllegalArgumentException)
    assertArrayEquals(CharArray(shortChars.size) { '\u0000' }, shortChars)

    val blank = "   \t     ".toCharArray()
    val blankResult = updater.update(enabled = true, passphrase = blank)
    assertTrue("Expected failure for blank, got $blankResult", blankResult.exceptionOrNull() is IllegalArgumentException)
    assertArrayEquals(CharArray(blank.size) { '\u0000' }, blank)
    assertEquals(0, saveCalls)
  }

  @Test
  fun enableWhenWrapFailsOrThrows_doesNotSaveConfigAndZeroesInput() = runTest {
    var saveCalls = 0
    val updaterReturningFailure = AutoBackupEncryptionUpdater(
      wrapPassphrase = { Result.failure(IllegalStateException("keystore broken")) },
      saveConfig = { _, _ -> saveCalls++ },
    )

    val first = "valid-passphrase".toCharArray()
    val res1 = updaterReturningFailure.update(enabled = true, passphrase = first)
    assertTrue("Expected failure for wrap failure, got $res1", res1.exceptionOrNull() is IllegalStateException)
    assertArrayEquals(CharArray(first.size) { '\u0000' }, first)

    val updaterThrowingDirect = AutoBackupEncryptionUpdater(
      wrapPassphrase = { error("provider crashed") },
      saveConfig = { _, _ -> saveCalls++ },
    )
    val second = "valid-passphrase".toCharArray()
    val res2 = updaterThrowingDirect.update(enabled = true, passphrase = second)
    assertTrue("Expected failure for direct throw, got $res2", res2.exceptionOrNull() is IllegalStateException)
    assertArrayEquals(CharArray(second.size) { '\u0000' }, second)
    assertEquals(0, saveCalls)
  }

  @Test
  fun enableSuccess_writesWrappedBlobAndZeroesInput() = runTest {
    val saved = mutableListOf<Pair<Boolean, String?>>()
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = { chars ->
        assertEquals("valid-passphrase", String(chars))
        Result.success("wrapped-blob-v1")
      },
      saveConfig = { enabled, blob -> saved += enabled to blob },
    )

    val passphrase = "valid-passphrase".toCharArray()
    val result = updater.update(enabled = true, passphrase = passphrase)

    assertTrue(result.isSuccess)
    assertEquals(listOf(true to "wrapped-blob-v1"), saved)
    assertArrayEquals(CharArray(passphrase.size) { '\u0000' }, passphrase)
  }

  @Test
  fun enableWithExactlyMinimumLength_succeeds() = runTest {
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = { Result.success("blob") },
      saveConfig = { _, _ -> },
    )

    val exactMin = "a".repeat(PassphrasePolicy.MIN_SETUP_LENGTH).toCharArray()
    assertTrue(updater.update(enabled = true, passphrase = exactMin).isSuccess)
    assertArrayEquals(CharArray(exactMin.size) { '\u0000' }, exactMin)
  }

  @Test
  fun concurrentUpdates_areSerializedInExactFifoOrder() = runTest {
    val firstWrapGate = CompletableDeferred<Unit>()
    val firstEntered = CompletableDeferred<Unit>()
    val events = mutableListOf<String>()
    val saved = mutableListOf<Pair<Boolean, String?>>()
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = { chars ->
        val label = String(chars)
        events += "wrap-start:$label"
        if (label == "first-secret") {
          firstEntered.complete(Unit)
          firstWrapGate.await()
        }
        events += "wrap-end:$label"
        Result.success("blob:$label")
      },
      saveConfig = { enabled, blob ->
        events += "save:$enabled:$blob"
        saved += enabled to blob
      },
    )

    val job1 = launch { updater.update(enabled = true, passphrase = "first-secret".toCharArray()) }
    firstEntered.await()
    val job2 = launch { updater.update(enabled = false, passphrase = null) }
    val job3 = launch { updater.update(enabled = true, passphrase = "third-secret".toCharArray()) }
    testScheduler.runCurrent()

    assertEquals(listOf("wrap-start:first-secret"), events)
    firstWrapGate.complete(Unit)
    job1.join()
    job2.join()
    job3.join()

    assertEquals(
      listOf(true to "blob:first-secret", false to null, true to "blob:third-secret"),
      saved,
    )
    assertEquals(
      listOf(
        "wrap-start:first-secret",
        "wrap-end:first-secret",
        "save:true:blob:first-secret",
        "save:false:null",
        "wrap-start:third-secret",
        "wrap-end:third-secret",
        "save:true:blob:third-secret",
      ),
      events,
    )
  }

  @Test
  fun saveFailure_returnsFailureForBothEnableAndDisable() = runTest {
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = { Result.success("wrapped-blob-v1") },
      saveConfig = { _, _ -> error("disk full") },
    )

    val passphrase = "valid-passphrase".toCharArray()
    val enableResult = updater.update(enabled = true, passphrase = passphrase)
    assertTrue("Expected failure on enable save error, got $enableResult", enableResult.isFailure)
    assertArrayEquals(CharArray(passphrase.size) { '\u0000' }, passphrase)

    val disableResult = updater.update(enabled = false, passphrase = null)
    assertTrue("Expected failure on disable save error, got $disableResult", disableResult.isFailure)
  }

  @Test
  fun cancellationDuringWrapSaveOrMutexWait_skipsSaveRethrowsAndZeroesInput() = runTest {
    var saveCalls = 0
    val wrapStarted = CompletableDeferred<Unit>()
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = {
        wrapStarted.complete(Unit)
        awaitCancellation()
      },
      saveConfig = { _, _ -> saveCalls++ },
    )

    val firstSecret = "valid-passphrase".toCharArray()
    var firstCaught = false
    val job1 = launch {
      try {
        updater.update(enabled = true, passphrase = firstSecret)
      } catch (_: CancellationException) {
        firstCaught = true
      }
    }
    wrapStarted.await()

    // Second job waits on Mutex; cancel it while still waiting on the lock.
    val waitingSecret = "queued-passphrase".toCharArray()
    var waitingCaught = false
    val job2 = launch {
      try {
        updater.update(enabled = true, passphrase = waitingSecret)
      } catch (_: CancellationException) {
        waitingCaught = true
      }
    }
    testScheduler.runCurrent()

    job2.cancel()
    job2.join()
    job1.cancel()
    job1.join()

    assertTrue(firstCaught)
    assertTrue(waitingCaught)
    assertEquals(0, saveCalls)
    assertArrayEquals(CharArray(firstSecret.size) { '\u0000' }, firstSecret)
    assertArrayEquals(CharArray(waitingSecret.size) { '\u0000' }, waitingSecret)
  }

  @Test
  fun saveConfigThrowingCancellation_rethrowsAndZeroesInput() = runTest {
    val updater = AutoBackupEncryptionUpdater(
      wrapPassphrase = { Result.success("blob") },
      saveConfig = { _, _ -> throw CancellationException("canceled in save") },
    )

    val passphrase = "valid-passphrase".toCharArray()
    var caught = false
    try {
      updater.update(enabled = true, passphrase = passphrase)
    } catch (_: CancellationException) {
      caught = true
    }

    assertTrue(caught)
    assertArrayEquals(CharArray(passphrase.size) { '\u0000' }, passphrase)
  }
}
