package com.pdftools.core.pdf.usecase

import android.graphics.BitmapFactory
import com.pdftools.core.pdf.PageRangeParser
import com.pdftools.core.pdf.PdfCoordinateMapper
import com.pdftools.core.pdf.ToolExecutionProgress
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton

// ─────────────────────────────────────────────────────────────────────────────
// 5. Add Watermark (Text or Image, 9-point grid or custom, tiled, behind/front)
// ─────────────────────────────────────────────────────────────────────────────

enum class NinePointAnchor(val label: String, val nx: Float, val ny: Float) {
  TOP_LEFT("Top Left", 0.16f, 0.14f),
  TOP_CENTER("Top Center", 0.50f, 0.14f),
  TOP_RIGHT("Top Right", 0.84f, 0.14f),
  MIDDLE_LEFT("Mid Left", 0.16f, 0.50f),
  CENTER("Center", 0.50f, 0.50f),
  MIDDLE_RIGHT("Mid Right", 0.84f, 0.50f),
  BOTTOM_LEFT("Bottom Left", 0.16f, 0.86f),
  BOTTOM_CENTER("Bottom Center", 0.50f, 0.86f),
  BOTTOM_RIGHT("Bottom Right", 0.84f, 0.86f),
}

enum class WatermarkLayer(val label: String) {
  IN_FRONT("In front of content"),
  BEHIND("Behind content"),
}

data class WatermarkConfig(
  val isImage: Boolean = false,
  val text: String = "CONFIDENTIAL",
  val imageFilePath: String? = null,
  val fontFamily: PdfStandardFontFamily = PdfStandardFontFamily.HELVETICA,
  val fontSizePt: Float = 44f,
  val bold: Boolean = true,
  val colorArgb: Int = 0xFFDC2626.toInt(),
  val opacity: Float = 0.30f,
  val rotationDegrees: Float = -35f,
  val anchor: NinePointAnchor = NinePointAnchor.CENTER,
  val customX: Float? = null,
  val customY: Float? = null,
  val tiled: Boolean = false,
  val layer: WatermarkLayer = WatermarkLayer.IN_FRONT,
  val pageRange: String = "",
  val imageScaleFraction: Float = 0.35f,
)

@Singleton
class AddWatermarkUseCase @Inject constructor() {

