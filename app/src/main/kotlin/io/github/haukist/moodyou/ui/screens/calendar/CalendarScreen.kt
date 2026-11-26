package io.github.haukist.moodyou.ui.screens.calendar

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Event
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.ActivityEntity
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MilestoneEntity
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.preferences.WeekStartDay
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MilestoneCalculator
import io.github.haukist.moodyou.domain.StatsCalculator
import io.github.haukist.moodyou.ui.components.ActivityIconCatalog
import io.github.haukist.moodyou.ui.components.MonthHeader
import io.github.haukist.moodyou.ui.components.MoodBadge
import io.github.haukist.moodyou.ui.components.MoodCountSemiCircleGauge
import io.github.haukist.moodyou.ui.components.rememberToday
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import io.github.haukist.moodyou.ui.theme.groupedCardShape
import io.github.haukist.moodyou.ui.theme.springPressScale
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun CalendarScreen(
  yearMonth: YearMonth,
  entries: List<EntryWithDetails>,
  moods: List<MoodEntity>,
  activities: List<ActivityEntity>,
  startOfWeek: WeekStartDay,
  onPreviousMonth: () -> Unit,
  onNextMonth: () -> Unit,
  onSearchClick: () -> Unit,
  onCreateEntryForDate: (LocalDate) -> Unit,
  onEditEntry: (Long) -> Unit,
  bottomContentPadding: PaddingValues,
  modifier: Modifier = Modifier,
  onOpenYearInPixels: () -> Unit = {},
  milestones: List<MilestoneEntity> = emptyList(),
  onOpenMilestones: () -> Unit = {},
) {
  val today = rememberToday()
  val nearestMilestone = remember(milestones, today) {
    MilestoneCalculator.evaluateAll(milestones, today).firstOrNull()
  }
  val palette = LocalMoodPalette.current
  var filterActivityId by remember { mutableStateOf<Long?>(null) }
  var selectedDate by remember(yearMonth) { mutableStateOf<LocalDate?>(null) }

  val filteredEntries = remember(entries, filterActivityId) {
    val actId = filterActivityId ?: return@remember entries
    entries.filter { item -> item.activities.any { it.id == actId } }
  }

  val entriesByDate = remember(filteredEntries) {
    filteredEntries.groupBy { item ->
      runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }.getOrNull()
    }
  }

  val moodLabels = remember(moods) {
    (5 downTo 1).associateWith { tier ->
      moods.firstOrNull { it.groupId == tier && it.isDefault }?.name
        ?: moods.firstOrNull { it.groupId == tier }?.name
        ?: "Lv.$tier"
    }
  }

  val moodCounts = remember(filteredEntries) {
    StatsCalculator.calculateMoodGroupCounts(filteredEntries)
  }

  val orderedWeekdays = remember(startOfWeek) {
    if (startOfWeek == WeekStartDay.MONDAY) {
      listOf(
        DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY, DayOfWeek.THURSDAY,
        DayOfWeek.FRIDAY, DayOfWeek.SATURDAY, DayOfWeek.SUNDAY,
      )
    } else {
      listOf(
        DayOfWeek.SUNDAY, DayOfWeek.MONDAY, DayOfWeek.TUESDAY, DayOfWeek.WEDNESDAY,
        DayOfWeek.THURSDAY, DayOfWeek.FRIDAY, DayOfWeek.SATURDAY,
      )
    }
  }

  val firstDayOfMonth = yearMonth.atDay(1)
  val leadingEmptySlots = orderedWeekdays.indexOf(firstDayOfMonth.dayOfWeek).coerceAtLeast(0)
  val daysInMonth = yearMonth.lengthOfMonth()
  val totalCells = leadingEmptySlots + daysInMonth
  val rowCount = (totalCells + 6) / 7

  Column(modifier = modifier.fillMaxSize()) {
    MonthHeader(
      yearMonth = yearMonth,
      onPreviousMonth = onPreviousMonth,
      onNextMonth = onNextMonth,
      onSearchClick = onSearchClick,
    )

    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .testTag("calendar_list"),
      contentPadding = PaddingValues(
        start = 16.dp,
        end = 16.dp,
        top = 4.dp,
        bottom = bottomContentPadding.calculateBottomPadding() + 92.dp,
      ),
      verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
      // Activity filter strip + Year in Pixels shortcut
      item {
        LazyRow(
          horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
          item {
            FilterChip(
              selected = false,
              onClick = onOpenYearInPixels,
              label = { Text("年間ピクセル", maxLines = 1) },
              leadingIcon = {
                Icon(Icons.Rounded.GridView, contentDescription = null, modifier = Modifier.size(16.dp))
              },
            )
          }
          item {
            val label = nearestMilestone?.let { st ->
              val cd = when {
                st.isToday -> "今日！"
                st.daysUntil > 0 -> "あと${st.daysUntil}日"
                else -> "${-st.daysUntil}日経過"
              }
              "${st.milestone.title} ($cd)"
            } ?: "大切な日"
            FilterChip(
              selected = false,
              onClick = onOpenMilestones,
              label = { Text(label, maxLines = 1) },
              leadingIcon = {
                Icon(Icons.Rounded.Event, contentDescription = null, modifier = Modifier.size(16.dp))
              },
            )
          }
          if (activities.isNotEmpty()) {
            item {
              FilterChip(
                selected = filterActivityId == null,
                onClick = { filterActivityId = null },
                label = { Text("すべて") },
              )
            }
            items(activities, key = { it.id }) { act ->
              FilterChip(
                selected = filterActivityId == act.id,
                onClick = {
                  filterActivityId = if (filterActivityId == act.id) null else act.id
                },
                label = { Text(act.name) },
                leadingIcon = {
                  Icon(
                    imageVector = ActivityIconCatalog.resolve(act.iconKey),
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                  )
                },
              )
            }
          }
        }
      }

      // Monthly calendar grid card
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
        ) {
          Column(modifier = Modifier.padding(14.dp)) {
            Row(modifier = Modifier.fillMaxWidth()) {
              orderedWeekdays.forEach { dow ->
                Text(
                  text = LogicalDateHelper.weekdayShortJa(dow),
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.weight(1f),
                )
              }
            }

            Spacer(Modifier.height(10.dp))

            for (row in 0 until rowCount) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(2.dp),
              ) {
                for (col in 0 until 7) {
                  val cellIndex = row * 7 + col
                  val dayNum = cellIndex - leadingEmptySlots + 1
                  if (dayNum in 1..daysInMonth) {
                    val date = yearMonth.atDay(dayNum)
                    val dayEntries = entriesByDate[date].orEmpty()
                    val isToday = date == today
                    val isFuture = date.isAfter(today)
                    val isSelected = selectedDate == date

                    Column(
                      horizontalAlignment = Alignment.CenterHorizontally,
                      modifier = Modifier
                        .weight(1f)
                        .clip(RoundedCornerShape(14.dp))
                        .then(
                          if (isSelected) {
                            Modifier
                              .background(MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f))
                              .border(
                                width = 1.5.dp,
                                color = MaterialTheme.colorScheme.primary,
                                shape = RoundedCornerShape(14.dp),
                              )
                          } else {
                            Modifier
                          }
                        )
                        .clickable(enabled = !isFuture || dayEntries.isNotEmpty()) {
                          if (dayEntries.isNotEmpty()) {
                            selectedDate = if (selectedDate == date) null else date
                          } else if (!isFuture) {
                            onCreateEntryForDate(date)
                          }
                        }
                        .padding(vertical = 4.dp),
                    ) {
                      Box(
                        modifier = Modifier
                          .fillMaxWidth()
                          .aspectRatio(1f),
                        contentAlignment = Alignment.Center,
                      ) {
                        if (dayEntries.isNotEmpty()) {
                          val avgLevel = dayEntries
                            .map { it.mood.groupId }
                            .average()
                            .roundToInt()
                            .coerceIn(1, 5)
                          MoodBadge(moodLevel = avgLevel, size = 34.dp)
                          if (dayEntries.size > 1) {
                            Box(
                              modifier = Modifier
                                .align(Alignment.TopEnd)
                                .clip(CircleShape)
                                .background(MaterialTheme.colorScheme.primary)
                                .padding(horizontal = 4.dp),
                            ) {
                              Text(
                                text = dayEntries.size.toString(),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onPrimary,
                              )
                            }
                          }
                        } else if (!isFuture) {
                          Box(
                            modifier = Modifier
                              .size(32.dp)
                              .clip(CircleShape)
                              .background(MaterialTheme.colorScheme.surfaceContainerLow),
                            contentAlignment = Alignment.Center,
                          ) {
                            Icon(
                              imageVector = Icons.Rounded.Add,
                              contentDescription = "${dayNum}日に記録を追加",
                              tint = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.65f),
                              modifier = Modifier.size(16.dp),
                            )
                          }
                        } else {
                          Box(
                            modifier = Modifier
                              .size(32.dp)
                              .clip(CircleShape)
                              .background(MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.45f)),
                          )
                        }
                      }
                      Text(
                        text = dayNum.toString(),
                        style = MaterialTheme.typography.labelSmall,
                        fontWeight = if (isToday) FontWeight.Bold else FontWeight.Normal,
                        color = if (isToday) {
                          MaterialTheme.colorScheme.primary
                        } else {
                          MaterialTheme.colorScheme.onSurfaceVariant
                        },
                      )
                    }
                  } else {
                    Spacer(Modifier.weight(1f))
                  }
                }
              }
              Spacer(Modifier.height(4.dp))
            }
          }
        }
      }

      // Selected day detail panel
      item {
        val fastSpatial = MaterialTheme.motionScheme.fastSpatialSpec<Float>()
        val fastEffects = MaterialTheme.motionScheme.fastEffectsSpec<Float>()
        AnimatedVisibility(
          visible = selectedDate != null,
          enter = fadeIn(fastEffects) + scaleIn(initialScale = 0.94f, animationSpec = fastSpatial),
          exit = fadeOut(fastEffects) + scaleOut(targetScale = 0.94f, animationSpec = fastSpatial),
        ) {
          selectedDate?.let { date ->
            val dayEntries = entriesByDate[date].orEmpty()
            AnimatedContent(
              targetState = date to dayEntries,
              transitionSpec = {
                fadeIn(fastEffects) togetherWith fadeOut(fastEffects)
              },
              label = "selectedDayCard",
            ) { (targetDate, itemsForDay) ->
              Surface(
                shape = RoundedCornerShape(28.dp),
                color = MaterialTheme.colorScheme.surfaceContainerLow,
              ) {
                Column(
                  modifier = Modifier
                    .fillMaxWidth()
                    .padding(12.dp),
                  verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(horizontal = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.SpaceBetween,
                  ) {
                    Text(
                      text = LogicalDateHelper.formatEntryDateLabel(targetDate, today),
                      style = MaterialTheme.typography.titleMedium,
                      fontWeight = FontWeight.Bold,
                    )
                    FilledTonalButton(
                      onClick = { onCreateEntryForDate(targetDate) },
                      modifier = Modifier.springPressScale(),
                    ) {
                      Icon(Icons.Rounded.Add, contentDescription = null, modifier = Modifier.size(16.dp))
                      Spacer(Modifier.width(4.dp))
                      Text("この日に追加")
                    }
                  }

                  Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    itemsForDay.forEachIndexed { idx, item ->
                      val moodColor = palette.colorForLevel(item.mood.groupId)
                      Surface(
                        onClick = { onEditEntry(item.entry.id) },
                        shape = groupedCardShape(
                          index = idx,
                          count = itemsForDay.size,
                          outerRadius = 16.dp,
                          innerRadius = 6.dp,
                        ),
                        color = MaterialTheme.colorScheme.surfaceContainerLowest,
                        modifier = Modifier
                          .fillMaxWidth()
                          .springPressScale(pressedScale = 0.98f),
                      ) {
                        Row(
                          modifier = Modifier.padding(12.dp),
                          verticalAlignment = Alignment.CenterVertically,
                        ) {
                          MoodBadge(moodLevel = item.mood.groupId, size = 36.dp)
                          Spacer(Modifier.width(12.dp))
                          Column(modifier = Modifier.weight(1f)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                              Text(
                                text = item.mood.name,
                                style = MaterialTheme.typography.titleSmall,
                                fontWeight = FontWeight.Bold,
                                color = moodColor,
                              )
                              Spacer(Modifier.width(8.dp))
                              Text(
                                text = LogicalDateHelper.formatTime(item.entry.timestampUtc),
                                style = MaterialTheme.typography.labelSmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                              )
                            }
                            if (item.activities.isNotEmpty()) {
                              Text(
                                text = item.activities.joinToString(" ・ ") { it.name },
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                              )
                            }
                            if (item.entry.noteTitle.isNotBlank() || item.entry.noteText.isNotBlank()) {
                              Text(
                                text = item.entry.noteTitle.ifBlank { item.entry.noteText },
                                style = MaterialTheme.typography.bodySmall,
                                maxLines = 1,
                              )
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
        }
      }

      // Monthly Mood Count summary
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
        ) {
          Column(modifier = Modifier.padding(18.dp)) {
            Text(
              text = "今月の気分カウント",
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
    }
  }
}
