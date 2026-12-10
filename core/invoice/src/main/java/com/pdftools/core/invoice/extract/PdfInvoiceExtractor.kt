package com.pdftools.core.invoice.extract

import com.pdftools.core.convert.analysis.PageContentType
import com.pdftools.core.convert.analysis.PdfContentAnalyzer
import com.pdftools.core.convert.analysis.ScannedPageDetector
import com.pdftools.core.convert.frompdf.PageRenderSpec
import com.pdftools.core.convert.frompdf.PdfPageRasterizer
import com.pdftools.core.invoice.engine.IndiaGstHelper
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.model.BankDetails
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceStatus
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.PartyInfo
import com.pdftools.core.invoice.model.PaymentDetails
import com.pdftools.core.invoice.model.PostalAddress
import com.pdftools.core.invoice.model.TaxCategory
import com.pdftools.core.invoice.model.TaxRegime
import com.pdftools.core.ocr.OcrEngine
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton

enum class FieldConfidence(val label: String) {
  HIGH("High"),
  MEDIUM("Medium"),
  LOW("Low"),
  MISSING("Missing"),
}

data class ExtractedFieldConfidence(
  val key: String,
  val label: String,
  val confidence: FieldConfidence,
)

data class PdfInvoiceExtractionResult(
  val draftDocument: InvoiceDocument,
  val fieldConfidences: List<ExtractedFieldConfidence>,
  val usedOcr: Boolean,
  val scannedPageCount: Int,
  val totalPageCount: Int,
  val missingRequiredCount: Int,
  val rawExtractedText: String,
  val warnings: List<String>,
)

/**
 * Rule-based on-device PDF invoice extractor (Tool 4 — PDF to E-Invoice):
 * 1. Inspects each page using [PdfContentAnalyzer] & [ScannedPageDetector]
 * 2. Runs OCR ([OcrEngine]) on scanned or broken-ToUnicode pages
 * 3. Extracts invoice number, dates, currency, seller/buyer names & VAT/GSTIN, IBAN/IFSC/UPI,
 *    totals, and line items with explicit [FieldConfidence] tags
 * 4. Never silently guesses unreadable fields — leaves them blank and flags [FieldConfidence.MISSING]
 */
@Singleton
class PdfInvoiceExtractor @Inject constructor() {

  suspend fun extractFromPdf(
    pdfFile: File,
    password: String? = null,
    ocrEngine: OcrEngine? = null,
    rasterizerOverride: PdfPageRasterizer? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): PdfInvoiceExtractionResult = withContext(Dispatchers.IO) {
    onProgress(0.05f, "Opening PDF invoice…")
    val rasterizer = rasterizerOverride ?: PdfPageRasterizer()

    val pd = if (!password.isNullOrEmpty()) {
      PDDocument.load(pdfFile, password, MemoryUsageSetting.setupTempFileOnly())
    } else {
      PDDocument.load(pdfFile, MemoryUsageSetting.setupTempFileOnly())
    }

    val textBuilder = StringBuilder()
    var usedOcr = false
    var scannedPages = 0
    val notes = mutableListOf<String>()
    val totalPages: Int

    pd.use { doc ->
      totalPages = doc.numberOfPages
      val limit = totalPages.coerceAtMost(20)
      if (totalPages > limit) {
        notes += "Scanned first $limit of $totalPages pages for invoice header and line items."
      }

      for (idx in 0 until limit) {
        if (isCancelled()) throw CancellationException("Cancelled")
        onProgress(0.10f + 0.65f * ((idx + 1).toFloat() / limit.coerceAtLeast(1)), "Analyzing page ${idx + 1} of $limit…")
        val analysis = PdfContentAnalyzer.analyzePage(doc, idx, extractImages = true)
        val classification = ScannedPageDetector.classify(analysis, ocrEnabled = true)

        if (classification.contentType == PageContentType.SCANNED || classification.shouldRunOcr) {
          scannedPages++
          if (ocrEngine != null) {
            onProgress(0.10f + 0.65f * ((idx + 1).toFloat() / limit.coerceAtLeast(1)), "Running OCR on scanned page ${idx + 1}…")
            val rendered = rasterizer.renderPage(
              renderablePdfFile = pdfFile,
              pageIndex0 = idx,
              pageWidthPt = analysis.widthPt,
              pageHeightPt = analysis.heightPt,
              spec = PageRenderSpec(dpi = 200, format = "png"),
              analysisHint = analysis,
            )
            val ocrResult = runCatching {
              ocrEngine.recognizePage(idx, rendered.encodedBytes, "eng")
            }.getOrNull()
            if (ocrResult != null && ocrResult.fullText.isNotBlank()) {
              usedOcr = true
              textBuilder.appendLine(ocrResult.fullText)
            } else {
              notes += "Page ${idx + 1} appears scanned and OCR produced no readable text."
            }
          } else {
            notes += "Page ${idx + 1} appears scanned and no OCR engine was supplied."
          }
        } else {
          textBuilder.appendLine(analysis.rawText)
        }
      }
    }

    onProgress(0.82f, "Extracting invoice fields and confidence scores…")
    val rawText = textBuilder.toString().trim()
    val result = parseFieldsFromText(
      rawText = rawText,
      usedOcr = usedOcr,
      scannedPages = scannedPages,
      totalPages = totalPages,
      notes = notes,
    )
    onProgress(1f, "Extraction complete")
    result
  }

