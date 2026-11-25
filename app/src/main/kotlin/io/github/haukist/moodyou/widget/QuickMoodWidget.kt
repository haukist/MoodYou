package io.github.haukist.moodyou.widget

import android.content.Context
import android.database.sqlite.SQLiteException
import android.util.Log
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.action.ActionParameters
import androidx.glance.action.actionParametersOf
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.ActionCallback
import androidx.glance.appwidget.action.actionRunCallback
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
import androidx.glance.layout.size
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.data.local.DefaultSeedData
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.ui.theme.MoodPaletteColors
import io.github.haukist.moodyou.ui.theme.MoodYouDarkColorScheme
import io.github.haukist.moodyou.ui.theme.MoodYouLightColorScheme
import io.github.haukist.moodyou.ui.theme.moodPaletteFor
import kotlinx.coroutines.flow.first

private val PARAM_MOOD_ID = ActionParameters.Key<Long>("mood_id")

private data class QuickMoodWidgetData(
  val palette: MoodPaletteColors,
  val fiveTierMoods: List<MoodEntity>,
  val instantLog: Boolean,
)

class QuickMoodWidget : GlanceAppWidget() {

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val app = context.applicationContext as MoodYouApplication
    val initialPrefs = app.preferencesRepository.getCurrent()
    val initialData = if (initialPrefs.isPinLockEnabled) null else loadData(app)

    provideContent {
      WidgetPinGate(
        context = context,
        app = app,
        title = "クイック気分入力",
        initialLocked = initialPrefs.isPinLockEnabled,
        initialData = initialData,
        loadData = { loadData(app) },
      ) { data ->
        QuickMoodWidgetContent(context = context, data = data)
      }
    }
  }

  private suspend fun loadData(app: MoodYouApplication): QuickMoodWidgetData {
    DefaultSeedData.ensureSeeded(app.database)
    val prefs = app.preferencesRepository.getCurrent()
    val palette = moodPaletteFor(prefs.paletteId, prefs.customPaletteHexes)
    val moods = app.repository.observeActiveMoods().first()
    val fiveTierMoods = (5 downTo 1).mapNotNull { tier ->
      moods.firstOrNull { it.groupId == tier && it.isDefault }
        ?: moods.firstOrNull { it.groupId == tier }
    }
    return QuickMoodWidgetData(
      palette = palette,
      fiveTierMoods = fiveTierMoods,
      instantLog = prefs.widgetQuickLogInstant,
    )
  }
}

@Composable
private fun QuickMoodWidgetContent(
  context: Context,
  data: QuickMoodWidgetData,
) {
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
        .padding(horizontal = 12.dp, vertical = 10.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "今の気分は？",
          style = TextStyle(
            color = GlanceTheme.colors.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
          ),
          modifier = GlanceModifier.defaultWeight(),
        )
        Text(
          text = if (data.instantLog) "1タップ記録" else "エディタ起動",
          style = TextStyle(
            color = GlanceTheme.colors.primary,
            fontSize = 11.sp,
            fontWeight = FontWeight.Medium,
          ),
        )
      }
      Spacer(GlanceModifier.height(8.dp))
      Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        for (mood in data.fiveTierMoods) {
          val bitmap = WidgetBitmapRenderer.renderMoodFaceBitmap(
            level = mood.groupId,
            colorArgb = data.palette.colorForLevel(mood.groupId).toArgb(),
            sizePx = 96,
          )
          val clickAction = if (data.instantLog) {
            actionRunCallback<QuickMoodActionCallback>(
              actionParametersOf(PARAM_MOOD_ID to mood.id)
            )
          } else {
            val intent = mainActivityIntent(context).apply {
              // Extras are ignored by Intent.filterEquals(); a per-mood identifier keeps each
              // button's PendingIntent distinct so they cannot collapse onto the last mood.
              identifier = "quick_mood_${mood.id}"
              putExtra(NotificationHelper.EXTRA_OPEN_QUICK_ENTRY, true)
              putExtra(NotificationHelper.EXTRA_PRESELECTED_MOOD_ID, mood.id)
            }
            actionStartActivity(intent)
          }
          Column(
            modifier = GlanceModifier
              .defaultWeight()
              .cornerRadius(14.dp)
              .clickable(clickAction)
              .padding(vertical = 4.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Image(
              provider = ImageProvider(bitmap),
              contentDescription = mood.name,
              modifier = GlanceModifier.size(38.dp),
            )
            Spacer(GlanceModifier.height(2.dp))
            Text(
              text = mood.name,
              style = TextStyle(
                color = GlanceTheme.colors.onSurfaceVariant,
                fontSize = 10.sp,
              ),
              maxLines = 1,
            )
          }
        }
      }
    }
  }
}

class QuickMoodActionCallback : ActionCallback {
  override suspend fun onAction(
    context: Context,
    glanceId: GlanceId,
    parameters: ActionParameters,
  ) {
    val moodId = parameters[PARAM_MOOD_ID] ?: return
    if (handleLockedWidgetAction(context, glanceId, QuickMoodWidget())) return
    val app = context.applicationContext as MoodYouApplication
    WidgetActionGuard.shared.runExclusive("quick_mood") {
      try {
        DefaultSeedData.ensureSeeded(app.database)
        // The widget may still show a mood that was archived/removed or replaced by a restore.
        val moodStillActive = app.database.moodDao().getActiveMoods().any { it.id == moodId }
        if (moodStillActive) {
          app.repository.createQuickEntryForMood(moodId)
        } else {
          Log.w(WIDGET_ACTION_TAG, "Ignoring quick mood tap for stale mood id")
        }
      } catch (e: SQLiteException) {
        Log.w(WIDGET_ACTION_TAG, "Quick mood entry rejected by database", e)
      } finally {
        MoodYouWidgetUpdater.refreshAll(context)
      }
    }
  }
}

class QuickMoodWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = QuickMoodWidget()
}
