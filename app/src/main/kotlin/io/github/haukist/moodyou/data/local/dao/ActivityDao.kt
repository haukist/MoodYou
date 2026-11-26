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

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertGroup(group: ActivityGroupEntity): Long

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertGroups(groups: List<ActivityGroupEntity>)

  @Update
  suspend fun updateGroup(group: ActivityGroupEntity)

  @Query("UPDATE activity_groups SET is_archived = :archived WHERE id = :id")
  suspend fun setGroupArchived(id: Long, archived: Boolean)

  @Query("UPDATE activity_groups SET is_collapsed = :collapsed WHERE id = :id")
  suspend fun setGroupCollapsed(id: Long, collapsed: Boolean)

  @Query("UPDATE activity_groups SET name = :name WHERE id = :id")
  suspend fun updateGroupName(id: Long, name: String)

  @Query("UPDATE activity_groups SET sort_order = :sortOrder WHERE id = :id")
  suspend fun setGroupSortOrder(id: Long, sortOrder: Int)

  /** Number of distinct entries that use at least one activity of [groupId]. */
  @Query(
    """
    SELECT COUNT(DISTINCT ea.entry_id) FROM entry_activities AS ea
    INNER JOIN activities AS a ON a.id = ea.activity_id
    WHERE a.group_id = :groupId
    """
  )
  suspend fun countEntriesUsingGroup(groupId: Long): Int

  /** Deleting a group cascades to its activities, their entry links, and their goals. */
  @Query("DELETE FROM activity_groups WHERE id = :id")
  suspend fun deleteGroupById(id: Long)

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertActivity(activity: ActivityEntity): Long

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertActivities(activities: List<ActivityEntity>)

  @Update
  suspend fun updateActivity(activity: ActivityEntity)

  @Query("UPDATE activities SET is_archived = :archived WHERE id = :id")
  suspend fun setActivityArchived(id: Long, archived: Boolean)

  @Query("UPDATE activities SET name = :name, icon_key = :iconKey WHERE id = :id")
  suspend fun updateActivityDetails(id: Long, name: String, iconKey: String)

  @Query("UPDATE activities SET sort_order = :sortOrder WHERE id = :id")
  suspend fun setActivitySortOrder(id: Long, sortOrder: Int)

  @Query("UPDATE activities SET group_id = :groupId, sort_order = :sortOrder WHERE id = :id")
  suspend fun moveActivity(id: Long, groupId: Long, sortOrder: Int)

  /** Number of entries that use [activityId]. */
  @Query("SELECT COUNT(*) FROM entry_activities WHERE activity_id = :activityId")
  suspend fun countEntriesUsingActivity(activityId: Long): Int

  /** Deleting an activity cascades to its entry links and goals. */
  @Query("DELETE FROM activities WHERE id = :id")
  suspend fun deleteActivityById(id: Long)

  @Query("DELETE FROM activities")
  suspend fun clearActivities()

  @Query("DELETE FROM activity_groups")
  suspend fun clearGroups()
}
