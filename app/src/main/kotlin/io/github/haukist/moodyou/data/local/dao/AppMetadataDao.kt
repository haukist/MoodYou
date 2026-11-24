package io.github.haukist.moodyou.data.local.dao

import androidx.room.Dao
import androidx.room.Query
import androidx.room.Upsert
import io.github.haukist.moodyou.data.local.entity.AppMetadataEntity

@Dao
interface AppMetadataDao {
  @Query("SELECT `value` FROM app_metadata WHERE `key` = :key LIMIT 1")
  suspend fun getValue(key: String): String?

  @Upsert
  suspend fun putValue(entry: AppMetadataEntity)
}
