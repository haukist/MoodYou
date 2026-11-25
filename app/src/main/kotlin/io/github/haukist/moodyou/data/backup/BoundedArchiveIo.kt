package io.github.haukist.moodyou.data.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.isActive
import java.io.BufferedInputStream
import java.io.BufferedOutputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.Locale
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream

enum class LimitKind {
  SINGLE_ENTRY,
  TOTAL_ARCHIVE,
  ENTRY_COUNT,
  OUT_OF_MEMORY,
  CONCURRENT_MODIFICATION,
}

class ArchiveLimitExceededException(
  message: String,
  val kind: LimitKind,
  cause: Throwable? = null,
) : IllegalArgumentException(message, cause)

/** Single-entry and archive-remaining size bounds for bounded reads and copies. */
internal data class CopyBound(
  val maxSingleBytes: Long,
  val remainingTotalBytes: Long,
  val label: String,
)

/** Configurable entry-count and byte-size caps for backup/import archives. */
data class ArchiveLimits(
  val maxArchiveBytes: Long = BoundedArchiveIo.MAX_ARCHIVE_INPUT_BYTES,
  val maxEntries: Int = BoundedArchiveIo.MAX_ZIP_ENTRIES,
  val maxJsonBytes: Long = BoundedArchiveIo.defaultMaxJsonBytes(),
  val maxSingleMediaBytes: Long = BoundedArchiveIo.MAX_SINGLE_MEDIA_BYTES,
  val maxTotalBytes: Long = BoundedArchiveIo.MAX_TOTAL_UNCOMPRESSED_BYTES,
) {
  init {
    require(maxArchiveBytes > 0L) { "maxArchiveBytes must be positive: $maxArchiveBytes" }
    require(maxEntries > 0) { "maxEntries must be positive: $maxEntries" }
    require(maxJsonBytes > 0L) { "maxJsonBytes must be positive: $maxJsonBytes" }
    require(maxSingleMediaBytes > 0L) { "maxSingleMediaBytes must be positive: $maxSingleMediaBytes" }
    require(maxTotalBytes > 0L) { "maxTotalBytes must be positive: $maxTotalBytes" }
  }

  companion object {
    val DEFAULT = ArchiveLimits()
    val EXPORT_DEFAULT = ArchiveLimits(maxJsonBytes = BoundedArchiveIo.MAX_JSON_ENTRY_BYTES)
  }
}

/** Pre-API-33 compatible bit-bucket sink used when draining skipped ZIP entries. */
internal object NullOutputStream : OutputStream() {
  override fun write(b: Int) = Unit
  override fun write(b: ByteArray, off: Int, len: Int) = Unit
}

/** Wraps [delegate] while ignoring [close] so inner writers can finish before the caller closes. */
internal class NonClosingOutputStream(private val delegate: OutputStream) : OutputStream() {
  override fun write(b: Int) = delegate.write(b)
  override fun write(b: ByteArray, off: Int, len: Int) = delegate.write(b, off, len)
  override fun flush() = delegate.flush()
  override fun close() = Unit
}

