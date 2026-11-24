package io.github.haukist.moodyou.ui.components

import android.content.ActivityNotFoundException
import android.content.Intent
import android.net.Uri
import android.util.Log
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContract
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner

private const val TAG = "ExternalFlowLauncher"

@Stable
interface AutoLockGuard {
  fun arm()
  fun disarm()
  fun isLocked(): Boolean
}

object NoOpAutoLockGuard : AutoLockGuard {
  override fun arm() = Unit
  override fun disarm() = Unit
  override fun isLocked(): Boolean = false
}

val LocalAutoLockGuard = staticCompositionLocalOf<AutoLockGuard> { NoOpAutoLockGuard }

/**
 * Wraps [rememberLauncherForActivityResult] so outgoing launches verify foreground state,
 * optionally arm [LocalAutoLockGuard] (disable [suppressAutoLock] for translucent dialogs such as
 * runtime permissions), drop results arriving while locked, and surface launch errors cleanly.
 */
@Composable
fun <I, O> rememberExternalFlowLauncher(
  contract: ActivityResultContract<I, O>,
  actionLabel: String,
  onLaunchError: (String) -> Unit,
  suppressAutoLock: Boolean = true,
  onResult: (O) -> Unit,
): (I) -> Unit {
  val guard = LocalAutoLockGuard.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val currentOnResult = rememberUpdatedState(onResult)
  val currentOnLaunchError = rememberUpdatedState(onLaunchError)

  val launcher = rememberLauncherForActivityResult(contract = contract) { result ->
    if (suppressAutoLock) {
      guard.disarm()
    }
    if (guard.isLocked()) {
      Log.w(TAG, "Discarded external flow result while app is locked ($actionLabel)")
      currentOnLaunchError.value("ロック中のため操作を中止しました")
      return@rememberLauncherForActivityResult
    }
    currentOnResult.value(result)
  }

  return remember(launcher, guard, lifecycleOwner, actionLabel, suppressAutoLock) {
    { input: I ->
      launchGuarded(
        guard = guard,
        lifecycle = lifecycleOwner.lifecycle,
        actionLabel = actionLabel,
        armGuard = suppressAutoLock,
        onError = { message -> currentOnLaunchError.value(message) },
      ) {
        launcher.launch(input)
      }
    }
  }
}

/**
 * Returns an external-activity starter that verifies the UI is [Lifecycle.State.RESUMED] before
 * arming [LocalAutoLockGuard], disarms on launch failure, and forwards user-facing error messages.
 */
@Composable
fun rememberExternalActivityStarter(
  actionLabel: String,
  onLaunchError: (String) -> Unit,
): (Intent) -> Unit {
  val context = LocalContext.current
  val guard = LocalAutoLockGuard.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val currentOnLaunchError = rememberUpdatedState(onLaunchError)

  return remember(context, guard, lifecycleOwner, actionLabel) {
    { intent: Intent ->
      launchGuarded(
        guard = guard,
        lifecycle = lifecycleOwner.lifecycle,
        actionLabel = actionLabel,
        armGuard = true,
        onError = { message -> currentOnLaunchError.value(message) },
      ) {
        context.startActivity(intent)
      }
    }
  }
}

/** Builds a chooser [Intent] for sharing a temporary exported file with read permission grant. */
fun buildShareChooserIntent(
  uri: Uri,
  mimeType: String,
  chooserTitle: String,
): Intent {
  val shareIntent = Intent(Intent.ACTION_SEND).apply {
    type = mimeType
    putExtra(Intent.EXTRA_STREAM, uri)
    addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
  }
  return Intent.createChooser(shareIntent, chooserTitle)
}

private fun launchGuarded(
  guard: AutoLockGuard,
  lifecycle: Lifecycle,
  actionLabel: String,
  armGuard: Boolean,
  onError: (String) -> Unit,
  block: () -> Unit,
) {
  if (!lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) {
    Log.w(TAG, "Blocked external launch outside RESUMED state ($actionLabel)")
    onError("フォアグラウンド状態でのみ操作できます")
    return
  }
  if (guard.isLocked()) {
    Log.w(TAG, "Blocked external launch while locked ($actionLabel)")
    onError("ロック中のため操作を中止しました")
    return
  }
  if (armGuard) {
    guard.arm()
  }
  try {
    block()
  } catch (e: Exception) {
    if (armGuard) {
      guard.disarm()
    }
    Log.w(TAG, "External flow failed ($actionLabel)", e)
    onError(formatExternalFlowError(actionLabel, e))
  }
}

private fun formatExternalFlowError(actionLabel: String, error: Exception): String = when (error) {
  is ActivityNotFoundException -> "${actionLabel}に対応するアプリが見つかりませんでした"
  is SecurityException -> "${actionLabel}を開く権限がありませんでした"
  else -> "${actionLabel}を開けませんでした"
}
