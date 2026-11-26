package io.github.haukist.moodyou.data.importer

import androidx.room.withTransaction
import io.github.haukist.moodyou.data.backup.ArchiveLimitExceededException
import io.github.haukist.moodyou.data.backup.ArchiveLimits
import io.github.haukist.moodyou.data.backup.BoundedArchiveIo
import io.github.haukist.moodyou.data.backup.BoundedZipEntryStream
import io.github.haukist.moodyou.data.backup.BoundedZipReader
import io.github.haukist.moodyou.data.backup.CopyBound
import io.github.haukist.moodyou.data.backup.LimitKind
import io.github.haukist.moodyou.data.backup.MediaRestoreTransaction
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.local.dao.ActivityDao
import io.github.haukist.moodyou.data.local.dao.EntryDao
import io.github.haukist.moodyou.data.local.dao.MoodDao
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.EntryActivityCrossRef
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.domain.LogicalDateHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.EOFException
import java.io.File
import java.io.FileInputStream
import java.io.InputStream
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.concurrent.atomic.AtomicReference
import java.util.zip.ZipException
import java.util.logging.Level
import java.util.logging.Logger

enum class DaylioImportFormat(val displayName: String) {
  CSV("Daylio CSV"),
  DAYLIO_BACKUP("Daylio バックアップ (.daylio)"),
}

data class ParsedDaylioMoodSpec(
  val name: String,
  val moodYouGroupId: Int,
)

data class ParsedDaylioEntry(
  val logicalDate: String,
  val timestampUtc: Long,
  val moodName: String,
  val moodYouGroupId: Int,
  val activityNames: List<String>,
  val noteTitle: String,
  val noteText: String,
  val isFavorite: Boolean,
  val attachedPhotoFiles: List<File> = emptyList(),
)

data class DaylioExistingData(
  val entries: List<EntryWithDetails>,
  val moods: List<MoodEntity>,
  val activities: List<ActivityEntity>,
)

internal data class DaylioPreviewConfig(
  val stagingRoot: File? = null,
  val zoneId: ZoneId = ZoneId.systemDefault(),
  val limits: ArchiveLimits = ArchiveLimits.DEFAULT,
)

class DaylioImportPreview(
  val format: DaylioImportFormat,
  val totalParsedEntries: Int,
  val newEntriesCount: Int,
  val duplicateSkippedCount: Int,
  val newMoodNames: List<String>,
  val newActivityNames: List<String>,
  val photoCount: Int,
  val warnings: List<String>,
  internal val entriesToImport: List<ParsedDaylioEntry>,
  internal val missingMoodSpecs: List<ParsedDaylioMoodSpec>,
  internal val stagingDir: File? = null,
) : Closeable {
  private enum class PreviewState {
    IDLE,
    RUNNING,
    CLOSE_PENDING,
    CONSUMED,
    CLOSED,
  }

  private val state = AtomicReference(PreviewState.IDLE)

  /** Atomically claims execution rights so concurrent or duplicate imports fail with state-specific errors. */
  internal fun beginImportOrThrow() {
    while (true) {
      when (state.get()) {
        PreviewState.IDLE -> {
          if (state.compareAndSet(PreviewState.IDLE, PreviewState.RUNNING)) return
        }
        PreviewState.RUNNING -> throw IllegalStateException("現在インポートを実行中です。")
        PreviewState.CONSUMED -> throw IllegalStateException("このインポートプレビューは既に取り込み済みです。")
        PreviewState.CLOSE_PENDING, PreviewState.CLOSED ->
          throw IllegalStateException("インポートプレビューは既に破棄されています。再度ファイルを選択してください。")
      }
    }
  }

  /** Releases execution lock; deletes staging on commit or deferred close, keeps it on retryable failure. */
  internal fun finishImport(committed: Boolean) {
    if (state.compareAndSet(PreviewState.RUNNING, if (committed) PreviewState.CONSUMED else PreviewState.IDLE)) {
      if (committed) stagingDir?.deleteRecursively()
      return
    }
    if (state.compareAndSet(PreviewState.CLOSE_PENDING, PreviewState.CLOSED)) {
      stagingDir?.deleteRecursively()
    }
  }

  /** Removes staged photo files immediately if idle/consumed, or defers deletion until running import finishes. */
  fun cleanupStaging() {
    while (true) {
      when (val current = state.get()) {
        PreviewState.IDLE, PreviewState.CONSUMED -> {
          if (state.compareAndSet(current, PreviewState.CLOSED)) {
            stagingDir?.deleteRecursively()
            return
          }
        }
        PreviewState.RUNNING -> {
          if (state.compareAndSet(PreviewState.RUNNING, PreviewState.CLOSE_PENDING)) return
        }
        PreviewState.CLOSE_PENDING, PreviewState.CLOSED -> return
      }
    }
  }

  override fun close() = cleanupStaging()
}

data class DaylioImportResult(
  val importedEntries: Int,
  val skippedDuplicates: Int,
  val createdMoods: Int,
  val createdActivities: Int,
  val importedPhotos: Int,
  val missingPhotos: Int = 0,
)

@Serializable
internal data class RawDaylioBackupJson(
  val version: Int = 0,
  val customMoods: List<RawDaylioMood> = emptyList(),
  val tag_groups: List<RawDaylioTagGroup> = emptyList(),
  val tags: List<RawDaylioTag> = emptyList(),
  val dayEntries: List<RawDaylioEntry> = emptyList(),
  val assets: List<RawDaylioAsset> = emptyList(),
)

@Serializable
internal data class RawDaylioMood(
  val id: Long = 0,
  val custom_name: String = "",
  val mood_group_id: Int = 3,
  val predefined_name_id: Int = 0,
  val state: Int = 0,
)

