package io.github.haukist.moodyou.data.media

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.media.ExifInterface
import android.net.Uri
import android.util.Log
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

data class ImportedPhoto(
  val relativePath: String,
  val width: Int,
  val height: Int,
)

/** Manages app-private storage for entry photos and voice memos. */
object MediaStorageHelper {
  private const val TAG = "MediaStorageHelper"
  private const val PHOTOS_DIR = MediaPathValidator.PHOTOS_DIR
  private const val VOICE_MEMOS_DIR = MediaPathValidator.VOICE_MEMOS_DIR
  private const val MAX_DIMENSION_PX = 1600

  fun resolveSafeFile(context: Context, relativePath: String): File? =
    MediaPathValidator.resolveSafeMediaFile(context.filesDir, relativePath)

  /** Deletes a validated app-private media file under [filesDir], returning true if removed. */
  fun deleteRelativeFile(filesDir: File, relativePath: String): Boolean =
    try {
      val file = MediaPathValidator.resolveSafeMediaFile(filesDir, relativePath) ?: return false
      if (!file.isFile) return false
      val deleted = file.delete()
      if (!deleted) {
        Log.w(TAG, "Failed to delete existing media file")
      }
      deleted
    } catch (e: Exception) {
      Log.w(TAG, "Failed to delete media file", e)
      false
    }

  fun deleteRelativeFile(context: Context, relativePath: String): Boolean =
    deleteRelativeFile(context.filesDir, relativePath)

  fun createVoiceMemoFile(context: Context): Pair<File, String> {
    val dir = File(context.filesDir, VOICE_MEMOS_DIR).apply { mkdirs() }
    val filename = "memo_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.m4a"
    val file = File(dir, filename)
    return file to "$VOICE_MEMOS_DIR/$filename"
  }

  suspend fun importPhotoFromUri(context: Context, uri: Uri): ImportedPhoto? = withContext(Dispatchers.IO) {
    runCatching {
      val resolver = context.contentResolver
      val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
      resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return@withContext null

      var sampleSize = 1
      val maxOrig = maxOf(bounds.outWidth, bounds.outHeight)
      while (maxOrig / (sampleSize * 2) >= MAX_DIMENSION_PX) {
        sampleSize *= 2
      }

      // Read EXIF before decoding so no decoded bitmap is held across this extra stream open.
      val orientation = resolver.openInputStream(uri)?.use { input ->
        runCatching {
          ExifInterface(input).getAttributeInt(
            ExifInterface.TAG_ORIENTATION,
            ExifInterface.ORIENTATION_NORMAL,
          )
        }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)
      } ?: ExifInterface.ORIENTATION_NORMAL

      val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sampleSize }
      val decoded = resolver.openInputStream(uri)?.use {
        BitmapFactory.decodeStream(it, null, decodeOpts)
      } ?: return@withContext null

      // Track every intermediate bitmap so native pixel memory is released even when a transform,
      // compression, or file write throws midway.
      val intermediates = mutableListOf(decoded)
      var outFile: File? = null
      var saved = false
      try {
        val rotated = applyExifOrientation(decoded, orientation)
        if (rotated !== decoded) intermediates += rotated
        val finalBitmap = scaleDownIfNeeded(rotated, MAX_DIMENSION_PX)
        if (finalBitmap !== rotated) intermediates += finalBitmap

        val dir = File(context.filesDir, PHOTOS_DIR).apply { mkdirs() }
        val filename = "photo_${System.currentTimeMillis()}_${UUID.randomUUID().toString().take(6)}.jpg"
        val target = File(dir, filename)
        outFile = target
        val compressed = FileOutputStream(target).use { fos ->
          finalBitmap.compress(Bitmap.CompressFormat.JPEG, 88, fos)
        }
        if (!compressed || target.length() <= 0L) {
          Log.w(TAG, "JPEG compression failed for imported photo")
          return@withContext null
        }
        saved = true
        ImportedPhoto(
          relativePath = "$PHOTOS_DIR/$filename",
          width = finalBitmap.width,
          height = finalBitmap.height,
        )
      } finally {
        intermediates.forEach { bitmap -> if (!bitmap.isRecycled) bitmap.recycle() }
        if (!saved) outFile?.delete()
      }
    }.getOrNull()
  }

  private fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
      ExifInterface.ORIENTATION_ROTATE_90 -> matrix.postRotate(90f)
      ExifInterface.ORIENTATION_ROTATE_180 -> matrix.postRotate(180f)
      ExifInterface.ORIENTATION_ROTATE_270 -> matrix.postRotate(270f)
      ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.preScale(-1f, 1f)
      ExifInterface.ORIENTATION_FLIP_VERTICAL -> matrix.preScale(1f, -1f)
      else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
  }

  private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
    val maxSide = maxOf(bitmap.width, bitmap.height)
    if (maxSide <= maxDim) return bitmap
    val ratio = maxDim.toFloat() / maxSide.toFloat()
    val newW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
    val newH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, newW, newH, true)
  }
}