  /** Applies text or image watermark and returns the number of pages stamped. */
  suspend fun applyWatermark(
    inputFile: File,
    outputFile: File,
    config: WatermarkConfig,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): Int =
    withContext(Dispatchers.IO) {
      onProgress(ToolExecutionProgress(0.05f, "Opening document…"))
      var stampedCount = 0
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val totalPages = doc.numberOfPages
        val targetPages: Set<Int> =
          PageRangeParser.parseZeroBasedOrThrow(config.pageRange, totalPages).toSet()

        val imageXObject =
          if (config.isImage && !config.imageFilePath.isNullOrBlank()) {
            val f = File(config.imageFilePath)
            if (f.exists()) {
              BitmapFactory.decodeFile(f.absolutePath)?.let { bmp ->
                try {
                  if (bmp.hasAlpha()) LosslessFactory.createFromImage(doc, bmp)
                  else JPEGFactory.createFromImage(doc, bmp, 0.88f)
                } finally {
                  bmp.recycle()
                }
              }
            } else null
          } else null

        val appendMode =
          if (config.layer == WatermarkLayer.BEHIND) PDPageContentStream.AppendMode.PREPEND
          else PDPageContentStream.AppendMode.APPEND
        val font = PdfDrawingHelpers.resolveFont(config.fontFamily, bold = config.bold)
        val safeText = PdfDrawingHelpers.sanitizeWinAnsi(config.text.ifBlank { "WATERMARK" })
        val (r, g, b) = PdfDrawingHelpers.argbToRgbInt(config.colorArgb)
        val gs =
          PDExtendedGraphicsState().apply {
            nonStrokingAlphaConstant = config.opacity.coerceIn(0.04f, 1f)
            strokingAlphaConstant = config.opacity.coerceIn(0.04f, 1f)
          }

        for (pIdx in 0 until totalPages) {
          if (isCancelled()) error("Cancelled")
          if (pIdx !in targetPages) continue
          val page = doc.getPage(pIdx)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)
          val visToPdf = PdfCoordinateMapper.visualToPdfSpaceMatrix(box, page.rotation)

          val positions =
            if (config.tiled) {
              listOf(
                0.22f to 0.22f, 0.72f to 0.22f,
                0.50f to 0.50f,
                0.22f to 0.78f, 0.72f to 0.78f,
              )
            } else {
              val nx = (config.customX ?: config.anchor.nx).coerceIn(0.05f, 0.95f)
              val ny = (config.customY ?: config.anchor.ny).coerceIn(0.05f, 0.95f)
              listOf(nx to ny)
            }

          PDPageContentStream(doc, page, appendMode, true, true).use { cs ->
            cs.saveGraphicsState()
            cs.transform(visToPdf)
            cs.setGraphicsStateParameters(gs)
            cs.setNonStrokingColor(r, g, b)

            for ((nx, ny) in positions) {
              val cx = nx * visW
              val cy = (1f - ny) * visH
              cs.saveGraphicsState()
              cs.transform(Matrix.getTranslateInstance(cx, cy))
              cs.transform(Matrix.getRotateInstance(Math.toRadians(-config.rotationDegrees.toDouble()), 0f, 0f))

              if (config.isImage && imageXObject != null) {
                val aspect =
                  if (imageXObject.height > 0) imageXObject.width.toFloat() / imageXObject.height.toFloat() else 1f
                val drawW = (visW * config.imageScaleFraction.coerceIn(0.08f, 0.9f)) * (if (config.tiled) 0.55f else 1f)
                val drawH = drawW / aspect.coerceAtLeast(0.1f)
                cs.drawImage(imageXObject, -drawW / 2f, -drawH / 2f, drawW, drawH)
              } else {
                val sizePt = config.fontSizePt.coerceIn(8f, 160f) * (if (config.tiled) 0.65f else 1f)
                val textW = runCatching { font.getStringWidth(safeText) / 1000f * sizePt }.getOrDefault(sizePt * safeText.length * 0.5f)
                cs.beginText()
                cs.setFont(font, sizePt)
                cs.newLineAtOffset(-textW / 2f, -sizePt * 0.35f)
                cs.showText(safeText)
                cs.endText()
              }

              cs.restoreGraphicsState()
            }
            cs.restoreGraphicsState()
          }
          stampedCount++
          onProgress(
            ToolExecutionProgress(
              fraction = 0.1f + 0.8f * ((pIdx + 1f) / totalPages.coerceAtLeast(1)),
              statusMessage = "Watermarking page ${pIdx + 1} of $totalPages…",
            )
          )
        }

        onProgress(ToolExecutionProgress(0.95f, "Saving watermarked PDF…"))
        doc.save(outputFile)
      }
      stampedCount
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 6. Add Page Numbers (6 positions, 5 formats including Roman, skip first)
// ─────────────────────────────────────────────────────────────────────────────

enum class PageNumberPosition(val label: String) {
  TOP_LEFT("Top Left"),
  TOP_CENTER("Top Center"),
  TOP_RIGHT("Top Right"),
  BOTTOM_LEFT("Bottom Left"),
  BOTTOM_CENTER("Bottom Center"),
  BOTTOM_RIGHT("Bottom Right"),
}

enum class PageNumberFormat(val label: String) {
  PLAIN("1"),
  PAGE_N("Page 1"),
  PAGE_N_OF_TOTAL("Page 1 of N"),
  ROMAN_LOWER("i, ii, iii"),
  ROMAN_UPPER("I, II, III"),
}

object PageNumberFormatter {
  fun format(
    number: Int,
    total: Int,
    format: PageNumberFormat,
  ): String =
    when (format) {
      PageNumberFormat.PLAIN -> number.toString()
      PageNumberFormat.PAGE_N -> "Page $number"
      PageNumberFormat.PAGE_N_OF_TOTAL -> "Page $number of $total"
      PageNumberFormat.ROMAN_LOWER -> toRoman(number).lowercase(Locale.US)
      PageNumberFormat.ROMAN_UPPER -> toRoman(number)
    }

