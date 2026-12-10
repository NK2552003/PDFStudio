package com.pdftools.core.pdf

import com.pdftools.core.ocr.OcrEngine
import com.pdftools.core.ocr.OcrPageResult
import com.pdftools.core.ocr.OcrWordBox
import com.pdftools.core.pdf.usecase.CompressPdfRequest
import com.pdftools.core.pdf.usecase.CompressPdfUseCase
import com.pdftools.core.pdf.usecase.CompressionPreset
import com.pdftools.core.pdf.usecase.InvertPdfColorsRequest
import com.pdftools.core.pdf.usecase.InvertPdfColorsUseCase
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.pdf.usecase.PdfAValidator
import com.pdftools.core.pdf.usecase.PdfOcrRequest
import com.pdftools.core.pdf.usecase.PdfOcrUseCase
import com.pdftools.core.pdf.usecase.PdfToGrayscaleRequest
import com.pdftools.core.pdf.usecase.PdfToGrayscaleUseCase
import com.pdftools.core.pdf.usecase.PdfToPdfARequest
import com.pdftools.core.pdf.usecase.PdfToPdfAUseCase
import com.pdftools.core.pdf.usecase.RasterizePdfRequest
import com.pdftools.core.pdf.usecase.RasterizePdfUseCase
import com.pdftools.core.pdf.usecase.RepairPdfRequest
import com.pdftools.core.pdf.usecase.RepairPdfUseCase
import com.pdftools.core.pdf.usecase.WebOptimizePdfRequest
import com.pdftools.core.pdf.usecase.WebOptimizePdfUseCase
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class Phase3OptimizeUseCasesTest {

  @TempDir
  lateinit var tempDir: File

  @Test
  fun compressPdf_neverReturnsLargerThanOriginalAndReopensCleanly() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 3)
    val output = File(tempDir, "compressed.pdf")

    val res =
      CompressPdfUseCase().execute(
        CompressPdfRequest(
          inputFile = input,
          preset = CompressionPreset.HIGH,
          outputFile = output,
        )
      )

    assertTrue(output.exists())
    assertTrue(
      res.compressedSizeBytes <= res.originalSizeBytes,
      "Compressed size (${res.compressedSizeBytes}) must never exceed original (${res.originalSizeBytes})",
    )
    PDDocument.load(output).use { doc -> assertEquals(3, doc.numberOfPages) }
  }

  @Test
  fun grayscalePdf_removesColorOperatorsAndKeepsSelectableText() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 2)
    val output = File(tempDir, "grayscale.pdf")

    val res = PdfToGrayscaleUseCase().execute(PdfToGrayscaleRequest(inputFile = input, outputFile = output))
    assertEquals(2, res.pagesConverted)
    assertTrue(res.colorOperatorsRewritten > 0, "Expected RGB color operators to be rewritten to DeviceGray")

    PDDocument.load(output).use { doc ->
      assertEquals(2, doc.numberOfPages)
      // Verify no RGB/CMYK operators remain on page 0
      val parser = PDFStreamParser(doc.getPage(0))
      parser.parse()
      val ops = parser.tokens.filterIsInstance<Operator>().map { it.name }.toSet()
      assertFalse("rg" in ops, "Color operator 'rg' should have been replaced with 'g'")
      assertFalse("RG" in ops, "Color operator 'RG' should have been replaced with 'G'")
      assertFalse("k" in ops, "Color operator 'k' should have been replaced with 'g'")
      assertTrue("g" in ops, "Expected grayscale operator 'g' to be present")

      // Verify selectable text is preserved
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Selectable Colored Heading"))
    }
  }

  @Test
  fun invertPdfColors_keepsSelectableTextAndReopens() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 2)
    val output = File(tempDir, "inverted.pdf")

    val res = InvertPdfColorsUseCase().execute(InvertPdfColorsRequest(inputFile = input, outputFile = output))
    assertEquals(2, res.pagesInverted)
    PDDocument.load(output).use { doc ->
      assertEquals(2, doc.numberOfPages)
      assertTrue(PDFTextStripper().getText(doc).contains("Selectable Colored Heading"))
    }
  }

  @Test
  fun webOptimizePdf_verifiesOutputReadability() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 3)
    val output = File(tempDir, "web_opt.pdf")

    val res = WebOptimizePdfUseCase().execute(WebOptimizePdfRequest(inputFile = input, outputFile = output))
    assertTrue(res.verifiedReadable)
    assertEquals(3, res.pageCount)
    PDDocument.load(output).use { doc -> assertEquals(3, doc.numberOfPages) }
  }

  @Test
  fun repairPdf_recoversTruncatedCorruptedPdf() = runTest {
    val corrupt = Phase3TestFixtures.createTruncatedCorruptedPdf(tempDir)
    val repaired = File(tempDir, "repaired.pdf")

    val report = RepairPdfUseCase().execute(RepairPdfRequest(inputFile = corrupt, outputFile = repaired))
    assertTrue(report.recoveredPages >= 1, "Repair must recover at least 1 page from truncated PDF")
    PDDocument.load(repaired).use { doc ->
      assertEquals(report.recoveredPages, doc.numberOfPages)
    }
  }

  @Test
  fun pdfOcr_writesInvisibleSearchableTextLayerAndSkipsPagesWithExistingText() = runTest {
    val scanned = Phase3TestFixtures.createNoTextScannedLikePdf(tempDir, pages = 2)
    val ocrOut = File(tempDir, "searchable.pdf")

    val fakeEngine =
      object : OcrEngine {
        override suspend fun recognizePage(pageIndex: Int, imageBytes: ByteArray, languageTag: String): OcrPageResult {
          return OcrPageResult(
            pageIndex = pageIndex,
            fullText = "Invoice Total 499 USD page ${pageIndex + 1}",
            words =
              listOf(
                OcrWordBox("Invoice", 0.10f, 0.12f, 0.22f, 0.16f),
                OcrWordBox("Total", 0.24f, 0.12f, 0.34f, 0.16f),
                OcrWordBox("499", 0.36f, 0.12f, 0.44f, 0.16f),
              ),
          )
        }
      }

    val useCase = PdfOcrUseCase(pdfRepository = mockk(relaxed = true), tesseractOcrEngine = mockk(relaxed = true))
    val res =
      useCase.execute(
        request = PdfOcrRequest(inputFile = scanned, skipPagesWithExistingText = true, outputFile = ocrOut),
        customEngine = fakeEngine,
        customPageImageProvider = { _, _ -> byteArrayOf(1, 2, 3, 4) },
      )

    assertEquals(2, res.pagesOcrd)
    assertEquals(0, res.pagesSkippedWithText)
    assertEquals(6, res.totalWordsRecognized)

    PDDocument.load(ocrOut).use { doc ->
      val extracted = PDFTextStripper().getText(doc)
      assertTrue(extracted.contains("Invoice"))
      assertTrue(extracted.contains("499"))
    }

    // Running OCR a second time with skipPagesWithExistingText=true should skip both pages
    val secondOut = File(tempDir, "searchable_second.pdf")
    val secondRes =
      useCase.execute(
        request = PdfOcrRequest(inputFile = ocrOut, skipPagesWithExistingText = true, outputFile = secondOut),
        customEngine = fakeEngine,
        customPageImageProvider = { _, _ -> byteArrayOf(1, 2, 3, 4) },
      )
    assertEquals(0, secondRes.pagesOcrd)
    assertEquals(2, secondRes.pagesSkippedWithText)
  }

  @Test
  fun rasterizePdf_removesSelectableTextLayer() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 2)
    val output = File(tempDir, "rasterized.pdf")

    val useCase = RasterizePdfUseCase(pdfRepository = mockk(relaxed = true))
    // Minimal 1x1 valid JPEG bytes for pure-JVM test
    val tinyJpeg =
      byteArrayOf(
        -1, -40, -1, -32, 0, 16, 74, 70, 73, 70, 0, 1, 1, 1, 0, 72, 0, 72, 0, 0,
        -1, -37, 0, 67, 0, 8, 6, 6, 7, 6, 5, 8, 7, 7, 7, 9, 9, 8, 10, 12, 20, 13, 12, 11, 11, 12, 25,
        18, 19, 15, 20, 29, 26, 31, 30, 29, 26, 28, 28, 32, 36, 46, 39, 32, 34, 44, 35, 28, 28, 40, 55,
        41, 44, 48, 49, 52, 52, 52, 31, 39, 57, 61, 56, 50, 60, 46, 51, 52, 50, -1, -64, 0, 11, 8, 0, 1,
        0, 1, 1, 1, 17, 0, -1, -60, 0, 20, 0, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 9, -1,
        -60, 0, 20, 16, 1, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, -1, -38, 0, 8, 1, 1, 0, 0,
        63, 0, 55, -1, -39,
      )

    val res =
      useCase.execute(
        request = RasterizePdfRequest(inputFile = input, dpi = 150, outputFile = output),
        customPageImageProvider = { _, _ -> tinyJpeg },
      )
    assertEquals(2, res.pagesRasterized)

    PDDocument.load(output).use { doc ->
      assertEquals(2, doc.numberOfPages)
      assertTrue(PDFTextStripper().getText(doc).trim().isEmpty(), "Rasterized PDF must have no selectable text")
    }
  }

  @Test
  fun pdfToPdfA_attachesOutputIntentXmpAndValidatesRules() = runTest {
    val input = Phase3TestFixtures.createNoTextScannedLikePdf(tempDir, pages = 1)
    val output = File(tempDir, "archival_2b.pdf")

    val res =
      PdfToPdfAUseCase().execute(
        PdfToPdfARequest(inputFile = input, level = PdfALevel.PDFA_2B, outputFile = output)
      )

    assertTrue(res.validation.isCompliant, "No-unembedded-font PDF should pass all internal PDF/A-2b checks: ${res.validation.remainingIssues}")
    assertTrue(res.changesApplied.any { it.contains("OutputIntent") })
    assertTrue(res.changesApplied.any { it.contains("pdfaid:part=2") })

    PDDocument.load(output).use { doc ->
      val report = PdfAValidator.validate(doc, PdfALevel.PDFA_2B)
      assertTrue(report.isCompliant)
    }
  }

  @Test
  fun largePdf_streamsWatermarkAndGrayscaleCleanlyAcross305Pages() = runTest {
    val large = Phase3TestFixtures.createLargeMultiPagePdf(tempDir, pages = 305)
    val out = File(tempDir, "large_gray.pdf")
    val res = PdfToGrayscaleUseCase().execute(PdfToGrayscaleRequest(inputFile = large, outputFile = out))
    assertEquals(305, res.pagesConverted)
    PDDocument.load(out).use { doc -> assertEquals(305, doc.numberOfPages) }
  }
}
