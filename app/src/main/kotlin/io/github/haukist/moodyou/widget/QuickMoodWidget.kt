package io.github.haukist.moodyou.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.Image
import androidx.glance.ImageProvider
import androidx.glance.LocalSize
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.SizeMode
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

private data class QuickMoodWidgetData(
  val palette: MoodPaletteColors,
  val fiveTierMoods: List<MoodEntity>,
)

// Full layout (header + labelled faces) needs roughly this much height; below it the header is
// dropped so the widget fits a single launcher row (4×1).
private const val FULL_LAYOUT_MIN_HEIGHT_DP = 116f

// Below this height there is no room for mood names under the faces.
private const val LABELED_LAYOUT_MIN_HEIGHT_DP = 68f

private const val OUTER_HORIZONTAL_PADDING_DP = 12f
private const val FULL_OUTER_VERTICAL_PADDING_DP = 10f
private const val COMPACT_OUTER_VERTICAL_PADDING_DP = 4f
private const val FULL_ITEM_VERTICAL_PADDING_DP = 4f
private const val COMPACT_ITEM_VERTICAL_PADDING_DP = 2f
private const val ITEM_HORIZONTAL_GAP_DP = 4f
private const val HEADER_TEXT_SP = 14f
private const val HEADER_SPACER_DP = 8f
private const val LABEL_TEXT_SP = 10f
private const val LABEL_SPACER_DP = 2f
private const val TEXT_LINE_HEIGHT_FACTOR = 1.5f
private const val MIN_ICON_DP = 16f
private const val MAX_FULL_ICON_DP = 38f
private const val MAX_COMPACT_ICON_DP = 40f

internal data class QuickMoodLayoutMetrics(
  val showHeader: Boolean,
  val showLabels: Boolean,
  val outerVerticalPaddingDp: Float,
  val itemVerticalPaddingDp: Float,
  val iconSizeDp: Float,
)

/**
 * Computes responsive icon and chrome metrics using both widget width and height as well as the
 * system font scale, preventing horizontal cell clipping and vertical label overflow.
 * Uses raw dp/sp floats so the layout calculation remains pure JVM-testable without Compose UI.
 */
internal fun computeQuickMoodLayoutMetrics(
  widthDp: Float,
  heightDp: Float,
  moodCount: Int,
  fontScale: Float,
): QuickMoodLayoutMetrics {
  val safeFontScale = if (fontScale.isFinite()) fontScale.coerceAtLeast(1f) else 1f
  val headerReserve = HEADER_TEXT_SP * safeFontScale * TEXT_LINE_HEIGHT_FACTOR + HEADER_SPACER_DP
  val labelReserve = LABEL_TEXT_SP * safeFontScale * TEXT_LINE_HEIGHT_FACTOR + LABEL_SPACER_DP
  val minFullHeight = FULL_OUTER_VERTICAL_PADDING_DP * 2f +
    FULL_ITEM_VERTICAL_PADDING_DP * 2f + headerReserve + labelReserve + MIN_ICON_DP
  val minLabeledHeight = COMPACT_OUTER_VERTICAL_PADDING_DP * 2f +
    COMPACT_ITEM_VERTICAL_PADDING_DP * 2f + labelReserve + MIN_ICON_DP

  val showHeader = heightDp >= maxOf(FULL_LAYOUT_MIN_HEIGHT_DP, minFullHeight)
  val showLabels = showHeader || heightDp >= maxOf(LABELED_LAYOUT_MIN_HEIGHT_DP, minLabeledHeight)
  val outerVertical = if (showHeader) FULL_OUTER_VERTICAL_PADDING_DP else COMPACT_OUTER_VERTICAL_PADDING_DP
  val itemVertical = if (showHeader) FULL_ITEM_VERTICAL_PADDING_DP else COMPACT_ITEM_VERTICAL_PADDING_DP

  val verticalChrome = outerVertical * 2f +
    itemVertical * 2f +
    (if (showHeader) headerReserve else 0f) +
    (if (showLabels) labelReserve else 0f)
  val maxIconByHeight = heightDp - verticalChrome
  val count = moodCount.coerceAtLeast(1)
  val maxIconByWidth = if (widthDp > 0f) {
    (widthDp - OUTER_HORIZONTAL_PADDING_DP * 2f) / count - ITEM_HORIZONTAL_GAP_DP
  } else {
    maxIconByHeight
  }
  val maxIcon = if (showHeader) MAX_FULL_ICON_DP else MAX_COMPACT_ICON_DP
  val iconSize = minOf(maxIconByHeight, maxIconByWidth).coerceIn(MIN_ICON_DP, maxIcon)
  return QuickMoodLayoutMetrics(
    showHeader = showHeader,
    showLabels = showLabels,
    outerVerticalPaddingDp = outerVertical,
    itemVerticalPaddingDp = itemVertical,
    iconSizeDp = iconSize,
  )
}

class QuickMoodWidget : GlanceAppWidget() {

  // Exact sizing so the layout can adapt between the 4×1 and 4×2 footprints.
  override val sizeMode: SizeMode = SizeMode.Exact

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
    val size = LocalSize.current
    val metrics = computeQuickMoodLayoutMetrics(
      widthDp = size.width.value,
      heightDp = size.height.value,
      moodCount = data.fiveTierMoods.size,
      fontScale = context.resources.configuration.fontScale,
    )
    Column(
      modifier = GlanceModifier
        .fillMaxSize()
        .background(GlanceTheme.colors.surface)
        .cornerRadius(24.dp)
        .padding(horizontal = OUTER_HORIZONTAL_PADDING_DP.dp, vertical = metrics.outerVerticalPaddingDp.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      if (metrics.showHeader) {
        Text(
          text = "今の気分は？",
          style = TextStyle(
            color = GlanceTheme.colors.onSurface,
            fontSize = HEADER_TEXT_SP.sp,
            fontWeight = FontWeight.Bold,
          ),
        )
        Spacer(GlanceModifier.height(HEADER_SPACER_DP.dp))
      }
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
          val intent = mainActivityIntent(context).apply {
            // Extras are ignored by Intent.filterEquals(); a per-mood identifier keeps each
            // button's PendingIntent distinct so they cannot collapse onto the last mood.
            identifier = "quick_mood_${mood.id}"
            putExtra(NotificationHelper.EXTRA_OPEN_QUICK_ENTRY, true)
            putExtra(NotificationHelper.EXTRA_PRESELECTED_MOOD_ID, mood.id)
          }
          val clickAction = actionStartActivity(intent)
          Column(
            modifier = GlanceModifier
              .defaultWeight()
              .cornerRadius(14.dp)
              .clickable(clickAction)
              .padding(vertical = metrics.itemVerticalPaddingDp.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
          ) {
            Image(
              provider = ImageProvider(bitmap),
              contentDescription = mood.name,
              modifier = GlanceModifier.size(metrics.iconSizeDp.dp),
            )
            if (metrics.showLabels) {
              Spacer(GlanceModifier.height(LABEL_SPACER_DP.dp))
              Text(
                text = mood.name,
                style = TextStyle(
                  color = GlanceTheme.colors.onSurfaceVariant,
                  fontSize = LABEL_TEXT_SP.sp,
                ),
                maxLines = 1,
              )
            }
          }
        }
      }
    }
  }
}

class QuickMoodWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = QuickMoodWidget()
}
