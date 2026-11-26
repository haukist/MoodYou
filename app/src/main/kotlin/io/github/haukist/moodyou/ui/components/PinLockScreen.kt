package io.github.haukist.moodyou.ui.components

import android.os.SystemClock
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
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
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.Stable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.domain.AppLockPolicy
import io.github.haukist.moodyou.domain.PinVerificationResult
import io.github.haukist.moodyou.ui.theme.springPressScale
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.roundToInt

sealed interface PinEntryOutcome {
  data object Accepted : PinEntryOutcome
  data class Rejected(val message: String) : PinEntryOutcome
  data class LockedOut(val remainingMillis: Long) : PinEntryOutcome
  data object Unavailable : PinEntryOutcome
}

internal fun PinVerificationResult.toPinEntryOutcome(): PinEntryOutcome = when (this) {
  PinVerificationResult.Success -> PinEntryOutcome.Accepted
  is PinVerificationResult.Invalid -> PinEntryOutcome.Rejected(
    if (remainingAttemptsBeforeLockout > 0) {
      "PINが一致しません（あと${remainingAttemptsBeforeLockout}回）"
    } else {
      "PINが一致しません"
    },
  )
  is PinVerificationResult.LockedOut -> PinEntryOutcome.LockedOut(remainingMillis)
  PinVerificationResult.Unavailable -> PinEntryOutcome.Unavailable
  PinVerificationResult.CredentialsCorrupted -> PinEntryOutcome.Rejected("PIN設定に不整合があります")
  PinVerificationResult.Stale -> PinEntryOutcome.Rejected("もう一度入力してください")
  PinVerificationResult.Error -> PinEntryOutcome.Rejected("認証に失敗しました。もう一度お試しください")
}

@Immutable
data class PinLockActions(
  val onPinEntered: suspend (String) -> PinEntryOutcome,
  val onBiometricClick: (() -> Unit)? = null,
  val onCancel: (() -> Unit)? = null,
)

@Immutable
private data class PinKeypadActions(
  val onDigit: (String) -> Unit,
  val onBackspace: () -> Unit,
  val onBiometricClick: (() -> Unit)?,
  val onCancel: (() -> Unit)?,
)

@Immutable
private data class PinHeaderDisplay(
  val title: String,
  val message: String,
  val isError: Boolean,
)

/**
 * Pure Compose-state machine driving PIN entry, live lockout gating, and submission outcomes.
 * Accepts an injectable [elapsedClock] so state transitions can be tested deterministically on JVM.
 */
@Stable
class PinEntryState(
  private val elapsedClock: () -> Long,
  initialDeadlineElapsedMs: Long = 0L,
  private val unavailableMessage: String = "PIN設定を確認しています。もう一度お試しください",
  private val onPinEntered: suspend (String) -> PinEntryOutcome,
) {
  var pin by mutableStateOf("")
    private set
  var errorText by mutableStateOf<String?>(null)
    private set
  var shakeTrigger by mutableIntStateOf(0)
    private set
  var isVerifying by mutableStateOf(false)
    private set
  var deadlineElapsedMs by mutableLongStateOf(initialDeadlineElapsedMs)
    private set
  var remainingLockoutMillis by mutableLongStateOf(
    computeRemaining(initialDeadlineElapsedMs, elapsedClock()),
  )
    private set

  private var lastParentDeadlineElapsedMs: Long = initialDeadlineElapsedMs
  private var verifyInFlight = false

  val isLockedOut: Boolean
    get() = remainingLockoutMillis > 0L

  val keypadEnabled: Boolean
    get() = !isVerifying && !isLockedOut

  fun syncParentDeadline(parentDeadlineElapsedMs: Long) {
    if (parentDeadlineElapsedMs > 0L) {
      deadlineElapsedMs = maxOf(deadlineElapsedMs, parentDeadlineElapsedMs)
      refreshRemainingLockout()
    } else if (lastParentDeadlineElapsedMs > 0L) {
      deadlineElapsedMs = 0L
      remainingLockoutMillis = 0L
    }
    lastParentDeadlineElapsedMs = parentDeadlineElapsedMs
  }

  fun refreshRemainingLockout(): Long {
    val remaining = computeRemaining(deadlineElapsedMs, elapsedClock())
    remainingLockoutMillis = remaining
    return remaining
  }

  fun onBackspace() {
    refreshRemainingLockout()
    if (!keypadEnabled || pin.isEmpty()) return
    pin = pin.dropLast(1)
  }

  /**
   * Appends [digit]. Once [AppLockPolicy.PIN_LENGTH] is reached, enters verifying state
   * synchronously so neither extra digits nor backspace can race before submission starts.
   */
  fun appendDigit(digit: String): String? {
    refreshRemainingLockout()
    if (!keypadEnabled || pin.length >= AppLockPolicy.PIN_LENGTH) return null
    errorText = null
    val next = pin + digit
    pin = next
    if (next.length == AppLockPolicy.PIN_LENGTH) {
      isVerifying = true
      return next
    }
    return null
  }

  suspend fun submitCompletedPin(completedPin: String) {
    if (verifyInFlight) return
    if (completedPin.length != AppLockPolicy.PIN_LENGTH) {
      isVerifying = false
      return
    }
    verifyInFlight = true
    isVerifying = true
    try {
      applyOutcome(onPinEntered(completedPin))
    } catch (e: CancellationException) {
      throw e
    } catch (_: Exception) {
      rejectPin("認証エラーが発生しました")
    } finally {
      verifyInFlight = false
      isVerifying = false
    }
  }

  fun displayedMessage(subtitle: String): String {
    if (isLockedOut) {
      val seconds = (remainingLockoutMillis + 999L) / 1000L
      return "試行回数の上限に達しました。あと${seconds}秒お待ちください"
    }
    errorText?.let { return it }
    return subtitle
  }

  private fun applyOutcome(outcome: PinEntryOutcome) {
    when (outcome) {
      PinEntryOutcome.Accepted -> {
        pin = ""
        errorText = null
      }
      is PinEntryOutcome.Rejected -> rejectPin(outcome.message)
      is PinEntryOutcome.LockedOut -> applyLockout(outcome.remainingMillis)
      PinEntryOutcome.Unavailable -> rejectPin(unavailableMessage)
    }
  }

  private fun rejectPin(message: String) {
    pin = ""
    shakeTrigger++
    errorText = message
  }

  private fun applyLockout(remainingMillis: Long) {
    pin = ""
    shakeTrigger++
    errorText = null
    val clamped = remainingMillis.coerceAtLeast(0L)
    val nowElapsed = elapsedClock()
    deadlineElapsedMs = maxOf(deadlineElapsedMs, AppLockPolicy.saturatingAdd(nowElapsed, clamped))
    remainingLockoutMillis = clamped
  }

  private companion object {
    fun computeRemaining(deadlineElapsedMs: Long, nowElapsedMs: Long): Long =
      if (deadlineElapsedMs > 0L) (deadlineElapsedMs - nowElapsedMs).coerceAtLeast(0L) else 0L
  }
}

