package com.pdftools.core.convert.analysis

import android.graphics.Bitmap
import android.graphics.PointF
import com.tom_roush.pdfbox.contentstream.PDFGraphicsStreamEngine
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImage
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import java.io.ByteArrayOutputStream
import java.io.File
import java.nio.ByteBuffer
import java.util.Collections
import java.util.zip.CRC32
import java.util.zip.Deflater
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Positioned text run extracted from a PDF page in top-left origin page coordinates (PDF points).
 */
data class PdfTextRun(
  val text: String,
  val x: Float,
  val y: Float,
  val width: Float,
  val height: Float,
  val fontName: String,
  val mappedFontFamily: String,
  val fontSizePt: Float,
  val isBold: Boolean,
  val isItalic: Boolean,
  val isMonospace: Boolean,
  val colorRgb: Int = 0x111111,
  val isUnderlined: Boolean = false,
)

/**
 * Embedded raster image located on a PDF page (top-left origin PDF points).
 */
data class PdfEmbeddedImage(
  val name: String,
  val x: Float,
  val y: Float,
  val width: Float,
  val height: Float,
  val pixelWidth: Int,
  val pixelHeight: Int,
  val mimeType: String,
  val bytes: ByteArray,
)

enum class VectorPathKind { LINE, RECT, CURVE }

/**
 * Vector ruling line, rectangle, or Bezier curve in top-left origin PDF points.
 */
data class PdfVectorPath(
  val kind: VectorPathKind,
  val x1: Float,
  val y1: Float,
  val x2: Float,
  val y2: Float,
  val controlPoints: List<Pair<Float, Float>> = emptyList(),
  val strokeColorRgb: Int = 0x222222,
  val fillColorRgb: Int? = null,
  val lineWidthPt: Float = 1f,
  val isStroked: Boolean = true,
  val isFilled: Boolean = false,
) {
  val minX: Float get() = min(x1, x2)
  val maxX: Float get() = max(x1, x2)
  val minY: Float get() = min(y1, y2)
  val maxY: Float get() = max(y1, y2)
  val width: Float get() = abs(x2 - x1)
  val height: Float get() = abs(y2 - y1)
}

data class PdfLinkAnnotation(
  val url: String,
  val x: Float,
  val y: Float,
  val width: Float,
  val height: Float,
)

data class PdfPageAnalysis(
  val pageIndex: Int,
  val widthPt: Float,
  val heightPt: Float,
  val rotationDegrees: Int,
  val hasTextLayer: Boolean,
  val hasBrokenToUnicode: Boolean,
  val hasUnsupportedGraphics: Boolean,
  val textRuns: List<PdfTextRun>,
  val embeddedImages: List<PdfEmbeddedImage>,
  val vectorPaths: List<PdfVectorPath>,
  val links: List<PdfLinkAnnotation>,
  val rawText: String,
)

/**
 * Shared per-page PDF content analyzer with bounded per-document caching (safe for 200+ page files).
 * Extracts positioned styled text runs, embedded images with bounding boxes, vector paths/ruling lines,
 * and URI hyperlinks in top-left origin PDF point coordinates.
 */
object PdfContentAnalyzer {

  private const val MAX_CACHE_ENTRIES = 48

  private val pageCache: MutableMap<String, PdfPageAnalysis> =
    Collections.synchronizedMap(
      object : LinkedHashMap<String, PdfPageAnalysis>(MAX_CACHE_ENTRIES + 1, 0.75f, true) {
        override fun removeEldestEntry(eldest: MutableMap.MutableEntry<String, PdfPageAnalysis>?): Boolean =
          size > MAX_CACHE_ENTRIES
      }
    )

  fun clearCache() {
    pageCache.clear()
  }

