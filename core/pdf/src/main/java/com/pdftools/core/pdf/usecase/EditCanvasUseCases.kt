package com.pdftools.core.pdf.usecase

import android.graphics.BitmapFactory
import com.pdftools.core.pdf.NormalizedPoint
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfCoordinateMapper
import com.pdftools.core.pdf.ToolExecutionProgress
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.LosslessFactory
import com.tom_roush.pdfbox.pdmodel.graphics.state.PDExtendedGraphicsState
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLine
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationRubberStamp
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationSquareCircle
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationText
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.StringWriter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.hypot
import kotlin.math.sin

// ─────────────────────────────────────────────────────────────────────────────
// Shared font & color helpers for Edit PDF / Stamps / Page Numbers / Headers
// ─────────────────────────────────────────────────────────────────────────────

enum class PdfStandardFontFamily(val label: String) {
  HELVETICA("Helvetica"),
  TIMES("Times"),
  COURIER("Courier"),
}

enum class PdfTextAlign(val label: String) {
  LEFT("Left"),
  CENTER("Center"),
  RIGHT("Right"),
}

object PdfDrawingHelpers {
  fun resolveFont(
    family: PdfStandardFontFamily,
    bold: Boolean = false,
    italic: Boolean = false,
  ): PDFont =
    when (family) {
      PdfStandardFontFamily.HELVETICA ->
        when {
          bold && italic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
          bold -> PDType1Font.HELVETICA_BOLD
          italic -> PDType1Font.HELVETICA_OBLIQUE
          else -> PDType1Font.HELVETICA
        }
      PdfStandardFontFamily.TIMES ->
        when {
          bold && italic -> PDType1Font.TIMES_BOLD_ITALIC
          bold -> PDType1Font.TIMES_BOLD
          italic -> PDType1Font.TIMES_ITALIC
          else -> PDType1Font.TIMES_ROMAN
        }
      PdfStandardFontFamily.COURIER ->
        when {
          bold && italic -> PDType1Font.COURIER_BOLD_OBLIQUE
          bold -> PDType1Font.COURIER_BOLD
          italic -> PDType1Font.COURIER_OBLIQUE
          else -> PDType1Font.COURIER
        }
    }

  fun matchFontFamily(pdfFontName: String?): PdfStandardFontFamily {
    val lower = pdfFontName.orEmpty().lowercase()
    return when {
      lower.contains("courier") || lower.contains("mono") || lower.contains("consola") ->
        PdfStandardFontFamily.COURIER
      lower.contains("times") || lower.contains("serif") || lower.contains("georgia") || lower.contains("garamond") ->
        PdfStandardFontFamily.TIMES
      else -> PdfStandardFontFamily.HELVETICA
    }
  }

  fun sanitizeWinAnsi(text: String): String =
    buildString(text.length) {
      for (ch in text) {
        when {
          ch == '\u2014' || ch == '\u2013' -> append('-')
          ch == '\u2018' || ch == '\u2019' -> append('\'')
          ch == '\u201C' || ch == '\u201D' -> append('"')
          ch == '\u2026' -> append("...")
          ch.code in 32..255 -> append(ch)
          ch == '\n' || ch == '\t' -> append(' ')
          else -> append('?')
        }
      }
    }

  fun argbToRgbInt(argb: Int): Triple<Int, Int, Int> =
    Triple((argb shr 16) and 0xFF, (argb shr 8) and 0xFF, argb and 0xFF)

  fun argbToPdColor(argb: Int): PDColor {
    val (r, g, b) = argbToRgbInt(argb)
    return PDColor(floatArrayOf(r / 255f, g / 255f, b / 255f), PDDeviceRGB.INSTANCE)
  }

