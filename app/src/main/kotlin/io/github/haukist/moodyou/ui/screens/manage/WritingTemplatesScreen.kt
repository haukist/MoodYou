package io.github.haukist.moodyou.ui.screens.manage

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
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Restore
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import io.github.haukist.moodyou.domain.MarkdownFormatter
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun WritingTemplatesScreen(
  templates: List<WritingTemplateEntity>,
  onAddTemplate: (title: String, bodyMarkdown: String, iconKey: String) -> Unit,
  onUpdateTemplate: (WritingTemplateEntity) -> Unit,
  onDeleteTemplate: (Long) -> Unit,
  onRestoreDefaults: () -> Unit,
  onBack: () -> Unit,
) {
  var showAddDialog by remember { mutableStateOf(false) }
  var editingTemplate by remember { mutableStateOf<WritingTemplateEntity?>(null) }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("文章テンプレート", fontWeight = FontWeight.Bold) },
        actions = {
          TextButton(onClick = onRestoreDefaults) {
            Icon(Icons.Rounded.Restore, contentDescription = null)
            Spacer(Modifier.width(4.dp))
            Text("標準を復元")
          }
        },
      )
    },
    floatingActionButton = {
      ExtendedFloatingActionButton(
        onClick = { showAddDialog = true },
        icon = { Icon(Icons.Rounded.Add, contentDescription = null) },
        text = { Text("テンプレート作成") },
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
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLow,
        ) {
          Column(modifier = Modifier.padding(12.dp)) {
            Text(
              text = "登録済みテンプレート (${templates.size}件)",
              style = MaterialTheme.typography.titleSmall,
              fontWeight = FontWeight.Bold,
              color = MaterialTheme.colorScheme.primary,
              modifier = Modifier.padding(horizontal = 4.dp),
            )
            Spacer(Modifier.height(8.dp))
            Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
              templates.forEachIndexed { idx, tpl ->
                Surface(
                  shape = groupedCardShape(
                    index = idx,
                    count = templates.size,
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
                      imageVector = ActivityIconCatalog.resolve(tpl.iconKey),
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                    )
                    Spacer(Modifier.width(12.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(tpl.title, style = MaterialTheme.typography.bodyLarge, fontWeight = FontWeight.SemiBold)
                      Text(
                        text = MarkdownFormatter.stripMarkdown(tpl.bodyMarkdown).replace('\n', ' '),
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }
                    IconButton(onClick = { editingTemplate = tpl }) {
                      Icon(Icons.Rounded.Edit, contentDescription = "編集")
                    }
                    IconButton(onClick = { onDeleteTemplate(tpl.id) }) {
                      Icon(Icons.Rounded.DeleteOutline, contentDescription = "削除")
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

  if (showAddDialog) {
    TemplateEditDialog(
      dialogTitle = "テンプレートを作成",
      initialTitle = "",
      initialBody = "**今日のテーマ**\n- ",
      onDismiss = { showAddDialog = false },
      onConfirm = { t, b ->
        onAddTemplate(t, b, "book")
        showAddDialog = false
      },
    )
  }

  editingTemplate?.let { tpl ->
    TemplateEditDialog(
      dialogTitle = "テンプレートを編集",
      initialTitle = tpl.title,
      initialBody = tpl.bodyMarkdown,
      onDismiss = { editingTemplate = null },
      onConfirm = { t, b ->
        onUpdateTemplate(tpl.copy(title = t, bodyMarkdown = b))
        editingTemplate = null
      },
    )
  }
}

@Composable
private fun TemplateEditDialog(
  dialogTitle: String,
  initialTitle: String,
  initialBody: String,
  onDismiss: () -> Unit,
  onConfirm: (title: String, body: String) -> Unit,
) {
  var title by remember { mutableStateOf(initialTitle) }
  var body by remember { mutableStateOf(initialBody) }

  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(dialogTitle) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("テンプレート名") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = body,
          onValueChange = { body = it },
          label = { Text("本文（Markdown対応）") },
          minLines = 4,
          maxLines = 8,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      TextButton(
        enabled = title.isNotBlank() && body.isNotBlank(),
        onClick = { onConfirm(title.trim(), body) },
      ) { Text("保存") }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) { Text("キャンセル") }
    },
  )
}