@Serializable
internal data class RawDaylioTagGroup(
  val id: Long = 0,
  val name: String = "",
  val state: Int = 0,
)

@Serializable
internal data class RawDaylioTag(
  val id: Long = 0,
  val name: String = "",
  val id_tag_group: Long = 0,
  val state: Int = 0,
)

@Serializable
internal data class RawDaylioEntry(
  val id: Long = 0,
  val minute: Int = 0,
  val hour: Int = 12,
  // Nullable so entries without a full calendar date fall back to `datetime` instead of a fixed date.
  val day: Int? = null,
  val month: Int? = null,
  val year: Int? = null,
  val datetime: Long = 0,
  val mood: Long = 0,
  val note: String = "",
  val note_title: String = "",
  val tags: List<Long> = emptyList(),
  val assets: List<Long> = emptyList(),
  val isFavorite: Boolean = false,
)

@Serializable
internal data class RawDaylioAsset(
  val id: Long = 0,
  val checksum: String = "",
  val type: Int = 0,
  val createdAt: Long = 0,
)

object DaylioImporter {
  private class ArchiveDecodeContext(
    val stagingDir: File,
    val config: DaylioPreviewConfig,
    val warnings: MutableList<String>,
    val isCancelled: () -> Boolean,
  )

  private data class ParsedDaylioBatch(
    val format: DaylioImportFormat,
    val entries: List<ParsedDaylioEntry>,
    val warnings: List<String>,
    val stagingDir: File?,
  )

  private data class MoodLookup(
    val byName: MutableMap<String, MoodEntity>,
    val all: MutableList<MoodEntity>,
    val created: Int,
  )

  private data class ActivityLookup(
    val byName: MutableMap<String, ActivityEntity>,
    val created: Int,
  )

  private class MergeImportState(
    val entryDao: EntryDao,
    val now: Long,
    val moodLookup: MoodLookup,
    val activityLookup: ActivityLookup,
    var importedEntries: Int = 0,
    var importedPhotos: Int = 0,
  )

  private data class CopiedPhotoDraft(
    val destFile: File,
    val relativePath: String,
    val sortOrder: Int,
  )

  private class MergeTransactionOutcome(
    val state: MergeImportState,
    val unusedPhotoFiles: List<File>,
  )

  private class PreparedPhotoCopies(
    val byEntryIndex: Map<Int, List<CopiedPhotoDraft>>,
    val copiedFiles: List<File>,
    val missingCount: Int,
  )

  private const val DAYLIO_STAGING_PREFIX = "daylio_import_"
  private const val HEADER_SNIFF_BYTES = 1024
  private const val IMAGE_SNIFF_BYTES = 12
  private val IMAGE_EXTENSIONS = setOf("jpg", "png", "gif", "webp", "heic")
  private val IMAGE_NAME_EXTENSIONS = setOf("jpg", "jpeg", "png", "gif", "webp", "heic", "heif")
  private val HEIF_BRANDS = listOf("heic", "heix", "hevc", "heim", "heis", "mif1", "msf1")
  private val IMAGE_SIGNATURES: List<Pair<String, (ByteArray) -> Boolean>> = listOf(
    "jpg" to { head -> head.hasBytesAt(0, 0xFF, 0xD8, 0xFF) },
    "png" to { head -> head.hasBytesAt(0, 0x89, 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A) },
    "gif" to { head -> head.hasAsciiAt(0, "GIF87a") || head.hasAsciiAt(0, "GIF89a") },
    "webp" to { head -> head.hasAsciiAt(0, "RIFF") && head.hasAsciiAt(8, "WEBP") },
    "heic" to { head -> head.hasAsciiAt(4, "ftyp") && HEIF_BRANDS.any { head.hasAsciiAt(8, it) } },
  )
  private val logger = Logger.getLogger("DaylioImporter")

  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  private val time24Formatter = DateTimeFormatter.ofPattern("H:mm", Locale.US)
  private val time12Formatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

  /** Removes crashed/orphaned Daylio staging directories in [cacheDir] modified strictly before [olderThanMillis]. */
  fun cleanupStaleStagingDirs(cacheDir: File, olderThanMillis: Long = Long.MAX_VALUE) {
    if (!cacheDir.isDirectory) return
    runCatching {
      cacheDir.listFiles { f -> f.isDirectory && f.name.startsWith(DAYLIO_STAGING_PREFIX) }
        ?.forEach { dir ->
          if (dir.lastModified() < olderThanMillis) {
            dir.deleteRecursively()
          }
        }
    }.onFailure { err ->
      logger.log(Level.WARNING, "Failed to clean stale Daylio staging directory", err)
    }
  }

  internal suspend fun previewImportFromStream(
    inputStream: InputStream,
    existing: DaylioExistingData,
    config: DaylioPreviewConfig = DaylioPreviewConfig(),
  ): DaylioImportPreview = withContext(Dispatchers.IO) {
    val cancelled = BoundedArchiveIo.cancellationProbe()
    previewFromStreamBounded(inputStream, existing, config, cancelled)
  }

  internal fun previewImport(
    rawBytes: ByteArray,
    existing: DaylioExistingData,
    config: DaylioPreviewConfig = DaylioPreviewConfig(),
  ): DaylioImportPreview {
    if (rawBytes.size.toLong() > config.limits.maxArchiveBytes) {
      throw BoundedArchiveIo.limitExceeded("Daylioインポートファイル", config.limits.maxArchiveBytes)
    }
    return previewFromStreamBounded(ByteArrayInputStream(rawBytes), existing, config) { false }
  }

