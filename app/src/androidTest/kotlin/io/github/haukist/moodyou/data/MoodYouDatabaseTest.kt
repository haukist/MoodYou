package io.github.haukist.moodyou.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.database.sqlite.SQLiteException
import android.system.ErrnoException
import android.system.Os
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.haukist.moodyou.data.backup.ArchiveLimitExceededException
import io.github.haukist.moodyou.data.backup.ArchiveLimits
import io.github.haukist.moodyou.data.backup.BackupCrypto
import io.github.haukist.moodyou.data.backup.BackupManager
import io.github.haukist.moodyou.data.backup.BackupStorageConfig
import io.github.haukist.moodyou.data.backup.InvalidPassphraseException
import io.github.haukist.moodyou.data.export.PdfExportOptions
import io.github.haukist.moodyou.data.export.PdfExporter
import io.github.haukist.moodyou.data.importer.DaylioExistingData
import io.github.haukist.moodyou.data.importer.DaylioImporter
import io.github.haukist.moodyou.data.importer.DaylioPreviewConfig
import io.github.haukist.moodyou.data.local.DefaultSeedData
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.data.preferences.DEFAULT_CUSTOM_PALETTE_HEXES
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.data.repository.MediaReferenceLookup
import io.github.haukist.moodyou.data.repository.MoodYouRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Assume.assumeNoException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.security.SecureRandom
import java.time.LocalDate
import java.time.YearMonth
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

@RunWith(AndroidJUnit4::class)
class MoodYouDatabaseTest {
  private lateinit var db: MoodYouDatabase
  private lateinit var repository: MoodYouRepository
  private lateinit var prefsScope: CoroutineScope
  private lateinit var prefsFile: File
  private lateinit var prefsRepo: UserPreferencesRepository

  @Before
  fun setup() {
    val context = ApplicationProvider.getApplicationContext<Context>()
    db = Room.inMemoryDatabaseBuilder(context, MoodYouDatabase::class.java)
      .allowMainThreadQueries()
      .build()
    repository = MoodYouRepository(db) {}
    prefsScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    prefsFile = File(context.cacheDir, "test_prefs_${System.nanoTime()}.preferences_pb")
    val dataStore = PreferenceDataStoreFactory.create(scope = prefsScope) { prefsFile }
    prefsRepo = UserPreferencesRepository(dataStore)
  }

  @After
  fun tearDown() {
    db.close()
    prefsScope.cancel()
    prefsFile.delete()
  }

  @Test
  fun seedEntryCrudArchiveAndBackupRestore_worksEndToEnd() = runTest {
    repository.ensureInitialized()
    // Calling ensureInitialized twice must be idempotent
    repository.ensureInitialized()

    val moods = repository.observeActiveMoods().first()
    val groups = repository.observeActiveActivityGroups().first()
    val activities = repository.observeActiveActivities().first()
    val scales = repository.observeActiveScales().first()
    val templates = repository.observeWritingTemplates().first()
    assertEquals(5, moods.size)
    assertEquals(6, groups.size)
    assertTrue(activities.size >= 25)
    assertTrue(scales.isNotEmpty())
    assertEquals(9, templates.size)

    val radMood = moods.first { it.groupId == 5 }
    val pickedActivities = activities.take(2).map { it.id }.toSet()
    val firstScaleId = scales.first().id
    val goalId = repository.addGoal(
      activityId = activities.first().id,
      title = "毎日運動する",
      repeatType = "DAILY",
      targetCount = 1,
    )
    assertEquals(1, repository.observeActiveGoals().first().size)
    assertTrue(goalId > 0L)
    val date = LocalDate.of(2026, 11, 22)

    val entryId = repository.saveEntry(
      entryId = null,
      moodId = radMood.id,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = date,
      noteTitle = "楽しい日",
      noteText = "**散歩**が気持ちよかった",
      isFavorite = false,
      activityIds = pickedActivities,
      scaleValues = mapOf(firstScaleId to 4),
    )

    val monthEntries = repository.observeEntriesForMonth(YearMonth.of(2026, 11)).first()
    assertEquals(1, monthEntries.size)
    assertEquals("楽しい日", monthEntries[0].entry.noteTitle)
    assertEquals(2, monthEntries[0].activities.size)
    assertEquals(4, monthEntries[0].scaleValues.firstOrNull()?.value)

    repository.toggleFavorite(entryId, true)
    assertTrue(repository.getEntryWithDetails(entryId)!!.entry.isFavorite)

    // Archive an activity -> hidden from active list, still preserved on existing entry
    val archivedActivityId = pickedActivities.first()
    repository.setActivityArchived(archivedActivityId, true)
    val activeAfterArchive = repository.observeActiveActivities().first()
    assertFalse(activeAfterArchive.any { it.id == archivedActivityId })
    assertEquals(2, repository.getEntryWithDetails(entryId)!!.activities.size)

    // Backup ZIP export -> delete entry -> restore ZIP -> entry comes back!
    val backupManager = BackupManager(db, prefsRepo)
    val out = ByteArrayOutputStream()
    val exportedCount = backupManager.exportZipToStream(out)
    assertEquals(1, exportedCount)

    repository.deleteEntry(entryId)
    assertEquals(0, repository.observeAllEntries().first().size)

    val summary = backupManager.importFromStream(ByteArrayInputStream(out.toByteArray()))
    assertEquals(1, summary.entryCount)
    val restored = repository.observeAllEntries().first()
    assertEquals(1, restored.size)
    assertEquals("楽しい日", restored[0].entry.noteTitle)
    assertEquals(2, restored[0].activities.size)

    // Milestone CRUD + Encrypted Backup v3 round-trip
    val milestoneId = repository.saveMilestone(
      MilestoneEntity(
        category = "BIRTHDAY",
        title = "記念日イベント",
        targetDate = "2026-12-25",
        iconKey = "cake",
        repeatYearly = true,
      )
    )
    assertTrue(milestoneId > 0L)
    assertEquals(1, repository.getAllMilestones().size)

    val encOut = ByteArrayOutputStream()
    val pass = "test-passphrase-123".toCharArray()
    backupManager.exportEncryptedBackup(encOut, pass)
    val encBytes = encOut.toByteArray()
    assertTrue(backupManager.isEncryptedBackup(encBytes))

    repository.deleteMilestone(milestoneId)
    assertEquals(0, repository.getAllMilestones().size)
    val decSummary = backupManager.importBackupBytes(encBytes, pass)
    assertEquals(1, decSummary.milestoneCount)
    assertEquals(1, repository.getAllMilestones().size)

    // Daylio CSV Merge Import (preserves existing entry and adds imported entry)
    val csv = """
      full_date,date,weekday,time,mood,activities,note_title,note
      2026-11-20,Nov 20,Fri,10:00,good,読書,Daylio日記,良い読書時間
    """.trimIndent().toByteArray(Charsets.UTF_8)
    val preview = DaylioImporter.previewImport(
      rawBytes = csv,
      existing = DaylioExistingData(
        entries = repository.observeAllEntries().first(),
        moods = repository.observeAllMoods().first(),
        activities = repository.observeAllActivities().first(),
      ),
    )
    assertEquals(1, preview.newEntriesCount)
    val importResult = DaylioImporter.executeMergeImport(preview, db, null)
    assertEquals(1, importResult.importedEntries)
    assertEquals(2, repository.observeAllEntries().first().size)

    // Real Android PdfDocument output
    val pdfOut = ByteArrayOutputStream()
    val pdfCount = PdfExporter.writePdfToStream(
      outputStream = pdfOut,
      allEntries = repository.observeAllEntries().first(),
      moods = repository.observeAllMoods().first(),
      scales = repository.observeActiveScales().first(),
      paletteHexArgb = mapOf(
        5 to 0xFF00B894.toInt(),
        4 to 0xFF6CC24A.toInt(),
        3 to 0xFF3F9BF2.toInt(),
        2 to 0xFFFF9F43.toInt(),
        1 to 0xFFEE5253.toInt(),
      ),
      filesDir = null,
      options = PdfExportOptions(
        startDate = LocalDate.of(2026, 11, 1),
        endDate = LocalDate.of(2026, 11, 30),
        periodLabel = "2026年11月",
      ),
    )
    assertEquals(2, pdfCount)
    val pdfBytes = pdfOut.toByteArray()
    assertTrue(pdfBytes.size > 500)
    assertEquals("%PDF-", String(pdfBytes, 0, 5, Charsets.US_ASCII))
  }

  private fun recordingRepo(
    deletedPaths: MutableList<String>,
    mediaReferenceLookup: MediaReferenceLookup? = null,
    onDelete: (String) -> Unit = {},
  ): MoodYouRepository = MoodYouRepository(
    database = db,
    deleteMediaFile = { path ->
      onDelete(path)
      deletedPaths += path
    },
    mediaReferenceLookup = mediaReferenceLookup,
  )

  private fun <T> queryCommitted(block: suspend () -> T): T =
    try {
      runBlocking { withTimeout(2_000L) { block() } }
    } catch (e: TimeoutCancellationException) {
      // Throw AssertionError so OrphanMediaCleaner's Exception catch cannot swallow timeouts
      throw AssertionError("DB query timed out inside delete callback (possible active transaction)", e)
    }

  private fun testPhoto(
    relativePath: String,
    sortOrder: Int = 0,
  ): EntryPhotoEntity = EntryPhotoEntity(
    entryId = 0L,
    relativePath = relativePath,
    width = 100,
    height = 100,
    sortOrder = sortOrder,
    createdAt = 1L,
  )

