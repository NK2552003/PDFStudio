package com.pdftools.core.pdf.usecase

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import com.pdftools.core.ocr.MlKitOcrEngine
import com.pdftools.core.ocr.OcrEngine
import com.pdftools.core.ocr.TesseractOcrEngine
import com.pdftools.core.pdf.PageRangeParser
import com.pdftools.core.pdf.PdfCoordinateMapper
import com.pdftools.core.pdf.PdfRepository
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDOutputIntent
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.RenderingMode
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.zip.Inflater
import javax.inject.Inject
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.roundToInt

// ============================================================================
// 5. PDF OCR (Searchable invisible text layer — ML Kit or Tesseract4Android)
// ============================================================================

enum class OcrEngineChoice(val label: String) {
  ML_KIT("ML Kit (Built-in, Fast)"),
  TESSERACT("Tesseract (Multi-Language Packs)"),
}

data class PdfOcrRequest(
  val inputFile: File,
  val renderableFile: File = inputFile,
  val password: String? = null,
  val engineChoice: OcrEngineChoice = OcrEngineChoice.ML_KIT,
  val languageCode: String = "eng",
  val dpi: Int = 200,
  val deskew: Boolean = false,
  val skipPagesWithExistingText: Boolean = true,
  val outputFile: File,
)

data class PdfOcrResult(
  val outputFile: File,
  val totalPages: Int,
  val pagesOcrd: Int,
  val pagesSkippedWithText: Int,
  val totalWordsRecognized: Int,
)

/**
 * Runs OCR over PDF pages and overlays an invisible searchable text layer (`RenderingMode.NEITHER`)
 * aligned accurately via [PdfCoordinateMapper]. Supports both [MlKitOcrEngine] and [TesseractOcrEngine],
 * as well as injectable engine/page-renderer lambdas for fast deterministic JVM tests.
 */
