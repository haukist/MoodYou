package io.github.haukist.moodyou.ui.screens.export

import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.export.PdfExportOptions
import io.github.haukist.moodyou.data.export.PdfExporter
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.ui.components.buildShareChooserIntent
import io.github.haukist.moodyou.ui.components.rememberExternalActivityStarter
import io.github.haukist.moodyou.ui.components.rememberExternalFlowLauncher
import io.github.haukist.moodyou.ui.components.rememberToday
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.YearMonth
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

private enum class PdfDatePreset(val label: String) {
  THIS_MONTH("今月"),
  LAST_MONTH("先月"),
  THIS_YEAR("今年"),
  ALL("全期間"),
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PdfExportScreen(
  allEntries: List<EntryWithDetails>,
  initialStartDate: LocalDate,
  initialEndDate: LocalDate,
  initialPeriodLabel: String,
  onExportPdf: suspend (android.net.Uri, PdfExportOptions) -> Int,
  onPreparePdfShare: suspend (PdfExportOptions) -> Pair<android.net.Uri, Int>,
  onShowMessage: (String) -> Unit,
  onBack: () -> Unit,
) {
  val scope = rememberCoroutineScope()
  val today = rememberToday()
  val startExternalActivity = rememberExternalActivityStarter(
    actionLabel = "共有アプリ",
    onLaunchError = onShowMessage,
  )

  var startDate by remember(initialStartDate) { mutableStateOf(initialStartDate) }
  var endDate by remember(initialEndDate) { mutableStateOf(initialEndDate) }
  var periodLabel by remember(initialPeriodLabel) { mutableStateOf(initialPeriodLabel) }
  var includeSummary by remember { mutableStateOf(true) }
  var includeCounts by remember { mutableStateOf(true) }
  var includePhotos by remember { mutableStateOf(true) }
  var includeVoiceInfo by remember { mutableStateOf(true) }
  var pickingStart by remember { mutableStateOf(false) }
  var pickingEnd by remember { mutableStateOf(false) }
  var isBusy by remember { mutableStateOf(false) }

  val currentOptions = remember(startDate, endDate, periodLabel, includeSummary, includeCounts, includePhotos, includeVoiceInfo) {
    val safeStart = if (startDate.isAfter(endDate)) endDate else startDate
    val safeEnd = if (endDate.isBefore(startDate)) startDate else endDate
    PdfExportOptions(
      startDate = safeStart,
      endDate = safeEnd,
      periodLabel = periodLabel,
      includeSummaryPage = includeSummary,
      includeCountsSection = includeCounts,
      includePhotos = includePhotos,
      includeVoiceMemoInfo = includeVoiceInfo,
    )
  }

  val previewMatches = remember(allEntries, currentOptions) {
    PdfExporter.filterEntriesForOptions(allEntries, currentOptions)
  }

  val launchCreatePdf = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.CreateDocument("application/pdf"),
    actionLabel = "保存画面",
    onLaunchError = onShowMessage,
  ) { uri ->
    if (uri != null) {
      isBusy = true
      scope.launch {
        try {
          val count = onExportPdf(uri, currentOptions)
          onShowMessage("PDFレポートを保存しました（記録 ${count}件）")
        } catch (e: CancellationException) {
          throw e
        } catch (err: Exception) {
          onShowMessage("PDF生成に失敗しました: ${err.message}")
        } finally {
          isBusy = false
        }
      }
    }
  }

