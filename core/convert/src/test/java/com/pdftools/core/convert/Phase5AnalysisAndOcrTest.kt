package com.pdftools.core.convert

import com.pdftools.core.convert.analysis.LayoutBlock
import com.pdftools.core.convert.analysis.LayoutReconstructor
import com.pdftools.core.convert.analysis.PageContentType
import com.pdftools.core.convert.analysis.PdfEmbeddedImage
import com.pdftools.core.convert.analysis.PdfPageAnalysis
import com.pdftools.core.convert.analysis.PdfTextRun
import com.pdftools.core.convert.analysis.PdfVectorPath
import com.pdftools.core.convert.analysis.ScannedPageDetector
import com.pdftools.core.convert.analysis.VectorPathKind
import com.pdftools.core.convert.table.PdfTableDetector
import com.pdftools.core.convert.table.TableDetectionMethod
import com.pdftools.core.ocr.OcrLineBox
import com.pdftools.core.ocr.OcrPageResult
import com.pdftools.core.ocr.OcrWordBox
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

/**
 * Pure-JVM unit tests for Phase 5 layout reconstruction, lattice & stream table detection,
 * scanned/mixed/broken-ToUnicode page classification, and multi-script (Hindi/Arabic RTL) handling.
 */
class Phase5AnalysisAndOcrTest {

  private fun pageAnalysis(
    textRuns: List<PdfTextRun>,
    embeddedImages: List<PdfEmbeddedImage> = emptyList(),
    vectorPaths: List<PdfVectorPath> = emptyList(),
    rawText: String = textRuns.joinToString(" ") { it.text },
    hasBrokenToUnicode: Boolean = false,
  ): PdfPageAnalysis =
    PdfPageAnalysis(
      pageIndex = 0,
      widthPt = 595f,
      heightPt = 842f,
      rotationDegrees = 0,
      hasTextLayer = textRuns.isNotEmpty(),
      hasBrokenToUnicode = hasBrokenToUnicode,
      hasUnsupportedGraphics = false,
      textRuns = textRuns,
      embeddedImages = embeddedImages,
      vectorPaths = vectorPaths,
      links = emptyList(),
      rawText = rawText,
    )

  @Test
  fun layoutReconstructorDetectsHeadingsListsCodeBlocksAndParagraphs() {
    val analysis =
      pageAnalysis(
        textRuns =
          listOf(
            run("Quarterly Engineering Report", 60f, 80f, 240f, 22f, bold = true),
            run("Executive Summary", 60f, 120f, 160f, 15f, bold = true),
            run("This document outlines Q4 performance and platform metrics.", 60f, 150f, 360f, 11f),
            run("• Faster on-device PDF rendering", 60f, 180f, 200f, 11f),
            run("• Zero-OOM streaming conversions", 60f, 196f, 210f, 11f),
            run("1. Validate output schema", 60f, 224f, 180f, 11f),
            run("2. Ship release candidate", 60f, 240f, 170f, 11f),
            run("val result = convert(pdf)", 60f, 276f, 220f, 10f, mono = true),
            run("println(result.summary)", 60f, 290f, 200f, 10f, mono = true),
          ),
      )

    val layout = LayoutReconstructor.reconstruct(analysis)
    val headings = layout.blocks.filterIsInstance<LayoutBlock.Heading>()
    val lists = layout.blocks.filterIsInstance<LayoutBlock.ListItem>()
    val codeBlocks = layout.blocks.filterIsInstance<LayoutBlock.CodeBlock>()
    val paragraphs = layout.blocks.filterIsInstance<LayoutBlock.Paragraph>()

    assertTrue(headings.any { it.level == 1 && it.text.contains("Quarterly Engineering Report") })
    assertTrue(headings.any { it.level >= 2 && it.text.contains("Executive Summary") })
    assertEquals(4, lists.size)
    assertFalse(lists[0].ordered)
    assertTrue(lists[2].ordered)
    assertEquals(1, codeBlocks.size)
    assertTrue(codeBlocks.first().code.contains("val result = convert(pdf)"))
    assertTrue(paragraphs.any { it.text.contains("Q4 performance") })
  }

