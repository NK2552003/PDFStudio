package com.pdftools.core.pdf.usecase

import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import kotlin.math.min

// ---------------------------------------------------------------------------
// 8. Pages per sheet (N-up)
// ---------------------------------------------------------------------------

enum class SheetPageSize(val widthPt: Float, val heightPt: Float, val label: String) {
  A4(595.28f, 841.89f, "A4"),
  LETTER(612f, 792f, "Letter"),
  LEGAL(612f, 1008f, "Legal"),
  A3(841.89f, 1190.55f, "A3"),
}

enum class SheetOrientation { PORTRAIT, LANDSCAPE }

enum class NupReadingOrder {
  HORIZONTAL_LTR,
  HORIZONTAL_RTL,
  VERTICAL_LTR,
  VERTICAL_RTL,
}

data class PagesPerSheetRequest(
  val inputFile: File,
  val password: String? = null,
  val pagesPerSheet: Int = 4, // 2, 4, 6, 9, 16
  val pageSize: SheetPageSize = SheetPageSize.A4,
  val orientation: SheetOrientation = SheetOrientation.LANDSCAPE,
  val drawBorder: Boolean = true,
  val marginPt: Float = 18f,
  val gutterPt: Float = 10f,
  val readingOrder: NupReadingOrder = NupReadingOrder.HORIZONTAL_LTR,
  val outputFile: File,
)

class PagesPerSheetUseCase @Inject constructor() {

  companion object {
    /** Returns (columns, rows) grid for supported N-up counts. */
    fun gridForN(n: Int, orientation: SheetOrientation): Pair<Int, Int> =
      when (n) {
        2 -> if (orientation == SheetOrientation.LANDSCAPE) 2 to 1 else 1 to 2
        4 -> 2 to 2
        6 -> if (orientation == SheetOrientation.LANDSCAPE) 3 to 2 else 2 to 3
        9 -> 3 to 3
        16 -> 4 to 4
        else -> 2 to 2
      }

    /**
     * Pure helper returning ordered (col, rowFromTop) slot coordinates for a sheet,
     * allowing deterministic unit testing of N-up reading order.
     */
    fun computeSlotOrder(cols: Int, rows: Int, order: NupReadingOrder): List<Pair<Int, Int>> {
      val slots = mutableListOf<Pair<Int, Int>>()
      when (order) {
        NupReadingOrder.HORIZONTAL_LTR ->
          for (r in 0 until rows) for (c in 0 until cols) slots.add(c to r)
        NupReadingOrder.HORIZONTAL_RTL ->
          for (r in 0 until rows) for (c in (cols - 1) downTo 0) slots.add(c to r)
        NupReadingOrder.VERTICAL_LTR ->
          for (c in 0 until cols) for (r in 0 until rows) slots.add(c to r)
        NupReadingOrder.VERTICAL_RTL ->
          for (c in (cols - 1) downTo 0) for (r in 0 until rows) slots.add(c to r)
      }
      return slots
    }
  }

  suspend fun execute(
    request: PagesPerSheetRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()
      val (cols, rows) = gridForN(request.pagesPerSheet, request.orientation)
      val perSheet = cols * rows
      val slots = computeSlotOrder(cols, rows, request.readingOrder)

      val sheetW =
        if (request.orientation == SheetOrientation.LANDSCAPE) {
          maxOf(request.pageSize.widthPt, request.pageSize.heightPt)
        } else {
          minOf(request.pageSize.widthPt, request.pageSize.heightPt)
        }
      val sheetH =
        if (request.orientation == SheetOrientation.LANDSCAPE) {
          minOf(request.pageSize.widthPt, request.pageSize.heightPt)
        } else {
          maxOf(request.pageSize.widthPt, request.pageSize.heightPt)
        }

      val margin = request.marginPt.coerceAtLeast(0f)
      val gutter = request.gutterPt.coerceAtLeast(0f)
      val cellW = (sheetW - 2 * margin - (cols - 1) * gutter) / cols
      val cellH = (sheetH - 2 * margin - (rows - 1) * gutter) / rows

      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val srcCount = src.numberOfPages
        require(srcCount > 0) { "PDF has no pages." }
        val totalSheets = (srcCount + perSheet - 1) / perSheet

        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
          val layerUtility = LayerUtility(out)
          for (sheetIdx in 0 until totalSheets) {
            if (isCancelled()) throw CancellationException("N-up cancelled")
            val outPage = PDPage(PDRectangle(sheetW, sheetH))
            out.addPage(outPage)

            PDPageContentStream(out, outPage).use { cs ->
              for (slotIdx in 0 until perSheet) {
                val srcPageIdx = sheetIdx * perSheet + slotIdx
                if (srcPageIdx >= srcCount) break
                val (col, rowFromTop) = slots[slotIdx]
                val cellX = margin + col * (cellW + gutter)
                val cellY = sheetH - margin - (rowFromTop + 1) * cellH - rowFromTop * gutter

                val form = layerUtility.importPageAsForm(src, srcPageIdx)
                val bbox = form.bBox ?: PDRectangle(595f, 842f)
                val bw = bbox.width.coerceAtLeast(1f)
                val bh = bbox.height.coerceAtLeast(1f)
                val scale = min(cellW / bw, cellH / bh)
                val drawW = bw * scale
                val drawH = bh * scale
                val offsetX = cellX + (cellW - drawW) / 2f - bbox.lowerLeftX * scale
                val offsetY = cellY + (cellH - drawH) / 2f - bbox.lowerLeftY * scale

                cs.saveGraphicsState()
                cs.transform(Matrix(scale, 0f, 0f, scale, offsetX, offsetY))
                cs.drawForm(form)
                cs.restoreGraphicsState()

                if (request.drawBorder) {
                  cs.saveGraphicsState()
                  cs.setStrokingColor(0.55f, 0.55f, 0.55f)
                  cs.setLineWidth(0.5f)
                  cs.addRect(cellX, cellY, cellW, cellH)
                  cs.stroke()
                  cs.restoreGraphicsState()
                }
              }
            }
            onProgress(
              (sheetIdx + 1).toFloat() / totalSheets * 0.92f,
              "Building sheet ${sheetIdx + 1}/$totalSheets...",
            )
          }
          out.save(request.outputFile)
        }
      }
      onProgress(1f, "N-up complete")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 10. Create Booklet (saddle-stitch duplex imposition)
