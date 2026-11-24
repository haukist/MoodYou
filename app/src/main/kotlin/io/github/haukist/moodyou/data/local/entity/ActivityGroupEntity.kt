package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Category grouping related activities (e.g., 健康・運動, 趣味・リラックス). */
@Entity(tableName = "activity_groups")
data class ActivityGroupEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  @ColumnInfo(name = "sort_order") val sortOrder: Int,
  @ColumnInfo(name = "is_collapsed") val isCollapsed: Boolean = false,
  @ColumnInfo(name = "is_archived") val isArchived: Boolean = false,
)