@Composable
private fun rememberPinEntryState(
  lockoutDeadlineElapsedMs: Long,
  onPinEntered: suspend (String) -> PinEntryOutcome,
): PinEntryState {
  val latestOnPinEntered by rememberUpdatedState(onPinEntered)
  val state = remember {
    PinEntryState(
      elapsedClock = SystemClock::elapsedRealtime,
      initialDeadlineElapsedMs = lockoutDeadlineElapsedMs,
      onPinEntered = { latestOnPinEntered(it) },
    )
  }
  LaunchedEffect(lockoutDeadlineElapsedMs) {
    state.syncParentDeadline(lockoutDeadlineElapsedMs)
  }
  return state
}

@Composable
fun PinLockScreen(
  actions: PinLockActions,
  title: String = "PINを入力してください",
  subtitle: String = "プライバシー保護のためロックされています",
  lockoutDeadlineElapsedMs: Long = 0L,
) {
  val scope = rememberCoroutineScope()
  val state = rememberPinEntryState(lockoutDeadlineElapsedMs, actions.onPinEntered)
  val shakeOffset = remember { Animatable(0f) }
  BackHandler(enabled = state.isVerifying) {}
  PinLockEffects(state = state, shakeOffset = shakeOffset)

  Surface(
    modifier = Modifier.fillMaxSize(),
    color = MaterialTheme.colorScheme.background,
  ) {
    // At least viewport height so SpaceBetween still spreads header and keypad on tall screens,
    // while landscape or large font sizes scroll instead of clipping the keypad.
    BoxWithConstraints(modifier = Modifier.fillMaxSize().systemBarsPadding()) {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .heightIn(min = maxHeight)
          .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.SpaceBetween,
      ) {
        PinLockHeader(
          display = PinHeaderDisplay(
            title = title,
            message = state.displayedMessage(subtitle),
            isError = state.isLockedOut || state.errorText != null,
          ),
          enteredCount = state.pin.length,
          shakeOffsetPx = shakeOffset.value,
        )
        PinKeypad(
          keypadEnabled = state.keypadEnabled,
          canBackspace = state.keypadEnabled && state.pin.isNotEmpty(),
          idleEnabled = !state.isVerifying,
          actions = PinKeypadActions(
            onDigit = { digit ->
              state.appendDigit(digit)?.let { completed ->
                scope.launch { state.submitCompletedPin(completed) }
              }
            },
            onBackspace = state::onBackspace,
            onBiometricClick = actions.onBiometricClick,
            onCancel = actions.onCancel,
          ),
        )
      }
    }
  }
}

@Composable
private fun PinLockEffects(
  state: PinEntryState,
  shakeOffset: Animatable<Float, *>,
) {
  LaunchedEffect(state.deadlineElapsedMs) {
    if (state.deadlineElapsedMs <= 0L) {
      state.refreshRemainingLockout()
      return@LaunchedEffect
    }
    while (true) {
      val remaining = state.refreshRemainingLockout()
      if (remaining <= 0L) break
      delay(minOf(remaining, 500L))
    }
  }

  LaunchedEffect(state.shakeTrigger) {
    if (state.shakeTrigger > 0) {
      val sequence = listOf(-26f, 26f, -18f, 18f, -8f, 0f)
      for (target in sequence) {
        shakeOffset.animateTo(
          targetValue = target,
          animationSpec = spring(dampingRatio = 0.45f, stiffness = 2200f),
        )
      }
    }
  }
}

