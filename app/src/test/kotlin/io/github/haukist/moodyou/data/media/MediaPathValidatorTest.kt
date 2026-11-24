package io.github.haukist.moodyou.data.media

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assume
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.io.File
import java.nio.file.Files

class MediaPathValidatorTest {

  @get:Rule
  val tempFolder = TemporaryFolder()

  @Test
  fun normalizeRelativeMediaPath_acceptsValidMediaPaths() {
    assertEquals("photos/img_1.jpg", MediaPathValidator.normalizeRelativeMediaPath("photos/img_1.jpg"))
    assertEquals("photos/sub/img_1.jpg", MediaPathValidator.normalizeRelativeMediaPath("/photos/sub/img_1.jpg"))
    assertEquals("photos/img_1.jpg", MediaPathValidator.normalizeRelativeMediaPath("//photos/img_1.jpg"))
    assertEquals("voice_memos/memo_1.m4a", MediaPathValidator.normalizeRelativeMediaPath("voice_memos\\memo_1.m4a"))
    assertEquals("milestones/cover.png", MediaPathValidator.normalizeRelativeMediaPath("milestones/cover.png"))
  }

  @Test
  fun normalizeRelativeMediaPath_rejectsTraversalAndDisallowedDirs() {
    assertNull(MediaPathValidator.normalizeRelativeMediaPath(""))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("   "))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos/"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("Photos/img.jpg"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos/../datastore/moodyou_prefs.preferences_pb"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos\\..\\datastore\\x"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("../databases/moodyou.db"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos/./secret.jpg"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos//secret.jpg"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("datastore/moodyou_prefs.preferences_pb"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("databases/moodyou.db"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos/bad\u0000.jpg"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("photos/bad\n.jpg"))
    assertNull(MediaPathValidator.normalizeRelativeMediaPath("C:\\photos\\img.jpg"))
  }

  @Test
  fun resolveSafeMediaFile_confinesFilesToAllowedSubdirectories() {
    val filesDir = tempFolder.newFolder("files")

    val valid = MediaPathValidator.resolveSafeMediaFile(filesDir, "photos/pic.jpg")
    assertNotNull(valid)
    assertEquals(File(filesDir, "photos/pic.jpg").canonicalFile, valid)

    assertNull(MediaPathValidator.resolveSafeMediaFile(filesDir, "photos/../datastore/prefs.pb"))
    assertNull(MediaPathValidator.resolveSafeMediaFile(filesDir, "photos/../photos_evil/x.jpg"))
    assertNull(MediaPathValidator.resolveSafeMediaFile(filesDir, "../../etc/passwd"))
    assertNull(MediaPathValidator.resolveSafeMediaFile(filesDir, "photos/"))
  }

  @Test
  fun resolveSafeMediaFile_rejectsSymlinkEscapeInsideMediaDir() {
    val filesDir = tempFolder.newFolder("files")
    val outside = tempFolder.newFolder("outside")
    val photos = File(filesDir, "photos").apply { mkdirs() }
    val link = File(photos, "escape").toPath()
    val created = runCatching { Files.createSymbolicLink(link, outside.toPath()) }.isSuccess
    Assume.assumeTrue("Symbolic links not permitted on this host", created)

    assertNull(MediaPathValidator.resolveSafeMediaFile(filesDir, "photos/escape/secret.txt"))
  }

  @Test
  fun resolveSafeMediaFile_rejectsSymlinkedAllowedRootDir() {
    val filesDir = tempFolder.newFolder("files")
    val outside = tempFolder.newFolder("outside")
    val photosLink = File(filesDir, "photos").toPath()
    val created = runCatching { Files.createSymbolicLink(photosLink, outside.toPath()) }.isSuccess
    Assume.assumeTrue("Symbolic links not permitted on this host", created)

    assertNull(MediaPathValidator.resolveSafeMediaFile(filesDir, "photos/secret.jpg"))
  }

  @Test
  fun resolveSafeMediaFile_returnsNullInsteadOfThrowingOnInvalidOsPathChars() {
    val filesDir = tempFolder.newFolder("files")
    assertNull(MediaPathValidator.resolveSafeMediaFile(filesDir, "photos/bad:name?.jpg"))
  }
}