/** Size- and cancellation-bounded [InputStream] that leaves [delegate] open on [close]. */
internal class BoundedInputStream(
  private val delegate: InputStream,
  private val bound: CopyBound,
  private val isCancelled: () -> Boolean = { false },
  private val onReadBytes: (Long) -> Unit = {},
) : InputStream() {
  var bytesRead: Long = 0L
    private set

  private val singleByte = ByteArray(1)

  override fun read(): Int {
    val n = read(singleByte, 0, 1)
    return if (n <= 0) -1 else singleByte[0].toInt() and 0xFF
  }

  override fun read(b: ByteArray, off: Int, len: Int): Int {
    if (len == 0) return 0
    if (isCancelled()) throw CancellationException("処理がキャンセルされました")
    val remainingSingle = (bound.maxSingleBytes - bytesRead).coerceAtLeast(0L)
    val remainingTotal = (bound.remainingTotalBytes - bytesRead).coerceAtLeast(0L)
    val maxAllowed = minOf(remainingSingle, remainingTotal)
    val toRead = minOf(len.toLong(), maxAllowed + 1L).toInt().coerceAtLeast(1)
    val n = delegate.read(b, off, toRead)
    if (n <= 0) return n
    bytesRead += n
    if (bytesRead > bound.maxSingleBytes) {
      throw BoundedArchiveIo.limitExceeded(bound.label, bound.maxSingleBytes, LimitKind.SINGLE_ENTRY)
    }
    if (bytesRead > bound.remainingTotalBytes) {
      throw BoundedArchiveIo.limitExceeded("アーカイブ合計", bound.remainingTotalBytes, LimitKind.TOTAL_ARCHIVE)
    }
    onReadBytes(n.toLong())
    return n
  }

  override fun close() = Unit
}

/** Bounded reader handle for the active entry inside [BoundedZipReader.forEachEntry]. */
internal class BoundedZipEntryStream(
  private val zis: ZipInputStream,
  remainingTotalBytes: Long,
  private val isCancelled: () -> Boolean,
) {
  var remainingTotalBytes: Long = remainingTotalBytes
    private set
  private var consumed = false

  fun readBytes(maxEntryBytes: Long, label: String): ByteArray {
    check(!consumed) { "ZIPエントリは既に消費済みです: $label" }
    require(maxEntryBytes in 0..Int.MAX_VALUE) { "Invalid byte bound for $label: $maxEntryBytes" }
    consumed = true
    val out = ByteArrayOutputStream()
    val copied = BoundedArchiveIo.copyBounded(
      input = zis,
      output = out,
      bound = CopyBound(maxEntryBytes, remainingTotalBytes, label),
      isCancelled = isCancelled,
    )
    remainingTotalBytes -= copied
    return out.toByteArray()
  }

  fun copyTo(output: OutputStream, maxEntryBytes: Long, label: String): Long {
    check(!consumed) { "ZIPエントリは既に消費済みです: $label" }
    consumed = true
    val copied = BoundedArchiveIo.copyBounded(
      input = zis,
      output = output,
      bound = CopyBound(maxEntryBytes, remainingTotalBytes, label),
      isCancelled = isCancelled,
    )
    remainingTotalBytes -= copied
    return copied
  }

  fun copyToFile(dest: File, maxEntryBytes: Long, label: String): Long =
    BoundedArchiveIo.writeToFileDeletingOnFailure(dest) { out -> copyTo(out, maxEntryBytes, label) }

  fun <T> decodeStream(
    maxEntryBytes: Long,
    label: String,
    reader: (InputStream) -> T,
  ): T {
    check(!consumed) { "ZIPエントリは既に消費済みです: $label" }
    consumed = true
    val bounded = BoundedInputStream(
      delegate = zis,
      bound = CopyBound(maxEntryBytes, remainingTotalBytes, label),
      isCancelled = isCancelled,
      onReadBytes = { remainingTotalBytes -= it },
    )
    val result = reader(bounded)
    val remainingEntryBudget = (maxEntryBytes - bounded.bytesRead).coerceAtLeast(0L)
    val drained = try {
      BoundedArchiveIo.copyBounded(
        input = zis,
        output = NullOutputStream,
        bound = CopyBound(remainingEntryBudget, remainingTotalBytes, label),
        isCancelled = isCancelled,
      )
    } catch (e: ArchiveLimitExceededException) {
      if (e.kind == LimitKind.SINGLE_ENTRY) {
        throw BoundedArchiveIo.limitExceeded(label, maxEntryBytes, LimitKind.SINGLE_ENTRY)
      }
      throw e
    }
    remainingTotalBytes -= drained
    return result
  }

  internal fun drainRemaining(label: String) {
    consumed = true
    val drained = BoundedArchiveIo.copyBounded(
      input = zis,
      output = NullOutputStream,
      bound = CopyBound(Long.MAX_VALUE, remainingTotalBytes, label),
      isCancelled = isCancelled,
    )
    remainingTotalBytes -= drained
  }

  internal fun resetForNextEntry() {
    consumed = false
  }
}

