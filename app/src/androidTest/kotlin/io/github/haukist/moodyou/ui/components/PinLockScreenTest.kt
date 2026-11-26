package io.github.haukist.moodyou.ui.components

import androidx.compose.ui.test.assertCountEquals
import androidx.compose.ui.test.junit4.v2.createComposeRule
import androidx.compose.ui.test.onAllNodesWithContentDescription
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class PinLockScreenTest {
  @get:Rule
  val composeRule = createComposeRule()

  @Test
  fun biometricUnlock_hasSingleEntryPoint() {
    var biometricClicks = 0
    composeRule.setContent {
      PinLockScreen(
        actions = PinLockActions(
          onPinEntered = { PinEntryOutcome.Rejected("") },
          onBiometricClick = { biometricClicks++ },
        ),
      )
    }

    composeRule.onAllNodesWithText("生体認証を使う").assertCountEquals(1)
    composeRule.onAllNodesWithContentDescription("生体認証でロック解除").assertCountEquals(0)
    composeRule.onNodeWithText("生体認証を使う").performClick()
    assertEquals(1, biometricClicks)
  }

  @Test
  fun biometricUnlock_hiddenWhenUnavailable() {
    composeRule.setContent {
      PinLockScreen(actions = PinLockActions(onPinEntered = { PinEntryOutcome.Rejected("") }))
    }

    composeRule.onAllNodesWithText("生体認証を使う").assertCountEquals(0)
  }
}
