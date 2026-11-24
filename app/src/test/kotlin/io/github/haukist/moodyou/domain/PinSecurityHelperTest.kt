package io.github.haukist.moodyou.domain

import java.security.MessageDigest
import java.util.Base64
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class PinSecurityHelperTest {

  @Test
  fun hashAndVerify_usesPbkdf2AndValidatesCorrectPinAndRejectsWrongPin() {
    val salt1 = PinSecurityHelper.generateSalt()
    val salt2 = PinSecurityHelper.generateSalt()
    assertNotEquals(salt1, salt2)

    val hash1 = PinSecurityHelper.hashPin("4829", salt1)
    val hash2 = PinSecurityHelper.hashPin("4829", salt2)
    assertNotEquals(hash1, hash2)
    assertTrue(hash1.startsWith("pbkdf2_sha256\$${PinSecurityHelper.DEFAULT_PBKDF2_ITERATIONS}\$"))
    assertFalse(PinSecurityHelper.needsRehash(hash1))

    assertTrue(PinSecurityHelper.verifyPin("4829", hash1, salt1))
    assertFalse(PinSecurityHelper.verifyPin("4820", hash1, salt1))
  }

  @Test
  fun verifyPin_supportsLegacySha256AndFlagsRehash() {
    val salt = PinSecurityHelper.generateSalt()
    val legacyDigest = MessageDigest.getInstance("SHA-256")
      .digest("$salt:4829".toByteArray(Charsets.UTF_8))
    val legacyHash = Base64.getEncoder().encodeToString(legacyDigest)

    assertTrue(PinSecurityHelper.verifyPin("4829", legacyHash, salt))
    assertFalse(PinSecurityHelper.verifyPin("0000", legacyHash, salt))
    assertTrue(PinSecurityHelper.needsRehash(legacyHash))

    val lowIterHash = PinSecurityHelper.hashPinWithIterations("4829", salt, iterations = 1_000)
    assertTrue(PinSecurityHelper.verifyPin("4829", lowIterHash, salt))
    assertTrue(PinSecurityHelper.needsRehash(lowIterHash))
  }

  @Test
  fun verifyPin_rejectsMalformedPbkdf2PayloadsFailClosed() {
    val salt = PinSecurityHelper.generateSalt()
    val malformed = listOf(
      "pbkdf2_sha256\$",
      "pbkdf2_sha256\$0\$abcd",
      "pbkdf2_sha256\$abc\$abcd",
      "pbkdf2_sha256\$99999999\$abcd",
      "pbkdf2_sha256\$1000\$not_valid_base64!!!",
      "pbkdf2_sha256\$1000\$c2hvcnQ=",
    )

    malformed.forEach { badHash ->
      assertFalse("Expected malformed hash to fail verification: $badHash", PinSecurityHelper.verifyPin("1234", badHash, salt))
    }
  }

  @Test
  fun defaultHash_uses600kIterations_andDoesNotNeedRehash() {
    val salt = PinSecurityHelper.generateSalt()
    val hash = PinSecurityHelper.hashPin("4829", salt)
    assertTrue(hash.startsWith("pbkdf2_sha256\$210000\$"))
    assertTrue(PinSecurityHelper.verifyPin("4829", hash, salt))
    assertFalse(PinSecurityHelper.verifyPin("4828", hash, salt))
    assertFalse(PinSecurityHelper.verifyPin("4829", hash, "different_salt"))
    assertFalse(PinSecurityHelper.needsRehash(hash))
  }

  @Test
  fun hashPinWithIterations_enforcesBounds() {
    val salt = PinSecurityHelper.generateSalt()
    assertTrue(
      runCatching { PinSecurityHelper.hashPinWithIterations("1234", salt, iterations = 0) }
        .exceptionOrNull() is IllegalArgumentException,
    )
    assertTrue(
      runCatching {
        PinSecurityHelper.hashPinWithIterations(
          "1234",
          salt,
          iterations = PinSecurityHelper.MAX_PBKDF2_ITERATIONS + 1,
        )
      }.exceptionOrNull() is IllegalArgumentException,
    )
  }

  @Test
  fun needsRehash_handlesInvalidLowAndHighIterationHashes() {
    val salt = PinSecurityHelper.generateSalt()
    val higherIterHash = PinSecurityHelper.hashPinWithIterations(
      "4829",
      salt,
      iterations = PinSecurityHelper.DEFAULT_PBKDF2_ITERATIONS + 100,
    )
    val lowIterHash = PinSecurityHelper.hashPinWithIterations(
      "4829",
      salt,
      iterations = 100_000,
    )
    assertFalse(PinSecurityHelper.needsRehash(higherIterHash))
    assertTrue(PinSecurityHelper.needsRehash("legacy_sha256_hex"))
    assertTrue(PinSecurityHelper.needsRehash("pbkdf2_sha256\$0\$" + "A".repeat(43) + "="))
    assertTrue(PinSecurityHelper.needsRehash("pbkdf2_sha256\$notanint\$" + "A".repeat(43) + "="))
    assertTrue(PinSecurityHelper.needsRehash(lowIterHash))
  }

  @Test
  fun pbkdf2Output_matchesIndependentRfc2898HmacSha256Reference() {
    val pin = "4829"
    val salt = "fixed-salt-value"
    val iterations = 1_000
    val actual = PinSecurityHelper.hashPinWithIterations(pin, salt, iterations)

    // Independent RFC 2898 PBKDF2-HMAC-SHA256 reference derivation (1 block = 32 bytes).
    val mac = javax.crypto.Mac.getInstance("HmacSHA256").apply {
      init(javax.crypto.spec.SecretKeySpec(pin.toByteArray(Charsets.UTF_8), "HmacSHA256"))
    }
    var u = mac.doFinal(salt.toByteArray(Charsets.UTF_8) + byteArrayOf(0, 0, 0, 1))
    val block = u.copyOf()
    repeat(iterations - 1) {
      u = mac.doFinal(u)
      for (i in block.indices) {
        block[i] = (block[i].toInt() xor u[i].toInt()).toByte()
      }
    }
    val expected = "pbkdf2_sha256\$$iterations\$${java.util.Base64.getEncoder().encodeToString(block)}"
    org.junit.Assert.assertEquals(expected, actual)
    assertTrue(PinSecurityHelper.verifyPin(pin, expected, salt))
  }
}
