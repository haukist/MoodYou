package io.github.haukist.moodyou.domain

import java.time.DayOfWeek
import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

object LogicalDateHelper {
  private val dateFormatter = DateTimeFormatter.ISO_LOCAL_DATE
  private val timeFormatter = DateTimeFormatter.ofPattern("H:mm", Locale.JAPAN)

  fun isAfterMidnightWindow(time: LocalTime): Boolean = time.hour in 0..3

  fun toDateString(date: LocalDate): String = date.format(dateFormatter)

  fun parseDate(raw: String): LocalDate = LocalDate.parse(raw, dateFormatter)

  fun monthPrefix(yearMonth: YearMonth): String =
    String.format(Locale.ROOT, "%04d-%02d-%%", yearMonth.year, yearMonth.monthValue)

  fun formatYearMonthJa(yearMonth: YearMonth): String =
    "${yearMonth.year}年${yearMonth.monthValue}月"

  fun formatTime(timestampMillis: Long, zoneId: ZoneId = ZoneId.systemDefault()): String {
    val time = Instant.ofEpochMilli(timestampMillis).atZone(zoneId).toLocalTime()
    return time.format(timeFormatter)
  }

  fun formatLocalTime(hour: Int, minute: Int): String =
    String.format(Locale.ROOT, "%d:%02d", hour, minute)

  fun weekdayShortJa(dayOfWeek: DayOfWeek): String = when (dayOfWeek) {
    DayOfWeek.MONDAY -> "月"
    DayOfWeek.TUESDAY -> "火"
    DayOfWeek.WEDNESDAY -> "水"
    DayOfWeek.THURSDAY -> "木"
    DayOfWeek.FRIDAY -> "金"
    DayOfWeek.SATURDAY -> "土"
    DayOfWeek.SUNDAY -> "日"
  }

  fun formatEntryDateLabel(date: LocalDate, today: LocalDate = LocalDate.now()): String {
    val base = "${date.monthValue}月${date.dayOfMonth}日(${weekdayShortJa(date.dayOfWeek)})"
    return when (date) {
      today -> "今日・$base"
      today.minusDays(1) -> "昨日・$base"
      else -> base
    }
  }

  fun combineToEpochMillis(
    date: LocalDate,
    hour: Int,
    minute: Int,
    zoneId: ZoneId = ZoneId.systemDefault(),
  ): Long {
    val ldt = LocalDateTime.of(date, LocalTime.of(hour, minute))
    return ldt.atZone(zoneId).toInstant().toEpochMilli()
  }
}
