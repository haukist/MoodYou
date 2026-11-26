package io.github.haukist.moodyou

import android.widget.Toast
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity

/**
 * Lock-screen biometric unlock. Must be constructed in `onCreate` so a prompt that is still showing
 * across a configuration change reports to the new activity instead of the destroyed one.
 */
internal class BiometricUnlock(
  private val activity: FragmentActivity,
  onSucceeded: () -> Unit,
  /** True while the stored PIN is unusable and biometrics reset it instead of unlocking. */
  private val isResettingPin: () -> Boolean = { false },
) {
  private val prompt = BiometricPrompt(
    activity,
    ContextCompat.getMainExecutor(activity),
    object : BiometricPrompt.AuthenticationCallback() {
      override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
        onSucceeded()
      }

      override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
        // Dismissals by the user or the system need no message; real failures (e.g. lockout) do.
        if (errorCode !in SILENT_ERRORS) {
          val message = errString.ifBlank { "生体認証に失敗しました" }
          Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
        }
      }
    },
  )

  /** True when an enrolled biometric can be used right now. */
  fun isAvailable(): Boolean =
    BiometricManager.from(activity).canAuthenticate(AUTHENTICATORS) == BiometricManager.BIOMETRIC_SUCCESS

  fun show() {
    val resettingPin = isResettingPin()
    if (!isAvailable()) {
      val message = if (resettingPin) "生体認証を利用できません" else "生体認証を利用できません。PINで解除してください"
      Toast.makeText(activity, message, Toast.LENGTH_LONG).show()
      return
    }
    val appName = activity.getString(R.string.app_name)
    val info = BiometricPrompt.PromptInfo.Builder()
      .setTitle(if (resettingPin) "$appName PINのリセット" else "$appName ロック解除")
      .setSubtitle(if (resettingPin) "生体認証で本人確認してPINをリセットします" else "生体認証で日記を開きます")
      .setNegativeButtonText(if (resettingPin) "キャンセル" else "PINを使う")
      .setAllowedAuthenticators(AUTHENTICATORS)
      .build()
    prompt.authenticate(info)
  }

  private companion object {
    const val AUTHENTICATORS =
      BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK
    val SILENT_ERRORS = setOf(
      BiometricPrompt.ERROR_USER_CANCELED,
      BiometricPrompt.ERROR_NEGATIVE_BUTTON,
      BiometricPrompt.ERROR_CANCELED,
    )
  }
}
