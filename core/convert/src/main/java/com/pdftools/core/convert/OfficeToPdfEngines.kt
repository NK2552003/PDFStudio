package com.pdftools.core.convert

import android.content.Context
import com.pdftools.core.pdf.ComposerAlign
import com.pdftools.core.pdf.ComposerFitMode
import com.pdftools.core.pdf.ComposerMetadata
import com.pdftools.core.pdf.ComposerOrientation
import com.pdftools.core.pdf.ComposerTableOptions
import com.pdftools.core.pdf.ComposerTextRun
import com.pdftools.core.pdf.ComposerTextStyle
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.PdfComposer
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.hslf.usermodel.HSLFAutoShape
import org.apache.poi.hslf.usermodel.HSLFPictureShape
import org.apache.poi.hslf.usermodel.HSLFSlideShow
import org.apache.poi.hslf.usermodel.HSLFTable
import org.apache.poi.hslf.usermodel.HSLFTextShape
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.hwpf.HWPFDocument
import org.apache.poi.hwpf.usermodel.TableIterator
import org.apache.poi.ss.usermodel.DataFormatter
import org.apache.poi.ss.usermodel.Sheet
import org.apache.poi.ss.usermodel.Workbook
import org.apache.poi.ss.util.AreaReference
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFAutoShape
import org.apache.poi.xslf.usermodel.XSLFPictureShape
import org.apache.poi.xslf.usermodel.XSLFTable
import org.apache.poi.xslf.usermodel.XSLFTextShape
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFHyperlinkRun
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFTable
import java.io.File
import java.io.FileInputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min

data class SpreadsheetConvertOptions(
  val pageSetup: PageSetupConfig = PageSetupConfig(orientation = ComposerOrientation.LANDSCAPE),
  val selectedSheetIndices: Set<Int> = emptySet(), // empty = all sheets
  val usePrintArea: Boolean = true,
  val fitToWidth: Boolean = true,
  val showGridLines: Boolean = true,
  val repeatHeaderRow: Boolean = true,
  val maxColsPerWideBand: Int = 7,
)

enum class SlideLayoutMode(val label: String, val slidesPerPage: Int) {
  ONE_PER_PAGE("1 slide per page", 1),
  NOTES_PAGES("Slides with notes", 1),
  HANDOUT_2("Handout (2 per page)", 2),
  HANDOUT_3("Handout (3 per page)", 3),
  HANDOUT_4("Handout (4 per page)", 4),
  HANDOUT_6("Handout (6 per page)", 6),
}

data class PresentationConvertOptions(
  val pageSetup: PageSetupConfig = PageSetupConfig(orientation = ComposerOrientation.LANDSCAPE),
  val layoutMode: SlideLayoutMode = SlideLayoutMode.ONE_PER_PAGE,
)

/**
 * On-device Apache POI converters for DOCX, DOC, XLSX, XLS, PPTX, and PPT to selectable-text PDF.
 */
object OfficeToPdfEngines {

  // ==================== DOCX (POI XWPF) ====================

