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
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedback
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
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

private const val PENDING_REORDER_TIMEOUT_MS = 2_000L

/** Scope for [ReorderableColumn] item content. */
interface ReorderableItemScope {
  /** Makes this element the handle that starts a drag of the enclosing item. */
  fun Modifier.dragHandle(): Modifier
}

internal data class DragSwapInput(
  val itemKey: Any,
  val initialOffset: Float,
  val heights: Map<Any, Int>,
  val gap: Float,
)

internal data class DisplacedShift(
  val key: Any,
  val delta: Float,
)

internal data class DragSwapStep<T>(
  val order: List<T>,
  val offset: Float,
  val displacedShifts: List<DisplacedShift>,
) {
  val changed: Boolean get() = displacedShifts.isNotEmpty()
}

/**
 * Reconciles a local drag order against the latest upstream [latestItems]: drops deleted items,
 * replaces surviving items with their latest instances, and appends any newly inserted items.
 */
internal fun <T> reconcileReorderList(
  localOrder: List<T>,
  latestItems: List<T>,
  key: (T) -> Any,
): List<T> {
  val latestByKey = latestItems.associateBy(key)
  val kept = localOrder.mapNotNull { latestByKey[key(it)] }
  val keptKeys = kept.mapTo(HashSet(kept.size), key)
  val added = latestItems.filter { key(it) !in keptKeys }
  return kept + added
}

/**
 * Applies a single drag step in one direction only so an exact midpoint (`offset == step / 2f`)
 * cannot oscillate back and forth in the same frame.
 */
internal fun <T> computeDragSwapStep(
  currentOrder: List<T>,
  input: DragSwapInput,
  key: (T) -> Any,
): DragSwapStep<T>? {
  val order = currentOrder.toMutableList()
  var index = order.indexOfFirst { key(it) == input.itemKey }
  if (index < 0) return null
  val draggedHeight = input.heights[input.itemKey] ?: 0
  var offset = input.initialOffset
  val shifts = mutableListOf<DisplacedShift>()

  if (offset != 0f) {
    val direction = if (offset > 0f) 1 else -1
    while (offset * direction > 0f) {
      val neighborIndex = index + direction
      if (neighborIndex !in order.indices) break
      val neighborKey = key(order[neighborIndex])
      val step = (input.heights[neighborKey] ?: break) + input.gap
      if (offset * direction < step / 2f) break
      order.add(neighborIndex, order.removeAt(index))
      offset -= step * direction
      shifts += DisplacedShift(neighborKey, (draggedHeight + input.gap) * direction)
      index = neighborIndex
    }
  }

  if (index == 0) offset = offset.coerceAtLeast(0f)
  if (index == order.lastIndex) offset = offset.coerceAtMost(0f)
  return DragSwapStep(order = order, offset = offset, displacedShifts = shifts)
}

/**
 * Decides whether dropping [reconciledKeys] should emit `onReorder` given the upstream
 * [persistedKeys] and any in-flight [lastSubmittedKeys] that has not yet been echoed back.
 */
internal fun shouldSubmitReorder(
  reconciledKeys: List<Any>,
  persistedKeys: List<Any>,
  lastSubmittedKeys: List<Any>?,
): Boolean = reconciledKeys != (lastSubmittedKeys ?: persistedKeys)

/**
 * Decides whether an upstream emission with [incomingKeys] should clear the held local order
 * while idle (not actively dragging).
 */
internal fun shouldClearLocalOrder(
  incomingKeys: List<Any>,
  pendingKeys: List<Any>?,
): Boolean = pendingKeys == null ||
  incomingKeys == pendingKeys ||
  incomingKeys.size != pendingKeys.size ||
  incomingKeys.toSet() != pendingKeys.toSet()

