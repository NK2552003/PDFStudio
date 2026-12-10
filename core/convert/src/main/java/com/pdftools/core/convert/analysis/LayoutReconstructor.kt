package com.pdftools.core.convert.analysis

import com.pdftools.core.convert.table.RichDetectedTable
import com.pdftools.core.ocr.OcrPageResult
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class BlockAlignment { LEFT, CENTER, RIGHT }

data class ReconstructedLine(
  val text: String,
  val runs: List<PdfTextRun>,
  val x: Float,
  val y: Float,
  val width: Float,
  val height: Float,
  val avgFontSizePt: Float,
  val isBold: Boolean,
  val isMonospace: Boolean,
  val isRtl: Boolean,
)

sealed interface LayoutBlock {
  val y: Float
  val x: Float

  data class Heading(
    val level: Int, // 1..3
    val text: String,
    val runs: List<PdfTextRun>,
    val isRtl: Boolean,
    override val x: Float,
    override val y: Float,
  ) : LayoutBlock

  data class Paragraph(
    val text: String,
    val runs: List<PdfTextRun>,
    val alignment: BlockAlignment,
    val isRtl: Boolean,
    override val x: Float,
    override val y: Float,
  ) : LayoutBlock

  data class ListItem(
    val ordered: Boolean,
    val marker: String,
    val text: String,
    val runs: List<PdfTextRun>,
    val isRtl: Boolean,
    override val x: Float,
    override val y: Float,
  ) : LayoutBlock

  data class CodeBlock(
    val code: String,
    override val x: Float,
    override val y: Float,
  ) : LayoutBlock

  data class Table(
    val table: RichDetectedTable,
    override val x: Float,
    override val y: Float,
  ) : LayoutBlock

  data class Image(
    val image: PdfEmbeddedImage,
    override val x: Float,
    override val y: Float,
  ) : LayoutBlock
}

data class ReconstructedPage(
  val pageIndex: Int,
  val columnCount: Int,
  val bodyFontSizePt: Float,
  val headerText: String?,
  val footerText: String?,
  val blocks: List<LayoutBlock>,
  val linesInReadingOrder: List<ReconstructedLine>,
  val isPredominantlyRtl: Boolean,
)

/**
 * Reconstructs logical reading order, columns, headings, paragraphs, bullet/numbered lists,
 * code blocks, tables, and RTL script direction from positioned PDF text runs or OCR results.
 */
object LayoutReconstructor {

  private val BULLET_REGEX = Regex("""^\s*([•●▪◦‣–—\-*])\s+(.+)$""")
  private val ORDERED_REGEX = Regex("""^\s*(\d+[.)]|[a-zA-Z][.)]|[ivxlcdmIVXLCDM]+\.)\s+(.+)$""")

