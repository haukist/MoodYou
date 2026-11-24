package io.github.haukist.moodyou.data.importer

import androidx.room.withTransaction
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.EntryActivityCrossRef
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.domain.LogicalDateHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.util.Base64
import java.util.Locale
import java.util.UUID
import java.util.zip.ZipInputStream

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
  val attachedPhotoBytes: List<ByteArray> = emptyList(),
)

data class DaylioImportPreview(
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
)

data class DaylioImportResult(
  val importedEntries: Int,
  val skippedDuplicates: Int,
  val createdMoods: Int,
  val createdActivities: Int,
  val importedPhotos: Int,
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
  val day: Int = 1,
  val month: Int = 0,
  val year: Int = 2024,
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
  private val json = Json {
    ignoreUnknownKeys = true
    isLenient = true
  }

  private val time24Formatter = DateTimeFormatter.ofPattern("H:mm", Locale.US)
  private val time12Formatter = DateTimeFormatter.ofPattern("h:mm a", Locale.US)

  fun previewImport(
    rawBytes: ByteArray,
    existingEntries: List<EntryWithDetails>,
    existingMoods: List<MoodEntity>,
    existingActivities: List<ActivityEntity>,
    zoneId: ZoneId = ZoneId.systemDefault(),
  ): DaylioImportPreview {
    val warnings = mutableListOf<String>()
    val (format, parsed) = when {
      looksLikeZip(rawBytes) -> DaylioImportFormat.DAYLIO_BACKUP to parseDaylioArchive(rawBytes, zoneId, warnings)
      looksLikeJsonOrBase64Daylio(rawBytes) ->
        DaylioImportFormat.DAYLIO_BACKUP to parseDaylioJsonPayload(rawBytes, emptyMap(), zoneId, warnings)
      else -> DaylioImportFormat.CSV to parseCsv(rawBytes.toString(Charsets.UTF_8), zoneId, warnings)
    }

    val existingSignatures = existingEntries.map { entrySignature(it, zoneId) }.toSet()
    val newEntries = mutableListOf<ParsedDaylioEntry>()
    var duplicateCount = 0
    val seenBatchSignatures = HashSet<String>()

    for (item in parsed) {
      val sig = parsedSignature(item, zoneId)
      if (sig in existingSignatures || sig in seenBatchSignatures) {
        duplicateCount++
      } else {
        seenBatchSignatures.add(sig)
        newEntries.add(item)
      }
    }

    val existingMoodByName = existingMoods.associateBy { it.name.trim().lowercase(Locale.ROOT) }
    val missingMoods = linkedMapOf<String, ParsedDaylioMoodSpec>()
    for (item in newEntries) {
      val norm = item.moodName.trim().lowercase(Locale.ROOT)
      val matchedDefault = findDefaultMoodByTierOrName(existingMoods, item.moodName, item.moodYouGroupId)
      if (existingMoodByName[norm] == null && matchedDefault == null && norm.isNotBlank()) {
        missingMoods.putIfAbsent(norm, ParsedDaylioMoodSpec(item.moodName.trim(), item.moodYouGroupId))
      }
    }

    val existingActivityNames = existingActivities.map { it.name.trim().lowercase(Locale.ROOT) }.toSet()
    val missingActivities = newEntries
      .flatMap { it.activityNames }
      .map { it.trim() }
      .filter { it.isNotBlank() }
      .distinctBy { it.lowercase(Locale.ROOT) }
      .filter { it.lowercase(Locale.ROOT) !in existingActivityNames }

    return DaylioImportPreview(
      format = format,
      totalParsedEntries = parsed.size,
      newEntriesCount = newEntries.size,
      duplicateSkippedCount = duplicateCount,
      newMoodNames = missingMoods.values.map { it.name },
      newActivityNames = missingActivities,
      photoCount = newEntries.sumOf { it.attachedPhotoBytes.size },
      warnings = warnings.distinct(),
      entriesToImport = newEntries,
      missingMoodSpecs = missingMoods.values.toList(),
    )
  }

  suspend fun executeMergeImport(
    preview: DaylioImportPreview,
    database: MoodYouDatabase,
    filesDir: File?,
  ): DaylioImportResult = withContext(Dispatchers.IO) {
    if (preview.entriesToImport.isEmpty()) {
      return@withContext DaylioImportResult(
        importedEntries = 0,
        skippedDuplicates = preview.duplicateSkippedCount,
        createdMoods = 0,
        createdActivities = 0,
        importedPhotos = 0,
      )
    }

    var createdMoods = 0
    var createdActivities = 0
    var importedPhotos = 0
    var importedEntries = 0

    database.withTransaction {
      val moodDao = database.moodDao()
      val activityDao = database.activityDao()
      val entryDao = database.entryDao()

      val moodMap = moodDao.getAllMoods().associateBy { it.name.trim().lowercase(Locale.ROOT) }.toMutableMap()
      val allMoods = moodDao.getAllMoods().toMutableList()
      var nextMoodSort = (allMoods.maxOfOrNull { it.sortOrder } ?: 0) + 1

      for (spec in preview.missingMoodSpecs) {
        val key = spec.name.trim().lowercase(Locale.ROOT)
        if (key !in moodMap) {
          val id = moodDao.insertMood(
            MoodEntity(
              groupId = spec.moodYouGroupId.coerceIn(1, 5),
              name = spec.name.trim(),
              iconKey = "mood_${spec.moodYouGroupId.coerceIn(1, 5)}",
              sortOrder = nextMoodSort++,
              isArchived = false,
              isDefault = false,
            )
          )
          val inserted = MoodEntity(
            id = id,
            groupId = spec.moodYouGroupId.coerceIn(1, 5),
            name = spec.name.trim(),
            iconKey = "mood_${spec.moodYouGroupId.coerceIn(1, 5)}",
            sortOrder = nextMoodSort - 1,
          )
          moodMap[key] = inserted
          allMoods.add(inserted)
          createdMoods++
        }
      }

      val groups = activityDao.getAllGroups()
      val defaultGroupId = groups.firstOrNull { !it.isArchived }?.id
        ?: activityDao.insertGroup(ActivityGroupEntity(name = "インポート", sortOrder = 99))

      val activityMap = activityDao.getAllActivities()
        .associateBy { it.name.trim().lowercase(Locale.ROOT) }
        .toMutableMap()
      var nextActSort = (activityDao.getAllActivities().maxOfOrNull { it.sortOrder } ?: 0) + 1

      for (actName in preview.newActivityNames) {
        val key = actName.trim().lowercase(Locale.ROOT)
        if (key !in activityMap) {
          val newId = activityDao.insertActivity(
            ActivityEntity(
              groupId = defaultGroupId,
              name = actName.trim(),
              iconKey = "star",
              sortOrder = nextActSort++,
            )
          )
          activityMap[key] = ActivityEntity(
            id = newId,
            groupId = defaultGroupId,
            name = actName.trim(),
            iconKey = "star",
            sortOrder = nextActSort - 1,
          )
          createdActivities++
        }
      }

      val photosDir = filesDir?.let { File(it, "photos").apply { mkdirs() } }
      val now = System.currentTimeMillis()

      for (item in preview.entriesToImport) {
        val resolvedMood = moodMap[item.moodName.trim().lowercase(Locale.ROOT)]
          ?: findDefaultMoodByTierOrName(allMoods, item.moodName, item.moodYouGroupId)
          ?: allMoods.firstOrNull { it.groupId == 3 }
          ?: allMoods.firstOrNull()
          ?: continue

        val entryId = entryDao.insertEntry(
          EntryEntity(
            moodId = resolvedMood.id,
            timestampUtc = item.timestampUtc,
            logicalDate = item.logicalDate,
            noteTitle = item.noteTitle.trim(),
            noteText = item.noteText.trim(),
            isFavorite = item.isFavorite,
            createdAt = now,
            updatedAt = now,
          )
        )
        importedEntries++

        val crossRefs = item.activityNames
          .mapNotNull { activityMap[it.trim().lowercase(Locale.ROOT)]?.id }
          .distinct()
          .map { actId -> EntryActivityCrossRef(entryId = entryId, activityId = actId) }
        if (crossRefs.isNotEmpty()) {
          entryDao.insertCrossRefs(crossRefs)
        }

        if (photosDir != null && item.attachedPhotoBytes.isNotEmpty()) {
          val photoEntities = item.attachedPhotoBytes.mapIndexedNotNull { idx, bytes ->
            runCatching {
              val fileName = "daylio_${UUID.randomUUID()}.jpg"
              File(photosDir, fileName).writeBytes(bytes)
              EntryPhotoEntity(
                entryId = entryId,
                relativePath = "photos/$fileName",
                width = 0,
                height = 0,
                sortOrder = idx,
                createdAt = now,
              )
            }.getOrNull()
          }
          if (photoEntities.isNotEmpty()) {
            entryDao.insertPhotos(photoEntities)
            importedPhotos += photoEntities.size
          }
        }
      }
    }

    DaylioImportResult(
      importedEntries = importedEntries,
      skippedDuplicates = preview.duplicateSkippedCount,
      createdMoods = createdMoods,
      createdActivities = createdActivities,
      importedPhotos = importedPhotos,
    )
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
    zipBytes: ByteArray,
    zoneId: ZoneId,
    warnings: MutableList<String>,
  ): List<ParsedDaylioEntry> {
    var payloadBytes: ByteArray? = null
    val imageEntries = mutableMapOf<String, ByteArray>()

    ZipInputStream(ByteArrayInputStream(zipBytes)).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (!entry.isDirectory) {
          val lower = entry.name.lowercase(Locale.ROOT)
          val content = zis.readBytes()
          if (lower.endsWith(".daylio") || lower.endsWith("backup.json")) {
            payloadBytes = content
          } else if (lower.endsWith(".jpg") || lower.endsWith(".jpeg") || lower.endsWith(".png")) {
            val baseName = entry.name.substringAfterLast('/')
            imageEntries[baseName] = content
            imageEntries[entry.name] = content
          }
        }
        entry = zis.nextEntry
      }
    }

    val payload = payloadBytes
    if (payload == null) {
      warnings.add("バックアップZIP内に backup.daylio が見つかりませんでした。")
      return emptyList()
    }
    return parseDaylioJsonPayload(payload, imageEntries, zoneId, warnings)
  }

  private fun parseDaylioJsonPayload(
    rawBytes: ByteArray,
    archiveImages: Map<String, ByteArray>,
    zoneId: ZoneId,
    warnings: MutableList<String>,
  ): List<ParsedDaylioEntry> {
    val trimmed = rawBytes.toString(Charsets.UTF_8).trim()
    val jsonText = if (trimmed.startsWith("{")) {
      trimmed
    } else {
      runCatching {
        Base64.getMimeDecoder().decode(trimmed).toString(Charsets.UTF_8)
      }.getOrElse {
        warnings.add("Daylioバックアップのデコードに失敗しました。")
        return emptyList()
      }
    }

    val backup = runCatching {
      json.decodeFromString<RawDaylioBackupJson>(jsonText)
    }.getOrElse { e ->
      warnings.add("Daylio JSONの解析に失敗しました: ${e.message}")
      return emptyList()
    }

    val moodById = backup.customMoods.associateBy { it.id }
    val tagById = backup.tags.associateBy { it.id }
    val assetById = backup.assets.associateBy { it.id }

    return backup.dayEntries.mapNotNull { raw ->
      val localDate = runCatching {
        LocalDate.of(raw.year, (raw.month + 1).coerceIn(1, 12), raw.day.coerceIn(1, 31))
      }.getOrNull() ?: run {
        if (raw.datetime > 0L) {
          Instant.ofEpochMilli(raw.datetime).atZone(zoneId).toLocalDate()
        } else {
          return@mapNotNull null
        }
      }

      val timestamp = if (raw.datetime > 0L) {
        raw.datetime
      } else {
        ZonedDateTime.of(
          localDate,
          LocalTime.of(raw.hour.coerceIn(0, 23), raw.minute.coerceIn(0, 59)),
          zoneId,
        ).toInstant().toEpochMilli()
      }

      val rawMood = moodById[raw.mood]
      // Daylio's mood_group_id is 1 (rad) .. 5 (awful); MoodYou uses 5 (最高) .. 1 (最悪).
      val moodYouGroupId = rawMood?.let { (6 - it.mood_group_id).coerceIn(1, 5) } ?: 3
      val moodName = rawMood?.custom_name?.takeIf { it.isNotBlank() }
        ?: defaultJapaneseMoodNameForTier(moodYouGroupId)

      val activityNames = raw.tags.mapNotNull { tagId -> tagById[tagId]?.name?.takeIf { it.isNotBlank() } }

      val attachedBytes = raw.assets.mapNotNull { assetId ->
        val asset = assetById[assetId] ?: return@mapNotNull null
        archiveImages[asset.checksum]
          ?: archiveImages["${asset.checksum}.jpg"]
          ?: archiveImages["${asset.id}.jpg"]
      }

      ParsedDaylioEntry(
        logicalDate = LogicalDateHelper.toDateString(localDate),
        timestampUtc = timestamp,
        moodName = moodName,
        moodYouGroupId = moodYouGroupId,
        activityNames = activityNames,
        noteTitle = stripBasicHtml(raw.note_title),
        noteText = stripBasicHtml(raw.note),
        isFavorite = raw.isFavorite,
        attachedPhotoBytes = attachedBytes,
      )
    }
  }

  internal fun parseRfc4180Csv(input: String): List<List<String>> {
    val rows = mutableListOf<List<String>>()
    var currentRow = mutableListOf<String>()
    val currentField = StringBuilder()
    var inQuotes = false
    var i = 0
    while (i < input.length) {
      val ch = input[i]
      if (inQuotes) {
        if (ch == '"') {
          if (i + 1 < input.length && input[i + 1] == '"') {
            currentField.append('"')
            i++
          } else {
            inQuotes = false
          }
        } else {
          currentField.append(ch)
        }
      } else {
        when (ch) {
          '"' -> inQuotes = true
          ',' -> {
            currentRow.add(currentField.toString())
            currentField.setLength(0)
          }
          '\r' -> {
            // Skip CR before LF
          }
          '\n' -> {
            currentRow.add(currentField.toString())
            rows.add(currentRow)
            currentRow = mutableListOf()
            currentField.setLength(0)
          }
          else -> currentField.append(ch)
        }
      }
      i++
    }
    if (currentField.isNotEmpty() || currentRow.isNotEmpty()) {
      currentRow.add(currentField.toString())
      rows.add(currentRow)
    }
    return rows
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
      .replace("&amp;", "&")
      .replace("&lt;", "<")
      .replace("&gt;", ">")
      .replace("&nbsp;", " ")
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

  private fun looksLikeZip(bytes: ByteArray): Boolean =
    bytes.size >= 4 && bytes[0] == 0x50.toByte() && bytes[1] == 0x4B.toByte()

  private fun looksLikeJsonOrBase64Daylio(bytes: ByteArray): Boolean {
    if (bytes.isEmpty()) return false
    val head = bytes.copyOfRange(0, minOf(64, bytes.size)).toString(Charsets.UTF_8).trimStart()
    if (head.startsWith("{")) return true
    if (head.startsWith("eyJ")) return true
    return false
  }
}
