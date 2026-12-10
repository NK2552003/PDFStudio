package com.example

import android.content.Context
import android.content.res.AssetManager
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.invoice.data.InvoiceBackupBundle
import com.pdftools.core.invoice.data.InvoiceRepository
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.extract.PdfInvoiceExtractor
import com.pdftools.core.invoice.model.EInvoiceProfile
import com.pdftools.core.invoice.model.InvoiceTemplateId
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.VisualInvoiceTemplate
import com.pdftools.core.invoice.pdf.InvoicePdfRenderer
import com.pdftools.core.invoice.pdf.PdfA3EInvoiceEmbedder
import com.pdftools.core.invoice.validate.EInvoiceValidationReport
import com.pdftools.core.invoice.validate.EInvoiceValidator
import com.pdftools.core.invoice.validate.ValidationRuleset
import com.pdftools.core.invoice.xml.CiiXmlGenerator
import com.pdftools.core.invoice.xml.EInvoiceXmlParser
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.encodeToString
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipFile

/**
 * End-to-end verification of all 6 Phase 6 Invoice tools + India GST additions + JSON backup round-trip.
 */
class Phase6EndToEndFlowTest {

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
  fun allSixInvoiceToolsAreRegisteredImplementedAndOnDevice() {
    val invoiceToolIds = listOf(
      ToolIds.CREATE_INVOICE,
      ToolIds.CREATE_INVOICE_VISUAL,
      ToolIds.CREATE_E_INVOICE,
      ToolIds.PDF_TO_E_INVOICE,
      ToolIds.XML_E_INVOICE_TO_PDF,
      ToolIds.VALIDATE_E_INVOICE,
    )
    val registry = ToolRegistry()
    val categoryTools = registry.getToolsForCategory(ToolCategory.INVOICES)
    assertEquals(6, categoryTools.size)
    for (id in invoiceToolIds) {
      val tool = registry.getToolById(id)
      assertTrue(tool != null, "Missing tool $id")
      assertTrue(tool!!.implemented, "Tool $id must be marked implemented = true")
      assertEquals(ConverterEngine.ON_DEVICE, tool.engine, "Tool $id must default to ON_DEVICE")
    }
  }

  @Test
  fun endToEndAllSixInvoiceFlowsAndBackupRoundTrip() = runTest {
    val renderer = InvoicePdfRenderer()
    val embedder = PdfA3EInvoiceEmbedder()
    val extractor = PdfInvoiceExtractor()
    val validator = EInvoiceValidator()

    // Tool 1: Create India GST Tax Invoice + Bill of Supply + Proforma + Quotation
    val indiaDoc = InvoiceRepository.createSampleInvoice(indianGst = true)
    for (docType in listOf(InvoiceType.INVOICE, InvoiceType.BILL_OF_SUPPLY, InvoiceType.PROFORMA_INVOICE, InvoiceType.QUOTATION)) {
      val out = File(tempDir, "tool1_${docType.name}.pdf")
      renderer.renderToFile(TaxEngine.recalculate(indiaDoc.copy(type = docType)), out)
      assertTrue(out.exists() && out.length() > 1_000L)
    }

    // Tool 2: Visual Invoice Designer — customize -> JSON export -> re-import -> render PDF
    val customTemplate = VisualInvoiceTemplate(name = "Studio Grid Pro")
    val tmplJson = InvoiceRepository.json.encodeToString(customTemplate)
    val reimported = InvoiceRepository.json.decodeFromString<VisualInvoiceTemplate>(tmplJson)
    assertEquals("Studio Grid Pro", reimported.name)
    assertEquals(customTemplate.blocks.size, reimported.blocks.size)
    val visualPdf = File(tempDir, "tool2_visual.pdf")
    renderer.renderToFile(
      indiaDoc.copy(style = indiaDoc.style.copy(templateId = InvoiceTemplateId.CUSTOM_VISUAL)),
      visualPdf,
      visualTemplate = reimported,
    )
    assertTrue(visualPdf.exists() && visualPdf.length() > 1_000L)

    // Tool 3: Create ZUGFeRD / Factur-X EN 16931 PDF/A-3b
    val euDoc = InvoiceRepository.createSampleInvoice(indianGst = false)
    val xml = CiiXmlGenerator.generate(euDoc, EInvoiceProfile.EN_16931)
    val basePdf = File(tempDir, "tool3_base.pdf")
    renderer.renderToFile(euDoc, basePdf)
    val zugferdPdf = File(tempDir, "tool3_zugferd.pdf")
    val embedRes = embedder.embedXmlIntoPdfA3(basePdf, xml, zugferdPdf, EInvoiceProfile.EN_16931)
    assertTrue(embedRes.hasAfArray && embedRes.hasFacturXXmpSchema)

    // Tool 4: PDF to e-Invoice -> extract -> review -> embed into PDF/A-3b
    val extracted = extractor.extractFromPdf(basePdf)
    val reviewed = TaxEngine.recalculate(
      extracted.draftDocument.copy(
        seller = euDoc.seller,
        buyer = euDoc.buyer,
        lineItems = euDoc.lineItems,
      )
    )
    val convertedPdf = File(tempDir, "tool4_converted.pdf")
    embedder.embedXmlIntoPdfA3(basePdf, CiiXmlGenerator.generate(reviewed, EInvoiceProfile.EN_16931), convertedPdf)
    assertTrue(validator.validateFile(convertedPdf, ValidationRuleset.EN_16931).isValid)

    // Tool 5: XML e-Invoice to PDF (from embedded XML in hybrid PDF/A-3)
    val parsedFromHybrid = EInvoiceXmlParser.parseFromFile(zugferdPdf)
    val renderedFromXml = File(tempDir, "tool5_from_xml.pdf")
    renderer.renderToFile(parsedFromHybrid.document, renderedFromXml)
    assertTrue(renderedFromXml.exists() && renderedFromXml.length() > 1_000L)

    // Tool 6: Validate e-Invoice (valid PASS + tampered FAIL + PDF/JSON report export)
    val passReport = validator.validateFile(zugferdPdf, ValidationRuleset.EN_16931)
    assertTrue(passReport.isValid)
    assertEquals(EInvoiceValidationReport.SCOPE_NOTICE_ON_DEVICE, passReport.scopeNotice)

    val tamperedXml = xml.replace("<ram:ID>${euDoc.invoiceNumber}</ram:ID>", "<ram:ID></ram:ID>")
    val failReport = validator.validateXml(tamperedXml, "tampered.xml", ValidationRuleset.EN_16931)
    assertFalse(failReport.isValid)
    assertTrue(failReport.findings.any { it.ruleId == "BR-02" })

    // Offline JSON backup schema round-trip
    val bundleJson = InvoiceRepository.json.encodeToString(InvoiceBackupBundle(schemaVersion = 1))
    val decodedBundle = InvoiceRepository.json.decodeFromString<InvoiceBackupBundle>(bundleJson)
    assertEquals(1, decodedBundle.schemaVersion)
  }
}
