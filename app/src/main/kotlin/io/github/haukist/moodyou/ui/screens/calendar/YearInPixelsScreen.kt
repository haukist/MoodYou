package io.github.haukist.moodyou.ui.screens.calendar

import androidx.compose.foundation.BorderStroke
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
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.ChevronLeft
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.domain.AdvancedStatsCalculator
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.ui.components.MoodBadge
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import java.time.LocalDate
import java.time.YearMonth
import java.util.Locale
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun YearInPixelsScreen(
  allEntries: List<EntryWithDetails>,
  moods: List<MoodEntity>,
  onEditEntry: (Long) -> Unit,
  onCreateEntryForDate: (LocalDate) -> Unit,
  onBack: () -> Unit,
) {
  var year by remember { mutableIntStateOf(LocalDate.now().year) }
  var selectedDate by remember { mutableStateOf<LocalDate?>(null) }
  val palette = LocalMoodPalette.current
  val pixelMap = remember(allEntries, year) {
    AdvancedStatsCalculator.calculateYearInPixels(allEntries, year)
  }
  val entriesByDate = remember(allEntries, year) {
    allEntries.mapNotNull { item ->
      val d = runCatching { LogicalDateHelper.parseDate(item.entry.logicalDate) }.getOrNull()
      if (d != null && d.year == year) d to item else null
    }.groupBy(keySelector = { it.first }, valueTransform = { it.second })
  }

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
        title = { Text("Year in Pixels", fontWeight = FontWeight.Bold) },
      )
    },
  ) { innerPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding),
      contentPadding = PaddingValues(16.dp),
      verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.Center,
        ) {
          IconButton(onClick = { year-- }) {
            Icon(Icons.Rounded.ChevronLeft, contentDescription = "前年")
          }
          Spacer(Modifier.width(8.dp))
          Text(
            text = "${year}年",
            style = MaterialTheme.typography.headlineSmall,
            fontWeight = FontWeight.Bold,
          )
          Spacer(Modifier.width(8.dp))
          IconButton(onClick = { year++ }) {
            Icon(Icons.Rounded.ChevronRight, contentDescription = "翌年")
          }
        }
      }

      // Legend
      item {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceEvenly,
        ) {
          for (tier in 5 downTo 1) {
            Row(verticalAlignment = Alignment.CenterVertically) {
              Box(
                modifier = Modifier
                  .size(12.dp)
                  .clip(RoundedCornerShape(3.dp))
                  .background(palette.colorForLevel(tier)),
              )
              Spacer(Modifier.width(4.dp))
              Text(
                text = moodLabels[tier] ?: "",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }
        }
      }

      // 12 months x 31 days pixel grid
      item {
        Surface(
          shape = RoundedCornerShape(28.dp),
          color = MaterialTheme.colorScheme.surfaceContainerLowest,
          tonalElevation = 1.dp,
          border = BorderStroke(1.dp, MaterialTheme.colorScheme.outlineVariant.copy(alpha = 0.35f)),
        ) {
          Column(
            modifier = Modifier
              .fillMaxWidth()
              .padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(3.dp),
          ) {
            // Month headers
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(3.dp),
            ) {
              Spacer(Modifier.width(22.dp))
              for (m in 1..12) {
                Text(
                  text = "$m",
                  style = MaterialTheme.typography.labelSmall,
                  textAlign = TextAlign.Center,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  modifier = Modifier.weight(1f),
                )
              }
            }

            for (day in 1..31) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(3.dp),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(
                  text = if (day % 5 == 0 || day == 1) "$day" else "",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.End,
                  modifier = Modifier.width(22.dp),
                )
                for (month in 1..12) {
                  val maxDays = YearMonth.of(year, month).lengthOfMonth()
                  if (day <= maxDays) {
                    val d = LocalDate.of(year, month, day)
                    val avg = pixelMap[d]
                    val isSelected = selectedDate == d
                    val color = if (avg != null) {
                      palette.colorForLevel(avg.roundToInt().coerceIn(1, 5))
                    } else {
                      MaterialTheme.colorScheme.surfaceContainerHigh
                    }
                    val cellDescription = if (avg != null) {
                      String.format(Locale.JAPAN, "%d月%d日 平均気分 %.1f", month, day, avg)
                    } else {
                      "${month}月${day}日 記録なし"
                    }
                    Box(
                      modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1f)
                        .clip(RoundedCornerShape(4.dp))
                        .background(color)
                        .semantics {
                          contentDescription = cellDescription
                          selected = isSelected
                        }
                        .clickable(onClickLabel = "詳細を表示") { selectedDate = d }
                        .then(
                          if (isSelected) {
                            Modifier.border(2.dp, MaterialTheme.colorScheme.onSurface, RoundedCornerShape(4.dp))
                          } else {
                            Modifier
                          }
                        ),
                    )
                  } else {
                    Spacer(
                      modifier = Modifier
                        .weight(1f)
                        .aspectRatio(1f)
                    )
                  }
                }
              }
            }
          }
        }
      }

      selectedDate?.let { date ->
        val dayEntries = entriesByDate[date].orEmpty()
        item(key = "pixel_detail_$date") {
          Surface(
            shape = RoundedCornerShape(28.dp),
            color = MaterialTheme.colorScheme.surfaceContainerLow,
          ) {
            Column(
              modifier = Modifier
                .fillMaxWidth()
                .padding(14.dp),
              verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = LogicalDateHelper.formatEntryDateLabel(date),
                  style = MaterialTheme.typography.titleMedium,
                  fontWeight = FontWeight.Bold,
                )
                Text(
                  text = if (dayEntries.isEmpty()) "この日に追加" else "${dayEntries.size}件の記録",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary,
                  fontWeight = FontWeight.Bold,
                  modifier = Modifier.clickable {
                    if (dayEntries.isEmpty()) onCreateEntryForDate(date)
                  },
                )
              }
              dayEntries.forEach { item ->
                Surface(
                  onClick = { onEditEntry(item.entry.id) },
                  shape = RoundedCornerShape(14.dp),
                  color = MaterialTheme.colorScheme.surfaceContainerLowest,
                ) {
                  Row(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    MoodBadge(moodLevel = item.mood.groupId, size = 32.dp)
                    Spacer(Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = "${item.mood.name}  ${LogicalDateHelper.formatTime(item.entry.timestampUtc)}",
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.SemiBold,
                      )
                      if (item.entry.noteTitle.isNotBlank()) {
                        Text(item.entry.noteTitle, style = MaterialTheme.typography.bodySmall)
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
