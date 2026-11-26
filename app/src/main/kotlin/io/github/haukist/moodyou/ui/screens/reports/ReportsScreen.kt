package io.github.haukist.moodyou.ui.screens.reports

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedButton
import androidx.compose.material3.SegmentedButtonDefaults
import androidx.compose.material3.SingleChoiceSegmentedButtonRow
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.produceState
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import io.github.haukist.moodyou.domain.AdvancedStatsCalculator
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MonthlyReportSummary
import io.github.haukist.moodyou.domain.WeeklyReportSummary
import io.github.haukist.moodyou.domain.YearlyReportSummary
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.MoodBadge
import io.github.haukist.moodyou.ui.components.rememberToday
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import java.time.format.DateTimeFormatter
import java.time.temporal.TemporalAdjusters
import java.util.Locale
import kotlin.math.roundToInt

private enum class ReportPeriod(val label: String) {
  WEEKLY("週次"),
  MONTHLY("月次"),
  YEARLY("年次"),
}

private data class ReportKey(
  val period: ReportPeriod,
  val weekStart: LocalDate,
  val month: YearMonth,
  val year: Int,
  val startOfWeek: WeekStartDay,
)

private sealed interface ReportData {
  data class Weekly(val summary: WeeklyReportSummary) : ReportData
  data class Monthly(val summary: MonthlyReportSummary) : ReportData
  data class Yearly(val summary: YearlyReportSummary) : ReportData
}

private data class KeyedReport(val key: ReportKey, val data: ReportData)

private const val STALE_REPORT_DIM_DELAY_MS = 150L

