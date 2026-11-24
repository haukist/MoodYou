package io.github.haukist.moodyou.widget

import android.content.Context
import androidx.glance.appwidget.updateAll

object MoodYouWidgetUpdater {
  suspend fun refreshAll(context: Context) {
    val appCtx = context.applicationContext
    runCatching { QuickMoodWidget().updateAll(appCtx) }
    runCatching { MoodChartWidget().updateAll(appCtx) }
    runCatching { GoalsWidget().updateAll(appCtx) }
    runCatching { MilestoneWidget().updateAll(appCtx) }
  }
}
