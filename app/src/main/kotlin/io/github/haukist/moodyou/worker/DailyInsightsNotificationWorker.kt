package io.github.haukist.moodyou.worker

import android.content.Context
import androidx.core.app.NotificationManagerCompat
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MemoriesCalculator
import io.github.haukist.moodyou.domain.MilestoneCalculator
import io.github.haukist.moodyou.domain.MilestoneReminderKind
import io.github.haukist.moodyou.reminder.NotificationHelper
import io.github.haukist.moodyou.widget.MoodYouWidgetUpdater
import java.time.LocalDateTime
import java.time.LocalTime

/** Local-time delivery window for the once-a-day insights notification. */
internal object DailyInsightsWindow {
  val START: LocalTime = LocalTime.of(8, 0)
  val END_EXCLUSIVE: LocalTime = LocalTime.of(21, 0)

  /** True when [now] is inside the daytime window and today's insights were not yet delivered. */
  fun shouldDeliver(now: LocalDateTime, lastDeliveredDate: String?): Boolean {
    val time = now.toLocalTime()
    if (time.isBefore(START) || !time.isBefore(END_EXCLUSIVE)) return false
    return lastDeliveredDate != LogicalDateHelper.toDateString(now.toLocalDate())
  }
}

class DailyInsightsNotificationWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val app = applicationContext as MoodYouApplication
    // Widgets show date-dependent state (today's goals, streak, countdowns) but otherwise only
    // refresh on data changes; this periodic run keeps them current after midnight.
    MoodYouWidgetUpdater.refreshAll(app)
    val prefs = app.preferencesRepository.getCurrent()
    val now = LocalDateTime.now()
    val today = now.toLocalDate()
    val todayStr = LogicalDateHelper.toDateString(today)

    if (!DailyInsightsWindow.shouldDeliver(now, prefs.lastDailyInsightNotificationDate)) {
      return Result.success()
    }
    // Without notification permission (Android 13+) or with notifications disabled, nothing can be
    // shown; do not mark today as delivered so a later run can still notify once access is granted.
    if (!NotificationHelper.hasNotificationPermission(applicationContext) ||
      !NotificationManagerCompat.from(applicationContext).areNotificationsEnabled()
    ) {
      return Result.success()
    }

    val milestones = app.repository.getAllMilestones()
    val dueAlerts = MilestoneCalculator.findDueAlerts(milestones, today)
    for (alert in dueAlerts) {
      val m = alert.status.milestone
      val body = when (alert.kind) {
        MilestoneReminderKind.ON_DAY -> "今日は「${m.title}」の当日です！"
        MilestoneReminderKind.ONE_DAY_BEFORE -> "明日は「${m.title}」です。"
        MilestoneReminderKind.ONE_WEEK_BEFORE -> "あと1週間で「${m.title}」です。"
        MilestoneReminderKind.ONE_MONTH_BEFORE -> "あと1ヶ月で「${m.title}」です。"
      }
      NotificationHelper.showMilestoneNotification(
        context = applicationContext,
        milestoneId = m.id,
        title = "大切な日: ${m.title}",
        body = body,
      )
    }

    if (prefs.memoriesNotificationEnabled) {
      val onThisDay = MemoriesCalculator.onThisDay(
        entries = app.repository.getEntriesOnThisDay(today),
        excludedMoodGroups = prefs.excludedMemoryMoodGroups,
        today = today,
      )
      if (onThisDay.isNotEmpty()) {
        NotificationHelper.showMemoriesNotification(
          context = applicationContext,
          count = onThisDay.size,
        )
      }
    }

    app.preferencesRepository.setLastDailyInsightNotificationDate(todayStr)
    return Result.success()
  }
}
