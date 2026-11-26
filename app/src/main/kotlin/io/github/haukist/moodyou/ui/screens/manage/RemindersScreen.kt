package io.github.haukist.moodyou.ui.screens.manage

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimePicker
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.ui.components.rememberExternalFlowLauncher
import io.github.haukist.moodyou.ui.theme.springPressScale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun RemindersScreen(
  reminders: List<ReminderEntity>,
  onSaveReminder: (ReminderEntity) -> Unit,
  onToggleReminder: (ReminderEntity, Boolean) -> Unit,
  onDeleteReminder: (Long) -> Unit,
  onSendTestNotification: (String) -> Unit = {},
  onShowMessage: (String) -> Unit = {},
  onBack: () -> Unit,
) {
  val context = LocalContext.current
  var editingReminder by remember { mutableStateOf<ReminderEntity?>(null) }
  var pendingEnableAction by remember { mutableStateOf<(() -> Unit)?>(null) }

  val launchNotificationPermission = rememberExternalFlowLauncher(
    contract = ActivityResultContracts.RequestPermission(),
    actionLabel = "通知権限の確認",
    onLaunchError = { message ->
      pendingEnableAction = null
      onShowMessage(message)
    },
    suppressAutoLock = false,
  ) { granted ->
    if (granted) {
      pendingEnableAction?.invoke()
    }
    pendingEnableAction = null
  }

  fun runWithNotificationPermission(action: () -> Unit) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
      val granted = ContextCompat.checkSelfPermission(
        context,
        Manifest.permission.POST_NOTIFICATIONS,
      ) == PackageManager.PERMISSION_GRANTED
      if (!granted) {
        pendingEnableAction = action
        launchNotificationPermission(Manifest.permission.POST_NOTIFICATIONS)
        return
      }
    }
    action()
  }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("リマインダー設定", fontWeight = FontWeight.Bold) },
        actions = {
          TextButton(
            onClick = {
              runWithNotificationPermission {
                val sampleMessage = reminders.firstOrNull { it.isEnabled }?.message
                  ?: reminders.firstOrNull()?.message
                  ?: NotificationHelper.DEFAULT_REMINDER_PROMPT
                onSendTestNotification(sampleMessage)
              }
            },
          ) {
            Text("テスト通知")
          }
        },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = {
          editingReminder = ReminderEntity(
            hour = 21,
            minute = 0,
            daysMask = ReminderEntity.ALL_DAYS_MASK,
            message = "今日の気分を記録しましょう",
            isEnabled = true,
          )
        },
        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        text = { Text("リマインダーを追加") },
        modifier = Modifier.springPressScale(),
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      if (reminders.isEmpty()) {
        item {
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
              Icon(
                imageVector = Icons.Rounded.NotificationsActive,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
              )
              Spacer(Modifier.height(10.dp))
              Text(
                text = "リマインダーがありません",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
              )
              Text(
                text = "複数の時間帯を設定して、毎日の記録習慣をサポートします。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      } else {
        items(reminders, key = { it.id }) { reminder ->
          Surface(
            onClick = { editingReminder = reminder },
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
            modifier = Modifier.springPressScale(pressedScale = 0.98f),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(16.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = LogicalDateHelper.formatLocalTime(reminder.hour, reminder.minute),
                  style = MaterialTheme.typography.headlineSmall,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = formatDaysMask(reminder.daysMask),
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
                if (reminder.message.isNotBlank()) {
                  Spacer(Modifier.height(2.dp))
                  Text(
                    text = reminder.message,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Switch(
                checked = reminder.isEnabled,
                onCheckedChange = { enabled ->
                  if (enabled) {
                    runWithNotificationPermission { onToggleReminder(reminder, true) }
                  } else {
                    onToggleReminder(reminder, false)
                  }
                },
              )
              Spacer(Modifier.width(4.dp))
              IconButton(onClick = { onDeleteReminder(reminder.id) }) {
                Icon(
                  imageVector = Icons.Rounded.DeleteOutline,
                  contentDescription = "削除",
                  tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
        }
      }
    }
  }

  editingReminder?.let { target ->
    ReminderEditDialog(
      reminder = target,
      onConfirm = { updated ->
        if (updated.isEnabled) {
          runWithNotificationPermission { onSaveReminder(updated) }
        } else {
          onSaveReminder(updated)
        }
        editingReminder = null
      },
      onDismiss = { editingReminder = null },
    )
  }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun ReminderEditDialog(
  reminder: ReminderEntity,
  onConfirm: (ReminderEntity) -> Unit,
  onDismiss: () -> Unit,
) {
  val timeState = rememberTimePickerState(
    initialHour = reminder.hour,
    initialMinute = reminder.minute,
    is24Hour = true,
  )
  var daysMask by remember { mutableIntStateOf(reminder.daysMask) }
  var message by remember { mutableStateOf(reminder.message) }
  val dayLabels = listOf("月", "火", "水", "木", "金", "土", "日")

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(if (reminder.id == 0L) "リマインダーを追加" else "リマインダーを編集") },
    text = {
      // The time picker alone nearly fills a small screen; scroll so the message field stays reachable.
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(12.dp),
      ) {
        TimePicker(state = timeState)
        Text(
          text = "繰り返す曜日",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(6.dp),
          verticalArrangement = Arrangement.spacedBy(6.dp),
        ) {
          dayLabels.forEachIndexed { bitIndex, label ->
            val checked = (daysMask and (1 shl bitIndex)) != 0
            FilterChip(
              selected = checked,
              onClick = {
                val next = daysMask xor (1 shl bitIndex)
                if (next != 0) daysMask = next
              },
              label = { Text(label) },
            )
          }
        }
        OutlinedTextField(
          value = message,
          onValueChange = { message = it },
          label = { Text("通知メッセージ") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        onClick = {
          onConfirm(
            reminder.copy(
              hour = timeState.hour,
              minute = timeState.minute,
              daysMask = daysMask,
              message = message.ifBlank { "今日の気分を記録しましょう" },
            )
          )
        }
      ) { Text("保存") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
}

private fun formatDaysMask(mask: Int): String {
  if (mask == ReminderEntity.ALL_DAYS_MASK) return "毎日"
  val labels = listOf("月", "火", "水", "木", "金", "土", "日")
  val active = labels.filterIndexed { index, _ -> (mask and (1 shl index)) != 0 }
  return if (active.isEmpty()) "オフ" else active.joinToString("・")
}