private fun computeReport(entries: List<EntryWithDetails>, key: ReportKey): ReportData =
  when (key.period) {
    ReportPeriod.WEEKLY -> ReportData.Weekly(
      AdvancedStatsCalculator.calculateWeeklyReport(
        entries = entries,
        weekStart = key.weekStart,
        startOfWeek = key.startOfWeek,
      )
    )
    ReportPeriod.MONTHLY -> ReportData.Monthly(
      AdvancedStatsCalculator.calculateMonthlyReport(entries, key.month)
    )
    ReportPeriod.YEARLY -> ReportData.Yearly(
      AdvancedStatsCalculator.calculateYearlyReport(entries, key.year)
    )
  }

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun ReportsScreen(
  allEntries: List<EntryWithDetails>,
  moods: List<MoodEntity>,
  startOfWeek: WeekStartDay,
  onBack: () -> Unit,
  onOpenPdfExport: (LocalDate, LocalDate, String) -> Unit = { _, _, _ -> },
) {
  val today = rememberToday()
  val firstDayOfWeek = if (startOfWeek == WeekStartDay.MONDAY) DayOfWeek.MONDAY else DayOfWeek.SUNDAY
  var period by remember { mutableStateOf(ReportPeriod.WEEKLY) }
  var weekOffset by remember { mutableIntStateOf(0) }
  var monthOffset by remember { mutableIntStateOf(0) }
  var yearOffset by remember { mutableIntStateOf(0) }

  val currentWeekStart = today
    .with(TemporalAdjusters.previousOrSame(firstDayOfWeek))
    .plusWeeks(weekOffset.toLong())
  val currentMonth = YearMonth.now().plusMonths(monthOffset.toLong())
  val currentYear = today.year + yearOffset

  val activeDateRange: Pair<LocalDate, LocalDate> = when (period) {
    ReportPeriod.WEEKLY -> currentWeekStart to currentWeekStart.plusDays(6)
    ReportPeriod.MONTHLY -> currentMonth.atDay(1) to currentMonth.atEndOfMonth()
    ReportPeriod.YEARLY -> LocalDate.of(currentYear, 1, 1) to LocalDate.of(currentYear, 12, 31)
  }

  // Full-history aggregation can take tens of milliseconds; compute it off the main thread. While a
  // new period is being computed, keep the previous result on screen (so the list keeps its scroll
  // position and does not flash a spinner) and dim it only if the computation is noticeably slow.
  val reportKey = ReportKey(period, currentWeekStart, currentMonth, currentYear, startOfWeek)
  val report by produceState<KeyedReport?>(initialValue = null, allEntries, reportKey) {
    val computed = withContext(Dispatchers.Default) {
      computeReport(allEntries, reportKey)
    }
    value = KeyedReport(reportKey, computed)
  }
  val isReportStale = report != null && report?.key != reportKey
  val dimStaleReport by produceState(initialValue = false, isReportStale) {
    value = false
    if (isReportStale) {
      delay(STALE_REPORT_DIM_DELAY_MS)
      value = true
    }
  }

  val palette = LocalMoodPalette.current
  val moodLabels = remember(moods) {
    (5 downTo 1).associateWith { tier ->
      moods.firstOrNull { it.groupId == tier && it.isDefault }?.name
        ?: moods.firstOrNull { it.groupId == tier }?.name
        ?: "Lv.$tier"
    }
  }

  Scaffold(
    topBar = {
      TopAppBar(
        navigationIcon = {
          IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "戻る")
          }
        },
        title = { Text("インサイトレポート", fontWeight = FontWeight.Bold) },
        actions = {
          IconButton(
            onClick = {
              onOpenPdfExport(activeDateRange.first, activeDateRange.second, period.label)
            }
          ) {
            Icon(Icons.Rounded.PictureAsPdf, contentDescription = "PDF出力")
          }
        },
      )
    },
  ) { innerPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
    ) {
      SingleChoiceSegmentedButtonRow(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 6.dp),
      ) {
        ReportPeriod.entries.forEachIndexed { idx, p ->
          SegmentedButton(
            selected = period == p,
            onClick = { period = p },
            shape = SegmentedButtonDefaults.itemShape(index = idx, count = ReportPeriod.entries.size),
          ) { Text(p.label) }
        }
      }

      val periodTitle = when (period) {
        ReportPeriod.WEEKLY -> {
          val fmt = DateTimeFormatter.ofPattern("M/d", Locale.JAPAN)
          "${currentWeekStart.format(fmt)} 〜 ${currentWeekStart.plusDays(6).format(fmt)}"
        }
        ReportPeriod.MONTHLY -> LogicalDateHelper.formatYearMonthJa(currentMonth)
        ReportPeriod.YEARLY -> "${currentYear}年"
      }

      Row(
        modifier = Modifier
          .fillMaxWidth()
          .padding(horizontal = 16.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        IconButton(
          onClick = {
            when (period) {
              ReportPeriod.WEEKLY -> weekOffset--
              ReportPeriod.MONTHLY -> monthOffset--
              ReportPeriod.YEARLY -> yearOffset--
            }
          }
        ) { Icon(Icons.Rounded.ChevronLeft, contentDescription = "前の期間") }
        Text(text = periodTitle, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
        IconButton(
          onClick = {
            when (period) {
              ReportPeriod.WEEKLY -> weekOffset++
              ReportPeriod.MONTHLY -> monthOffset++
              ReportPeriod.YEARLY -> yearOffset++
            }
          }
        ) { Icon(Icons.Rounded.ChevronRight, contentDescription = "次の期間") }
      }

      LazyColumn(
        modifier = Modifier
          .fillMaxSize()
          .alpha(if (dimStaleReport) 0.4f else 1f),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
      ) {
        when (val data = report?.data) {
          null -> {
            item(key = "report_loading") {
              Box(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(vertical = 48.dp),
                contentAlignment = Alignment.Center,
              ) {
                CircularProgressIndicator()
              }
            }
          }

          is ReportData.Weekly -> {
            val summary = data.summary
            item {
              ReportMetricGridCard(
                entryCount = summary.entryCount,
                activeDays = summary.activeDays,
                averageMood = summary.averageMood,
                delta = summary.deltaFromPreviousWeek,
                deltaLabel = "先週比",
              )
            }
            item {
              Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
              ) {
                Column(modifier = Modifier.padding(18.dp)) {
                  Text("曜日別の平均気分", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                  Spacer(Modifier.height(14.dp))
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(130.dp),
                    horizontalArrangement = Arrangement.SpaceEvenly,
                    verticalAlignment = Alignment.Bottom,
                  ) {
                    summary.weekdayAverages.forEach { day ->
                      val levelInt = day.averageLevel.roundToInt().coerceIn(1, 5)
                      val heightFrac by animateFloatAsState(
                        targetValue = if (day.entryCount == 0) 0.08f else (day.averageLevel / 5f).coerceIn(0.15f, 1f),
                        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
                        label = "weeklyBar",
                      )
                      Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f),
                      ) {
                        if (day.isBest) {
                          Icon(
                            imageVector = Icons.Rounded.EmojiEvents,
                            contentDescription = "最高の曜日",
                            tint = palette.colorForLevel(levelInt),
                            modifier = Modifier.size(16.dp),
                          )
                        } else {
                          Spacer(Modifier.height(16.dp))
                        }
                        Spacer(Modifier.height(4.dp))
                        Box(
                          modifier = Modifier
                            .width(18.dp)
                            .height(74.dp),
                          contentAlignment = Alignment.BottomCenter,
                        ) {
                          Box(
                            modifier = Modifier
                              .fillMaxWidth()
                              .fillMaxHeight(heightFrac)
                              .clip(CircleShape)
                              .background(
                                if (day.entryCount > 0) palette.colorForLevel(levelInt)
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                              ),
                          )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                          text = LogicalDateHelper.weekdayShortJa(day.dayOfWeek),
                          style = MaterialTheme.typography.labelSmall,
                          fontWeight = if (day.isBest) FontWeight.Bold else FontWeight.Normal,
                        )
                      }
                    }
                  }
                }
              }
            }
            if (summary.topActivities.isNotEmpty()) {
              item {
                TopActivitiesReportCard(items = summary.topActivities)
              }
            }
          }

          is ReportData.Monthly -> {
            val summary = data.summary
            item {
              ReportMetricGridCard(
                entryCount = summary.entryCount,
                activeDays = summary.activeDays,
                averageMood = summary.averageMood,
                delta = summary.deltaFromPreviousMonth,
                deltaLabel = "先月比",
                extraLeftLabel = "月間最長連続: ${summary.longestStreakInMonth}日",
                extraRightLabel = "文字数合計: ${summary.totalNoteChars}文字",
              )
            }
            item {
              MoodDistributionSummaryCard(moodCounts = summary.moodCounts, moodLabels = moodLabels)
            }
            if (summary.topActivities.isNotEmpty()) {
              item {
                TopActivitiesReportCard(items = summary.topActivities)
              }
            }
          }

          is ReportData.Yearly -> {
            val summary = data.summary
            item {
              ReportMetricGridCard(
                entryCount = summary.entryCount,
                activeDays = summary.activeDays,
                averageMood = summary.averageMood,
                delta = null,
                deltaLabel = "",
                extraLeftLabel = "年間合計文字数: ${summary.totalNoteChars}文字",
              )
            }
            item {
              Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLowest,
                tonalElevation = 1.dp,
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
              ) {
                Column(modifier = Modifier.padding(18.dp)) {
                  Text("12ヶ月平均気分", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                  Spacer(Modifier.height(14.dp))
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .height(120.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.Bottom,
                  ) {
                    summary.monthlyAverages.forEach { bar ->
                      val levelInt = bar.averageLevel.roundToInt().coerceIn(1, 5)
                      val heightFrac by animateFloatAsState(
                        targetValue = if (bar.entryCount == 0) 0.08f else (bar.averageLevel / 5f).coerceIn(0.15f, 1f),
                        animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
                        label = "monthBar",
                      )
                      Column(
                        horizontalAlignment = Alignment.CenterHorizontally,
                        modifier = Modifier.weight(1f),
                      ) {
                        Box(
                          modifier = Modifier
                            .width(12.dp)
                            .height(84.dp),
                          contentAlignment = Alignment.BottomCenter,
                        ) {
                          Box(
                            modifier = Modifier
                              .fillMaxWidth()
                              .fillMaxHeight(heightFrac)
                              .clip(CircleShape)
                              .background(
                                if (bar.entryCount > 0) palette.colorForLevel(levelInt)
                                else MaterialTheme.colorScheme.surfaceContainerHigh
                              ),
                          )
                        }
                        Spacer(Modifier.height(6.dp))
                        Text(
                          text = "${bar.month}",
                          style = MaterialTheme.typography.labelSmall,
                          color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                      }
                    }
                  }
                }
              }
            }
            item {
              MoodDistributionSummaryCard(moodCounts = summary.moodCounts, moodLabels = moodLabels)
            }
            if (summary.topActivities.isNotEmpty()) {
              item {
                TopActivitiesReportCard(items = summary.topActivities)
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ReportMetricGridCard(
  entryCount: Int,
  activeDays: Int,
  averageMood: Float?,
  delta: Float?,
  deltaLabel: String,
  extraLeftLabel: String? = null,
  extraRightLabel: String? = null,
) {
  val palette = LocalMoodPalette.current
  val avgText = if (averageMood == null) "-" else String.format(Locale.US, "%.2f", averageMood)
  val avgColor = if (averageMood != null) {
    palette.colorForLevel(averageMood.roundToInt().coerceIn(1, 5))
  } else {
    MaterialTheme.colorScheme.onSurface
  }

  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    tonalElevation = 1.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
      ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text("${entryCount}件", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
          Text("記録数", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text("${activeDays}日", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
          Text("記録日数", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
          Text(avgText, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold, color = avgColor)
          val sub = if (delta != null) {
            val sign = if (delta >= 0f) "+" else ""
            "$deltaLabel $sign${String.format(Locale.US, "%.2f", delta)}"
          } else {
            "平均気分"
          }
          Text(sub, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      if (extraLeftLabel != null || extraRightLabel != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          extraLeftLabel?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
          extraRightLabel?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
    }
  }
}

@Composable
private fun MoodDistributionSummaryCard(
  moodCounts: Map<Int, Int>,
  moodLabels: Map<Int, String>,
) {
  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    tonalElevation = 1.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
  ) {
    Column(modifier = Modifier.padding(18.dp)) {
      Text("気分内訳", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      Spacer(Modifier.height(12.dp))
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceEvenly,
      ) {
        for (tier in 5 downTo 1) {
          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            MoodBadge(moodLevel = tier, size = 38.dp)
            Spacer(Modifier.height(4.dp))
            Text("${moodCounts[tier] ?: 0}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold)
            Text(
              text = moodLabels[tier] ?: "",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }
  }
}

@Composable
private fun TopActivitiesReportCard(items: List<io.github.haukist.moodyou.domain.ActivityCountItem>) {
  Surface(
    shape = RoundedCornerShape(28.dp),
    color = MaterialTheme.colorScheme.surfaceContainerLowest,
    tonalElevation = 1.dp,
    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(18.dp),
      verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
      Text("よく記録したアクティビティ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
      items.forEach { item ->
        Row(
          verticalAlignment = Alignment.CenterVertically,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Icon(
            imageVector = ActivityIconCatalog.resolve(item.activity.iconKey),
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(18.dp),
          )
          Spacer(Modifier.width(10.dp))
          Text(item.activity.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
          Text(
            text = "${item.count}回",
            style = MaterialTheme.typography.labelLarge,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }
    }
  }
}
