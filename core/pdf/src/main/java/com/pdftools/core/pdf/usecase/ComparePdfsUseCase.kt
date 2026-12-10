package com.pdftools.core.pdf.usecase

import android.graphics.Bitmap
import android.graphics.Color
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.text.BreakIterator
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

enum class DiffOpKind { EQUAL, ADDED, REMOVED, CHANGED }

@Serializable
data class WordDiffSegment(
  val kind: DiffOpKind,
  val oldText: String = "",
  val newText: String = "",
)

enum class PageMatchStatus { MATCHED, MODIFIED, ADDED, REMOVED }

@Serializable
data class PageComparisonResult(
  val oldPageIndex: Int?, // 0-based, null if page was added in new PDF
  val newPageIndex: Int?, // 0-based, null if page was removed from old PDF
  val status: PageMatchStatus,
  val textSimilarity: Float,
  val addedWords: Int,
  val removedWords: Int,
  val changedSegments: List<WordDiffSegment>,
  val visualChangedPercent: Float = 0f,
  val visualChangedRegions: List<NormalizedRect> = emptyList(),
)

@Serializable
data class PdfComparisonReport(
  val oldFileName: String,
  val newFileName: String,
  val oldPageCount: Int,
  val newPageCount: Int,
  val ignoreWhitespace: Boolean,
  val ignoreCase: Boolean,
  val visualTolerance: Int,
  val matchedPages: Int,
  val modifiedPages: Int,
  val addedPages: Int,
  val removedPages: Int,
  val totalAddedWords: Int,
  val totalRemovedWords: Int,
  val pages: List<PageComparisonResult>,
)

data class VisualDiffBitmapResult(
  val overlayBitmap: Bitmap,
  val changedPercent: Float,
  val changedRegions: List<NormalizedRect>,
)

data class VisualPixelDiffMetrics(
  val overlayPixels: IntArray,
  val changedPercent: Float,
  val changedRegions: List<NormalizedRect>,
)

/**
 * Pure-Kotlin Unicode-aware word diff, text-similarity page matcher, and visual pixel diff engine.
 */
object PdfDiffEngine {

  /**
   * Tokenizes Unicode text into words while keeping Devanagari/Arabic combining marks (`\p{M}`)
   * attached to their base characters and treating CJK ideographs cleanly.
   */
  fun tokenizeUnicodeWords(text: String, ignoreWhitespace: Boolean = true): List<String> {
    val nfc = Normalizer.normalize(text, Normalizer.Form.NFC)
    if (nfc.isEmpty()) return emptyList()
    val tokens = mutableListOf<String>()
    val iter = BreakIterator.getWordInstance(Locale.ROOT)
    iter.setText(nfc)
    var start = iter.first()
    var end = iter.next()
    while (end != BreakIterator.DONE) {
      val slice = nfc.substring(start, end)
      if (slice.isNotBlank()) {
        tokens.add(slice)
      } else if (!ignoreWhitespace && slice.isNotEmpty()) {
        tokens.add(slice)
      }
      start = end
      end = iter.next()
    }
    return tokens
  }

  private fun normalizeToken(token: String, ignoreCase: Boolean): String {
    val nfc = Normalizer.normalize(token, Normalizer.Form.NFC)
    return if (ignoreCase) nfc.lowercase(Locale.ROOT) else nfc
  }

  /**
   * Computes similarity in `[0f..1f]` between two page texts using multiset Dice coefficient.
   */
  fun pageTextSimilarity(oldText: String, newText: String, ignoreCase: Boolean = true): Float {
    val a = tokenizeUnicodeWords(oldText, ignoreWhitespace = true).map { normalizeToken(it, ignoreCase) }
    val b = tokenizeUnicodeWords(newText, ignoreWhitespace = true).map { normalizeToken(it, ignoreCase) }
    if (a.isEmpty() && b.isEmpty()) return 1f
    if (a.isEmpty() || b.isEmpty()) return 0f
    val countsA = HashMap<String, Int>(a.size)
    a.forEach { countsA[it] = (countsA[it] ?: 0) + 1 }
    var overlap = 0
    for (tok in b) {
      val c = countsA[tok] ?: 0
      if (c > 0) {
        overlap++
        countsA[tok] = c - 1
      }
    }
    return (2f * overlap) / (a.size + b.size).toFloat()
  }