  /**
   * Analyzes a single 0-based page from an already-open [PDDocument].
   * Pass [cacheKeyPrefix] (e.g. file path + lastModified) to reuse cached analysis across passes,
   * or null to skip caching (recommended when streaming 200-page documents).
   */
  fun analyzePage(
    document: PDDocument,
    pageIndex0: Int,
    extractImages: Boolean = true,
    cacheKeyPrefix: String? = null,
  ): PdfPageAnalysis {
    val fullKey = if (cacheKeyPrefix != null) "$cacheKeyPrefix:$pageIndex0:$extractImages" else null
    if (fullKey != null) {
      pageCache[fullKey]?.let { return it }
    }

    val page = document.getPage(pageIndex0)
    val box = page.cropBox ?: page.mediaBox
    val pageW = box.width.coerceAtLeast(1f)
    val pageH = box.height.coerceAtLeast(1f)
    val rotation = page.rotation

    // 1. Extract vector paths, embedded images, and track text fill color from content stream
    val geometry = PageGeometryExtractor(page, pageH, extractImages)
    runCatching { geometry.processPage(page) }

    // 2. Extract positioned text runs with font, style, size, and graphics-state color
    val textRuns = mutableListOf<PdfTextRun>()
    var rawText = ""
    var replacementCharCount = 0
    var totalCharCount = 0

    runCatching {
      val stripper =
        object : PDFTextStripper() {
          private var currentFillRgb: Int = 0x111111

          override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
            val op = operator.name
            if (op == "rg" && operands.size >= 3) {
              currentFillRgb = rgbFloatsToInt(operands[0], operands[1], operands[2])
            } else if (op == "g" && operands.size >= 1) {
              val g = (operands[0] as? COSNumber)?.floatValue()?.coerceIn(0f, 1f) ?: 0f
              val v = (g * 255f).roundToInt()
              currentFillRgb = (v shl 16) or (v shl 8) or v
            } else if (op == "k" && operands.size >= 4) {
              currentFillRgb = cmykToRgbInt(operands[0], operands[1], operands[2], operands[3])
            }
            super.processOperator(operator, operands)
          }

          override fun writeString(text: String?, textPositions: MutableList<TextPosition>?) {
            if (textPositions.isNullOrEmpty()) return
            val merged = mergeTextPositionsIntoRuns(textPositions, currentFillRgb, geometry.vectorPaths)
            for (run in merged) {
              for (ch in run.text) {
                if (!ch.isWhitespace()) {
                  totalCharCount++
                  if (ch == '\uFFFD' || ch.code in 0xE000..0xF8FF || (ch.code < 32 && ch != '\t')) {
                    replacementCharCount++
                  }
                }
              }
              textRuns.add(run)
            }
            super.writeString(text, textPositions)
          }
        }
      stripper.startPage = pageIndex0 + 1
      stripper.endPage = pageIndex0 + 1
      stripper.sortByPosition = true
      rawText = stripper.getText(document).trim()
    }

    // 3. Extract link annotations (top-left origin)
    val links = mutableListOf<PdfLinkAnnotation>()
    runCatching {
      page.annotations?.forEach { annot ->
        if (annot is PDAnnotationLink) {
          val uri = (annot.action as? PDActionURI)?.uri
          val rect = annot.rectangle
          if (!uri.isNullOrBlank() && rect != null) {
            links.add(
              PdfLinkAnnotation(
                url = uri,
                x = rect.lowerLeftX - box.lowerLeftX,
                y = (pageH - (rect.upperRightY - box.lowerLeftY)).coerceAtLeast(0f),
                width = rect.width.coerceAtLeast(1f),
                height = rect.height.coerceAtLeast(1f),
              )
            )
          }
        }
      }
    }

    val nonSpaceLen = rawText.count { !it.isWhitespace() }
    val brokenUnicode =
      totalCharCount > 0 &&
        (replacementCharCount.toFloat() / totalCharCount.toFloat() >= 0.15f ||
          (replacementCharCount >= 3 && nonSpaceLen < 20))

