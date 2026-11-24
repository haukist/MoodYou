package io.github.haukist.moodyou.data.export

import android.content.Context
import android.net.Uri
import androidx.core.content.FileProvider
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.domain.LogicalDateHelper
import java.io.File
import java.io.OutputStream
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object CsvExporter {
  private const val HEADER =
    "full_date,date,weekday,time,mood,mood_level,activities,note_title,note,is_favorite"
  private val shortDateFormatter = DateTimeFormatter.ofPattern("MM/dd", Locale.JAPAN)

  fun generateCsvString(
    entries: List<EntryWithDetails>,
    zoneId: ZoneId = ZoneId.systemDefault(),
  ): String {
    val sb = StringBuilder()
    sb.append('\uFEFF') // UTF-8 BOM for spreadsheet compatibility
    sb.append(HEADER).append("\r\n")

    val sorted = entries.sortedWith(
      compareByDescending<EntryWithDetails> { it.entry.logicalDate }
        .thenByDescending { it.entry.timestampUtc }
    )

    for (item in sorted) {
      val logicalDate = runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }
        .getOrElse {
          Instant.ofEpochMilli(item.entry.timestampUtc).atZone(zoneId).toLocalDate()
        }
      val shortDate = logicalDate.format(shortDateFormatter)
      val weekday = LogicalDateHelper.weekdayShortJa(logicalDate.dayOfWeek)
      val time = LogicalDateHelper.formatTime(item.entry.timestampUtc, zoneId)
      val activitiesJoined = item.activities.joinToString(" | ") { it.name }

      val row = listOf(
        item.entry.logicalDate,
        shortDate,
        weekday,
        time,
        item.mood.name,
        item.mood.groupId.toString(),
        activitiesJoined,
        item.entry.noteTitle,
        item.entry.noteText,
        if (item.entry.isFavorite) "true" else "false",
      ).joinToString(",") { escapeCsvField(it) }

      sb.append(row).append("\r\n")
    }
    return sb.toString()
  }

  fun writeCsvToStream(entries: List<EntryWithDetails>, outputStream: OutputStream) {
    val content = generateCsvString(entries)
    outputStream.bufferedWriter(Charsets.UTF_8).use { writer ->
      writer.write(content)
    }
  }

  fun writeTempCsvForShare(context: Context, entries: List<EntryWithDetails>): Uri {
    val exportDir = File(context.cacheDir, "exports").apply { mkdirs() }
    val dateTag = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
    val file = File(exportDir, "moodyou_entries_$dateTag.csv")
    file.outputStream().use { writeCsvToStream(entries, it) }
    return FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
  }

  internal fun escapeCsvField(value: String): String {
    val needsQuotes = value.contains(',') ||
      value.contains('"') ||
      value.contains('\n') ||
      value.contains('\r')
    if (!needsQuotes) return value
    return "\"" + value.replace("\"", "\"\"") + "\""
  }
}