// ---------------------------------------------------------------------------

enum class BookletBinding { LEFT, RIGHT }

/** A single 2-up booklet sheet side containing (leftPage1Based?, rightPage1Based?) where null = blank pad. */
data class BookletSpread(
  val leftPageOneBased: Int?,
  val rightPageOneBased: Int?,
)

data class CreateBookletRequest(
  val inputFile: File,
  val password: String? = null,
  val binding: BookletBinding = BookletBinding.LEFT,
  val sheetSize: SheetPageSize = SheetPageSize.A4,
  val marginPt: Float = 12f,
  val outputFile: File,
)

class CreateBookletUseCase @Inject constructor() {

  companion object {
    /**
     * Computes saddle-stitch duplex booklet spreads, padding [pageCount] up to a multiple of 4.
     *
     * For 4 pages, LEFT binding:
     *   Sheet 1 front: [4, 1]
     *   Sheet 1 back:  [2, 3]
     * For 8 pages, LEFT binding:
     *   Sheet 1 front: [8, 1], back: [2, 7]
     *   Sheet 2 front: [6, 3], back: [4, 5]
     * For RIGHT binding (RTL / manga), left and right slots are mirrored.
     */
    fun computeBookletSpreads(pageCount: Int, binding: BookletBinding): List<BookletSpread> {
      require(pageCount > 0) { "Page count must be positive." }
      val padded = if (pageCount % 4 == 0) pageCount else pageCount + (4 - (pageCount % 4))
      val sheets = padded / 4
      val spreads = mutableListOf<BookletSpread>()

      fun toPageOrNull(p: Int): Int? = if (p in 1..pageCount) p else null

      for (s in 0 until sheets) {
        val frontLeft = padded - 2 * s
        val frontRight = 1 + 2 * s
        val backLeft = 2 + 2 * s
        val backRight = padded - 1 - 2 * s

        if (binding == BookletBinding.LEFT) {
          spreads.add(BookletSpread(toPageOrNull(frontLeft), toPageOrNull(frontRight)))
          spreads.add(BookletSpread(toPageOrNull(backLeft), toPageOrNull(backRight)))
        } else {
          spreads.add(BookletSpread(toPageOrNull(frontRight), toPageOrNull(frontLeft)))
          spreads.add(BookletSpread(toPageOrNull(backRight), toPageOrNull(backLeft)))
        }
      }
      return spreads
    }
  }

