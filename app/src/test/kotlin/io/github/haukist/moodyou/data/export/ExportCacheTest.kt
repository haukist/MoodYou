package io.github.haukist.moodyou.data.export

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File

class ExportCacheTest {
  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun pruneStale_deletesOnlyShareCopiesOlderThanTheMaxAge() {
    val cacheDir = tempFolder.newFolder("cache")
    val exports = File(cacheDir, "exports").apply { mkdirs() }
    val now = 1_800_000_000_000L
    val stale = File(exports, "moodyou_entries_20261101.csv").apply {
      writeText("old")
      setLastModified(now - ExportCache.MAX_AGE_MS - 1_000L)
    }
    val fresh = File(exports, "moodyou_report_20261127.pdf").apply {
      writeText("new")
      setLastModified(now - 1_000L)
    }
    val atLimit = File(exports, "moodyou_entries_20261126.csv").apply {
      writeText("limit")
      setLastModified(now - ExportCache.MAX_AGE_MS)
    }
    val unrelated = File(cacheDir, "other.tmp").apply {
      writeText("keep")
      setLastModified(now - ExportCache.MAX_AGE_MS * 10)
    }

    val dir = ExportCache.prepareDir(cacheDir, now)

    assertTrue(dir.isDirectory)
    assertFalse(stale.exists())
    assertTrue(fresh.exists())
    assertTrue("exactly MAX_AGE_MS old is still kept", atLimit.exists())
    assertTrue(unrelated.exists())
  }

  @Test
  fun prepareDir_createsTheExportDirectory() {
    val cacheDir = tempFolder.newFolder("fresh_cache")
    assertTrue(ExportCache.prepareDir(cacheDir).isDirectory)
  }

  @Test
  fun pruneStale_toleratesMissingExportDirectory() {
    ExportCache.pruneStale(tempFolder.newFolder("empty_cache"))
  }
}
