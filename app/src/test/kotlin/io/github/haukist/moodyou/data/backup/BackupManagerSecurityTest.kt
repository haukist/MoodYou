package io.github.haukist.moodyou.data.backup

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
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

  @Test
  fun extractArchiveEntries_rejectsDuplicateBackupJson() {
    val rawZip = buildZip(
      "backup.json" to "{\"first\":true}".toByteArray(),
      "backu2.json" to "{\"second\":true}".toByteArray(),
    )
    val patched = String(rawZip, Charsets.ISO_8859_1)
      .replace("backu2.json", "backup.json")
      .toByteArray(Charsets.ISO_8859_1)
    assertThrows(IllegalArgumentException::class.java) {
      BackupManager.extractArchiveEntries(patched, null)
    }
  }

  @Test
  fun extractArchiveEntries_throwsWhenNoRootJsonPresent() {
    val zipBytes = buildZip("photos/only_media.json" to "{}".toByteArray())
    assertThrows(IllegalArgumentException::class.java) {
      BackupManager.extractArchiveEntries(zipBytes, null)
    }
  }

  @Test
  fun extractArchiveEntries_returnsPlainJsonWhenInputIsNotZip() {
    val raw = "{\"plain\":true}".toByteArray()
    assertEquals("{\"plain\":true}", BackupManager.extractArchiveEntries(raw, null))
  }

  @Test
  fun extractArchiveEntries_enforcesMaxEntriesIncludingDirectories() {
    val filesDir = tempFolder.newFolder("entries_limit")
    val zipWithDir = buildZip(
      "photos/" to ByteArray(0),
      "backup.json" to "{}".toByteArray(),
      "photos/a.jpg" to byteArrayOf(1),
    )
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.extractArchiveEntries(zipWithDir, filesDir, limits = ArchiveLimits(maxEntries = 2))
    }
  }

  @Test
  fun extractArchiveEntries_enforcesJsonAndMediaByteLimits() {
    val filesDir = tempFolder.newFolder("bombed_files")

    val bigJsonZip = buildZip("backup.json" to ByteArray(256) { 'a'.code.toByte() })
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.extractArchiveEntries(bigJsonZip, null, limits = ArchiveLimits(maxJsonBytes = 64L))
    }

    val bigMediaZip = buildZip(
      "backup.json" to "{}".toByteArray(),
      "photos/huge.jpg" to ByteArray(20_000) { 0x11 },
    )
    val bigMediaFile = tempFolder.newFile("big_media.zip").apply { writeBytes(bigMediaZip) }
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.extractArchiveEntries(bigMediaFile, filesDir, limits = ArchiveLimits(maxSingleMediaBytes = 10_000L))
    }

    val multiMediaZip = buildZip(
      "backup.json" to "{}".toByteArray(),
      "photos/one.jpg" to ByteArray(10_000) { 0x22 },
      "photos/two.jpg" to ByteArray(10_000) { 0x33 },
    )
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.extractArchiveEntries(
        multiMediaZip,
        filesDir,
        limits = ArchiveLimits(maxSingleMediaBytes = 15_000L, maxTotalBytes = 16_000L),
      )
    }
  }

  @Test
  fun extractArchiveEntries_countsSkippedAndDisallowedEntriesTowardTotalLimit() {
    val filesDir = tempFolder.newFolder("skip_bomb_files")
    val bombZip = buildZip(
      "backup.json" to "{}".toByteArray(),
      "photos/unreferenced_bomb.jpg" to ByteArray(10_000) { 0x7E },
    )

    // Pass 1 (targetMediaDir == null) must still count skipped media against maxTotalBytes
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.extractArchiveEntries(
        bombZip,
        targetMediaDir = null,
        limits = ArchiveLimits(maxSingleMediaBytes = 20_000L, maxTotalBytes = 4_096L),
      )
    }

    // Pass 2 (allowedPaths excludes unreferenced_bomb.jpg) must still count skipped entry
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.extractArchiveEntries(
        bombZip,
        targetMediaDir = filesDir,
        allowedPaths = emptySet(),
        limits = ArchiveLimits(maxSingleMediaBytes = 20_000L, maxTotalBytes = 4_096L),
      )
    }

    // Exact match + trailing empty entry still succeeds
    val exactPlusEmpty = buildZip(
      "backup.json" to "{}".toByteArray(),
      "photos/exact.jpg" to ByteArray(98),
      "photos/empty.jpg" to ByteArray(0),
    )
    assertEquals(
      "{}",
      BackupManager.extractArchiveEntries(
        exactPlusEmpty,
        filesDir,
        limits = ArchiveLimits(maxSingleMediaBytes = 200L, maxTotalBytes = 100L),
      ),
    )
  }

  @Test
  fun validateExportBounds_enforcesSameLimitsOnExportSide() {
    val mediaFile = tempFolder.newFile("big_photo.jpg").apply { writeBytes(ByteArray(2_000) { 0x01 }) }
    val mediaItem = BackupManager.MediaArchiveItem("photos/big_photo.jpg", mediaFile, mediaFile.length())
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.validateExportBounds(
        jsonSize = 100L,
        mediaFiles = listOf(mediaItem),
        limits = ArchiveLimits(maxSingleMediaBytes = 1_500L),
      )
    }
    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.validateExportBounds(
        jsonSize = 1_000L,
        mediaFiles = listOf(mediaItem),
        limits = ArchiveLimits(maxTotalBytes = 2_500L),
      )
    }
  }

  @Test
  fun estimateMaxArchiveBytes_boundsActualEncryptedZipSizeAcrossIncompressiblePayloads() {
    val rng = java.security.SecureRandom()
    val pass = "estimate-invariant-pass".toCharArray()
    val jsonBytes = """{"schemaVersion":3}""".toByteArray(Charsets.UTF_8)

    for (entryCount in listOf(0, 1, 5, 25)) {
      val dir = tempFolder.newFolder("est_$entryCount")
      val media = (0 until entryCount).map { idx ->
        val size = (idx * 7919 + 123) % 40_000 + 1
        val file = File(dir, "m_$idx.jpg").apply {
          writeBytes(ByteArray(size).also { rng.nextBytes(it) })
        }
        BackupManager.MediaArchiveItem("photos/m_$idx.jpg", file, size.toLong())
      }
      val estimate = BackupManager.estimateMaxArchiveBytes(jsonBytes.size.toLong(), media)
      val encrypted = ByteArrayOutputStream().use { out ->
        kotlinx.coroutines.runBlocking {
          BackupCrypto.encryptStream(pass, out) { cipherOut ->
            ZipOutputStream(cipherOut).use { zos ->
              zos.putNextEntry(ZipEntry("backup.json"))
              zos.write(jsonBytes)
              zos.closeEntry()
              BackupManager.writeMediaFilesToZip(zos, media)
            }
          }
        }
        out.toByteArray()
      }
      assertTrue(
        "Encrypted size ${encrypted.size} exceeded estimate $estimate for $entryCount media entries",
        encrypted.size.toLong() <= estimate,
      )
    }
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

  @Test
  fun decodePayloadFromArchive_decodesPlainAndZipStreamsAndRejectsOversizedOrDuplicateJson() {
    val validJson = BackupManager.json.encodeToString(
      MoodYouBackupV1(
        exportedAtUtc = 1_795_000_000_000L,
        moodGroups = listOf(BackupMoodGroup(id = 3, defaultKey = "neutral", sortOrder = 3)),
        moods = listOf(
          BackupMood(
            id = 1L,
            groupId = 3,
            name = "普通",
            iconKey = "mood_3",
            sortOrder = 1,
            isArchived = false,
            isDefault = true,
          )
        ),
        activityGroups = emptyList(),
        activities = emptyList(),
        entries = emptyList(),
        entryActivities = emptyList(),
        reminders = emptyList(),
        preferences = BackupPreferences(
          themeMode = "SYSTEM",
          paletteId = "DEFAULT",
          useDynamicColor = true,
          startOfWeek = "MONDAY",
          askAfterMidnight = false,
          amoledDark = false,
        ),
      )
    ).toByteArray(Charsets.UTF_8)

    val plainFile = tempFolder.newFile("plain.json").apply { writeBytes(validJson) }
    val decodedPlain = BackupManager.decodePayloadFromArchive(plainFile, BackupManager.ExtractOptions())
    assertEquals(1, decodedPlain.moods.size)

    val zipFile = tempFolder.newFile("valid.zip").apply {
      writeBytes(buildZip("backup.json" to validJson))
    }
    val decodedZip = BackupManager.decodePayloadFromArchive(zipFile, BackupManager.ExtractOptions())
    assertEquals("普通", decodedZip.moods.single().name)

    assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.decodePayloadFromArchive(
        zipFile,
        BackupManager.ExtractOptions(limits = ArchiveLimits(maxJsonBytes = 32L)),
      )
    }

    val rawDupZip = buildZip("backup.json" to validJson, "backu2.json" to validJson)
    val patchedDupZip = String(rawDupZip, Charsets.ISO_8859_1)
      .replace("backu2.json", "backup.json")
      .toByteArray(Charsets.ISO_8859_1)
    val dupZipFile = tempFolder.newFile("dup.zip").apply { writeBytes(patchedDupZip) }
    assertThrows(IllegalArgumentException::class.java) {
      BackupManager.decodePayloadFromArchive(dupZipFile, BackupManager.ExtractOptions())
    }

    val unrelatedFirstZip = tempFolder.newFile("unrelated_first.zip").apply {
      writeBytes(
        buildZip(
          "export.json" to """{"unrelated":true}""".toByteArray(Charsets.UTF_8),
          "backup.json" to validJson,
        ),
      )
    }
    val resolvedFromFallbackOrder = BackupManager.decodePayloadFromArchive(
      unrelatedFirstZip,
      BackupManager.ExtractOptions(),
    )
    assertEquals("普通", resolvedFromFallbackOrder.moods.single().name)

    val bombFallbackZip = tempFolder.newFile("bomb_fallback.zip").apply {
      val badHugeJson = ("not-json-" + "0".repeat(20_000)).toByteArray(Charsets.UTF_8)
      writeBytes(buildZip("export.json" to badHugeJson, "backup.json" to validJson))
    }
    val bombErr = assertThrows(ArchiveLimitExceededException::class.java) {
      BackupManager.decodePayloadFromArchive(
        bombFallbackZip,
        BackupManager.ExtractOptions(limits = ArchiveLimits(maxTotalBytes = 4_096L)),
      )
    }
    assertEquals(LimitKind.TOTAL_ARCHIVE, bombErr.kind)
  }

  @Test
  fun writeMediaFilesToZip_skipsMissingFileAndEnforcesSnapshotBoundOnConcurrentGrowth() {
    val vanished = File(tempFolder.root, "vanished.jpg")
    val existing = tempFolder.newFile("present.jpg").apply { writeBytes(byteArrayOf(1, 2, 3, 4)) }
    val baos = ByteArrayOutputStream()
    val skipped = ZipOutputStream(baos).use { zos ->
      BackupManager.writeMediaFilesToZip(
        zos,
        listOf(
          BackupManager.MediaArchiveItem("photos/vanished.jpg", vanished, 100L),
          BackupManager.MediaArchiveItem("photos/present.jpg", existing, 4L),
        ),
      )
    }
    assertEquals(1, skipped)
    val names = mutableListOf<String>()
    ZipInputStream(ByteArrayInputStream(baos.toByteArray())).use { zis ->
      var e = zis.nextEntry
      while (e != null) {
        names.add(e.name)
        e = zis.nextEntry
      }
    }
    assertEquals(listOf("photos/present.jpg"), names)

    existing.writeBytes(byteArrayOf(1, 2, 3, 4, 5, 6))
    val growthErr = assertThrows(ArchiveLimitExceededException::class.java) {
      ZipOutputStream(ByteArrayOutputStream()).use { zos ->
        BackupManager.writeMediaFilesToZip(
          zos,
          listOf(BackupManager.MediaArchiveItem("photos/present.jpg", existing, 4L)),
        )
      }
    }
    assertEquals(LimitKind.CONCURRENT_MODIFICATION, growthErr.kind)
  }
}
