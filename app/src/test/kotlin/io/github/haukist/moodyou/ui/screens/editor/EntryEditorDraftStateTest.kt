package io.github.haukist.moodyou.ui.screens.editor

import androidx.compose.runtime.saveable.SaverScope
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryScaleValueEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeParseException
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Test

class EntryEditorDraftStateTest {

  private val saverScope = SaverScope { true }

  private fun baseSnapshot(
    logicalDateEpochDay: Long = LocalDate.of(2026, 5, 10).toEpochDay(),
    hour: Int = 14,
    minute: Int = 30,
    moodId: Long? = 1L,
    activityIds: Set<Long> = setOf(10L, 20L),
    scaleValues: Map<Long, Int> = mapOf(100L to 5),
    photoPaths: List<String> = listOf("media/photo_1.jpg"),
    voiceMemoPaths: List<String> = listOf("media/voice_1.m4a"),
    noteTitle: String = "タイトル",
    noteText: String = "本文",
    isFavorite: Boolean = false,
  ): EditorDraftSnapshot = EditorDraftSnapshot(
    logicalDateEpochDay = logicalDateEpochDay,
    hour = hour,
    minute = minute,
    moodId = moodId,
    activityIds = activityIds,
    scaleValues = scaleValues,
    photoPaths = photoPaths,
    voiceMemoPaths = voiceMemoPaths,
    noteTitle = noteTitle,
    noteText = noteText,
    isFavorite = isFavorite,
  )

  @Test
  fun `hasUnsavedEditorChanges respects loadState recording and importing flags`() {
    val current = baseSnapshot()
    listOf(EditorLoadState.LOADING, EditorLoadState.NOT_FOUND, EditorLoadState.FAILED).forEach { state ->
      assertFalse(
        hasUnsavedEditorChanges(
          initial = null,
          current = current,
          isRecordingAudio = false,
          isImportingMedia = false,
          loadState = state,
        ),
      )
      assertTrue(
        hasUnsavedEditorChanges(
          initial = null,
          current = current,
          isRecordingAudio = true,
          isImportingMedia = false,
          loadState = state,
        ),
      )
      assertTrue(
        hasUnsavedEditorChanges(
          initial = null,
          current = current,
          isRecordingAudio = false,
          isImportingMedia = true,
          loadState = state,
        ),
      )
    }

    assertTrue(
      hasUnsavedEditorChanges(
        initial = null,
        current = current,
        isRecordingAudio = false,
        loadState = EditorLoadState.READY,
      ),
    )
  }

  @Test
  fun `hasUnsavedEditorChanges detects clean vs modified draft fields`() {
    val initial = baseSnapshot()
    assertFalse(
      hasUnsavedEditorChanges(
        initial = initial,
        current = initial.copy(),
        isRecordingAudio = false,
        loadState = EditorLoadState.READY,
      ),
    )

    val modifiedVariants = listOf(
      initial.copy(logicalDateEpochDay = initial.logicalDateEpochDay + 1L),
      initial.copy(hour = 15),
      initial.copy(minute = 45),
      initial.copy(moodId = 2L),
      initial.copy(activityIds = setOf(10L, 30L)),
      initial.copy(scaleValues = mapOf(100L to 8)),
      initial.copy(photoPaths = listOf("media/photo_1.jpg", "media/photo_2.jpg")),
      initial.copy(voiceMemoPaths = emptyList()),
      initial.copy(noteTitle = "編集済み"),
      initial.copy(noteText = "追記した本文"),
      initial.copy(isFavorite = true),
    )

    modifiedVariants.forEachIndexed { index, modified ->
      assertTrue(
        "Expected modified variant #$index to report unsaved changes",
        hasUnsavedEditorChanges(
          initial = initial,
          current = modified,
          isRecordingAudio = false,
          loadState = EditorLoadState.READY,
        ),
      )
    }
  }