  private fun previewFromStreamBounded(
    inputStream: InputStream,
    existing: DaylioExistingData,
    config: DaylioPreviewConfig,
    isCancelled: () -> Boolean,
  ): DaylioImportPreview {
    val root = BoundedArchiveIo.resolveTempDir(config.stagingRoot)
    val stagingDir = File(root, "$DAYLIO_STAGING_PREFIX${UUID.randomUUID()}")
    check(stagingDir.mkdirs() || stagingDir.isDirectory) {
      "Daylioインポート作業ディレクトリを作成できませんでした。"
    }
    val spooled = File(stagingDir, "source.tmp")
    var keepStaging = false
    return try {
      BoundedArchiveIo.copyToFileBounded(
        input = inputStream,
        dest = spooled,
        bound = CopyBound(config.limits.maxArchiveBytes, config.limits.maxArchiveBytes, "Daylioインポートファイル"),
        isCancelled = isCancelled,
      )
      val warnings = mutableListOf<String>()
      val decodeCtx = ArchiveDecodeContext(stagingDir, config, warnings, isCancelled)
      val (format, parsed) = decodeSpooledSource(spooled, decodeCtx)
      val preview = buildImportPreview(
        batch = ParsedDaylioBatch(format, parsed, warnings, stagingDir),
        existing = existing,
        zoneId = config.zoneId,
      )
      if (preview.photoCount > 0) {
        runCatching {
          pruneUnreferencedStagedPhotos(stagingDir, preview.entriesToImport)
        }.onFailure { err ->
          logger.log(Level.WARNING, "Failed to prune unused staged Daylio photos", err)
        }
      }
      keepStaging = preview.photoCount > 0
      preview
    } finally {
      spooled.delete()
      if (!keepStaging) {
        stagingDir.deleteRecursively()
      }
    }
  }

  private fun pruneUnreferencedStagedPhotos(
    stagingDir: File,
    entriesToImport: List<ParsedDaylioEntry>,
  ) {
    val photosDir = File(stagingDir, "photos")
    if (!photosDir.isDirectory) return
    val referenced = entriesToImport
      .flatMap { it.attachedPhotoFiles }
      .mapTo(HashSet()) { it.canonicalFile }
    photosDir.listFiles()?.forEach { file ->
      if (file.canonicalFile !in referenced) {
        file.delete()
      }
    }
  }

  private fun parseZipSource(spooled: File, ctx: ArchiveDecodeContext): List<ParsedDaylioEntry> =
    try {
      FileInputStream(spooled).use { stream -> parseDaylioArchive(stream, ctx) }
    } catch (e: ZipException) {
      throw corruptArchive(e)
    } catch (e: EOFException) {
      throw corruptArchive(e)
    }

  private fun corruptArchive(cause: Exception) =
    IllegalArgumentException("DaylioバックアップZIPが破損または途中で切れているため読み込めません。", cause)

  private fun decodeSpooledSource(
    spooled: File,
    ctx: ArchiveDecodeContext,
  ): Pair<DaylioImportFormat, List<ParsedDaylioEntry>> {
    val head = BoundedArchiveIo.readPrefix(spooled, HEADER_SNIFF_BYTES)
    return try {
      when {
        BoundedArchiveIo.isZipHeader(head) -> {
          val entries = parseZipSource(spooled, ctx)
          DaylioImportFormat.DAYLIO_BACKUP to entries
        }
        looksLikeJsonOrBase64Daylio(head) -> {
          val bytes = FileInputStream(spooled).use {
            BoundedArchiveIo.readBoundedBytes(it, ctx.config.limits.maxJsonBytes, "Daylioバックアップ", ctx.isCancelled)
          }
          DaylioImportFormat.DAYLIO_BACKUP to parseDaylioJsonPayload(bytes, emptyMap(), ctx.config.zoneId, ctx.warnings)
        }
        else -> {
          val bytes = FileInputStream(spooled).use {
            BoundedArchiveIo.readBoundedBytes(it, ctx.config.limits.maxJsonBytes, "Daylio CSV", ctx.isCancelled)
          }
          DaylioImportFormat.CSV to parseCsv(bytes.toString(Charsets.UTF_8), ctx.config.zoneId, ctx.warnings)
        }
      }
    } catch (oom: OutOfMemoryError) {
      throw ArchiveLimitExceededException(
        "Daylioインポートファイルの解析に必要なメモリが不足しました。",
        LimitKind.OUT_OF_MEMORY,
        oom,
      )
    }
  }

  private fun buildImportPreview(
    batch: ParsedDaylioBatch,
    existing: DaylioExistingData,
    zoneId: ZoneId,
  ): DaylioImportPreview {
    val existingSignatures = existing.entries.map { entrySignature(it, zoneId) }.toSet()
    val newEntries = mutableListOf<ParsedDaylioEntry>()
    var duplicateCount = 0
    val seenBatchSignatures = HashSet<String>()

    for (item in batch.entries) {
      val sig = parsedSignature(item, zoneId)
      if (sig in existingSignatures || sig in seenBatchSignatures) {
        duplicateCount++
      } else {
        seenBatchSignatures.add(sig)
        newEntries.add(item)
      }
    }

    val existingMoodByName = existing.moods.associateBy { it.name.trim().lowercase(Locale.ROOT) }
    val missingMoods = linkedMapOf<String, ParsedDaylioMoodSpec>()
    for (item in newEntries) {
      val norm = item.moodName.trim().lowercase(Locale.ROOT)
      val matchedDefault = findDefaultMoodByTierOrName(existing.moods, item.moodName, item.moodYouGroupId)
      if (existingMoodByName[norm] == null && matchedDefault == null && norm.isNotBlank()) {
        missingMoods.putIfAbsent(norm, ParsedDaylioMoodSpec(item.moodName.trim(), item.moodYouGroupId))
      }
    }

    val existingActivityNames = existing.activities.map { it.name.trim().lowercase(Locale.ROOT) }.toSet()
    val missingActivities = newEntries
      .flatMap { it.activityNames }
      .map { it.trim() }
      .filter { it.isNotBlank() }
      .distinctBy { it.lowercase(Locale.ROOT) }
      .filter { it.lowercase(Locale.ROOT) !in existingActivityNames }

    val totalPhotos = newEntries.sumOf { it.attachedPhotoFiles.size }
    return DaylioImportPreview(
      format = batch.format,
      totalParsedEntries = batch.entries.size,
      newEntriesCount = newEntries.size,
      duplicateSkippedCount = duplicateCount,
      newMoodNames = missingMoods.values.map { it.name },
      newActivityNames = missingActivities,
      photoCount = totalPhotos,
      warnings = batch.warnings.distinct(),
      entriesToImport = newEntries,
      missingMoodSpecs = missingMoods.values.toList(),
      stagingDir = if (totalPhotos > 0) batch.stagingDir else null,
    )
  }

