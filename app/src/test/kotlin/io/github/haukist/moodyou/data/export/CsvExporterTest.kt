package io.github.haukist.moodyou.data.export

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone

class CsvExporterTest {

  @Test
  fun generateCsvString_writesBomHeaderAndEscapesSpecialChars() {
    val zone = ZoneId.of("Asia/Tokyo")
    val ts = LocalDateTime.of(2026, 11, 22, 20, 30).atZone(zone).toInstant().toEpochMilli()
    val entry = EntryWithDetails(
      entry = EntryEntity(
        id = 1L,
        moodId = 1L,
        timestampUtc = ts,
        logicalDate = "2026-11-22",
        noteTitle = "振り返り, \"感謝\"",
        noteText = "1行目\n2行目",
        isFavorite = true,
        createdAt = ts,
        updatedAt = ts,
      ),
      mood = MoodEntity(id = 1L, groupId = 5, name = "最高", iconKey = "mood_5", sortOrder = 0),
      activities = listOf(
        ActivityEntity(id = 1L, groupId = 1L, name = "運動", iconKey = "fitness", sortOrder = 0),
        ActivityEntity(id = 2L, groupId = 1L, name = "読書", iconKey = "book", sortOrder = 1),
      ),
    )

    val csv = CsvExporter.generateCsvString(listOf(entry), zoneId = zone)
    assertTrue(csv.startsWith("\uFEFFfull_date,date,weekday,time,mood,mood_level,activities,note_title,note,is_favorite\r\n"))
    assertEquals(
      "2026-11-22,11/22,日,20:30,最高,5,運動 | 読書,\"振り返り, \"\"感謝\"\"\",\"1行目\n2行目\",true",
      csv.split("\r\n")[1],
    )
  }

  @Test
  fun generateCsvString_emptyEntries_outputsBomAndHeaderOnly() {
    val csv = CsvExporter.generateCsvString(emptyList())
    assertEquals(
      "\uFEFFfull_date,date,weekday,time,mood,mood_level,activities,note_title,note,is_favorite\r\n",
      csv,
    )
  }

  @Test
  fun sanitizeCsvFormula_neutralizesFormulaControlAndUnicodeSegmentBoundaries() {
    val expectedMappings = listOf(
      "=1+1" to "'=1+1",
      "+cmd|' /C calc'!A0" to "'+cmd|' /C calc'!A0",
      "-2+3" to "'-2+3",
      "-5" to "'-5",
      "- 買い物" to "'- 買い物",
      "@SUM(1+1)*cmd" to "'@SUM(1+1)*cmd",
      "\r=1+1" to "'\r=1+1",
      "\n=1+1" to "'\n=1+1",
      "\t" to "'\t",
      "\n" to "'\n",
      "\tplain" to "'\tplain",
      "\rplain" to "'\rplain",
      "\nplain" to "'\nplain",
      "  =1+1" to "'  =1+1",
      "\u3000=1+1" to "'\u3000=1+1",
      "\u00A0=1+1" to "'\u00A0=1+1",
      // Cells with ';' or '\t' neutralize every segment boundary (including Unicode whitespace)
      "\t=1+1" to "'\t'=1+1",
      " \t+cmd|' /C calc'!A0" to "' \t'+cmd|' /C calc'!A0",
      "メモ;=cmd|' /C calc'!A0;" to "メモ;'=cmd|' /C calc'!A0;",
      "a;=1+1;" to "a;'=1+1;",
      "a;\u3000=1" to "a;\u3000'=1",
      "a;\u00A0=1" to "a;\u00A0'=1",
      "a\t\u3000+x" to "a\t\u3000'+x",
      "a;;=1" to "a;;'=1",
      "a; ; =1" to "a; ; '=1",
      "a;" to "a;",
      ";" to ";",
      ";=" to ";'=",
      "x;\n=EVIL" to "x;\n'=EVIL",
      "TODO:\n- 牛乳; 卵\n- パン" to "TODO:\n'- 牛乳; 卵\n'- パン",
      "'=1+1;=2+2" to "'=1+1;'=2+2",
      "=1+1;=2" to "'=1+1;'=2",
    )

    val mismatches = expectedMappings.mapNotNull { (input, expected) ->
      val actual = CsvExporter.sanitizeCsvFormula(input)
      if (actual != expected) "input=$input -> expected=$expected, actual=$actual" else null
    }
    assertEquals("Formula sanitization failures: $mismatches", emptyList<String>(), mismatches)
  }

  @Test
  fun sanitizeCsvFormula_preservesBenignStringsWhitespaceOnlyAndZeroWidthCases() {
    val benignInputs = listOf(
      "",
      "   ",
      "\u3000",
      "\u00A0",
      " \u00A0 ",
      "'=1+1",
      "2026-11-22",
      "user@example.com",
      "A+B=C",
      "1行目\n2行目",
      "1行目\n=EVIL",
      "運動 | =EVIL",
      "振り返り, \"感謝\"",
      "\u200B=1+1",
      "\uFEFF=1+1",
    )

    val mismatches = benignInputs.mapNotNull { safe ->
      val actual = CsvExporter.sanitizeCsvFormula(safe)
      if (actual != safe) "safe=$safe -> actual=$actual" else null
    }
    assertEquals("Expected unchanged values: $mismatches", emptyList<String>(), mismatches)
  }

