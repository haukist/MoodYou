package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Habit goal linked to an [ActivityEntity] with daily, weekly-X, or monthly-X target. */
@Entity(
  tableName = "goals",
  foreignKeys = [
    ForeignKey(
      entity = ActivityEntity::class,
      parentColumns = ["id"],
      childColumns = ["activity_id"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  indices = [
    Index(value = ["activity_id"]),
    Index(value = ["sort_order"]),
  ],
)
data class GoalEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(name = "activity_id") val activityId: Long,
  val title: String,
  @ColumnInfo(name = "repeat_type") val repeatType: String = REPEAT_DAILY,
  @ColumnInfo(name = "target_count") val targetCount: Int = 1,
  @ColumnInfo(name = "reminder_hour") val reminderHour: Int? = null,
  @ColumnInfo(name = "reminder_minute") val reminderMinute: Int? = null,
  @ColumnInfo(name = "is_archived") val isArchived: Boolean = false,
  @ColumnInfo(name = "is_completed") val isCompleted: Boolean = false,
  @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
  @ColumnInfo(name = "created_at") val createdAt: Long = System.currentTimeMillis(),
) {
  companion object {
    const val REPEAT_DAILY = "DAILY"
    const val REPEAT_WEEKLY_X = "WEEKLY_X"
    const val REPEAT_MONTHLY_X = "MONTHLY_X"
  }
}
