package io.github.haukist.moodyou.reminder

import android.Manifest
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.os.Build
import android.util.Log
import android.view.View
import android.widget.RemoteViews
import androidx.compose.ui.graphics.toArgb
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.core.net.toUri
import io.github.haukist.moodyou.MoodYouApplication
import io.github.haukist.moodyou.MainActivity
import io.github.haukist.moodyou.R
import io.github.haukist.moodyou.data.local.DefaultSeedData
import io.github.haukist.moodyou.data.local.MoodYouDatabase
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.preferences.UserPreferencesRepository
import io.github.haukist.moodyou.ui.theme.moodPaletteFor
import io.github.haukist.moodyou.widget.WidgetBitmapRenderer
import kotlin.math.roundToInt

object NotificationHelper {
  private const val TAG = "NotificationHelper"
  const val CHANNEL_ID = "moodyou_reminders"
  const val CHANNEL_MILESTONES = "moodyou_milestones"
  const val CHANNEL_MEMORIES = "moodyou_memories"

  const val EXTRA_OPEN_QUICK_ENTRY = "io.github.haukist.moodyou.EXTRA_OPEN_QUICK_ENTRY"
  const val EXTRA_PRESELECTED_MOOD_ID = "io.github.haukist.moodyou.EXTRA_PRESELECTED_MOOD_ID"
  const val EXTRA_PRESELECTED_ACTIVITY_ID = "io.github.haukist.moodyou.EXTRA_PRESELECTED_ACTIVITY_ID"
  const val EXTRA_TARGET_ROUTE = "io.github.haukist.moodyou.EXTRA_TARGET_ROUTE"
  const val EXTRA_NOTIFICATION_ID = "io.github.haukist.moodyou.EXTRA_NOTIFICATION_ID"

  const val NO_NOTIFICATION_ID = Int.MIN_VALUE
  const val TEST_REMINDER_ID = 90_001L
  const val DEFAULT_REMINDER_PROMPT = "今日の気分はどうでしたか？"

  private const val NOTIFICATION_ACCENT_COLOR = 0xFF0D7A5F.toInt()
  private const val MOOD_SLOT_COUNT = 5

  private val collapsedBtnIds = intArrayOf(
    R.id.notification_mood_collapsed_btn_0,
    R.id.notification_mood_collapsed_btn_1,
    R.id.notification_mood_collapsed_btn_2,
    R.id.notification_mood_collapsed_btn_3,
    R.id.notification_mood_collapsed_btn_4,
  )

  private val collapsedIconIds = intArrayOf(
    R.id.notification_mood_collapsed_icon_0,
    R.id.notification_mood_collapsed_icon_1,
    R.id.notification_mood_collapsed_icon_2,
    R.id.notification_mood_collapsed_icon_3,
    R.id.notification_mood_collapsed_icon_4,
  )

  private val expandedItemIds = intArrayOf(
    R.id.notification_mood_expanded_item_0,
    R.id.notification_mood_expanded_item_1,
    R.id.notification_mood_expanded_item_2,
    R.id.notification_mood_expanded_item_3,
    R.id.notification_mood_expanded_item_4,
  )

  private val expandedIconIds = intArrayOf(
    R.id.notification_mood_expanded_icon_0,
    R.id.notification_mood_expanded_icon_1,
    R.id.notification_mood_expanded_icon_2,
    R.id.notification_mood_expanded_icon_3,
    R.id.notification_mood_expanded_icon_4,
  )

  private val expandedLabelIds = intArrayOf(
    R.id.notification_mood_expanded_label_0,
    R.id.notification_mood_expanded_label_1,
    R.id.notification_mood_expanded_label_2,
    R.id.notification_mood_expanded_label_3,
    R.id.notification_mood_expanded_label_4,
  )

