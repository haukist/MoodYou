package io.github.haukist.moodyou.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.MutablePreferences
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import io.github.haukist.moodyou.domain.AppLockPolicy
import io.github.haukist.moodyou.domain.LockClockReading
import io.github.haukist.moodyou.domain.PinAuthStore
import io.github.haukist.moodyou.domain.PinCredentialStatus
import io.github.haukist.moodyou.domain.PinLockConfig
import io.github.haukist.moodyou.domain.PinLockoutState
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.emitAll
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.retryWhen
import java.io.IOException

internal val KEY_MAIN_RECOVERED_FROM_CORRUPTION = booleanPreferencesKey("recovered_from_corruption")
internal val KEY_DEVICE_RECOVERED_FROM_CORRUPTION = booleanPreferencesKey("device_recovered_from_corruption")

internal fun createPreferencesCorruptionHandler(
  recoveryMarkerKey: Preferences.Key<Boolean> = KEY_MAIN_RECOVERED_FROM_CORRUPTION,
): ReplaceFileCorruptionHandler<Preferences> =
  ReplaceFileCorruptionHandler { preferencesOf(recoveryMarkerKey to true) }

/** Backed-up user preferences (theme, PIN lock, general settings). */
private val Context.moodYouDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "moodyou_prefs",
  corruptionHandler = createPreferencesCorruptionHandler(KEY_MAIN_RECOVERED_FROM_CORRUPTION),
)

/** Device-local preferences excluded from cloud backup / device transfer (SAF URI, Keystore-wrapped passphrase). */
private val Context.moodYouDeviceDataStore: DataStore<Preferences> by preferencesDataStore(
  name = "moodyou_device_prefs",
  corruptionHandler = createPreferencesCorruptionHandler(KEY_DEVICE_RECOVERED_FROM_CORRUPTION),
)

enum class ThemeMode {
  SYSTEM,
  LIGHT,
  DARK,
}

enum class MoodPaletteId(val displayName: String) {
  FRESH_MINT("フレッシュミント"),
  WARM_SUNSET("ウォームサンセット"),
  OCEAN_CALM("オーシャンカーム"),
  PASTEL_BERRY("パステルベリー"),
  CUSTOM("カスタム"),
}

val DEFAULT_CUSTOM_PALETTE_HEXES: List<Long> = listOf(
  0xFF00B894L,
  0xFF6CC24AL,
  0xFF3F9BF2L,
  0xFFFF9F43L,
  0xFFEE5253L,
)

enum class WeekStartDay(val displayName: String) {
  SUNDAY("日曜日"),
  MONDAY("月曜日"),
}

enum class AutoBackupFrequency(val displayName: String) {
  OFF("オフ"),
  DAILY("毎日"),
  WEEKLY("毎週"),
}

data class AutoBackupFolderSettings(
  val folderUri: String?,
  val frequency: AutoBackupFrequency,
)

data class AutoBackupEncryptionConfig(
  val enabled: Boolean,
  val encryptedPassphrase: String?,
) {
  override fun toString(): String =
    "AutoBackupEncryptionConfig(enabled=$enabled, hasPassphrase=${!encryptedPassphrase.isNullOrBlank()})"
}

data class UserPreferences(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val paletteId: MoodPaletteId = MoodPaletteId.FRESH_MINT,
  val useDynamicColor: Boolean = false,
  val amoledDark: Boolean = false,
  val customPaletteHexes: List<Long> = DEFAULT_CUSTOM_PALETTE_HEXES,
  val startOfWeek: WeekStartDay = WeekStartDay.SUNDAY,
  val askAfterMidnight: Boolean = true,
  val pinCredentialStatus: PinCredentialStatus = PinCredentialStatus.DISABLED,
  val biometricEnabled: Boolean = false,
  /** Device-local; defaults to `false` so FLAG_SECURE stays on unless explicitly allowed. */
  val allowScreenshots: Boolean = false,
  val excludedMemoryMoodGroups: Set<Int> = emptySet(),
  val memoriesNotificationEnabled: Boolean = false,
  val autoBackupFolderUri: String? = null,
  val autoBackupFrequency: AutoBackupFrequency = AutoBackupFrequency.OFF,
  val autoBackupEncryptEnabled: Boolean = false,
  val hasAutoBackupPassphrase: Boolean = false,
  val lastAutoBackupUtc: Long? = null,
  val lastAutoBackupStatus: String? = null,
  val lastDailyInsightNotificationDate: String? = null,
  val hasCreatedBackup: Boolean = false,
  val recoveredFromCorruption: Boolean = false,
) {
  /** Fail-closed PIN flag: returns `false` ONLY when confirmed [PinCredentialStatus.DISABLED]. */
  val isPinLockEnabled: Boolean
    get() = pinCredentialStatus != PinCredentialStatus.DISABLED
}