  fun reconstruct(
    analysis: PdfPageAnalysis,
    tables: List<RichDetectedTable> = emptyList(),
    ocrFallback: OcrPageResult? = null,
    includeImages: Boolean = true,
  ): ReconstructedPage {
    val rawRuns =
      if (ocrFallback != null && (ocrFallback.words.isNotEmpty() || ocrFallback.fullText.isNotBlank())) {
        ocrResultToRuns(ocrFallback, analysis.widthPt, analysis.heightPt)
      } else {
        analysis.textRuns
      }

    // Filter out text runs that fall inside an accepted table region so we don't duplicate table text
    val nonTableRuns =
      if (tables.isEmpty()) {
        rawRuns
      } else {
        rawRuns.filter { run ->
          val cx = run.x + run.width * 0.5f
          val cy = run.y
          tables.none { t ->
            cx >= t.minX - 4f && cx <= t.maxX + 4f && cy >= t.minY - 6f && cy <= t.maxY + 6f
          }
        }
      }

    val allLines = clusterRunsIntoLines(nonTableRuns)
    val bodyFontSize = estimateBodyFontSize(allLines)

    // Detect repeating-style top header / bottom footer band candidates (small text at extreme top/bottom)
    val headerLines =
      allLines.filter { it.y < analysis.heightPt * 0.08f && it.avgFontSizePt <= bodyFontSize * 1.05f }
    val footerLines =
      allLines.filter { it.y > analysis.heightPt * 0.92f && it.avgFontSizePt <= bodyFontSize * 1.05f }

    val headerText = headerLines.joinToString(" ") { it.text }.trim().ifBlank { null }
    val footerText = footerLines.joinToString(" ") { it.text }.trim().ifBlank { null }

    val bodyLines =
      allLines.filter { ln -> ln !in headerLines && ln !in footerLines }

    // Detect multi-column layout (2-column / 3-column) via vertical gutter whitespace analysis
    val (columnCount, orderedLines) = sortLinesByColumns(bodyLines, analysis.widthPt)

    val blocks = mutableListOf<LayoutBlock>()
    groupLinesIntoBlocks(orderedLines, bodyFontSize, analysis.widthPt, blocks)

    // Insert tables and inline images in reading order by Y coordinate
    for (tbl in tables) {
      blocks.add(LayoutBlock.Table(table = tbl, x = tbl.minX, y = tbl.minY))
    }
    if (includeImages) {
      val pageArea = max(1f, analysis.widthPt * analysis.heightPt)
      for (img in analysis.embeddedImages) {
        val ratio = (img.width * img.height) / pageArea
        // Skip full-page scan background images when text/OCR already covers the page
        if (ratio < 0.85f || (blocks.isEmpty() && rawRuns.isEmpty())) {
          blocks.add(LayoutBlock.Image(image = img, x = img.x, y = img.y))
        }
      }
    }

    // Preserve column reading order for text while interleaving full-width tables/images cleanly
    if (columnCount <= 1) {
      blocks.sortBy { it.y }
    }

    val rtlLines = orderedLines.count { it.isRtl }
    val isPredominantlyRtl = orderedLines.isNotEmpty() && rtlLines * 2 >= orderedLines.size

    return ReconstructedPage(
      pageIndex = analysis.pageIndex,
      columnCount = columnCount,
      bodyFontSizePt = bodyFontSize,
      headerText = headerText,
      footerText = footerText,
      blocks = blocks,
      linesInReadingOrder = orderedLines,
      isPredominantlyRtl = isPredominantlyRtl,
    )
  }

  /**
   * Builds a preserve-layout plain text representation keeping spatial indentation and columns.
   */
  fun renderPreserveLayoutText(analysis: PdfPageAnalysis, ocrFallback: OcrPageResult? = null): String {
    val runs =
      if (ocrFallback != null && ocrFallback.words.isNotEmpty()) {
        ocrResultToRuns(ocrFallback, analysis.widthPt, analysis.heightPt)
      } else {
        analysis.textRuns
      }
    if (runs.isEmpty()) return ocrFallback?.fullText ?: analysis.rawText

    val sorted = runs.sortedWith(compareBy<PdfTextRun> { it.y }.thenBy { it.x })
    val rows = mutableListOf<MutableList<PdfTextRun>>()
    for (run in sorted) {
      val bucket = rows.lastOrNull { abs(it.first().y - run.y) <= max(3f, run.fontSizePt * 0.45f) }
      if (bucket != null) bucket.add(run) else rows.add(mutableListOf(run))
    }

    val charWidthPt = (analysis.widthPt / 95f).coerceIn(4.5f, 7.5f)
    val sb = StringBuilder()
    var prevY = rows.firstOrNull()?.firstOrNull()?.y ?: 0f

    for (row in rows) {
      val rowY = row.first().y
      val gapY = rowY - prevY
      if (sb.isNotEmpty() && gapY > 22f) {
        sb.append('\n')
      }
      prevY = rowY

      val lineRuns = row.sortedBy { it.x }
      val lineBuf = StringBuilder()
      var cursorCol = 0
      for (run in lineRuns) {
        val targetCol = (run.x / charWidthPt).toInt().coerceAtLeast(0)
        val spaces = (targetCol - cursorCol).coerceAtLeast(if (lineBuf.isEmpty()) 0 else 1)
        repeat(spaces) { lineBuf.append(' ') }
        lineBuf.append(run.text.trim())
        cursorCol = lineBuf.length
      }
      sb.append(lineBuf.toString().trimEnd()).append('\n')
    }
    return sb.toString().trimEnd()
  }

  fun containsRtlScript(text: String): Boolean =
    text.any { ch ->
      val code = ch.code
      code in 0x0590..0x06FF || code in 0x0750..0x077F || code in 0x08A0..0x08FF || code in 0xFB50..0xFEFF
    }

