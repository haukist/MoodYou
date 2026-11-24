package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.MoodGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MoodDao {
  @Query("SELECT * FROM mood_groups ORDER BY sort_order DESC")
  fun observeMoodGroups(): Flow<List<MoodGroupEntity>>

  @Query("SELECT * FROM moods WHERE is_archived = 0 ORDER BY group_id DESC, sort_order ASC, id ASC")
  fun observeActiveMoods(): Flow<List<MoodEntity>>

  @Query("SELECT * FROM moods ORDER BY group_id DESC, sort_order ASC, id ASC")
  fun observeAllMoods(): Flow<List<MoodEntity>>

  @Query("SELECT * FROM mood_groups ORDER BY sort_order DESC")
  suspend fun getMoodGroups(): List<MoodGroupEntity>

  @Query("SELECT * FROM moods WHERE is_archived = 0 ORDER BY group_id DESC, sort_order ASC, id ASC")
  suspend fun getActiveMoods(): List<MoodEntity>

  @Query("SELECT * FROM moods ORDER BY group_id DESC, sort_order ASC, id ASC")
  suspend fun getAllMoods(): List<MoodEntity>

  @Query("SELECT COUNT(*) FROM moods")
  suspend fun getMoodCount(): Int

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertMoodGroups(groups: List<MoodGroupEntity>)

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertMood(mood: MoodEntity): Long

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertMoods(moods: List<MoodEntity>)

  @Update
  suspend fun updateMood(mood: MoodEntity)

  @Query("UPDATE moods SET is_archived = :archived WHERE id = :id")
  suspend fun setArchived(id: Long, archived: Boolean)

  @Query("DELETE FROM moods")
  suspend fun clearMoods()

  @Query("DELETE FROM mood_groups")
  suspend fun clearMoodGroups()

  @Query("SELECT EXISTS(SELECT 1 FROM mood_groups) AND EXISTS(SELECT 1 FROM moods)")
  suspend fun hasCoreMoods(): Boolean
}
