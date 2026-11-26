package io.github.haukist.moodyou.ui.components

import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.FavoriteBorder
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.media.VoiceMemoController
import io.github.haukist.moodyou.domain.DayEntryGroup
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MarkdownFormatter
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale
import java.time.LocalDate

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun EntryCard(
  item: EntryWithDetails,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  onDeleteClick: () -> Unit,
  modifier: Modifier = Modifier,
  today: LocalDate = LocalDate.now(),
  shape: Shape = RoundedCornerShape(28.dp),
  showDateInHeader: Boolean = true,
  scalesById: Map<Long, ScaleEntity> = emptyMap(),
  voiceMemoController: VoiceMemoController? = null,
  onPhotoClick: ((String) -> Unit)? = null,
) {
  val palette = LocalMoodPalette.current
  val moodColor = palette.colorForLevel(item.mood.groupId)
  val logicalDate = runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }.getOrNull()
  val dateText = if (logicalDate != null) {
    LogicalDateHelper.formatEntryDateLabel(logicalDate, today)
  } else {
    item.entry.logicalDate
  }
  val timeText = LogicalDateHelper.formatTime(item.entry.timestampUtc)

  val favScale by animateFloatAsState(
    targetValue = if (item.entry.isFavorite) 1.15f else 1f,
    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    label = "favScale",
  )

  Surface(
    onClick = onClick,
    shape = shape,
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    tonalElevation = 1.dp,
    shadowElevation = 0.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
    modifier = modifier
      .fillMaxWidth()
      .springPressScale(pressedScale = 0.98f),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .animateContentSize(MaterialTheme.motionScheme.defaultSpatialSpec())
        .padding(16.dp),
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier.fillMaxWidth(),
      ) {
        MoodBadge(
          moodLevel = item.mood.groupId,
          size = 50.dp,
        )
        Spacer(Modifier.width(14.dp))
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = if (showDateInHeader) "$dateText  $timeText" else timeText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = item.mood.name,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.Bold,
            color = moodColor,
          )
        }
        IconButton(
          onClick = onToggleFavorite,
          modifier = Modifier.graphicsLayer {
            scaleX = favScale
            scaleY = favScale
          },
        ) {
          Icon(
            imageVector = if (item.entry.isFavorite) Icons.Rounded.Favorite else Icons.Rounded.FavoriteBorder,
            contentDescription = if (item.entry.isFavorite) "お気に入り解除" else "お気に入り登録",
            tint = if (item.entry.isFavorite) Color(0xFFE53935) else MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = onDeleteClick) {
          Icon(
            imageVector = Icons.Rounded.DeleteOutline,
            contentDescription = "削除",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (item.activities.isNotEmpty()) {
        Spacer(Modifier.height(12.dp))
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          item.activities.forEach { activity ->
            Row(
              verticalAlignment = Alignment.CenterVertically,
              modifier = Modifier
                .clip(CircleShape)
                .border(
                  width = 1.dp,
                  color = MaterialTheme.colorScheme.outlineVariant,
                  shape = CircleShape,
                )
                .background(MaterialTheme.colorScheme.surfaceContainerLow)
                .padding(horizontal = 10.dp, vertical = 6.dp),
            ) {
              Icon(
                imageVector = ActivityIconCatalog.resolve(activity.iconKey),
                contentDescription = null,
                tint = moodColor,
                modifier = Modifier.size(16.dp),
              )
              Spacer(Modifier.width(6.dp))
              Text(
                text = activity.name,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
          }
        }
      }

      if (item.entry.noteTitle.isNotBlank() || item.entry.noteText.isNotBlank()) {
        Spacer(Modifier.height(12.dp))
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .height(IntrinsicSize.Min),
        ) {
          Box(
            modifier = Modifier
              .width(3.5.dp)
              .fillMaxHeight()
              .clip(CircleShape)
              .background(moodColor),
          )
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            if (item.entry.noteTitle.isNotBlank()) {
              Text(
                text = item.entry.noteTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (item.entry.noteText.isNotBlank()) {
                Spacer(Modifier.height(2.dp))
              }
            }
            if (item.entry.noteText.isNotBlank()) {
              Text(
                text = remember(item.entry.noteText) {
                  MarkdownFormatter.renderMarkdownAnnotatedString(item.entry.noteText)
                },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 4,
                overflow = TextOverflow.Ellipsis,
              )
            }
          }
        }
      }

      if (item.scaleValues.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          item.scaleValues.forEach { sv ->
            val scale = scalesById[sv.scaleId]
            if (scale != null) {
              val maxVal = scale.maxValue().coerceAtLeast(1)
              val fraction = (sv.value.toFloat() / maxVal.toFloat()).coerceIn(0f, 1f)
              Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
              ) {
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 10.dp, vertical = 7.dp),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.fillMaxWidth(),
                  ) {
                    Icon(
                      imageVector = ActivityIconCatalog.resolve(scale.iconKey),
                      contentDescription = null,
                      tint = moodColor,
                      modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text(
                      text = scale.name,
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.Medium,
                      modifier = Modifier.weight(1f),
                    )
                    Text(
                      text = scale.labelForValue(sv.value),
                      style = MaterialTheme.typography.labelMedium,
                      fontWeight = FontWeight.Bold,
                      color = moodColor,
                    )
                  }
                  Spacer(Modifier.height(4.dp))
                  LinearProgressIndicator(
                    progress = { fraction },
                    color = moodColor,
                    trackColor = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(5.dp)
                      .clip(CircleShape),
                  )
                }
              }
            }
          }
        }
      }

      if (item.photos.isNotEmpty()) {
        val orderedPhotos = remember(item.photos) { item.orderedPhotos }
        Spacer(Modifier.height(10.dp))
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          items(orderedPhotos, key = { "${it.id}_${it.relativePath}" }) { photo ->
            LocalPhotoImage(
              relativePath = photo.relativePath,
              contentDescription = "添付写真",
              maxDecodeSize = 360,
              modifier = Modifier
                .size(74.dp)
                .clip(RoundedCornerShape(14.dp))
                .clickable(enabled = onPhotoClick != null) {
                  onPhotoClick?.invoke(photo.relativePath)
                },
            )
          }
        }
      }

      if (item.voiceMemos.isNotEmpty()) {
        Spacer(Modifier.height(10.dp))
        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
          item.voiceMemos.forEach { memo ->
            VoiceMemoPlayerBar(
              relativePath = memo.relativePath,
              durationMs = memo.durationMs,
              controller = voiceMemoController,
            )
          }
        }
      }
    }
  }
}

