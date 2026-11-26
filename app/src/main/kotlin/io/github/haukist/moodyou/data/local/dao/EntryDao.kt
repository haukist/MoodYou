package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.EntryActivityCrossRef
import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.data.local.entity.EntryScaleValueEntity
import io.github.haukist.moodyou.data.local.entity.EntryVoiceMemoEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import kotlinx.coroutines.flow.Flow

@Dao
interface EntryDao {
  @Transaction
  @Query("SELECT * FROM entries ORDER BY logical_date DESC, timestamp_utc DESC")
  fun observeAllEntriesWithDetails(): Flow<List<EntryWithDetails>>

  /**
   * Entries whose ISO `yyyy-MM-dd` logical date is within [firstDate]..[lastDate] (inclusive,
   * `firstDate <= lastDate`). A range rather than LIKE so SQLite can use the logical_date index.
   */
  @Transaction
  @Query(
    "SELECT * FROM entries WHERE logical_date BETWEEN :firstDate AND :lastDate " +
      "ORDER BY logical_date DESC, timestamp_utc DESC",
  )
  fun observeEntriesForDateRange(firstDate: String, lastDate: String): Flow<List<EntryWithDetails>>

  @Transaction
  @Query("SELECT * FROM entries WHERE logical_date = :date ORDER BY timestamp_utc DESC")
  fun observeEntriesForDate(date: String): Flow<List<EntryWithDetails>>

  @Transaction
  @Query("SELECT * FROM entries WHERE id = :id")
  suspend fun getEntryWithDetails(id: Long): EntryWithDetails?

  @Query("SELECT DISTINCT logical_date FROM entries ORDER BY logical_date")
  fun observeAllLoggedDates(): Flow<List<String>>

  @Query("SELECT * FROM entries ORDER BY logical_date ASC, timestamp_utc ASC")
  suspend fun getAllEntriesRaw(): List<EntryEntity>

  @Transaction
  @Query("SELECT * FROM entries ORDER BY logical_date DESC, timestamp_utc DESC")
  suspend fun getAllEntriesWithDetailsOnce(): List<EntryWithDetails>

  /** Logical dates of the entries tagged with [activityId], one row per entry. */
  @Query(
    "SELECT e.logical_date FROM entries e INNER JOIN entry_activities ea ON ea.entry_id = e.id " +
      "WHERE ea.activity_id = :activityId",
  )
  suspend fun getLogicalDatesForActivity(activityId: Long): List<String>

  /** Entries of any year whose logical date falls on one of [monthDays] (`MM-dd`). */
  @Transaction
  @Query("SELECT * FROM entries WHERE substr(logical_date, 6, 5) IN (:monthDays) ORDER BY timestamp_utc DESC")
  suspend fun getEntriesOnMonthDays(monthDays: List<String>): List<EntryWithDetails>

  @Query("SELECT * FROM entry_activities")
  suspend fun getAllCrossRefs(): List<EntryActivityCrossRef>

  // Explicit ABORT: REPLACE would DELETE conflicting rows and cascade-wipe child tables (H-6).
  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertEntry(entry: EntryEntity): Long

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertEntries(entries: List<EntryEntity>)

  @Update
  suspend fun updateEntry(entry: EntryEntity)

  @Query("UPDATE entries SET is_favorite = :favorite, updated_at = :updatedAt WHERE id = :id")
  suspend fun setFavorite(id: Long, favorite: Boolean, updatedAt: Long)

  @Query("DELETE FROM entries WHERE id = :id")
  suspend fun deleteEntryById(id: Long)

  @Insert(onConflict = OnConflictStrategy.IGNORE)
  suspend fun insertCrossRefs(refs: List<EntryActivityCrossRef>)

  @Query("DELETE FROM entry_activities WHERE entry_id = :entryId")
  suspend fun deleteCrossRefsForEntry(entryId: Long)

  @Query("DELETE FROM entry_activities")
  suspend fun clearCrossRefs()

  @Query("DELETE FROM entries")
  suspend fun clearEntries()

  // Scale values
  @Query("SELECT * FROM entry_scale_values")
  suspend fun getAllScaleValues(): List<EntryScaleValueEntity>

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertScaleValues(values: List<EntryScaleValueEntity>)

  @Query("DELETE FROM entry_scale_values WHERE entry_id = :entryId")
  suspend fun deleteScaleValuesForEntry(entryId: Long)

  @Query("DELETE FROM entry_scale_values")
  suspend fun clearScaleValues()

  // Photos
  @Query("SELECT * FROM entry_photos ORDER BY created_at DESC, sort_order ASC, id DESC")
  fun observeAllPhotos(): Flow<List<EntryPhotoEntity>>

  @Query("SELECT * FROM entry_photos ORDER BY entry_id ASC, sort_order ASC, id ASC")
  suspend fun getAllPhotos(): List<EntryPhotoEntity>

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertPhotos(photos: List<EntryPhotoEntity>)

  @Query("DELETE FROM entry_photos WHERE entry_id = :entryId")
  suspend fun deletePhotosForEntry(entryId: Long)

  @Query("DELETE FROM entry_photos")
  suspend fun clearPhotos()

  @Query("SELECT DISTINCT relative_path FROM entry_photos WHERE relative_path IN (:paths)")
  suspend fun findReferencedPhotoPaths(paths: List<String>): List<String>

  // Voice memos
  @Query("SELECT * FROM entry_voice_memos ORDER BY entry_id ASC, id ASC")
  suspend fun getAllVoiceMemos(): List<EntryVoiceMemoEntity>

  @Insert(onConflict = OnConflictStrategy.ABORT)
  suspend fun insertVoiceMemos(memos: List<EntryVoiceMemoEntity>)

  @Query("DELETE FROM entry_voice_memos WHERE entry_id = :entryId")
  suspend fun deleteVoiceMemosForEntry(entryId: Long)

  @Query("DELETE FROM entry_voice_memos")
  suspend fun clearVoiceMemos()

  @Query("SELECT DISTINCT relative_path FROM entry_voice_memos WHERE relative_path IN (:paths)")
  suspend fun findReferencedVoiceMemoPaths(paths: List<String>): List<String>
}
