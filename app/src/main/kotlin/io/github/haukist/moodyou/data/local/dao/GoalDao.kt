package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface GoalDao {
  @Query("SELECT * FROM goals ORDER BY is_archived ASC, is_completed ASC, sort_order ASC, id ASC")
  fun observeAllGoals(): Flow<List<GoalEntity>>

  @Query("SELECT * FROM goals WHERE is_archived = 0 ORDER BY is_completed ASC, sort_order ASC, id ASC")
  fun observeActiveGoals(): Flow<List<GoalEntity>>

  @Query("SELECT * FROM goals ORDER BY sort_order ASC, id ASC")
  suspend fun getAllGoals(): List<GoalEntity>

  @Query("SELECT * FROM goals WHERE id = :id")
  suspend fun getGoalById(id: Long): GoalEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertGoal(goal: GoalEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertGoals(goals: List<GoalEntity>)

  @Update
  suspend fun updateGoal(goal: GoalEntity)

  @Query("UPDATE goals SET is_archived = :archived WHERE id = :id")
  suspend fun setArchived(id: Long, archived: Boolean)

  @Query("UPDATE goals SET is_completed = :completed WHERE id = :id")
  suspend fun setCompleted(id: Long, completed: Boolean)

  @Query("DELETE FROM goals WHERE id = :id")
  suspend fun deleteGoalById(id: Long)

  @Query("DELETE FROM goals")
  suspend fun clearGoals()
}
