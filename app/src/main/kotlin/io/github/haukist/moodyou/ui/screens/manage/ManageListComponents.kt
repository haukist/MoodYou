package io.github.haukist.moodyou.ui.screens.manage

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MenuDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp

// Shared building blocks for the manage screens (activities, scales): row drag handle,
// overflow menu, and the destructive-delete confirmation.

@Composable
internal fun DragHandleIcon(contentDescription: String, modifier: Modifier = Modifier) {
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
internal fun OverflowMenu(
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
internal fun OverflowMenuItem(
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

/**
 * Appends the affected-entry count in full-width parentheses; null means it is still loading.
 * The count is bold only when at least one entry is affected.
 */
internal fun AnnotatedString.Builder.appendEntryCount(count: Int?, label: (Int) -> String) {
  when {
    count == null -> append("（件数を確認中…）")
    count >= 1 -> withStyle(SpanStyle(fontWeight = FontWeight.Bold)) { append("（${label(count)}）") }
    else -> append("（${label(count)}）")
  }
}

@Composable
internal fun ConfirmDeleteDialog(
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