class UserPreferencesRepository(
  private val dataStore: DataStore<Preferences>,
  private val deviceDataStore: DataStore<Preferences> = dataStore,
  private val onBestEffortFailure: (String, Throwable) -> Unit = { _, _ -> },
) : PinAuthStore {

  constructor(
    context: Context,
    onBestEffortFailure: (String, Throwable) -> Unit = { _, _ -> },
  ) : this(context.moodYouDataStore, context.moodYouDeviceDataStore, onBestEffortFailure)

  private object Keys {
    val THEME_MODE = stringPreferencesKey("theme_mode")
    val PALETTE_ID = stringPreferencesKey("palette_id")
    val USE_DYNAMIC_COLOR = booleanPreferencesKey("use_dynamic_color")
    val AMOLED_DARK = booleanPreferencesKey("amoled_dark")
    val CUSTOM_PALETTE_HEXES = stringPreferencesKey("custom_palette_hexes")
    val START_OF_WEEK = stringPreferencesKey("start_of_week")
    val ASK_AFTER_MIDNIGHT = booleanPreferencesKey("ask_after_midnight")
    val PIN_HASH = stringPreferencesKey("pin_hash")
    val PIN_SALT = stringPreferencesKey("pin_salt")
    val BIOMETRIC_ENABLED = booleanPreferencesKey("biometric_enabled")
    val EXCLUDED_MEMORY_MOOD_GROUPS = stringPreferencesKey("excluded_memory_mood_groups")
    val MEMORIES_NOTIFICATION_ENABLED = booleanPreferencesKey("memories_notification_enabled")
    val HAS_CREATED_BACKUP = booleanPreferencesKey("has_created_backup")
  }

  private object DeviceKeys {
    val AUTO_BACKUP_FOLDER_URI = stringPreferencesKey("auto_backup_folder_uri")
    val AUTO_BACKUP_FREQUENCY = stringPreferencesKey("auto_backup_frequency")
    val AUTO_BACKUP_ENCRYPT_ENABLED = booleanPreferencesKey("auto_backup_encrypt_enabled")
    val AUTO_BACKUP_ENCRYPTED_PASSPHRASE = stringPreferencesKey("auto_backup_encrypted_passphrase")
    val LAST_AUTO_BACKUP_UTC = longPreferencesKey("last_auto_backup_utc")
    val LAST_AUTO_BACKUP_STATUS = stringPreferencesKey("last_auto_backup_status")
    val LAST_DAILY_INSIGHT_NOTIFICATION_DATE = stringPreferencesKey("last_daily_insight_notification_date")
    val PIN_FAILED_ATTEMPTS = intPreferencesKey("pin_failed_attempts")
    val PIN_LOCKOUT_UNTIL_UTC = longPreferencesKey("pin_lockout_until_utc")
    val PIN_LOCKOUT_UNTIL_ELAPSED_MS = longPreferencesKey("pin_lockout_until_elapsed_ms")
    val PIN_LOCKOUT_BOOT_COUNT = intPreferencesKey("pin_lockout_boot_count")
    val ALLOW_SCREENSHOTS = booleanPreferencesKey("allow_screenshots")
  }

  private fun mapLockoutState(devicePrefs: Preferences): PinLockoutState = PinLockoutState(
    failedAttempts = (devicePrefs[DeviceKeys.PIN_FAILED_ATTEMPTS] ?: 0).coerceAtLeast(0),
    lockoutUntilEpochMillis = (devicePrefs[DeviceKeys.PIN_LOCKOUT_UNTIL_UTC] ?: 0L).coerceAtLeast(0L),
    lockoutUntilElapsedMillis = (devicePrefs[DeviceKeys.PIN_LOCKOUT_UNTIL_ELAPSED_MS] ?: 0L).coerceAtLeast(0L),
    lockoutBootCount = devicePrefs[DeviceKeys.PIN_LOCKOUT_BOOT_COUNT] ?: -1,
  )

  private fun writeLockoutState(prefs: MutablePreferences, state: PinLockoutState) {
    prefs[DeviceKeys.PIN_FAILED_ATTEMPTS] = state.failedAttempts.coerceAtLeast(0)
    prefs[DeviceKeys.PIN_LOCKOUT_UNTIL_UTC] = state.lockoutUntilEpochMillis.coerceAtLeast(0L)
    prefs[DeviceKeys.PIN_LOCKOUT_UNTIL_ELAPSED_MS] = state.lockoutUntilElapsedMillis.coerceAtLeast(0L)
    prefs[DeviceKeys.PIN_LOCKOUT_BOOT_COUNT] = state.lockoutBootCount
  }

  private fun Preferences.toPinLockConfig(): PinLockConfig =
    PinLockConfig(this[Keys.PIN_HASH], this[Keys.PIN_SALT])

  private fun <T> Flow<Preferences>.mapWithIoRetry(
    fallbackOnIoError: T,
    streamName: String,
    transform: (Preferences) -> T,
  ): Flow<T> = flow {
    var consecutiveFailures = 0
    emitAll(
      map { prefs ->
        consecutiveFailures = 0
        transform(prefs)
      }.retryWhen { cause, _ ->
        if (cause !is IOException) return@retryWhen false
        onBestEffortFailure("Transient DataStore error reading $streamName", cause)
        emit(fallbackOnIoError)
        val shift = consecutiveFailures.coerceIn(0, 5)
        consecutiveFailures++
        delay(500L shl shift) // 500ms .. max 16_000ms
        true
      },
    )
  }

  /**
   * Emits confirmed PIN configuration changes and `null` on [IOException] while retrying with
   * exponential backoff (up to 16s) so observers stay fail-closed and recover once readable.
   */
  val pinLockConfigUpdates: Flow<PinLockConfig?> = dataStore.data.mapWithIoRetry(
    fallbackOnIoError = null,
    streamName = "pinLockConfigUpdates",
  ) { it.toPinLockConfig() }

  val pinLockoutState: Flow<PinLockoutState?> = deviceDataStore.data.mapWithIoRetry(
    fallbackOnIoError = null,
    streamName = "pinLockoutState",
    transform = ::mapLockoutState,
  )

  val preferences: Flow<UserPreferences> = combine(
    dataStore.data.mapWithIoRetry<Preferences?>(
      fallbackOnIoError = null,
      streamName = "mainPreferences",
    ) { it },
    deviceDataStore.data.mapWithIoRetry<Preferences?>(
      fallbackOnIoError = null,
      streamName = "devicePreferences",
    ) { it },
  ) { mainPrefsOrNull, devicePrefsOrNull ->
    val prefs = mainPrefsOrNull ?: emptyPreferences()
    val devicePrefs = devicePrefsOrNull ?: emptyPreferences()
    val pinStatus = mainPrefsOrNull?.toPinLockConfig()?.status ?: PinCredentialStatus.UNKNOWN
    val hasPassphrase = !devicePrefs[DeviceKeys.AUTO_BACKUP_ENCRYPTED_PASSPHRASE].isNullOrBlank()
    UserPreferences(
      themeMode = enumValueOrDefault(prefs[Keys.THEME_MODE], ThemeMode.SYSTEM),
      paletteId = enumValueOrDefault(prefs[Keys.PALETTE_ID], MoodPaletteId.FRESH_MINT),
      useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
      amoledDark = prefs[Keys.AMOLED_DARK] ?: false,
      customPaletteHexes = decodePaletteHexes(prefs[Keys.CUSTOM_PALETTE_HEXES]),
      startOfWeek = enumValueOrDefault(prefs[Keys.START_OF_WEEK], WeekStartDay.SUNDAY),
      askAfterMidnight = prefs[Keys.ASK_AFTER_MIDNIGHT] ?: true,
      pinCredentialStatus = pinStatus,
      biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
      allowScreenshots = devicePrefs[DeviceKeys.ALLOW_SCREENSHOTS] ?: false,
      excludedMemoryMoodGroups = decodeExcludedMoodGroups(prefs[Keys.EXCLUDED_MEMORY_MOOD_GROUPS]),
      memoriesNotificationEnabled = prefs[Keys.MEMORIES_NOTIFICATION_ENABLED] ?: false,
      autoBackupFolderUri = devicePrefs[DeviceKeys.AUTO_BACKUP_FOLDER_URI],
      autoBackupFrequency = enumValueOrDefault(devicePrefs[DeviceKeys.AUTO_BACKUP_FREQUENCY], AutoBackupFrequency.OFF),
      autoBackupEncryptEnabled = devicePrefs[DeviceKeys.AUTO_BACKUP_ENCRYPT_ENABLED] ?: false,
      hasAutoBackupPassphrase = hasPassphrase,
      lastAutoBackupUtc = devicePrefs[DeviceKeys.LAST_AUTO_BACKUP_UTC],
      lastAutoBackupStatus = devicePrefs[DeviceKeys.LAST_AUTO_BACKUP_STATUS],
      lastDailyInsightNotificationDate = devicePrefs[DeviceKeys.LAST_DAILY_INSIGHT_NOTIFICATION_DATE],
      hasCreatedBackup = prefs[Keys.HAS_CREATED_BACKUP] ?: false,
      recoveredFromCorruption = (prefs[KEY_MAIN_RECOVERED_FROM_CORRUPTION] ?: false) ||
        (devicePrefs[KEY_DEVICE_RECOVERED_FROM_CORRUPTION] ?: false),
    )
  }

  suspend fun getCurrent(): UserPreferences = preferences.first()

  /**
   * Reads auto-backup encryption settings without catching [IOException] so SAF backups fail
   * closed instead of writing unencrypted archives on transient storage read errors.
   */
  suspend fun getAutoBackupEncryptionConfigStrict(): AutoBackupEncryptionConfig {
    val devicePrefs = deviceDataStore.data.first()
    return AutoBackupEncryptionConfig(
      enabled = devicePrefs[DeviceKeys.AUTO_BACKUP_ENCRYPT_ENABLED] ?: false,
      encryptedPassphrase = devicePrefs[DeviceKeys.AUTO_BACKUP_ENCRYPTED_PASSPHRASE],
    )
  }

  /** Reads the SAF auto-backup folder and frequency, propagating [IOException] instead of defaulting. */
  suspend fun getAutoBackupFolderSettingsStrict(): AutoBackupFolderSettings {
    val devicePrefs = deviceDataStore.data.first()
    return AutoBackupFolderSettings(
      folderUri = devicePrefs[DeviceKeys.AUTO_BACKUP_FOLDER_URI],
      frequency = enumValueOrDefault(devicePrefs[DeviceKeys.AUTO_BACKUP_FREQUENCY], AutoBackupFrequency.OFF),
    )
  }

  // Strict security reads do NOT catch IOException so storage errors fail closed into Error.
  override suspend fun readPinCredentialsStrict(): PinLockConfig =
    dataStore.data.first().toPinLockConfig()

  override suspend fun readPinLockoutStrict(): PinLockoutState =
    mapLockoutState(deviceDataStore.data.first())

  override suspend fun incrementPinFailure(clock: LockClockReading): PinLockoutState =
    mapLockoutState(
      deviceDataStore.updateData { prefs ->
        val next = AppLockPolicy.nextLockoutOnFailure(mapLockoutState(prefs), clock)
        prefs.toMutablePreferences().apply { writeLockoutState(this, next) }
      },
    )

  override suspend fun reanchorPinLockout(clock: LockClockReading): PinLockoutState =
    mapLockoutState(
      deviceDataStore.updateData { prefs ->
        val current = mapLockoutState(prefs)
        if (!AppLockPolicy.needsBootReanchor(current, clock)) return@updateData prefs
        val next = AppLockPolicy.reanchorToClock(current, clock)
        prefs.toMutablePreferences().apply { writeLockoutState(this, next) }
      },
    )

  override suspend fun clearPinLockout() {
    deviceDataStore.edit {
      it.remove(DeviceKeys.PIN_FAILED_ATTEMPTS)
      it.remove(DeviceKeys.PIN_LOCKOUT_UNTIL_UTC)
      it.remove(DeviceKeys.PIN_LOCKOUT_UNTIL_ELAPSED_MS)
      it.remove(DeviceKeys.PIN_LOCKOUT_BOOT_COUNT)
    }
  }

  override suspend fun replacePinCredentialsIfMatches(
    expectedHash: String,
    newHash: String,
    newSalt: String,
  ): Boolean {
    var replaced = false
    dataStore.edit { prefs ->
      replaced = false
      if (prefs[Keys.PIN_HASH] == expectedHash) {
        prefs[Keys.PIN_HASH] = newHash
        prefs[Keys.PIN_SALT] = newSalt
        replaced = true
      }
    }
    return replaced
  }

  suspend fun setThemeMode(mode: ThemeMode) {
    dataStore.edit { it[Keys.THEME_MODE] = mode.name }
  }

  suspend fun setPaletteId(paletteId: MoodPaletteId) {
    dataStore.edit { it[Keys.PALETTE_ID] = paletteId.name }
  }

  suspend fun setUseDynamicColor(enabled: Boolean) {
    dataStore.edit { it[Keys.USE_DYNAMIC_COLOR] = enabled }
  }

  suspend fun setAmoledDark(enabled: Boolean) {
    dataStore.edit { it[Keys.AMOLED_DARK] = enabled }
  }

  suspend fun setCustomPaletteHexes(hexes: List<Long>) {
    if (hexes.size != 5) return
    dataStore.edit { it[Keys.CUSTOM_PALETTE_HEXES] = encodePaletteHexes(hexes) }
  }

  suspend fun setStartOfWeek(startOfWeek: WeekStartDay) {
    dataStore.edit { it[Keys.START_OF_WEEK] = startOfWeek.name }
  }

  suspend fun setAskAfterMidnight(enabled: Boolean) {
    dataStore.edit { it[Keys.ASK_AFTER_MIDNIGHT] = enabled }
  }

  /**
   * Updates PIN credentials in main store and clears device-local lockout on a best-effort basis.
   * Only credential persistence failure propagates, so a stale device store never reports a saved PIN as failed.
   */
  suspend fun setPin(hash: String, salt: String) {
    require(hash.isNotBlank() && salt.isNotBlank()) { "PIN hash and salt must be non-blank" }
    dataStore.edit {
      it[Keys.PIN_HASH] = hash
      it[Keys.PIN_SALT] = salt
    }
    clearPinLockoutBestEffort("after setting PIN")
  }

  /**
   * Removes PIN credentials + biometrics from main store and clears device-local lockout on a best-effort basis.
   */
  suspend fun clearPin() {
    dataStore.edit {
      it.remove(Keys.PIN_HASH)
      it.remove(Keys.PIN_SALT)
      it[Keys.BIOMETRIC_ENABLED] = false
    }
    clearPinLockoutBestEffort("after clearing PIN")
  }

  private suspend fun clearPinLockoutBestEffort(context: String) {
    try {
      clearPinLockout()
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      onBestEffortFailure("Failed to clear PIN lockout $context", e)
    }
  }

  suspend fun setBiometricEnabled(enabled: Boolean) {
    dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
  }

  suspend fun setAllowScreenshots(allowed: Boolean) {
    deviceDataStore.edit { it[DeviceKeys.ALLOW_SCREENSHOTS] = allowed }
  }

  suspend fun setExcludedMemoryMoodGroups(groupIds: Set<Int>) {
    val sanitized = groupIds.filter { it in 1..5 }.toSet()
    if (sanitized.size >= 5) return
    dataStore.edit { it[Keys.EXCLUDED_MEMORY_MOOD_GROUPS] = sanitized.sorted().joinToString(",") }
  }

  suspend fun setMemoriesNotificationEnabled(enabled: Boolean) {
    dataStore.edit { it[Keys.MEMORIES_NOTIFICATION_ENABLED] = enabled }
  }

  suspend fun setAutoBackupFolderUri(uri: String?) {
    deviceDataStore.edit {
      if (uri.isNullOrBlank()) {
        it.remove(DeviceKeys.AUTO_BACKUP_FOLDER_URI)
      } else {
        it[DeviceKeys.AUTO_BACKUP_FOLDER_URI] = uri
      }
    }
  }

  suspend fun setAutoBackupFrequency(frequency: AutoBackupFrequency) {
    deviceDataStore.edit { it[DeviceKeys.AUTO_BACKUP_FREQUENCY] = frequency.name }
  }

  suspend fun setAutoBackupEncryption(enabled: Boolean, encryptedPassphrase: String?) {
    deviceDataStore.edit {
      it[DeviceKeys.AUTO_BACKUP_ENCRYPT_ENABLED] = enabled
      if (encryptedPassphrase.isNullOrBlank()) {
        it.remove(DeviceKeys.AUTO_BACKUP_ENCRYPTED_PASSPHRASE)
      } else {
        it[DeviceKeys.AUTO_BACKUP_ENCRYPTED_PASSPHRASE] = encryptedPassphrase
      }
    }
  }

  suspend fun recordAutoBackupResult(timestampUtc: Long, status: String, success: Boolean) {
    deviceDataStore.edit {
      it[DeviceKeys.LAST_AUTO_BACKUP_UTC] = timestampUtc
      it[DeviceKeys.LAST_AUTO_BACKUP_STATUS] = status
    }
    if (success) {
      dataStore.edit { it[Keys.HAS_CREATED_BACKUP] = true }
    }
  }

  suspend fun markBackupCreated() {
    dataStore.edit { it[Keys.HAS_CREATED_BACKUP] = true }
  }

  suspend fun setLastDailyInsightNotificationDate(dateStr: String) {
    deviceDataStore.edit { it[DeviceKeys.LAST_DAILY_INSIGHT_NOTIFICATION_DATE] = dateStr }
  }

  suspend fun clearCorruptionRecoveryFlag() {
    dataStore.edit { it.remove(KEY_MAIN_RECOVERED_FROM_CORRUPTION) }
    deviceDataStore.edit { it.remove(KEY_DEVICE_RECOVERED_FROM_CORRUPTION) }
  }

  suspend fun restoreBackupPreferences(
    themeMode: String,
    paletteId: String,
    useDynamicColor: Boolean,
    startOfWeek: String,
    askAfterMidnight: Boolean,
    amoledDark: Boolean = false,
    customPaletteHexes: List<Long> = emptyList(),
    excludedMemoryMoodGroups: Set<Int> = emptySet(),
    memoriesNotificationEnabled: Boolean = false,
  ) {
    val sanitizedExcluded = excludedMemoryMoodGroups.filter { it in 1..5 }.toSet()
    dataStore.edit { prefs ->
      prefs[Keys.THEME_MODE] = enumValueOrDefault(themeMode, ThemeMode.SYSTEM).name
      prefs[Keys.PALETTE_ID] = enumValueOrDefault(paletteId, MoodPaletteId.FRESH_MINT).name
      prefs[Keys.USE_DYNAMIC_COLOR] = useDynamicColor
      prefs[Keys.AMOLED_DARK] = amoledDark
      // Restore replaces the device's settings, so a backup without a valid custom palette or
      // exclusion set resets them to defaults instead of keeping this device's previous values.
      if (customPaletteHexes.size == 5) {
        prefs[Keys.CUSTOM_PALETTE_HEXES] = encodePaletteHexes(customPaletteHexes)
      } else {
        prefs.remove(Keys.CUSTOM_PALETTE_HEXES)
      }
      prefs[Keys.START_OF_WEEK] = enumValueOrDefault(startOfWeek, WeekStartDay.SUNDAY).name
      prefs[Keys.ASK_AFTER_MIDNIGHT] = askAfterMidnight
      if (sanitizedExcluded.size < 5) {
        prefs[Keys.EXCLUDED_MEMORY_MOOD_GROUPS] = sanitizedExcluded.sorted().joinToString(",")
      } else {
        prefs.remove(Keys.EXCLUDED_MEMORY_MOOD_GROUPS)
      }
      prefs[Keys.MEMORIES_NOTIFICATION_ENABLED] = memoriesNotificationEnabled
    }
  }

  private fun decodePaletteHexes(raw: String?): List<Long> {
    if (raw.isNullOrBlank()) return DEFAULT_CUSTOM_PALETTE_HEXES
    val parsed = raw.split(",").mapNotNull { it.trim().toLongOrNull() }
    return if (parsed.size == 5) parsed else DEFAULT_CUSTOM_PALETTE_HEXES
  }

  private fun encodePaletteHexes(hexes: List<Long>): String = hexes.joinToString(",")

  private fun decodeExcludedMoodGroups(raw: String?): Set<Int> {
    if (raw.isNullOrBlank()) return emptySet()
    val parsed = raw.split(",").mapNotNull { it.trim().toIntOrNull() }.filter { it in 1..5 }.toSet()
    return if (parsed.size >= 5) emptySet() else parsed
  }

  private inline fun <reified T : Enum<T>> enumValueOrDefault(raw: String?, default: T): T {
    if (raw == null) return default
    return runCatching { enumValueOf<T>(raw) }.getOrDefault(default)
  }
}
