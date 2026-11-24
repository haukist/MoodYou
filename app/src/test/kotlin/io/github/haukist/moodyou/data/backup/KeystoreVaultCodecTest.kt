package io.github.haukist.moodyou.data.backup

import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import java.nio.charset.CharacterCodingException

class KeystoreVaultCodecTest {

  @Test
  fun encodeAndDecodeBlob_matchLegacyWireFormatGoldenVector() {
    val iv = byteArrayOf(1, 2, 3, 4, 5, 6, 7, 8, 9, 10, 11, 12)
    val ciphertext = ByteArray(24) { (0xA0 + it).toByte() }
    val legacyPayload = byteArrayOf(0, 0, 0, 12) + iv + ciphertext

    assertArrayEquals(legacyPayload, KeystoreVaultCodec.encodeBlob(iv, ciphertext))

    val decoded = KeystoreVaultCodec.decodeBlob(legacyPayload)
    assertNotNull(decoded)
    assertArrayEquals(iv, decoded!!.first)
    assertArrayEquals(ciphertext, decoded.second)
  }

  @Test
  fun decodeBlob_acceptsMinimumGcmTagCiphertext() {
    val iv = ByteArray(KeystoreVaultCodec.MIN_IV_BYTES) { 0x11 }
    val minTag = ByteArray(KeystoreVaultCodec.GCM_TAG_BYTES) { 0x22 }

    val decoded = KeystoreVaultCodec.decodeBlob(KeystoreVaultCodec.encodeBlob(iv, minTag))
    assertNotNull(decoded)
    assertArrayEquals(iv, decoded!!.first)
    assertArrayEquals(minTag, decoded.second)
  }

  @Test
  fun encodeAndDecodeBlob_roundTripsBoundarySizes() {
    val minIv = ByteArray(KeystoreVaultCodec.MIN_IV_BYTES) { it.toByte() }
    val maxIv = ByteArray(KeystoreVaultCodec.MAX_IV_BYTES) { (it + 16).toByte() }
    val minCipher = ByteArray(KeystoreVaultCodec.GCM_TAG_BYTES) { (it + 32).toByte() }

    for (iv in listOf(minIv, maxIv)) {
      val encoded = KeystoreVaultCodec.encodeBlob(iv, minCipher)
      val decoded = KeystoreVaultCodec.decodeBlob(encoded)
      assertNotNull(decoded)
      assertArrayEquals(iv, decoded!!.first)
      assertArrayEquals(minCipher, decoded.second)
    }
  }

  @Test
  fun decodeBlob_rejectsShortHeaderInvalidIvLengthsAndTruncatedCiphertext() {
    assertNull(KeystoreVaultCodec.decodeBlob(byteArrayOf(0, 0, 12)))

    val badLengths = listOf(0, -1, 11, 33, Int.MIN_VALUE, Int.MAX_VALUE)
    for (badLen in badLengths) {
      val header = byteArrayOf(
        (badLen ushr 24).toByte(),
        (badLen ushr 16).toByte(),
        (badLen ushr 8).toByte(),
        badLen.toByte(),
      )
      assertNull("Expected null for ivLen=$badLen", KeystoreVaultCodec.decodeBlob(header + ByteArray(64)))
    }

    val validIv = ByteArray(KeystoreVaultCodec.MIN_IV_BYTES) { 1 }
    val truncatedCipher = byteArrayOf(0, 0, 0, 12) + validIv + ByteArray(KeystoreVaultCodec.GCM_TAG_BYTES - 1)
    assertNull(KeystoreVaultCodec.decodeBlob(truncatedCipher))
  }

  @Test(expected = IllegalArgumentException::class)
  fun encodeBlob_rejectsEmptyIv() {
    KeystoreVaultCodec.encodeBlob(ByteArray(0), ByteArray(16))
  }

  @Test(expected = IllegalArgumentException::class)
  fun encodeBlob_rejectsTooShortIv() {
    KeystoreVaultCodec.encodeBlob(ByteArray(11), ByteArray(16))
  }

  @Test(expected = IllegalArgumentException::class)
  fun encodeBlob_rejectsTooLongIv() {
    KeystoreVaultCodec.encodeBlob(ByteArray(33), ByteArray(16))
  }

  @Test(expected = IllegalArgumentException::class)
  fun encodeBlob_rejectsShortCiphertext() {
    KeystoreVaultCodec.encodeBlob(ByteArray(12), ByteArray(15))
  }

  @Test
  fun charsToUtf8BytesAndBack_handlesEmptyAsciiLargeJapaneseAndEmoji() {
    val emptyBytes = KeystoreVaultCodec.charsToUtf8Bytes(charArrayOf())
    assertEquals(0, emptyBytes.size)
    assertArrayEquals(charArrayOf(), KeystoreVaultCodec.utf8BytesToChars(emptyBytes))

    val largeMultiByte = ("あ🌸🔐").repeat(500)
    val samples = listOf(
      "correct-horse-123!",
      "秘密のパスフレーズ🌸🔐",
      largeMultiByte,
    )
    for (sample in samples) {
      val inputChars = sample.toCharArray()
      val bytes = KeystoreVaultCodec.charsToUtf8Bytes(inputChars)
      val roundTripped = KeystoreVaultCodec.utf8BytesToChars(bytes)
      assertArrayEquals(inputChars, roundTripped)
    }
  }

  @Test
  fun charsToUtf8Bytes_rejectsUnpairedSurrogatesFailClosed() {
    val invalidInputs = listOf(
      charArrayOf('\uD800'),
      charArrayOf('\uDC00'),
      charArrayOf('\uD800', 'a'),
      charArrayOf('a', 'b', 'c', '\uD800'),
    )
    for (input in invalidInputs) {
      var threwCodingError = false
      try {
        KeystoreVaultCodec.charsToUtf8Bytes(input)
      } catch (_: CharacterCodingException) {
        threwCodingError = true
      }
      assertEquals("Expected CharacterCodingException for input size=${input.size}", true, threwCodingError)
    }
  }

  @Test
  fun utf8BytesToChars_rejectsInvalidUtf8SequencesFailClosed() {
    val invalidUtf8Samples = listOf(
      byteArrayOf(0xFF.toByte()),
      byteArrayOf(0xC0.toByte(), 0x80.toByte()), // overlong NUL
      byteArrayOf(0xE3.toByte(), 0x81.toByte()), // truncated 3-byte Japanese char
      byteArrayOf(0xED.toByte(), 0xA0.toByte(), 0x80.toByte()), // UTF-8 encoded surrogate
      byteArrayOf(0xF4.toByte(), 0x90.toByte(), 0x80.toByte(), 0x80.toByte()), // > U+10FFFF
    )
    for (sample in invalidUtf8Samples) {
      var threwCodingError = false
      try {
        KeystoreVaultCodec.utf8BytesToChars(sample)
      } catch (_: CharacterCodingException) {
        threwCodingError = true
      }
      assertEquals("Expected CharacterCodingException for invalid UTF-8 length=${sample.size}", true, threwCodingError)
    }
  }
}
