package io.github.haukist.moodyou.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.haukist.moodyou.MainActivity
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.domain.PinCredentialStatus
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.ui.theme.MoodYouDarkColorScheme
import io.github.haukist.moodyou.ui.theme.MoodYouLightColorScheme
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map

private val COMPACT_PLACEHOLDER_MAX_HEIGHT = 90.dp

internal fun mainActivityIntent(
  context: Context,
  targetRoute: String? = null,
): Intent = Intent(context, MainActivity::class.java).apply {
  flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
  if (!targetRoute.isNullOrBlank()) {
    putExtra(NotificationHelper.EXTRA_TARGET_ROUTE, targetRoute)
  }
}

internal suspend fun handleLockedWidgetAction(
  context: Context,
  glanceId: GlanceId,
  widget: GlanceAppWidget,
): Boolean {
  val app = context.applicationContext as? MoodYouApplication ?: return true
  val isPinProtected = try {
    app.preferencesRepository.readPinCredentialsStrict().status != PinCredentialStatus.DISABLED
  } catch (e: CancellationException) {
    throw e
  } catch (_: Exception) {
    true
  }
  if (!isPinProtected) {
    return false
  }
  runCatching { widget.update(context, glanceId) }
  return true
}

@Composable
internal fun <T> WidgetPinGate(
  context: Context,
  app: MoodYouApplication,
  title: String,
  initialLocked: Boolean,
  initialData: T?,
  loadData: suspend () -> T,
  content: @Composable (T) -> Unit,
) {
  val locked by remember(app) {
    app.preferencesRepository.pinLockConfigUpdates
      .map { it == null || it.status != PinCredentialStatus.DISABLED }
      .distinctUntilChanged()
  }.collectAsState(initial = initialLocked)

  if (locked) {
    WidgetLockedPlaceholder(context = context, title = title)
    return
  }

  val data by produceState(initialValue = initialData, locked) {
    if (value == null) {
      value = loadData()
    }
  }
  val loaded = data ?: return
  content(loaded)
}

@Composable
internal fun WidgetLockedPlaceholder(
  context: Context,
  title: String,
) {
  val launchIntent = mainActivityIntent(context)
  // Single-row widgets (e.g. a 4×1 quick mood widget) cannot fit the three-line layout.
  val compact = LocalSize.current.height < COMPACT_PLACEHOLDER_MAX_HEIGHT
  GlanceTheme(
    colors = ColorProviders(
      light = MoodYouLightColorScheme,
      dark = MoodYouDarkColorScheme,
    ),
  ) {
    Column(
      modifier = GlanceModifier
        .fillMaxSize()
        .background(GlanceTheme.colors.surface)
        .cornerRadius(24.dp)
        .clickable(actionStartActivity(launchIntent))
        .padding(if (compact) 8.dp else 14.dp),
      verticalAlignment = Alignment.CenterVertically,
      horizontalAlignment = Alignment.CenterHorizontally,
    ) {
      if (compact) {
        Text(
          text = "PINロック有効中・タップしてアプリを開く",
          style = TextStyle(
            color = GlanceTheme.colors.onSurfaceVariant,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
          ),
          maxLines = 2,
        )
        return@Column
      }
      Text(
        text = title,
        style = TextStyle(
          color = GlanceTheme.colors.onSurface,
          fontSize = 13.sp,
          fontWeight = FontWeight.Bold,
        ),
        maxLines = 1,
      )
      Spacer(GlanceModifier.height(4.dp))
      Text(
        text = "PINロック有効中",
        style = TextStyle(
          color = GlanceTheme.colors.primary,
          fontSize = 12.sp,
          fontWeight = FontWeight.Medium,
        ),
      )
      Spacer(GlanceModifier.height(2.dp))
      Text(
        text = "タップしてアプリを開く",
        style = TextStyle(
          color = GlanceTheme.colors.onSurfaceVariant,
          fontSize = 11.sp,
        ),
      )
    }
  }
}
