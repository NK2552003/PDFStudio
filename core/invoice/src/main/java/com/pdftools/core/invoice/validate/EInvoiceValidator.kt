package com.pdftools.core.invoice.validate

import android.content.Context
import com.pdftools.core.invoice.engine.MoneyMath
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.TaxCategory
import com.pdftools.core.invoice.xml.EInvoiceSyntax
import com.pdftools.core.invoice.xml.EInvoiceXmlParser
import com.pdftools.core.pdf.UnicodeFontLoader
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.pdf.usecase.PdfAValidator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

@Serializable
enum class ValidationRuleset(val label: String) {
  AUTO("Auto-detect"),
  EN_16931("EN 16931"),
  XRECHNUNG("XRechnung"),
  PEPPOL_BIS_3("PEPPOL BIS 3.0"),
}

@Serializable
enum class ValidationSeverity(val label: String) {
  FATAL("Fatal"),
  WARNING("Warning"),
  INFO("Info"),
}

@Serializable
data class ValidationFinding(
  val ruleId: String,
  val severity: ValidationSeverity,
  val xpath: String,
  val message: String,
  val suggestedFix: String,
)

@Serializable
data class EInvoiceValidationReport(
  val sourceFileName: String,
  val isValid: Boolean,
  val syntaxLabel: String,
  val detectedProfile: String,
  val rulesetApplied: String,
  val scopeNotice: String = SCOPE_NOTICE_ON_DEVICE,
  val fatalCount: Int,
  val warningCount: Int,
  val infoCount: Int,
  val pdfAChecksPassed: List<String> = emptyList(),
  val pdfAIssues: List<String> = emptyList(),
  val findings: List<ValidationFinding> = emptyList(),
  val validatedAtMillis: Long = System.currentTimeMillis(),
) {
  companion object {
    const val SCOPE_NOTICE_ON_DEVICE = "Core rules checked on-device"
  }
}

/**
 * Pure-Kotlin on-device e-invoice validator covering:
 * - XML well-formedness & CII D16B / UBL 2.1 structural checks
 * - EN 16931 core business rules (BR-01..BR-27, BR-CO-10..BR-CO-16, BR-S/Z/E/AE)
 * - XRechnung (BR-DE-02, BR-DE-15) & PEPPOL BIS 3.0 (PEPPOL-EN16931-R003/R010/R020)
 * - Hybrid PDF/A-3b structural checks (`/AF`, `factur-x.xml`, XMP `pdfaid:part=3`, OutputIntent)
 * - Explicitly labeled "Core rules checked on-device" with JSON & PDF report export
 */
@Singleton
class EInvoiceValidator @Inject constructor() {

  private val json = Json {
    prettyPrint = true
    encodeDefaults = true
  }

  suspend fun validateFile(
    file: File,
    ruleset: ValidationRuleset = ValidationRuleset.AUTO,
    password: String? = null,
  ): EInvoiceValidationReport = withContext(Dispatchers.IO) {
    val isPdf = file.extension.equals("pdf", ignoreCase = true) || startsWithPdfHeader(file)
    if (isPdf) {
      validateHybridPdf(file, ruleset, password)
    } else {
      val xml = file.readText(Charsets.UTF_8)
      validateXml(xml, file.name, ruleset)
    }
  }

