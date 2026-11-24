package io.github.haukist.moodyou.data.local

import androidx.room.withTransaction
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.ActivityGroupEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.MoodGroupEntity
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.local.entity.ScalePresets
import io.github.haukist.moodyou.data.local.entity.WritingTemplateEntity
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock

/** Seeds default moods, activity groups, activities, starter scale, templates, and reminder idempotently. */
object DefaultSeedData {
  private val seedMutex = Mutex()

  suspend fun ensureSeeded(db: MoodYouDatabase) {
    seedMutex.withLock {
      db.withTransaction {
        val moodDao = db.moodDao()
        val activityDao = db.activityDao()
        val reminderDao = db.reminderDao()
        val scaleDao = db.scaleDao()
        val templateDao = db.writingTemplateDao()

        if (moodDao.getMoodGroups().isEmpty()) {
          moodDao.insertMoodGroups(defaultMoodGroups())
        }
        if (moodDao.getMoodCount() == 0) {
          moodDao.insertMoods(defaultMoods())
        }
        if (activityDao.getGroupCount() == 0) {
          seedActivities(activityDao)
        }
        if (reminderDao.getCount() == 0) {
          reminderDao.insertReminder(
            ReminderEntity(
              hour = 21,
              minute = 0,
              daysMask = ReminderEntity.ALL_DAYS_MASK,
              message = "今日の気分はどうでしたか？",
              isEnabled = false,
            )
          )
        }
        if (scaleDao.getScaleCount() == 0) {
          val starter = ScalePresets.all.first()
          scaleDao.insertScale(
            ScaleEntity(
              name = starter.name,
              iconKey = starter.iconKey,
              scaleType = starter.scaleType,
              labelsJson = ScaleEntity.encodeLabels(starter.labels),
              sortOrder = 0,
            )
          )
        }
        if (templateDao.getCount() == 0) {
          templateDao.insertTemplates(defaultWritingTemplates())
        }
      }
    }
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

  private fun defaultMoodGroups() = listOf(
    MoodGroupEntity(id = 5, defaultKey = "rad", sortOrder = 5),
    MoodGroupEntity(id = 4, defaultKey = "good", sortOrder = 4),
    MoodGroupEntity(id = 3, defaultKey = "meh", sortOrder = 3),
    MoodGroupEntity(id = 2, defaultKey = "bad", sortOrder = 2),
    MoodGroupEntity(id = 1, defaultKey = "awful", sortOrder = 1),
  )

  private fun defaultMoods() = listOf(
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
