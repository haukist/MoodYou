package io.github.haukist.moodyou.ui

import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.v2.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithTag
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollToNode
import androidx.compose.ui.test.performTextInput
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.MainActivity
import kotlinx.coroutines.runBlocking
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MoodYouUiFlowTest {

  @get:Rule
  val composeRule = createAndroidComposeRule<MainActivity>()

  @Before
  fun resetDatabase() = runBlocking {
    val app = ApplicationProvider.getApplicationContext<MoodYouApplication>()
    // Clear goals and milestones as well
    app.database.milestoneDao().deleteAll()
    app.database.goalDao().clearGoals()
    app.database.entryDao().clearVoiceMemos()
    app.database.entryDao().clearPhotos()
    app.database.entryDao().clearScaleValues()
    app.database.entryDao().clearCrossRefs()
    app.database.entryDao().clearEntries()
    app.repository.ensureInitialized()
  }

  @Test
  fun createEntry_appearsInTimeline_andUpdatesStatsAndCalendar() {
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("今日の気分を記録する").fetchSemanticsNodes().isNotEmpty()
    }

    composeRule.onNodeWithText("今日の気分を記録する").performClick()

    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("今の気分は？").fetchSemanticsNodes().isNotEmpty()
    }

    composeRule.onNodeWithText("最高").performClick()
    composeRule.onNodeWithText("運動").performClick()
    composeRule.onNodeWithTag("editor_list").performScrollToNode(hasText("タイトル（任意）"))
    composeRule.onNodeWithText("タイトル（任意）").performTextInput("朝のラン")
    composeRule.onNodeWithText("保存").performClick()

    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("朝のラン").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("朝のラン").assertIsDisplayed()
    composeRule.onNodeWithText("最高").assertIsDisplayed()
    composeRule.onNodeWithText("運動").assertIsDisplayed()

    // Navigate to Stats tab
    composeRule.onNodeWithText("統計").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("連続記録").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("月間気分グラフ").assertIsDisplayed()

    // Navigate to Calendar tab
    composeRule.onNodeWithText("カレンダー").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithTag("calendar_list").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithTag("calendar_list").performScrollToNode(hasText("今月の気分カウント"))
    composeRule.onNodeWithText("今月の気分カウント").assertIsDisplayed()

    // Navigate to Search screen and verify query
    composeRule.onNodeWithContentDescription("検索").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("検索と絞り込み").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onAllNodesWithText("朝のラン").onFirst().assertIsDisplayed()
  }

  @Test
  fun multipleEntriesSameDay_areGroupedOnTimeline() {
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("今日の気分を記録する").fetchSemanticsNodes().isNotEmpty()
    }

    // Create 1st entry for today
    composeRule.onNodeWithText("今日の気分を記録する").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("今の気分は？").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("最高").performClick()
    composeRule.onNodeWithTag("editor_list").performScrollToNode(hasText("タイトル（任意）"))
    composeRule.onNodeWithText("タイトル（任意）").performTextInput("朝の記録")
    composeRule.onNodeWithText("保存").performClick()

    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("朝の記録").fetchSemanticsNodes().isNotEmpty()
    }

    // Create 2nd entry for today via FAB menu
    composeRule.onNodeWithContentDescription("記録を追加").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("今日を記録").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("今日を記録").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("今の気分は？").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("良い").performClick()
    composeRule.onNodeWithTag("editor_list").performScrollToNode(hasText("タイトル（任意）"))
    composeRule.onNodeWithText("タイトル（任意）").performTextInput("夜の記録")
    composeRule.onNodeWithText("保存").performClick()

    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("2件").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("2件").assertIsDisplayed()
    composeRule.onNodeWithText("朝の記録").assertIsDisplayed()
    composeRule.onNodeWithText("夜の記録").assertIsDisplayed()
  }

  @Test
  fun goalsAndPhase2Insights_workEndToEnd() {
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("目標").fetchSemanticsNodes().isNotEmpty()
    }

    // Open Goals tab and adopt a preset challenge
    composeRule.onNodeWithText("目標").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("毎日運動する").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("毎日運動する").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("今日を達成").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("ルーキー").assertIsDisplayed()
    composeRule.onNodeWithText("今日を達成").performClick()

    // Navigate back to Entries timeline and confirm the quick-logged goal entry
    composeRule.onNodeWithText("記録").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("毎日運動する").fetchSemanticsNodes().isNotEmpty()
    }

    // Navigate to Stats -> Reports -> Back -> Year in Pixels
    composeRule.onNodeWithText("統計").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("週・月・年レポート").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("週・月・年レポート").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("インサイトレポート").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithContentDescription("戻る").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("Year in Pixels").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("Year in Pixels").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("Year in Pixels").fetchSemanticsNodes().isNotEmpty()
    }
  }

  @Test
  fun phase3MilestonesMemoriesAchievementsAndPdf_workEndToEnd() {
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("カレンダー").fetchSemanticsNodes().isNotEmpty()
    }

    // Calendar -> Milestones -> adopt preset -> confirm countdown badge appears
    composeRule.onNodeWithText("カレンダー").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("大切な日").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("大切な日").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("大切な日 (Milestones)").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("誕生日").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("保存").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("保存").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("誕生日").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithContentDescription("戻る").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("誕生日", substring = true).fetchSemanticsNodes().isNotEmpty()
    }

    // Stats -> Achievements + Reports -> PDF Export screen
    composeRule.onNodeWithText("統計").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("実績バッジ").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("実績バッジ").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("獲得スター", substring = true).fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithContentDescription("戻る").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("週・月・年レポート").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("週・月・年レポート").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("インサイトレポート").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithContentDescription("PDF出力").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("PDF ファイルを保存").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithContentDescription("戻る").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("インサイトレポート").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithContentDescription("戻る").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("その他").fetchSemanticsNodes().isNotEmpty()
    }

    // More -> Memories & Widgets
    composeRule.onNodeWithText("その他").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithTag("more_list").fetchSemanticsNodes().isNotEmpty()
    }
    // Scroll past bottom bar overlap so items inside 振り返り・インサイト are well inside viewport
    composeRule.onNodeWithTag("more_list").performScrollToNode(hasText("Year in Pixels"))
    composeRule.onNodeWithTag("more_list").performScrollToNode(hasText("思い出 (On This Day)"))
    composeRule.onNodeWithText("思い出 (On This Day)").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("最悪を除外").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithText("最悪を除外").performClick()
    composeRule.onNodeWithContentDescription("戻る").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithTag("more_list").fetchSemanticsNodes().isNotEmpty()
    }
    composeRule.onNodeWithTag("more_list").performScrollToNode(hasText("Year in Pixels"))
    composeRule.onNodeWithText("ホーム画面ウィジェット").performClick()
    composeRule.waitUntil(timeoutMillis = 5_000) {
      composeRule.onAllNodesWithText("クイック気分ウィジェットを1タップ即時記録").fetchSemanticsNodes().isNotEmpty()
    }
  }
}