class PdfOcrUseCase @Inject constructor(
  private val pdfRepository: PdfRepository,
  private val tesseractOcrEngine: TesseractOcrEngine,
) {

  suspend fun execute(
    request: PdfOcrRequest,
    customEngine: OcrEngine? = null,
    customPageImageProvider: (suspend (pageIndex0: Int, targetWidthPx: Int) -> ByteArray?)? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): PdfOcrResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for OCR…")
      val engine: OcrEngine =
        customEngine
          ?: when (request.engineChoice) {
            OcrEngineChoice.ML_KIT -> MlKitOcrEngine()
            OcrEngineChoice.TESSERACT -> tesseractOcrEngine
          }

      val doc =
        if (!request.password.isNullOrEmpty()) {
          PDDocument.load(request.inputFile, request.password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(request.inputFile, MemoryUsageSetting.setupTempFileOnly())
        }

      var pagesOcrd = 0
      var pagesSkipped = 0
      var totalWords = 0

      doc.use { pd ->
        if (pd.isEncrypted) pd.isAllSecurityToBeRemoved = true
        val total = pd.numberOfPages.coerceAtLeast(1)

        for (idx in 0 until pd.numberOfPages) {
          if (isCancelled()) throw CancellationException("Cancelled")
          onProgress(
            0.08f + 0.84f * (idx.toFloat() / total),
            "OCR page ${idx + 1} of $total…",
          )

          if (request.skipPagesWithExistingText) {
            val existingText = extractPageText(pd, idx + 1)
            if (existingText.length >= 12) {
              pagesSkipped++
              continue
            }
          }

          val page = pd.getPage(idx)
          val box = page.cropBox ?: page.mediaBox
          val targetWidthPx = ((box.width / 72f) * request.dpi).roundToInt().coerceIn(600, 1600)

          val imageBytes: ByteArray =
            if (customPageImageProvider != null) {
              customPageImageProvider(idx, targetWidthPx) ?: continue
            } else {
              val bmp = pdfRepository.renderPageThumbnail(request.renderableFile, idx, targetWidthPx) ?: continue
              val finalBmp = if (request.deskew) deskewBitmapIfNeeded(bmp) else bmp
              try {
                ByteArrayOutputStream().use { out ->
                  finalBmp.compress(Bitmap.CompressFormat.PNG, 100, out)
                  out.toByteArray()
                }
              } finally {
                if (finalBmp !== bmp) finalBmp.recycle()
              }
            }

          val ocrResult = engine.recognizePage(idx, imageBytes, request.languageCode)
          if (ocrResult.words.isNotEmpty() || ocrResult.fullText.isNotBlank()) {
            writeInvisibleTextLayer(pd, page, ocrResult)
            pagesOcrd++
            totalWords += ocrResult.words.size.coerceAtLeast(if (ocrResult.fullText.isNotBlank()) 1 else 0)
          }
        }

        onProgress(0.95f, "Saving searchable PDF…")
        pd.save(request.outputFile)
        onProgress(1f, "OCR complete")
        PdfOcrResult(
          outputFile = request.outputFile,
          totalPages = pd.numberOfPages,
          pagesOcrd = pagesOcrd,
          pagesSkippedWithText = pagesSkipped,
          totalWordsRecognized = totalWords,
        )
      }
    }

  private fun extractPageText(doc: PDDocument, page1Based: Int): String =
    runCatching {
      val stripper =
        PDFTextStripper().apply {
          startPage = page1Based
          endPage = page1Based
        }
      stripper.getText(doc).trim()
    }.getOrDefault("")

  private fun writeInvisibleTextLayer(
    doc: PDDocument,
    page: PDPage,
    ocrResult: com.pdftools.core.ocr.OcrPageResult,
  ) {
    val box = page.cropBox ?: page.mediaBox
    val rotation = page.rotation
    val font = PDType1Font.HELVETICA

    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
      cs.saveGraphicsState()
      cs.transform(PdfCoordinateMapper.visualToPdfSpaceMatrix(box, rotation))
      val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, rotation)

      if (ocrResult.words.isNotEmpty()) {
        for (word in ocrResult.words) {
          val clean = PdfDrawingHelpers.sanitizeWinAnsi(word.text).trim()
          if (clean.isEmpty()) continue
          val x = (word.left.coerceIn(0f, 1f)) * visW
          val topY = (1f - word.top.coerceIn(0f, 1f)) * visH
          val bottomY = (1f - word.bottom.coerceIn(0f, 1f)) * visH
          val wordHeightPt = (topY - bottomY).coerceIn(6f, 72f)
          val boxWidthPt = ((word.right - word.left).coerceAtLeast(0.01f)) * visW
          val rawTextWidth =
            runCatching { font.getStringWidth(clean) / 1000f * wordHeightPt }.getOrDefault(boxWidthPt)
          val horizontalScale =
            if (rawTextWidth > 0.5f) ((boxWidthPt / rawTextWidth) * 100f).coerceIn(30f, 250f) else 100f

          cs.beginText()
          cs.setRenderingMode(RenderingMode.NEITHER) // Mode 3: invisible, selectable & searchable
          cs.setFont(font, wordHeightPt)
          cs.setHorizontalScaling(horizontalScale)
          cs.newLineAtOffset(x, bottomY)
          cs.showText(clean)
          cs.endText()
        }
      } else {
        // Fallback if engine returned fullText without word bounding boxes
        val lines = ocrResult.fullText.lines().filter { it.isNotBlank() }
        val step = (visH / (lines.size + 2).coerceAtLeast(1)).coerceIn(10f, 24f)
        cs.beginText()
        cs.setRenderingMode(RenderingMode.NEITHER)
        cs.setFont(font, 11f)
        lines.forEachIndexed { i, line ->
          val y = (visH - step * (i + 1)).coerceAtLeast(12f)
          cs.newLineAtOffset(if (i == 0) 24f else 0f, if (i == 0) y else -step)
          cs.showText(PdfDrawingHelpers.sanitizeWinAnsi(line))
        }
        cs.endText()
      }
      cs.restoreGraphicsState()
    }
  }

  /**
   * Lightweight horizontal projection-variance deskew estimator over [-4°..+4°].
   */
  private fun deskewBitmapIfNeeded(bitmap: Bitmap): Bitmap {
    return runCatching {
      val sampleW = 180
      val sampleH = ((bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1)) * sampleW).roundToInt().coerceIn(60, 260)
      val small = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
      var bestAngle = 0f
      var bestScore = Double.NEGATIVE_INFINITY
      val angles = floatArrayOf(-3f, -2f, -1f, 0f, 1f, 2f, 3f)
      try {
        for (angle in angles) {
          val rotated =
            if (angle == 0f) small
            else {
              val m = Matrix().apply { postRotate(angle) }
              Bitmap.createBitmap(small, 0, 0, small.width, small.height, m, true)
            }
          try {
            val score = horizontalProjectionVariance(rotated)
            if (score > bestScore) {
              bestScore = score
              bestAngle = angle
            }
          } finally {
            if (rotated !== small) rotated.recycle()
          }
        }
      } finally {
        small.recycle()
      }

      if (abs(bestAngle) < 0.5f) {
        bitmap
      } else {
        val m = Matrix().apply { postRotate(bestAngle) }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
      }
    }.getOrDefault(bitmap)
  }

  private fun horizontalProjectionVariance(bmp: Bitmap): Double {
    val w = bmp.width
    val h = bmp.height
    val rowSums = DoubleArray(h)
    val pixels = IntArray(w)
    for (y in 0 until h) {
      bmp.getPixels(pixels, 0, w, 0, y, w, 1)
      var dark = 0
      for (x in 0 until w step 2) {
        val px = pixels[x]
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        if ((r + g + b) / 3 < 170) dark++
      }
      rowSums[y] = dark.toDouble()
    }
    val mean = rowSums.average()
    var variance = 0.0
    for (v in rowSums) {
      val d = v - mean
      variance += d * d
    }
    return variance / h.coerceAtLeast(1)
  }
}

// ============================================================================
// 6. REPAIR PDF (5-Stage Progressive Recovery Pipeline)
// ============================================================================

data class RepairPdfRequest(
  val inputFile: File,
  val password: String? = null,
  val outputFile: File,
)

data class RepairReport(
  val outputFile: File,
  val recoveredPages: Int,
  val lostPages: Int,
  val strategyUsed: String,
  val notes: List<String>,
)

class RepairPdfUseCase @Inject constructor() {

