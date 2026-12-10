package com.pdftools.core.convert.frompdf

import com.pdftools.core.convert.ConversionSummaryStats
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.ExcelSheetMode
import com.pdftools.core.convert.PptConvertMode
import com.pdftools.core.convert.WordLayoutMode
import com.pdftools.core.convert.analysis.BlockAlignment
import com.pdftools.core.convert.analysis.LayoutBlock
import com.pdftools.core.convert.analysis.LayoutReconstructor
import com.pdftools.core.convert.analysis.PdfContentAnalyzer
import com.pdftools.core.convert.analysis.PdfTextRun
import com.pdftools.core.convert.analysis.VectorPathKind
import com.pdftools.core.convert.table.PdfTableDetector
import com.pdftools.core.convert.table.RichDetectedTable
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.apache.poi.sl.usermodel.PictureData.PictureType
import org.apache.poi.ss.usermodel.BorderStyle
import org.apache.poi.ss.usermodel.FillPatternType
import org.apache.poi.ss.usermodel.IndexedColors
import org.apache.poi.ss.util.CellRangeAddress
import org.apache.poi.util.Units
import org.apache.poi.wp.usermodel.HeaderFooterType
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xslf.usermodel.XSLFAutoShape
import org.apache.poi.xslf.usermodel.XSLFShape
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.BreakType
import org.apache.poi.xwpf.usermodel.Document
import org.apache.poi.xwpf.usermodel.ParagraphAlignment
import org.apache.poi.xwpf.usermodel.UnderlinePatterns
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.apache.poi.xwpf.usermodel.XWPFParagraph
import org.apache.poi.xwpf.usermodel.XWPFTable
import org.openxmlformats.schemas.drawingml.x2006.main.CTPoint2D
import org.openxmlformats.schemas.drawingml.x2006.main.CTPositiveSize2D
import org.openxmlformats.schemas.drawingml.x2006.main.CTTransform2D
import org.openxmlformats.schemas.presentationml.x2006.main.CTPicture
import org.openxmlformats.schemas.presentationml.x2006.main.CTShape
import org.openxmlformats.schemas.wordprocessingml.x2006.main.STMerge
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * On-device PDF -> Office converters powered by PDFBox-Android + Apache POI (XWPF, XSSF, XSLF).
 * Strictly avoids desktop `java.awt.*` classes so every converter runs cleanly on Android ART.
 */
object PdfToOfficeEngines {

  // ============================================================================================
  // 1. PDF -> WORD / DOCX (Apache POI XWPF)
  // ============================================================================================

