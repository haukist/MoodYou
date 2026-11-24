package io.github.haukist.moodyou.data.export

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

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
    assertTrue(csv.contains("2026-11-22,11/22,日,20:30,最高,5,運動 | 読書,\"振り返り, \"\"感謝\"\"\",\"1行目\n2行目\",true"))
  }
}
