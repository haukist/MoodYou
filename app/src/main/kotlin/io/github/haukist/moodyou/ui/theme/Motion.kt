package io.github.haukist.moodyou.ui.theme

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.SuspendingPointerInputModifierNode
import androidx.compose.ui.input.pointer.changedToDownIgnoreConsumed
import androidx.compose.ui.layout.Measurable
import androidx.compose.ui.layout.MeasureResult
import androidx.compose.ui.layout.MeasureScope
import androidx.compose.ui.node.DelegatingNode
import androidx.compose.ui.node.LayoutModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.unit.Constraints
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
  @ReadOnlyComposable
  fun <T> fastSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastSpatialSpec()

  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  @ReadOnlyComposable
  fun <T> defaultSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.defaultSpatialSpec()

  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  @ReadOnlyComposable
  fun <T> slowSpatial(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.slowSpatialSpec()

  @OptIn(ExperimentalMaterial3ExpressiveApi::class)
  @Composable
  @ReadOnlyComposable
  fun <T> fastEffects(): FiniteAnimationSpec<T> = MaterialTheme.motionScheme.fastEffectsSpec()
}

/** Tactile spring-scale press feedback for cards, mood badges, and chips. */
fun Modifier.springPressScale(
  pressedScale: Float = 0.93f,
  enabled: Boolean = true,
): Modifier = if (enabled) this then SpringPressScaleElement(pressedScale) else this

private data class SpringPressScaleElement(
  val pressedScale: Float,
) : ModifierNodeElement<SpringPressScaleNode>() {
  override fun create(): SpringPressScaleNode = SpringPressScaleNode(pressedScale)

  override fun update(node: SpringPressScaleNode) {
    node.pressedScale = pressedScale
  }

  override fun InspectorInfo.inspectableProperties() {
    name = "springPressScale"
    properties["pressedScale"] = pressedScale
  }
}

private class SpringPressScaleNode(
  var pressedScale: Float,
) : DelegatingNode(), LayoutModifierNode {
  private val scale = Animatable(1f)

  init {
    delegate(
      SuspendingPointerInputModifierNode {
        awaitPointerEventScope {
          while (true) {
            var downEvent = awaitPointerEvent(pass = PointerEventPass.Initial)
            while (downEvent.changes.none { it.changedToDownIgnoreConsumed() }) {
              downEvent = awaitPointerEvent(pass = PointerEventPass.Initial)
            }
            coroutineScope.launch {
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
              coroutineScope.launch {
                scale.animateTo(
                  targetValue = 1f,
                  animationSpec = spring(dampingRatio = 0.5f, stiffness = 750f),
                )
              }
            }
          }
        }
      },
    )
  }

  override fun onAttach() {
    if (scale.value != 1f) {
      coroutineScope.launch { scale.snapTo(1f) }
    }
  }

  override fun MeasureScope.measure(
    measurable: Measurable,
    constraints: Constraints,
  ): MeasureResult {
    val placeable = measurable.measure(constraints)
    return layout(placeable.width, placeable.height) {
      placeable.placeWithLayer(0, 0) {
        scaleX = scale.value
        scaleY = scale.value
      }
    }
  }
}