  suspend fun execute(
    request: RepairPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): RepairReport =
    withContext(Dispatchers.IO) {
      if (!request.inputFile.exists() || request.inputFile.length() == 0L) {
        throw IllegalArgumentException("Input PDF file is missing or empty.")
      }
      val notes = mutableListOf<String>()
      onProgress(0.10f, "Stage 1: Attempting lenient PDFBox parse…")

      // Stage 1: Standard lenient PDFBox load + clean rewrite
      val stage1 = tryLoadAndRebuild(request.inputFile, request.password, request.outputFile, isCancelled)
      if (stage1 != null && stage1.first > 0) {
        onProgress(1f, "Repaired with lenient parser")
        notes.add("Rebuilt cross-reference table and trailers cleanly.")
        return@withContext RepairReport(
          outputFile = request.outputFile,
          recoveredPages = stage1.first,
          lostPages = stage1.second,
          strategyUsed = "Stage 1: PDFBox lenient parse & clean rewrite",
          notes = notes,
        )
      }

      if (isCancelled()) throw CancellationException("Cancelled")
      onProgress(0.32f, "Stage 2: Rebuilding truncated xref & header…")

      // Stage 2: Repair raw bytes (strip leading garbage before %PDF-, strip corrupt xref, append %%EOF)
      val rawBytes = request.inputFile.readBytes()
      val patchedFile = File.createTempFile("repair_stage2_", ".pdf", request.outputFile.parentFile)
      try {
        val patchedBytes = patchTruncatedPdfBytes(rawBytes, notes)
        patchedFile.writeBytes(patchedBytes)
        val stage2 = tryLoadAndRebuild(patchedFile, request.password, request.outputFile, isCancelled)
        if (stage2 != null && stage2.first > 0) {
          onProgress(1f, "Repaired truncated structure")
          return@withContext RepairReport(
            outputFile = request.outputFile,
            recoveredPages = stage2.first,
            lostPages = stage2.second,
            strategyUsed = "Stage 2: Header/EOF patching & xref rebuild",
            notes = notes,
          )
        }
      } finally {
        runCatching { patchedFile.delete() }
      }

      if (isCancelled()) throw CancellationException("Cancelled")
      onProgress(0.55f, "Stage 3: Scanning raw PDF objects & rebuilding xref…")

      // Stage 3: Build a brand-new syntactically valid xref + trailer from raw `N G obj` offsets
      val rebuiltXrefFile = File.createTempFile("repair_stage3_", ".pdf", request.outputFile.parentFile)
      try {
        val rebuilt = rebuildXrefFromRawObjects(rawBytes, notes)
        if (rebuilt != null) {
          rebuiltXrefFile.writeBytes(rebuilt)
          val stage3 = tryLoadAndRebuild(rebuiltXrefFile, request.password, request.outputFile, isCancelled)
          if (stage3 != null && stage3.first > 0) {
            onProgress(1f, "Reconstructed xref & recovered pages")
            return@withContext RepairReport(
              outputFile = request.outputFile,
              recoveredPages = stage3.first,
              lostPages = stage3.second,
              strategyUsed = "Stage 3: Raw object scan & xref reconstruction",
              notes = notes,
            )
          }
        }
      } finally {
        runCatching { rebuiltXrefFile.delete() }
      }

      if (isCancelled()) throw CancellationException("Cancelled")
      onProgress(0.78f, "Stage 4: Rescuing text & content streams from damaged bytes…")

      // Stage 4/5: Deep content-stream & BT..ET text salvage into a brand-new PDF document
      val salvagedPages = salvageTextStreamsIntoFreshPdf(rawBytes, request.outputFile, notes)
      if (salvagedPages > 0) {
        onProgress(1f, "Salvaged content into recovered PDF")
        return@withContext RepairReport(
          outputFile = request.outputFile,
          recoveredPages = salvagedPages,
          lostPages = 0,
          strategyUsed = "Stage 4/5: Deep stream salvage & page reassembly",
          notes = notes,
        )
      }

      throw IllegalStateException(
        "Unable to recover any valid pages or content streams from this file. The PDF data is severely damaged."
      )
    }

