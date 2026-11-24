package io.github.haukist.moodyou.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class BackupManagerSecurityTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun buildZip(vararg entries: Pair<String, ByteArray>): ByteArray =
    ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        for ((name, bytes) in entries) {
          zos.putNextEntry(ZipEntry(name))
          if (!name.endsWith("/")) {
            zos.write(bytes)
          }
          zos.closeEntry()
        }
      }
      baos.toByteArray()
    }

  @Test
  fun extractArchiveEntries_blocksIntraFilesDirZipSlipAndDisallowedDirs() {
    val filesDir = tempFolder.newFolder("files")
    val datastoreDir = File(filesDir, "datastore").apply { mkdirs() }
    val prefsFile = File(datastoreDir, "moodyou_prefs.preferences_pb").apply {
      writeBytes("ORIGINAL_PREFS".toByteArray())
    }

    val zipBytes = buildZip(
      "photos/../datastore/moodyou_prefs.preferences_pb" to "PWNED".toByteArray(),
      "datastore/moodyou_device_prefs.preferences_pb" to "PWNED_DEVICE".toByteArray(),
      "../outside.txt" to "ESCAPE".toByteArray(),
      "photos/valid.jpg" to byteArrayOf(1, 2, 3),
      "backup.json" to "{\"schemaVersion\":3}".toByteArray(),
    )

    val extractedJson = BackupManager.extractArchiveEntries(zipBytes, filesDir)

    assertEquals("{\"schemaVersion\":3}", extractedJson)
    assertEquals("ORIGINAL_PREFS", prefsFile.readText())
    assertFalse(File(datastoreDir, "moodyou_device_prefs.preferences_pb").exists())
    assertFalse(File(filesDir.parentFile, "outside.txt").exists())
    assertTrue(File(filesDir, "photos/valid.jpg").exists())
  }

  @Test
  fun extractArchiveEntries_prioritizesBackupJsonOverFallbackAndMediaJson() {
    val filesDir = tempFolder.newFolder("files")
    val zipBytes = buildZip(
      "other.json" to "{\"wrong\":true}".toByteArray(),
      "photos/evil.json" to "{\"evil\":true}".toByteArray(),
      "backup.json" to "{\"correct\":true}".toByteArray(),
    )

    val extracted = BackupManager.extractArchiveEntries(zipBytes, filesDir)

    assertEquals("{\"correct\":true}", extracted)
    assertTrue(File(filesDir, "photos/evil.json").exists())
  }

  @Test
  fun extractArchiveEntries_usesRootJsonFallbackWhenBackupJsonAbsent() {
    val zipBytes = buildZip("export.json" to "{\"fallback\":true}".toByteArray())
    assertEquals("{\"fallback\":true}", BackupManager.extractArchiveEntries(zipBytes, null))
  }

  @Test(expected = IllegalArgumentException::class)
  fun extractArchiveEntries_rejectsDuplicateBackupJson() {
    val rawZip = buildZip(
      "backup.json" to "{\"first\":true}".toByteArray(),
      "backu2.json" to "{\"second\":true}".toByteArray(),
    )
    // Patch the second entry name in the local/central ZIP headers without altering CRC-32
    val patched = String(rawZip, Charsets.ISO_8859_1)
      .replace("backu2.json", "backup.json")
      .toByteArray(Charsets.ISO_8859_1)
    BackupManager.extractArchiveEntries(patched, null)
  }

  @Test(expected = IllegalArgumentException::class)
  fun extractArchiveEntries_throwsWhenNoRootJsonPresent() {
    val zipBytes = buildZip("photos/only_media.json" to "{}".toByteArray())
    BackupManager.extractArchiveEntries(zipBytes, null)
  }

  @Test
  fun extractArchiveEntries_returnsPlainJsonWhenInputIsNotZip() {
    val raw = "{\"plain\":true}".toByteArray()
    assertEquals("{\"plain\":true}", BackupManager.extractArchiveEntries(raw, null))
  }

  @Test
  fun extractArchiveEntries_ignoresDuplicateNormalizedMediaEntries() {
    val filesDir = tempFolder.newFolder("files")
    val zipBytes = buildZip(
      "photos/pic.jpg" to byteArrayOf(1, 2, 3),
      "/photos/pic.jpg" to byteArrayOf(9, 9, 9),
      "backup.json" to "{}".toByteArray(),
    )
    BackupManager.extractArchiveEntries(zipBytes, filesDir)
    assertTrue(byteArrayOf(1, 2, 3).contentEquals(File(filesDir, "photos/pic.jpg").readBytes()))
  }

  @Test
  fun writeSafeMediaToZip_excludesDisallowedAndTraversalPaths() {
    val filesDir = tempFolder.newFolder("files")
    File(filesDir, "photos").mkdirs()
    File(filesDir, "photos/ok.jpg").writeBytes(byteArrayOf(10, 20))
    File(filesDir, "databases").mkdirs()
    File(filesDir, "databases/moodyou.db").writeBytes(byteArrayOf(99, 98))
    File(filesDir, "datastore").mkdirs()
    File(filesDir, "datastore/moodyou_prefs.preferences_pb").writeBytes(byteArrayOf(77))

    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        BackupManager.writeSafeMediaToZip(
          zos = zos,
          filesDir = filesDir,
          rawPaths = listOf(
            "photos/ok.jpg",
            "/photos/ok.jpg",
            "photos/../databases/moodyou.db",
            "../databases/moodyou.db",
            "datastore/moodyou_prefs.preferences_pb",
          ),
        )
      }
      baos.toByteArray()
    }

    val entryNames = mutableListOf<String>()
    ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        entryNames.add(entry.name)
        entry = zis.nextEntry
      }
    }
    assertEquals(listOf("photos/ok.jpg"), entryNames)
  }

  @Test
  fun sanitizeHelpers_countSkippedInvalidMediaPathsAndNormalizeValidOnes() {
    val (photos, skippedPhotos) = BackupManager.sanitizePhotosForRestore(
      listOf(
        BackupEntryPhoto(1L, 10L, "/photos/a.jpg", 100, 100, 0, 1L),
        BackupEntryPhoto(2L, 10L, "photos/../datastore/prefs.pb", 100, 100, 1, 1L),
      )
    )
    assertEquals(1, photos.size)
    assertEquals("photos/a.jpg", photos[0].relativePath)
    assertEquals(1, skippedPhotos)

    val (memos, skippedMemos) = BackupManager.sanitizeVoiceMemosForRestore(
      listOf(
        BackupEntryVoiceMemo(1L, 10L, "voice_memos\\m.m4a", 5000L, 1L),
        BackupEntryVoiceMemo(2L, 10L, "../databases/moodyou.db", 5000L, 1L),
      )
    )
    assertEquals(1, memos.size)
    assertEquals("voice_memos/m.m4a", memos[0].relativePath)
    assertEquals(1, skippedMemos)

    val (milestones, skippedCovers) = BackupManager.sanitizeMilestonesForRestore(
      listOf(
        BackupMilestone(1L, "BIRTHDAY", "Valid", "2026-05-01", "cake", coverPhotoPath = "/photos/c.jpg", createdAt = 1L),
        BackupMilestone(2L, "CUSTOM", "Evil", "2026-06-01", "star", coverPhotoPath = "../databases/x.db", createdAt = 1L),
        BackupMilestone(3L, "CUSTOM", "None", "2026-07-01", "star", coverPhotoPath = null, createdAt = 1L),
      )
    )
    assertEquals(3, milestones.size)
    assertEquals("photos/c.jpg", milestones[0].coverPhotoPath)
    assertNull(milestones[1].coverPhotoPath)
    assertNull(milestones[2].coverPhotoPath)
    assertEquals(1, skippedCovers)
  }
}
