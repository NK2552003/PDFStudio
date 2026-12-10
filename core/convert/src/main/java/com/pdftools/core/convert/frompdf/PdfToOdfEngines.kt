package com.pdftools.core.convert.frompdf

import com.pdftools.core.convert.ConversionSummaryStats
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.PptConvertMode
import com.pdftools.core.convert.analysis.LayoutBlock
import com.pdftools.core.convert.analysis.LayoutReconstructor
import com.pdftools.core.convert.analysis.PdfContentAnalyzer
import com.pdftools.core.convert.odf.OdfDocumentCodec
import com.pdftools.core.convert.odf.OdfEmbeddedPicture
import com.pdftools.core.convert.odf.OdfRichCell
import com.pdftools.core.convert.odf.OdfRichParagraph
import com.pdftools.core.convert.odf.OdfRichTable
import com.pdftools.core.convert.odf.OdfSlideFrame
import com.pdftools.core.convert.odf.OdfSlidePage
import com.pdftools.core.convert.table.PdfTableDetector
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import kotlin.math.max

/**
 * On-device PDF -> OpenDocument (ODT, ODS, ODP) converters sharing the exact same
 * analysis, layout, table-detection, and OCR pipelines as the Office converters.
 */
object PdfToOdfEngines {

  private const val PT_TO_CM = 2.54 / 72.0