  suspend fun convertPdfToDocx(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.03f, "Opening PDF for Word conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0
      var imagesExported = 0

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          val pageIndices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = pageIndices.size.coerceAtLeast(1)
          val cachePrefix = if (pd.numberOfPages <= 40) PdfContentAnalyzer.cachePrefixFor(inputFile) else null

          val detectedHeaderCandidates = mutableListOf<String>()
          val detectedFooterCandidates = mutableListOf<String>()

          XWPFDocument().use { xwpf ->
            // Copy PDF metadata into DOCX core properties
            runCatching {
              val coreProps = xwpf.properties.coreProperties
              pd.documentInformation.title?.takeIf { it.isNotBlank() }?.let { coreProps.title = it }
              pd.documentInformation.author?.takeIf { it.isNotBlank() }?.let { coreProps.creator = it }
            }

            pageIndices.forEachIndexed { pos, pageIdx ->
              if (isCancelled()) throw CancellationException("Cancelled")
              onProgress(
                0.06f + 0.84f * (pos.toFloat() / total.toFloat()),
                "Converting page ${pageIdx + 1} of ${pd.numberOfPages} to DOCX…",
              )

              val analysis =
                PdfContentAnalyzer.analyzePage(
                  document = pd,
                  pageIndex0 = pageIdx,
                  extractImages = true,
                  cacheKeyPrefix = cachePrefix,
                )

              val ocrResult = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
              if (ocrResult != null) pagesOcrd++

              val pageTables =
                if (options.detectTables && ocrResult == null) {
                  PdfTableDetector.detectRichTables(analysis, pageIdx + 1)
                } else {
                  emptyList()
                }
              tablesFound += pageTables.size

              val reconstructed =
                LayoutReconstructor.reconstruct(
                  analysis = analysis,
                  tables = pageTables,
                  ocrFallback = ocrResult,
                  includeImages = true,
                )

              reconstructed.headerText?.let { detectedHeaderCandidates.add(it) }
              reconstructed.footerText?.let { detectedFooterCandidates.add(it) }

              if (pos > 0) {
                val breakPara = xwpf.createParagraph()
                breakPara.createRun().addBreak(BreakType.PAGE)
              }

              // Optional scanned page background image for scanned/OCR pages
              if (ocrResult != null && options.includeScanBackgroundInWord) {
                val rendered =
                  deps.rasterizer.renderPage(
                    renderablePdfFile = renderableFile,
                    pageIndex0 = pageIdx,
                    pageWidthPt = analysis.widthPt,
                    pageHeightPt = analysis.heightPt,
                    spec = PageRenderSpec(dpi = 120, format = "jpg", jpegQuality = 78),
                    analysisHint = analysis,
                  )
                addInlinePicture(xwpf, rendered.encodedBytes, rendered.mimeType, 450.0, (450.0 * rendered.heightPx / max(1, rendered.widthPx)))
                imagesExported++
              }

              if (options.wordLayoutMode == WordLayoutMode.EXACT && reconstructed.columnCount >= 2 && analysis.textRuns.isNotEmpty()) {
                // Exact layout mode for multi-column pages: preserve left/right column boxes in borderless grid
                val midX = analysis.widthPt * 0.5f
                val leftBlocks = reconstructed.blocks.filter { it.x < midX }
                val rightBlocks = reconstructed.blocks.filter { it.x >= midX }
                val grid = xwpf.createTable(1, 2)
                clearTableBorders(grid)
                val row = grid.getRow(0)
                writeBlocksToCell(row.getCell(0), leftBlocks, analysis.links)
                writeBlocksToCell(row.getCell(1), rightBlocks, analysis.links)
              } else {
                // Flowing text mode (default, best editability) or single-column exact
                var orderedCounter = 0
                for (block in reconstructed.blocks) {
                  when (block) {
                    is LayoutBlock.Heading -> {
                      orderedCounter = 0
                      val p = xwpf.createParagraph()
                      p.spacingBefore = 180
                      p.spacingAfter = 80
                      if (block.isRtl) applyRtlParagraph(p)
                      val sizePt = when (block.level) {
                        1 -> 18.0
                        2 -> 14.5
                        else -> 12.5
                      }
                      writeStyledRuns(
                        para = p,
                        runs = block.runs,
                        fallbackText = block.text,
                        forceBold = true,
                        overrideSizePt = sizePt,
                        links = analysis.links,
                      )
                    }

                    is LayoutBlock.Paragraph -> {
                      orderedCounter = 0
                      val p = xwpf.createParagraph()
                      p.spacingAfter = 100
                      p.alignment =
                        when (block.alignment) {
                          BlockAlignment.CENTER -> ParagraphAlignment.CENTER
                          BlockAlignment.RIGHT -> ParagraphAlignment.RIGHT
                          BlockAlignment.LEFT -> ParagraphAlignment.LEFT
                        }
                      if (block.isRtl) applyRtlParagraph(p)
                      writeStyledRuns(
                        para = p,
                        runs = block.runs,
                        fallbackText = block.text,
                        links = analysis.links,
                      )
                    }

                    is LayoutBlock.ListItem -> {
                      val p = xwpf.createParagraph()
                      p.indentationLeft = 360
                      p.spacingAfter = 60
                      if (block.isRtl) applyRtlParagraph(p)
                      val prefix =
                        if (block.ordered) {
                          orderedCounter++
                          "${orderedCounter}. "
                        } else {
                          orderedCounter = 0
                          "• "
                        }
                      val bulletRun = p.createRun()
                      bulletRun.setText(prefix)
                      bulletRun.isBold = true
                      writeStyledRuns(
                        para = p,
                        runs = emptyList(),
                        fallbackText = block.text,
                        baseRun = block.runs.firstOrNull(),
                        links = analysis.links,
                      )
                    }

                    is LayoutBlock.CodeBlock -> {
                      orderedCounter = 0
                      val p = xwpf.createParagraph()
                      p.indentationLeft = 240
                      p.spacingBefore = 80
                      p.spacingAfter = 80
                      block.code.lines().forEachIndexed { idx, ln ->
                        val r = p.createRun()
                        r.fontFamily = "Courier New"
                        r.fontSize = 9
                        r.setText(ln)
                        if (idx < block.code.lines().lastIndex) r.addBreak()
                      }
                    }

                    is LayoutBlock.Table -> {
                      orderedCounter = 0
                      writeXwpfTable(xwpf, block.table)
                    }

                    is LayoutBlock.Image -> {
                      orderedCounter = 0
                      val drawW = block.image.width.toDouble().coerceIn(48.0, 460.0)
                      val drawH = (drawW * block.image.height / max(1f, block.image.width)).coerceIn(32.0, 620.0)
                      if (addInlinePicture(xwpf, block.image.bytes, block.image.mimeType, drawW, drawH)) {
                        imagesExported++
                      }
                    }
                  }
                }
              }

              // If a page produced zero blocks and no OCR text, add an honest warning instead of silent drop
              if (reconstructed.blocks.isEmpty() && analysis.embeddedImages.isEmpty()) {
                warnings.add("Page ${pageIdx + 1} contained no extractable text or images.")
              }
              pagesConverted++
            }

            // Apply repeating header/footer if detected across >= 2 pages
            if (detectedHeaderCandidates.size >= 2) {
              val commonHeader = detectedHeaderCandidates.groupingBy { it }.eachCount().maxByOrNull { it.value }
              if (commonHeader != null && commonHeader.value >= 2) {
                runCatching {
                  val header = xwpf.createHeader(HeaderFooterType.DEFAULT)
                  val hp = header.createParagraph()
                  hp.alignment = ParagraphAlignment.RIGHT
                  hp.createRun().apply {
                    fontSize = 9
                    color = "666666"
                    setText(commonHeader.key)
                  }
                }
              }
            }
            if (detectedFooterCandidates.size >= 2) {
              val commonFooter = detectedFooterCandidates.groupingBy { it }.eachCount().maxByOrNull { it.value }
              if (commonFooter != null && commonFooter.value >= 2) {
                runCatching {
                  val footer = xwpf.createFooter(HeaderFooterType.DEFAULT)
                  val fp = footer.createParagraph()
                  fp.alignment = ParagraphAlignment.CENTER
                  fp.createRun().apply {
                    fontSize = 9
                    color = "666666"
                    setText(commonFooter.key)
                  }
                }
              }
            }

            onProgress(0.95f, "Writing DOCX file…")
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos -> xwpf.write(fos) }
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      onProgress(1f, "DOCX conversion complete")
      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
        stats =
          ConversionSummaryStats(
            pagesConverted = pagesConverted,
            pagesOcrd = pagesOcrd,
            tablesFound = tablesFound,
            imagesExported = imagesExported,
            warnings = warnings.distinct(),
          ),
      )
    }

  private fun writeStyledRuns(
    para: XWPFParagraph,
    runs: List<PdfTextRun>,
    fallbackText: String,
    forceBold: Boolean = false,
    overrideSizePt: Double? = null,
    baseRun: PdfTextRun? = null,
    links: List<com.pdftools.core.convert.analysis.PdfLinkAnnotation> = emptyList(),
  ) {
    if (runs.isEmpty()) {
      val r = para.createRun()
      r.fontFamily = baseRun?.mappedFontFamily ?: "Arial"
      r.fontSize = (overrideSizePt ?: baseRun?.fontSizePt?.toDouble() ?: 11.0).roundToInt().coerceIn(7, 48)
      r.isBold = forceBold || (baseRun?.isBold == true)
      r.isItalic = baseRun?.isItalic == true
      if (baseRun?.isUnderlined == true) r.underline = UnderlinePatterns.SINGLE
      r.color = hexRgb(baseRun?.colorRgb ?: 0x111111)
      r.setText(fallbackText)
      return
    }

    for (tr in runs) {
      val matchingLink =
        links.firstOrNull { lk ->
          val cx = tr.x + tr.width * 0.5f
          cx >= lk.x - 4f && cx <= lk.x + lk.width + 4f && tr.y >= lk.y - 4f && tr.y <= lk.y + lk.height + 6f
        }

      val xRun =
        if (matchingLink != null) {
          runCatching { para.createHyperlinkRun(matchingLink.url) }.getOrElse { para.createRun() }
        } else {
          para.createRun()
        }

      xRun.fontFamily = tr.mappedFontFamily
      xRun.fontSize = (overrideSizePt ?: tr.fontSizePt.toDouble()).roundToInt().coerceIn(7, 48)
      xRun.isBold = forceBold || tr.isBold
      xRun.isItalic = tr.isItalic
      if (tr.isUnderlined || matchingLink != null) xRun.underline = UnderlinePatterns.SINGLE
      xRun.color = if (matchingLink != null) "1A56DB" else hexRgb(tr.colorRgb)
      xRun.setText(tr.text)
    }
  }

  private fun writeXwpfTable(xwpf: XWPFDocument, table: RichDetectedTable) {
    if (table.rowCount <= 0 || table.colCount <= 0) return
    val xTable = xwpf.createTable(table.rowCount, table.colCount)
    for (cell in table.cells) {
      if (cell.row !in 0 until table.rowCount || cell.col !in 0 until table.colCount) continue
      val xCell = xTable.getRow(cell.row).getCell(cell.col)
      val p = xCell.paragraphs.firstOrNull() ?: xCell.addParagraph()
      val r = p.createRun()
      r.fontFamily = "Arial"
      r.fontSize = 10
      r.isBold = cell.row == 0
      r.setText(cell.text)

      // Horizontal colSpan via gridSpan
      if (cell.colSpan > 1) {
        runCatching {
          val tcPr = xCell.ctTc.tcPr ?: xCell.ctTc.addNewTcPr()
          val span = tcPr.gridSpan ?: tcPr.addNewGridSpan()
          span.`val` = BigInteger.valueOf(cell.colSpan.toLong())
        }
      }
      // Vertical rowSpan via vMerge
      if (cell.rowSpan > 1) {
        runCatching {
          val tcPr = xCell.ctTc.tcPr ?: xCell.ctTc.addNewTcPr()
          val vm = tcPr.vMerge ?: tcPr.addNewVMerge()
          vm.`val` = STMerge.RESTART
          for (rr in (cell.row + 1) until min(table.rowCount, cell.row + cell.rowSpan)) {
            val contCell = xTable.getRow(rr).getCell(cell.col)
            val cPr = contCell.ctTc.tcPr ?: contCell.ctTc.addNewTcPr()
            val cVm = cPr.vMerge ?: cPr.addNewVMerge()
            cVm.`val` = STMerge.CONTINUE
          }
        }
      }
    }
    xwpf.createParagraph().spacingAfter = 80
  }

  private fun writeBlocksToCell(
    cell: org.apache.poi.xwpf.usermodel.XWPFTableCell,
    blocks: List<LayoutBlock>,
    links: List<com.pdftools.core.convert.analysis.PdfLinkAnnotation>,
  ) {
    blocks.forEachIndexed { idx, block ->
      val p = if (idx == 0 && cell.paragraphs.isNotEmpty()) cell.paragraphs[0] else cell.addParagraph()
      when (block) {
        is LayoutBlock.Heading -> writeStyledRuns(p, block.runs, block.text, forceBold = true, links = links)
        is LayoutBlock.Paragraph -> writeStyledRuns(p, block.runs, block.text, links = links)
        is LayoutBlock.ListItem -> writeStyledRuns(p, emptyList(), "• ${block.text}", baseRun = block.runs.firstOrNull(), links = links)
        is LayoutBlock.CodeBlock -> p.createRun().apply { fontFamily = "Courier New"; fontSize = 9; setText(block.code) }
        is LayoutBlock.Table -> p.createRun().setText(block.table.rows.joinToString("\n") { it.joinToString(" | ") })
        is LayoutBlock.Image -> Unit
      }
    }
  }

  private fun clearTableBorders(table: XWPFTable) {
    runCatching {
      table.setTopBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF")
      table.setBottomBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF")
      table.setLeftBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF")
      table.setRightBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF")
      table.setInsideHBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF")
      table.setInsideVBorder(XWPFTable.XWPFBorderType.NONE, 0, 0, "FFFFFF")
    }
  }

  private fun addInlinePicture(
    xwpf: XWPFDocument,
    bytes: ByteArray,
    mimeType: String,
    widthPt: Double,
    heightPt: Double,
  ): Boolean {
    return runCatching {
      val picType = if (mimeType.contains("jpeg") || mimeType.contains("jpg")) Document.PICTURE_TYPE_JPEG else Document.PICTURE_TYPE_PNG
      val ext = if (picType == Document.PICTURE_TYPE_JPEG) "jpg" else "png"
      val p = xwpf.createParagraph()
      p.alignment = ParagraphAlignment.CENTER
      val run = p.createRun()
      ByteArrayInputStream(bytes).use { bis ->
        run.addPicture(bis, picType, "image.$ext", Units.toEMU(widthPt), Units.toEMU(heightPt))
      }
      true
    }.getOrDefault(false)
  }

  private fun applyRtlParagraph(p: XWPFParagraph) {
    runCatching {
      val pPr = p.ctp.pPr ?: p.ctp.addNewPPr()
      pPr.addNewBidi()
    }
  }

  // ============================================================================================
  // 2. PDF -> EXCEL / XLSX (Apache POI XSSF)
  // ============================================================================================

  suspend fun convertPdfToXlsx(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.03f, "Opening PDF for Excel conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          val pageIndices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = pageIndices.size.coerceAtLeast(1)
          val cachePrefix = if (pd.numberOfPages <= 40) PdfContentAnalyzer.cachePrefixFor(inputFile) else null

          XSSFWorkbook().use { wb ->
            val dataFormat = wb.createDataFormat()
            val headerStyle =
              wb.createCellStyle().apply {
                val f = wb.createFont().apply { bold = true }
                setFont(f)
                fillForegroundColor = IndexedColors.GREY_25_PERCENT.index
                fillPattern = FillPatternType.SOLID_FOREGROUND
                borderBottom = BorderStyle.THIN
              }
            val currencyStyle = wb.createCellStyle().apply { setDataFormat(dataFormat.getFormat("#,##0.00")) }
            val percentStyle = wb.createCellStyle().apply { setDataFormat(dataFormat.getFormat("0.00%")) }
            val dateStyle = wb.createCellStyle().apply { setDataFormat(dataFormat.getFormat("yyyy-mm-dd")) }

            var sheetsCreated = 0

            pageIndices.forEachIndexed { pos, pageIdx ->
              if (isCancelled()) throw CancellationException("Cancelled")
              onProgress(
                0.06f + 0.85f * (pos.toFloat() / total.toFloat()),
                "Detecting tables on page ${pageIdx + 1} of ${pd.numberOfPages}…",
              )

              val analysis =
                PdfContentAnalyzer.analyzePage(
                  document = pd,
                  pageIndex0 = pageIdx,
                  extractImages = false,
                  cacheKeyPrefix = cachePrefix,
                )

              val ocrResult = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
              if (ocrResult != null) pagesOcrd++

              val pageTables =
                if (ocrResult == null) {
                  PdfTableDetector.detectRichTables(analysis, pageIdx + 1)
                    .filter { it.id !in options.excludedTableIds }
                } else {
                  emptyList()
                }
              tablesFound += pageTables.size

              if (pageTables.isNotEmpty()) {
                if (options.excelSheetMode == ExcelSheetMode.ONE_PER_TABLE) {
                  pageTables.forEachIndexed { tIdx, table ->
                    val name = uniqueSheetName(wb, if (pageTables.size == 1) "Page_${pageIdx + 1}" else "Page_${pageIdx + 1}_T${tIdx + 1}")
                    val sheet = wb.createSheet(name)
                    writeRichTableToSheet(sheet, table, startRow = 0, headerStyle, currencyStyle, percentStyle, dateStyle)
                    sheetsCreated++
                  }
                } else {
                  val sheet = wb.createSheet(uniqueSheetName(wb, "Page_${pageIdx + 1}"))
                  var rowCursor = 0
                  for (table in pageTables) {
                    rowCursor = writeRichTableToSheet(sheet, table, startRow = rowCursor, headerStyle, currencyStyle, percentStyle, dateStyle)
                    rowCursor += 2
                  }
                  sheetsCreated++
                }
              } else if (options.excelIncludeNonTableText) {
                val reconstructed = LayoutReconstructor.reconstruct(analysis, emptyList(), ocrResult, includeImages = false)
                val lines = reconstructed.linesInReadingOrder.map { it.text }.filter { it.isNotBlank() }
                if (lines.isNotEmpty()) {
                  val sheet = wb.createSheet(uniqueSheetName(wb, "Page_${pageIdx + 1}"))
                  val maxLen = lines.maxOf { it.length }.coerceIn(14, 70)
                  lines.forEachIndexed { rIdx, line ->
                    val row = sheet.createRow(rIdx)
                    setTypedExcelCell(row.createCell(0), line, isHeader = false, headerStyle, currencyStyle, percentStyle, dateStyle)
                  }
                  sheet.setColumnWidth(0, (maxLen + 4) * 256)
                  sheetsCreated++
                }
              } else {
                warnings.add("No tables detected on page ${pageIdx + 1}.")
              }
              pagesConverted++
            }

            if (sheetsCreated == 0) {
              val fallback = wb.createSheet("Summary")
              fallback.createRow(0).createCell(0).setCellValue("No tables or text lines were extracted from the selected pages.")
              fallback.setColumnWidth(0, 60 * 256)
              warnings.add("No tables found across selected pages.")
            }

            onProgress(0.95f, "Writing XLSX workbook…")
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos -> wb.write(fos) }
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      onProgress(1f, "XLSX conversion complete")
      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
        stats =
          ConversionSummaryStats(
            pagesConverted = pagesConverted,
            pagesOcrd = pagesOcrd,
            tablesFound = tablesFound,
            warnings = warnings.distinct(),
          ),
      )
    }

  private fun writeRichTableToSheet(
    sheet: org.apache.poi.xssf.usermodel.XSSFSheet,
    table: RichDetectedTable,
    startRow: Int,
    headerStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
    currencyStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
    percentStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
    dateStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
  ): Int {
    val colWidths = IntArray(max(1, table.colCount)) { 10 }
    val createdRows = mutableMapOf<Int, org.apache.poi.xssf.usermodel.XSSFRow>()
    fun rowAt(r: Int) = createdRows.getOrPut(r) { sheet.createRow(startRow + r) }

    for (cell in table.cells) {
      val xRow = rowAt(cell.row)
      val xCell = xRow.createCell(cell.col)
      setTypedExcelCell(xCell, cell.text, isHeader = cell.row == 0, headerStyle, currencyStyle, percentStyle, dateStyle)
      if (cell.col in colWidths.indices) {
        colWidths[cell.col] = max(colWidths[cell.col], min(cell.text.length + 3, 45))
      }
      if (cell.rowSpan > 1 || cell.colSpan > 1) {
        val lastRow = startRow + cell.row + cell.rowSpan - 1
        val lastCol = cell.col + cell.colSpan - 1
        if (lastRow > startRow + cell.row || lastCol > cell.col) {
          runCatching {
            sheet.addMergedRegion(CellRangeAddress(startRow + cell.row, lastRow, cell.col, lastCol))
          }
        }
      }
    }

    for (c in colWidths.indices) {
      sheet.setColumnWidth(c, colWidths[c] * 256)
    }
    return startRow + table.rowCount
  }

  internal sealed interface ParsedCellValue {
    data class NumberVal(val value: Double, val isCurrency: Boolean = false, val isPercent: Boolean = false) : ParsedCellValue
    data class DateVal(val date: Date) : ParsedCellValue
    data class TextVal(val text: String) : ParsedCellValue
  }

  private val DATE_FORMATS =
    listOf("yyyy-MM-dd", "dd/MM/yyyy", "MM/dd/yyyy", "dd.MM.yyyy", "dd-MM-yyyy")

  internal fun parseCellValue(raw: String): ParsedCellValue {
    val trimmed = raw.trim()
    if (trimmed.isEmpty()) return ParsedCellValue.TextVal("")

    // Percent (e.g. "15.5%", "-4%")
    if (trimmed.endsWith("%")) {
      val num = trimmed.dropLast(1).replace(",", "").trim().toDoubleOrNull()
      if (num != null) return ParsedCellValue.NumberVal(num / 100.0, isPercent = true)
    }

    // Currency / formatted number (e.g. "$1,250.00", "€49.90", "₹500", "1,234.56", "-42.5")
    val hasCurrency = trimmed.first() in setOf('$', '€', '£', '¥', '₹')
    val stripped =
      trimmed
        .removePrefix("$").removePrefix("€").removePrefix("£").removePrefix("¥").removePrefix("₹")
        .replace(",", "")
        .trim()
    val plainNum = stripped.toDoubleOrNull()
    if (plainNum != null && !stripped.equals("NaN", true) && !stripped.equals("Infinity", true)) {
      return ParsedCellValue.NumberVal(plainNum, isCurrency = hasCurrency)
    }

    // Date patterns
    if (trimmed.length in 8..10 && (trimmed.contains('-') || trimmed.contains('/') || trimmed.contains('.'))) {
      for (fmt in DATE_FORMATS) {
        val parsed =
          runCatching {
            SimpleDateFormat(fmt, Locale.US).apply { isLenient = false }.parse(trimmed)
          }.getOrNull()
        if (parsed != null) return ParsedCellValue.DateVal(parsed)
      }
    }

    return ParsedCellValue.TextVal(trimmed)
  }

  private fun setTypedExcelCell(
    cell: org.apache.poi.xssf.usermodel.XSSFCell,
    raw: String,
    isHeader: Boolean,
    headerStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
    currencyStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
    percentStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
    dateStyle: org.apache.poi.xssf.usermodel.XSSFCellStyle,
  ) {
    if (isHeader) {
      cell.setCellValue(raw)
      cell.cellStyle = headerStyle
      return
    }
    when (val parsed = parseCellValue(raw)) {
      is ParsedCellValue.NumberVal -> {
        cell.setCellValue(parsed.value)
        if (parsed.isPercent) cell.cellStyle = percentStyle
        else if (parsed.isCurrency) cell.cellStyle = currencyStyle
      }
      is ParsedCellValue.DateVal -> {
        cell.setCellValue(parsed.date)
        cell.cellStyle = dateStyle
      }
      is ParsedCellValue.TextVal -> cell.setCellValue(parsed.text)
    }
  }

  private fun uniqueSheetName(wb: XSSFWorkbook, desired: String): String {
    val clean = desired.replace(Regex("[\\\\/*?:\\[\\]]"), "_").take(28).ifBlank { "Sheet" }
    var candidate = clean
    var i = 2
    while (wb.getSheet(candidate) != null) {
      candidate = "${clean.take(25)}_$i"
      i++
    }
    return candidate
  }

  // ============================================================================================
  // 3. PDF -> POWERPOINT / PPTX (Apache POI XSLF — zero java.awt usage!)
  // ============================================================================================

  suspend fun convertPdfToPptx(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.03f, "Opening PDF for PowerPoint conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var imagesExported = 0

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          val pageIndices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = pageIndices.size.coerceAtLeast(1)
          val cachePrefix = if (pd.numberOfPages <= 40) PdfContentAnalyzer.cachePrefixFor(inputFile) else null

          XMLSlideShow().use { ppt ->
            // Match slide size to first selected PDF page (directly via OpenXML CTSlideSize — no java.awt.Dimension!)
            val firstBox = pd.getPage(pageIndices.first()).let { it.cropBox ?: it.mediaBox }
            val slideWPt = firstBox.width.coerceIn(200f, 1440f).toDouble()
            val slideHPt = firstBox.height.coerceIn(200f, 1440f).toDouble()
            setPptSlideSizePt(ppt, slideWPt, slideHPt)

            pageIndices.forEachIndexed { pos, pageIdx ->
              if (isCancelled()) throw CancellationException("Cancelled")
              onProgress(
                0.06f + 0.85f * (pos.toFloat() / total.toFloat()),
                "Building slide ${pos + 1} of $total…",
              )

              val analysis =
                PdfContentAnalyzer.analyzePage(
                  document = pd,
                  pageIndex0 = pageIdx,
                  extractImages = options.pptMode == PptConvertMode.EDITABLE,
                  cacheKeyPrefix = cachePrefix,
                )

              val ocrResult = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
              if (ocrResult != null) pagesOcrd++

              val slide = ppt.createSlide()
              val scaleX = slideWPt / analysis.widthPt.coerceAtLeast(1f)
              val scaleY = slideHPt / analysis.heightPt.coerceAtLeast(1f)

              if (options.pptMode == PptConvertMode.IMAGE_WITH_TEXT) {
                // Render full page as slide picture + hidden searchable text box overlay
                val rendered =
                  deps.rasterizer.renderPage(
                    renderablePdfFile = renderableFile,
                    pageIndex0 = pageIdx,
                    pageWidthPt = analysis.widthPt,
                    pageHeightPt = analysis.heightPt,
                    spec = PageRenderSpec(dpi = options.dpi.coerceIn(100, 300), format = "png"),
                    analysisHint = analysis,
                  )
                val picData = ppt.addPicture(rendered.encodedBytes, PictureType.PNG)
                val picShape = slide.createPicture(picData)
                setShapeAnchorPt(picShape, 0.0, 0.0, slideWPt, slideHPt)
                imagesExported++

                val searchText = ocrResult?.fullText?.ifBlank { analysis.rawText } ?: analysis.rawText
                if (searchText.isNotBlank()) {
                  val hiddenBox = slide.createTextBox()
                  setShapeAnchorPt(hiddenBox, 8.0, 8.0, slideWPt - 16.0, slideHPt - 16.0)
                  hiddenBox.clearText()
                  val p = hiddenBox.addNewTextParagraph()
                  val r = p.addNewTextRun()
                  r.fontSize = 8.0
                  r.setText(searchText)
                  setTextRunAlphaTransparent(r)
                }
              } else {
                // EDITABLE MODE: images, vector rectangles/lines, and positioned text boxes
                for (img in analysis.embeddedImages) {
                  runCatching {
                    val picType = if (img.mimeType.contains("jpeg")) PictureType.JPEG else PictureType.PNG
                    val picData = ppt.addPicture(img.bytes, picType)
                    val pic = slide.createPicture(picData)
                    setShapeAnchorPt(
                      pic,
                      img.x * scaleX,
                      img.y * scaleY,
                      max(10.0, img.width * scaleX),
                      max(10.0, img.height * scaleY),
                    )
                    imagesExported++
                  }
                }

                // Add notable vector rectangles (cards/charts/banners)
                for (vec in analysis.vectorPaths.filter { it.kind == VectorPathKind.RECT && it.width >= 20f && it.height >= 12f }.take(40)) {
                  runCatching {
                    val rectShape: XSLFAutoShape = slide.createAutoShape()
                    setShapeAnchorPt(rectShape, vec.minX * scaleX, vec.minY * scaleY, vec.width * scaleX, vec.height * scaleY)
                  }
                }

                // Place reconstructed text lines/paragraphs at original PDF positions
                val reconstructed = LayoutReconstructor.reconstruct(analysis, emptyList(), ocrResult, includeImages = false)
                for (block in reconstructed.blocks) {
                  val (text, runs, boldForce, sizeOverride) =
                    when (block) {
                      is LayoutBlock.Heading -> Quad(block.text, block.runs, true, if (block.level == 1) 22.0 else 16.0)
                      is LayoutBlock.Paragraph -> Quad(block.text, block.runs, false, null)
                      is LayoutBlock.ListItem -> Quad("${if (block.ordered) block.marker else "•"} ${block.text}", block.runs, false, null)
                      is LayoutBlock.CodeBlock -> Quad(block.code, emptyList(), false, 10.0)
                      else -> continue
                    }
                  if (text.isBlank()) continue
                  val boxX = (block.x * scaleX).coerceIn(4.0, slideWPt - 40.0)
                  val boxY = (block.y * scaleY - 14.0).coerceIn(4.0, slideHPt - 24.0)
                  val boxW = (slideWPt - boxX - 16.0).coerceAtLeast(80.0)
                  val estLines = max(1, (text.length / 65) + text.count { it == '\n' } + 1)
                  val fontSizePt = sizeOverride ?: runs.firstOrNull()?.fontSizePt?.toDouble()?.coerceIn(8.0, 44.0) ?: 12.0
                  val boxH = (estLines * fontSizePt * 1.45 + 10.0).coerceIn(22.0, slideHPt - boxY)

                  val tb = slide.createTextBox()
                  setShapeAnchorPt(tb, boxX, boxY, boxW, boxH)
                  tb.clearText()
                  val p = tb.addNewTextParagraph()
                  if (runs.isNotEmpty()) {
                    for (tr in runs) {
                      val r = p.addNewTextRun()
                      r.fontFamily = tr.mappedFontFamily
                      r.fontSize = (sizeOverride ?: tr.fontSizePt.toDouble()).coerceIn(8.0, 48.0)
                      r.isBold = boldForce || tr.isBold
                      r.isItalic = tr.isItalic
                      r.isUnderlined = tr.isUnderlined
                      setTextRunColorRgb(r, tr.colorRgb)
                      r.setText(tr.text)
                    }
                  } else {
                    val r = p.addNewTextRun()
                    r.fontFamily = if (block is LayoutBlock.CodeBlock) "Courier New" else "Arial"
                    r.fontSize = fontSizePt
                    r.isBold = boldForce
                    r.setText(text)
                  }
                }
              }
              pagesConverted++
            }

            onProgress(0.95f, "Writing PPTX presentation…")
            outputFile.parentFile?.mkdirs()
            FileOutputStream(outputFile).use { fos -> ppt.write(fos) }
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      onProgress(1f, "PPTX conversion complete")
      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/vnd.openxmlformats-officedocument.presentationml.presentation",
        stats =
          ConversionSummaryStats(
            pagesConverted = pagesConverted,
            pagesOcrd = pagesOcrd,
            imagesExported = imagesExported,
            warnings = warnings.distinct(),
          ),
      )
    }

  private data class Quad<A, B, C, D>(val a: A, val b: B, val c: C, val d: D)

  private fun setPptSlideSizePt(ppt: XMLSlideShow, widthPt: Double, heightPt: Double) {
    runCatching {
      val pres = ppt.ctPresentation
      val sldSz = pres.sldSz ?: pres.addNewSldSz()
      sldSz.cx = Units.toEMU(widthPt)
      sldSz.cy = Units.toEMU(heightPt)
    }
  }

  private fun setShapeAnchorPt(shape: XSLFShape, xPt: Double, yPt: Double, wPt: Double, hPt: Double) {
    runCatching {
      val xml = shape.xmlObject
      val xfrm: CTTransform2D? =
        when (xml) {
          is CTShape -> {
            val spPr = xml.spPr ?: xml.addNewSpPr()
            spPr.xfrm ?: spPr.addNewXfrm()
          }
          is CTPicture -> {
            val spPr = xml.spPr ?: xml.addNewSpPr()
            spPr.xfrm ?: spPr.addNewXfrm()
          }
          else -> null
        }
      if (xfrm != null) {
        val off: CTPoint2D = xfrm.off ?: xfrm.addNewOff()
        off.x = Units.toEMU(max(0.0, xPt))
        off.y = Units.toEMU(max(0.0, yPt))
        val ext: CTPositiveSize2D = xfrm.ext ?: xfrm.addNewExt()
        ext.cx = Units.toEMU(max(4.0, wPt)).toLong()
        ext.cy = Units.toEMU(max(4.0, hPt)).toLong()
      }
    }
  }

  private fun setTextRunColorRgb(run: org.apache.poi.xslf.usermodel.XSLFTextRun, rgb: Int) {
    runCatching {
      val rPr = run.getRPr(true)
      val solid = rPr.solidFill ?: rPr.addNewSolidFill()
      val srgb = solid.srgbClr ?: solid.addNewSrgbClr()
      srgb.`val` = byteArrayOf(((rgb shr 16) and 0xFF).toByte(), ((rgb shr 8) and 0xFF).toByte(), (rgb and 0xFF).toByte())
    }
  }

  private fun setTextRunAlphaTransparent(run: org.apache.poi.xslf.usermodel.XSLFTextRun) {
    runCatching {
      val rPr = run.getRPr(true)
      val solid = rPr.solidFill ?: rPr.addNewSolidFill()
      val srgb = solid.srgbClr ?: solid.addNewSrgbClr()
      srgb.`val` = byteArrayOf(0x00, 0x00, 0x00)
      srgb.addNewAlpha().`val` = 0
    }
  }

  private fun hexRgb(rgb: Int): String = String.format("%06X", rgb and 0xFFFFFF)
}
