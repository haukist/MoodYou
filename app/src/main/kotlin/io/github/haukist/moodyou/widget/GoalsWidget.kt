package io.github.haukist.moodyou.widget

import android.content.Context
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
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
import androidx.glance.material3.ColorProviders
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.data.local.DefaultSeedData
import io.github.haukist.moodyou.domain.GoalCalculator
import io.github.haukist.moodyou.domain.GoalProgress
import io.github.haukist.moodyou.ui.theme.MoodYouDarkColorScheme
import io.github.haukist.moodyou.ui.theme.MoodYouLightColorScheme
import kotlinx.coroutines.flow.first
import java.time.LocalDate

private val PARAM_GOAL_ACTIVITY_ID = ActionParameters.Key<Long>("goal_activity_id")

class GoalsWidget : GlanceAppWidget() {

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    val app = context.applicationContext as MoodYouApplication
    val initialPrefs = app.preferencesRepository.getCurrent()
    val initialStatuses = if (initialPrefs.isPinLockEnabled) null else loadGoalStatuses(app)

    provideContent {
      WidgetPinGate(
        context = context,
        app = app,
        title = "目標・習慣",
        initialLocked = initialPrefs.isPinLockEnabled,
        initialData = initialStatuses,
        loadData = { loadGoalStatuses(app) },
      ) { statuses ->
        GoalsWidgetContent(context = context, statuses = statuses)
      }
    }
  }

  private suspend fun loadGoalStatuses(app: MoodYouApplication): List<GoalProgress> {
    DefaultSeedData.ensureSeeded(app.database)
    val startOfWeek = app.preferencesRepository.getCurrent().startOfWeek
    val activitiesById = app.repository.observeAllActivities().first().associateBy { it.id }
    val goals = app.repository.observeActiveGoals().first()
    val entries = app.repository.observeAllEntries().first()
    val today = LocalDate.now()
    return goals.take(3).map { goal ->
      GoalCalculator.calculateProgress(
        goal = goal,
        activity = activitiesById[goal.activityId],
        entries = entries,
        today = today,
        startOfWeek = startOfWeek,
      )
    }
  }
}

@Composable
private fun GoalsWidgetContent(
  context: Context,
  statuses: List<GoalProgress>,
) {
  val openGoalsIntent = mainActivityIntent(context, targetRoute = "GOALS")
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
        .clickable(actionStartActivity(openGoalsIntent))
        .padding(12.dp),
    ) {
      Row(
        modifier = GlanceModifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "目標・習慣",
          style = TextStyle(
            color = GlanceTheme.colors.onSurface,
            fontSize = 14.sp,
            fontWeight = FontWeight.Bold,
          ),
          modifier = GlanceModifier.defaultWeight(),
        )
        val metCount = statuses.count { it.isCurrentPeriodMet }
        if (statuses.isNotEmpty()) {
          Text(
            text = "達成 $metCount/${statuses.size}",
            style = TextStyle(
              color = GlanceTheme.colors.primary,
              fontSize = 12.sp,
              fontWeight = FontWeight.Bold,
            ),
          )
        }
      }
      Spacer(GlanceModifier.height(6.dp))
      if (statuses.isEmpty()) {
        Column(
          modifier = GlanceModifier.fillMaxSize(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalAlignment = Alignment.CenterHorizontally,
        ) {
          Text(
            text = "アプリから目標を追加しましょう",
            style = TextStyle(
              color = GlanceTheme.colors.onSurfaceVariant,
              fontSize = 11.sp,
            ),
          )
        }
      } else {
        for (st in statuses) {
          Row(
            modifier = GlanceModifier
              .fillMaxWidth()
              .background(GlanceTheme.colors.surfaceVariant)
              .cornerRadius(12.dp)
              .clickable(
                actionRunCallback<CompleteGoalActionCallback>(
                  actionParametersOf(PARAM_GOAL_ACTIVITY_ID to st.goal.activityId)
                )
              )
              .padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = st.goal.title,
              style = TextStyle(
                color = GlanceTheme.colors.onSurface,
                fontSize = 12.sp,
                fontWeight = FontWeight.Medium,
              ),
              maxLines = 1,
              modifier = GlanceModifier.defaultWeight(),
            )
            Text(
              text = if (st.isCurrentPeriodMet) {
                "✓ ${st.currentPeriodCount}/${st.goal.targetCount}"
              } else {
                "${st.currentPeriodCount}/${st.goal.targetCount} 達成"
              },
              style = TextStyle(
                color = GlanceTheme.colors.primary,
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
              ),
            )
          }
          Spacer(GlanceModifier.height(4.dp))
        }
      }
    }
  }
}

class CompleteGoalActionCallback : ActionCallback {
  override suspend fun onAction(
    context: Context,
    glanceId: GlanceId,
    parameters: ActionParameters,
  ) {
    val activityId = parameters[PARAM_GOAL_ACTIVITY_ID] ?: return
    if (handleLockedWidgetAction(context, glanceId, GoalsWidget())) return
    val app = context.applicationContext as MoodYouApplication
    DefaultSeedData.ensureSeeded(app.database)
    val moods = app.repository.observeActiveMoods().first()
    val defaultMood = moods.firstOrNull { it.groupId == 4 && it.isDefault }
      ?: moods.firstOrNull { it.isDefault }
      ?: moods.firstOrNull()
      ?: return

    app.repository.saveEntry(
      entryId = null,
      moodId = defaultMood.id,
      timestampUtc = System.currentTimeMillis(),
      logicalDate = LocalDate.now(),
      noteTitle = "",
      noteText = "",
      isFavorite = false,
      activityIds = setOf(activityId),
    )
    MoodYouWidgetUpdater.refreshAll(context)
  }
}

class GoalsWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = GoalsWidget()
}
