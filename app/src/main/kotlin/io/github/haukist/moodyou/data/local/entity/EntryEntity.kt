package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Single mood & activity log entry. */
@Entity(
  tableName = "entries",
  foreignKeys = [
    ForeignKey(
      entity = MoodEntity::class,
      parentColumns = ["id"],
      childColumns = ["mood_id"],
      onDelete = ForeignKey.RESTRICT,
    )
  ],
  indices = [
    Index(value = ["mood_id"]),
    Index(value = ["logical_date"]),
    Index(value = ["timestamp_utc"]),
  ],
)
data class EntryEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(name = "mood_id") val moodId: Long,
  @ColumnInfo(name = "timestamp_utc") val timestampUtc: Long,
  @ColumnInfo(name = "logical_date") val logicalDate: String,
  @ColumnInfo(name = "note_title") val noteTitle: String = "",
  @ColumnInfo(name = "note_text") val noteText: String = "",
  @ColumnInfo(name = "is_favorite") val isFavorite: Boolean = false,
  @ColumnInfo(name = "created_at") val createdAt: Long,
  @ColumnInfo(name = "updated_at") val updatedAt: Long,
)
