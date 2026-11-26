package io.github.haukist.moodyou.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp

/** Grid of every [ActivityIconCatalog] icon; the one matching [selectedIconKey] is highlighted. */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ActivityIconPicker(
  selectedIconKey: String,
  onSelect: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  FlowRow(
    modifier = modifier,
    horizontalArrangement = Arrangement.spacedBy(8.dp),
    verticalArrangement = Arrangement.spacedBy(8.dp),
  ) {
    ActivityIconCatalog.options.forEach { opt ->
      key(opt.key) {
        val picked = opt.key == selectedIconKey
        // The selectable Surface reports the selected state to accessibility services.
        Surface(
          selected = picked,
          onClick = { onSelect(opt.key) },
          shape = CircleShape,
          color = if (picked) {
            MaterialTheme.colorScheme.primaryContainer
          } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
          },
          modifier = Modifier.size(40.dp),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = opt.icon,
              contentDescription = opt.label,
              tint = if (picked) {
                MaterialTheme.colorScheme.onPrimaryContainer
              } else {
                MaterialTheme.colorScheme.onSurfaceVariant
              },
              modifier = Modifier.size(20.dp),
            )
          }
        }
      }
    }
  }
}
