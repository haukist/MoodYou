package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Fixed 5-level mood tier (1 = awful .. 5 = rad). */
@Entity(tableName = "mood_groups")
data class MoodGroupEntity(
  @PrimaryKey val id: Int,
  @ColumnInfo(name = "default_key") val defaultKey: String,
  @ColumnInfo(name = "sort_order") val sortOrder: Int,
)
