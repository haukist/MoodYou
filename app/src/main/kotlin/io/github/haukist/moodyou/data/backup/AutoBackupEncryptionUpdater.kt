package io.github.haukist.moodyou.data.backup

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Shared setup validation policy enforced consistently in both UI and domain backup layers. */
internal object PassphrasePolicy {
  const val MIN_SETUP_LENGTH = 8

  fun isAcceptableForSetup(passphrase: CharSequence): Boolean =
    passphrase.length >= MIN_SETUP_LENGTH && passphrase.isNotBlank()

  fun isAcceptableForSetup(passphrase: CharArray?): Boolean =
    passphrase != null &&
      passphrase.size >= MIN_SETUP_LENGTH &&
      !passphrase.all { it.isWhitespace() }
}

/**
 * Serializes SAF auto-backup encryption configuration changes fail-closed.
 * Takes ownership of the caller's [CharArray] passphrase and unconditionally zeroes it before return.
 */
internal class AutoBackupEncryptionUpdater(
  private val wrapPassphrase: suspend (CharArray) -> Result<String>,
  private val saveConfig: suspend (enabled: Boolean, wrappedPassphrase: String?) -> Unit,
) {
  private val mutex = Mutex()

  /**
   * Enables or disables auto-backup encryption; [passphrase] is zeroed on completion, failure,
   * or cancellation (best-effort when callers convert from immutable UI `String`s).
   */
  suspend fun update(enabled: Boolean, passphrase: CharArray?): Result<Unit> =
    try {
      mutex.withLock { applyUpdate(enabled, passphrase) }
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Result.failure(e)
    } finally {
      passphrase?.fill('\u0000')
    }

  private suspend fun applyUpdate(enabled: Boolean, passphrase: CharArray?): Result<Unit> {
    if (!enabled) {
      saveConfig(false, null)
      return Result.success(Unit)
    }
    if (passphrase == null || !PassphrasePolicy.isAcceptableForSetup(passphrase)) {
      return Result.failure(IllegalArgumentException("Passphrase does not meet minimum policy"))
    }
    val wrapped = wrapPassphrase(passphrase).getOrElse { return Result.failure(it) }
    saveConfig(true, wrapped)
    return Result.success(Unit)
  }
}
