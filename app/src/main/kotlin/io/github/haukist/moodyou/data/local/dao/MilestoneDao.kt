package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface MilestoneDao {
  @Query("SELECT * FROM milestones ORDER BY target_date ASC, sort_order ASC, id ASC")
  fun observeAllMilestones(): Flow<List<MilestoneEntity>>

  @Query("SELECT * FROM milestones ORDER BY target_date ASC, sort_order ASC, id ASC")
  suspend fun getAllMilestones(): List<MilestoneEntity>

  @Query("SELECT * FROM milestones WHERE id = :id")
  suspend fun getById(id: Long): MilestoneEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insert(milestone: MilestoneEntity): Long

  @Update
  suspend fun update(milestone: MilestoneEntity)

  @Query("DELETE FROM milestones WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("DELETE FROM milestones")
  suspend fun deleteAll()

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertAll(milestones: List<MilestoneEntity>)

  @Query("SELECT DISTINCT cover_photo_path FROM milestones WHERE cover_photo_path IN (:paths)")
  suspend fun findReferencedCoverPhotoPaths(paths: List<String>): List<String>
}
