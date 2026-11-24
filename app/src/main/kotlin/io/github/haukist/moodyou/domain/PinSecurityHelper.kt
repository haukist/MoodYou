package io.github.haukist.moodyou.domain

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64

object PinSecurityHelper {
  private val random = SecureRandom()

  fun generateSalt(): String {
    val bytes = ByteArray(16)
    random.nextBytes(bytes)
    return Base64.getEncoder().encodeToString(bytes)
  }

  fun hashPin(pin: String, salt: String): String {
    val digest = MessageDigest.getInstance("SHA-256")
    val input = "$salt:$pin".toByteArray(Charsets.UTF_8)
    val hashed = digest.digest(input)
    return Base64.getEncoder().encodeToString(hashed)
  }

  fun verifyPin(pin: String, expectedHash: String, salt: String): Boolean {
    val actual = hashPin(pin, salt).toByteArray(Charsets.UTF_8)
    val expected = expectedHash.toByteArray(Charsets.UTF_8)
    return MessageDigest.isEqual(actual, expected)
  }
}