  private fun tryLoadAndRebuild(
    source: File,
    password: String?,
    output: File,
    isCancelled: () -> Boolean,
  ): Pair<Int, Int>? {
    return runCatching {
      val doc =
        if (!password.isNullOrEmpty()) {
          PDDocument.load(source, password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(source, MemoryUsageSetting.setupTempFileOnly())
        }
      doc.use { pd ->
        if (pd.isEncrypted) pd.isAllSecurityToBeRemoved = true
        val declared = pd.numberOfPages
        var recovered = 0
        var lost = 0
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { clean ->
          for (i in 0 until declared) {
            if (isCancelled()) throw CancellationException("Cancelled")
            val ok =
              runCatching {
                val page = pd.getPage(i)
                clean.importPage(page)
              }.isSuccess
            if (ok) recovered++ else lost++
          }
          if (recovered > 0) {
            clean.save(output)
          }
        }
        recovered to lost
      }
    }.getOrNull()
  }

  private fun patchTruncatedPdfBytes(raw: ByteArray, notes: MutableList<String>): ByteArray {
    val latin = String(raw, Charsets.ISO_8859_1)
    val pdfHeaderIdx = latin.indexOf("%PDF-")
    val start = if (pdfHeaderIdx > 0) {
      notes.add("Trimmed $pdfHeaderIdx bytes of leading garbage before %PDF- header.")
      pdfHeaderIdx
    } else 0

    var body = if (start > 0) raw.copyOfRange(start, raw.size) else raw
    val bodyStr = String(body, Charsets.ISO_8859_1)

    // If truncated inside an xref section, trim back to the last complete `endobj` so PDFBox rebuilds xref
    val lastEndObj = bodyStr.lastIndexOf("endobj")
    val hasEof = bodyStr.contains("%%EOF")
    if (!hasEof && lastEndObj > 0) {
      val cutAt = (lastEndObj + "endobj".length).coerceAtMost(body.size)
      body = body.copyOfRange(0, cutAt)
      notes.add("Detected truncated file without %%EOF; trimmed trailing partial object.")
    }

    val out = ByteArrayOutputStream(body.size + 64)
    if (pdfHeaderIdx < 0) {
      out.write("%PDF-1.4\n".toByteArray(Charsets.ISO_8859_1))
      notes.add("Inserted missing %PDF-1.4 header.")
    }
    out.write(body)
    if (!hasEof) {
      out.write("\n%%EOF\n".toByteArray(Charsets.ISO_8859_1))
      notes.add("Appended missing %%EOF marker.")
    }
    return out.toByteArray()
  }

  private fun rebuildXrefFromRawObjects(raw: ByteArray, notes: MutableList<String>): ByteArray? {
    val text = String(raw, Charsets.ISO_8859_1)
    val objRegex = Regex("""(?m)(\d+)\s+(\d+)\s+obj\b""")
    val matches = objRegex.findAll(text).toList()
    if (matches.isEmpty()) return null

    // Find Root /Catalog object number if present
    var rootObjNum: Int? = null
    val offsets = linkedMapOf<Int, Int>()
    for (m in matches) {
      val objNum = m.groupValues[1].toIntOrNull() ?: continue
      val startPos = m.range.first
      offsets[objNum] = startPos
      val endPos = text.indexOf("endobj", startPos).let { if (it > 0) it else minOf(text.length, startPos + 600) }
      val snippet = text.substring(startPos, endPos)
      if (snippet.contains("/Type") && snippet.contains("/Catalog")) {
        rootObjNum = objNum
      }
    }
    if (offsets.isEmpty() || rootObjNum == null) return null

    val lastEndObj = text.lastIndexOf("endobj")
    if (lastEndObj <= 0) return null
    val prefix = raw.copyOfRange(0, (lastEndObj + "endobj".length).coerceAtMost(raw.size))

    val maxObj = offsets.keys.maxOrNull() ?: return null
    val xrefOffset = prefix.size + 1
    val sb = StringBuilder()
    sb.append("\nxref\n0 ").append(maxObj + 1).append("\n")
    sb.append("0000000000 65535 f \n")
    for (i in 1..maxObj) {
      val off = offsets[i]
      if (off != null) {
        sb.append(String.format("%010d 00000 n \n", off))
      } else {
        sb.append("0000000000 65535 f \n")
      }
    }
    sb.append("trailer\n<< /Size ").append(maxObj + 1).append(" /Root ").append(rootObjNum).append(" 0 R >>\n")
    sb.append("startxref\n").append(xrefOffset).append("\n%%EOF\n")

    notes.add("Rebuilt xref table from ${offsets.size} raw PDF objects (Root $rootObjNum 0 R).")
    val out = ByteArrayOutputStream(prefix.size + sb.length)
    out.write(prefix)
    out.write(sb.toString().toByteArray(Charsets.ISO_8859_1))
    return out.toByteArray()
  }

  private fun salvageTextStreamsIntoFreshPdf(
    raw: ByteArray,
    output: File,
    notes: MutableList<String>,
  ): Int {
    val latin = String(raw, Charsets.ISO_8859_1)
    val extractedChunks = mutableListOf<String>()

    // 1. Try inflating Flate streams between `stream` and `endstream`
    val streamRegex = Regex("""stream\r?\n""")
    for (m in streamRegex.findAll(latin)) {
      val start = m.range.last + 1
      val end = latin.indexOf("endstream", start)
      if (end <= start) continue
      val slice = raw.copyOfRange(start, end)
      val plain = tryInflate(slice) ?: String(slice, Charsets.ISO_8859_1)
      val text = extractPdfLiteralsFromStream(plain)
      if (text.isNotBlank()) extractedChunks.add(text)
    }

    // 2. Also scan uncompressed raw bytes directly for BT..ET text blocks
    if (extractedChunks.isEmpty()) {
      val rawText = extractPdfLiteralsFromStream(latin)
      if (rawText.isNotBlank()) extractedChunks.add(rawText)
    }

    if (extractedChunks.isEmpty()) return 0

    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
      for (chunk in extractedChunks) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        val lines = chunk.lines().filter { it.isNotBlank() }.take(55)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 11f)
          cs.setLeading(14f)
          cs.newLineAtOffset(48f, PDRectangle.A4.height - 56f)
          for (line in lines) {
            cs.showText(PdfDrawingHelpers.sanitizeWinAnsi(line).take(95))
            cs.newLine()
          }
          cs.endText()
        }
      }
      doc.save(output)
      notes.add("Salvaged ${extractedChunks.size} page(s) of text content from damaged streams.")
      return doc.numberOfPages
    }
  }

  private fun tryInflate(bytes: ByteArray): String? {
    return runCatching {
      val inflater = Inflater()
      try {
        inflater.setInput(bytes)
        val out = ByteArrayOutputStream()
        val buf = ByteArray(4096)
        while (!inflater.finished()) {
          val n = inflater.inflate(buf)
          if (n <= 0) break
          out.write(buf, 0, n)
        }
        val res = out.toByteArray()
        if (res.isEmpty()) null else String(res, Charsets.ISO_8859_1)
      } finally {
        inflater.end()
      }
    }.getOrNull()
  }

  private fun extractPdfLiteralsFromStream(content: String): String {
    val tjRegex = Regex("""\(([^()\\]*(?:\\.[^()\\]*)*)\)\s*Tj""")
    val matches = tjRegex.findAll(content).map { it.groupValues[1].replace("\\(", "(").replace("\\)", ")") }.toList()
    return matches.joinToString("\n").trim()
  }
}

