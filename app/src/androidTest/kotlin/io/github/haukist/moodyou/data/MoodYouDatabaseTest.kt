package io.github.haukist.moodyou.data

import android.content.Context
import android.database.sqlite.SQLiteConstraintException
import android.system.ErrnoException
import android.system.Os
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.room.withTransaction
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.haukist.moodyou.data.backup.BackupManager
import io.github.haukist.moodyou.data.export.PdfExportOptions
import io.github.haukist.moodyou.data.export.PdfExporter
import io.github.haukist.moodyou.data.importer.DaylioImporter
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.data.repository.MediaReferenceLookup
import io.github.haukist.moodyou.data.repository.MoodYouRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.withTimeout
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeNoException
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.time.LocalDate
import java.time.YearMonth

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
      existingEntries = repository.observeAllEntries().first(),
      existingMoods = repository.observeAllMoods().first(),
      existingActivities = repository.observeAllActivities().first(),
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
}
