package io.github.haukist.moodyou.ui.screens.manage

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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CreateNewFolder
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
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun EditActivitiesScreen(
  groups: List<ActivityGroupEntity>,
  activities: List<ActivityEntity>,
  onAddGroup: (String) -> Unit,
  onRenameGroup: (ActivityGroupEntity, String) -> Unit,
  onSetGroupArchived: (Long, Boolean) -> Unit,
  onAddActivity: (Long, String, String) -> Unit,
  onUpdateActivity: (ActivityEntity, String, String) -> Unit,
  onSetActivityArchived: (Long, Boolean) -> Unit,
  onBack: () -> Unit,
) {
  var showAddGroupDialog by remember { mutableStateOf(false) }
  var renamingGroup by remember { mutableStateOf<ActivityGroupEntity?>(null) }
  var addActivityForGroup by remember { mutableStateOf<ActivityGroupEntity?>(null) }
  var editingActivity by remember { mutableStateOf<ActivityEntity?>(null) }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("アクティビティを編集", fontWeight = FontWeight.Bold) },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { showAddGroupDialog = true },
        icon = { Icon(Icons.Rounded.CreateNewFolder, contentDescription = null) },
        text = { Text("グループを追加") },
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
      items(groups, key = { it.id }) { group ->
        val groupActivities = activities.filter { it.groupId == group.id }
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 4.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = group.name,
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = if (group.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
                  else MaterialTheme.colorScheme.onSurface,
                )
                if (group.isArchived) {
                  Text(
                    text = "グループはアーカイブ済み",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              IconButton(onClick = { addActivityForGroup = group }) {
                Icon(Icons.Rounded.Add, contentDescription = "アクティビティを追加")
              }
              IconButton(onClick = { renamingGroup = group }) {
                Icon(Icons.Rounded.Edit, contentDescription = "グループ名を変更")
              }
              IconButton(onClick = { onSetGroupArchived(group.id, !group.isArchived) }) {
                Icon(
                  imageVector = if (group.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                  contentDescription = if (group.isArchived) "復元" else "アーカイブ",
                )
              }
            }

            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              groupActivities.forEachIndexed { idx, activity ->
                Surface(
                  shape = groupedCardShape(
                    index = idx,
                    count = groupActivities.size,
                    outerRadius = 16.dp,
                    innerRadius = 6.dp,
                  ),
                  color = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = ActivityIconCatalog.resolve(activity.iconKey),
                    contentDescription = null,
                    tint = if (activity.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
                    else MaterialTheme.colorScheme.primary,
                  )
                  Spacer(Modifier.width(12.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Text(
                      text = activity.name,
                      style = MaterialTheme.typography.bodyLarge,
                      fontWeight = FontWeight.Medium,
                      color = if (activity.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
                      else MaterialTheme.colorScheme.onSurface,
                    )
                    if (activity.isArchived) {
                      Text(
                        text = "アーカイブ済み",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                  IconButton(onClick = { editingActivity = activity }) {
                    Icon(Icons.Rounded.Edit, contentDescription = "編集")
                  }
                  IconButton(onClick = { onSetActivityArchived(activity.id, !activity.isArchived) }) {
                    Icon(
                      imageVector = if (activity.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
                      contentDescription = if (activity.isArchived) "復元" else "アーカイブ",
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

  if (showAddGroupDialog) {
    var name by remember { mutableStateOf("") }
    AlertDialog(
      onDismissRequest = { showAddGroupDialog = false },
      title = { Text("新しいグループ") },
      text = {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("グループ名") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(
          enabled = name.isNotBlank(),
          onClick = {
            onAddGroup(name)
            showAddGroupDialog = false
          },
        ) { Text("追加") }
      },
      dismissButton = {
        TextButton(onClick = { showAddGroupDialog = false }) { Text("キャンセル") }
      },
    )
  }

  renamingGroup?.let { group ->
    var name by remember(group) { mutableStateOf(group.name) }
    AlertDialog(
      onDismissRequest = { renamingGroup = null },
      title = { Text("グループ名を変更") },
      text = {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("グループ名") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(
          enabled = name.isNotBlank(),
          onClick = {
            onRenameGroup(group, name)
            renamingGroup = null
          },
        ) { Text("保存") }
      },
      dismissButton = {
        TextButton(onClick = { renamingGroup = null }) { Text("キャンセル") }
      },
    )
  }

  addActivityForGroup?.let { group ->
    ActivityEditDialog(
      title = "「${group.name}」に追加",
      initialName = "",
      initialIconKey = "star",
      onConfirm = { name, iconKey ->
        onAddActivity(group.id, name, iconKey)
        addActivityForGroup = null
      },
      onDismiss = { addActivityForGroup = null },
    )
  }

  editingActivity?.let { activity ->
    ActivityEditDialog(
      title = "アクティビティを編集",
      initialName = activity.name,
      initialIconKey = activity.iconKey,
      onConfirm = { name, iconKey ->
        onUpdateActivity(activity, name, iconKey)
        editingActivity = null
      },
      onDismiss = { editingActivity = null },
    )
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ActivityEditDialog(
  title: String,
  initialName: String,
  initialIconKey: String,
  onConfirm: (String, String) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf(initialName) }
  var iconKey by remember { mutableStateOf(initialIconKey) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        OutlinedTextField(
          value = name,
          onValueChange = { name = it },
          label = { Text("アクティビティ名") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Text(
          text = "アイコンを選択",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
          verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          ActivityIconCatalog.options.take(18).forEach { opt ->
            val picked = opt.key == iconKey
            Surface(
              onClick = { iconKey = opt.key },
              shape = CircleShape,
              color = if (picked) MaterialTheme.colorScheme.primaryContainer
              else MaterialTheme.colorScheme.surfaceContainerHigh,
              modifier = Modifier.size(38.dp),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = opt.icon,
                  contentDescription = opt.label,
                  tint = if (picked) MaterialTheme.colorScheme.onPrimaryContainer
                  else MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.size(20.dp),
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
        onClick = { onConfirm(name, iconKey) },
      ) { Text("保存") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
}
