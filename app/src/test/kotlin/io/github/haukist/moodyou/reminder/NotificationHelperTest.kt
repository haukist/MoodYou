package io.github.haukist.moodyou.reminder

import io.github.haukist.moodyou.data.local.entity.MoodEntity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class NotificationHelperTest {

  @Test
  fun selectFiveTierMoods_ordersFiveToOne_prefersDefault_andFallsBackOrOmits() {
    val activeMoods = listOf(
      MoodEntity(id = 10L, groupId = 1, name = "最悪カスタム", iconKey = "mood_1", sortOrder = 1, isDefault = false),
      MoodEntity(id = 20L, groupId = 2, name = "悪いカスタム", iconKey = "mood_2", sortOrder = 1, isDefault = false),
      MoodEntity(id = 21L, groupId = 2, name = "悪い", iconKey = "mood_2", sortOrder = 0, isDefault = true),
      // groupId = 3 intentionally omitted
      MoodEntity(id = 40L, groupId = 4, name = "良い", iconKey = "mood_4", sortOrder = 0, isDefault = true),
      MoodEntity(id = 50L, groupId = 5, name = "最高カスタム", iconKey = "mood_5", sortOrder = 1, isDefault = false),
      MoodEntity(id = 51L, groupId = 5, name = "最高", iconKey = "mood_5", sortOrder = 0, isDefault = true),
    )

    val selected = NotificationHelper.selectFiveTierMoods(activeMoods)

    assertEquals(listOf(5, 4, 2, 1), selected.map { it.groupId })
    assertEquals(listOf(51L, 40L, 21L, 10L), selected.map { it.id })
  }

  @Test
  fun resolvePromptMessage_trimsOrFallsBackToDefault() {
    assertEquals(
      "夜の振り返りをしましょう",
      NotificationHelper.resolvePromptMessage("  夜の振り返りをしましょう  "),
    )
    assertEquals(
      NotificationHelper.DEFAULT_REMINDER_PROMPT,
      NotificationHelper.resolvePromptMessage("   \n\t "),
    )
    assertEquals(
      NotificationHelper.DEFAULT_REMINDER_PROMPT,
      NotificationHelper.resolvePromptMessage(""),
    )
  }

  @Test
  fun pendingIntentRequestCodes_areUniqueWithinAndAcrossReminders() {
    val codesReminder1 = listOf(NotificationHelper.contentPendingIntentRequestCode(1)) +
      (0 until 5).map { slot -> NotificationHelper.moodPendingIntentRequestCode(1, slot) }
    val codesReminder2 = listOf(NotificationHelper.contentPendingIntentRequestCode(2)) +
      (0 until 5).map { slot -> NotificationHelper.moodPendingIntentRequestCode(2, slot) }

    assertEquals(6, codesReminder1.toSet().size)
    assertEquals(6, codesReminder2.toSet().size)
    assertTrue(codesReminder1.toSet().intersect(codesReminder2.toSet()).isEmpty())
  }

  @Test
  fun resolveNotificationLabelColor_darkensBrightColorsOnlyInLightMode() {
    val brightYellow = 0xFFF7B801.toInt()
    val darkTeal = 0xFF0D7A5F.toInt()

    // Night mode leaves bright colors unchanged
    assertEquals(brightYellow, NotificationHelper.resolveNotificationLabelColor(brightYellow, isNightMode = true))

    // Light mode darkens bright yellow while preserving opaque alpha (0xFF)
    val darkenedYellow = NotificationHelper.resolveNotificationLabelColor(brightYellow, isNightMode = false)
    assertNotEquals(brightYellow, darkenedYellow)
    assertEquals(0xFF, (darkenedYellow ushr 24) and 0xFF)
    assertTrue(((darkenedYellow ushr 8) and 0xFF) < ((brightYellow ushr 8) and 0xFF))

    // Light mode leaves already-dark colors untouched
    assertEquals(darkTeal, NotificationHelper.resolveNotificationLabelColor(darkTeal, isNightMode = false))
  }
}