  suspend fun executeMergeImport(
    preview: DaylioImportPreview,
    database: MoodYouDatabase,
    filesDir: File?,
  ): DaylioImportResult = withContext(Dispatchers.IO) {
    preview.beginImportOrThrow()
    var committed = false
    try {
      if (preview.entriesToImport.isEmpty()) {
        committed = true
        return@withContext DaylioImportResult(
          importedEntries = 0,
          skippedDuplicates = preview.duplicateSkippedCount,
          createdMoods = 0,
          createdActivities = 0,
          importedPhotos = 0,
        )
      }

      MediaRestoreTransaction.processLock.withLock {
        val now = System.currentTimeMillis()
        val photosDir = filesDir?.let { File(it, "photos").apply { mkdirs() } }
        val photoCopies = copyPhotosOutsideTransaction(preview.entriesToImport, photosDir)
        val outcome = try {
          withContext(NonCancellable) {
            runMergeTransaction(preview, database, photoCopies, now).also { committed = true }
          }
        } catch (t: Throwable) {
          if (!committed) {
            photoCopies.copiedFiles.forEach { file -> runCatching { file.delete() } }
          }
          throw t
        }
        outcome.unusedPhotoFiles.forEach { file -> runCatching { file.delete() } }

        val state = outcome.state
        DaylioImportResult(
          importedEntries = state.importedEntries,
          skippedDuplicates = preview.duplicateSkippedCount,
          createdMoods = state.moodLookup.created,
          createdActivities = state.activityLookup.created,
          importedPhotos = state.importedPhotos,
          missingPhotos = photoCopies.missingCount,
        )
      }
    } finally {
      preview.finishImport(committed)
    }
  }

  private suspend fun runMergeTransaction(
    preview: DaylioImportPreview,
    database: MoodYouDatabase,
    photoCopies: PreparedPhotoCopies,
    now: Long,
  ): MergeTransactionOutcome = database.withTransaction {
    val moodLookup = insertMissingMoods(database.moodDao(), preview.missingMoodSpecs)
    val activityLookup = insertMissingActivities(database.activityDao(), preview.newActivityNames)
    val importState = MergeImportState(database.entryDao(), now, moodLookup, activityLookup)
    val unusedPhotoFiles = mutableListOf<File>()
    preview.entriesToImport.forEachIndexed { idx, item ->
      val drafts = photoCopies.byEntryIndex[idx].orEmpty()
      if (!importSingleEntry(item, drafts, importState)) {
        drafts.forEach { unusedPhotoFiles.add(it.destFile) }
      }
    }
    MergeTransactionOutcome(importState, unusedPhotoFiles)
  }

  private suspend fun importSingleEntry(
    item: ParsedDaylioEntry,
    drafts: List<CopiedPhotoDraft>,
    state: MergeImportState,
  ): Boolean {
    val resolvedMood = resolveTargetMood(state.moodLookup.byName, state.moodLookup.all, item) ?: return false
    val entryId = state.entryDao.insertEntry(
      EntryEntity(
        moodId = resolvedMood.id,
        timestampUtc = item.timestampUtc,
        logicalDate = item.logicalDate,
        noteTitle = item.noteTitle.trim(),
        noteText = item.noteText.trim(),
        isFavorite = item.isFavorite,
        createdAt = state.now,
        updatedAt = state.now,
      )
    )
    state.importedEntries++

    val crossRefs = item.activityNames
      .mapNotNull { state.activityLookup.byName[it.trim().lowercase(Locale.ROOT)]?.id }
      .distinct()
      .map { actId -> EntryActivityCrossRef(entryId = entryId, activityId = actId) }
    if (crossRefs.isNotEmpty()) {
      state.entryDao.insertCrossRefs(crossRefs)
    }

    if (drafts.isNotEmpty()) {
      val entities = drafts.map { draft ->
        EntryPhotoEntity(
          entryId = entryId,
          relativePath = draft.relativePath,
          width = 0,
          height = 0,
          sortOrder = draft.sortOrder,
          createdAt = state.now,
        )
      }
      state.entryDao.insertPhotos(entities)
      state.importedPhotos += entities.size
    }
    return true
  }

