package io.github.haukist.moodyou.domain

import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinSecurityHelperTest {

  @Test
  fun hashAndVerify_validatesCorrectPinAndRejectsWrongPin() {
    val salt1 = PinSecurityHelper.generateSalt()
    val salt2 = PinSecurityHelper.generateSalt()
    assertNotEquals(salt1, salt2)

    val hash1 = PinSecurityHelper.hashPin("4829", salt1)
    val hash2 = PinSecurityHelper.hashPin("4829", salt2)
    assertNotEquals(hash1, hash2)

    assertTrue(PinSecurityHelper.verifyPin("4829", hash1, salt1))
    assertFalse(PinSecurityHelper.verifyPin("4820", hash1, salt1))
  }
}
