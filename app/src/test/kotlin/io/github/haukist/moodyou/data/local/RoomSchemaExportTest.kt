package io.github.haukist.moodyou.data.local

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.int
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.io.File

class RoomSchemaExportTest {

  private fun schemaDir(): File {
    System.getProperty("room.schemaDir")?.let { prop ->
      val configured = File(prop)
      check(configured.isDirectory) { "room.schemaDir is set but not a directory: $prop" }
      return configured
    }
    val relative = "schemas/io.github.haukist.moodyou.data.local.MoodYouDatabase"
    return listOf(File(relative), File("app/$relative")).firstOrNull { it.isDirectory }
      ?: error("Room schema directory not found: $relative")
  }

  @Test
  fun exportedSchemas_existThroughCurrentDbVersionWithoutStaleHigherVersions() {
    val dir = schemaDir()
    val v1 = setOf(
      "mood_groups",
      "moods",
      "activity_groups",
      "activities",
      "entries",
      "entry_activities",
      "reminders",
    )
    val v2 = v1 + setOf(
      "scales",
      "entry_scale_values",
      "entry_photos",
      "entry_voice_memos",
      "writing_templates",
      "goals",
    )
    val v3 = v2 + "milestones"
    val v4 = v3 + "app_metadata"
    // v5 only dropped redundant indices.
    val v5 = v4
    val expectedTablesByVersion = mapOf(1 to v1, 2 to v2, 3 to v3, 4 to v4, 5 to v5)

    assertEquals(MoodYouDatabase.DB_VERSION, expectedTablesByVersion.keys.max())
    val jsonFiles = dir.listFiles { file -> file.extension == "json" }?.map { it.name }?.toSet().orEmpty()
    val expectedFilenames = (1..MoodYouDatabase.DB_VERSION).map { "$it.json" }.toSet()
    assertEquals(expectedFilenames, jsonFiles)

    expectedTablesByVersion.forEach { (version, expectedTables) ->
      val schemaFile = File(dir, "$version.json")
      val root = Json.parseToJsonElement(schemaFile.readText()).jsonObject
      val db = root.getValue("database").jsonObject
      assertEquals(version, db.getValue("version").jsonPrimitive.int)
      assertTrue(db.getValue("identityHash").jsonPrimitive.content.isNotBlank())
      assertTrue(db.getValue("setupQueries").jsonArray.isNotEmpty())

      val actualTables = db.getValue("entities").jsonArray
        .map { it.jsonObject.getValue("tableName").jsonPrimitive.content }
        .toSet()
      assertEquals("Unexpected table set for v$version", expectedTables, actualTables)
    }
  }
}
