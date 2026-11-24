package io.github.haukist.moodyou.data.backup

import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class BackupRestoreTransactionTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  private fun buildZip(vararg entries: Pair<String, ByteArray>): ByteArray =
    ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        for ((name, bytes) in entries) {
          zos.putNextEntry(ZipEntry(name))
          zos.write(bytes)
          zos.closeEntry()
        }
      }
      baos.toByteArray()
    }

  private fun minimalValidPayload(
    photos: List<BackupEntryPhoto> = emptyList(),
    voiceMemos: List<BackupEntryVoiceMemo> = emptyList(),
    milestones: List<BackupMilestone> = emptyList(),
  ): MoodYouBackupV1 = MoodYouBackupV1(
    schemaVersion = 3,
    exportedAtUtc = 1_795_000_000_000L,
    moodGroups = listOf(BackupMoodGroup(id = 5, defaultKey = "rad", sortOrder = 5)),
    moods = listOf(
      BackupMood(
        id = 1L,
        groupId = 5,
        name = "最高",
        iconKey = "mood_5",
        sortOrder = 0,
        isArchived = false,
        isDefault = true,
      )
    ),
    activityGroups = emptyList(),
    activities = emptyList(),
    entries = emptyList(),
    entryActivities = emptyList(),
    entryPhotos = photos,
    entryVoiceMemos = voiceMemos,
    reminders = emptyList(),
    milestones = milestones,
    preferences = BackupPreferences(
      themeMode = "SYSTEM",
      paletteId = "FRESH_MINT",
      useDynamicColor = false,
      startOfWeek = "SUNDAY",
      askAfterMidnight = true,
    ),
  )

  @Test
  fun execute_preservesLiveMediaWhenJsonInvalid() = runTest {
    val filesDir = tempFolder.newFolder("files")
    val existingPhoto = File(filesDir, "photos/existing.jpg").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val malformedZip = buildZip(
      "photos/existing.jpg" to byteArrayOf(9, 9, 9, 9),
      "photos/new.jpg" to byteArrayOf(7, 8, 9),
      "backup.json" to "{not-valid-json".toByteArray(),
    )

    val result = runCatching {
      MediaRestoreTransaction.execute(
        plainBytes = malformedZip,
        filesDir = filesDir,
        commitDatabase = { BackupImportSummary(0, 1, 0) },
      )
    }

    assertTrue(result.isFailure)
    assertArrayEquals(byteArrayOf(1, 2, 3, 4), existingPhoto.readBytes())
    assertFalse(File(filesDir, "photos/new.jpg").exists())
    assertTrue(filesDir.listFiles { f -> f.name.startsWith(".restore_") }.isNullOrEmpty())
  }

  @Test
  fun execute_rollsBackSwappedAndNewlyAddedDirsWhenDbFails() = runTest {
    val filesDir = tempFolder.newFolder("files")
    val existingPhoto = File(filesDir, "photos/existing.jpg").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val existingMemo = File(filesDir, "voice_memos/old.m4a").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(5, 6))
    }
    // milestones/ does NOT exist before restore; staged milestones/ must be removed on rollback
    val validPayload = minimalValidPayload(
      photos = listOf(BackupEntryPhoto(1L, 10L, "photos/existing.jpg", 10, 10, 0, 1L)),
      voiceMemos = listOf(BackupEntryVoiceMemo(1L, 10L, "voice_memos/new.m4a", 1000L, 1L)),
      milestones = listOf(BackupMilestone(1L, "BIRTHDAY", "Bday", "2026-05-01", "cake", coverPhotoPath = "milestones/c.jpg", createdAt = 1L)),
    )
    val dbFailZip = buildZip(
      "photos/existing.jpg" to byteArrayOf(9, 9, 9),
      "voice_memos/new.m4a" to byteArrayOf(8, 8),
      "milestones/c.jpg" to byteArrayOf(7, 7),
      "backup.json" to BackupManager.json.encodeToString(validPayload).toByteArray(),
    )

    val result = runCatching {
      MediaRestoreTransaction.execute(
        plainBytes = dbFailZip,
        filesDir = filesDir,
        commitDatabase = { throw IllegalStateException("FK failure") },
      )
    }

    assertTrue(result.isFailure)
    assertArrayEquals(byteArrayOf(1, 2, 3, 4), existingPhoto.readBytes())
    assertArrayEquals(byteArrayOf(5, 6), existingMemo.readBytes())
    assertFalse(File(filesDir, "voice_memos/new.m4a").exists())
    assertFalse(File(filesDir, "milestones").exists())
    assertTrue(filesDir.listFiles { f -> f.name.startsWith(".restore_") }.isNullOrEmpty())
  }

  @Test
  fun execute_preservesBackupDirAndJournalWhenRollbackFails() = runTest {
    val filesDir = tempFolder.newFolder("files")
    File(filesDir, "photos/existing.jpg").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 2, 3, 4))
    }
    val payload = minimalValidPayload(
      photos = listOf(BackupEntryPhoto(1L, 10L, "photos/new_locked.jpg", 10, 10, 0, 1L)),
    )
    val zip = buildZip(
      "photos/new_locked.jpg" to byteArrayOf(9, 9),
      "backup.json" to BackupManager.json.encodeToString(payload).toByteArray(),
    )

    var lockStream: FileInputStream? = null
    try {
      val result = runCatching {
        MediaRestoreTransaction.execute(
          plainBytes = zip,
          filesDir = filesDir,
          commitDatabase = {
            // Hold open stream on Windows to prevent deleting staged live/photos during rollback
            lockStream = FileInputStream(File(filesDir, "photos/new_locked.jpg"))
            throw IllegalStateException("DB failure")
          },
        )
      }
      assertTrue(result.isFailure)
      val backupDirs = filesDir.listFiles { f -> f.name.startsWith(".restore_backup_") }.orEmpty()
      val stagedDeletionBlocked = !File(filesDir, "photos/new_locked.jpg").exists()
      if (stagedDeletionBlocked) {
        // OS allowed deleting open file (e.g. POSIX), so rollback succeeded cleanly
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), File(filesDir, "photos/existing.jpg").readBytes())
      } else {
        // Rollback was blocked -> backupDir and journal MUST remain intact
        assertEquals(1, backupDirs.size)
        assertTrue(File(filesDir, ".restore_journal").exists())
        assertArrayEquals(byteArrayOf(1, 2, 3, 4), File(backupDirs[0], "photos/existing.jpg").readBytes())
      }
    } finally {
      lockStream?.close()
    }
  }

  @Test
  fun recoverInterruptedRestore_recoversSwappingCommitsCommittedAndSparesUnknownBackups() {
    val filesDir = tempFolder.newFolder("files")

    // Case 1: SWAPPING interrupted mid-flight (photos existed originally; milestones did not)
    val run1 = "run-swap-1"
    val backup1 = File(filesDir, ".restore_backup_$run1")
    File(backup1, "photos/orig.jpg").apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(1, 2)) }
    File(filesDir, "photos/staged.jpg").apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(9, 9)) }
    File(filesDir, "milestones/staged_m.jpg").apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(8, 8)) }
    File(filesDir, ".restore_staging_$run1").mkdirs()
    File(filesDir, ".restore_journal").writeText("SWAPPING|$run1|photos")

    MediaRestoreTransaction.recoverInterruptedRestore(filesDir)

    assertArrayEquals(byteArrayOf(1, 2), File(filesDir, "photos/orig.jpg").readBytes())
    assertFalse(File(filesDir, "photos/staged.jpg").exists())
    assertFalse(File(filesDir, "milestones").exists())
    assertFalse(backup1.exists())
    assertFalse(File(filesDir, ".restore_journal").exists())

    // Case 2: COMMITTED -> cleans up backup dir and journal while preserving live media
    val run2 = "run-commit-2"
    val backup2 = File(filesDir, ".restore_backup_$run2").apply {
      File(this, "photos/old.jpg").apply { parentFile?.mkdirs(); writeBytes(byteArrayOf(3, 3)) }
    }
    File(filesDir, ".restore_journal").writeText("COMMITTED|$run2")
    MediaRestoreTransaction.recoverInterruptedRestore(filesDir)
    assertFalse(backup2.exists())
    assertFalse(File(filesDir, ".restore_journal").exists())
    assertTrue(File(filesDir, "photos/orig.jpg").exists())

    // Case 3: Orphaned backup dir with NO journal must NOT be deleted blindly
    val unknownBackup = File(filesDir, ".restore_backup_unknown").apply { mkdirs() }
    val staleStaging = File(filesDir, ".restore_staging_orphan").apply { mkdirs() }
    MediaRestoreTransaction.recoverInterruptedRestore(filesDir)
    assertTrue(unknownBackup.exists())
    assertFalse(staleStaging.exists())
  }

  @Test
  fun execute_swapsAllMediaTypesAndCleansObsoleteFilesOnSuccess() = runTest {
    val filesDir = tempFolder.newFolder("files")
    val obsoletePhoto = File(filesDir, "photos/obsolete.jpg").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(1, 1))
    }
    val missingFromArchiveButLive = File(filesDir, "photos/missing_in_zip.jpg").apply {
      writeBytes(byteArrayOf(9, 8))
    }
    val updatedPhoto = File(filesDir, "photos/shared.jpg").apply {
      writeBytes(byteArrayOf(2, 2))
    }
    val payload = minimalValidPayload(
      photos = listOf(
        BackupEntryPhoto(1L, 10L, "photos/shared.jpg", 10, 10, 0, 1L),
        BackupEntryPhoto(2L, 10L, "photos/2026/11/added.jpg", 10, 10, 1, 1L),
        BackupEntryPhoto(3L, 10L, "photos/missing_in_zip.jpg", 10, 10, 2, 1L),
      ),
      voiceMemos = listOf(BackupEntryVoiceMemo(1L, 10L, "voice_memos/m1.m4a", 3000L, 1L)),
      milestones = listOf(
        BackupMilestone(1L, "BIRTHDAY", "Bday", "2026-05-01", "cake", coverPhotoPath = "milestones/cover.jpg", createdAt = 1L),
      ),
    )
    val zip = buildZip(
      "photos/shared.jpg" to byteArrayOf(42, 43),
      "photos/2026/11/added.jpg" to byteArrayOf(77, 88),
      "photos/unreferenced_junk.jpg" to byteArrayOf(99),
      "voice_memos/m1.m4a" to byteArrayOf(11, 22),
      "milestones/cover.jpg" to byteArrayOf(33, 44),
      "backup.json" to BackupManager.json.encodeToString(payload).toByteArray(),
    )

    val summary = MediaRestoreTransaction.execute(
      plainBytes = zip,
      filesDir = filesDir,
      commitDatabase = { BackupImportSummary(it.entries.size, it.moods.size, it.activities.size) },
    )

    assertEquals(1, summary.moodCount)
    assertArrayEquals(byteArrayOf(42, 43), updatedPhoto.readBytes())
    assertArrayEquals(byteArrayOf(77, 88), File(filesDir, "photos/2026/11/added.jpg").readBytes())
    assertArrayEquals(byteArrayOf(11, 22), File(filesDir, "voice_memos/m1.m4a").readBytes())
    assertArrayEquals(byteArrayOf(33, 44), File(filesDir, "milestones/cover.jpg").readBytes())
    assertFalse(obsoletePhoto.exists())
    assertFalse(missingFromArchiveButLive.exists())
    assertFalse(File(filesDir, "photos/unreferenced_junk.jpg").exists())
    assertTrue(filesDir.listFiles { f -> f.name.startsWith(".restore_") }.isNullOrEmpty())
  }

  @Test
  fun execute_preservesLiveMediaForPlainJsonAndSupportsNullFilesDir() = runTest {
    val filesDir = tempFolder.newFolder("files")
    val existingPhoto = File(filesDir, "photos/existing.jpg").apply {
      parentFile?.mkdirs()
      writeBytes(byteArrayOf(5, 6, 7))
    }
    val payload = minimalValidPayload()
    val plainJson = BackupManager.json.encodeToString(payload).toByteArray()

    MediaRestoreTransaction.execute(
      plainBytes = plainJson,
      filesDir = filesDir,
      commitDatabase = { BackupImportSummary(it.entries.size, it.moods.size, it.activities.size) },
    )
    assertArrayEquals(byteArrayOf(5, 6, 7), existingPhoto.readBytes())

    val zip = buildZip("backup.json" to plainJson)
    val nullSummary = MediaRestoreTransaction.execute(
      plainBytes = zip,
      filesDir = null,
      commitDatabase = { BackupImportSummary(it.entries.size, it.moods.size, it.activities.size) },
    )
    assertEquals(1, nullSummary.moodCount)
  }
}
