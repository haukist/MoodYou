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
import androidx.compose.material.icons.automirrored.rounded.DriveFileMove
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Folder
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material.icons.rounded.SwapVert
import androidx.compose.material.icons.rounded.Unarchive
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.ReorderableColumn
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun EditActivitiesScreen(
  groups: List<ActivityGroupEntity>,
  activities: List<ActivityEntity>,
  onAddGroup: (String) -> Unit,
  onRenameGroup: (ActivityGroupEntity, String) -> Unit,
  onSetGroupArchived: (Long, Boolean) -> Unit,
  onReorderGroups: (List<Long>) -> Unit,
  onDeleteGroup: (Long) -> Unit,
  countEntriesUsingGroup: suspend (Long) -> Int,
  onAddActivity: (Long, String, String) -> Unit,
  onUpdateActivity: (ActivityEntity, String, String) -> Unit,
  onSetActivityArchived: (Long, Boolean) -> Unit,
  onReorderActivities: (List<Long>) -> Unit,
  onMoveActivities: (List<Long>, Long) -> Unit,
  onDeleteActivity: (Long) -> Unit,
  countEntriesUsingActivity: suspend (Long) -> Int,
  onBack: () -> Unit,
) {
  var showAddGroupDialog by remember { mutableStateOf(false) }
  var renamingGroup by remember { mutableStateOf<ActivityGroupEntity?>(null) }
  var addActivityForGroup by remember { mutableStateOf<ActivityGroupEntity?>(null) }
  var editingActivity by remember { mutableStateOf<ActivityEntity?>(null) }
  var showReorderGroups by remember { mutableStateOf(false) }
  var moveIntoGroup by remember { mutableStateOf<ActivityGroupEntity?>(null) }
  var movingActivity by remember { mutableStateOf<ActivityEntity?>(null) }
  var deletingGroup by remember { mutableStateOf<ActivityGroupEntity?>(null) }
  var deletingActivity by remember { mutableStateOf<ActivityEntity?>(null) }
  val activitiesByGroup = remember(activities) { activities.groupBy { it.groupId } }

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
        val groupActivities = activitiesByGroup[group.id].orEmpty()
        ActivityGroupCard(
          group = group,
          groupActivities = groupActivities,
          canReorderGroups = groups.size > 1,
          canMoveHere = activities.size > groupActivities.size,
          canMoveActivities = groups.size > 1,
          onAddActivity = { addActivityForGroup = group },
          onRename = { renamingGroup = group },
          onReorderGroups = { showReorderGroups = true },
          onMoveHere = { moveIntoGroup = group },
          onToggleGroupArchived = { onSetGroupArchived(group.id, !group.isArchived) },
          onDeleteGroup = { deletingGroup = group },
          onReorderActivities = onReorderActivities,
          onEditActivity = { editingActivity = it },
          onMoveActivity = { movingActivity = it },
          onToggleActivityArchived = { onSetActivityArchived(it.id, !it.isArchived) },
          onDeleteActivity = { deletingActivity = it },
          modifier = Modifier.animateItem(),
        )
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

  if (showReorderGroups) {
    ReorderGroupsDialog(
      groups = groups,
      onConfirm = { orderedIds ->
        if (orderedIds != groups.map { it.id }) onReorderGroups(orderedIds)
        showReorderGroups = false
      },
      onDismiss = { showReorderGroups = false },
    )
  }

  moveIntoGroup?.let { target ->
    MoveActivitiesHereDialog(
      target = target,
      groups = groups,
      activities = activities,
      onConfirm = { ids ->
        onMoveActivities(ids, target.id)
        moveIntoGroup = null
      },
      onDismiss = { moveIntoGroup = null },
    )
  }

  movingActivity?.let { activity ->
    MoveActivityDialog(
      activity = activity,
      groups = groups,
      onMove = { groupId ->
        onMoveActivities(listOf(activity.id), groupId)
        movingActivity = null
      },
      onDismiss = { movingActivity = null },
    )
  }

  deletingGroup?.let { group ->
    val count = activities.count { it.groupId == group.id }
    // null while the count is still loading.
    val entryCount by produceState<Int?>(initialValue = null, group.id) {
      value = countEntriesUsingGroup(group.id)
    }
    ConfirmDeleteDialog(
      title = "グループを削除しますか？",
      message = if (count == 0) {
        AnnotatedString("「${group.name}」を削除します。この操作は取り消せません。")
      } else {
        buildAnnotatedString {
          append("「${group.name}」と、含まれる${count}個のアクティビティを削除します。")
          append("アクティビティは過去の記録からも削除されます")
          appendEntryCount(entryCount) { "合計${it}件" }
          append("。関連する目標も削除されます。")
          append("この操作は取り消せません。\n\n記録を残したい場合はアーカイブしてください。")
        }
      },
      onConfirm = {
        onDeleteGroup(group.id)
        deletingGroup = null
      },
      onDismiss = { deletingGroup = null },
      // Only allow the destructive action once the affected-entry count is on screen.
      confirmEnabled = count == 0 || entryCount != null,
    )
  }

  deletingActivity?.let { activity ->
    val entryCount by produceState<Int?>(initialValue = null, activity.id) {
      value = countEntriesUsingActivity(activity.id)
    }
    ConfirmDeleteDialog(
      title = "アクティビティを削除しますか？",
      message = buildAnnotatedString {
        append("「${activity.name}」を削除します。過去の記録")
        appendEntryCount(entryCount) { "${it}件" }
        append("からもこのアクティビティが外れ、関連する目標も削除されます。")
        append("この操作は取り消せません。\n\n記録を残したい場合はアーカイブしてください。")
      },
      onConfirm = {
        onDeleteActivity(activity.id)
        deletingActivity = null
      },
      onDismiss = { deletingActivity = null },
      confirmEnabled = entryCount != null,
    )
  }
}

