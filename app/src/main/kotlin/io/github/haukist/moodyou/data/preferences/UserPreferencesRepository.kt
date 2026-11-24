package io.github.haukist.moodyou.data.preferences

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.core.handlers.ReplaceFileCorruptionHandler
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.emptyPreferences
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.preferencesOf
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.catch
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.first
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

data class UserPreferences(
  val themeMode: ThemeMode = ThemeMode.SYSTEM,
  val paletteId: MoodPaletteId = MoodPaletteId.FRESH_MINT,
  val useDynamicColor: Boolean = false,
  val amoledDark: Boolean = false,
  val customPaletteHexes: List<Long> = DEFAULT_CUSTOM_PALETTE_HEXES,
  val startOfWeek: WeekStartDay = WeekStartDay.SUNDAY,
  val askAfterMidnight: Boolean = true,
  val pinHash: String? = null,
  val pinSalt: String? = null,
  val biometricEnabled: Boolean = false,
  val excludedMemoryMoodGroups: Set<Int> = emptySet(),
  val memoriesNotificationEnabled: Boolean = false,
  val widgetQuickLogInstant: Boolean = false,
  val autoBackupFolderUri: String? = null,
  val autoBackupFrequency: AutoBackupFrequency = AutoBackupFrequency.OFF,
  val autoBackupEncryptEnabled: Boolean = false,
  val autoBackupEncryptedPassphrase: String? = null,
  val lastAutoBackupUtc: Long? = null,
  val lastAutoBackupStatus: String? = null,
  val lastDailyInsightNotificationDate: String? = null,
  val hasCreatedBackup: Boolean = false,
  val recoveredFromCorruption: Boolean = false,
) {
  val isPinLockEnabled: Boolean get() = !pinHash.isNullOrBlank() && !pinSalt.isNullOrBlank()
}

