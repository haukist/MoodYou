package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** Many-to-many join between [EntryEntity] and [ActivityEntity]. */
@Entity(
  tableName = "entry_activities",
  primaryKeys = ["entry_id", "activity_id"],
  foreignKeys = [
    ForeignKey(
      entity = EntryEntity::class,
      parentColumns = ["id"],
      childColumns = ["entry_id"],
      onDelete = ForeignKey.CASCADE,
    ),
    ForeignKey(
      entity = ActivityEntity::class,
      parentColumns = ["id"],
      childColumns = ["activity_id"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  // entry_id lookups use the primary key index (entry_id is its leftmost column).
  indices = [
    Index(value = ["activity_id"]),
  ],
)
data class EntryActivityCrossRef(
  @ColumnInfo(name = "entry_id") val entryId: Long,
  @ColumnInfo(name = "activity_id") val activityId: Long,
)
