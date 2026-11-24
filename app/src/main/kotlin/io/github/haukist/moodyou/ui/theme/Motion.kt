package io.github.haukist.moodyou.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.input.pointer.pointerInput
import kotlinx.coroutines.launch

/** Centralized M3 Expressive Spring motion presets and tactile modifiers. */
object MoodYouMotion {
  fun <T> bouncySpring(): FiniteAnimationSpec<T> = spring(
    dampingRatio = Spring.DampingRatioMediumBouncy,
    stiffness = Spring.StiffnessMediumLow,
  )

  fun <T> snappySpring(): FiniteAnimationSpec<T> = spring(
    dampingRatio = 0.65f,
    stiffness = 750f,
  )

  fun <T> gentleSpring(): FiniteAnimationSpec<T> = spring(
    dampingRatio = 0.85f,
    stiffness = 380f,
  )

  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  fun <T> fastSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastSpatialSpec()

  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  fun <T> defaultSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultSpatialSpec()

  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  fun <T> slowSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.slowSpatialSpec()

  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  fun <T> fastEffects(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastEffectsSpec()
}

/** Tactile spring-scale press feedback for cards, mood badges, and chips. */
fun Modifier.springPressScale(
  pressedScale: Float = 0.93f,
  enabled: Boolean = true,
): Modifier = composed {
  if (!enabled) return@composed this
  val scale = remember { Animatable(1f) }
  val scope = rememberCoroutineScope()
  this
    .graphicsLayer {
      scaleX = scale.value
      scaleY = scale.value
    }
    .pointerInput(enabled) {
      awaitPointerEventScope {
        while (true) {
          var downEvent = awaitPointerEvent(pass = PointerEventPass.Initial)
          while (downEvent.changes.none { it.changedToDownIgnoreConsumed() }) {
            downEvent = awaitPointerEvent(pass = PointerEventPass.Initial)
          }
          scope.launch {
            scale.animateTo(
              targetValue = pressedScale,
              animationSpec = spring(dampingRatio = 0.65f, stiffness = 1100f),
            )
          }
          try {
            var activeEvent = downEvent
            while (activeEvent.changes.any { it.pressed }) {
              activeEvent = awaitPointerEvent(pass = PointerEventPass.Initial)
            }
          } finally {
            scope.launch {
              scale.animateTo(
                targetValue = 1f,
                animationSpec = spring(dampingRatio = 0.5f, stiffness = 750f),
              )
            }
          }
        }
      }
    }
}
