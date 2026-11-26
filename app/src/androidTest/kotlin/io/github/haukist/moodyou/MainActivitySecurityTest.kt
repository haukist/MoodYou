package io.github.haukist.moodyou

import android.view.WindowManager
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.filters.LargeTest
import io.github.haukist.moodyou.domain.AppLockState
import io.github.haukist.moodyou.domain.PinSecurityHelper
import io.github.haukist.moodyou.domain.PinVerificationResult
import io.github.haukist.moodyou.ui.MoodYouViewModel
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySecurityTest {

  private val app get() = ApplicationProvider.getApplicationContext<MoodYouApplication>()

  @Before
  fun setUp() = resetSecurityPreferences()

  @After
  fun tearDown() = resetSecurityPreferences()

  @Test
  fun mainActivity_enforcesFlagSecureAcrossRecreation() {
    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      scenario.awaitUnlocked()
      scenario.onActivity { activity ->
        assertTrue(
          "Expected FLAG_SECURE on MainActivity window",
          activity.isWindowSecure(),
        )
      }
      scenario.recreate()
      scenario.awaitUnlocked()
      scenario.onActivity { activity ->
        assertTrue(
          "Expected FLAG_SECURE on recreated MainActivity window",
          activity.isWindowSecure(),
        )
      }
    }
  }

  @Test
  fun allowScreenshots_withoutPin_clearsFlagSecureOnceUnlocked() {
    runBlocking { app.preferencesRepository.setAllowScreenshots(true) }

    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      scenario.awaitWindowSecure(expected = false)
    }
  }

  @Test
  fun disablingAllowScreenshots_whileUnlocked_restoresFlagSecure() {
    runBlocking { app.preferencesRepository.setAllowScreenshots(true) }

    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      scenario.awaitWindowSecure(expected = false)

      runBlocking { app.preferencesRepository.setAllowScreenshots(false) }

      scenario.awaitWindowSecure(expected = true)
    }
  }

  // ~50s on device (full-strength PBKDF2): runs by default; opt out locally with -PrunLargeTests=false.
  @LargeTest
  @Test
  fun allowScreenshots_withPin_keepsFlagSecureUntilUnlocked_andRestoresItOnStop() {
    runBlocking {
      val salt = PinSecurityHelper.generateSalt()
      app.preferencesRepository.setPin(PinSecurityHelper.hashPin(TEST_PIN, salt), salt)
      app.preferencesRepository.setAllowScreenshots(true)
    }

    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      val viewModel = scenario.viewModel()

      // Opted in but locked: capture must stay blocked behind the lock screen.
      scenario.awaitLockState(viewModel, AppLockState.LOCKED)
      awaitCondition("allowScreenshots == true") {
        var allowed = false
        scenario.onActivity { allowed = viewModel.preferences.value.allowScreenshots }
        allowed
      }
      scenario.onActivity { activity ->
        assertTrue("Expected FLAG_SECURE while locked", activity.isWindowSecure())
      }

      assertEquals(
        PinVerificationResult.Success,
        runBlocking { viewModel.verifyAndUnlockPin(TEST_PIN) },
      )
      scenario.awaitWindowSecure(expected = false)

      // onPause immediately re-secures the window to guard pre-onStop Recents snapshots.
      scenario.moveToState(Lifecycle.State.STARTED)
      scenario.onActivity { activity ->
        assertTrue("Expected FLAG_SECURE immediately on pause with PIN enabled", activity.isWindowSecure())
      }
      scenario.moveToState(Lifecycle.State.RESUMED)
      scenario.awaitWindowSecure(expected = false)

      // onStop locks the app and synchronously keeps the window secured.
      scenario.moveToState(Lifecycle.State.CREATED)
      scenario.awaitLockState(viewModel, AppLockState.LOCKED)
      scenario.onActivity { activity ->
        assertTrue("Expected FLAG_SECURE synchronously on stop", activity.isWindowSecure())
      }
    }
  }

  private fun resetSecurityPreferences() = runBlocking {
    app.preferencesRepository.clearPin()
    app.preferencesRepository.setAllowScreenshots(false)
  }

  private fun MainActivity.isWindowSecure(): Boolean =
    (window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0

  private fun ActivityScenario<MainActivity>.viewModel(): MoodYouViewModel {
    lateinit var viewModel: MoodYouViewModel
    onActivity { viewModel = ViewModelProvider(it)[MoodYouViewModel::class.java] }
    return viewModel
  }

  private fun ActivityScenario<MainActivity>.awaitWindowSecure(expected: Boolean) {
    awaitCondition("FLAG_SECURE == $expected") {
      var secure = !expected
      onActivity { secure = it.isWindowSecure() }
      secure == expected
    }
  }

  private fun ActivityScenario<MainActivity>.awaitUnlocked() {
    awaitLockState(viewModel(), AppLockState.UNLOCKED)
  }

  private fun ActivityScenario<MainActivity>.awaitLockState(
    viewModel: MoodYouViewModel,
    expected: AppLockState,
  ) {
    awaitCondition("lockState == $expected") {
      var state: AppLockState? = null
      onActivity { state = viewModel.lockState.value }
      state == expected
    }
  }

  private fun awaitCondition(description: String, condition: () -> Boolean) {
    val deadline = System.currentTimeMillis() + TIMEOUT_MS
    while (System.currentTimeMillis() < deadline) {
      if (condition()) return
      Thread.sleep(POLL_INTERVAL_MS)
    }
    throw AssertionError("Timed out after ${TIMEOUT_MS}ms waiting for $description")
  }

  private companion object {
    const val TEST_PIN = "2580"
    const val TIMEOUT_MS = 5_000L
    const val POLL_INTERVAL_MS = 50L
  }
}