@Composable
private fun PinLockHeader(
  display: PinHeaderDisplay,
  enteredCount: Int,
  shakeOffsetPx: Float,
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
      text = display.title,
      style = MaterialTheme.typography.headlineSmall,
      fontWeight = FontWeight.Bold,
    )
    Spacer(Modifier.height(6.dp))
    Text(
      text = display.message,
      style = MaterialTheme.typography.bodyMedium,
      textAlign = TextAlign.Center,
      color = if (display.isError) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Spacer(Modifier.height(28.dp))
    PinDots(enteredCount = enteredCount, shakeOffsetPx = shakeOffsetPx)
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun PinDots(
  enteredCount: Int,
  shakeOffsetPx: Float,
) {
  Row(
    modifier = Modifier.offset { IntOffset(shakeOffsetPx.roundToInt(), 0) },
    horizontalArrangement = Arrangement.spacedBy(18.dp),
  ) {
    repeat(AppLockPolicy.PIN_LENGTH) { index ->
      val filled = index < enteredCount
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
            else MaterialTheme.colorScheme.surfaceContainerHighest,
          ),
      )
    }
  }
}

@Composable
private fun PinKeypad(
  keypadEnabled: Boolean,
  canBackspace: Boolean,
  idleEnabled: Boolean,
  actions: PinKeypadActions,
) {
  val rows = remember {
    listOf(
      listOf("1", "2", "3"),
      listOf("4", "5", "6"),
      listOf("7", "8", "9"),
    )
  }
  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(14.dp),
  ) {
    for (row in rows) {
      Row(horizontalArrangement = Arrangement.spacedBy(24.dp)) {
        row.forEach { digit ->
          PinKeyButton(
            label = digit,
            enabled = keypadEnabled,
            onClick = { actions.onDigit(digit) },
          )
        }
      }
    }
    PinKeypadBottomRow(
      keypadEnabled = keypadEnabled,
      canBackspace = canBackspace,
      actions = actions,
    )
    PinBottomActions(
      actionsEnabled = idleEnabled,
      onBiometricClick = actions.onBiometricClick,
      onCancel = actions.onCancel,
    )
  }
}

@Composable
private fun PinKeypadBottomRow(
  keypadEnabled: Boolean,
  canBackspace: Boolean,
  actions: PinKeypadActions,
) {
  Row(
    horizontalArrangement = Arrangement.spacedBy(24.dp),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    // The biometric entry point is the labeled button below the keypad (PinBottomActions).
    Spacer(Modifier.size(72.dp))

    PinKeyButton(
      label = "0",
      enabled = keypadEnabled,
      onClick = { actions.onDigit("0") },
    )

    BackspaceKeyButton(enabled = canBackspace, onClick = actions.onBackspace)
  }
}

@Composable
private fun BackspaceKeyButton(
  enabled: Boolean,
  onClick: () -> Unit,
) {
  CircleKeyButton(
    enabled = enabled,
    containerColor = MaterialTheme.colorScheme.surfaceContainerHigh,
    onClick = onClick,
  ) {
    Icon(
      imageVector = Icons.AutoMirrored.Rounded.Backspace,
      contentDescription = "1文字削除",
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun PinBottomActions(
  actionsEnabled: Boolean,
  onBiometricClick: (() -> Unit)?,
  onCancel: (() -> Unit)?,
) {
  if (onCancel != null) {
    TextButton(enabled = actionsEnabled, onClick = onCancel) {
      Text("キャンセル")
    }
  } else if (onBiometricClick != null) {
    FilledTonalButton(
      enabled = actionsEnabled,
      onClick = onBiometricClick,
      modifier = Modifier.fillMaxWidth(0.7f),
    ) {
      Icon(Icons.Rounded.Fingerprint, contentDescription = null)
      Spacer(Modifier.size(8.dp))
      Text("生体認証を使う")
    }
  }
}

@Composable
private fun PinKeyButton(
  label: String,
  enabled: Boolean,
  onClick: () -> Unit,
) {
  CircleKeyButton(
    enabled = enabled,
    containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    onClick = onClick,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.headlineSmall,
      fontWeight = FontWeight.SemiBold,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun CircleKeyButton(
  enabled: Boolean,
  containerColor: Color,
  onClick: () -> Unit,
  content: @Composable BoxScope.() -> Unit,
) {
  Surface(
    enabled = enabled,
    onClick = onClick,
    shape = CircleShape,
    color = containerColor,
    modifier = Modifier
      .size(72.dp)
      .alpha(if (enabled) 1f else 0.45f)
      .springPressScale(pressedScale = if (enabled) 0.88f else 1f),
  ) {
    Box(contentAlignment = Alignment.Center, content = content)
  }
}
