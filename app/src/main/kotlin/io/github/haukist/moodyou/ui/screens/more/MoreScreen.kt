package io.github.haukist.moodyou.ui.screens.more

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.biometric.BiometricManager
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Label
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.CalendarViewWeek
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.CloudSync
import androidx.compose.material.icons.rounded.ColorLens
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.EnhancedEncryption
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Mood
import androidx.compose.material.icons.rounded.NightsStay
import androidx.compose.material.icons.rounded.Notifications
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Screenshot
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.Widgets
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.SecureFlagPolicy
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.github.haukist.moodyou.BuildConfig
import io.github.haukist.moodyou.data.backup.BackupExportResult
import io.github.haukist.moodyou.data.backup.BackupImportSummary
import io.github.haukist.moodyou.data.backup.PassphrasePolicy
import io.github.haukist.moodyou.data.backup.SafBackupResult
import io.github.haukist.moodyou.data.preferences.AutoBackupFrequency
import io.github.haukist.moodyou.data.preferences.MoodPaletteId
import io.github.haukist.moodyou.data.preferences.ThemeMode
import io.github.haukist.moodyou.data.preferences.UserPreferences
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import io.github.haukist.moodyou.domain.PinRemovalResult
import io.github.haukist.moodyou.ui.components.PinEntryOutcome
import io.github.haukist.moodyou.ui.components.PinLockActions
import io.github.haukist.moodyou.ui.components.PinLockScreen
import io.github.haukist.moodyou.ui.components.buildShareChooserIntent
import io.github.haukist.moodyou.ui.components.rememberExternalActivityStarter
import io.github.haukist.moodyou.ui.components.rememberExternalFlowLauncher
import io.github.haukist.moodyou.ui.components.toPinEntryOutcome
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.moodPaletteFor
import io.github.haukist.moodyou.ui.theme.springPressScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Immutable
data class PinSettingsBindings(
  val onSetPin: suspend (String) -> Result<Unit>,
  val onVerifyAndClearPin: suspend (String) -> PinRemovalResult,
  val pinLockoutDeadlineFlow: StateFlow<Long>,
)

private enum class PinSetupStage {
  NONE,
  VERIFY_FOR_REMOVE,
  ENTER_NEW,
  CONFIRM_NEW,
}

@Immutable
data class AutoBackupEncryptionUi(
  val isUpdating: Boolean = false,
  val onChange: (Boolean, CharArray?) -> Unit = { _, _ -> },
)

internal enum class PassphrasePurpose {
  NONE,
  EXPORT_ENCRYPTED,
  AUTO_BACKUP_ENCRYPT,
  RESTORE_ENCRYPTED,
}