  suspend fun convertDocxToPdf(
    inputFile: File,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.05f, "Opening DOCX document…")
      FileInputStream(inputFile).use { fis ->
        XWPFDocument(fis).use { docx ->
          val coreProps = runCatching { docx.properties?.coreProperties }.getOrNull()
          val headerText =
            docx.headerList.firstOrNull { it.text.isNotBlank() }?.text?.trim().orEmpty()
          val footerText =
            docx.footerList.firstOrNull { it.text.isNotBlank() }?.text?.trim().orEmpty()

          val effectiveSetup =
            pageSetup.copy(
              headerText = pageSetup.headerText.ifBlank { headerText.take(90) },
              footerText = pageSetup.footerText.ifBlank { footerText.take(90) },
            )
          val meta =
            ComposerMetadata(
              title = coreProps?.title?.takeIf { it.isNotBlank() } ?: inputFile.nameWithoutExtension,
              author = coreProps?.creator.orEmpty(),
              subject = coreProps?.subject.orEmpty(),
            )

          PdfComposer(setup = effectiveSetup, metadata = meta, context = context).use { composer ->
            val elements = docx.bodyElements
            val total = elements.size.coerceAtLeast(1)
            elements.forEachIndexed { idx, element ->
              if (isCancelled()) error("Cancelled")
              if (idx % 20 == 0 || idx == elements.lastIndex) {
                onProgress(0.08f + 0.84f * ((idx + 1f) / total), "Converting element ${idx + 1} of $total…")
              }
              when (element) {
                is XWPFParagraph -> renderXwpfParagraph(composer, docx, element)
                is XWPFTable -> renderXwpfTable(composer, element)
              }
            }
            onProgress(0.95f, "Saving PDF…")
            composer.saveTo(outputFile)
          }
        }
      }
      onProgress(1f, "Done")
      outputFile
    }

  private fun renderXwpfParagraph(composer: PdfComposer, docx: XWPFDocument, para: XWPFParagraph) {
    if (para.isPageBreak) {
      composer.startNewPage()
    }

    val align =
      when (para.alignment) {
        ParagraphAlignment.CENTER -> ComposerAlign.CENTER
        ParagraphAlignment.RIGHT -> ComposerAlign.RIGHT
        else -> ComposerAlign.LEFT
      }

    val styleName = para.style.orEmpty().lowercase()
    val headingLevel =
      when {
        styleName.contains("heading1") || styleName == "1" || styleName == "title" -> 1
        styleName.contains("heading2") || styleName == "2" || styleName == "subtitle" -> 2
        styleName.contains("heading3") || styleName == "3" -> 3
        else -> 0
      }

    if (headingLevel > 0 && para.text.isNotBlank()) {
      composer.addHeading(para.text.trim(), level = headingLevel, addBookmark = true, align = align)
      return
    }

    val runs = mutableListOf<ComposerTextRun>()
    val inlinePictures = mutableListOf<Pair<ByteArray, String>>()
    var hasPageBreakAfter = false

    for (run in para.runs) {
      val linkUrl =
        if (run is XWPFHyperlinkRun) {
          runCatching { run.getHyperlink(docx)?.url }.getOrNull()
        } else {
          null
        }
      val txt = run.text().orEmpty()
      if (txt.isNotEmpty()) {
        val hexColor = run.color?.takeIf { it.length == 6 }
        val rgb = hexColor?.toIntOrNull(16) ?: if (linkUrl != null) 0x1D4ED8 else null
        val fontSize = run.fontSizeAsDouble?.toFloat()?.takeIf { it in 6f..48f }
        runs.add(
          ComposerTextRun(
            text = txt,
            bold = run.isBold,
            italic = run.isItalic,
            underline = run.underline != org.apache.poi.xwpf.usermodel.UnderlinePatterns.NONE || linkUrl != null,
            colorRgb = rgb,
            fontSize = fontSize,
            linkUrl = linkUrl,
          )
        )
      }
      run.embeddedPictures?.forEach { pic ->
        runCatching { pic.pictureData?.data }
          .getOrNull()
          ?.takeIf { it.isNotEmpty() }
          ?.let { bytes -> inlinePictures.add(bytes to (pic.pictureData?.fileName ?: "docx_img")) }
      }
      if (run.ctr?.brList?.any { it.type?.toString() == "page" } == true) {
        hasPageBreakAfter = true
      }
    }

    val isList = para.numID != null
    if (isList && runs.isNotEmpty()) {
      val bullet = if (para.numFmt?.contains("decimal", true) == true) "1." else "•"
      composer.addRichParagraph(
        runs = listOf(ComposerTextRun("$bullet  ", bold = true)) + runs,
        baseStyle = ComposerTextStyle(align = align),
        spaceAfterPt = 4f,
        indentLeftPt = 16f,
      )
    } else if (runs.isNotEmpty()) {
      composer.addRichParagraph(runs, ComposerTextStyle(align = align), spaceAfterPt = 6f)
    } else if (inlinePictures.isEmpty()) {
      composer.addSpacer(6f)
    }

    for ((bytes, name) in inlinePictures) {
      composer.addImageBytes(bytes, imageName = name, maxHeightPt = 320f, fitMode = ComposerFitMode.FIT, align = align)
    }

    if (hasPageBreakAfter) {
      composer.startNewPage()
    }
  }

  private fun renderXwpfTable(composer: PdfComposer, table: XWPFTable) {
    val rows =
      table.rows.map { row ->
        row.tableCells.map { cell -> cell.text?.trim().orEmpty() }
      }
    if (rows.isNotEmpty()) {
      composer.addTable(rows, ComposerTableOptions(showGridLines = true, repeatHeaderRow = true), hasHeaderRow = rows.size > 1)
    }
  }

  // ==================== DOC (POI HWPF) ====================

  suspend fun convertDocToPdf(
    inputFile: File,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.1f, "Opening legacy DOC file…")
      FileInputStream(inputFile).use { fis ->
        HWPFDocument(fis).use { doc ->
          val title = runCatching { doc.summaryInformation?.title }.getOrNull().orEmpty().ifBlank { inputFile.nameWithoutExtension }
          val author = runCatching { doc.summaryInformation?.author }.getOrNull().orEmpty()
          PdfComposer(setup = pageSetup, metadata = ComposerMetadata(title = title, author = author), context = context).use { composer ->
            val range = doc.range
            val tables = mutableListOf<List<List<String>>>()
            runCatching {
              val ti = TableIterator(range)
              while (ti.hasNext()) {
                val tbl = ti.next()
                val rows = mutableListOf<List<String>>()
                for (r in 0 until tbl.numRows()) {
                  val row = tbl.getRow(r)
                  val cells = (0 until row.numCells()).map { c ->
                    row.getCell(c).text().replace("\u0007", "").trim()
                  }
                  rows.add(cells)
                }
                if (rows.isNotEmpty()) tables.add(rows)
              }
            }

            val totalParas = range.numParagraphs().coerceAtLeast(1)
            for (i in 0 until range.numParagraphs()) {
              if (isCancelled()) error("Cancelled")
              if (i % 25 == 0) onProgress(0.15f + 0.65f * (i.toFloat() / totalParas), "Reading paragraph ${i + 1}…")
              val p = range.getParagraph(i)
              if (p.isInTable) continue
              val text = p.text().replace("\r", "").replace("\u0007", "").trim()
              if (text.isNotEmpty()) {
                composer.addParagraph(text)
              }
            }
            for (tbl in tables) {
              composer.addTable(tbl, ComposerTableOptions(showGridLines = true))
            }
            runCatching { doc.picturesTable?.allPictures }.getOrNull()?.forEachIndexed { idx, pic ->
              val bytes = runCatching { pic.content }.getOrNull()
              if (bytes != null && bytes.isNotEmpty()) {
                composer.addImageBytes(bytes, imageName = "doc_pic_$idx", maxHeightPt = 280f)
              }
            }
            onProgress(0.95f, "Saving PDF…")
            composer.saveTo(outputFile)
          }
        }
      }
      onProgress(1f, "Done")
      outputFile
    }

  // ==================== XLSX / XLS (POI XSSF & HSSF) ====================

  suspend fun convertSpreadsheetToPdf(
    inputFile: File,
    outputFile: File,
    isLegacyXls: Boolean,
    options: SpreadsheetConvertOptions = SpreadsheetConvertOptions(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.08f, "Opening workbook…")
      FileInputStream(inputFile).use { fis ->
        val workbook: Workbook = if (isLegacyXls) HSSFWorkbook(fis) else XSSFWorkbook(fis)
        workbook.use { wb ->
          val formatter = DataFormatter()
          val sheetIndices =
            if (options.selectedSheetIndices.isNotEmpty()) {
              options.selectedSheetIndices.filter { it in 0 until wb.numberOfSheets }.sorted()
            } else {
              (0 until wb.numberOfSheets).toList()
            }
          require(sheetIndices.isNotEmpty()) { "Workbook contains no printable sheets." }

          PdfComposer(
            setup = options.pageSetup,
            metadata = ComposerMetadata(title = inputFile.nameWithoutExtension),
            context = context,
          ).use { composer ->
            sheetIndices.forEachIndexed { sPos, sheetIdx ->
              if (isCancelled()) error("Cancelled")
              val sheet = wb.getSheetAt(sheetIdx)
              onProgress(0.12f + 0.8f * ((sPos + 1f) / sheetIndices.size), "Converting sheet '${sheet.sheetName}'…")
              if (sPos > 0) composer.startNewPage()
              composer.addHeading(sheet.sheetName, level = 1, addBookmark = true)

              val (rowRange, colRange) = resolveSheetBounds(wb, sheet, sheetIdx, options.usePrintArea)
              val matrix = mutableListOf<List<String>>()
              for (r in rowRange) {
                val row = sheet.getRow(r)
                val values =
                  colRange.map { c ->
                    val cell = row?.getCell(c)
                    if (cell == null) "" else runCatching { formatter.formatCellValue(cell) }.getOrDefault("")
                  }
                if (values.any { it.isNotBlank() }) {
                  matrix.add(values)
                }
              }

              if (matrix.isEmpty()) {
                composer.addParagraph("(Empty worksheet)", ComposerTextStyle(italic = true, colorRgb = 0x6B7280))
                return@forEachIndexed
              }

              val totalCols = matrix.maxOf { it.size }
              if (options.fitToWidth || totalCols <= options.maxColsPerWideBand) {
                val fontSize =
                  when {
                    totalCols <= 6 -> 9.5f
                    totalCols <= 10 -> 8f
                    totalCols <= 14 -> 6.8f
                    else -> 5.8f
                  }
                composer.addTable(
                  rows = matrix,
                  options = ComposerTableOptions(
                    showGridLines = options.showGridLines,
                    repeatHeaderRow = options.repeatHeaderRow,
                    fontSize = fontSize,
                    cellPaddingPt = 3.5f,
                  ),
                  hasHeaderRow = matrix.size > 1,
                )
              } else {
                // Wide-sheet horizontal splitting into bands, repeating column 0 as row identifier
                val bandWidth = (options.maxColsPerWideBand - 1).coerceAtLeast(3)
                var startCol = 1
                var bandNumber = 1
                while (startCol < totalCols) {
                  val endCol = min(totalCols, startCol + bandWidth)
                  if (bandNumber > 1) {
                    composer.startNewPage()
                    composer.addHeading("${sheet.sheetName} (Columns ${startCol + 1}–$endCol)", level = 2, addBookmark = false)
                  }
                  val sliced =
                    matrix.map { row ->
                      buildList {
                        add(row.getOrElse(0) { "" })
                        for (c in startCol until endCol) add(row.getOrElse(c) { "" })
                      }
                    }
                  composer.addTable(
                    rows = sliced,
                    options = ComposerTableOptions(
                      showGridLines = options.showGridLines,
                      repeatHeaderRow = options.repeatHeaderRow,
                      fontSize = 8.5f,
                      cellPaddingPt = 3.5f,
                    ),
                    hasHeaderRow = sliced.size > 1,
                  )
                  startCol = endCol
                  bandNumber++
                }
              }
            }
            onProgress(0.95f, "Saving PDF…")
            composer.saveTo(outputFile)
          }
        }
      }
      onProgress(1f, "Done")
      outputFile
    }

  private fun resolveSheetBounds(
    wb: Workbook,
    sheet: Sheet,
    sheetIdx: Int,
    usePrintArea: Boolean,
  ): Pair<IntRange, IntRange> {
    if (usePrintArea) {
      val printArea = runCatching { wb.getPrintArea(sheetIdx) }.getOrNull()
      if (!printArea.isNullOrBlank()) {
        val ref = runCatching { AreaReference(printArea.substringBefore(','), wb.spreadsheetVersion) }.getOrNull()
        if (ref != null) {
          val rStart = ref.firstCell.row.coerceAtLeast(0)
          val rEnd = ref.lastCell.row.coerceAtLeast(rStart)
          val cStart = ref.firstCell.col.toInt().coerceAtLeast(0)
          val cEnd = ref.lastCell.col.toInt().coerceAtLeast(cStart)
          return (rStart..rEnd) to (cStart..cEnd)
        }
      }
    }
    val firstRow = sheet.firstRowNum.coerceAtLeast(0)
    val lastRow = sheet.lastRowNum.coerceAtLeast(firstRow)
    var maxCol = 0
    for (r in firstRow..lastRow) {
      val lastCell = sheet.getRow(r)?.lastCellNum?.toInt() ?: 0
      if (lastCell > maxCol) maxCol = lastCell
    }
    val endCol = (maxCol - 1).coerceAtLeast(0)
    return (firstRow..lastRow) to (0..endCol)
  }

  // ==================== PPTX / PPT (POI XSLF & HSLF) ====================

  private data class ExtractedSlide(
    val index: Int,
    val widthPt: Float,
    val heightPt: Float,
    val title: String,
    val elements: List<SlideVisualElement>,
    val notesText: String,
  )

  private sealed interface SlideVisualElement {
    data class TextBox(
      val x: Float,
      val y: Float,
      val w: Float,
      val h: Float,
      val lines: List<String>,
      val fontSize: Float,
      val isBold: Boolean,
    ) : SlideVisualElement

    data class Picture(
      val x: Float,
      val y: Float,
      val w: Float,
      val h: Float,
      val bytes: ByteArray,
    ) : SlideVisualElement

    data class Table(
      val x: Float,
      val y: Float,
      val w: Float,
      val h: Float,
      val rows: List<List<String>>,
    ) : SlideVisualElement
  }

  suspend fun convertPresentationToPdf(
    inputFile: File,
    outputFile: File,
    isLegacyPpt: Boolean,
    options: PresentationConvertOptions = PresentationConvertOptions(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.08f, "Opening presentation…")
      val slides =
        if (isLegacyPpt) extractHslfSlides(inputFile)
        else extractXslfSlides(inputFile)
      require(slides.isNotEmpty()) { "Presentation contains no slides." }

      PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
        val mode = options.layoutMode
        val pageRect = options.pageSetup.toPdRectangle(preferLandscape = mode == SlideLayoutMode.ONE_PER_PAGE)
        val marginL = options.pageSetup.marginLeftPt
        val marginR = options.pageSetup.marginRightPt
        val marginT = options.pageSetup.marginTopPt
        val marginB = options.pageSetup.marginBottomPt
        val availW = (pageRect.width - marginL - marginR).coerceAtLeast(72f)
        val availH = (pageRect.height - marginT - marginB).coerceAtLeast(72f)

        val chunks = slides.chunked(mode.slidesPerPage)
        chunks.forEachIndexed { pageIdx, group ->
          if (isCancelled()) error("Cancelled")
          onProgress(0.15f + 0.78f * ((pageIdx + 1f) / chunks.size), "Rendering slide page ${pageIdx + 1} of ${chunks.size}…")
          val page = PDPage(pageRect)
          doc.addPage(page)
          PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { cs ->
            when (mode) {
              SlideLayoutMode.ONE_PER_PAGE -> {
                drawSlideFrame(doc, cs, group.first(), marginL, marginB, availW, availH)
              }
              SlideLayoutMode.NOTES_PAGES -> {
                val slide = group.first()
                val slideH = availH * 0.56f
                drawSlideFrame(doc, cs, slide, marginL, marginB + availH - slideH, availW, slideH)
                // Notes box below
                val notesY = marginB + availH - slideH - 22f
                cs.setNonStrokingColor(0.22f, 0.25f, 0.32f)
                drawSafePdfText(cs, PDType1Font.HELVETICA_BOLD, 10f, marginL, notesY, "Speaker Notes — Slide ${slide.index + 1}")
                val notesLines = (slide.notesText.ifBlank { "(No speaker notes)" }).chunked(90)
                var curY = notesY - 16f
                for (ln in notesLines.take(14)) {
                  drawSafePdfText(cs, PDType1Font.HELVETICA, 9.5f, marginL, curY, ln)
                  curY -= 13f
                }
              }
              else -> {
                val perPage = mode.slidesPerPage
                val cols = if (perPage <= 3) 1 else 2
                val rows = ceil(perPage.toDouble() / cols).toInt()
                val gap = 12f
                val cellW = (availW - gap * (cols - 1)) / cols
                val cellH = (availH - gap * (rows - 1)) / rows
                group.forEachIndexed { slot, slide ->
                  val r = slot / cols
                  val c = slot % cols
                  val x = marginL + c * (cellW + gap)
                  val y = pageRect.height - marginT - (r + 1) * cellH - r * gap
                  drawSlideFrame(doc, cs, slide, x, y, cellW, cellH)
                }
              }
            }
          }
        }
        onProgress(0.95f, "Saving PDF…")
        outputFile.parentFile?.mkdirs()
        doc.save(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  private fun extractXslfSlides(file: File): List<ExtractedSlide> =
    FileInputStream(file).use { fis ->
      XMLSlideShow(fis).use { ppt ->
        val size = ppt.pageSize
        val sw = (size?.width?.toFloat() ?: 720f).coerceAtLeast(100f)
        val sh = (size?.height?.toFloat() ?: 540f).coerceAtLeast(100f)
        ppt.slides.mapIndexed { idx, slide ->
          val elements = mutableListOf<SlideVisualElement>()
          var autoY = 40f
          for (shape in slide.shapes) {
            val anchor = runCatching { shape.anchor }.getOrNull()
            val hasValidAnchor = anchor != null && anchor.width > 1.0 && anchor.height > 1.0
            val x = if (hasValidAnchor) anchor!!.x.toFloat() else 36f
            val y = if (hasValidAnchor) anchor!!.y.toFloat() else autoY.also { autoY += 84f }
            val w = if (hasValidAnchor) anchor!!.width.toFloat().coerceAtLeast(40f) else (sw - 72f)
            val h = if (hasValidAnchor) anchor!!.height.toFloat().coerceAtLeast(24f) else 72f
            when (shape) {
              is XSLFPictureShape -> {
                val bytes = runCatching { shape.pictureData?.data }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                  elements.add(SlideVisualElement.Picture(x, y, w, h, bytes))
                }
              }
              is XSLFTable -> {
                val rows = shape.rows.map { r -> r.cells.map { it.text.orEmpty().trim() } }
                if (rows.isNotEmpty()) elements.add(SlideVisualElement.Table(x, y, w, h, rows))
              }
              is XSLFTextShape -> {
                val lines = shape.textParagraphs.map { it.text.orEmpty().trim() }.filter { it.isNotEmpty() }
                if (lines.isNotEmpty()) {
                  val firstRun = shape.textParagraphs.firstOrNull()?.textRuns?.firstOrNull()
                  val fs = firstRun?.fontSize?.toFloat()?.coerceIn(9f, 36f) ?: 16f
                  val bold = firstRun?.isBold == true || (shape is XSLFAutoShape && idx == 0)
                  elements.add(SlideVisualElement.TextBox(x, y, w, h, lines, fs, bold))
                }
              }
            }
          }
          val notes =
            runCatching {
              slide.notes?.textParagraphs?.flatten()?.mapNotNull { it.text }?.joinToString("\n")?.trim().orEmpty()
            }.getOrDefault("")
          ExtractedSlide(
            index = idx,
            widthPt = sw,
            heightPt = sh,
            title = slide.title.orEmpty().ifBlank { "Slide ${idx + 1}" },
            elements = elements,
            notesText = notes,
          )
        }
      }
    }

  private fun extractHslfSlides(file: File): List<ExtractedSlide> =
    FileInputStream(file).use { fis ->
      HSLFSlideShow(fis).use { ppt ->
        val size = ppt.pageSize
        val sw = (size?.width?.toFloat() ?: 720f).coerceAtLeast(100f)
        val sh = (size?.height?.toFloat() ?: 540f).coerceAtLeast(100f)
        ppt.slides.mapIndexed { idx, slide ->
          val elements = mutableListOf<SlideVisualElement>()
          var autoY = 40f
          for (shape in slide.shapes) {
            val anchor = runCatching { shape.anchor }.getOrNull()
            val hasValidAnchor = anchor != null && anchor.width > 1.0 && anchor.height > 1.0
            val x = if (hasValidAnchor) anchor!!.x.toFloat() else 36f
            val y = if (hasValidAnchor) anchor!!.y.toFloat() else autoY.also { autoY += 84f }
            val w = if (hasValidAnchor) anchor!!.width.toFloat().coerceAtLeast(40f) else (sw - 72f)
            val h = if (hasValidAnchor) anchor!!.height.toFloat().coerceAtLeast(24f) else 72f
            when (shape) {
              is HSLFPictureShape -> {
                val bytes = runCatching { shape.pictureData?.data }.getOrNull()
                if (bytes != null && bytes.isNotEmpty()) {
                  elements.add(SlideVisualElement.Picture(x, y, w, h, bytes))
                }
              }
              is HSLFTable -> {
                val rows =
                  (0 until shape.numberOfRows).map { r ->
                    (0 until shape.numberOfColumns).map { c -> shape.getCell(r, c)?.text.orEmpty().trim() }
                  }
                if (rows.isNotEmpty()) elements.add(SlideVisualElement.Table(x, y, w, h, rows))
              }
              is HSLFTextShape -> {
                val lines = shape.text.orEmpty().lines().map { it.trim() }.filter { it.isNotEmpty() }
                if (lines.isNotEmpty()) {
                  val isBold = shape is HSLFAutoShape && y < sh * 0.25f
                  elements.add(SlideVisualElement.TextBox(x, y, w, h, lines, if (isBold) 20f else 14f, isBold))
                }
              }
            }
          }
          val notes =
            runCatching {
              slide.notes?.textParagraphs?.flatten()
                ?.map { para -> para.textRuns.joinToString("") { run -> run.rawText.orEmpty() } }
                ?.filter { it.isNotBlank() }
                ?.joinToString("\n")
                ?.trim()
                .orEmpty()
            }.getOrDefault("")
          ExtractedSlide(idx, sw, sh, slide.title.orEmpty().ifBlank { "Slide ${idx + 1}" }, elements, notes)
        }
      }
    }

  private fun drawSlideFrame(
    doc: PDDocument,
    cs: PDPageContentStream,
    slide: ExtractedSlide,
    frameX: Float,
    frameY: Float,
    frameW: Float,
    frameH: Float,
  ) {
    val scale = min(frameW / slide.widthPt, frameH / slide.heightPt)
    val drawW = slide.widthPt * scale
    val drawH = slide.heightPt * scale
    val originX = frameX + (frameW - drawW) / 2f
    val originY = frameY + (frameH - drawH) / 2f

    // Crisp slide canvas border & white backdrop
    cs.setNonStrokingColor(1f, 1f, 1f)
    cs.addRect(originX, originY, drawW, drawH)
    cs.fill()
    cs.setStrokingColor(0.78f, 0.82f, 0.88f)
    cs.setLineWidth(0.7f)
    cs.addRect(originX, originY, drawW, drawH)
    cs.stroke()

    cs.saveGraphicsState()
    cs.addRect(originX, originY, drawW, drawH)
    cs.clip()

    for (el in slide.elements) {
      when (el) {
        is SlideVisualElement.Picture -> {
          runCatching {
            val img = PDImageXObject.createFromByteArray(doc, el.bytes, "slide_pic")
            val px = originX + el.x * scale
            val py = originY + drawH - (el.y + el.h) * scale
            cs.drawImage(img, px, py, el.w * scale, el.h * scale)
          }
        }
        is SlideVisualElement.Table -> {
          val rows = el.rows
          val cols = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: continue
          val tw = el.w * scale
          val th = el.h * scale
          val cw = tw / cols
          val rh = (th / rows.size.coerceAtLeast(1)).coerceAtLeast(12f)
          val startX = originX + el.x * scale
          val topY = originY + drawH - el.y * scale
          val fs = (9f * scale).coerceIn(6f, 12f)
          rows.forEachIndexed { rIdx, row ->
            val cellBottom = topY - (rIdx + 1) * rh
            row.forEachIndexed { cIdx, cellText ->
              val cx = startX + cIdx * cw
              cs.setStrokingColor(0.75f, 0.78f, 0.84f)
              cs.setLineWidth(0.4f)
              cs.addRect(cx, cellBottom, cw, rh)
              cs.stroke()
              cs.setNonStrokingColor(0.12f, 0.14f, 0.18f)
              drawSafePdfText(cs, if (rIdx == 0) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA, fs, cx + 3f, cellBottom + rh - fs - 2f, cellText.take(36))
            }
          }
        }
        is SlideVisualElement.TextBox -> {
          val fs = (el.fontSize * scale).coerceIn(7f, 28f)
          val lineH = fs * 1.32f
          val font = if (el.isBold) PDType1Font.HELVETICA_BOLD else PDType1Font.HELVETICA
          val startX = originX + el.x * scale + 4f
          var curY = originY + drawH - el.y * scale - fs - 4f
          val maxChars = max(12, ((el.w * scale) / (fs * 0.55f)).toInt())
          cs.setNonStrokingColor(0.10f, 0.13f, 0.18f)
          for (rawLine in el.lines) {
            for (wrapped in rawLine.chunked(maxChars)) {
              if (curY < originY + 4f) break
              drawSafePdfText(cs, font, fs, startX, curY, wrapped)
              curY -= lineH
            }
          }
        }
      }
    }

    // Slide number badge
    cs.setNonStrokingColor(0.45f, 0.50f, 0.58f)
    drawSafePdfText(cs, PDType1Font.HELVETICA, (8f * scale).coerceIn(6f, 10f), originX + drawW - 22f, originY + 6f, "${slide.index + 1}")
    cs.restoreGraphicsState()
  }

  fun listSpreadsheetSheetNames(file: File, isLegacyXls: Boolean): List<String> =
    runCatching {
      FileInputStream(file).use { fis ->
        val wb: Workbook = if (isLegacyXls) HSSFWorkbook(fis) else XSSFWorkbook(fis)
        wb.use { workbook -> (0 until workbook.numberOfSheets).map { workbook.getSheetName(it) } }
      }
    }.getOrDefault(emptyList())

  private fun drawSafePdfText(cs: PDPageContentStream, font: PDType1Font, size: Float, x: Float, y: Float, raw: String) {
    val safe = raw.filter { it.code in 0x20..0x7E }
    if (safe.isEmpty()) return
    cs.beginText()
    cs.setFont(font, size)
    cs.newLineAtOffset(x, y)
    runCatching { cs.showText(safe) }
    cs.endText()
  }
}