  @Test
  fun escapeCsvField_quotesOnlyWithoutFormulaMutation_andPreservesCrlf() {
    assertEquals("=1+1", CsvExporter.escapeCsvField("=1+1"))
    assertEquals("-1", CsvExporter.escapeCsvField("-1"))
    assertEquals("\"abc;=1+1\"", CsvExporter.escapeCsvField("abc;=1+1"))
    assertEquals("\"a\tb\"", CsvExporter.escapeCsvField("a\tb"))
    assertEquals("\"a\r\nb\"", CsvExporter.escapeCsvField("a\r\nb"))
    assertEquals("\"hello, \"\"world\"\"\"", CsvExporter.escapeCsvField("hello, \"world\""))
  }

  @Test
  fun toSafeCsvCell_neutralizesAndQuotesCommasNewlinesQuotesAndSemicolons() {
    val payload = "=HYPERLINK(\"https://example.com\",\"click,me\")"
    assertEquals(
      "\"'=HYPERLINK(\"\"https://example.com\"\",\"\"click,me\"\")\"",
      CsvExporter.toSafeCsvCell(payload),
    )
    assertEquals("\"'=1+1\nline2\"", CsvExporter.toSafeCsvCell("=1+1\nline2"))
    assertEquals("\"'\t'=cmd\"", CsvExporter.toSafeCsvCell("\t=cmd"))
    assertEquals("\"abc;'=1+1;\"", CsvExporter.toSafeCsvCell("abc;=1+1;"))
    assertEquals("", CsvExporter.toSafeCsvCell(""))
  }

  @Test
  fun generateCsvStringAndWriteCsvToStream_handleCrossMidnightTimezoneFallbackExtremeYearsOrderingAndCrlf() {
    val previousDefault = TimeZone.getDefault()
    try {
      TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
      val zone = ZoneId.of("Asia/Tokyo")
      // 2026-11-22 05:00 JST == 2026-11-21 20:00 UTC -> exercises zoneId date fallback on invalid logicalDate
      val tsMorning = LocalDateTime.of(2026, 11, 22, 5, 0).atZone(zone).toInstant().toEpochMilli()
      val tsOlder = LocalDateTime.of(2026, 11, 21, 9, 0).atZone(zone).toInstant().toEpochMilli()

      val newerEntry = EntryWithDetails(
        entry = EntryEntity(
          id = 2L,
          moodId = 2L,
          timestampUtc = tsMorning,
          logicalDate = "=INVALID_DATE",
          noteTitle = "+danger",
          noteText = "メモ;=EVIL(\"a\", \"b\")\r\n2行目",
          isFavorite = false,
          createdAt = tsMorning,
          updatedAt = tsMorning,
        ),
        mood = MoodEntity(id = 2L, groupId = -1, name = "=BADMOOD", iconKey = "mood_3", sortOrder = 0),
        activities = listOf(
          ActivityEntity(id = 3L, groupId = 1L, name = "@CMD(1)", iconKey = "act", sortOrder = 0),
        ),
      )

      val extremeDateEntry = EntryWithDetails(
        entry = EntryEntity(
          id = 3L,
          moodId = 3L,
          timestampUtc = tsOlder,
          logicalDate = "+10000-01-01",
          noteTitle = "ok",
          noteText = "body",
          isFavorite = true,
          createdAt = tsOlder,
          updatedAt = tsOlder,
        ),
        mood = MoodEntity(id = 3L, groupId = 4, name = "普通", iconKey = "mood_3", sortOrder = 0),
        activities = emptyList(),
      )

      val newerValid = EntryWithDetails(
        entry = EntryEntity(
          id = 4L,
          moodId = 3L,
          timestampUtc = tsMorning,
          logicalDate = "2026-11-22",
          noteTitle = "same-day",
          noteText = "second",
          isFavorite = false,
          createdAt = tsMorning,
          updatedAt = tsMorning,
        ),
        mood = MoodEntity(id = 3L, groupId = 4, name = "普通", iconKey = "mood_3", sortOrder = 0),
        activities = emptyList(),
      )

      val csv = CsvExporter.generateCsvString(
        listOf(extremeDateEntry, newerValid, newerEntry),
        zoneId = zone,
      )
      // Descending string order on raw logicalDate: '=' (61) > '2' (50) > '+' (43).
      val expectedCsv =
        "\uFEFFfull_date,date,weekday,time,mood,mood_level,activities,note_title,note,is_favorite\r\n" +
          "2026-11-22,11/22,日,5:00,'=BADMOOD,-1,'@CMD(1),'+danger,\"メモ;'=EVIL(\"\"a\"\", \"\"b\"\")\r\n2行目\",false\r\n" +
          "2026-11-22,11/22,日,5:00,普通,4,,same-day,second,false\r\n" +
          "'+10000-01-01,01/01,土,9:00,普通,4,,ok,body,true\r\n"
      assertEquals(expectedCsv, csv)

      val out = ByteArrayOutputStream()
      CsvExporter.writeCsvToStream(
        listOf(extremeDateEntry, newerValid, newerEntry),
        out,
        zoneId = zone,
      )
      val rawBytes = out.toByteArray()
      assertEquals(
        listOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()),
        rawBytes.take(3),
      )
      assertEquals(csv, rawBytes.toString(Charsets.UTF_8))
    } finally {
      TimeZone.setDefault(previousDefault)
    }
  }
}
