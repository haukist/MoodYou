package io.github.haukist.moodyou.data.media

import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.InvalidPathException
import java.nio.file.Path

/**
 * Validates and confines app-private media paths to the allowlisted subdirectories under `filesDir`.
 */
object MediaPathValidator {
  const val PHOTOS_DIR = "photos"
  const val VOICE_MEMOS_DIR = "voice_memos"
  const val MILESTONES_DIR = "milestones"
  val ALLOWED_MEDIA_DIRS: Set<String> = setOf(PHOTOS_DIR, VOICE_MEMOS_DIR, MILESTONES_DIR)

  /**
   * Normalizes [rawPath] to a safe `"<allowedDir>/<relativePath>"` string, or returns `null`
   * if the path attempts directory traversal, contains control characters, or targets a
   * non-media directory.
   */
  fun normalizeRelativeMediaPath(rawPath: String): String? {
    if (rawPath.isBlank()) return null
    if (rawPath.any { it.code < 0x20 || it.code == 0x7F }) return null

    val normalized = rawPath.replace('\\', '/').trimStart('/')
    if (normalized.isEmpty()) return null

    val segments = normalized.split('/')
    if (segments.size < 2) return null
    if (segments[0] !in ALLOWED_MEDIA_DIRS) return null
    if (segments.any { it.isEmpty() || it == "." || it == ".." }) return null

    return segments.joinToString("/")
  }

  /**
   * Resolves [rawPath] against [baseDir] and verifies real/canonical path confinement within the
   * corresponding allowlisted media subdirectory, rejecting symlinks along any path segment.
   * Ancestor symlinks above [baseDir] (such as `/data/user/0` -> `/data/data`) are allowed.
   * Never throws on malformed paths or I/O errors; returns `null` instead.
   */
  fun resolveSafeMediaFile(baseDir: File, rawPath: String): File? = try {
    resolveConfinedOrNull(baseDir, rawPath)
  } catch (_: IOException) {
    null
  } catch (_: InvalidPathException) {
    null
  } catch (_: SecurityException) {
    null
  }

  private fun resolveConfinedOrNull(baseDir: File, rawPath: String): File? {
    val normalized = normalizeRelativeMediaPath(rawPath) ?: return null
    if (Files.isSymbolicLink(baseDir.toPath())) return null
    val realBase: Path = if (baseDir.exists()) {
      baseDir.toPath().toRealPath()
    } else {
      baseDir.canonicalFile.toPath()
    }

    val segments = normalized.split('/')
    val expectedRoot = realBase.resolve(segments[0])
    var cursor = realBase
    for (segment in segments) {
      cursor = cursor.resolve(segment)
      if (Files.isSymbolicLink(cursor)) return null
      if (Files.exists(cursor)) {
        val resolved = cursor.toRealPath()
        if (!resolved.startsWith(expectedRoot)) return null
        cursor = resolved
      }
    }

    if (!cursor.startsWith(expectedRoot)) return null
    val canonicalTarget = cursor.toFile().canonicalFile.toPath()
    if (!canonicalTarget.startsWith(expectedRoot)) return null
    return cursor.toFile()
  }
}