  fun toRoman(value: Int): String {
    if (value <= 0) return value.toString()
    var n = value
    val numerals =
      listOf(
        1000 to "M", 900 to "CM", 500 to "D", 400 to "CD",
        100 to "C", 90 to "XC", 50 to "L", 40 to "XL",
        10 to "X", 9 to "IX", 5 to "V", 4 to "IV", 1 to "I",
      )
    val sb = StringBuilder()
    for ((arabic, roman) in numerals) {
      while (n >= arabic) {
        sb.append(roman)
        n -= arabic
      }
    }
    return sb.toString()
  }
}

data class PageNumberConfig(
  val position: PageNumberPosition = PageNumberPosition.BOTTOM_CENTER,
  val format: PageNumberFormat = PageNumberFormat.PAGE_N_OF_TOTAL,
  val startNumber: Int = 1,
  val fontFamily: PdfStandardFontFamily = PdfStandardFontFamily.HELVETICA,
  val fontSizePt: Float = 11f,
  val colorArgb: Int = 0xFF334155.toInt(),
  val marginPt: Float = 28f,
  val skipFirstPage: Boolean = false,
  val pageRange: String = "",
)

@Singleton
class AddPageNumbersUseCase @Inject constructor() {

  suspend fun applyPageNumbers(
    inputFile: File,
    outputFile: File,
    config: PageNumberConfig,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): Int =
    withContext(Dispatchers.IO) {
      var numberedCount = 0
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val totalPages = doc.numberOfPages
        val targetPages = PageRangeParser.parseZeroBasedOrThrow(config.pageRange, totalPages).toSet()

        val font = PdfDrawingHelpers.resolveFont(config.fontFamily)
        val (r, g, b) = PdfDrawingHelpers.argbToRgbInt(config.colorArgb)
        val totalDisplayed = (totalPages - (if (config.skipFirstPage) 1 else 0)).coerceAtLeast(1) + (config.startNumber - 1)

        var seq = config.startNumber
        for (pIdx in 0 until totalPages) {
          if (isCancelled()) error("Cancelled")
          if (config.skipFirstPage && pIdx == 0) continue
          if (pIdx !in targetPages) {
            seq++
            continue
          }

          val page = doc.getPage(pIdx)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)
          val visToPdf = PdfCoordinateMapper.visualToPdfSpaceMatrix(box, page.rotation)
          val label = PageNumberFormatter.format(seq, totalDisplayed, config.format)
          val textW = runCatching { font.getStringWidth(label) / 1000f * config.fontSizePt }.getOrDefault(40f)
          val m = config.marginPt.coerceIn(8f, 120f)

          val tx =
            when (config.position) {
              PageNumberPosition.TOP_LEFT, PageNumberPosition.BOTTOM_LEFT -> m
              PageNumberPosition.TOP_CENTER, PageNumberPosition.BOTTOM_CENTER -> (visW - textW) / 2f
              PageNumberPosition.TOP_RIGHT, PageNumberPosition.BOTTOM_RIGHT -> (visW - m - textW).coerceAtLeast(m)
            }
          val ty =
            when (config.position) {
              PageNumberPosition.TOP_LEFT, PageNumberPosition.TOP_CENTER, PageNumberPosition.TOP_RIGHT ->
                (visH - m - config.fontSizePt).coerceAtLeast(m)
              PageNumberPosition.BOTTOM_LEFT, PageNumberPosition.BOTTOM_CENTER, PageNumberPosition.BOTTOM_RIGHT -> m
            }

          PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            cs.transform(visToPdf)
            cs.setNonStrokingColor(r, g, b)
            cs.beginText()
            cs.setFont(font, config.fontSizePt)
            cs.newLineAtOffset(tx, ty)
            cs.showText(PdfDrawingHelpers.sanitizeWinAnsi(label))
            cs.endText()
            cs.restoreGraphicsState()
          }
          numberedCount++
          seq++
          onProgress(
            ToolExecutionProgress(
              fraction = 0.1f + 0.85f * ((pIdx + 1f) / totalPages.coerceAtLeast(1)),
              statusMessage = "Numbering page ${pIdx + 1} of $totalPages…",
            )
          )
        }

        doc.save(outputFile)
      }
      numberedCount
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 7. Add Header & Footer (Token replacement + Live Preview)
// ─────────────────────────────────────────────────────────────────────────────