  /**
   * Aligns pages between old and new documents using dynamic programming weighted by text
   * similarity so inserted or deleted pages are detected cleanly instead of shifting every index.
   */
  fun matchPagesBySimilarity(
    oldPages: List<String>,
    newPages: List<String>,
    similarityThreshold: Float = 0.25f,
  ): List<Pair<Int?, Int?>> {
    val m = oldPages.size
    val n = newPages.size
    if (m == 0 && n == 0) return emptyList()
    if (m == 0) return (0 until n).map { null to it }
    if (n == 0) return (0 until m).map { it to null }

    // For very large docs (>150 pages), use banded alignment around diagonal for O(N*W) speed
    val sim = Array(m) { i ->
      FloatArray(n) { j ->
        if (m > 150 && n > 150 && abs(i - j) > 25) 0f
        else pageTextSimilarity(oldPages[i], newPages[j])
      }
    }

    val skipPenalty = 0.05f
    val dp = Array(m + 1) { FloatArray(n + 1) }
    val dir = Array(m + 1) { IntArray(n + 1) } // 1 = diag, 2 = up (removed), 3 = left (added)

    for (i in 1..m) {
      dp[i][0] = dp[i - 1][0] - skipPenalty
      dir[i][0] = 2
    }
    for (j in 1..n) {
      dp[0][j] = dp[0][j - 1] - skipPenalty
      dir[0][j] = 3
    }

    for (i in 1..m) {
      for (j in 1..n) {
        val s = sim[i - 1][j - 1]
        val diagScore = if (s >= similarityThreshold) dp[i - 1][j - 1] + s else Float.NEGATIVE_INFINITY
        val upScore = dp[i - 1][j] - skipPenalty
        val leftScore = dp[i][j - 1] - skipPenalty

        if (diagScore >= upScore && diagScore >= leftScore) {
          dp[i][j] = diagScore
          dir[i][j] = 1
        } else if (upScore >= leftScore) {
          dp[i][j] = upScore
          dir[i][j] = 2
        } else {
          dp[i][j] = leftScore
          dir[i][j] = 3
        }
      }
    }

    val pairs = ArrayList<Pair<Int?, Int?>>(max(m, n))
    var i = m
    var j = n
    while (i > 0 || j > 0) {
      when (dir[i][j]) {
        1 -> {
          pairs.add((i - 1) to (j - 1))
          i--; j--
        }
        2 -> {
          pairs.add((i - 1) to null)
          i--
        }
        else -> {
          pairs.add(null to (j - 1))
          j--
        }
      }
    }
    pairs.reverse()
    return pairs
  }

