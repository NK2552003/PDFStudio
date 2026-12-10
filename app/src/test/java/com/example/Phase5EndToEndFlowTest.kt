package com.example

import com.pdftools.core.convert.BatchConversionOrchestrator
import com.pdftools.core.convert.BatchInputFile
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.ConverterRegistry
import com.pdftools.core.convert.StubConverter
import com.pdftools.core.convert.analysis.PdfContentAnalyzer
import com.pdftools.core.convert.frompdf.FromPdfExecutionDeps
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.ocr.OcrEngine
import com.pdftools.core.ocr.OcrLineBox
import com.pdftools.core.ocr.OcrPageResult
import com.pdftools.core.pdf.ToolExecutionResult
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import kotlinx.coroutines.test.runTest
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.io.FileInputStream
import java.util.zip.ZipFile

import android.content.Context
import android.content.res.AssetManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.BeforeAll
import java.io.ByteArrayInputStream
import java.io.FileNotFoundException

/**
 * End-to-end verification for all 21 Phase 5 Convert-from-PDF tools:
 * - Registry completeness (21/21 implemented = true, ON_DEVICE, non-stub converters)
 * - PDF -> Word (.docx)
 * - PDF -> Excel (.xlsx)
 * - PDF -> JPG (single & multi-page ZIP)
 * - PDF -> Text with OCR enabled on a scanned PDF
 * - Convert PDF to... Hub with a multi-PDF batch (auto-ZIP + summary stats)
 */
class Phase5EndToEndFlowTest {

  @TempDir
  lateinit var tempDir: File