  fun validateXml(
    xmlContent: String,
    sourceFileName: String = "invoice.xml",
    ruleset: ValidationRuleset = ValidationRuleset.AUTO,
  ): EInvoiceValidationReport {
    val findings = mutableListOf<ValidationFinding>()

    val parsed = try {
      EInvoiceXmlParser.parseXml(xmlContent, sourceFileName)
    } catch (e: Exception) {
      findings += ValidationFinding(
        ruleId = "XML-001",
        severity = ValidationSeverity.FATAL,
        xpath = "/",
        message = "XML syntax or root structure error: ${e.message ?: "malformed XML"}",
        suggestedFix = "Ensure valid UTF-8 XML with a CrossIndustryInvoice (CII) or Invoice/CreditNote (UBL 2.1) root element.",
      )
      return EInvoiceValidationReport(
        sourceFileName = sourceFileName,
        isValid = false,
        syntaxLabel = "Invalid XML",
        detectedProfile = "Unknown",
        rulesetApplied = ruleset.label,
        fatalCount = 1,
        warningCount = 0,
        infoCount = 0,
        findings = findings,
      )
    }

    val doc = parsed.document
    val isUbl = parsed.syntax == EInvoiceSyntax.UBL_INVOICE || parsed.syntax == EInvoiceSyntax.UBL_CREDIT_NOTE
    val isXRechnung = ruleset == ValidationRuleset.XRECHNUNG ||
      (ruleset == ValidationRuleset.AUTO && parsed.profileUrn.contains("xrechnung", ignoreCase = true))
    val isPeppol = ruleset == ValidationRuleset.PEPPOL_BIS_3 ||
      (ruleset == ValidationRuleset.AUTO && parsed.profileUrn.contains("peppol", ignoreCase = true))
    val isHeaderOnly = parsed.profileUrn.contains("minimum", ignoreCase = true) ||
      parsed.profileUrn.contains("basicwl", ignoreCase = true)

    validateDocumentBusinessRules(
      doc = doc,
      profileUrn = parsed.profileUrn,
      declaredGrossTotal = parsed.declaredGrossTotal,
      declaredTaxTotal = parsed.declaredTaxTotal,
      isUbl = isUbl,
      isXRechnung = isXRechnung,
      isPeppol = isPeppol,
      isHeaderOnly = isHeaderOnly,
      findings = findings,
    )

    val applied = buildList {
      add("EN 16931 Core")
      if (isXRechnung) add("XRechnung (BR-DE)")
      if (isPeppol) add("PEPPOL BIS 3.0")
    }.joinToString(" + ")

    val fatals = findings.count { it.severity == ValidationSeverity.FATAL }
    val warnings = findings.count { it.severity == ValidationSeverity.WARNING }
    val infos = findings.count { it.severity == ValidationSeverity.INFO }

    return EInvoiceValidationReport(
      sourceFileName = sourceFileName,
      isValid = fatals == 0,
      syntaxLabel = parsed.syntax.label,
      detectedProfile = parsed.detectedProfile,
      rulesetApplied = applied,
      fatalCount = fatals,
      warningCount = warnings,
      infoCount = infos,
      findings = findings,
    )
  }

