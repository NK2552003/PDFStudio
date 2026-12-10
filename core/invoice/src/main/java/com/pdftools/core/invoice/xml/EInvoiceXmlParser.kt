package com.pdftools.core.invoice.xml

import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.model.BankDetails
import com.pdftools.core.invoice.model.DocumentAllowanceCharge
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceReferences
import com.pdftools.core.invoice.model.InvoiceStatus
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.PartyInfo
import com.pdftools.core.invoice.model.PaymentDetails
import com.pdftools.core.invoice.model.PaymentMeansCode
import com.pdftools.core.invoice.model.PostalAddress
import com.pdftools.core.invoice.model.TaxCategory
import com.pdftools.core.invoice.model.TaxRegime
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSObject
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import org.w3c.dom.Document
import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigDecimal
import java.math.RoundingMode
import javax.xml.parsers.DocumentBuilderFactory

enum class EInvoiceSyntax(val label: String) {
  CII("UN/CEFACT CII D16B (Factur-X / ZUGFeRD / XRechnung)"),
  UBL_INVOICE("OASIS UBL 2.1 Invoice (XRechnung / PEPPOL BIS 3.0)"),
  UBL_CREDIT_NOTE("OASIS UBL 2.1 CreditNote (XRechnung / PEPPOL BIS 3.0)"),
}

data class EInvoiceParseResult(
  val syntax: EInvoiceSyntax,
  val detectedProfile: String,
  val profileUrn: String,
  val document: InvoiceDocument,
  val rawXml: String,
  val sourceAttachmentName: String? = null,
  val declaredNetTotal: BigDecimal? = null,
  val declaredTaxTotal: BigDecimal? = null,
  val declaredGrossTotal: BigDecimal? = null,
  val unsupportedElements: List<String> = emptyList(),
  val warnings: List<String> = emptyList(),
)

data class ExtractedPdfXml(
  val fileName: String,
  val xmlContent: String,
  val foundInAfCatalog: Boolean,
)

/**
 * XXE-hardened on-device parser for:
 * - ZUGFeRD 2.x / Factur-X 1.0 / XRechnung CII D16B XML
 * - XRechnung UBL 2.1 & PEPPOL BIS Billing 3.0 (`Invoice` and `CreditNote`)
 * - Hybrid PDF/A-3 files (extracting embedded XML from `/AF` and `/Names/EmbeddedFiles`)
 */
object EInvoiceXmlParser {

  fun parseFromFile(file: File, password: String? = null): EInvoiceParseResult {
    val isPdf = file.extension.equals("pdf", ignoreCase = true) || startsWithPdfHeader(file)
    return if (isPdf) {
      val extracted = extractEmbeddedXmlFromPdf(file, password)
        ?: throw IllegalArgumentException("No embedded e-invoice XML (e.g. factur-x.xml) found in '${file.name}'.")
      parseXml(extracted.xmlContent, sourceAttachmentName = extracted.fileName)
    } else {
      parseXml(file.readText(Charsets.UTF_8), sourceAttachmentName = file.name)
    }
  }

  fun parseXml(xmlContent: String, sourceAttachmentName: String? = null): EInvoiceParseResult {
    val dom = parseDomSafe(xmlContent)
    val root = dom.documentElement ?: error("XML document has no root element.")
    val rootLocal = localNameOf(root)

    return when (rootLocal) {
      "CrossIndustryInvoice" -> parseCii(root, xmlContent, sourceAttachmentName)
      "Invoice" -> parseUbl(root, isCreditNote = false, rawXml = xmlContent, sourceAttachmentName = sourceAttachmentName)
      "CreditNote" -> parseUbl(root, isCreditNote = true, rawXml = xmlContent, sourceAttachmentName = sourceAttachmentName)
      else -> throw IllegalArgumentException("Unsupported XML root element <$rootLocal>. Expected CrossIndustryInvoice (CII) or Invoice/CreditNote (UBL 2.1).")
    }
  }

