package io.github.haukist.moodyou.widget

import android.content.Context
import android.content.Intent
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.MainActivity
import io.github.haukist.moodyou.domain.StatsCalculator
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.ui.theme.MoodYouDarkColorScheme
import io.github.haukist.moodyou.ui.theme.MoodYouLightColorScheme
import io.github.haukist.moodyou.ui.theme.moodPaletteFor
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth

class MoodChartWidget : GlanceAppWidget() {

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val app = context.applicationContext as MoodYouApplication
    val prefs = app.preferencesRepository.getCurrent()
    val palette = moodPaletteFor(prefs.paletteId, prefs.customPaletteHexes)
    val today = LocalDate.now()
    val month = YearMonth.from(today)
    val monthEntries = app.repository.observeEntriesForMonth(month).first()
    val loggedDates = app.repository.observeAllLoggedDates().first()
    val streak = StatsCalculator.calculateCurrentStreak(loggedDates, today)
    val points = StatsCalculator.calculateMonthlyMoodSeries(monthEntries, month).takeLast(14)
    val chartBitmap = WidgetBitmapRenderer.renderMoodMiniChartBitmap(points, palette)

    val intent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
      putExtra(NotificationHelper.EXTRA_TARGET_ROUTE, "STATS")
    }

    provideContent {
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
            .padding(12.dp),
        ) {
          Row(
            modifier = GlanceModifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "今月の気分",
              style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 14.sp,
                fontWeight = FontWeight.Bold,
              ),
              modifier = GlanceModifier.defaultWeight(),
            )
            Text(
              text = "${streak}日連続",
              style = TextStyle(
                color = GlanceTheme.colors.primary,
                fontSize = 12.sp,
                fontWeight = FontWeight.Bold,
              ),
            )
          }
          Spacer(GlanceModifier.height(6.dp))
          if (points.isEmpty()) {
            Column(
              modifier = GlanceModifier.fillMaxSize(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalAlignment = Alignment.CenterHorizontally,
            ) {
              Text(
                text = "記録が追加されるとグラフが表示されます",
                style = TextStyle(
                  color = GlanceTheme.colors.onSurfaceVariant,
                  fontSize = 11.sp,
                ),
              )
            }
          } else {
            Image(
              provider = ImageProvider(chartBitmap),
              contentDescription = "気分グラフ",
              modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
            )
          }
        }
      }
    }
  }
}

class MoodChartWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = MoodChartWidget()
}