  @Test
  fun saveEntry_editRemovesUnreferencedMediaPostCommit() = runTest {
    val deletedPaths = mutableListOf<String>()
    val keptPhotoA = "photos/kept_a.jpg"
    val keptPhotoB = "photos/kept_b.jpg"
    val removedPhoto = "photos/removed.jpg"
    val removedMemo = "voice_memos/removed.m4a"
    var createdId = 0L
    val cleaningRepo = recordingRepo(deletedPaths) {
      val committed = queryCommitted { db.entryDao().getEntryWithDetails(createdId) }
      assertEquals(
        listOf(keptPhotoA, keptPhotoB),
        committed?.photos?.sortedBy { it.sortOrder }?.map { it.relativePath },
      )
    }
    cleaningRepo.ensureInitialized()
    val moodId = cleaningRepo.observeActiveMoods().first().first().id

    createdId = cleaningRepo.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "edit test",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(testPhoto(keptPhotoA, 0), testPhoto(keptPhotoB, 1), testPhoto(removedPhoto, 2)),
      voiceMemos = listOf(
        EntryVoiceMemoEntity(entryId = 0L, relativePath = removedMemo, durationMs = 1000L, createdAt = 1L),
      ),
    )

    cleaningRepo.saveEntry(
      entryId = createdId,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "edit test updated",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(testPhoto(keptPhotoA, 0), testPhoto(keptPhotoB, 1)),
      voiceMemos = emptyList(),
    )
    assertEquals(setOf(removedPhoto, removedMemo), deletedPaths.toSet())
    deletedPaths.clear()