  @Test
  fun layoutReconstructorPreservesTwoColumnReadingOrderLtrAndRtl() {
    val ltrRuns = listOf(
      run("Left paragraph line one here.", 50f, 100f, 200f, 11f),
      run("Left paragraph line two here.", 50f, 116f, 200f, 11f),
      run("Left paragraph line three.", 50f, 132f, 180f, 11f),
      run("Left paragraph line four.", 50f, 148f, 180f, 11f),
      run("Right paragraph line one here.", 330f, 100f, 200f, 11f),
      run("Right paragraph line two here.", 330f, 116f, 200f, 11f),
      run("Right paragraph line three.", 330f, 132f, 180f, 11f),
      run("Right paragraph line four.", 330f, 148f, 180f, 11f),
    )
    val ltrLayout = LayoutReconstructor.reconstruct(pageAnalysis(ltrRuns))
    assertEquals(2, ltrLayout.columnCount)
    val ltrText = ltrLayout.blocks.filterIsInstance<LayoutBlock.Paragraph>().joinToString("\n") { it.text }
    assertTrue(ltrText.indexOf("Left paragraph line four") < ltrText.indexOf("Right paragraph line one"))

    // 2-column RTL Arabic article: right column MUST come BEFORE left column!
    val rtlRuns = listOf(
      run("العمود الأيمن السطر الأول من المقال", 330f, 100f, 200f, 11f),
      run("العمود الأيمن السطر الثاني من المقال", 330f, 116f, 200f, 11f),
      run("العمود الأيمن السطر الثالث من المقال", 330f, 132f, 200f, 11f),
      run("العمود الأيمن السطر الرابع من المقال", 330f, 148f, 200f, 11f),
      run("العمود الأيسر السطر الأول من المقال", 50f, 100f, 200f, 11f),
      run("العمود الأيسر السطر الثاني من المقال", 50f, 116f, 200f, 11f),
      run("العمود الأيسر السطر الثالث من المقال", 50f, 132f, 200f, 11f),
      run("العمود الأيسر السطر الرابع من المقال", 50f, 148f, 200f, 11f),
    )
    val rtlLayout = LayoutReconstructor.reconstruct(pageAnalysis(rtlRuns))
    assertEquals(2, rtlLayout.columnCount)
    val rtlText = rtlLayout.blocks.filterIsInstance<LayoutBlock.Paragraph>().joinToString("\n") { it.text }
    assertTrue(rtlText.indexOf("العمود الأيمن السطر الرابع") < rtlText.indexOf("العمود الأيسر السطر الأول"))
  }

  @Test
  fun tableDetectorFindsLatticeTableWithMergedHeaderAndStreamTable() {
    val vectors = listOf(
      line(50f, 100f, 500f, 100f),
      line(50f, 125f, 500f, 125f),
      line(50f, 150f, 500f, 150f),
      line(50f, 175f, 500f, 175f),
      line(50f, 100f, 50f, 175f),
      line(200f, 100f, 200f, 175f),
      line(350f, 125f, 350f, 175f),
      line(500f, 100f, 500f, 175f),
    )

    val latticeRuns = listOf(
      run("Item", 60f, 116f, 40f, 11f),
      run("Pricing Details", 260f, 116f, 110f, 11f),
      run("Widget A", 60f, 141f, 60f, 11f),
      run("10", 210f, 141f, 20f, 11f),
      run("$125.00", 360f, 141f, 55f, 11f),
      run("Widget B", 60f, 166f, 60f, 11f),
      run("5", 210f, 166f, 15f, 11f),
      run("$62.50", 360f, 166f, 48f, 11f),
    )

    val streamRuns = listOf(
      run("Region", 50f, 300f, 50f, 11f),
      run("Units", 210f, 300f, 40f, 11f),
      run("Revenue", 340f, 300f, 55f, 11f),
      run("North", 50f, 320f, 45f, 11f),
      run("120", 210f, 320f, 30f, 11f),
      run("$4,800", 340f, 320f, 48f, 11f),
      run("South", 50f, 340f, 45f, 11f),
      run("95", 210f, 340f, 25f, 11f),
      run("$3,800", 340f, 340f, 48f, 11f),
    )

    val tables = PdfTableDetector.detectRichTables(pageAnalysis(latticeRuns + streamRuns, vectorPaths = vectors))
    assertEquals(2, tables.size, "Expected 1 lattice table and 1 stream table")

    val lattice = tables.first { it.method == TableDetectionMethod.LATTICE }
    assertEquals(3, lattice.rowCount)
    assertEquals(3, lattice.colCount)
    val mergedHeader = lattice.cells.firstOrNull { it.row == 0 && it.col == 1 }
    assertEquals(2, mergedHeader?.colSpan, "Expected merged header cell spanning 2 columns")
    assertEquals("$125.00", lattice.rows[1][2])

    val stream = tables.first { it.method == TableDetectionMethod.STREAM }
    assertEquals(3, stream.rowCount)
    assertEquals(3, stream.colCount)
    assertEquals("$4,800", stream.rows[1][2])
  }

