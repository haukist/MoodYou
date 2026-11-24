package io.github.haukist.moodyou.data.importer

import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DaylioImporterTest {

  private val defaultMoods = listOf(
    MoodEntity(id = 1, groupId = 5, name = "最高", iconKey = "mood_5", sortOrder = 0, isDefault = true),
    MoodEntity(id = 2, groupId = 4, name = "良い", iconKey = "mood_4", sortOrder = 0, isDefault = true),
    MoodEntity(id = 3, groupId = 3, name = "普通", iconKey = "mood_3", sortOrder = 0, isDefault = true),
    MoodEntity(id = 4, groupId = 2, name = "悪い", iconKey = "mood_2", sortOrder = 0, isDefault = true),
    MoodEntity(id = 5, groupId = 1, name = "最悪", iconKey = "mood_1", sortOrder = 0, isDefault = true),
  )

  private val defaultActivities = listOf(
    ActivityEntity(id = 10, groupId = 1, name = "運動", iconKey = "fitness", sortOrder = 0),
  )

  @Test
  fun previewImport_parsesDaylioCsv_mapsMoodsAndSkipsDuplicates() {
    val csv = """
      full_date,date,weekday,time,mood,activities,note_title,note
      2026-11-20,November 20,Friday,8:30 AM,rad,運動 | 読書,朝のラン,"とても爽快
      明日も走る"
      2026-11-19,November 19,Thursday,21:15,calm_vibe,瞑想,夜ログ,落ち着いていた
    """.trimIndent().toByteArray(Charsets.UTF_8)

    val zone = ZoneId.of("Asia/Tokyo")
    val firstPass = DaylioImporter.previewImport(csv, emptyList(), defaultMoods, defaultActivities, zone)
    assertEquals(DaylioImportFormat.CSV, firstPass.format)
    assertEquals(2, firstPass.totalParsedEntries)
    assertEquals(2, firstPass.newEntriesCount)
    assertEquals(0, firstPass.duplicateSkippedCount)
    assertTrue(firstPass.newMoodNames.contains("calm_vibe"))
    assertEquals(listOf("読書", "瞑想"), firstPass.newActivityNames)

    val firstParsed = firstPass.entriesToImport.first()
    assertEquals(5, firstParsed.moodYouGroupId)
    assertTrue(firstParsed.noteText.contains("\n"))

    val existing = listOf(
      EntryWithDetails(
        entry = EntryEntity(
          id = 1L,
          moodId = 1L,
          timestampUtc = firstParsed.timestampUtc,
          logicalDate = "2026-11-20",
          noteTitle = "朝のラン",
          noteText = firstParsed.noteText,
          isFavorite = false,
          createdAt = 1L,
          updatedAt = 1L,
        ),
        mood = defaultMoods.first(),
        activities = emptyList(),
      )
    )
    val secondPass = DaylioImporter.previewImport(csv, existing, defaultMoods, defaultActivities, zone)
    assertEquals(1, secondPass.newEntriesCount)
    assertEquals(1, secondPass.duplicateSkippedCount)
  }

  @Test
  fun previewImport_parsesDaylioBackupZipWithInvertedMoodGroupsAndZeroIndexedMonths() {
    val daylioJson = """
      {
        "version": 15,
        "customMoods": [
          {"id": 1, "custom_name": "AwfulCustom", "mood_group_id": 5},
          {"id": 2, "custom_name": "RadCustom", "mood_group_id": 1}
        ],
        "tags": [
          {"id": 7, "name": "散歩"},
          {"id": 8, "name": "カフェ"}
        ],
        "assets": [
          {"id": 99, "checksum": "photo_99", "type": 1, "createdAt": 1700000000000}
        ],
        "dayEntries": [
          {
            "id": 500,
            "minute": 45,
            "hour": 18,
            "day": 21,
            "month": 10,
            "year": 2026,
            "datetime": 0,
            "mood": 2,
            "note_title": "Daylioタイトル",
            "note": "<b>最高</b>な夜<br/>ありがとう",
            "tags": [7, 8],
            "assets": [99],
            "isFavorite": true
          }
        ]
      }
    """.trimIndent()
    val base64 = Base64.getEncoder().encodeToString(daylioJson.toByteArray(Charsets.UTF_8))

    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("backup.daylio"))
        zos.write(base64.toByteArray(Charsets.UTF_8))
        zos.closeEntry()

        zos.putNextEntry(ZipEntry("assets/photos/photo_99.jpg"))
        zos.write(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte()))
        zos.closeEntry()
      }
      baos.toByteArray()
    }

    val preview = DaylioImporter.previewImport(zipBytes, emptyList(), defaultMoods, defaultActivities)
    assertEquals(DaylioImportFormat.DAYLIO_BACKUP, preview.format)
    assertEquals(1, preview.newEntriesCount)
    assertEquals(1, preview.photoCount)

    val parsed = preview.entriesToImport.single()
    assertEquals("2026-11-21", parsed.logicalDate)
    assertEquals(5, parsed.moodYouGroupId)
    assertEquals("RadCustom", parsed.moodName)
    assertEquals(listOf("散歩", "カフェ"), parsed.activityNames)
    assertEquals("**最高**な夜\nありがとう", parsed.noteText)
    assertTrue(parsed.isFavorite)
  }
}
