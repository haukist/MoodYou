package io.github.haukist.moodyou.data

import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.haukist.moodyou.data.backup.BackupCrypto
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import org.junit.runner.RunWith
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.FilterOutputStream
import java.io.OutputStream
import javax.crypto.Cipher

/**
 * Verifies v2 segmented AEAD streaming behavior on real Android Conscrypt provider.
 */
@RunWith(AndroidJUnit4::class)
class BackupCryptoAndroidTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private class TrackingOutputStream(delegate: OutputStream) : FilterOutputStream(delegate) {
    var bytesWrittenTotal: Long = 0L
      private set

    override fun write(b: Int) {
      out.write(b)
      bytesWrittenTotal += 1L
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
      out.write(b, off, len)
      bytesWrittenTotal += len
    }
  }

  @Test
  fun v2SegmentedAead_streamsIncrementallyAcrossConscryptAndDecrypts12MiB() = runBlocking {
    val providerName = Cipher.getInstance("AES/GCM/NoPadding").provider.name
    assertTrue(
      "Expected Android Conscrypt/AndroidOpenSSL cipher provider, was $providerName",
      providerName.contains("AndroidOpenSSL", ignoreCase = true) ||
        providerName.contains("Conscrypt", ignoreCase = true),
    )

    val totalPlainBytes = 12 * 1024 * 1024 // 12 MiB (192 x 64 KiB segments)
    val chunkSize = 256 * 1024
    val pass = "conscrypt-streaming-v2".toCharArray()
    val encFile = File(tempFolder.root, "stream_12mb.moodyou.enc")
    val decFile = File(tempFolder.root, "stream_12mb_dec.bin")

    var observedMidStreamFlushes = false
    FileOutputStream(encFile).use { fos ->
      val tracker = TrackingOutputStream(fos)
      BackupCrypto.encryptStream(pass, tracker) { cipherOut ->
        val chunk = ByteArray(chunkSize)
        var offset = 0
        while (offset < totalPlainBytes) {
          for (i in 0 until chunkSize) {
            chunk[i] = (((offset + i) * 13) and 0xFF).toByte()
          }
          cipherOut.write(chunk)
          if (offset >= 2 * 1024 * 1024 && tracker.bytesWrittenTotal > 1024 * 1024) {
            observedMidStreamFlushes = true
          }
          offset += chunkSize
        }
      }
    }

    assertTrue(
      "Expected segmented AEAD ciphertext to flush incrementally before writePlaintext completed",
      observedMidStreamFlushes,
    )

    BackupCrypto.decryptToFile(encFile, decFile, pass)
    assertEquals(totalPlainBytes.toLong(), decFile.length())

    FileInputStream(decFile).use { input ->
      val verifyBuf = ByteArray(64 * 1024)
      var verifiedOffset = 0
      while (true) {
        val n = input.read(verifyBuf)
        if (n < 0) break
        for (i in 0 until n) {
          val expected = (((verifiedOffset + i) * 13) and 0xFF).toByte()
          assertEquals("Mismatch at byte ${verifiedOffset + i}", expected, verifyBuf[i])
        }
        verifiedOffset += n
      }
      assertEquals(totalPlainBytes, verifiedOffset)
    }
  }
}
