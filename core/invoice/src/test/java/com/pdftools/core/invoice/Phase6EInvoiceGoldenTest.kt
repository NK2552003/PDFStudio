package com.pdftools.core.invoice

import android.content.Context
import android.content.res.AssetManager
import com.pdftools.core.invoice.data.InvoiceRepository
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.extract.FieldConfidence
import com.pdftools.core.invoice.extract.PdfInvoiceExtractor
import com.pdftools.core.invoice.model.EInvoiceProfile
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceTemplateId
import com.pdftools.core.invoice.model.VisualInvoiceTemplate
import com.pdftools.core.invoice.pdf.InvoicePdfRenderer
import com.pdftools.core.invoice.pdf.PdfA3EInvoiceEmbedder
import com.pdftools.core.invoice.validate.EInvoiceValidationReport
import com.pdftools.core.invoice.validate.EInvoiceValidator
import com.pdftools.core.invoice.validate.ValidationRuleset
import com.pdftools.core.invoice.xml.CiiXmlGenerator
import com.pdftools.core.invoice.xml.EInvoiceSyntax
import com.pdftools.core.invoice.xml.EInvoiceXmlParser
import com.pdftools.core.ocr.OcrEngine
import com.pdftools.core.ocr.OcrPageResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.math.BigDecimal
import java.util.zip.DeflaterOutputStream
import java.util.zip.ZipFile

/**
 * Golden & integration tests covering:
 * - All 5 ZUGFeRD 2.x / Factur-X 1.0 profiles (MINIMUM, BASIC_WL, BASIC, EN_16931, EXTENDED)
 * - XRechnung CII, XRechnung UBL 2.1, and PEPPOL BIS Billing 3.0 UBL fixtures
 * - PDF/A-3b embedding with /AF array, AFRelationship, and Factur-X XMP schema
 * - All 5 visual templates + Custom Visual + 60-line multi-page invoice + Unicode (Hindi/Arabic/German/CJK)
 * - Rule-based PDF extraction (text layer & scanned OCR fallback, never guessing missing fields)
 * - Validation PASS vs deliberate FAIL rules + PDF & JSON report export
 */
class Phase6EInvoiceGoldenTest {

  @TempDir
  lateinit var tempDir: File

  private val renderer = InvoicePdfRenderer()
  private val embedder = PdfA3EInvoiceEmbedder()
  private val extractor = PdfInvoiceExtractor()
  private val validator = EInvoiceValidator()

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
  fun allFiveZugferdFacturXProfilesGenerateParseAndValidate() = runTest {
    val sample = InvoiceRepository.createSampleInvoice(indianGst = false)

    for (profile in EInvoiceProfile.entries) {
      val xml = CiiXmlGenerator.generate(sample, profile)
      assertTrue(xml.contains(profile.guidelineUrn), "Missing URN for ${profile.name}")

      val parsed = EInvoiceXmlParser.parseXml(xml)
      assertEquals(EInvoiceSyntax.CII, parsed.syntax)
      assertEquals(sample.invoiceNumber, parsed.document.invoiceNumber)
      assertEquals(0, sample.totals.grossTotal.compareTo(parsed.document.totals.grossTotal), "Gross mismatch for ${profile.name}")

      val report = validator.validateXml(xml, "factur-x_${profile.name}.xml", ValidationRuleset.EN_16931)
      assertTrue(report.isValid, "Expected PASS for ${profile.name}, got: ${report.findings}")
      assertEquals(EInvoiceValidationReport.SCOPE_NOTICE_ON_DEVICE, report.scopeNotice)
    }
  }