object HeaderFooterTokenFormatter {
  fun resolve(
    template: String,
    pageNumber: Int,
    totalPages: Int,
    fileName: String,
    title: String,
    dateText: String = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date()),
  ): String {
    if (template.isEmpty()) return ""
    return template
      .replace("{page}", pageNumber.toString(), ignoreCase = true)
      .replace("{total}", totalPages.toString(), ignoreCase = true)
      .replace("{date}", dateText, ignoreCase = true)
      .replace("{filename}", fileName, ignoreCase = true)
      .replace("{title}", title.ifBlank { fileName.substringBeforeLast('.') }, ignoreCase = true)
  }
}

data class HeaderFooterConfig(
  val headerLeft: String = "",
  val headerCenter: String = "{title}",
  val headerRight: String = "{date}",
  val footerLeft: String = "{filename}",
  val footerCenter: String = "",
  val footerRight: String = "Page {page} of {total}",
  val fontFamily: PdfStandardFontFamily = PdfStandardFontFamily.HELVETICA,
  val fontSizePt: Float = 10f,
  val colorArgb: Int = 0xFF334155.toInt(),
  val marginPt: Float = 28f,
  val pageRange: String = "",
)

@Singleton
class AddHeaderFooterUseCase @Inject constructor() {

  suspend fun applyHeaderFooter(
    inputFile: File,
    outputFile: File,
    displayName: String,
    config: HeaderFooterConfig,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val total = doc.numberOfPages
        val targetPages = PageRangeParser.parseZeroBasedOrThrow(config.pageRange, total).toSet()
        val docTitle = doc.documentInformation?.title.orEmpty()
        val dateStr = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
        val font = PdfDrawingHelpers.resolveFont(config.fontFamily)
        val (r, g, b) = PdfDrawingHelpers.argbToRgbInt(config.colorArgb)
        val m = config.marginPt.coerceIn(10f, 120f)

        for (pIdx in 0 until total) {
          if (isCancelled()) error("Cancelled")
          if (pIdx !in targetPages) continue
          val page = doc.getPage(pIdx)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)
          val visToPdf = PdfCoordinateMapper.visualToPdfSpaceMatrix(box, page.rotation)

          fun drawSlot(template: String, align: PdfTextAlign, isHeader: Boolean) {
            if (template.isBlank()) return
            val resolved =
              PdfDrawingHelpers.sanitizeWinAnsi(
                HeaderFooterTokenFormatter.resolve(
                  template = template,
                  pageNumber = pIdx + 1,
                  totalPages = total,
                  fileName = displayName,
                  title = docTitle,
                  dateText = dateStr,
                )
              )
            val textW = runCatching { font.getStringWidth(resolved) / 1000f * config.fontSizePt }.getOrDefault(40f)
            val x =
              when (align) {
                PdfTextAlign.LEFT -> m
                PdfTextAlign.CENTER -> (visW - textW) / 2f
                PdfTextAlign.RIGHT -> (visW - m - textW).coerceAtLeast(m)
              }
            val y = if (isHeader) (visH - m - config.fontSizePt).coerceAtLeast(m) else m
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
              cs.saveGraphicsState()
              cs.transform(visToPdf)
              cs.setNonStrokingColor(r, g, b)
              cs.beginText()
              cs.setFont(font, config.fontSizePt)
              cs.newLineAtOffset(x, y)
              cs.showText(resolved)
              cs.endText()
              cs.restoreGraphicsState()
            }
          }

          drawSlot(config.headerLeft, PdfTextAlign.LEFT, true)
          drawSlot(config.headerCenter, PdfTextAlign.CENTER, true)
          drawSlot(config.headerRight, PdfTextAlign.RIGHT, true)
          drawSlot(config.footerLeft, PdfTextAlign.LEFT, false)
          drawSlot(config.footerCenter, PdfTextAlign.CENTER, false)
          drawSlot(config.footerRight, PdfTextAlign.RIGHT, false)

          onProgress(
            ToolExecutionProgress(
              fraction = 0.1f + 0.85f * ((pIdx + 1f) / total.coerceAtLeast(1)),
              statusMessage = "Adding header & footer to page ${pIdx + 1} of $total…",
            )
          )
        }

        doc.save(outputFile)
      }
      outputFile
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 8. PDF Overlay / Underlay (Second PDF mapped across pages with opacity)
// ─────────────────────────────────────────────────────────────────────────────

