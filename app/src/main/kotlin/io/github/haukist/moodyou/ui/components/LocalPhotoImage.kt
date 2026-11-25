package io.github.haukist.moodyou.ui.components

import android.content.ComponentCallbacks2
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
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/**
 * Process-wide decoded photo cache, bounded by decoded byte size (KiB) rather than entry count so a
 * handful of full-screen bitmaps cannot exhaust the heap. Budget: 1/8 of the max heap, capped at
 * [MAX_CACHE_KIB].
 */
private object LocalBitmapCache {
  private const val MAX_CACHE_KIB = 64 * 1024

  val maxSizeKib: Int = (Runtime.getRuntime().maxMemory() / 1024L / 8L)
    .coerceIn(4L * 1024L, MAX_CACHE_KIB.toLong())
    .toInt()

  val cache = object : LruCache<String, ImageBitmap>(maxSizeKib) {
    override fun sizeOf(key: String, value: ImageBitmap): Int =
      (value.asAndroidBitmap().allocationByteCount / 1024).coerceAtLeast(1)
  }
}

fun clearLocalPhotoBitmapCache() {
  LocalBitmapCache.cache.evictAll()
}

/** Shrinks the decoded photo cache in response to [android.content.ComponentCallbacks2.onTrimMemory]. */
@Suppress("DEPRECATION")
fun trimLocalPhotoBitmapCache(level: Int) {
  val cache = LocalBitmapCache.cache
  when {
    level >= ComponentCallbacks2.TRIM_MEMORY_BACKGROUND -> cache.evictAll()
    level >= ComponentCallbacks2.TRIM_MEMORY_UI_HIDDEN -> cache.trimToSize(cache.maxSize() / 2)
    level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_LOW -> cache.evictAll()
    level >= ComponentCallbacks2.TRIM_MEMORY_RUNNING_MODERATE -> cache.trimToSize(cache.maxSize() / 2)
  }
}

/**
 * Returns the power-of-two `inSampleSize` that brings the longer edge of a [width]x[height] image
 * down to the smallest size that is still at least [maxSize] (so the result is within
 * `[maxSize, 2 * maxSize)` on its longer edge, or unchanged when already smaller).
 */
internal fun computePhotoSampleSize(width: Int, height: Int, maxSize: Int): Int {
  val longEdge = maxOf(width, height)
  if (longEdge <= 0 || maxSize <= 0) return 1
  var sample = 1
  while (longEdge / (sample * 2) >= maxSize) {
    sample *= 2
  }
  return sample
}

/**
 * Displays an app-private photo decoded off the main thread.
 *
 * @param maxDecodeSize upper bound (px) for the decoded bitmap's longer edge before display
 *   scaling; the decoded bitmap's longer edge falls within `[maxDecodeSize, 2 * maxDecodeSize)`.
 */
@Composable
fun LocalPhotoImage(
  relativePath: String,
  contentDescription: String?,
  modifier: Modifier = Modifier,
  contentScale: ContentScale = ContentScale.Crop,
  maxDecodeSize: Int = 800,
) {
  val context = LocalContext.current
  val cacheKey = "$relativePath@$maxDecodeSize"
  var bitmap by remember(cacheKey) { mutableStateOf(LocalBitmapCache.cache.get(cacheKey)) }
  var loadFailed by remember(cacheKey) { mutableStateOf(false) }

  LaunchedEffect(cacheKey) {
    if (bitmap != null) return@LaunchedEffect
    val loaded = withContext(Dispatchers.IO) {
      runCatching {
        val file = MediaStorageHelper.resolveSafeFile(context, relativePath) ?: return@runCatching null
        if (!file.isFile) return@runCatching null
        val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        BitmapFactory.decodeFile(file.absolutePath, bounds)
        if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@runCatching null
        val opts = BitmapFactory.Options().apply {
          inSampleSize = computePhotoSampleSize(bounds.outWidth, bounds.outHeight, maxDecodeSize)
        }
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
          maxDecodeSize = 1600,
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
