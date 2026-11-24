package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Scheduled daily/weekly reminder notification. [daysMask] bits: 0=Mon .. 6=Sun. */
@Entity(tableName = "reminders")
data class ReminderEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val hour: Int,
  val minute: Int,
  @ColumnInfo(name = "days_mask") val daysMask: Int = ALL_DAYS_MASK,
  val message: String,
  @ColumnInfo(name = "is_enabled") val isEnabled: Boolean = true,
) {
  companion object {
    const val ALL_DAYS_MASK = 0b1111111
  }
}
