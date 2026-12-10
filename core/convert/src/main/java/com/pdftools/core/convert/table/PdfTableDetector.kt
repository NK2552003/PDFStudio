package com.pdftools.core.convert.table

import com.pdftools.core.convert.analysis.PdfContentAnalyzer
import com.pdftools.core.convert.analysis.PdfPageAnalysis
import com.pdftools.core.convert.analysis.PdfTextRun
import com.pdftools.core.convert.analysis.VectorPathKind
import com.pdftools.core.pdf.PageRangeParser
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import java.io.File
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

data class DetectedTable(
  val pageNumber: Int,
  val rows: List<List<String>>,
)

enum class TableDetectionMethod {
  LATTICE,
  STREAM,
}

data class DetectedTableCell(
  val row: Int,
  val col: Int,
  val rowSpan: Int = 1,
  val colSpan: Int = 1,
  val text: String = "",
)

data class RichDetectedTable(
  val id: String,
  val pageNumber: Int, // 1-based
  val minX: Float,
  val minY: Float,
  val maxX: Float,
  val maxY: Float,
  val rowCount: Int,
  val colCount: Int,
  val cells: List<DetectedTableCell>,
  val rows: List<List<String>>,
  val method: TableDetectionMethod,
  val confidence: Float, // 0f..1f
) {
  val previewLabel: String
    get() = "Page $pageNumber • ${rowCount}×${colCount} (${method.name.lowercase().replaceFirstChar { it.uppercase() }}, ${(confidence * 100).toInt()}%)"
}

/**
 * Tabula-style PDF table detector supporting BOTH:
 * 1. **Lattice detection**: uses horizontal & vertical ruling lines/rectangles from PDF vector paths,
 *    detecting exact grid boundaries and merged cell row/column spans.
 * 2. **Stream detection**: clusters positioned text runs by Y-baseline and infers aligned column tracks
 *    from consistent X-coordinate whitespace projections when ruling lines are absent.
 *
 * Exposes a confidence score per table and a fast preview helper for the Excel/ODS table selector UI.
 */
object PdfTableDetector {

  private data class WordBox(
    val text: String,
    val xStart: Float,
    val xEnd: Float,
    val y: Float,
  )

  private data class RulingSegment(
    val x1: Float,
    val y1: Float,
    val x2: Float,
    val y2: Float,
  )

  /**
   * Detects rich tables (with cell spans, bounding boxes, method, and confidence) on an analyzed page.
   */
  fun detectRichTables(
    analysis: PdfPageAnalysis,
    pageNumber1Based: Int = analysis.pageIndex + 1,
  ): List<RichDetectedTable> {
    val found = mutableListOf<RichDetectedTable>()

    // 1. Try Lattice detection from ruling lines and cell rectangles
    val latticeTables = detectLatticeTables(analysis, pageNumber1Based)
    found.addAll(latticeTables)

    // 2. Run Stream detection on remaining text runs outside lattice table bounds
    val remainingRuns =
      if (latticeTables.isEmpty()) {
        analysis.textRuns
      } else {
        analysis.textRuns.filter { run ->
          val cx = run.x + run.width * 0.5f
          val cy = run.y
          latticeTables.none { t ->
            cx >= t.minX - 6f && cx <= t.maxX + 6f && cy >= t.minY - 6f && cy <= t.maxY + 6f
          }
        }
      }

    val streamTables = detectStreamTables(remainingRuns, pageNumber1Based, startIndex = found.size)
    found.addAll(streamTables)

    return found.sortedBy { it.minY }
  }