@Stable
private class ReorderColumnState<T>(
  private val scope: CoroutineScope,
  private val haptic: HapticFeedback,
  initialItems: List<T>,
  initialKey: (T) -> Any,
  initialOnReorder: (List<T>) -> Unit,
  initialSpacingPx: Float,
) {
  var currentItems: List<T> = initialItems
  var currentKey: (T) -> Any = initialKey
  var currentOnReorder: (List<T>) -> Unit = initialOnReorder
  var currentSpacingPx: Float = initialSpacingPx

  var localOrder by mutableStateOf<List<T>?>(null)
  var lastSubmittedKeys by mutableStateOf<List<Any>?>(null)
  var draggingKey by mutableStateOf<Any?>(null)
  var dragOffset by mutableFloatStateOf(0f)
  val heights = HashMap<Any, Int>()
  val displacements = HashMap<Any, Animatable<Float, AnimationVector1D>>()

  fun displayed(items: List<T>): List<T> = localOrder ?: items

  fun onItemsChanged(items: List<T>) {
    val incomingKeys = items.map(currentKey)
    val activeDrag = draggingKey
    if (activeDrag != null && activeDrag !in incomingKeys) {
      draggingKey = null
      dragOffset = 0f
    }
    val existingLocal = localOrder ?: return
    if (draggingKey != null) {
      localOrder = reconcileReorderList(existingLocal, items, currentKey)
      return
    }
    if (shouldClearLocalOrder(incomingKeys, lastSubmittedKeys)) {
      localOrder = null
      lastSubmittedKeys = null
    }
  }

  fun clearExpiredPending(expectedPending: List<Any>) {
    if (draggingKey == null && lastSubmittedKeys == expectedPending) {
      localOrder = null
      lastSubmittedKeys = null
    }
  }

  fun startDrag(itemKey: Any) {
    if (draggingKey != null) return
    localOrder = reconcileReorderList(localOrder ?: currentItems, currentItems, currentKey)
    draggingKey = itemKey
    val anim = displacements[itemKey]
    val residualOffset = anim?.value ?: 0f
    // Seed dragOffset from any in-flight drop animation and snap that Animatable back to 0.
    dragOffset = residualOffset
    if (anim != null && residualOffset != 0f) {
      scope.launch(start = CoroutineStart.UNDISPATCHED) { anim.snapTo(0f) }
    }
    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
  }

  fun drag(itemKey: Any, deltaY: Float) {
    if (draggingKey != itemKey) return
    val currentOrder = localOrder ?: return
    val step = computeDragSwapStep(
      currentOrder = currentOrder,
      input = DragSwapInput(
        itemKey = itemKey,
        initialOffset = dragOffset + deltaY,
        heights = heights,
        gap = currentSpacingPx,
      ),
      key = currentKey,
    ) ?: return
    if (step.changed) {
      step.displacedShifts.forEach { shiftItem ->
        displacements[shiftItem.key]?.let { anim -> shift(scope, anim, shiftItem.delta) }
      }
      localOrder = step.order
      haptic.performHapticFeedback(HapticFeedbackType.SegmentFrequentTick)
    }
    dragOffset = step.offset
  }

  fun endDrag(itemKey: Any) {
    if (draggingKey != itemKey) return
    val order = localOrder
    draggingKey = null
    // Let the dropped item settle into its slot instead of jumping.
    displacements[itemKey]?.let { anim -> shift(scope, anim, dragOffset) }
    dragOffset = 0f
    if (order == null) return
    val reconciled = reconcileReorderList(order, currentItems, currentKey)
    val reconciledKeys = reconciled.map(currentKey)
    val persistedKeys = currentItems.map(currentKey)
    if (shouldSubmitReorder(reconciledKeys, persistedKeys, lastSubmittedKeys)) {
      lastSubmittedKeys = reconciledKeys
      localOrder = reconciled
      currentOnReorder(reconciled)
    } else {
      localOrder = if (lastSubmittedKeys == null) null else reconciled
    }
  }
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
  val state = remember(scope, haptic) {
    ReorderColumnState(scope, haptic, items, key, onReorder, spacingPx)
  }.apply {
    currentItems = items
    currentKey = key
    currentOnReorder = onReorder
    currentSpacingPx = spacingPx
  }

  LaunchedEffect(items) { state.onItemsChanged(items) }

  // Restart fallback timer whenever pending submission changes or a drag ends.
  LaunchedEffect(state.lastSubmittedKeys, state.draggingKey) {
    val pending = state.lastSubmittedKeys ?: return@LaunchedEffect
    if (state.draggingKey != null) return@LaunchedEffect
    delay(PENDING_REORDER_TIMEOUT_MS)
    state.clearExpiredPending(pending)
  }

  Column(modifier = modifier, verticalArrangement = Arrangement.spacedBy(spacing)) {
    state.displayed(items).forEachIndexed { index, item ->
      val itemKey = key(item)
      key(itemKey) {
        val displacement = remember { Animatable(0f) }
        DisposableEffect(itemKey) {
          state.displacements[itemKey] = displacement
          onDispose {
            if (state.displacements[itemKey] === displacement) {
              state.displacements.remove(itemKey)
              state.heights.remove(itemKey)
            }
          }
        }
        val isDragging = state.draggingKey == itemKey
        val itemScope = remember(itemKey, state) {
          object : ReorderableItemScope {
            override fun Modifier.dragHandle(): Modifier = pointerInput(itemKey) {
              detectDragGestures(
                onDragStart = { state.startDrag(itemKey) },
                onDragEnd = { state.endDrag(itemKey) },
                onDragCancel = { state.endDrag(itemKey) },
                onDrag = { change, amount ->
                  change.consume()
                  state.drag(itemKey, amount.y)
                },
              )
            }
          }
        }
        Box(
          modifier = Modifier
            .onSizeChanged { state.heights[itemKey] = it.height }
            .zIndex(if (isDragging) 1f else 0f)
            .graphicsLayer {
              translationY = if (isDragging) state.dragOffset else displacement.value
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
