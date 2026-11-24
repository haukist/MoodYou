package io.github.haukist.moodyou.data

import android.content.Context
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.haukist.moodyou.data.backup.BackupManager
import io.github.haukist.moodyou.data.export.PdfExportOptions
import io.github.haukist.moodyou.data.export.PdfExporter
import io.github.haukist.moodyou.data.importer.DaylioImporter
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.data.repository.MoodYouRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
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
    repository = MoodYouRepository(db)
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
}