  suspend fun execute(
    request: CreateBookletRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()
      val sheetW = maxOf(request.sheetSize.widthPt, request.sheetSize.heightPt)
      val sheetH = minOf(request.sheetSize.widthPt, request.sheetSize.heightPt)
      val margin = request.marginPt.coerceAtLeast(0f)
      val halfW = (sheetW - 2 * margin) / 2f
      val availH = sheetH - 2 * margin

      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val spreads = computeBookletSpreads(src.numberOfPages, request.binding)
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
          val layerUtility = LayerUtility(out)
          spreads.forEachIndexed { idx, spread ->
            if (isCancelled()) throw CancellationException("Booklet cancelled")
            val outPage = PDPage(PDRectangle(sheetW, sheetH))
            out.addPage(outPage)
            PDPageContentStream(out, outPage).use { cs ->
              drawHalf(cs, layerUtility, src, spread.leftPageOneBased, margin, margin, halfW, availH)
              drawHalf(cs, layerUtility, src, spread.rightPageOneBased, margin + halfW, margin, halfW, availH)
            }
            onProgress(
              (idx + 1).toFloat() / spreads.size * 0.92f,
              "Imposing booklet side ${idx + 1}/${spreads.size}...",
            )
          }
          out.save(request.outputFile)
        }
      }
      onProgress(1f, "Booklet ready")
      request.outputFile
    }

  private fun drawHalf(
    cs: PDPageContentStream,
    layerUtility: LayerUtility,
    src: PDDocument,
    pageOneBased: Int?,
    cellX: Float,
    cellY: Float,
    cellW: Float,
    cellH: Float,
  ) {
    if (pageOneBased == null) return
    val form = layerUtility.importPageAsForm(src, pageOneBased - 1)
    val bbox = form.bBox ?: PDRectangle(595f, 842f)
    val scale = min(cellW / bbox.width.coerceAtLeast(1f), cellH / bbox.height.coerceAtLeast(1f))
    val drawW = bbox.width * scale
    val drawH = bbox.height * scale
    val tx = cellX + (cellW - drawW) / 2f - bbox.lowerLeftX * scale
    val ty = cellY + (cellH - drawH) / 2f - bbox.lowerLeftY * scale

    cs.saveGraphicsState()
    cs.transform(Matrix(scale, 0f, 0f, scale, tx, ty))
    cs.drawForm(form)
    cs.restoreGraphicsState()
  }
}

// ---------------------------------------------------------------------------
// 11. Print PDF as Poster (tile across NxM sheets with overlap & crop marks)
// ---------------------------------------------------------------------------

data class PrintPosterRequest(
  val inputFile: File,
  val password: String? = null,
  val columns: Int = 2,
  val rows: Int = 2,
  val overlapPt: Float = 14f, // ~5 mm overlap
  val addCropMarks: Boolean = true,
  val tilePageSize: SheetPageSize = SheetPageSize.A4,
  val outputFile: File,
)

class PrintPosterUseCase @Inject constructor() {
  suspend fun execute(
    request: PrintPosterRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      val cols = request.columns.coerceIn(1, 10)
      val rows = request.rows.coerceIn(1, 10)
      request.outputFile.parentFile?.mkdirs()

      val tileW = request.tilePageSize.widthPt
      val tileH = request.tilePageSize.heightPt
      val cropMargin = if (request.addCropMarks) 18f else 6f
      val printableW = tileW - 2 * cropMargin
      val printableH = tileH - 2 * cropMargin
      val overlap = request.overlapPt.coerceIn(0f, min(printableW, printableH) * 0.25f)

      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val totalSrc = src.numberOfPages
        require(totalSrc > 0) { "PDF has no pages." }
        val totalTiles = totalSrc * cols * rows
        var tileCounter = 0

        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
          val layerUtility = LayerUtility(out)
          for (pIdx in 0 until totalSrc) {
            val form = layerUtility.importPageAsForm(src, pIdx)
            val bbox = form.bBox ?: PDRectangle(595f, 842f)
            val totalPosterW = cols * printableW - (cols - 1) * overlap
            val totalPosterH = rows * printableH - (rows - 1) * overlap
            val scale = min(totalPosterW / bbox.width.coerceAtLeast(1f), totalPosterH / bbox.height.coerceAtLeast(1f))
            val scaledW = bbox.width * scale
            val scaledH = bbox.height * scale
            val centerPadX = (totalPosterW - scaledW) / 2f
            val centerPadY = (totalPosterH - scaledH) / 2f

            // Row 0 is top row of the poster so tiles read naturally top-to-bottom, left-to-right
            for (rowFromTop in 0 until rows) {
              for (col in 0 until cols) {
                if (isCancelled()) throw CancellationException("Poster tiling cancelled")
                val outPage = PDPage(PDRectangle(tileW, tileH))
                out.addPage(outPage)

                val sliceX = col * (printableW - overlap)
                val rowFromBottom = (rows - 1) - rowFromTop
                val sliceY = rowFromBottom * (printableH - overlap)

                PDPageContentStream(out, outPage).use { cs ->
                  cs.saveGraphicsState()
                  cs.addRect(cropMargin, cropMargin, printableW, printableH)
                  cs.clip()
                  val tx = cropMargin + centerPadX - sliceX - bbox.lowerLeftX * scale
                  val ty = cropMargin + centerPadY - sliceY - bbox.lowerLeftY * scale
                  cs.transform(Matrix(scale, 0f, 0f, scale, tx, ty))
                  cs.drawForm(form)
                  cs.restoreGraphicsState()

                  if (request.addCropMarks) {
                    drawCropMarks(cs, cropMargin, cropMargin, printableW, printableH)
                  }
                }

                tileCounter++
                onProgress(
                  tileCounter.toFloat() / totalTiles * 0.92f,
                  "Tiling page ${pIdx + 1} (tile ${rowFromTop + 1}x${col + 1})...",
                )
              }
            }
          }
          out.save(request.outputFile)
        }
      }
      onProgress(1f, "Poster tiles ready")
      request.outputFile
    }

  private fun drawCropMarks(cs: PDPageContentStream, x: Float, y: Float, w: Float, h: Float) {
    val markLen = 10f
    val gap = 3f
    cs.saveGraphicsState()
    cs.setStrokingColor(0.2f, 0.2f, 0.2f)
    cs.setLineWidth(0.6f)
    // Bottom-left
    cs.moveTo(x - gap - markLen, y); cs.lineTo(x - gap, y)
    cs.moveTo(x, y - gap - markLen); cs.lineTo(x, y - gap)
    // Bottom-right
    cs.moveTo(x + w + gap, y); cs.lineTo(x + w + gap + markLen, y)
    cs.moveTo(x + w, y - gap - markLen); cs.lineTo(x + w, y - gap)
    // Top-left
    cs.moveTo(x - gap - markLen, y + h); cs.lineTo(x - gap, y + h)
    cs.moveTo(x, y + h + gap); cs.lineTo(x, y + h + gap + markLen)
    // Top-right
    cs.moveTo(x + w + gap, y + h); cs.lineTo(x + w + gap + markLen, y + h)
    cs.moveTo(x + w, y + h + gap); cs.lineTo(x + w, y + h + gap + markLen)
    cs.stroke()
    cs.restoreGraphicsState()
  }
}