  fun parseFieldsFromText(
    rawText: String,
    usedOcr: Boolean = false,
    scannedPages: Int = 0,
    totalPages: Int = 1,
    notes: List<String> = emptyList(),
  ): PdfInvoiceExtractionResult {
    val confList = mutableListOf<ExtractedFieldConfidence>()
    val lines = rawText.lines().map { it.trim() }.filter { it.isNotBlank() }

    val invNum = extractFirstGroup(
      rawText,
      listOf(
        Regex("""(?i)(?:invoice\s*(?:no\.?|number|#)|rechnungsnummer|facture\s*n[°o.]?|bill\s*no\.?)\s*[:#\-]?\s*([A-Z0-9][A-Z0-9\-/._]{2,30})"""),
        Regex("""(?i)\b((?:INV|GST|CN|PRO|RE|FAC|SCAN)[-/_]\d{2,4}[-/_]\d{2,6})\b"""),
      ),
    )
    confList += ExtractedFieldConfidence(
      "invoiceNumber", "Invoice Number",
      when {
        invNum.isBlank() -> FieldConfidence.MISSING
        usedOcr -> FieldConfidence.MEDIUM
        else -> FieldConfidence.HIGH
      },
    )

    val issueDate = normalizeFoundDate(
      extractFirstGroup(
        rawText,
        listOf(
          Regex("""(?i)(?:issue\s*date|invoice\s*date|rechnungsdatum|date\s*d['’]?[ée]mission|dated?)\s*[:\-]?\s*(\d{4}[-/.]\d{2}[-/.]\d{2}|\d{2}[-/.]\d{2}[-/.]\d{4})"""),
        ),
      )
    )
    confList += ExtractedFieldConfidence(
      "issueDate", "Issue Date",
      if (issueDate.isNotBlank()) (if (usedOcr) FieldConfidence.MEDIUM else FieldConfidence.HIGH) else FieldConfidence.MISSING,
    )

    val dueDate = normalizeFoundDate(
      extractFirstGroup(
        rawText,
        listOf(
          Regex("""(?i)(?:due\s*date|payment\s*due|f[äa]lligkeitsdatum|[ée]ch[ée]ance)\s*[:\-]?\s*(\d{4}[-/.]\d{2}[-/.]\d{2}|\d{2}[-/.]\d{2}[-/.]\d{4})"""),
        ),
      )
    )
    confList += ExtractedFieldConfidence(
      "dueDate", "Due Date",
      if (dueDate.isNotBlank()) (if (usedOcr) FieldConfidence.MEDIUM else FieldConfidence.HIGH) else FieldConfidence.MISSING,
    )

    val currency = detectCurrency(rawText)
    confList += ExtractedFieldConfidence(
      "currencyCode", "Currency",
      if (currency.isNotBlank()) FieldConfidence.HIGH else FieldConfidence.MISSING,
    )

    val gstins = Regex("""\b([0-9]{2}[A-Z]{5}[0-9]{4}[A-Z][1-9A-Z]Z[0-9A-Z])\b""").findAll(rawText.uppercase())
      .map { it.groupValues[1] }.distinct().toList()
    val euVats = Regex("""\b((?:DE|FR|NL|BE|AT|ES|IT|PL|SE|DK|FI|IE|PT|CZ|LU|GB|CH)[A-Z0-9]{7,12})\b""").findAll(rawText.uppercase())
      .map { it.groupValues[1] }.distinct().toList()

    val sellerGstin = gstins.getOrNull(0).orEmpty()
    val buyerGstin = gstins.getOrNull(1).orEmpty()
    val sellerVat = euVats.getOrNull(0).orEmpty()
    val buyerVat = euVats.getOrNull(1).orEmpty()
    confList += ExtractedFieldConfidence(
      "sellerTaxId", "Seller VAT / GSTIN",
      if (sellerGstin.isNotBlank() || sellerVat.isNotBlank()) FieldConfidence.HIGH else FieldConfidence.MISSING,
    )

    val sellerName = extractPartyName(lines, listOf("from", "seller", "supplier", "vendor", "billed by"))
    confList += ExtractedFieldConfidence(
      "sellerName", "Seller Name",
      if (sellerName.isNotBlank()) (if (usedOcr) FieldConfidence.MEDIUM else FieldConfidence.HIGH) else FieldConfidence.MISSING,
    )

    val buyerName = extractPartyName(lines, listOf("bill to", "billed to", "buyer", "customer", "recipient", "invoice to"))
    confList += ExtractedFieldConfidence(
      "buyerName", "Buyer Name",
      if (buyerName.isNotBlank()) (if (usedOcr) FieldConfidence.MEDIUM else FieldConfidence.HIGH) else FieldConfidence.MISSING,
    )

    val iban = Regex("""\b([A-Z]{2}\d{2}(?:\s?[A-Z0-9]{4}){3,7})\b""").find(rawText.uppercase())?.groupValues?.get(1)?.replace(" ", "").orEmpty()
    val ifsc = Regex("""\b([A-Z]{4}0[A-Z0-9]{6})\b""").find(rawText.uppercase())?.groupValues?.get(1).orEmpty()
    val upi = Regex("""(?i)(?:upi\s*(?:id)?\s*[:\-]?\s*)([a-z0-9._\-]{2,}@[a-z]{2,})""").find(rawText)?.groupValues?.get(1).orEmpty()
    confList += ExtractedFieldConfidence(
      "bankDetails", "Bank / IBAN / UPI",
      if (iban.isNotBlank() || ifsc.isNotBlank() || upi.isNotBlank()) FieldConfidence.HIGH else FieldConfidence.MISSING,
    )

    val subtotal = extractAmount(rawText, listOf("subtotal", "net total", "taxable amount", "nettobetrag", "total ht"))
    val taxTotal = extractAmount(rawText, listOf("total tax", "vat", "gst", "mwst", "ust", "tva", "tax"))
    val grandTotal = extractAmount(rawText, listOf("grand total", "total due", "amount due", "total amount", "gesamtbetrag", "total ttc", "total"))
    confList += ExtractedFieldConfidence(
      "grandTotal", "Grand Total",
      if (grandTotal != null) (if (usedOcr) FieldConfidence.MEDIUM else FieldConfidence.HIGH) else FieldConfidence.MISSING,
    )

    val extractedLines = extractLineItems(lines)
    val finalLines = when {
      extractedLines.isNotEmpty() -> {
        confList += ExtractedFieldConfidence("lineItems", "Line Items (${extractedLines.size})", if (usedOcr) FieldConfidence.LOW else FieldConfidence.MEDIUM)
        extractedLines
      }
      subtotal != null || grandTotal != null -> {
        val netAmt = subtotal ?: (if (grandTotal != null && taxTotal != null) grandTotal.subtract(taxTotal).coerceAtLeast(BigDecimal.ZERO) else grandTotal ?: BigDecimal.ZERO)
        val rate = if (netAmt > BigDecimal.ZERO && taxTotal != null && taxTotal > BigDecimal.ZERO) {
          taxTotal.multiply(BigDecimal("100")).divide(netAmt, 2, java.math.RoundingMode.HALF_UP)
        } else BigDecimal.ZERO
        confList += ExtractedFieldConfidence("lineItems", "Line Items (Summary)", FieldConfidence.LOW)
        listOf(
          InvoiceLineItem(
            lineNumber = 1,
            name = "Extracted Invoice Line (Review & edit)",
            quantity = BigDecimal.ONE,
            unitPrice = netAmt,
            taxCategory = if (rate > BigDecimal.ZERO) TaxCategory.STANDARD else TaxCategory.EXEMPT,
            taxRatePercent = rate,
          )
        )
      }
      else -> {
        confList += ExtractedFieldConfidence("lineItems", "Line Items", FieldConfidence.MISSING)
        emptyList()
      }
    }

    val isIndia = sellerGstin.isNotBlank() || buyerGstin.isNotBlank() || currency == "INR" || ifsc.isNotBlank() || upi.isNotBlank()
    val sellerState = if (sellerGstin.length >= 2) sellerGstin.substring(0, 2) else ""
    val buyerState = if (buyerGstin.length >= 2) buyerGstin.substring(0, 2) else ""
    val defaultCountry = if (isIndia) "IN" else if (sellerVat.length >= 2) sellerVat.substring(0, 2) else ""

    val doc = InvoiceDocument(
      type = if (rawText.contains("credit note", ignoreCase = true) || rawText.contains("gutschrift", ignoreCase = true)) {
        InvoiceType.CREDIT_NOTE
      } else InvoiceType.INVOICE,
      status = InvoiceStatus.DRAFT,
      invoiceNumber = invNum,
      issueDate = issueDate,
      dueDate = dueDate,
      currencyCode = currency.ifBlank { "EUR" },
      taxRegime = if (isIndia) TaxRegime.INDIA_GST else TaxRegime.STANDARD_VAT,
      seller = PartyInfo(
        name = sellerName,
        address = PostalAddress(
          stateCode = sellerState,
          stateOrRegion = IndiaGstHelper.STATE_CODES[sellerState].orEmpty(),
          countryCode = defaultCountry,
        ),
        vatId = sellerVat,
        gstin = sellerGstin,
        bankDetails = BankDetails(iban = iban, ifscCode = ifsc, upiId = upi),
      ),
      buyer = PartyInfo(
        name = buyerName,
        address = PostalAddress(
          stateCode = buyerState,
          stateOrRegion = IndiaGstHelper.STATE_CODES[buyerState].orEmpty(),
          countryCode = if (buyerVat.length >= 2) buyerVat.substring(0, 2) else defaultCountry,
        ),
        vatId = buyerVat,
        gstin = buyerGstin,
      ),
      lineItems = finalLines,
      payment = PaymentDetails(bankDetails = BankDetails(iban = iban, ifscCode = ifsc, upiId = upi)),
    )

    val recalculated = TaxEngine.recalculate(doc)
    val missingCount = confList.count { it.confidence == FieldConfidence.MISSING }
    val allNotes = buildList {
      addAll(notes)
      if (usedOcr) add("OCR was used on $scannedPages scanned page(s) — verify all extracted amounts and tax IDs.")
      val missingLabels = confList.filter { it.confidence == FieldConfidence.MISSING }.map { it.label }
      if (missingLabels.isNotEmpty()) {
        add("Unreadable fields left blank for manual entry: ${missingLabels.joinToString()}.")
      }
    }

    return PdfInvoiceExtractionResult(
      draftDocument = recalculated,
      fieldConfidences = confList,
      usedOcr = usedOcr,
      scannedPageCount = scannedPages,
      totalPageCount = totalPages,
      missingRequiredCount = missingCount,
      rawExtractedText = rawText,
      warnings = allNotes,
    )
  }

