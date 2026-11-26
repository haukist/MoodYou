package io.github.haukist.moodyou.ui.screens.editor

import androidx.compose.runtime.Immutable
import androidx.compose.runtime.saveable.Saver
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.domain.LogicalDateHelper
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

enum class EditorLoadState {
  LOADING,
  READY,
  NOT_FOUND,
  FAILED,
}

enum class EditorDraftStatus {
  UNKNOWN,
  CLEAN,
  DIRTY,
  SAVING,
}

enum class EditorSaveState {
  IDLE,
  SAVING,
  SUCCEEDED,
  FAILED,
}

data class EntrySaveRequest(
  val entryId: Long?,
  val moodId: Long,
  val timestampUtc: Long,
  val draft: EditorDraft,
)

/**
 * Coordinates external navigation discard requests with the active editor:
 * - [discardNonce] monotonically increases when the parent requests a confirmed discard.
 * - [onStatusChanged] reports the active editor's [EditorDraftStatus] to guard external triggers.
 * - [onDiscardResult] is invoked whenever [discardNonce] advances past the last handled nonce
 *   (`true` if cleanup succeeded, `false` if busy or failed).
 */
@Immutable
data class EditorExternalControl(
  val discardNonce: Long = 0L,
  val onStatusChanged: (EditorDraftStatus) -> Unit = {},
  val onDiscardResult: (Boolean) -> Unit = {},
)

data class EditorSessionParams(
  val entryId: Long?,
  val initialDate: LocalDate,
  val preselectedActivityIds: Set<Long> = emptySet(),
  val preselectedMoodId: Long? = null,
  val requestNonce: Long = 0L,
  val stackEntryId: Long = 0L,
)

data class EditorDraft(
  val logicalDate: LocalDate,
  val hour: Int,
  val minute: Int,
  val moodId: Long?,
  val activityIds: Set<Long>,
  val scaleValues: Map<Long, Int>,
  val photos: List<EntryPhotoEntity>,
  val voiceMemos: List<EntryVoiceMemoEntity>,
  val noteTitle: String,
  val noteText: String,
  val isFavorite: Boolean,
) {
  fun toSnapshot(): EditorDraftSnapshot = EditorDraftSnapshot(
    logicalDateEpochDay = logicalDate.toEpochDay(),
    hour = hour,
    minute = minute,
    moodId = moodId,
    activityIds = activityIds.toSet(),
    scaleValues = scaleValues.toMap(),
    photoPaths = photos.map { it.relativePath },
    voiceMemoPaths = voiceMemos.map { it.relativePath },
    noteTitle = noteTitle,
    noteText = noteText,
    isFavorite = isFavorite,
  )
}

@Serializable
data class EditorDraftSnapshot(
  val logicalDateEpochDay: Long,
  val hour: Int,
  val minute: Int,
  val moodId: Long?,
  val activityIds: Set<Long>,
  val scaleValues: Map<Long, Int>,
  val photoPaths: List<String>,
  val voiceMemoPaths: List<String>,
  val noteTitle: String,
  val noteText: String,
  val isFavorite: Boolean,
)

@Serializable
private data class SavedPhotoDto(
  val id: Long,
  val entryId: Long,
  val relativePath: String,
  val width: Int,
  val height: Int,
  val sortOrder: Int,
  val createdAt: Long,
)

@Serializable
private data class SavedVoiceMemoDto(
  val id: Long,
  val entryId: Long,
  val relativePath: String,
  val durationMs: Long,
  val createdAt: Long,
)

private val editorJson = Json { ignoreUnknownKeys = true }

/** Stable key identifying a logical editor session across configuration changes and restoration. */
internal fun buildEditorSessionKey(params: EditorSessionParams): String {
  val activitiesKey = params.preselectedActivityIds.sorted().joinToString(",")
  val moodKey = params.preselectedMoodId?.toString() ?: "none"
  return "${params.stackEntryId}_${params.entryId ?: "new"}_${params.initialDate.toEpochDay()}_${moodKey}_${activitiesKey}_${params.requestNonce}"
}