  /**
   * Quick preview scanner used by the Excel/XLSX/ODS options UI so users can include or exclude tables.
   */
  fun previewTablesInFile(
    file: File,
    password: String? = null,
    pageRange: String = "",
    maxPagesToScan: Int = 20,
  ): List<RichDetectedTable> {
    val doc =
      if (!password.isNullOrEmpty()) {
        PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly())
      } else {
        PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
      }
    return doc.use { pd ->
      val indices = PageRangeParser.parseZeroBasedOrThrow(pageRange, pd.numberOfPages).take(maxPagesToScan)
      val prefix = PdfContentAnalyzer.cachePrefixFor(file)
      buildList {
        for (idx in indices) {
          val analysis = PdfContentAnalyzer.analyzePage(pd, idx, extractImages = false, cacheKeyPrefix = prefix)
          addAll(detectRichTables(analysis, idx + 1))
        }
      }
    }
  }

  private fun detectLatticeTables(
    analysis: PdfPageAnalysis,
    pageNumber: Int,
  ): List<RichDetectedTable> {
    val hLines = mutableListOf<RulingSegment>()
    val vLines = mutableListOf<RulingSegment>()

    for (path in analysis.vectorPaths) {
      when (path.kind) {
        VectorPathKind.LINE -> {
          if (path.height <= 2.5f && path.width >= 24f) {
            hLines.add(RulingSegment(path.minX, (path.y1 + path.y2) * 0.5f, path.maxX, (path.y1 + path.y2) * 0.5f))
          } else if (path.width <= 2.5f && path.height >= 12f) {
            vLines.add(RulingSegment((path.x1 + path.x2) * 0.5f, path.minY, (path.x1 + path.x2) * 0.5f, path.maxY))
          }
        }
        VectorPathKind.RECT -> {
          if (path.width >= 18f && path.height >= 10f && path.width < analysis.widthPt * 0.98f) {
            // Decompose rectangle border into 2 horizontal + 2 vertical ruling segments
            hLines.add(RulingSegment(path.minX, path.minY, path.maxX, path.minY))
            hLines.add(RulingSegment(path.minX, path.maxY, path.maxX, path.maxY))
            vLines.add(RulingSegment(path.minX, path.minY, path.minX, path.maxY))
            vLines.add(RulingSegment(path.maxX, path.minY, path.maxX, path.maxY))
          } else if (path.height <= 2.5f && path.width >= 24f) {
            val midY = (path.minY + path.maxY) * 0.5f
            hLines.add(RulingSegment(path.minX, midY, path.maxX, midY))
          } else if (path.width <= 2.5f && path.height >= 12f) {
            val midX = (path.minX + path.maxX) * 0.5f
            vLines.add(RulingSegment(midX, path.minY, midX, path.maxY))
          }
        }
        VectorPathKind.CURVE -> Unit
      }
    }

    if (hLines.size < 3) return emptyList()

    // Cluster unique horizontal Y coordinates & vertical X coordinates
    val ys = clusterCoords(hLines.map { it.y1 }, tol = 4f)
    if (ys.size < 3) return emptyList()

    val minTableX = hLines.minOf { it.x1 }
    val maxTableX = hLines.maxOf { it.x2 }
    val minTableY = ys.first()
    val maxTableY = ys.last()

    // Gather vertical column separators inside the horizontal band; if none, infer from text inside band
    var xs = clusterCoords(
      vLines.filter { it.y1 <= maxTableY + 6f && it.y2 >= minTableY - 6f }.map { it.x1 },
      tol = 5f,
    )

    val runsInBox =
      analysis.textRuns.filter { run ->
        val cx = run.x + run.width * 0.5f
        val cy = run.y - run.height * 0.25f
        cx in (minTableX - 6f)..(maxTableX + 6f) && cy in (minTableY - 6f)..(maxTableY + 6f)
      }
    if (runsInBox.isEmpty()) return emptyList()

    val hasVerticalRulings = xs.size >= 3
    if (!hasVerticalRulings) {
      // Horizontal-only ruled table (common on modern invoices): infer column edges from X clusters
      val anchors = inferColumnAnchorsFromRuns(runsInBox, minGap = 14f)
      if (anchors.size < 2) return emptyList()
      xs = buildList {
        add(minTableX)
        for (k in 1 until anchors.size) {
          add((anchors[k - 1] + anchors[k]) * 0.5f)
        }
        add(maxTableX)
      }
    }

    val rowCount = ys.size - 1
    val colCount = xs.size - 1
    if (rowCount < 2 || colCount < 2) return emptyList()

    // Assign text runs into grid cells
    val gridTexts = Array(rowCount) { Array(colCount) { mutableListOf<PdfTextRun>() } }
    for (run in runsInBox) {
      val cx = run.x + min(run.width * 0.5f, 8f)
      val cy = run.y - run.height * 0.25f
      val r = (0 until rowCount).firstOrNull { cy >= ys[it] - 3f && cy <= ys[it + 1] + 3f } ?: continue
      val c = (0 until colCount).firstOrNull { cx >= xs[it] - 3f && cx <= xs[it + 1] + 3f } ?: continue
      gridTexts[r][c].add(run)
    }

    // Detect merged cells (colSpan / rowSpan) when an internal vertical or horizontal line is missing
    val visited = Array(rowCount) { BooleanArray(colCount) }
    val cells = mutableListOf<DetectedTableCell>()
    val plainRows = MutableList(rowCount) { MutableList(colCount) { "" } }

    for (r in 0 until rowCount) {
      for (c in 0 until colCount) {
        if (visited[r][c]) continue
        var colSpan = 1
        var rowSpan = 1

        if (hasVerticalRulings) {
          while (c + colSpan < colCount) {
            val sepX = xs[c + colSpan]
            val hasDivider = hasVerticalRulingBetween(vLines, sepX, ys[r], ys[r + 1])
            if (!hasDivider && gridTexts[r][c + colSpan].isEmpty()) {
              colSpan++
            } else {
              break
            }
          }
          while (r + rowSpan < rowCount) {
            val sepY = ys[r + rowSpan]
            val hasDivider = hasHorizontalRulingBetween(hLines, sepY, xs[c], xs[c + colSpan])
            if (!hasDivider && (c until c + colSpan).all { gridTexts[r + rowSpan][it].isEmpty() }) {
              rowSpan++
            } else {
              break
            }
          }
        }

        val combinedRuns = mutableListOf<PdfTextRun>()
        for (rr in r until r + rowSpan) {
          for (cc in c until c + colSpan) {
            visited[rr][cc] = true
            combinedRuns.addAll(gridTexts[rr][cc])
          }
        }

        val cellText =
          combinedRuns
            .sortedWith(compareBy<PdfTextRun> { (it.y / 6f).toInt() }.thenBy { it.x })
            .joinToString(" ") { it.text.trim() }
            .replace(Regex("\\s+"), " ")
            .trim()

        plainRows[r][c] = cellText
        cells.add(
          DetectedTableCell(
            row = r,
            col = c,
            rowSpan = rowSpan,
            colSpan = colSpan,
            text = cellText,
          )
        )
      }
    }

    val nonEmptyCells = cells.count { it.text.isNotEmpty() }
    if (nonEmptyCells < 3) return emptyList()

    val fillRatio = nonEmptyCells.toFloat() / max(1, cells.size).toFloat()
    val confidence =
      ((if (hasVerticalRulings) 0.72f else 0.58f) + fillRatio * 0.25f).coerceIn(0.45f, 0.99f)

    return listOf(
      RichDetectedTable(
        id = "p${pageNumber}_t1",
        pageNumber = pageNumber,
        minX = minTableX,
        minY = minTableY,
        maxX = maxTableX,
        maxY = maxTableY,
        rowCount = rowCount,
        colCount = colCount,
        cells = cells,
        rows = plainRows,
        method = TableDetectionMethod.LATTICE,
        confidence = confidence,
      )
    )
  }

  private fun detectStreamTables(
    runs: List<PdfTextRun>,
    pageNumber: Int,
    startIndex: Int,
  ): List<RichDetectedTable> {
    if (runs.size < 4) return emptyList()

    // Group runs into horizontal rows by Y baseline
    val sorted = runs.sortedWith(compareBy<PdfTextRun> { it.y }.thenBy { it.x })
    val yRows = mutableListOf<MutableList<PdfTextRun>>()
    for (run in sorted) {
      if (run.text.isBlank()) continue
      val existing = yRows.lastOrNull { abs(it.first().y - run.y) <= max(3.5f, run.fontSizePt * 0.4f) }
      if (existing != null) existing.add(run) else yRows.add(mutableListOf(run))
    }

    // Split each row into cell chunks separated by >= 14pt horizontal gap
    val rowChunks =
      yRows.map { bucket ->
        val ordered = bucket.sortedBy { it.x }
        val chunks = mutableListOf<WordBox>()
        var textBuf = StringBuilder()
        var startX = ordered.first().x
        var endX = startX + ordered.first().width
        val y = ordered.first().y

        for (run in ordered) {
          val gap = run.x - endX
          if (textBuf.isNotEmpty() && gap >= 14f) {
            chunks.add(WordBox(textBuf.toString().trim(), startX, endX, y))
            textBuf = StringBuilder()
            startX = run.x
          } else if (textBuf.isNotEmpty() && gap >= 2.5f) {
            textBuf.append(' ')
          }
          textBuf.append(run.text.trim())
          endX = max(endX, run.x + run.width)
        }
        if (textBuf.isNotEmpty()) {
          chunks.add(WordBox(textBuf.toString().trim(), startX, endX, y))
        }
        chunks
      }.filter { it.isNotEmpty() }

    // Find contiguous bands of rows that have >= 2 columns aligned
    val results = mutableListOf<RichDetectedTable>()
    var idx = 0
    while (idx < rowChunks.size) {
      if (rowChunks[idx].size < 2) {
        idx++
        continue
      }
      val band = mutableListOf<List<WordBox>>()
      var j = idx
      while (j < rowChunks.size && rowChunks[j].size >= 2) {
        if (band.isNotEmpty()) {
          val gapY = rowChunks[j].first().y - band.last().first().y
          if (gapY > 36f) break
        }
        band.add(rowChunks[j])
        j++
      }

      if (band.size >= 2) {
        val anchors = mutableListOf<Float>()
        band.flatten().sortedBy { it.xStart }.forEach { box ->
          val match = anchors.indexOfFirst { abs(it - box.xStart) <= 18f }
          if (match == -1) anchors.add(box.xStart)
        }
        anchors.sort()

        if (anchors.size >= 2) {
          val rows =
            band.map { chunks ->
              val row = MutableList(anchors.size) { "" }
              for (ch in chunks) {
                val c = anchors.indices.minByOrNull { abs(anchors[it] - ch.xStart) } ?: 0
                row[c] = if (row[c].isEmpty()) ch.text else "${row[c]} ${ch.text}"
              }
              row
            }

          // Reject two-column prose articles disguised as tables (multi-word prose sentences with no tabular numbers/values)
          val nonEmptyTexts = rows.flatten().filter { it.isNotEmpty() }
          val avgCellLen = nonEmptyTexts.map { it.length }.average()
          val avgWordCount = nonEmptyTexts.map { it.split(Regex("\\s+")).size }.average()
          val hasTabularValues = nonEmptyTexts.any { txt ->
            txt.any { it.isDigit() } && txt.length <= 24
          }
          val isLikelyProseColumns =
            anchors.size == 2 &&
              band.size >= 3 &&
              (avgCellLen > 45.0 || (!hasTabularValues && avgCellLen >= 24.0 && avgWordCount >= 3.5))

          if (!isLikelyProseColumns) {
            val cells =
              buildList {
                rows.forEachIndexed { rIdx, r ->
                  r.forEachIndexed { cIdx, txt ->
                    add(DetectedTableCell(row = rIdx, col = cIdx, text = txt))
                  }
                }
              }
            val nonEmpty = cells.count { it.text.isNotEmpty() }
            val fillRatio = nonEmpty.toFloat() / max(1, cells.size).toFloat()
            val alignmentConsistency =
              band.count { it.size == anchors.size }.toFloat() / band.size.toFloat()
            val confidence = (0.45f + fillRatio * 0.25f + alignmentConsistency * 0.25f).coerceIn(0.4f, 0.92f)

            val allBoxes = band.flatten()
            results.add(
              RichDetectedTable(
                id = "p${pageNumber}_t${startIndex + results.size + 1}",
                pageNumber = pageNumber,
                minX = allBoxes.minOf { it.xStart },
                minY = allBoxes.minOf { it.y } - 12f,
                maxX = allBoxes.maxOf { it.xEnd },
                maxY = allBoxes.maxOf { it.y } + 4f,
                rowCount = rows.size,
                colCount = anchors.size,
                cells = cells,
                rows = rows,
                method = TableDetectionMethod.STREAM,
                confidence = confidence,
              )
            )
          }
        }
      }
      idx = max(idx + 1, j)
    }

    return results
  }

  private fun hasVerticalRulingBetween(
    vLines: List<RulingSegment>,
    x: Float,
    yTop: Float,
    yBottom: Float,
  ): Boolean {
    val segH = (yBottom - yTop).coerceAtLeast(1f)
    return vLines.any { ln ->
      abs(ln.x1 - x) <= 5f &&
        (min(ln.y2, yBottom) - max(ln.y1, yTop)) >= segH * 0.45f
    }
  }

  private fun hasHorizontalRulingBetween(
    hLines: List<RulingSegment>,
    y: Float,
    xLeft: Float,
    xRight: Float,
  ): Boolean {
    val segW = (xRight - xLeft).coerceAtLeast(1f)
    return hLines.any { ln ->
      abs(ln.y1 - y) <= 5f &&
        (min(ln.x2, xRight) - max(ln.x1, xLeft)) >= segW * 0.45f
    }
  }

  private fun clusterCoords(values: List<Float>, tol: Float): List<Float> {
    if (values.isEmpty()) return emptyList()
    val sorted = values.sorted()
    val out = mutableListOf<Float>()
    for (v in sorted) {
      if (out.isEmpty() || abs(v - out.last()) > tol) {
        out.add(v)
      }
    }
    return out
  }

  private fun inferColumnAnchorsFromRuns(runs: List<PdfTextRun>, minGap: Float): List<Float> {
    val anchors = mutableListOf<Float>()
    runs.sortedBy { it.x }.forEach { r ->
      if (anchors.none { abs(it - r.x) <= minGap }) anchors.add(r.x)
    }
    return anchors.sorted()
  }

  /**
   * Backwards-compatible Phase 1.5 API preserved for existing smoke tests.
   */
  fun detectTables(
    document: PDDocument,
    rowYTolerancePt: Float = 3.5f,
    wordGapPt: Float = 4.0f,
    columnGapPt: Float = 14.0f,
  ): List<DetectedTable> {
    val results = mutableListOf<DetectedTable>()
    val totalPages = document.numberOfPages

    for (page in 1..totalPages) {
      val positions = mutableListOf<TextPosition>()
      val stripper = object : PDFTextStripper() {
        override fun writeString(string: String?, textPositions: MutableList<TextPosition>?) {
          if (textPositions != null) {
            positions.addAll(textPositions)
          }
        }
      }
      stripper.startPage = page
      stripper.endPage = page
      stripper.sortByPosition = true
      stripper.getText(document)

      val tableRows = clusterIntoTableRows(positions, rowYTolerancePt, wordGapPt, columnGapPt)
      if (tableRows.isNotEmpty()) {
        results.add(DetectedTable(pageNumber = page, rows = tableRows))
      }
    }
    return results
  }

  private fun clusterIntoTableRows(
    positions: List<TextPosition>,
    rowYTolerancePt: Float,
    wordGapPt: Float,
    columnGapPt: Float,
  ): List<List<String>> {
    if (positions.isEmpty()) return emptyList()

    val sorted = positions.sortedWith(compareBy<TextPosition> { it.yDirAdj }.thenBy { it.xDirAdj })
    val lineBuckets = mutableListOf<MutableList<TextPosition>>()
    for (pos in sorted) {
      val ch = pos.unicode ?: continue
      if (ch.isBlank()) continue
      val existing = lineBuckets.lastOrNull { bucket ->
        abs(bucket.first().yDirAdj - pos.yDirAdj) <= rowYTolerancePt
      }
      if (existing != null) existing.add(pos) else lineBuckets.add(mutableListOf(pos))
    }

    val rowChunks = lineBuckets.map { bucket ->
      val ordered = bucket.sortedBy { it.xDirAdj }
      val chunks = mutableListOf<WordBox>()
      var currentText = StringBuilder()
      var startX = ordered.first().xDirAdj
      var endX = startX + ordered.first().widthDirAdj
      val y = ordered.first().yDirAdj

      for (tp in ordered) {
        val gap = tp.xDirAdj - endX
        if (currentText.isNotEmpty() && gap >= columnGapPt) {
          chunks.add(WordBox(currentText.toString().trim(), startX, endX, y))
          currentText = StringBuilder()
          startX = tp.xDirAdj
        } else if (currentText.isNotEmpty() && gap >= wordGapPt) {
          currentText.append(' ')
        }
        currentText.append(tp.unicode)
        endX = maxOf(endX, tp.xDirAdj + tp.widthDirAdj)
      }
      if (currentText.isNotEmpty()) {
        chunks.add(WordBox(currentText.toString().trim(), startX, endX, y))
      }
      chunks
    }.filter { it.isNotEmpty() }

    if (rowChunks.isEmpty()) return emptyList()

    val columnAnchors = mutableListOf<Float>()
    rowChunks.flatten().sortedBy { it.xStart }.forEach { box ->
      val matchIdx = columnAnchors.indexOfFirst { anchor -> abs(anchor - box.xStart) <= columnGapPt }
      if (matchIdx == -1) columnAnchors.add(box.xStart)
    }
    columnAnchors.sort()

    return rowChunks.map { chunks ->
      val row = MutableList(columnAnchors.size) { "" }
      for (chunk in chunks) {
        val colIdx =
          columnAnchors.indices.minByOrNull { idx -> abs(columnAnchors[idx] - chunk.xStart) } ?: 0
        row[colIdx] = if (row[colIdx].isEmpty()) chunk.text else "${row[colIdx]} ${chunk.text}"
      }
      row
    }
  }
}
