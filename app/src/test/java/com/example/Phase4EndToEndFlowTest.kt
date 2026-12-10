package com.example

import com.pdftools.core.convert.BatchConversionOrchestrator
import com.pdftools.core.convert.BatchInputFile
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.DocumentFormatDetector
import com.pdftools.core.convert.WebpageUrlValidator
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.WriteBlockType
import com.pdftools.core.pdf.usecase.WritePdfBlock
import com.pdftools.core.pdf.usecase.WritePdfUseCase
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.test.runTest
import android.content.Context
import android.content.res.AssetManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.mockk.every
import io.mockk.mockk
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipFile

/**
 * End-to-end JVM verification of all 49 Phase 4 tools:
 * - 11 Create tools (excluding Create invoice, which is Phase 6)
 * - 7 Convert Images tools
 * - PDF Converter Hub + Convert to PDF Hub + 29 individual Convert-to-PDF tools
 */
class Phase4EndToEndFlowTest {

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
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val assetPath = firstArg<String>()
        if (aarFile != null) {
          ZipFile(aarFile).use { zip ->
            val entry = zip.getEntry("assets/$assetPath") ?: throw FileNotFoundException(assetPath)
            ByteArrayInputStream(zip.getInputStream(entry).readBytes())
          }
        } else {
          throw FileNotFoundException(assetPath)
        }
      }
      val mockContext = mockk<Context>(relaxed = true)
      every { mockContext.applicationContext } returns mockContext
      every { mockContext.assets } returns assetManager
      PDFBoxResourceLoader.init(mockContext)
    }
  }

  @Test
  fun all49Phase4ToolsAreMarkedImplementedInRegistry() {
    val registry = ToolRegistry()

    val phase4CreateIds = listOf(
      ToolIds.CREATE_PDF,
      ToolIds.WRITE_PDF,
      ToolIds.CAMERA_TO_PDF,
      ToolIds.STRAIGHTEN_SCANS,
      ToolIds.WEBPAGE_TO_PDF,
      ToolIds.IMAGES_TO_PDF,
      ToolIds.PHOTO_COLLAGE,
      ToolIds.CREATE_CARD,
      ToolIds.CREATE_PDF_FORM,
      ToolIds.JOB_APPLICATION_PDF,
      ToolIds.GENERATE_QR_CODE,
    )

    val phase4ConvertImageIds = listOf(
      ToolIds.COMPRESS_IMAGES,
      ToolIds.HEIC_TO_JPG,
      ToolIds.HEIC_TO_PNG,
      ToolIds.WEBP_TO_JPG,
      ToolIds.WEBP_TO_PNG,
      ToolIds.SVG_TO_JPG,
      ToolIds.SVG_TO_PNG,
    )

    val phase4ConvertToPdfIds = listOf(
      ToolIds.PDF_CONVERTER_HUB,
      ToolIds.CONVERT_TO_PDF_HUB,
      ToolIds.WORD_TO_PDF,
      ToolIds.DOCX_TO_PDF,
      ToolIds.DOC_TO_PDF,
      ToolIds.EXCEL_TO_PDF,
      ToolIds.XLSX_TO_PDF,
      ToolIds.XLS_TO_PDF,
      ToolIds.POWERPOINT_TO_PDF,
      ToolIds.PPTX_TO_PDF,
      ToolIds.PPT_TO_PDF,
      ToolIds.ODT_TO_PDF,
      ToolIds.ODS_TO_PDF,
      ToolIds.ODP_TO_PDF,
      ToolIds.ODG_TO_PDF,
      ToolIds.JPG_TO_PDF,
      ToolIds.PNG_TO_PDF,
      ToolIds.WEBP_TO_PDF,
      ToolIds.HEIC_TO_PDF,
      ToolIds.SVG_TO_PDF,
      ToolIds.TIFF_TO_PDF,
      ToolIds.TEXT_TO_PDF,
      ToolIds.RTF_TO_PDF,
      ToolIds.MARKDOWN_TO_PDF,
      ToolIds.EPUB_TO_PDF,
      ToolIds.EML_TO_PDF,
      ToolIds.UDF_TO_PDF,
      ToolIds.PUBLISHER_TO_PDF,
      ToolIds.PUB_TO_PDF,
      ToolIds.PS_TO_PDF,
      ToolIds.OFD_TO_PDF,
    )

    val allPhase4 = phase4CreateIds + phase4ConvertImageIds + phase4ConvertToPdfIds
    assertEquals(49, allPhase4.size)

    for (id in allPhase4) {
      val tool = registry.getToolById(id)
      assertNotNull(tool, "Tool '$id' missing from ToolRegistry")
      assertTrue(tool!!.implemented, "Phase 4 tool '$id' must have implemented = true")
    }

    // Invoices implemented in Phase 6
    assertTrue(registry.getToolById(ToolIds.CREATE_INVOICE)!!.implemented)

    // Verify server-only flags strictly match PUB, Publisher, PS, OFD
    val serverOnly = setOf(ToolIds.PUBLISHER_TO_PDF, ToolIds.PUB_TO_PDF, ToolIds.PS_TO_PDF, ToolIds.OFD_TO_PDF)
    for (id in allPhase4) {
      val tool = registry.getToolById(id)!!
      if (id in serverOnly) {
        assertEquals(ConverterEngine.SERVER, tool.engine, "$id must be SERVER")
      } else {
        assertEquals(ConverterEngine.ON_DEVICE, tool.engine, "$id must be ON_DEVICE")
      }
    }
  }

  @Test
  fun webpageUrlValidatorNormalizesAndRejectsUnsafeSchemes() {
    assertEquals("https://tools.pdf24.org", WebpageUrlValidator.normalizeAndValidate("tools.pdf24.org").getOrThrow())
    assertEquals("http://example.com/a", WebpageUrlValidator.normalizeAndValidate("http://example.com/a").getOrThrow())
    assertTrue(WebpageUrlValidator.normalizeAndValidate("file:///etc/passwd").isFailure)
    assertTrue(WebpageUrlValidator.normalizeAndValidate("javascript:alert(1)").isFailure)
    assertTrue(WebpageUrlValidator.normalizeAndValidate("").isFailure)
  }

  @Test
  fun formatDetectorMapsAllConvertToPdfExtensions() {
    assertEquals(ToolIds.DOCX_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("contract.docx", ""))
    assertEquals(ToolIds.XLSX_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("sheet.xlsx", ""))
    assertEquals(ToolIds.PPTX_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("slides.pptx", ""))
    assertEquals(ToolIds.MARKDOWN_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("README.md", ""))
    assertEquals(ToolIds.UDF_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("petition.udf", ""))
    assertEquals(ToolIds.PS_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("diagram.eps", ""))
    assertEquals(ToolIds.OFD_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("fapiao.ofd", ""))
    assertEquals(ToolIds.PUB_TO_PDF, DocumentFormatDetector.detectConvertToPdfToolId("brochure.pub", ""))
  }

  @Test
  fun endToEndWriteAndBatchConvertPipelineProducesValidPdfs() = runTest {
    val writtenPdf = File(tempDir, "written.pdf")
    WritePdfUseCase().exportToPdf(
      title = "End-to-End Brief",
      blocks = listOf(
        WritePdfBlock(id = "h1", type = WriteBlockType.HEADING_1, text = "Phase 4 Delivery"),
        WritePdfBlock(id = "p1", type = WriteBlockType.PARAGRAPH, text = "All 49 tools are wired and verified."),
      ),
      outputFile = writtenPdf,
    )
    PDDocument.load(writtenPdf).use { doc ->
      assertEquals(1, doc.numberOfPages)
      assertTrue(PDFTextStripper().getText(doc).contains("Phase 4 Delivery"))
    }

    val md = File(tempDir, "notes.md").apply { writeText("# Summary\n\nEverything runs on-device.") }
    val txt = File(tempDir, "readme.txt").apply { writeText("Plain text companion file.") }
    val outDir = File(tempDir, "out").apply { mkdirs() }
    val scratch = File(tempDir, "scratch").apply { mkdirs() }

    val batchResult = BatchConversionOrchestrator().executeBatch(
      toolId = ToolIds.CONVERT_TO_PDF_HUB,
      inputs = listOf(
        BatchInputFile(md, "notes.md", "text/markdown"),
        BatchInputFile(txt, "readme.txt", "text/plain"),
      ),
      outputDir = outDir,
      tempDir = scratch,
      options = ConvertOptions(mergeBatchIntoSinglePdf = true),
    )
    assertTrue(batchResult is ToolExecutionResult.Success)
    val merged = (batchResult as ToolExecutionResult.Success).outputFiles.first()
    PDDocument.load(merged).use { doc ->
      assertEquals(2, doc.numberOfPages)
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Summary") && text.contains("Plain text companion file."))
    }
  }
}
