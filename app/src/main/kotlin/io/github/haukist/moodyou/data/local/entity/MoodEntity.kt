package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** User-visible mood option assigned to one of the 5 [MoodGroupEntity] tiers. */
@Entity(
  tableName = "moods",
  foreignKeys = [
    ForeignKey(
      entity = MoodGroupEntity::class,
      parentColumns = ["id"],
      childColumns = ["group_id"],
      onDelete = ForeignKey.RESTRICT,
    )
  ],
  indices = [Index(value = ["group_id"])],
)
data class MoodEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(name = "group_id") val groupId: Int,
  val name: String,
  @ColumnInfo(name = "icon_key") val iconKey: String,
  @ColumnInfo(name = "sort_order") val sortOrder: Int,
  @ColumnInfo(name = "is_archived") val isArchived: Boolean = false,
  @ColumnInfo(name = "is_default") val isDefault: Boolean = false,
)
