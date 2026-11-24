package io.github.haukist.moodyou.domain

import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.GoalEntity
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import io.github.haukist.moodyou.data.preferences.MoodPaletteId
import io.github.haukist.moodyou.data.preferences.UserPreferences
import java.time.LocalDate

data class AchievementItem(
  val id: String,
  val title: String,
  val description: String,
  val iconKey: String,
  val currentValue: Int,
  val nextTarget: Int,
  val earnedStars: Int,
  val maxStars: Int = 3,
) {
  val isUnlocked: Boolean get() = earnedStars > 0
  val progressFraction: Float
    get() = if (nextTarget <= 0) 1f else (currentValue.toFloat() / nextTarget.toFloat()).coerceIn(0f, 1f)
}

data class AchievementsSummary(
  val items: List<AchievementItem> = emptyList(),
  val totalEarnedStars: Int = 0,
  val totalMaxStars: Int = 0,
  val unlockedCount: Int = 0,
)

object AchievementsCalculator {

  fun compute(
    allEntries: List<EntryWithDetails>,
    moods: List<MoodEntity>,
    goals: List<GoalEntity>,
    milestones: List<MilestoneEntity>,
    templates: List<WritingTemplateEntity>,
    reminders: List<ReminderEntity>,
    preferences: UserPreferences,
    today: LocalDate = LocalDate.now(),
  ): AchievementsSummary {
    val loggedDates = allEntries.mapNotNull {
      runCatching { LogicalDateHelper.parseDate(it.entry.logicalDate) }.getOrNull()
    }.toSet()

    val longestStreak = StatsCalculator.calculateLongestStreak(loggedDates)
    val uniqueMonths = loggedDates.map { "${it.year}-${it.monthValue}" }.toSet().size
    val goodOrRadCount = allEntries.count { it.mood.groupId >= 4 }
    val distinctMoodsUsed = allEntries.map { it.mood.id }.toSet().size
    val distinctActivitiesUsed = allEntries.flatMap { it.activities }.map { it.id }.toSet().size
    val multiActivityEntries = allEntries.count { it.activities.size >= 3 }
    val notedEntries = allEntries.count { it.entry.noteText.isNotBlank() || it.entry.noteTitle.isNotBlank() }
    val longNoteEntries = allEntries.count { it.entry.noteText.length >= 100 }
    val photoEntries = allEntries.count { it.photos.isNotEmpty() }
    val voiceEntries = allEntries.count { it.voiceMemos.isNotEmpty() }
    val favoriteEntries = allEntries.count { it.entry.isFavorite }
    val scaleRecordedCount = allEntries.count { it.scaleValues.isNotEmpty() }
    val goalActivityIds = goals.map { it.activityId }.toSet()
    val goalLogsCount = if (goalActivityIds.isEmpty()) 0 else {
      allEntries.count { entry -> entry.activities.any { it.id in goalActivityIds } }
    }
    val customMoodOrThemeCount = moods.count { !it.isDefault } +
      (if (preferences.paletteId != MoodPaletteId.FRESH_MINT) 1 else 0) +
      (if (preferences.amoledDark) 1 else 0)
    val customTemplateOrUsedCount = templates.count { !it.isBuiltin } +
      allEntries.count { e -> e.entry.noteTitle.isNotBlank() && templates.any { it.title == e.entry.noteTitle } }
    val enabledRemindersCount = reminders.count { it.isEnabled }
    val pinConfigured = if (preferences.isPinLockEnabled) 1 else 0
    val backupCreated = if (preferences.hasCreatedBackup) 1 else 0
    val currentStreak = StatsCalculator.calculateCurrentStreak(loggedDates, today)

    val items = listOf(
      buildTiered(
        id = "first_steps",
        title = "最初のステップ",
        description = "日記を記録した回数（1 / 10 / 50）",
        iconKey = "happy",
        value = allEntries.size,
        t1 = 1, t2 = 10, t3 = 50,
      ),
      buildTiered(
        id = "daily_streak",
        title = "毎日の習慣",
        description = "連続記録日数（3 / 14 / 30 日）",
        iconKey = "sunny",
        value = maxOf(longestStreak, currentStreak),
        t1 = 3, t2 = 14, t3 = 30,
      ),
      buildTiered(
        id = "journal_veteran",
        title = "記録の達人",
        description = "累計記録数（100 / 365 / 1000 件）",
        iconKey = "book",
        value = allEntries.size,
        t1 = 100, t2 = 365, t3 = 1000,
      ),
      buildTiered(
        id = "monthly_traveler",
        title = "季節をめぐる旅人",
        description = "記録のある月数（1 / 6 / 12 ヶ月）",
        iconKey = "calendar",
        value = uniqueMonths,
        t1 = 1, t2 = 6, t3 = 12,
      ),
      buildTiered(
        id = "positive_vibes",
        title = "ポジティブデイズ",
        description = "良い・最高の気分の記録数（5 / 30 / 100）",
        iconKey = "satisfied",
        value = goodOrRadCount,
        t1 = 5, t2 = 30, t3 = 100,
      ),
      buildTiered(
        id = "mood_rainbow",
        title = "心のグラデーション",
        description = "記録に使った気分の種類数（3 / 5 / 8）",
        iconKey = "calm",
        value = distinctMoodsUsed,
        t1 = 3, t2 = 5, t3 = 8,
      ),
      buildTiered(
        id = "activity_explorer",
        title = "アクティビティ探検家",
        description = "記録した活動の種類数（5 / 15 / 30）",
        iconKey = "walk",
        value = distinctActivitiesUsed,
        t1 = 5, t2 = 15, t3 = 30,
      ),
      buildTiered(
        id = "multitasker",
        title = "充実の一日",
        description = "1回で3つ以上活動を選んだ記録数（1 / 10 / 50）",
        iconKey = "fitness",
        value = multiActivityEntries,
        t1 = 1, t2 = 10, t3 = 50,
      ),
      buildTiered(
        id = "note_writer",
        title = "メモライター",
        description = "メモやタイトルを書いた回数（5 / 25 / 100）",
        iconKey = "study",
        value = notedEntries,
        t1 = 5, t2 = 25, t3 = 100,
      ),
      buildTiered(
        id = "storyteller",
        title = "ストーリーテラー",
        description = "100文字以上のメモを書いた回数（1 / 10 / 30）",
        iconKey = "movie",
        value = longNoteEntries,
        t1 = 1, t2 = 10, t3 = 30,
      ),
      buildTiered(
        id = "photo_keeper",
        title = "アルバム作家",
        description = "写真を添付した記録数（1 / 10 / 50）",
        iconKey = "outdoor",
        value = photoEntries,
        t1 = 1, t2 = 10, t3 = 50,
      ),
      buildTiered(
        id = "voice_diary",
        title = "声のタイムカプセル",
        description = "音声メモを録音した記録数（1 / 5 / 20）",
        iconKey = "music",
        value = voiceEntries,
        t1 = 1, t2 = 5, t3 = 20,
      ),
      buildTiered(
        id = "favorite_collector",
        title = "宝物コレクター",
        description = "お気に入り登録した記録数（1 / 10 / 30）",
        iconKey = "heart",
        value = favoriteEntries,
        t1 = 1, t2 = 10, t3 = 30,
      ),
      buildTiered(
        id = "scale_analyst",
        title = "セルフチェック名人",
        description = "尺度を記録した回数（1 / 15 / 60）",
        iconKey = "focus",
        value = scaleRecordedCount,
        t1 = 1, t2 = 15, t3 = 60,
      ),
      buildTiered(
        id = "goal_challenger",
        title = "目標チャレンジャー",
        description = "目標を登録した数（1 / 3 / 5）",
        iconKey = "star",
        value = goals.size,
        t1 = 1, t2 = 3, t3 = 5,
      ),
      buildTiered(
        id = "habit_champion",
        title = "習慣チャンピオン",
        description = "目標連動アクティビティの記録数（7 / 30 / 100）",
        iconKey = "run",
        value = goalLogsCount,
        t1 = 7, t2 = 30, t3 = 100,
      ),
      buildTiered(
        id = "milestone_planner",
        title = "大切な日の案内人",
        description = "大切な日（Milestones）の登録数（1 / 3 / 5）",
        iconKey = "cake",
        value = milestones.size,
        t1 = 1, t2 = 3, t3 = 5,
      ),
      buildTiered(
        id = "palette_designer",
        title = "カラーデザイナー",
        description = "カスタム気分追加や配色カスタマイズ数（1 / 3 / 5）",
        iconKey = "star",
        value = customMoodOrThemeCount,
        t1 = 1, t2 = 3, t3 = 5,
      ),
      buildTiered(
        id = "template_author",
        title = "テンプレートマスター",
        description = "独自テンプレート作成・活用回数（1 / 5 / 15）",
        iconKey = "meditation",
        value = customTemplateOrUsedCount,
        t1 = 1, t2 = 5, t3 = 15,
      ),
      buildTiered(
        id = "reminder_ready",
        title = "リマインダー習慣",
        description = "有効な通知リマインダー数（1 / 2 / 3）",
        iconKey = "call",
        value = enabledRemindersCount,
        t1 = 1, t2 = 2, t3 = 3,
      ),
      buildSingle(
        id = "keeper_of_secrets",
        title = "秘密の守護者",
        description = "PINロックを設定してプライバシーを保護",
        iconKey = "home",
        achieved = pinConfigured > 0,
      ),
      buildSingle(
        id = "data_guardian",
        title = "データの守り人",
        description = "バックアップ（ZIP / 暗号化 / SAF）を作成",
        iconKey = "work",
        achieved = backupCreated > 0,
      ),
    )

    return AchievementsSummary(
      items = items,
      totalEarnedStars = items.sumOf { it.earnedStars },
      totalMaxStars = items.sumOf { it.maxStars },
      unlockedCount = items.count { it.isUnlocked },
    )
  }

  private fun buildTiered(
    id: String,
    title: String,
    description: String,
    iconKey: String,
    value: Int,
    t1: Int,
    t2: Int,
    t3: Int,
  ): AchievementItem {
    val stars = when {
      value >= t3 -> 3
      value >= t2 -> 2
      value >= t1 -> 1
      else -> 0
    }
    val nextTarget = when (stars) {
      0 -> t1
      1 -> t2
      else -> t3
    }
    return AchievementItem(
      id = id,
      title = title,
      description = description,
      iconKey = iconKey,
      currentValue = value,
      nextTarget = nextTarget,
      earnedStars = stars,
      maxStars = 3,
    )
  }

  private fun buildSingle(
    id: String,
    title: String,
    description: String,
    iconKey: String,
    achieved: Boolean,
  ): AchievementItem {
    return AchievementItem(
      id = id,
      title = title,
      description = description,
      iconKey = iconKey,
      currentValue = if (achieved) 1 else 0,
      nextTarget = 1,
      earnedStars = if (achieved) 3 else 0,
      maxStars = 3,
    )
  }
}