  private suspend fun insertMissingMoods(
    moodDao: MoodDao,
    missingSpecs: List<ParsedDaylioMoodSpec>,
  ): MoodLookup {
    val allMoods = moodDao.getAllMoods().toMutableList()
    val moodMap = allMoods.associateBy { it.name.trim().lowercase(Locale.ROOT) }.toMutableMap()
    var nextMoodSort = (allMoods.maxOfOrNull { it.sortOrder } ?: 0) + 1
    var created = 0
    for (spec in missingSpecs) {
      val key = spec.name.trim().lowercase(Locale.ROOT)
      if (key in moodMap) continue
      val group = spec.moodYouGroupId.coerceIn(1, 5)
      val id = moodDao.insertMood(
        MoodEntity(
          groupId = group,
          name = spec.name.trim(),
          iconKey = "mood_$group",
          sortOrder = nextMoodSort++,
          isArchived = false,
          isDefault = false,
        )
      )
      val inserted = MoodEntity(
        id = id,
        groupId = group,
        name = spec.name.trim(),
        iconKey = "mood_$group",
        sortOrder = nextMoodSort - 1,
      )
      moodMap[key] = inserted
      allMoods.add(inserted)
      created++
    }
    return MoodLookup(moodMap, allMoods, created)
  }

  private suspend fun insertMissingActivities(
    activityDao: ActivityDao,
    newNames: List<String>,
  ): ActivityLookup {
    val groups = activityDao.getAllGroups()
    val defaultGroupId = groups.firstOrNull { !it.isArchived }?.id
      ?: activityDao.insertGroup(ActivityGroupEntity(name = "インポート", sortOrder = 99))
    val allActs = activityDao.getAllActivities()
    val activityMap = allActs.associateBy { it.name.trim().lowercase(Locale.ROOT) }.toMutableMap()
    var nextActSort = (allActs.maxOfOrNull { it.sortOrder } ?: 0) + 1
    var created = 0
    for (actName in newNames) {
      val key = actName.trim().lowercase(Locale.ROOT)
      if (key in activityMap) continue
      val newId = activityDao.insertActivity(
        ActivityEntity(groupId = defaultGroupId, name = actName.trim(), iconKey = "star", sortOrder = nextActSort++)
      )
      activityMap[key] = ActivityEntity(
        id = newId,
        groupId = defaultGroupId,
        name = actName.trim(),
        iconKey = "star",
        sortOrder = nextActSort - 1,
      )
      created++
    }
    return ActivityLookup(activityMap, created)
  }

  private fun resolveTargetMood(
    moodMap: Map<String, MoodEntity>,
    allMoods: List<MoodEntity>,
    item: ParsedDaylioEntry,
  ): MoodEntity? =
    moodMap[item.moodName.trim().lowercase(Locale.ROOT)]
      ?: findDefaultMoodByTierOrName(allMoods, item.moodName, item.moodYouGroupId)
      ?: allMoods.firstOrNull { it.groupId == 3 }
      ?: allMoods.firstOrNull()

  private fun safeImageExtension(name: String): String =
    name.substringAfterLast('.', "").lowercase(Locale.ROOT).takeIf { it in IMAGE_EXTENSIONS } ?: "jpg"

  /**
   * Daylio stores photos under `assets/photos/.../<checksum>` without an extension; older exports and
   * hand-made archives use regular image names. Content is verified by [sniffImageExtension].
   */
  private fun isCandidateImageEntry(lowerName: String): Boolean {
    val baseName = lowerName.substringAfterLast('/')
    val extension = baseName.substringAfterLast('.', "")
    return extension in IMAGE_NAME_EXTENSIONS ||
      (lowerName.startsWith("assets/photos/") && extension.isEmpty() && baseName.isNotEmpty())
  }

  /** Returns the file extension matching the image signature, or null when [file] is not an image. */
  internal fun sniffImageExtension(file: File): String? {
    val head = BoundedArchiveIo.readPrefix(file, IMAGE_SNIFF_BYTES)
    return IMAGE_SIGNATURES.firstOrNull { (_, matches) -> matches(head) }?.first
  }

  private fun ByteArray.hasBytesAt(offset: Int, vararg expected: Int): Boolean =
    size >= offset + expected.size && expected.indices.all { this[offset + it] == expected[it].toByte() }

  private fun ByteArray.hasAsciiAt(offset: Int, text: String): Boolean =
    size >= offset + text.length && text.indices.all { this[offset + it] == text[it].code.toByte() }

  private fun copySingleStagedPhoto(
    stagedFile: File,
    photosDir: File,
    copiedFiles: MutableList<File>,
  ): File {
    val fileName = "daylio_${UUID.randomUUID()}.${safeImageExtension(stagedFile.name)}"
    val dest = File(photosDir, fileName)
    copiedFiles.add(dest)
    try {
      stagedFile.inputStream().use { input ->
        dest.outputStream().buffered(BoundedArchiveIo.IO_STREAM_BUFFER_SIZE).use { output ->
          input.copyTo(output, BoundedArchiveIo.BUFFER_SIZE)
        }
      }
      return dest
    } catch (t: Throwable) {
      dest.delete()
      copiedFiles.remove(dest)
      throw t
    }
  }

  private suspend fun copyPhotosOutsideTransaction(
    entries: List<ParsedDaylioEntry>,
    photosDir: File?,
  ): PreparedPhotoCopies {
    val copiedFiles = mutableListOf<File>()
    val byEntryIndex = hashMapOf<Int, List<CopiedPhotoDraft>>()
    var missing = 0
    try {
      for ((entryIdx, item) in entries.withIndex()) {
        if (item.attachedPhotoFiles.isEmpty()) continue
        if (photosDir == null) {
          missing += item.attachedPhotoFiles.size
          continue
        }
        val drafts = mutableListOf<CopiedPhotoDraft>()
        item.attachedPhotoFiles.forEachIndexed { photoIdx, stagedFile ->
          currentCoroutineContext().ensureActive()
          if (!stagedFile.isFile) {
            missing++
          } else {
            val destFile = copySingleStagedPhoto(stagedFile, photosDir, copiedFiles)
            drafts.add(CopiedPhotoDraft(destFile, "photos/${destFile.name}", photoIdx))
          }
        }
        if (drafts.isNotEmpty()) {
          byEntryIndex[entryIdx] = drafts
        }
      }
      return PreparedPhotoCopies(byEntryIndex, copiedFiles, missing)
    } catch (t: Throwable) {
      copiedFiles.forEach { file -> runCatching { file.delete() } }
      throw t
    }
  }

