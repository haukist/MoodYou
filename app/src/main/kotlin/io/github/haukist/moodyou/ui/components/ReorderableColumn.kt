package io.github.haukist.moodyou.ui.components

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.AnimationVector1D
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.zIndex
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.launch

/** Scope for [ReorderableColumn] item content. */
interface ReorderableItemScope {
  /** Makes this element the handle that starts a drag of the enclosing item. */
  fun Modifier.dragHandle(): Modifier
}

/**
 * A non-lazy [Column] whose items can be reordered by dragging an element marked with
 * [ReorderableItemScope.dragHandle]. Meant for short lists (a group's activities, a dialog of
 * groups); it does not auto-scroll an enclosing scroll container.
 *
 * The dragged order is shown locally until [items] changes (e.g. the database emits the persisted
 * order), so the list does not flash back to the old order after a drop.
 *
 * @param onReorder called once per drop with the new order, only when it actually changed.
 */
@Composable
fun <T> ReorderableColumn(
  items: List<T>,
  key: (T) -> Any,
  onReorder: (List<T>) -> Unit,
  modifier: Modifier = Modifier,
  spacing: Dp = 0.dp,
  itemContent: @Composable ReorderableItemScope.(index: Int, item: T, isDragging: Boolean) -> Unit,
) {
  val spacingPx = with(LocalDensity.current) { spacing.toPx() }
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val currentItems by rememberUpdatedState(items)
  val currentKey by rememberUpdatedState(key)
  val currentOnReorder by rememberUpdatedState(onReorder)
  val currentSpacingPx by rememberUpdatedState(spacingPx)

  var localOrder by remember { mutableStateOf<List<T>?>(null) }
  var draggingKey by remember { mutableStateOf<Any?>(null) }
  var dragOffset by remember { mutableFloatStateOf(0f) }
  val heights = remember { HashMap<Any, Int>() }
  val displacements = remember { HashMap<Any, Animatable<Float, AnimationVector1D>>() }

  // Once the source list changes (normally the persisted order arriving), drop the local copy.
  LaunchedEffect(items) {
    if (draggingKey == null) localOrder = null
  }

  val displayed = localOrder ?: items

  fun startDrag(itemKey: Any) {
    if (draggingKey != null) return
    localOrder = localOrder ?: currentItems
    draggingKey = itemKey
    dragOffset = 0f
    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
  }

  fun drag(itemKey: Any, deltaY: Float) {
    if (draggingKey != itemKey) return
    val order = localOrder?.toMutableList() ?: return
    var index = order.indexOfFirst { currentKey(it) == itemKey }
    if (index < 0) return
    val gap = currentSpacingPx
    val draggedHeight = heights[itemKey] ?: 0
    var offset = dragOffset + deltaY
    var changed = false
    while (offset > 0f && index < order.lastIndex) {
      val nextKey = currentKey(order[index + 1])
      val step = (heights[nextKey] ?: break) + gap
      if (offset < step / 2f) break
      order.add(index + 1, order.removeAt(index))
      offset -= step
      displacements[nextKey]?.let { anim -> shift(scope, anim, draggedHeight + gap) }
      index++
      changed = true
    }
    while (offset < 0f && index > 0) {
      val prevKey = currentKey(order[index - 1])
      val step = (heights[prevKey] ?: break) + gap
      if (-offset < step / 2f) break
      order.add(index - 1, order.removeAt(index))
      offset += step
      displacements[prevKey]?.let { anim -> shift(scope, anim, -(draggedHeight + gap)) }
      index--
      changed = true
    }
    if (index == 0) offset = offset.coerceAtLeast(0f)
    if (index == order.lastIndex) offset = offset.coerceAtMost(0f)
    if (changed) {
      localOrder = order
      haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    dragOffset = offset
  }

  fun endDrag(itemKey: Any) {
    if (draggingKey != itemKey) return
    val order = localOrder
    draggingKey = null
    // Let the dropped item settle into its slot instead of jumping.
    displacements[itemKey]?.let { anim -> shift(scope, anim, dragOffset) }
    dragOffset = 0f
    if (order != null && order.map(currentKey) != currentItems.map(currentKey)) {
      currentOnReorder(order)
    } else {
      localOrder = null
    }
  }

  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
    displayed.forEachIndexed { index, item ->
      val itemKey = key(item)
      key(itemKey) {
        val displacement = remember { Animatable(0f) }
        displacements[itemKey] = displacement
        val isDragging = draggingKey == itemKey
        val itemScope = remember {
          object : ReorderableItemScope {
            override fun Modifier.dragHandle(): Modifier = pointerInput(itemKey) {
              detectDragGestures(
                onDragStart = { startDrag(itemKey) },
                onDragEnd = { endDrag(itemKey) },
                onDragCancel = { endDrag(itemKey) },
                onDrag = { change, amount ->
                  change.consume()
                  drag(itemKey, amount.y)
                },
              )
            }
          }
        }
        Box(
          modifier = Modifier
            .onSizeChanged { heights[itemKey] = it.height }
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
              translationY = if (isDragging) dragOffset else displacement.value
            },
        ) {
          itemScope.itemContent(index, item, isDragging)
        }
      }
    }
  }
}

private fun shift(
  scope: CoroutineScope,
  anim: Animatable<Float, AnimationVector1D>,
  from: Float,
) {
  // Undispatched so the snap lands in the same frame as the layout change it compensates for.
  scope.launch(start = CoroutineStart.UNDISPATCHED) {
    anim.snapTo(anim.value + from)
    anim.animateTo(0f, spring(stiffness = Spring.StiffnessMediumLow))
  }
}
