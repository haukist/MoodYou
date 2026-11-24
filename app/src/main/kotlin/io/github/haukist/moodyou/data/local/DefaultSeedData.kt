package io.github.haukist.moodyou.data.local

import androidx.annotation.VisibleForTesting
import androidx.room.withTransaction
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.AppMetadataEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.MoodGroupEntity
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.ScalePresets
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.util.Collections
import java.util.WeakHashMap

/** Seeds core mood invariants and one-time initial defaults per database instance. */
object DefaultSeedData {
  internal const val KEY_INITIAL_SEED_VERSION = "initial_seed_version"
  private const val CURRENT_SEED_VERSION_NUM = 1
  internal const val CURRENT_SEED_VERSION = "$CURRENT_SEED_VERSION_NUM"

  internal sealed interface SeedAction {
    data object Initial : SeedAction
    data class Upgrade(val fromVersion: Int) : SeedAction
    data object None : SeedAction
  }

  // Shared mutex safely serializes seed/upgrade transitions across DB instances.
  private val seedMutex = Mutex()
  private val seededDatabases: MutableSet<MoodYouDatabase> =
    Collections.synchronizedSet(Collections.newSetFromMap(WeakHashMap()))

  /**
   * Classifies what seed action should run for [storedVersion].
   *
   * Unparseable/corrupt markers resolve to [SeedAction.None] so user-deleted defaults do not
   * silently resurrect, and future version bumps must run incremental additions in
   * [SeedAction.Upgrade] rather than re-filling optional tables.
   */
  internal fun resolveSeedAction(storedVersion: String?): SeedAction {
    if (storedVersion.isNullOrBlank()) return SeedAction.Initial
    val parsedVersion = storedVersion.trim().toIntOrNull() ?: return SeedAction.None
    return if (parsedVersion < CURRENT_SEED_VERSION_NUM) {
      SeedAction.Upgrade(fromVersion = parsedVersion)
    } else {
      SeedAction.None
    }
  }

  /**
   * Persists the current seed marker inside the caller's active database transaction so optional
   * user-deletable defaults are not re-inserted after subsequent restarts.
   */
  internal suspend fun markSeeded(database: MoodYouDatabase) {
    database.appMetadataDao().putValue(
      AppMetadataEntity(key = KEY_INITIAL_SEED_VERSION, value = CURRENT_SEED_VERSION),
    )
  }

  @VisibleForTesting
  internal fun clearCacheForTest() {
    seededDatabases.clear()
  }

  /**
   * Ensures core mood definitions exist on first check per process (cached per [db] instance) and
   * seeds optional user-deletable defaults at most once per database lifecycle via
   * [KEY_INITIAL_SEED_VERSION].
   */
  suspend fun ensureSeeded(db: MoodYouDatabase) {
    if (db in seededDatabases) return
    val quickAction = resolveSeedAction(db.appMetadataDao().getValue(KEY_INITIAL_SEED_VERSION))
    if (quickAction == SeedAction.None && db.moodDao().hasCoreMoods()) {
      seededDatabases.add(db)
      return
    }

    seedMutex.withLock {
      if (db in seededDatabases) return
      db.withTransaction {
        ensureCoreMoods(db)
        when (resolveSeedAction(db.appMetadataDao().getValue(KEY_INITIAL_SEED_VERSION))) {
          SeedAction.Initial -> {
            seedOptionalDefaults(db)
            markSeeded(db)
          }
          is SeedAction.Upgrade -> {
            // Incremental upgrades belong here; never re-seed optional user-deletable defaults.
            markSeeded(db)
          }
          SeedAction.None -> Unit
        }
      }
      // Cache only after the transaction has committed cleanly.
      seededDatabases.add(db)
    }
  }

  private suspend fun ensureCoreMoods(db: MoodYouDatabase) {
    val moodDao = db.moodDao()
    if (moodDao.getMoodGroups().isEmpty()) {
      moodDao.insertMoodGroups(defaultMoodGroups())
    }
    if (moodDao.getMoodCount() == 0) {
      moodDao.insertMoods(defaultMoods())
    }
  }

  private suspend fun seedOptionalDefaults(db: MoodYouDatabase) {
    val activityDao = db.activityDao()
    val reminderDao = db.reminderDao()
    val scaleDao = db.scaleDao()
    val templateDao = db.writingTemplateDao()

    if (activityDao.getGroupCount() == 0) {
      seedActivities(activityDao)
    }
    if (reminderDao.getCount() == 0) {
      reminderDao.insertReminder(defaultReminder())
    }
    if (scaleDao.getScaleCount() == 0) {
      scaleDao.insertScale(starterScale())
    }
    if (templateDao.getCount() == 0) {
      templateDao.insertTemplates(defaultWritingTemplates())
    }
  }

  private fun defaultReminder(): ReminderEntity = ReminderEntity(
    hour = 21,
    minute = 0,
    daysMask = ReminderEntity.ALL_DAYS_MASK,
    message = "今日の気分はどうでしたか？",
    isEnabled = false,
  )

  internal fun starterScale(): ScaleEntity {
    val starter = ScalePresets.all.first()
    return ScaleEntity(
      name = starter.name,
      iconKey = starter.iconKey,
      scaleType = starter.scaleType,
      labelsJson = ScaleEntity.encodeLabels(starter.labels),
      sortOrder = 0,
    )
  }