  fun loadDocument(file: File, password: String?): PDDocument =
    if (!password.isNullOrEmpty()) {
      PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly())
    } else {
      PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 1. Edit PDF (Add Text, Images, Shapes, Freehand, Highlight, Whiteout, Edit Existing Text)
// ─────────────────────────────────────────────────────────────────────────────

enum class PdfEditShapeType { LINE, ARROW, RECTANGLE, ELLIPSE }

sealed interface PdfEditElement {
  val id: String
  val pageIndex: Int

  data class TextBox(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    val rect: NormalizedRect,
    val text: String,
    val fontFamily: PdfStandardFontFamily = PdfStandardFontFamily.HELVETICA,
    val fontSizePt: Float = 14f,
    val colorArgb: Int = 0xFF111827.toInt(),
    val bold: Boolean = false,
    val italic: Boolean = false,
    val alignment: PdfTextAlign = PdfTextAlign.LEFT,
    val rotationDegrees: Float = 0f,
    val whiteoutBackground: Boolean = false,
  ) : PdfEditElement

  data class ImageBox(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    val rect: NormalizedRect,
    val imageFilePath: String,
    val rotationDegrees: Float = 0f,
  ) : PdfEditElement

  data class ShapeElement(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    val rect: NormalizedRect,
    val shapeType: PdfEditShapeType,
    val strokeColorArgb: Int = 0xFF1565D8.toInt(),
    val strokeWidthPt: Float = 2f,
    val fillColorArgb: Int? = null,
    val rotationDegrees: Float = 0f,
  ) : PdfEditElement

  data class FreehandInk(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    val points: List<NormalizedPoint>,
    val colorArgb: Int = 0xFF1565D8.toInt(),
    val strokeWidthPt: Float = 2.5f,
  ) : PdfEditElement

  data class HighlightBox(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    val rect: NormalizedRect,
    val colorArgb: Int = 0xFFFDE047.toInt(),
    val opacity: Float = 0.38f,
  ) : PdfEditElement

  data class WhiteoutBox(
    override val id: String = UUID.randomUUID().toString(),
    override val pageIndex: Int,
    val rect: NormalizedRect,
  ) : PdfEditElement
}

/** Detected existing text run on a page for approximate in-place text editing. */
data class DetectedTextRun(
  val id: String = UUID.randomUUID().toString(),
  val pageIndex: Int,
  val text: String,
  val rect: NormalizedRect,
  val fontName: String,
  val matchedFamily: PdfStandardFontFamily,
  val fontSizePt: Float,
  val bold: Boolean,
  val italic: Boolean,
)

@Singleton
class EditPdfUseCase @Inject constructor() {

  /**
   * Detects text lines on [pageIndex] with bounding boxes normalized to visual screen space
   * so users can tap an existing line to cover & replace it with closest-matching font.
   */
  suspend fun detectTextRuns(
    inputFile: File,
    pageIndex: Int,
    password: String? = null,
  ): List<DetectedTextRun> =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        if (pageIndex !in 0 until doc.numberOfPages) return@withContext emptyList()
        val page = doc.getPage(pageIndex)
        val box = PdfCoordinateMapper.effectiveBox(page)
        val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)
        val runs = mutableListOf<DetectedTextRun>()

        val stripper =
          object : PDFTextStripper() {
            override fun writeString(string: String, textPositions: MutableList<TextPosition>) {
              val trimmed = string.trim()
              if (trimmed.isEmpty() || textPositions.isEmpty()) return
              var minX = Float.MAX_VALUE
              var minY = Float.MAX_VALUE
              var maxX = Float.MIN_VALUE
              var maxY = Float.MIN_VALUE
              for (tp in textPositions) {
                minX = minOf(minX, tp.xDirAdj)
                maxX = maxOf(maxX, tp.xDirAdj + tp.widthDirAdj)
                minY = minOf(minY, tp.yDirAdj - tp.heightDir)
                maxY = maxOf(maxY, tp.yDirAdj + (tp.heightDir * 0.25f))
              }
              val first = textPositions.first()
              val fontName = first.font?.name.orEmpty()
              val normRect =
                NormalizedRect(
                  left = (minX / visW.coerceAtLeast(1f)).coerceIn(0f, 1f),
                  top = (minY / visH.coerceAtLeast(1f)).coerceIn(0f, 1f),
                  right = (maxX / visW.coerceAtLeast(1f)).coerceIn(0f, 1f),
                  bottom = (maxY / visH.coerceAtLeast(1f)).coerceIn(0f, 1f),
                )
              if (normRect.width > 0.005f && normRect.height > 0.005f) {
                runs.add(
                  DetectedTextRun(
                    pageIndex = pageIndex,
                    text = trimmed,
                    rect = normRect,
                    fontName = fontName,
                    matchedFamily = PdfDrawingHelpers.matchFontFamily(fontName),
                    fontSizePt = first.fontSizeInPt.takeIf { it in 4f..144f } ?: 12f,
                    bold = fontName.contains("Bold", ignoreCase = true),
                    italic = fontName.contains("Italic", ignoreCase = true) || fontName.contains("Oblique", ignoreCase = true),
                  )
                )
              }
            }
          }
        stripper.startPage = pageIndex + 1
        stripper.endPage = pageIndex + 1
        stripper.writeText(doc, StringWriter())
        runs
      }
    }

  suspend fun applyEdits(
    inputFile: File,
    outputFile: File,
    elements: List<PdfEditElement>,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(ToolExecutionProgress(0.05f, "Opening document…"))
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val grouped = elements.groupBy { it.pageIndex }
        val pages = grouped.keys.sorted()
        pages.forEachIndexed { idx, pageIdx ->
          if (isCancelled()) error("Cancelled")
          if (pageIdx !in 0 until doc.numberOfPages) return@forEachIndexed
          val page = doc.getPage(pageIdx)
          val pageElements = grouped[pageIdx].orEmpty()
          renderElementsToPage(doc, page, pageElements)
          onProgress(
            ToolExecutionProgress(
              fraction = 0.1f + 0.8f * ((idx + 1f) / pages.size.coerceAtLeast(1)),
              statusMessage = "Applying edits to page ${pageIdx + 1}…",
            )
          )
        }
        onProgress(ToolExecutionProgress(0.95f, "Saving edited PDF…"))
        doc.save(outputFile)
      }
      outputFile
    }

  private fun renderElementsToPage(
    doc: PDDocument,
    page: PDPage,
    elements: List<PdfEditElement>,
  ) {
    val box = PdfCoordinateMapper.effectiveBox(page)
    val rot = page.rotation
    val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, rot)
    val visToPdf = PdfCoordinateMapper.visualToPdfSpaceMatrix(box, rot)

    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
      cs.saveGraphicsState()
      cs.transform(visToPdf)

      for (el in elements) {
        when (el) {
          is PdfEditElement.WhiteoutBox -> {
            val r = el.rect.clamped()
            val x = r.left * visW
            val y = (1f - r.bottom) * visH
            val w = r.width * visW
            val h = r.height * visH
            cs.saveGraphicsState()
            cs.setNonStrokingColor(255, 255, 255)
            cs.addRect(x, y, w, h)
            cs.fill()
            cs.restoreGraphicsState()
          }
          is PdfEditElement.HighlightBox -> {
            val r = el.rect.clamped()
            val x = r.left * visW
            val y = (1f - r.bottom) * visH
            val w = r.width * visW
            val h = r.height * visH
            val (cr, cg, cb) = PdfDrawingHelpers.argbToRgbInt(el.colorArgb)
            cs.saveGraphicsState()
            val gs = PDExtendedGraphicsState().apply { nonStrokingAlphaConstant = el.opacity.coerceIn(0.05f, 1f) }
            cs.setGraphicsStateParameters(gs)
            cs.setNonStrokingColor(cr, cg, cb)
            cs.addRect(x, y, w, h)
            cs.fill()
            cs.restoreGraphicsState()
          }
          is PdfEditElement.TextBox -> {
            val r = el.rect.clamped()
            val x = r.left * visW
            val y = (1f - r.bottom) * visH
            val w = (r.width * visW).coerceAtLeast(10f)
            val h = (r.height * visH).coerceAtLeast(el.fontSizePt)
            cs.saveGraphicsState()
            if (abs(el.rotationDegrees) > 0.01f) {
              val cx = x + w / 2f
              val cy = y + h / 2f
              cs.transform(Matrix.getTranslateInstance(cx, cy))
              cs.transform(Matrix.getRotateInstance(Math.toRadians(-el.rotationDegrees.toDouble()), 0f, 0f))
              cs.transform(Matrix.getTranslateInstance(-cx, -cy))
            }
            if (el.whiteoutBackground) {
              cs.setNonStrokingColor(255, 255, 255)
              cs.addRect(x - 1f, y - 1f, w + 2f, h + 2f)
              cs.fill()
            }
            val font = PdfDrawingHelpers.resolveFont(el.fontFamily, el.bold, el.italic)
            val (cr, cg, cb) = PdfDrawingHelpers.argbToRgbInt(el.colorArgb)
            cs.setNonStrokingColor(cr, cg, cb)
            val lines = el.text.split('\n').map { PdfDrawingHelpers.sanitizeWinAnsi(it) }
            val lineHeight = el.fontSizePt * 1.2f
            lines.forEachIndexed { lineIdx, lineText ->
              val textW = runCatching { font.getStringWidth(lineText) / 1000f * el.fontSizePt }.getOrDefault(0f)
              val tx =
                when (el.alignment) {
                  PdfTextAlign.LEFT -> x
                  PdfTextAlign.CENTER -> x + ((w - textW) / 2f).coerceAtLeast(0f)
                  PdfTextAlign.RIGHT -> x + (w - textW).coerceAtLeast(0f)
                }
              val ty = (y + h - el.fontSizePt) - (lineIdx * lineHeight)
              cs.beginText()
              cs.setFont(font, el.fontSizePt)
              cs.newLineAtOffset(tx, ty)
              cs.showText(lineText)
              cs.endText()
            }
            cs.restoreGraphicsState()
          }
          is PdfEditElement.ImageBox -> {
            val imgFile = File(el.imageFilePath)
            if (imgFile.exists()) {
              val bmp = BitmapFactory.decodeFile(imgFile.absolutePath)
              if (bmp != null) {
                try {
                  val pdImg =
                    if (bmp.hasAlpha()) LosslessFactory.createFromImage(doc, bmp)
                    else JPEGFactory.createFromImage(doc, bmp, 0.9f)
                  val r = el.rect.clamped()
                  val x = r.left * visW
                  val y = (1f - r.bottom) * visH
                  val w = r.width * visW
                  val h = r.height * visH
                  cs.saveGraphicsState()
                  if (abs(el.rotationDegrees) > 0.01f) {
                    val cx = x + w / 2f
                    val cy = y + h / 2f
                    cs.transform(Matrix.getTranslateInstance(cx, cy))
                    cs.transform(Matrix.getRotateInstance(Math.toRadians(-el.rotationDegrees.toDouble()), 0f, 0f))
                    cs.transform(Matrix.getTranslateInstance(-cx, -cy))
                  }
                  cs.drawImage(pdImg, x, y, w, h)
                  cs.restoreGraphicsState()
                } finally {
                  bmp.recycle()
                }
              }
            }
          }
          is PdfEditElement.ShapeElement -> {
            val r = el.rect.clamped()
            val x = r.left * visW
            val y = (1f - r.bottom) * visH
            val w = r.width * visW
            val h = r.height * visH
            val (sr, sg, sb) = PdfDrawingHelpers.argbToRgbInt(el.strokeColorArgb)
            cs.saveGraphicsState()
            if (abs(el.rotationDegrees) > 0.01f) {
              val cx = x + w / 2f
              val cy = y + h / 2f
              cs.transform(Matrix.getTranslateInstance(cx, cy))
              cs.transform(Matrix.getRotateInstance(Math.toRadians(-el.rotationDegrees.toDouble()), 0f, 0f))
              cs.transform(Matrix.getTranslateInstance(-cx, -cy))
            }
            cs.setStrokingColor(sr, sg, sb)
            cs.setLineWidth(el.strokeWidthPt.coerceAtLeast(0.5f))
            when (el.shapeType) {
              PdfEditShapeType.RECTANGLE -> {
                if (el.fillColorArgb != null) {
                  val (fr, fg, fb) = PdfDrawingHelpers.argbToRgbInt(el.fillColorArgb)
                  cs.setNonStrokingColor(fr, fg, fb)
                  cs.addRect(x, y, w, h)
                  cs.fillAndStroke()
                } else {
                  cs.addRect(x, y, w, h)
                  cs.stroke()
                }
              }
              PdfEditShapeType.ELLIPSE -> {
                drawEllipsePath(cs, x + w / 2f, y + h / 2f, w / 2f, h / 2f)
                if (el.fillColorArgb != null) {
                  val (fr, fg, fb) = PdfDrawingHelpers.argbToRgbInt(el.fillColorArgb)
                  cs.setNonStrokingColor(fr, fg, fb)
                  cs.fillAndStroke()
                } else {
                  cs.stroke()
                }
              }
              PdfEditShapeType.LINE, PdfEditShapeType.ARROW -> {
                val x1 = x
                val y1 = y + h
                val x2 = x + w
                val y2 = y
                cs.moveTo(x1, y1)
                cs.lineTo(x2, y2)
                if (el.shapeType == PdfEditShapeType.ARROW) {
                  val dx = x2 - x1
                  val dy = y2 - y1
                  val len = hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
                  val ux = dx / len
                  val uy = dy / len
                  val head = (el.strokeWidthPt * 4.5f).coerceIn(8f, 22f)
                  cs.moveTo(x2, y2)
                  cs.lineTo(x2 - ux * head - uy * (head * 0.5f), y2 - uy * head + ux * (head * 0.5f))
                  cs.moveTo(x2, y2)
                  cs.lineTo(x2 - ux * head + uy * (head * 0.5f), y2 - uy * head - ux * (head * 0.5f))
                }
                cs.stroke()
              }
            }
            cs.restoreGraphicsState()
          }
          is PdfEditElement.FreehandInk -> {
            if (el.points.size >= 2) {
              val (sr, sg, sb) = PdfDrawingHelpers.argbToRgbInt(el.colorArgb)
              cs.saveGraphicsState()
              cs.setStrokingColor(sr, sg, sb)
              cs.setLineWidth(el.strokeWidthPt.coerceAtLeast(0.5f))
              cs.setLineCapStyle(1)
              cs.setLineJoinStyle(1)
              el.points.forEachIndexed { idx, pt ->
                val px = pt.x * visW
                val py = (1f - pt.y) * visH
                if (idx == 0) cs.moveTo(px, py) else cs.lineTo(px, py)
              }
              cs.stroke()
              cs.restoreGraphicsState()
            }
          }
        }
      }

      cs.restoreGraphicsState()
    }
  }

  private fun drawEllipsePath(cs: PDPageContentStream, cx: Float, cy: Float, rx: Float, ry: Float) {
    val k = 0.55228475f
    val ox = rx * k
    val oy = ry * k
    cs.moveTo(cx - rx, cy)
    cs.curveTo(cx - rx, cy + oy, cx - ox, cy + ry, cx, cy + ry)
    cs.curveTo(cx + ox, cy + ry, cx + rx, cy + oy, cx + rx, cy)
    cs.curveTo(cx + rx, cy - oy, cx + ox, cy - ry, cx, cy - ry)
    cs.curveTo(cx - ox, cy - ry, cx - rx, cy - oy, cx - rx, cy)
    cs.closePath()
  }
}

