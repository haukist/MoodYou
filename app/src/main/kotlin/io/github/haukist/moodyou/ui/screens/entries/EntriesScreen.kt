package io.github.haukist.moodyou.ui.screens.entries

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.media.VoiceMemoController
import io.github.haukist.moodyou.domain.MemoriesSnapshot
import io.github.haukist.moodyou.domain.groupEntriesByLogicalDate
import io.github.haukist.moodyou.ui.components.EntryDayGroupSection
import io.github.haukist.moodyou.ui.components.FullScreenPhotoDialog
import io.github.haukist.moodyou.ui.components.MonthHeader
import io.github.haukist.moodyou.ui.components.MoodBadge
import io.github.haukist.moodyou.ui.theme.springPressScale
import java.time.YearMonth

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun EntriesScreen(
  yearMonth: YearMonth,
  entries: List<EntryWithDetails>,
  onPreviousMonth: () -> Unit,
  onNextMonth: () -> Unit,
  onSearchClick: () -> Unit,
  onEntryClick: (Long) -> Unit,
  onToggleFavorite: (EntryWithDetails) -> Unit,
  onDeleteEntry: (Long) -> Unit,
  onCreateTodayEntry: () -> Unit,
  bottomContentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  scalesById: Map<Long, ScaleEntity> = emptyMap(),
  voiceMemoController: VoiceMemoController? = null,
  memoriesSnapshot: MemoriesSnapshot = MemoriesSnapshot(),
  onOpenMemories: () -> Unit = {},
) {
  var pendingDelete by remember { mutableStateOf<EntryWithDetails?>(null) }
  var previewPhotoPath by remember { mutableStateOf<String?>(null) }
  // Hoisted above the empty/non-empty branch so the position survives the list briefly emptying.
  val listState = rememberLazyListState()
  val groupedDays = remember(entries) { groupEntriesByLogicalDate(entries) }
  val showOnThisDayBanner = memoriesSnapshot.onThisDayItems.isNotEmpty()
  // Tracked outside the branch too: an empty interlude must not reset the remembered leading key
  // while listState still anchors on it.
  KeepTopVisibleOnPrepend(
    state = listState,
    leadingKey = when {
      groupedDays.isEmpty() -> null
      showOnThisDayBanner -> ON_THIS_DAY_BANNER_KEY
      else -> groupedDays.first().logicalDate
    },
  )

  Column(modifier = modifier.fillMaxSize()) {
    MonthHeader(
      yearMonth = yearMonth,
      onPreviousMonth = onPreviousMonth,
      onNextMonth = onNextMonth,
      onSearchClick = onSearchClick,
    )

    if (entries.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(horizontal = 28.dp)
          .padding(bottomContentPadding),
        contentAlignment = Alignment.Center,
      ) {
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
          if (showOnThisDayBanner) {
            OnThisDayBanner(
              count = memoriesSnapshot.onThisDayItems.size,
              leadLabel = memoriesSnapshot.onThisDayItems.first().label,
              onClick = onOpenMemories,
            )
          }
          Surface(
            shape = MaterialTheme.shapes.large,
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(
              modifier = Modifier.padding(28.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              MoodBadge(moodLevel = 5, size = 76.dp)
              Spacer(Modifier.height(18.dp))
              Text(
                text = "この月の記録はまだありません",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
              )
              Spacer(Modifier.height(8.dp))
              Text(
                text = "今の気分やできたことを1タップから記録して、心の変化を見つけてみましょう。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
              Spacer(Modifier.height(20.dp))
              Button(
                onClick = onCreateTodayEntry,
                modifier = Modifier.springPressScale(),
              ) {
                Text("今日の気分を記録する")
              }
            }
          }
        }
      }
    } else {
      LazyColumn(
        state = listState,
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(
          start = 16.dp,
          end = 16.dp,
          top = 6.dp,
          bottom = bottomContentPadding.calculateBottomPadding() + 92.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        if (showOnThisDayBanner) {
          item(key = ON_THIS_DAY_BANNER_KEY) {
            OnThisDayBanner(
              count = memoriesSnapshot.onThisDayItems.size,
              leadLabel = memoriesSnapshot.onThisDayItems.first().label,
              onClick = onOpenMemories,
            )
          }
        }
        items(groupedDays, key = { it.logicalDate }) { group ->
          EntryDayGroupSection(
            group = group,
            onEntryClick = onEntryClick,
            onToggleFavorite = onToggleFavorite,
            onDeleteEntry = { pendingDelete = it },
            scalesById = scalesById,
            voiceMemoController = voiceMemoController,
            onPhotoClick = { previewPhotoPath = it },
            modifier = Modifier.animateItem(
              fadeInSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
              fadeOutSpec = MaterialTheme.motionScheme.fastEffectsSpec(),
              placementSpec = MaterialTheme.motionScheme.defaultSpatialSpec(),
            ),
          )
        }
      }
    }
  }

  pendingDelete?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text("記録を削除しますか？") },
      text = { Text("「${target.mood.name}」の記録を削除します。この操作は取り消せません。") },
      confirmButton = {
        TextButton(
          onClick = {
            onDeleteEntry(target.entry.id)
            pendingDelete = null
          }
        ) {
          Text("削除", color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDelete = null }) {
          Text("キャンセル")
        }
      },
    )
  }

  previewPhotoPath?.let { path ->
    FullScreenPhotoDialog(
      relativePath = path,
      onDismiss = { previewPhotoPath = null },
    )
  }
}

private const val ON_THIS_DAY_BANNER_KEY = "on_this_day_banner"

private class LeadingKeyHolder(var key: Any?)

/**
 * Keeps a list that was resting at the very top showing whatever item becomes the new first one.
 *
 * Keyed lazy lists anchor their scroll position to the previously first visible key, so an item
 * prepended above it (e.g. today's first entry arriving after a stale emission when returning
 * from the editor) would land just above the viewport. The check runs in [SideEffect], after the
 * new items are composed but before the list re-measures and re-anchors, so the "was at top"
 * reading still reflects the pre-change position; [LazyListState.requestScrollToItem] then wins
 * over the key-based anchoring in that same measure pass, without an extra frame.
 *
 * [leadingKey] is null while the list is empty; the last real key is kept so a later non-empty
 * list is still compared against what [state] last anchored on.
 */
@Composable
private fun KeepTopVisibleOnPrepend(state: LazyListState, leadingKey: Any?) {
  val previous = remember(state) { LeadingKeyHolder(leadingKey) }
  SideEffect {
    if (leadingKey == null) return@SideEffect
    val oldKey = previous.key
    previous.key = leadingKey
    if (oldKey != null && oldKey != leadingKey &&
      state.firstVisibleItemIndex == 0 && state.firstVisibleItemScrollOffset == 0
    ) {
      state.requestScrollToItem(0)
    }
  }
}

@Composable
private fun OnThisDayBanner(
  count: Int,
  leadLabel: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = RoundedCornerShape(24.dp),
    color = MaterialTheme.colorScheme.secondaryContainer,
    modifier = Modifier
      .fillMaxWidth()
      .springPressScale(),
  ) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = 16.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(
        imageVector = Icons.Rounded.History,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSecondaryContainer,
      )
      Spacer(Modifier.width(12.dp))
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = "思い出・$leadLabel",
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSecondaryContainer,
        )
        Text(
          text = "${count}件の過去の同じ日の記録があります",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSecondaryContainer.copy(alpha = 0.85f),
        )
      }
      Spacer(Modifier.width(8.dp))
      Icon(
        imageVector = Icons.Rounded.ChevronRight,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSecondaryContainer,
      )
    }
  }
}
