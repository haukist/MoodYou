package io.github.haukist.moodyou.data.media

import android.content.ContentResolver
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.core.graphics.createBitmap
import androidx.core.graphics.scale
import androidx.exifinterface.media.ExifInterface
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
      decodeFromUri(resolver, uri, bounds)
      if (bounds.outWidth <= 0 || bounds.outHeight <= 0) {
        Log.w(TAG, "Could not read bounds of imported photo (mime=${bounds.outMimeType})")
        return@withContext null
      }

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
      val decoded = decodeFromUri(resolver, uri, decodeOpts) ?: run {
        Log.w(TAG, "Failed to decode imported photo (mime=${bounds.outMimeType})")
        return@withContext null
      }

      // Track the live bitmap so native pixel memory is released even when a transform,
      // compression, or file write throws midway.
      var current: Bitmap = decoded
      var outFile: File? = null
      var saved = false
      try {
        // Recycle each superseded bitmap once its replacement exists so at most two are alive.
        fun advance(next: Bitmap) {
          if (next !== current) {
            current.recycle()
            current = next
          }
        }
        advance(applyExifOrientation(current, orientation))
        advance(scaleDownIfNeeded(current, MAX_DIMENSION_PX))
        // JPEG has no alpha channel: transparent pixels (GIF/PNG/WebP stickers) would turn black.
        advance(flattenOntoWhiteIfNeeded(current))
        val finalBitmap = current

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
        if (!current.isRecycled) current.recycle()
        if (!saved) outFile?.delete()
      }
    }.getOrNull()
  }

  /**
   * Returns [bitmap] transformed for an EXIF [orientation] tag (all eight values, including the
   * mirrored TRANSPOSE/TRANSVERSE cases), or [bitmap] itself when no transform is needed.
   * The caller owns both the input and a newly created result.
   */
  internal fun applyExifOrientation(bitmap: Bitmap, orientation: Int): Bitmap {
    val matrix = Matrix()
    when (orientation) {
      ExifInterface.ORIENTATION_FLIP_HORIZONTAL -> matrix.setScale(-1f, 1f)
      ExifInterface.ORIENTATION_ROTATE_180 -> matrix.setRotate(180f)
      ExifInterface.ORIENTATION_FLIP_VERTICAL -> {
        matrix.setRotate(180f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_TRANSPOSE -> {
        matrix.setRotate(90f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_90 -> matrix.setRotate(90f)
      ExifInterface.ORIENTATION_TRANSVERSE -> {
        matrix.setRotate(-90f)
        matrix.postScale(-1f, 1f)
      }
      ExifInterface.ORIENTATION_ROTATE_270 -> matrix.setRotate(-90f)
      else -> return bitmap
    }
    return Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
  }

  /** Reads the EXIF orientation tag of a local [file], defaulting to NORMAL on any failure. */
  internal fun readExifOrientation(file: File): Int =
    runCatching {
      ExifInterface(file.absolutePath).getAttributeInt(
        ExifInterface.TAG_ORIENTATION,
        ExifInterface.ORIENTATION_NORMAL,
      )
    }.getOrDefault(ExifInterface.ORIENTATION_NORMAL)

  /**
   * Decodes [uri] through a seekable file descriptor when the provider offers one, falling back to
   * a plain stream. Skia's GIF codec fails to produce pixels for some GIFs when fed a non-seekable
   * stream ("codec->getAndroidPixels() failed"), while the same files decode fine from a descriptor.
   */
  @Suppress("TooGenericExceptionCaught")
  private fun decodeFromUri(
    resolver: ContentResolver,
    uri: Uri,
    options: BitmapFactory.Options,
  ): Bitmap? {
    // Catch Exception (not Throwable) so provider RuntimeExceptions/IOExceptions fall back to
    // openInputStream(), while JVM Errors such as OutOfMemoryError are never retried.
    try {
      resolver.openFileDescriptor(uri, "r")?.use { pfd ->
        val bitmap = BitmapFactory.decodeFileDescriptor(pfd.fileDescriptor, null, options)
        val boundsRead = options.inJustDecodeBounds && options.outWidth > 0 && options.outHeight > 0
        if (bitmap != null || boundsRead) return bitmap
      }
    } catch (e: Exception) {
      Log.w(TAG, "File-descriptor decode unavailable; falling back to stream", e)
    }
    options.outWidth = 0
    options.outHeight = 0
    options.outMimeType = null
    return resolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, options) }
  }

  private fun flattenOntoWhiteIfNeeded(bitmap: Bitmap): Bitmap {
    if (!bitmap.hasAlpha()) return bitmap
    val opaque = createBitmap(bitmap.width, bitmap.height)
    Canvas(opaque).apply {
      drawColor(Color.WHITE)
      drawBitmap(bitmap, 0f, 0f, null)
    }
    return opaque
  }

  private fun scaleDownIfNeeded(bitmap: Bitmap, maxDim: Int): Bitmap {
    val maxSide = maxOf(bitmap.width, bitmap.height)
    if (maxSide <= maxDim) return bitmap
    val ratio = maxDim.toFloat() / maxSide.toFloat()
    val newW = (bitmap.width * ratio).toInt().coerceAtLeast(1)
    val newH = (bitmap.height * ratio).toInt().coerceAtLeast(1)
    return bitmap.scale(newW, newH)
  }
}
