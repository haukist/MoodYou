package io.github.haukist.moodyou.data.preferences

import android.content.Context
import androidx.datastore.core.CorruptionException
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class UserPreferencesCorruptionTest {

  @Test
  fun corruptedPreferencesFile_failsWithoutHandlerAndRecoversWithHandlerAcrossRestarts() = runTest {
    val context = ApplicationProvider.getApplicationContext<Context>()
    val corruptFile = File(context.cacheDir, "corrupt_prefs_${System.nanoTime()}.preferences_pb").apply {
      writeBytes(byteArrayOf(0xFF.toByte(), 0x00, 0x7F, 0x12, 0x34))
    }
    val controlScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val firstScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val secondScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    try {
      // Control: without corruptionHandler, reading the corrupt bytes throws CorruptionException
      val unguarded = PreferenceDataStoreFactory.create(scope = controlScope) { corruptFile }
      assertTrue(runCatching { unguarded.data.first() }.exceptionOrNull() is CorruptionException)
      controlScope.cancel()

      // Guarded: recovers with marker flag and allows persisting subsequent edits across restarts
      val store1 = PreferenceDataStoreFactory.create(
        corruptionHandler = createPreferencesCorruptionHandler(),
        scope = firstScope,
      ) { corruptFile }
      val repo1 = UserPreferencesRepository(store1)
      val recovered = repo1.getCurrent()
      assertTrue(recovered.recoveredFromCorruption)
      repo1.clearCorruptionRecoveryFlag()
      repo1.setThemeMode(ThemeMode.DARK)
      firstScope.cancel()

      val store2 = PreferenceDataStoreFactory.create(
        corruptionHandler = createPreferencesCorruptionHandler(),
        scope = secondScope,
      ) { corruptFile }
      val repo2 = UserPreferencesRepository(store2)
      val reloaded = repo2.getCurrent()
      assertFalse(reloaded.recoveredFromCorruption)
      assertEquals(ThemeMode.DARK, reloaded.themeMode)
    } finally {
      controlScope.cancel()
      firstScope.cancel()
      secondScope.cancel()
      corruptFile.delete()
    }
  }
}
