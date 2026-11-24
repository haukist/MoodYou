package io.github.haukist.moodyou.data.local.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.PrimaryKey
import kotlinx.serialization.json.Json

/** Customizable 5-step text scale or 1..10 numeric tracking scale. */
@Entity(tableName = "scales")
data class ScaleEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0,
  val name: String,
  @ColumnInfo(name = "icon_key") val iconKey: String,
  @ColumnInfo(name = "scale_type") val scaleType: String,
  @ColumnInfo(name = "labels_json") val labelsJson: String = "[]",
  @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
  @ColumnInfo(name = "is_archived") val isArchived: Boolean = false,
) {
  fun parsedLabels(): List<String> {
    if (scaleType == TYPE_NUMBER_10) {
      return (1..10).map { it.toString() }
    }
    return runCatching { Json.decodeFromString<List<String>>(labelsJson) }
      .getOrElse { emptyList() }
      .ifEmpty { DEFAULT_TEXT_5_LABELS }
  }

  fun labelForValue(value: Int): String {
    return if (scaleType == TYPE_NUMBER_10) {
      "${value.coerceIn(1, 10)} / 10"
    } else {
      val labels = parsedLabels()
      val idx = (value - 1).coerceIn(0, labels.lastIndex)
      labels[idx]
    }
  }

  fun maxValue(): Int = if (scaleType == TYPE_NUMBER_10) 10 else 5

  companion object {
    const val TYPE_TEXT_5 = "TEXT_5"
    const val TYPE_NUMBER_10 = "NUMBER_10"
    val DEFAULT_TEXT_5_LABELS = listOf("とても低い", "低い", "普通", "高い", "とても高い")

    fun encodeLabels(labels: List<String>): String = Json.encodeToString(labels)
  }
}

data class ScalePreset(
  val name: String,
  val iconKey: String,
  val scaleType: String,
  val labels: List<String>,
)

object ScalePresets {
  val all: List<ScalePreset> = listOf(
    ScalePreset(
      name = "エネルギー",
      iconKey = "tired",
      scaleType = ScaleEntity.TYPE_TEXT_5,
      labels = listOf("ぐったり", "少なめ", "ふつう", "元気", "満タン"),
    ),
    ScalePreset(
      name = "ストレス",
      iconKey = "anxious",
      scaleType = ScaleEntity.TYPE_TEXT_5,
      labels = listOf("なし", "軽い", "ふつう", "強い", "限界"),
    ),
    ScalePreset(
      name = "睡眠の質",
      iconKey = "sleep",
      scaleType = ScaleEntity.TYPE_TEXT_5,
      labels = listOf("最悪", "浅い", "ふつう", "よく眠れた", "快眠"),
    ),
    ScalePreset(
      name = "痛み・不調",
      iconKey = "bath",
      scaleType = ScaleEntity.TYPE_TEXT_5,
      labels = listOf("なし", "違和感", "少し痛い", "かなり痛い", "耐えがたい"),
    ),
    ScalePreset(
      name = "食事の健康度",
      iconKey = "healthy_food",
      scaleType = ScaleEntity.TYPE_TEXT_5,
      labels = listOf("ジャンク", "偏り気味", "ふつう", "健康的", "とても健康的"),
    ),
    ScalePreset(
      name = "前向きさ",
      iconKey = "sunny",
      scaleType = ScaleEntity.TYPE_TEXT_5,
      labels = listOf("後ろ向き", "やや低め", "中立", "前向き", "とても前向き"),
    ),
    ScalePreset(
      name = "生産性",
      iconKey = "work",
      scaleType = ScaleEntity.TYPE_NUMBER_10,
      labels = emptyList(),
    ),
    ScalePreset(
      name = "集中度",
      iconKey = "focus",
      scaleType = ScaleEntity.TYPE_NUMBER_10,
      labels = emptyList(),
    ),
  )
}
