package io.github.haukist.moodyou.ui.screens.manage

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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.ScalePreset
import io.github.haukist.moodyou.data.local.entity.ScalePresets
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditScalesScreen(
  scales: List<ScaleEntity>,
  onAddPreset: (ScalePreset) -> Unit,
  onAddCustom: (name: String, iconKey: String, scaleType: String, labels: List<String>) -> Unit,
  onSetArchived: (Long, Boolean) -> Unit,
  onBack: () -> Unit,
) {
  var showCreateDialog by remember { mutableStateOf(false) }
  val existingNames = remember(scales) { scales.map { it.name }.toSet() }
  val availablePresets = remember(existingNames) {
    ScalePresets.all.filter { it.name !in existingNames }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("尺度 (Scales) を編集", fontWeight = FontWeight.Bold) },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { showCreateDialog = true },
        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        text = { Text("カスタム尺度を追加") },
        modifier = Modifier.springPressScale(),
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item(key = "active_scales_group") {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(modifier = Modifier.padding(12.dp)) {
            Text(
              text = "登録済みの尺度",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            if (scales.isEmpty()) {
              Text(
                text = "まだ尺度がありません。下のプリセットや＋ボタンから追加できます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(4.dp),
              )
            } else {
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                scales.forEachIndexed { idx, scale ->
                  Surface(
                    shape = groupedCardShape(
                      index = idx,
                      count = scales.size,
                      outerRadius = 16.dp,
                      innerRadius = 6.dp,
                    ),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                  ) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Icon(
                        imageVector = ActivityIconCatalog.resolve(scale.iconKey),
                        contentDescription = null,
                        tint = if (scale.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
                        else MaterialTheme.colorScheme.primary,
                      )
                      Spacer(Modifier.width(12.dp))
                      Column(modifier = Modifier.weight(1f)) {
                        Text(
                          text = scale.name,
                          style = MaterialTheme.typography.bodyLarge,
                          fontWeight = FontWeight.SemiBold,
                          color = if (scale.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
                          else MaterialTheme.colorScheme.onSurface,
                        )
                        val typeLabel = if (scale.scaleType == ScaleEntity.TYPE_NUMBER_10) {
                          "数値 1〜10"
                        } else {
                          scale.parsedLabels().joinToString(" / ")
                        }
                        Text(
                          text = if (scale.isArchived) "アーカイブ済み・$typeLabel" else typeLabel,
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      IconButton(onClick = { onSetArchived(scale.id, !scale.isArchived) }) {
                        Icon(
                          imageVector = if (scale.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                          contentDescription = if (scale.isArchived) "復元" else "アーカイブ",
                        )
                      }
                    }
                  }
                }
              }
            }
          }
        }
      }

      if (availablePresets.isNotEmpty()) {
        item(key = "preset_scales_group") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(modifier = Modifier.padding(12.dp)) {
              Text(
                text = "プリセットから追加",
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(horizontal = 4.dp),
              )
              Spacer(Modifier.height(8.dp))
              Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                availablePresets.forEachIndexed { idx, preset ->
                  Surface(
                    onClick = { onAddPreset(preset) },
                    shape = groupedCardShape(
                      index = idx,
                      count = availablePresets.size,
                      outerRadius = 16.dp,
                      innerRadius = 6.dp,
                    ),
                    color = MaterialTheme.colorScheme.surfaceContainerLowest,
                  ) {
                    Row(
                      modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 12.dp, vertical = 10.dp),
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Icon(
                        imageVector = ActivityIconCatalog.resolve(preset.iconKey),
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary,
                      )
                      Spacer(Modifier.width(12.dp))
                      Column(modifier = Modifier.weight(1f)) {
                        Text(preset.name, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.Medium)
                        Text(
                          text = if (preset.scaleType == ScaleEntity.TYPE_NUMBER_10) "数値 1〜10"
                          else preset.labels.joinToString(" / "),
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                      Spacer(Modifier.width(12.dp))
                      Text(
                        text = "追加",
                        style = MaterialTheme.typography.labelLarge,
                        color = MaterialTheme.colorScheme.primary,
                        fontWeight = FontWeight.Bold,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }
    }
  }

  if (showCreateDialog) {
    var name by remember { mutableStateOf("") }
    var iconKey by remember { mutableStateOf("star") }
    var scaleType by remember { mutableStateOf(ScaleEntity.TYPE_TEXT_5) }
    var label1 by remember { mutableStateOf("最低") }
    var label5 by remember { mutableStateOf("最高") }

    AlertDialog(
      onDismissRequest = { showCreateDialog = false },
      title = { Text("カスタム尺度を作成") },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
          OutlinedTextField(
            value = name,
            onValueChange = { name = it },
            label = { Text("尺度名（例: カフェイン、モチベーション）") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth(),
          )
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
              selected = scaleType == ScaleEntity.TYPE_TEXT_5,
              onClick = { scaleType = ScaleEntity.TYPE_TEXT_5 },
              shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            ) { Text("5段階テキスト") }
            SegmentedButton(
              selected = scaleType == ScaleEntity.TYPE_NUMBER_10,
              onClick = { scaleType = ScaleEntity.TYPE_NUMBER_10 },
              shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            ) { Text("1〜10数値") }
          }
          if (scaleType == ScaleEntity.TYPE_TEXT_5) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
              OutlinedTextField(
                value = label1,
                onValueChange = { label1 = it },
                label = { Text("1 (低い)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              OutlinedTextField(
                value = label5,
                onValueChange = { label5 = it },
                label = { Text("5 (高い)") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
            }
          }
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp),
          ) {
            ActivityIconCatalog.options.take(12).forEach { opt ->
              val picked = opt.key == iconKey
              Surface(
                shape = CircleShape,
                color = if (picked) MaterialTheme.colorScheme.primaryContainer
                else MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier
                  .size(36.dp)
                  .clickable { iconKey = opt.key },
              ) {
                Box(contentAlignment = Alignment.Center) {
                  Icon(
                    imageVector = opt.icon,
                    contentDescription = opt.label,
                    tint = if (picked) MaterialTheme.colorScheme.onPrimaryContainer
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                  )
                }
              }
            }
          }
        }
      },
      confirmButton = {
        TextButton(
          enabled = name.isNotBlank(),
          onClick = {
            val labels = if (scaleType == ScaleEntity.TYPE_NUMBER_10) {
              emptyList()
            } else {
              listOf(
                label1.ifBlank { "最低" },
                "やや低め",
                "ふつう",
                "やや高め",
                label5.ifBlank { "最高" },
              )
            }
            onAddCustom(name.trim(), iconKey, scaleType, labels)
            showCreateDialog = false
          },
        ) { Text("作成") }
      },
      dismissButton = {
        TextButton(onClick = { showCreateDialog = false }) { Text("キャンセル") }
      },
    )
  }
}
