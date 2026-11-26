package io.github.haukist.moodyou.data.local

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import io.github.haukist.moodyou.data.local.dao.ActivityDao
import io.github.haukist.moodyou.data.local.dao.AppMetadataDao
import io.github.haukist.moodyou.data.local.dao.EntryDao
import io.github.haukist.moodyou.data.local.dao.GoalDao
import io.github.haukist.moodyou.data.local.dao.MilestoneDao
import io.github.haukist.moodyou.data.local.dao.MoodDao
import io.github.haukist.moodyou.data.local.dao.ReminderDao
import io.github.haukist.moodyou.data.local.dao.ScaleDao
import io.github.haukist.moodyou.data.local.dao.WritingTemplateDao
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.AppMetadataEntity
import io.github.haukist.moodyou.data.local.entity.EntryActivityCrossRef
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryScaleValueEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.MoodGroupEntity
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity

@Database(
  entities = [
    MoodGroupEntity::class,
    MoodEntity::class,
    ActivityGroupEntity::class,
    ActivityEntity::class,
    EntryEntity::class,
    EntryActivityCrossRef::class,
    ReminderEntity::class,
    ScaleEntity::class,
    EntryScaleValueEntity::class,
    EntryPhotoEntity::class,
    EntryVoiceMemoEntity::class,
    WritingTemplateEntity::class,
    GoalEntity::class,
    MilestoneEntity::class,
    AppMetadataEntity::class,
  ],
  version = MoodYouDatabase.DB_VERSION,
  exportSchema = true,
)
abstract class MoodYouDatabase : RoomDatabase() {
  abstract fun moodDao(): MoodDao
  abstract fun activityDao(): ActivityDao
  abstract fun entryDao(): EntryDao
  abstract fun reminderDao(): ReminderDao
  abstract fun scaleDao(): ScaleDao
  abstract fun writingTemplateDao(): WritingTemplateDao
  abstract fun goalDao(): GoalDao
  abstract fun milestoneDao(): MilestoneDao
  abstract fun appMetadataDao(): AppMetadataDao

