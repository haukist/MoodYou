package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/** Photo attachment stored privately inside the app files directory for an [EntryEntity]. */
@Entity(
  tableName = "entry_photos",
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
    Index(value = ["created_at"]),
  ],
)
data class EntryPhotoEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  @ColumnInfo(name = "entry_id") val entryId: Long,
  @ColumnInfo(name = "relative_path") val relativePath: String,
  val width: Int = 0,
  val height: Int = 0,
  @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
  @ColumnInfo(name = "created_at") val createdAt: Long,
)
