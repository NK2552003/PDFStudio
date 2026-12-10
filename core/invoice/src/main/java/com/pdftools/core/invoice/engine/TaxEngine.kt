package com.pdftools.core.invoice.engine

import com.pdftools.core.invoice.model.DocumentAllowanceCharge
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceTotals
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.TaxBreakdownLine
import com.pdftools.core.invoice.model.TaxCategory
import com.pdftools.core.invoice.model.TaxRegime
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.URLEncoder

data class GstinValidationResult(
  val isValid: Boolean,
  val stateCode: String = "",
  val stateName: String = "",
  val pan: String = "",
  val errorMessage: String? = null,
)

class InvoiceConsistencyException(message: String) : IllegalStateException(message)

/**
 * Indian GSTIN format & official Mod-36 checksum validator + 38-state/UT registry + NPCI UPI URI builder.
 */
object IndiaGstHelper {

  private const val CHECKSUM_CHARS = "0123456789ABCDEFGHIJKLMNOPQRSTUVWXYZ"
  private val GSTIN_REGEX = Regex("^[0-9]{2}[A-Z]{5}[0-9]{4}[A-Z]{1}[1-9A-Z]{1}Z[0-9A-Z]{1}$")

  val STATE_CODES: Map<String, String> = linkedMapOf(
    "01" to "Jammu & Kashmir", "02" to "Himachal Pradesh", "03" to "Punjab", "04" to "Chandigarh",
    "05" to "Uttarakhand", "06" to "Haryana", "07" to "Delhi", "08" to "Rajasthan",
    "09" to "Uttar Pradesh", "10" to "Bihar", "11" to "Sikkim", "12" to "Arunachal Pradesh",
    "13" to "Nagaland", "14" to "Manipur", "15" to "Mizoram", "16" to "Tripura",
    "17" to "Meghalaya", "18" to "Assam", "19" to "West Bengal", "20" to "Jharkhand",
    "21" to "Odisha", "22" to "Chhattisgarh", "23" to "Madhya Pradesh", "24" to "Gujarat",
    "26" to "Dadra & Nagar Haveli and Daman & Diu", "27" to "Maharashtra", "29" to "Karnataka",
    "30" to "Goa", "31" to "Lakshadweep", "32" to "Kerala", "33" to "Tamil Nadu",
    "34" to "Puducherry", "35" to "Andaman & Nicobar Islands", "36" to "Telangana",
    "37" to "Andhra Pradesh", "38" to "Ladakh", "97" to "Other Territory", "99" to "Centre Jurisdiction",
  )

  fun computeChecksumChar(first14: String): Char {
    require(first14.length == 14) { "GSTIN prefix must be 14 characters" }
    val upper = first14.uppercase()
    var sum = 0
    for (i in 0 until 14) {
      val codePoint = CHECKSUM_CHARS.indexOf(upper[i])
      require(codePoint >= 0) { "Invalid GSTIN character: ${upper[i]}" }
      val factor = if (i % 2 == 0) 1 else 2
      val product = codePoint * factor
      sum += (product / 36) + (product % 36)
    }
    return CHECKSUM_CHARS[(36 - (sum % 36)) % 36]
  }

  fun validateGstin(raw: String): GstinValidationResult {
    val clean = raw.trim().uppercase()
    if (clean.length != 15) {
      return GstinValidationResult(false, errorMessage = "GSTIN must be exactly 15 characters (got ${clean.length}).")
    }
    if (!GSTIN_REGEX.matches(clean)) {
      return GstinValidationResult(false, errorMessage = "GSTIN format invalid (expected 2-digit state + 10-char PAN + entity + Z + checksum).")
    }
    val stateCode = clean.substring(0, 2)
    val stateName = STATE_CODES[stateCode]
      ?: return GstinValidationResult(false, stateCode = stateCode, errorMessage = "Unknown Indian GST state code '$stateCode'.")
    val expected = computeChecksumChar(clean.substring(0, 14))
    if (clean[14] != expected) {
      return GstinValidationResult(
        isValid = false,
        stateCode = stateCode,
        stateName = stateName,
        pan = clean.substring(2, 12),
        errorMessage = "GSTIN checksum mismatch: expected '$expected' but got '${clean[14]}'.",
      )
    }
    return GstinValidationResult(true, stateCode, stateName, clean.substring(2, 12))
  }

  fun buildUpiPaymentUri(
    upiId: String,
    payeeName: String,
    amount: BigDecimal,
    invoiceNumber: String,
  ): String {
    val cleanUpi = upiId.trim()
    val enc = { s: String -> URLEncoder.encode(s, "UTF-8").replace("+", "%20") }
    val amt = MoneyMath.round(amount.coerceAtLeast(BigDecimal.ZERO), "INR").toPlainString()
    return buildString {
      append("upi://pay?pa=").append(enc(cleanUpi))
      append("&pn=").append(enc(payeeName.ifBlank { "Merchant" }))
      if (amount > BigDecimal.ZERO) append("&am=").append(amt)
      append("&cu=INR")
      if (invoiceNumber.isNotBlank()) append("&tn=").append(enc("Invoice $invoiceNumber"))
    }
  }
}

