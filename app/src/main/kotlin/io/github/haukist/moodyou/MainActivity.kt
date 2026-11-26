package io.github.haukist.moodyou

import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import io.github.haukist.moodyou.data.preferences.UserPreferences
import io.github.haukist.moodyou.domain.AppLockPolicy
import io.github.haukist.moodyou.domain.AppLockState
import io.github.haukist.moodyou.domain.ScreenCaptureContext
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.ui.MoodYouViewModel
import io.github.haukist.moodyou.ui.components.AutoLockGuard
import io.github.haukist.moodyou.ui.components.LocalAutoLockGuard
import io.github.haukist.moodyou.ui.navigation.MoodYouApp
import io.github.haukist.moodyou.ui.theme.MoodYouTheme
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
  private val viewModel: MoodYouViewModel by viewModels()
  private val autoLockGuard by lazy {
    object : AutoLockGuard {
      override fun arm() = viewModel.suppressNextAutoLock()
      override fun disarm() = viewModel.disarmAutoLockSuppression()
      override fun isLocked(): Boolean = viewModel.lockState.value != AppLockState.UNLOCKED
    }
  }
  private var openQuickEntryTrigger by mutableStateOf(false)
  private var preselectedMoodIdTrigger by mutableStateOf<Long?>(null)
  private var preselectedActivityIdTrigger by mutableStateOf<Long?>(null)
  private var quickEntryRequestNonce by mutableLongStateOf(0L)
  private var targetRouteTrigger by mutableStateOf<String?>(null)
  // Fail-closed until onResume() confirms the activity is actively foregrounded.
  private val isActivityPaused = MutableStateFlow(true)
  private var lastRecentsScreenshotEnabled: Boolean? = null

  override fun onCreate(savedInstanceState: Bundle?) {
    // Fail-closed: secure until the user opted in AND the app is confirmed unlocked.
    window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    super.onCreate(savedInstanceState)
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      lastRecentsScreenshotEnabled = false
      setRecentsScreenshotEnabled(false)
    }
    // Not lifecycle-gated on purpose: re-securing must still apply when the lock engages in onStop.
    lifecycleScope.launch {
      combine(viewModel.preferences, viewModel.lockState, isActivityPaused, ::buildCaptureContext)
        .distinctUntilChanged()
        .collect(::applyCapturePolicies)
    }
    enableEdgeToEdge()
    if (savedInstanceState == null &&
      (intent.flags and Intent.FLAG_ACTIVITY_LAUNCHED_FROM_HISTORY) == 0
    ) {
      consumeIntent(intent)
    }

    setContent {
      val prefs by viewModel.preferences.collectAsStateWithLifecycle()
      CompositionLocalProvider(LocalAutoLockGuard provides autoLockGuard) {
        MoodYouTheme(
          themeMode = prefs.themeMode,
          paletteId = prefs.paletteId,
          useDynamicColor = prefs.useDynamicColor,
          amoledDark = prefs.amoledDark,
          customPaletteHexes = prefs.customPaletteHexes,
        ) {
          MoodYouApp(
            viewModel = viewModel,
            openQuickEntryTrigger = openQuickEntryTrigger,
            preselectedMoodIdTrigger = preselectedMoodIdTrigger,
            preselectedActivityIdTrigger = preselectedActivityIdTrigger,
            quickEntryRequestNonce = quickEntryRequestNonce,
            targetRouteTrigger = targetRouteTrigger,
            onConsumeQuickEntryTrigger = {
              openQuickEntryTrigger = false
              preselectedMoodIdTrigger = null
              preselectedActivityIdTrigger = null
            },
            onConsumeTargetRouteTrigger = { targetRouteTrigger = null },
            onRequestBiometricPrompt = ::showBiometricPrompt,
          )
        }
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    consumeIntent(intent)
  }

  private fun consumeIntent(intent: Intent?) {
    if (intent == null) return
    val notificationId = intent.getIntExtra(
      NotificationHelper.EXTRA_NOTIFICATION_ID,
      NotificationHelper.NO_NOTIFICATION_ID,
    )
    if (notificationId != NotificationHelper.NO_NOTIFICATION_ID) {
      NotificationManagerCompat.from(this).cancel(notificationId)
      intent.removeExtra(NotificationHelper.EXTRA_NOTIFICATION_ID)
    }
    if (intent.getBooleanExtra(NotificationHelper.EXTRA_OPEN_QUICK_ENTRY, false)) {
      val moodId = intent.getLongExtra(NotificationHelper.EXTRA_PRESELECTED_MOOD_ID, -1L)
      val activityId = intent.getLongExtra(NotificationHelper.EXTRA_PRESELECTED_ACTIVITY_ID, -1L)
      preselectedMoodIdTrigger = if (moodId > 0L) moodId else null
      preselectedActivityIdTrigger = if (activityId > 0L) activityId else null
      quickEntryRequestNonce++
      openQuickEntryTrigger = true
      intent.removeExtra(NotificationHelper.EXTRA_OPEN_QUICK_ENTRY)
      intent.removeExtra(NotificationHelper.EXTRA_PRESELECTED_MOOD_ID)
      intent.removeExtra(NotificationHelper.EXTRA_PRESELECTED_ACTIVITY_ID)
    }
    val routeExtra = intent.getStringExtra(NotificationHelper.EXTRA_TARGET_ROUTE)
    if (!routeExtra.isNullOrBlank()) {
      targetRouteTrigger = routeExtra
      intent.removeExtra(NotificationHelper.EXTRA_TARGET_ROUTE)
    }
  }

  override fun onStart() {
    super.onStart()
    viewModel.onAppForegrounded()
    syncCapturePolicies()
  }

  override fun onResume() {
    super.onResume()
    isActivityPaused.value = false
    viewModel.onAppResumed()
    syncCapturePolicies()
  }

  override fun onPause() {
    super.onPause()
    isActivityPaused.value = true
    viewModel.onAppPaused()
    // Re-secure synchronously before onPause() returns so pre-onStop Recents snapshots stay protected.
    syncCapturePolicies()
  }

  override fun onStop() {
    super.onStop()
    // Config changes while paused intentionally clear pending arm via onResume (fail-closed).
    viewModel.onAppBackgrounded(isChangingConfigurations)
    syncCapturePolicies()
  }

  private fun syncCapturePolicies() {
    applyCapturePolicies(
      buildCaptureContext(
        prefs = viewModel.preferences.value,
        lockState = viewModel.lockState.value,
        isPaused = isActivityPaused.value,
      ),
    )
  }

  private fun applyCapturePolicies(context: ScreenCaptureContext) {
    if (AppLockPolicy.allowsScreenCapture(context)) {
      window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    } else {
      window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val allowRecents = AppLockPolicy.allowsRecentsScreenshot(context)
      if (lastRecentsScreenshotEnabled != allowRecents) {
        lastRecentsScreenshotEnabled = allowRecents
        setRecentsScreenshotEnabled(allowRecents)
      }
    }
  }

  private fun showBiometricPrompt() {
    val manager = BiometricManager.from(this)
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or
      BiometricManager.Authenticators.BIOMETRIC_WEAK
    if (manager.canAuthenticate(authenticators) != BiometricManager.BIOMETRIC_SUCCESS) return

    val executor = ContextCompat.getMainExecutor(this)
    val prompt = BiometricPrompt(
      this,
      executor,
      object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
          viewModel.unlockWithBiometrics()
        }
      },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
      .setTitle("${getString(R.string.app_name)} ロック解除")
      .setSubtitle("生体認証で日記を開きます")
      .setNegativeButtonText("PINを使う")
      .build()
    prompt.authenticate(info)
  }
}

private fun buildCaptureContext(
  prefs: UserPreferences,
  lockState: AppLockState,
  isPaused: Boolean,
): ScreenCaptureContext = ScreenCaptureContext(
  allowScreenshots = prefs.allowScreenshots,
  lockState = lockState,
  isPinLockEnabled = prefs.isPinLockEnabled,
  isPaused = isPaused,
)