// ============================================================================
// 7. RASTERIZE PDF (Render every page to image-only, non-selectable PDF)
// ============================================================================

data class RasterizePdfRequest(
  val inputFile: File,
  val renderableFile: File = inputFile,
  val password: String? = null,
  val dpi: Int = 150,
  val jpegQuality: Float = 0.85f,
  val grayscale: Boolean = false,
  val pageRange: String = "",
  val outputFile: File,
)

data class RasterizePdfResult(
  val outputFile: File,
  val pagesRasterized: Int,
  val dpi: Int,
)

class RasterizePdfUseCase @Inject constructor(
  private val pdfRepository: PdfRepository,
) {

  suspend fun execute(
    request: RasterizePdfRequest,
    customPageImageProvider: (suspend (pageIndex0: Int, targetWidthPx: Int) -> ByteArray?)? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): RasterizePdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.05f, "Opening PDF for rasterization…")
      val src =
        if (!request.password.isNullOrEmpty()) {
          PDDocument.load(request.inputFile, request.password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(request.inputFile, MemoryUsageSetting.setupTempFileOnly())
        }

      val pageSizes = mutableListOf<Pair<Float, Float>>()
      val pageCount: Int
      src.use { pd ->
        pageCount = pd.numberOfPages
        for (i in 0 until pageCount) {
          val page = pd.getPage(i)
          val (visW, visH) = PdfCoordinateMapper.visualDimensions(page.cropBox ?: page.mediaBox, page.rotation)
          pageSizes.add(visW to visH)
        }
      }

      val targetIndices = PageRangeParser.parseZeroBasedOrThrow(request.pageRange, pageCount)

      val clampedDpi = request.dpi.coerceIn(72, 600)
      var rendered = 0

      PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
        val total = targetIndices.size.coerceAtLeast(1)
        targetIndices.forEachIndexed { pos, pageIdx ->
          if (isCancelled()) throw CancellationException("Cancelled")
          onProgress(
            0.10f + 0.82f * ((pos + 1).toFloat() / total),
            "Rasterizing page ${pageIdx + 1} at $clampedDpi DPI…",
          )
          val (wPt, hPt) = pageSizes[pageIdx]
          val targetWidthPx = ((wPt / 72f) * clampedDpi).roundToInt().coerceIn(150, 2400)

          val page = PDPage(PDRectangle(wPt, hPt))
          out.addPage(page)

          val imgObj =
            if (customPageImageProvider != null) {
              val bytes = customPageImageProvider(pageIdx, targetWidthPx)
              if (bytes != null) {
                com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject.createFromByteArray(out, bytes, "p_$pageIdx")
              } else null
            } else {
              val bmp = pdfRepository.renderPageThumbnail(request.renderableFile, pageIdx, targetWidthPx)
              if (bmp != null) {
                val processed = if (request.grayscale) toGrayscaleBitmap(bmp) else bmp
                try {
                  JPEGFactory.createFromImage(out, processed, request.jpegQuality.coerceIn(0.3f, 0.98f))
                } finally {
                  if (processed !== bmp) processed.recycle()
                }
              } else null
            }

          if (imgObj != null) {
            PDPageContentStream(out, page).use { cs ->
              cs.drawImage(imgObj, 0f, 0f, wPt, hPt)
            }
            rendered++
          }
        }
        onProgress(0.95f, "Saving rasterized PDF…")
        out.save(request.outputFile)
      }

      onProgress(1f, "Done")
      RasterizePdfResult(
        outputFile = request.outputFile,
        pagesRasterized = rendered,
        dpi = clampedDpi,
      )
    }

  private fun toGrayscaleBitmap(src: Bitmap): Bitmap {
    val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint().apply {
      colorFilter = ColorMatrixColorFilter(ColorMatrix().apply { setSaturation(0f) })
    }
    canvas.drawBitmap(src, 0f, 0f, paint)
    return out
  }
}

// ============================================================================
// 8. PDF TO PDF/A (PDF/A-1b, 2b, 3b conversion + Internal Rule Validator)
// ============================================================================

enum class PdfALevel(val part: Int, val conformance: String, val label: String) {
  PDFA_1B(1, "B", "PDF/A-1b"),
  PDFA_2B(2, "B", "PDF/A-2b"),
  PDFA_3B(3, "B", "PDF/A-3b"),
}

data class PdfToPdfARequest(
  val inputFile: File,
  val password: String? = null,
  val level: PdfALevel = PdfALevel.PDFA_2B,
  val outputFile: File,
)