@Composable
private fun ActivityGroupCard(
  group: ActivityGroupEntity,
  groupActivities: List<ActivityEntity>,
  canReorderGroups: Boolean,
  canMoveHere: Boolean,
  canMoveActivities: Boolean,
  onAddActivity: () -> Unit,
  onRename: () -> Unit,
  onReorderGroups: () -> Unit,
  onMoveHere: () -> Unit,
  onToggleGroupArchived: () -> Unit,
  onDeleteGroup: () -> Unit,
  onReorderActivities: (List<Long>) -> Unit,
  onEditActivity: (ActivityEntity) -> Unit,
  onMoveActivity: (ActivityEntity) -> Unit,
  onToggleActivityArchived: (ActivityEntity) -> Unit,
  onDeleteActivity: (ActivityEntity) -> Unit,
  modifier: Modifier = Modifier,
) {
  // Archived activities are kept together below the active ones; each part reorders on its own.
  val (active, archived) = groupActivities.partition { !it.isArchived }

  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier = modifier,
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
        IconButton(onClick = onAddActivity) {
          Icon(Icons.Rounded.Add, contentDescription = "アクティビティを追加")
        }
        IconButton(onClick = onRename) {
          Icon(Icons.Rounded.Edit, contentDescription = "グループ名を変更")
        }
        OverflowMenu(contentDescription = "グループのメニュー") { close ->
          OverflowMenuItem(
            text = "並び替え",
            icon = Icons.Rounded.SwapVert,
            enabled = canReorderGroups,
            onClick = { close(); onReorderGroups() },
          )
          OverflowMenuItem(
            text = "ここに移動",
            icon = Icons.AutoMirrored.Rounded.DriveFileMove,
            enabled = canMoveHere,
            onClick = { close(); onMoveHere() },
          )
          HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
          OverflowMenuItem(
            text = if (group.isArchived) "復元" else "アーカイブ",
            icon = if (group.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
            onClick = { close(); onToggleGroupArchived() },
          )
          OverflowMenuItem(
            text = "削除",
            icon = Icons.Rounded.Delete,
            destructive = true,
            onClick = { close(); onDeleteGroup() },
          )
        }
      }

      if (groupActivities.isEmpty()) {
        Text(
          text = "アクティビティはまだありません",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = 4.dp, vertical = 4.dp),
        )
      }

      ActivityReorderList(
        activities = active,
        canMove = canMoveActivities,
        onReorder = { reordered -> onReorderActivities((reordered + archived).map { it.id }) },
        onEdit = onEditActivity,
        onMove = onMoveActivity,
        onToggleArchived = onToggleActivityArchived,
        onDelete = onDeleteActivity,
      )

      if (archived.isNotEmpty()) {
        Text(
          text = "アーカイブ済み",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(start = 4.dp, top = if (active.isEmpty()) 0.dp else 4.dp),
        )
        ActivityReorderList(
          activities = archived,
          canMove = canMoveActivities,
          onReorder = { reordered -> onReorderActivities((active + reordered).map { it.id }) },
          onEdit = onEditActivity,
          onMove = onMoveActivity,
          onToggleArchived = onToggleActivityArchived,
          onDelete = onDeleteActivity,
        )
      }
    }
  }
}