  @Test
  fun scannedPageDetectorClassifiesTextScannedMixedAndBrokenToUnicode() {
    val textPage = pageAnalysis(
      textRuns = listOf(run("Hello clean PDF text document with plenty of characters.", 50f, 100f, 350f, 12f)),
    )
    val textClass = ScannedPageDetector.classify(textPage, ocrEnabled = true)
    assertEquals(PageContentType.TEXT, textClass.contentType)
    assertFalse(textClass.shouldRunOcr)

    val fullImage = PdfEmbeddedImage("img0", 0f, 0f, 595f, 842f, 595, 842, "image/png", ByteArray(100))
    val scannedPage = pageAnalysis(emptyList(), embeddedImages = listOf(fullImage), rawText = "")
    val scannedWithOcr = ScannedPageDetector.classify(scannedPage, ocrEnabled = true)
    assertEquals(PageContentType.SCANNED, scannedWithOcr.contentType)
    assertTrue(scannedWithOcr.shouldRunOcr)

    val scannedNoOcr = ScannedPageDetector.classify(scannedPage, ocrEnabled = false)
    assertEquals(PageContentType.SCANNED, scannedNoOcr.contentType)
    assertFalse(scannedNoOcr.shouldRunOcr)

    val mixedPage = pageAnalysis(
      textRuns = listOf(run("Scanned Attachment Header Section A1", 40f, 40f, 240f, 12f)),
      embeddedImages = listOf(PdfEmbeddedImage("img1", 20f, 80f, 550f, 680f, 550, 680, "image/jpeg", ByteArray(100))),
    )
    val mixedClass = ScannedPageDetector.classify(mixedPage, ocrEnabled = true)
    assertEquals(PageContentType.MIXED, mixedClass.contentType)
    assertTrue(mixedClass.shouldRunOcr)

    val brokenPage = textPage.copy(hasBrokenToUnicode = true)
    val brokenClass = ScannedPageDetector.classify(brokenPage, ocrEnabled = false)
    assertTrue(brokenClass.brokenToUnicode)
    assertTrue(brokenClass.shouldRunOcr)
  }

  @Test
  fun ocrResultToRunsMapsNormalizedCoordinatesToPdfPoints() {
    val words1 = listOf(
      OcrWordBox("नमस्ते", 0.1f, 0.1f, 0.3f, 0.13f, 0.96f),
      OcrWordBox("भारत", 0.32f, 0.1f, 0.47f, 0.13f, 0.95f),
    )
    val words2 = listOf(OcrWordBox("مرحبا", 0.6f, 0.2f, 0.85f, 0.23f, 0.92f))
    val ocr = OcrPageResult(
      pageIndex = 0,
      fullText = "नमस्ते भारत\nمرحبا",
      words = words1 + words2,
      lines = listOf(
        OcrLineBox("नमस्ते भारत", 0.1f, 0.1f, 0.47f, 0.13f, words1, 0.955f),
        OcrLineBox("مرحبا", 0.6f, 0.2f, 0.85f, 0.23f, words2, 0.92f),
      ),
    )
    val runs = LayoutReconstructor.ocrResultToRuns(ocr, pageW = 600f, pageH = 800f)
    assertEquals(2, runs.size)
    assertEquals("नमस्ते भारत", runs[0].text)
    assertEquals(60f, runs[0].x, 1f)
    assertEquals("مرحبا", runs[1].text)
  }

  private fun run(
    text: String,
    x: Float,
    y: Float,
    w: Float,
    sizePt: Float,
    bold: Boolean = false,
    mono: Boolean = false,
  ): PdfTextRun =
    PdfTextRun(
      text = text,
      x = x,
      y = y,
      width = w,
      height = sizePt,
      fontName = if (mono) "Courier" else if (bold) "Helvetica-Bold" else "Helvetica",
      mappedFontFamily = if (mono) "Courier New" else "Arial",
      fontSizePt = sizePt,
      isBold = bold,
      isItalic = false,
      isMonospace = mono,
    )

  private fun line(x1: Float, y1: Float, x2: Float, y2: Float): PdfVectorPath =
    PdfVectorPath(
      kind = VectorPathKind.LINE,
      x1 = x1,
      y1 = y1,
      x2 = x2,
      y2 = y2,
    )
}