  private fun clusterRunsIntoLines(runs: List<PdfTextRun>): List<ReconstructedLine> {
    if (runs.isEmpty()) return emptyList()

    // First bucket by Y baseline
    val sorted = runs.sortedWith(compareBy<PdfTextRun> { it.y }.thenBy { it.x })
    val yBuckets = mutableListOf<MutableList<PdfTextRun>>()
    for (run in sorted) {
      if (run.text.isBlank()) continue
      val tol = max(3f, run.fontSizePt * 0.42f)
      val existing = yBuckets.lastOrNull { abs(it.first().y - run.y) <= tol }
      if (existing != null) existing.add(run) else yBuckets.add(mutableListOf(run))
    }

    // Split a Y-row into multiple line segments when there is a large horizontal gutter gap (> 34pt)
    val lines = mutableListOf<ReconstructedLine>()
    for (bucket in yBuckets) {
      val xOrdered = bucket.sortedBy { it.x }
      val segments = mutableListOf<MutableList<PdfTextRun>>()
      for (run in xOrdered) {
        val lastSeg = segments.lastOrNull()
        if (lastSeg == null) {
          segments.add(mutableListOf(run))
        } else {
          val prevEnd = lastSeg.maxOf { it.x + it.width }
          val gap = run.x - prevEnd
          if (gap > max(32f, run.fontSizePt * 2.8f)) {
            segments.add(mutableListOf(run))
          } else {
            lastSeg.add(run)
          }
        }
      }

      for (seg in segments) {
        val segText =
          buildString {
            seg.forEachIndexed { idx, r ->
              if (idx > 0) {
                val prev = seg[idx - 1]
                val gap = r.x - (prev.x + prev.width)
                if (gap > 1.5f && !endsWith(" ") && !r.text.startsWith(" ")) append(' ')
              }
              append(r.text)
            }
          }.trim()
        if (segText.isEmpty()) continue

        val minX = seg.minOf { it.x }
        val maxX = seg.maxOf { it.x + it.width }
        val avgY = seg.map { it.y }.average().toFloat()
        val maxH = seg.maxOf { it.height }
        val avgSize = seg.map { it.fontSizePt }.average().toFloat()
        val boldRatio = seg.count { it.isBold }.toFloat() / seg.size
        val monoRatio = seg.count { it.isMonospace }.toFloat() / seg.size
        val rtl = containsRtlScript(segText)

        lines.add(
          ReconstructedLine(
            text = segText,
            runs = if (rtl) seg.sortedByDescending { it.x } else seg,
            x = minX,
            y = avgY,
            width = (maxX - minX).coerceAtLeast(1f),
            height = maxH,
            avgFontSizePt = avgSize,
            isBold = boldRatio >= 0.6f,
            isMonospace = monoRatio >= 0.7f,
            isRtl = rtl,
          )
        )
      }
    }
    return lines
  }

  /**
   * Detects 2-column layouts by checking for a consistent clean vertical gutter near the page center
   * with substantial lines on both the left and right halves.
   */
  private fun sortLinesByColumns(
    lines: List<ReconstructedLine>,
    pageWidthPt: Float,
  ): Pair<Int, List<ReconstructedLine>> {
    if (lines.size < 4) return 1 to lines.sortedWith(compareBy<ReconstructedLine> { it.y }.thenBy { it.x })

    val midX = pageWidthPt * 0.5f
    val gutterHalf = pageWidthPt * 0.03f
    val spanningLines = lines.filter { it.x < midX - gutterHalf && (it.x + it.width) > midX + gutterHalf }
    val leftLines = lines.filter { (it.x + it.width) <= midX + gutterHalf }
    val rightLines = lines.filter { it.x >= midX - gutterHalf }

    // Two-column detected if at least 2 lines sit cleanly on each side and < 35% of lines span across center
    val isTwoColumn =
      leftLines.size >= 2 &&
        rightLines.size >= 2 &&
        spanningLines.size.toFloat() / lines.size.toFloat() <= 0.35f

    if (!isTwoColumn) {
      return 1 to lines.sortedWith(compareBy<ReconstructedLine> { it.y }.thenBy { it.x })
    }

    // Separate full-width top/bottom banners from the two-column body
    val minColY = min(leftLines.minOf { it.y }, rightLines.minOf { it.y })
    val maxColY = max(leftLines.maxOf { it.y }, rightLines.maxOf { it.y })

    val topSpanners = spanningLines.filter { it.y <= minColY }.sortedBy { it.y }
    val bottomSpanners = spanningLines.filter { it.y >= maxColY }.sortedBy { it.y }
    val midSpanners = spanningLines.filter { it.y > minColY && it.y < maxColY }.sortedBy { it.y }

    // For RTL pages (e.g. Arabic two-column), read right column before left column!
    val isRtlDoc = lines.count { it.isRtl } * 2 >= lines.size
    val firstCol = (if (isRtlDoc) rightLines else leftLines).sortedBy { it.y }
    val secondCol = (if (isRtlDoc) leftLines else rightLines).sortedBy { it.y }

    return 2 to (topSpanners + firstCol + secondCol + midSpanners + bottomSpanners)
  }

