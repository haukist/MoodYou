package io.github.haukist.moodyou.data.backup

import java.security.GeneralSecurityException
import java.security.SecureRandom
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class InvalidPassphraseException(message: String, cause: Throwable? = null) :
  Exception(message, cause)

object BackupCrypto {
  private val MAGIC = "MOODYOUENC".toByteArray(Charsets.US_ASCII)
  private const val VERSION: Byte = 1
  private const val SALT_BYTES = 16
  private const val IV_BYTES = 12
  private const val TAG_BITS = 128
  private const val TAG_BYTES = TAG_BITS / 8
  private const val PBKDF2_ITERATIONS = 120_000
  private const val KEY_BITS = 256
  private val HEADER_SIZE = MAGIC.size + 1 + SALT_BYTES + IV_BYTES
  private val MIN_PAYLOAD_SIZE = HEADER_SIZE + TAG_BYTES

  private val random = SecureRandom()

  fun isEncrypted(bytes: ByteArray): Boolean {
    if (bytes.size < MAGIC.size) return false
    for (i in MAGIC.indices) {
      if (bytes[i] != MAGIC[i]) return false
    }
    return true
  }

  fun encrypt(plaintext: ByteArray, passphrase: CharArray): ByteArray {
    require(passphrase.isNotEmpty()) { "パスフレーズを入力してください。" }
    val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
    val iv = ByteArray(IV_BYTES).also { random.nextBytes(it) }
    val key = deriveKey(passphrase, salt)

    val header = ByteArray(HEADER_SIZE)
    var pos = 0
    System.arraycopy(MAGIC, 0, header, pos, MAGIC.size)
    pos += MAGIC.size
    header[pos++] = VERSION
    System.arraycopy(salt, 0, header, pos, SALT_BYTES)
    pos += SALT_BYTES
    System.arraycopy(iv, 0, header, pos, IV_BYTES)

    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
    cipher.updateAAD(header, 0, HEADER_SIZE)
    val ciphertext = cipher.doFinal(plaintext)

    val out = ByteArray(HEADER_SIZE + ciphertext.size)
    System.arraycopy(header, 0, out, 0, HEADER_SIZE)
    System.arraycopy(ciphertext, 0, out, HEADER_SIZE, ciphertext.size)
    return out
  }

  fun decrypt(payload: ByteArray, passphrase: CharArray): ByteArray {
    require(isEncrypted(payload)) { "暗号化バックアップのヘッダーが不正です。" }
    require(payload.size >= MIN_PAYLOAD_SIZE) { "暗号化バックアップが破損しています（サイズ不足）。" }
    if (passphrase.isEmpty()) {
      throw InvalidPassphraseException("パスフレーズが入力されていません。")
    }
    val version = payload[MAGIC.size]
    require(version == VERSION) { "未対応の暗号化形式バージョンです: $version" }

    var pos = MAGIC.size + 1
    val salt = payload.copyOfRange(pos, pos + SALT_BYTES)
    pos += SALT_BYTES
    val iv = payload.copyOfRange(pos, pos + IV_BYTES)
    pos += IV_BYTES
    val ciphertext = payload.copyOfRange(pos, payload.size)

    val key = deriveKey(passphrase, salt)
    return try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
      cipher.updateAAD(payload, 0, HEADER_SIZE)
      cipher.doFinal(ciphertext)
    } catch (e: GeneralSecurityException) {
      throw InvalidPassphraseException("パスフレーズが正しくないか、ファイルが破損しています。", e)
    }
  }

  private fun deriveKey(passphrase: CharArray, salt: ByteArray): SecretKeySpec {
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = PBEKeySpec(passphrase, salt, PBKDF2_ITERATIONS, KEY_BITS)
    return try {
      val secret = factory.generateSecret(spec)
      SecretKeySpec(secret.encoded, "AES")
    } finally {
      spec.clearPassword()
    }
  }
}
