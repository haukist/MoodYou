package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface ActivityDao {
  @Query("SELECT * FROM activity_groups WHERE is_archived = 0 ORDER BY sort_order ASC, id ASC")
  fun observeActiveGroups(): Flow<List<ActivityGroupEntity>>

  @Query("SELECT * FROM activity_groups ORDER BY sort_order ASC, id ASC")
  fun observeAllGroups(): Flow<List<ActivityGroupEntity>>

  @Query("SELECT * FROM activities WHERE is_archived = 0 ORDER BY sort_order ASC, id ASC")
  fun observeActiveActivities(): Flow<List<ActivityEntity>>

  @Query("SELECT * FROM activities ORDER BY sort_order ASC, id ASC")
  fun observeAllActivities(): Flow<List<ActivityEntity>>

  @Query("SELECT * FROM activity_groups ORDER BY sort_order ASC, id ASC")
  suspend fun getAllGroups(): List<ActivityGroupEntity>

  @Query("SELECT * FROM activities ORDER BY sort_order ASC, id ASC")
  suspend fun getAllActivities(): List<ActivityEntity>

  @Query("SELECT COUNT(*) FROM activity_groups")
  suspend fun getGroupCount(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertGroup(group: ActivityGroupEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertGroups(groups: List<ActivityGroupEntity>)

  @Update
  suspend fun updateGroup(group: ActivityGroupEntity)

  @Query("UPDATE activity_groups SET is_archived = :archived WHERE id = :id")
  suspend fun setGroupArchived(id: Long, archived: Boolean)

  @Query("UPDATE activity_groups SET is_collapsed = :collapsed WHERE id = :id")
  suspend fun setGroupCollapsed(id: Long, collapsed: Boolean)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertActivity(activity: ActivityEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertActivities(activities: List<ActivityEntity>)

  @Update
  suspend fun updateActivity(activity: ActivityEntity)

  @Query("UPDATE activities SET is_archived = :archived WHERE id = :id")
  suspend fun setActivityArchived(id: Long, archived: Boolean)

  @Query("DELETE FROM activities")
  suspend fun clearActivities()

  @Query("DELETE FROM activity_groups")
  suspend fun clearGroups()
}