enum class OverlayMappingMode(val label: String) {
  ALL_PAGES_FIRST("First overlay page on all"),
  FIRST_PAGE_ONLY("First page only"),
  REPEAT("Repeat overlay pages"),
  ONE_TO_ONE("1-to-1 matching pages"),
}

data class PdfOverlayConfig(
  val isUnderlay: Boolean = false,
  val mappingMode: OverlayMappingMode = OverlayMappingMode.ALL_PAGES_FIRST,
  val opacity: Float = 0.7f,
  val pageRange: String = "",
)

@Singleton
class PdfOverlayUseCase @Inject constructor() {

  suspend fun applyOverlay(
    baseFile: File,
    overlayFile: File,
    outputFile: File,
    config: PdfOverlayConfig,
    basePassword: String? = null,
    overlayPassword: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(ToolExecutionProgress(0.05f, "Loading base and overlay PDFs…"))
      PdfDrawingHelpers.loadDocument(baseFile, basePassword).use { baseDoc ->
        baseDoc.isAllSecurityToBeRemoved = true
        PdfDrawingHelpers.loadDocument(overlayFile, overlayPassword).use { overlayDoc ->
          overlayDoc.isAllSecurityToBeRemoved = true
          val totalBase = baseDoc.numberOfPages
          val totalOverlay = overlayDoc.numberOfPages
          require(totalOverlay > 0) { "Overlay PDF contains no pages." }

          val targetPages = PageRangeParser.parseZeroBasedOrThrow(config.pageRange, totalBase).toSet()

          val layerUtility = LayerUtility(baseDoc)
          val importedForms =
            (0 until totalOverlay).map { idx -> layerUtility.importPageAsForm(overlayDoc, idx) }

          val appendMode =
            if (config.isUnderlay) PDPageContentStream.AppendMode.PREPEND
            else PDPageContentStream.AppendMode.APPEND
          val gs =
            PDExtendedGraphicsState().apply {
              nonStrokingAlphaConstant = config.opacity.coerceIn(0.05f, 1f)
              strokingAlphaConstant = config.opacity.coerceIn(0.05f, 1f)
            }

          for (pIdx in 0 until totalBase) {
            if (isCancelled()) error("Cancelled")
            if (pIdx !in targetPages) continue
            val overlayIdx: Int =
              when (config.mappingMode) {
                OverlayMappingMode.ALL_PAGES_FIRST -> 0
                OverlayMappingMode.FIRST_PAGE_ONLY -> if (pIdx == 0) 0 else continue
                OverlayMappingMode.REPEAT -> pIdx % totalOverlay
                OverlayMappingMode.ONE_TO_ONE -> if (pIdx < totalOverlay) pIdx else continue
              }

            val page: PDPage = baseDoc.getPage(pIdx)
            val baseBox = PdfCoordinateMapper.effectiveBox(page)
            val form = importedForms[overlayIdx]
            val formBox = form.bBox
            val scaleX = if (formBox.width > 0f) baseBox.width / formBox.width else 1f
            val scaleY = if (formBox.height > 0f) baseBox.height / formBox.height else 1f

            PDPageContentStream(baseDoc, page, appendMode, true, true).use { cs ->
              cs.saveGraphicsState()
              cs.setGraphicsStateParameters(gs)
              cs.transform(
                Matrix(
                  scaleX,
                  0f,
                  0f,
                  scaleY,
                  baseBox.lowerLeftX - formBox.lowerLeftX * scaleX,
                  baseBox.lowerLeftY - formBox.lowerLeftY * scaleY,
                )
              )
              cs.drawForm(form)
              cs.restoreGraphicsState()
            }

            onProgress(
              ToolExecutionProgress(
                fraction = 0.15f + 0.8f * ((pIdx + 1f) / totalBase.coerceAtLeast(1)),
                statusMessage = "Composing page ${pIdx + 1} of $totalBase…",
              )
            )
          }

          baseDoc.save(outputFile)
        }
      }
      outputFile
    }
}
