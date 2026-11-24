package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Tag representing an activity, emotion, or habit attached to mood entries. */
@Entity(
  tableName = "activities",
  foreignKeys = [
    ForeignKey(
      entity = ActivityGroupEntity::class,
      parentColumns = ["id"],
      childColumns = ["group_id"],
      onDelete = ForeignKey.CASCADE,
    )
  ],
  indices = [Index(value = ["group_id"])],
)
data class ActivityEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(name = "group_id") val groupId: Long,
  val name: String,
  @ColumnInfo(name = "icon_key") val iconKey: String,
  @ColumnInfo(name = "sort_order") val sortOrder: Int,
  @ColumnInfo(name = "is_archived") val isArchived: Boolean = false,
)