// ─────────────────────────────────────────────────────────────────────────────
// 2. Annotate PDF (Real non-flattened PDF Annotations)
// ─────────────────────────────────────────────────────────────────────────────

enum class PdfAnnotationKind(val label: String) {
  HIGHLIGHT("Highlight"),
  UNDERLINE("Underline"),
  STRIKEOUT("Strikeout"),
  SQUIGGLY("Squiggly"),
  STICKY_NOTE("Sticky Note"),
  FREE_TEXT("Free Text"),
  INK("Ink"),
  STAMP_APPROVED("Stamp: Approved"),
  STAMP_DRAFT("Stamp: Draft"),
  STAMP_CONFIDENTIAL("Stamp: Confidential"),
  STAMP_CUSTOM("Stamp: Custom"),
  SHAPE_RECTANGLE("Rectangle"),
  SHAPE_CIRCLE("Circle"),
  SHAPE_LINE("Line"),
}

data class PdfAnnotationDraft(
  val id: String = UUID.randomUUID().toString(),
  val existingIndexOnPage: Int? = null,
  val pageIndex: Int,
  val kind: PdfAnnotationKind,
  val rect: NormalizedRect,
  val contents: String = "",
  val author: String = "PDF Tools",
  val colorArgb: Int = 0xFFFDE047.toInt(),
  val customStampLabel: String = "APPROVED",
  val inkPoints: List<NormalizedPoint> = emptyList(),
  val deleted: Boolean = false,
)

