package io.github.haukist.moodyou.ui.components

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.lifecycle.compose.LifecycleResumeEffect
import kotlinx.coroutines.delay
import java.time.Duration
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime

/**
 * Today's date that stays current: it advances at midnight while the screen is shown and is
 * re-read on every resume (e.g. after the device slept past midnight or the time zone changed).
 * `remember { LocalDate.now() }` would keep showing yesterday until the screen left composition.
 */
@Composable
fun rememberToday(): LocalDate {
  var today by remember { mutableStateOf(LocalDate.now()) }
  LifecycleResumeEffect(Unit) {
    today = LocalDate.now()
    onPauseOrDispose { }
  }
  LaunchedEffect(today) {
    // Loop until the date really changes: a DST transition or a clock set back can wake us while
    // it is still "today", and a no-op assignment would never restart this effect.
    while (true) {
      val zone = ZoneId.systemDefault()
      val untilMidnight = Duration.between(ZonedDateTime.now(zone), today.plusDays(1).atStartOfDay(zone))
      // A small margin so the re-read lands after the date has actually changed.
      delay(untilMidnight.toMillis().coerceAtLeast(0L) + MIDNIGHT_MARGIN_MILLIS)
      val now = LocalDate.now(zone)
      if (now != today) {
        today = now
        break
      }
    }
  }
  return today
}

private const val MIDNIGHT_MARGIN_MILLIS = 1_000L
