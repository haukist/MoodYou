package io.github.haukist.moodyou.ui.components

import android.graphics.BitmapFactory
import android.util.LruCache
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrokenImage
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private object LocalBitmapCache {
  val cache = LruCache<String, ImageBitmap>(40)
}

fun clearLocalPhotoBitmapCache() {
  LocalBitmapCache.cache.evictAll()
}

@Composable
fun LocalPhotoImage(
  relativePath: String,
  contentDescription: String?,
  modifier: Modifier = Modifier,
  contentScale: ContentScale = ContentScale.Crop,
  maxDecodeWidth: Int = 800,
) {
  val context = LocalContext.current
  val cacheKey = "$relativePath@$maxDecodeWidth"
  var bitmap by remember(cacheKey) { mutableStateOf(LocalBitmapCache.cache.get(cacheKey)) }
  var loadFailed by remember(cacheKey) { mutableStateOf(false) }

  LaunchedEffect(cacheKey) {
    if (bitmap != null) return@LaunchedEffect
    val loaded = withContext(Dispatchers.IO) {
      runCatching {
        val file = MediaStorageHelper.resolveSafeFile(context, relativePath) ?: return@runCatching null
        if (!file.exists()) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        var sample = 1
        while (bounds.outWidth > maxDecodeWidth * sample * 2) {
          sample *= 2
        }
        val opts = BitmapFactory.Options().apply { inSampleSize = sample }
        BitmapFactory.decodeFile(file.absolutePath, opts)?.asImageBitmap()
      }.getOrNull()
    }
    if (loaded != null) {
      LocalBitmapCache.cache.put(cacheKey, loaded)
      bitmap = loaded
    } else {
      loadFailed = true
    }
  }

  val img = bitmap
  if (img != null) {
    Image(
      bitmap = img,
      contentDescription = contentDescription,
      contentScale = contentScale,
      modifier = modifier,
    )
  } else {
    Box(
      modifier = modifier.background(MaterialTheme.colorScheme.surfaceContainerHigh),
      contentAlignment = Alignment.Center,
    ) {
      Icon(
        imageVector = if (loadFailed) Icons.Rounded.BrokenImage else Icons.Rounded.Image,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

@Composable
fun FullScreenPhotoDialog(
  relativePath: String,
  onDismiss: () -> Unit,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
) {
  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false),
  ) {
    Surface(
      modifier = Modifier.fillMaxSize(),
      color = Color.Black.copy(alpha = 0.94f),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        LocalPhotoImage(
          relativePath = relativePath,
          contentDescription = "添付写真",
          contentScale = ContentScale.Fit,
          maxDecodeWidth = 1600,
          modifier = Modifier
            .fillMaxSize()
            .clickable(onClick = onDismiss),
        )

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.TopCenter)
            .padding(top = 42.dp, start = 16.dp, end = 16.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          IconButton(
            onClick = onDismiss,
            colors = IconButtonDefaults.iconButtonColors(
              containerColor = Color.Black.copy(alpha = 0.55f),
              contentColor = Color.White,
            ),
          ) {
            Icon(Icons.Rounded.Close, contentDescription = "閉じる")
          }

          if (actionLabel != null && onAction != null) {
            FilledTonalButton(onClick = onAction) {
              Text(actionLabel)
            }
          }
        }
      }
    }
  }
}
