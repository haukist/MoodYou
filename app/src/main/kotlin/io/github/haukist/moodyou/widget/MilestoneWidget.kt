package io.github.haukist.moodyou.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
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
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.domain.MilestoneCalculator
import io.github.haukist.moodyou.domain.MilestoneStatus
import io.github.haukist.moodyou.ui.theme.MoodYouDarkColorScheme
import io.github.haukist.moodyou.ui.theme.MoodYouLightColorScheme
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

private data class MilestoneWidgetData(
  val nearest: MilestoneStatus?,
)

class MilestoneWidget : GlanceAppWidget() {

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val app = context.applicationContext as MoodYouApplication
    val initialPrefs = app.preferencesRepository.getCurrent()
    val initialData = if (initialPrefs.isPinLockEnabled) null else loadNearestMilestone(app)

    provideContent {
      WidgetPinGate(
        context = context,
        app = app,
        title = "大切な日",
        initialLocked = initialPrefs.isPinLockEnabled,
        initialData = initialData,
        loadData = { loadNearestMilestone(app) },
      ) { data ->
        MilestoneWidgetContent(context = context, nearest = data.nearest)
      }
    }
  }

  private suspend fun loadNearestMilestone(app: MoodYouApplication): MilestoneWidgetData {
    val milestones = app.repository.getAllMilestones()
    return MilestoneWidgetData(
      nearest = MilestoneCalculator.evaluateAll(milestones, LocalDate.now()).firstOrNull(),
    )
  }
}

@Composable
private fun MilestoneWidgetContent(
  context: Context,
  nearest: MilestoneStatus?,
) {
  val intent = mainActivityIntent(context, targetRoute = "MILESTONES")
  val dateFmt = DateTimeFormatter.ofPattern("M月d日(E)", Locale.JAPAN)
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
        .clickable(actionStartActivity(intent))
        .padding(14.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "大切な日",
        style = TextStyle(
          color = GlanceTheme.colors.onSurfaceVariant,
          fontSize = 11.sp,
          fontWeight = FontWeight.Medium,
        ),
      )
      Spacer(GlanceModifier.height(4.dp))
      if (nearest == null) {
        Text(
          text = "イベントを追加",
          style = TextStyle(
            color = GlanceTheme.colors.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
          ),
        )
      } else {
        Text(
          text = nearest.milestone.title,
          style = TextStyle(
            color = GlanceTheme.colors.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
          ),
          maxLines = 1,
        )
        Spacer(GlanceModifier.height(4.dp))
        val countdown = when {
          nearest.isToday -> "今日！"
          nearest.daysUntil > 0 -> "あと ${nearest.daysUntil}日"
          else -> "${-nearest.daysUntil}日経過"
        }
        Text(
          text = countdown,
          style = TextStyle(
            color = GlanceTheme.colors.primary,
            fontSize = 20.sp,
            fontWeight = FontWeight.Bold,
          ),
        )
        Text(
          text = nearest.nextOccurrence.format(dateFmt),
          style = TextStyle(
            color = GlanceTheme.colors.onSurfaceVariant,
            fontSize = 11.sp,
          ),
        )
      }
    }
  }
}

class MilestoneWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = MilestoneWidget()
}
