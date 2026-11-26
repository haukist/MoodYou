package io.github.haukist.moodyou.data.export

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Rect
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.pdf.PdfDocument
import android.net.Uri
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import android.text.TextUtils
import androidx.core.content.FileProvider
import androidx.core.graphics.withTranslation
import io.github.haukist.moodyou.data.local.entity.EntryWithDetails
import io.github.haukist.moodyou.data.local.entity.MoodEntity
import io.github.haukist.moodyou.data.local.entity.ScaleEntity
import io.github.haukist.moodyou.data.media.MediaPathValidator
import io.github.haukist.moodyou.data.media.MediaStorageHelper
import io.github.haukist.moodyou.domain.LogicalDateHelper
import io.github.haukist.moodyou.domain.MarkdownFormatter
import io.github.haukist.moodyou.domain.StatsCalculator
import java.io.File
import java.io.OutputStream
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

data class PdfExportOptions(
  val startDate: LocalDate,
  val endDate: LocalDate,
  val periodLabel: String,
  val includeSummaryPage: Boolean = true,
  val includeCountsSection: Boolean = true,
  val includePhotos: Boolean = true,
  val includeVoiceMemoInfo: Boolean = true,
)

object PdfExporter {
  private const val PAGE_WIDTH = 595
  private const val PAGE_HEIGHT = 842
  private const val MARGIN_X = 42f
  private const val MARGIN_TOP = 46f
  private const val MARGIN_BOTTOM = 48f
  private const val CONTENT_WIDTH = (PAGE_WIDTH - MARGIN_X * 2).toInt()
  private const val PAGE_CONTENT_HEIGHT = PAGE_HEIGHT - MARGIN_TOP - MARGIN_BOTTOM

  /** Minimum space between an ellipsized name and the value drawn on the right of the row. */
  private const val LABEL_GAP = 12f
  private const val ROW_INSET = 8f

  /**
   * Splits laid-out text lines into page slices. The first slice is drawn in the
   * [firstPageAvailable] height left on the current page; each subsequent slice starts on a fresh
   * page of [fullPageAvailable] height. A single line taller than a page is still emitted alone so
   * layout always progresses. Returns inclusive line index ranges covering every line in order.
   */
  internal fun paginateTextLines(
    lineTops: IntArray,
    lineBottoms: IntArray,
    firstPageAvailable: Float,
    fullPageAvailable: Float,
  ): List<IntRange> {
    require(lineTops.size == lineBottoms.size) { "line arrays must have equal length" }
    val slices = ArrayList<IntRange>()
    var line = 0
    var available = firstPageAvailable
    while (line < lineTops.size) {
      val top = lineTops[line]
      var end = line
      while (end < lineTops.size && lineBottoms[end] - top <= available) end++
      if (end == line) end = line + 1
      slices += line until end
      line = end
      available = fullPageAvailable
    }
    return slices
  }

  private val dateHeaderFmt = DateTimeFormatter.ofPattern("yyyy/MM/dd (E)", Locale.JAPAN)

  fun filterEntriesForOptions(
    allEntries: List<EntryWithDetails>,
    options: PdfExportOptions,
  ): List<EntryWithDetails> {
    val startStr = LogicalDateHelper.toDateString(options.startDate)
    val endStr = LogicalDateHelper.toDateString(options.endDate)
    return allEntries
      .filter { it.entry.logicalDate in startStr..endStr }
      .sortedWith(
        compareByDescending<EntryWithDetails> { it.entry.logicalDate }
          .thenByDescending { it.entry.timestampUtc }
      )
  }