  @Test
  fun pdfA3bHybridEmbeddingCreatesValidAfArrayAndFacturXXmpAndRoundTrips() = runTest {
    val sample = InvoiceRepository.createSampleInvoice(indianGst = false)
    val basePdf = File(tempDir, "base_invoice.pdf")
    renderer.renderToFile(sample, basePdf)

    val xml = CiiXmlGenerator.generate(sample, EInvoiceProfile.EN_16931)
    val hybridPdf = File(tempDir, "hybrid_zugferd.pdf")
    val result = embedder.embedXmlIntoPdfA3(
      sourcePdf = basePdf,
      xmlContent = xml,
      outputFile = hybridPdf,
      profile = EInvoiceProfile.EN_16931,
      afRelationship = "Data",
    )

    assertTrue(hybridPdf.exists() && hybridPdf.length() > 2_000L)
    assertTrue(result.hasAfArray, "Catalog /AF array must exist")
    assertTrue(result.hasFacturXXmpSchema, "Factur-X XMP extension schema must exist")

    // Re-extract embedded XML and validate entire hybrid PDF/A-3 file
    val parsedFromPdf = EInvoiceXmlParser.parseFromFile(hybridPdf)
    assertEquals(sample.invoiceNumber, parsedFromPdf.document.invoiceNumber)
    assertEquals("factur-x.xml", parsedFromPdf.sourceAttachmentName)

    val report = validator.validateFile(hybridPdf, ValidationRuleset.EN_16931)
    assertTrue(report.isValid, "Hybrid PDF/A-3 failed validation: ${report.findings}")
    assertTrue(report.pdfAChecksPassed.any { it.contains("/AF") })
  }

