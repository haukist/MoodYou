package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ScaleDao {
  @Query("SELECT * FROM scales WHERE is_archived = 0 ORDER BY sort_order ASC, id ASC")
  fun observeActiveScales(): Flow<List<ScaleEntity>>

  @Query("SELECT * FROM scales ORDER BY is_archived ASC, sort_order ASC, id ASC")
  fun observeAllScales(): Flow<List<ScaleEntity>>

  @Query("SELECT * FROM scales ORDER BY sort_order ASC, id ASC")
  suspend fun getAllScales(): List<ScaleEntity>

  @Query("SELECT COUNT(*) FROM scales")
  suspend fun getScaleCount(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertScale(scale: ScaleEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertScales(scales: List<ScaleEntity>)

  @Update
  suspend fun updateScale(scale: ScaleEntity)

  @Query("UPDATE scales SET is_archived = :archived WHERE id = :id")
  suspend fun setArchived(id: Long, archived: Boolean)

  @Query("DELETE FROM scales")
  suspend fun clearScales()
}