  fun writePdfToStream(
    outputStream: OutputStream,
    allEntries: List<EntryWithDetails>,
    moods: List<MoodEntity>,
    scales: List<ScaleEntity>,
    paletteHexArgb: Map<Int, Int>,
    filesDir: File?,
    options: PdfExportOptions,
    zoneId: ZoneId = ZoneId.systemDefault(),
  ): Int {
    val filtered = filterEntriesForOptions(allEntries, options)
    // PdfDocument owns native page buffers; always close it (and the stream) even if rendering fails.
    outputStream.use { out ->
      val doc = PdfDocument()
      try {
        renderReport(doc, filtered, moods, scales, paletteHexArgb, filesDir, options, zoneId)
        doc.writeTo(out)
      } catch (e: Throwable) {
        // Keep the original failure as the primary exception if closing also throws.
        runCatching { doc.close() }.exceptionOrNull()?.let(e::addSuppressed)
        throw e
      }
      doc.close()
    }
    return filtered.size
  }

  private fun renderReport(
    doc: PdfDocument,
    filtered: List<EntryWithDetails>,
    moods: List<MoodEntity>,
    scales: List<ScaleEntity>,
    paletteHexArgb: Map<Int, Int>,
    filesDir: File?,
    options: PdfExportOptions,
    zoneId: ZoneId,
  ) {
    val scalesById = scales.associateBy { it.id }

    val titlePaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(18, 32, 26)
      textSize = 20f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val headingPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(13, 122, 95)
      textSize = 13f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val boldBodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(24, 30, 27)
      textSize = 11f
      typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
    }
    val bodyPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(42, 50, 46)
      textSize = 10.5f
    }
    val mutedPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
      color = Color.rgb(102, 114, 108)
      textSize = 9.5f
    }
    val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { style = Paint.Style.FILL }
    val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
      style = Paint.Style.STROKE
      strokeWidth = 0.8f
      color = Color.rgb(214, 224, 218)
    }

    var pageNumber = 0
    var currentPage: PdfDocument.Page? = null
    var canvas: Canvas? = null
    var cursorY = MARGIN_TOP

    fun finishPage() {
      val page = currentPage ?: return
      val c = canvas ?: return
      val footer = "Mood You 日記レポート  •  p. $pageNumber"
      val fw = mutedPaint.measureText(footer)
      c.drawText(footer, (PAGE_WIDTH - fw) / 2f, PAGE_HEIGHT - 22f, mutedPaint)
      doc.finishPage(page)
      currentPage = null
      canvas = null
    }

    fun startNewPage(): Canvas {
      finishPage()
      pageNumber++
      val info = PdfDocument.PageInfo.Builder(PAGE_WIDTH, PAGE_HEIGHT, pageNumber).create()
      val page = doc.startPage(info)
      currentPage = page
      val newCanvas = page.canvas
      canvas = newCanvas
      cursorY = MARGIN_TOP
      return newCanvas
    }

    fun ensureSpace(neededHeight: Float): Canvas {
      val existing = canvas
      return if (existing == null || cursorY + neededHeight > PAGE_HEIGHT - MARGIN_BOTTOM) {
        startNewPage()
      } else {
        existing
      }
    }

    fun drawWrappedText(
      text: String,
      paint: TextPaint,
      x: Float,
      width: Int,
      extraBottomGap: Float = 4f,
    ) {
      if (text.isEmpty()) return
      val layout = StaticLayout.Builder.obtain(text, 0, text.length, paint, width.coerceAtLeast(60))
        .setAlignment(Layout.Alignment.ALIGN_NORMAL)
        .setLineSpacing(2f, 1.15f)
        .build()
      if (layout.height + extraBottomGap <= PAGE_CONTENT_HEIGHT) {
        // Fits on one page: keep the paragraph together, moving to a new page if needed.
        ensureSpace(layout.height + extraBottomGap).withTranslation(x, cursorY) {
          layout.draw(this)
        }
        cursorY += layout.height + extraBottomGap
        return
      }

      // Taller than a page: flow line slices across as many pages as needed instead of letting
      // the overflow be silently clipped at the page bottom.
      val lineCount = layout.lineCount
      val lineTops = IntArray(lineCount) { layout.getLineTop(it) }
      val lineBottoms = IntArray(lineCount) { layout.getLineBottom(it) }
      var sliceCanvas = ensureSpace((lineBottoms[0] - lineTops[0]).toFloat())
      val slices = paginateTextLines(
        lineTops = lineTops,
        lineBottoms = lineBottoms,
        firstPageAvailable = PAGE_HEIGHT - MARGIN_BOTTOM - cursorY,
        fullPageAvailable = PAGE_CONTENT_HEIGHT,
      )
      slices.forEachIndexed { index, slice ->
        if (index > 0) sliceCanvas = startNewPage()
        val sliceTop = lineTops[slice.first].toFloat()
        val sliceBottom = lineBottoms[slice.last].toFloat()
        // Only page-break edges are clipped to line bounds. The paragraph's outer edges open up to
        // the page edges, like the unsplit path, so glyphs that overhang the first line's top or the
        // last line's bottom (tall emoji, accents) are not cut off.
        val clipTop = if (index == 0) sliceTop - cursorY else sliceTop
        val clipBottom = if (index == slices.lastIndex) sliceTop + PAGE_HEIGHT - cursorY else sliceBottom
        sliceCanvas.withTranslation(x, cursorY - sliceTop) {
          clipRect(-x, clipTop, PAGE_WIDTH - x, clipBottom)
          layout.draw(this)
        }
        cursorY += sliceBottom - sliceTop
      }
      cursorY += extraBottomGap
    }

    try {
      val firstPageCanvas = startNewPage()

      if (options.includeSummaryPage) {
        val activeCanvas = firstPageCanvas
        fillPaint.color = Color.rgb(235, 246, 240)
        activeCanvas.drawRoundRect(
          RectF(MARGIN_X, cursorY, PAGE_WIDTH - MARGIN_X, cursorY + 68f),
          14f, 14f, fillPaint,
        )
        activeCanvas.drawText("Mood You レポート", MARGIN_X + 16f, cursorY + 26f, titlePaint)
        val rangeText = "${options.periodLabel} (${options.startDate.format(dateHeaderFmt)} 〜 ${options.endDate.format(dateHeaderFmt)})"
        activeCanvas.drawText(rangeText, MARGIN_X + 16f, cursorY + 48f, mutedPaint)
        cursorY += 84f

        val loggedDays = filtered.map { it.entry.logicalDate }.distinct().size
        val avgMood = if (filtered.isEmpty()) 0.0 else filtered.map { it.mood.groupId }.average()

        val cardW = (CONTENT_WIDTH - 20f) / 3f
        val kpis = listOf(
          "総記録数" to "${filtered.size} 件",
          "記録日数" to "$loggedDays 日",
          "平均気分" to if (filtered.isEmpty()) "—" else String.format(Locale.US, "%.2f / 5.0", avgMood),
        )
        kpis.forEachIndexed { idx, (label, value) ->
          val left = MARGIN_X + idx * (cardW + 10f)
          val rect = RectF(left, cursorY, left + cardW, cursorY + 54f)
          fillPaint.color = Color.rgb(248, 251, 249)
          activeCanvas.drawRoundRect(rect, 10f, 10f, fillPaint)
          activeCanvas.drawRoundRect(rect, 10f, 10f, strokePaint)
          activeCanvas.drawText(label, left + 12f, cursorY + 19f, mutedPaint)
          activeCanvas.drawText(value, left + 12f, cursorY + 41f, boldBodyPaint)
        }
        cursorY += 72f

        if (options.includeCountsSection) {
          drawWrappedText("気分の内訳", headingPaint, MARGIN_X, CONTENT_WIDTH, 6f)
          val moodCounts = StatsCalculator.calculateMoodGroupCounts(filtered)
          val total = filtered.size.coerceAtLeast(1)
          val tierNames = (5 downTo 1).associateWith { tier ->
            moods.firstOrNull { it.groupId == tier && it.isDefault }?.name
              ?: moods.firstOrNull { it.groupId == tier }?.name
              ?: "Lv.$tier"
          }

          for (tier in 5 downTo 1) {
            val c = ensureSpace(22f)
            val count = moodCounts[tier] ?: 0
            val pct = count * 100f / total
            val barColor = paletteHexArgb[tier] ?: Color.rgb(13, 122, 95)

            fillPaint.color = barColor
            c.drawCircle(MARGIN_X + 7f, cursorY + 7f, 5.5f, fillPaint)
            val barLeft = MARGIN_X + 115f
            val tierName = ellipsize(tierNames[tier].orEmpty(), bodyPaint, barLeft - (MARGIN_X + 20f) - 6f)
            c.drawText(tierName, MARGIN_X + 20f, cursorY + 11f, bodyPaint)

            val barMaxW = CONTENT_WIDTH - 195f
            fillPaint.color = Color.rgb(235, 240, 237)
            c.drawRoundRect(RectF(barLeft, cursorY + 3f, barLeft + barMaxW, cursorY + 11f), 4f, 4f, fillPaint)
            if (count > 0) {
              fillPaint.color = barColor
              val fillW = (barMaxW * (count.toFloat() / total)).coerceAtLeast(6f)
              c.drawRoundRect(RectF(barLeft, cursorY + 3f, barLeft + fillW, cursorY + 11f), 4f, 4f, fillPaint)
            }
            val statTxt = String.format(Locale.JAPAN, "%d件 (%.0f%%)", count, pct)
            c.drawText(statTxt, barLeft + barMaxW + 10f, cursorY + 11f, mutedPaint)
            cursorY += 20f
          }
          cursorY += 10f

          val activityCounts = StatsCalculator.calculateActivityCounts(filtered)
          if (activityCounts.isNotEmpty()) {
            drawWrappedText("よく記録したアクティビティ（上位10件）", headingPaint, MARGIN_X, CONTENT_WIDTH, 6f)
            for (actCount in activityCounts.take(10)) {
              val c = ensureSpace(18f)
              drawSummaryRow(c, cursorY, "• ${actCount.activity.name}", "${actCount.count}回", bodyPaint, boldBodyPaint)
              cursorY += 17f
            }
            cursorY += 10f
          }

          val scaleRows = scales.mapNotNull { scale ->
            val vals = filtered.mapNotNull { item ->
              item.scaleValues.firstOrNull { it.scaleId == scale.id }?.value
            }
            if (vals.isEmpty()) null else scale.name to (vals.average() to scale.maxValue())
          }
          if (scaleRows.isNotEmpty()) {
            drawWrappedText("尺度の平均値", headingPaint, MARGIN_X, CONTENT_WIDTH, 6f)
            for ((scaleName, pair) in scaleRows) {
              val c = ensureSpace(18f)
              val avgTxt = String.format(Locale.US, "平均 %.1f / %d", pair.first, pair.second)
              drawSummaryRow(c, cursorY, "• $scaleName", avgTxt, bodyPaint, boldBodyPaint)
              cursorY += 17f
            }
            cursorY += 10f
          }
        }

        if (filtered.isNotEmpty()) {
          startNewPage()
        }
      }

      if (filtered.isEmpty()) {
        drawWrappedText("指定された期間内の記録はありません。", bodyPaint, MARGIN_X, CONTENT_WIDTH, 8f)
      } else {
        drawWrappedText("記録一覧 (${filtered.size}件)", headingPaint, MARGIN_X, CONTENT_WIDTH, 8f)

        for (item in filtered) {
          val dateText = runCatching {
            LogicalDateHelper.parseDate(item.entry.logicalDate).format(dateHeaderFmt)
          }.getOrElse { item.entry.logicalDate }
          val timeText = LogicalDateHelper.formatTime(item.entry.timestampUtc, zoneId)
          val tierColor = paletteHexArgb[item.mood.groupId] ?: Color.rgb(13, 122, 95)

          val headerCanvas = ensureSpace(56f)
          fillPaint.color = tierColor
          headerCanvas.drawCircle(MARGIN_X + 8f, cursorY + 9f, 6.5f, fillPaint)

          // Only the mood name part is shortened, so the favorite star always stays visible.
          val star = if (item.entry.isFavorite) " ★" else ""
          val headerBase = "$dateText $timeText  •  ${item.mood.name}"
          val headerWidth = CONTENT_WIDTH - 22f - boldBodyPaint.measureText(star)
          headerCanvas.drawText(
            ellipsize(headerBase, boldBodyPaint, headerWidth) + star,
            MARGIN_X + 22f,
            cursorY + 13f,
            boldBodyPaint,
          )
          cursorY += 20f

          if (item.activities.isNotEmpty()) {
            val actText = "活動: " + item.activities.joinToString(" / ") { it.name }
            drawWrappedText(actText, mutedPaint, MARGIN_X + 22f, CONTENT_WIDTH - 22, 4f)
          }

          if (item.scaleValues.isNotEmpty()) {
            val scaleText = item.scaleValues.mapNotNull { sv ->
              val scale = scalesById[sv.scaleId] ?: return@mapNotNull null
              "${scale.name}: ${scale.labelForValue(sv.value)}"
            }.joinToString("  |  ")
            if (scaleText.isNotBlank()) {
              drawWrappedText("尺度: $scaleText", mutedPaint, MARGIN_X + 22f, CONTENT_WIDTH - 22, 4f)
            }
          }

          if (item.entry.noteTitle.isNotBlank()) {
            drawWrappedText(item.entry.noteTitle, boldBodyPaint, MARGIN_X + 22f, CONTENT_WIDTH - 22, 2f)
          }

          val cleanedNote = MarkdownFormatter.stripMarkdown(item.entry.noteText).trim()
          if (cleanedNote.isNotBlank()) {
            drawWrappedText(cleanedNote, bodyPaint, MARGIN_X + 22f, CONTENT_WIDTH - 22, 4f)
          }

          if (options.includeVoiceMemoInfo && item.voiceMemos.isNotEmpty()) {
            val durations = item.voiceMemos.joinToString(", ") {
              val sec = (it.durationMs / 1000L).coerceAtLeast(1L)
              "${sec}秒"
            }
            drawWrappedText("音声メモ: ${item.voiceMemos.size}件 ($durations)", mutedPaint, MARGIN_X + 22f, CONTENT_WIDTH - 22, 4f)
          }

          val photos = item.orderedPhotos
          if (options.includePhotos && filesDir != null && photos.isNotEmpty()) {
            val thumbSize = 84f
            val gap = 8f
            val perRow = ((CONTENT_WIDTH - 22) / (thumbSize + gap).toInt()).coerceAtLeast(1)
            val rowsNeeded = (photos.size + perRow - 1) / perRow
            var drawnInRow = 0
            var rowCanvas: Canvas? = null
            for (photo in photos) {
              if (drawnInRow == 0) {
                rowCanvas = ensureSpace(thumbSize + 8f)
              }
              val photoFile = MediaPathValidator.resolveSafeMediaFile(filesDir, photo.relativePath)
              val bitmap = photoFile?.let { decodeDownsampledBitmap(it, 200) }
              if (bitmap != null) {
                val x = MARGIN_X + 22f + drawnInRow * (thumbSize + gap)
                try {
                  drawCenterCroppedBitmap(
                    rowCanvas ?: ensureSpace(thumbSize + 8f),
                    bitmap,
                    RectF(x, cursorY, x + thumbSize, cursorY + thumbSize),
                  )
                } finally {
                  bitmap.recycle()
                }
                drawnInRow++
                if (drawnInRow >= perRow) {
                  cursorY += thumbSize + gap
                  drawnInRow = 0
                }
              }
            }
            if (drawnInRow > 0 || rowsNeeded == 0) {
              cursorY += thumbSize + 6f
            }
          }

          ensureSpace(12f).drawLine(MARGIN_X, cursorY + 2f, PAGE_WIDTH - MARGIN_X, cursorY + 2f, strokePaint)
          cursorY += 12f
        }
      }

      finishPage()
    } catch (e: Throwable) {
      // An unfinished page makes PdfDocument.close() throw before freeing native memory and would
      // hide [e]; finish it (without the footer) so the caller can close the document.
      runCatching { currentPage?.let(doc::finishPage) }.exceptionOrNull()?.let(e::addSuppressed)
      throw e
    }
  }

  fun writeTempPdfForShare(
    context: Context,
    allEntries: List<EntryWithDetails>,
    moods: List<MoodEntity>,
    scales: List<ScaleEntity>,
    paletteHexArgb: Map<Int, Int>,
    options: PdfExportOptions,
  ): Pair<Uri, Int> {
    val exportDir = ExportCache.prepareDir(context)
    val stamp = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
    val file = File(exportDir, "moodyou_report_$stamp.pdf")
    val count = file.outputStream().use { out ->
      writePdfToStream(
        outputStream = out,
        allEntries = allEntries,
        moods = moods,
        scales = scales,
        paletteHexArgb = paletteHexArgb,
        filesDir = context.filesDir,
        options = options,
      )
    }
    val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
    return uri to count
  }

  /**
   * Draws a summary row: [label] on the left, shortened with "…" so it never runs into [value],
   * which is right-aligned.
   */
  private fun drawSummaryRow(
    canvas: Canvas,
    top: Float,
    label: String,
    value: String,
    labelPaint: TextPaint,
    valuePaint: TextPaint,
  ) {
    val valueWidth = valuePaint.measureText(value)
    val labelWidth = CONTENT_WIDTH - valueWidth - ROW_INSET * 2 - LABEL_GAP
    canvas.drawText(ellipsize(label, labelPaint, labelWidth), MARGIN_X + ROW_INSET, top + 11f, labelPaint)
    canvas.drawText(value, PAGE_WIDTH - MARGIN_X - valueWidth - ROW_INSET, top + 11f, valuePaint)
  }

  /** Shortens single-line user text (activity, scale and mood names) to [maxWidth] with "…". */
  private fun ellipsize(text: String, paint: TextPaint, maxWidth: Float): String =
    TextUtils.ellipsize(text, paint, maxWidth.coerceAtLeast(0f), TextUtils.TruncateAt.END).toString()

  private fun decodeDownsampledBitmap(file: File, targetSizePx: Int): Bitmap? {
    if (!file.isFile) return null
    val boundsOpts = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, boundsOpts)
    if (boundsOpts.outWidth <= 0 || boundsOpts.outHeight <= 0) return null
    val maxDim = maxOf(boundsOpts.outWidth, boundsOpts.outHeight)
    var sampleSize = 1
    while (maxDim / sampleSize > targetSizePx * 2) {
      sampleSize *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
      inSampleSize = sampleSize
      // Thumbnails are drawn opaque onto a white page; 565 halves pixel memory per thumbnail.
      inPreferredConfig = Bitmap.Config.RGB_565
    }
    val decoded = runCatching { BitmapFactory.decodeFile(file.absolutePath, decodeOpts) }.getOrNull()
      ?: return null
    // Imported originals (e.g. from Daylio) may still carry an EXIF rotation tag.
    val orientation = MediaStorageHelper.readExifOrientation(file)
    val oriented = runCatching { MediaStorageHelper.applyExifOrientation(decoded, orientation) }
      .getOrElse { decoded }
    if (oriented !== decoded) decoded.recycle()
    return oriented
  }

  private fun drawCenterCroppedBitmap(canvas: Canvas, bitmap: Bitmap, dest: RectF) {
    val bw = bitmap.width
    val bh = bitmap.height
    val side = minOf(bw, bh)
    val left = (bw - side) / 2
    val top = (bh - side) / 2
    val src = Rect(left, top, left + side, top + side)
    canvas.drawBitmap(bitmap, src, dest, null)
  }
}
