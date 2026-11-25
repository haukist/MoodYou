package io.github.haukist.moodyou.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.media.VoiceMemoController
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.util.Locale

private val NoPlaybackState: StateFlow<String?> = MutableStateFlow(null)

@Composable
fun VoiceMemoPlayerBar(
  relativePath: String,
  durationMs: Long,
  controller: VoiceMemoController?,
  modifier: Modifier = Modifier,
  onRemove: (() -> Unit)? = null,
) {
  val playingPath by (controller?.playingPathState ?: NoPlaybackState).collectAsState()
  val isPlaying = controller != null && playingPath == relativePath
  var progress by remember(relativePath) { mutableFloatStateOf(0f) }

  LaunchedEffect(isPlaying, controller) {
    progress = 0f
    if (!isPlaying || controller == null) return@LaunchedEffect
    while (true) {
      progress = controller.currentProgressFraction()
      delay(80L)
    }
  }

  Surface(
    shape = RoundedCornerShape(16.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.45f)),
    modifier = modifier.fillMaxWidth(),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
      FilledTonalIconButton(
        onClick = {
          controller?.togglePlayback(relativePath)
        },
        shape = CircleShape,
        modifier = Modifier.size(34.dp),
      ) {
        Icon(
          imageVector = if (isPlaying) Icons.Rounded.Stop else Icons.Rounded.PlayArrow,
          contentDescription = if (isPlaying) "停止" else "再生",
          modifier = Modifier.size(18.dp),
        )
      }

      Spacer(Modifier.width(10.dp))

      Column(modifier = Modifier.weight(1f)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          Icon(
            imageVector = Icons.Rounded.GraphicEq,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(16.dp),
          )
          Spacer(Modifier.width(4.dp))
          Text(
            text = "音声メモ・${formatDuration(durationMs)}",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Medium,
          )
        }
        if (isPlaying) {
          LinearProgressIndicator(
            progress = { progress },
            modifier = Modifier
              .fillMaxWidth()
              .padding(top = 4.dp),
          )
        }
      }

      if (onRemove != null) {
        IconButton(onClick = onRemove, modifier = Modifier.size(32.dp)) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "音声メモを削除",
            modifier = Modifier.size(16.dp),
          )
        }
      }
    }
  }
}

fun formatDuration(durationMs: Long): String {
  val totalSec = (durationMs / 1000L).coerceAtLeast(1L)
  val min = totalSec / 60L
  val sec = totalSec % 60L
  return String.format(Locale.US, "%d:%02d", min, sec)
}