  fun ensureChannel(context: Context) {
    val manager = context.getSystemService(NotificationManager::class.java) ?: return
    if (manager.getNotificationChannel(CHANNEL_ID) == null) {
      val channel = NotificationChannel(
        CHANNEL_ID,
        "毎日の気分リマインダー",
        NotificationManager.IMPORTANCE_HIGH,
      ).apply {
        description = "Mood You の気分記録を知らせるリマインダー通知"
      }
      manager.createNotificationChannel(channel)
    }
    if (manager.getNotificationChannel(CHANNEL_MILESTONES) == null) {
      val channel = NotificationChannel(
        CHANNEL_MILESTONES,
        "大切な日・記念日",
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply {
        description = "登録した大切な日のカウントダウンや当日の通知"
      }
      manager.createNotificationChannel(channel)
    }
    if (manager.getNotificationChannel(CHANNEL_MEMORIES) == null) {
      val channel = NotificationChannel(
        CHANNEL_MEMORIES,
        "思い出（On This Day）",
        NotificationManager.IMPORTANCE_DEFAULT,
      ).apply {
        description = "過去の同じ日の記録を振り返る朝の通知"
      }
      manager.createNotificationChannel(channel)
    }
  }

  fun hasNotificationPermission(context: Context): Boolean {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
    return ContextCompat.checkSelfPermission(
      context,
      Manifest.permission.POST_NOTIFICATIONS,
    ) == PackageManager.PERMISSION_GRANTED
  }

  /**
   * Posts [notification] only when POST_NOTIFICATIONS is granted, re-checked immediately before
   * `notify()` because the user can revoke it at any time (e.g. while a worker is running).
   */
  private fun notifyIfPermitted(context: Context, id: Int, notification: Notification) {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
      ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
      PackageManager.PERMISSION_GRANTED
    ) {
      return
    }
    try {
      NotificationManagerCompat.from(context).notify(id, notification)
    } catch (e: SecurityException) {
      Log.w(TAG, "Notification permission revoked before notify($id)", e)
    }
  }

  internal fun selectFiveTierMoods(activeMoods: List<MoodEntity>): List<MoodEntity> =
    (5 downTo 1).mapNotNull { tier ->
      activeMoods.firstOrNull { it.groupId == tier && it.isDefault }
        ?: activeMoods.firstOrNull { it.groupId == tier }
    }

  internal fun resolvePromptMessage(message: String): String =
    message.trim().ifBlank { DEFAULT_REMINDER_PROMPT }

  internal fun contentPendingIntentRequestCode(notificationId: Int): Int =
    notificationId * 10

  internal fun moodPendingIntentRequestCode(notificationId: Int, slotIndex: Int): Int =
    notificationId * 10 + slotIndex + 1

  internal fun resolveNotificationLabelColor(baseColorArgb: Int, isNightMode: Boolean): Int {
    if (isNightMode) return baseColorArgb
    val r = (baseColorArgb shr 16) and 0xFF
    val g = (baseColorArgb shr 8) and 0xFF
    val b = baseColorArgb and 0xFF
    val luminance = (0.2126 * r + 0.7152 * g + 0.0722 * b) / 255.0
    if (luminance <= 0.45) return baseColorArgb
    val dr = (r * 0.72).roundToInt().coerceIn(0, 255)
    val dg = (g * 0.72).roundToInt().coerceIn(0, 255)
    val db = (b * 0.72).roundToInt().coerceIn(0, 255)
    return (0xFF shl 24) or (dr shl 16) or (dg shl 8) or db
  }

