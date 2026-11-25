package io.github.haukist.moodyou.ui.screens.manage

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.EntryPhotoEntity
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.ui.components.FullScreenPhotoDialog
import io.github.haukist.moodyou.ui.components.LocalPhotoImage
import java.time.Instant
import java.time.YearMonth
import java.time.ZoneId

private const val GALLERY_COLUMNS = 3

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PhotoGalleryScreen(
  photos: List<EntryPhotoEntity>,
  onOpenEntry: (Long) -> Unit,
  onBack: () -> Unit,
) {
  var selectedPhoto by remember { mutableStateOf<EntryPhotoEntity?>(null) }

  val groupedByMonth = remember(photos) {
    photos.groupBy { photo ->
      val ym = Instant.ofEpochMilli(photo.createdAt)
        .atZone(ZoneId.systemDefault())
        .toLocalDate()
        .let { YearMonth.from(it) }
      LogicalDateHelper.formatYearMonthJa(ym)
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("フォトギャラリー", fontWeight = FontWeight.Bold) },
      )
    },
  ) { innerPadding ->
    if (photos.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding)
          .padding(24.dp),
        contentAlignment = Alignment.Center,
      ) {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier.padding(28.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Icon(
              imageVector = Icons.Rounded.PhotoLibrary,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(44.dp),
            )
            Spacer(Modifier.height(12.dp))
            Text("写真がまだありません", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(4.dp))
            Text(
              text = "記録に写真を添付すると、ここに月ごとのギャラリーとして並びます。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    } else {
      // Virtualized grid: each photo is its own lazy item so only visible thumbnails are
      // composed/decoded, with month titles spanning the full row.
      LazyVerticalGrid(
        columns = GridCells.Fixed(GALLERY_COLUMNS),
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentPadding = PaddingValues(16.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        groupedByMonth.entries.forEachIndexed { index, (monthTitle, monthPhotos) ->
          item(
            key = "gallery_header_$monthTitle",
            span = { GridItemSpan(maxLineSpan) },
            contentType = "header",
          ) {
            Text(
              text = "$monthTitle (${monthPhotos.size}枚)",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(top = if (index == 0) 0.dp else 12.dp, bottom = 2.dp),
            )
          }
          items(
            items = monthPhotos,
            key = { photo -> "gallery_photo_${photo.id}" },
            contentType = { "photo" },
          ) { photo ->
            LocalPhotoImage(
              relativePath = photo.relativePath,
              contentDescription = "ギャラリー写真",
              maxDecodeSize = 480,
              modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(1f)
                .clip(RoundedCornerShape(14.dp))
                .clickable { selectedPhoto = photo },
            )
          }
        }
      }
    }
  }

  selectedPhoto?.let { photo ->
    FullScreenPhotoDialog(
      relativePath = photo.relativePath,
      onDismiss = { selectedPhoto = null },
      actionLabel = "この記録を開く",
      onAction = {
        selectedPhoto = null
        onOpenEntry(photo.entryId)
      },
    )
  }
}
