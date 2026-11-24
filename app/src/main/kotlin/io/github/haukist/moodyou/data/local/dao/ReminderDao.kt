package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ReminderDao {
  @Query("SELECT * FROM reminders ORDER BY hour ASC, minute ASC, id ASC")
  fun observeReminders(): Flow<List<ReminderEntity>>

  @Query("SELECT * FROM reminders ORDER BY hour ASC, minute ASC, id ASC")
  suspend fun getAllReminders(): List<ReminderEntity>

  @Query("SELECT * FROM reminders WHERE is_enabled = 1 ORDER BY hour ASC, minute ASC")
  suspend fun getEnabledReminders(): List<ReminderEntity>

  @Query("SELECT * FROM reminders WHERE id = :id")
  suspend fun getReminderById(id: Long): ReminderEntity?

  @Query("SELECT COUNT(*) FROM reminders")
  suspend fun getCount(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertReminder(reminder: ReminderEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertReminders(reminders: List<ReminderEntity>)

  @Update
  suspend fun updateReminder(reminder: ReminderEntity)

  @Query("UPDATE reminders SET is_enabled = :enabled WHERE id = :id")
  suspend fun setEnabled(id: Long, enabled: Boolean)

  @Query("DELETE FROM reminders WHERE id = :id")
  suspend fun deleteReminderById(id: Long)

  @Query("DELETE FROM reminders")
  suspend fun clearReminders()
}