  private fun extractFirstGroup(text: String, patterns: List<Regex>): String {
    for (p in patterns) {
      val m = p.find(text)
      if (m != null && m.groupValues.size > 1) {
        val v = m.groupValues[1].trim()
        if (v.isNotEmpty()) return v
      }
    }
    return ""
  }

  private fun normalizeFoundDate(raw: String): String {
    if (raw.isBlank()) return ""
    val clean = raw.trim().replace('/', '-').replace('.', '-')
    if (Regex("""^\d{4}-\d{2}-\d{2}$""").matches(clean)) return clean
    val dmy = Regex("""^(\d{2})-(\d{2})-(\d{4})$""").matchEntire(clean)
    if (dmy != null) {
      val (d, m, y) = dmy.destructured
      return "$y-$m-$d"
    }
    return ""
  }

  private fun detectCurrency(text: String): String = when {
    Regex("""\bEUR\b""").containsMatchIn(text) || text.contains("€") -> "EUR"
    Regex("""\bINR\b""").containsMatchIn(text) || text.contains("₹") || Regex("""\bRs\.?\s*\d""").containsMatchIn(text) -> "INR"
    Regex("""\bUSD\b""").containsMatchIn(text) || text.contains("$") -> "USD"
    Regex("""\bGBP\b""").containsMatchIn(text) || text.contains("£") -> "GBP"
    Regex("""\bCHF\b""").containsMatchIn(text) -> "CHF"
    else -> ""
  }

