package io.github.haukist.moodyou.reminder

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import io.github.haukist.moodyou.data.local.entity.ReminderEntity
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class ReminderSchedulerCancelTest {
  private val context = ApplicationProvider.getApplicationContext<Context>()

  private fun existingAlarmIntent(reminderId: Long): PendingIntent? = PendingIntent.getBroadcast(
    context,
    reminderId.toInt(),
    Intent(context, ReminderReceiver::class.java),
    PendingIntent.FLAG_NO_CREATE or PendingIntent.FLAG_IMMUTABLE,
  )

  @Test
  fun cancel_removesTheScheduledAlarmIntent() {
    val reminder = ReminderEntity(id = 987_654L, hour = 21, minute = 30, message = "test")
    try {
      ReminderScheduler.schedule(context, reminder)
      assertNotNull("scheduled reminder should have an alarm intent", existingAlarmIntent(reminder.id))

      ReminderScheduler.cancel(context, reminder.id)

      assertNull("cancelled reminder must not leave its PendingIntent behind", existingAlarmIntent(reminder.id))
    } finally {
      ReminderScheduler.cancel(context, reminder.id)
    }
  }

  @Test
  fun cancel_isANoOpForAReminderThatWasNeverScheduled() {
    ReminderScheduler.cancel(context, 123_456L)
    assertNull(existingAlarmIntent(123_456L))
  }
}
