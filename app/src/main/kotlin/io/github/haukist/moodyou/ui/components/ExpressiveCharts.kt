package io.github.haukist.moodyou.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.spring
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import io.github.haukist.moodyou.domain.DailyMoodPoint
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette
import java.time.YearMonth
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToInt

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MoodLineChart(
  points: List<DailyMoodPoint>,
  yearMonth: YearMonth,
  modifier: Modifier = Modifier,
) {
  val palette = LocalMoodPalette.current
  val surfaceOutline = MaterialTheme.colorScheme.outlineVariant
  val surfaceCard = MaterialTheme.colorScheme.surfaceContainerLowest
  val primaryColor = MaterialTheme.colorScheme.primary

  val reveal = remember { Animatable(0f) }
  var selectedPoint by remember(points, yearMonth) { mutableStateOf<DailyMoodPoint?>(null) }

  LaunchedEffect(points, yearMonth) {
    reveal.snapTo(0f)
    reveal.animateTo(
      targetValue = 1f,
      animationSpec = spring(dampingRatio = 0.85f, stiffness = 190f),
    )
  }

  Column(modifier = modifier.fillMaxWidth()) {
    AnimatedVisibility(
      visible = selectedPoint != null,
      enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()) +
        scaleIn(initialScale = 0.9f, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
      exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()) +
        scaleOut(targetScale = 0.9f, animationSpec = MaterialTheme.motionScheme.fastSpatialSpec()),
    ) {
      selectedPoint?.let { pt ->
        val levelInt = pt.averageLevel.roundToInt().coerceIn(1, 5)
        Surface(
          shape = RoundedCornerShape(14.dp),
          color = palette.colorForLevel(levelInt).copy(alpha = 0.14f),
          modifier = Modifier.padding(bottom = 8.dp),
        ) {
          Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
          ) {
            MoodBadge(moodLevel = levelInt, size = 20.dp)
            Spacer(Modifier.width(8.dp))
            Text(
              text = String.format(
                Locale.JAPAN,
                "%d月%d日・平均 %.1f (%d件)",
                pt.date.monthValue,
                pt.date.dayOfMonth,
                pt.averageLevel,
                pt.entryCount,
              ),
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onSurface,
              fontWeight = FontWeight.SemiBold,
            )
          }
        }
      }
    }

    if (points.isEmpty()) {
      Box(
        modifier = Modifier
          .fillMaxWidth()
          .height(170.dp),
        contentAlignment = Alignment.Center,
      ) {
        Text(
          text = "この月の記録が追加されると気分グラフが表示されます",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )
      }
      return
    }

    val daysInMonth = yearMonth.lengthOfMonth()

    Row(
      modifier = Modifier
        .fillMaxWidth()
        .height(180.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      // Y-axis mood badges (5 down to 1)
      Column(
        modifier = Modifier
          .height(160.dp)
          .padding(end = 8.dp),
        verticalArrangement = Arrangement.SpaceBetween,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        for (level in 5 downTo 1) {
          MoodBadge(moodLevel = level, size = 22.dp)
        }
      }

      Box(modifier = Modifier.weight(1f).height(180.dp)) {
        val pointCoords = remember(points, daysInMonth) { mutableListOf<Pair<DailyMoodPoint, Offset>>() }

        Canvas(
          modifier = Modifier
            .fillMaxSize()
            .pointerInput(points) {
              detectTapGestures { tapOffset ->
                val nearest = pointCoords.minByOrNull { abs(it.second.x - tapOffset.x) }
                selectedPoint = if (nearest != null && abs(nearest.second.x - tapOffset.x) < 64f) {
                  nearest.first
                } else {
                  null
                }
              }
            }
        ) {
          val topPad = 14.dp.toPx()
          val bottomPad = 24.dp.toPx()
          val leftPad = 8.dp.toPx()
          val rightPad = 8.dp.toPx()
          val chartWidth = (size.width - leftPad - rightPad).coerceAtLeast(1f)
          val chartHeight = (size.height - topPad - bottomPad).coerceAtLeast(1f)

          // Horizontal grid lines for levels 5..1
          for (level in 1..5) {
            val fraction = (5 - level) / 4f
            val y = topPad + fraction * chartHeight
            drawLine(
              color = surfaceOutline.copy(alpha = 0.55f),
              start = Offset(leftPad, y),
              end = Offset(size.width - rightPad, y),
              strokeWidth = 1.dp.toPx(),
            )
          }

          fun xForDay(day: Int): Float {
            if (daysInMonth <= 1) return leftPad + chartWidth / 2f
            return leftPad + ((day - 1).toFloat() / (daysInMonth - 1)) * chartWidth
          }

          fun yForLevel(level: Float): Float {
            val clamped = level.coerceIn(1f, 5f)
            return topPad + ((5f - clamped) / 4f) * chartHeight
          }

          val coords = points.map { pt ->
            pt to Offset(xForDay(pt.dayOfMonth), yForLevel(pt.averageLevel))
          }
          pointCoords.clear()
          pointCoords.addAll(coords)

          val linePath = Path()
          val fillPath = Path()

          if (coords.size >= 2) {
            linePath.moveTo(coords.first().second.x, coords.first().second.y)
            fillPath.moveTo(coords.first().second.x, topPad + chartHeight)
            fillPath.lineTo(coords.first().second.x, coords.first().second.y)

            for (i in 0 until coords.lastIndex) {
              val p0 = coords[i].second
              val p1 = coords[i + 1].second
              val ctrlX = (p0.x + p1.x) / 2f
              linePath.cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
              fillPath.cubicTo(ctrlX, p0.y, ctrlX, p1.y, p1.x, p1.y)
            }
            fillPath.lineTo(coords.last().second.x, topPad + chartHeight)
            fillPath.close()

            clipRect(right = leftPad + chartWidth * reveal.value + 20f) {
              drawPath(
                path = fillPath,
                brush = Brush.verticalGradient(
                  colors = listOf(
                    palette.level5.copy(alpha = 0.28f),
                    palette.level3.copy(alpha = 0.12f),
                    Color.Transparent,
                  ),
                  startY = topPad,
                  endY = topPad + chartHeight,
                ),
              )
              drawPath(
                path = linePath,
                brush = Brush.verticalGradient(
                  colors = listOf(palette.level5, palette.level4, palette.level3, palette.level2, palette.level1),
                  startY = topPad,
                  endY = topPad + chartHeight,
                ),
                style = Stroke(width = 3.5.dp.toPx(), cap = StrokeCap.Round),
              )
            }
          }

          coords.forEach { (pt, center) ->
            if (center.x <= leftPad + chartWidth * reveal.value + 16f) {
              val dotColor = palette.colorForLevel(pt.averageLevel.roundToInt().coerceIn(1, 5))
              val isSelected = selectedPoint?.date == pt.date
              drawCircle(
                color = surfaceCard,
                radius = if (isSelected) 7.5.dp.toPx() else 5.5.dp.toPx(),
                center = center,
              )
              drawCircle(
                color = if (isSelected) primaryColor else dotColor,
                radius = if (isSelected) 5.5.dp.toPx() else 3.8.dp.toPx(),
                center = center,
              )
            }
          }
        }

        // X-axis landmark day labels
        Row(
          modifier = Modifier
            .fillMaxWidth()
            .align(Alignment.BottomCenter)
            .padding(horizontal = 4.dp),
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          val landmarks = listOf(1, 8, 15, 22, daysInMonth)
          landmarks.forEach { day ->
            Text(
              text = "${day}日",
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
fun MoodCountSemiCircleGauge(
  counts: Map<Int, Int>,
  moodLabels: Map<Int, String>,
  modifier: Modifier = Modifier,
) {
  val palette = LocalMoodPalette.current
  val total = counts.values.sum()
  val trackColor = MaterialTheme.colorScheme.surfaceContainerHigh

  val sweepFraction = remember { Animatable(0f) }
  LaunchedEffect(counts) {
    sweepFraction.snapTo(0f)
    sweepFraction.animateTo(
      targetValue = 1f,
      animationSpec = spring(dampingRatio = 0.82f, stiffness = 220f),
    )
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    Box(
      modifier = Modifier
        .fillMaxWidth()
        .height(145.dp),
      contentAlignment = Alignment.BottomCenter,
    ) {
      Canvas(
        modifier = Modifier
          .width(240.dp)
          .height(125.dp)
          .align(Alignment.TopCenter)
          .padding(top = 8.dp),
      ) {
        val strokeWidth = 24.dp.toPx()
        val diameter = size.width - strokeWidth
        val arcTopLeft = Offset(strokeWidth / 2f, strokeWidth / 2f)
        val arcSize = Size(diameter, diameter)

        drawArc(
          color = trackColor,
          startAngle = 180f,
          sweepAngle = 180f,
          useCenter = false,
          topLeft = arcTopLeft,
          size = arcSize,
          style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
        )

        if (total > 0) {
          val levels = listOf(5, 4, 3, 2, 1).filter { (counts[it] ?: 0) > 0 }
          val gapDeg = if (levels.size > 1) 4f else 0f
          val availableDeg = (180f - gapDeg * (levels.size - 1)).coerceAtLeast(10f)
          var startAngle = 180f
          val totalAnimatedDeg = availableDeg * sweepFraction.value

          var drawnDeg = 0f
          for (level in levels) {
            val count = counts[level] ?: 0
            val fullSlice = (count.toFloat() / total) * availableDeg
            val sliceSweep = (totalAnimatedDeg - drawnDeg).coerceIn(0f, fullSlice)
            if (sliceSweep > 0.5f) {
              drawArc(
                color = palette.colorForLevel(level),
                startAngle = startAngle,
                sweepAngle = sliceSweep,
                useCenter = false,
                topLeft = arcTopLeft,
                size = arcSize,
                style = Stroke(width = strokeWidth, cap = StrokeCap.Butt),
              )
            }
            drawnDeg += fullSlice
            startAngle += fullSlice + gapDeg
          }
        }
      }

      Column(
        horizontalAlignment = Alignment.CenterHorizontally,
        modifier = Modifier.padding(bottom = 8.dp),
      ) {
        Text(
          text = total.toString(),
          style = MaterialTheme.typography.displaySmall,
          fontWeight = FontWeight.Bold,
          color = MaterialTheme.colorScheme.onSurface,
        )
        Text(
          text = "件の記録",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    Spacer(Modifier.height(12.dp))

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceEvenly,
    ) {
      for (level in 5 downTo 1) {
        val count = counts[level] ?: 0
        val color = palette.colorForLevel(level)
        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          modifier = Modifier.weight(1f),
        ) {
          Box(contentAlignment = Alignment.TopEnd) {
            MoodBadge(
              moodLevel = level,
              size = 42.dp,
              selected = count > 0,
              modifier = Modifier.padding(top = 4.dp, end = 4.dp),
            )
            Box(
              modifier = Modifier
                .clip(CircleShape)
                .background(if (count > 0) color else MaterialTheme.colorScheme.surfaceContainerHighest)
                .padding(horizontal = 6.dp, vertical = 1.dp),
              contentAlignment = Alignment.Center,
            ) {
              Text(
                text = count.toString(),
                style = MaterialTheme.typography.labelSmall,
                color = if (count > 0) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                fontWeight = FontWeight.Bold,
              )
            }
          }
          Spacer(Modifier.height(4.dp))
          Text(
            text = moodLabels[level] ?: "",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
          )
        }
      }
    }
  }
}
