package io.github.haukist.moodyou.data.repository

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Runnable
import kotlinx.coroutines.launch
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.coroutines.CoroutineContext

@OptIn(ExperimentalCoroutinesApi::class)
class OrphanMediaCleanerTest {

  @Test
  fun resolveOrphanedPaths_deduplicatesBlanksAndPreservesSharedReferences() = runTest {
    val queriedChunks = mutableListOf<List<String>>()
    val cleaner = OrphanMediaCleaner(
      findStillReferenced = { chunk ->
        queriedChunks += chunk
        setOf("photos/shared.jpg")
      },
      deleteFile = {},
      ioDispatcher = UnconfinedTestDispatcher(testScheduler),
    )

    val orphaned = cleaner.resolveOrphanedPaths(
      listOf(
        "",
        "   ",
        "photos/shared.jpg",
        "photos/orphan1.jpg",
        "photos/orphan1.jpg",
        "voice_memos/orphan2.m4a",
      ),
    )

    assertEquals(setOf("photos/orphan1.jpg", "voice_memos/orphan2.m4a"), orphaned)
    assertEquals(1, queriedChunks.size)
    assertEquals(setOf("photos/shared.jpg", "photos/orphan1.jpg", "voice_memos/orphan2.m4a"), queriedChunks[0].toSet())
  }

  @Test
  fun resolveOrphanedPaths_respectsChunkBoundariesAt500And501() = runTest {
    val exactChunkSizes = mutableListOf<Int>()
    val exactCleaner = OrphanMediaCleaner(
      findStillReferenced = { chunk ->
        exactChunkSizes += chunk.size
        emptySet()
      },
      deleteFile = {},
      ioDispatcher = UnconfinedTestDispatcher(testScheduler),
    )
    val exactOrphans = exactCleaner.resolveOrphanedPaths((1..500).map { "photos/e_$it.jpg" })
    assertEquals(listOf(500), exactChunkSizes)
    assertEquals(500, exactOrphans.size)

    val overflowChunkSizes = mutableListOf<Int>()
    val overflowCleaner = OrphanMediaCleaner(
      findStillReferenced = { chunk ->
        overflowChunkSizes += chunk.size
        chunk.filter { it == "photos/p_1.jpg" || it == "photos/p_501.jpg" }.toSet()
      },
      deleteFile = {},
      ioDispatcher = UnconfinedTestDispatcher(testScheduler),
    )

    val orphaned = overflowCleaner.resolveOrphanedPaths((1..501).map { "photos/p_$it.jpg" })

    assertEquals(listOf(500, 1), overflowChunkSizes)
    assertEquals(499, orphaned.size)
    assertFalse("photos/p_1.jpg" in orphaned)
    assertFalse("photos/p_501.jpg" in orphaned)
  }

  @Test
  fun resolveOrphanedPaths_propagatesQueryExceptionForTransactionRollback() = runTest {
    val cleaner = OrphanMediaCleaner(
      findStillReferenced = { error("db query failed") },
      deleteFile = {},
      ioDispatcher = UnconfinedTestDispatcher(testScheduler),
    )

    val thrown = runCatching { cleaner.resolveOrphanedPaths(listOf("photos/a.jpg")) }.exceptionOrNull()
    assertTrue("Expected IllegalStateException, got $thrown", thrown is IllegalStateException)
  }

  @Test
  fun deleteOrphanedFiles_isolatesExceptionsButPropagatesErrors() = runTest {
    val attemptedDeletes = mutableListOf<String>()
    val reportedErrors = mutableListOf<String>()
    val cleaner = OrphanMediaCleaner(
      findStillReferenced = { emptySet() },
      deleteFile = { path ->
        attemptedDeletes += path
        when (path) {
          "photos/failing.jpg" -> error("disk I/O error")
          "photos/canceled.jpg" -> throw CancellationException("direct exception from deleter")
        }
      },
      onDeleteError = { path, _ -> reportedErrors += path },
      ioDispatcher = UnconfinedTestDispatcher(testScheduler),
    )

    cleaner.deleteOrphanedFiles(
      listOf("", "photos/failing.jpg", "photos/canceled.jpg", "photos/second.jpg", "photos/second.jpg"),
    )

    assertEquals(listOf("photos/failing.jpg", "photos/canceled.jpg", "photos/second.jpg"), attemptedDeletes)
    assertEquals(listOf("photos/failing.jpg", "photos/canceled.jpg"), reportedErrors)

    val fatalCleaner = OrphanMediaCleaner(
      findStillReferenced = { emptySet() },
      deleteFile = { throw AssertionError("fatal jvm error") },
      ioDispatcher = UnconfinedTestDispatcher(testScheduler),
    )
    var caughtError = false
    try {
      fatalCleaner.deleteOrphanedFiles(listOf("photos/fatal.jpg"))
    } catch (_: AssertionError) {
      caughtError = true
    }
    assertTrue(caughtError)
  }

  @Test
  fun deleteOrphanedFiles_runsOnInjectedDispatcherAndCompletesWhenCanceledBeforeExecution() = runTest {
    val pendingDispatches = ArrayDeque<Runnable>()
    val queuedIoDispatcher = object : CoroutineDispatcher() {
      override fun dispatch(context: CoroutineContext, block: Runnable) {
        pendingDispatches += block
      }
    }
    val deleted = mutableListOf<String>()
    val cleaner = OrphanMediaCleaner(
      findStillReferenced = { emptySet() },
      deleteFile = { path -> deleted += path },
      ioDispatcher = queuedIoDispatcher,
    )

    val job = launch { cleaner.deleteOrphanedFiles(listOf("photos/one.jpg", "photos/two.jpg")) }
    testScheduler.runCurrent() // Enters NonCancellable+queuedIoDispatcher without executing block yet.
    assertEquals(1, pendingDispatches.size)
    assertTrue(deleted.isEmpty())

    job.cancel()
    while (pendingDispatches.isNotEmpty()) {
      pendingDispatches.removeFirst().run()
    }
    job.join()

    assertTrue(job.isCancelled)
    assertEquals(listOf("photos/one.jpg", "photos/two.jpg"), deleted)
  }
}