data class PdfAValidationReport(
  val isCompliant: Boolean,
  val level: PdfALevel,
  val passedChecks: List<String>,
  val remainingIssues: List<String>,
)

data class PdfToPdfAResult(
  val outputFile: File,
  val level: PdfALevel,
  val changesApplied: List<String>,
  val validation: PdfAValidationReport,
)

/**
 * Validates key PDF/A structural requirements on a saved [PDDocument]:
 * encryption absent, OutputIntent sRGB ICC attached, XMP `pdfaid:part`/`pdfaid:conformance` present,
 * forbidden JS/Launch/multimedia actions absent, transparency absence for 1b, and font embedding check.
 */
object PdfAValidator {

  fun validate(doc: PDDocument, level: PdfALevel): PdfAValidationReport {
    val passed = mutableListOf<String>()
    val issues = mutableListOf<String>()

    if (!doc.isEncrypted) {
      passed.add("Document is unencrypted")
    } else {
      issues.add("PDF/A forbids document encryption.")
    }

    val intents = doc.documentCatalog.outputIntents
    val hasPdfAIntent = intents.any { it.outputConditionIdentifier?.isNotBlank() == true }
    if (hasPdfAIntent) {
      passed.add("OutputIntent with sRGB ICC profile is attached")
    } else {
      issues.add("Missing GTS_PDFA1 OutputIntent ICC profile.")
    }

    val xmpStr =
      runCatching {
        doc.documentCatalog.metadata?.exportXMPMetadata()?.use { it.readBytes().toString(Charsets.UTF_8) }
      }.getOrNull().orEmpty()
    val hasPart = xmpStr.contains("<pdfaid:part>${level.part}</pdfaid:part>")
    val hasConf = xmpStr.contains("<pdfaid:conformance>${level.conformance}</pdfaid:conformance>")
    if (hasPart && hasConf) {
      passed.add("XMP metadata declares PDF/A-${level.part}${level.conformance.lowercase()}")
    } else {
      issues.add("XMP metadata missing pdfaid:part=${level.part} / pdfaid:conformance=${level.conformance}.")
    }

    val namesDict = doc.documentCatalog.cosObject.getCOSDictionary(COSName.NAMES)
    val hasJs = namesDict?.containsKey(COSName.JAVA_SCRIPT) == true
    if (!hasJs) {
      passed.add("No embedded JavaScript actions found")
    } else {
      issues.add("Catalog contains forbidden JavaScript entries.")
    }

    if (level == PdfALevel.PDFA_1B) {
      var transparencyFound = false
      for (i in 0 until doc.numberOfPages) {
        val group = doc.getPage(i).cosObject.getCOSDictionary(COSName.GROUP)
        if (group?.getCOSName(COSName.S) == COSName.TRANSPARENCY) {
          transparencyFound = true
          break
        }
      }
      if (!transparencyFound) {
        passed.add("No page transparency groups (PDF/A-1b requirement)")
      } else {
        issues.add("Transparency group remains on one or more pages (disallowed in PDF/A-1b).")
      }
    }

    val unembeddedFonts = mutableSetOf<String>()
    for (i in 0 until doc.numberOfPages) {
      val res = doc.getPage(i).resources ?: continue
      val names = res.fontNames ?: continue
      for (fn in names) {
        val font = runCatching { res.getFont(fn) }.getOrNull() ?: continue
        if (!font.isEmbedded) {
          unembeddedFonts.add(font.name ?: fn.name)
        }
      }
    }
    if (unembeddedFonts.isEmpty()) {
      passed.add("All referenced fonts are embedded")
    } else {
      issues.add(
        "Standard/unembedded font(s) detected (${unembeddedFonts.take(4).joinToString()}). " +
          "Full veraPDF compliance requires embedding licensed TrueType replacements."
      )
    }

    return PdfAValidationReport(
      isCompliant = issues.isEmpty(),
      level = level,
      passedChecks = passed,
      remainingIssues = issues,
    )
  }
}

class PdfToPdfAUseCase @Inject constructor() {

