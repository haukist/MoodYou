package io.github.haukist.moodyou.ui.components

import io.github.haukist.moodyou.domain.PinVerificationResult
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.async
import kotlinx.coroutines.test.runCurrent
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.IOException

@OptIn(ExperimentalCoroutinesApi::class)
class PinEntryStateTest {

  @Test
  fun activeLockout_disablesKeypadAndReenablesAfterDeadline() = runTest {
    var nowElapsed = 1_000L
    val state = PinEntryState(
      elapsedClock = { nowElapsed },
      initialDeadlineElapsedMs = 31_000L,
      onPinEntered = { PinEntryOutcome.Accepted },
    )

    assertTrue(state.isLockedOut)
    assertFalse(state.keypadEnabled)
    assertEquals(30_000L, state.remainingLockoutMillis)

    // Digits & backspace ignored while locked out
    assertNull(state.appendDigit("1"))
    assertEquals("", state.pin)
    state.onBackspace()

    // Advance past deadline -> live check inside appendDigit/onBackspace unlocks input
    nowElapsed = 31_000L
    assertNull(state.appendDigit("1"))
    assertFalse(state.isLockedOut)
    assertTrue(state.keypadEnabled)
    assertEquals("1", state.pin)

    state.onBackspace()
    assertEquals("", state.pin)
  }

  @Test
  fun verifyingInFlight_preventsDuplicateSubmission() = runTest {
    val gate = CompletableDeferred<Unit>()
    var calls = 0
    val state = PinEntryState(
      elapsedClock = { 1_000L },
      onPinEntered = {
        calls++
        gate.await()
        PinEntryOutcome.Accepted
      },
    )

    listOf("1", "2", "3").forEach { assertNull(state.appendDigit(it)) }
    val completed = state.appendDigit("4")
    assertEquals("1234", completed)

    val job = async { state.submitCompletedPin(completed!!) }
    runCurrent()
    assertTrue(state.isVerifying)
    assertFalse(state.keypadEnabled)

    // Second submission call & extra digit ignored while verifying
    assertNull(state.appendDigit("5"))
    state.submitCompletedPin("1234")
    assertEquals(1, calls)

    gate.complete(Unit)
    job.await()
    assertFalse(state.isVerifying)
    assertEquals("", state.pin)
  }

  @Test
  fun syncParentDeadline_preservesLocalLockoutWhenParentNeverLocked_andResetsOnClear() = runTest {
    var nowElapsed = 5_000L
    val state = PinEntryState(
      elapsedClock = { nowElapsed },
      initialDeadlineElapsedMs = 0L,
      onPinEntered = { PinEntryOutcome.LockedOut(30_000L) },
    )

    state.submitCompletedPin("0000")
    assertTrue(state.isLockedOut)
    assertEquals(35_000L, state.deadlineElapsedMs)

    // Parent still at initial 0L must not wipe locally reported lockout
    state.syncParentDeadline(0L)
    assertTrue(state.isLockedOut)
    assertEquals(35_000L, state.deadlineElapsedMs)

    // Parent confirms lockout deadline, then later clears it back to 0L
    state.syncParentDeadline(35_000L)
    assertTrue(state.isLockedOut)
    state.syncParentDeadline(0L)
    assertFalse(state.isLockedOut)
    assertEquals(0L, state.remainingLockoutMillis)
  }

  @Test
  fun rejectedUnavailableAndException_clearPinAndIncrementShakeTrigger() = runTest {
    var mode = "reject"
    val state = PinEntryState(
      elapsedClock = { 1_000L },
      unavailableMessage = "カスタム未設定メッセージ",
      onPinEntered = {
        when (mode) {
          "reject" -> PinEntryOutcome.Rejected("一致しません")
          "accept" -> PinEntryOutcome.Accepted
          "unavailable" -> PinEntryOutcome.Unavailable
          else -> throw IOException("boom")
        }
      },
    )

    // Rejected clears pin; Accepted later clears errorText
    state.submitCompletedPin("1111")
    assertEquals("", state.pin)
    assertEquals(1, state.shakeTrigger)
    assertEquals("一致しません", state.errorText)

    mode = "accept"
    state.submitCompletedPin("4829")
    assertNull(state.errorText)

    mode = "unavailable"
    state.submitCompletedPin("2222")
    assertEquals(2, state.shakeTrigger)
    assertEquals("カスタム未設定メッセージ", state.errorText)

    mode = "throw"
    state.submitCompletedPin("3333")
    assertEquals(3, state.shakeTrigger)
    assertEquals("認証エラーが発生しました", state.errorText)
  }

