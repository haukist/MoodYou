package io.github.haukist.moodyou.data.backup

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import java.nio.ByteBuffer
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

object KeystorePassphraseVault {
  private const val ANDROID_KEYSTORE = "AndroidKeyStore"
  private const val KEY_ALIAS = "moodyou_auto_backup_passphrase_v1"
  private const val TAG_BITS = 128

  fun wrap(passphrase: String): String {
    require(passphrase.isNotEmpty()) { "パスフレーズが空です。" }
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, getOrCreateSecretKey())
    val iv = cipher.iv
    val encrypted = cipher.doFinal(passphrase.toByteArray(Charsets.UTF_8))

    val buffer = ByteBuffer.allocate(4 + iv.size + encrypted.size)
    buffer.putInt(iv.size)
    buffer.put(iv)
    buffer.put(encrypted)
    return Base64.encodeToString(buffer.array(), Base64.NO_WRAP)
  }

  fun unwrap(wrappedBase64: String?): CharArray? {
    if (wrappedBase64.isNullOrBlank()) return null
    return runCatching {
      val raw = Base64.decode(wrappedBase64, Base64.NO_WRAP)
      val buffer = ByteBuffer.wrap(raw)
      val ivLen = buffer.int
      if (ivLen <= 0 || ivLen > 32) return@runCatching null
      val iv = ByteArray(ivLen)
      buffer.get(iv)
      val ciphertext = ByteArray(buffer.remaining())
      buffer.get(ciphertext)

      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, getOrCreateSecretKey(), GCMParameterSpec(TAG_BITS, iv))
      cipher.doFinal(ciphertext).toString(Charsets.UTF_8).toCharArray()
    }.getOrNull()
  }

  private fun getOrCreateSecretKey(): SecretKey {
    val ks = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
    val existing = ks.getKey(KEY_ALIAS, null) as? SecretKey
    if (existing != null) return existing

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