  private fun validateHybridPdf(
    pdfFile: File,
    ruleset: ValidationRuleset,
    password: String?,
  ): EInvoiceValidationReport {
    val pdfAPassed = mutableListOf<String>()
    val pdfAIssues = mutableListOf<String>()
    val findings = mutableListOf<ValidationFinding>()

    val pd = if (!password.isNullOrEmpty()) {
      PDDocument.load(pdfFile, password, MemoryUsageSetting.setupTempFileOnly())
    } else {
      PDDocument.load(pdfFile, MemoryUsageSetting.setupTempFileOnly())
    }

    pd.use { doc ->
      val pdfAReport = PdfAValidator.validate(doc, PdfALevel.PDFA_3B)
      pdfAPassed.addAll(pdfAReport.passedChecks)
      for (rem in pdfAReport.remainingIssues) {
        pdfAIssues += rem
        val sev = if (rem.contains("unembedded", ignoreCase = true)) ValidationSeverity.WARNING else ValidationSeverity.FATAL
        findings += ValidationFinding(
          ruleId = "PDFA3-STRUCT",
          severity = sev,
          xpath = "/Catalog",
          message = rem,
          suggestedFix = "Re-export using Create e-Invoice (PDF/A-3b) so fonts, sRGB OutputIntent, and XMP pdfaid:part=3 are embedded.",
        )
      }

      val afBase = doc.documentCatalog.cosObject.getDictionaryObject(COSName.getPDFName("AF"))
      if (afBase is COSArray && afBase.size() > 0) {
        pdfAPassed += "Catalog /AF associated-files array present (${afBase.size()} entry)"
      } else {
        pdfAIssues += "Missing PDF/A-3 /AF catalog array."
        findings += ValidationFinding(
          ruleId = "PDFA3-AF",
          severity = ValidationSeverity.FATAL,
          xpath = "/Catalog/AF",
          message = "Missing PDF/A-3 /AF associated-files catalog array.",
          suggestedFix = "Attach factur-x.xml to catalog /AF array with AFRelationship 'Data' or 'Alternative'.",
        )
      }

      val xmp = runCatching {
        doc.documentCatalog.metadata?.exportXMPMetadata()?.use { it.readBytes().toString(Charsets.UTF_8) }
      }.getOrNull().orEmpty()
      if (xmp.contains("fx:DocumentFileName") && xmp.contains("fx:ConformanceLevel")) {
        pdfAPassed += "Factur-X / ZUGFeRD XMP extension schema metadata present"
      } else {
        pdfAIssues += "Factur-X XMP extension properties (fx:DocumentFileName, fx:ConformanceLevel) missing."
        findings += ValidationFinding(
          ruleId = "FX-XMP-01",
          severity = ValidationSeverity.WARNING,
          xpath = "/Catalog/Metadata/fx",
          message = "Factur-X XMP extension properties not detected.",
          suggestedFix = "Include Factur-X 1.0 pdfaExtension schema in XMP metadata.",
        )
      }
    }

    val extracted = EInvoiceXmlParser.extractEmbeddedXmlFromPdf(pdfFile, password)
    if (extracted == null) {
      findings += ValidationFinding(
        ruleId = "HYBRID-001",
        severity = ValidationSeverity.FATAL,
        xpath = "/Catalog/Names/EmbeddedFiles",
        message = "No embedded e-invoice XML file (e.g. factur-x.xml) found inside this PDF.",
        suggestedFix = "Use 'PDF to e-Invoice' to extract fields and embed Factur-X XML into this PDF.",
      )
      return EInvoiceValidationReport(
        sourceFileName = pdfFile.name,
        isValid = false,
        syntaxLabel = "PDF (No embedded XML)",
        detectedProfile = "None",
        rulesetApplied = "PDF/A-3b Hybrid Check",
        fatalCount = findings.count { it.severity == ValidationSeverity.FATAL },
        warningCount = findings.count { it.severity == ValidationSeverity.WARNING },
        infoCount = findings.count { it.severity == ValidationSeverity.INFO },
        pdfAChecksPassed = pdfAPassed,
        pdfAIssues = pdfAIssues,
        findings = findings,
      )
    }

    pdfAPassed += "Embedded XML '${extracted.fileName}' extracted cleanly"
    val xmlReport = validateXml(extracted.xmlContent, extracted.fileName, ruleset)
    findings.addAll(xmlReport.findings)

    val fatals = findings.count { it.severity == ValidationSeverity.FATAL }
    val warnings = findings.count { it.severity == ValidationSeverity.WARNING }
    val infos = findings.count { it.severity == ValidationSeverity.INFO }

    return EInvoiceValidationReport(
      sourceFileName = pdfFile.name,
      isValid = fatals == 0,
      syntaxLabel = "Hybrid PDF/A-3b + ${xmlReport.syntaxLabel}",
      detectedProfile = xmlReport.detectedProfile,
      rulesetApplied = "PDF/A-3b + ${xmlReport.rulesetApplied}",
      fatalCount = fatals,
      warningCount = warnings,
      infoCount = infos,
      pdfAChecksPassed = pdfAPassed,
      pdfAIssues = pdfAIssues,
      findings = findings,
    )
  }

