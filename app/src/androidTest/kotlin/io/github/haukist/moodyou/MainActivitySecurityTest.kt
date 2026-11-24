package io.github.haukist.moodyou

import android.view.WindowManager
import androidx.test.core.app.ActivityScenario
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivitySecurityTest {

  @Test
  fun mainActivity_enforcesFlagSecureAcrossRecreation() {
    ActivityScenario.launch(MainActivity::class.java).use { scenario ->
      scenario.onActivity { activity ->
        assertTrue(
          "Expected FLAG_SECURE on MainActivity window",
          (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0,
        )
      }
      scenario.recreate()
      scenario.onActivity { activity ->
        assertTrue(
          "Expected FLAG_SECURE on recreated MainActivity window",
          (activity.window.attributes.flags and WindowManager.LayoutParams.FLAG_SECURE) != 0,
        )
      }
    }
  }
}
