package io.github.haukist.moodyou.domain

import org.junit.Assert.assertEquals
import org.junit.Test

class AppLockLifecycleControllerTest {

  @Test
  fun unarmedBackground_locksOnlyWhenNotChangingConfigurations() {
    var now = 10_000L
    var lockCount = 0
    val controller = AppLockLifecycleController(AutoLockSuppressor { now }) { lockCount++ }

    controller.onAppBackgrounded(isChangingConfigurations = true)
    assertEquals(0, lockCount)

    controller.onAppBackgrounded(isChangingConfigurations = false)
    assertEquals(1, lockCount)
  }

  @Test
  fun armedExternalFlow_suppressesBackgroundAndLocksOnlyWhenGraceExceeded() {
    var now = 10_000L
    var lockCount = 0
    val controller = AppLockLifecycleController(AutoLockSuppressor { now }) { lockCount++ }

    controller.armForExternalFlow()
    now += 100L
    controller.onAppPaused()
    now += 500L
    controller.onAppBackgrounded(isChangingConfigurations = false)
    assertEquals(0, lockCount)

    now += AutoLockSuppressor.MAX_EXTERNAL_FLOW_GRACE_MS + 1L
    controller.onAppForegrounded()
    assertEquals(1, lockCount)
  }

  @Test
  fun resumeWithoutStop_clearsPendingSuppressionBeforeBackground() {
    var now = 10_000L
    var lockCount = 0
    val controller = AppLockLifecycleController(AutoLockSuppressor { now }) { lockCount++ }

    controller.armForExternalFlow()
    controller.onAppPaused()
    controller.onAppResumed()
    now += 2_000L
    controller.onAppPaused()
    controller.onAppBackgrounded(isChangingConfigurations = false)
    assertEquals(1, lockCount)
  }

  @Test
  fun coldStartAndWithinGraceReturn_doNotLock() {
    var now = 10_000L
    var lockCount = 0
    val controller = AppLockLifecycleController(AutoLockSuppressor { now }) { lockCount++ }

    controller.onAppForegrounded()
    assertEquals(0, lockCount)

    controller.armForExternalFlow()
    controller.onAppPaused()
    controller.onAppBackgrounded(isChangingConfigurations = false)
    now += 30_000L
    controller.onAppForegrounded()
    assertEquals(0, lockCount)
  }

  @Test
  fun reset_clearsActiveSuppressionAndForcesLockOnNextBackground() {
    var now = 10_000L
    var lockCount = 0
    val controller = AppLockLifecycleController(AutoLockSuppressor { now }) { lockCount++ }

    controller.armForExternalFlow()
    controller.onAppPaused()
    controller.onAppBackgrounded(isChangingConfigurations = false)
    controller.reset()

    now += AutoLockSuppressor.MAX_EXTERNAL_FLOW_GRACE_MS + 1L
    controller.onAppForegrounded()
    assertEquals(0, lockCount)

    controller.armForExternalFlow()
    controller.onAppPaused()
    controller.reset()
    controller.onAppBackgrounded(isChangingConfigurations = false)
    assertEquals(1, lockCount)
  }
}