  private fun estimateBodyFontSize(lines: List<ReconstructedLine>): Float {
    if (lines.isEmpty()) return 11f
    // Mode of rounded font sizes weighted by text length
    val weights = mutableMapOf<Int, Int>()
    for (line in lines) {
      val bucket = (line.avgFontSizePt * 2f).roundToInt() // 0.5pt precision
      weights[bucket] = (weights[bucket] ?: 0) + line.text.length
    }
    val modeBucket = weights.maxByOrNull { it.value }?.key ?: 22
    return (modeBucket / 2f).coerceIn(7f, 24f)
  }

  private fun groupLinesIntoBlocks(
    lines: List<ReconstructedLine>,
    bodySizePt: Float,
    pageWidthPt: Float,
    out: MutableList<LayoutBlock>,
  ) {
    var i = 0
    while (i < lines.size) {
      val line = lines[i]

      // 1. Code block (contiguous monospace lines)
      if (line.isMonospace) {
        val codeLines = mutableListOf(line.text)
        val startX = line.x
        val startY = line.y
        var j = i + 1
        while (j < lines.size && lines[j].isMonospace && lines[j].y >= lines[j - 1].y - 4f) {
          codeLines.add(lines[j].text)
          j++
        }
        out.add(LayoutBlock.CodeBlock(code = codeLines.joinToString("\n"), x = startX, y = startY))
        i = j
        continue
      }

      // 2. Heading detection by relative font size & weight
      val headingLevel =
        when {
          line.avgFontSizePt >= bodySizePt * 1.45f -> 1
          line.avgFontSizePt >= bodySizePt * 1.22f -> 2
          line.avgFontSizePt >= bodySizePt * 1.08f && line.isBold && line.text.length <= 120 -> 3
          line.isBold && line.text.length <= 70 && !line.text.endsWith(".") &&
            (i == 0 || (lines[i].y - lines[i - 1].y) > line.avgFontSizePt * 1.6f) -> 3
          else -> 0
        }
      if (headingLevel > 0) {
        out.add(
          LayoutBlock.Heading(
            level = headingLevel,
            text = line.text,
            runs = line.runs,
            isRtl = line.isRtl,
            x = line.x,
            y = line.y,
          )
        )
        i++
        continue
      }

      // 3. Bullet or numbered list items
      val bulletMatch = BULLET_REGEX.matchEntire(line.text)
      if (bulletMatch != null) {
        out.add(
          LayoutBlock.ListItem(
            ordered = false,
            marker = bulletMatch.groupValues[1],
            text = bulletMatch.groupValues[2].trim(),
            runs = line.runs,
            isRtl = line.isRtl,
            x = line.x,
            y = line.y,
          )
        )
        i++
        continue
      }
      val orderedMatch = ORDERED_REGEX.matchEntire(line.text)
      if (orderedMatch != null) {
        out.add(
          LayoutBlock.ListItem(
            ordered = true,
            marker = orderedMatch.groupValues[1],
            text = orderedMatch.groupValues[2].trim(),
            runs = line.runs,
            isRtl = line.isRtl,
            x = line.x,
            y = line.y,
          )
        )
        i++
        continue
      }

      // 4. Paragraph grouping: merge consecutive non-heading/non-list lines in the same column
      val paraLines = mutableListOf(line)
      var j = i + 1
      while (j < lines.size) {
        val prev = lines[j - 1]
        val next = lines[j]
        val dy = next.y - prev.y
        val sameColumn = abs(next.x - line.x) <= 28f || abs((next.x + next.width) - (line.x + line.width)) <= 28f
        val closeVertically = dy in 0f..(prev.avgFontSizePt * 1.75f)
        val sameStyleFamily = !next.isMonospace && next.avgFontSizePt < bodySizePt * 1.2f
        val nextIsList = BULLET_REGEX.matches(next.text) || ORDERED_REGEX.matches(next.text)

        if (sameColumn && closeVertically && sameStyleFamily && !nextIsList) {
          paraLines.add(next)
          j++
        } else {
          break
        }
      }

      val combinedText = paraLines.joinToString(" ") { it.text }.replace(Regex("\\s+"), " ").trim()
      val combinedRuns =
        buildList {
          paraLines.forEachIndexed { idx, pl ->
            if (idx > 0 && pl.runs.isNotEmpty()) {
              val first = pl.runs.first()
              add(first.copy(text = " " + first.text))
              addAll(pl.runs.drop(1))
            } else {
              addAll(pl.runs)
            }
          }
        }
      val alignment = inferAlignment(line, pageWidthPt)
      val rtl = paraLines.any { it.isRtl }

      out.add(
        LayoutBlock.Paragraph(
          text = combinedText,
          runs = combinedRuns,
          alignment = alignment,
          isRtl = rtl,
          x = line.x,
          y = line.y,
        )
      )
      i = j
    }
  }

