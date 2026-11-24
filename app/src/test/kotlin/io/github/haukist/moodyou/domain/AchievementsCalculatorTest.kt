package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.EntryEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.preferences.UserPreferences
import io.github.haukist.moodyou.domain.PinCredentialStatus
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate

class AchievementsCalculatorTest {

  @Test
  fun compute_calculatesStarsAndUnlocksAccurately() {
    val today = LocalDate.of(2026, 11, 23)
    val moods = (5 downTo 1).map { tier ->
      MoodEntity(
        id = tier.toLong(),
        groupId = tier,
        name = "Tier$tier",
        iconKey = "mood_$tier",
        sortOrder = 0,
        isDefault = true,
      )
    }

    val entries = listOf(
      EntryWithDetails(
        entry = EntryEntity(
          id = 1L,
          moodId = 5L,
          timestampUtc = 1_000L,
          logicalDate = "2026-11-23",
          noteTitle = "初記録",
          noteText = "今日はとても良い1日だった",
          isFavorite = true,
          createdAt = 1_000L,
          updatedAt = 1_000L,
        ),
        mood = moods.first(),
        activities = emptyList(),
      )
    )

    val summary = AchievementsCalculator.compute(
      allEntries = entries,
      moods = moods,
      goals = listOf(
        GoalEntity(id = 1L, activityId = 10L, title = "毎日運動", repeatType = GoalEntity.REPEAT_DAILY, targetCount = 1)
      ),
      milestones = listOf(
        MilestoneEntity(id = 1L, category = "BIRTHDAY", title = "誕生日", targetDate = "2026-12-01", iconKey = "cake")
      ),
      templates = emptyList(),
      reminders = emptyList(),
      preferences = UserPreferences(pinCredentialStatus = PinCredentialStatus.ENABLED, hasCreatedBackup = true),
      today = today,
    )

    assertEquals(22, summary.items.size)
    assertEquals(66, summary.totalMaxStars)
    val keeper = summary.items.first { it.id == "keeper_of_secrets" }
    val guardian = summary.items.first { it.id == "data_guardian" }
    val firstSteps = summary.items.first { it.id == "first_steps" }
    assertEquals(3, keeper.earnedStars)
    assertEquals(3, guardian.earnedStars)
    assertEquals(1, firstSteps.earnedStars)
    assertTrue(summary.unlockedCount >= 6)
  }
}
