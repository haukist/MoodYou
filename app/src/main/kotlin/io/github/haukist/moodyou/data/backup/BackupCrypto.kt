package io.github.haukist.moodyou.data.backup

import kotlinx.coroutines.CancellationException
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.security.SecureRandom
import javax.crypto.AEADBadTagException
import javax.crypto.Cipher
import javax.crypto.SecretKeyFactory
import javax.crypto.spec.GCMParameterSpec
import javax.crypto.spec.PBEKeySpec
import javax.crypto.spec.SecretKeySpec

class InvalidPassphraseException(message: String, cause: Throwable? = null) :
  Exception(message, cause)

class CorruptBackupException(message: String, cause: Throwable? = null) :
  IllegalArgumentException(message, cause)

/**
 * Encrypts and decrypts Mood You backup archives with PBKDF2-HMAC-SHA256 + AES-256-GCM.
 *
 * Format v2 (default) layout:
 * - Header (43 bytes, authenticated as AAD on every segment):
 *   `MAGIC("MOODYOUENC", 10B) | version(0x02, 1B) | kdfId(0x01, 1B) | iterations(4B BE) | salt(16B) | noncePrefix(7B) | segmentSize(4B BE)`
 * - Ciphertext segments `i = 0, 1, ...` encrypted with nonce `noncePrefix(7B) | index(4B BE) | isLast(1B)`:
 *   non-final segments carry exact `segmentSize` plaintext bytes (`segmentSize + 16` ciphertext bytes);
 *   the final segment carries `0..segmentSize` plaintext bytes (only 0 when total plaintext is empty).
 * - Streaming decryption uses a `ctSegLen + 1` byte lookahead buffer so EOF detection determines `isLast`
 *   even when plaintext length is an exact multiple of `segmentSize`.
 *
 * Format v1 is retained read-only for backward compatibility, bounded dynamically by available heap.
 */
object BackupCrypto {
  private val MAGIC = "MOODYOUENC".toByteArray(Charsets.US_ASCII)
  internal val MAGIC_SIZE: Int get() = MAGIC.size

  private const val VERSION_V1: Byte = 1
  private const val VERSION_V2: Byte = 2
  private const val KDF_PBKDF2_HMAC_SHA256: Byte = 1
  private const val PBKDF2_V1_ITERATIONS = 120_000
  // OWASP Password Storage Cheat Sheet (PBKDF2-HMAC-SHA256). Stored in the v2 header, so older
  // archives written with fewer iterations keep decrypting.
  private const val PBKDF2_V2_ITERATIONS = 600_000
  private const val MIN_KDF_ITERATIONS = 100_000
  private const val MAX_KDF_ITERATIONS = 2_000_000

  private const val SALT_BYTES = 16
  private const val V1_IV_BYTES = 12
  private const val NONCE_PREFIX_BYTES = 7
  private const val KDF_ID_BYTES = 1
  private const val ITERATIONS_FIELD_BYTES = 4
  private const val SEGMENT_SIZE_FIELD_BYTES = 4
  private const val GCM_NONCE_BYTES = 12
  private const val TAG_BITS = 128
  private const val TAG_BYTES = TAG_BITS / 8
  private const val KEY_BITS = 256

  internal const val DEFAULT_SEGMENT_SIZE = 64 * 1024
  private const val MIN_SEGMENT_SIZE = 4 * 1024
  private const val MAX_SEGMENT_SIZE = 1024 * 1024

  private val V1_HEADER_SIZE = MAGIC.size + 1 + SALT_BYTES + V1_IV_BYTES
  private val V2_HEADER_SIZE =
    MAGIC.size + 1 + KDF_ID_BYTES + ITERATIONS_FIELD_BYTES + SALT_BYTES + NONCE_PREFIX_BYTES + SEGMENT_SIZE_FIELD_BYTES
  private val MIN_V1_PAYLOAD_SIZE = V1_HEADER_SIZE + TAG_BYTES
  private val MIN_V2_PAYLOAD_SIZE = V2_HEADER_SIZE + TAG_BYTES

  private val random = SecureRandom()

  internal fun defaultMaxV1LegacyBytes(): Long =
    (Runtime.getRuntime().maxMemory() / 5L).coerceAtLeast(32L * 1024 * 1024)

