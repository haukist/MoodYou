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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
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
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.ScalePreset
import io.github.haukist.moodyou.data.local.entity.ScalePresets
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.ReorderableColumn
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale

/** Labels a new custom 5-step text scale starts with. */
private val NEW_TEXT_5_LABELS = listOf("最低", "やや低め", "ふつう", "やや高め", "最高")

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditScalesScreen(
  scales: List<ScaleEntity>,
  onAddPreset: (ScalePreset) -> Unit,
  onAddCustom: (name: String, iconKey: String, scaleType: String, labels: List<String>) -> Unit,
  onSetArchived: (Long, Boolean) -> Unit,
  onUpdate: (scale: ScaleEntity, name: String, iconKey: String, labels: List<String>) -> Unit,
  onReorder: (List<Long>) -> Unit,
  onDelete: (Long) -> Unit,
  countEntriesUsingScale: suspend (Long) -> Int,
  onBack: () -> Unit,
) {
  val latestCountEntriesUsingScale by rememberUpdatedState(countEntriesUsingScale)
  var showCreateDialog by remember { mutableStateOf(false) }
  var editingScale by remember { mutableStateOf<ScaleEntity?>(null) }
  var deletingScale by remember { mutableStateOf<ScaleEntity?>(null) }
  val existingNames = remember(scales) { scales.map { it.name }.toSet() }
  val availablePresets = remember(existingNames) {
    ScalePresets.all.filter { it.name !in existingNames }
  }
  // Archived scales are kept together below the active ones; each part reorders on its own.
  val (active, archived) = remember(scales) { scales.partition { !it.isArchived } }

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
            }
            ScaleReorderList(
              scales = active,
              onReorder = { reordered -> onReorder((reordered + archived).map { it.id }) },
              onEdit = { editingScale = it },
              onToggleArchived = { onSetArchived(it.id, !it.isArchived) },
              onDelete = { deletingScale = it },
            )
            if (archived.isNotEmpty()) {
              Text(
                text = "アーカイブ済み",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.padding(
                  start = 4.dp,
                  top = if (active.isEmpty()) 0.dp else 12.dp,
                  bottom = 8.dp,
                ),
              )
              ScaleReorderList(
                scales = archived,
                onReorder = { reordered -> onReorder((active + reordered).map { it.id }) },
                onEdit = { editingScale = it },
                onToggleArchived = { onSetArchived(it.id, !it.isArchived) },
                onDelete = { deletingScale = it },
              )
            }
          }
        }
      }

      if (availablePresets.isNotEmpty()) {
        item(key = "preset_scales_group") {
          PresetScalesCard(presets = availablePresets, onAddPreset = onAddPreset)
        }
      }
    }
  }

  if (showCreateDialog) {
    ScaleEditDialog(
      title = "カスタム尺度を作成",
      confirmLabel = "作成",
      initialName = "",
      initialIconKey = "star",
      initialType = ScaleEntity.TYPE_TEXT_5,
      initialLabels = NEW_TEXT_5_LABELS,
      typeEditable = true,
      onConfirm = { name, iconKey, scaleType, labels ->
        onAddCustom(name.trim(), iconKey, scaleType, labels)
        showCreateDialog = false
      },
      onDismiss = { showCreateDialog = false },
    )
  }

  editingScale?.let { scale ->
    ScaleEditDialog(
      title = "尺度を編集",
      confirmLabel = "保存",
      initialName = scale.name,
      initialIconKey = scale.iconKey,
      initialType = scale.scaleType,
      initialLabels = if (scale.scaleType == ScaleEntity.TYPE_TEXT_5) scale.parsedLabels()
      else NEW_TEXT_5_LABELS,
      // Changing the type would invalidate values already recorded with this scale.
      typeEditable = false,
      onConfirm = { name, iconKey, _, labels ->
        onUpdate(scale, name, iconKey, labels)
        editingScale = null
      },
      onDismiss = { editingScale = null },
    )
  }

  deletingScale?.let { scale ->
    val entryCount by produceState<Int?>(initialValue = null, scale.id) {
      value = latestCountEntriesUsingScale(scale.id)
    }
    ConfirmDeleteDialog(
      title = "尺度を削除しますか？",
      message = buildAnnotatedString {
        append("「${scale.name}」を削除します。過去の記録")
        appendEntryCount(entryCount) { "${it}件" }
        append("からもこの尺度の値が削除されます。")
        append("この操作は取り消せません。\n\n記録を残したい場合はアーカイブしてください。")
      },
      onConfirm = {
        onDelete(scale.id)
        deletingScale = null
      },
      onDismiss = { deletingScale = null },
      confirmEnabled = entryCount != null,
    )
  }
}