    // Reordering photos without dropping paths triggers no deletion
    cleaningRepo.saveEntry(
      entryId = createdId,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "reordered photos",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(testPhoto(keptPhotoB, 0), testPhoto(keptPhotoA, 1)),
      voiceMemos = emptyList(),
    )
    assertTrue(deletedPaths.isEmpty())
  }

  @Test
  fun deleteEntry_removesUniqueMediaAndPreservesSharedUntilLastReferenceRemoved() = runTest {
    val deletedPaths = mutableListOf<String>()
    var expectedDeletedEntryId = 0L
    val cleaningRepo = recordingRepo(deletedPaths) {
      if (expectedDeletedEntryId > 0L) {
        assertNull(queryCommitted { db.entryDao().getEntryWithDetails(expectedDeletedEntryId) })
      }
    }
    cleaningRepo.ensureInitialized()
    val moodId = cleaningRepo.observeActiveMoods().first().first().id

    val sharedBetweenEntries = "photos/shared_entries.jpg"
    val sharedWithMilestone = "photos/shared_milestone.jpg"
    val uniquePhoto = "photos/unique.jpg"
    val uniqueMemo = "voice_memos/unique.m4a"

    val firstEntryId = cleaningRepo.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "first",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(
        testPhoto(sharedBetweenEntries, 0),
        testPhoto(sharedWithMilestone, 1),
        testPhoto(uniquePhoto, 2),
      ),
      voiceMemos = listOf(
        EntryVoiceMemoEntity(entryId = 0L, relativePath = uniqueMemo, durationMs = 500L, createdAt = 1L),
      ),
    )

    val secondEntryId = cleaningRepo.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_795_300_001_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "second",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(testPhoto(sharedBetweenEntries, 0)),
    )

    val milestoneId = cleaningRepo.saveMilestone(
      MilestoneEntity(
        category = "EVENT",
        title = "Milestone",
        targetDate = "2026-12-31",
        iconKey = "star",
        coverPhotoPath = sharedWithMilestone,
      ),
    )

    expectedDeletedEntryId = firstEntryId
    cleaningRepo.deleteEntry(firstEntryId)
    assertEquals(setOf(uniquePhoto, uniqueMemo), deletedPaths.toSet())
    deletedPaths.clear()

    // Deleting the last entry referencing sharedBetweenEntries removes it post-commit
    expectedDeletedEntryId = secondEntryId
    cleaningRepo.deleteEntry(secondEntryId)
    assertEquals(listOf(sharedBetweenEntries), deletedPaths)
    deletedPaths.clear()

    // Deleting the milestone removes sharedWithMilestone now that no entry holds it
    expectedDeletedEntryId = 0L
    cleaningRepo.deleteMilestone(milestoneId)
    assertEquals(listOf(sharedWithMilestone), deletedPaths)
    deletedPaths.clear()

    cleaningRepo.deleteEntry(999_999L)
    assertTrue(deletedPaths.isEmpty())
  }

  @Test
  fun saveAndDeleteMilestone_cleanUpReplacedAndRemovedCoverPaths() = runTest {
    val deletedPaths = mutableListOf<String>()
    var targetMilestoneId = 0L
    var expectedCommittedCover: String? = null
    val cleaningRepo = recordingRepo(deletedPaths) {
      val committed = queryCommitted { db.milestoneDao().getById(targetMilestoneId) }
      assertEquals(expectedCommittedCover, committed?.coverPhotoPath)
    }
    cleaningRepo.ensureInitialized()
    val moodId = cleaningRepo.observeActiveMoods().first().first().id

    // Null cover creation and deletion still removes the milestone row cleanly
    val nullCoverId = cleaningRepo.saveMilestone(
      MilestoneEntity(
        category = "EVENT",
        title = "Null Cover",
        targetDate = "2026-12-31",
        iconKey = "star",
        coverPhotoPath = null,
      ),
    )
    cleaningRepo.deleteMilestone(nullCoverId)
    assertNull(db.milestoneDao().getById(nullCoverId))
    assertTrue(deletedPaths.isEmpty())

    val coverV1 = "photos/milestone_v1.jpg"
    val coverV2 = "photos/milestone_v2.jpg"
    val sharedCover = "photos/shared_cover.jpg"

    cleaningRepo.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "holds shared cover",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(testPhoto(sharedCover)),
    )

    targetMilestoneId = cleaningRepo.saveMilestone(
      MilestoneEntity(
        category = "EVENT",
        title = "Cover Test",
        targetDate = "2026-12-31",
        iconKey = "star",
        coverPhotoPath = sharedCover,
      ),
    )

    // Replacing a cover still referenced by an entry must not delete the file
    var latest = cleaningRepo.getAllMilestones().first { it.id == targetMilestoneId }
    cleaningRepo.saveMilestone(latest.copy(coverPhotoPath = coverV1))
    assertTrue(deletedPaths.isEmpty())

    // Saving identical cover triggers no deletion
    latest = cleaningRepo.getAllMilestones().first { it.id == targetMilestoneId }
    cleaningRepo.saveMilestone(latest.copy(title = "Cover Test Renamed"))
    assertTrue(deletedPaths.isEmpty())

    // Replacing unique cover deletes v1 post-commit
    latest = cleaningRepo.getAllMilestones().first { it.id == targetMilestoneId }
    expectedCommittedCover = coverV2
    cleaningRepo.saveMilestone(latest.copy(coverPhotoPath = coverV2))
    assertEquals(listOf(coverV1), deletedPaths)
    deletedPaths.clear()

    // Clearing cover to null deletes v2 post-commit
    latest = cleaningRepo.getAllMilestones().first { it.id == targetMilestoneId }
    expectedCommittedCover = null
    cleaningRepo.saveMilestone(latest.copy(coverPhotoPath = null))
    assertEquals(listOf(coverV2), deletedPaths)
    deletedPaths.clear()

    // Deleting milestone deletes unique cover; nonexistent id is a no-op
    val uniqueMilestoneId = cleaningRepo.saveMilestone(
      MilestoneEntity(
        category = "EVENT",
        title = "Delete With Cover",
        targetDate = "2026-12-31",
        iconKey = "star",
        coverPhotoPath = "photos/milestone_final.jpg",
      ),
    )
    targetMilestoneId = uniqueMilestoneId
    expectedCommittedCover = null
    cleaningRepo.deleteMilestone(uniqueMilestoneId)
    assertEquals(listOf("photos/milestone_final.jpg"), deletedPaths)
    assertNull(db.milestoneDao().getById(uniqueMilestoneId))
    deletedPaths.clear()

    cleaningRepo.deleteMilestone(999_999L)
    assertTrue(deletedPaths.isEmpty())
  }

  @Test
  fun saveEntry_rollbackAfterChildMutationDoesNotDeleteMedia() = runTest {
    val deletedPaths = mutableListOf<String>()
    repository.ensureInitialized()
    val moodId = repository.observeActiveMoods().first().first().id

    val safePhoto = "photos/rollback_safe.jpg"
    val entryId = repository.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "valid",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(testPhoto(safePhoto)),
    )

    // Fails after replaceEntryChildren deleted the photo row, forcing transaction rollback
    val failingRepo = recordingRepo(
      deletedPaths = deletedPaths,
      mediaReferenceLookup = MediaReferenceLookup {
        throw SQLiteConstraintException("simulated failure after child mutation")
      },
    )
    val failure = runCatching {
      failingRepo.saveEntry(
        entryId = entryId,
        moodId = moodId,
        timestampUtc = 1_795_300_000_000L,
        logicalDate = LocalDate.of(2026, 11, 22),
        noteTitle = "should rollback",
        noteText = "",
        isFavorite = false,
        activityIds = emptySet(),
        photos = emptyList(),
      )
    }.exceptionOrNull()

    assertTrue("Expected SQLiteConstraintException, got $failure", failure is SQLiteConstraintException)
    assertTrue(deletedPaths.isEmpty())
    val restored = repository.getEntryWithDetails(entryId)!!
    assertEquals("valid", restored.entry.noteTitle)
    assertEquals(listOf(safePhoto), restored.photos.map { it.relativePath })
  }

  @Test
  fun saveEntry_canceledCallerAfterCommitStillDeletesOrphanedMedia() = runTest {
    val deletedPaths = mutableListOf<String>()
    repository.ensureInitialized()
    val moodId = repository.observeActiveMoods().first().first().id

    val removedPhoto = "photos/canceled_removed.jpg"
    val entryId = repository.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "before cancel",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      photos = listOf(testPhoto(removedPhoto)),
    )

    lateinit var callerJob: Job
    val repoWithMidTxCancel = recordingRepo(
      deletedPaths = deletedPaths,
      mediaReferenceLookup = MediaReferenceLookup { _ ->
        callerJob.cancel()
        emptySet()
      },
    )

    callerJob = launch {
      repoWithMidTxCancel.saveEntry(
        entryId = entryId,
        moodId = moodId,
        timestampUtc = 1_795_300_000_000L,
        logicalDate = LocalDate.of(2026, 11, 22),
        noteTitle = "updated while canceled",
        noteText = "",
        isFavorite = false,
        activityIds = emptySet(),
        photos = emptyList(),
      )
    }
    callerJob.join()

    assertTrue(callerJob.isCancelled)
    assertEquals(listOf(removedPhoto), deletedPaths)
    val committed = repository.getEntryWithDetails(entryId)!!
    assertEquals("updated while canceled", committed.entry.noteTitle)
    assertTrue(committed.photos.isEmpty())
  }

  @Test
  fun mutateWithMediaCleanup_rejectsNestedTransaction() = runTest {
    repository.ensureInitialized()
    val moodId = repository.observeActiveMoods().first().first().id

    val failure = runCatching {
      db.withTransaction {
        repository.saveEntry(
          entryId = null,
          moodId = moodId,
          timestampUtc = 1_795_300_000_000L,
          logicalDate = LocalDate.of(2026, 11, 22),
          noteTitle = "nested",
          noteText = "",
          isFavorite = false,
          activityIds = emptySet(),
        )
      }
    }.exceptionOrNull()

    assertTrue("Expected IllegalStateException, got $failure", failure is IllegalStateException)
    assertTrue(repository.observeAllEntries().first().none { it.entry.noteTitle == "nested" })
  }

  @Test
  fun mediaStorageHelper_deleteRelativeFile_enforcesPathValidationAndDeletesRealFiles() {
    val sandbox = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "media_del_${System.nanoTime()}")
    val root = File(sandbox, "files")
    val photosDir = File(root, "photos").apply { mkdirs() }
    val emptySubdir = File(photosDir, "subdir").apply { mkdirs() }
    val protectedDb = File(sandbox, "databases/moodyou.db").apply {
      parentFile!!.mkdirs()
      writeBytes(byteArrayOf(4, 5, 6))
    }
    val inRootNonMedia = File(root, "databases/moodyou.db").apply {
      parentFile!!.mkdirs()
      writeBytes(byteArrayOf(7, 8, 9))
    }
    try {
      val validFile = File(photosDir, "sample.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }

      // Precondition: traversal strings actually resolve to real files on disk
      assertEquals(protectedDb.canonicalFile, File(root, "../databases/moodyou.db").canonicalFile)
      assertEquals(protectedDb.canonicalFile, File(root, "photos/../../databases/moodyou.db").canonicalFile)
      assertEquals(inRootNonMedia.canonicalFile, File(root, "photos/../databases/moodyou.db").canonicalFile)

      assertTrue(MediaStorageHelper.deleteRelativeFile(root, "photos/sample.jpg"))
      assertFalse(validFile.exists())
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "photos/missing.jpg"))
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, ""))
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "photos"))
      assertTrue(photosDir.exists())
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "photos/subdir"))
      assertTrue(emptySubdir.exists())
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "../databases/moodyou.db"))
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "photos/../../databases/moodyou.db"))
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "photos/../databases/moodyou.db"))
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "databases/moodyou.db"))
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, protectedDb.absolutePath))
      assertTrue(protectedDb.exists() && inRootNonMedia.exists())
    } finally {
      sandbox.deleteRecursively()
    }
  }

  @Test
  fun mediaStorageHelper_deleteRelativeFile_rejectsSymlinks() {
    val root = File(ApplicationProvider.getApplicationContext<Context>().cacheDir, "media_sym_${System.nanoTime()}")
    val photosDir = File(root, "photos").apply { mkdirs() }
    val outsideTarget = File(root, "outside_secret.txt").apply { writeText("keep") }
    val insideReal = File(photosDir, "real.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
    val outsideLink = File(photosDir, "evil_link.jpg")
    val insideLink = File(photosDir, "alias_link.jpg")
    try {
      try {
        Os.symlink(outsideTarget.absolutePath, outsideLink.absolutePath)
        Os.symlink(insideReal.absolutePath, insideLink.absolutePath)
      } catch (e: ErrnoException) {
        assumeNoException("Symlink creation is unsupported on this filesystem", e)
      }

      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "photos/evil_link.jpg"))
      assertTrue(outsideTarget.exists())
      assertFalse(MediaStorageHelper.deleteRelativeFile(root, "photos/alias_link.jpg"))
      assertTrue(insideReal.exists())
    } finally {
      root.deleteRecursively()
    }
  }

  private suspend fun assertConstraintViolation(
    label: String,
    expectedMessageFragment: String = "UNIQUE constraint failed",
    block: suspend () -> Unit,
  ) {
    try {
      block()
    } catch (c: CancellationException) {
      throw c
    } catch (e: SQLiteConstraintException) {
      assertTrue(
        "$label: expected '$expectedMessageFragment', got ${e.message}",
        e.message.orEmpty().contains(expectedMessageFragment),
      )
      return
    } catch (t: Throwable) {
      throw AssertionError("$label: expected SQLiteConstraintException", t)
    }
    fail("$label: expected SQLiteConstraintException but no exception was thrown")
  }

  private suspend fun saveSampleEntry(
    entryId: Long? = null,
    moodId: Long,
    title: String,
    activityIds: Set<Long> = emptySet(),
    scaleValues: Map<Long, Int> = emptyMap(),
    photos: List<EntryPhotoEntity> = emptyList(),
    voiceMemos: List<EntryVoiceMemoEntity> = emptyList(),
  ): Long = repository.saveEntry(
    entryId = entryId,
    moodId = moodId,
    timestampUtc = 1_795_300_000_000L,
    logicalDate = LocalDate.of(2026, 11, 22),
    noteTitle = title,
    noteText = "body",
    isFavorite = false,
    activityIds = activityIds,
    scaleValues = scaleValues,
    photos = photos,
    voiceMemos = voiceMemos,
  )

  @Test
  fun insertDuplicatePrimaryKey_abortsAndPreservesExistingChildRows() = runTest {
    repository.ensureInitialized()
    val moodGroup = checkNotNull(db.moodDao().getMoodGroups().firstOrNull()) { "seed moodGroups missing" }
    val mood = checkNotNull(db.moodDao().getAllMoods().firstOrNull()) { "seed moods missing" }
    val activityGroup = checkNotNull(db.activityDao().getAllGroups().firstOrNull()) { "seed activityGroups missing" }
    val activity = checkNotNull(db.activityDao().getAllActivities().firstOrNull()) { "seed activities missing" }
    val scale = checkNotNull(repository.observeActiveScales().first().firstOrNull()) { "seed scales missing" }
    val template = checkNotNull(repository.observeWritingTemplates().first().firstOrNull()) { "seed templates missing" }
    val keepPhoto = "photos/keep_on_conflict.jpg"
    val keepMemo = "voice_memos/keep_on_conflict.m4a"

    val goalId = repository.addGoal(activity.id, "goal_keep", "DAILY", 1)
    val milestoneId = repository.saveMilestone(
      MilestoneEntity(category = "EVENT", title = "milestone_keep", targetDate = "2026-12-31", iconKey = "star"),
    )
    val goal = repository.observeActiveGoals().first().single { it.id == goalId }
    val milestone = checkNotNull(db.milestoneDao().getById(milestoneId)) { "milestone missing" }
    val reminder = checkNotNull(db.reminderDao().getAllReminders().firstOrNull()) { "seed reminders missing" }

    val entryId = saveSampleEntry(
      moodId = mood.id,
      title = "original title",
      activityIds = setOf(activity.id),
      scaleValues = mapOf(scale.id to 4),
      photos = listOf(testPhoto(keepPhoto)),
      voiceMemos = listOf(
        EntryVoiceMemoEntity(entryId = 0L, relativePath = keepMemo, durationMs = 500L, createdAt = 1L),
      ),
    )
    val seeded = requireNotNull(repository.getEntryWithDetails(entryId)) { "entry $entryId missing" }

    // Editing via saveEntry passing existing-ID child entities succeeds without PK conflict
    saveSampleEntry(
      entryId = entryId,
      moodId = mood.id,
      title = "original title",
      activityIds = setOf(activity.id),
      scaleValues = mapOf(scale.id to 4),
      photos = seeded.photos,
      voiceMemos = seeded.voiceMemos,
    )
    val original = requireNotNull(repository.getEntryWithDetails(entryId)) { "entry $entryId missing after edit" }

    assertConstraintViolation("entry") { db.entryDao().insertEntry(original.entry.copy(noteTitle = "replaced")) }
    assertConstraintViolation("photo") { db.entryDao().insertPhotos(listOf(original.photos.single())) }
    assertConstraintViolation("voiceMemo") { db.entryDao().insertVoiceMemos(listOf(original.voiceMemos.single())) }
    assertConstraintViolation("moodGroup") { db.moodDao().insertMoodGroups(listOf(moodGroup.copy(defaultKey = "hijacked"))) }
    assertConstraintViolation("mood") { db.moodDao().insertMood(mood.copy(name = "replaced mood")) }
    assertConstraintViolation("activityGroup") { db.activityDao().insertGroup(activityGroup.copy(name = "replaced")) }
    assertConstraintViolation("activity") { db.activityDao().insertActivity(activity.copy(name = "replaced")) }
    assertConstraintViolation("scale") { db.scaleDao().insertScale(scale.copy(name = "replaced scale")) }
    assertConstraintViolation("template") { db.writingTemplateDao().insertTemplate(template.copy(title = "replaced")) }
    assertConstraintViolation("goal") { db.goalDao().insertGoal(goal.copy(title = "replaced goal")) }
    assertConstraintViolation("milestone") { db.milestoneDao().insert(milestone.copy(title = "replaced")) }
    assertConstraintViolation("reminder") { db.reminderDao().insertReminder(reminder.copy(message = "replaced")) }

    val preserved = requireNotNull(repository.getEntryWithDetails(entryId)) { "entry $entryId missing after conflicts" }
    assertEquals("original title", preserved.entry.noteTitle)
    assertEquals(listOf(keepPhoto), preserved.photos.map { it.relativePath })
    assertEquals(listOf(keepMemo), preserved.voiceMemos.map { it.relativePath })
    assertEquals(listOf(activity.id), preserved.activities.map { it.id })
    val preservedScale = preserved.scaleValues.single()
    assertEquals(scale.id, preservedScale.scaleId)
    assertEquals(4, preservedScale.value)

    assertEquals(moodGroup.defaultKey, db.moodDao().getMoodGroups().single { it.id == moodGroup.id }.defaultKey)
    assertEquals(mood.name, db.moodDao().getAllMoods().single { it.id == mood.id }.name)
    assertEquals(activityGroup.name, db.activityDao().getAllGroups().single { it.id == activityGroup.id }.name)
    assertEquals(activity.name, db.activityDao().getAllActivities().single { it.id == activity.id }.name)
    assertEquals(scale.name, repository.observeActiveScales().first().single { it.id == scale.id }.name)
    assertEquals(template.title, repository.observeWritingTemplates().first().single { it.id == template.id }.title)
    assertEquals(goal.title, repository.observeActiveGoals().first().single { it.id == goal.id }.title)
    assertEquals(milestone.title, checkNotNull(db.milestoneDao().getById(milestone.id)).title)
    assertEquals(reminder.message, checkNotNull(db.reminderDao().getReminderById(reminder.id)).message)
  }

  @Test
  fun insertBatchConflictAndCompositeKey_abortAtomically() = runTest {
    repository.ensureInitialized()
    val mood = checkNotNull(db.moodDao().getAllMoods().firstOrNull()) { "seed moods missing" }
    val scale = checkNotNull(repository.observeActiveScales().first().firstOrNull()) { "seed scales missing" }

    val entryId = saveSampleEntry(moodId = mood.id, title = "existing", scaleValues = mapOf(scale.id to 5))
    val existing = requireNotNull(repository.getEntryWithDetails(entryId)) { "entry $entryId missing" }

    // Composite primary key (entry_id, scale_id) conflict aborts and keeps existing value
    assertConstraintViolation("composite scale value") {
      db.entryDao().insertScaleValues(listOf(existing.scaleValues.single().copy(value = 1)))
    }
    val intactScale = requireNotNull(repository.getEntryWithDetails(entryId)).scaleValues.single()
    assertEquals(scale.id, intactScale.scaleId)
    assertEquals(5, intactScale.value)

    // Unwrapped Room @Insert(List) rolls back the new row on its own transaction boundary
    assertConstraintViolation("unwrapped batch insertEntries") {
      db.entryDao().insertEntries(listOf(existing.entry.copy(id = 0L, noteTitle = "batch_new"), existing.entry))
    }
    assertTrue(repository.observeAllEntries().first().none { it.entry.noteTitle == "batch_new" })

    // Wrapped withTransaction also rolls back atomically
    assertConstraintViolation("transactional batch insertEntries") {
      db.withTransaction {
        db.entryDao().insertEntries(listOf(existing.entry.copy(id = 0L, noteTitle = "batch_new"), existing.entry))
      }
    }
    val allEntries = repository.observeAllEntries().first()
    assertEquals(1, allEntries.size)
    assertEquals("existing", allEntries.single().entry.noteTitle)
  }

  @Test
  fun ensureSeeded_doesNotResurrectDeletedDefaultsAfterCacheReset() = runTest {
    DefaultSeedData.clearCacheForTest()
    repository.ensureInitialized()

    assertEquals(
      DefaultSeedData.CURRENT_SEED_VERSION,
      db.appMetadataDao().getValue(DefaultSeedData.KEY_INITIAL_SEED_VERSION),
    )
    assertTrue(repository.observeWritingTemplates().first().isNotEmpty())
    assertTrue(db.scaleDao().getScaleCount() > 0)
    assertTrue(db.reminderDao().getAllReminders().isNotEmpty())

    db.writingTemplateDao().clearTemplates()
    db.scaleDao().clearScales()
    db.reminderDao().clearReminders()

    // Simulate process restart clearing the in-memory seed cache
    DefaultSeedData.clearCacheForTest()
    DefaultSeedData.ensureSeeded(db)

    assertTrue(repository.observeWritingTemplates().first().isEmpty())
    assertEquals(0, db.scaleDao().getScaleCount())
    assertTrue(db.reminderDao().getAllReminders().isEmpty())
  }

  @Test
  fun ensureSeeded_restoresCoreMoodsWithoutResurrectingOptionalDefaults() = runTest {
    DefaultSeedData.clearCacheForTest()
    DefaultSeedData.ensureSeeded(db)
    db.writingTemplateDao().clearTemplates()
    db.scaleDao().clearScales()
    db.reminderDao().clearReminders()
    db.moodDao().clearMoods()
    db.moodDao().clearMoodGroups()

    // Simulate process restart with marker present but core mood rows missing
    DefaultSeedData.clearCacheForTest()
    DefaultSeedData.ensureSeeded(db)

    assertEquals(DefaultSeedData.defaultMoods().size, db.moodDao().getMoodCount())
    assertEquals(DefaultSeedData.defaultMoodGroups().size, db.moodDao().getMoodGroups().size)
    assertTrue(repository.observeWritingTemplates().first().isEmpty())
    assertEquals(0, db.scaleDao().getScaleCount())
    assertTrue(db.reminderDao().getAllReminders().isEmpty())
  }

  @Test
  fun backupRestore_preservesEmptyTemplatesScalesAndRemindersAcrossRestart() = runTest {
    DefaultSeedData.clearCacheForTest()
    repository.ensureInitialized()
    val seededMood = checkNotNull(db.moodDao().getAllMoods().firstOrNull())
    val savedEntryId = saveSampleEntry(moodId = seededMood.id, title = "pre_restore_entry")
    db.writingTemplateDao().clearTemplates()
    db.scaleDao().clearScales()
    db.reminderDao().clearReminders()

    val backupManager = BackupManager(db, prefsRepo)
    val currentPayload = backupManager.createBackupPayload()
    assertEquals(BackupManager.CURRENT_BACKUP_SCHEMA_VERSION, currentPayload.schemaVersion)
    assertTrue(currentPayload.writingTemplates.isEmpty())
    assertTrue(currentPayload.scales.isEmpty())
    assertTrue(currentPayload.reminders.isEmpty())

    backupManager.restorePayload(currentPayload)
    DefaultSeedData.clearCacheForTest()
    DefaultSeedData.ensureSeeded(db)

    assertEquals(
      DefaultSeedData.CURRENT_SEED_VERSION,
      db.appMetadataDao().getValue(DefaultSeedData.KEY_INITIAL_SEED_VERSION),
    )
    assertTrue(repository.observeWritingTemplates().first().isEmpty())
    assertEquals(0, db.scaleDao().getScaleCount())
    assertTrue(db.reminderDao().getAllReminders().isEmpty())

    // Failed restore rolls back transaction and leaves existing data + app_metadata untouched
    val invalidFkPayload = currentPayload.copy(
      entries = listOf(currentPayload.entries.single().copy(moodId = 999_999L)),
    )
    assertConstraintViolation("invalid restore FK", expectedMessageFragment = "FOREIGN KEY constraint failed") {
      backupManager.restorePayload(invalidFkPayload)
    }
    assertEquals(
      "pre_restore_entry",
      requireNotNull(repository.getEntryWithDetails(savedEntryId)).entry.noteTitle,
    )
    assertEquals(
      DefaultSeedData.CURRENT_SEED_VERSION,
      db.appMetadataDao().getValue(DefaultSeedData.KEY_INITIAL_SEED_VERSION),
    )

    // Legacy v1 backups predate writing_templates and scales, so empty lists fall back to starter defaults
    backupManager.restorePayload(currentPayload.copy(schemaVersion = 1, writingTemplates = emptyList()))
    DefaultSeedData.clearCacheForTest()
    DefaultSeedData.ensureSeeded(db)

    assertEquals(
      DefaultSeedData.defaultWritingTemplates().size,
      repository.observeWritingTemplates().first().size,
    )
    assertEquals(1, db.scaleDao().getScaleCount())
    assertTrue(db.reminderDao().getAllReminders().isEmpty())
  }

  @Test
  fun ensureSeeded_concurrentCallsSeedOnceWithoutConstraintErrors() = runTest {
    DefaultSeedData.clearCacheForTest()
    withContext(Dispatchers.Default) {
      List(16) { async { DefaultSeedData.ensureSeeded(db) } }.awaitAll()
    }

    assertEquals(DefaultSeedData.defaultMoodGroups().size, db.moodDao().getMoodGroups().size)
    assertEquals(DefaultSeedData.defaultMoods().size, db.moodDao().getMoodCount())
    assertEquals(6, db.activityDao().getGroupCount())
    assertEquals(1, db.reminderDao().getCount())
    assertEquals(1, db.scaleDao().getScaleCount())
    assertEquals(DefaultSeedData.defaultWritingTemplates().size, db.writingTemplateDao().getCount())
    assertEquals(
      DefaultSeedData.CURRENT_SEED_VERSION,
      db.appMetadataDao().getValue(DefaultSeedData.KEY_INITIAL_SEED_VERSION),
    )
  }

  @Test
  fun migration3To4_marksPopulatedDatabaseAndLeavesEmptyDatabaseUnmarked() = runTest {
    // Preliminary SQL check; full MigrationTestHelper TableInfo schema validation follows in H-8
    val rawDb = db.openHelper.writableDatabase
    rawDb.execSQL("DROP TABLE `app_metadata`")
    MoodYouDatabase.MIGRATION_3_4.migrate(rawDb)
    assertNull(db.appMetadataDao().getValue(DefaultSeedData.KEY_INITIAL_SEED_VERSION))

    DefaultSeedData.clearCacheForTest()
    DefaultSeedData.ensureSeeded(db)
    db.writingTemplateDao().clearTemplates()
    db.scaleDao().clearScales()
    db.reminderDao().clearReminders()

    rawDb.execSQL("DROP TABLE `app_metadata`")
    MoodYouDatabase.MIGRATION_3_4.migrate(rawDb)
    assertEquals(
      DefaultSeedData.CURRENT_SEED_VERSION,
      db.appMetadataDao().getValue(DefaultSeedData.KEY_INITIAL_SEED_VERSION),
    )

    DefaultSeedData.clearCacheForTest()
    DefaultSeedData.ensureSeeded(db)
    assertTrue(repository.observeWritingTemplates().first().isEmpty())
    assertEquals(0, db.scaleDao().getScaleCount())
    assertTrue(db.reminderDao().getAllReminders().isEmpty())
  }

  @Test
  fun backupManager_exportEncryptedStreamWithMediaRoundTripsAndCleansWorkDir() = runTest {
    repository.ensureInitialized()
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testRoot = File(context.cacheDir, "h9_backup_rt_${System.nanoTime()}").apply { mkdirs() }
    val filesDir = File(testRoot, "files").apply { mkdirs() }
    val workDir = File(testRoot, "backup_work").apply { mkdirs() }
    try {
      val moodId = repository.observeActiveMoods().first().first().id
      val entryId = repository.saveEntry(
        entryId = null,
        moodId = moodId,
        timestampUtc = 1_795_400_000_000L,
        logicalDate = LocalDate.of(2026, 11, 23),
        noteTitle = "メディア付き",
        noteText = "写真あり",
        isFavorite = false,
        activityIds = emptySet(),
      )
      val photoBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 1, 2, 3, 4, 5)
      val photoFile = File(filesDir, "photos/test_pic.jpg").apply {
        parentFile?.mkdirs()
        writeBytes(photoBytes)
      }
      db.entryDao().insertPhotos(
        listOf(
          EntryPhotoEntity(
            entryId = entryId,
            relativePath = "photos/test_pic.jpg",
            width = 10,
            height = 10,
            sortOrder = 0,
            createdAt = 1L,
          )
        )
      )

      val backupManager = BackupManager(
        db,
        prefsRepo,
        BackupStorageConfig(filesDir = filesDir, workDir = workDir),
      )
      val encFile = File(testRoot, "backup.moodyou.enc")
      val pass = "media-roundtrip-pass".toCharArray()
      encFile.outputStream().use { out ->
        backupManager.exportArchiveToStream(out, pass)
      }
      assertTrue(backupManager.isEncryptedBackup(encFile))

      repository.deleteEntry(entryId)
      photoFile.delete()
      assertTrue(repository.observeAllEntries().first().isEmpty())
      assertFalse(photoFile.exists())

      // Wrong passphrase leaves no decrypted temp files in workDir
      assertThrows(InvalidPassphraseException::class.java) {
        runBlocking { backupManager.importFromFile(encFile, "wrong-pass".toCharArray()) }
      }
      assertTrue(workDir.listFiles().isNullOrEmpty())

      // Oversized archive limit on importFromStream rejects cleanly and leaves no spooled file
      assertThrows(ArchiveLimitExceededException::class.java) {
        runBlocking {
          encFile.inputStream().use { input ->
            backupManager.importFromStream(
              inputStream = input,
              passphrase = pass,
              limits = ArchiveLimits(maxArchiveBytes = 64L),
            )
          }
        }
      }
      assertTrue(workDir.listFiles().isNullOrEmpty())

      // Valid restore recovers DB entry and media file and empties workDir
      val summary = backupManager.importFromFile(encFile, pass)
      assertEquals(1, summary.entryCount)
      assertTrue(photoFile.isFile)
      assertTrue(photoBytes.contentEquals(photoFile.readBytes()))
      assertTrue(workDir.listFiles().isNullOrEmpty())
    } finally {
      testRoot.deleteRecursively()
    }
  }

  @Test
  fun daylioMergeImport_failedTransactionPreservesStagingForRetryThenCleansUp() = runTest {
    repository.ensureInitialized()
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testRoot = File(context.cacheDir, "h9_daylio_retry_${System.nanoTime()}").apply { mkdirs() }
    val stagingRoot = File(testRoot, "staging").apply { mkdirs() }
    val filesDir = File(testRoot, "files").apply { mkdirs() }
    try {
      val daylioJson = """
        {
          "version": 15,
          "customMoods": [{"id": 1, "custom_name": "最高", "mood_group_id": 1}],
          "tags": [],
          "assets": [{"id": 42, "checksum": "photo_42", "type": 1, "createdAt": 1700000000000}],
          "dayEntries": [{
            "id": 900,
            "minute": 30, "hour": 9, "day": 15, "month": 10, "year": 2026,
            "datetime": 0, "mood": 1, "note_title": "Daylio", "note": "retry test",
            "tags": [], "assets": [42], "isFavorite": false
          }]
        }
      """.trimIndent().toByteArray(Charsets.UTF_8)
      val photoBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x10, 0x20, 0x30)
      val zipBytes = ByteArrayOutputStream().use { baos ->
        ZipOutputStream(baos).use { zos ->
          zos.putNextEntry(ZipEntry("backup.daylio"))
          zos.write(daylioJson)
          zos.closeEntry()
          zos.putNextEntry(ZipEntry("assets/photos/photo_42.jpg"))
          zos.write(photoBytes)
          zos.closeEntry()
        }
        baos.toByteArray()
      }

      val existing = DaylioExistingData(
        entries = repository.observeAllEntries().first(),
        moods = repository.observeAllMoods().first(),
        activities = repository.observeAllActivities().first(),
      )
      val preview = DaylioImporter.previewImportFromStream(
        ByteArrayInputStream(zipBytes),
        existing,
        DaylioPreviewConfig(stagingRoot = stagingRoot),
      )
      assertEquals(1, preview.photoCount)

      val rawDb = db.openHelper.writableDatabase
      rawDb.execSQL(
        "CREATE TRIGGER fail_daylio_retry AFTER INSERT ON entry_photos BEGIN SELECT RAISE(ABORT, 'simulated photo failure'); END;"
      )
      try {
        assertThrows(SQLiteException::class.java) {
          runBlocking { DaylioImporter.executeMergeImport(preview, db, filesDir) }
        }
      } finally {
        rawDb.execSQL("DROP TRIGGER IF EXISTS fail_daylio_retry")
      }

      // Physical photo copy must be rolled back (zero orphaned files) and DB entries unchanged while staged photos stay intact for retry
      assertTrue(File(filesDir, "photos").listFiles().isNullOrEmpty())
      assertTrue(repository.observeAllEntries().first().isEmpty())
      assertTrue(preview.stagingDir?.isDirectory == true)

      val retryResult = DaylioImporter.executeMergeImport(preview, db, filesDir)
      assertEquals(1, retryResult.importedEntries)
      assertEquals(1, retryResult.importedPhotos)
      assertEquals(0, retryResult.missingPhotos)
      val copiedPhotos = File(filesDir, "photos").listFiles().orEmpty()
      assertEquals(1, copiedPhotos.size)
      assertTrue(photoBytes.contentEquals(copiedPhotos.single().readBytes()))
      assertFalse(stagingRoot.listFiles().orEmpty().any { it.name.startsWith("daylio_import_") })

      // Consumed preview must reject duplicate execution
      assertThrows(IllegalStateException::class.java) {
        runBlocking { DaylioImporter.executeMergeImport(preview, db, filesDir) }
      }
    } finally {
      testRoot.deleteRecursively()
    }
  }

  @Test
  fun daylioMergeImport_concurrentCallAndMidImportCloseAreSafe() = runTest {
    repository.ensureInitialized()
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testRoot = File(context.cacheDir, "h9_daylio_cas_${System.nanoTime()}").apply { mkdirs() }
    val stagingRoot = File(testRoot, "staging").apply { mkdirs() }
    val filesDir = File(testRoot, "files").apply { mkdirs() }
    try {
      val daylioJson = """
        {
          "version": 15,
          "customMoods": [{"id": 1, "custom_name": "最高", "mood_group_id": 1}],
          "tags": [],
          "assets": [{"id": 77, "checksum": "photo_77", "type": 1, "createdAt": 1700000000000}],
          "dayEntries": [{
            "id": 901,
            "minute": 15, "hour": 10, "day": 16, "month": 10, "year": 2026,
            "datetime": 0, "mood": 1, "note_title": "CAS", "note": "cas test",
            "tags": [], "assets": [77], "isFavorite": false
          }]
        }
      """.trimIndent().toByteArray(Charsets.UTF_8)
      val photoBytes = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0x42, 0x43)
      val zipBytes = ByteArrayOutputStream().use { baos ->
        ZipOutputStream(baos).use { zos ->
          zos.putNextEntry(ZipEntry("backup.daylio"))
          zos.write(daylioJson)
          zos.closeEntry()
          zos.putNextEntry(ZipEntry("assets/photos/photo_77.jpg"))
          zos.write(photoBytes)
          zos.closeEntry()
        }
        baos.toByteArray()
      }

      val existing = DaylioExistingData(
        entries = repository.observeAllEntries().first(),
        moods = repository.observeAllMoods().first(),
        activities = repository.observeAllActivities().first(),
      )
      val preview = DaylioImporter.previewImportFromStream(
        ByteArrayInputStream(zipBytes),
        existing,
        DaylioPreviewConfig(stagingRoot = stagingRoot),
      )

      // Test (a): concurrent executeMergeImport on the same preview executes once and rejects duplicate
      val outcomes = withContext(Dispatchers.Default) {
        val d1 = async { runCatching { DaylioImporter.executeMergeImport(preview, db, filesDir) } }
        val d2 = async { runCatching { DaylioImporter.executeMergeImport(preview, db, filesDir) } }
        listOf(d1.await(), d2.await())
      }

      val successes = outcomes.mapNotNull { it.getOrNull() }
      val failures = outcomes.mapNotNull { it.exceptionOrNull() }
      assertEquals(1, successes.size)
      assertEquals(1, failures.size)
      assertTrue(failures.single() is IllegalStateException)
      assertEquals(1, successes.single().importedEntries)
      assertEquals(1, successes.single().importedPhotos)
      assertEquals(0, successes.single().missingPhotos)
      assertEquals(1, repository.observeAllEntries().first().size)
      assertFalse(stagingRoot.listFiles().orEmpty().any { it.name.startsWith("daylio_import_") })
      val consumedErr = runCatching {
        DaylioImporter.executeMergeImport(preview, db, filesDir)
      }.exceptionOrNull()
      assertTrue(consumedErr is IllegalStateException)
      assertTrue(consumedErr?.message?.contains("取り込み済み") == true)

      // Test (b): calling preview.close() while RUNNING defers deletion until finishImport(committed = false)
      val preview2 = DaylioImporter.previewImportFromStream(
        ByteArrayInputStream(zipBytes),
        existing,
        DaylioPreviewConfig(stagingRoot = stagingRoot),
      )
      preview2.beginImportOrThrow()
      preview2.close()
      assertTrue(preview2.stagingDir?.isDirectory == true)
      preview2.finishImport(committed = false)
      assertFalse(stagingRoot.listFiles().orEmpty().any { it.name.startsWith("daylio_import_") })

      // Test (c): CLOSED preview (via close() while IDLE) rejects execution cleanly
      val preview3 = DaylioImporter.previewImportFromStream(
        ByteArrayInputStream(zipBytes),
        existing,
        DaylioPreviewConfig(stagingRoot = stagingRoot),
      )
      preview3.close()
      val closedErr = runCatching {
        DaylioImporter.executeMergeImport(preview3, db, filesDir)
      }.exceptionOrNull()
      assertTrue(closedErr is IllegalStateException)
      assertTrue(closedErr?.message?.contains("破棄") == true)
    } finally {
      testRoot.deleteRecursively()
    }
  }

  @Test
  fun backupManager_exactMaxTotalBytesIncompressibleExportsAndImports() = runTest {
    repository.ensureInitialized()
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testRoot = File(context.cacheDir, "h9_boundary_${System.nanoTime()}").apply { mkdirs() }
    val filesDir = File(testRoot, "files").apply { mkdirs() }
    val workDir = File(testRoot, "backup_work").apply { mkdirs() }
    try {
      val moodId = repository.observeActiveMoods().first().first().id
      val entryId = repository.saveEntry(
        entryId = null,
        moodId = moodId,
        timestampUtc = 1_795_450_000_000L,
        logicalDate = LocalDate.of(2026, 11, 24),
        noteTitle = "境界テスト",
        noteText = "圧縮しにくい写真データ",
        isFavorite = false,
        activityIds = emptySet(),
      )
      db.entryDao().insertPhotos(
        listOf(
          EntryPhotoEntity(
            entryId = entryId,
            relativePath = "photos/random_exact.jpg",
            width = 100,
            height = 100,
            sortOrder = 0,
            createdAt = 1L,
          )
        )
      )

      // Measure exact backup.json byte size (filesDir = null exports metadata JSON only)
      val jsonZip = ByteArrayOutputStream().also { BackupManager(db, prefsRepo).exportArchiveToStream(it) }.toByteArray()
      val exactJsonBytes = java.util.zip.ZipInputStream(ByteArrayInputStream(jsonZip)).use { zis ->
        checkNotNull(zis.nextEntry)
        zis.readBytes().size.toLong()
      }

      val maxTotal = 128 * 1024L
      val tightJsonMax = 32 * 1024L
      assertTrue(exactJsonBytes < tightJsonMax)
      val exactPhotoSize = (maxTotal - exactJsonBytes).toInt()
      assertTrue(exactPhotoSize > 64 * 1024)
      val incompressiblePhoto = ByteArray(exactPhotoSize).also { SecureRandom().nextBytes(it) }
      val photoFile = File(filesDir, "photos/random_exact.jpg").apply {
        parentFile?.mkdirs()
        writeBytes(incompressiblePhoto)
      }

      val tightLimits = ArchiveLimits(
        maxArchiveBytes = 148 * 1024L,
        maxEntries = 10,
        maxJsonBytes = tightJsonMax,
        maxSingleMediaBytes = exactPhotoSize.toLong(),
        maxTotalBytes = maxTotal,
      )
      val backupManager = BackupManager(
        db,
        prefsRepo,
        BackupStorageConfig(
          filesDir = filesDir,
          workDir = workDir,
          importLimits = tightLimits,
          exportLimits = tightLimits,
        ),
      )
      val encFile = File(testRoot, "tight.moodyou.enc")
      val pass = "tight-limits-pass".toCharArray()
      encFile.outputStream().use { out ->
        backupManager.exportArchiveToStream(out, pass)
      }
      assertTrue(encFile.length() <= tightLimits.maxArchiveBytes)

      repository.deleteEntry(entryId)
      photoFile.delete()
      val summary = encFile.inputStream().use { input ->
        backupManager.importFromStream(input, pass, tightLimits)
      }
      assertEquals(1, summary.entryCount)
      assertTrue(incompressiblePhoto.contentEquals(photoFile.readBytes()))
    } finally {
      testRoot.deleteRecursively()
    }
  }

  @Test
  fun narrowWidgetQueries_returnActivityDatesAndOnThisDayEntries() = runTest {
    repository.ensureInitialized()
    val moodId = checkNotNull(db.moodDao().getAllMoods().firstOrNull()).id
    val (tagged, other) = db.activityDao().getAllActivities().take(2).map { it.id }
    suspend fun save(date: LocalDate, activities: Set<Long>) = repository.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_790_000_000_000L,
      logicalDate = date,
      noteTitle = date.toString(),
      noteText = "",
      isFavorite = false,
      activityIds = activities,
    )
    save(LocalDate.of(2024, 2, 29), setOf(tagged, other))
    save(LocalDate.of(2025, 2, 28), setOf(tagged))
    save(LocalDate.of(2025, 2, 28), setOf(tagged))
    save(LocalDate.of(2025, 2, 28), setOf(other))
    save(LocalDate.of(2025, 3, 1), emptySet())

    // One date per tagged entry, so two entries on the same day count twice toward a goal.
    assertEquals(
      listOf(LocalDate.of(2024, 2, 29), LocalDate.of(2025, 2, 28), LocalDate.of(2025, 2, 28)),
      repository.getLoggedDatesForActivity(tagged).sorted(),
    )
    // Feb 28 of a common year also surfaces Feb 29 entries; other days do not.
    assertEquals(
      listOf("2024-02-29", "2025-02-28", "2025-02-28", "2025-02-28"),
      repository.getEntriesOnThisDay(LocalDate.of(2026, 2, 28)).map { it.entry.logicalDate }.sorted(),
    )
    assertEquals(
      listOf("2025-02-28", "2025-02-28", "2025-02-28"),
      repository.getEntriesOnThisDay(LocalDate.of(2028, 2, 28)).map { it.entry.logicalDate },
    )
  }

  @Test
  fun observeEntriesForMonth_includesFirstAndLastDayOnly() = runTest {
    repository.ensureInitialized()
    val moodId = checkNotNull(db.moodDao().getAllMoods().firstOrNull()).id
    listOf(
      LocalDate.of(2026, 1, 31),
      LocalDate.of(2026, 2, 1),
      LocalDate.of(2026, 2, 28),
      LocalDate.of(2026, 3, 1),
    ).forEach { date ->
      repository.saveEntry(
        entryId = null,
        moodId = moodId,
        timestampUtc = 1_790_000_000_000L,
        logicalDate = date,
        noteTitle = date.toString(),
        noteText = "",
        isFavorite = false,
        activityIds = emptySet(),
      )
    }

    val february = repository.observeEntriesForMonth(YearMonth.of(2026, 2)).first()

    assertEquals(listOf("2026-02-28", "2026-02-01"), february.map { it.entry.logicalDate })
  }

  @Test
  fun saveEntry_recreatesEntryDeletedWhileEditing() = runTest {
    repository.ensureInitialized()
    val moodId = checkNotNull(db.moodDao().getAllMoods().firstOrNull()).id
    val activityId = checkNotNull(db.activityDao().getAllActivities().firstOrNull()).id
    val keptPhoto = "photos/kept.jpg"
    val cleanedPhoto = "photos/cleaned.jpg"
    val repo = MoodYouRepository(db, deleteMediaFile = {}, mediaFileExists = { it == keptPhoto })
    val deletedId = saveSampleEntry(moodId = moodId, title = "before delete")
    repo.deleteEntry(deletedId)

    val savedId = repo.saveEntry(
      entryId = deletedId,
      moodId = moodId,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "edited after delete",
      noteText = "",
      isFavorite = false,
      activityIds = setOf(activityId),
      photos = listOf(
        EntryPhotoEntity(entryId = deletedId, relativePath = keptPhoto, createdAt = 0L),
        EntryPhotoEntity(entryId = deletedId, relativePath = cleanedPhoto, createdAt = 0L),
      ),
    )

    assertNotEquals(deletedId, savedId)
    val saved = requireNotNull(repo.getEntryWithDetails(savedId))
    assertEquals("edited after delete", saved.entry.noteTitle)
    assertEquals(listOf(activityId), saved.activities.map { it.id })
    // Attachments whose files were already cleaned up as orphans are not re-linked.
    assertEquals(listOf(keptPhoto), saved.photos.map { it.relativePath })
  }

  @Test
  fun observeAllLoggedDates_ignoresWritesThatKeepTheSameDates() = runTest {
    repository.ensureInitialized()
    val moodId = checkNotNull(db.moodDao().getAllMoods().firstOrNull()).id
    val entryId = saveSampleEntry(moodId = moodId, title = "dated")
    val emissions = java.util.concurrent.CopyOnWriteArrayList<Set<LocalDate>>()
    val job = launch(Dispatchers.IO) { repository.observeAllLoggedDates().collect { emissions += it } }
    // Real-time waits (runTest would skip virtual delays) so Room's invalidation has time to fire.
    withContext(Dispatchers.IO) {
      withTimeout(5_000) { while (emissions.isEmpty()) kotlinx.coroutines.delay(20) }
      repository.toggleFavorite(entryId, true)
      kotlinx.coroutines.delay(500)
    }
    job.cancel()

    assertEquals(listOf(setOf(LocalDate.of(2026, 11, 22))), emissions)
  }

  @Test
  fun backupRestore_resetsCustomPaletteAndExclusionsMissingFromBackup() = runTest {
    repository.ensureInitialized()
    val backupManager = BackupManager(db, prefsRepo)
    val payload = backupManager.createBackupPayload()
    prefsRepo.setCustomPaletteHexes(listOf(0xFF111111, 0xFF222222, 0xFF333333, 0xFF444444, 0xFF555555))
    prefsRepo.setExcludedMemoryMoodGroups(setOf(1, 2))

    backupManager.restorePayload(
      payload.copy(
        preferences = payload.preferences.copy(
          customPaletteHexes = emptyList(),
          excludedMemoryMoodGroups = setOf(1, 2, 3, 4, 5),
        ),
      ),
    )

    val restored = prefsRepo.getCurrent()
    assertEquals(DEFAULT_CUSTOM_PALETTE_HEXES, restored.customPaletteHexes)
    assertTrue(restored.excludedMemoryMoodGroups.isEmpty())

    // Wrong-sized palette and an empty / out-of-range exclusion set also replace this device's values.
    prefsRepo.setCustomPaletteHexes(listOf(0xFF111111, 0xFF222222, 0xFF333333, 0xFF444444, 0xFF555555))
    prefsRepo.setExcludedMemoryMoodGroups(setOf(1, 2))
    backupManager.restorePayload(
      payload.copy(
        preferences = payload.preferences.copy(
          customPaletteHexes = listOf(0xFF111111),
          excludedMemoryMoodGroups = emptySet(),
        ),
      ),
    )
    assertEquals(DEFAULT_CUSTOM_PALETTE_HEXES, prefsRepo.getCurrent().customPaletteHexes)
    assertTrue(prefsRepo.getCurrent().excludedMemoryMoodGroups.isEmpty())

    backupManager.restorePayload(
      payload.copy(preferences = payload.preferences.copy(excludedMemoryMoodGroups = setOf(0, 1, 6))),
    )
    assertEquals(setOf(1), prefsRepo.getCurrent().excludedMemoryMoodGroups)
  }

  @Test
  fun backupManager_legacyV1EncryptedFileRestoresEndToEnd() = runTest {
    repository.ensureInitialized()
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testRoot = File(context.cacheDir, "h9_v1_e2e_${System.nanoTime()}").apply { mkdirs() }
    val workDir = File(testRoot, "backup_work").apply { mkdirs() }
    try {
      val moodId = repository.observeActiveMoods().first().first().id
      val entryId = repository.saveEntry(
        entryId = null,
        moodId = moodId,
        timestampUtc = 1_795_460_000_000L,
        logicalDate = LocalDate.of(2026, 11, 24),
        noteTitle = "LegacyV1",
        noteText = "互換復元テスト",
        isFavorite = true,
        activityIds = emptySet(),
      )
      val backupManager = BackupManager(db, prefsRepo, BackupStorageConfig(workDir = workDir))
      val zipOut = ByteArrayOutputStream()
      backupManager.exportZipToStream(zipOut)
      val pass = "v1-compat-pass".toCharArray()
      val v1File = File(testRoot, "legacy.moodyou.enc").apply {
        writeBytes(BackupCrypto.encryptV1(zipOut.toByteArray(), pass))
      }

      repository.deleteEntry(entryId)
      assertTrue(repository.observeAllEntries().first().isEmpty())

      val restored = backupManager.importFromFile(v1File, pass)
      assertEquals(1, restored.entryCount)
      assertEquals("LegacyV1", repository.observeAllEntries().first().single().entry.noteTitle)
    } finally {
      testRoot.deleteRecursively()
    }
  }

  @Test
  fun daylioImport_preservesPngExtensionLookupJpegAndPrunesUnusedStaging() = runTest {
    repository.ensureInitialized()
    val context = ApplicationProvider.getApplicationContext<Context>()
    val testRoot = File(context.cacheDir, "h9_daylio_media_${System.nanoTime()}").apply { mkdirs() }
    val stagingRoot = File(testRoot, "staging").apply { mkdirs() }
    val filesDir = File(testRoot, "files").apply { mkdirs() }
    try {
      val moodId = repository.observeActiveMoods().first().first().id
      val zone = java.time.ZoneId.systemDefault()
      val dupDate = LocalDate.of(2026, 11, 20)
      val dupTs = dupDate.atTime(9, 0).atZone(zone).toInstant().toEpochMilli()
      repository.saveEntry(
        entryId = null,
        moodId = moodId,
        timestampUtc = dupTs,
        logicalDate = dupDate,
        noteTitle = "Dup",
        noteText = "already exists",
        isFavorite = false,
        activityIds = emptySet(),
      )

      val daylioJson = """
        {
          "version": 15,
          "customMoods": [{"id": 1, "custom_name": "最高", "mood_group_id": 1}],
          "tags": [],
          "assets": [
            {"id": 10, "checksum": "dup_chk", "type": 1, "createdAt": 1700000000000},
            {"id": 11, "checksum": "png_chk", "type": 1, "createdAt": 1700000000000},
            {"id": 12, "checksum": "jpeg_chk", "type": 1, "createdAt": 1700000000000}
          ],
          "dayEntries": [
            {
              "id": 100,
              "minute": 0, "hour": 9, "day": 20, "month": 10, "year": 2026,
              "datetime": $dupTs, "mood": 1, "note_title": "Dup", "note": "already exists",
              "tags": [], "assets": [10], "isFavorite": false
            },
            {
              "id": 101,
              "minute": 30, "hour": 14, "day": 21, "month": 10, "year": 2026,
              "datetime": 0, "mood": 1, "note_title": "New", "note": "with png and jpeg",
              "tags": [], "assets": [11, 12], "isFavorite": false
            }
          ]
        }
      """.trimIndent().toByteArray(Charsets.UTF_8)

      val zipBytes = ByteArrayOutputStream().use { baos ->
        ZipOutputStream(baos).use { zos ->
          zos.putNextEntry(ZipEntry("backup.daylio"))
          zos.write(daylioJson)
          zos.closeEntry()
          // Real signatures: staged images are verified by content, not by file name.
          val jpegHeader = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
          val pngHeader = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)
          zos.putNextEntry(ZipEntry("assets/photos/dup_chk.jpg"))
          zos.write(jpegHeader + byteArrayOf(1, 2, 3))
          zos.closeEntry()
          zos.putNextEntry(ZipEntry("assets/photos/png_chk.png"))
          zos.write(pngHeader + byteArrayOf(4, 5, 6))
          zos.closeEntry()
          zos.putNextEntry(ZipEntry("assets/photos/jpeg_chk.jpeg"))
          zos.write(jpegHeader + byteArrayOf(7, 8, 9))
          zos.closeEntry()
        }
        baos.toByteArray()
      }

      val existing = DaylioExistingData(
        entries = repository.observeAllEntries().first(),
        moods = repository.observeAllMoods().first(),
        activities = repository.observeAllActivities().first(),
      )
      val preview = DaylioImporter.previewImportFromStream(
        ByteArrayInputStream(zipBytes),
        existing,
        DaylioPreviewConfig(stagingRoot = stagingRoot),
      )
      assertEquals(1, preview.duplicateSkippedCount)
      assertEquals(1, preview.newEntriesCount)
      assertEquals(2, preview.photoCount)

      val stagedFiles = File(preview.stagingDir, "photos").listFiles().orEmpty()
      assertEquals(2, stagedFiles.size)
      assertTrue(stagedFiles.any { it.name.endsWith(".png") })
      assertTrue(stagedFiles.any { it.name.endsWith(".jpg") })

      val result = DaylioImporter.executeMergeImport(preview, db, filesDir)
      assertEquals(1, result.importedEntries)
      assertEquals(2, result.importedPhotos)
      assertEquals(0, result.missingPhotos)
      val importedEntry = repository.observeAllEntries().first().first { it.entry.noteTitle == "New" }
      assertEquals(2, importedEntry.photos.size)
      val sortedPhotos = importedEntry.photos.sortedBy { it.sortOrder }
      assertTrue(sortedPhotos[0].relativePath.endsWith(".png"))
      assertTrue(sortedPhotos[1].relativePath.endsWith(".jpg"))
    } finally {
      testRoot.deleteRecursively()
    }
  }

  @Test
  fun backupManager_exportArchiveValidatesBeforeOpeningStreamAndWarnsLocalLimit() = runTest {
    repository.ensureInitialized()
    val moodId = repository.observeActiveMoods().first().first().id
    repository.saveEntry(
      entryId = null,
      moodId = moodId,
      timestampUtc = 1_795_470_000_000L,
      logicalDate = LocalDate.of(2026, 11, 25),
      noteTitle = "ExportOrder",
      noteText = "ストリームを開封する前に上限検証を行うテスト",
      isFavorite = false,
      activityIds = emptySet(),
    )

    val failingExportManager = BackupManager(
      db,
      prefsRepo,
      BackupStorageConfig(exportLimits = ArchiveLimits(maxJsonBytes = 64L)),
    )
    var openedOnFailure = false
    val limitErr = runCatching {
      failingExportManager.exportArchive {
        openedOnFailure = true
        ByteArrayOutputStream()
      }
    }.exceptionOrNull()
    assertTrue(limitErr is ArchiveLimitExceededException)
    assertFalse(openedOnFailure)

    val warningExportManager = BackupManager(
      db,
      prefsRepo,
      BackupStorageConfig(
        importLimits = ArchiveLimits(maxJsonBytes = 64L),
        exportLimits = ArchiveLimits.EXPORT_DEFAULT,
      ),
    )
    var openedOnSuccess = false
    val result = warningExportManager.exportArchive {
      openedOnSuccess = true
      ByteArrayOutputStream()
    }
    assertTrue(openedOnSuccess)
    assertEquals(1, result.entryCount)
    assertTrue(result.exceedsLocalRestoreLimit)
  }

  @Test
  fun activityReorderMoveAndDelete_persistOrderAndCascade() = runTest {
    repository.ensureInitialized()
    val dao = db.activityDao()
    val mood = repository.observeActiveMoods().first().first()
    val groupA = repository.addActivityGroup("A")
    val groupB = repository.addActivityGroup("B")
    val groupC = repository.addActivityGroup("C")
    val a1 = repository.addActivity(groupA, "a1", "star")
    val a2 = repository.addActivity(groupA, "a2", "star")
    val a3 = repository.addActivity(groupA, "a3", "star")
    val b1 = repository.addActivity(groupB, "b1", "star")

    val mine = setOf(groupA, groupB, groupC)
    repository.reorderActivityGroups(listOf(groupC, groupA, groupB))
    assertEquals(listOf(groupC, groupA, groupB), dao.getAllGroups().map { it.id }.filter { it in mine })

    val staleA1 = dao.getAllActivities().first { it.id == a1 }
    val staleGroupA = dao.getAllGroups().first { it.id == groupA }
    repository.reorderActivities(listOf(a3, a1, a2))
    assertEquals(
      listOf(a3, a1, a2),
      dao.getAllActivities().filter { it.groupId == groupA }.map { it.id },
    )

    // Edits saved from snapshots taken before a reorder/archive must not roll those back.
    repository.setActivityArchived(a1, true)
    repository.updateActivity(staleA1, "a1 renamed", "sleep")
    val editedA1 = dao.getAllActivities().first { it.id == a1 }
    assertEquals("a1 renamed", editedA1.name)
    assertTrue(editedA1.isArchived)
    assertEquals(1, editedA1.sortOrder)
    repository.setActivityArchived(a1, false)
    repository.setActivityGroupArchived(groupA, true)
    repository.updateActivityGroupName(staleGroupA, "A renamed")
    val editedGroupA = dao.getAllGroups().first { it.id == groupA }
    assertEquals("A renamed", editedGroupA.name)
    assertTrue(editedGroupA.isArchived)
    assertEquals(1, editedGroupA.sortOrder)
    repository.setActivityGroupArchived(groupA, false)

    // Moved activities are appended after the target's existing ones, in the requested order;
    // an activity already in the target group is ignored.
    repository.moveActivitiesToGroup(listOf(a2, a3, b1), groupB)
    val inB = dao.getAllActivities().filter { it.groupId == groupB }
    assertEquals(listOf(b1, a2, a3), inB.map { it.id })
    assertEquals(listOf(a1), dao.getAllActivities().filter { it.groupId == groupA }.map { it.id })

    // A target group that no longer exists is a no-op rather than an FK failure.
    repository.moveActivitiesToGroup(listOf(a1), targetGroupId = Long.MAX_VALUE)
    assertEquals(groupA, dao.getAllActivities().first { it.id == a1 }.groupId)

    // An entry using several of a group's activities counts once.
    suspend fun saveEntryWith(vararg ids: Long) = repository.saveEntry(
      entryId = null,
      moodId = mood.id,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "",
      noteText = "",
      isFavorite = false,
      activityIds = ids.toSet(),
    )
    saveEntryWith(a1)
    saveEntryWith(b1, a2)
    saveEntryWith(b1, a3)
    assertEquals(1, repository.countEntriesUsingActivityGroup(groupA))
    assertEquals(2, repository.countEntriesUsingActivityGroup(groupB))
    assertEquals(0, repository.countEntriesUsingActivityGroup(groupC))
    assertEquals(2, repository.countEntriesUsingActivity(b1))
    assertEquals(1, repository.countEntriesUsingActivity(a2))

    repository.addGoal(activityId = a2, title = "a2", repeatType = "DAILY", targetCount = 1)
    repository.addGoal(activityId = a1, title = "a1", repeatType = "DAILY", targetCount = 1)
    repository.deleteActivity(a2)
    assertFalse(dao.getAllActivities().any { it.id == a2 })
    assertEquals(listOf(a1), repository.observeAllGoals().first().map { it.activityId })

    repository.deleteActivityGroup(groupA)
    assertFalse(dao.getAllGroups().any { it.id == groupA })
    assertFalse(dao.getAllActivities().any { it.id == a1 })
    assertTrue(repository.observeAllGoals().first().isEmpty())
    val created = setOf(a1, a2, a3, b1)
    assertEquals(setOf(b1, a3), dao.getAllActivities().map { it.id }.filter { it in created }.toSet())
    assertEquals(0, repository.countEntriesUsingActivityGroup(groupA))
  }

  @Test
  fun scaleReorderUpdateAndDelete_persistAndCascade() = runTest {
    repository.ensureInitialized()
    val dao = db.scaleDao()
    val mood = repository.observeActiveMoods().first().first()
    val text = repository.addScale("text", "star", ScaleEntity.TYPE_TEXT_5, listOf("a", "b", "c", "d", "e"))
    val number = repository.addScale("number", "star", ScaleEntity.TYPE_NUMBER_10, emptyList())
    val mine = setOf(text, number)

    repository.reorderScales(listOf(number, text))
    assertEquals(listOf(number, text), dao.getAllScales().map { it.id }.filter { it in mine })

    // Every step label is replaced; the type is kept even if labels are passed for a numeric scale.
    val textScale = dao.getAllScales().first { it.id == text }
    repository.updateScaleDetails(textScale, " renamed ", "sleep", listOf("1", "2", "3", "4", "5"))
    val updatedText = dao.getAllScales().first { it.id == text }
    assertEquals("renamed", updatedText.name)
    assertEquals("sleep", updatedText.iconKey)
    assertEquals(listOf("1", "2", "3", "4", "5"), updatedText.parsedLabels())
    // Saving an edit from a stale snapshot must not roll back archive state or sort order.
    repository.setScaleArchived(text, true)
    repository.reorderScales(listOf(text, number))
    repository.updateScaleDetails(textScale, "renamed", "sleep", listOf("1", "2", "3", "4", "5"))
    assertTrue(dao.getAllScales().first { it.id == text }.isArchived)
    assertEquals(listOf(text, number), dao.getAllScales().map { it.id }.filter { it in mine })

    val numberScale = dao.getAllScales().first { it.id == number }
    repository.updateScaleDetails(numberScale, "number", "star", listOf("x"))
    val updatedNumber = dao.getAllScales().first { it.id == number }
    assertEquals(ScaleEntity.TYPE_NUMBER_10, updatedNumber.scaleType)
    assertEquals(numberScale.labelsJson, updatedNumber.labelsJson)

    val entryId = repository.saveEntry(
      entryId = null,
      moodId = mood.id,
      timestampUtc = 1_795_300_000_000L,
      logicalDate = LocalDate.of(2026, 11, 22),
      noteTitle = "",
      noteText = "",
      isFavorite = false,
      activityIds = emptySet(),
      scaleValues = mapOf(text to 3, number to 7),
    )
    assertEquals(1, repository.countEntriesUsingScale(text))

    repository.deleteScale(text)
    assertFalse(dao.getAllScales().any { it.id == text })
    assertEquals(0, repository.countEntriesUsingScale(text))
    val remaining = repository.getEntryWithDetails(entryId)!!.scaleValues
    assertEquals(listOf(number), remaining.map { it.scaleId })
  }
}
