package io.github.haukist.moodyou.domain

import java.security.MessageDigest
import java.security.SecureRandom
import java.util.Base64
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.PBEKeySpec

/**
 * Hashes and verifies the user's 4-digit PIN using PBKDF2-HMAC-SHA256.
 *
 * Uses [DEFAULT_PBKDF2_ITERATIONS] (210,000, aligned with OWASP PBKDF2-HMAC-SHA256 mobile
 * guidance to balance derivation latency under Android BouncyCastle against CPU cost) without
 * hardware-bound Keystore peppering because `moodyou_prefs` intentionally transfers across E2EE
 * cloud backups and device-to-device migrations (`backup_rules.xml` / `data_extraction_rules.xml`),
 * where non-exportable Keystore keys would permanently lock out restored users. Iterations are
 * embedded in the stored hash (`$iterations$`) so future increases upgrade automatically via
 * [needsRehash].
 *
 * Threat-model note: A 4-digit PIN has only 10,000 possible values, which an offline GPU rig can
 * exhaust quickly regardless of KDF work factor. PBKDF2 is strictly defense-in-depth;
 * confidentiality of transferred backups depends on backup E2EE and online brute-force
 * resistance depends on monotonic rate-limiting in [PinAuthenticator] / [AppLockPolicy].
 *
 * Note: Because JVM `String` instances are immutable, clearing temporary `CharArray` buffers in
 * `finally` is best-effort for intermediate key derivation arrays only.
 */
object PinSecurityHelper {
  internal const val DEFAULT_PBKDF2_ITERATIONS = 210_000
  internal const val MAX_PBKDF2_ITERATIONS = 2_000_000
  private const val PBKDF2_PREFIX = "pbkdf2_sha256$"
  private const val PBKDF2_ALGORITHM = "PBKDF2WithHmacSHA256"
  private const val KEY_LENGTH_BITS = 256
  private val random = SecureRandom()

  private data class ParsedPbkdf2(
    val iterations: Int,
    val expectedBytes: ByteArray,
  )

  fun generateSalt(): String {
    val bytes = ByteArray(16)
    random.nextBytes(bytes)
    return Base64.getEncoder().encodeToString(bytes)
  }

  fun hashPin(pin: String, salt: String): String =
    hashPinWithIterations(pin, salt, DEFAULT_PBKDF2_ITERATIONS)

  internal fun hashPinWithIterations(
    pin: String,
    salt: String,
    iterations: Int,
  ): String {
    require(iterations in 1..MAX_PBKDF2_ITERATIONS) {
      "PBKDF2 iterations must be in 1..$MAX_PBKDF2_ITERATIONS"
    }
    val derived = derivePbkdf2(pin, salt, iterations)
    return try {
      val b64 = Base64.getEncoder().encodeToString(derived)
      "$PBKDF2_PREFIX$iterations\$$b64"
    } finally {
      derived.fill(0)
    }
  }

  fun verifyPin(pin: String, expectedHash: String, salt: String): Boolean {
    if (expectedHash.startsWith(PBKDF2_PREFIX)) {
      val parsed = parsePbkdf2(expectedHash) ?: return false
      val actualBytes = derivePbkdf2(pin, salt, parsed.iterations)
      return try {
        MessageDigest.isEqual(actualBytes, parsed.expectedBytes)
      } finally {
        actualBytes.fill(0)
        parsed.expectedBytes.fill(0)
      }
    }

    // Legacy single-round salted SHA-256 verification for transparent upgrade on unlock.
    val legacyInput = "$salt:$pin".toByteArray(Charsets.UTF_8)
    val digest = MessageDigest.getInstance("SHA-256")
    val legacyHashed = digest.digest(legacyInput)
    val actual = Base64.getEncoder().encode(legacyHashed)
    val expected = expectedHash.toByteArray(Charsets.UTF_8)
    return try {
      MessageDigest.isEqual(actual, expected)
    } finally {
      legacyInput.fill(0)
      legacyHashed.fill(0)
      actual.fill(0)
    }
  }

  fun needsRehash(storedHash: String): Boolean {
    val parsed = parsePbkdf2(storedHash) ?: return true
    val needs = parsed.iterations < DEFAULT_PBKDF2_ITERATIONS
    parsed.expectedBytes.fill(0)
    return needs
  }

  private fun parsePbkdf2(storedHash: String): ParsedPbkdf2? {
    if (!storedHash.startsWith(PBKDF2_PREFIX)) return null
    val payload = storedHash.removePrefix(PBKDF2_PREFIX)
    val sepIndex = payload.indexOf('$')
    if (sepIndex <= 0 || sepIndex >= payload.lastIndex) return null
    val iterations = payload.substring(0, sepIndex).toIntOrNull()
      ?.takeIf { it in 1..MAX_PBKDF2_ITERATIONS }
      ?: return null
    val decoded = runCatching {
      Base64.getDecoder().decode(payload.substring(sepIndex + 1))
    }.getOrNull() ?: return null
    if (decoded.size != KEY_LENGTH_BITS / 8) {
      decoded.fill(0)
      return null
    }
    return ParsedPbkdf2(iterations = iterations, expectedBytes = decoded)
  }

  private fun derivePbkdf2(pin: String, salt: String, iterations: Int): ByteArray {
    val chars = pin.toCharArray()
    val saltBytes = salt.toByteArray(Charsets.UTF_8)
    val spec = PBEKeySpec(chars, saltBytes, iterations, KEY_LENGTH_BITS)
    return try {
      SecretKeyFactory.getInstance(PBKDF2_ALGORITHM)
        .generateSecret(spec)
        .encoded
    } finally {
      spec.clearPassword()
      chars.fill('\u0000')
    }
  }
}
