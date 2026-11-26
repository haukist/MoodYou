package io.github.haukist.moodyou.data

import android.Manifest
import android.content.Context
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.data.media.VoiceMemoController
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceMemoControllerTest {
  @Before
  fun grantMicrophone() {
    val instrumentation = InstrumentationRegistry.getInstrumentation()
    instrumentation.uiAutomation.grantRuntimePermission(
      instrumentation.targetContext.packageName,
      Manifest.permission.RECORD_AUDIO,
    )
  }

  @Test
  fun recordingThatHitsTheLengthLimit_keepsItsFile(): Unit = runBlocking {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val controller = withContext(Dispatchers.Main) {
      VoiceMemoController(context, maxRecordingMs = 1_500L)
    }
    val path = withContext(Dispatchers.Main) { controller.startRecording() }
    assumeTrue("No usable microphone on this device", path != null)
    try {
      // The recorder stops on its own at the limit and reports it.
      withTimeout(10_000) { controller.recordingAutoStopCount.first { it > 0 } }
      val result = withContext(Dispatchers.Main) { controller.stopRecording(discard = false) }

      assertNotNull("auto-stopped recording must not be discarded", result)
      val (relativePath, durationMs) = result!!
      assertEquals(path, relativePath)
      assertEquals(1_500L, durationMs)
      val file = MediaStorageHelper.resolveSafeFile(context, relativePath)
      assertTrue(file != null && file.isFile && file.length() > 0L)
    } finally {
      withContext(NonCancellable + Dispatchers.Main) { controller.releaseAll() }
      MediaStorageHelper.deleteRelativeFile(context, path!!)
    }
  }
}