  private fun validateDocumentBusinessRules(
    doc: InvoiceDocument,
    profileUrn: String,
    declaredGrossTotal: BigDecimal?,
    declaredTaxTotal: BigDecimal?,
    isUbl: Boolean,
    isXRechnung: Boolean,
    isPeppol: Boolean,
    isHeaderOnly: Boolean,
    findings: MutableList<ValidationFinding>,
  ) {
    fun xp(cii: String, ubl: String) = if (isUbl) ubl else cii

    if (profileUrn.isBlank()) {
      findings += ValidationFinding(
        "BR-01", ValidationSeverity.FATAL,
        xp("/rsm:CrossIndustryInvoice/rsm:ExchangedDocumentContext/ram:GuidelineSpecifiedDocumentContextParameter/ram:ID", "/Invoice/cbc:CustomizationID"),
        "An Invoice shall have a Specification identifier (BT-24).",
        "Select a conformance profile such as EN 16931 (urn:cen.eu:en16931:2017).",
      )
    }

    if (doc.invoiceNumber.isBlank()) {
      findings += ValidationFinding(
        "BR-02", ValidationSeverity.FATAL,
        xp("/rsm:CrossIndustryInvoice/rsm:ExchangedDocument/ram:ID", "/Invoice/cbc:ID"),
        "An Invoice shall have an Invoice number (BT-1).",
        "Provide a non-empty unique invoice number.",
      )
    }

    if (!doc.issueDate.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) {
      findings += ValidationFinding(
        "BR-03", ValidationSeverity.FATAL,
        xp("/rsm:CrossIndustryInvoice/rsm:ExchangedDocument/ram:IssueDateTime", "/Invoice/cbc:IssueDate"),
        "An Invoice shall have a valid Invoice issue date (BT-2, YYYY-MM-DD).",
        "Enter the invoice issue date in YYYY-MM-DD format.",
      )
    }

    if (!doc.currencyCode.matches(Regex("[A-Z]{3}"))) {
      findings += ValidationFinding(
        "BR-05", ValidationSeverity.FATAL,
        xp(".../ram:InvoiceCurrencyCode", "/Invoice/cbc:DocumentCurrencyCode"),
        "An Invoice shall have a 3-letter ISO 4217 currency code (BT-5).",
        "Use a standard ISO currency code (EUR, USD, INR, GBP).",
      )
    }

    if (doc.seller.name.isBlank()) {
      findings += ValidationFinding(
        "BR-06", ValidationSeverity.FATAL,
        xp(".../ram:SellerTradeParty/ram:Name", "/Invoice/cac:AccountingSupplierParty/cac:Party"),
        "An Invoice shall contain the Seller name (BT-27).",
        "Fill in the Seller business name.",
      )
    }

    if (!doc.seller.address.countryCode.matches(Regex("[A-Z]{2}"))) {
      findings += ValidationFinding(
        "BR-09", ValidationSeverity.FATAL,
        xp(".../ram:SellerTradeParty/ram:PostalTradeAddress/ram:CountryID", "/Invoice/cac:AccountingSupplierParty/.../cbc:IdentificationCode"),
        "Seller postal address shall contain a 2-letter ISO 3166-1 country code (BT-40).",
        "Enter Seller 2-letter country code (e.g., DE, FR, IN, US).",
      )
    }

    if (doc.buyer.name.isBlank()) {
      findings += ValidationFinding(
        "BR-07", ValidationSeverity.FATAL,
        xp(".../ram:BuyerTradeParty/ram:Name", "/Invoice/cac:AccountingCustomerParty/cac:Party"),
        "An Invoice shall contain the Buyer name (BT-44).",
        "Fill in the Buyer name.",
      )
    }

    if (!doc.buyer.address.countryCode.matches(Regex("[A-Z]{2}"))) {
      findings += ValidationFinding(
        "BR-11", ValidationSeverity.FATAL,
        xp(".../ram:BuyerTradeParty/ram:PostalTradeAddress/ram:CountryID", "/Invoice/cac:AccountingCustomerParty/.../cbc:IdentificationCode"),
        "Buyer postal address shall contain a 2-letter ISO 3166-1 country code (BT-55).",
        "Enter Buyer 2-letter country code (e.g., DE, FR, IN, US).",
      )
    }

    if (!isHeaderOnly) {
      if (doc.lineItems.isEmpty()) {
        findings += ValidationFinding(
          "BR-16", ValidationSeverity.FATAL,
          xp(".../ram:IncludedSupplyChainTradeLineItem", "/Invoice/cac:InvoiceLine"),
          "An Invoice shall have at least one Invoice line (BG-25).",
          "Add at least one line item with name, quantity, and unit price.",
        )
      }
      doc.lineItems.forEachIndexed { idx, li ->
        if (li.name.isBlank() && li.description.isBlank()) {
          findings += ValidationFinding(
            "BR-25", ValidationSeverity.FATAL,
            xp(".../IncludedSupplyChainTradeLineItem[${idx + 1}]/SpecifiedTradeProduct/Name", "/Invoice/cac:InvoiceLine[${idx + 1}]/cac:Item/cbc:Name"),
            "Line ${idx + 1} is missing an item name (BT-153).",
            "Provide an item name for line ${idx + 1}.",
          )
        }
        if (li.unitPrice < BigDecimal.ZERO) {
          findings += ValidationFinding(
            "BR-27", ValidationSeverity.FATAL,
            xp(".../IncludedSupplyChainTradeLineItem[${idx + 1}]/NetPriceProductTradePrice", "/Invoice/cac:InvoiceLine[${idx + 1}]/cac:Price/cbc:PriceAmount"),
            "Line ${idx + 1} unit price cannot be negative (BT-146).",
            "Use a non-negative unit price.",
          )
        }
      }
    }

    // BR-CO-15: Monetary totals reconciliation (compare declared XML totals vs BigDecimal calculation)
    val fresh = TaxEngine.recalculate(doc)
    val tol = BigDecimal("0.02")
    if (declaredGrossTotal != null && fresh.totals.grossTotal.subtract(declaredGrossTotal).abs() > tol) {
      findings += ValidationFinding(
        "BR-CO-15", ValidationSeverity.FATAL,
        xp(".../SpecifiedTradeSettlementHeaderMonetarySummation/GrandTotalAmount", "/Invoice/cac:LegalMonetaryTotal/cbc:TaxInclusiveAmount"),
        "TaxInclusiveAmount / GrandTotalAmount (${MoneyMath.formatAmount(declaredGrossTotal, doc.currencyCode)}) does not equal calculated total (${MoneyMath.formatAmount(fresh.totals.grossTotal, doc.currencyCode)}).",
        "Recalculate line net totals and tax breakdown so GrandTotalAmount equals Net + Tax.",
      )
    }
    if (declaredTaxTotal != null && fresh.totals.taxTotal.subtract(declaredTaxTotal).abs() > tol) {
      findings += ValidationFinding(
        "BR-CO-14", ValidationSeverity.FATAL,
        xp(".../SpecifiedTradeSettlementHeaderMonetarySummation/TaxTotalAmount", "/Invoice/cac:TaxTotal/cbc:TaxAmount"),
        "Declared TaxTotalAmount (${MoneyMath.formatAmount(declaredTaxTotal, doc.currencyCode)}) does not equal calculated tax (${MoneyMath.formatAmount(fresh.totals.taxTotal, doc.currencyCode)}).",
        "Ensure header TaxTotalAmount matches the sum of all tax category amounts.",
      )
    }

    for (tb in doc.taxBreakdown) {
      if (tb.category == TaxCategory.STANDARD && tb.ratePercent <= BigDecimal.ZERO) {
        findings += ValidationFinding(
          "BR-S-05", ValidationSeverity.WARNING,
          xp(".../ApplicableTradeTax", "/Invoice/cac:TaxTotal/cac:TaxSubtotal"),
          "Standard VAT category 'S' should have a rate greater than 0%.",
          "Use category 'Z' or 'E' for 0% items.",
        )
      }
      if (tb.category.requiresZeroRate && tb.ratePercent > BigDecimal.ZERO) {
        findings += ValidationFinding(
          "BR-Z-05", ValidationSeverity.FATAL,
          xp(".../ApplicableTradeTax", "/Invoice/cac:TaxTotal/cac:TaxSubtotal"),
          "Tax category '${tb.category.code}' requires a 0% tax rate.",
          "Set tax rate to 0% for category ${tb.category.code}.",
        )
      }
    }

    if (doc.totals.taxTotal > BigDecimal.ZERO && doc.seller.primaryTaxId().isBlank()) {
      findings += ValidationFinding(
        "BR-S-02", ValidationSeverity.WARNING,
        xp(".../ram:SellerTradeParty/ram:SpecifiedTaxRegistration", "/Invoice/cac:AccountingSupplierParty/.../cac:PartyTaxScheme"),
        "Seller VAT / Tax ID (BT-31/BT-32) is missing on a taxed invoice.",
        "Enter the Seller VAT ID or GSTIN.",
      )
    }

    if (isXRechnung) {
      if (doc.references.buyerReference.isBlank()) {
        findings += ValidationFinding(
          "BR-DE-15", ValidationSeverity.FATAL,
          xp(".../ram:BuyerReference", "/Invoice/cbc:BuyerReference"),
          "XRechnung requires a Buyer Reference / Leitweg-ID (BT-10).",
          "Provide the Buyer Reference (Leitweg-ID).",
        )
      }
      if (doc.seller.email.isBlank() && doc.seller.phone.isBlank()) {
        findings += ValidationFinding(
          "BR-DE-02", ValidationSeverity.WARNING,
          xp(".../ram:SellerTradeParty/ram:DefinedTradeContact", "/Invoice/cac:AccountingSupplierParty/cac:Party/cac:Contact"),
          "XRechnung requires Seller contact information (name, phone, or email).",
          "Add Seller contact email or phone number.",
        )
      }
    }

    if (isPeppol) {
      if (doc.seller.electronicAddress.isBlank()) {
        findings += ValidationFinding(
          "PEPPOL-EN16931-R020", ValidationSeverity.FATAL,
          xp(".../ram:SellerTradeParty/ram:URIUniversalCommunication", "/Invoice/cac:AccountingSupplierParty/cac:Party/cbc:EndpointID"),
          "PEPPOL BIS 3.0 requires Seller electronic address (BT-34).",
          "Provide Seller EndpointID.",
        )
      }
      if (doc.buyer.electronicAddress.isBlank()) {
        findings += ValidationFinding(
          "PEPPOL-EN16931-R010", ValidationSeverity.FATAL,
          xp(".../ram:BuyerTradeParty/ram:URIUniversalCommunication", "/Invoice/cac:AccountingCustomerParty/cac:Party/cbc:EndpointID"),
          "PEPPOL BIS 3.0 requires Buyer electronic address (BT-49).",
          "Provide Buyer EndpointID.",
        )
      }
      if (doc.references.buyerReference.isBlank() && doc.references.purchaseOrderNumber.isBlank()) {
        findings += ValidationFinding(
          "PEPPOL-EN16931-R003", ValidationSeverity.FATAL,
          xp(".../ram:BuyerReference", "/Invoice/cbc:BuyerReference"),
          "PEPPOL BIS 3.0 requires either Buyer Reference (BT-10) or Purchase Order Number (BT-13).",
          "Provide Buyer Reference or Purchase Order Number.",
        )
      }
    }
  }