  fun extractEmbeddedXmlFromPdf(pdfFile: File, password: String? = null): ExtractedPdfXml? {
    val pd = if (!password.isNullOrEmpty()) {
      PDDocument.load(pdfFile, password, MemoryUsageSetting.setupTempFileOnly())
    } else {
      PDDocument.load(pdfFile, MemoryUsageSetting.setupTempFileOnly())
    }
    return pd.use { doc ->
      val afBase = doc.documentCatalog.cosObject.getDictionaryObject(COSName.getPDFName("AF"))
      if (afBase is COSArray) {
        for (i in 0 until afBase.size()) {
          val dict = deref(afBase.getObject(i)) as? COSDictionary ?: continue
          val spec = PDComplexFileSpecification(dict)
          val candidate = readXmlFromSpec(spec)
          if (candidate != null) {
            return@use ExtractedPdfXml(candidate.first, candidate.second, foundInAfCatalog = true)
          }
        }
      }

      val efTree = doc.documentCatalog.names?.embeddedFiles
      val namesMap = efTree?.names ?: emptyMap()
      val preferred = listOf("factur-x.xml", "zugferd-invoice.xml", "xrechnung.xml")
      for (pref in preferred) {
        val hit = namesMap.entries.firstOrNull { it.key.equals(pref, ignoreCase = true) }
        if (hit != null) {
          val candidate = readXmlFromSpec(hit.value)
          if (candidate != null) return@use ExtractedPdfXml(candidate.first, candidate.second, foundInAfCatalog = false)
        }
      }
      for ((_, spec) in namesMap) {
        val candidate = readXmlFromSpec(spec)
        if (candidate != null) return@use ExtractedPdfXml(candidate.first, candidate.second, foundInAfCatalog = false)
      }
      null
    }
  }

  private fun readXmlFromSpec(spec: PDComplexFileSpecification): Pair<String, String>? {
    val fileName = spec.filename.orEmpty().ifBlank { spec.file.orEmpty() }
    val ef = spec.embeddedFileUnicode ?: spec.embeddedFile ?: return null
    val mime = ef.subtype.orEmpty().lowercase()
    val looksXml = fileName.endsWith(".xml", ignoreCase = true) || mime.contains("xml")
    if (!looksXml) return null
    val bytes = ef.createInputStream().use { it.readBytes() }
    return fileName.ifBlank { "embedded-invoice.xml" } to String(bytes, Charsets.UTF_8)
  }

  private fun deref(base: COSBase?): COSBase? = if (base is COSObject) base.getObject() else base

  private fun detectProfileLabel(urn: String, syntax: EInvoiceSyntax): String {
    val lower = urn.lowercase()
    return when {
      lower.contains("peppol") -> "PEPPOL BIS Billing 3.0"
      lower.contains("xrechnung") -> "XRechnung"
      lower.contains("minimum") -> "Factur-X / ZUGFeRD MINIMUM"
      lower.contains("basicwl") -> "Factur-X / ZUGFeRD BASIC WL"
      lower.contains(":basic") -> "Factur-X / ZUGFeRD BASIC"
      lower.contains("extended") -> "Factur-X / ZUGFeRD EXTENDED"
      lower.contains("en16931") -> "Factur-X / ZUGFeRD EN 16931"
      syntax == EInvoiceSyntax.CII -> "UN/CEFACT CII D16B"
      else -> "UBL 2.1 Invoice"
    }
  }

  // ==================== CII D16B PARSER ====================