  private fun parseCsv(
    rawText: String,
    zoneId: ZoneId,
    warnings: MutableList<String>,
  ): List<ParsedDaylioEntry> {
    val clean = rawText.removePrefix("\uFEFF")
    val rows = parseRfc4180Csv(clean)
    if (rows.size < 2) {
      warnings.add("CSVに行データが含まれていません。")
      return emptyList()
    }
    val headers = rows.first().mapIndexed { idx, col ->
      col.trim().lowercase(Locale.ROOT) to idx
    }.toMap()

    val idxFullDate = headers["full_date"] ?: headers["date"]
    val idxTime = headers["time"]
    val idxMood = headers["mood"]
    val idxMoodLevel = headers["mood_level"]
    val idxActivities = headers["activities"]
    val idxTitle = headers["note_title"]
    val idxNote = headers["note"]
    val idxFavorite = headers["is_favorite"]

    if (idxFullDate == null || idxMood == null) {
      warnings.add("CSVヘッダー（full_date / mood）が見つかりません。")
      return emptyList()
    }

    val result = mutableListOf<ParsedDaylioEntry>()
    for (rowIdx in 1 until rows.size) {
      val row = rows[rowIdx]
      val rawDate = row.getOrNull(idxFullDate)?.trim().orEmpty()
      val rawMood = row.getOrNull(idxMood)?.trim().orEmpty()
      if (rawDate.isBlank() || rawMood.isBlank()) continue

      val date = parseFlexibleDate(rawDate)
      if (date == null) {
        warnings.add("${rowIdx + 1}行目の日付を解釈できませんでした: $rawDate")
        continue
      }
      val rawTime = idxTime?.let { row.getOrNull(it)?.trim() }.orEmpty()
      val time = parseFlexibleTime(rawTime) ?: LocalTime.NOON
      val timestamp = ZonedDateTime.of(date, time, zoneId).toInstant().toEpochMilli()

      val rawActivities = idxActivities?.let { row.getOrNull(it) }.orEmpty()
      val activities = rawActivities
        .split('|', '｜')
        .map { it.trim() }
        .filter { it.isNotBlank() }

      val explicitLevel = idxMoodLevel?.let { row.getOrNull(it)?.trim()?.toIntOrNull() }
      val tier = explicitLevel?.coerceIn(1, 5) ?: inferMoodTierFromName(rawMood)
      val title = idxTitle?.let { row.getOrNull(it) }.orEmpty()
      val note = idxNote?.let { row.getOrNull(it) }.orEmpty()
      val isFav = idxFavorite?.let { row.getOrNull(it)?.trim().equals("true", ignoreCase = true) } ?: false

      result.add(
        ParsedDaylioEntry(
          logicalDate = LogicalDateHelper.toDateString(date),
          timestampUtc = timestamp,
          moodName = rawMood,
          moodYouGroupId = tier,
          activityNames = activities,
          noteTitle = title,
          noteText = note,
          isFavorite = isFav,
        )
      )
    }
    return result
  }

  private fun parseDaylioArchive(
    zipStream: InputStream,
    ctx: ArchiveDecodeContext,
  ): List<ParsedDaylioEntry> {
    var payloadBytes: ByteArray? = null
    val staging = ImageStaging(File(ctx.stagingDir, "photos").apply { mkdirs() })

    BoundedZipReader(ctx.config.limits, ctx.isCancelled).forEachEntry(zipStream) { entry, entryStream ->
      val lower = entry.name.lowercase(Locale.ROOT)
      if (lower.endsWith(".daylio") || lower.endsWith("backup.json")) {
        payloadBytes = entryStream.readBytes(ctx.config.limits.maxJsonBytes, entry.name)
      } else if (isCandidateImageEntry(lower)) {
        stageCandidateImage(entry.name, entryStream, staging, ctx.config.limits.maxSingleMediaBytes)
      }
    }
    if (staging.rejectedCount > 0) {
      ctx.warnings.add("画像として認識できない添付ファイル ${staging.rejectedCount} 件をスキップしました。")
    }

    val payload = payloadBytes
    if (payload == null) {
      ctx.warnings.add("バックアップZIP内に backup.daylio が見つかりませんでした。")
      return emptyList()
    }
    return parseDaylioJsonPayload(payload, staging.byLowercaseName, ctx.config.zoneId, ctx.warnings)
  }

  /** Staged archive images keyed by lowercase entry path and lowercase base name. */
  private class ImageStaging(val dir: File) {
    val byLowercaseName = mutableMapOf<String, File>()
    var nextIndex = 0
    var rejectedCount = 0
  }

  private fun stageCandidateImage(
    entryName: String,
    entryStream: BoundedZipEntryStream,
    staging: ImageStaging,
    maxBytes: Long,
  ) {
    val index = staging.nextIndex++
    val rawFile = File(staging.dir, "staged_$index.tmp")
    entryStream.copyToFile(rawFile, maxBytes, entryName)
    val extension = sniffImageExtension(rawFile)
    if (extension == null) {
      rawFile.delete()
      staging.rejectedCount++
      return
    }
    val stagedFile = File(staging.dir, "staged_$index.$extension")
    if (!rawFile.renameTo(stagedFile)) {
      rawFile.copyTo(stagedFile, overwrite = true)
      rawFile.delete()
    }
    val lowerName = entryName.lowercase(Locale.ROOT)
    staging.byLowercaseName[lowerName.substringAfterLast('/')] = stagedFile
    staging.byLowercaseName[lowerName] = stagedFile
  }

