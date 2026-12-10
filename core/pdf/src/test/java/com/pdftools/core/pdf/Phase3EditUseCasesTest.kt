package com.pdftools.core.pdf

import com.pdftools.core.pdf.usecase.AddHeaderFooterUseCase
import com.pdftools.core.pdf.usecase.AddPageNumbersUseCase
import com.pdftools.core.pdf.usecase.AddWatermarkUseCase
import com.pdftools.core.pdf.usecase.AnnotatePdfUseCase
import com.pdftools.core.pdf.usecase.ChangePageSizeConfig
import com.pdftools.core.pdf.usecase.ChangePageSizeUseCase
import com.pdftools.core.pdf.usecase.ChangePdfInfoUseCase
import com.pdftools.core.pdf.usecase.CropConfig
import com.pdftools.core.pdf.usecase.CropPdfUseCase
import com.pdftools.core.pdf.usecase.CropScope
import com.pdftools.core.pdf.usecase.EditPdfUseCase
import com.pdftools.core.pdf.usecase.FillPdfFormUseCase
import com.pdftools.core.pdf.usecase.HeaderFooterConfig
import com.pdftools.core.pdf.usecase.HeaderFooterTokenFormatter
import com.pdftools.core.pdf.usecase.InspectPdfInfoUseCase
import com.pdftools.core.pdf.usecase.MakePdfFillableUseCase
import com.pdftools.core.pdf.usecase.NinePointAnchor
import com.pdftools.core.pdf.usecase.OverlayMappingMode
import com.pdftools.core.pdf.usecase.PageNumberConfig
import com.pdftools.core.pdf.usecase.PageNumberFormat
import com.pdftools.core.pdf.usecase.PageNumberFormatter
import com.pdftools.core.pdf.usecase.PageNumberPosition
import com.pdftools.core.pdf.usecase.PageSizePreset
import com.pdftools.core.pdf.usecase.PdfAnnotationDraft
import com.pdftools.core.pdf.usecase.PdfAnnotationKind
import com.pdftools.core.pdf.usecase.PdfDocumentInfoDraft
import com.pdftools.core.pdf.usecase.PdfEditElement
import com.pdftools.core.pdf.usecase.PdfEditShapeType
import com.pdftools.core.pdf.usecase.PdfOverlayConfig
import com.pdftools.core.pdf.usecase.PdfOverlayUseCase
import com.pdftools.core.pdf.usecase.WatermarkConfig
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class Phase3EditUseCasesTest {

  @TempDir
  lateinit var tempDir: File

  @Test
  fun coordinateMapper_roundTripsAllFourRotationsAndOffsetMediaBox() {
    val offsetBox = PDRectangle(42f, 64f, 500f, 720f)
    val samplePoints =
      listOf(
        NormalizedPoint(0.15f, 0.20f),
        NormalizedPoint(0.50f, 0.50f),
        NormalizedPoint(0.85f, 0.78f),
      )

    for (rotation in listOf(0, 90, 180, 270)) {
      for (pt in samplePoints) {
        val pdfPt = PdfCoordinateMapper.normalizedToPdfPoint(pt, offsetBox, rotation)
        val back = PdfCoordinateMapper.pdfPointToNormalized(pdfPt, offsetBox, rotation)
        assertEquals(pt.x, back.x, 0.001f, "X round-trip failed for rot=$rotation")
        assertEquals(pt.y, back.y, 0.001f, "Y round-trip failed for rot=$rotation")
      }

      val normRect = NormalizedRect(0.1f, 0.2f, 0.7f, 0.8f)
      val pdfRect = PdfCoordinateMapper.normalizedRectToPdfRect(normRect, offsetBox, rotation)
      val backRect = PdfCoordinateMapper.pdfRectToNormalized(pdfRect, offsetBox, rotation)
      assertEquals(normRect.left, backRect.left, 0.001f, "Rect left rot=$rotation")
      assertEquals(normRect.top, backRect.top, 0.001f, "Rect top rot=$rotation")
      assertEquals(normRect.right, backRect.right, 0.001f, "Rect right rot=$rotation")
      assertEquals(normRect.bottom, backRect.bottom, 0.001f, "Rect bottom rot=$rotation")
    }
  }

  @Test
  fun headerFooterTokenFormatter_replacesAllSupportedTokens() {
    val resolved =
      HeaderFooterTokenFormatter.resolve(
        template = "{title} | {filename} | {date} | Page {page} of {total}",
        pageNumber = 2,
        totalPages = 9,
        fileName = "contract.pdf",
        title = "Service Agreement",
        dateText = "2026-12-09",
      )
    assertEquals("Service Agreement | contract.pdf | 2026-12-09 | Page 2 of 9", resolved)
  }

  @Test
  fun pageNumberFormatter_supportsAllFormatsIncludingRoman() {
    assertEquals("4", PageNumberFormatter.format(4, 12, PageNumberFormat.PLAIN))
    assertEquals("Page 4", PageNumberFormatter.format(4, 12, PageNumberFormat.PAGE_N))
    assertEquals("Page 4 of 12", PageNumberFormatter.format(4, 12, PageNumberFormat.PAGE_N_OF_TOTAL))
    assertEquals("IV", PageNumberFormatter.format(4, 12, PageNumberFormat.ROMAN_UPPER))
    assertEquals("iv", PageNumberFormatter.format(4, 12, PageNumberFormat.ROMAN_LOWER))
    assertEquals("xiv", PageNumberFormatter.format(14, 20, PageNumberFormat.ROMAN_LOWER))
  }

  @Test
  fun editPdfUseCase_addsTextShapesFreehandHighlightWhiteoutAndDetectsRuns() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 2)
    val output = File(tempDir, "edited.pdf")
    val useCase = EditPdfUseCase()

    val detected = useCase.detectTextRuns(input, pageIndex = 0)
    assertTrue(detected.isNotEmpty(), "Should detect existing text runs on page 0")

    val elements =
      listOf(
        PdfEditElement.TextBox(
          pageIndex = 0,
          rect = NormalizedRect(0.15f, 0.30f, 0.70f, 0.38f),
          text = "Inserted Phase 3 Text",
          bold = true,
        ),
        PdfEditElement.ShapeElement(
          pageIndex = 0,
          rect = NormalizedRect(0.10f, 0.45f, 0.40f, 0.60f),
          shapeType = PdfEditShapeType.ARROW,
        ),
        PdfEditElement.FreehandInk(
          pageIndex = 0,
          points = listOf(NormalizedPoint(0.2f, 0.7f), NormalizedPoint(0.5f, 0.75f), NormalizedPoint(0.7f, 0.72f)),
        ),
        PdfEditElement.HighlightBox(pageIndex = 0, rect = NormalizedRect(0.1f, 0.2f, 0.5f, 0.25f)),
        PdfEditElement.WhiteoutBox(pageIndex = 1, rect = NormalizedRect(0.1f, 0.1f, 0.3f, 0.15f)),
      )

    useCase.applyEdits(input, output, elements)

    PDDocument.load(output).use { doc ->
      assertEquals(2, doc.numberOfPages)
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Inserted Phase 3 Text"))
    }
  }

  @Test
  fun annotatePdfUseCase_writesNonFlattenedRealAnnotationsAndSupportsInspection() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 2)
    val output = File(tempDir, "annotated.pdf")
    val useCase = AnnotatePdfUseCase()

    val drafts =
      listOf(
        PdfAnnotationDraft(
          pageIndex = 0,
          kind = PdfAnnotationKind.HIGHLIGHT,
          rect = NormalizedRect(0.1f, 0.2f, 0.5f, 0.24f),
          contents = "Important clause",
        ),
        PdfAnnotationDraft(
          pageIndex = 0,
          kind = PdfAnnotationKind.STICKY_NOTE,
          rect = NormalizedRect(0.6f, 0.2f, 0.65f, 0.25f),
          contents = "Check figures",
        ),
        PdfAnnotationDraft(
          pageIndex = 1,
          kind = PdfAnnotationKind.STAMP_APPROVED,
          rect = NormalizedRect(0.2f, 0.5f, 0.5f, 0.6f),
          contents = "Approved by QA",
        ),
      )

    useCase.saveAnnotations(input, output, drafts)

    val inspected = useCase.inspectAnnotations(output)
    assertEquals(3, inspected.size)
    assertTrue(inspected.any { it.contents == "Important clause" })
    assertTrue(inspected.any { it.contents == "Check figures" })
  }

  @Test
  fun fillFormAndMakeFillable_roundTripRealAcroFormFields() = runTest {
    val flatInput = Phase3TestFixtures.createFlatFillablePatternPdf(tempDir)
    val fillableOutput = File(tempDir, "now_fillable.pdf")
    val filledOutput = File(tempDir, "filled_out.pdf")

    val makeFillable = MakePdfFillableUseCase()
    val candidates = makeFillable.detectCandidateFields(flatInput)
    assertTrue(candidates.size >= 2, "Expected detected text + checkbox fields, got ${candidates.size}")

    makeFillable.writeAcroFormFields(flatInput, fillableOutput, candidates)

    val fillUseCase = FillPdfFormUseCase()
    val fields = fillUseCase.inspectFormFields(fillableOutput)
    assertEquals(candidates.size, fields.size)

    val textMap = fields.filter { it.kind.name == "TEXT" }.associate { it.fullyQualifiedName to "Ada Lovelace" }
    val checkMap = fields.filter { it.kind.name == "CHECKBOX" }.associate { it.fullyQualifiedName to true }

    fillUseCase.fillAndSave(
      inputFile = fillableOutput,
      outputFile = filledOutput,
      textValues = textMap,
      checkboxValues = checkMap,
      flattenAfterFill = false,
    )

    val reloadedFields = fillUseCase.inspectFormFields(filledOutput)
    assertTrue(reloadedFields.any { it.currentValue == "Ada Lovelace" })
  }

  @Test
  fun watermarkPageNumbersHeaderFooterAndOverlay_preservePageCountAndStampContent() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 4)
    val overlaySrc = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, name = "letterhead.pdf", pages = 1)

    val wmOut = File(tempDir, "watermarked.pdf")
    val stamped =
      AddWatermarkUseCase().applyWatermark(
        inputFile = input,
        outputFile = wmOut,
        config = WatermarkConfig(text = "DRAFT", anchor = NinePointAnchor.CENTER, pageRange = "1-3"),
      )
    assertEquals(3, stamped)
    PDDocument.load(wmOut).use { doc ->
      assertEquals(4, doc.numberOfPages)
      assertTrue(PDFTextStripper().getText(doc).contains("DRAFT"))
    }

    val numOut = File(tempDir, "numbered.pdf")
    val numbered =
      AddPageNumbersUseCase().applyPageNumbers(
        inputFile = input,
        outputFile = numOut,
        config = PageNumberConfig(position = PageNumberPosition.BOTTOM_CENTER, format = PageNumberFormat.PAGE_N_OF_TOTAL, skipFirstPage = true),
      )
    assertEquals(3, numbered)

    val hfOut = File(tempDir, "header_footer.pdf")
    AddHeaderFooterUseCase().applyHeaderFooter(
      inputFile = input,
      outputFile = hfOut,
      displayName = "colored.pdf",
      config = HeaderFooterConfig(headerCenter = "{title}", footerRight = "Page {page} of {total}"),
    )
    PDDocument.load(hfOut).use { doc ->
      val txt = PDFTextStripper().getText(doc)
      assertTrue(txt.contains("Quarterly Report"))
      assertTrue(txt.contains("Page 4 of 4"))
    }

    val ovOut = File(tempDir, "overlayed.pdf")
    PdfOverlayUseCase().applyOverlay(
      baseFile = input,
      overlayFile = overlaySrc,
      outputFile = ovOut,
      config = PdfOverlayConfig(isUnderlay = true, mappingMode = OverlayMappingMode.ALL_PAGES_FIRST, opacity = 0.5f),
    )
    PDDocument.load(ovOut).use { doc -> assertEquals(4, doc.numberOfPages) }
  }

  @Test
  fun cropResizeChangeInfoAndInspectInfo_validateAgainstKnownFixture() = runTest {
    val input = Phase3TestFixtures.createColoredMultiPagePdf(tempDir, pages = 2)

    val cropped = File(tempDir, "cropped.pdf")
    CropPdfUseCase().cropPdf(
      inputFile = input,
      outputFile = cropped,
      config = CropConfig(cropRect = NormalizedRect(0.1f, 0.1f, 0.9f, 0.9f), scope = CropScope.ALL_PAGES, physicallyRemoveCroppedContent = true),
    )
    PDDocument.load(cropped).use { doc ->
      assertEquals(2, doc.numberOfPages)
      assertTrue(doc.getPage(0).mediaBox.width < PDRectangle.A4.width)
    }

    val resized = File(tempDir, "resized_letter.pdf")
    ChangePageSizeUseCase().changePageSize(
      inputFile = input,
      outputFile = resized,
      config = ChangePageSizeConfig(preset = PageSizePreset.LETTER, landscape = true),
    )
    PDDocument.load(resized).use { doc ->
      val box = doc.getPage(0).mediaBox
      assertEquals(PDRectangle.LETTER.height, box.width, 1f)
      assertEquals(PDRectangle.LETTER.width, box.height, 1f)
    }

    val updatedInfo = File(tempDir, "updated_info.pdf")
    ChangePdfInfoUseCase().updateInfo(
      inputFile = input,
      outputFile = updatedInfo,
      draft = PdfDocumentInfoDraft(title = "Updated Title", author = "New Author", subject = "Updated Subject"),
    )

    val inspected = InspectPdfInfoUseCase().inspect(updatedInfo, displayName = "updated_info.pdf")
    assertEquals(2, inspected.pageCount)
    assertEquals("Updated Title", inspected.metadata.title)
    assertEquals("New Author", inspected.metadata.author)
    assertFalse(inspected.isEncrypted)
    assertTrue(inspected.fonts.isNotEmpty())
    assertTrue(inspected.toPlainTextReport().contains("Updated Title"))
  }
}
