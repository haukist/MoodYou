package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface WritingTemplateDao {
  @Query("SELECT * FROM writing_templates ORDER BY sort_order ASC, id ASC")
  fun observeTemplates(): Flow<List<WritingTemplateEntity>>

  @Query("SELECT * FROM writing_templates ORDER BY sort_order ASC, id ASC")
  suspend fun getAllTemplates(): List<WritingTemplateEntity>

  @Query("SELECT COUNT(*) FROM writing_templates")
  suspend fun getCount(): Int

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertTemplate(template: WritingTemplateEntity): Long

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertTemplates(templates: List<WritingTemplateEntity>)

  @Update
  suspend fun updateTemplate(template: WritingTemplateEntity)

  @Query("DELETE FROM writing_templates WHERE id = :id")
  suspend fun deleteTemplateById(id: Long)

  @Query("DELETE FROM writing_templates")
  suspend fun clearTemplates()
}