  private fun parseCii(root: Element, rawXml: String, sourceAttachmentName: String?): EInvoiceParseResult {
    val warnings = mutableListOf<String>()
    val unsupported = mutableListOf<String>()

    val ctx = firstChild(root, "ExchangedDocumentContext")
    val profileUrn = ctx?.let { firstChild(it, "GuidelineSpecifiedDocumentContextParameter") }
      ?.let { childText(it, "ID") }.orEmpty()

    val exDoc = firstChild(root, "ExchangedDocument")
    val invNumber = exDoc?.let { childText(it, "ID") }.orEmpty()
    val typeCode = exDoc?.let { childText(it, "TypeCode") }.orEmpty()
    val issueDateRaw = exDoc?.let { firstChild(it, "IssueDateTime") }?.let { childText(it, "DateTimeString") }.orEmpty()
    val notes = exDoc?.let { children(it, "IncludedNote") }?.mapNotNull { childText(it, "Content").takeIf(String::isNotBlank) }
      ?.joinToString("\n").orEmpty()

    val tx = firstChild(root, "SupplyChainTradeTransaction")
    val agreement = tx?.let { firstChild(it, "ApplicableHeaderTradeAgreement") }
    val delivery = tx?.let { firstChild(it, "ApplicableHeaderTradeDelivery") }
    val settlement = tx?.let { firstChild(it, "ApplicableHeaderTradeSettlement") }

    val seller = agreement?.let { firstChild(it, "SellerTradeParty") }?.let { parseCiiParty(it) } ?: PartyInfo()
    val buyer = agreement?.let { firstChild(it, "BuyerTradeParty") }?.let { parseCiiParty(it) } ?: PartyInfo()
    val buyerRef = agreement?.let { childText(it, "BuyerReference") }.orEmpty()
    val poNum = agreement?.let { firstChild(it, "BuyerOrderReferencedDocument") }?.let { childText(it, "IssuerAssignedID") }.orEmpty()
    val contractNum = agreement?.let { firstChild(it, "ContractReferencedDocument") }?.let { childText(it, "IssuerAssignedID") }.orEmpty()

    val deliveryDateRaw = delivery?.let { firstChild(it, "ActualDeliverySupplyChainEvent") }
      ?.let { firstChild(it, "OccurrenceDateTime") }
      ?.let { childText(it, "DateTimeString") }.orEmpty()

    val currency = settlement?.let { childText(it, "InvoiceCurrencyCode") }.orEmpty()
    val paymentRef = settlement?.let { childText(it, "PaymentReference") }.orEmpty()
    val payMeansEl = settlement?.let { firstChild(it, "SpecifiedTradeSettlementPaymentMeans") }
    val payMeansCode = payMeansEl?.let { childText(it, "TypeCode") }.orEmpty()
    val credAcct = payMeansEl?.let { firstChild(it, "PayeePartyCreditorFinancialAccount") }
    val credInst = payMeansEl?.let { firstChild(it, "PayeeSpecifiedCreditorFinancialInstitution") }
    val bank = BankDetails(
      accountHolder = credAcct?.let { childText(it, "AccountName") }.orEmpty(),
      iban = credAcct?.let { childText(it, "IBANID") }.orEmpty(),
      accountNumber = credAcct?.let { childText(it, "ProprietaryID") }.orEmpty(),
      bic = credInst?.let { childText(it, "BICID") }.orEmpty(),
    )

    val payTermsEl = settlement?.let { firstChild(it, "SpecifiedTradePaymentTerms") }
    val termsText = payTermsEl?.let { childText(it, "Description") }.orEmpty()
    val dueDateRaw = payTermsEl?.let { firstChild(it, "DueDateDateTime") }?.let { childText(it, "DateTimeString") }.orEmpty()
    val precedingInv = settlement?.let { firstChild(it, "InvoiceReferencedDocument") }?.let { childText(it, "IssuerAssignedID") }.orEmpty()

    val lineItems = tx?.let { children(it, "IncludedSupplyChainTradeLineItem") }.orEmpty().mapIndexed { idx, li ->
      val prod = firstChild(li, "SpecifiedTradeProduct")
      val lineAgr = firstChild(li, "SpecifiedLineTradeAgreement")
      val lineDel = firstChild(li, "SpecifiedLineTradeDelivery")
      val lineSet = firstChild(li, "SpecifiedLineTradeSettlement")
      val qtyEl = lineDel?.let { firstChild(it, "BilledQuantity") }
      val priceEl = lineAgr?.let { firstChild(it, "NetPriceProductTradePrice") }
      val taxEl = lineSet?.let { firstChild(it, "ApplicableTradeTax") }
      val hsn = prod?.let { firstChild(it, "DesignatedProductClassification") }?.let { childText(it, "ClassCode") }.orEmpty()

      InvoiceLineItem(
        lineNumber = idx + 1,
        name = prod?.let { childText(it, "Name") }.orEmpty(),
        description = prod?.let { childText(it, "Description") }.orEmpty(),
        sku = prod?.let { childText(it, "SellerAssignedID") }.orEmpty(),
        hsnSacCode = hsn,
        quantity = parseBigDecimal(qtyEl?.textContent, BigDecimal.ONE),
        unitCode = qtyEl?.getAttribute("unitCode").orEmpty().ifBlank { "C62" },
        unitLabel = mapUnitLabel(qtyEl?.getAttribute("unitCode").orEmpty()),
        unitPrice = parseBigDecimal(priceEl?.let { childText(it, "ChargeAmount") }, BigDecimal.ZERO),
        taxCategory = parseTaxCategory(taxEl?.let { childText(it, "CategoryCode") }.orEmpty()),
        taxRatePercent = parseBigDecimal(taxEl?.let { childText(it, "RateApplicablePercent") }, BigDecimal.ZERO),
      )
    }

    val allowancesCharges = settlement?.let { children(it, "SpecifiedTradeAllowanceCharge") }.orEmpty().map { ac ->
      val isCharge = firstChild(ac, "ChargeIndicator")?.let { childText(it, "Indicator") }.equals("true", ignoreCase = true)
      val catTax = firstChild(ac, "CategoryTradeTax")
      DocumentAllowanceCharge(
        isCharge = isCharge,
        reason = childText(ac, "Reason"),
        amount = parseBigDecimal(childText(ac, "ActualAmount"), BigDecimal.ZERO),
        taxCategory = parseTaxCategory(catTax?.let { childText(it, "CategoryCode") }.orEmpty()),
        taxRatePercent = parseBigDecimal(catTax?.let { childText(it, "RateApplicablePercent") }, BigDecimal.ZERO),
      )
    }

    val summation = settlement?.let { firstChild(it, "SpecifiedTradeSettlementHeaderMonetarySummation") }
    val declaredNet = summation?.let { parseBigDecimalOrNull(childText(it, "TaxBasisTotalAmount")) }
    val declaredTax = summation?.let { parseBigDecimalOrNull(childText(it, "TaxTotalAmount")) }
    val declaredGross = summation?.let { parseBigDecimalOrNull(childText(it, "GrandTotalAmount")) }
    val prepaid = parseBigDecimal(summation?.let { childText(it, "TotalPrepaidAmount") }, BigDecimal.ZERO)

    val effectiveLines = if (lineItems.isEmpty() && summation != null && declaredNet != null) {
      val taxVal = declaredTax ?: BigDecimal.ZERO
      val approxRate = if (declaredNet > BigDecimal.ZERO && taxVal > BigDecimal.ZERO) {
        taxVal.multiply(BigDecimal("100")).divide(declaredNet, 2, RoundingMode.HALF_UP)
      } else BigDecimal.ZERO
      warnings += "Header-only profile (${profileUrn.ifBlank { "MINIMUM/BASIC WL" }}): synthesized summary line from header totals."
      listOf(
        InvoiceLineItem(
          lineNumber = 1,
          name = "Invoice Summary (Header-only e-invoice)",
          quantity = BigDecimal.ONE,
          unitPrice = declaredNet,
          taxCategory = if (approxRate > BigDecimal.ZERO) TaxCategory.STANDARD else TaxCategory.EXEMPT,
          taxRatePercent = approxRate,
        )
      )
    } else lineItems

    if (agreement?.let { firstChild(it, "AdditionalReferencedDocument") } != null) {
      unsupported += "AdditionalReferencedDocument"
    }
    if (settlement?.let { firstChild(it, "ReceivableSpecifiedTradeAccountingAccount") } != null) {
      unsupported += "ReceivableSpecifiedTradeAccountingAccount"
    }

    val rawDoc = InvoiceDocument(
      type = mapTypeCode(typeCode),
      status = InvoiceStatus.ISSUED,
      invoiceNumber = invNumber,
      issueDate = normalizeDate(issueDateRaw),
      dueDate = normalizeDate(dueDateRaw),
      deliveryDate = normalizeDate(deliveryDateRaw),
      currencyCode = currency.ifBlank { "EUR" },
      taxRegime = if (currency.equals("INR", ignoreCase = true)) TaxRegime.INDIA_GST else TaxRegime.STANDARD_VAT,
      seller = seller.copy(bankDetails = bank),
      buyer = buyer,
      lineItems = effectiveLines,
      documentAllowancesCharges = allowancesCharges,
      paidAmount = prepaid,
      payment = PaymentDetails(
        paymentMeans = mapPaymentMeans(payMeansCode),
        paymentTermsText = termsText,
        paymentReference = paymentRef,
        bankDetails = bank,
      ),
      references = InvoiceReferences(
        buyerReference = buyerRef,
        purchaseOrderNumber = poNum,
        contractNumber = contractNum,
        precedingInvoiceNumber = precedingInv,
      ),
      notes = notes,
    )

    return EInvoiceParseResult(
      syntax = EInvoiceSyntax.CII,
      detectedProfile = detectProfileLabel(profileUrn, EInvoiceSyntax.CII),
      profileUrn = profileUrn,
      document = TaxEngine.recalculate(rawDoc),
      rawXml = rawXml,
      sourceAttachmentName = sourceAttachmentName,
      declaredNetTotal = declaredNet,
      declaredTaxTotal = declaredTax,
      declaredGrossTotal = declaredGross,
      unsupportedElements = unsupported,
      warnings = warnings,
    )
  }