/**
 * Pure-Kotlin BigDecimal tax engine supporting VAT (single/mixed rates, exempt, zero-rated,
 * reverse-charge), India GST (intra-state CGST+SGST & inter-state IGST), Bill of Supply,
 * document allowances/charges, and pre-export consistency assertions.
 */
object TaxEngine {

  private val HUNDRED = BigDecimal("100")
  private val TWO = BigDecimal("2")

  fun computeLineNet(item: InvoiceLineItem, currencyCode: String): BigDecimal {
    val gross = item.quantity.multiply(item.unitPrice)
    val pctDisc =
      if (item.discountPercent > BigDecimal.ZERO) {
        gross.multiply(item.discountPercent).divide(HUNDRED, 8, RoundingMode.HALF_UP)
      } else BigDecimal.ZERO
    val net = gross.subtract(pctDisc).subtract(item.discountAmount).coerceAtLeast(BigDecimal.ZERO)
    return MoneyMath.round(net, currencyCode)
  }

  fun resolveAllowanceChargeAmount(ac: DocumentAllowanceCharge, lineNetTotal: BigDecimal, currencyCode: String): BigDecimal {
    val raw =
      if (ac.isPercentage) {
        lineNetTotal.multiply(ac.amount).divide(HUNDRED, 8, RoundingMode.HALF_UP)
      } else ac.amount
    return MoneyMath.round(raw.coerceAtLeast(BigDecimal.ZERO), currencyCode)
  }

