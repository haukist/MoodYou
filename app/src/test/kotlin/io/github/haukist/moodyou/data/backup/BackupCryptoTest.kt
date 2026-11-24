package io.github.haukist.moodyou.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class BackupCryptoTest {

  @Test
  fun encryptAndDecrypt_roundTripsBinaryPayload() {
    val plain = "MoodYou 暗号化テストペイロード 🎯 12345".toByteArray(Charsets.UTF_8)
    val passphrase = "my-secret-passphrase".toCharArray()

    val encrypted = BackupCrypto.encrypt(plain, passphrase)
    assertTrue(BackupCrypto.isEncrypted(encrypted))
    assertFalse(BackupCrypto.isEncrypted(plain))
    assertEquals(39 + plain.size + 16, encrypted.size)
    assertEquals("MOODYOUENC", String(encrypted.copyOfRange(0, 10), Charsets.US_ASCII))
    assertEquals(1.toByte(), encrypted[10])

    val decrypted = BackupCrypto.decrypt(encrypted, passphrase)
    assertArrayEquals(plain, decrypted)
  }

  @Test
  fun emptyPlaintext_roundTripsAtMinPayloadSize() {
    val plain = ByteArray(0)
    val passphrase = "empty-payload-pass".toCharArray()

    val encrypted = BackupCrypto.encrypt(plain, passphrase)
    assertEquals(55, encrypted.size)
    assertTrue(BackupCrypto.isEncrypted(encrypted))

    val decrypted = BackupCrypto.decrypt(encrypted, passphrase)
    assertArrayEquals(plain, decrypted)
  }

  @Test
  fun isEncrypted_returnsFalseForZipAndLegacyKibunMagic() {
    val zipHeader = "PK\u0003\u0004".toByteArray(Charsets.US_ASCII) + ByteArray(64)
    val legacyKibun = "KIBUNENC".toByteArray(Charsets.US_ASCII) + ByteArray(64)

    assertFalse(BackupCrypto.isEncrypted(zipHeader))
    assertFalse(BackupCrypto.isEncrypted(legacyKibun))
  }

  @Test(expected = IllegalArgumentException::class)
  fun decrypt_truncatedPayloadBelowMinSize_throwsIllegalArgument() {
    val truncated = "MOODYOUENC".toByteArray(Charsets.US_ASCII) + ByteArray(44) // 54 bytes (< 55)
    assertTrue(BackupCrypto.isEncrypted(truncated))
    BackupCrypto.decrypt(truncated, "pass".toCharArray())
  }

  @Test(expected = IllegalArgumentException::class)
  fun decrypt_unsupportedVersion_throwsIllegalArgument() {
    val encrypted = BackupCrypto.encrypt("hello".toByteArray(), "pass".toCharArray())
    encrypted[10] = 2
    BackupCrypto.decrypt(encrypted, "pass".toCharArray())
  }

  @Test(expected = InvalidPassphraseException::class)
  fun decrypt_withWrongPassphrase_throwsInvalidPassphraseException() {
    val plain = "secret-data".toByteArray(Charsets.UTF_8)
    val encrypted = BackupCrypto.encrypt(plain, "correct-horse".toCharArray())
    BackupCrypto.decrypt(encrypted, "wrong-battery".toCharArray())
  }

  @Test(expected = InvalidPassphraseException::class)
  fun decrypt_tamperedCiphertext_throwsInvalidPassphraseException() {
    val encrypted = BackupCrypto.encrypt("secret-data".toByteArray(), "pass".toCharArray())
    encrypted[encrypted.lastIndex] = (encrypted[encrypted.lastIndex].toInt() xor 0xFF).toByte()
    BackupCrypto.decrypt(encrypted, "pass".toCharArray())
  }

  @Test(expected = IllegalArgumentException::class)
  fun encrypt_emptyPassphrase_throwsIllegalArgument() {
    BackupCrypto.encrypt("data".toByteArray(), CharArray(0))
  }

  @Test(expected = InvalidPassphraseException::class)
  fun decrypt_emptyPassphrase_throwsInvalidPassphraseException() {
    val encrypted = BackupCrypto.encrypt("data".toByteArray(), "pass".toCharArray())
    BackupCrypto.decrypt(encrypted, CharArray(0))
  }
}