  @Test
  fun xrechnungUblAndPeppolBis3GoldenFixturesParseAndValidate() = runTest {
    val peppolUbl = """
      <?xml version="1.0" encoding="UTF-8"?>
      <Invoice xmlns="urn:oasis:names:specification:ubl:schema:xsd:Invoice-2"
               xmlns:cac="urn:oasis:names:specification:ubl:schema:xsd:CommonAggregateComponents-2"
               xmlns:cbc="urn:oasis:names:specification:ubl:schema:xsd:CommonBasicComponents-2">
        <cbc:CustomizationID>urn:cen.eu:en16931:2017#compliant#urn:fdc:peppol.eu:2017:poacc:billing:3.0</cbc:CustomizationID>
        <cbc:ID>PEPPOL-2026-009</cbc:ID>
        <cbc:IssueDate>2026-05-01</cbc:IssueDate>
        <cbc:DueDate>2026-05-31</cbc:DueDate>
        <cbc:InvoiceTypeCode>380</cbc:InvoiceTypeCode>
        <cbc:DocumentCurrencyCode>EUR</cbc:DocumentCurrencyCode>
        <cbc:BuyerReference>PO-9988</cbc:BuyerReference>
        <cac:AccountingSupplierParty>
          <cac:Party>
            <cbc:EndpointID schemeID="EM">billing@nordic.de</cbc:EndpointID>
            <cac:PartyLegalEntity><cbc:RegistrationName>Nordic Craft GmbH</cbc:RegistrationName></cac:PartyLegalEntity>
            <cac:PostalAddress><cbc:CityName>Berlin</cbc:CityName><cac:Country><cbc:IdentificationCode>DE</cbc:IdentificationCode></cac:Country></cac:PostalAddress>
          </cac:Party>
        </cac:AccountingSupplierParty>
        <cac:AccountingCustomerParty>
          <cac:Party>
            <cbc:EndpointID schemeID="EM">ap@alpine.de</cbc:EndpointID>
            <cac:PartyLegalEntity><cbc:RegistrationName>Alpine Media AG</cbc:RegistrationName></cac:PartyLegalEntity>
            <cac:PostalAddress><cbc:CityName>Munich</cbc:CityName><cac:Country><cbc:IdentificationCode>DE</cbc:IdentificationCode></cac:Country></cac:PostalAddress>
          </cac:Party>
        </cac:AccountingCustomerParty>
        <cac:TaxTotal><cbc:TaxAmount currencyID="EUR">190.00</cbc:TaxAmount></cac:TaxTotal>
        <cac:LegalMonetaryTotal>
          <cbc:LineExtensionAmount currencyID="EUR">1000.00</cbc:LineExtensionAmount>
          <cbc:TaxExclusiveAmount currencyID="EUR">1000.00</cbc:TaxExclusiveAmount>
          <cbc:TaxInclusiveAmount currencyID="EUR">1190.00</cbc:TaxInclusiveAmount>
          <cbc:PayableAmount currencyID="EUR">1190.00</cbc:PayableAmount>
        </cac:LegalMonetaryTotal>
        <cac:InvoiceLine>
          <cbc:ID>1</cbc:ID>
          <cbc:InvoicedQuantity unitCode="H87">10</cbc:InvoicedQuantity>
          <cbc:LineExtensionAmount currencyID="EUR">1000.00</cbc:LineExtensionAmount>
          <cac:Item>
            <cbc:Name>Architecture Review</cbc:Name>
            <cac:ClassifiedTaxCategory><cbc:ID>S</cbc:ID><cbc:Percent>19</cbc:Percent></cac:ClassifiedTaxCategory>
          </cac:Item>
          <cac:Price><cbc:PriceAmount currencyID="EUR">100.00</cbc:PriceAmount></cac:Price>
        </cac:InvoiceLine>
      </Invoice>
    """.trimIndent()

    val parsed = EInvoiceXmlParser.parseXml(peppolUbl)
    assertEquals(EInvoiceSyntax.UBL_INVOICE, parsed.syntax)
    assertEquals("PEPPOL BIS Billing 3.0", parsed.detectedProfile)
    assertEquals("PEPPOL-2026-009", parsed.document.invoiceNumber)
    assertEquals(BigDecimal("1190.00"), parsed.document.totals.grossTotal)

    val validReport = validator.validateXml(peppolUbl, "peppol.xml", ValidationRuleset.PEPPOL_BIS_3)
    assertTrue(validReport.isValid, "Expected PEPPOL PASS, got: ${validReport.findings}")

    // Deliberately broken XML: wrong grand total + missing BuyerReference in XRechnung
    val brokenUbl = peppolUbl
      .replace("<cbc:BuyerReference>PO-9988</cbc:BuyerReference>", "")
      .replace("<cbc:TaxInclusiveAmount currencyID=\"EUR\">1190.00</cbc:TaxInclusiveAmount>", "<cbc:TaxInclusiveAmount currencyID=\"EUR\">9999.00</cbc:TaxInclusiveAmount>")
    val brokenReport = validator.validateXml(brokenUbl, "broken_xrechnung.xml", ValidationRuleset.XRECHNUNG)
    assertFalse(brokenReport.isValid)
    assertTrue(brokenReport.findings.any { it.ruleId == "BR-DE-15" }, "Must flag missing Leitweg-ID/BuyerReference")
    assertTrue(brokenReport.findings.any { it.ruleId == "BR-CO-15" }, "Must flag TaxInclusiveAmount mismatch")

    // Export report to JSON & PDF
    val jsonStr = validator.exportReportJson(brokenReport)
    assertTrue(jsonStr.contains("BR-DE-15"))
    val pdfReport = File(tempDir, "validation_report.pdf")
    validator.exportReportPdf(brokenReport, pdfReport)
    assertTrue(pdfReport.exists() && pdfReport.length() > 1_000L)
  }