  private fun extractPartyName(lines: List<String>, labels: List<String>): String {
    for (i in lines.indices) {
      val lower = lines[i].lowercase()
      for (label in labels) {
        if (lower == label || lower == "$label:") {
          return lines.getOrNull(i + 1).orEmpty()
        }
        if (lower.startsWith("$label:")) {
          val inline = lines[i].substringAfter(':').trim()
          if (inline.isNotBlank()) return inline
          return lines.getOrNull(i + 1).orEmpty()
        }
      }
    }
    return ""
  }

  private fun extractAmount(text: String, labels: List<String>): BigDecimal? {
    for (label in labels) {
      val rx = Regex("""(?im)\b${Regex.escape(label)}[^\d\n]{0,24}([0-9]{1,3}(?:[.,\s][0-9]{3})*(?:[.,][0-9]{2})|[0-9]+(?:[.,][0-9]{2}))""")
      val m = rx.find(text)
      if (m != null) {
        parseFlexibleDecimal(m.groupValues[1])?.let { return it }
      }
    }
    return null
  }

  private fun extractLineItems(lines: List<String>): List<InvoiceLineItem> {
    val out = mutableListOf<InvoiceLineItem>()
    val rowRegex = Regex("""^(?:\d+\s+)?([A-Za-z][^0-9\n]{2,55}?)\s+(\d+(?:[.,]\d+)?)\s+(?:hrs|pcs|unit|units|ea|kg|days)?\s*([0-9.,]+)\s+(?:(\d+(?:[.,]\d+)?)%\s+)?([0-9.,]+)$""")
    for (line in lines) {
      val lower = line.lowercase()
      if (lower.contains("subtotal") || lower.contains("total") || lower.contains("tax") || lower.contains("balance")) continue
      val m = rowRegex.matchEntire(line) ?: continue
      val name = m.groupValues[1].trim()
      val qty = parseFlexibleDecimal(m.groupValues[2]) ?: continue
      val rate = parseFlexibleDecimal(m.groupValues[3]) ?: continue
      val taxPct = parseFlexibleDecimal(m.groupValues[4]) ?: BigDecimal.ZERO
      if (qty > BigDecimal.ZERO && rate > BigDecimal.ZERO) {
        out += InvoiceLineItem(
          lineNumber = out.size + 1,
          name = name,
          quantity = qty,
          unitPrice = rate,
          taxCategory = if (taxPct > BigDecimal.ZERO) TaxCategory.STANDARD else TaxCategory.EXEMPT,
          taxRatePercent = taxPct,
        )
      }
    }
    return out
  }

  private fun parseFlexibleDecimal(raw: String): BigDecimal? {
    val cleaned = raw.trim().replace(" ", "")
    if (cleaned.isEmpty()) return null
    val normalized = when {
      cleaned.contains(',') && cleaned.contains('.') -> {
        if (cleaned.lastIndexOf(',') > cleaned.lastIndexOf('.')) cleaned.replace(".", "").replace(',', '.')
        else cleaned.replace(",", "")
      }
      cleaned.contains(',') && cleaned.substringAfterLast(',').length == 2 -> cleaned.replace(',', '.')
      else -> cleaned.replace(",", "")
    }
    return runCatching { BigDecimal(normalized) }.getOrNull()
  }
}
