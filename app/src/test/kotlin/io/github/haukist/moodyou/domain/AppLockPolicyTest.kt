package io.github.haukist.moodyou.domain

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AppLockPolicyTest {

  @Test
  fun resolveInitialLockState_locksWhenPinEnabled() {
    assertEquals(AppLockState.LOCKED, AppLockPolicy.resolveInitialLockState(isPinLockEnabled = true))
  }

  @Test
  fun resolveInitialLockState_unlocksWhenPinDisabled() {
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.resolveInitialLockState(isPinLockEnabled = false))
  }

  @Test
  fun verifyPinFailClosed_rejectsMissingOrBlankHashAndSalt() {
    val salt = PinSecurityHelper.generateSalt()
    val hash = PinSecurityHelper.hashPin("1234", salt)

    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = null, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = "", salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = "   ", salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = null))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = ""))
    assertFalse(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = "   "))
  }

  @Test
  fun verifyPinFailClosed_rejectsInvalidFormatAndWrongPin() {
    val salt = PinSecurityHelper.generateSalt()
    val hash = PinSecurityHelper.hashPin("1234", salt)

    assertFalse(AppLockPolicy.verifyPinFailClosed("", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("123", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("12345", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("12ab", expectedHash = hash, salt = salt))
    assertFalse(AppLockPolicy.verifyPinFailClosed("9999", expectedHash = hash, salt = salt))
    assertTrue(AppLockPolicy.verifyPinFailClosed("1234", expectedHash = hash, salt = salt))
  }

  @Test
  fun nextStateOnBackground_respectsLoadingErrorAndPinEnabled() {
    assertEquals(AppLockState.LOADING, AppLockPolicy.nextStateOnBackground(AppLockState.LOADING, true))
    assertEquals(AppLockState.ERROR, AppLockPolicy.nextStateOnBackground(AppLockState.ERROR, true))
    assertEquals(AppLockState.LOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.UNLOCKED, true))
    assertEquals(AppLockState.LOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.LOCKED, true))
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.UNLOCKED, false))
    assertEquals(AppLockState.LOCKED, AppLockPolicy.nextStateOnBackground(AppLockState.LOCKED, false))
  }

  @Test
  fun nextStateOnUnlockSuccess_unlocksOnlyFromLocked() {
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.LOCKED))
    assertEquals(AppLockState.UNLOCKED, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.UNLOCKED))
    assertEquals(AppLockState.LOADING, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.LOADING))
    assertEquals(AppLockState.ERROR, AppLockPolicy.nextStateOnUnlockSuccess(AppLockState.ERROR))
  }

  @Test
  fun onPinConfigChanged_unlocksOnlyWhenCredentialsConfirmedCleared() {
    assertEquals(
      AppLockState.UNLOCKED,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOCKED, PinLockConfig(false, null, null)),
    )
    assertEquals(
      AppLockState.LOCKED,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOCKED, PinLockConfig(false, "hash", null)),
    )
    assertEquals(
      AppLockState.LOCKED,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOCKED, PinLockConfig(true, null, null)),
    )
    assertEquals(
      AppLockState.LOADING,
      AppLockPolicy.onPinConfigChanged(AppLockState.LOADING, PinLockConfig(false, null, null)),
    )
  }
}
