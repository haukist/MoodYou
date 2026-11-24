package io.github.haukist.moodyou.data.repository

import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.withContext

/**
 * Resolves unreferenced media relative paths inside a mutating database transaction and deletes
 * the physical files afterward on an IO dispatcher.
 */
internal class OrphanMediaCleaner(
  private val findStillReferenced: suspend (List<String>) -> Set<String>,
  private val deleteFile: (String) -> Unit,
  private val onDeleteError: (String, Throwable) -> Unit = { _, _ -> },
  private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) {
  /**
   * Returns the subset of distinct non-blank [candidatePaths] no longer referenced by any DB row.
   * Queries are chunked to stay well under SQLite's bind-parameter limit.
   */
  suspend fun resolveOrphanedPaths(candidatePaths: Collection<String>): Set<String> {
    val unique = candidatePaths.filter { it.isNotBlank() }.toSet()
    if (unique.isEmpty()) return emptySet()

    val referenced = mutableSetOf<String>()
    unique.chunked(SQLITE_BIND_CHUNK_SIZE).forEach { chunk ->
      referenced.addAll(findStillReferenced(chunk))
    }
    return unique - referenced
  }

  /**
   * Deletes each unique path in [orphanedPaths] on IO under [NonCancellable], isolating and
   * reporting per-file failures so remaining orphans still get removed.
   */
  suspend fun deleteOrphanedFiles(orphanedPaths: Collection<String>) {
    val targets = orphanedPaths.filter { it.isNotBlank() }.toSet()
    if (targets.isEmpty()) return
    withContext(NonCancellable + ioDispatcher) {
      for (path in targets) {
        try {
          deleteFile(path)
        } catch (e: Exception) {
          onDeleteError(path, e)
        }
      }
    }
  }

  companion object {
    const val SQLITE_BIND_CHUNK_SIZE = 500
  }
}