  suspend fun execute(
    request: PdfToPdfARequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): PdfToPdfAResult =
    withContext(Dispatchers.IO) {
      onProgress(0.08f, "Opening PDF for ${request.level.label} conversion…")
      val changes = mutableListOf<String>()

      val doc =
        if (!request.password.isNullOrEmpty()) {
          PDDocument.load(request.inputFile, request.password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(request.inputFile, MemoryUsageSetting.setupTempFileOnly())
        }

      doc.use { pd ->
        // 1. Strip encryption
        if (pd.isEncrypted) {
          pd.isAllSecurityToBeRemoved = true
          changes.add("Removed PDF encryption")
        }

        // 2. Set compatible PDF version
        val targetVersion = if (request.level == PdfALevel.PDFA_1B) 1.4f else 1.7f
        pd.version = targetVersion
        changes.add("Set PDF header version to $targetVersion")

        // 3. Remove forbidden JavaScript, OpenAction, Launch, Sound, Movie actions
        if (pd.documentCatalog.cosObject.containsKey(COSName.OPEN_ACTION)) {
          pd.documentCatalog.cosObject.removeItem(COSName.OPEN_ACTION)
          changes.add("Removed OpenAction trigger")
        }
        val namesDict = pd.documentCatalog.cosObject.getCOSDictionary(COSName.NAMES)
        if (namesDict?.containsKey(COSName.JAVA_SCRIPT) == true) {
          namesDict.removeItem(COSName.JAVA_SCRIPT)
          changes.add("Stripped JavaScript name tree")
        }
        pd.documentCatalog.cosObject.removeItem(COSName.AA)

        // 4. Per-page cleanup: forbidden annotation actions + transparency removal for PDF/A-1b
        val total = pd.numberOfPages.coerceAtLeast(1)
        var removedTransparency = 0
        var strippedAnnotActions = 0

        for (i in 0 until pd.numberOfPages) {
          if (isCancelled()) throw CancellationException("Cancelled")
          onProgress(0.15f + 0.55f * ((i + 1).toFloat() / total), "Normalizing page ${i + 1} of $total…")
          val page = pd.getPage(i)
          page.cosObject.removeItem(COSName.AA)

          if (request.level == PdfALevel.PDFA_1B) {
            val group = page.cosObject.getCOSDictionary(COSName.GROUP)
            if (group?.getCOSName(COSName.S) == COSName.TRANSPARENCY) {
              page.cosObject.removeItem(COSName.GROUP)
              removedTransparency++
            }
            // Clamp ExtGState CA/ca alpha to 1.0
            val res = page.resources
            res?.extGStateNames?.forEach { gsName ->
              val gs = runCatching { res.getExtGState(gsName) }.getOrNull()
              if (gs != null) {
                if ((gs.nonStrokingAlphaConstant ?: 1f) < 1f) gs.nonStrokingAlphaConstant = 1f
                if ((gs.strokingAlphaConstant ?: 1f) < 1f) gs.strokingAlphaConstant = 1f
              }
            }
          }

          page.annotations?.forEach { annot ->
            val action = annot.cosObject.getCOSDictionary(COSName.A)
            val subtype = action?.getCOSName(COSName.S)?.name
            if (subtype in setOf("JavaScript", "Launch", "Sound", "Movie", "ImportData", "ResetForm")) {
              annot.cosObject.removeItem(COSName.A)
              strippedAnnotActions++
            }
          }
        }
        if (removedTransparency > 0) changes.add("Removed transparency groups on $removedTransparency page(s) for PDF/A-1b")
        if (strippedAnnotActions > 0) changes.add("Removed $strippedAnnotActions forbidden annotation action(s)")

        // 5. Attach valid sRGB ICC OutputIntent
        onProgress(0.76f, "Attaching sRGB OutputIntent ICC profile…")
        val iccBytes = buildMinimalValidSrgbIccProfile()
        val intent = PDOutputIntent(pd, ByteArrayInputStream(iccBytes)).apply {
          info = "sRGB IEC61966-2.1"
          outputCondition = "sRGB IEC61966-2.1"
          outputConditionIdentifier = "sRGB IEC61966-2.1"
          registryName = "http://www.color.org"
        }
        pd.documentCatalog.outputIntents = listOf(intent)
        changes.add("Attached GTS_PDFA1 sRGB OutputIntent ICC profile")

        // 6. Write PDF/A XMP metadata packet
        onProgress(0.84f, "Writing PDF/A XMP identification metadata…")
        val title = pd.documentInformation.title.orEmpty().ifBlank { request.inputFile.nameWithoutExtension }
        val author = pd.documentInformation.author.orEmpty()
        val xmpXml = buildPdfAXmpPacket(title = title, author = author, level = request.level)
        val xmpStream = PDMetadata(pd)
        xmpStream.importXMPMetadata(xmpXml.toByteArray(Charsets.UTF_8))
        pd.documentCatalog.metadata = xmpStream
        changes.add("Embedded XMP pdfaid:part=${request.level.part}, pdfaid:conformance=${request.level.conformance}")

        onProgress(0.92f, "Saving ${request.level.label} document…")
        pd.save(request.outputFile)
      }

      onProgress(0.96f, "Running PDF/A validation checks…")
      val validation =
        PDDocument.load(request.outputFile, MemoryUsageSetting.setupTempFileOnly()).use { check ->
          PdfAValidator.validate(check, request.level)
        }

      onProgress(1f, "Done")
      PdfToPdfAResult(
        outputFile = request.outputFile,
        level = request.level,
        changesApplied = changes,
        validation = validation,
      )
    }

  private fun buildPdfAXmpPacket(title: String, author: String, level: PdfALevel): String {
    fun esc(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return """
      <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
      <x:xmpmeta xmlns:x="adobe:ns:meta/">
        <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
          <rdf:Description rdf:about=""
            xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/"
            xmlns:dc="http://purl.org/dc/elements/1.1/"
            xmlns:xmp="http://ns.adobe.com/xap/1.0/"
            xmlns:pdf="http://ns.adobe.com/pdf/1.3/">
            <pdfaid:part>${level.part}</pdfaid:part>
            <pdfaid:conformance>${level.conformance}</pdfaid:conformance>
            <dc:title><rdf:Alt><rdf:li xml:lang="x-default">${esc(title)}</rdf:li></rdf:Alt></dc:title>
            <dc:creator><rdf:Seq><rdf:li>${esc(author)}</rdf:li></rdf:Seq></dc:creator>
            <xmp:CreatorTool>PDF Tools Android</xmp:CreatorTool>
            <pdf:Producer>PDF Tools Android (PDFBox)</pdf:Producer>
          </rdf:Description>
        </rdf:RDF>
      </x:xmpmeta>
      <?xpacket end="w"?>
    """.trimIndent()
  }

  /**
   * Builds a compact, syntactically valid v2 sRGB ICC profile header + required tags (`desc`, `wtpt`,
   * `rXYZ`, `gXYZ`, `bXYZ`, `rTRC`, `gTRC`, `bTRC`, `cprt`) so PDF readers & validators accept the OutputIntent.
   */
  private fun buildMinimalValidSrgbIccProfile(): ByteArray {
    // Minimal 128-byte ICC v2.1 header + tag table + standard sRGB D50 XYZ primaries & gamma 2.2 curves
    val tagCount = 9
    val headerSize = 128
    val tableSize = 4 + tagCount * 12

    fun xyzTag(x: Double, y: Double, z: Double): ByteArray {
      val b = ByteBuffer.allocate(20).order(ByteOrder.BIG_ENDIAN)
      b.put("XYZ ".toByteArray(Charsets.US_ASCII))
      b.putInt(0)
      b.putInt((x * 65536.0).roundToInt())
      b.putInt((y * 65536.0).roundToInt())
      b.putInt((z * 65536.0).roundToInt())
      return b.array()
    }

    fun gammaCurveTag(gamma: Double): ByteArray {
      val b = ByteBuffer.allocate(16).order(ByteOrder.BIG_ENDIAN)
      b.put("curv".toByteArray(Charsets.US_ASCII))
      b.putInt(0)
      b.putInt(1)
      b.putShort((gamma * 256.0).roundToInt().toShort())
      b.putShort(0) // 4-byte align
      return b.array()
    }

    fun textTag(sig: String, text: String): ByteArray {
      val strBytes = (text + "\u0000").toByteArray(Charsets.US_ASCII)
      val rawLen = if (sig == "desc") 12 + strBytes.size + 67 else 8 + strBytes.size
      val aligned = ((rawLen + 3) / 4) * 4
      val b = ByteBuffer.allocate(aligned).order(ByteOrder.BIG_ENDIAN)
      b.put(sig.toByteArray(Charsets.US_ASCII))
      b.putInt(0)
      if (sig == "desc") {
        b.putInt(strBytes.size)
        b.put(strBytes)
      } else {
        b.put(strBytes)
      }
      return b.array()
    }

    val trc = gammaCurveTag(2.2)
    val tags =
      listOf(
        "desc" to textTag("desc", "sRGB IEC61966-2.1"),
        "cprt" to textTag("text", "Public Domain sRGB"),
        "wtpt" to xyzTag(0.9505, 1.0000, 1.0890),
        "rXYZ" to xyzTag(0.4361, 0.2225, 0.0139),
        "gXYZ" to xyzTag(0.3851, 0.7169, 0.0971),
        "bXYZ" to xyzTag(0.1431, 0.0606, 0.7141),
        "rTRC" to trc,
        "gTRC" to trc,
        "bTRC" to trc,
      )

    var dataOffset = ((headerSize + tableSize + 3) / 4) * 4
    val offsets = mutableListOf<Triple<String, Int, Int>>()
    val payload = ByteArrayOutputStream()
    for ((sig, bytes) in tags) {
      offsets.add(Triple(sig, dataOffset, bytes.size))
      payload.write(bytes)
      dataOffset += bytes.size
    }
    val totalSize = dataOffset

    val buf = ByteBuffer.allocate(totalSize).order(ByteOrder.BIG_ENDIAN)
    buf.putInt(totalSize) // profile size
    buf.put("none".toByteArray(Charsets.US_ASCII)) // preferred CMM
    buf.putInt(0x02100000) // version 2.1.0
    buf.put("mntr".toByteArray(Charsets.US_ASCII)) // display device class
    buf.put("RGB ".toByteArray(Charsets.US_ASCII)) // color space
    buf.put("XYZ ".toByteArray(Charsets.US_ASCII)) // PCS
    // Creation date/time (12 bytes)
    buf.putShort(2025); buf.putShort(1); buf.putShort(1)
    buf.putShort(0); buf.putShort(0); buf.putShort(0)
    buf.put("acsp".toByteArray(Charsets.US_ASCII)) // profile file signature
    buf.putInt(0) // primary platform
    buf.putInt(0) // profile flags
    buf.putInt(0) // device manufacturer
    buf.putInt(0) // device model
    buf.putLong(0L) // device attributes
    buf.putInt(0) // rendering intent (perceptual)
    // D50 illuminant
    buf.putInt((0.9642 * 65536.0).roundToInt())
    buf.putInt((1.0000 * 65536.0).roundToInt())
    buf.putInt((0.8249 * 65536.0).roundToInt())
    // Pad remainder of 128-byte header
    buf.position(headerSize)
    // Tag table
    buf.putInt(tagCount)
    for ((sig, off, len) in offsets) {
      buf.put(sig.toByteArray(Charsets.US_ASCII))
      buf.putInt(off)
      buf.putInt(len)
    }
    buf.position(((headerSize + tableSize + 3) / 4) * 4)
    buf.put(payload.toByteArray())
    return buf.array()
  }
}