/** Iterates ZIP entries while counting every entry—including skipped ones—against [limits]. */
internal class BoundedZipReader(
  private val limits: ArchiveLimits = ArchiveLimits.DEFAULT,
  private val isCancelled: () -> Boolean = { false },
) {
  fun forEachEntry(
    input: InputStream,
    consumer: (entry: ZipEntry, stream: BoundedZipEntryStream) -> Unit,
  ) {
    ZipInputStream(BufferedInputStream(input, BoundedArchiveIo.IO_STREAM_BUFFER_SIZE)).use { zis ->
      val handle = BoundedZipEntryStream(zis, limits.maxTotalBytes, isCancelled)
      var entryCount = 0
      var entry = zis.nextEntry
      while (entry != null) {
        if (isCancelled()) throw CancellationException("処理がキャンセルされました")
        entryCount++
        if (entryCount > limits.maxEntries) {
          throw BoundedArchiveIo.entriesLimitExceeded(limits.maxEntries)
        }
        handle.resetForNextEntry()
        if (!entry.isDirectory) {
          consumer(entry, handle)
        }
        handle.drainRemaining(entry.name)
        entry = zis.nextEntry
      }
    }
  }
}

/** Size, entry-count, and streaming helpers preventing Zip Bomb OOM/DoS on backup and import I/O. */
internal object BoundedArchiveIo {
  const val MAX_ZIP_ENTRIES = 100_000
  const val MAX_JSON_ENTRY_BYTES = 32L * 1024 * 1024

  fun defaultMaxJsonBytes(): Long =
    minOf(
      MAX_JSON_ENTRY_BYTES,
      (Runtime.getRuntime().maxMemory() / 16L).coerceAtLeast(8L * 1024 * 1024),
    )
  const val MAX_SINGLE_MEDIA_BYTES = 100L * 1024 * 1024
  const val MAX_TOTAL_UNCOMPRESSED_BYTES = 2L * 1024 * 1024 * 1024
  const val MAX_ARCHIVE_INPUT_BYTES = MAX_TOTAL_UNCOMPRESSED_BYTES + 128L * 1024 * 1024
  const val BUFFER_SIZE = 8 * 1024
  const val IO_STREAM_BUFFER_SIZE = 64 * 1024

  suspend fun cancellationProbe(): () -> Boolean {
    val ctx = currentCoroutineContext()
    return { !ctx.isActive }
  }

  fun isZipHeader(bytes: ByteArray): Boolean =
    bytes.size >= 4 &&
      bytes[0] == 0x50.toByte() &&
      bytes[1] == 0x4B.toByte() &&
      ((bytes[2] == 0x03.toByte() && bytes[3] == 0x04.toByte()) ||
        (bytes[2] == 0x05.toByte() && bytes[3] == 0x06.toByte()))

  fun isZipArchive(file: File): Boolean = isZipHeader(readPrefix(file, 4))

  fun entriesLimitExceeded(maxEntries: Int): ArchiveLimitExceededException =
    ArchiveLimitExceededException("ZIPエントリ数が上限 ($maxEntries 件) を超えています。", LimitKind.ENTRY_COUNT)

  fun limitExceeded(
    label: String,
    maxBytes: Long,
    kind: LimitKind = LimitKind.SINGLE_ENTRY,
  ): ArchiveLimitExceededException =
    ArchiveLimitExceededException("$label のサイズが上限 (${formatLimitBytes(maxBytes)}) を超えています。", kind)