  private fun parseCiiParty(el: Element): PartyInfo {
    val addr = firstChild(el, "PostalTradeAddress")
    val contact = firstChild(el, "DefinedTradeContact")
    val email = contact?.let { firstChild(it, "EmailURIUniversalCommunication") }?.let { childText(it, "URIID") }.orEmpty()
    val phone = contact?.let { firstChild(it, "TelephoneUniversalCommunication") }?.let { childText(it, "CompleteNumber") }.orEmpty()
    val elecEl = firstChild(el, "URIUniversalCommunication")?.let { firstChild(it, "URIID") }
    var vatId = ""
    var taxReg = ""
    for (tr in children(el, "SpecifiedTaxRegistration")) {
      val idEl = firstChild(tr, "ID") ?: continue
      val scheme = idEl.getAttribute("schemeID").uppercase()
      val v = idEl.textContent.trim()
      if (scheme == "VA" || vatId.isBlank()) vatId = v else taxReg = v
    }
    val legalId = firstChild(el, "SpecifiedLegalOrganization")?.let { childText(it, "ID") }.orEmpty()
    return PartyInfo(
      name = childText(el, "Name"),
      address = PostalAddress(
        street = addr?.let { childText(it, "LineOne") }.orEmpty(),
        additionalStreet = addr?.let { childText(it, "LineTwo") }.orEmpty(),
        city = addr?.let { childText(it, "CityName") }.orEmpty(),
        stateOrRegion = addr?.let { childText(it, "CountrySubDivisionName") }.orEmpty(),
        postalCode = addr?.let { childText(it, "PostcodeCode") }.orEmpty(),
        countryCode = addr?.let { childText(it, "CountryID") }.orEmpty(),
      ),
      vatId = vatId,
      taxRegistrationId = taxReg,
      legalRegistrationId = legalId,
      electronicAddress = elecEl?.textContent?.trim().orEmpty(),
      electronicAddressScheme = elecEl?.getAttribute("schemeID").orEmpty().ifBlank { "EM" },
      contactName = contact?.let { childText(it, "PersonName") }.orEmpty(),
      email = email,
      phone = phone,
    )
  }