  internal fun maxCiphertextOverhead(
    plaintextBytes: Long,
    segmentSize: Int = DEFAULT_SEGMENT_SIZE,
  ): Long = V2_HEADER_SIZE.toLong() + ((plaintextBytes / segmentSize) + 2L) * TAG_BYTES

  internal class DecryptBounds(
    val maxOutputBytes: Long = BoundedArchiveIo.MAX_ARCHIVE_INPUT_BYTES,
    val maxV1LegacyBytes: Long = defaultMaxV1LegacyBytes(),
    val isCancelled: () -> Boolean = { false },
  )

  private class V2SegmentContext(
    val cipher: Cipher,
    val key: SecretKeySpec,
    val header: ByteArray,
    val noncePrefix: ByteArray,
    val segmentSize: Int,
  )

  private class SegmentSlice(
    val index: Int,
    val isLast: Boolean,
    val data: ByteArray,
    val length: Int,
  )

  /** Returns true when [prefix] starts with the encrypted backup magic bytes within [length]. */
  fun isEncryptedHeader(prefix: ByteArray, length: Int = prefix.size): Boolean {
    if (length < MAGIC.size || prefix.size < MAGIC.size) return false
    for (i in MAGIC.indices) {
      if (prefix[i] != MAGIC[i]) return false
    }
    return true
  }

  fun isEncrypted(bytes: ByteArray): Boolean = isEncryptedHeader(bytes, bytes.size)

  fun isEncrypted(file: File): Boolean {
    if (!file.isFile) return false
    val prefix = BoundedArchiveIo.readPrefix(file, MAGIC.size)
    return isEncryptedHeader(prefix, prefix.size)
  }

  /** Encrypts [plaintext] using v2 segmented AEAD; caller remains responsible for zeroing [passphrase]. */
  fun encrypt(
    plaintext: ByteArray,
    passphrase: CharArray,
    segmentSize: Int = DEFAULT_SEGMENT_SIZE,
  ): ByteArray {
    require(segmentSize in MIN_SEGMENT_SIZE..MAX_SEGMENT_SIZE) {
      "暗号化セグメントサイズが範囲外です: $segmentSize"
    }
    val segmentCount = (plaintext.size.toLong() / segmentSize) + 1L
    val estimatedOut = (V2_HEADER_SIZE.toLong() + plaintext.size.toLong() + TAG_BYTES.toLong() * segmentCount)
      .coerceAtMost((Int.MAX_VALUE - 8).toLong())
      .toInt()
    val baos = ByteArrayOutputStream(estimatedOut)
    val session = startV2EncryptSession(passphrase, baos, segmentSize)
    session.write(plaintext)
    session.finish()
    baos.flush()
    return baos.toByteArray()
  }

  /**
   * Streams plaintext produced by [writePlaintext] into v2 segmented AEAD ciphertext on [output].
   * Does NOT close [output]; caller owns closing [output] and zeroing [passphrase].
   */
  suspend fun encryptStream(
    passphrase: CharArray,
    output: OutputStream,
    segmentSize: Int = DEFAULT_SEGMENT_SIZE,
    writePlaintext: suspend (OutputStream) -> Unit,
  ) {
    val bufferedOut = BufferedOutputStream(output, BoundedArchiveIo.IO_STREAM_BUFFER_SIZE)
    val segmentStream = startV2EncryptSession(passphrase, bufferedOut, segmentSize)
    try {
      writePlaintext(NonClosingOutputStream(segmentStream))
      segmentStream.finish()
      bufferedOut.flush()
    } finally {
      segmentStream.wipeBuffer()
    }
  }

