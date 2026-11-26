package io.github.haukist.moodyou.ui.screens.stats

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Assessment
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.EmojiEvents
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.LocalFireDepartment
import androidx.compose.material3.AssistChip
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import io.github.haukist.moodyou.domain.AchievementsSummary
import io.github.haukist.moodyou.domain.AdvancedStatsCalculator
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.StatsCalculator
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.MonthHeader
import io.github.haukist.moodyou.ui.components.MoodCountSemiCircleGauge
import io.github.haukist.moodyou.ui.components.MoodLineChart
import io.github.haukist.moodyou.ui.components.rememberToday
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import io.github.haukist.moodyou.ui.theme.springPressScale
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
fun StatsScreen(
  yearMonth: YearMonth,
  monthEntries: List<EntryWithDetails>,
  allLoggedDates: Set<LocalDate>,
  moods: List<MoodEntity>,
  onPreviousMonth: () -> Unit,
  onNextMonth: () -> Unit,
  onSearchClick: () -> Unit,
  onCreateEntryForDate: (LocalDate) -> Unit,
  onActivityClick: (Long) -> Unit,
  bottomContentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  scales: List<ScaleEntity> = emptyList(),
  startOfWeek: WeekStartDay = WeekStartDay.SUNDAY,
  onOpenReports: () -> Unit = {},
  onOpenYearInPixels: () -> Unit = {},
  achievementsSummary: AchievementsSummary = AchievementsSummary(),
  onOpenAchievements: () -> Unit = {},
) {
  val palette = LocalMoodPalette.current
  val today = rememberToday()
  val currentStreak = remember(allLoggedDates, today) {
    StatsCalculator.calculateCurrentStreak(allLoggedDates, today)
  }
  val longestStreak = remember(allLoggedDates) {
    StatsCalculator.calculateLongestStreak(allLoggedDates)
  }
  val recentDays = remember(allLoggedDates, today) {
    StatsCalculator.recentDaysStatus(allLoggedDates, today, count = 7)
  }
  val monthlySeries = remember(monthEntries, yearMonth) {
    StatsCalculator.calculateMonthlyMoodSeries(monthEntries, yearMonth)
  }
  val moodCounts = remember(monthEntries) {
    StatsCalculator.calculateMoodGroupCounts(monthEntries)
  }
  val activityCounts = remember(monthEntries) {
    StatsCalculator.calculateActivityCounts(monthEntries)
  }
  val moodStability = remember(monthEntries) {
    AdvancedStatsCalculator.calculateMoodStability(monthEntries)
  }
  val weekdayAverages = remember(monthEntries, startOfWeek) {
    AdvancedStatsCalculator.calculateWeekdayMoodAverages(monthEntries, startOfWeek)
  }
  val influences = remember(monthEntries) {
    AdvancedStatsCalculator.calculateActivityMoodInfluence(monthEntries, minOccurrences = 2).take(6)
  }
  val oftenTogether = remember(monthEntries) {
    AdvancedStatsCalculator.calculateOftenTogether(monthEntries, minPairCount = 2).take(6)
  }
  val scaleSeries = remember(scales, monthEntries, yearMonth) {
    scales.map { scale ->
      scale to AdvancedStatsCalculator.calculateMonthlyScaleSeries(monthEntries, scale.id, yearMonth)
    }
  }
  val moodLabels = remember(moods) {
    (5 downTo 1).associateWith { tier ->
      moods.firstOrNull { it.groupId == tier && it.isDefault }?.name
        ?: moods.firstOrNull { it.groupId == tier }?.name
        ?: "Lv.$tier"
    }
  }

  Column(modifier = modifier.fillMaxSize()) {
    MonthHeader(
      yearMonth = yearMonth,
      onPreviousMonth = onPreviousMonth,
      onNextMonth = onNextMonth,
      onSearchClick = onSearchClick,
    )

    LazyColumn(
      modifier = Modifier.fillMaxSize(),
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 4.dp,
        bottom = bottomContentPadding.calculateBottomPadding() + 92.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Quick actions to Reports & Year in Pixels
      item(key = "stats_shortcuts") {
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
          item {
            AssistChip(
              onClick = onOpenReports,
              label = { Text("週・月・年レポート") },
              leadingIcon = {
                Icon(Icons.Rounded.Assessment, contentDescription = null, modifier = Modifier.size(18.dp))
              },
            )
          }
          item {
            AssistChip(
              onClick = onOpenYearInPixels,
              label = { Text("Year in Pixels") },
              leadingIcon = {
                Icon(Icons.Rounded.GridView, contentDescription = null, modifier = Modifier.size(18.dp))
              },
            )
          }
          item {
            AssistChip(
              onClick = onOpenAchievements,
              label = {
                Text("実績 ★${achievementsSummary.totalEarnedStars}/${achievementsSummary.totalMaxStars}")
              },
              leadingIcon = {
                Icon(Icons.Rounded.EmojiEvents, contentDescription = null, modifier = Modifier.size(18.dp))
              },
            )
          }
        }
      }

      if (achievementsSummary.items.isNotEmpty()) {
        item(key = "achievements_summary_card") {
          Surface(
            onClick = onOpenAchievements,
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLowest,
            tonalElevation = 1.dp,
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            modifier = Modifier.springPressScale(),
          ) {
            Row(
              modifier = Modifier
                .fillMaxWidth()
                .padding(18.dp),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Box(
                modifier = Modifier
                  .size(40.dp)
                  .clip(CircleShape)
                  .background(MaterialTheme.colorScheme.primaryContainer),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.EmojiEvents,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.onPrimaryContainer,
                )
              }
              Spacer(Modifier.width(12.dp))
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = "実績バッジ",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = "${achievementsSummary.unlockedCount} / ${achievementsSummary.items.size} バッジ解除済み",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Spacer(Modifier.width(8.dp))
              Surface(shape = CircleShape, color = MaterialTheme.colorScheme.primaryContainer) {
                Text(
                  text = "★ ${achievementsSummary.totalEarnedStars} / ${achievementsSummary.totalMaxStars}",
                  style = MaterialTheme.typography.labelLarge,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onPrimaryContainer,
                  modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
              }
            }
          }
        }
      }

      // Streak card
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                  modifier = Modifier
                    .size(40.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.primaryContainer),
                  contentAlignment = Alignment.Center,
                ) {
                  Icon(
                    imageVector = Icons.Rounded.LocalFireDepartment,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                }
                Spacer(Modifier.width(12.dp))
                Column {
                  Text(
                    text = "連続記録",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                  )
                  Text(
                    text = "最長: ${longestStreak}日",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primaryContainer,
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                ) {
                  Icon(
                    imageVector = Icons.Rounded.EmojiEvents,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onPrimaryContainer,
                    modifier = Modifier.size(16.dp),
                  )
                  Spacer(Modifier.width(4.dp))
                  Text(
                    text = "${currentStreak}日",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onPrimaryContainer,
                  )
                }
              }
            }

            Spacer(Modifier.height(16.dp))

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              recentDays.forEach { day ->
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  modifier = Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(12.dp))
                    .clickable(enabled = !day.hasEntry) {
                      onCreateEntryForDate(day.date)
                    }
                    .springPressScale(enabled = !day.hasEntry),
                ) {
                  val circleSize by animateFloatAsState(
                    targetValue = if (day.hasEntry) 1f else 0.92f,
                    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
                    label = "streakDay",
                  )
                  Box(
                    modifier = Modifier
                      .size((36 * circleSize).dp)
                      .clip(CircleShape)
                      .background(
                        if (day.hasEntry) MaterialTheme.colorScheme.primary
                        else MaterialTheme.colorScheme.surfaceContainerHigh
                      ),
                    contentAlignment = Alignment.Center,
                  ) {
                    Icon(
                      imageVector = if (day.hasEntry) Icons.Rounded.Check else Icons.Rounded.Add,
                      contentDescription = if (day.hasEntry) "記録済み" else "記録を追加",
                      tint = if (day.hasEntry) MaterialTheme.colorScheme.onPrimary
                      else MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                  Spacer(Modifier.height(6.dp))
                  Text(
                    text = if (day.isToday) "今日" else LogicalDateHelper.weekdayShortJa(day.date.dayOfWeek),
                    style = MaterialTheme.typography.labelSmall,
                    fontWeight = if (day.isToday) FontWeight.Bold else FontWeight.Normal,
                    color = if (day.isToday) MaterialTheme.colorScheme.primary
                    else MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
        }
      }

      // Monthly Mood Line Chart
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
        ) {
          Column(modifier = Modifier.padding(18.dp)) {
            Text(
              text = "月間気分グラフ",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Text(
              text = "点をタップすると日別の平均気分を確認できます",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Spacer(Modifier.height(14.dp))
            MoodLineChart(
              points = monthlySeries,
              yearMonth = yearMonth,
            )
          }
        }
      }

      // Mood Count Gauge
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
        ) {
          Column(modifier = Modifier.padding(18.dp)) {
            Text(
              text = "気分カウント",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            Spacer(Modifier.height(10.dp))
            MoodCountSemiCircleGauge(
              counts = moodCounts,
              moodLabels = moodLabels,
            )
          }
        }
      }

      // Activity Count
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
          ) {
            Text(
              text = "アクティビティ集計",
              style = MaterialTheme.typography.titleMedium,
              fontWeight = FontWeight.Bold,
            )
            if (activityCounts.isEmpty()) {
              Text(
                text = "この月に記録されたアクティビティはまだありません。",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              val maxCount = activityCounts.maxOf { it.count }.coerceAtLeast(1)
              activityCounts.forEach { item ->
                val targetFraction = item.count.toFloat() / maxCount
                val barFraction by animateFloatAsState(
                  targetValue = targetFraction,
                  animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
                  label = "activityBar",
                )
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { onActivityClick(item.activity.id) }
                    .springPressScale(pressedScale = 0.98f)
                    .padding(vertical = 6.dp, horizontal = 4.dp),
                ) {
                  Box(
                    modifier = Modifier
                      .size(34.dp)
                      .clip(CircleShape)
                      .background(MaterialTheme.colorScheme.primaryContainer),
                    contentAlignment = Alignment.Center,
                  ) {
                    Icon(
                      imageVector = ActivityIconCatalog.resolve(item.activity.iconKey),
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.onPrimaryContainer,
                      modifier = Modifier.size(18.dp),
                    )
                  }
                  Spacer(Modifier.width(12.dp))
                  Column(modifier = Modifier.weight(1f)) {
                    Row(
                      modifier = Modifier.fillMaxWidth(),
                      horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                      Text(
                        text = item.activity.name,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                      )
                      Text(
                        text = "${item.count}回",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                    Spacer(Modifier.height(6.dp))
                    Box(
                      modifier = Modifier
                        .fillMaxWidth()
                        .height(8.dp)
                        .clip(CircleShape)
                        .background(MaterialTheme.colorScheme.surfaceContainerHigh),
                    ) {
                      Box(
                        modifier = Modifier
                          .fillMaxWidth(barFraction)
                          .fillMaxHeight()
                          .clip(CircleShape)
                          .background(MaterialTheme.colorScheme.primary),
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      // Mood Stability card
      item(key = "mood_stability") {
        val scoreFrac by animateFloatAsState(
          targetValue = moodStability.score / 100f,
          animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
          label = "stabilityProgress",
        )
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
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column {
                Text("気分の安定度", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                  text = moodStability.label,
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
              Surface(shape = CircleShape, color = MaterialTheme.colorScheme.secondaryContainer) {
                Text(
                  text = if (moodStability.sampleCount >= 2) "${moodStability.score} / 100" else "-",
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onSecondaryContainer,
                  modifier = Modifier.padding(horizontal = 14.dp, vertical = 6.dp),
                )
              }
            }
            Spacer(Modifier.height(12.dp))
            LinearProgressIndicator(
              progress = { scoreFrac },
              modifier = Modifier
                .fillMaxWidth()
                .height(8.dp)
                .clip(CircleShape),
            )
          }
        }
      }

      // Average Daily Mood (Weekday bars)
      item(key = "weekday_mood") {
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
                .height(126.dp),
              horizontalArrangement = Arrangement.SpaceEvenly,
              verticalAlignment = Alignment.Bottom,
            ) {
              weekdayAverages.forEach { day ->
                val tier = day.averageLevel.roundToInt().coerceIn(1, 5)
                val barFrac by animateFloatAsState(
                  targetValue = if (day.entryCount == 0) 0.08f else (day.averageLevel / 5f).coerceIn(0.16f, 1f),
                  animationSpec = MaterialTheme.motionScheme.slowSpatialSpec(),
                  label = "statsWeekdayBar",
                )
                Column(
                  horizontalAlignment = Alignment.CenterHorizontally,
                  modifier = Modifier.weight(1f),
                ) {
                  if (day.isBest) {
                    Icon(
                      imageVector = Icons.Rounded.EmojiEvents,
                      contentDescription = "最高の曜日",
                      tint = palette.colorForLevel(tier),
                      modifier = Modifier.size(16.dp),
                    )
                  } else {
                    Spacer(Modifier.height(16.dp))
                  }
                  Spacer(Modifier.height(4.dp))
                  Box(
                    modifier = Modifier
                      .width(18.dp)
                      .height(72.dp),
                    contentAlignment = Alignment.BottomCenter,
                  ) {
                    Box(
                      modifier = Modifier
                        .fillMaxWidth()
                        .fillMaxHeight(barFrac)
                        .clip(CircleShape)
                        .background(
                          if (day.entryCount > 0) palette.colorForLevel(tier)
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

      // Influence on Mood
      if (influences.isNotEmpty()) {
        item(key = "mood_influence") {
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
              Text("気分への影響", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              Text(
                text = "アクティビティを記録した日とそうでない日の気分差",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              influences.forEach { inf ->
                val isPositive = inf.delta >= 0f
                val badgeColor = if (isPositive) palette.level5 else palette.level1
                val sign = if (isPositive) "+" else ""
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(12.dp))
                    .clickable { onActivityClick(inf.activity.id) }
                    .padding(vertical = 4.dp),
                ) {
                  Icon(
                    imageVector = ActivityIconCatalog.resolve(inf.activity.iconKey),
                    contentDescription = null,
                    tint = badgeColor,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(Modifier.width(10.dp))
                  Text(inf.activity.name, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                  Surface(shape = CircleShape, color = badgeColor.copy(alpha = 0.16f)) {
                    Text(
                      text = "$sign${String.format(Locale.US, "%.2f", inf.delta)}",
                      style = MaterialTheme.typography.labelLarge,
                      fontWeight = FontWeight.Bold,
                      color = badgeColor,
                      modifier = Modifier.padding(horizontal = 10.dp, vertical = 3.dp),
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Often Together co-occurrence
      if (oftenTogether.isNotEmpty()) {
        item(key = "often_together") {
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
              Text("一緒によく記録される組み合わせ", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
              FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
              ) {
                oftenTogether.forEach { pair ->
                  Surface(
                    shape = CircleShape,
                    color = MaterialTheme.colorScheme.surfaceContainerLow,
                  ) {
                    Row(
                      verticalAlignment = Alignment.CenterVertically,
                      modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                    ) {
                      Text(
                        text = "${pair.first.name} + ${pair.second.name}",
                        style = MaterialTheme.typography.labelLarge,
                        fontWeight = FontWeight.Medium,
                      )
                      Spacer(Modifier.width(6.dp))
                      Text(
                        text = "${pair.count}回",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.primary,
                      )
                    }
                  }
                }
              }
            }
          }
        }
      }

      // Scale Monthly Charts
      scaleSeries.forEach { (scale, series) ->
        if (series.isNotEmpty()) {
          item(key = "scale_chart_${scale.id}") {
            val lineColor = MaterialTheme.colorScheme.primary
            val gridColor = MaterialTheme.colorScheme.outlineVariant
            Surface(
              shape = RoundedCornerShape(28.dp),
              color = MaterialTheme.colorScheme.surfaceContainerLowest,
              tonalElevation = 1.dp,
              border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
            ) {
              Column(modifier = Modifier.padding(18.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Icon(
                    imageVector = ActivityIconCatalog.resolve(scale.iconKey),
                    contentDescription = null,
                    tint = lineColor,
                    modifier = Modifier.size(18.dp),
                  )
                  Spacer(Modifier.width(8.dp))
                  Text(
                    text = "${scale.name} の推移",
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                  )
                }
                Spacer(Modifier.height(12.dp))
                val maxVal = scale.maxValue().toFloat()
                val daysInMonth = yearMonth.lengthOfMonth()
                Canvas(
                  modifier = Modifier
                    .fillMaxWidth()
                    .height(110.dp),
                ) {
                  val padX = 12.dp.toPx()
                  val padY = 10.dp.toPx()
                  val w = size.width - padX * 2f
                  val h = size.height - padY * 2f
                  // Midline
                  drawLine(
                    color = gridColor.copy(alpha = 0.45f),
                    start = Offset(padX, padY + h / 2f),
                    end = Offset(padX + w, padY + h / 2f),
                    strokeWidth = 1.dp.toPx(),
                  )
                  val pts = series.map { pt ->
                    val xFrac = ((pt.dayOfMonth - 1).toFloat() / (daysInMonth - 1).coerceAtLeast(1))
                    val yFrac = ((pt.averageValue - 1f) / (maxVal - 1f).coerceAtLeast(1f)).coerceIn(0f, 1f)
                    Offset(padX + w * xFrac, padY + h * (1f - yFrac))
                  }
                  if (pts.size >= 2) {
                    val path = Path().apply {
                      moveTo(pts.first().x, pts.first().y)
                      for (i in 1 until pts.size) {
                        val prev = pts[i - 1]
                        val curr = pts[i]
                        val midX = (prev.x + curr.x) / 2f
                        cubicTo(midX, prev.y, midX, curr.y, curr.x, curr.y)
                      }
                    }
                    drawPath(path = path, color = lineColor, style = Stroke(width = 3.dp.toPx(), cap = StrokeCap.Round))
                  }
                  pts.forEach { p ->
                    drawCircle(color = lineColor, radius = 4.5.dp.toPx(), center = p)
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}