  companion object {
    @JvmStatic
    @BeforeAll
    fun initPdfBoxAssets() {
      val roots = listOfNotNull(
        System.getenv("GRADLE_USER_HOME")?.let { File(it, "caches/modules-2/files-2.1/com.tom-roush/pdfbox-android") },
        File("/opt/gradle/.gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
        File(System.getProperty("user.home"), ".gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
      )
      val aarFile = roots.firstOrNull { it.isDirectory }
        ?.walkTopDown()
        ?.firstOrNull { it.isFile && it.extension == "aar" }
      val unpackedDir = File("build/intermediates/assets/debug/mergeDebugAssets")
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val assetPath = firstArg<String>()
        val unpacked = File(unpackedDir, assetPath)
        when {
          unpacked.isFile -> unpacked.inputStream()
          aarFile != null -> {
            val zip = ZipFile(aarFile)
            val entry = zip.getEntry("assets/$assetPath")
              ?: run {
                zip.close()
                throw FileNotFoundException("Asset not found in AAR: $assetPath")
              }
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            zip.close()
            ByteArrayInputStream(bytes)
          }
          else -> throw FileNotFoundException("PDFBox asset not found: $assetPath")
        }
      }
      val context = mockk<Context>()
      every { context.applicationContext } returns context
      every { context.assets } returns assetManager
      PDFBoxResourceLoader.init(context)
    }
  }

  @Test
  fun all21Phase5ConvertFromPdfToolsAreImplementedAndNonStub() {
    val toolRegistry = ToolRegistry()
    val converterRegistry = ConverterRegistry()

    val phase5Ids = listOf(
      ToolIds.CONVERT_FROM_PDF_HUB,
      ToolIds.PDF_TO_WORD,
      ToolIds.PDF_TO_DOCX,
      ToolIds.PDF_TO_EXCEL,
      ToolIds.PDF_TO_XLSX,
      ToolIds.PDF_TO_POWERPOINT,
      ToolIds.PDF_TO_PPTX,
      ToolIds.PDF_TO_ODT,
      ToolIds.PDF_TO_ODS,
      ToolIds.PDF_TO_ODP,
      ToolIds.PDF_TO_RTF,
      ToolIds.PDF_TO_TEXT,
      ToolIds.PDF_TO_HTML,
      ToolIds.PDF_TO_MARKDOWN,
      ToolIds.PDF_TO_EPUB,
      ToolIds.PDF_TO_IMAGES,
      ToolIds.PDF_TO_JPG,
      ToolIds.PDF_TO_PNG,
      ToolIds.PDF_TO_TIFF,
      ToolIds.PDF_TO_SVG,
      ToolIds.PDF_TO_PDFA,
    )

    assertEquals(21, phase5Ids.size)
    for (id in phase5Ids) {
      val tool = toolRegistry.getToolById(id)
      assertNotNull(tool, "Missing ToolDefinition for $id")
      assertTrue(tool!!.implemented, "Phase 5 tool '$id' must be implemented = true")
      assertEquals(ConverterEngine.ON_DEVICE, tool.engine, "Phase 5 tool '$id' must default to ON_DEVICE")

      val converter = converterRegistry.getConverter(id)
      assertNotNull(converter, "Missing ConverterRegistry entry for $id")
      assertFalse(converter is StubConverter, "Converter for '$id' must NOT be a StubConverter")
    }
  }

  @Test
  fun endToEndFlowsWordExcelJpgOcrTextAndHubBatch() = runTest {
    val orchestrator = BatchConversionOrchestrator()
    val outDir = File(tempDir, "out").apply { mkdirs() }
    val scratchDir = File(tempDir, "tmp").apply { mkdirs() }

    val invoicePdf = createInvoicePdf("e2e_invoice.pdf")
    val secondPdf = createInvoicePdf("e2e_invoice_2.pdf")
    val scannedPdf = createScannedPdf("e2e_scan.pdf")

    // 1. PDF -> Word
    val wordRes =
      orchestrator.executeBatch(
        toolId = ToolIds.PDF_TO_WORD,
        inputs = listOf(BatchInputFile(invoicePdf, invoicePdf.name, "application/pdf")),
        outputDir = outDir,
        tempDir = scratchDir,
        options = ConvertOptions(),
      )
    assertTrue(wordRes is ToolExecutionResult.Success, "PDF -> Word failed: $wordRes")
    val wordFile = (wordRes as ToolExecutionResult.Success).outputFiles.first()
    assertTrue(wordFile.name.endsWith(".docx"))
    assertTrue(wordRes.summary.contains("1 page(s)"))
    XWPFDocument(FileInputStream(wordFile)).use { doc ->
      assertTrue(doc.paragraphs.joinToString(" ") { it.text }.contains("Monthly Invoice"))
    }

    // 2. PDF -> Excel
    val excelRes =
      orchestrator.executeBatch(
        toolId = ToolIds.PDF_TO_EXCEL,
        inputs = listOf(BatchInputFile(invoicePdf, invoicePdf.name, "application/pdf")),
        outputDir = outDir,
        tempDir = scratchDir,
        options = ConvertOptions(),
      )
    assertTrue(excelRes is ToolExecutionResult.Success, "PDF -> Excel failed: $excelRes")
    val xlsxFile = (excelRes as ToolExecutionResult.Success).outputFiles.first()
    assertTrue(excelRes.summary.contains("1 table(s)"))
    XSSFWorkbook(FileInputStream(xlsxFile)).use { wb ->
      assertEquals(1, wb.numberOfSheets)
      assertEquals(99.5, wb.getSheetAt(0).getRow(1).getCell(1).numericCellValue, 0.01)
    }

    // 3. PDF -> JPG
    val jpgRes =
      orchestrator.executeBatch(
        toolId = ToolIds.PDF_TO_JPG,
        inputs = listOf(BatchInputFile(invoicePdf, invoicePdf.name, "application/pdf")),
        outputDir = outDir,
        tempDir = scratchDir,
        options = ConvertOptions(dpi = 100),
      )
    assertTrue(jpgRes is ToolExecutionResult.Success, "PDF -> JPG failed: $jpgRes")
    val jpgFile = (jpgRes as ToolExecutionResult.Success).outputFiles.first()
    assertTrue(jpgFile.exists() && jpgFile.length() > 100)

    // 4. PDF -> Text with OCR enabled on scanned PDF
    val ocrEngine =
      object : OcrEngine {
        override suspend fun recognizePage(pageIndex: Int, imageBytes: ByteArray, languageTag: String): OcrPageResult =
          OcrPageResult(
            pageIndex = pageIndex,
            fullText = "Recognized Receipt #7712",
            words = emptyList(),
            lines = listOf(OcrLineBox("Recognized Receipt #7712", 0.1f, 0.1f, 0.6f, 0.14f, emptyList(), 0.99f)),
          )
      }
    val ocrTextRes =
      orchestrator.executeBatch(
        toolId = ToolIds.PDF_TO_TEXT,
        inputs = listOf(BatchInputFile(scannedPdf, scannedPdf.name, "application/pdf")),
        outputDir = outDir,
        tempDir = scratchDir,
        options = ConvertOptions(ocrForScans = true),
        customDeps = FromPdfExecutionDeps(customOcrEngine = ocrEngine),
      )
    assertTrue(ocrTextRes is ToolExecutionResult.Success, "PDF -> Text OCR failed: $ocrTextRes")
    val txtFile = (ocrTextRes as ToolExecutionResult.Success).outputFiles.first()
    assertTrue(ocrTextRes.summary.contains("1 OCR'd"))
    assertTrue(txtFile.readText().contains("Recognized Receipt #7712"))

    // 5. Convert PDF to... Hub with a 2-PDF batch -> auto ZIP + merged stats
    val hubBatchRes =
      orchestrator.executeBatch(
        toolId = ToolIds.CONVERT_FROM_PDF_HUB,
        inputs = listOf(
          BatchInputFile(invoicePdf, invoicePdf.name, "application/pdf"),
          BatchInputFile(secondPdf, secondPdf.name, "application/pdf"),
        ),
        outputDir = outDir,
        tempDir = scratchDir,
        options = ConvertOptions(targetToolId = ToolIds.PDF_TO_MARKDOWN),
      )
    assertTrue(hubBatchRes is ToolExecutionResult.Success, "Hub batch failed: $hubBatchRes")
    val zipFile = (hubBatchRes as ToolExecutionResult.Success).outputFiles.first()
    assertEquals("application/zip", hubBatchRes.primaryMimeType)
    assertTrue(hubBatchRes.summary.contains("2 page(s)"))
    ZipFile(zipFile).use { zip -> assertEquals(2, zip.size()) }
  }

  private fun createInvoicePdf(name: String): File {
    val file = File(tempDir, name)
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        cs.beginText(); cs.setFont(PDType1Font.HELVETICA_BOLD, 16f); cs.newLineAtOffset(50f, 760f); cs.showText("Monthly Invoice"); cs.endText()
        val ys = listOf(710f, 685f, 660f)
        val xs = listOf(50f, 250f, 400f)
        for (y in ys) { cs.moveTo(xs.first(), y); cs.lineTo(xs.last(), y); cs.stroke() }
        for (x in xs) { cs.moveTo(x, ys.first()); cs.lineTo(x, ys.last()); cs.stroke() }
        cs.beginText(); cs.setFont(PDType1Font.HELVETICA_BOLD, 10f); cs.newLineAtOffset(60f, 694f); cs.showText("Service"); cs.endText()
        cs.beginText(); cs.setFont(PDType1Font.HELVETICA_BOLD, 10f); cs.newLineAtOffset(260f, 694f); cs.showText("Price"); cs.endText()
        cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 10f); cs.newLineAtOffset(60f, 669f); cs.showText("Cloud Backup"); cs.endText()
        cs.beginText(); cs.setFont(PDType1Font.HELVETICA, 10f); cs.newLineAtOffset(260f, 669f); cs.showText("$99.50"); cs.endText()
      }
      doc.save(file)
    }
    return file
  }

  private fun createScannedPdf(name: String): File {
    val file = File(tempDir, name)
    val rgb = ByteArray(64 * 80 * 3) { 230.toByte() }
    val deflated = ByteArrayOutputStream().also { baos ->
      DeflaterOutputStream(baos).use { it.write(rgb) }
    }.toByteArray()
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      val img = PDImageXObject(doc, ByteArrayInputStream(deflated), COSName.FLATE_DECODE, 64, 80, 8, PDDeviceRGB.INSTANCE)
      PDPageContentStream(doc, page).use { cs ->
        cs.drawImage(img, 0f, 0f, page.mediaBox.width, page.mediaBox.height)
      }
      doc.save(file)
    }
    return file
  }
}
