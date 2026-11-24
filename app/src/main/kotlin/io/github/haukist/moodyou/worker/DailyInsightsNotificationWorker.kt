package io.github.haukist.moodyou.worker

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MemoriesCalculator
import io.github.haukist.moodyou.domain.MilestoneCalculator
import io.github.haukist.moodyou.domain.MilestoneReminderKind
import io.github.haukist.moodyou.reminder.NotificationHelper
import kotlinx.coroutines.flow.first
import java.time.LocalDate

class DailyInsightsNotificationWorker(
  appContext: Context,
  params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

  override suspend fun doWork(): Result {
    val app = applicationContext as MoodYouApplication
    val prefs = app.preferencesRepository.getCurrent()
    val today = LocalDate.now()
    val todayStr = LogicalDateHelper.toDateString(today)

    if (prefs.lastDailyInsightNotificationDate == todayStr) {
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
      val entries = app.repository.observeAllEntries().first()
      val snapshot = MemoriesCalculator.compute(
        allEntries = entries,
        excludedMoodGroups = prefs.excludedMemoryMoodGroups,
        today = today,
      )
      if (snapshot.onThisDayItems.isNotEmpty()) {
        NotificationHelper.showMemoriesNotification(
          context = applicationContext,
          count = snapshot.onThisDayItems.size,
        )
      }
    }

    app.preferencesRepository.setLastDailyInsightNotificationDate(todayStr)
    return Result.success()
  }
}
