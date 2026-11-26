package io.github.haukist.moodyou.data

import android.content.Context
import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.haukist.moodyou.data.local.DefaultSeedData
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MoodYouMigrationTest {
  private val dbName = "migration_test_${System.nanoTime()}.db"

  @get:Rule
  val helper = MigrationTestHelper(
    InstrumentationRegistry.getInstrumentation(),
    MoodYouDatabase::class.java,
  )

  @After
  fun tearDown() {
    DefaultSeedData.clearCacheForTest()
    ApplicationProvider.getApplicationContext<Context>().deleteDatabase(dbName)
  }

  @Test
  fun migrate1To2_preservesDataAndCreatesV2Tables() {
    helper.createDatabase(dbName, 1).use { db ->
      insertV1SampleData(db)
    }

    helper.runMigrationsAndValidate(dbName, 2, true, MoodYouDatabase.MIGRATION_1_2).use { migrated ->
      assertSingleStringQuery(migrated, "SELECT note_title FROM entries WHERE id = 10", "v1 title")
      assertSingleStringQuery(migrated, "SELECT name FROM moods WHERE id = 1", "最高")
      assertSingleStringQuery(migrated, "SELECT name FROM activities WHERE id = 1", "散歩")
      assertSingleStringQuery(migrated, "SELECT message FROM reminders WHERE id = 1", "check in")
      listOf("scales", "entry_scale_values", "entry_photos", "entry_voice_memos", "writing_templates", "goals")
        .forEach { table ->
          assertEquals(0, queryCount(migrated, table))
        }
    }
  }

  @Test
  fun migrate2To3_preservesV2DataAndCreatesMilestonesTable() {
    helper.createDatabase(dbName, 2).use { db ->
      insertV1SampleData(db)
      db.execSQL(
        "INSERT INTO scales (id, name, icon_key, scale_type, labels_json, sort_order, is_archived) " +
          "VALUES (3, '睡眠', 'sleep', 'FIVE_POINT', '[]', 0, 0)",
      )
      db.execSQL("INSERT INTO entry_scale_values (entry_id, scale_id, value) VALUES (10, 3, 4)")
      db.execSQL(
        "INSERT INTO entry_photos (id, entry_id, relative_path, width, height, sort_order, created_at) " +
          "VALUES (5, 10, 'photos/v2.jpg', 100, 100, 0, 100)",
      )
      db.execSQL(
        "INSERT INTO goals (id, activity_id, title, repeat_type, target_count, reminder_hour, " +
          "reminder_minute, is_archived, is_completed, sort_order, created_at) " +
          "VALUES (7, 1, '毎日散歩', 'DAILY', 1, NULL, NULL, 0, 0, 0, 100)",
      )
    }

    helper.runMigrationsAndValidate(dbName, 3, true, MoodYouDatabase.MIGRATION_2_3).use { migrated ->
      assertEquals(0, queryCount(migrated, "milestones"))
      assertSingleStringQuery(migrated, "SELECT name FROM scales WHERE id = 3", "睡眠")
      assertSingleStringQuery(migrated, "SELECT relative_path FROM entry_photos WHERE id = 5", "photos/v2.jpg")
      assertSingleStringQuery(migrated, "SELECT title FROM goals WHERE id = 7", "毎日散歩")
    }
  }

  @Test
  fun migrations_formContiguousChainToDbVersion() {
    val sorted = MoodYouDatabase.ALL_MIGRATIONS.sortedBy { it.startVersion }
    assertEquals(1, sorted.first().startVersion)
    assertEquals(MoodYouDatabase.DB_VERSION, sorted.last().endVersion)
    sorted.forEach { assertEquals(it.startVersion + 1, it.endVersion) }
    sorted.zipWithNext().forEach { (a, b) -> assertEquals(a.endVersion, b.startVersion) }
  }

  @Test
  fun migrate4To5_dropsRedundantEntryIdIndicesAndKeepsRows() {
    helper.createDatabase(dbName, 4).use { db ->
      insertV1SampleData(db)
      db.execSQL(
        "INSERT INTO scales (id, name, icon_key, scale_type, labels_json, sort_order, is_archived) " +
          "VALUES (3, 'sleep', 'bedtime', 'NUMBER_10', '[]', 0, 0)",
      )
      db.execSQL("INSERT INTO entry_scale_values (entry_id, scale_id, value) VALUES (10, 3, 4)")
    }

    helper.runMigrationsAndValidate(dbName, 5, true, MoodYouDatabase.MIGRATION_4_5).use { migrated ->
      assertEquals(1, queryCount(migrated, "entry_activities"))
      assertEquals(1, queryCount(migrated, "entry_scale_values"))
      migrated.query(
        "SELECT name FROM sqlite_master WHERE type = 'index' AND name IN " +
          "('index_entry_activities_entry_id', 'index_entry_scale_values_entry_id')",
      ).use { cursor -> assertEquals(0, cursor.count) }
    }
  }

  @Test
  fun migrate3To4_populatedDatabaseSetsSeedVersion() {
    helper.createDatabase(dbName, 3).use { db ->
      db.execSQL("INSERT INTO mood_groups (id, default_key, sort_order) VALUES (5, 'rad', 5)")
    }

    helper.runMigrationsAndValidate(dbName, 4, true, MoodYouDatabase.MIGRATION_3_4).use { migrated ->
      assertEquals(FROZEN_SEED_VERSION_AT_3_4, readSeedVersion(migrated))
      assertSingleStringQuery(migrated, "SELECT default_key FROM mood_groups WHERE id = 5", "rad")
    }
  }

  @Test
  fun migrate3To4_nonMoodPopulatedTableAlsoSetsSeedVersion() {
    helper.createDatabase(dbName, 3).use { db ->
      db.execSQL(
        "INSERT INTO reminders (id, hour, minute, days_mask, message, is_enabled) " +
          "VALUES (1, 21, 0, 127, 'user reminder', 1)",
      )
    }

    helper.runMigrationsAndValidate(dbName, 4, true, MoodYouDatabase.MIGRATION_3_4).use { migrated ->
      assertEquals(FROZEN_SEED_VERSION_AT_3_4, readSeedVersion(migrated))
      assertSingleStringQuery(migrated, "SELECT message FROM reminders WHERE id = 1", "user reminder")
    }
  }

  @Test
  fun migrate3To4_emptyDatabaseLeavesSeedVersionUnset() {
    helper.createDatabase(dbName, 3).close()

    helper.runMigrationsAndValidate(dbName, 4, true, MoodYouDatabase.MIGRATION_3_4).use { migrated ->
      assertNull(readSeedVersion(migrated))
    }
  }

  @Test
  fun migrate1ToCurrentVersion_allMigrationsSucceedAndRoomOpensCleanly() = runTest {
    helper.createDatabase(dbName, 1).use { db ->
      insertV1SampleData(db)
    }

    helper.runMigrationsAndValidate(
      dbName,
      MoodYouDatabase.DB_VERSION,
      true,
      *MoodYouDatabase.ALL_MIGRATIONS.toTypedArray(),
    ).use { migrated ->
      assertEquals(FROZEN_SEED_VERSION_AT_3_4, readSeedVersion(migrated))
      migrated.query("PRAGMA foreign_key_check").use { cursor ->
        assertEquals(
          "Unexpected FK violations after 1->${MoodYouDatabase.DB_VERSION} migration",
          0,
          cursor.count,
        )
      }
    }

    val context = ApplicationProvider.getApplicationContext<Context>()
    val roomDb = Room.databaseBuilder(context, MoodYouDatabase::class.java, dbName)
      .addMigrations(*MoodYouDatabase.ALL_MIGRATIONS.toTypedArray())
      .build()
    try {
      DefaultSeedData.clearCacheForTest()
      DefaultSeedData.ensureSeeded(roomDb)

      val entry = requireNotNull(roomDb.entryDao().getEntryWithDetails(10L))
      assertEquals("v1 title", entry.entry.noteTitle)
      assertEquals(1, entry.activities.size)
      assertEquals(
        DefaultSeedData.CURRENT_SEED_VERSION,
        roomDb.appMetadataDao().getValue(DefaultSeedData.KEY_INITIAL_SEED_VERSION),
      )
      // By design, MIGRATION_3_4 marks non-empty upgraded DBs as already seeded so ensureSeeded skips optional fills
      assertEquals(0, roomDb.scaleDao().getScaleCount())
      assertEquals(0, roomDb.writingTemplateDao().getCount())
    } finally {
      roomDb.close()
    }
  }

  private fun insertV1SampleData(db: SupportSQLiteDatabase) {
    db.execSQL("INSERT INTO mood_groups (id, default_key, sort_order) VALUES (5, 'rad', 5)")
    db.execSQL(
      "INSERT INTO moods (id, group_id, name, icon_key, sort_order, is_archived, is_default) " +
        "VALUES (1, 5, '最高', 'mood_5', 0, 0, 1)",
    )
    db.execSQL(
      "INSERT INTO activity_groups (id, name, sort_order, is_collapsed, is_archived) " +
        "VALUES (1, '運動', 0, 0, 0)",
    )
    db.execSQL(
      "INSERT INTO activities (id, group_id, name, icon_key, sort_order, is_archived) " +
        "VALUES (1, 1, '散歩', 'walk', 0, 0)",
    )
    db.execSQL(
      "INSERT INTO entries (id, mood_id, timestamp_utc, logical_date, note_title, note_text, " +
        "is_favorite, created_at, updated_at) " +
        "VALUES (10, 1, 1795300000000, '2026-11-22', 'v1 title', 'v1 body', 0, 100, 100)",
    )
    db.execSQL("INSERT INTO entry_activities (entry_id, activity_id) VALUES (10, 1)")
    db.execSQL(
      "INSERT INTO reminders (id, hour, minute, days_mask, message, is_enabled) " +
        "VALUES (1, 21, 0, 127, 'check in', 0)",
    )
  }

  private fun queryCount(db: SupportSQLiteDatabase, table: String): Int =
    db.query("SELECT COUNT(*) FROM `$table`").use { cursor ->
      assertTrue(cursor.moveToFirst())
      cursor.getInt(0)
    }

  private fun assertSingleStringQuery(db: SupportSQLiteDatabase, sql: String, expected: String) {
    db.query(sql).use { cursor ->
      assertTrue("Expected row for query: $sql", cursor.moveToFirst())
      assertEquals(expected, cursor.getString(0))
      assertFalse("Expected single row for query: $sql", cursor.moveToNext())
    }
  }

  private fun readSeedVersion(db: SupportSQLiteDatabase): String? =
    db.query(
      "SELECT `value` FROM app_metadata WHERE `key` = ?",
      arrayOf(DefaultSeedData.KEY_INITIAL_SEED_VERSION),
    ).use { cursor ->
      if (cursor.moveToFirst()) cursor.getString(0) else null
    }

  private companion object {
    // Frozen literal independent of DefaultSeedData.CURRENT_SEED_VERSION to enforce MIGRATION_3_4 contract.
    const val FROZEN_SEED_VERSION_AT_3_4 = "1"
  }
}
