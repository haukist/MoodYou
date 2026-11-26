package io.github.haukist.moodyou.ui.screens.milestones

import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.AddPhotoAlternate
import androidx.compose.material.icons.rounded.CalendarToday
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.MilestoneCategory
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.MilestonePreset
import io.github.haukist.moodyou.data.local.entity.MilestonePresets
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MilestoneCalculator
import io.github.haukist.moodyou.domain.MilestoneStatus
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.LocalPhotoImage
import io.github.haukist.moodyou.ui.components.rememberExternalFlowLauncher
import io.github.haukist.moodyou.ui.components.rememberToday
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MilestonesScreen(
  milestones: List<MilestoneEntity>,
  onSaveMilestone: (MilestoneEntity) -> Unit,
  onDeleteMilestone: (Long) -> Unit,
  onShowMessage: (String) -> Unit = {},
  onBack: () -> Unit,
) {
  val today = rememberToday()
  val statuses = remember(milestones, today) {
    MilestoneCalculator.evaluateAll(milestones, today)
  }

  var editingDraft by remember { mutableStateOf<MilestoneDraft?>(null) }
  var pendingDelete by remember { mutableStateOf<MilestoneEntity?>(null) }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("大切な日 (Milestones)", fontWeight = FontWeight.Bold) },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { editingDraft = MilestoneDraft() },
        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        text = { Text("大切な日を追加") },
        modifier = Modifier.springPressScale(),
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 8.dp,
        bottom = 96.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      if (statuses.isEmpty()) {
        item(key = "milestones_empty") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp),
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Box(
                modifier = Modifier
                  .size(64.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Event,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(32.dp),
                )
              }
              Spacer(Modifier.height(14.dp))
              Text(
                text = "誕生日・記念日・楽しみな予定を登録",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
              )
              Spacer(Modifier.height(6.dp))
              Text(
                text = "カウントダウンや経過日数、1ヶ月前〜当日の事前リマインダー通知を設定できます。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
              Spacer(Modifier.height(16.dp))
              Button(
                onClick = { editingDraft = MilestoneDraft() },
                modifier = Modifier.springPressScale(),
              ) {
                Text("最初のイベントを追加")
              }
            }
          }
        }
      } else {
        items(statuses, key = { it.milestone.id }) { status ->
          MilestoneCard(
            status = status,
            onEdit = { editingDraft = MilestoneDraft.fromEntity(status.milestone) },
            onDelete = { pendingDelete = status.milestone },
          )
        }
      }

      item(key = "milestone_presets") {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(modifier = Modifier.padding(14.dp)) {
            Text(
              text = "カテゴリからすぐ追加",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              MilestonePresets.presets.forEachIndexed { idx, preset ->
                Surface(
                  onClick = { editingDraft = MilestoneDraft.fromPreset(preset) },
                  shape = groupedCardShape(
                    index = idx,
                    count = MilestonePresets.presets.size,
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
                      imageVector = ActivityIconCatalog.resolve(preset.category.defaultIconKey),
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(preset.title, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                      Text(
                        text = preset.category.displayName + if (preset.repeatYearly) " ・ 毎年" else "",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                    Spacer(Modifier.width(12.dp))
                    Text(
                      text = "追加",
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.Bold,
                      color = MaterialTheme.colorScheme.primary,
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

  editingDraft?.let { initialDraft ->
    MilestoneEditorDialog(
      initialDraft = initialDraft,
      onShowMessage = onShowMessage,
      onDismiss = { editingDraft = null },
      onConfirm = { entity ->
        onSaveMilestone(entity)
        editingDraft = null
      },
    )
  }

  pendingDelete?.let { target ->
    AlertDialog(
      onDismissRequest = { pendingDelete = null },
      title = { Text("大切な日を削除しますか？") },
      text = { Text("「${target.title}」を削除します。") },
      confirmButton = {
        TextButton(
          onClick = {
            onDeleteMilestone(target.id)
            pendingDelete = null
          }
        ) {
          Text("削除", color = MaterialTheme.colorScheme.error)
        }
      },
      dismissButton = {
        TextButton(onClick = { pendingDelete = null }) { Text("キャンセル") }
      },
    )
  }
}

@Composable
private fun MilestoneCard(
  status: MilestoneStatus,
  onEdit: () -> Unit,
  onDelete: () -> Unit,
) {
  val m = status.milestone
  val dateFmt = DateTimeFormatter.ofPattern("yyyy年M月d日(E)", Locale.JAPAN)
  val countdownText = when {
    status.isToday -> "今日！"
    status.daysUntil > 0 -> "あと ${status.daysUntil}日"
    else -> "${-status.daysUntil}日経過"
  }

  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    tonalElevation = 1.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
  ) {
    Column(modifier = Modifier.fillMaxWidth()) {
      if (!m.coverPhotoPath.isNullOrBlank()) {
        LocalPhotoImage(
          relativePath = m.coverPhotoPath,
          contentDescription = m.title,
          contentScale = ContentScale.Crop,
          modifier = Modifier
            .fillMaxWidth()
            .height(140.dp)
            .clip(RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)),
        )
      }
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Box(
            modifier = Modifier
              .size(44.dp)
              .clip(CircleShape)
              .background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
          ) {
            Icon(
              imageVector = ActivityIconCatalog.resolve(m.iconKey),
              contentDescription = null,
              tint = MaterialTheme.colorScheme.onPrimaryContainer,
            )
          }
          Spacer(Modifier.width(12.dp))
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = m.title,
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            val catLabel = MilestoneCategory.fromStorageKey(m.category).displayName
            val annivSuffix = status.anniversaryNumber?.let { " ・ ${it}回目" }.orEmpty()
            Text(
              text = "${status.nextOccurrence.format(dateFmt)} ・ $catLabel$annivSuffix",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Spacer(Modifier.width(10.dp))
          Surface(
            shape = CircleShape,
            color = if (status.isToday) MaterialTheme.colorScheme.primary
            else MaterialTheme.colorScheme.primaryContainer,
          ) {
            Text(
              text = countdownText,
              style = MaterialTheme.typography.labelLarge,
              fontWeight = FontWeight.Bold,
              color = if (status.isToday) MaterialTheme.colorScheme.onPrimary
              else MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            )
          }
        }

        val activeReminders = buildList {
          if (m.notifyOnDay) add("当日")
          if (m.notifyOneDayBefore) add("前日")
          if (m.notifyOneWeekBefore) add("1週間前")
          if (m.notifyOneMonthBefore) add("1ヶ月前")
        }
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Rounded.NotificationsActive,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(6.dp))
          Text(
            text = if (activeReminders.isEmpty()) "通知オフ"
            else "通知: ${activeReminders.joinToString(" / ")}",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.weight(1f),
          )
          IconButton(onClick = onEdit, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Edit, contentDescription = "編集", modifier = Modifier.size(18.dp))
          }
          IconButton(onClick = onDelete, modifier = Modifier.size(34.dp)) {
            Icon(Icons.Rounded.Delete, contentDescription = "削除", modifier = Modifier.size(18.dp))
          }
        }
      }
    }
  }
}

private data class MilestoneDraft(
  val existingId: Long = 0L,
  val category: MilestoneCategory = MilestoneCategory.CUSTOM,
  val title: String = "",
  val targetDate: LocalDate = LocalDate.now().plusDays(14),
  val coverPhotoPath: String? = null,
  val repeatYearly: Boolean = false,
  val notifyOnDay: Boolean = true,
  val notifyOneDayBefore: Boolean = true,
  val notifyOneWeekBefore: Boolean = false,
  val notifyOneMonthBefore: Boolean = false,
  val sortOrder: Int = 0,
  val createdAt: Long = System.currentTimeMillis(),
) {
  companion object {
    fun fromPreset(preset: MilestonePreset) = MilestoneDraft(
      category = preset.category,
      title = preset.title,
      repeatYearly = preset.repeatYearly,
    )

    fun fromEntity(entity: MilestoneEntity) = MilestoneDraft(
      existingId = entity.id,
      category = MilestoneCategory.fromStorageKey(entity.category),
      title = entity.title,
      targetDate = runCatching { LogicalDateHelper.parseDate(entity.targetDate) }.getOrElse { LocalDate.now() },
      coverPhotoPath = entity.coverPhotoPath,
      repeatYearly = entity.repeatYearly,
      notifyOnDay = entity.notifyOnDay,
      notifyOneDayBefore = entity.notifyOneDayBefore,
      notifyOneWeekBefore = entity.notifyOneWeekBefore,
      notifyOneMonthBefore = entity.notifyOneMonthBefore,
      sortOrder = entity.sortOrder,
      createdAt = entity.createdAt,
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun MilestoneEditorDialog(
  initialDraft: MilestoneDraft,
  onShowMessage: (String) -> Unit,
  onDismiss: () -> Unit,
  onConfirm: (MilestoneEntity) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var category by remember { mutableStateOf(initialDraft.category) }
  var title by remember { mutableStateOf(initialDraft.title) }
  var targetDate by remember { mutableStateOf(initialDraft.targetDate) }
  var coverPhotoPath by remember { mutableStateOf(initialDraft.coverPhotoPath) }
  var repeatYearly by remember { mutableStateOf(initialDraft.repeatYearly) }
  var notifyOnDay by remember { mutableStateOf(initialDraft.notifyOnDay) }
  var notifyOneDayBefore by remember { mutableStateOf(initialDraft.notifyOneDayBefore) }
  var notifyOneWeekBefore by remember { mutableStateOf(initialDraft.notifyOneWeekBefore) }
  var notifyOneMonthBefore by remember { mutableStateOf(initialDraft.notifyOneMonthBefore) }
  var showDatePicker by remember { mutableStateOf(false) }

  val launchPhotoPicker = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.PickVisualMedia(),
    actionLabel = "写真ピッカー",
    onLaunchError = onShowMessage,
  ) { uri ->
    if (uri != null) {
      scope.launch {
        MediaStorageHelper.importPhotoFromUri(context, uri)?.let { saved ->
          coverPhotoPath = saved.relativePath
        }
      }
    }
  }

  val dateFmt = DateTimeFormatter.ofPattern("yyyy年M月d日(E)", Locale.JAPAN)

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (initialDraft.existingId > 0) "大切な日を編集" else "大切な日を作成") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(10.dp),
      ) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("イベント名") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Text("カテゴリ", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          MilestoneCategory.entries.forEach { cat ->
            FilterChip(
              selected = category == cat,
              onClick = {
                category = cat
                if (title.isBlank() && cat != MilestoneCategory.CUSTOM) {
                  title = cat.displayName
                }
              },
              label = { Text(cat.displayName, maxLines = 1) },
            )
          }
        }

        OutlinedButton(
          onClick = { showDatePicker = true },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Rounded.CalendarToday, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text("日付: ${targetDate.format(dateFmt)}")
        }

        OutlinedButton(
          onClick = {
            launchPhotoPicker(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
          },
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(Icons.Rounded.AddPhotoAlternate, contentDescription = null, modifier = Modifier.size(18.dp))
          Spacer(Modifier.width(8.dp))
          Text(if (coverPhotoPath == null) "カバー写真を選択（任意）" else "カバー写真を変更")
        }

        Row(
          modifier = Modifier
            .fillMaxWidth()
            .heightIn(min = 48.dp)
            .toggleable(value = repeatYearly, role = Role.Switch, onValueChange = { repeatYearly = it })
            .padding(vertical = 4.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("毎年繰り返す", style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          Switch(checked = repeatYearly, onCheckedChange = null)
        }

        Text("通知タイミング", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
        NotificationCheckRow("当日", notifyOnDay) { notifyOnDay = it }
        NotificationCheckRow("前日", notifyOneDayBefore) { notifyOneDayBefore = it }
        NotificationCheckRow("1週間前", notifyOneWeekBefore) { notifyOneWeekBefore = it }
        NotificationCheckRow("1ヶ月前", notifyOneMonthBefore) { notifyOneMonthBefore = it }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onConfirm(
            MilestoneEntity(
              id = initialDraft.existingId,
              category = category.storageKey,
              title = title.trim(),
              targetDate = LogicalDateHelper.toDateString(targetDate),
              iconKey = category.defaultIconKey,
              coverPhotoPath = coverPhotoPath,
              repeatYearly = repeatYearly,
              notifyOnDay = notifyOnDay,
              notifyOneDayBefore = notifyOneDayBefore,
              notifyOneWeekBefore = notifyOneWeekBefore,
              notifyOneMonthBefore = notifyOneMonthBefore,
              sortOrder = initialDraft.sortOrder,
              createdAt = initialDraft.createdAt,
            )
          )
        },
        enabled = title.trim().isNotEmpty(),
      ) {
        Text("保存")
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )

  if (showDatePicker) {
    val pickerState = rememberDatePickerState(
      initialSelectedDateMillis = targetDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli(),
    )
    DatePickerDialog(
      onDismissRequest = { showDatePicker = false },
      confirmButton = {
        TextButton(
          onClick = {
            pickerState.selectedDateMillis?.let { millis ->
              targetDate = Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate()
            }
            showDatePicker = false
          }
        ) { Text("決定") }
      },
      dismissButton = {
        TextButton(onClick = { showDatePicker = false }) { Text("キャンセル") }
      },
    ) {
      DatePicker(state = pickerState)
    }
  }
}

@Composable
private fun NotificationCheckRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  // The checkbox has no click handler, so the row provides the 48dp target and the spacing the
  // checkbox would otherwise reserve around itself.
  Row(
    modifier = Modifier
      .fillMaxWidth()
      .heightIn(min = 48.dp)
      .toggleable(value = checked, role = Role.Checkbox, onValueChange = onCheckedChange)
      .padding(horizontal = 12.dp),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(12.dp),
  ) {
    Checkbox(checked = checked, onCheckedChange = null)
    Text(label, style = MaterialTheme.typography.bodyMedium)
  }
}