  private class DaylioLookups(
    backup: RawDaylioBackupJson,
    val archiveImages: Map<String, File>,
    val zoneId: ZoneId,
  ) {
    val moodById = backup.customMoods.associateBy { it.id }
    val tagById = backup.tags.associateBy { it.id }
    val assetById = backup.assets.associateBy { it.id }
  }

  private fun parseDaylioJsonPayload(
    rawBytes: ByteArray,
    archiveImages: Map<String, File>,
    zoneId: ZoneId,
    warnings: MutableList<String>,
  ): List<ParsedDaylioEntry> {
    val backup = decodeDaylioBackup(rawBytes, warnings) ?: return emptyList()
    val lookups = DaylioLookups(backup, archiveImages, zoneId)
    return backup.dayEntries.mapNotNull { raw ->
      resolveEntryDate(raw, zoneId)?.let { localDate -> toParsedEntry(raw, localDate, lookups) }
    }
  }

  private fun decodeDaylioBackup(rawBytes: ByteArray, warnings: MutableList<String>): RawDaylioBackupJson? {
    val trimmed = rawBytes.toString(Charsets.UTF_8).removePrefix("\uFEFF").trim()
    val jsonText = if (trimmed.startsWith("{")) {
      trimmed
    } else {
      runCatching {
        Base64.getMimeDecoder().decode(trimmed).toString(Charsets.UTF_8).removePrefix("\uFEFF")
      }.getOrElse {
        warnings.add("Daylioバックアップのデコードに失敗しました。")
        return null
      }
    }
    return runCatching {
      json.decodeFromString<RawDaylioBackupJson>(jsonText)
    }.getOrElse { e ->
      warnings.add("Daylio JSONの解析に失敗しました: ${e.message}")
      null
    }
  }

  /** Uses the calendar fields when all are present and valid, otherwise the `datetime` instant. */
  private fun resolveEntryDate(raw: RawDaylioEntry, zoneId: ZoneId): LocalDate? {
    val year = raw.year?.takeIf { it > 0 }
    val month = raw.month
    val day = raw.day
    // Out-of-range values throw instead of being clamped, so they fall back to `datetime`.
    if (year != null && month != null && day != null) {
      runCatching { LocalDate.of(year, month + 1, day) }
        .getOrNull()
        ?.let { return it }
    }
    if (raw.datetime <= 0L) return null
    return runCatching { Instant.ofEpochMilli(raw.datetime).atZone(zoneId).toLocalDate() }.getOrNull()
  }

  private fun toParsedEntry(raw: RawDaylioEntry, localDate: LocalDate, lookups: DaylioLookups): ParsedDaylioEntry {
    val timestamp = if (raw.datetime > 0L) {
      raw.datetime
    } else {
      ZonedDateTime.of(
        localDate,
        LocalTime.of(raw.hour.coerceIn(0, 23), raw.minute.coerceIn(0, 59)),
        lookups.zoneId,
      ).toInstant().toEpochMilli()
    }

    val rawMood = lookups.moodById[raw.mood]
    // Daylio's mood_group_id is 1 (rad) .. 5 (awful); MoodYou uses 5 (最高) .. 1 (最悪).
    val moodYouGroupId = rawMood?.let { (6 - it.mood_group_id).coerceIn(1, 5) } ?: 3
    val moodName = rawMood?.custom_name?.takeIf { it.isNotBlank() }
      ?: defaultJapaneseMoodNameForTier(moodYouGroupId)

    return ParsedDaylioEntry(
      logicalDate = LogicalDateHelper.toDateString(localDate),
      timestampUtc = timestamp,
      moodName = moodName,
      moodYouGroupId = moodYouGroupId,
      activityNames = raw.tags.mapNotNull { tagId -> lookups.tagById[tagId]?.name?.takeIf { it.isNotBlank() } },
      noteTitle = stripBasicHtml(raw.note_title),
      noteText = stripBasicHtml(raw.note),
      isFavorite = raw.isFavorite,
      attachedPhotoFiles = raw.assets.mapNotNull { assetId ->
        lookups.assetById[assetId]?.let { resolveArchiveImage(lookups.archiveImages, it) }
      },
    )
  }

  /** Finds the staged image for [asset] by checksum or id, with or without an image extension. */
  private fun resolveArchiveImage(archiveImages: Map<String, File>, asset: RawDaylioAsset): File? {
    val stems = listOfNotNull(
      asset.checksum.takeIf { it.isNotBlank() }?.lowercase(Locale.ROOT),
      asset.id.takeIf { it > 0L }?.toString(),
    )
    return stems.firstNotNullOfOrNull { stem ->
      archiveImages[stem] ?: IMAGE_NAME_EXTENSIONS.firstNotNullOfOrNull { archiveImages["$stem.$it"] }
    }
  }

  internal fun parseRfc4180Csv(input: String): List<List<String>> {
    val csv = CsvRecordBuilder()
    var i = 0
    while (i < input.length) {
      i += if (csv.consume(input[i], input.getOrNull(i + 1))) 2 else 1
    }
    return csv.build()
  }

  private class CsvRecordBuilder {
    private val rows = mutableListOf<List<String>>()
    private val row = mutableListOf<String>()
    private val field = StringBuilder()
    private var inQuotes = false