internal fun EntryWithDetails.toEditorDraft(
  zone: ZoneId = ZoneId.systemDefault(),
): EditorDraft {
  val loadedDate = LogicalDateHelper.parseDate(entry.logicalDate)
  val localTime = Instant.ofEpochMilli(entry.timestampUtc)
    .atZone(zone)
    .toLocalTime()
  return EditorDraft(
    logicalDate = loadedDate,
    hour = localTime.hour,
    minute = localTime.minute,
    moodId = mood.id,
    activityIds = activities.map { it.id }.toSet(),
    scaleValues = scaleValues.associate { it.scaleId to it.value },
    photos = orderedPhotos,
    voiceMemos = voiceMemos,
    noteTitle = entry.noteTitle,
    noteText = entry.noteText,
    isFavorite = entry.isFavorite,
  )
}

internal fun hasUnsavedEditorChanges(
  initial: EditorDraftSnapshot?,
  current: EditorDraftSnapshot,
  isRecordingAudio: Boolean,
  isImportingMedia: Boolean = false,
  loadState: EditorLoadState = EditorLoadState.READY,
): Boolean {
  if (isRecordingAudio || isImportingMedia) return true
  if (loadState != EditorLoadState.READY) return false
  // Fail safe when an editable session lost its baseline snapshot during restoration.
  if (initial == null) return true
  return current != initial
}

private inline fun <reified T> jsonSaver(
  crossinline fallback: () -> T,
): Saver<T, String> = Saver(
  save = { value -> editorJson.encodeToString(value) },
  restore = { raw -> runCatching { editorJson.decodeFromString<T>(raw) }.getOrElse { fallback() } },
)

internal val LocalDateSaver: Saver<LocalDate, Long> = Saver(
  save = { it.toEpochDay() },
  restore = { LocalDate.ofEpochDay(it) },
)

internal val LongSetSaver: Saver<Set<Long>, String> = jsonSaver { emptySet() }

internal val LongIntMapSaver: Saver<Map<Long, Int>, String> = jsonSaver { emptyMap() }

internal val StringListSaver: Saver<List<String>, String> = jsonSaver { emptyList() }

internal val EntryPhotoListSaver: Saver<List<EntryPhotoEntity>, String> = Saver(
  save = { list ->
    editorJson.encodeToString(
      list.map {
        SavedPhotoDto(
          id = it.id,
          entryId = it.entryId,
          relativePath = it.relativePath,
          width = it.width,
          height = it.height,
          sortOrder = it.sortOrder,
          createdAt = it.createdAt,
        )
      }
    )
  },
  restore = { raw ->
    runCatching {
      editorJson.decodeFromString<List<SavedPhotoDto>>(raw).map {
        EntryPhotoEntity(
          id = it.id,
          entryId = it.entryId,
          relativePath = it.relativePath,
          width = it.width,
          height = it.height,
          sortOrder = it.sortOrder,
          createdAt = it.createdAt,
        )
      }
    }.getOrDefault(emptyList())
  },
)

internal val EntryVoiceMemoListSaver: Saver<List<EntryVoiceMemoEntity>, String> = Saver(
  save = { list ->
    editorJson.encodeToString(
      list.map {
        SavedVoiceMemoDto(
          id = it.id,
          entryId = it.entryId,
          relativePath = it.relativePath,
          durationMs = it.durationMs,
          createdAt = it.createdAt,
        )
      }
    )
  },
  restore = { raw ->
    runCatching {
      editorJson.decodeFromString<List<SavedVoiceMemoDto>>(raw).map {
        EntryVoiceMemoEntity(
          id = it.id,
          entryId = it.entryId,
          relativePath = it.relativePath,
          durationMs = it.durationMs,
          createdAt = it.createdAt,
        )
      }
    }.getOrDefault(emptyList())
  },
)

internal val EditorDraftSnapshotSaver: Saver<EditorDraftSnapshot?, String> = Saver(
  save = { snap -> if (snap == null) "" else editorJson.encodeToString(snap) },
  restore = { raw ->
    if (raw.isBlank()) null
    else runCatching { editorJson.decodeFromString<EditorDraftSnapshot>(raw) }.getOrNull()
  },
)