  companion object {
    internal const val DB_VERSION = 5

    @Volatile private var instance: MoodYouDatabase? = null

    // Frozen v3->v4 initial seed version; do not track future seed bumps here.
    private const val SEED_VERSION_AT_MIGRATION_3_4 = "1"

    /** Drops entry_id indices that duplicate the leading column of each table's primary key. */
    val MIGRATION_4_5 = object : Migration(4, 5) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL("DROP INDEX IF EXISTS `index_entry_activities_entry_id`")
        db.execSQL("DROP INDEX IF EXISTS `index_entry_scale_values_entry_id`")
      }
    }

    val MIGRATION_3_4 = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `app_metadata` (
            `key` TEXT NOT NULL,
            `value` TEXT NOT NULL,
            PRIMARY KEY(`key`)
          )
          """.trimIndent()
        )
        // Mark upgraded databases that already contain seeded or user data so deletions do not resurrect defaults.
        db.execSQL(
          """
          INSERT OR IGNORE INTO `app_metadata` (`key`, `value`)
          SELECT '${DefaultSeedData.KEY_INITIAL_SEED_VERSION}', '$SEED_VERSION_AT_MIGRATION_3_4'
          WHERE EXISTS (SELECT 1 FROM `mood_groups`)
            OR EXISTS (SELECT 1 FROM `activity_groups`)
            OR EXISTS (SELECT 1 FROM `scales`)
            OR EXISTS (SELECT 1 FROM `writing_templates`)
            OR EXISTS (SELECT 1 FROM `reminders`)
            OR EXISTS (SELECT 1 FROM `entries`)
          """.trimIndent()
        )
      }
    }

    val MIGRATION_2_3 = object : Migration(2, 3) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS milestones (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            category TEXT NOT NULL,
            title TEXT NOT NULL,
            target_date TEXT NOT NULL,
            icon_key TEXT NOT NULL,
            cover_photo_path TEXT,
            repeat_yearly INTEGER NOT NULL,
            notify_on_day INTEGER NOT NULL,
            notify_one_day_before INTEGER NOT NULL,
            notify_one_week_before INTEGER NOT NULL,
            notify_one_month_before INTEGER NOT NULL,
            sort_order INTEGER NOT NULL,
            created_at INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_milestones_target_date ON milestones (target_date)")
      }
    }

    val MIGRATION_1_2 = object : Migration(1, 2) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS scales (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            name TEXT NOT NULL,
            icon_key TEXT NOT NULL,
            scale_type TEXT NOT NULL,
            labels_json TEXT NOT NULL,
            sort_order INTEGER NOT NULL,
            is_archived INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS entry_scale_values (
            entry_id INTEGER NOT NULL,
            scale_id INTEGER NOT NULL,
            value INTEGER NOT NULL,
            PRIMARY KEY(entry_id, scale_id),
            FOREIGN KEY(entry_id) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE,
            FOREIGN KEY(scale_id) REFERENCES scales(id) ON UPDATE NO ACTION ON DELETE CASCADE
          )
          """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_entry_scale_values_entry_id ON entry_scale_values (entry_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_entry_scale_values_scale_id ON entry_scale_values (scale_id)")

        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS entry_photos (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            entry_id INTEGER NOT NULL,
            relative_path TEXT NOT NULL,
            width INTEGER NOT NULL,
            height INTEGER NOT NULL,
            sort_order INTEGER NOT NULL,
            created_at INTEGER NOT NULL,
            FOREIGN KEY(entry_id) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE
          )
          """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_entry_photos_entry_id ON entry_photos (entry_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_entry_photos_created_at ON entry_photos (created_at)")

        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS entry_voice_memos (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            entry_id INTEGER NOT NULL,
            relative_path TEXT NOT NULL,
            duration_ms INTEGER NOT NULL,
            created_at INTEGER NOT NULL,
            FOREIGN KEY(entry_id) REFERENCES entries(id) ON UPDATE NO ACTION ON DELETE CASCADE
          )
          """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_entry_voice_memos_entry_id ON entry_voice_memos (entry_id)")

        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS writing_templates (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            title TEXT NOT NULL,
            body_markdown TEXT NOT NULL,
            icon_key TEXT NOT NULL,
            is_builtin INTEGER NOT NULL,
            sort_order INTEGER NOT NULL
          )
          """.trimIndent()
        )

        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS goals (
            id INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            activity_id INTEGER NOT NULL,
            title TEXT NOT NULL,
            repeat_type TEXT NOT NULL,
            target_count INTEGER NOT NULL,
            reminder_hour INTEGER,
            reminder_minute INTEGER,
            is_archived INTEGER NOT NULL,
            is_completed INTEGER NOT NULL,
            sort_order INTEGER NOT NULL,
            created_at INTEGER NOT NULL,
            FOREIGN KEY(activity_id) REFERENCES activities(id) ON UPDATE NO ACTION ON DELETE CASCADE
          )
          """.trimIndent()
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_goals_activity_id ON goals (activity_id)")
        db.execSQL("CREATE INDEX IF NOT EXISTS index_goals_sort_order ON goals (sort_order)")
      }
    }

    internal val ALL_MIGRATIONS: List<Migration>
      get() = listOf(
        MIGRATION_1_2,
        MIGRATION_2_3,
        MIGRATION_3_4,
        MIGRATION_4_5,
      )

    fun getInstance(context: Context): MoodYouDatabase {
      return instance ?: synchronized(this) {
        instance ?: Room.databaseBuilder(
          context.applicationContext,
          MoodYouDatabase::class.java,
          "moodyou.db",
        )
          .addMigrations(*ALL_MIGRATIONS.toTypedArray())
          .build()
          .also { instance = it }
      }
    }
  }
}