  // ==================== UBL 2.1 PARSER ====================

  private fun parseUbl(root: Element, isCreditNote: Boolean, rawXml: String, sourceAttachmentName: String?): EInvoiceParseResult {
    val warnings = mutableListOf<String>()
    val unsupported = mutableListOf<String>()

    val profileUrn = childText(root, "CustomizationID")
    val invNumber = childText(root, "ID")
    val issueDate = normalizeDate(childText(root, "IssueDate"))
    val dueDate = normalizeDate(childText(root, "DueDate"))
    val typeCode = childText(root, if (isCreditNote) "CreditNoteTypeCode" else "InvoiceTypeCode")
    val currency = childText(root, "DocumentCurrencyCode")
    val buyerRef = childText(root, "BuyerReference")
    val poNum = firstChild(root, "OrderReference")?.let { childText(it, "ID") }.orEmpty()
    val contractNum = firstChild(root, "ContractDocumentReference")?.let { childText(it, "ID") }.orEmpty()
    val notes = children(root, "Note").mapNotNull { it.textContent?.trim()?.takeIf(String::isNotBlank) }.joinToString("\n")
    val deliveryDate = normalizeDate(firstChild(root, "Delivery")?.let { childText(it, "ActualDeliveryDate") }.orEmpty())

    val seller = firstChild(root, "AccountingSupplierParty")?.let { firstChild(it, "Party") }?.let { parseUblParty(it) } ?: PartyInfo()
    val buyer = firstChild(root, "AccountingCustomerParty")?.let { firstChild(it, "Party") }?.let { parseUblParty(it) } ?: PartyInfo()

    val payMeansEl = firstChild(root, "PaymentMeans")
    val payMeansCode = payMeansEl?.let { childText(it, "PaymentMeansCode") }.orEmpty()
    val payRef = payMeansEl?.let { childText(it, "PaymentID") }.orEmpty()
    val acctEl = payMeansEl?.let { firstChild(it, "PayeeFinancialAccount") }
    val bank = BankDetails(
      iban = acctEl?.let { childText(it, "ID") }.orEmpty(),
      accountHolder = acctEl?.let { childText(it, "Name") }.orEmpty(),
      bic = acctEl?.let { firstChild(it, "FinancialInstitutionBranch") }?.let { childText(it, "ID") }.orEmpty(),
    )
    val termsText = firstChild(root, "PaymentTerms")?.let { childText(it, "Note") }.orEmpty()
    val precedingInv = firstChild(root, "BillingReference")?.let { firstChild(it, "InvoiceDocumentReference") }?.let { childText(it, "ID") }.orEmpty()

    val lineTag = if (isCreditNote) "CreditNoteLine" else "InvoiceLine"
    val qtyTag = if (isCreditNote) "CreditedQuantity" else "InvoicedQuantity"
    val lineItems = children(root, lineTag).mapIndexed { idx, li ->
      val qtyEl = firstChild(li, qtyTag)
      val itemEl = firstChild(li, "Item")
      val priceEl = firstChild(li, "Price")
      val taxEl = itemEl?.let { firstChild(it, "ClassifiedTaxCategory") }
      InvoiceLineItem(
        lineNumber = idx + 1,
        name = itemEl?.let { childText(it, "Name") }.orEmpty(),
        description = itemEl?.let { childText(it, "Description") }.orEmpty(),
        sku = itemEl?.let { firstChild(it, "SellersItemIdentification") }?.let { childText(it, "ID") }.orEmpty(),
        quantity = parseBigDecimal(qtyEl?.textContent, BigDecimal.ONE),
        unitCode = qtyEl?.getAttribute("unitCode").orEmpty().ifBlank { "C62" },
        unitLabel = mapUnitLabel(qtyEl?.getAttribute("unitCode").orEmpty()),
        unitPrice = parseBigDecimal(priceEl?.let { childText(it, "PriceAmount") }, BigDecimal.ZERO),
        taxCategory = parseTaxCategory(taxEl?.let { childText(it, "ID") }.orEmpty()),
        taxRatePercent = parseBigDecimal(taxEl?.let { childText(it, "Percent") }, BigDecimal.ZERO),
      )
    }

    val allowancesCharges = children(root, "AllowanceCharge").map { ac ->
      val isCharge = childText(ac, "ChargeIndicator").equals("true", ignoreCase = true)
      val taxEl = firstChild(ac, "TaxCategory")
      DocumentAllowanceCharge(
        isCharge = isCharge,
        reason = childText(ac, "AllowanceChargeReason"),
        amount = parseBigDecimal(childText(ac, "Amount"), BigDecimal.ZERO),
        taxCategory = parseTaxCategory(taxEl?.let { childText(it, "ID") }.orEmpty()),
        taxRatePercent = parseBigDecimal(taxEl?.let { childText(it, "Percent") }, BigDecimal.ZERO),
      )
    }

    val taxTotalEl = firstChild(root, "TaxTotal")
    val declaredTax = taxTotalEl?.let { parseBigDecimalOrNull(childText(it, "TaxAmount")) }
    val monetary = firstChild(root, "LegalMonetaryTotal")
    val declaredNet = monetary?.let { parseBigDecimalOrNull(childText(it, "TaxExclusiveAmount")) }
    val declaredGross = monetary?.let { parseBigDecimalOrNull(childText(it, "TaxInclusiveAmount")) }
    val prepaid = parseBigDecimal(monetary?.let { childText(it, "PrepaidAmount") }, BigDecimal.ZERO)

    if (firstChild(root, "AdditionalDocumentReference") != null) unsupported += "AdditionalDocumentReference"
    if (firstChild(root, "TaxRepresentativeParty") != null) unsupported += "TaxRepresentativeParty"

    val syntax = if (isCreditNote) EInvoiceSyntax.UBL_CREDIT_NOTE else EInvoiceSyntax.UBL_INVOICE
    val rawDoc = InvoiceDocument(
      type = if (isCreditNote) InvoiceType.CREDIT_NOTE else mapTypeCode(typeCode),
      status = InvoiceStatus.ISSUED,
      invoiceNumber = invNumber,
      issueDate = issueDate,
      dueDate = dueDate,
      deliveryDate = deliveryDate,
      currencyCode = currency.ifBlank { "EUR" },
      taxRegime = if (currency.equals("INR", ignoreCase = true)) TaxRegime.INDIA_GST else TaxRegime.STANDARD_VAT,
      seller = seller.copy(bankDetails = bank),
      buyer = buyer,
      lineItems = lineItems,
      documentAllowancesCharges = allowancesCharges,
      paidAmount = prepaid,
      payment = PaymentDetails(
        paymentMeans = mapPaymentMeans(payMeansCode),
        paymentTermsText = termsText,
        paymentReference = payRef,
        bankDetails = bank,
      ),
      references = InvoiceReferences(
        buyerReference = buyerRef,
        purchaseOrderNumber = poNum,
        contractNumber = contractNum,
        precedingInvoiceNumber = precedingInv,
      ),
      notes = notes,
    )

    return EInvoiceParseResult(
      syntax = syntax,
      detectedProfile = detectProfileLabel(profileUrn, syntax),
      profileUrn = profileUrn,
      document = TaxEngine.recalculate(rawDoc),
      rawXml = rawXml,
      sourceAttachmentName = sourceAttachmentName,
      declaredNetTotal = declaredNet,
      declaredTaxTotal = declaredTax,
      declaredGrossTotal = declaredGross,
      unsupportedElements = unsupported,
      warnings = warnings,
    )
  }