@Singleton
class AnnotatePdfUseCase @Inject constructor() {

  /** Reads all existing annotations in the PDF so the side panel can list, edit, or delete them. */
  suspend fun inspectAnnotations(
    inputFile: File,
    password: String? = null,
  ): List<PdfAnnotationDraft> =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        val result = mutableListOf<PdfAnnotationDraft>()
        for (pIdx in 0 until doc.numberOfPages) {
          val page = doc.getPage(pIdx)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val rot = page.rotation
          page.annotations.forEachIndexed { aIdx, ann ->
            val sub = ann.subtype ?: return@forEachIndexed
            if (sub == "Widget" || sub == "Link") return@forEachIndexed
            val kind =
              when (sub) {
                PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT -> PdfAnnotationKind.HIGHLIGHT
                PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE -> PdfAnnotationKind.UNDERLINE
                PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT -> PdfAnnotationKind.STRIKEOUT
                PDAnnotationTextMarkup.SUB_TYPE_SQUIGGLY -> PdfAnnotationKind.SQUIGGLY
                PDAnnotationText.SUB_TYPE -> PdfAnnotationKind.STICKY_NOTE
                PDAnnotationMarkup.SUB_TYPE_FREETEXT -> PdfAnnotationKind.FREE_TEXT
                PDAnnotationMarkup.SUB_TYPE_INK -> PdfAnnotationKind.INK
                PDAnnotationRubberStamp.SUB_TYPE -> PdfAnnotationKind.STAMP_CUSTOM
                PDAnnotationSquareCircle.SUB_TYPE_CIRCLE -> PdfAnnotationKind.SHAPE_CIRCLE
                PDAnnotationLine.SUB_TYPE -> PdfAnnotationKind.SHAPE_LINE
                else -> PdfAnnotationKind.SHAPE_RECTANGLE
              }
            val norm =
              ann.rectangle?.let { PdfCoordinateMapper.pdfRectToNormalized(it, box, rot) }
                ?: NormalizedRect(0.1f, 0.1f, 0.3f, 0.16f)
            val colorInt =
              ann.color?.components?.let { c ->
                when (c.size) {
                  3 -> (0xFF shl 24) or ((c[0] * 255).toInt() shl 16) or ((c[1] * 255).toInt() shl 8) or (c[2] * 255).toInt()
                  1 -> {
                    val g = (c[0] * 255).toInt()
                    (0xFF shl 24) or (g shl 16) or (g shl 8) or g
                  }
                  else -> 0xFFFDE047.toInt()
                }
              } ?: 0xFFFDE047.toInt()
            result.add(
              PdfAnnotationDraft(
                existingIndexOnPage = aIdx,
                pageIndex = pIdx,
                kind = kind,
                rect = norm,
                contents = ann.contents.orEmpty(),
                author = (ann as? PDAnnotationMarkup)?.titlePopup.orEmpty().ifBlank { "PDF Tools" },
                colorArgb = colorInt,
                customStampLabel = (ann as? PDAnnotationRubberStamp)?.name.orEmpty().ifBlank { "STAMP" },
              )
            )
          }
        }
        result
      }
    }

  /**
   * Saves additions, edits, and deletions as real non-flattened PDF annotations.
   */
  suspend fun saveAnnotations(
    inputFile: File,
    outputFile: File,
    drafts: List<PdfAnnotationDraft>,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(ToolExecutionProgress(0.1f, "Opening document for annotations…"))
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val grouped = drafts.groupBy { it.pageIndex }

        for (pIdx in 0 until doc.numberOfPages) {
          if (isCancelled()) error("Cancelled")
          val pageDrafts = grouped[pIdx] ?: continue
          val page = doc.getPage(pIdx)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val rot = page.rotation
          val existing = page.annotations.toMutableList()

          // Apply deletions & in-place edits on existing annotations
          val toRemoveIndices = mutableSetOf<Int>()
          pageDrafts.filter { it.existingIndexOnPage != null }.forEach { draft ->
            val idx = draft.existingIndexOnPage!!
            if (idx in existing.indices) {
              if (draft.deleted) {
                toRemoveIndices.add(idx)
              } else {
                val ann = existing[idx]
                ann.contents = draft.contents
                ann.color = PdfDrawingHelpers.argbToPdColor(draft.colorArgb)
                ann.rectangle = PdfCoordinateMapper.normalizedRectToPdfRect(draft.rect, box, rot)
                (ann as? PDAnnotationMarkup)?.titlePopup = draft.author
              }
            }
          }
          toRemoveIndices.sortedDescending().forEach { existing.removeAt(it) }

          // Add new real PDF annotations
          pageDrafts.filter { it.existingIndexOnPage == null && !it.deleted }.forEach { draft ->
            existing.add(buildPdAnnotation(draft, box, rot))
          }

          page.annotations = existing
          onProgress(
            ToolExecutionProgress(
              fraction = 0.15f + 0.75f * ((pIdx + 1f) / doc.numberOfPages.coerceAtLeast(1)),
              statusMessage = "Writing annotations on page ${pIdx + 1}…",
            )
          )
        }

        onProgress(ToolExecutionProgress(0.95f, "Saving annotated PDF…"))
        doc.save(outputFile)
      }
      outputFile
    }

  private fun buildPdAnnotation(
    draft: PdfAnnotationDraft,
    box: PDRectangle,
    rotation: Int,
  ): PDAnnotation {
    val pdfRect = PdfCoordinateMapper.normalizedRectToPdfRect(draft.rect, box, rotation)
    val pdColor = PdfDrawingHelpers.argbToPdColor(draft.colorArgb)
    val border = PDBorderStyleDictionary().apply { width = 2f }

    return when (draft.kind) {
      PdfAnnotationKind.HIGHLIGHT,
      PdfAnnotationKind.UNDERLINE,
      PdfAnnotationKind.STRIKEOUT,
      PdfAnnotationKind.SQUIGGLY -> {
        val sub =
          when (draft.kind) {
            PdfAnnotationKind.HIGHLIGHT -> PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT
            PdfAnnotationKind.UNDERLINE -> PDAnnotationTextMarkup.SUB_TYPE_UNDERLINE
            PdfAnnotationKind.STRIKEOUT -> PDAnnotationTextMarkup.SUB_TYPE_STRIKEOUT
            else -> PDAnnotationTextMarkup.SUB_TYPE_SQUIGGLY
          }
        PDAnnotationTextMarkup(sub).apply {
          rectangle = pdfRect
          quadPoints =
            floatArrayOf(
              pdfRect.lowerLeftX, pdfRect.upperRightY,
              pdfRect.upperRightX, pdfRect.upperRightY,
              pdfRect.lowerLeftX, pdfRect.lowerLeftY,
              pdfRect.upperRightX, pdfRect.lowerLeftY,
            )
          color = pdColor
          contents = draft.contents
          titlePopup = draft.author
          isPrinted = true
        }
      }
      PdfAnnotationKind.STICKY_NOTE -> {
        PDAnnotationText().apply {
          rectangle = PDRectangle(pdfRect.lowerLeftX, pdfRect.upperRightY - 24f, 24f, 24f)
          name = PDAnnotationText.NAME_COMMENT
          color = pdColor
          contents = draft.contents.ifBlank { "Note" }
          titlePopup = draft.author
          isPrinted = true
        }
      }
      PdfAnnotationKind.FREE_TEXT -> {
        PDAnnotationMarkup().apply {
          cosObject.setName(COSName.SUBTYPE, PDAnnotationMarkup.SUB_TYPE_FREETEXT)
          rectangle = pdfRect
          color = pdColor
          contents = draft.contents.ifBlank { "Free text" }
          titlePopup = draft.author
          cosObject.setString(COSName.DA, "/Helv 12 Tf 0 0 0 rg")
          isPrinted = true
        }
      }
      PdfAnnotationKind.INK -> {
        PDAnnotationMarkup().apply {
          cosObject.setName(COSName.SUBTYPE, PDAnnotationMarkup.SUB_TYPE_INK)
          rectangle = pdfRect
          color = pdColor
          contents = draft.contents
          titlePopup = draft.author
          borderStyle = border
          val inkList = COSArray()
          val strokeArray = COSArray()
          draft.inkPoints.forEach { pt ->
            val p = PdfCoordinateMapper.normalizedToPdfPoint(pt, box, rotation)
            strokeArray.add(COSFloat(p.x))
            strokeArray.add(COSFloat(p.y))
          }
          inkList.add(strokeArray)
          cosObject.setItem(COSName.getPDFName("InkList"), inkList)
          isPrinted = true
        }
      }
      PdfAnnotationKind.STAMP_APPROVED,
      PdfAnnotationKind.STAMP_DRAFT,
      PdfAnnotationKind.STAMP_CONFIDENTIAL,
      PdfAnnotationKind.STAMP_CUSTOM -> {
        PDAnnotationRubberStamp().apply {
          rectangle = pdfRect
          name =
            when (draft.kind) {
              PdfAnnotationKind.STAMP_APPROVED -> PDAnnotationRubberStamp.NAME_APPROVED
              PdfAnnotationKind.STAMP_DRAFT -> PDAnnotationRubberStamp.NAME_DRAFT
              PdfAnnotationKind.STAMP_CONFIDENTIAL -> PDAnnotationRubberStamp.NAME_CONFIDENTIAL
              else -> draft.customStampLabel.ifBlank { "Custom" }
            }
          color = pdColor
          contents = draft.contents.ifBlank { name }
          titlePopup = draft.author
          isPrinted = true
        }
      }
      PdfAnnotationKind.SHAPE_RECTANGLE,
      PdfAnnotationKind.SHAPE_CIRCLE -> {
        val sub =
          if (draft.kind == PdfAnnotationKind.SHAPE_CIRCLE) PDAnnotationSquareCircle.SUB_TYPE_CIRCLE
          else PDAnnotationSquareCircle.SUB_TYPE_SQUARE
        PDAnnotationSquareCircle(sub).apply {
          rectangle = pdfRect
          color = pdColor
          borderStyle = border
          contents = draft.contents
          titlePopup = draft.author
          isPrinted = true
        }
      }
      PdfAnnotationKind.SHAPE_LINE -> {
        PDAnnotationLine().apply {
          rectangle = pdfRect
          line = floatArrayOf(pdfRect.lowerLeftX, pdfRect.upperRightY, pdfRect.upperRightX, pdfRect.lowerLeftY)
          color = pdColor
          borderStyle = border
          contents = draft.contents
          titlePopup = draft.author
          isPrinted = true
        }
      }
    }
  }
}