    val analysis =
      PdfPageAnalysis(
        pageIndex = pageIndex0,
        widthPt = pageW,
        heightPt = pageH,
        rotationDegrees = rotation,
        hasTextLayer = nonSpaceLen > 0 && !brokenUnicode,
        hasBrokenToUnicode = brokenUnicode,
        hasUnsupportedGraphics = geometry.hasShadingOrPattern,
        textRuns = textRuns,
        embeddedImages = geometry.images,
        vectorPaths = geometry.vectorPaths,
        links = links,
        rawText = rawText,
      )

    if (fullKey != null) {
      pageCache[fullKey] = analysis
    }
    return analysis
  }

  fun cachePrefixFor(file: File): String = "${file.absolutePath}:${file.lastModified()}"

  /**
   * Maps raw embedded PDF font names (e.g., `BCDEEE+Helvetica-BoldOblique`, `TimesNewRomanPSMT`,
   * `NotoSansDevanagari-Regular`) to clean standard office/web font family names.
   */
  fun mapPdfFontFamily(rawFontName: String?): String {
    if (rawFontName.isNullOrBlank()) return "Arial"
    val stripped =
      if (rawFontName.length > 7 && rawFontName[6] == '+') rawFontName.substring(7) else rawFontName
    val lower = stripped.lowercase()
    return when {
      lower.contains("devanagari") || lower.contains("mangal") || lower.contains("kohinoor") -> "Noto Sans Devanagari"
      lower.contains("amiri") || lower.contains("arabic") || lower.contains("naskh") -> "Amiri"
      lower.contains("mplus") || lower.contains("noto") && lower.contains("jp") || lower.contains("mincho") || lower.contains("gothic") -> "Noto Sans JP"
      lower.contains("courier") || lower.contains("mono") || lower.contains("consolas") || lower.contains("menlo") -> "Courier New"
      lower.contains("times") || lower.contains("georgia") || lower.contains("garamond") || lower.contains("serif") && !lower.contains("sans") -> "Times New Roman"
      lower.contains("calibri") -> "Calibri"
      lower.contains("cambria") -> "Cambria"
      lower.contains("inter") -> "Inter"
      lower.contains("roboto") -> "Roboto"
      lower.contains("noto") -> "Noto Sans"
      lower.contains("helvetica") || lower.contains("arial") || lower.contains("sans") -> "Arial"
      else -> stripped.substringBefore('-').substringBefore(',').ifBlank { "Arial" }
    }
  }

  fun isMonospaceFont(rawFontName: String?): Boolean {
    if (rawFontName.isNullOrBlank()) return false
    val l = rawFontName.lowercase()
    return l.contains("courier") || l.contains("mono") || l.contains("consolas") || l.contains("menlo") || l.contains("code")
  }

  private fun mergeTextPositionsIntoRuns(
    positions: List<TextPosition>,
    fillRgb: Int,
    vectorPaths: List<PdfVectorPath>,
  ): List<PdfTextRun> {
    if (positions.isEmpty()) return emptyList()
    val runs = mutableListOf<PdfTextRun>()

    val horizontalLines =
      vectorPaths.filter {
        (it.kind == VectorPathKind.LINE || it.kind == VectorPathKind.RECT) &&
          it.height <= 2.5f &&
          it.width >= 6f
      }

    var sb = StringBuilder()
    var runStartX = 0f
    var runEndX = 0f
    var runY = 0f
    var runHeight = 10f
    var runFontName = ""
    var runSize = 10f
    var runBold = false
    var runItalic = false
    var runMono = false
    var started = false

    fun flush() {
      val text = sb.toString()
      if (text.isNotEmpty()) {
        val width = (runEndX - runStartX).coerceAtLeast(1f)
        val underlined =
          horizontalLines.any { line ->
            val yDiff = line.minY - runY
            yDiff in -1f..4.5f && line.minX <= runStartX + 4f && line.maxX >= runEndX - 4f
          }
        runs.add(
          PdfTextRun(
            text = text,
            x = runStartX,
            y = runY,
            width = width,
            height = runHeight.coerceAtLeast(runSize * 0.9f),
            fontName = runFontName,
            mappedFontFamily = mapPdfFontFamily(runFontName),
            fontSizePt = runSize,
            isBold = runBold,
            isItalic = runItalic,
            isMonospace = runMono,
            colorRgb = fillRgb,
            isUnderlined = underlined,
          )
        )
      }
      sb = StringBuilder()
      started = false
    }

    for (tp in positions) {
      val ch = tp.unicode ?: continue
      val fName = tp.font?.name.orEmpty()
      val size = tp.fontSizeInPt.takeIf { it > 0.5f && it < 300f } ?: tp.fontSize.coerceIn(6f, 120f)
      val lower = fName.lowercase()
      val bold = lower.contains("bold") || lower.contains("black") || lower.contains("heavy") || lower.contains("semibold") ||
        (tp.font?.fontDescriptor?.isForceBold == true) ||
        ((tp.font?.fontDescriptor?.fontWeight ?: 400f) >= 600f)
      val italic = lower.contains("italic") || lower.contains("oblique") ||
        (tp.font?.fontDescriptor?.isItalic == true)
      val mono = isMonospaceFont(fName)

      val x = tp.xDirAdj
      val y = tp.yDirAdj
      val w = tp.widthDirAdj.coerceAtLeast(0f)
      val h = tp.heightDir.coerceAtLeast(size * 0.8f)

      if (!started) {
        runStartX = x
        runEndX = x + w
        runY = y
        runHeight = h
        runFontName = fName
        runSize = size
        runBold = bold
        runItalic = italic
        runMono = mono
        sb.append(ch)
        started = true
      } else {
        val sameStyle =
          runBold == bold &&
            runItalic == italic &&
            runMono == mono &&
            abs(runSize - size) <= 0.8f &&
            abs(runY - y) <= max(2.5f, size * 0.35f) &&
            (x - runEndX) <= max(size * 1.4f, 10f) &&
            (x - runEndX) >= -size * 0.6f

        if (sameStyle) {
          val gap = x - runEndX
          if (gap > max(size * 0.22f, 1.5f) && !sb.endsWith(" ") && ch != " ") {
            sb.append(' ')
          }
          sb.append(ch)
          runEndX = max(runEndX, x + w)
          runHeight = max(runHeight, h)
        } else {
          flush()
          runStartX = x
          runEndX = x + w
          runY = y
          runHeight = h
          runFontName = fName
          runSize = size
          runBold = bold
          runItalic = italic
          runMono = mono
          sb.append(ch)
          started = true
        }
      }
    }
    flush()
    return runs
  }

  private fun rgbFloatsToInt(rBase: COSBase, gBase: COSBase, bBase: COSBase): Int {
    val r = (((rBase as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f) * 255f).roundToInt()
    val g = (((gBase as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f) * 255f).roundToInt()
    val b = (((bBase as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f) * 255f).roundToInt()
    return (r shl 16) or (g shl 8) or b
  }

  private fun cmykToRgbInt(cB: COSBase, mB: COSBase, yB: COSBase, kB: COSBase): Int {
    val c = ((cB as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f)
    val m = ((mB as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f)
    val y = ((yB as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f)
    val k = ((kB as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f)
    val r = ((1f - c) * (1f - k) * 255f).roundToInt().coerceIn(0, 255)
    val g = ((1f - m) * (1f - k) * 255f).roundToInt().coerceIn(0, 255)
    val b = ((1f - y) * (1f - k) * 255f).roundToInt().coerceIn(0, 255)
    return (r shl 16) or (g shl 8) or b
  }

  /**
   * Custom PDFBox graphics stream engine that extracts vector paths (lines, rectangles, curves)
   * and embedded XObject images using pure-Kotlin CTM transforms so geometry is 100% accurate
   * on both Android ART and headless JVM tests (where `android.graphics.PointF` stubs return 0).
   */
  private class PageGeometryExtractor(
    page: PDPage,
    private val pageHeightPt: Float,
    private val extractImages: Boolean,
  ) : PDFGraphicsStreamEngine(page) {

    val vectorPaths = mutableListOf<PdfVectorPath>()
    val images = mutableListOf<PdfEmbeddedImage>()
    var hasShadingOrPattern: Boolean = false

    private data class PendingSegment(
      val kind: VectorPathKind,
      val x1: Float,
      val y1: Float,
      val x2: Float,
      val y2: Float,
      val controls: List<Pair<Float, Float>> = emptyList(),
    )

    private val pendingSegments = mutableListOf<PendingSegment>()
    private var startX = 0f
    private var startY = 0f
    private var curX = 0f
    private var curY = 0f
    private var strokeRgb = 0x222222
    private var fillRgb = 0x222222

    override fun processOperator(operator: Operator, operands: MutableList<COSBase>) {
      val op = operator.name
      val ctm = graphicsState.currentTransformationMatrix

      when (op) {
        "RG" -> if (operands.size >= 3) strokeRgb = rgbFloatsToInt(operands[0], operands[1], operands[2])
        "rg" -> if (operands.size >= 3) fillRgb = rgbFloatsToInt(operands[0], operands[1], operands[2])
        "G" -> if (operands.size >= 1) {
          val v = (((operands[0] as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f) * 255f).roundToInt()
          strokeRgb = (v shl 16) or (v shl 8) or v
        }
        "g" -> if (operands.size >= 1) {
          val v = (((operands[0] as? COSNumber)?.floatValue() ?: 0f).coerceIn(0f, 1f) * 255f).roundToInt()
          fillRgb = (v shl 16) or (v shl 8) or v
        }
        "K" -> if (operands.size >= 4) strokeRgb = cmykToRgbInt(operands[0], operands[1], operands[2], operands[3])
        "k" -> if (operands.size >= 4) fillRgb = cmykToRgbInt(operands[0], operands[1], operands[2], operands[3])
        "m" -> if (operands.size >= 2) {
          val (tx, ty) = transformTopLeft(ctm, num(operands[0]), num(operands[1]))
          startX = tx; startY = ty; curX = tx; curY = ty
        }
        "l" -> if (operands.size >= 2) {
          val (tx, ty) = transformTopLeft(ctm, num(operands[0]), num(operands[1]))
          pendingSegments.add(PendingSegment(VectorPathKind.LINE, curX, curY, tx, ty))
          curX = tx; curY = ty
        }
        "c" -> if (operands.size >= 6) {
          val c1 = transformTopLeft(ctm, num(operands[0]), num(operands[1]))
          val c2 = transformTopLeft(ctm, num(operands[2]), num(operands[3]))
          val end = transformTopLeft(ctm, num(operands[4]), num(operands[5]))
          pendingSegments.add(PendingSegment(VectorPathKind.CURVE, curX, curY, end.first, end.second, listOf(c1, c2)))
          curX = end.first; curY = end.second
        }
        "re" -> if (operands.size >= 4) {
          val rx = num(operands[0])
          val ry = num(operands[1])
          val rw = num(operands[2])
          val rh = num(operands[3])
          val p0 = transformTopLeft(ctm, rx, ry)
          val p2 = transformTopLeft(ctm, rx + rw, ry + rh)
          pendingSegments.add(
            PendingSegment(
              VectorPathKind.RECT,
              min(p0.first, p2.first),
              min(p0.second, p2.second),
              max(p0.first, p2.first),
              max(p0.second, p2.second),
            )
          )
        }
        "h" -> {
          if (abs(curX - startX) > 0.1f || abs(curY - startY) > 0.1f) {
            pendingSegments.add(PendingSegment(VectorPathKind.LINE, curX, curY, startX, startY))
            curX = startX; curY = startY
          }
        }
        "S", "s" -> {
          if (op == "s" && (abs(curX - startX) > 0.1f || abs(curY - startY) > 0.1f)) {
            pendingSegments.add(PendingSegment(VectorPathKind.LINE, curX, curY, startX, startY))
          }
          commitPending(stroked = true, filled = false)
        }
        "f", "F", "f*" -> commitPending(stroked = false, filled = true)
        "B", "B*", "b", "b*" -> commitPending(stroked = true, filled = true)
        "n" -> pendingSegments.clear()
        "sh" -> hasShadingOrPattern = true
        "Do" -> {
          if (operands.size >= 1) {
            val name = operands[0] as? COSName
            if (name != null) {
              val xobj = runCatching { resources?.getXObject(name) }.getOrNull()
              if (xobj is PDImageXObject) {
                captureImageXObject(name.name, xobj, ctm)
              }
            }
          }
        }
      }

      runCatching { super.processOperator(operator, operands) }
    }

    private fun commitPending(stroked: Boolean, filled: Boolean) {
      val lw = graphicsState.lineWidth.takeIf { it > 0f } ?: 1f
      for (seg in pendingSegments) {
        if (vectorPaths.size >= 4000) break
        vectorPaths.add(
          PdfVectorPath(
            kind = seg.kind,
            x1 = seg.x1,
            y1 = seg.y1,
            x2 = seg.x2,
            y2 = seg.y2,
            controlPoints = seg.controls,
            strokeColorRgb = strokeRgb,
            fillColorRgb = if (filled) fillRgb else null,
            lineWidthPt = lw,
            isStroked = stroked,
            isFilled = filled,
          )
        )
      }
      pendingSegments.clear()
    }

    private fun captureImageXObject(name: String, img: PDImageXObject, ctm: Matrix) {
      if (images.size >= 64) return
      val p0 = transformTopLeft(ctm, 0f, 0f)
      val p1 = transformTopLeft(ctm, 1f, 0f)
      val p2 = transformTopLeft(ctm, 1f, 1f)
      val p3 = transformTopLeft(ctm, 0f, 1f)
      val minX = minOf(p0.first, p1.first, p2.first, p3.first)
      val maxX = maxOf(p0.first, p1.first, p2.first, p3.first)
      val minY = minOf(p0.second, p1.second, p2.second, p3.second)
      val maxY = maxOf(p0.second, p1.second, p2.second, p3.second)
      val w = (maxX - minX).coerceAtLeast(1f)
      val h = (maxY - minY).coerceAtLeast(1f)

      val extracted = if (extractImages) extractImageBytes(img) else ("image/png" to ByteArray(0))
      if (extracted == null) return
      images.add(
        PdfEmbeddedImage(
          name = name,
          x = minX,
          y = minY,
          width = w,
          height = h,
          pixelWidth = img.width,
          pixelHeight = img.height,
          mimeType = extracted.first,
          bytes = extracted.second,
        )
      )
    }

    private fun transformTopLeft(ctm: Matrix, x: Float, y: Float): Pair<Float, Float> {
      val px = x * ctm.scaleX + y * ctm.shearX + ctm.translateX
      val py = x * ctm.shearY + y * ctm.scaleY + ctm.translateY
      return px to (pageHeightPt - py)
    }

    private fun num(base: COSBase): Float = (base as? COSNumber)?.floatValue() ?: 0f

    override fun appendRectangle(p0: PointF, p1: PointF, p2: PointF, p3: PointF) = Unit
    override fun drawImage(pdImage: PDImage) = Unit
    override fun clip(windingRule: android.graphics.Path.FillType) = Unit
    override fun moveTo(x: Float, y: Float) = Unit
    override fun lineTo(x: Float, y: Float) = Unit
    override fun curveTo(x1: Float, y1: Float, x2: Float, y2: Float, x3: Float, y3: Float) = Unit
    override fun getCurrentPoint(): PointF = PointF(curX, curY)
    override fun closePath() = Unit
    override fun endPath() = Unit
    override fun strokePath() = Unit
    override fun fillPath(windingRule: android.graphics.Path.FillType) = Unit
    override fun fillAndStrokePath(windingRule: android.graphics.Path.FillType) = Unit
    override fun shadingFill(shadingName: COSName) {
      hasShadingOrPattern = true
    }
  }

  private fun extractImageBytes(img: PDImageXObject): Pair<String, ByteArray>? {
    // 1. Direct JPEG stream copy (zero recompression, works on both Android & JVM!)
    val suffix = runCatching { img.suffix }.getOrNull()?.lowercase()
    if (suffix == "jpg" || suffix == "jpeg") {
      val raw = runCatching { img.stream.createInputStream().use { it.readBytes() } }.getOrNull()
      if (raw != null && raw.size > 4 && (raw[0].toInt() and 0xFF) == 0xFF && (raw[1].toInt() and 0xFF) == 0xD8) {
        return "image/jpeg" to raw
      }
    }

    // 2. Android Bitmap extraction -> PNG
    val bmpBytes =
      runCatching {
        val bmp = img.image
        if (bmp != null && bmp.width > 0 && bmp.height > 0) {
          try {
            ByteArrayOutputStream().use { out ->
              if (bmp.compress(Bitmap.CompressFormat.PNG, 100, out)) out.toByteArray() else null
            }
          } finally {
            bmp.recycle()
          }
        } else {
          null
        }
      }.getOrNull()
    if (bmpBytes != null && bmpBytes.size > 16) {
      return "image/png" to bmpBytes
    }

    // 3. Pure-Kotlin decoded sample stream -> valid PNG fallback (for JVM tests & non-DCT Flate images)
    return runCatching {
      val w = img.width
      val h = img.height
      if (w <= 0 || h <= 0 || w > 4096 || h > 4096) return@runCatching null
      val decoded = img.createInputStream().use { it.readBytes() }
      val expectedRgb = w * h * 3
      val expectedGray = w * h
      val png =
        when {
          decoded.size >= expectedRgb -> encodeRawRgbToPng(w, h, decoded)
          decoded.size >= expectedGray -> {
            val rgb = ByteArray(expectedRgb)
            for (i in 0 until expectedGray) {
              val v = decoded[i]
              rgb[i * 3] = v; rgb[i * 3 + 1] = v; rgb[i * 3 + 2] = v
            }
            encodeRawRgbToPng(w, h, rgb)
          }
          else -> return@runCatching null
        }
      "image/png" to png
    }.getOrNull()
  }

  /**
   * Minimal RFC-2083 compliant RGB PNG encoder (pure Kotlin/java.util.zip) for headless JVM fallback.
   */
  internal fun encodeRawRgbToPng(width: Int, height: Int, rgb: ByteArray): ByteArray {
    val scanlines = ByteArrayOutputStream(height * (width * 3 + 1))
    for (y in 0 until height) {
      scanlines.write(0) // filter type 0 (None)
      scanlines.write(rgb, y * width * 3, width * 3)
    }
    val rawScan = scanlines.toByteArray()
    val deflater = Deflater()
    deflater.setInput(rawScan)
    deflater.finish()
    val compressed = ByteArrayOutputStream()
    val buf = ByteArray(4096)
    while (!deflater.finished()) {
      val n = deflater.deflate(buf)
      if (n > 0) compressed.write(buf, 0, n)
    }
    deflater.end()

    val out = ByteArrayOutputStream()
    out.write(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A))

    fun writeChunk(type: String, data: ByteArray) {
      val typeBytes = type.toByteArray(Charsets.US_ASCII)
      val lenBuf = ByteBuffer.allocate(4).putInt(data.size).array()
      out.write(lenBuf)
      out.write(typeBytes)
      out.write(data)
      val crc = CRC32().apply {
        update(typeBytes)
        update(data)
      }.value.toInt()
      out.write(ByteBuffer.allocate(4).putInt(crc).array())
    }

    val ihdr = ByteBuffer.allocate(13).apply {
      putInt(width)
      putInt(height)
      put(8.toByte()) // bit depth
      put(2.toByte()) // RGB
      put(0.toByte()); put(0.toByte()); put(0.toByte())
    }.array()
    writeChunk("IHDR", ihdr)
    writeChunk("IDAT", compressed.toByteArray())
    writeChunk("IEND", ByteArray(0))
    return out.toByteArray()
  }
}