  @Test
  fun `EditorDraft toSnapshot captures entity paths and defensive copies`() {
    val activities = mutableSetOf(1L, 2L)
    val scales = mutableMapOf(10L to 7)
    val draft = EditorDraft(
      logicalDate = LocalDate.of(2026, 5, 10),
      hour = 9,
      minute = 15,
      moodId = 3L,
      activityIds = activities,
      scaleValues = scales,
      photos = listOf(
        EntryPhotoEntity(id = 1L, entryId = 2L, relativePath = "media/p1.jpg", width = 100, height = 200, sortOrder = 0, createdAt = 1L),
      ),
      voiceMemos = listOf(
        EntryVoiceMemoEntity(id = 2L, entryId = 2L, relativePath = "media/v1.m4a", durationMs = 5000L, createdAt = 2L),
      ),
      noteTitle = "Title",
      noteText = "Body",
      isFavorite = true,
    )
    val snapshot = draft.toSnapshot()

    activities.add(99L)
    scales[10L] = 1

    assertEquals(setOf(1L, 2L), snapshot.activityIds)
    assertEquals(mapOf(10L to 7), snapshot.scaleValues)
    assertEquals(listOf("media/p1.jpg"), snapshot.photoPaths)
    assertEquals(listOf("media/v1.m4a"), snapshot.voiceMemoPaths)
    assertTrue(snapshot.isFavorite)
  }

  @Test
  fun `EntryWithDetails toEditorDraft converts date timezone fields and rejects invalid logicalDate`() {
    val utcMillis = Instant.parse("2026-05-10T23:45:00Z").toEpochMilli()
    val photos = listOf(
      EntryPhotoEntity(id = 1L, entryId = 10L, relativePath = "media/p.jpg", width = 800, height = 600, sortOrder = 0, createdAt = utcMillis),
    )
    val memos = listOf(
      EntryVoiceMemoEntity(id = 2L, entryId = 10L, relativePath = "media/v.m4a", durationMs = 3000L, createdAt = utcMillis),
    )
    val details = EntryWithDetails(
      entry = EntryEntity(
        id = 10L,
        moodId = 4L,
        timestampUtc = utcMillis,
        logicalDate = "2026-05-10",
        noteTitle = "遅めの記録",
        noteText = "深夜メモ",
        isFavorite = true,
        createdAt = utcMillis,
        updatedAt = utcMillis,
      ),
      mood = MoodEntity(id = 4L, groupId = 4, name = "良い", iconKey = "good", sortOrder = 2),
      activities = listOf(
        ActivityEntity(id = 5L, groupId = 1L, name = "運動", iconKey = "run", sortOrder = 0),
        ActivityEntity(id = 9L, groupId = 1L, name = "読書", iconKey = "book", sortOrder = 1),
      ),
      scaleValues = listOf(EntryScaleValueEntity(entryId = 10L, scaleId = 3L, value = 8)),
      photos = photos,
      voiceMemos = memos,
    )

    val jstDraft = details.toEditorDraft(ZoneId.of("Asia/Tokyo"))
    assertEquals(LocalDate.of(2026, 5, 10), jstDraft.logicalDate)
    assertEquals(8, jstDraft.hour)
    assertEquals(45, jstDraft.minute)
    assertEquals(4L, jstDraft.moodId)
    assertEquals(setOf(5L, 9L), jstDraft.activityIds)
    assertEquals(mapOf(3L to 8), jstDraft.scaleValues)
    assertEquals(photos, jstDraft.photos)
    assertEquals(memos, jstDraft.voiceMemos)
    assertEquals("遅めの記録", jstDraft.noteTitle)
    assertEquals("深夜メモ", jstDraft.noteText)
    assertTrue(jstDraft.isFavorite)

    val corrupt = details.copy(entry = details.entry.copy(logicalDate = "not-a-date"))
    assertThrows(DateTimeParseException::class.java) {
      corrupt.toEditorDraft(ZoneId.of("UTC"))
    }
  }

