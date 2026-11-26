package io.github.haukist.moodyou.reminder

import android.annotation.SuppressLint
import android.content.Context
import androidx.core.content.edit

/**
 * Remembers the trigger time of the occurrence each reminder last delivered, so a later reschedule
 * (e.g. after the wall clock is corrected backwards by a few seconds) never re-arms that same
 * occurrence and fires it twice. Only the exact fired instant is excluded, so deliberate large
 * clock changes still schedule every other occurrence normally.
 */
internal object ReminderFireLog {
  private const val PREFS_NAME = "reminder_fire_log"

  private fun key(reminderId: Long) = "last_fired_trigger_$reminderId"

  private fun prefs(context: Context) =
    context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

  fun lastFiredTriggerMillis(context: Context, reminderId: Long): Long? =
    prefs(context).getLong(key(reminderId), -1L).takeIf { it > 0L }

  /**
   * Called from a background thread right after delivery. Commits synchronously so the record is on
   * disk before the next alarm is armed and before the receiver's process may be torn down.
   */
  @SuppressLint("ApplySharedPref")
  fun record(context: Context, reminderId: Long, triggerAtMillis: Long) {
    prefs(context).edit(commit = true) { putLong(key(reminderId), triggerAtMillis) }
  }
}