  private fun parseUblParty(partyEl: Element): PartyInfo {
    val legal = firstChild(partyEl, "PartyLegalEntity")
    val partyName = firstChild(partyEl, "PartyName")?.let { childText(it, "Name") }.orEmpty()
    val addr = firstChild(partyEl, "PostalAddress")
    val taxSchemeEl = firstChild(partyEl, "PartyTaxScheme")
    val contact = firstChild(partyEl, "Contact")
    val endpointEl = firstChild(partyEl, "EndpointID")

    return PartyInfo(
      name = legal?.let { childText(it, "RegistrationName") }.orEmpty().ifBlank { partyName },
      tradingName = partyName,
      address = PostalAddress(
        street = addr?.let { childText(it, "StreetName") }.orEmpty(),
        additionalStreet = addr?.let { childText(it, "AdditionalStreetName") }.orEmpty(),
        city = addr?.let { childText(it, "CityName") }.orEmpty(),
        stateOrRegion = addr?.let { childText(it, "CountrySubentity") }.orEmpty(),
        postalCode = addr?.let { childText(it, "PostalZone") }.orEmpty(),
        countryCode = addr?.let { firstChild(it, "Country") }?.let { childText(it, "IdentificationCode") }.orEmpty(),
      ),
      vatId = taxSchemeEl?.let { childText(it, "CompanyID") }.orEmpty(),
      legalRegistrationId = legal?.let { childText(it, "CompanyID") }.orEmpty(),
      electronicAddress = endpointEl?.textContent?.trim().orEmpty(),
      electronicAddressScheme = endpointEl?.getAttribute("schemeID").orEmpty().ifBlank { "EM" },
      contactName = contact?.let { childText(it, "Name") }.orEmpty(),
      email = contact?.let { childText(it, "ElectronicMail") }.orEmpty(),
      phone = contact?.let { childText(it, "Telephone") }.orEmpty(),
    )
  }