  /**
   * Computes a word-level diff using LCS with grouping of adjacent DELETE+INSERT into CHANGED.
   */
  fun computeWordDiff(
    oldText: String,
    newText: String,
    ignoreWhitespace: Boolean = true,
    ignoreCase: Boolean = false,
  ): List<WordDiffSegment> {
    val oldRaw = tokenizeUnicodeWords(oldText, ignoreWhitespace)
    val newRaw = tokenizeUnicodeWords(newText, ignoreWhitespace)
    if (oldRaw.isEmpty() && newRaw.isEmpty()) return emptyList()
    if (oldRaw.isEmpty()) return listOf(WordDiffSegment(DiffOpKind.ADDED, newText = newRaw.joinToString(" ")))
    if (newRaw.isEmpty()) return listOf(WordDiffSegment(DiffOpKind.REMOVED, oldText = oldRaw.joinToString(" ")))

    val a = oldRaw.map { normalizeToken(it, ignoreCase) }
    val b = newRaw.map { normalizeToken(it, ignoreCase) }

    // Trim common prefix & suffix for fast O(D) diff on long pages
    var prefix = 0
    while (prefix < a.size && prefix < b.size && a[prefix] == b[prefix]) prefix++
    var suffix = 0
    while (
      suffix < (a.size - prefix) &&
      suffix < (b.size - prefix) &&
      a[a.size - 1 - suffix] == b[b.size - 1 - suffix]
    ) {
      suffix++
    }

    val rawOps = mutableListOf<Pair<DiffOpKind, String>>()
    for (k in 0 until prefix) rawOps.add(DiffOpKind.EQUAL to newRaw[k])

    val aMid = a.subList(prefix, a.size - suffix)
    val bMid = b.subList(prefix, b.size - suffix)
    val aMidRaw = oldRaw.subList(prefix, oldRaw.size - suffix)
    val bMidRaw = newRaw.subList(prefix, newRaw.size - suffix)

    if (aMid.isNotEmpty() || bMid.isNotEmpty()) {
      if (aMid.size * bMid.size <= 360_000) {
        val m = aMid.size
        val n = bMid.size
        val lcs = Array(m + 1) { IntArray(n + 1) }
        for (i in m - 1 downTo 0) {
          for (j in n - 1 downTo 0) {
            lcs[i][j] =
              if (aMid[i] == bMid[j]) lcs[i + 1][j + 1] + 1
              else max(lcs[i + 1][j], lcs[i][j + 1])
          }
        }
        var i = 0
        var j = 0
        while (i < m && j < n) {
          when {
            aMid[i] == bMid[j] -> {
              rawOps.add(DiffOpKind.EQUAL to bMidRaw[j])
              i++; j++
            }
            lcs[i + 1][j] >= lcs[i][j + 1] -> {
              rawOps.add(DiffOpKind.REMOVED to aMidRaw[i])
              i++
            }
            else -> {
              rawOps.add(DiffOpKind.ADDED to bMidRaw[j])
              j++
            }
          }
        }
        while (i < m) rawOps.add(DiffOpKind.REMOVED to aMidRaw[i++])
        while (j < n) rawOps.add(DiffOpKind.ADDED to bMidRaw[j++])
      } else {
        // Large mid-section fallback: chunk by removed then added to stay fast and memory-safe
        aMidRaw.forEach { rawOps.add(DiffOpKind.REMOVED to it) }
        bMidRaw.forEach { rawOps.add(DiffOpKind.ADDED to it) }
      }
    }

    for (k in 0 until suffix) {
      rawOps.add(DiffOpKind.EQUAL to newRaw[newRaw.size - suffix + k])
    }

    // Coalesce contiguous ops and merge REMOVED + ADDED into CHANGED
    val segments = mutableListOf<WordDiffSegment>()
    var idx = 0
    while (idx < rawOps.size) {
      val kind = rawOps[idx].first
      val buf = StringBuilder()
      while (idx < rawOps.size && rawOps[idx].first == kind) {
        if (buf.isNotEmpty()) buf.append(' ')
        buf.append(rawOps[idx].second)
        idx++
      }
      when (kind) {
        DiffOpKind.EQUAL -> segments.add(WordDiffSegment(DiffOpKind.EQUAL, oldText = buf.toString(), newText = buf.toString()))
        DiffOpKind.REMOVED -> {
          if (idx < rawOps.size && rawOps[idx].first == DiffOpKind.ADDED) {
            val addBuf = StringBuilder()
            while (idx < rawOps.size && rawOps[idx].first == DiffOpKind.ADDED) {
              if (addBuf.isNotEmpty()) addBuf.append(' ')
              addBuf.append(rawOps[idx].second)
              idx++
            }
            segments.add(WordDiffSegment(DiffOpKind.CHANGED, oldText = buf.toString(), newText = addBuf.toString()))
          } else {
            segments.add(WordDiffSegment(DiffOpKind.REMOVED, oldText = buf.toString()))
          }
        }
        DiffOpKind.ADDED -> segments.add(WordDiffSegment(DiffOpKind.ADDED, newText = buf.toString()))
        DiffOpKind.CHANGED -> segments.add(WordDiffSegment(DiffOpKind.CHANGED, oldText = buf.toString(), newText = buf.toString()))
      }
    }
    return segments
  }

