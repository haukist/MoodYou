package io.github.haukist.moodyou.worker

import io.github.haukist.moodyou.data.backup.SafBackupResult
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.LocalDateTime

class WorkerPolicyTest {

  @Test
  fun autoBackup_permanentFailureDoesNotRetry() {
    val permanent = SafBackupResult(success = false, message = "権限なし", retryable = false)
    assertEquals(AutoBackupWorker.Decision.FAILURE, AutoBackupWorker.resolveOutcome(permanent, runAttemptCount = 0))
  }

  @Test
  fun autoBackup_transientFailureRetriesOnlyUpToLimit() {
    val transient = SafBackupResult(success = false, message = "I/O", retryable = true)
    for (attempt in 0 until AutoBackupWorker.MAX_RETRY_ATTEMPTS) {
      assertEquals(AutoBackupWorker.Decision.RETRY, AutoBackupWorker.resolveOutcome(transient, attempt))
    }
    assertEquals(
      AutoBackupWorker.Decision.FAILURE,
      AutoBackupWorker.resolveOutcome(transient, AutoBackupWorker.MAX_RETRY_ATTEMPTS),
    )
  }

  @Test
  fun autoBackup_successIsSuccess() {
    val ok = SafBackupResult(success = true, message = "ok")
    assertEquals(AutoBackupWorker.Decision.SUCCESS, AutoBackupWorker.resolveOutcome(ok, runAttemptCount = 5))
  }

  @Test
  fun dailyInsights_notDeliveredOutsideDaytimeWindow() {
    assertFalse(DailyInsightsWindow.shouldDeliver(LocalDateTime.of(2026, 11, 25, 2, 0), null))
    assertFalse(DailyInsightsWindow.shouldDeliver(LocalDateTime.of(2026, 11, 25, 7, 59), null))
    assertFalse(DailyInsightsWindow.shouldDeliver(LocalDateTime.of(2026, 11, 25, 21, 0), null))
  }

  @Test
  fun dailyInsights_deliveredOncePerDateInsideWindow() {
    val morning = LocalDateTime.of(2026, 11, 25, 8, 0)
    assertTrue(DailyInsightsWindow.shouldDeliver(morning, "2026-11-24"))
    assertFalse(DailyInsightsWindow.shouldDeliver(morning.plusHours(4), "2026-11-25"))
    assertTrue(DailyInsightsWindow.shouldDeliver(LocalDateTime.of(2026, 11, 25, 20, 59), null))
  }

  @Test
  fun dailyInsights_maxGapBetweenRunsFitsInsideWindow() {
    val windowHours = Duration.between(DailyInsightsWindow.START, DailyInsightsWindow.END_EXCLUSIVE).toHours()
    assertTrue(2 * MoodYouWorkScheduler.DAILY_INSIGHTS_INTERVAL_HOURS < windowHours)
  }
}