  /** Legacy v1 encoder kept strictly for backward-compatibility tests. */
  internal fun encryptV1(plaintext: ByteArray, passphrase: CharArray): ByteArray {
    require(passphrase.isNotEmpty()) { "パスフレーズを入力してください。" }
    val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
    val iv = ByteArray(V1_IV_BYTES).also { random.nextBytes(it) }
    val header = buildV1Header(salt, iv)
    val key = deriveKey(passphrase, salt, PBKDF2_V1_ITERATIONS)
    val cipher = Cipher.getInstance("AES/GCM/NoPadding")
    cipher.init(Cipher.ENCRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
    cipher.updateAAD(header)
    val ciphertext = cipher.doFinal(plaintext)
    return ByteArray(header.size + ciphertext.size).apply {
      System.arraycopy(header, 0, this, 0, header.size)
      System.arraycopy(ciphertext, 0, this, header.size, ciphertext.size)
    }
  }

  /** Decrypts either v1 or v2 backup payloads in memory; caller owns zeroing [passphrase]. */
  fun decrypt(payload: ByteArray, passphrase: CharArray): ByteArray {
    require(isEncrypted(payload)) { "暗号化バックアップのヘッダーが不正です。" }
    require(payload.size > MAGIC.size) { "暗号化バックアップが破損しています（サイズ不足）。" }
    if (passphrase.isEmpty()) {
      throw InvalidPassphraseException("パスフレーズが入力されていません。")
    }
    return when (val version = payload[MAGIC.size]) {
      VERSION_V1 -> decryptV1Bytes(payload, passphrase)
      VERSION_V2 -> {
        require(payload.size >= MIN_V2_PAYLOAD_SIZE) { "暗号化バックアップが破損しています（サイズ不足）。" }
        ByteArrayInputStream(payload).use { input ->
          val out = ByteArrayOutputStream()
          decryptV2Stream(input, out, passphrase, DecryptBounds(maxOutputBytes = Long.MAX_VALUE))
          out.toByteArray()
        }
      }
      else -> throw IllegalArgumentException("未対応の暗号化形式バージョンです: $version")
    }
  }

  /**
   * Decrypts [encryptedFile] to [destinationFile] while enforcing [bounds].
   * For legacy v1 payloads, file length is capped by `min(maxOutputBytes, maxV1LegacyBytes)` and `OutOfMemoryError`
   * is converted to [ArchiveLimitExceededException] with guidance to re-export in v2 format.
   * Deletes [destinationFile] on any failure; caller owns zeroing [passphrase].
   */
  internal fun decryptToFile(
    encryptedFile: File,
    destinationFile: File,
    passphrase: CharArray,
    bounds: DecryptBounds = DecryptBounds(),
  ) {
    try {
      require(encryptedFile.isFile) { "暗号化バックアップファイルが存在しません。" }
      if (passphrase.isEmpty()) {
        throw InvalidPassphraseException("パスフレーズが入力されていません。")
      }
      val versionPrefix = BoundedArchiveIo.readPrefix(encryptedFile, MAGIC.size + 1)
      require(isEncryptedHeader(versionPrefix, versionPrefix.size)) {
        "暗号化バックアップのヘッダーが不正です。"
      }
      require(versionPrefix.size > MAGIC.size) { "暗号化バックアップが破損しています（サイズ不足）。" }
      when (val version = versionPrefix[MAGIC.size]) {
        VERSION_V2 -> decryptV2File(encryptedFile, destinationFile, passphrase, bounds)
        VERSION_V1 -> decryptV1File(encryptedFile, destinationFile, passphrase, bounds)
        else -> throw IllegalArgumentException("未対応の暗号化形式バージョンです: $version")
      }
    } catch (e: AEADBadTagException) {
      destinationFile.delete()
      throw InvalidPassphraseException("パスフレーズが正しくないか、ファイルが破損しています。", e)
    } catch (t: Throwable) {
      destinationFile.delete()
      throw t
    }
  }

  private fun startV2EncryptSession(
    passphrase: CharArray,
    output: OutputStream,
    segmentSize: Int,
  ): SegmentedEncryptOutputStream {
    require(passphrase.isNotEmpty()) { "パスフレーズを入力してください。" }
    require(segmentSize in MIN_SEGMENT_SIZE..MAX_SEGMENT_SIZE) {
      "暗号化セグメントサイズが範囲外です: $segmentSize"
    }
    val salt = ByteArray(SALT_BYTES).also { random.nextBytes(it) }
    val noncePrefix = ByteArray(NONCE_PREFIX_BYTES).also { random.nextBytes(it) }
    val header = buildV2Header(salt, noncePrefix, segmentSize)
    val key = deriveKey(passphrase, salt, PBKDF2_V2_ITERATIONS)
    output.write(header)
    val ctx = V2SegmentContext(
      cipher = Cipher.getInstance("AES/GCM/NoPadding"),
      key = key,
      header = header,
      noncePrefix = noncePrefix,
      segmentSize = segmentSize,
    )
    return SegmentedEncryptOutputStream(output, ctx)
  }

  private fun decryptV1Bytes(payload: ByteArray, passphrase: CharArray): ByteArray {
    require(payload.size >= MIN_V1_PAYLOAD_SIZE) { "暗号化バックアップが破損しています（サイズ不足）。" }
    var pos = MAGIC.size + 1
    val salt = payload.copyOfRange(pos, pos + SALT_BYTES)
    pos += SALT_BYTES
    val iv = payload.copyOfRange(pos, pos + V1_IV_BYTES)
    pos += V1_IV_BYTES

    val key = deriveKey(passphrase, salt, PBKDF2_V1_ITERATIONS)
    return try {
      val cipher = Cipher.getInstance("AES/GCM/NoPadding")
      cipher.init(Cipher.DECRYPT_MODE, key, GCMParameterSpec(TAG_BITS, iv))
      cipher.updateAAD(payload, 0, V1_HEADER_SIZE)
      cipher.doFinal(payload, pos, payload.size - pos)
    } catch (e: AEADBadTagException) {
      throw InvalidPassphraseException("パスフレーズが正しくないか、ファイルが破損しています。", e)
    }
  }

  private fun decryptV1File(
    encryptedFile: File,
    destinationFile: File,
    passphrase: CharArray,
    bounds: DecryptBounds,
  ) {
    val fileLen = encryptedFile.length()
    require(fileLen >= MIN_V1_PAYLOAD_SIZE) { "暗号化バックアップが破損しています（サイズ不足）。" }
    val maxPlainBytes = minOf(bounds.maxOutputBytes, bounds.maxV1LegacyBytes)
    val maxEncryptedLen = maxPlainBytes.coerceAtMost(Int.MAX_VALUE.toLong() - V1_HEADER_SIZE - TAG_BYTES) +
      V1_HEADER_SIZE + TAG_BYTES
    if (fileLen > maxEncryptedLen) {
      throw ArchiveLimitExceededException(
        "旧形式(v1)暗号化バックアップが端末の復元可能サイズ上限 (${BoundedArchiveIo.formatLimitBytes(maxPlainBytes)}) を超えています。元端末で最新形式に再エクスポートしてください。",
        LimitKind.TOTAL_ARCHIVE,
      )
    }
    val plain = try {
      decryptV1Bytes(encryptedFile.readBytes(), passphrase)
    } catch (oom: OutOfMemoryError) {
      throw ArchiveLimitExceededException(
        "旧形式(v1)暗号化バックアップの復号に必要なメモリが不足しました。元端末で最新形式に再エクスポートしてください。",
        LimitKind.OUT_OF_MEMORY,
        oom,
      )
    }
    try {
      BufferedOutputStream(FileOutputStream(destinationFile), BoundedArchiveIo.IO_STREAM_BUFFER_SIZE).use {
        it.write(plain)
      }
    } finally {
      plain.fill(0)
    }
  }

  private fun decryptV2File(
    encryptedFile: File,
    destinationFile: File,
    passphrase: CharArray,
    bounds: DecryptBounds,
  ) {
    require(encryptedFile.length() >= MIN_V2_PAYLOAD_SIZE) {
      "暗号化バックアップが破損しています（サイズ不足）。"
    }
    BufferedInputStream(FileInputStream(encryptedFile), BoundedArchiveIo.IO_STREAM_BUFFER_SIZE).use { input ->
      BufferedOutputStream(FileOutputStream(destinationFile), BoundedArchiveIo.IO_STREAM_BUFFER_SIZE).use { out ->
        decryptV2Stream(input, out, passphrase, bounds)
      }
    }
  }

  private fun decryptV2Stream(
    input: InputStream,
    out: OutputStream,
    passphrase: CharArray,
    bounds: DecryptBounds,
  ) {
    val header = BoundedArchiveIo.readPrefix(input, V2_HEADER_SIZE)
    require(header.size == V2_HEADER_SIZE && isEncryptedHeader(header, header.size)) {
      "暗号化バックアップが破損しています（サイズ不足）。"
    }
    require(header[MAGIC.size] == VERSION_V2) {
      "未対応の暗号化形式バージョンです: ${header[MAGIC.size]}"
    }
    val kdfId = header[MAGIC.size + 1]
    require(kdfId == KDF_PBKDF2_HMAC_SHA256) { "未対応の鍵導出方式です: $kdfId" }

    val buf = ByteBuffer.wrap(header).order(ByteOrder.BIG_ENDIAN)
    buf.position(MAGIC.size + 1 + KDF_ID_BYTES)
    val iterations = buf.int
    require(iterations in MIN_KDF_ITERATIONS..MAX_KDF_ITERATIONS) {
      "KDF反復回数が不正です: $iterations"
    }
    val salt = ByteArray(SALT_BYTES).also { buf.get(it) }
    val noncePrefix = ByteArray(NONCE_PREFIX_BYTES).also { buf.get(it) }
    val segmentSize = buf.int
    require(segmentSize in MIN_SEGMENT_SIZE..MAX_SEGMENT_SIZE) {
      "暗号化セグメントサイズが不正です: $segmentSize"
    }

    val ctx = V2SegmentContext(
      cipher = Cipher.getInstance("AES/GCM/NoPadding"),
      key = deriveKey(passphrase, salt, iterations),
      header = header,
      noncePrefix = noncePrefix,
      segmentSize = segmentSize,
    )
    decryptV2Segments(input, out, ctx, bounds)
  }

  private fun decryptV2Segments(
    input: InputStream,
    out: OutputStream,
    ctx: V2SegmentContext,
    bounds: DecryptBounds,
  ) {
    val ctSegLen = ctx.segmentSize + TAG_BYTES
    val inBuf = ByteArray(ctSegLen + 1)
    val plainBuf = ByteArray(ctx.segmentSize)
    var loaded = 0
    var segmentIndex = 0
    val budget = OutputBudget(bounds.maxOutputBytes)

    try {
      while (true) {
        if (bounds.isCancelled()) throw CancellationException("復号処理がキャンセルされました")
        while (loaded < ctSegLen + 1) {
          val n = input.read(inBuf, loaded, (ctSegLen + 1) - loaded)
          if (n < 0) break
          loaded += n
        }
        if (loaded == 0) {
          throw CorruptBackupException("暗号化バックアップが不完全です。")
        }
        val isLast = loaded <= ctSegLen
        val segLen = if (isLast) loaded else ctSegLen
        if (segLen < TAG_BYTES) {
          throw CorruptBackupException("暗号化バックアップが不完全です。")
        }
        val plainLen = decryptSingleSegment(ctx, SegmentSlice(segmentIndex, isLast, inBuf, segLen), plainBuf)
        if (plainLen > 0) {
          budget.write(out, plainBuf, plainLen)
        }
        if (isLast) break
        inBuf[0] = inBuf[ctSegLen]
        loaded = 1
        if (segmentIndex == Int.MAX_VALUE) {
          throw ArchiveLimitExceededException("暗号化セグメント数が上限を超えています。", LimitKind.TOTAL_ARCHIVE)
        }
        segmentIndex++
      }
    } finally {
      plainBuf.fill(0)
      inBuf.fill(0)
    }
  }

  private fun decryptSingleSegment(
    ctx: V2SegmentContext,
    slice: SegmentSlice,
    plainBuf: ByteArray,
  ): Int {
    val nonce = buildSegmentNonce(ctx.noncePrefix, slice.index, slice.isLast)
    return try {
      ctx.cipher.init(Cipher.DECRYPT_MODE, ctx.key, GCMParameterSpec(TAG_BITS, nonce))
      ctx.cipher.updateAAD(ctx.header)
      ctx.cipher.doFinal(slice.data, 0, slice.length, plainBuf, 0)
    } catch (e: AEADBadTagException) {
      if (slice.index > 0) {
        throw CorruptBackupException("暗号化バックアップが破損しているか途中で途切れています。", e)
      }
      val probeBoundary = !slice.isLast || slice.length == ctx.segmentSize + TAG_BYTES
      if (probeBoundary && slice.length >= TAG_BYTES) {
        val altNonce = buildSegmentNonce(ctx.noncePrefix, 0, isLast = !slice.isLast)
        val boundaryMismatch = runCatching {
          ctx.cipher.init(Cipher.DECRYPT_MODE, ctx.key, GCMParameterSpec(TAG_BITS, altNonce))
          ctx.cipher.updateAAD(ctx.header)
          ctx.cipher.doFinal(slice.data, 0, slice.length, plainBuf, 0)
          plainBuf.fill(0)
        }.isSuccess
        if (boundaryMismatch) {
          val msg = if (slice.isLast) {
            "暗号化バックアップが途中で途切れています。"
          } else {
            "暗号化バックアップの末尾に不正なデータが含まれています。"
          }
          throw CorruptBackupException(msg, e)
        }
      }
      throw InvalidPassphraseException("パスフレーズが正しくないか、ファイルが破損しています。", e)
    }
  }

  private class OutputBudget(private val maxBytes: Long) {
    private var written = 0L

    fun write(out: OutputStream, chunk: ByteArray, length: Int) {
      val nextTotal = written + length
      if (nextTotal > maxBytes) {
        throw BoundedArchiveIo.limitExceeded("復号後バックアップ", maxBytes, LimitKind.TOTAL_ARCHIVE)
      }
      out.write(chunk, 0, length)
      written = nextTotal
    }
  }

  private fun buildV1Header(salt: ByteArray, iv: ByteArray): ByteArray =
    ByteArray(V1_HEADER_SIZE).also { header ->
      var pos = 0
      System.arraycopy(MAGIC, 0, header, pos, MAGIC.size)
      pos += MAGIC.size
      header[pos++] = VERSION_V1
      System.arraycopy(salt, 0, header, pos, SALT_BYTES)
      pos += SALT_BYTES
      System.arraycopy(iv, 0, header, pos, V1_IV_BYTES)
    }

  private fun buildV2Header(salt: ByteArray, noncePrefix: ByteArray, segmentSize: Int): ByteArray =
    ByteBuffer.allocate(V2_HEADER_SIZE).order(ByteOrder.BIG_ENDIAN).apply {
      put(MAGIC)
      put(VERSION_V2)
      put(KDF_PBKDF2_HMAC_SHA256)
      putInt(PBKDF2_V2_ITERATIONS)
      put(salt)
      put(noncePrefix)
      putInt(segmentSize)
    }.array()

  private fun buildSegmentNonce(noncePrefix: ByteArray, segmentIndex: Int, isLast: Boolean): ByteArray =
    ByteBuffer.allocate(GCM_NONCE_BYTES).order(ByteOrder.BIG_ENDIAN).apply {
      put(noncePrefix)
      putInt(segmentIndex)
      put(if (isLast) 1.toByte() else 0.toByte())
    }.array()

  private fun deriveKey(passphrase: CharArray, salt: ByteArray, iterations: Int): SecretKeySpec {
    val factory = SecretKeyFactory.getInstance("PBKDF2WithHmacSHA256")
    val spec = PBEKeySpec(passphrase, salt, iterations, KEY_BITS)
    var encoded: ByteArray? = null
    return try {
      val secret = factory.generateSecret(spec)
      encoded = secret.encoded
      SecretKeySpec(encoded, "AES")
    } finally {
      encoded?.fill(0)
      spec.clearPassword()
    }
  }

  private class SegmentedEncryptOutputStream(
    private val output: OutputStream,
    private val ctx: V2SegmentContext,
  ) : OutputStream() {
    private val buffer = ByteArray(ctx.segmentSize)
    private var buffered = 0
    private var segmentIndex = 0
    private var finished = false
    private val singleByte = ByteArray(1)

    override fun write(b: Int) {
      singleByte[0] = b.toByte()
      write(singleByte, 0, 1)
    }

    override fun write(b: ByteArray, off: Int, len: Int) {
      check(!finished) { "Encrypted stream already finished" }
      if (len <= 0) return
      var cursor = off
      var remaining = len
      while (remaining > 0) {
        if (buffered == ctx.segmentSize) {
          emitSegment(isLast = false)
        }
        val copyLen = minOf(remaining, ctx.segmentSize - buffered)
        System.arraycopy(b, cursor, buffer, buffered, copyLen)
        buffered += copyLen
        cursor += copyLen
        remaining -= copyLen
      }
    }

    fun finish() {
      if (finished) return
      finished = true
      try {
        emitSegment(isLast = true)
      } finally {
        wipeBuffer()
      }
    }

    fun wipeBuffer() {
      buffer.fill(0)
      singleByte.fill(0)
    }

    override fun flush() = output.flush()

    override fun close() {
      finish()
    }

    private fun emitSegment(isLast: Boolean) {
      val nonce = buildSegmentNonce(ctx.noncePrefix, segmentIndex, isLast)
      ctx.cipher.init(Cipher.ENCRYPT_MODE, ctx.key, GCMParameterSpec(TAG_BITS, nonce))
      ctx.cipher.updateAAD(ctx.header)
      val sealed = ctx.cipher.doFinal(buffer, 0, buffered)
      output.write(sealed)
      buffered = 0
      if (!isLast) {
        check(segmentIndex < Int.MAX_VALUE) { "Encrypted stream segment limit exceeded" }
        segmentIndex++
      }
    }
  }
}
