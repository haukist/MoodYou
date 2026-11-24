package io.github.haukist.moodyou.widget

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import androidx.compose.ui.graphics.toArgb
import androidx.graphics.shapes.toPath
import io.github.haukist.moodyou.domain.DailyMoodPoint
import io.github.haukist.moodyou.ui.components.createMoodPolygon
import io.github.haukist.moodyou.ui.theme.MoodPaletteColors
import kotlin.math.roundToInt

object WidgetBitmapRenderer {

  fun renderMoodFaceBitmap(
    level: Int,
    colorArgb: Int,
    sizePx: Int = 96,
  ): Bitmap {
    val bmp = Bitmap.createBitmap(sizePx, sizePx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val w = sizePx.toFloat()
    val h = sizePx.toFloat()

    val polygonPath = Path()
    createMoodPolygon(level).normalized().toPath(polygonPath)
    val matrix = Matrix().apply {
      setScale(w * 0.92f, h * 0.92f)
      postTranslate(w * 0.04f, h * 0.04f)
    }
    polygonPath.transform(matrix)

    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = colorArgb
    }
    canvas.drawPath(polygonPath, fillPaint)

    val strokeWidth = (w * 0.068f).coerceAtLeast(2.2f)
    val featurePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = android.graphics.Color.rgb(20, 33, 29)
      style = Paint.Style.STROKE
      this.strokeWidth = strokeWidth
      strokeCap = Paint.Cap.ROUND
    }
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = android.graphics.Color.rgb(20, 33, 29)
      style = Paint.Style.FILL
    }

    val eyeRadius = w * 0.055f
    val leftEyeX = w * 0.35f
    val rightEyeX = w * 0.65f
    val eyeY = h * 0.41f

    when (level) {
      5 -> {
        canvas.drawArc(
          RectF(leftEyeX - w * 0.09f, eyeY - h * 0.06f, leftEyeX + w * 0.09f, eyeY + h * 0.08f),
          195f, 150f, false, featurePaint,
        )
        canvas.drawArc(
          RectF(rightEyeX - w * 0.09f, eyeY - h * 0.06f, rightEyeX + w * 0.09f, eyeY + h * 0.08f),
          195f, 150f, false, featurePaint,
        )
        canvas.drawArc(
          RectF(w * 0.31f, h * 0.44f, w * 0.69f, h * 0.72f),
          15f, 150f, false, featurePaint,
        )
      }
      4 -> {
        canvas.drawCircle(leftEyeX, eyeY, eyeRadius, dotPaint)
        canvas.drawCircle(rightEyeX, eyeY, eyeRadius, dotPaint)
        canvas.drawArc(
          RectF(w * 0.34f, h * 0.47f, w * 0.66f, h * 0.68f),
          20f, 140f, false, featurePaint,
        )
      }
      3 -> {
        canvas.drawCircle(leftEyeX, eyeY, eyeRadius, dotPaint)
        canvas.drawCircle(rightEyeX, eyeY, eyeRadius, dotPaint)
        canvas.drawLine(w * 0.36f, h * 0.62f, w * 0.64f, h * 0.62f, featurePaint)
      }
      2 -> {
        canvas.drawCircle(leftEyeX, eyeY, eyeRadius, dotPaint)
        canvas.drawCircle(rightEyeX, eyeY, eyeRadius, dotPaint)
        canvas.drawArc(
          RectF(w * 0.34f, h * 0.57f, w * 0.66f, h * 0.77f),
          200f, 140f, false, featurePaint,
        )
      }
      else -> {
        canvas.drawLine(w * 0.27f, h * 0.35f, w * 0.40f, h * 0.43f, featurePaint)
        canvas.drawLine(w * 0.27f, h * 0.49f, w * 0.40f, h * 0.43f, featurePaint)
        canvas.drawLine(w * 0.73f, h * 0.35f, w * 0.60f, h * 0.43f, featurePaint)
        canvas.drawLine(w * 0.73f, h * 0.49f, w * 0.60f, h * 0.43f, featurePaint)
        canvas.drawArc(
          RectF(w * 0.33f, h * 0.59f, w * 0.67f, h * 0.81f),
          200f, 140f, false, featurePaint,
        )
      }
    }

    return bmp
  }

  fun renderMoodMiniChartBitmap(
    points: List<DailyMoodPoint>,
    palette: MoodPaletteColors,
    widthPx: Int = 520,
    heightPx: Int = 180,
  ): Bitmap {
    val bmp = Bitmap.createBitmap(widthPx, heightPx, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val padX = 24f
    val padY = 18f
    val plotW = (widthPx - padX * 2).coerceAtLeast(10f)
    val plotH = (heightPx - padY * 2).coerceAtLeast(10f)

    val gridPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      color = android.graphics.Color.argb(40, 128, 128, 128)
      strokeWidth = 1.5f
    }
    for (tier in 1..5) {
      val frac = (tier - 1) / 4f
      val y = padY + plotH * (1f - frac)
      canvas.drawLine(padX, y, widthPx - padX, y, gridPaint)
    }

    if (points.isEmpty()) return bmp

    val coords = points.mapIndexed { idx, pt ->
      val x = if (points.size == 1) {
        padX + plotW / 2f
      } else {
        padX + plotW * (idx.toFloat() / (points.size - 1))
      }
      val frac = ((pt.averageLevel - 1f) / 4f).coerceIn(0f, 1f)
      val y = padY + plotH * (1f - frac)
      val tier = pt.averageLevel.roundToInt().coerceIn(1, 5)
      Triple(x, y, palette.colorForLevel(tier).toArgb())
    }

    if (coords.size >= 2) {
      val linePath = Path().apply {
        moveTo(coords.first().first, coords.first().second)
        for (i in 1 until coords.size) {
          val prev = coords[i - 1]
          val curr = coords[i]
          val midX = (prev.first + curr.first) / 2f
          cubicTo(midX, prev.second, midX, curr.second, curr.first, curr.second)
        }
      }
      val linePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f
        strokeCap = Paint.Cap.ROUND
        color = palette.level5.toArgb()
      }
      canvas.drawPath(linePath, linePaint)
    }

    val dotBgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.FILL
      color = android.graphics.Color.WHITE
    }
    val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    for ((x, y, argb) in coords) {
      canvas.drawCircle(x, y, 8.5f, dotBgPaint)
      dotPaint.color = argb
      canvas.drawCircle(x, y, 6f, dotPaint)
    }
    return bmp
  }
}