  // ==================== SAFE DOM HELPERS ====================

  private fun parseDomSafe(xml: String): Document {
    val factory = DocumentBuilderFactory.newInstance().apply {
      isNamespaceAware = true
      isXIncludeAware = false
      isExpandEntityReferences = false
      runCatching { setFeature("http://apache.org/xml/features/disallow-doctype-decl", true) }
      runCatching { setFeature("http://xml.org/sax/features/external-general-entities", false) }
      runCatching { setFeature("http://xml.org/sax/features/external-parameter-entities", false) }
    }
    return factory.newDocumentBuilder().parse(ByteArrayInputStream(xml.trim().toByteArray(Charsets.UTF_8)))
  }

  private fun startsWithPdfHeader(file: File): Boolean =
    runCatching {
      file.inputStream().use {
        val header = ByteArray(5)
        val n = it.read(header)
        n >= 4 && String(header, 0, n, Charsets.US_ASCII).startsWith("%PDF")
      }
    }.getOrDefault(false)

  private fun localNameOf(node: Node): String =
    node.localName ?: node.nodeName.substringAfter(':')

  private fun children(parent: Element, localName: String): List<Element> {
    val out = mutableListOf<Element>()
    val list = parent.childNodes
    for (i in 0 until list.length) {
      val n = list.item(i)
      if (n is Element && localNameOf(n) == localName) out += n
    }
    return out
  }