// ---------------------------------------------------------------------------
// 12. Halve PDF Pages (vertical/horizontal split with RTL reading order)
// ---------------------------------------------------------------------------

enum class HalveDirection { VERTICAL, HORIZONTAL }

enum class HalveReadingOrder {
  LEFT_TO_RIGHT,
  RIGHT_TO_LEFT,
  TOP_TO_BOTTOM,
  BOTTOM_TO_TOP,
}

data class HalvePagesRequest(
  val inputFile: File,
  val password: String? = null,
  val direction: HalveDirection = HalveDirection.VERTICAL,
  val readingOrder: HalveReadingOrder = HalveReadingOrder.LEFT_TO_RIGHT,
  val outputFile: File,
)

class HalvePagesUseCase @Inject constructor() {
  suspend fun execute(
    request: HalvePagesRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()

      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val total = src.numberOfPages
        require(total > 0) { "PDF has no pages." }

        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
          val layerUtility = LayerUtility(out)
          for (i in 0 until total) {
            if (isCancelled()) throw CancellationException("Halve pages cancelled")
            val form = layerUtility.importPageAsForm(src, i)
            val bbox = form.bBox ?: PDRectangle(595f, 842f)
            val w = bbox.width
            val h = bbox.height

            val rects: List<PDRectangle> =
              if (request.direction == HalveDirection.VERTICAL) {
                val leftHalf = PDRectangle(bbox.lowerLeftX, bbox.lowerLeftY, w / 2f, h)
                val rightHalf = PDRectangle(bbox.lowerLeftX + w / 2f, bbox.lowerLeftY, w / 2f, h)
                if (request.readingOrder == HalveReadingOrder.RIGHT_TO_LEFT) {
                  listOf(rightHalf, leftHalf)
                } else {
                  listOf(leftHalf, rightHalf)
                }
              } else {
                val topHalf = PDRectangle(bbox.lowerLeftX, bbox.lowerLeftY + h / 2f, w, h / 2f)
                val bottomHalf = PDRectangle(bbox.lowerLeftX, bbox.lowerLeftY, w, h / 2f)
                if (request.readingOrder == HalveReadingOrder.BOTTOM_TO_TOP) {
                  listOf(bottomHalf, topHalf)
                } else {
                  listOf(topHalf, bottomHalf)
                }
              }

            for (halfRect in rects) {
              val outPage = PDPage(PDRectangle(halfRect.width, halfRect.height))
              out.addPage(outPage)
              PDPageContentStream(out, outPage).use { cs ->
                cs.saveGraphicsState()
                cs.addRect(0f, 0f, halfRect.width, halfRect.height)
                cs.clip()
                cs.transform(Matrix(1f, 0f, 0f, 1f, -halfRect.lowerLeftX, -halfRect.lowerLeftY))
                cs.drawForm(form)
                cs.restoreGraphicsState()
              }
            }
            onProgress((i + 1).toFloat() / total * 0.92f, "Halving page ${i + 1}/$total...")
          }
          out.save(request.outputFile)
        }
      }
      onProgress(1f, "Halving complete")
      request.outputFile
    }
}