class UserPreferencesRepository(
  private val dataStore: DataStore<Preferences>,
  private val deviceDataStore: DataStore<Preferences> = dataStore,
) {

  constructor(context: Context) : this(context.moodYouDataStore, context.moodYouDeviceDataStore)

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
    val WIDGET_QUICK_LOG_INSTANT = booleanPreferencesKey("widget_quick_log_instant")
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
  }

  private fun safeData(store: DataStore<Preferences>): Flow<Preferences> =
    store.data.catch { e ->
      if (e is IOException) emit(emptyPreferences()) else throw e
    }

  val preferences: Flow<UserPreferences> = combine(
    safeData(dataStore),
    safeData(deviceDataStore),
  ) { prefs, devicePrefs ->
    UserPreferences(
      themeMode = enumValueOrDefault(prefs[Keys.THEME_MODE], ThemeMode.SYSTEM),
      paletteId = enumValueOrDefault(prefs[Keys.PALETTE_ID], MoodPaletteId.FRESH_MINT),
      useDynamicColor = prefs[Keys.USE_DYNAMIC_COLOR] ?: false,
      amoledDark = prefs[Keys.AMOLED_DARK] ?: false,
      customPaletteHexes = decodePaletteHexes(prefs[Keys.CUSTOM_PALETTE_HEXES]),
      startOfWeek = enumValueOrDefault(prefs[Keys.START_OF_WEEK], WeekStartDay.SUNDAY),
      askAfterMidnight = prefs[Keys.ASK_AFTER_MIDNIGHT] ?: true,
      pinHash = prefs[Keys.PIN_HASH],
      pinSalt = prefs[Keys.PIN_SALT],
      biometricEnabled = prefs[Keys.BIOMETRIC_ENABLED] ?: false,
      excludedMemoryMoodGroups = decodeExcludedMoodGroups(prefs[Keys.EXCLUDED_MEMORY_MOOD_GROUPS]),
      memoriesNotificationEnabled = prefs[Keys.MEMORIES_NOTIFICATION_ENABLED] ?: false,
      widgetQuickLogInstant = prefs[Keys.WIDGET_QUICK_LOG_INSTANT] ?: false,
      autoBackupFolderUri = devicePrefs[DeviceKeys.AUTO_BACKUP_FOLDER_URI],
      autoBackupFrequency = enumValueOrDefault(devicePrefs[DeviceKeys.AUTO_BACKUP_FREQUENCY], AutoBackupFrequency.OFF),
      autoBackupEncryptEnabled = devicePrefs[DeviceKeys.AUTO_BACKUP_ENCRYPT_ENABLED] ?: false,
      autoBackupEncryptedPassphrase = devicePrefs[DeviceKeys.AUTO_BACKUP_ENCRYPTED_PASSPHRASE],
      lastAutoBackupUtc = devicePrefs[DeviceKeys.LAST_AUTO_BACKUP_UTC],
      lastAutoBackupStatus = devicePrefs[DeviceKeys.LAST_AUTO_BACKUP_STATUS],
      lastDailyInsightNotificationDate = devicePrefs[DeviceKeys.LAST_DAILY_INSIGHT_NOTIFICATION_DATE],
      hasCreatedBackup = prefs[Keys.HAS_CREATED_BACKUP] ?: false,
      recoveredFromCorruption = (prefs[KEY_MAIN_RECOVERED_FROM_CORRUPTION] ?: false) ||
        (devicePrefs[KEY_DEVICE_RECOVERED_FROM_CORRUPTION] ?: false),
    )
  }

  suspend fun getCurrent(): UserPreferences = preferences.first()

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

  suspend fun setPin(hash: String, salt: String) {
    dataStore.edit {
      it[Keys.PIN_HASH] = hash
      it[Keys.PIN_SALT] = salt
    }
  }

  suspend fun clearPin() {
    dataStore.edit {
      it.remove(Keys.PIN_HASH)
      it.remove(Keys.PIN_SALT)
      it[Keys.BIOMETRIC_ENABLED] = false
    }
  }

  suspend fun setBiometricEnabled(enabled: Boolean) {
    dataStore.edit { it[Keys.BIOMETRIC_ENABLED] = enabled }
  }

  suspend fun setExcludedMemoryMoodGroups(groupIds: Set<Int>) {
    val sanitized = groupIds.filter { it in 1..5 }.toSet()
    if (sanitized.size >= 5) return
    dataStore.edit { it[Keys.EXCLUDED_MEMORY_MOOD_GROUPS] = sanitized.sorted().joinToString(",") }
  }

  suspend fun setMemoriesNotificationEnabled(enabled: Boolean) {
    dataStore.edit { it[Keys.MEMORIES_NOTIFICATION_ENABLED] = enabled }
  }

  suspend fun setWidgetQuickLogInstant(instant: Boolean) {
    dataStore.edit { it[Keys.WIDGET_QUICK_LOG_INSTANT] = instant }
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
    widgetQuickLogInstant: Boolean = false,
  ) {
    val sanitizedExcluded = excludedMemoryMoodGroups.filter { it in 1..5 }.toSet()
    dataStore.edit { prefs ->
      prefs[Keys.THEME_MODE] = enumValueOrDefault(themeMode, ThemeMode.SYSTEM).name
      prefs[Keys.PALETTE_ID] = enumValueOrDefault(paletteId, MoodPaletteId.FRESH_MINT).name
      prefs[Keys.USE_DYNAMIC_COLOR] = useDynamicColor
      prefs[Keys.AMOLED_DARK] = amoledDark
      if (customPaletteHexes.size == 5) {
        prefs[Keys.CUSTOM_PALETTE_HEXES] = encodePaletteHexes(customPaletteHexes)
      }
      prefs[Keys.START_OF_WEEK] = enumValueOrDefault(startOfWeek, WeekStartDay.SUNDAY).name
      prefs[Keys.ASK_AFTER_MIDNIGHT] = askAfterMidnight
      if (sanitizedExcluded.size < 5) {
        prefs[Keys.EXCLUDED_MEMORY_MOOD_GROUPS] = sanitizedExcluded.sorted().joinToString(",")
      }
      prefs[Keys.MEMORIES_NOTIFICATION_ENABLED] = memoriesNotificationEnabled
      prefs[Keys.WIDGET_QUICK_LOG_INSTANT] = widgetQuickLogInstant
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