  suspend fun showReminderNotification(context: Context, reminderId: Long, message: String) {
    ensureChannel(context)
    if (!hasNotificationPermission(context)) return

    val app = context.applicationContext as? MoodYouApplication
    val db = app?.database ?: MoodYouDatabase.getInstance(context)
    val prefsRepo = app?.preferencesRepository ?: UserPreferencesRepository(context)
    DefaultSeedData.ensureSeeded(db)

    val fiveTierMoods = selectFiveTierMoods(db.moodDao().getActiveMoods())
    val prefs = prefsRepo.getCurrent()
    val palette = moodPaletteFor(prefs.paletteId, prefs.customPaletteHexes)
    val isNightMode =
      (context.resources.configuration.uiMode and Configuration.UI_MODE_NIGHT_MASK) ==
        Configuration.UI_MODE_NIGHT_YES

    val notificationId = reminderId.toInt()
    val promptText = resolvePromptMessage(message)

    val openIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
      data = "moodyou://reminder/$notificationId/open".toUri()
      putExtra(EXTRA_OPEN_QUICK_ENTRY, true)
      putExtra(EXTRA_NOTIFICATION_ID, notificationId)
    }
    val contentPendingIntent = PendingIntent.getActivity(
      context,
      contentPendingIntentRequestCode(notificationId),
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val builder = NotificationCompat.Builder(context, CHANNEL_ID)
      .setSmallIcon(R.drawable.ic_notification_mood)
      .setColor(NOTIFICATION_ACCENT_COLOR)
      .setContentTitle(context.getString(R.string.app_name))
      .setContentText(promptText)
      .setCategory(NotificationCompat.CATEGORY_REMINDER)
      .setPriority(NotificationCompat.PRIORITY_HIGH)
      .setAutoCancel(true)
      .setContentIntent(contentPendingIntent)

    if (fiveTierMoods.isNotEmpty()) {
      val collapsedViews = RemoteViews(context.packageName, R.layout.notification_reminder_collapsed)
      val expandedViews = RemoteViews(context.packageName, R.layout.notification_reminder_expanded)
      expandedViews.setTextViewText(R.id.notification_prompt, promptText)

      for (index in 0 until MOOD_SLOT_COUNT) {
        if (index < fiveTierMoods.size) {
          val mood = fiveTierMoods[index]
          val moodColorArgb = palette.colorForLevel(mood.groupId).toArgb()
          val labelColorArgb = resolveNotificationLabelColor(moodColorArgb, isNightMode)
          val bitmap = WidgetBitmapRenderer.renderMoodFaceBitmap(
            level = mood.groupId,
            colorArgb = moodColorArgb,
            sizePx = 96,
          )
          val moodIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            data = "moodyou://reminder/$notificationId/mood/${mood.id}".toUri()
            putExtra(EXTRA_OPEN_QUICK_ENTRY, true)
            putExtra(EXTRA_PRESELECTED_MOOD_ID, mood.id)
            putExtra(EXTRA_NOTIFICATION_ID, notificationId)
          }
          val moodPendingIntent = PendingIntent.getActivity(
            context,
            moodPendingIntentRequestCode(notificationId, index),
            moodIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
          )

          collapsedViews.setViewVisibility(collapsedBtnIds[index], View.VISIBLE)
          collapsedViews.setImageViewBitmap(collapsedIconIds[index], bitmap)
          collapsedViews.setContentDescription(collapsedBtnIds[index], mood.name)
          collapsedViews.setOnClickPendingIntent(collapsedBtnIds[index], moodPendingIntent)

          expandedViews.setViewVisibility(expandedItemIds[index], View.VISIBLE)
          expandedViews.setImageViewBitmap(expandedIconIds[index], bitmap)
          expandedViews.setTextViewText(expandedLabelIds[index], mood.name)
          expandedViews.setTextColor(expandedLabelIds[index], labelColorArgb)
          expandedViews.setContentDescription(expandedItemIds[index], mood.name)
          expandedViews.setOnClickPendingIntent(expandedItemIds[index], moodPendingIntent)
        } else {
          collapsedViews.setViewVisibility(collapsedBtnIds[index], View.GONE)
          expandedViews.setViewVisibility(expandedItemIds[index], View.GONE)
        }
      }

      builder
        .setStyle(NotificationCompat.DecoratedCustomViewStyle())
        .setCustomContentView(collapsedViews)
        .setCustomBigContentView(expandedViews)
    }

    notifyIfPermitted(context, notificationId, builder.build())
  }

  fun showMilestoneNotification(
    context: Context,
    milestoneId: Long,
    title: String,
    body: String,
  ) {
    ensureChannel(context)
    if (!hasNotificationPermission(context)) return

    val openIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
      putExtra(EXTRA_TARGET_ROUTE, "MILESTONES")
    }
    val pendingIntent = PendingIntent.getActivity(
      context,
      (30_000L + milestoneId).toInt(),
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val notification = NotificationCompat.Builder(context, CHANNEL_MILESTONES)
      .setSmallIcon(R.drawable.ic_notification_mood)
      .setColor(NOTIFICATION_ACCENT_COLOR)
      .setContentTitle(title)
      .setContentText(body)
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setAutoCancel(true)
      .setContentIntent(pendingIntent)
      .build()

    notifyIfPermitted(context, (30_000L + milestoneId).toInt(), notification)
  }

  fun showMemoriesNotification(context: Context, count: Int) {
    ensureChannel(context)
    if (!hasNotificationPermission(context)) return

    val openIntent = Intent(context, MainActivity::class.java).apply {
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
      putExtra(EXTRA_TARGET_ROUTE, "MEMORIES")
    }
    val pendingIntent = PendingIntent.getActivity(
      context,
      40_001,
      openIntent,
      PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
    )

    val notification = NotificationCompat.Builder(context, CHANNEL_MEMORIES)
      .setSmallIcon(R.drawable.ic_notification_mood)
      .setColor(NOTIFICATION_ACCENT_COLOR)
      .setContentTitle("過去の今日の思い出")
      .setContentText("${count}件の思い出があります。振り返ってみましょう。")
      .setPriority(NotificationCompat.PRIORITY_DEFAULT)
      .setAutoCancel(true)
      .setContentIntent(pendingIntent)
      .build()

    notifyIfPermitted(context, 40_001, notification)
  }
}