  suspend fun convertPdfToOdt(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for ODT conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0
      var imagesExported = 0

      val paragraphs = mutableListOf<OdfRichParagraph>()
      val tables = mutableListOf<OdfRichTable>()
      val pictures = mutableListOf<OdfEmbeddedPicture>()
      var title = inputFile.nameWithoutExtension
      var author = ""

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          title = pd.documentInformation.title?.takeIf { it.isNotBlank() } ?: title
          author = pd.documentInformation.author.orEmpty()
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.08f + 0.82f * (pos.toFloat() / total), "Extracting page ${pageIdx + 1} to ODT…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = true)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            val pageTables = if (options.detectTables && ocr == null) PdfTableDetector.detectRichTables(analysis, pageIdx + 1) else emptyList()
            tablesFound += pageTables.size

            val reconstructed = LayoutReconstructor.reconstruct(analysis, pageTables, ocr, includeImages = true)
            for (block in reconstructed.blocks) {
              when (block) {
                is LayoutBlock.Heading -> paragraphs.add(OdfRichParagraph(block.text, headingLevel = block.level, isBold = true, isRtl = block.isRtl))
                is LayoutBlock.Paragraph -> {
                  val bold = block.runs.isNotEmpty() && block.runs.all { it.isBold }
                  val italic = block.runs.isNotEmpty() && block.runs.all { it.isItalic }
                  paragraphs.add(OdfRichParagraph(block.text, isBold = bold, isItalic = italic, isRtl = block.isRtl))
                }
                is LayoutBlock.ListItem -> {
                  val prefix = if (block.ordered) "${block.marker} " else "• "
                  paragraphs.add(OdfRichParagraph("$prefix${block.text}", isRtl = block.isRtl))
                }
                is LayoutBlock.CodeBlock -> paragraphs.add(OdfRichParagraph(block.code, isCode = true))
                is LayoutBlock.Table -> {
                  val t = block.table
                  tables.add(
                    OdfRichTable(
                      name = "Table_${tables.size + 1}",
                      rowCount = t.rowCount,
                      colCount = t.colCount,
                      cells = t.cells.map { c -> OdfRichCell(c.row, c.col, c.text, rowSpan = c.rowSpan, colSpan = c.colSpan) },
                    )
                  )
                }
                is LayoutBlock.Image -> {
                  imagesExported++
                  val ext = if (block.image.mimeType.contains("jpeg")) "jpg" else "png"
                  pictures.add(
                    OdfEmbeddedPicture(
                      href = "Pictures/img_$imagesExported.$ext",
                      mimeType = block.image.mimeType,
                      bytes = block.image.bytes,
                      widthCm = (block.image.width * PT_TO_CM).coerceIn(2.0, 16.0),
                      heightCm = (block.image.height * PT_TO_CM).coerceIn(1.5, 22.0),
                    )
                  )
                }
              }
            }
            pagesConverted++
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      onProgress(0.95f, "Packaging ODT archive…")
      outputFile.parentFile?.mkdirs()
      FileOutputStream(outputFile).use { fos ->
        OdfDocumentCodec.writeRichOdt(title, author, paragraphs, tables, pictures, fos)
      }
      onProgress(1f, "ODT conversion complete")

      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/vnd.oasis.opendocument.text",
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, tablesFound, imagesExported, warnings.distinct()),
      )
    }

  suspend fun convertPdfToOds(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for ODS conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0

      val sheets = mutableListOf<OdfRichTable>()
      var title = inputFile.nameWithoutExtension
      var author = ""

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          title = pd.documentInformation.title?.takeIf { it.isNotBlank() } ?: title
          author = pd.documentInformation.author.orEmpty()
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.08f + 0.82f * (pos.toFloat() / total), "Detecting tables on page ${pageIdx + 1} for ODS…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = false)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            val pageTables =
              if (ocr == null) {
                PdfTableDetector.detectRichTables(analysis, pageIdx + 1).filter { it.id !in options.excludedTableIds }
              } else {
                emptyList()
              }
            tablesFound += pageTables.size

            if (pageTables.isNotEmpty()) {
              pageTables.forEachIndexed { tIdx, tbl ->
                val sheetName = if (pageTables.size == 1) "Page_${pageIdx + 1}" else "Page_${pageIdx + 1}_T${tIdx + 1}"
                sheets.add(
                  OdfRichTable(
                    name = sheetName,
                    rowCount = tbl.rowCount,
                    colCount = tbl.colCount,
                    cells =
                      tbl.cells.map { c ->
                        val parsed = PdfToOfficeEngines.parseCellValue(c.text)
                        val num = (parsed as? PdfToOfficeEngines.ParsedCellValue.NumberVal)?.value
                        OdfRichCell(c.row, c.col, c.text, numericValue = num, rowSpan = c.rowSpan, colSpan = c.colSpan)
                      },
                  )
                )
              }
            } else if (options.excelIncludeNonTableText) {
              val reconstructed = LayoutReconstructor.reconstruct(analysis, emptyList(), ocr, includeImages = false)
              val lines = reconstructed.linesInReadingOrder.map { it.text }.filter { it.isNotBlank() }
              if (lines.isNotEmpty()) {
                sheets.add(
                  OdfRichTable(
                    name = "Page_${pageIdx + 1}",
                    rowCount = lines.size,
                    colCount = 1,
                    cells = lines.mapIndexed { r, txt -> OdfRichCell(r, 0, txt) },
                  )
                )
              }
            }
            pagesConverted++
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      if (sheets.isEmpty()) {
        sheets.add(OdfRichTable("Sheet1", 1, 1, listOf(OdfRichCell(0, 0, "No tables extracted."))))
        warnings.add("No tables found across selected pages.")
      }

      onProgress(0.95f, "Packaging ODS spreadsheet…")
      outputFile.parentFile?.mkdirs()
      FileOutputStream(outputFile).use { fos ->
        OdfDocumentCodec.writeRichOds(title, author, sheets, fos)
      }
      onProgress(1f, "ODS conversion complete")

      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/vnd.oasis.opendocument.spreadsheet",
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, tablesFound, 0, warnings.distinct()),
      )
    }

  suspend fun convertPdfToOdp(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for ODP presentation…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var imagesExported = 0

      val slides = mutableListOf<OdfSlidePage>()
      var title = inputFile.nameWithoutExtension
      var author = ""
      var slideW = 25.4
      var slideH = 19.05

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          title = pd.documentInformation.title?.takeIf { it.isNotBlank() } ?: title
          author = pd.documentInformation.author.orEmpty()
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          val firstBox = pd.getPage(indices.first()).let { it.cropBox ?: it.mediaBox }
          slideW = (firstBox.width * PT_TO_CM).coerceIn(10.0, 40.0)
          slideH = (firstBox.height * PT_TO_CM).coerceIn(8.0, 40.0)

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.08f + 0.82f * (pos.toFloat() / total), "Building ODP slide ${pos + 1} of $total…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = options.pptMode == PptConvertMode.EDITABLE)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            val frames = mutableListOf<OdfSlideFrame>()
            val sx = slideW / analysis.widthPt.coerceAtLeast(1f)
            val sy = slideH / analysis.heightPt.coerceAtLeast(1f)

            if (options.pptMode == PptConvertMode.IMAGE_WITH_TEXT) {
              val rendered =
                deps.rasterizer.renderPage(
                  renderablePdfFile = renderableFile,
                  pageIndex0 = pageIdx,
                  pageWidthPt = analysis.widthPt,
                  pageHeightPt = analysis.heightPt,
                  spec = PageRenderSpec(dpi = options.dpi.coerceIn(100, 250), format = "png"),
                  analysisHint = analysis,
                )
              imagesExported++
              val pic = OdfEmbeddedPicture("Pictures/slide_$imagesExported.png", "image/png", rendered.encodedBytes, slideW, slideH)
              frames.add(OdfSlideFrame(0.0, 0.0, slideW, slideH, picture = pic))
            } else {
              for (img in analysis.embeddedImages) {
                imagesExported++
                val ext = if (img.mimeType.contains("jpeg")) "jpg" else "png"
                val wCm = max(1.0, img.width * sx)
                val hCm = max(1.0, img.height * sy)
                val pic = OdfEmbeddedPicture("Pictures/img_$imagesExported.$ext", img.mimeType, img.bytes, wCm, hCm)
                frames.add(OdfSlideFrame(img.x * sx, img.y * sy, wCm, hCm, picture = pic))
              }
              val reconstructed = LayoutReconstructor.reconstruct(analysis, emptyList(), ocr, includeImages = false)
              for (block in reconstructed.blocks) {
                val txt =
                  when (block) {
                    is LayoutBlock.Heading -> block.text
                    is LayoutBlock.Paragraph -> block.text
                    is LayoutBlock.ListItem -> "• ${block.text}"
                    is LayoutBlock.CodeBlock -> block.code
                    else -> continue
                  }
                val xCm = (block.x * sx).coerceIn(0.4, slideW - 2.0)
                val yCm = (block.y * sy).coerceIn(0.4, slideH - 1.5)
                frames.add(OdfSlideFrame(xCm, yCm, max(4.0, slideW - xCm - 0.8), 2.5, text = txt))
              }
            }
            slides.add(OdfSlidePage("Slide_${pos + 1}", frames))
            pagesConverted++
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      onProgress(0.95f, "Packaging ODP presentation…")
      outputFile.parentFile?.mkdirs()
      FileOutputStream(outputFile).use { fos ->
        OdfDocumentCodec.writeRichOdp(title, author, slideW, slideH, slides, fos)
      }
      onProgress(1f, "ODP conversion complete")

      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/vnd.oasis.opendocument.presentation",
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, 0, imagesExported, warnings.distinct()),
      )
    }
}