  fun defaultWritingTemplates(): List<WritingTemplateEntity> = listOf(
    WritingTemplateEntity(
      title = "感謝日記",
      bodyMarkdown = "**今日感謝したいこと**\n- \n- \n- \n\n**その理由**\n",
      iconKey = "heart",
      isBuiltin = true,
      sortOrder = 0,
    ),
    WritingTemplateEntity(
      title = "朝の振り返り",
      bodyMarkdown = "**今日の気分・コンディション**\n\n**今日いちばん大切にしたいこと**\n- ",
      iconKey = "sunny",
      isBuiltin = true,
      sortOrder = 1,
    ),
    WritingTemplateEntity(
      title = "To-Doリスト",
      bodyMarkdown = "**今日やること**\n- \n- \n\n**できたら嬉しいこと**\n- ",
      iconKey = "focus",
      isBuiltin = true,
      sortOrder = 2,
    ),
    WritingTemplateEntity(
      title = "夜のブレインダンプ",
      bodyMarkdown = "**頭の中にあること・気になっていること**\n- \n- \n\n**明日の自分に任せたいこと**\n",
      iconKey = "sleep",
      isBuiltin = true,
      sortOrder = 3,
    ),
    WritingTemplateEntity(
      title = "気分転換メモ",
      bodyMarkdown = "**今モヤモヤしていること**\n\n**5分でできる小さなリセット行動**\n- ",
      iconKey = "tired",
      isBuiltin = true,
      sortOrder = 4,
    ),
    WritingTemplateEntity(
      title = "セルフ振り返り",
      bodyMarkdown = "**今日うまくいったこと**\n- \n\n**次に向けての気づき**\n- ",
      iconKey = "meditation",
      isBuiltin = true,
      sortOrder = 5,
    ),
    WritingTemplateEntity(
      title = "他者への思いやり",
      bodyMarkdown = "**誰かにしてもらって嬉しかったこと**\n\n**誰かに届けたい小さな親切**\n",
      iconKey = "friends",
      isBuiltin = true,
      sortOrder = 6,
    ),
    WritingTemplateEntity(
      title = "不安を手放す",
      bodyMarkdown = "**いま心配していること**\n\n**自分でコントロールできること**\n- \n\n**今は考えなくてよいこと**\n- ",
      iconKey = "calm",
      isBuiltin = true,
      sortOrder = 7,
    ),
    WritingTemplateEntity(
      title = "アイデアメモ",
      bodyMarkdown = "**思いついたアイデア**\n\n**最初の一歩**\n- ",
      iconKey = "star",
      isBuiltin = true,
      sortOrder = 8,
    ),
  )

  internal fun defaultMoodGroups() = listOf(
    MoodGroupEntity(id = 5, defaultKey = "rad", sortOrder = 5),
    MoodGroupEntity(id = 4, defaultKey = "good", sortOrder = 4),
    MoodGroupEntity(id = 3, defaultKey = "meh", sortOrder = 3),
    MoodGroupEntity(id = 2, defaultKey = "bad", sortOrder = 2),
    MoodGroupEntity(id = 1, defaultKey = "awful", sortOrder = 1),
  )

  internal fun defaultMoods() = listOf(
    MoodEntity(groupId = 5, name = "最高", iconKey = "mood_5", sortOrder = 0, isDefault = true),
    MoodEntity(groupId = 4, name = "良い", iconKey = "mood_4", sortOrder = 0, isDefault = true),
    MoodEntity(groupId = 3, name = "普通", iconKey = "mood_3", sortOrder = 0, isDefault = true),
    MoodEntity(groupId = 2, name = "悪い", iconKey = "mood_2", sortOrder = 0, isDefault = true),
    MoodEntity(groupId = 1, name = "最悪", iconKey = "mood_1", sortOrder = 0, isDefault = true),
  )

  private suspend fun seedActivities(activityDao: io.github.haukist.moodyou.data.local.dao.ActivityDao) {
    val groups = listOf(
      "健康・睡眠" to listOf(
        "運動" to "fitness",
        "散歩" to "walk",
        "早寝" to "sleep",
        "瞑想" to "meditation",
        "入浴" to "bath",
      ),
      "感情・心の状態" to listOf(
        "うれしい" to "happy",
        "穏やか" to "calm",
        "集中" to "focus",
        "疲れ" to "tired",
        "不安" to "anxious",
      ),
      "趣味・リラックス" to listOf(
        "読書" to "book",
        "映画" to "movie",
        "ゲーム" to "game",
        "音楽" to "music",
        "リラックス" to "relax",
      ),
      "食事" to listOf(
        "自炊" to "cook",
        "外食" to "restaurant",
        "カフェ" to "coffee",
        "栄養バランス" to "healthy_food",
      ),
      "人付き合い" to listOf(
        "家族" to "family",
        "友達" to "friends",
        "デート" to "heart",
        "通話" to "call",
      ),
      "仕事・生活" to listOf(
        "仕事" to "work",
        "勉強" to "study",
        "掃除" to "clean",
        "買い物" to "shop",
        "外出" to "outdoor",
      ),
    )

    groups.forEachIndexed { groupIdx, (groupName, items) ->
      val groupId = activityDao.insertGroup(
        ActivityGroupEntity(name = groupName, sortOrder = groupIdx)
      )
      val entities = items.mapIndexed { itemIdx, (name, iconKey) ->
        ActivityEntity(
          groupId = groupId,
          name = name,
          iconKey = iconKey,
          sortOrder = itemIdx,
        )
      }
      activityDao.insertActivities(entities)
    }
  }
}
