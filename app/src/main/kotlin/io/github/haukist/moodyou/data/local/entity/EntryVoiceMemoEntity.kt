package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Voice memo audio file attached to an [EntryEntity]. */
@Entity(
  tableName = "entry_voice_memos",
  foreignKeys = [
    ForeignKey(
      entity = EntryEntity::class,
      parentColumns = ["id"],
      childColumns = ["entry_id"],
      onDelete = ForeignKey.CASCADE,
    ),
  ],
  indices = [
    Index(value = ["entry_id"]),
  ],
)
data class EntryVoiceMemoEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(name = "entry_id") val entryId: Long,
  @ColumnInfo(name = "relative_path") val relativePath: String,
  @ColumnInfo(name = "duration_ms") val durationMs: Long = 0L,
  @ColumnInfo(name = "created_at") val createdAt: Long,
)
