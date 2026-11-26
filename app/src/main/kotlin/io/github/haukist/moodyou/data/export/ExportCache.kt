package io.github.haukist.moodyou.data.export

import android.content.Context
import java.io.File

/**
 * Plaintext CSV/PDF copies written to the cache so they can be shared through FileProvider (the
 * provider only exposes `cache/exports/`). They hold diary contents, so stale copies are deleted
 * instead of being left until the OS happens to clear the cache.
 */
internal object ExportCache {
  private const val DIR_NAME = "exports"

  /** Long enough for the app receiving a share to finish reading the file. */
  internal const val MAX_AGE_MS = 10L * 60L * 1000L

  /** Returns the export directory after deleting share copies older than [MAX_AGE_MS]. */
  fun prepareDir(context: Context): File = prepareDir(context.cacheDir)

  internal fun prepareDir(cacheDir: File, now: Long = System.currentTimeMillis()): File {
    pruneStale(cacheDir, now)
    return File(cacheDir, DIR_NAME).apply { mkdirs() }
  }

  /** Deletes share copies whose age relative to [now] (epoch millis) exceeds [MAX_AGE_MS]. */
  fun pruneStale(cacheDir: File, now: Long = System.currentTimeMillis()) {
    File(cacheDir, DIR_NAME).listFiles()
      ?.filter { it.isFile && now - it.lastModified() > MAX_AGE_MS }
      ?.forEach { it.delete() }
  }
}
