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

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertScale(scale: ScaleEntity): Long

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertScales(scales: List<ScaleEntity>)

  @Update
  suspend fun updateScale(scale: ScaleEntity)

  @Query("UPDATE scales SET is_archived = :archived WHERE id = :id")
  suspend fun setArchived(id: Long, archived: Boolean)

  @Query("UPDATE scales SET name = :name, icon_key = :iconKey WHERE id = :id")
  suspend fun updateNameAndIcon(id: Long, name: String, iconKey: String)

  @Query("UPDATE scales SET labels_json = :labelsJson WHERE id = :id")
  suspend fun updateLabels(id: Long, labelsJson: String)

  @Query("UPDATE scales SET sort_order = :sortOrder WHERE id = :id")
  suspend fun setSortOrder(id: Long, sortOrder: Int)

  /** Number of entries that recorded a value for [scaleId]. */
  @Query("SELECT COUNT(*) FROM entry_scale_values WHERE scale_id = :scaleId")
  suspend fun countEntriesUsingScale(scaleId: Long): Int

  /** Deleting a scale cascades to the values recorded for it. */
  @Query("DELETE FROM scales WHERE id = :id")
  suspend fun deleteScaleById(id: Long)

  @Query("DELETE FROM scales")
  suspend fun clearScales()
}
