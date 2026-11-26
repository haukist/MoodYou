package io.github.haukist.moodyou.ui.screens.memories

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.History
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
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
import io.github.haukist.moodyou.ui.components.EntryCard
import io.github.haukist.moodyou.ui.components.FullScreenPhotoDialog

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun MemoriesScreen(
  snapshot: MemoriesSnapshot,
  excludedMoodGroups: Set<Int>,
  memoriesNotificationEnabled: Boolean,
  scalesById: Map<Long, ScaleEntity>,
  voiceMemoController: VoiceMemoController?,
  onExcludedGroupsChange: (Set<Int>) -> Unit,
  onNotificationEnabledChange: (Boolean) -> Unit,
  onEntryClick: (Long) -> Unit,
  onToggleFavorite: (EntryWithDetails) -> Unit,
  onDeleteEntry: (Long) -> Unit,
  onBack: () -> Unit,
) {
  var previewPhotoPath by remember { mutableStateOf<String?>(null) }
  var pendingDelete by remember { mutableStateOf<EntryWithDetails?>(null) }
  val groupTiers = listOf(
    1 to "最悪を除外",
    2 to "悪いを除外",
    3 to "普通を除外",
    4 to "良いを除外",
    5 to "最高を除外",
  )

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("思い出 (On This Day)", fontWeight = FontWeight.Bold) },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item(key = "memory_settings") {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "思い出の通知",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = "過去の同じ日の記録がある日に通知でお知らせ",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(Modifier.width(12.dp))
              Switch(
                checked = memoriesNotificationEnabled,
                onCheckedChange = onNotificationEnabledChange,
              )
            }
            Text(
              text = "振り返りから除外する気分（すべて同時除外は不可）",
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.SemiBold,
            )
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              groupTiers.forEach { (tier, label) ->
                val isExcluded = tier in excludedMoodGroups
                val wouldExcludeAll = !isExcluded && (excludedMoodGroups + tier).size >= 5
                FilterChip(
                  selected = isExcluded,
                  enabled = !wouldExcludeAll,
                  onClick = {
                    val next = if (isExcluded) excludedMoodGroups - tier else excludedMoodGroups + tier
                    if (next.size < 5) {
                      onExcludedGroupsChange(next)
                    }
                  },
                  label = { Text(label, maxLines = 1) },
                )
              }
            }
          }
        }
      }

      if (snapshot.onThisDayItems.isNotEmpty()) {
        item(key = "header_on_this_day") {
          SectionHeaderRow(icon = Icons.Rounded.History, title = "過去の同じ日 (On This Day)")
        }
        items(snapshot.onThisDayItems, key = { "otd_${it.entry.entry.id}" }) { item ->
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
              Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
              )
            }
            EntryCard(
              item = item.entry,
              showDateInHeader = true,
              scalesById = scalesById,
              voiceMemoController = voiceMemoController,
              onPhotoClick = { previewPhotoPath = it },
              onClick = { onEntryClick(item.entry.entry.id) },
              onToggleFavorite = { onToggleFavorite(item.entry) },
              onDeleteClick = { pendingDelete = item.entry },
            )
          }
        }
      }

      if (snapshot.recentThrowbacks.isNotEmpty()) {
        item(key = "header_throwback") {
          SectionHeaderRow(icon = Icons.Rounded.AutoAwesome, title = "最近の振り返り")
        }
        items(snapshot.recentThrowbacks, key = { "tb_${it.entry.entry.id}" }) { item ->
          Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
              Text(
                text = item.label,
                style = MaterialTheme.typography.labelLarge,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSecondaryContainer,
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
              )
            }
            EntryCard(
              item = item.entry,
              showDateInHeader = true,
              scalesById = scalesById,
              voiceMemoController = voiceMemoController,
              onPhotoClick = { previewPhotoPath = it },
              onClick = { onEntryClick(item.entry.entry.id) },
              onToggleFavorite = { onToggleFavorite(item.entry) },
              onDeleteClick = { pendingDelete = item.entry },
            )
          }
        }
      }

      if (snapshot.favoriteHighlights.isNotEmpty()) {
        item(key = "header_favorites") {
          SectionHeaderRow(icon = Icons.Rounded.AutoAwesome, title = "お気に入りハイライト")
        }
        items(snapshot.favoriteHighlights, key = { "fav_${it.entry.id}" }) { item ->
          EntryCard(
            item = item,
            showDateInHeader = true,
            scalesById = scalesById,
            voiceMemoController = voiceMemoController,
            onPhotoClick = { previewPhotoPath = it },
            onClick = { onEntryClick(item.entry.id) },
            onToggleFavorite = { onToggleFavorite(item) },
            onDeleteClick = { pendingDelete = item },
          )
        }
      }

      if (
        snapshot.onThisDayItems.isEmpty() &&
        snapshot.recentThrowbacks.isEmpty() &&
        snapshot.favoriteHighlights.isEmpty()
      ) {
        item(key = "memories_empty") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(28.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Icon(
                imageVector = Icons.Rounded.History,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(44.dp),
              )
              Spacer(Modifier.height(12.dp))
              Text(
                text = "対象となる思い出はまだありません",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
              )
              Spacer(Modifier.height(6.dp))
              Text(
                text = "記録を続けると、1週間前・1ヶ月前・数年前の今日やお気に入りの記録がここに並びます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
            }
          }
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

@Composable
private fun SectionHeaderRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  title: String,
) {
  Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(horizontal = 4.dp)) {
    Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.width(8.dp))
    Text(text = title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
  }
}
