package io.github.haukist.moodyou.widget

import android.content.Context
import android.graphics.Bitmap
import androidx.compose.runtime.Composable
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
import io.github.haukist.moodyou.domain.StatsCalculator
import io.github.haukist.moodyou.ui.theme.MoodYouDarkColorScheme
import io.github.haukist.moodyou.ui.theme.MoodYouLightColorScheme
import io.github.haukist.moodyou.ui.theme.moodPaletteFor
import kotlinx.coroutines.flow.first
import java.time.LocalDate
import java.time.YearMonth

private data class MoodChartWidgetData(
  val streak: Int,
  val chartBitmap: Bitmap?,
)

class MoodChartWidget : GlanceAppWidget() {

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val app = context.applicationContext as MoodYouApplication
    val initialPrefs = app.preferencesRepository.getCurrent()
    val initialData = if (initialPrefs.isPinLockEnabled) null else loadChartData(app)

    provideContent {
      WidgetPinGate(
        context = context,
        app = app,
        title = "今月の気分",
        initialLocked = initialPrefs.isPinLockEnabled,
        initialData = initialData,
        loadData = { loadChartData(app) },
      ) { data ->
        MoodChartWidgetContent(context = context, data = data)
      }
    }
  }

  private suspend fun loadChartData(app: MoodYouApplication): MoodChartWidgetData {
    val prefs = app.preferencesRepository.getCurrent()
    val palette = moodPaletteFor(prefs.paletteId, prefs.customPaletteHexes)
    val today = LocalDate.now()
    val month = YearMonth.from(today)
    val monthEntries = app.repository.observeEntriesForMonth(month).first()
    val loggedDates = app.repository.observeAllLoggedDates().first()
    val streak = StatsCalculator.calculateCurrentStreak(loggedDates, today)
    val points = StatsCalculator.calculateMonthlyMoodSeries(monthEntries, month).takeLast(14)
    val bitmap = if (points.isEmpty()) {
      null
    } else {
      WidgetBitmapRenderer.renderMoodMiniChartBitmap(points, palette)
    }
    return MoodChartWidgetData(streak = streak, chartBitmap = bitmap)
  }
}

@Composable
private fun MoodChartWidgetContent(
  context: Context,
  data: MoodChartWidgetData,
) {
  val intent = mainActivityIntent(context, targetRoute = "STATS")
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
          text = "${data.streak}日連続",
          style = TextStyle(
            color = GlanceTheme.colors.primary,
            fontSize = 12.sp,
            fontWeight = FontWeight.Bold,
          ),
        )
      }
      Spacer(GlanceModifier.height(6.dp))
      val bmp = data.chartBitmap
      if (bmp == null) {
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
          provider = ImageProvider(bmp),
          contentDescription = "気分グラフ",
          modifier = GlanceModifier.fillMaxWidth().defaultWeight(),
        )
      }
    }
  }
}

class MoodChartWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = MoodChartWidget()
}