/**
 * Renders entries for a single day: standalone card for 1 entry, or an M3 Expressive segmented
 * stack with a date header and mood summary dots when 2+ entries share the same date.
 */
@Composable
fun EntryDayGroupSection(
  group: DayEntryGroup,
  onEntryClick: (Long) -> Unit,
  onToggleFavorite: (EntryWithDetails) -> Unit,
  onDeleteEntry: (EntryWithDetails) -> Unit,
  modifier: Modifier = Modifier,
  today: LocalDate = LocalDate.now(),
  scalesById: Map<Long, ScaleEntity> = emptyMap(),
  voiceMemoController: VoiceMemoController? = null,
  onPhotoClick: ((String) -> Unit)? = null,
) {
  if (group.entries.size <= 1) {
    val single = group.entries.firstOrNull() ?: return
    EntryCard(
      item = single,
      onClick = { onEntryClick(single.entry.id) },
      onToggleFavorite = { onToggleFavorite(single) },
      onDeleteClick = { onDeleteEntry(single) },
      today = today,
      shape = RoundedCornerShape(28.dp),
      showDateInHeader = true,
      scalesById = scalesById,
      voiceMemoController = voiceMemoController,
      onPhotoClick = onPhotoClick,
      modifier = modifier,
    )
    return
  }

  val palette = LocalMoodPalette.current
  val parsedDate = runCatching { LogicalDateHelper.parseDate(group.logicalDate) }.getOrNull()
  val headerDateText = if (parsedDate != null) {
    LogicalDateHelper.formatEntryDateLabel(parsedDate, today)
  } else {
    group.logicalDate
  }
  val totalSegments = group.entries.size + 1

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(2.dp),
  ) {
    Surface(
      shape = groupedCardShape(index = 0, count = totalSegments, outerRadius = 28.dp, innerRadius = 6.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLow,
      border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = headerDateText,
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Row(
          horizontalArrangement = Arrangement.spacedBy(4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          group.entries.take(5).forEach { entry ->
            Box(
              modifier = Modifier
                .size(8.dp)
                .clip(CircleShape)
                .background(palette.colorForLevel(entry.mood.groupId)),
            )
          }
        }
        Spacer(Modifier.width(10.dp))
        Surface(
          shape = CircleShape,
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Text(
            text = "${group.entries.size}件",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
          )
        }
      }
    }

    group.entries.forEachIndexed { idx, entry ->
      EntryCard(
        item = entry,
        onClick = { onEntryClick(entry.entry.id) },
        onToggleFavorite = { onToggleFavorite(entry) },
        onDeleteClick = { onDeleteEntry(entry) },
        today = today,
        shape = groupedCardShape(index = idx + 1, count = totalSegments, outerRadius = 28.dp, innerRadius = 6.dp),
        showDateInHeader = false,
        scalesById = scalesById,
        voiceMemoController = voiceMemoController,
        onPhotoClick = onPhotoClick,
      )
    }
  }
}
