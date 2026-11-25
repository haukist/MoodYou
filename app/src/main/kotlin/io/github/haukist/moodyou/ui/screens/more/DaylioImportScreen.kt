package io.github.haukist.moodyou.ui.screens.more

import android.net.Uri
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.importer.DaylioImportPreview
import io.github.haukist.moodyou.data.importer.DaylioImportResult
import io.github.haukist.moodyou.ui.components.rememberExternalFlowLauncher
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun DaylioImportScreen(
  preview: DaylioImportPreview?,
  isImporting: Boolean,
  onPreviewImport: suspend (Uri) -> DaylioImportPreview,
  onClearPreview: () -> Unit,
  onExecuteMergeImport: suspend (DaylioImportPreview) -> DaylioImportResult,
  onShowMessage: (String) -> Unit,
  onBack: () -> Unit,
) {
  val scope = rememberCoroutineScope()

  var selectedFileName by rememberSaveable { mutableStateOf<String?>(null) }
  var result by remember { mutableStateOf<DaylioImportResult?>(null) }
  var isBusy by remember { mutableStateOf(false) }
  val busyOrImporting = isBusy || isImporting

  LaunchedEffect(preview, busyOrImporting) {
    if (preview == null && !busyOrImporting) {
      selectedFileName = null
    }
  }

  val launchFilePicker = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.OpenDocument(),
    actionLabel = "ファイル選択画面",
    onLaunchError = onShowMessage,
  ) { uri ->
    if (uri != null) {
      isBusy = true
      result = null
      onClearPreview()
      scope.launch {
        try {
          selectedFileName = uri.lastPathSegment
          onPreviewImport(uri)
        } catch (e: CancellationException) {
          throw e
        } catch (err: Exception) {
          onShowMessage("ファイル解析に失敗しました: ${err.message}")
        } finally {
          isBusy = false
        }
      }
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("Daylio からインポート", fontWeight = FontWeight.Bold) },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item(key = "daylio_intro") {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
          ) {
            Text(
              text = "Daylio CSV / .daylio バックアップを取り込む",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = "既存の Mood You の記録は削除せず、重複する日時・内容の記録をスキップして安全にマージします。",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            FilledTonalButton(
              onClick = { launchFilePicker(arrayOf("*/*")) },
              enabled = !busyOrImporting,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Icon(Icons.Rounded.FileUpload, contentDescription = null)
              Spacer(Modifier.width(8.dp))
              Text(selectedFileName?.let { "別のファイルを選択 ($it)" } ?: "CSV または .daylio ファイルを選択")
            }
          }
        }
      }

      preview?.let { p ->
        item(key = "daylio_preview") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Text("プレビュー結果: ${p.format.displayName}", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              Text("解析した総記録数: ${p.totalParsedEntries}件", style = MaterialTheme.typography.bodyMedium)
              Text(
                text = "新規取り込み対象: ${p.newEntriesCount}件",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
              )
              Text("重複スキップ: ${p.duplicateSkippedCount}件", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              if (p.photoCount > 0) {
                Text("添付写真: ${p.photoCount}枚", style = MaterialTheme.typography.bodySmall)
              }
              if (p.newMoodNames.isNotEmpty()) {
                Text("新規作成される気分: ${p.newMoodNames.joinToString(", ")}", style = MaterialTheme.typography.bodySmall)
              }
              if (p.newActivityNames.isNotEmpty()) {
                Text(
                  text = "新規作成されるアクティビティ (${p.newActivityNames.size}件): ${p.newActivityNames.take(8).joinToString(", ")}",
                  style = MaterialTheme.typography.bodySmall,
                )
              }
              if (p.warnings.isNotEmpty()) {
                p.warnings.forEach { warn ->
                  Text("注意: $warn", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                }
              }

              Spacer(Modifier.height(6.dp))
              Button(
                onClick = {
                  isBusy = true
                  scope.launch {
                    try {
                      val res = onExecuteMergeImport(p)
                      result = res
                      val suffix = if (res.missingPhotos > 0) "（写真 ${res.missingPhotos}枚を読み込めませんでした）" else ""
                      onShowMessage("取り込み完了：${res.importedEntries}件を追加しました$suffix")
                    } catch (e: CancellationException) {
                      throw e
                    } catch (err: Exception) {
                      onShowMessage("取り込み失敗: ${err.message}")
                    } finally {
                      isBusy = false
                    }
                  }
                },
                enabled = !busyOrImporting && p.newEntriesCount > 0,
                modifier = Modifier
                  .fillMaxWidth()
                  .height(50.dp),
              ) {
                Text(if (p.newEntriesCount > 0) "${p.newEntriesCount}件をマージして取り込む" else "新規取り込み対象がありません")
              }
            }
          }
        }
      }

      result?.let { res ->
        item(key = "daylio_result") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.primaryContainer,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Icon(
                imageVector = Icons.Rounded.CheckCircle,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              Spacer(Modifier.width(12.dp))
              Column {
                Text(
                  text = "インポートが完了しました",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
                val missingText = if (res.missingPhotos > 0) " / 写真欠落 ${res.missingPhotos}" else ""
                Text(
                  text = "記録 +${res.importedEntries}件 / 重複スキップ ${res.skippedDuplicates}件 / 新規気分 +${res.createdMoods} / 新規活動 +${res.createdActivities} / 写真 +${res.importedPhotos}$missingText",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
            }
          }
        }
      }
    }
  }
}