  private fun firstChild(parent: Element, localName: String): Element? =
    children(parent, localName).firstOrNull()

  private fun childText(parent: Element, localName: String): String =
    firstChild(parent, localName)?.textContent?.trim().orEmpty()

  private fun parseBigDecimalOrNull(raw: String?): BigDecimal? {
    val clean = raw?.trim()?.replace(",", ".")?.takeIf { it.isNotEmpty() } ?: return null
    return runCatching { BigDecimal(clean) }.getOrNull()
  }

  private fun parseBigDecimal(raw: String?, fallback: BigDecimal): BigDecimal =
    parseBigDecimalOrNull(raw) ?: fallback

  private fun normalizeDate(raw: String): String {
    val trimmed = raw.trim()
    if (trimmed.matches(Regex("\\d{4}-\\d{2}-\\d{2}"))) return trimmed
    val digits = trimmed.filter { it.isDigit() }
    return if (digits.length >= 8) {
      "${digits.substring(0, 4)}-${digits.substring(4, 6)}-${digits.substring(6, 8)}"
    } else trimmed
  }

  private fun mapTypeCode(code: String): InvoiceType = when (code.trim()) {
    "381" -> InvoiceType.CREDIT_NOTE
    "325" -> InvoiceType.PROFORMA_INVOICE
    "310" -> InvoiceType.QUOTATION
    else -> InvoiceType.INVOICE
  }

  private fun parseTaxCategory(code: String): TaxCategory =
    TaxCategory.entries.firstOrNull { it.code.equals(code.trim(), ignoreCase = true) } ?: TaxCategory.STANDARD

  private fun mapPaymentMeans(code: String): PaymentMeansCode =
    PaymentMeansCode.entries.firstOrNull { it.unCefactCode == code.trim() } ?: PaymentMeansCode.SEPA_CREDIT_TRANSFER

  private fun mapUnitLabel(code: String): String = when (code.uppercase()) {
    "HUR" -> "hrs"
    "DAY" -> "days"
    "H87", "C62", "EA" -> "pcs"
    "KGM" -> "kg"
    "LTR" -> "L"
    else -> code.ifBlank { "pcs" }
  }
}
