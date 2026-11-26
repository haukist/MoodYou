package io.github.haukist.moodyou.data.local.entity

import androidx.room.Embedded
import androidx.room.Junction
import androidx.room.Relation

/** Hydrated entry containing its mood, activities, scale values, photos, and voice memos. */
data class EntryWithDetails(
  @Embedded val entry: EntryEntity,
  @Relation(parentColumn = "mood_id", entityColumn = "id")
  val mood: MoodEntity,
  @Relation(
    parentColumn = "id",
    entityColumn = "id",
    associateBy = Junction(
      value = EntryActivityCrossRef::class,
      parentColumn = "entry_id",
      entityColumn = "activity_id",
    ),
  )
  val activities: List<ActivityEntity>,
  @Relation(parentColumn = "id", entityColumn = "entry_id")
  val scaleValues: List<EntryScaleValueEntity> = emptyList(),
  @Relation(parentColumn = "id", entityColumn = "entry_id")
  val photos: List<EntryPhotoEntity> = emptyList(),
  @Relation(parentColumn = "id", entityColumn = "entry_id")
  val voiceMemos: List<EntryVoiceMemoEntity> = emptyList(),
) {
  /**
   * [photos] in their saved order. @Relation cannot ORDER BY, so the row order is not guaranteed;
   * use this wherever the order is visible.
   */
  val orderedPhotos: List<EntryPhotoEntity>
    get() = if (photos.size <= 1) photos else photos.sortedWith(PHOTO_ORDER)

  private companion object {
    val PHOTO_ORDER: Comparator<EntryPhotoEntity> = compareBy({ it.sortOrder }, { it.id })
  }
}
