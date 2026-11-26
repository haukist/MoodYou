package io.github.haukist.moodyou.data.backup

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder

class BackupCryptoTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private val v2HeaderSize = 10 + 1 + 1 + 4 + 16 + 7 + 4
  private val gcmTagBytes = 16

  @Test
  fun encryptAndDecrypt_v2RoundTripsBinaryPayload() {
    val plain = "MoodYou 暗号化テストペイロード 🎯 12345".toByteArray(Charsets.UTF_8)
    val passphrase = "my-secret-passphrase".toCharArray()

    val encrypted = BackupCrypto.encrypt(plain, passphrase)
    assertTrue(BackupCrypto.isEncrypted(encrypted))
    assertFalse(BackupCrypto.isEncrypted(plain))
    assertEquals(v2HeaderSize + plain.size + gcmTagBytes, encrypted.size)
    assertEquals("MOODYOUENC", String(encrypted.copyOfRange(0, 10), Charsets.US_ASCII))
    assertEquals(2.toByte(), encrypted[10])

    val decrypted = BackupCrypto.decrypt(encrypted, passphrase)
    assertArrayEquals(plain, decrypted)
  }

  @Test
  fun emptyPlaintext_v2RoundTripsAtMinPayloadSize() {
    val plain = ByteArray(0)
    val passphrase = "empty-payload-pass".toCharArray()

    val encrypted = BackupCrypto.encrypt(plain, passphrase)
    assertEquals(v2HeaderSize + gcmTagBytes, encrypted.size)
    assertTrue(BackupCrypto.isEncrypted(encrypted))

    val decrypted = BackupCrypto.decrypt(encrypted, passphrase)
    assertArrayEquals(plain, decrypted)
  }

  @Test
  fun encryptAndDecrypt_v2RoundTripsExactSegmentBoundaries() {
    val segmentSize = 4096
    val passphrase = "boundary-pass".toCharArray()
    val sizes = listOf(segmentSize - 1, segmentSize, segmentSize + 1, segmentSize * 2, segmentSize * 2 + 37)

    for (size in sizes) {
      val plain = ByteArray(size) { idx -> ((idx * 17 + 3) % 251).toByte() }
      val enc = BackupCrypto.encrypt(plain, passphrase, segmentSize = segmentSize)
      val dec = BackupCrypto.decrypt(enc, passphrase)
      assertArrayEquals("Failed at plaintext size $size", plain, dec)
    }
  }

  @Test
  fun encrypt_rejectsInvalidSegmentSizesWithoutDivByZero() {
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.encrypt("hello".toByteArray(), "pass".toCharArray(), segmentSize = 0)
    }
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.encrypt("hello".toByteArray(), "pass".toCharArray(), segmentSize = 4095)
    }
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.encrypt("hello".toByteArray(), "pass".toCharArray(), segmentSize = 1024 * 1024 + 1)
    }
  }

  @Test
  fun decrypt_v2RejectsTruncatedAndTrailingExtraBytePayloads() {
    val segmentSize = 4096
    val passphrase = "truncate-pass".toCharArray()

    // Truncate right on segment 0 boundary of a 2-segment payload -> detected as CorruptBackupException
    val twoSeg = BackupCrypto.encrypt(ByteArray(segmentSize * 2) { 0x33 }, passphrase, segmentSize = segmentSize)
    val cutAtSeg0 = twoSeg.copyOf(v2HeaderSize + segmentSize + gcmTagBytes)
    assertThrows(CorruptBackupException::class.java) {
      BackupCrypto.decrypt(cutAtSeg0, passphrase)
    }

    // Trailing extra byte on partial last segment (index > 0) throws CorruptBackupException
    val partialWithExtra = BackupCrypto.encrypt(ByteArray(5000) { 0x22 }, passphrase, segmentSize = segmentSize) + byteArrayOf(0x01)
    assertThrows(CorruptBackupException::class.java) {
      BackupCrypto.decrypt(partialWithExtra, passphrase)
    }
    // Exact full segment 0 with trailing extra byte throws CorruptBackupException
    val exactFullWithExtra = BackupCrypto.encrypt(ByteArray(segmentSize) { 0x44 }, passphrase, segmentSize = segmentSize) + byteArrayOf(0x02)
    assertThrows(CorruptBackupException::class.java) {
      BackupCrypto.decrypt(exactFullWithExtra, passphrase)
    }

    // Mid-segment truncation leaving fewer than TAG_BYTES (16B) throws CorruptBackupException
    val midTruncated = twoSeg.copyOf(v2HeaderSize + segmentSize + gcmTagBytes + 5)
    assertThrows(CorruptBackupException::class.java) {
      BackupCrypto.decrypt(midTruncated, passphrase)
    }
  }

  @Test
  fun decrypt_v2RejectsSwappedAndDroppedSegments() {
    val segmentSize = 4096
    val passphrase = "order-pass".toCharArray()
    val plain = ByteArray(segmentSize * 3) { idx -> (idx % 251).toByte() }
    val encrypted = BackupCrypto.encrypt(plain, passphrase, segmentSize = segmentSize)
    val ctSegLen = segmentSize + gcmTagBytes

    val swapped = encrypted.copyOf()
    val seg0 = encrypted.copyOfRange(v2HeaderSize, v2HeaderSize + ctSegLen)
    val seg1 = encrypted.copyOfRange(v2HeaderSize + ctSegLen, v2HeaderSize + ctSegLen * 2)
    System.arraycopy(seg1, 0, swapped, v2HeaderSize, ctSegLen)
    System.arraycopy(seg0, 0, swapped, v2HeaderSize + ctSegLen, ctSegLen)
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(swapped, passphrase)
    }

    val droppedMiddle = ByteArrayOutputStream().apply {
      write(encrypted, 0, v2HeaderSize + ctSegLen)
      write(encrypted, v2HeaderSize + ctSegLen * 2, encrypted.size - (v2HeaderSize + ctSegLen * 2))
    }.toByteArray()
    assertThrows(CorruptBackupException::class.java) {
      BackupCrypto.decrypt(droppedMiddle, passphrase)
    }
  }

  @Test
  fun decrypt_v2RejectsTamperedHeaderFields() {
    val passphrase = "aad-pass".toCharArray()
    val base = BackupCrypto.encrypt(ByteArray(5000) { 0x11 }, passphrase, segmentSize = 4096)

    // Out-of-range segmentSize values are rejected structurally before AEAD
    for (badSize in listOf(0, 4095, 1024 * 1024 + 1, -1)) {
      val mutated = base.copyOf()
      ByteBuffer.wrap(mutated, v2HeaderSize - 4, 4).order(ByteOrder.BIG_ENDIAN).putInt(badSize)
      assertThrows(IllegalArgumentException::class.java) {
        BackupCrypto.decrypt(mutated, passphrase)
      }
    }

    // Valid-range modified segmentSize is rejected by AAD authentication
    val alteredValidSize = base.copyOf().also {
      ByteBuffer.wrap(it, v2HeaderSize - 4, 4).order(ByteOrder.BIG_ENDIAN).putInt(8192)
    }
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(alteredValidSize, passphrase)
    }

    // Invalid KDF id & out-of-range iterations fail structurally before key derivation
    val badKdf = base.copyOf().apply { this[11] = 2 }
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.decrypt(badKdf, passphrase)
    }
    for (badIter in listOf(99_999, 2_000_001, -1)) {
      val mutatedIter = base.copyOf().also {
        ByteBuffer.wrap(it, 12, 4).order(ByteOrder.BIG_ENDIAN).putInt(badIter)
      }
      assertThrows(IllegalArgumentException::class.java) {
        BackupCrypto.decrypt(mutatedIter, passphrase)
      }
    }

    // In-range modified iterations fails AAD/key check
    val alteredValidIter = base.copyOf().also {
      ByteBuffer.wrap(it, 12, 4).order(ByteOrder.BIG_ENDIAN).putInt(150_000)
    }
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(alteredValidIter, passphrase)
    }

    // Tampered salt (offset 16) and noncePrefix (offset 32) fail AEAD check
    val tamperedSalt = base.copyOf().apply { this[16] = (this[16].toInt() xor 0x01).toByte() }
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(tamperedSalt, passphrase)
    }
    val tamperedNoncePrefix = base.copyOf().apply { this[32] = (this[32].toInt() xor 0x01).toByte() }
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(tamperedNoncePrefix, passphrase)
    }
  }

  @Test
  fun encryptStream_midStreamExceptionProducesUndecryptableOutput() = runTest {
    val encFile = tempFolder.newFile("aborted_stream.enc")
    val pass = "abort-pass".toCharArray()
    assertThrows(IllegalStateException::class.java) {
      kotlinx.coroutines.runBlocking {
        FileOutputStream(encFile).use { fos ->
          BackupCrypto.encryptStream(pass, fos, segmentSize = 4096) { out ->
            // Write > 64 KiB so BufferedOutputStream flushes header and early segments before aborting.
            out.write(ByteArray(100_000) { 0x5A })
            throw IllegalStateException("simulated write abort")
          }
        }
      }
    }
    assertTrue(encFile.length() > v2HeaderSize)
    assertThrows(CorruptBackupException::class.java) {
      BackupCrypto.decrypt(encFile.readBytes(), pass)
    }
  }

  @Test
  fun decrypt_legacyV1PayloadStillDecrypts() {
    val plain = "legacy-v1-backup-payload".toByteArray(Charsets.UTF_8)
    val pass = "legacy-pass".toCharArray()
    val v1 = BackupCrypto.encryptV1(plain, pass)
    assertEquals(1.toByte(), v1[10])
    assertArrayEquals(plain, BackupCrypto.decrypt(v1, pass))

    val encFile = tempFolder.newFile("legacy.v1.enc").apply { writeBytes(v1) }
    val outFile = File(tempFolder.root, "legacy_out.zip")
    BackupCrypto.decryptToFile(encFile, outFile, pass)
    assertArrayEquals(plain, outFile.readBytes())
  }

  @Test
  fun decryptToFile_rejectsOversizedV1BeforeHeapAllocationAndDeletesOutput() {
    val v1 = BackupCrypto.encryptV1(ByteArray(4096) { 0x42 }, "pass".toCharArray())
    val encFile = tempFolder.newFile("big_v1.enc").apply { writeBytes(v1) }
    val outFile = tempFolder.newFile("v1_overflow_out.zip")
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupCrypto.decryptToFile(
        encFile,
        outFile,
        "pass".toCharArray(),
        BackupCrypto.DecryptBounds(maxV1LegacyBytes = 1024L),
      )
    }
    assertFalse(outFile.exists())
  }

  @Test
  fun isEncryptedHeader_handlesShortLengthAndDirectories() {
    val validPrefix = "MOODYOUENC".toByteArray(Charsets.US_ASCII) + ByteArray(6)
    assertFalse(BackupCrypto.isEncryptedHeader(validPrefix, length = 5))
    assertTrue(BackupCrypto.isEncryptedHeader(validPrefix, length = 10))
    assertFalse(BackupCrypto.isEncrypted(tempFolder.root))
    assertFalse(BackupCrypto.isEncrypted(File(tempFolder.root, "missing.enc")))
  }

  @Test
  fun isEncrypted_returnsFalseForZipAndLegacyKibunMagic() {
    val zipHeader = "PK\u0003\u0004".toByteArray(Charsets.US_ASCII) + ByteArray(64)
    val legacyKibun = "KIBUNENC".toByteArray(Charsets.US_ASCII) + ByteArray(64)
    assertFalse(BackupCrypto.isEncrypted(zipHeader))
    assertFalse(BackupCrypto.isEncrypted(legacyKibun))
  }

  @Test
  fun decrypt_rejectsTruncatedPayloadAndUnsupportedVersion() {
    val truncated = "MOODYOUENC\u0002".toByteArray(Charsets.US_ASCII) + ByteArray(20)
    assertTrue(BackupCrypto.isEncrypted(truncated))
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.decrypt(truncated, "pass".toCharArray())
    }

    val unsupported = BackupCrypto.encrypt("hello".toByteArray(), "pass".toCharArray())
    unsupported[10] = 99
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.decrypt(unsupported, "pass".toCharArray())
    }
  }

  @Test
  fun decrypt_rejectsWrongEmptyAndTamperedInputs() {
    val encrypted = BackupCrypto.encrypt("secret-data".toByteArray(), "correct-horse".toCharArray())
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(encrypted, "wrong-battery".toCharArray())
    }
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(encrypted, CharArray(0))
    }
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.encrypt("data".toByteArray(), CharArray(0))
    }
    val tampered = encrypted.copyOf().apply {
      this[lastIndex] = (this[lastIndex].toInt() xor 0xFF).toByte()
    }
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decrypt(tampered, "correct-horse".toCharArray())
    }
  }

  @Test
  fun encryptStreamAndDecryptToFile_roundTripsMultiSegmentPayload() = runTest {
    val plain = ByteArray(150 * 1024) { idx -> (idx * 31 % 251).toByte() }
    val passphrase = "streaming-passphrase".toCharArray()
    val encFile = tempFolder.newFile("streamed.moodyou.enc")
    val outFile = File(tempFolder.root, "decrypted.zip")

    FileOutputStream(encFile).use { fos ->
      BackupCrypto.encryptStream(passphrase, fos, segmentSize = 4096) { cipherOut ->
        cipherOut.write(plain, 0, 50_000)
        cipherOut.write(plain, 50_000, plain.size - 50_000)
        cipherOut.close()
      }
    }

    assertTrue(BackupCrypto.isEncrypted(encFile))
    assertArrayEquals(plain, BackupCrypto.decrypt(encFile.readBytes(), passphrase))

    BackupCrypto.decryptToFile(encFile, outFile, passphrase)
    assertArrayEquals(plain, outFile.readBytes())
    assertFalse(BackupCrypto.isEncrypted(outFile))
  }

  @Test
  fun decryptToFile_failureCasesDeleteOutputAndValidateHeaders() = runTest {
    val plain = ByteArray(12 * 1024) { 0x55 }
    val encFile = tempFolder.newFile("victim.enc")
    FileOutputStream(encFile).use { fos ->
      BackupCrypto.encryptStream("correct".toCharArray(), fos, segmentSize = 4096) { it.write(plain) }
    }

    val wrongOut = tempFolder.newFile("wrong_out.zip")
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decryptToFile(encFile, wrongOut, "wrong".toCharArray())
    }
    assertFalse(wrongOut.exists())

    val emptyPassOut = tempFolder.newFile("empty_pass_out.zip")
    assertThrows(InvalidPassphraseException::class.java) {
      BackupCrypto.decryptToFile(encFile, emptyPassOut, CharArray(0))
    }
    assertFalse(emptyPassOut.exists())

    val headerOnlyFile = tempFolder.newFile("header_only.enc").apply {
      writeBytes(encFile.readBytes().copyOfRange(0, v2HeaderSize))
    }
    val headerOnlyOut = File(tempFolder.root, "header_only_out.zip")
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.decryptToFile(headerOnlyFile, headerOnlyOut, "correct".toCharArray())
    }
    assertFalse(headerOnlyOut.exists())

    val badVerFile = tempFolder.newFile("bad_ver.enc").apply {
      writeBytes(encFile.readBytes().apply { this[10] = 77 })
    }
    val badVerOut = tempFolder.newFile("bad_ver_out.zip")
    assertThrows(IllegalArgumentException::class.java) {
      BackupCrypto.decryptToFile(badVerFile, badVerOut, "correct".toCharArray())
    }
    assertFalse(badVerOut.exists())

    val overflowOut = tempFolder.newFile("overflow_out.zip")
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupCrypto.decryptToFile(
        encFile,
        overflowOut,
        "correct".toCharArray(),
        BackupCrypto.DecryptBounds(maxOutputBytes = 4096L),
      )
    }
    assertFalse(overflowOut.exists())
  }

  @Test
  fun decrypt_tamperedSegmentAfterValidSegmentZeroThrowsCorruptBackupException() = runTest {
    val plain = ByteArray(10_000) { idx -> (idx % 199).toByte() }
    val pass = "seg-tamper-pass".toCharArray()
    val segSize = 4096
    val encFile = tempFolder.newFile("multi_seg.enc")
    FileOutputStream(encFile).use { fos ->
      BackupCrypto.encryptStream(pass, fos, segmentSize = segSize) { it.write(plain) }
    }
    val bytes = encFile.readBytes()
    // Header (43B) + segment 0 (4096 + 16 = 4112B), then flip a byte inside segment 1.
    val seg1Offset = v2HeaderSize + segSize + 16 + 10
    bytes[seg1Offset] = (bytes[seg1Offset].toInt() xor 0x55).toByte()
    val tamperedFile = tempFolder.newFile("tampered_seg1.enc").apply { writeBytes(bytes) }
    val outFile = tempFolder.newFile("tampered_seg1_out.zip")

    assertThrows(CorruptBackupException::class.java) {
      BackupCrypto.decryptToFile(tamperedFile, outFile, pass)
    }
    assertFalse(outFile.exists())
  }

  @Test
  fun decrypt_honorsCustomKdfIterationsFromV2Header() {
    val pass = "custom-iter-pass".toCharArray()
    val customIterations = 150_000
    val salt = ByteArray(16) { (it + 1).toByte() }
    val noncePrefix = ByteArray(7) { (it + 0x20).toByte() }
    val header = ByteBuffer.allocate(v2HeaderSize).order(ByteOrder.BIG_ENDIAN).apply {
      put("MOODYOUENC".toByteArray(Charsets.US_ASCII))
      put(2.toByte())
      put(1.toByte())
      putInt(customIterations)
      put(salt)
      put(noncePrefix)
      putInt(BackupCrypto.DEFAULT_SEGMENT_SIZE)
    }.array()
    val factory = javax.crypto.SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = javax.crypto.spec.PBEKeySpec(pass, salt, customIterations, 256)
    val keyBytes = try {
      factory.generateSecret(spec).encoded
    } finally {
      spec.clearPassword()
    }
    val key = javax.crypto.spec.SecretKeySpec(keyBytes, "AES")
    val nonce = ByteBuffer.allocate(12).order(ByteOrder.BIG_ENDIAN).apply {
      put(noncePrefix)
      putInt(0)
      put(1.toByte())
    }.array()
    val cipher = javax.crypto.Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(javax.crypto.Cipher.ENCRYPT_MODE, key, javax.crypto.spec.GCMParameterSpec(128, nonce))
    cipher.updateAAD(header)
    val plain = "custom-iterations-payload".toByteArray(Charsets.UTF_8)
    val blob = header + cipher.doFinal(plain)

    assertArrayEquals(plain, BackupCrypto.decrypt(blob, pass))
  }

  @Test
  fun encrypt_v2HeaderRecordsDefaultKdfIterations() {
    val encrypted = BackupCrypto.encrypt("iterations".toByteArray(Charsets.UTF_8), "header-iter-pass".toCharArray())
    val iterations = ByteBuffer.wrap(encrypted, 10 + 1 + 1, 4).order(ByteOrder.BIG_ENDIAN).int

    assertEquals(600_000, iterations)
  }
}