  @Test
  fun syncParentDeadline_keepsLargerLocalDeadline_andLockedOutZeroBoundary() = runTest {
    val state = PinEntryState(
      elapsedClock = { 10_000L },
      initialDeadlineElapsedMs = 40_000L,
      onPinEntered = { PinEntryOutcome.LockedOut(0L) },
    )
    // Smaller positive parent deadline must NOT shrink larger local deadline
    state.syncParentDeadline(20_000L)
    assertEquals(40_000L, state.deadlineElapsedMs)

    // LockedOut(0L) from zero initial state does not lock keypad
    val zeroState = PinEntryState(
      elapsedClock = { 10_000L },
      initialDeadlineElapsedMs = 0L,
      onPinEntered = { PinEntryOutcome.LockedOut(0L) },
    )
    zeroState.submitCompletedPin("1234")
    assertFalse(zeroState.isLockedOut)
    assertTrue(zeroState.keypadEnabled)
  }

  @Test
  fun backspaceImmediatelyAfterFourthDigit_cannotMutateCompletedSubmission() = runTest {
    val state = PinEntryState(
      elapsedClock = { 1_000L },
      onPinEntered = { PinEntryOutcome.Accepted },
    )
    assertNull(state.appendDigit("1"))
    assertNull(state.appendDigit("2"))
    assertNull(state.appendDigit("3"))
    val completed = state.appendDigit("4")
    assertEquals("1234", completed)
    assertTrue(state.isVerifying)
    assertFalse(state.keypadEnabled)

    // Backspace raced before coroutine dispatch must be ignored while verifying is active
    state.onBackspace()
    assertEquals("1234", state.pin)

    // Short pin passed to submitCompletedPin clears isVerifying defensively
    state.submitCompletedPin("12")
    assertFalse(state.isVerifying)
  }

  @Test
  fun toPinEntryOutcome_mapsAllVerificationResults() {
    assertEquals(PinEntryOutcome.Accepted, PinVerificationResult.Success.toPinEntryOutcome())
    assertEquals(
      PinEntryOutcome.Rejected("PINが一致しません（あと2回）"),
      PinVerificationResult.Invalid(failedAttempts = 3, remainingAttemptsBeforeLockout = 2).toPinEntryOutcome(),
    )
    assertEquals(
      PinEntryOutcome.Rejected("PINが一致しません"),
      PinVerificationResult.Invalid(failedAttempts = 5, remainingAttemptsBeforeLockout = 0).toPinEntryOutcome(),
    )
    assertEquals(
      PinEntryOutcome.LockedOut(12_000L),
      PinVerificationResult.LockedOut(12_000L).toPinEntryOutcome(),
    )
    assertEquals(PinEntryOutcome.Unavailable, PinVerificationResult.Unavailable.toPinEntryOutcome())
    assertEquals(
      PinEntryOutcome.Rejected("PIN設定に不整合があります"),
      PinVerificationResult.CredentialsCorrupted.toPinEntryOutcome(),
    )
    assertEquals(
      PinEntryOutcome.Rejected("もう一度入力してください"),
      PinVerificationResult.Stale.toPinEntryOutcome(),
    )
    assertEquals(
      PinEntryOutcome.Rejected("認証に失敗しました。もう一度お試しください"),
      PinVerificationResult.Error.toPinEntryOutcome(),
    )
  }
}
