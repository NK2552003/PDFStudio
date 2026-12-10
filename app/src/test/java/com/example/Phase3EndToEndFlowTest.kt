package com.example

import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.ocr.OcrEngine
import com.pdftools.core.ocr.OcrPageResult
import com.pdftools.core.ocr.OcrWordBox
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.usecase.AddWatermarkUseCase
import com.pdftools.core.pdf.usecase.CompressPdfRequest
import com.pdftools.core.pdf.usecase.CompressPdfUseCase
import com.pdftools.core.pdf.usecase.CompressionPreset
import com.pdftools.core.pdf.usecase.EditPdfUseCase
import com.pdftools.core.pdf.usecase.FillPdfFormUseCase
import com.pdftools.core.pdf.usecase.MakePdfFillableUseCase
import com.pdftools.core.pdf.usecase.NinePointAnchor
import com.pdftools.core.pdf.usecase.PdfEditElement
import com.pdftools.core.pdf.usecase.PdfOcrRequest
import com.pdftools.core.pdf.usecase.PdfOcrUseCase
import com.pdftools.core.pdf.usecase.WatermarkConfig
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

/**
 * End-to-end JVM verification of all 21 Phase 3 tools (12 Edit + 9 Optimize & Repair):
 * - Verifies every Phase 3 tool is marked `implemented = true` in ToolRegistry
 * - Exercises end-to-end PDF flows for Edit PDF, Fill out PDF, Add watermark, Compress PDF, and OCR PDF
 *   and re-opens every output in PDFBox to confirm validity.
 */
class Phase3EndToEndFlowTest {

  @TempDir
  lateinit var tempDir: File

  @Test
  fun all21Phase3ToolsAreMarkedImplementedInRegistry() {
    val registry = ToolRegistry()
    val phase3ToolIds =
      listOf(
        // 12 Edit tools
        ToolIds.EDIT_PDF,
        ToolIds.ANNOTATE_PDF,
        ToolIds.FILL_PDF,
        ToolIds.MAKE_PDF_FILLABLE,
        ToolIds.ADD_WATERMARK,
        ToolIds.ADD_PAGE_NUMBERS,
        ToolIds.ADD_HEADER_FOOTER,
        ToolIds.PDF_OVERLAY,
        ToolIds.CROP_PDF,
        ToolIds.CHANGE_PAGE_SIZE,
        ToolIds.CHANGE_PDF_INFO,
        ToolIds.PDF_INFO,
        // 9 Optimize & Repair tools (incl. reused FLATTEN_PDF)
        ToolIds.COMPRESS_PDF,
        ToolIds.PDF_TO_GRAYSCALE,
        ToolIds.INVERT_PDF_COLORS,
        ToolIds.WEB_OPTIMIZE_PDF,
        ToolIds.PDF_OCR,
        ToolIds.REPAIR_PDF,
        ToolIds.RASTERIZE_PDF,
        ToolIds.FLATTEN_PDF,
        ToolIds.PDF_TO_PDFA,
      )

    assertEquals(21, phase3ToolIds.size)
    for (id in phase3ToolIds) {
      val tool = registry.getToolById(id)
      assertNotNull(tool, "Tool '$id' missing from ToolRegistry")
      assertTrue(tool!!.implemented, "Phase 3 tool '$id' must have implemented = true")
    }
  }

  @Test
  fun endToEndFlow_editWatermarkFillCompressAndOcr() = runTest {
    // 1. Seed a clean base PDF containing fillable text pattern
    val seedPdf = File(tempDir, "seed.pdf")
    PDDocument().use { doc ->
      val p1 = PDPage(PDRectangle.A4)
      doc.addPage(p1)
      PDPageContentStream(doc, p1, PDPageContentStream.AppendMode.OVERWRITE, false).use { cs ->
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 12f)
        cs.newLineAtOffset(50f, 720f)
        cs.showText("Applicant Name: _____________________")
        cs.endText()
      }
      val p2 = PDPage(PDRectangle.A4)
      doc.addPage(p2)
      doc.save(seedPdf)
    }

    // 2. Edit PDF flow
    val editedPdf = File(tempDir, "step1_edited.pdf")
    EditPdfUseCase().applyEdits(
      inputFile = seedPdf,
      outputFile = editedPdf,
      elements =
        listOf(
          PdfEditElement.TextBox(
            pageIndex = 0,
            rect = NormalizedRect(0.15f, 0.25f, 0.65f, 0.32f),
            text = "Edited Header Note",
          )
        ),
    )

    // 3. Make Fillable + Fill Out PDF flow
    val fillablePdf = File(tempDir, "step2_fillable.pdf")
    val detected = MakePdfFillableUseCase().detectCandidateFields(editedPdf)
    assertTrue(detected.isNotEmpty())
    MakePdfFillableUseCase().writeAcroFormFields(editedPdf, fillablePdf, detected)

    val filledPdf = File(tempDir, "step3_filled.pdf")
    val fields = FillPdfFormUseCase().inspectFormFields(fillablePdf)
    FillPdfFormUseCase().fillAndSave(
      inputFile = fillablePdf,
      outputFile = filledPdf,
      textValues = fields.associate { it.fullyQualifiedName to "Grace Hopper" },
      checkboxValues = emptyMap(),
    )

    // 4. Add Watermark flow
    val watermarkedPdf = File(tempDir, "step4_watermarked.pdf")
    val stamped =
      AddWatermarkUseCase().applyWatermark(
        inputFile = filledPdf,
        outputFile = watermarkedPdf,
        config = WatermarkConfig(text = "VERIFIED", anchor = NinePointAnchor.CENTER),
      )
    assertEquals(2, stamped)

    // 5. Compress PDF flow
    val compressedPdf = File(tempDir, "step5_compressed.pdf")
    val compRes =
      CompressPdfUseCase().execute(
        CompressPdfRequest(inputFile = watermarkedPdf, preset = CompressionPreset.MEDIUM, outputFile = compressedPdf)
      )
    assertTrue(compRes.compressedSizeBytes <= compRes.originalSizeBytes)

    // 6. OCR flow on page 2 (which has no text yet)
    val ocrPdf = File(tempDir, "step6_ocr.pdf")
    val fakeEngine =
      object : OcrEngine {
        override suspend fun recognizePage(pageIndex: Int, imageBytes: ByteArray, languageTag: String): OcrPageResult =
          OcrPageResult(
            pageIndex = pageIndex,
            fullText = "Scanned Appendix Clause",
            words = listOf(OcrWordBox("ScannedAppendix", 0.1f, 0.2f, 0.4f, 0.25f)),
          )
      }
    val ocrRes =
      PdfOcrUseCase(pdfRepository = mockk(relaxed = true), tesseractOcrEngine = mockk(relaxed = true)).execute(
        request = PdfOcrRequest(inputFile = compressedPdf, skipPagesWithExistingText = true, outputFile = ocrPdf),
        customEngine = fakeEngine,
        customPageImageProvider = { _, _ -> byteArrayOf(1, 2, 3) },
      )
    assertTrue(ocrRes.pagesOcrd >= 1)

    // Re-open final output in PDFBox and verify all chained mutations exist
    PDDocument.load(ocrPdf).use { finalDoc ->
      assertEquals(2, finalDoc.numberOfPages)
      val fullText = PDFTextStripper().getText(finalDoc)
      assertTrue(fullText.contains("Edited Header Note"))
      assertTrue(fullText.contains("VERIFIED"))
      assertTrue(fullText.contains("ScannedAppendix"))
    }
  }
}