  @Test
  fun renderAllTemplatesMultiPage60ItemsAndUnicodeWithoutCrash() = runTest {
    val indianSample = InvoiceRepository.createSampleInvoice(indianGst = true)

    // Render all 5 standard templates
    for (tmpl in listOf(
      InvoiceTemplateId.CLASSIC,
      InvoiceTemplateId.MODERN,
      InvoiceTemplateId.MINIMAL,
      InvoiceTemplateId.COMPACT,
      InvoiceTemplateId.INDIA_GST,
    )) {
      val out = File(tempDir, "tmpl_${tmpl.name}.pdf")
      renderer.renderToFile(
        indianSample.copy(style = indianSample.style.copy(templateId = tmpl)),
        out,
      )
      assertTrue(out.exists() && out.length() > 1_000L, "Template ${tmpl.name} failed")
    }

    // Custom visual template render
    val customOut = File(tempDir, "tmpl_custom.pdf")
    renderer.renderToFile(
      rawDoc = indianSample.copy(style = indianSample.style.copy(templateId = InvoiceTemplateId.CUSTOM_VISUAL)),
      outputFile = customOut,
      visualTemplate = VisualInvoiceTemplate(),
    )
    assertTrue(customOut.exists() && customOut.length() > 1_000L)

    // 60-line multi-page + Unicode (German umlauts, Hindi Devanagari, Arabic, CJK)
    val manyLines = (1..60).map { i ->
      InvoiceLineItem(
        lineNumber = i,
        name = when (i % 4) {
          0 -> "Bürobedarf & Prüfung #$i"
          1 -> "हिन्दी सेवा शुल्क #$i"
          2 -> "خدمة استشارية #$i"
          else -> "クラウド管理費 #$i"
        },
        quantity = BigDecimal("2"),
        unitPrice = BigDecimal("100.00"),
        taxRatePercent = BigDecimal("18"),
        hsnSacCode = "998314",
      )
    }
    val longDoc = TaxEngine.recalculate(indianSample.copy(lineItems = manyLines))
    val multiOut = File(tempDir, "multi_60_lines.pdf")
    renderer.renderToFile(longDoc, multiOut)
    PDDocument.load(multiOut).use { pd ->
      assertTrue(pd.numberOfPages >= 2, "Expected 60-item invoice to paginate across >=2 pages, got ${pd.numberOfPages}")
    }
  }

  @Test
  fun pdfInvoiceExtractorReadsTextLayerAndFallsBackToOcrOnScannedPdfWithoutGuessing() = runTest {
    // 1. Text-layer PDF extraction
    val sample = InvoiceRepository.createSampleInvoice(indianGst = false)
    val textPdf = File(tempDir, "extract_text.pdf")
    renderer.renderToFile(sample, textPdf)

    val textRes = extractor.extractFromPdf(textPdf)
    assertFalse(textRes.usedOcr)
    assertEquals(sample.invoiceNumber, textRes.draftDocument.invoiceNumber)
    assertEquals("EUR", textRes.draftDocument.currencyCode)

    // 2. Scanned image-only PDF -> triggers OCR engine & never guesses unreadable fields
    val scannedPdf = File(tempDir, "scanned_invoice.pdf")
    PDDocument().use { pd ->
      val page = PDPage(PDRectangle.A4)
      pd.addPage(page)
      val rgb = ByteArray(16 * 16 * 3) { 220.toByte() }
      val compressed = ByteArrayOutputStream().use { out ->
        DeflaterOutputStream(out).use { it.write(rgb) }
        out.toByteArray()
      }
      val img = PDImageXObject(pd, ByteArrayInputStream(compressed), COSName.FLATE_DECODE, 16, 16, 8, PDDeviceRGB.INSTANCE)
      PDPageContentStream(pd, page).use { cs ->
        cs.drawImage(img, 0f, 0f, PDRectangle.A4.width, PDRectangle.A4.height)
      }
      pd.save(scannedPdf)
    }

    val fakeOcr = object : OcrEngine {
      override suspend fun recognizePage(pageIndex: Int, imageBytes: ByteArray, languageTag: String): OcrPageResult =
        OcrPageResult(
          pageIndex = pageIndex,
          fullText = "INVOICE\nInvoice No: SCAN-2026-77\nInvoice Date: 2026-05-12\nGrand Total: EUR 595.00",
          words = emptyList(),
        )
    }

    val ocrRes = extractor.extractFromPdf(scannedPdf, ocrEngine = fakeOcr)
    assertTrue(ocrRes.usedOcr, "Scanned PDF must trigger OCR fallback")
    assertEquals("SCAN-2026-77", ocrRes.draftDocument.invoiceNumber)
    assertEquals("2026-05-12", ocrRes.draftDocument.issueDate)
    // Unreadable buyer name must NOT be guessed — stays empty and flagged MISSING
    assertEquals("", ocrRes.draftDocument.buyer.name)
    assertEquals(
      FieldConfidence.MISSING,
      ocrRes.fieldConfidences.first { it.key == "buyerName" }.confidence,
    )
  }
}