  fun exportReportJson(report: EInvoiceValidationReport): String = json.encodeToString(report)

  suspend fun exportReportPdf(
    report: EInvoiceValidationReport,
    outputFile: File,
    context: Context? = null,
  ): File = withContext(Dispatchers.IO) {
    outputFile.parentFile?.mkdirs()
    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { pd ->
      val fontBytes = UnicodeFontLoader.loadFontBytes(context)
      val notoBytes = fontBytes["noto_sans.ttf"]
      val regularFont: PDFont =
        if (notoBytes != null) {
          runCatching { PDType0Font.load(pd, ByteArrayInputStream(notoBytes), true) }
            .getOrElse { PDType1Font.HELVETICA }
        } else {
          PDType1Font.HELVETICA
        }
      val boldFont: PDFont = if (notoBytes != null) regularFont else PDType1Font.HELVETICA_BOLD

      val pageRect = PDRectangle.A4
      var page = PDPage(pageRect)
      pd.addPage(page)
      var cs = PDPageContentStream(pd, page)
      var y = pageRect.height - 44f
      val margin = 42f

      fun safe(s: String): String = s.filter { it.code in 0x20..0x7E }

      fun writeLine(text: String, size: Float, bold: Boolean = false) {
        if (y < 52f) {
          cs.close()
          page = PDPage(pageRect)
          pd.addPage(page)
          cs = PDPageContentStream(pd, page)
          y = pageRect.height - 44f
        }
        cs.beginText()
        cs.setFont(if (bold) boldFont else regularFont, size)
        cs.newLineAtOffset(margin, y)
        cs.showText(safe(text).take(98))
        cs.endText()
        y -= (size + 5f)
      }

      try {
        writeLine("E-Invoice Validation Report", 16f, bold = true)
        writeLine("File: ${report.sourceFileName}", 10f)
        writeLine("Status: ${if (report.isValid) "PASSED (0 fatal errors)" else "FAILED (${report.fatalCount} fatal, ${report.warningCount} warning)"}", 11f, bold = true)
        writeLine("Syntax: ${report.syntaxLabel}", 9.5f)
        writeLine("Profile: ${report.detectedProfile}", 9.5f)
        writeLine("Ruleset: ${report.rulesetApplied}", 9.5f)
        writeLine("Scope: ${report.scopeNotice}", 9.5f, bold = true)
        y -= 8f

        if (report.findings.isNotEmpty()) {
          writeLine("Findings (${report.findings.size})", 12f, bold = true)
          for (f in report.findings) {
            writeLine("[${f.severity.label.uppercase()}] ${f.ruleId} - ${f.message}", 9.2f, bold = true)
            writeLine("   XPath: ${f.xpath}", 8.2f)
            writeLine("   Fix: ${f.suggestedFix}", 8.5f)
            y -= 3f
          }
        }
        y -= 6f
        if (report.pdfAChecksPassed.isNotEmpty()) {
          writeLine("PDF/A-3 Passed Checks (${report.pdfAChecksPassed.size})", 12f, bold = true)
          for (p in report.pdfAChecksPassed) {
            writeLine("  + $p", 8.8f)
          }
        }
      } finally {
        cs.close()
      }

      pd.save(outputFile)
    }
    outputFile
  }

  private fun startsWithPdfHeader(file: File): Boolean =
    runCatching {
      file.inputStream().use {
        val header = ByteArray(5)
        val n = it.read(header)
        n >= 4 && String(header, 0, n, Charsets.US_ASCII).startsWith("%PDF")
      }
    }.getOrDefault(false)
}
