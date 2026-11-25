package io.github.haukist.moodyou.data.backup

import io.github.haukist.moodyou.data.importer.DaylioImporter
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BoundedArchiveIoTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun readBoundedBytes_acceptsExactLimitAndRejectsOverflow() {
    val payload = ByteArray(1024) { (it % 251).toByte() }
    val accepted = BoundedArchiveIo.readBoundedBytes(
      input = ByteArrayInputStream(payload),
      maxBytes = 1024L,
      label = "test.json",
    )
    assertArrayEquals(payload, accepted)

    assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedArchiveIo.readBoundedBytes(
        input = ByteArrayInputStream(payload),
        maxBytes = 1023L,
        label = "test.json",
      )
    }
  }

  @Test
  fun copyBounded_enforcesSingleAndRemainingTotalBounds() {
    val chunk = ByteArray(20_000) { 0x2A }
    val out = ByteArrayOutputStream()
    val copied = BoundedArchiveIo.copyBounded(
      input = ByteArrayInputStream(chunk),
      output = out,
      bound = CopyBound(20_000L, 20_000L, "photos/a.jpg"),
    )
    assertEquals(20_000L, copied)
    assertArrayEquals(chunk, out.toByteArray())

    assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedArchiveIo.copyBounded(
        input = ByteArrayInputStream(chunk),
        output = ByteArrayOutputStream(),
        bound = CopyBound(19_999L, 100_000L, "photos/big.jpg"),
      )
    }

    assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedArchiveIo.copyBounded(
        input = ByteArrayInputStream(chunk),
        output = ByteArrayOutputStream(),
        bound = CopyBound(50_000L, 19_999L, "photos/second.jpg"),
      )
    }
  }

  @Test
  fun copyBounded_allowsEmptyEntryAtZeroRemainingAndRejectsNonEmpty() {
    val copied = BoundedArchiveIo.copyBounded(
      input = ByteArrayInputStream(ByteArray(0)),
      output = NullOutputStream,
      bound = CopyBound(100L, 0L, "empty.txt"),
    )
    assertEquals(0L, copied)

    assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedArchiveIo.copyBounded(
        input = ByteArrayInputStream(byteArrayOf(1)),
        output = NullOutputStream,
        bound = CopyBound(100L, 0L, "one_byte.txt"),
      )
    }
  }

  @Test
  fun readPrefix_readsExactBytesFromStreamAndFile() {
    val data = byteArrayOf(1, 2, 3, 4, 5)
    assertArrayEquals(byteArrayOf(1, 2, 3), BoundedArchiveIo.readPrefix(ByteArrayInputStream(data), 3))
    assertArrayEquals(data, BoundedArchiveIo.readPrefix(ByteArrayInputStream(data), 64))

    val file = tempFolder.newFile("prefix.bin").apply { writeBytes(data) }
    assertArrayEquals(byteArrayOf(1, 2, 3, 4), BoundedArchiveIo.readPrefix(file, 4))
    assertArrayEquals(ByteArray(0), BoundedArchiveIo.readPrefix(tempFolder.root, 4))
  }

  @Test
  fun boundedZipReader_countsSkippedEntriesAndDirectoriesAgainstLimits() {
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("ignored/"))
        zos.closeEntry()
        zos.putNextEntry(ZipEntry("ignored/huge_unwanted.bin"))
        zos.write(ByteArray(12_000) { 0x7B })
        zos.closeEntry()
      }
      baos.toByteArray()
    }

    assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedZipReader(ArchiveLimits(maxTotalBytes = 4_096L)).forEachEntry(ByteArrayInputStream(zipBytes)) { _, _ -> }
    }

    assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedZipReader(ArchiveLimits(maxEntries = 1)).forEachEntry(ByteArrayInputStream(zipBytes)) { _, _ -> }
    }
  }

  @Test
  fun resolveTempDir_createsMissingDirectoryAndRejectsRegularFile() {
    val target = File(tempFolder.root, "nested_work")
    val resolved = BoundedArchiveIo.resolveTempDir(target)
    assertTrue(resolved.isDirectory)

    val regularFile = File(tempFolder.root, "not_a_dir").apply { writeBytes(byteArrayOf(1)) }
    val dirErr = assertThrows(IllegalStateException::class.java) {
      BoundedArchiveIo.resolveTempDir(regularFile)
    }
    assertTrue(dirErr.message?.contains("作業ディレクトリ") == true)
  }

  @Test
  fun archiveLimits_rejectsNonPositiveLimits() {
    assertThrows(IllegalArgumentException::class.java) { ArchiveLimits(maxArchiveBytes = 0L) }
    assertThrows(IllegalArgumentException::class.java) { ArchiveLimits(maxEntries = 0) }
    assertThrows(IllegalArgumentException::class.java) { ArchiveLimits(maxJsonBytes = -1L) }
    assertThrows(IllegalArgumentException::class.java) { ArchiveLimits(maxSingleMediaBytes = 0L) }
    assertThrows(IllegalArgumentException::class.java) { ArchiveLimits(maxTotalBytes = -5L) }
  }

  @Test
  fun startupCleanup_removesOnlyArtifactsOlderThanCutoff() {
    val cutoff = 1_000_000L
    val workDir = tempFolder.newFolder("work")
    val staleWorkFile = File(workDir, ".import_plain_old.tmp").apply {
      writeBytes(byteArrayOf(1))
      setLastModified(cutoff - 5_000L)
    }
    val activeWorkFile = File(workDir, ".import_plain_new.tmp").apply {
      writeBytes(byteArrayOf(2))
      setLastModified(cutoff + 5_000L)
    }
    MediaRestoreTransaction.cleanupWorkDir(workDir, olderThanMillis = cutoff)
    assertFalse(staleWorkFile.exists())
    assertTrue(activeWorkFile.isFile)

    val cacheDir = tempFolder.newFolder("cache")
    val staleStaging = File(cacheDir, "daylio_import_stale").apply {
      mkdirs()
      setLastModified(cutoff - 5_000L)
    }
    val activeStaging = File(cacheDir, "daylio_import_active").apply {
      mkdirs()
      setLastModified(cutoff + 5_000L)
    }
    val unrelatedDir = File(cacheDir, "other_cache").apply {
      mkdirs()
      setLastModified(cutoff - 5_000L)
    }
    DaylioImporter.cleanupStaleStagingDirs(cacheDir, olderThanMillis = cutoff)
    assertFalse(staleStaging.exists())
    assertTrue(activeStaging.isDirectory)
    assertTrue(unrelatedDir.isDirectory)
  }

  @Test
  fun boundedZipReader_blocksDirectoryEntryWithDeflatePayload() {
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("evil_dir/"))
        zos.write(ByteArray(12_000) { 0x41 })
        zos.closeEntry()
      }
      baos.toByteArray()
    }

    var consumerCalled = false
    assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedZipReader(ArchiveLimits(maxTotalBytes = 4_096L)).forEachEntry(ByteArrayInputStream(zipBytes)) { _, _ ->
        consumerCalled = true
      }
    }
    assertFalse(consumerCalled)
  }

  @Test
  fun isZipHeader_acceptsLocalAndEmptyZipAndRejectsDataDescriptor() {
    assertTrue(BoundedArchiveIo.isZipHeader(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3, 4)))
    assertTrue(BoundedArchiveIo.isZipHeader(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 5, 6)))
    assertFalse(BoundedArchiveIo.isZipHeader(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 7, 8)))
    assertFalse(BoundedArchiveIo.isZipHeader(byteArrayOf('P'.code.toByte(), 'K'.code.toByte(), 3)))
  }

  @Test
  fun boundedInputStream_enforcesLimitsCancellationAndLeavesDelegateOpen() {
    var delegateClosed = false
    val raw = object : ByteArrayInputStream("0123456789".toByteArray()) {
      override fun close() {
        delegateClosed = true
      }
    }
    val bounded = BoundedInputStream(raw, CopyBound(10L, 10L, "stream"))
    val first = ByteArray(4)
    assertEquals(4, bounded.read(first, 0, 4))
    assertEquals('4'.code, bounded.read())
    assertEquals(5, bounded.read(ByteArray(10), 0, 10))
    assertEquals(-1, bounded.read())
    bounded.close()
    assertFalse(delegateClosed)

    val singleCap = BoundedInputStream(ByteArrayInputStream(ByteArray(12)), CopyBound(10L, 100L, "single"))
    assertThrows(ArchiveLimitExceededException::class.java) { singleCap.readBytes() }

    val totalCap = BoundedInputStream(ByteArrayInputStream(ByteArray(12)), CopyBound(100L, 8L, "total"))
    assertThrows(ArchiveLimitExceededException::class.java) { totalCap.readBytes() }

    val cancelledStream = BoundedInputStream(ByteArrayInputStream(ByteArray(8)), CopyBound(100L, 100L, "c"), { true })
    assertThrows(kotlinx.coroutines.CancellationException::class.java) { cancelledStream.read() }
  }

  @Test
  fun archiveLimits_exportDefaultUsesFixedMaxJsonConstant() {
    assertEquals(BoundedArchiveIo.MAX_JSON_ENTRY_BYTES, ArchiveLimits.EXPORT_DEFAULT.maxJsonBytes)
  }

  @Test
  fun boundedZipReader_caughtDecodeFailureStillDrainsRemainingBytesAgainstTotalLimit() {
    val malformedHugeEntry = ("{not valid json" + " ".repeat(16_000)).toByteArray(Charsets.UTF_8)
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("export.json"))
        zos.write(malformedHugeEntry)
        zos.closeEntry()
      }
      baos.toByteArray()
    }

    val err = assertThrows(ArchiveLimitExceededException::class.java) {
      BoundedZipReader(ArchiveLimits(maxTotalBytes = 4_096L)).forEachEntry(ByteArrayInputStream(zipBytes)) { entry, stream ->
        runCatching {
          stream.decodeStream(32_768L, entry.name) { input ->
            // Read prefix then fail before EOF (simulating a parser failing early on invalid JSON)
            input.read(ByteArray(16))
            error("simulated early parser failure")
          }
        }
      }
    }
    assertEquals(LimitKind.TOTAL_ARCHIVE, err.kind)
  }
}