  fun formatLimitBytes(bytes: Long): String = when {
    bytes >= 1024L * 1024L -> {
      if (bytes % (1024L * 1024L) == 0L) "${bytes / (1024L * 1024L)} MiB"
      else "%.1f MiB".format(Locale.US, bytes / (1024.0 * 1024.0))
    }
    bytes >= 1024L -> {
      if (bytes % 1024L == 0L) "${bytes / 1024L} KiB"
      else "%.1f KiB".format(Locale.US, bytes / 1024.0)
    }
    else -> "$bytes B"
  }

  fun resolveTempDir(preferredDir: File?): File {
    if (preferredDir != null) {
      check(preferredDir.mkdirs() || preferredDir.isDirectory) { "作業ディレクトリを作成できませんでした。" }
      return preferredDir
    }
    val sysTmp = System.getProperty("java.io.tmpdir")?.takeIf { it.isNotBlank() }
      ?: error("一時作業ディレクトリを解決できません。")
    return File(sysTmp).apply {
      check(mkdirs() || isDirectory) { "一時作業ディレクトリを作成できませんでした。" }
    }
  }

  fun readPrefix(input: InputStream, maxBytes: Int): ByteArray {
    if (maxBytes <= 0) return ByteArray(0)
    val buf = ByteArray(maxBytes)
    var total = 0
    while (total < maxBytes) {
      val n = input.read(buf, total, maxBytes - total)
      if (n < 0) break
      total += n
    }
    return if (total == maxBytes) buf else buf.copyOf(total)
  }

  fun readPrefix(file: File, maxBytes: Int): ByteArray {
    if (!file.isFile || maxBytes <= 0) return ByteArray(0)
    return FileInputStream(file).use { readPrefix(it, maxBytes) }
  }

  fun readBoundedBytes(
    input: InputStream,
    maxBytes: Long,
    label: String,
    isCancelled: () -> Boolean = { false },
  ): ByteArray {
    require(maxBytes in 0..Int.MAX_VALUE) { "Invalid byte bound for $label: $maxBytes" }
    val out = ByteArrayOutputStream()
    copyBounded(input, out, CopyBound(maxBytes, maxBytes, label), isCancelled)
    return out.toByteArray()
  }

  internal inline fun writeToFileDeletingOnFailure(
    dest: File,
    write: (OutputStream) -> Long,
  ): Long = try {
    BufferedOutputStream(FileOutputStream(dest), IO_STREAM_BUFFER_SIZE).use(write)
  } catch (t: Throwable) {
    dest.delete()
    throw t
  }

  fun copyToFileBounded(
    input: InputStream,
    dest: File,
    bound: CopyBound,
    isCancelled: () -> Boolean = { false },
  ): Long = writeToFileDeletingOnFailure(dest) { out -> copyBounded(input, out, bound, isCancelled) }

  fun copyBounded(
    input: InputStream,
    output: OutputStream,
    bound: CopyBound,
    isCancelled: () -> Boolean = { false },
  ): Long {
    if (bound.maxSingleBytes < 0L || bound.remainingTotalBytes < 0L) {
      throw ArchiveLimitExceededException("アーカイブ展開合計サイズが上限を超えています。", LimitKind.TOTAL_ARCHIVE)
    }
    val limit = minOf(bound.maxSingleBytes, bound.remainingTotalBytes)
    val buffer = ByteArray(BUFFER_SIZE)
    var written = 0L
    while (true) {
      if (isCancelled()) throw CancellationException("処理がキャンセルされました")
      val read = input.read(buffer)
      if (read < 0) break
      written += read
      if (written > limit) {
        if (bound.maxSingleBytes <= bound.remainingTotalBytes) {
          throw limitExceeded(bound.label, bound.maxSingleBytes, LimitKind.SINGLE_ENTRY)
        } else {
          throw ArchiveLimitExceededException(
            "アーカイブ展開合計サイズが上限 (${formatLimitBytes(bound.remainingTotalBytes)}) を超えています。",
            LimitKind.TOTAL_ARCHIVE,
          )
        }
      }
      output.write(buffer, 0, read)
    }
    return written
  }
}
