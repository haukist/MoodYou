package io.github.haukist.moodyou.ui.components

import android.graphics.Matrix
import android.graphics.Path as AndroidPath
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.size
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asComposePath
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.graphics.shapes.CornerRounding
import androidx.graphics.shapes.RoundedPolygon
import androidx.graphics.shapes.circle
import androidx.graphics.shapes.star
import androidx.graphics.shapes.toPath
import io.github.haukist.moodyou.ui.theme.LocalMoodPalette

/**
 * M3 Expressive mood badge combining distinct organic [RoundedPolygon] shapes
 * per mood tier (5..1) with crisp expressive facial drawings and spring selection motion.
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
fun MoodBadge(
  moodLevel: Int,
  modifier: Modifier = Modifier,
  size: Dp = 48.dp,
  selected: Boolean = true,
  tintOverride: Color? = null,
) {
  val palette = LocalMoodPalette.current
  val baseColor = tintOverride ?: palette.colorForLevel(moodLevel)

  val scale by animateFloatAsState(
    targetValue = if (selected) 1f else 0.88f,
    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    label = "moodScale",
  )
  val rotation by animateFloatAsState(
    targetValue = if (selected) 0f else -4f,
    animationSpec = MaterialTheme.motionScheme.fastSpatialSpec(),
    label = "moodRotation",
  )

  val normalizedPolygon = remember(moodLevel) {
    createMoodPolygon(moodLevel).normalized()
  }

  val fillColor = if (selected) baseColor else baseColor.copy(alpha = 0.35f)
  val featureColor = if (selected) Color(0xFF14211D) else Color(0xFF14211D).copy(alpha = 0.65f)
  Spacer(
    modifier = modifier
      .size(size)
      .graphicsLayer {
        scaleX = scale
        scaleY = scale
        rotationZ = rotation
      }
      // The scaled polygon path is rebuilt only when the size or the shape changes.
      .drawWithCache {
        val drawSize = this.size
        val androidPath = AndroidPath()
        normalizedPolygon.toPath(androidPath)
        androidPath.transform(Matrix().apply { setScale(drawSize.width, drawSize.height) })
        val polygonPath = androidPath.asComposePath()
        onDrawBehind {
          drawPath(path = polygonPath, color = fillColor)
          drawMoodFace(moodLevel = moodLevel, featureColor = featureColor)
        }
      },
  )
}

internal fun createMoodPolygon(level: Int): RoundedPolygon = when (level) {
  5 -> RoundedPolygon.star(
    numVerticesPerRadius = 8,
    innerRadius = 0.78f,
    rounding = CornerRounding(0.28f),
    innerRounding = CornerRounding(0.28f),
  )
  4 -> RoundedPolygon.star(
    numVerticesPerRadius = 6,
    innerRadius = 0.85f,
    rounding = CornerRounding(0.35f),
    innerRounding = CornerRounding(0.35f),
  )
  3 -> RoundedPolygon.circle(numVertices = 12)
  2 -> RoundedPolygon(
    numVertices = 4,
    rounding = CornerRounding(0.36f),
  )
  else -> RoundedPolygon(
    numVertices = 5,
    rounding = CornerRounding(0.22f),
  )
}

private fun DrawScope.drawMoodFace(moodLevel: Int, featureColor: Color) {
  val w = size.width
  val h = size.height
  val strokeWidth = (w * 0.068f).coerceAtLeast(1.8f)
  val eyeRadius = w * 0.056f
  val leftEye = Offset(w * 0.35f, h * 0.41f)
  val rightEye = Offset(w * 0.65f, h * 0.41f)

  when (moodLevel) {
    5 -> {
      // Happy crescent eyes
      drawArc(
        color = featureColor,
        startAngle = 195f,
        sweepAngle = 150f,
        useCenter = false,
        topLeft = Offset(leftEye.x - w * 0.09f, leftEye.y - h * 0.06f),
        size = Size(w * 0.18f, h * 0.14f),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
      )
      drawArc(
        color = featureColor,
        startAngle = 195f,
        sweepAngle = 150f,
        useCenter = false,
        topLeft = Offset(rightEye.x - w * 0.09f, rightEye.y - h * 0.06f),
        size = Size(w * 0.18f, h * 0.14f),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
      )
      // Big joyful smile
      drawArc(
        color = featureColor,
        startAngle = 15f,
        sweepAngle = 150f,
        useCenter = false,
        topLeft = Offset(w * 0.31f, h * 0.44f),
        size = Size(w * 0.38f, h * 0.28f),
        style = Stroke(width = strokeWidth * 1.1f, cap = StrokeCap.Round),
      )
    }
    4 -> {
      drawCircle(color = featureColor, radius = eyeRadius, center = leftEye)
      drawCircle(color = featureColor, radius = eyeRadius, center = rightEye)
      drawArc(
        color = featureColor,
        startAngle = 20f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(w * 0.34f, h * 0.47f),
        size = Size(w * 0.32f, h * 0.21f),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
      )
    }
    3 -> {
      drawCircle(color = featureColor, radius = eyeRadius, center = leftEye)
      drawCircle(color = featureColor, radius = eyeRadius, center = rightEye)
      drawLine(
        color = featureColor,
        start = Offset(w * 0.36f, h * 0.62f),
        end = Offset(w * 0.64f, h * 0.62f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
    }
    2 -> {
      drawCircle(color = featureColor, radius = eyeRadius, center = leftEye)
      drawCircle(color = featureColor, radius = eyeRadius, center = rightEye)
      drawArc(
        color = featureColor,
        startAngle = 200f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(w * 0.34f, h * 0.57f),
        size = Size(w * 0.32f, h * 0.20f),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
      )
    }
    else -> {
      // > < squint eyes
      drawLine(
        color = featureColor,
        start = Offset(w * 0.27f, h * 0.35f),
        end = Offset(w * 0.40f, h * 0.43f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawLine(
        color = featureColor,
        start = Offset(w * 0.27f, h * 0.49f),
        end = Offset(w * 0.40f, h * 0.43f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawLine(
        color = featureColor,
        start = Offset(w * 0.73f, h * 0.35f),
        end = Offset(w * 0.60f, h * 0.43f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawLine(
        color = featureColor,
        start = Offset(w * 0.73f, h * 0.49f),
        end = Offset(w * 0.60f, h * 0.43f),
        strokeWidth = strokeWidth,
        cap = StrokeCap.Round,
      )
      drawArc(
        color = featureColor,
        startAngle = 200f,
        sweepAngle = 140f,
        useCenter = false,
        topLeft = Offset(w * 0.33f, h * 0.59f),
        size = Size(w * 0.34f, h * 0.22f),
        style = Stroke(width = strokeWidth, cap = StrokeCap.Round),
      )
    }
  }
}