  @Test
  fun `buildEditorSessionKey is deterministic separates null vs 0L mood and separates requests`() {
    val date = LocalDate.of(2026, 5, 10)
    val baseParams = EditorSessionParams(
      entryId = 12L,
      initialDate = date,
      preselectedActivityIds = setOf(1L, 2L),
      preselectedMoodId = 3L,
      requestNonce = 100L,
    )
    val sameKey = buildEditorSessionKey(
      baseParams.copy(preselectedActivityIds = linkedSetOf(2L, 1L)),
    )

    val baseKey = buildEditorSessionKey(baseParams)
    assertEquals(baseKey, sameKey)
    assertNotEquals(baseKey, buildEditorSessionKey(baseParams.copy(entryId = null)))
    assertNotEquals(baseKey, buildEditorSessionKey(baseParams.copy(initialDate = date.plusDays(1))))
    assertNotEquals(baseKey, buildEditorSessionKey(baseParams.copy(preselectedActivityIds = setOf(1L))))
    assertNotEquals(baseKey, buildEditorSessionKey(baseParams.copy(preselectedMoodId = 4L)))
    assertNotEquals(baseKey, buildEditorSessionKey(baseParams.copy(requestNonce = 101L)))
    assertNotEquals(baseKey, buildEditorSessionKey(baseParams.copy(stackEntryId = 7L)))
    assertNotEquals(
      buildEditorSessionKey(baseParams.copy(preselectedMoodId = null)),
      buildEditorSessionKey(baseParams.copy(preselectedMoodId = 0L)),
    )
  }

  @Test
  fun `draft savers round-trip non-default values and recover cleanly on corrupt strings`() {
    val date = LocalDate.of(2026, 5, 10)
    assertEquals(date, LocalDateSaver.restore(with(LocalDateSaver) { saverScope.save(date) }!!))

    val longSet = setOf(10L, 20L, 30L)
    assertEquals(longSet, LongSetSaver.restore(with(LongSetSaver) { saverScope.save(longSet) }!!))
    assertEquals(emptySet<Long>(), LongSetSaver.restore("corrupt"))

    val map = mapOf(1L to 4, 2L to 9)
    assertEquals(map, LongIntMapSaver.restore(with(LongIntMapSaver) { saverScope.save(map) }!!))
    assertEquals(emptyMap<Long, Int>(), LongIntMapSaver.restore("corrupt"))

    val strings = listOf("media/a.jpg", "media/b.m4a")
    assertEquals(strings, StringListSaver.restore(with(StringListSaver) { saverScope.save(strings) }!!))
    assertEquals(emptyList<String>(), StringListSaver.restore("corrupt"))

    val photos = listOf(
      EntryPhotoEntity(
        id = 9L,
        entryId = 42L,
        relativePath = "media/p9.jpg",
        width = 1920,
        height = 1080,
        sortOrder = 3,
        createdAt = 123456789L,
      ),
    )
    assertEquals(photos, EntryPhotoListSaver.restore(with(EntryPhotoListSaver) { saverScope.save(photos) }!!))
    assertEquals(emptyList<EntryPhotoEntity>(), EntryPhotoListSaver.restore("corrupt"))

    val memos = listOf(
      EntryVoiceMemoEntity(
        id = 11L,
        entryId = 42L,
        relativePath = "media/v11.m4a",
        durationMs = 9876L,
        createdAt = 987654321L,
      ),
    )
    assertEquals(memos, EntryVoiceMemoListSaver.restore(with(EntryVoiceMemoListSaver) { saverScope.save(memos) }!!))
    assertEquals(emptyList<EntryVoiceMemoEntity>(), EntryVoiceMemoListSaver.restore("corrupt"))

    val snapshot = baseSnapshot(isFavorite = true)
    assertEquals(snapshot, EditorDraftSnapshotSaver.restore(with(EditorDraftSnapshotSaver) { saverScope.save(snapshot) }!!))
    assertNull(EditorDraftSnapshotSaver.restore(with(EditorDraftSnapshotSaver) { saverScope.save(null) }!!))
    assertNull(EditorDraftSnapshotSaver.restore("corrupt"))
  }
}
