package io.github.haukist.moodyou.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Backspace
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.ui.theme.springPressScale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun PinLockScreen(
  title: String = "PINを入力してください",
  subtitle: String = "プライバシー保護のためロックされています",
  showBiometricButton: Boolean = false,
  onBiometricClick: () -> Unit = {},
  onPinEntered: (String) -> Boolean,
  onCancel: (() -> Unit)? = null,
) {
  var pin by remember { mutableStateOf("") }
  var errorText by remember { mutableStateOf<String?>(null) }
  val shakeOffset = remember { Animatable(0f) }

  LaunchedEffect(errorText) {
    if (errorText != null) {
      val sequence = listOf(-26f, 26f, -18f, 18f, -8f, 0f)
      for (target in sequence) {
        shakeOffset.animateTo(
          targetValue = target,
          animationSpec = spring(dampingRatio = 0.45f, stiffness = 2200f),
        )
      }
    }
  }

  Surface(
    modifier = Modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background,
  ) {
    Column(
      modifier = Modifier
        .fillMaxSize()
        .systemBarsPadding()
        .padding(horizontal = 32.dp, vertical = 48.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.SpaceBetween,
    ) {
      Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Spacer(Modifier.height(16.dp))
        Box(
          modifier = Modifier
            .size(72.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.primaryContainer),
          contentAlignment = Alignment.Center,
        ) {
          Icon(
            imageVector = Icons.Rounded.Lock,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.size(34.dp),
          )
        }
        Spacer(Modifier.height(20.dp))
        Text(
          text = title,
          style = MaterialTheme.typography.headlineSmall,
          fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.height(6.dp))
        Text(
          text = errorText ?: subtitle,
          style = MaterialTheme.typography.bodyMedium,
          color = if (errorText != null) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Spacer(Modifier.height(28.dp))

        Row(
          modifier = Modifier.offset { IntOffset(shakeOffset.value.roundToInt(), 0) },
          horizontalArrangement = Arrangement.spacedBy(18.dp),
        ) {
          repeat(4) { index ->
            val filled = index < pin.length
            val dotScale by animateFloatAsState(
              targetValue = if (filled) 1.25f else 1f,
              animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
              label = "pinDot",
            )
            Box(
              modifier = Modifier
                .size(16.dp)
                .graphicsLayer {
                  scaleX = dotScale
                  scaleY = dotScale
                }
                .clip(CircleShape)
                .background(
                  if (filled) MaterialTheme.colorScheme.primary
                  else MaterialTheme.colorScheme.surfaceContainerHighest
                ),
            )
          }
        }
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        val rows = listOf(
          listOf("1", "2", "3"),
          listOf("4", "5", "6"),
          listOf("7", "8", "9"),
        )
        for (row in rows) {
          Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
            row.forEach { digit ->
              PinKeyButton(
                label = digit,
                onClick = {
                  if (pin.length < 4) {
                    errorText = null
                    val next = pin + digit
                    if (next.length == 4) {
                      val accepted = onPinEntered(next)
                      if (!accepted) {
                        errorText = "PINが一致しません"
                        pin = ""
                      } else {
                        pin = ""
                      }
                    } else {
                      pin = next
                    }
                  }
                },
              )
            }
          }
        }

        Row(
          horizontalArrangement = Arrangement.spacedBy(24.dp),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (showBiometricButton) {
            Surface(
              onClick = onBiometricClick,
              shape = CircleShape,
              color = MaterialTheme.colorScheme.primaryContainer,
              modifier = Modifier
                .size(72.dp)
                .springPressScale(),
            ) {
              Box(contentAlignment = Alignment.Center) {
                Icon(
                  imageVector = Icons.Rounded.Fingerprint,
                  contentDescription = "生体認証でロック解除",
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.size(30.dp),
                )
              }
            }
          } else {
            Spacer(Modifier.size(72.dp))
          }

          PinKeyButton(
            label = "0",
            onClick = {
              if (pin.length < 4) {
                errorText = null
                val next = pin + "0"
                if (next.length == 4) {
                  val accepted = onPinEntered(next)
                  if (!accepted) {
                    errorText = "PINが一致しません"
                    pin = ""
                  } else {
                    pin = ""
                  }
                } else {
                  pin = next
                }
              }
            },
          )

          Surface(
            onClick = {
              if (pin.isNotEmpty()) {
                pin = pin.dropLast(1)
              }
            },
            shape = CircleShape,
            color = MaterialTheme.colorScheme.surfaceContainerHigh,
            modifier = Modifier
              .size(72.dp)
              .springPressScale(),
          ) {
            Box(contentAlignment = Alignment.Center) {
              Icon(
                imageVector = Icons.AutoMirrored.Rounded.Backspace,
                contentDescription = "1文字削除",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }

        if (onCancel != null) {
          TextButton(onClick = onCancel) {
            Text("キャンセル")
          }
        } else if (showBiometricButton) {
          FilledTonalButton(
            onClick = onBiometricClick,
            modifier = Modifier.fillMaxWidth(0.7f),
          ) {
            Icon(Icons.Rounded.Fingerprint, contentDescription = null)
            Spacer(Modifier.size(8.dp))
            Text("生体認証を使う")
          }
        }
      }
    }
  }
}

@Composable
private fun PinKeyButton(
  label: String,
  onClick: () -> Unit,
) {
  Surface(
    onClick = onClick,
    shape = CircleShape,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    modifier = Modifier
      .size(72.dp)
      .springPressScale(pressedScale = 0.88f),
  ) {
    Box(contentAlignment = Alignment.Center) {
      Text(
        text = label,
        style = MaterialTheme.typography.headlineSmall,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurface,
      )
    }
  }
}
