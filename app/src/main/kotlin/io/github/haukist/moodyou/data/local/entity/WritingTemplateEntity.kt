package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey

/** Reusable journal prompt / writing template for entry full notes. */
@Entity(tableName = "writing_templates")
data class WritingTemplateEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val title: String,
  @ColumnInfo(name = "body_markdown") val bodyMarkdown: String,
  @ColumnInfo(name = "icon_key") val iconKey: String = "book",
  @ColumnInfo(name = "is_builtin") val isBuiltin: Boolean = false,
  @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
)
