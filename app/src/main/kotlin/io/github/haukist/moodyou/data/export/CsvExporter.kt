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
  private const val CONTROL_TRIGGERS = "\t\r\n"
  private const val FORMULA_TRIGGERS = "=+-@"
  private const val QUOTE_TRIGGERS = ",\"\n\r;\t"
  private const val SEGMENT_DELIMITERS = ";\t"
  private const val SEGMENT_BOUNDARIES = ";\t\r\n"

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
        toSafeCsvCell(logicalDate.toString()),
        escapeCsvField(shortDate),
        escapeCsvField(weekday),
        escapeCsvField(time),
        toSafeCsvCell(item.mood.name),
        escapeCsvField(item.mood.groupId.toString()),
        toSafeCsvCell(activitiesJoined),
        toSafeCsvCell(item.entry.noteTitle),
        toSafeCsvCell(item.entry.noteText),
        escapeCsvField(if (item.entry.isFavorite) "true" else "false"),
      ).joinToString(",")

      sb.append(row).append("\r\n")
    }
    return sb.toString()
  }

  /**
   * Formats [entries] as UTF-8 BOM CSV in [zoneId] and writes it to [outputStream].
   * Ownership: closes [outputStream] when done.
   */
  fun writeCsvToStream(
    entries: List<EntryWithDetails>,
    outputStream: OutputStream,
    zoneId: ZoneId = ZoneId.systemDefault(),
  ) {
    val content = generateCsvString(entries, zoneId)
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

  /**
   * Neutralizes OWASP CSV Injection (CWE-1236) on user-editable text cells:
   * - Prefixes control triggers (`\t`, `\r`, `\n`) and leading-whitespace formula triggers (`=`,
   *   `+`, `-`, `@`, using Kotlin `Char.isWhitespace()` which includes Unicode Zs `\u00A0`/`\u3000`)
   *   with `'`.
   * - When the cell contains `;` or `\t`, also prefixes any formula trigger following a segment
   *   boundary (`;`, `\t`, `\r`, `\n`) plus optional Unicode whitespace, which protects both
   *   semicolon/TSV splitters and line-leading triggers inside such cells.
   *
   * Tradeoff: spreadsheet apps may display `'` literally on user text starting with bullets/operators
   * (so normal system date/numeric/boolean columns bypass this step via [escapeCsvField]).
   */
  internal fun sanitizeCsvFormula(value: String): String {
    if (value.isEmpty()) return value
    val neutralized =
      if (value.any { it in SEGMENT_DELIMITERS }) neutralizeSegments(value) else value
    return if (needsLeadingPrefix(value)) "'$neutralized" else neutralized
  }

  private fun needsLeadingPrefix(value: String): Boolean {
    if (value[0] in CONTROL_TRIGGERS) return true
    val firstVisible = value.firstOrNull { !it.isWhitespace() } ?: return false
    return firstVisible in FORMULA_TRIGGERS
  }

  /** Prefixes `'` to formula triggers that follow a segment boundary plus optional whitespace. */
  private fun neutralizeSegments(value: String): String = buildString(value.length + 8) {
    var atBoundary = false
    for (c in value) {
      if (atBoundary && c in FORMULA_TRIGGERS) append('\'')
      append(c)
      atBoundary = c in SEGMENT_BOUNDARIES || (atBoundary && c.isWhitespace())
    }
  }

  /** Escapes [value] using RFC 4180 quoting (plus `;` and `\t` quoting). */
  internal fun escapeCsvField(value: String): String {
    if (value.none { it in QUOTE_TRIGGERS }) return value
    return "\"" + value.replace("\"", "\"\"") + "\""
  }

  /** Encodes a CSV cell using CWE-1236 formula neutralization before RFC 4180 quoting. */
  internal fun toSafeCsvCell(value: String): String = escapeCsvField(sanitizeCsvFormula(value))
}
