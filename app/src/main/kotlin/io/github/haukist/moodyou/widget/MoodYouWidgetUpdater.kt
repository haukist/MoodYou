package io.github.haukist.moodyou.widget

import android.content.Context
import android.util.Log
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.updateAll
import kotlinx.coroutines.CancellationException

object MoodYouWidgetUpdater {
  private const val TAG = "MoodYouWidgetUpdater"

  /**
   * Refreshes every widget. A failure in one widget does not stop the others, but cancellation
   * (including a caller's `withTimeout`) is propagated so receivers can finish on time.
   */
  suspend fun refreshAll(context: Context) {
    val appCtx = context.applicationContext
    listOf(QuickMoodWidget(), MoodChartWidget(), GoalsWidget(), MilestoneWidget()).forEach { widget ->
      updateSafely(appCtx, widget)
    }
  }

  // Glance and widget data loading can fail with arbitrary runtime exceptions; one widget's failure
  // must not block the rest.
  @Suppress("TooGenericExceptionCaught")
  private suspend fun updateSafely(context: Context, widget: GlanceAppWidget) {
    try {
      widget.updateAll(context)
    } catch (e: CancellationException) {
      throw e
    } catch (e: Exception) {
      Log.w(TAG, "Failed to refresh ${widget.javaClass.simpleName}", e)
    }
  }
}