  val dateFmt = DateTimeFormatter.ofPattern("yyyy/MM/dd", Locale.JAPAN)

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("印刷用 PDF レポート", fontWeight = FontWeight.Bold) },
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
      item(key = "pdf_period_card") {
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
            Text("出力期間", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(8.dp),
              verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
              PdfDatePreset.entries.forEach { preset ->
                FilterChip(
                  selected = periodLabel == preset.label,
                  onClick = {
                    val ym = YearMonth.now()
                    when (preset) {
                      PdfDatePreset.THIS_MONTH -> {
                        startDate = ym.atDay(1)
                        endDate = ym.atEndOfMonth()
                      }
                      PdfDatePreset.LAST_MONTH -> {
                        val last = ym.minusMonths(1)
                        startDate = last.atDay(1)
                        endDate = last.atEndOfMonth()
                      }
                      PdfDatePreset.THIS_YEAR -> {
                        startDate = LocalDate.of(today.year, 1, 1)
                        endDate = LocalDate.of(today.year, 12, 31)
                      }
                      PdfDatePreset.ALL -> {
                        startDate = LocalDate.of(2000, 1, 1)
                        endDate = today
                      }
                    }
                    periodLabel = preset.label
                  },
                  label = { Text(preset.label, maxLines = 1) },
                )
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
              OutlinedButton(
                onClick = { pickingStart = true },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Rounded.CalendarToday, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(startDate.format(dateFmt), maxLines = 1)
              }
              OutlinedButton(
                onClick = { pickingEnd = true },
                modifier = Modifier.weight(1f),
              ) {
                Icon(Icons.Rounded.CalendarToday, contentDescription = null)
                Spacer(Modifier.width(6.dp))
                Text(endDate.format(dateFmt), maxLines = 1)
              }
            }
          }
        }
      }

      item(key = "pdf_options_card") {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            Text("含めるセクション", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            PdfToggleRow("1ページ目の期間サマリー", includeSummary) { includeSummary = it }
            PdfToggleRow("気分・活動・尺度のカウント集計", includeCounts) { includeCounts = it }
            PdfToggleRow("添付写真のサムネイル", includePhotos) { includePhotos = it }
            PdfToggleRow("音声メモの録音情報を記載", includeVoiceInfo) { includeVoiceInfo = it }
          }
        }
      }

      item(key = "pdf_preview_summary") {
        Surface(
          shape = RoundedCornerShape(24.dp),
          color = MaterialTheme.colorScheme.primaryContainer,
        ) {
          Row(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(
              imageVector = Icons.Rounded.PictureAsPdf,
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
            Spacer(Modifier.width(12.dp))
            Column {
              val photoCount = previewMatches.sumOf { it.photos.size }
              Text(
                text = "対象記録: ${previewMatches.size}件（写真 ${photoCount}枚）",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
              )
              Text(
                text = "A4縦フォーマットでページ番号付きブックを生成します",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.85f),
              )
            }
          }
        }
      }

      item(key = "pdf_actions") {
        Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
          val fileStamp = today.format(DateTimeFormatter.BASIC_ISO_DATE)
          Button(
            onClick = {
              launchCreatePdf("moodyou_report_$fileStamp.pdf")
            },
            enabled = !isBusy,
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp),
          ) {
            Icon(Icons.Rounded.Download, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("PDF ファイルを保存")
          }
          OutlinedButton(
            onClick = {
              isBusy = true
              scope.launch {
                try {
                  val (uri, _) = onPreparePdfShare(currentOptions)
                  startExternalActivity(
                    buildShareChooserIntent(uri, "application/pdf", "PDFレポートを共有・印刷"),
                  )
                } catch (e: CancellationException) {
                  throw e
                } catch (e: Exception) {
                  onShowMessage("共有準備に失敗しました: ${e.message}")
                } finally {
                  isBusy = false
                }
              }
            },
            enabled = !isBusy,
            modifier = Modifier
              .fillMaxWidth()
              .height(52.dp),
          ) {
            Icon(Icons.Rounded.Share, contentDescription = null)
            Spacer(Modifier.width(8.dp))
            Text("PDF を共有・印刷")
          }
        }
      }
    }
  }

  if (pickingStart) {
    val state = rememberDatePickerState(
      initialSelectedDateMillis = startDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
      onDismissRequest = { pickingStart = false },
      confirmButton = {
        TextButton(
          onClick = {
            state.selectedDateMillis?.let {
              startDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
              periodLabel = "カスタム期間"
            }
            pickingStart = false
          }
        ) { Text("決定") }
      },
      dismissButton = {
        TextButton(onClick = { pickingStart = false }) { Text("キャンセル") }
      },
    ) { DatePicker(state = state) }
  }

  if (pickingEnd) {
    val state = rememberDatePickerState(
      initialSelectedDateMillis = endDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
      onDismissRequest = { pickingEnd = false },
      confirmButton = {
        TextButton(
          onClick = {
            state.selectedDateMillis?.let {
              endDate = Instant.ofEpochMilli(it).atZone(ZoneOffset.UTC).toLocalDate()
              periodLabel = "カスタム期間"
            }
            pickingEnd = false
          }
        ) { Text("決定") }
      },
      dismissButton = {
        TextButton(onClick = { pickingEnd = false }) { Text("キャンセル") }
      },
    ) { DatePicker(state = state) }
  }
}

@Composable
private fun PdfToggleRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier
      .fillMaxWidth()
      // The switch has no click handler, so it no longer enforces the 48dp minimum itself.
      .heightIn(min = 48.dp)
      .toggleable(value = checked, role = Role.Switch, onValueChange = onCheckedChange)
      .padding(vertical = 4.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = null)
  }
}
