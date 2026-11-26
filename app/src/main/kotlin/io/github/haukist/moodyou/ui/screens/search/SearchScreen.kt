package io.github.haukist.moodyou.ui.screens.search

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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Favorite
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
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
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.media.VoiceMemoController
import io.github.haukist.moodyou.domain.groupEntriesByLogicalDate
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.EntryDayGroupSection
import io.github.haukist.moodyou.ui.components.FullScreenPhotoDialog
import io.github.haukist.moodyou.ui.components.MoodBadge

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun SearchScreen(
  allEntries: List<EntryWithDetails>,
  moods: List<MoodEntity>,
  activities: List<ActivityEntity>,
  onEntryClick: (Long) -> Unit,
  onToggleFavorite: (EntryWithDetails) -> Unit,
  onDeleteEntry: (Long) -> Unit,
  onBack: () -> Unit,
  initialActivityId: Long? = null,
  scalesById: Map<Long, ScaleEntity> = emptyMap(),
  voiceMemoController: VoiceMemoController? = null,
) {
  var query by remember { mutableStateOf("") }
  var selectedLevels by remember { mutableStateOf<Set<Int>>(emptySet()) }
  var selectedActivityIds by remember(initialActivityId) {
    mutableStateOf(if (initialActivityId != null) setOf(initialActivityId) else emptySet())
  }
  var onlyFavorites by remember { mutableStateOf(false) }
  var onlyWithNotes by remember { mutableStateOf(false) }
  var onlyWithPhotos by remember { mutableStateOf(false) }
  var pendingDelete by remember { mutableStateOf<EntryWithDetails?>(null) }
  var previewPhotoPath by remember { mutableStateOf<String?>(null) }

  val filteredEntries = remember(
    allEntries,
    query,
    selectedLevels,
    selectedActivityIds,
    onlyFavorites,
    onlyWithNotes,
    onlyWithPhotos,
  ) {
    val normalizedQuery = query.trim().lowercase()
    allEntries.filter { item ->
      val matchesQuery = normalizedQuery.isEmpty() ||
        item.entry.noteTitle.lowercase().contains(normalizedQuery) ||
        item.entry.noteText.lowercase().contains(normalizedQuery) ||
        item.mood.name.lowercase().contains(normalizedQuery) ||
        item.activities.any { it.name.lowercase().contains(normalizedQuery) }

      val matchesMood = selectedLevels.isEmpty() || item.mood.groupId in selectedLevels
      val matchesActivities = selectedActivityIds.isEmpty() ||
        item.activities.any { it.id in selectedActivityIds }
      val matchesFavorite = !onlyFavorites || item.entry.isFavorite
      val matchesNote = !onlyWithNotes ||
        item.entry.noteTitle.isNotBlank() ||
        item.entry.noteText.isNotBlank()
      val matchesPhotos = !onlyWithPhotos || item.photos.isNotEmpty()

      matchesQuery && matchesMood && matchesActivities && matchesFavorite && matchesNote && matchesPhotos
    }
  }

  val hasAnyFilter = query.isNotBlank() ||
    selectedLevels.isNotEmpty() ||
    selectedActivityIds.isNotEmpty() ||
    onlyFavorites ||
    onlyWithNotes ||
    onlyWithPhotos

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("検索と絞り込み", fontWeight = FontWeight.Bold) },
        actions = {
          if (hasAnyFilter) {
            TextButton(
              onClick = {
                query = ""
                selectedLevels = emptySet()
                selectedActivityIds = emptySet()
                onlyFavorites = false
                onlyWithNotes = false
                onlyWithPhotos = false
              }
            ) {
              Text("クリア")
            }
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        placeholder = { Text("メモ、気分、アクティビティを検索...") },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
          if (query.isNotEmpty()) {
            IconButton(onClick = { query = "" }) {
              Icon(Icons.Rounded.Close, contentDescription = "検索文字を消去")
            }
          }
        },
        singleLine = true,
        shape = CircleShape,
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 6.dp),
      )

      // Quick filters + mood tier filters
      LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        item {
          FilterChip(
            selected = onlyFavorites,
            onClick = { onlyFavorites = !onlyFavorites },
            label = { Text("お気に入り") },
            leadingIcon = {
              Icon(Icons.Rounded.Favorite, contentDescription = null, modifier = Modifier.size(16.dp))
            },
          )
        }
        item {
          FilterChip(
            selected = onlyWithNotes,
            onClick = { onlyWithNotes = !onlyWithNotes },
            label = { Text("メモあり") },
            leadingIcon = {
              Icon(Icons.Rounded.Description, contentDescription = null, modifier = Modifier.size(16.dp))
            },
          )
        }
        item {
          FilterChip(
            selected = onlyWithPhotos,
            onClick = { onlyWithPhotos = !onlyWithPhotos },
            label = { Text("写真あり") },
            leadingIcon = {
              Icon(Icons.Rounded.Image, contentDescription = null, modifier = Modifier.size(16.dp))
            },
          )
        }
        for (level in 5 downTo 1) {
          val label = moods.firstOrNull { it.groupId == level && it.isDefault }?.name
            ?: moods.firstOrNull { it.groupId == level }?.name
            ?: "Lv.$level"
          val selected = level in selectedLevels
          item(key = "mood_filter_$level") {
            FilterChip(
              selected = selected,
              onClick = {
                selectedLevels = if (selected) selectedLevels - level else selectedLevels + level
              },
              label = { Text(label) },
              leadingIcon = {
                MoodBadge(moodLevel = level, size = 18.dp, selected = true)
              },
            )
          }
        }
      }

      // Activity filter chips
      if (activities.isNotEmpty()) {
        LazyRow(
          contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          items(activities, key = { it.id }) { activity ->
            val selected = activity.id in selectedActivityIds
            FilterChip(
              selected = selected,
              onClick = {
                selectedActivityIds = if (selected) {
                  selectedActivityIds - activity.id
                } else {
                  selectedActivityIds + activity.id
                }
              },
              label = { Text(activity.name) },
              leadingIcon = {
                Icon(
                  imageVector = ActivityIconCatalog.resolve(activity.iconKey),
                  contentDescription = null,
                  modifier = Modifier.size(16.dp),
                )
              },
            )
          }
        }
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 20.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "${filteredEntries.size}件の記録",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }

      if (filteredEntries.isEmpty()) {
        Box(
          modifier = Modifier
            .fillMaxSize()
            .padding(24.dp),
          contentAlignment = Alignment.Center,
        ) {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(
              modifier = Modifier.padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              MoodBadge(moodLevel = 3, size = 56.dp)
              Spacer(Modifier.height(12.dp))
              Text(
                text = "条件に一致する記録がありません",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
              )
              Spacer(Modifier.height(4.dp))
              Text(
                text = "検索キーワードや絞り込み条件を変えてお試しください。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        val groupedDays = remember(filteredEntries) { groupEntriesByLogicalDate(filteredEntries) }
        LazyColumn(
          modifier = Modifier.fillMaxSize(),
          contentPadding = PaddingValues(start = 16.dp, end = 16.dp, bottom = 24.dp),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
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
  }

  pendingDelete?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text("記録を削除しますか？") },
      text = { Text("「${target.mood.name}」の記録を削除します。") },
      confirmButton = {
        TextButton(
          onClick = {
            onDeleteEntry(target.entry.id)
            pendingDelete = null
          }
        ) { Text("削除", color = MaterialTheme.colorScheme.error) }
      },
      dismissButton = {
        TextButton(onClick = { pendingDelete = null }) { Text("キャンセル") }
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
