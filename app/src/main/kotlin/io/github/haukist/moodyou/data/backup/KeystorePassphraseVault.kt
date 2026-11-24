package io.github.haukist.moodyou.data.backup

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import java.nio.ByteBuffer
import java.nio.CharBuffer
import java.nio.charset.CoderResult
import java.nio.charset.CodingErrorAction
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * Pure-JVM wire codec and zeroing UTF-8 conversion helpers for [KeystorePassphraseVault].
 * Preserves the legacy 4-byte big-endian IV length + IV + AES-GCM ciphertext layout.
 */
internal object KeystoreVaultCodec {
  const val MIN_IV_BYTES = 12
  const val MAX_IV_BYTES = 32
  const val GCM_TAG_BYTES = 16

  fun encodeBlob(iv: ByteArray, ciphertext: ByteArray): ByteArray {
    require(iv.size in MIN_IV_BYTES..MAX_IV_BYTES) {
      "Invalid GCM IV length: ${iv.size}"
    }
    require(ciphertext.size >= GCM_TAG_BYTES) {
      "Ciphertext shorter than GCM tag: ${ciphertext.size}"
    }
    val buffer = ByteBuffer.allocate(4 + iv.size + ciphertext.size)
    buffer.putInt(iv.size)
    buffer.put(iv)
    buffer.put(ciphertext)
    return buffer.array()
  }

  fun decodeBlob(raw: ByteArray): Pair<ByteArray, ByteArray>? {
    if (raw.size < 4) return null
    val buffer = ByteBuffer.wrap(raw)
    val ivLen = buffer.int
    if (ivLen !in MIN_IV_BYTES..MAX_IV_BYTES) return null
    if (buffer.remaining() < ivLen + GCM_TAG_BYTES) return null
    val iv = ByteArray(ivLen)
    buffer.get(iv)
    val ciphertext = ByteArray(buffer.remaining())
    buffer.get(ciphertext)
    return iv to ciphertext
  }

  fun charsToUtf8Bytes(chars: CharArray): ByteArray {
    if (chars.isEmpty()) return ByteArray(0)
    val encoder = Charsets.UTF_8.newEncoder()
      .onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT)
    val out = ByteBuffer.allocate(Math.multiplyExact(chars.size, UTF8_MAX_BYTES_PER_UTF16_UNIT))
    return try {
      encoder.encode(CharBuffer.wrap(chars), out, true).throwUnlessUnderflow()
      encoder.flush(out).throwUnlessUnderflow()
      out.flip()
      ByteArray(out.remaining()).also { out.get(it) }
    } finally {
      out.array().fill(0)
    }
  }

  fun utf8BytesToChars(bytes: ByteArray): CharArray {
    if (bytes.isEmpty()) return CharArray(0)
    val decoder = Charsets.UTF_8.newDecoder()
      .onMalformedInput(CodingErrorAction.REPORT)
      .onUnmappableCharacter(CodingErrorAction.REPORT)
    val out = CharBuffer.allocate(bytes.size)
    return try {
      decoder.decode(ByteBuffer.wrap(bytes), out, true).throwUnlessUnderflow()
      decoder.flush(out).throwUnlessUnderflow()
      out.flip()
      CharArray(out.remaining()).also { out.get(it) }
    } finally {
      out.array().fill('\u0000')
    }
  }

  private fun CoderResult.throwUnlessUnderflow() {
    if (!isUnderflow) throwException()
  }

  // UTF-8: BMP char <= 3 bytes; surrogate pair = 4 bytes across 2 UTF-16 units (so 3/unit suffices).
  private const val UTF8_MAX_BYTES_PER_UTF16_UNIT = 3
}

object KeystorePassphraseVault {
  private const val TAG = "KeystorePassphraseVault"
  private const val ANDROID_KEYSTORE = "AndroidKeyStore"
  private const val KEY_ALIAS = "moodyou_auto_backup_passphrase_v1"
  private const val TRANSFORMATION = "AES/GCM/NoPadding"
  private const val TAG_BITS = KeystoreVaultCodec.GCM_TAG_BYTES * 8

  /**
   * Encrypts [passphrase] with a device-bound AES-256-GCM Keystore key and returns Base64 blob.
   * Zeroes temporary UTF-8 plaintext bytes; the caller remains responsible for clearing [passphrase].
   */
  fun wrap(passphrase: CharArray): Result<String> {
    if (passphrase.isEmpty()) {
      return Result.failure(IllegalArgumentException("Passphrase is empty"))
    }
    var plainBytes: ByteArray? = null
    return try {
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
      // Capture provider IV before doFinal() in case CipherSpi resets internal state afterward.
      val iv = cipher.iv
      plainBytes = KeystoreVaultCodec.charsToUtf8Bytes(passphrase)
      val encrypted = cipher.doFinal(plainBytes)
      val blob = KeystoreVaultCodec.encodeBlob(iv, encrypted)
      Result.success(Base64.encodeToString(blob, Base64.NO_WRAP))
    } catch (e: Exception) {
      Result.failure(e)
    } finally {
      plainBytes?.fill(0)
    }
  }

  /**
   * Decrypts a Base64-wrapped passphrase blob without creating a missing Keystore key, returning
   * `null` on missing key, malformed input, or authentication failure. Callers must zero the
   * returned [CharArray] after use.
   */
  fun unwrap(wrappedBase64: String?): CharArray? {
    if (wrappedBase64.isNullOrBlank()) return null
    var plainBytes: ByteArray? = null
    return try {
      val key = getExistingSecretKey() ?: run {
        Log.w(TAG, "Auto-backup passphrase key missing from Keystore")
        return null
      }
      val raw = Base64.decode(wrappedBase64, Base64.NO_WRAP)
      val (iv, ciphertext) = KeystoreVaultCodec.decodeBlob(raw) ?: return null
      val cipher = Cipher.getInstance(TRANSFORMATION)
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
      plainBytes = cipher.doFinal(ciphertext)
      KeystoreVaultCodec.utf8BytesToChars(plainBytes)
    } catch (e: Exception) {
      Log.w(TAG, "Failed to unwrap auto-backup passphrase from Keystore", e)
      null
    } finally {
      plainBytes?.fill(0)
    }
  }

  private fun getExistingSecretKey(): SecretKey? {
    val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    return ks.getKey(KEY_ALIAS, null) as? SecretKey
  }

  @Synchronized
  private fun getOrCreateSecretKey(): SecretKey {
    getExistingSecretKey()?.let { return it }
    val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
    val spec = KeyGenParameterSpec.Builder(
      KEY_ALIAS,
      KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
    )
      .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
      .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
      .setKeySize(256)
      .build()
    generator.init(spec)
    return generator.generateKey()
  }
}
