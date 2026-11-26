package io.github.haukist.moodyou.data.importer

import io.github.haukist.moodyou.data.backup.ArchiveLimitExceededException
import io.github.haukist.moodyou.data.backup.ArchiveLimits
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertArrayEquals
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.time.ZoneId
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

class DaylioImporterTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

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

  private fun baseExisting(entries: List<EntryWithDetails> = emptyList()) =
    DaylioExistingData(entries, defaultMoods, defaultActivities)

  @Test
  fun previewImport_parsesDaylioCsv_mapsMoodsAndSkipsDuplicates() {
    val csv = """
      full_date,date,weekday,time,mood,activities,note_title,note
      2026-11-20,November 20,Friday,8:30 AM,rad,運動 | 読書,朝のラン,"とても爽快
      明日も走る"
      2026-11-19,November 19,Thursday,21:15,calm_vibe,瞑想,夜ログ,落ち着いていた
    """.trimIndent().toByteArray(Charsets.UTF_8)

    val zone = ZoneId.of("Asia/Tokyo")
    val firstPass = DaylioImporter.previewImport(
      rawBytes = csv,
      existing = baseExisting(),
      config = DaylioPreviewConfig(zoneId = zone),
    )
    assertNull(firstPass.stagingDir)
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
    val secondPass = DaylioImporter.previewImport(
      rawBytes = csv,
      existing = baseExisting(existing),
      config = DaylioPreviewConfig(zoneId = zone),
    )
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

    val expectedJpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte())
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("backup.daylio"))
        zos.write(base64.toByteArray(Charsets.UTF_8))
        zos.closeEntry()

        zos.putNextEntry(ZipEntry("assets/photos/photo_99.jpg"))
        zos.write(expectedJpeg)
        zos.closeEntry()
      }
      baos.toByteArray()
    }

    val stagingRoot = tempFolder.newFolder("staging")
    val preview = DaylioImporter.previewImport(
      rawBytes = zipBytes,
      existing = baseExisting(),
      config = DaylioPreviewConfig(stagingRoot = stagingRoot),
    )
    preview.use {
      assertEquals(DaylioImportFormat.DAYLIO_BACKUP, it.format)
      assertEquals(1, it.newEntriesCount)
      assertEquals(1, it.photoCount)

      val parsed = it.entriesToImport.single()
      assertEquals("2026-11-21", parsed.logicalDate)
      assertEquals(5, parsed.moodYouGroupId)
      assertEquals("RadCustom", parsed.moodName)
      assertEquals(listOf("散歩", "カフェ"), parsed.activityNames)
      assertEquals("**最高**な夜\nありがとう", parsed.noteText)
      assertTrue(parsed.isFavorite)

      val stagedFile = parsed.attachedPhotoFiles.single()
      assertTrue(stagedFile.isFile)
      assertArrayEquals(expectedJpeg, stagedFile.readBytes())
    }
    assertTrue(stagingRoot.listFiles().isNullOrEmpty())
  }

  @Test
  fun previewImportFromStream_detectsBase64WhitespaceJsonAndBomCsv() = runTest {
    val jsonStr = """{"customMoods":[],"tags":[],"dayEntries":[{"id":1,"minute":0,"hour":12,"day":10,"month":10,"year":2026,"mood":1,"note_title":"T","note":"N","tags":[]}]}"""
    val b64Bytes = Base64.getEncoder().encode(jsonStr.toByteArray(Charsets.UTF_8))
    val staging = tempFolder.newFolder("sniff_staging")

    val b64Preview = DaylioImporter.previewImportFromStream(
      ByteArrayInputStream(b64Bytes),
      baseExisting(),
      DaylioPreviewConfig(stagingRoot = staging),
    )
    assertEquals(DaylioImportFormat.DAYLIO_BACKUP, b64Preview.format)
    assertEquals(1, b64Preview.newEntriesCount)
    assertNull(b64Preview.stagingDir)

    // > 64 bytes leading whitespace before JSON object
    val paddedJson = (" ".repeat(128) + jsonStr).toByteArray(Charsets.UTF_8)
    val jsonPreview = DaylioImporter.previewImportFromStream(
      ByteArrayInputStream(paddedJson),
      baseExisting(),
      DaylioPreviewConfig(stagingRoot = staging),
    )
    assertEquals(DaylioImportFormat.DAYLIO_BACKUP, jsonPreview.format)
    assertEquals(1, jsonPreview.newEntriesCount)

    // UTF-8 BOM prefixed CSV
    val bomCsv = ("\uFEFFfull_date,date,weekday,time,mood,activities,note_title,note\n" +
      "2026-11-20,Nov 20,Fri,12:00,good,運動,Title,Note").toByteArray(Charsets.UTF_8)
    val csvPreview = DaylioImporter.previewImportFromStream(
      ByteArrayInputStream(bomCsv),
      baseExisting(),
      DaylioPreviewConfig(stagingRoot = staging),
    )
    assertEquals(DaylioImportFormat.CSV, csvPreview.format)
    assertEquals(1, csvPreview.newEntriesCount)
    assertTrue(staging.listFiles().isNullOrEmpty())
  }

  @Test
  fun previewImportFromStream_rejectsZipBombAndSkippedUnrecognizedBombCleansUpStaging() = runTest {
    val zipBytes = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("backup.daylio"))
        zos.write("{}".toByteArray())
        zos.closeEntry()
        zos.putNextEntry(ZipEntry("assets/photos/bomb.jpg"))
        zos.write(ByteArray(20_000) { 0x7A })
        zos.closeEntry()
      }
      baos.toByteArray()
    }

    val stagingRoot = tempFolder.newFolder("bomb_staging")
    assertThrows(ArchiveLimitExceededException::class.java) {
      kotlinx.coroutines.runBlocking {
        DaylioImporter.previewImportFromStream(
          inputStream = ByteArrayInputStream(zipBytes),
          existing = baseExisting(),
          config = DaylioPreviewConfig(
            stagingRoot = stagingRoot,
            limits = ArchiveLimits(maxSingleMediaBytes = 4096L),
          ),
        )
      }
    }
    assertFalse(stagingRoot.listFiles()?.any { it.name.startsWith("daylio_import_") } ?: false)

    // Unrecognized entry (.bin) inside ZIP must also be drained & rejected by maxTotalBytes
    val skippedBombZip = ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        zos.putNextEntry(ZipEntry("backup.daylio"))
        zos.write("{}".toByteArray())
        zos.closeEntry()
        zos.putNextEntry(ZipEntry("assets/other/ignored_bomb.bin"))
        zos.write(ByteArray(16_000) { 0x33 })
        zos.closeEntry()
      }
      baos.toByteArray()
    }
    assertThrows(ArchiveLimitExceededException::class.java) {
      kotlinx.coroutines.runBlocking {
        DaylioImporter.previewImportFromStream(
          inputStream = ByteArrayInputStream(skippedBombZip),
          existing = baseExisting(),
          config = DaylioPreviewConfig(
            stagingRoot = stagingRoot,
            limits = ArchiveLimits(maxSingleMediaBytes = 20_000L, maxTotalBytes = 4096L),
          ),
        )
      }
    }
    assertFalse(stagingRoot.listFiles()?.any { it.name.startsWith("daylio_import_") } ?: false)
  }

  @Test
  fun previewImport_handlesBomPrefixedDaylioJsonAndBase64() {
    val rawJson = """
      {
        "version": 15,
        "customMoods": [{"id": 1, "custom_name": "最高", "mood_group_id": 1}],
        "tags": [],
        "assets": [],
        "dayEntries": [{
          "id": 1,
          "minute": 0, "hour": 12, "day": 25, "month": 10, "year": 2026,
          "datetime": 0, "mood": 1, "note_title": "BOM", "note": "bom json",
          "tags": [], "assets": [], "isFavorite": false
        }]
      }
    """.trimIndent()

    val bomJson = ("\uFEFF" + rawJson).toByteArray(Charsets.UTF_8)
    val jsonPreview = DaylioImporter.previewImport(bomJson, baseExisting())
    assertEquals(DaylioImportFormat.DAYLIO_BACKUP, jsonPreview.format)
    assertEquals(1, jsonPreview.newEntriesCount)
    assertEquals(listOf("最高"), jsonPreview.entriesToImport.single().let { listOf(it.moodName) })

    val compactJson = """{"version":15,"customMoods":[{"id":1,"custom_name":"最高","mood_group_id":1}],"tags":[],"assets":[],"dayEntries":[{"id":1,"minute":0,"hour":12,"day":25,"month":10,"year":2026,"datetime":0,"mood":1,"note_title":"BOM","note":"bom json","tags":[],"assets":[],"isFavorite":false}]}"""
    val b64 = java.util.Base64.getEncoder().encodeToString(compactJson.toByteArray(Charsets.UTF_8))
    val bomB64 = ("\uFEFF" + b64).toByteArray(Charsets.UTF_8)
    val b64Preview = DaylioImporter.previewImport(bomB64, baseExisting())
    assertEquals(DaylioImportFormat.DAYLIO_BACKUP, b64Preview.format)
    assertEquals(1, b64Preview.newEntriesCount)
  }

  private fun zipOf(vararg entries: Pair<String, ByteArray>): ByteArray =
    ByteArrayOutputStream().use { baos ->
      ZipOutputStream(baos).use { zos ->
        entries.forEach { (name, bytes) ->
          zos.putNextEntry(ZipEntry(name))
          zos.write(bytes)
          zos.closeEntry()
        }
      }
      baos.toByteArray()
    }

  @Test
  fun previewImport_stagesExtensionlessChecksumPhotosAndRejectsNonImages() {
    val daylioJson = """
      {
        "customMoods": [{"id": 1, "custom_name": "最高", "mood_group_id": 1}],
        "tags": [],
        "assets": [
          {"id": 1, "checksum": "a1b2c3", "type": 1},
          {"id": 2, "checksum": "d4e5f6", "type": 1}
        ],
        "dayEntries": [{
          "id": 1, "minute": 0, "hour": 9, "day": 3, "month": 4, "year": 2025,
          "mood": 1, "note_title": "", "note": "photo", "tags": [], "assets": [1, 2]
        }]
      }
    """.trimIndent()
    val png = byteArrayOf(0x89.toByte(), 'P'.code.toByte(), 'N'.code.toByte(), 'G'.code.toByte(), 0x0D, 0x0A, 0x1A, 0x0A)
    val zipBytes = zipOf(
      "backup.daylio" to daylioJson.toByteArray(Charsets.UTF_8),
      "assets/photos/2025/5/a1b2c3" to png,
      "assets/photos/2025/5/d4e5f6" to "not an image".toByteArray(Charsets.UTF_8),
    )

    val stagingRoot = tempFolder.newFolder("staging_checksum")
    DaylioImporter.previewImport(zipBytes, baseExisting(), DaylioPreviewConfig(stagingRoot = stagingRoot)).use {
      assertEquals(1, it.photoCount)
      val staged = it.entriesToImport.single().attachedPhotoFiles.single()
      assertEquals("png", staged.extension)
      assertArrayEquals(png, staged.readBytes())
      assertTrue(it.warnings.any { warning -> warning.contains("画像として認識できない") })
    }
  }

  @Test
  fun previewImport_resolvesNamedWebpAndUppercaseJpegAssets() {
    val daylioJson = """
      {
        "customMoods": [{"id": 1, "custom_name": "最高", "mood_group_id": 1}],
        "tags": [],
        "assets": [
          {"id": 1, "checksum": "WebpSum", "type": 1},
          {"id": 2, "checksum": "jpegsum", "type": 1}
        ],
        "dayEntries": [{
          "id": 1, "minute": 0, "hour": 9, "day": 3, "month": 4, "year": 2025,
          "mood": 1, "note_title": "", "note": "photos", "tags": [], "assets": [1, 2]
        }]
      }
    """.trimIndent()
    val webp = "RIFF".toByteArray(Charsets.US_ASCII) + byteArrayOf(0, 0, 0, 0) + "WEBPVP8 ".toByteArray(Charsets.US_ASCII)
    val jpeg = byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())
    val zipBytes = zipOf(
      "backup.daylio" to daylioJson.toByteArray(Charsets.UTF_8),
      "assets/photos/WebpSum.webp" to webp,
      "photos/JPEGSUM.JPG" to jpeg,
    )

    DaylioImporter.previewImport(
      zipBytes,
      baseExisting(),
      DaylioPreviewConfig(stagingRoot = tempFolder.newFolder("staging_named")),
    ).use {
      val staged = it.entriesToImport.single().attachedPhotoFiles
      assertEquals(listOf("webp", "jpg"), staged.map { file -> file.extension })
      assertArrayEquals(webp, staged[0].readBytes())
      assertArrayEquals(jpeg, staged[1].readBytes())
    }
  }

  @Test
  fun previewImport_decodesEscapedEntitiesOnlyOnce() {
    val json = """
      {"customMoods":[{"id":1,"custom_name":"最高","mood_group_id":1}],"tags":[],"assets":[],
       "dayEntries":[{"id":1,"year":2025,"month":0,"day":5,"mood":1,"note_title":"",
         "note":"a &amp;lt;b&amp;gt; c &amp; d &lt;e&gt;"}]}
    """.trimIndent()

    val preview = DaylioImporter.previewImport(json.toByteArray(Charsets.UTF_8), baseExisting())

    assertEquals("a &lt;b&gt; c & d <e>", preview.entriesToImport.single().noteText)
  }

  @Test
  fun previewImport_fallsBackToDatetimeWhenEntryHasNoCalendarYear() {
    val zone = ZoneId.of("Asia/Tokyo")
    val datetime = java.time.ZonedDateTime.of(2023, 7, 14, 22, 30, 0, 0, zone).toInstant().toEpochMilli()
    val json = """
      {"customMoods":[{"id":1,"custom_name":"最高","mood_group_id":1}],"tags":[],"assets":[],
       "dayEntries":[{"id":1,"datetime":$datetime,"mood":1,"note_title":"","note":"no year"}]}
    """.trimIndent()

    val preview = DaylioImporter.previewImport(json.toByteArray(Charsets.UTF_8), baseExisting(), DaylioPreviewConfig(zoneId = zone))

    assertEquals("2023-07-14", preview.entriesToImport.single().logicalDate)

    // An out-of-range month or day is not clamped into a valid date; datetime wins instead.
    val invalidMonth = json.replace("\"datetime\"", "\"year\":2023,\"month\":12,\"day\":1,\"datetime\"")
    val invalidDay = json.replace("\"datetime\"", "\"year\":2023,\"month\":1,\"day\":31,\"datetime\"")
    for (variant in listOf(invalidMonth, invalidDay)) {
      val fallback = DaylioImporter.previewImport(
        variant.toByteArray(Charsets.UTF_8),
        baseExisting(),
        DaylioPreviewConfig(zoneId = zone),
      )
      assertEquals("2023-07-14", fallback.entriesToImport.single().logicalDate)
    }
  }

  @Test
  fun previewImport_reportsCorruptZipWithReadableMessage() {
    val valid = zipOf("backup.daylio" to "{}".toByteArray(Charsets.UTF_8))
    // Keep the local-file header signature but corrupt the compression method and data.
    val corrupt = valid.copyOf(40).also { it[8] = 0x7F }

    val error = assertThrows(IllegalArgumentException::class.java) {
      DaylioImporter.previewImport(corrupt, baseExisting(), DaylioPreviewConfig(stagingRoot = tempFolder.newFolder("staging_corrupt")))
    }
    assertTrue(error.message.orEmpty().contains("破損"))
  }

  @Test
  fun parseRfc4180Csv_handlesLoneCarriageReturnsAndLiteralMidFieldQuotes() {
    assertEquals(
      listOf(listOf("a", "b"), listOf("c", "d"), listOf("e", "f")),
      DaylioImporter.parseRfc4180Csv("a,b\rc,d\r\ne,f"),
    )
    assertEquals(
      listOf(listOf("5\" screen", "say \"hi\"", "x,y")),
      DaylioImporter.parseRfc4180Csv("5\" screen,\"say \"\"hi\"\"\",\"x,y\""),
    )
  }
}