@Composable
private fun ActivityReorderList(
  activities: List<ActivityEntity>,
  canMove: Boolean,
  onReorder: (List<ActivityEntity>) -> Unit,
  onEdit: (ActivityEntity) -> Unit,
  onMove: (ActivityEntity) -> Unit,
  onToggleArchived: (ActivityEntity) -> Unit,
  onDelete: (ActivityEntity) -> Unit,
) {
  if (activities.isEmpty()) return
  ReorderableColumn(
    items = activities,
    key = { it.id },
    onReorder = onReorder,
    spacing = 2.dp,
  ) { index, activity, isDragging ->
    Surface(
      shape = if (isDragging) RoundedCornerShape(16.dp)
      else groupedCardShape(
        index = index,
        count = activities.size,
        outerRadius = 16.dp,
        innerRadius = 6.dp,
      ),
      color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHigh
      else MaterialTheme.colorScheme.surfaceContainerLowest,
      shadowElevation = if (isDragging) 6.dp else 0.dp,
    ) {
      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(end = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        DragHandleIcon(
          contentDescription = "「${activity.name}」をドラッグして並び替え",
          modifier = Modifier.dragHandle(),
        )
        Icon(
          imageVector = ActivityIconCatalog.resolve(activity.iconKey),
          contentDescription = null,
          tint = if (activity.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
          else MaterialTheme.colorScheme.primary,
        )
        Spacer(Modifier.width(12.dp))
        Text(
          text = activity.name,
          style = MaterialTheme.typography.bodyLarge,
          fontWeight = FontWeight.Medium,
          color = if (activity.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
          else MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        IconButton(onClick = { onEdit(activity) }) {
          Icon(Icons.Rounded.Edit, contentDescription = "編集")
        }
        OverflowMenu(contentDescription = "「${activity.name}」のメニュー") { close ->
          OverflowMenuItem(
            text = "別のグループへ移動",
            icon = Icons.AutoMirrored.Rounded.DriveFileMove,
            enabled = canMove,
            onClick = { close(); onMove(activity) },
          )
          HorizontalDivider(modifier = Modifier.padding(vertical = 4.dp))
          OverflowMenuItem(
            text = if (activity.isArchived) "復元" else "アーカイブ",
            icon = if (activity.isArchived) Icons.Rounded.Unarchive else Icons.Rounded.Archive,
            onClick = { close(); onToggleArchived(activity) },
          )
          OverflowMenuItem(
            text = "削除",
            icon = Icons.Rounded.Delete,
            destructive = true,
            onClick = { close(); onDelete(activity) },
          )
        }
      }
    }
  }
}

@Composable
private fun DragHandleIcon(contentDescription: String, modifier: Modifier = Modifier) {
  Box(
    modifier = modifier.size(44.dp),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = Icons.Rounded.DragHandle,
      contentDescription = contentDescription,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

/** A "more" icon button with a dropdown; [content] gets a callback that closes the menu. */
@Composable
private fun OverflowMenu(
  contentDescription: String,
  content: @Composable (close: () -> Unit) -> Unit,
) {
  var expanded by remember { mutableStateOf(false) }
  Box {
    IconButton(onClick = { expanded = true }) {
      Icon(Icons.Rounded.MoreVert, contentDescription = contentDescription)
    }
    DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
      content { expanded = false }
    }
  }
}

@Composable
private fun OverflowMenuItem(
  text: String,
  icon: ImageVector,
  onClick: () -> Unit,
  enabled: Boolean = true,
  destructive: Boolean = false,
) {
  val colors = if (destructive) {
    MenuDefaults.itemColors(
      textColor = MaterialTheme.colorScheme.error,
      leadingIconColor = MaterialTheme.colorScheme.error,
    )
  } else {
    MenuDefaults.itemColors()
  }
  DropdownMenuItem(
    text = { Text(text) },
    leadingIcon = { Icon(icon, contentDescription = null) },
    onClick = onClick,
    enabled = enabled,
    colors = colors,
  )
}

@Composable
private fun ReorderGroupsDialog(
  groups: List<ActivityGroupEntity>,
  onConfirm: (List<Long>) -> Unit,
  onDismiss: () -> Unit,
) {
  var order by remember { mutableStateOf(groups) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("グループを並び替え") },
    text = {
      Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        ReorderableColumn(
          items = order,
          key = { it.id },
          onReorder = { order = it },
          spacing = 2.dp,
        ) { index, group, isDragging ->
          Surface(
            shape = if (isDragging) RoundedCornerShape(16.dp)
            else groupedCardShape(index = index, count = order.size, outerRadius = 16.dp, innerRadius = 6.dp),
            color = if (isDragging) MaterialTheme.colorScheme.surfaceContainerHighest
            else MaterialTheme.colorScheme.surfaceContainerHigh,
            shadowElevation = if (isDragging) 6.dp else 0.dp,
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(end = 12.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              DragHandleIcon(
                contentDescription = "「${group.name}」をドラッグして並び替え",
                modifier = Modifier.dragHandle(),
              )
              GroupLabel(group = group, modifier = Modifier.weight(1f))
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = { onConfirm(order.map { it.id }) }) { Text("完了") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
}

/** Picks activities from the other groups and moves them into [target]. */
@Composable
private fun MoveActivitiesHereDialog(
  target: ActivityGroupEntity,
  groups: List<ActivityGroupEntity>,
  activities: List<ActivityEntity>,
  onConfirm: (List<Long>) -> Unit,
  onDismiss: () -> Unit,
) {
  var selected by remember { mutableStateOf(emptySet<Long>()) }
  val sources = remember(groups, activities, target.id) {
    val byGroup = activities.groupBy { it.groupId }
    groups
      .filter { it.id != target.id }
      .map { group -> group to byGroup[group.id].orEmpty().sortedBy { it.isArchived } }
      .filter { (_, groupActivities) -> groupActivities.isNotEmpty() }
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("アクティビティを移動") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "「${target.name}」へ移動するアクティビティを選択してください",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        sources.forEach { (group, groupActivities) ->
          Text(
            text = group.name,
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.padding(start = 4.dp, top = 4.dp),
          )
          Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            groupActivities.forEachIndexed { index, activity ->
              val isSelected = activity.id in selected
              Surface(
                shape = groupedCardShape(
                  index = index,
                  count = groupActivities.size,
                  outerRadius = 16.dp,
                  innerRadius = 6.dp,
                ),
                color = if (isSelected) MaterialTheme.colorScheme.secondaryContainer
                else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.toggleable(
                  value = isSelected,
                  role = Role.Checkbox,
                  onValueChange = { checked ->
                    selected = if (checked) selected + activity.id else selected - activity.id
                  },
                ),
              ) {
                Row(
                  modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 48.dp)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Icon(
                    imageVector = if (isSelected) Icons.Rounded.CheckCircle
                    else Icons.Rounded.RadioButtonUnchecked,
                    contentDescription = null,
                    tint = if (isSelected) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                  Spacer(Modifier.width(12.dp))
                  Icon(
                    imageVector = ActivityIconCatalog.resolve(activity.iconKey),
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                  )
                  Spacer(Modifier.width(8.dp))
                  Text(
                    text = activity.name,
                    style = MaterialTheme.typography.bodyLarge,
                    color = if (isSelected) MaterialTheme.colorScheme.onSecondaryContainer
                    else MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.weight(1f),
                  )
                  if (activity.isArchived) {
                    Text(
                      text = "アーカイブ済み",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(
        enabled = selected.isNotEmpty(),
        onClick = {
          // Keep the order the activities are listed in.
          onConfirm(sources.flatMap { it.second }.map { it.id }.filter { it in selected })
        },
      ) {
        Text(
          text = "${target.name}に移動",
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
}

/** Picks the destination group for a single activity. */
@Composable
private fun MoveActivityDialog(
  activity: ActivityEntity,
  groups: List<ActivityGroupEntity>,
  onMove: (Long) -> Unit,
  onDismiss: () -> Unit,
) {
  val destinations = groups.filter { it.id != activity.groupId }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("別のグループへ移動") },
    text = {
      Column(
        modifier = Modifier.verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(8.dp),
      ) {
        Text(
          text = "「${activity.name}」の移動先を選択してください",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
          destinations.forEachIndexed { index, group ->
            Surface(
              onClick = { onMove(group.id) },
              shape = groupedCardShape(
                index = index,
                count = destinations.size,
                outerRadius = 16.dp,
                innerRadius = 6.dp,
              ),
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .heightIn(min = 48.dp)
                  .padding(horizontal = 12.dp, vertical = 8.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Folder,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                )
                Spacer(Modifier.width(12.dp))
                GroupLabel(group = group, modifier = Modifier.weight(1f))
              }
            }
          }
        }
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
}

@Composable
private fun GroupLabel(group: ActivityGroupEntity, modifier: Modifier = Modifier) {
  Column(modifier = modifier) {
    Text(
      text = group.name,
      style = MaterialTheme.typography.bodyLarge,
      fontWeight = FontWeight.Medium,
      color = if (group.isArchived) MaterialTheme.colorScheme.onSurfaceVariant
      else MaterialTheme.colorScheme.onSurface,
    )
    if (group.isArchived) {
      Text(
        text = "アーカイブ済み",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }
  }
}

/**
 * Appends the affected-entry count in full-width parentheses; null means it is still loading.
 * The count is bold only when at least one entry is affected.
 */
private fun AnnotatedString.Builder.appendEntryCount(count: Int?, label: (Int) -> String) {
  when {
    count == null -> append("（件数を確認中…）")
    count >= 1 -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("（${label(count)}）") }
    else -> append("（${label(count)}）")
  }
}

@Composable
private fun ConfirmDeleteDialog(
  title: String,
  message: AnnotatedString,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
  confirmEnabled: Boolean = true,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(title) },
    text = { Text(message) },
    confirmButton = {
      TextButton(onClick = onConfirm, enabled = confirmEnabled) {
        Text(
          text = "削除",
          color = if (confirmEnabled) MaterialTheme.colorScheme.error
          else MaterialTheme.colorScheme.onSurface.copy(alpha = 0.38f),
        )
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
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