internal fun isPassphraseDialogConfirmEnabled(
  purpose: PassphrasePurpose,
  passphrase: String,
  isUpdatingAutoBackupEncryption: Boolean,
): Boolean = when (purpose) {
  PassphrasePurpose.RESTORE_ENCRYPTED -> passphrase.isNotEmpty()
  PassphrasePurpose.AUTO_BACKUP_ENCRYPT ->
    PassphrasePolicy.isAcceptableForSetup(passphrase) && !isUpdatingAutoBackupEncryption
  PassphrasePurpose.EXPORT_ENCRYPTED -> PassphrasePolicy.isAcceptableForSetup(passphrase)
  PassphrasePurpose.NONE -> false
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun MoreScreen(
  preferences: UserPreferences,
  enabledReminderCount: Int,
  onOpenEditMoods: () -> Unit,
  onOpenEditActivities: () -> Unit,
  onOpenReminders: () -> Unit,
  onThemeModeChange: (ThemeMode) -> Unit,
  onPaletteChange: (MoodPaletteId) -> Unit,
  onDynamicColorChange: (Boolean) -> Unit,
  onStartOfWeekChange: (WeekStartDay) -> Unit,
  onAskAfterMidnightChange: (Boolean) -> Unit,
  pinBindings: PinSettingsBindings,
  onBiometricChange: (Boolean) -> Unit,
  onExportBackupUri: suspend (Uri, CharArray?) -> BackupExportResult,
  onExportCsv: suspend (Uri) -> Int,
  onShareCsv: suspend () -> Pair<Uri, Int>,
  onShowMessage: (String) -> Unit,
  bottomContentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  onOpenEditScales: () -> Unit = {},
  onOpenTemplates: () -> Unit = {},
  onOpenPhotoGallery: () -> Unit = {},
  onOpenReports: () -> Unit = {},
  onOpenYearInPixels: () -> Unit = {},
  onAmoledDarkChange: (Boolean) -> Unit = {},
  onAllowScreenshotsChange: (Boolean) -> Unit = {},
  onSaveCustomPaletteHexes: (List<Long>) -> Unit = {},
  onOpenMemories: () -> Unit = {},
  onOpenMilestones: () -> Unit = {},
  onOpenAchievements: () -> Unit = {},
  onOpenWidgets: () -> Unit = {},
  onOpenDaylioImport: () -> Unit = {},
  onOpenPdfExport: () -> Unit = {},
  isEncryptedBackupUri: suspend (Uri) -> Boolean = { false },
  onImportBackupUri: suspend (Uri, CharArray?) -> BackupImportSummary = { _, _ ->
    BackupImportSummary(0, 0, 0)
  },
  onSelectAutoBackupFolder: (Uri) -> Unit = {},
  onAutoBackupFrequencyChange: (AutoBackupFrequency) -> Unit = {},
  autoBackupEncryption: AutoBackupEncryptionUi = AutoBackupEncryptionUi(),
  onRunSafBackupNow: suspend () -> SafBackupResult = { SafBackupResult(false, message = "未設定") },
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val startExternalActivity = rememberExternalActivityStarter(
    actionLabel = "共有アプリ",
    onLaunchError = onShowMessage,
  )

  var showPaletteDialog by remember { mutableStateOf(false) }
  var showCustomPaletteEditor by remember { mutableStateOf(false) }
  var pinStage by remember { mutableStateOf(PinSetupStage.NONE) }
  var pendingNewPin by remember { mutableStateOf("") }
  var passphrasePurpose by remember { mutableStateOf(PassphrasePurpose.NONE) }
  var pendingExportPassphrase by remember { mutableStateOf<String?>(null) }
  var pendingRestoreUri by remember { mutableStateOf<Uri?>(null) }
  var isRunningSafNow by remember { mutableStateOf(false) }

  val canUseBiometrics = remember(context) {
    val bm = BiometricManager.from(context)
    bm.canAuthenticate(BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.BIOMETRIC_WEAK) ==
      BiometricManager.BIOMETRIC_SUCCESS
  }

  val launchExportBackup = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.CreateDocument("application/zip"),
    actionLabel = "保存画面",
    onLaunchError = onShowMessage,
  ) { uri ->
    if (uri != null) {
      scope.launch {
        try {
          val exportResult = onExportBackupUri(uri, null)
          onShowMessage(formatBackupExportMessage("バックアップを保存しました", exportResult))
        } catch (e: CancellationException) {
          throw e
        } catch (err: Exception) {
          onShowMessage("バックアップに失敗しました: ${err.message}")
        }
      }
    }
  }

  val launchExportEncrypted = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.CreateDocument("application/octet-stream"),
    actionLabel = "保存画面",
    onLaunchError = { message ->
      pendingExportPassphrase = null
      onShowMessage(message)
    },
  ) { uri ->
    val secret = pendingExportPassphrase
    pendingExportPassphrase = null
    if (uri != null && !secret.isNullOrBlank()) {
      scope.launch {
        val passChars = secret.toCharArray()
        try {
          val exportResult = onExportBackupUri(uri, passChars)
          onShowMessage(formatBackupExportMessage("AES暗号化バックアップを保存しました", exportResult))
        } catch (e: CancellationException) {
          throw e
        } catch (err: Exception) {
          onShowMessage("暗号化バックアップに失敗しました: ${err.message}")
        } finally {
          passChars.fill('\u0000')
        }
      }
    }
  }

  val launchImportBackup = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.OpenDocument(),
    actionLabel = "ファイル選択画面",
    onLaunchError = onShowMessage,
  ) { uri ->
    if (uri != null) {
      scope.launch {
        try {
          if (isEncryptedBackupUri(uri)) {
            pendingRestoreUri = uri
            passphrasePurpose = PassphrasePurpose.RESTORE_ENCRYPTED
          } else {
            val summary = onImportBackupUri(uri, null)
            onShowMessage(formatRestoreSuccessMessage(summary, encrypted = false))
          }
        } catch (e: CancellationException) {
          throw e
        } catch (err: Exception) {
          onShowMessage("復元に失敗しました: ${err.message}")
        }
      }
    }
  }

  val launchSafFolderPicker = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.OpenDocumentTree(),
    actionLabel = "フォルダ選択画面",
    onLaunchError = onShowMessage,
  ) { uri ->
    if (uri != null) onSelectAutoBackupFolder(uri)
  }

  val launchExportCsv = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.CreateDocument("text/csv"),
    actionLabel = "保存画面",
    onLaunchError = onShowMessage,
  ) { uri ->
    if (uri != null) {
      scope.launch {
        try {
          val count = onExportCsv(uri)
          onShowMessage("CSVを保存しました（${count}件）")
        } catch (e: CancellationException) {
          throw e
        } catch (err: Exception) {
          onShowMessage("CSV出力に失敗しました: ${err.message}")
        }
      }
    }
  }

  Column(modifier = modifier.fillMaxSize()) {
    Row(
      modifier = Modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = 20.dp, vertical = 14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "その他・設定",
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.Bold,
      )
    }

    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .testTag("more_list"),
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 4.dp,
        bottom = bottomContentPadding.calculateBottomPadding() + 32.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Customization section
      item {
        SettingsCard(title = "カスタマイズ") {
          SettingsLinkRow(
            icon = Icons.Rounded.Mood,
            title = "気分を編集",
            subtitle = "カスタム気分の追加・名前の変更・アーカイブ",
            onClick = onOpenEditMoods,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.AutoMirrored.Rounded.Label,
            title = "アクティビティを編集",
            subtitle = "グループやアクティビティの追加・管理",
            onClick = onOpenEditActivities,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Tune,
            title = "尺度 (Scales) を編集",
            subtitle = "エネルギー・睡眠の質などの追加・管理",
            onClick = onOpenEditScales,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Description,
            title = "文章テンプレート",
            subtitle = "フルノートのテンプレート作成・標準復元",
            onClick = onOpenTemplates,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable { showPaletteDialog = true }
              .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.Palette,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text("カラーパレット", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
              Text(
                text = preferences.paletteId.displayName,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            val p = moodPaletteFor(preferences.paletteId, preferences.customPaletteHexes)
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
              listOf(p.level5, p.level4, p.level3, p.level2, p.level1).forEach { col ->
                Box(
                  modifier = Modifier
                    .size(14.dp)
                    .clip(CircleShape)
                    .background(col),
                )
              }
            }
          }
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Palette,
            title = "カスタム配色を編集",
            subtitle = "5段階の気分カラーを個別にカスタマイズ",
            onClick = { showCustomPaletteEditor = true },
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Rounded.DarkMode,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(Modifier.width(14.dp))
              Text("テーマモード", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            val modes = listOf(
              ThemeMode.SYSTEM to "自動",
              ThemeMode.LIGHT to "ライト",
              ThemeMode.DARK to "ダーク",
            )
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
              modes.forEachIndexed { idx, (mode, label) ->
                SegmentedButton(
                  selected = preferences.themeMode == mode,
                  onClick = { onThemeModeChange(mode) },
                  shape = SegmentedButtonDefaults.itemShape(index = idx, count = modes.size),
                ) {
                  Text(label)
                }
              }
            }
          }
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsSwitchRow(
            icon = Icons.Rounded.NightsStay,
            title = "AMOLED ピュアブラック",
            subtitle = "ダークテーマ時の背景を完全な黒 (#000000) にする",
            checked = preferences.amoledDark,
            onCheckedChange = onAmoledDarkChange,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsSwitchRow(
            icon = Icons.Rounded.ColorLens,
            title = "ダイナミックカラー",
            subtitle = "壁紙に合わせた Material You 配色（Android 12+）",
            checked = preferences.useDynamicColor,
            onCheckedChange = onDynamicColorChange,
          )
        }
      }

      // Reports & Gallery section
      item {
        SettingsCard(title = "振り返り・インサイト") {
          SettingsLinkRow(
            icon = Icons.Rounded.History,
            title = "思い出 (On This Day)",
            subtitle = "過去の同じ日の記録とお気に入りハイライト",
            onClick = onOpenMemories,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Event,
            title = "大切な日 (Milestones)",
            subtitle = "誕生日・記念日・予定のカウントダウン＆通知",
            onClick = onOpenMilestones,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.EmojiEvents,
            title = "実績バッジ",
            subtitle = "全22種のマイルストーン達成状況とスター確認",
            onClick = onOpenAchievements,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Widgets,
            title = "ホーム画面ウィジェット",
            subtitle = "ウィジェットの種類とホーム画面への追加",
            onClick = onOpenWidgets,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.PhotoLibrary,
            title = "フォトギャラリー",
            subtitle = "添付した写真を月ごとに一覧閲覧",
            onClick = onOpenPhotoGallery,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Assessment,
            title = "週次・月次・年次レポート",
            subtitle = "前期間比や平均気分のサマリー",
            onClick = onOpenReports,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.GridView,
            title = "Year in Pixels",
            subtitle = "1年365日の気分をピクセルマップで表示",
            onClick = onOpenYearInPixels,
          )
        }
      }

      // Habits & Calendar settings
      item {
        SettingsCard(title = "継続・表示設定") {
          SettingsLinkRow(
            icon = Icons.Rounded.Notifications,
            title = "リマインダー設定",
            subtitle = if (enabledReminderCount > 0) "${enabledReminderCount}件のリマインダーが有効" else "未設定・オフ",
            onClick = onOpenReminders,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.CalendarViewWeek,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(14.dp))
            Text(
              text = "週の始まり",
              style = MaterialTheme.typography.bodyLarge,
              fontWeight = FontWeight.Medium,
              modifier = Modifier.weight(1f),
            )
            FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
              WeekStartDay.entries.forEach { day ->
                FilterChip(
                  selected = preferences.startOfWeek == day,
                  onClick = { onStartOfWeekChange(day) },
                  label = { Text(day.displayName) },
                )
              }
            }
          }
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsSwitchRow(
            icon = Icons.Rounded.NightsStay,
            title = "深夜以降の記録確認",
            subtitle = "0時〜4時の記録時に「昨日分」への変更を提案",
            checked = preferences.askAfterMidnight,
            onCheckedChange = onAskAfterMidnightChange,
          )
        }
      }

      // Security section
      item {
        SettingsCard(title = "プライバシー・ロック") {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .clickable {
                pinStage = if (preferences.isPinLockEnabled) {
                  PinSetupStage.VERIFY_FOR_REMOVE
                } else {
                  PinSetupStage.ENTER_NEW
                }
              }
              .padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
              Text("PINロック", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
              Text(
                text = if (preferences.isPinLockEnabled) "有効（タップして解除）" else "オフ（4桁PINを設定）",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Icon(Icons.Rounded.ChevronRight, contentDescription = null)
          }

          if (preferences.isPinLockEnabled) {
            HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
            SettingsSwitchRow(
              icon = Icons.Rounded.Fingerprint,
              title = "生体認証でロック解除",
              subtitle = if (canUseBiometrics) "指紋・顔認証を使って素早く解除" else "この端末では生体認証を利用できません",
              checked = preferences.biometricEnabled,
              enabled = canUseBiometrics,
              onCheckedChange = onBiometricChange,
            )
          }

          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsSwitchRow(
            icon = Icons.Rounded.Screenshot,
            title = "スクリーンショットを許可",
            subtitle = if (preferences.allowScreenshots) {
              "画面の撮影・録画と履歴のプレビュー表示を許可中"
            } else {
              "オフ時は画面の撮影・録画をブロックし、履歴でも内容を隠します"
            },
            checked = preferences.allowScreenshots,
            onCheckedChange = onAllowScreenshotsChange,
          )
        }
      }

      // Backup & Export section
      item {
        SettingsCard(title = "バックアップとエクスポート") {
          // Read at click time so a screen left open past midnight still names files with today's date.
          fun dateTag() = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
          SettingsLinkRow(
            icon = Icons.Rounded.Backup,
            title = "バックアップを作成 (ZIP)",
            subtitle = "全記録・気分・アクティビティ・設定を安全に保存",
            onClick = {
              launchExportBackup("moodyou_backup_${dateTag()}.zip")
            },
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.EnhancedEncryption,
            title = "パスワード暗号化バックアップ (.moodyou.enc)",
            subtitle = "AES-256-GCM でパスワード保護したアーカイブを作成",
            onClick = { passphrasePurpose = PassphrasePurpose.EXPORT_ENCRYPTED },
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Restore,
            title = "バックアップから復元",
            subtitle = "ZIP / JSON / .moodyou.enc バックアップファイルを読み込み",
            onClick = {
              launchImportBackup(arrayOf("*/*"))
            },
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.FileUpload,
            title = "Daylio からインポート",
            subtitle = "CSV や .daylio バックアップから既存記録とマージ取り込み",
            onClick = onOpenDaylioImport,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.PictureAsPdf,
            title = "印刷用 PDF レポートを出力",
            subtitle = "サマリー・集計・写真付きA4レポートを保存・共有",
            onClick = onOpenPdfExport,
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Download,
            title = "CSV ファイルを保存",
            subtitle = "表計算ソフトで開ける UTF-8 CSV 形式で保存",
            onClick = {
              launchExportCsv("moodyou_entries_${dateTag()}.csv")
            },
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsLinkRow(
            icon = Icons.Rounded.Share,
            title = "CSV を他のアプリへ共有",
            subtitle = "システム共有シートでエクスポート",
            onClick = {
              scope.launch {
                try {
                  val (uri, _) = onShareCsv()
                  startExternalActivity(
                    buildShareChooserIntent(uri, "text/csv", "CSVを共有"),
                  )
                } catch (e: CancellationException) {
                  throw e
                } catch (e: Exception) {
                  onShowMessage("共有準備に失敗しました: ${e.message}")
                }
              }
            },
          )
        }
      }

      // Open SAF Auto-Backup section
      item {
        SettingsCard(title = "自動バックアップ (SAF / Nextcloud・Syncthing 連携)") {
          SettingsLinkRow(
            icon = Icons.Rounded.FolderOpen,
            title = if (preferences.autoBackupFolderUri.isNullOrBlank()) "バックアップ先フォルダを選択"
            else "バックアップ先フォルダを変更",
            subtitle = preferences.autoBackupFolderUri?.let { uri ->
              "設定済み (${uri.substringAfterLast('/').take(28)}) ・ 最新5世代を保持"
            } ?: "任意のローカル／Syncthing／Nextcloudフォルダを選択",
            onClick = {
              launchSafFolderPicker(null)
            },
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          Column(modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Icon(
                imageVector = Icons.Rounded.CloudSync,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(Modifier.width(14.dp))
              Text("自動実行スケジュール", style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
            }
            Spacer(Modifier.height(10.dp))
            SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
              AutoBackupFrequency.entries.forEachIndexed { idx, freq ->
                SegmentedButton(
                  selected = preferences.autoBackupFrequency == freq,
                  onClick = { onAutoBackupFrequencyChange(freq) },
                  shape = SegmentedButtonDefaults.itemShape(index = idx, count = AutoBackupFrequency.entries.size),
                ) {
                  Text(freq.displayName, maxLines = 1)
                }
              }
            }
          }
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          SettingsSwitchRow(
            icon = Icons.Rounded.EnhancedEncryption,
            title = "自動バックアップを AES 暗号化",
            subtitle = "パスフレーズは Android Keystore で端末内に保護",
            checked = preferences.autoBackupEncryptEnabled,
            enabled = !autoBackupEncryption.isUpdating,
            onCheckedChange = { wantEnable ->
              if (wantEnable) {
                passphrasePurpose = PassphrasePurpose.AUTO_BACKUP_ENCRYPT
              } else {
                autoBackupEncryption.onChange(false, null)
              }
            },
          )
          HorizontalDivider(modifier = Modifier.padding(horizontal = 16.dp))
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(horizontal = 16.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            val statusLine = buildString {
              append(preferences.lastAutoBackupStatus ?: "未実行")
              preferences.lastAutoBackupUtc?.let { ts ->
                val fmt = DateTimeFormatter.ofPattern("MM/dd HH:mm")
                  .withZone(ZoneId.systemDefault())
                append(" (${fmt.format(Instant.ofEpochMilli(ts))})")
              }
            }
            Text(
              text = "最終ステータス: $statusLine",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OutlinedButton(
              onClick = {
                isRunningSafNow = true
                scope.launch {
                  val res = onRunSafBackupNow()
                  onShowMessage(res.message)
                  isRunningSafNow = false
                }
              },
              enabled = !isRunningSafNow && !preferences.autoBackupFolderUri.isNullOrBlank(),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Text(if (isRunningSafNow) "保存中…" else "今すぐ SAF フォルダへ保存")
            }
          }
        }
      }

      // About OSS MoodYou
      item {
        SettingsCard(title = "アプリについて") {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(16.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.Info,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.primary,
            )
            Spacer(Modifier.width(14.dp))
            Column {
              Text(
                text = "Mood You (v${BuildConfig.VERSION_NAME})",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "完全ローカル保存・INTERNET権限なし・広告なし・オープンソース",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }
    }
  }

  if (showPaletteDialog) {
    AlertDialog(
      onDismissRequest = { showPaletteDialog = false },
      title = { Text("カラーパレットを選択") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          MoodPaletteId.entries.forEachIndexed { idx, paletteId ->
            val p = moodPaletteFor(paletteId, preferences.customPaletteHexes)
            val selected = preferences.paletteId == paletteId
            Surface(
              onClick = {
                onPaletteChange(paletteId)
                showPaletteDialog = false
              },
              shape = groupedCardShape(
                index = idx,
                count = MoodPaletteId.entries.size,
                outerRadius = 16.dp,
                innerRadius = 6.dp,
              ),
              color = if (selected) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.surfaceContainerLow,
              modifier = Modifier
                .fillMaxWidth()
                .springPressScale(),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = 14.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = paletteId.displayName,
                  style = MaterialTheme.typography.bodyMedium,
                  fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier
                    .weight(1f)
                    .padding(end = 8.dp),
                )
                Row(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
                  listOf(p.level5, p.level4, p.level3, p.level2, p.level1).forEach { col ->
                    Box(
                      modifier = Modifier
                        .size(14.dp)
                        .clip(CircleShape)
                        .background(col),
                    )
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(onClick = { showPaletteDialog = false }) { Text("閉じる") }
      },
    )
  }

  if (showCustomPaletteEditor) {
    var draftHexes by remember(preferences.customPaletteHexes) {
      mutableStateOf(preferences.customPaletteHexes)
    }
    val tierTitles = listOf("Lv.5 最高", "Lv.4 良い", "Lv.3 普通", "Lv.2 悪い", "Lv.1 最悪")
    val swatchOptions = CUSTOM_PALETTE_SWATCHES
    AlertDialog(
      onDismissRequest = { showCustomPaletteEditor = false },
      title = { Text("カスタム配色を設定") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
          tierTitles.forEachIndexed { tierIdx, label ->
            val currentHex = draftHexes.getOrElse(tierIdx) { swatchOptions[tierIdx].hex }
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                  modifier = Modifier
                    .size(16.dp)
                    .clip(CircleShape)
                    .background(Color(currentHex)),
                )
                Spacer(Modifier.width(8.dp))
                Text(label, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
              }
              FlowRow(
                modifier = Modifier.selectableGroup(),
                horizontalArrangement = Arrangement.spacedBy(4.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
              ) {
                swatchOptions.forEach { (hex, colorName) ->
                  val picked = hex == currentHex
                  Box(
                    contentAlignment = Alignment.Center,
                    modifier = Modifier
                      .size(48.dp)
                      .semantics { contentDescription = "$label: $colorName" }
                      .selectable(selected = picked, role = Role.RadioButton) {
                        draftHexes = draftHexes.toMutableList().apply {
                          if (tierIdx < size) set(tierIdx, hex)
                        }
                      },
                  ) {
                    Box(
                      modifier = Modifier
                        .size(if (picked) 30.dp else 24.dp)
                        .clip(CircleShape)
                        .background(Color(hex))
                        .then(
                          if (picked) {
                            Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, CircleShape)
                          } else {
                            Modifier
                          },
                        ),
                    )
                  }
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            onSaveCustomPaletteHexes(draftHexes)
            onPaletteChange(MoodPaletteId.CUSTOM)
            showCustomPaletteEditor = false
          },
        ) { Text("保存して適用") }
      },
      dismissButton = {
        TextButton(onClick = { showCustomPaletteEditor = false }) { Text("キャンセル") }
      },
    )
  }

  if (pinStage != PinSetupStage.NONE) {
    PinSetupDialog(
      dialogState = PinSetupDialogState(stage = pinStage, pendingNewPin = pendingNewPin),
      onDialogStateChange = { updated ->
        pinStage = updated.stage
        pendingNewPin = updated.pendingNewPin
      },
      bindings = pinBindings,
      onShowMessage = onShowMessage,
    )
  }

  if (passphrasePurpose != PassphrasePurpose.NONE) {
    PassphraseDialog(
      purpose = passphrasePurpose,
      isUpdatingAutoBackupEncryption = autoBackupEncryption.isUpdating,
      onDismiss = {
        passphrasePurpose = PassphrasePurpose.NONE
        pendingRestoreUri = null
      },
      onConfirm = { purpose, secret ->
        val restoreUri = pendingRestoreUri
        passphrasePurpose = PassphrasePurpose.NONE
        pendingRestoreUri = null
        when (purpose) {
          PassphrasePurpose.EXPORT_ENCRYPTED -> {
            val dateTag = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
            pendingExportPassphrase = secret
            launchExportEncrypted("moodyou_backup_$dateTag.moodyou.enc")
          }
          PassphrasePurpose.AUTO_BACKUP_ENCRYPT -> {
            autoBackupEncryption.onChange(true, secret.toCharArray())
          }
          PassphrasePurpose.RESTORE_ENCRYPTED -> {
            if (restoreUri != null) {
              scope.launch {
                val passChars = secret.toCharArray()
                try {
                  val summary = onImportBackupUri(restoreUri, passChars)
                  onShowMessage(formatRestoreSuccessMessage(summary, encrypted = true))
                } catch (e: CancellationException) {
                  throw e
                } catch (e: Exception) {
                  onShowMessage("復元に失敗しました: ${e.message}")
                } finally {
                  passChars.fill('\u0000')
                }
              }
            }
          }
          PassphrasePurpose.NONE -> Unit
        }
      },
    )
  }
}

@Composable
private fun PassphraseDialog(
  purpose: PassphrasePurpose,
  isUpdatingAutoBackupEncryption: Boolean,
  onDismiss: () -> Unit,
  onConfirm: (PassphrasePurpose, String) -> Unit,
) {
  var passphrase by remember(purpose) { mutableStateOf("") }
  val isRestore = purpose == PassphrasePurpose.RESTORE_ENCRYPTED
  fun closeWithReset() {
    passphrase = ""
    onDismiss()
  }
  AlertDialog(
    onDismissRequest = ::closeWithReset,
    properties = DialogProperties(securePolicy = SecureFlagPolicy.SecureOn),
    title = {
      Text(
        when (purpose) {
          PassphrasePurpose.EXPORT_ENCRYPTED -> "暗号化バックアップのパスフレーズ"
          PassphrasePurpose.AUTO_BACKUP_ENCRYPT -> "自動暗号化パスフレーズを設定"
          PassphrasePurpose.RESTORE_ENCRYPTED -> "復号パスフレーズを入力"
          PassphrasePurpose.NONE -> ""
        },
      )
    },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
          text = if (isRestore) {
            "暗号化バックアップ (.moodyou.enc) を復号するためのパスフレーズを入力してください。"
          } else {
            "復元時に必要なパスフレーズ（${PassphrasePolicy.MIN_SETUP_LENGTH}文字以上）を入力してください。忘れると復号できません。"
          },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = passphrase,
          onValueChange = { passphrase = it },
          label = { Text("パスフレーズ") },
          supportingText = if (
            !isRestore && passphrase.isNotEmpty() && !PassphrasePolicy.isAcceptableForSetup(passphrase)
          ) {
            { Text("${PassphrasePolicy.MIN_SETUP_LENGTH}文字以上で入力してください（空白のみは不可）") }
          } else {
            null
          },
          visualTransformation = PasswordVisualTransformation(),
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      Button(
        onClick = {
          val secret = passphrase
          closeWithReset()
          onConfirm(purpose, secret)
        },
        enabled = isPassphraseDialogConfirmEnabled(
          purpose = purpose,
          passphrase = passphrase,
          isUpdatingAutoBackupEncryption = isUpdatingAutoBackupEncryption,
        ),
      ) {
        Text(if (isRestore) "復号して復元" else "決定")
      }
    },
    dismissButton = {
      TextButton(onClick = ::closeWithReset) { Text("キャンセル") }
    },
  )
}

@Immutable
private data class PinSetupDialogState(
  val stage: PinSetupStage = PinSetupStage.NONE,
  val pendingNewPin: String = "",
)

@Composable
private fun PinSetupDialog(
  dialogState: PinSetupDialogState,
  onDialogStateChange: (PinSetupDialogState) -> Unit,
  bindings: PinSettingsBindings,
  onShowMessage: (String) -> Unit,
) {
  val reset = { onDialogStateChange(PinSetupDialogState()) }
  Dialog(
    onDismissRequest = reset,
    properties = DialogProperties(
      usePlatformDefaultWidth = false,
      decorFitsSystemWindows = false,
      securePolicy = SecureFlagPolicy.SecureOn,
    ),
  ) {
    when (dialogState.stage) {
      PinSetupStage.NONE -> Unit
      PinSetupStage.VERIFY_FOR_REMOVE -> {
        val lockoutDeadlineElapsedMs by bindings.pinLockoutDeadlineFlow.collectAsStateWithLifecycle()
        PinLockScreen(
          title = "現在のPINを入力",
          subtitle = "PINロックを解除するために現在の4桁を入力してください",
          lockoutDeadlineElapsedMs = lockoutDeadlineElapsedMs,
          actions = PinLockActions(
            onPinEntered = { candidate ->
              when (val outcome = bindings.onVerifyAndClearPin(candidate)) {
                PinRemovalResult.Removed -> {
                  reset()
                  onShowMessage("PINロックをオフにしました")
                  PinEntryOutcome.Accepted
                }
                PinRemovalResult.AlreadyOff -> {
                  reset()
                  onShowMessage("PINロックはすでにオフです")
                  PinEntryOutcome.Accepted
                }
                PinRemovalResult.SaveFailed -> PinEntryOutcome.Rejected("PINの解除を保存できませんでした")
                is PinRemovalResult.VerificationFailed -> outcome.result.toPinEntryOutcome()
              }
            },
            onCancel = reset,
          ),
        )
      }
      PinSetupStage.ENTER_NEW -> {
        PinLockScreen(
          title = "新しいPINを設定",
          subtitle = "4桁の数字を入力してください",
          actions = PinLockActions(
            onPinEntered = { entered ->
              onDialogStateChange(PinSetupDialogState(PinSetupStage.CONFIRM_NEW, entered))
              PinEntryOutcome.Accepted
            },
            onCancel = reset,
          ),
        )
      }
      PinSetupStage.CONFIRM_NEW -> {
        PinLockScreen(
          title = "PINを再入力して確認",
          subtitle = "もう一度同じ4桁を入力してください",
          actions = PinLockActions(
            onPinEntered = { confirmed ->
              if (confirmed != dialogState.pendingNewPin) {
                PinEntryOutcome.Rejected("PINが一致しません")
              } else {
                bindings.onSetPin(confirmed).fold(
                  onSuccess = {
                    reset()
                    onShowMessage("PINロックを有効にしました")
                    PinEntryOutcome.Accepted
                  },
                  onFailure = { PinEntryOutcome.Rejected("PINを保存できませんでした") },
                )
              }
            },
            onCancel = reset,
          ),
        )
      }
    }
  }
}

private fun formatRestoreSuccessMessage(
  summary: BackupImportSummary,
  encrypted: Boolean,
): String {
  val base = if (encrypted) {
    "暗号化バックアップから復元しました（記録 ${summary.entryCount}件）"
  } else {
    "復元完了：記録 ${summary.entryCount}件 / 気分 ${summary.moodCount}件"
  }
  val details = buildList {
    if (summary.skippedMediaCount > 0) add("不正パスのメディア ${summary.skippedMediaCount}件は除外")
    if (!summary.preferencesRestored) add("一部設定の復元に失敗")
  }
  return if (details.isEmpty()) base else "$base（${details.joinToString("・")}）"
}

@Composable
private fun SettingsCard(
  title: String,
  content: @Composable () -> Unit,
) {
  Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
    Text(
      text = title,
      style = MaterialTheme.typography.labelLarge,
      fontWeight = FontWeight.Bold,
      color = MaterialTheme.colorScheme.primary,
      modifier = Modifier.padding(horizontal = 8.dp),
    )
    Surface(
      shape = RoundedCornerShape(28.dp),
      color = MaterialTheme.colorScheme.surfaceContainerLowest,
      tonalElevation = 1.dp,
    ) {
      Column(modifier = Modifier.fillMaxWidth()) {
        content()
      }
    }
  }
}

@Composable
private fun SettingsLinkRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  onClick: () -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .clickable(onClick = onClick)
      .padding(horizontal = 16.dp, vertical = 14.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(imageVector = icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
    Spacer(Modifier.width(14.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Icon(
      imageVector = Icons.Rounded.ChevronRight,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun SettingsSwitchRow(
  icon: ImageVector,
  title: String,
  subtitle: String,
  checked: Boolean,
  enabled: Boolean = true,
  onCheckedChange: (Boolean) -> Unit,
) {
  // One toggleable row (the switch itself is not clickable) so TalkBack reads a single control.
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .toggleable(value = checked, enabled = enabled, role = Role.Switch, onValueChange = onCheckedChange)
      .padding(horizontal = 16.dp, vertical = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = null,
      tint = if (enabled) MaterialTheme.colorScheme.primary
      else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.width(14.dp))
    Column(modifier = Modifier.weight(1f)) {
      Text(text = title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
      Text(
        text = subtitle,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
    Switch(
      checked = checked,
      enabled = enabled,
      onCheckedChange = null,
    )
  }
}

/** A custom-palette color choice; [name] lets screen readers tell the swatches apart. */
private data class PaletteSwatch(val hex: Long, val name: String)

private val CUSTOM_PALETTE_SWATCHES = listOf(
  PaletteSwatch(0xFF00B894L, "エメラルド"),
  PaletteSwatch(0xFF2EC4B6L, "ターコイズ"),
  PaletteSwatch(0xFF6CC24AL, "グリーン"),
  PaletteSwatch(0xFFF7B801L, "イエロー"),
  PaletteSwatch(0xFFFF6B35L, "オレンジ"),
  PaletteSwatch(0xFFEE5253L, "レッド"),
  PaletteSwatch(0xFFEC407AL, "ピンク"),
  PaletteSwatch(0xFF7E57C2L, "パープル"),
  PaletteSwatch(0xFF3F9BF2L, "ブルー"),
  PaletteSwatch(0xFF5C6BC0L, "インディゴ"),
  PaletteSwatch(0xFFFF9F43L, "アプリコット"),
  PaletteSwatch(0xFF546E7AL, "スレート"),
)

private fun formatBackupExportMessage(prefix: String, result: BackupExportResult): String = buildString {
  append("$prefix（記録 ${result.entryCount}件")
  if (result.skippedMediaCount > 0) {
    append("・見つからない画像等 ${result.skippedMediaCount}件をスキップ")
  }
  append("）")
  if (result.exceedsLocalRestoreLimit) {
    append(" ※データが大きいため、低メモリ端末では復元できない場合があります")
  }
}