  /**
   * Pure-JVM ARGB pixel diff with configurable tolerance (0..100).
   * Returns an overlay buffer highlighting differences in coral-red, percent of changed pixels,
   * and coarse normalized bounding boxes of changed regions.
   */
  fun computeVisualPixelDiff(
    oldPixels: IntArray,
    newPixels: IntArray,
    width: Int,
    height: Int,
    tolerance0To100: Int,
  ): VisualPixelDiffMetrics {
    val total = (width * height).coerceAtLeast(1)
    val threshold = (tolerance0To100.coerceIn(0, 100) * 2.55f).toInt()
    val overlay = IntArray(total)

    val gridCols = 16
    val gridRows = 20
    val dirtyCells = BooleanArray(gridCols * gridRows)
    var changedCount = 0

    for (y in 0 until height) {
      val rowOff = y * width
      val gy = ((y * gridRows) / height).coerceIn(0, gridRows - 1)
      for (x in 0 until width) {
        val i = rowOff + x
        val p1 = oldPixels[i]
        val p2 = newPixels[i]
        val dr = abs(((p1 shr 16) and 0xFF) - ((p2 shr 16) and 0xFF))
        val dg = abs(((p1 shr 8) and 0xFF) - ((p2 shr 8) and 0xFF))
        val db = abs((p1 and 0xFF) - (p2 and 0xFF))
        val maxDelta = max(dr, max(dg, db))
        if (maxDelta > threshold) {
          changedCount++
          // Vivid coral-red highlight for changed pixels
          overlay[i] = 0xFFE53935.toInt()
          val gx = ((x * gridCols) / width).coerceIn(0, gridCols - 1)
          dirtyCells[gy * gridCols + gx] = true
        } else {
          // Soft desaturated paper tint for unchanged context
          val r = ((((p2 shr 16) and 0xFF) + 255) / 2)
          val g = ((((p2 shr 8) and 0xFF) + 255) / 2)
          val b = (((p2 and 0xFF) + 255) / 2)
          overlay[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
        }
      }
    }

    // Merge contiguous dirty grid cells into normalized region boxes
    val regions = mutableListOf<NormalizedRect>()
    val visited = BooleanArray(dirtyCells.size)
    for (gy in 0 until gridRows) {
      for (gx in 0 until gridCols) {
        val idx = gy * gridCols + gx
        if (!dirtyCells[idx] || visited[idx]) continue
        var minX = gx; var maxX = gx; var minY = gy; var maxY = gy
        val queue = ArrayDeque<Pair<Int, Int>>()
        queue.add(gx to gy)
        visited[idx] = true
        while (queue.isNotEmpty()) {
          val (cx, cy) = queue.removeFirst()
          minX = min(minX, cx); maxX = max(maxX, cx)
          minY = min(minY, cy); maxY = max(maxY, cy)
          for (dy in -1..1) {
            for (dx in -1..1) {
              val nx = cx + dx; val ny = cy + dy
              if (nx in 0 until gridCols && ny in 0 until gridRows) {
                val nIdx = ny * gridCols + nx
                if (dirtyCells[nIdx] && !visited[nIdx]) {
                  visited[nIdx] = true
                  queue.add(nx to ny)
                }
              }
            }
          }
        }
        regions.add(
          NormalizedRect(
            left = minX.toFloat() / gridCols,
            top = minY.toFloat() / gridRows,
            right = (maxX + 1).toFloat() / gridCols,
            bottom = (maxY + 1).toFloat() / gridRows,
          ).clamped()
        )
      }
    }

    val pct = (changedCount.toFloat() / total.toFloat()) * 100f
    return VisualPixelDiffMetrics(overlay, pct, regions)
  }
}

@Singleton
class ComparePdfsUseCase @Inject constructor(
  private val pageRenderer: PdfPageRenderer,
) {

  private val json = Json { prettyPrint = true; encodeDefaults = true }

  suspend fun compareDocuments(
    oldFile: File,
    newFile: File,
    oldDisplayName: String = oldFile.name,
    newDisplayName: String = newFile.name,
    oldPassword: String? = null,
    newPassword: String? = null,
    ignoreWhitespace: Boolean = true,
    ignoreCase: Boolean = false,
    visualTolerance: Int = 12,
    includeVisualScan: Boolean = true,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): PdfComparisonReport =
    withContext(Dispatchers.IO) {
      onProgress(0.05f, "Extracting text from old PDF…")
      val oldTexts = extractAllPageTexts(oldFile, oldPassword, isCancelled)
      onProgress(0.22f, "Extracting text from new PDF…")
      val newTexts = extractAllPageTexts(newFile, newPassword, isCancelled)

      onProgress(0.38f, "Matching pages by content similarity…")
      val aligned = PdfDiffEngine.matchPagesBySimilarity(oldTexts, newTexts)
      val results = ArrayList<PageComparisonResult>(aligned.size)

      var matchedCount = 0
      var modifiedCount = 0
      var addedCount = 0
      var removedCount = 0
      var totalAddedWords = 0
      var totalRemovedWords = 0

      aligned.forEachIndexed { idx, (oldIdx, newIdx) ->
        if (isCancelled()) throw CancellationException("Compare cancelled")
        onProgress(
          0.40f + 0.55f * ((idx + 1).toFloat() / aligned.size.coerceAtLeast(1)),
          "Comparing page pair ${idx + 1} of ${aligned.size}…",
        )
        when {
          oldIdx == null && newIdx != null -> {
            addedCount++
            val words = PdfDiffEngine.tokenizeUnicodeWords(newTexts[newIdx], ignoreWhitespace)
            totalAddedWords += words.size
            results.add(
              PageComparisonResult(
                oldPageIndex = null,
                newPageIndex = newIdx,
                status = PageMatchStatus.ADDED,
                textSimilarity = 0f,
                addedWords = words.size,
                removedWords = 0,
                changedSegments =
                  if (words.isNotEmpty()) listOf(WordDiffSegment(DiffOpKind.ADDED, newText = words.take(40).joinToString(" ")))
                  else emptyList(),
              )
            )
          }
          oldIdx != null && newIdx == null -> {
            removedCount++
            val words = PdfDiffEngine.tokenizeUnicodeWords(oldTexts[oldIdx], ignoreWhitespace)
            totalRemovedWords += words.size
            results.add(
              PageComparisonResult(
                oldPageIndex = oldIdx,
                newPageIndex = null,
                status = PageMatchStatus.REMOVED,
                textSimilarity = 0f,
                addedWords = 0,
                removedWords = words.size,
                changedSegments =
                  if (words.isNotEmpty()) listOf(WordDiffSegment(DiffOpKind.REMOVED, oldText = words.take(40).joinToString(" ")))
                  else emptyList(),
              )
            )
          }
          oldIdx != null && newIdx != null -> {
            val oldText = oldTexts[oldIdx]
            val newText = newTexts[newIdx]
            val sim = PdfDiffEngine.pageTextSimilarity(oldText, newText, ignoreCase)
            val segments = PdfDiffEngine.computeWordDiff(oldText, newText, ignoreWhitespace, ignoreCase)
            val nonEqual = segments.filter { it.kind != DiffOpKind.EQUAL }
            val addW = nonEqual.sumOf {
              if (it.kind == DiffOpKind.ADDED || it.kind == DiffOpKind.CHANGED) it.newText.split(' ').count { w -> w.isNotBlank() } else 0
            }
            val remW = nonEqual.sumOf {
              if (it.kind == DiffOpKind.REMOVED || it.kind == DiffOpKind.CHANGED) it.oldText.split(' ').count { w -> w.isNotBlank() } else 0
            }
            totalAddedWords += addW
            totalRemovedWords += remW

            var visPct = 0f
            var visRegions = emptyList<NormalizedRect>()
            if (includeVisualScan) {
              val vis = computeVisualDiffForPages(oldFile, oldIdx, newFile, newIdx, visualTolerance, widthPx = 420)
              if (vis != null) {
                visPct = vis.changedPercent
                visRegions = vis.changedRegions
                vis.overlayBitmap.recycle()
              }
            }

            val isModified = nonEqual.isNotEmpty() || visPct > 0.25f
            if (isModified) modifiedCount++ else matchedCount++

            results.add(
              PageComparisonResult(
                oldPageIndex = oldIdx,
                newPageIndex = newIdx,
                status = if (isModified) PageMatchStatus.MODIFIED else PageMatchStatus.MATCHED,
                textSimilarity = sim,
                addedWords = addW,
                removedWords = remW,
                changedSegments = nonEqual,
                visualChangedPercent = visPct,
                visualChangedRegions = visRegions,
              )
            )
          }
        }
      }

      onProgress(1f, "Comparison complete")
      PdfComparisonReport(
        oldFileName = oldDisplayName,
        newFileName = newDisplayName,
        oldPageCount = oldTexts.size,
        newPageCount = newTexts.size,
        ignoreWhitespace = ignoreWhitespace,
        ignoreCase = ignoreCase,
        visualTolerance = visualTolerance,
        matchedPages = matchedCount,
        modifiedPages = modifiedCount,
        addedPages = addedCount,
        removedPages = removedCount,
        totalAddedWords = totalAddedWords,
        totalRemovedWords = totalRemovedWords,
        pages = results,
      )
    }

  /**
   * Renders both pages at aligned dimensions (scaling smaller page up to match the larger) and
   * returns a visual diff overlay bitmap + changed percentage + bounding boxes.
   */
  suspend fun computeVisualDiffForPages(
    oldFile: File,
    oldPageIndex: Int,
    newFile: File,
    newPageIndex: Int,
    tolerance0To100: Int,
    widthPx: Int = 720,
  ): VisualDiffBitmapResult? =
    withContext(Dispatchers.IO) {
      val oldBmp = pageRenderer.renderPage(oldFile, oldPageIndex, widthPx) ?: return@withContext null
      val newBmp = pageRenderer.renderPage(newFile, newPageIndex, widthPx) ?: return@withContext null

      val targetW = max(oldBmp.width, newBmp.width).coerceAtLeast(1)
      val targetH = max(oldBmp.height, newBmp.height).coerceAtLeast(1)

      val scaledOld =
        if (oldBmp.width != targetW || oldBmp.height != targetH) {
          Bitmap.createScaledBitmap(oldBmp, targetW, targetH, true)
        } else {
          oldBmp
        }
      val scaledNew =
        if (newBmp.width != targetW || newBmp.height != targetH) {
          Bitmap.createScaledBitmap(newBmp, targetW, targetH, true)
        } else {
          newBmp
        }

      try {
        val oldPixels = IntArray(targetW * targetH)
        val newPixels = IntArray(targetW * targetH)
        scaledOld.getPixels(oldPixels, 0, targetW, 0, 0, targetW, targetH)
        scaledNew.getPixels(newPixels, 0, targetW, 0, 0, targetW, targetH)

        val metrics = PdfDiffEngine.computeVisualPixelDiff(oldPixels, newPixels, targetW, targetH, tolerance0To100)
        val overlay = Bitmap.createBitmap(targetW, targetH, Bitmap.Config.ARGB_8888)
        overlay.setPixels(metrics.overlayPixels, 0, targetW, 0, 0, targetW, targetH)
        VisualDiffBitmapResult(
          overlayBitmap = overlay,
          changedPercent = metrics.changedPercent,
          changedRegions = metrics.changedRegions,
        )
      } finally {
        if (scaledOld !== oldBmp) scaledOld.recycle()
        if (scaledNew !== newBmp) scaledNew.recycle()
      }
    }

  suspend fun exportReportJson(report: PdfComparisonReport, outputFile: File): File =
    withContext(Dispatchers.IO) {
      outputFile.parentFile?.mkdirs()
      outputFile.writeText(json.encodeToString(report), Charsets.UTF_8)
      outputFile
    }

  suspend fun exportReportPdf(report: PdfComparisonReport, outputFile: File): File =
    withContext(Dispatchers.IO) {
      outputFile.parentFile?.mkdirs()
      PDDocument().use { doc ->
        var page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        var cs = PDPageContentStream(doc, page)
        var y = PDRectangle.A4.height - 48f

        fun ensureSpace(needPt: Float) {
          if (y - needPt < 48f) {
            cs.close()
            page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            cs = PDPageContentStream(doc, page)
            y = PDRectangle.A4.height - 48f
          }
        }

        fun drawLine(text: String, font: PDType1Font = PDType1Font.HELVETICA, size: Float = 10f, r: Float = 0.1f, g: Float = 0.1f, b: Float = 0.1f) {
          ensureSpace(size + 6f)
          val clean = PdfDrawingHelpers.sanitizeWinAnsi(text).take(92)
          cs.setNonStrokingColor(r, g, b)
          cs.beginText()
          cs.setFont(font, size)
          cs.newLineAtOffset(42f, y)
          cs.showText(clean)
          cs.endText()
          y -= (size + 5f)
        }

        drawLine("PDF Comparison Report", PDType1Font.HELVETICA_BOLD, 16f, 0.08f, 0.12f, 0.25f)
        drawLine("Old: ${report.oldFileName} (${report.oldPageCount} pages)", PDType1Font.HELVETICA, 10f)
        drawLine("New: ${report.newFileName} (${report.newPageCount} pages)", PDType1Font.HELVETICA, 10f)
        drawLine(
          "Summary: ${report.matchedPages} unchanged, ${report.modifiedPages} modified, " +
            "${report.addedPages} added, ${report.removedPages} removed | " +
            "+${report.totalAddedWords} / -${report.totalRemovedWords} words",
          PDType1Font.HELVETICA_BOLD,
          10f,
        )
        y -= 8f

        for (p in report.pages) {
          val oldLabel = p.oldPageIndex?.let { "Old p.${it + 1}" } ?: "New page"
          val newLabel = p.newPageIndex?.let { "New p.${it + 1}" } ?: "Removed"
          val header =
            "$oldLabel <-> $newLabel [${p.status.name}] | " +
              "Similarity ${(p.textSimilarity * 100).toInt()}% | Visual diff ${String.format(Locale.US, "%.1f", p.visualChangedPercent)}%"
          val (hr, hg, hb) =
            when (p.status) {
              PageMatchStatus.MATCHED -> Triple(0.10f, 0.45f, 0.25f)
              PageMatchStatus.MODIFIED -> Triple(0.75f, 0.40f, 0.05f)
              PageMatchStatus.ADDED -> Triple(0.08f, 0.38f, 0.65f)
              PageMatchStatus.REMOVED -> Triple(0.75f, 0.15f, 0.15f)
            }
          drawLine(header, PDType1Font.HELVETICA_BOLD, 10.5f, hr, hg, hb)

          for (seg in p.changedSegments.take(20)) {
            when (seg.kind) {
              DiffOpKind.ADDED -> drawLine("  + ${seg.newText}", PDType1Font.HELVETICA, 9f, 0.08f, 0.45f, 0.18f)
              DiffOpKind.REMOVED -> drawLine("  - ${seg.oldText}", PDType1Font.HELVETICA, 9f, 0.72f, 0.14f, 0.14f)
              DiffOpKind.CHANGED -> {
                drawLine("  - ${seg.oldText}", PDType1Font.HELVETICA, 9f, 0.72f, 0.14f, 0.14f)
                drawLine("  + ${seg.newText}", PDType1Font.HELVETICA, 9f, 0.08f, 0.45f, 0.18f)
              }
              DiffOpKind.EQUAL -> Unit
            }
          }
          y -= 4f
        }

        cs.close()
        doc.save(outputFile)
      }
      outputFile
    }

  private fun extractAllPageTexts(file: File, password: String?, isCancelled: () -> Boolean): List<String> {
    return PdfBoxLoader.load(file, password).use { doc ->
      val stripper = PDFTextStripper().apply { sortByPosition = true }
      val out = ArrayList<String>(doc.numberOfPages)
      for (i in 1..doc.numberOfPages) {
        if (isCancelled()) throw CancellationException("Cancelled")
        stripper.startPage = i
        stripper.endPage = i
        out.add(Normalizer.normalize(runCatching { stripper.getText(doc) }.getOrDefault(""), Normalizer.Form.NFC))
      }
      out
    }
  }
}