@Composable
private fun ScaleReorderList(
  scales: List<ScaleEntity>,
  onReorder: (List<ScaleEntity>) -> Unit,
  onEdit: (ScaleEntity) -> Unit,
  onToggleArchived: (ScaleEntity) -> Unit,
  onDelete: (ScaleEntity) -> Unit,
) {
  if (scales.isEmpty()) return
  ReorderableColumn(
    items = scales,
    key = { it.id },
    onReorder = onReorder,
    spacing = 2.dp,
  ) { index, scale, isDragging ->
    Surface(
      shape = if (isDragging) RoundedCornerShape(16.dp)
      else groupedCardShape(index = index, count = scales.size, outerRadius = 16.dp, innerRadius = 6.dp),
      color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh
      else MaterialTheme.colorScheme.surfaceContainerLowest,
      shadowElevation = if (isDragging) 6.dp else 0.dp,
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(end = 4.dp, top = 2.dp, bottom = 2.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        DragHandleIcon(
          contentDescription = "「${scale.name}」をドラッグして並び替え",
          modifier = Modifier.dragHandle(),
        )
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
          Text(
            text = scaleTypeSummary(scale.scaleType, scale.parsedLabels()),
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        IconButton(onClick = { onEdit(scale) }) {
          Icon(Icons.Rounded.Edit, contentDescription = "編集")
        }
        OverflowMenu(contentDescription = "「${scale.name}」のメニュー") { close ->
          OverflowMenuItem(
            text = if (scale.isArchived) "復元" else "アーカイブ",
            icon = if (scale.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
            onClick = { close(); onToggleArchived(scale) },
          )
          OverflowMenuItem(
            text = "削除",
            icon = Icons.Rounded.Delete,
            destructive = true,
            onClick = { close(); onDelete(scale) },
          )
        }
      }
    }
  }
}

private fun scaleTypeSummary(scaleType: String, labels: List<String>): String =
  if (scaleType == ScaleEntity.TYPE_NUMBER_10) "数値 1〜10" else labels.joinToString(" / ")

@Composable
private fun PresetScalesCard(
  presets: List<ScalePreset>,
  onAddPreset: (ScalePreset) -> Unit,
) {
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
        presets.forEachIndexed { idx, preset ->
          Surface(
            onClick = { onAddPreset(preset) },
            shape = groupedCardShape(
              index = idx,
              count = presets.size,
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
                  text = scaleTypeSummary(preset.scaleType, preset.labels),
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

/**
 * Create/edit dialog for a scale. For 5-step text scales every step label is editable; the type
 * can only be chosen when [typeEditable] (i.e. on creation).
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ScaleEditDialog(
  title: String,
  confirmLabel: String,
  initialName: String,
  initialIconKey: String,
  initialType: String,
  initialLabels: List<String>,
  typeEditable: Boolean,
  onConfirm: (name: String, iconKey: String, scaleType: String, labels: List<String>) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf(initialName) }
  var iconKey by remember { mutableStateOf(initialIconKey) }
  var scaleType by remember { mutableStateOf(initialType) }
  val labels = remember {
    mutableStateListOf<String>().apply {
      addAll(List(5) { i -> initialLabels.getOrNull(i) ?: NEW_TEXT_5_LABELS[i] })
    }
  }
  val isText = scaleType == ScaleEntity.TYPE_TEXT_5
  val canConfirm = name.isNotBlank() && (!isText || labels.all { it.isNotBlank() })

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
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
        if (typeEditable) {
          SingleChoiceSegmentedButtonRow(modifier = Modifier.fillMaxWidth()) {
            SegmentedButton(
              selected = isText,
              onClick = { scaleType = ScaleEntity.TYPE_TEXT_5 },
              shape = SegmentedButtonDefaults.itemShape(index = 0, count = 2),
            ) { Text("5段階テキスト") }
            SegmentedButton(
              selected = scaleType == ScaleEntity.TYPE_NUMBER_10,
              onClick = { scaleType = ScaleEntity.TYPE_NUMBER_10 },
              shape = SegmentedButtonDefaults.itemShape(index = 1, count = 2),
            ) { Text("1〜10数値") }
          }
        } else {
          Text(
            text = "種類: ${if (isText) "5段階テキスト" else "1〜10数値"}（種類は変更できません）",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (isText) {
          labels.forEachIndexed { i, value ->
            OutlinedTextField(
              value = value,
              onValueChange = { labels[i] = it },
              label = { Text(stepFieldLabel(i)) },
              isError = value.isBlank(),
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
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
        enabled = canConfirm,
        onClick = {
          val result = if (isText) labels.map { it.trim() } else emptyList()
          onConfirm(name.trim(), iconKey, scaleType, result)
        },
      ) { Text(confirmLabel) }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
}

private fun stepFieldLabel(index: Int): String = when (index) {
  0 -> "1（最も低い）"
  4 -> "5（最も高い）"
  else -> "${index + 1}"
}
