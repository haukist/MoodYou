package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

enum class MilestoneCategory(
  val storageKey: String,
  val displayName: String,
  val defaultIconKey: String,
) {
  BIRTHDAY("BIRTHDAY", "誕生日", "cake"),
  RELATIONSHIP("RELATIONSHIP", "恋愛・記念日", "heart"),
  FAMILY("FAMILY", "家族", "group"),
  TRAVEL("TRAVEL", "旅行", "flight"),
  HOME("HOME", "住まい", "home"),
  WORK("WORK", "仕事", "work"),
  EDUCATION("EDUCATION", "学業・卒業", "school"),
  CUSTOM("CUSTOM", "カスタム", "star");

  companion object {
    fun fromStorageKey(key: String?): MilestoneCategory =
      entries.firstOrNull { it.storageKey.equals(key, ignoreCase = true) } ?: CUSTOM
  }
}

data class MilestonePreset(
  val category: MilestoneCategory,
  val title: String,
  val repeatYearly: Boolean,
)

object MilestonePresets {
  val presets = listOf(
    MilestonePreset(MilestoneCategory.BIRTHDAY, "誕生日", repeatYearly = true),
    MilestonePreset(MilestoneCategory.RELATIONSHIP, "記念日", repeatYearly = true),
    MilestonePreset(MilestoneCategory.FAMILY, "家族のお祝い", repeatYearly = true),
    MilestonePreset(MilestoneCategory.TRAVEL, "楽しみな旅行", repeatYearly = false),
    MilestonePreset(MilestoneCategory.HOME, "引っ越し・新生活", repeatYearly = false),
    MilestonePreset(MilestoneCategory.WORK, "転職・キャリアの節目", repeatYearly = false),
    MilestonePreset(MilestoneCategory.EDUCATION, "試験・卒業", repeatYearly = false),
  )
}

@Entity(
  tableName = "milestones",
  indices = [Index("target_date")],
)
data class MilestoneEntity(
  @PrimaryKey(autoGenerate = true)
  val id: Long = 0,
  val category: String,
  val title: String,
  @ColumnInfo(name = "target_date")
  val targetDate: String,
  @ColumnInfo(name = "icon_key")
  val iconKey: String,
  @ColumnInfo(name = "cover_photo_path")
  val coverPhotoPath: String? = null,
  @ColumnInfo(name = "repeat_yearly")
  val repeatYearly: Boolean = false,
  @ColumnInfo(name = "notify_on_day")
  val notifyOnDay: Boolean = true,
  @ColumnInfo(name = "notify_one_day_before")
  val notifyOneDayBefore: Boolean = true,
  @ColumnInfo(name = "notify_one_week_before")
  val notifyOneWeekBefore: Boolean = false,
  @ColumnInfo(name = "notify_one_month_before")
  val notifyOneMonthBefore: Boolean = false,
  @ColumnInfo(name = "sort_order")
  val sortOrder: Int = 0,
  @ColumnInfo(name = "created_at")
  val createdAt: Long = System.currentTimeMillis(),
)