  fun recalculate(doc: InvoiceDocument): InvoiceDocument {
    val currency = doc.currencyCode.ifBlank { "EUR" }
    val zero = MoneyMath.round(BigDecimal.ZERO, currency)
    val noTax = doc.taxRegime == TaxRegime.NONE || doc.type == InvoiceType.BILL_OF_SUPPLY
    val isIndiaGst = doc.taxRegime == TaxRegime.INDIA_GST && !noTax

    val sellerState = doc.seller.resolvedIndiaStateCode()
    val buyerState = doc.buyer.resolvedIndiaStateCode()
      .ifBlank { doc.references.placeOfSupply.take(2).takeIf { it.length == 2 && it.all(Char::isDigit) }.orEmpty() }
    val isIntraState = isIndiaGst && sellerState.isNotEmpty() && buyerState.isNotEmpty() && sellerState == buyerState

    // Group taxable bases by (TaxCategory, effectiveRate)
    val buckets = linkedMapOf<Pair<TaxCategory, BigDecimal>, MutableList<Pair<BigDecimal, Pair<String, String>>>>()
    var lineNetSum = zero

    for (item in doc.lineItems) {
      val lineNet = computeLineNet(item, currency)
      lineNetSum = lineNetSum.add(lineNet)
      val effCat = if (noTax) TaxCategory.EXEMPT else item.taxCategory
      val effRate = if (noTax || effCat.requiresZeroRate) BigDecimal.ZERO else item.taxRatePercent.coerceAtLeast(BigDecimal.ZERO)
      val key = effCat to effRate.stripTrailingZeros()
      buckets.getOrPut(key) { mutableListOf() }.add(lineNet to (item.taxExemptionReasonCode to item.taxExemptionReason))
    }

    var docAllowanceTotal = zero
    var docChargeTotal = zero
    for (ac in doc.documentAllowancesCharges) {
      val amt = resolveAllowanceChargeAmount(ac, lineNetSum, currency)
      if (ac.isCharge) docChargeTotal = docChargeTotal.add(amt) else docAllowanceTotal = docAllowanceTotal.add(amt)
      val effCat = if (noTax) TaxCategory.EXEMPT else ac.taxCategory
      val effRate = if (noTax || effCat.requiresZeroRate) BigDecimal.ZERO else ac.taxRatePercent.coerceAtLeast(BigDecimal.ZERO)
      val key = effCat to effRate.stripTrailingZeros()
      val signed = if (ac.isCharge) amt else amt.negate()
      buckets.getOrPut(key) { mutableListOf() }.add(signed to ("" to ""))
    }

    val netTotal = MoneyMath.round(lineNetSum.subtract(docAllowanceTotal).add(docChargeTotal), currency)

    val breakdown = mutableListOf<TaxBreakdownLine>()
    var totalTax = zero
    var totalCgst = zero
    var totalSgst = zero
    var totalIgst = zero

    for ((key, entries) in buckets) {
      val (cat, rate) = key
      val basis = MoneyMath.round(entries.fold(BigDecimal.ZERO) { acc, e -> acc.add(e.first) }, currency)
      val firstReason = entries.firstOrNull { it.second.first.isNotBlank() || it.second.second.isNotBlank() }?.second
      val reasonCode = firstReason?.first.orEmpty()
      val reasonText = firstReason?.second.orEmpty().ifBlank {
        when (cat) {
          TaxCategory.REVERSE_CHARGE -> "Reverse charge"
          TaxCategory.EXEMPT -> "Tax exempt"
          else -> ""
        }
      }

      if (noTax || cat.requiresZeroRate || rate.compareTo(BigDecimal.ZERO) == 0) {
        breakdown += TaxBreakdownLine(
          category = cat,
          ratePercent = BigDecimal.ZERO.setScale(2, RoundingMode.HALF_UP),
          taxableAmount = basis,
          taxAmount = zero,
          exemptionReasonCode = reasonCode,
          exemptionReason = reasonText,
        )
      } else if (isIndiaGst && isIntraState) {
        val halfRate = rate.divide(TWO, 4, RoundingMode.HALF_UP)
        val cgst = MoneyMath.round(basis.multiply(halfRate).divide(HUNDRED, 8, RoundingMode.HALF_UP), currency)
        val sgst = MoneyMath.round(basis.multiply(halfRate).divide(HUNDRED, 8, RoundingMode.HALF_UP), currency)
        val taxAmt = MoneyMath.round(cgst.add(sgst), currency)
        totalCgst = totalCgst.add(cgst)
        totalSgst = totalSgst.add(sgst)
        totalTax = totalTax.add(taxAmt)
        breakdown += TaxBreakdownLine(
          category = cat,
          ratePercent = rate.setScale(2, RoundingMode.HALF_UP),
          taxableAmount = basis,
          taxAmount = taxAmt,
          cgstRatePercent = halfRate.setScale(2, RoundingMode.HALF_UP),
          cgstAmount = cgst,
          sgstRatePercent = halfRate.setScale(2, RoundingMode.HALF_UP),
          sgstAmount = sgst,
        )
      } else if (isIndiaGst) {
        val igst = MoneyMath.round(basis.multiply(rate).divide(HUNDRED, 8, RoundingMode.HALF_UP), currency)
        totalIgst = totalIgst.add(igst)
        totalTax = totalTax.add(igst)
        breakdown += TaxBreakdownLine(
          category = cat,
          ratePercent = rate.setScale(2, RoundingMode.HALF_UP),
          taxableAmount = basis,
          taxAmount = igst,
          igstRatePercent = rate.setScale(2, RoundingMode.HALF_UP),
          igstAmount = igst,
        )
      } else {
        val taxAmt = MoneyMath.round(basis.multiply(rate).divide(HUNDRED, 8, RoundingMode.HALF_UP), currency)
        totalTax = totalTax.add(taxAmt)
        breakdown += TaxBreakdownLine(
          category = cat,
          ratePercent = rate.setScale(2, RoundingMode.HALF_UP),
          taxableAmount = basis,
          taxAmount = taxAmt,
        )
      }
    }

    val grossTotal = MoneyMath.round(netTotal.add(totalTax), currency)
    val paid = MoneyMath.round(doc.paidAmount.coerceAtLeast(BigDecimal.ZERO), currency)
    val due = MoneyMath.round(grossTotal.subtract(paid), currency)

    return doc.copy(
      taxBreakdown = breakdown,
      totals = InvoiceTotals(
        lineNetTotal = MoneyMath.round(lineNetSum, currency),
        documentAllowanceTotal = MoneyMath.round(docAllowanceTotal, currency),
        documentChargeTotal = MoneyMath.round(docChargeTotal, currency),
        netTotal = netTotal,
        taxTotal = MoneyMath.round(totalTax, currency),
        cgstTotal = MoneyMath.round(totalCgst, currency),
        sgstTotal = MoneyMath.round(totalSgst, currency),
        igstTotal = MoneyMath.round(totalIgst, currency),
        grossTotal = grossTotal,
        paidAmount = paid,
        amountDue = due,
        isIntraStateGst = isIntraState,
      ),
    )
  }

  /**
   * Verifies that stored [InvoiceTotals] match a fresh BigDecimal recalculation before PDF/XML export.
   * Throws [InvoiceConsistencyException] if any total drifted.
   */
  fun assertConsistent(doc: InvoiceDocument): InvoiceDocument {
    val fresh = recalculate(doc)
    if (fresh.totals.netTotal.compareTo(doc.totals.netTotal) != 0 ||
      fresh.totals.taxTotal.compareTo(doc.totals.taxTotal) != 0 ||
      fresh.totals.grossTotal.compareTo(doc.totals.grossTotal) != 0 ||
      fresh.totals.amountDue.compareTo(doc.totals.amountDue) != 0
    ) {
      throw InvoiceConsistencyException(
        "Invoice totals mismatch before export: stored gross=${doc.totals.grossTotal.toPlainString()} vs computed gross=${fresh.totals.grossTotal.toPlainString()}."
      )
    }
    return fresh
  }
}
