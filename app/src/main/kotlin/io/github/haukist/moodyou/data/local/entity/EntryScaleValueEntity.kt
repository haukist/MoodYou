package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index

/** Recorded scale value (1..5 for TEXT_5, 1..10 for NUMBER_10) attached to an [EntryEntity]. */
@Entity(
  tableName = "entry_scale_values",
  primaryKeys = ["entry_id", "scale_id"],
  foreignKeys = [
    ForeignKey(
      entity = EntryEntity::class,
      parentColumns = ["id"],
      childColumns = ["entry_id"],
      onDelete = ForeignKey.CASCADE,
    ),
    ForeignKey(
      entity = ScaleEntity::class,
      parentColumns = ["id"],
      childColumns = ["scale_id"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  // entry_id lookups use the primary key index (entry_id is its leftmost column).
  indices = [
    Index(value = ["scale_id"]),
  ],
)
data class EntryScaleValueEntity(
  @ColumnInfo(name = "entry_id") val entryId: Long,
  @ColumnInfo(name = "scale_id") val scaleId: Long,
  val value: Int,
)
