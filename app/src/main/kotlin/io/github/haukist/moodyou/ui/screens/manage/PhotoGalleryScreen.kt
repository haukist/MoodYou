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
import androidx.compose.foundation.lazy.LazyColumn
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
      LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .padding(innerPadding),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
      ) {
        groupedByMonth.forEach { (monthTitle, monthPhotos) ->
          item(key = "gallery_$monthTitle") {
            Surface(
              shape = RoundedCornerShape(28.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLow,
            ) {
              Column(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(14.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
              ) {
                Text(
                  text = "$monthTitle (${monthPhotos.size}枚)",
                  style = MaterialTheme.typography.titleSmall,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.primary,
                )
                val rows = monthPhotos.chunked(3)
                rows.forEach { rowPhotos ->
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                  ) {
                    rowPhotos.forEach { photo ->
                      LocalPhotoImage(
                        relativePath = photo.relativePath,
                        contentDescription = "ギャラリー写真",
                        maxDecodeWidth = 480,
                        modifier = Modifier
                          .weight(1f)
                          .aspectRatio(1f)
                          .clip(RoundedCornerShape(14.dp))
                          .clickable { selectedPhoto = photo },
                      )
                    }
                    repeat(3 - rowPhotos.size) {
                      Spacer(Modifier.weight(1f))
                    }
                  }
                }
              }
            }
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