    /** Handles [ch]; returns true when [next] was consumed as part of it. */
    fun consume(ch: Char, next: Char?): Boolean =
      if (inQuotes) consumeQuoted(ch, next) else consumeUnquoted(ch, next)

    fun build(): List<List<String>> {
      if (field.isNotEmpty() || row.isNotEmpty()) endRecord()
      return rows
    }

    private fun consumeQuoted(ch: Char, next: Char?): Boolean = when {
      ch == '"' && next == '"' -> {
        field.append('"')
        true
      }
      ch == '"' -> {
        inQuotes = false
        false
      }
      else -> {
        field.append(ch)
        false
      }
    }

    private fun consumeUnquoted(ch: Char, next: Char?): Boolean {
      when (ch) {
        // A quote opens a quoted field only at the start of a field; elsewhere it is literal text.
        '"' -> if (field.isEmpty()) inQuotes = true else field.append(ch)
        ',' -> endField()
        // CRLF, LF and a lone CR (classic Mac) all end a record.
        '\r', '\n' -> {
          endRecord()
          return ch == '\r' && next == '\n'
        }
        else -> field.append(ch)
      }
      return false
    }

    private fun endField() {
      row.add(field.toString())
      field.setLength(0)
    }

    private fun endRecord() {
      endField()
      rows.add(row.toList())
      row.clear()
    }
  }

  private fun parseFlexibleDate(raw: String): LocalDate? {
    val candidates = listOf(
      DateTimeFormatter.ISO_LOCAL_DATE,
      DateTimeFormatter.ofPattern("yyyy/MM/dd"),
      DateTimeFormatter.ofPattern("yyyy-M-d"),
    )
    for (fmt in candidates) {
      val parsed = runCatching { LocalDate.parse(raw, fmt) }.getOrNull()
      if (parsed != null) return parsed
    }
    return null
  }

  private fun parseFlexibleTime(raw: String): LocalTime? {
    if (raw.isBlank()) return null
    val normalized = raw.trim().uppercase(Locale.US)
    return runCatching { LocalTime.parse(normalized, time24Formatter) }.getOrNull()
      ?: runCatching { LocalTime.parse(normalized, time12Formatter) }.getOrNull()
  }

  private fun inferMoodTierFromName(moodName: String): Int {
    return when (moodName.trim().lowercase(Locale.ROOT)) {
      "rad", "great", "awesome", "amazing", "最高", "さいこう" -> 5
      "good", "happy", "nice", "良い", "よい", "いい" -> 4
      "meh", "okay", "ok", "neutral", "normal", "普通", "ふつう" -> 3
      "bad", "down", "sad", "tired", "悪い", "わるい" -> 2
      "awful", "terrible", "horrible", "angry", "最悪", "さいあく" -> 1
      else -> 3
    }
  }

  private fun defaultJapaneseMoodNameForTier(tier: Int): String = when (tier) {
    5 -> "最高"
    4 -> "良い"
    3 -> "普通"
    2 -> "悪い"
    else -> "最悪"
  }

  private fun findDefaultMoodByTierOrName(
    moods: List<MoodEntity>,
    importedName: String,
    moodYouGroupId: Int,
  ): MoodEntity? {
    val normalized = importedName.trim().lowercase(Locale.ROOT)
    val exact = moods.firstOrNull { it.name.trim().lowercase(Locale.ROOT) == normalized }
    if (exact != null) return exact

    val standardSynonyms = setOf(
      "rad", "good", "meh", "bad", "awful",
      "最高", "良い", "普通", "ふつう", "悪い", "最悪",
    )
    return if (normalized in standardSynonyms) {
      moods.firstOrNull { it.groupId == moodYouGroupId && it.isDefault }
        ?: moods.firstOrNull { it.groupId == moodYouGroupId }
    } else {
      null
    }
  }

  private fun stripBasicHtml(raw: String): String {
    if (raw.isBlank()) return ""
    return raw
      .replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("</p>", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("<li[^>]*>", RegexOption.IGNORE_CASE), "- ")
      .replace(Regex("</li>", RegexOption.IGNORE_CASE), "\n")
      .replace(Regex("</?(b|strong)>", RegexOption.IGNORE_CASE), "**")
      .replace(Regex("</?(i|em)>", RegexOption.IGNORE_CASE), "*")
      .replace(Regex("</?(s|del|strike)>", RegexOption.IGNORE_CASE), "~~")
      .replace(Regex("<[^>]+>"), "")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&nbsp;", " ")
      // Last, so an escaped entity such as "&amp;lt;" stays the literal text "&lt;".
      .replace("&amp;", "&")
      .trim()
  }

  private fun entrySignature(item: EntryWithDetails, zoneId: ZoneId): String {
    val time = LogicalDateHelper.formatTime(item.entry.timestampUtc, zoneId)
    return "${item.entry.logicalDate}|$time|${item.mood.groupId}|${item.entry.noteTitle.trim()}|${item.entry.noteText.trim()}"
  }

  private fun parsedSignature(item: ParsedDaylioEntry, zoneId: ZoneId): String {
    val time = LogicalDateHelper.formatTime(item.timestampUtc, zoneId)
    return "${item.logicalDate}|$time|${item.moodYouGroupId}|${item.noteTitle.trim()}|${item.noteText.trim()}"
  }

  private fun looksLikeJsonOrBase64Daylio(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return false
    val prefixLen = minOf(HEADER_SNIFF_BYTES, bytes.size)
    val head = bytes.copyOfRange(0, prefixLen).toString(Charsets.UTF_8)
      .removePrefix("\uFEFF")
      .trimStart()
    return head.startsWith("{") || head.startsWith("eyJ")
  }
}