  private fun inferAlignment(line: ReconstructedLine, pageWidthPt: Float): BlockAlignment {
    if (line.isRtl) return BlockAlignment.RIGHT
    val leftMargin = line.x
    val rightMargin = (pageWidthPt - (line.x + line.width)).coerceAtLeast(0f)
    return when {
      line.width < pageWidthPt * 0.65f && abs(leftMargin - rightMargin) < 20f && leftMargin > pageWidthPt * 0.15f ->
        BlockAlignment.CENTER
      line.width < pageWidthPt * 0.55f && leftMargin > pageWidthPt * 0.42f && rightMargin < 72f ->
        BlockAlignment.RIGHT
      else -> BlockAlignment.LEFT
    }
  }

  internal fun ocrResultToRuns(
    ocr: OcrPageResult,
    pageW: Float,
    pageH: Float,
  ): List<PdfTextRun> {
    if (ocr.lines.isNotEmpty()) {
      return ocr.lines.map { ln ->
        val x = ln.left * pageW
        val y = ln.bottom * pageH
        val w = ((ln.right - ln.left) * pageW).coerceAtLeast(4f)
        val h = ((ln.bottom - ln.top) * pageH).coerceIn(8f, 48f)
        PdfTextRun(
          text = ln.text,
          x = x,
          y = y,
          width = w,
          height = h,
          fontName = "OCR-Sans",
          mappedFontFamily = "Arial",
          fontSizePt = (h * 0.85f).coerceIn(8f, 36f),
          isBold = false,
          isItalic = false,
          isMonospace = false,
        )
      }
    }
    if (ocr.words.isNotEmpty()) {
      return ocr.words.map { w ->
        val x = w.left * pageW
        val y = w.bottom * pageH
        val width = ((w.right - w.left) * pageW).coerceAtLeast(4f)
        val height = ((w.bottom - w.top) * pageH).coerceIn(8f, 48f)
        PdfTextRun(
          text = w.text,
          x = x,
          y = y,
          width = width,
          height = height,
          fontName = "OCR-Sans",
          mappedFontFamily = "Arial",
          fontSizePt = (height * 0.85f).coerceIn(8f, 36f),
          isBold = false,
          isItalic = false,
          isMonospace = false,
        )
      }
    }
    val lines = ocr.fullText.lines().filter { it.isNotBlank() }
    return lines.mapIndexed { idx, txt ->
      PdfTextRun(
        text = txt,
        x = 48f,
        y = 60f + idx * 16f,
        width = (pageW - 96f).coerceAtLeast(100f),
        height = 12f,
        fontName = "OCR-Sans",
        mappedFontFamily = "Arial",
        fontSizePt = 11f,
        isBold = false,
        isItalic = false,
        isMonospace = false,
      )
    }
  }
}
