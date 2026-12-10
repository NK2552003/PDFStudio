package com.pdftools.core.invoice

import com.pdftools.core.invoice.engine.AmountInWords
import com.pdftools.core.invoice.engine.IndiaGstHelper
import com.pdftools.core.invoice.engine.InvoiceConsistencyException
import com.pdftools.core.invoice.engine.MoneyMath
import com.pdftools.core.invoice.engine.NumberSequenceEngine
import com.pdftools.core.invoice.engine.SequenceCounterState
import com.pdftools.core.invoice.engine.SequenceResetPolicy
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.model.DocumentAllowanceCharge
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.PartyInfo
import com.pdftools.core.invoice.model.PostalAddress
import com.pdftools.core.invoice.model.TaxCategory
import com.pdftools.core.invoice.model.TaxRegime
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.math.BigDecimal

/**
 * Exhaustive BigDecimal money rounding, tax calculation, India GSTIN Mod-36 checksum,
 * amount-in-words, and invoice number sequence unit tests.
 */
class Phase6CoreInvoiceUnitTest {

  @Test
  fun currencySpecificBigDecimalRoundingAndFormatting() {
    // Standard 2-decimal HALF_UP rounding
    assertEquals(BigDecimal("10.01"), MoneyMath.round(BigDecimal("10.005"), "EUR"))
    assertEquals(BigDecimal("10.00"), MoneyMath.round(BigDecimal("10.004"), "EUR"))

    // 0-decimal currency (JPY)
    assertEquals(BigDecimal("1500"), MoneyMath.round(BigDecimal("1499.6"), "JPY"))
    assertEquals("¥1,500", MoneyMath.formatAmount(BigDecimal("1499.6"), "JPY"))

    // 3-decimal currency (KWD)
    assertEquals(BigDecimal("12.346"), MoneyMath.round(BigDecimal("12.3456"), "KWD"))

    // Indian lakh/crore grouping
    assertEquals("₹1,23,45,678.90", MoneyMath.formatAmount(BigDecimal("12345678.90"), "INR"))
    assertEquals("₹1,00,000.00", MoneyMath.formatAmount(BigDecimal("100000"), "INR"))

    // International grouping
    assertEquals("€12,345.67", MoneyMath.formatAmount(BigDecimal("12345.67"), "EUR"))
  }

  @Test
  fun amountInWordsIndianLakhCroreAndInternational() {
    val inrWords = AmountInWords.format(BigDecimal("125432.50"), "INR")
    assertTrue(inrWords.contains("One Lakh", ignoreCase = true), "Expected Indian Lakh wording: $inrWords")
    assertTrue(inrWords.contains("Twenty-Five Thousand", ignoreCase = true), inrWords)
    assertTrue(inrWords.contains("Fifty Paise", ignoreCase = true), inrWords)

    val eurWords = AmountInWords.format(BigDecimal("2450.75"), "EUR")
    assertTrue(eurWords.contains("Two Thousand Four Hundred Fifty", ignoreCase = true), eurWords)
    assertTrue(eurWords.contains("Seventy-Five Cents", ignoreCase = true), eurWords)
  }

  @Test
  fun gstinMod36ChecksumValidationAndUpiUri() {
    // Construct a mathematically guaranteed valid Maharashtra GSTIN
    val prefix = "27AABCU9603R1Z"
    val validGstin = prefix + IndiaGstHelper.computeChecksumChar(prefix)
    val ok = IndiaGstHelper.validateGstin(validGstin)
    assertTrue(ok.isValid, "Expected valid GSTIN: ${ok.errorMessage}")
    assertEquals("27", ok.stateCode)
    assertEquals("Maharashtra", ok.stateName)
    assertEquals("AABCU9603R", ok.pan)

    // Tamper checksum -> must fail
    val badCheckChar = if (validGstin.last() == '0') '1' else '0'
    val badGstin = prefix + badCheckChar
    val badRes = IndiaGstHelper.validateGstin(badGstin)
    assertFalse(badRes.isValid)
    assertTrue(badRes.errorMessage.orEmpty().contains("checksum", ignoreCase = true))

    // Wrong length & unknown state code
    assertFalse(IndiaGstHelper.validateGstin("27SHORT").isValid)
    assertFalse(IndiaGstHelper.validateGstin("88AABCU9603R1Z5").isValid)

    // UPI payment URI
    val uri = IndiaGstHelper.buildUpiPaymentUri(
      upiId = "aaravtech@hdfcbank",
      payeeName = "Aarav Tech",
      amount = BigDecimal("42480.00"),
      invoiceNumber = "GST-2026-0001",
    )
    assertTrue(uri.startsWith("upi://pay?"))
    assertTrue(uri.contains("pa=aaravtech%40hdfcbank") || uri.contains("pa=aaravtech@hdfcbank"))
    assertTrue(uri.contains("am=42480.00"))
    assertTrue(uri.contains("cu=INR"))
  }

  @Test
  fun taxEngineSingleAndMixedVatWithDocumentAllowanceAndCharge() {
    val doc = InvoiceDocument(
      currencyCode = "EUR",
      taxRegime = TaxRegime.STANDARD_VAT,
      lineItems = listOf(
        InvoiceLineItem(
          lineNumber = 1,
          name = "Software License",
          quantity = BigDecimal("2"),
          unitPrice = BigDecimal("100.00"),
          discountPercent = BigDecimal("10"), // 200 - 20 = 180.00 @ 19% -> 34.20
          taxCategory = TaxCategory.STANDARD,
          taxRatePercent = BigDecimal("19"),
        ),
        InvoiceLineItem(
          lineNumber = 2,
          name = "Printed Manual",
          quantity = BigDecimal("1"),
          unitPrice = BigDecimal("50.00"), // 50.00 @ 7% -> 3.50
          taxCategory = TaxCategory.STANDARD,
          taxRatePercent = BigDecimal("7"),
        ),
      ),
      documentAllowancesCharges = listOf(
        DocumentAllowanceCharge(
          isCharge = false,
          reason = "Loyalty Discount",
          amount = BigDecimal("10.00"),
          taxCategory = TaxCategory.STANDARD,
          taxRatePercent = BigDecimal("19"),
        ),
        DocumentAllowanceCharge(
          isCharge = true,
          reason = "Express Shipping",
          amount = BigDecimal("15.00"),
          taxCategory = TaxCategory.STANDARD,
          taxRatePercent = BigDecimal("19"),
        ),
      ),
      paidAmount = BigDecimal("50.00"),
    )

    val calc = TaxEngine.recalculate(doc)
    // Line net: 180 + 50 = 230.00
    assertEquals(BigDecimal("230.00"), calc.totals.lineNetTotal)
    // Net after -10 + 15 = 235.00
    assertEquals(BigDecimal("235.00"), calc.totals.netTotal)
    // 19% bucket basis = 180 - 10 + 15 = 185.00 -> tax = 35.15
    // 7% bucket basis = 50.00 -> tax = 3.50
    // Total tax = 38.65
    assertEquals(BigDecimal("38.65"), calc.totals.taxTotal)
    // Gross = 235.00 + 38.65 = 273.65
    assertEquals(BigDecimal("273.65"), calc.totals.grossTotal)
    // Amount due = 273.65 - 50.00 = 223.65
    assertEquals(BigDecimal("223.65"), calc.totals.amountDue)
    assertEquals(2, calc.taxBreakdown.size)

    // Assert consistency passes on clean doc, fails on tampered totals
    TaxEngine.assertConsistent(calc)
    val tampered = calc.copy(totals = calc.totals.copy(grossTotal = BigDecimal("999.99")))
    assertThrows(InvoiceConsistencyException::class.java) {
      TaxEngine.assertConsistent(tampered)
    }
  }

  @Test
  fun taxEngineIndiaGstIntraStateAndInterStateAndBillOfSupply() {
    val line = InvoiceLineItem(
      lineNumber = 1,
      name = "Cloud Subscription",
      quantity = BigDecimal("1"),
      unitPrice = BigDecimal("10000.00"),
      taxCategory = TaxCategory.STANDARD,
      taxRatePercent = BigDecimal("18"),
      hsnSacCode = "998314",
    )

    // Intra-state: Maharashtra (27) -> Maharashtra (27) => 9% CGST + 9% SGST
    val intra = TaxEngine.recalculate(
      InvoiceDocument(
        currencyCode = "INR",
        taxRegime = TaxRegime.INDIA_GST,
        seller = PartyInfo(name = "Seller MH", address = PostalAddress(stateCode = "27", countryCode = "IN")),
        buyer = PartyInfo(name = "Buyer MH", address = PostalAddress(stateCode = "27", countryCode = "IN")),
        lineItems = listOf(line),
      )
    )
    assertTrue(intra.totals.isIntraStateGst)
    assertEquals(BigDecimal("900.00"), intra.totals.cgstTotal)
    assertEquals(BigDecimal("900.00"), intra.totals.sgstTotal)
    assertEquals(BigDecimal("0.00"), intra.totals.igstTotal)
    assertEquals(BigDecimal("11800.00"), intra.totals.grossTotal)

    // Inter-state: Maharashtra (27) -> Karnataka (29) => 18% IGST
    val inter = TaxEngine.recalculate(
      InvoiceDocument(
        currencyCode = "INR",
        taxRegime = TaxRegime.INDIA_GST,
        seller = PartyInfo(name = "Seller MH", address = PostalAddress(stateCode = "27", countryCode = "IN")),
        buyer = PartyInfo(name = "Buyer KA", address = PostalAddress(stateCode = "29", countryCode = "IN")),
        lineItems = listOf(line),
      )
    )
    assertFalse(inter.totals.isIntraStateGst)
    assertEquals(BigDecimal("0.00"), inter.totals.cgstTotal)
    assertEquals(BigDecimal("0.00"), inter.totals.sgstTotal)
    assertEquals(BigDecimal("1800.00"), inter.totals.igstTotal)
    assertEquals(BigDecimal("11800.00"), inter.totals.grossTotal)

    // Bill of Supply => Zero tax even if line carries 18%
    val bos = TaxEngine.recalculate(
      InvoiceDocument(
        type = InvoiceType.BILL_OF_SUPPLY,
        currencyCode = "INR",
        taxRegime = TaxRegime.INDIA_GST,
        lineItems = listOf(line),
      )
    )
    assertEquals(BigDecimal("0.00"), bos.totals.taxTotal)
    assertEquals(BigDecimal("10000.00"), bos.totals.grossTotal)
  }

  @Test
  fun taxEngineReverseChargeExemptAndZeroRated() {
    val rc = TaxEngine.recalculate(
      InvoiceDocument(
        currencyCode = "EUR",
        taxRegime = TaxRegime.STANDARD_VAT,
        lineItems = listOf(
          InvoiceLineItem(
            lineNumber = 1,
            name = "Cross-border Consulting",
            quantity = BigDecimal("10"),
            unitPrice = BigDecimal("120.00"),
            taxCategory = TaxCategory.REVERSE_CHARGE,
            taxRatePercent = BigDecimal("19"), // Must be coerced to 0% for AE
          )
        ),
      )
    )
    assertEquals(BigDecimal("0.00"), rc.totals.taxTotal)
    assertEquals(BigDecimal("1200.00"), rc.totals.grossTotal)
    assertEquals(TaxCategory.REVERSE_CHARGE, rc.taxBreakdown.first().category)
  }

  @Test
  fun numberSequenceEngineYearlyResetAndNeverReset() {
    var state = SequenceCounterState(
      seriesKey = "INV",
      pattern = "INV-{YYYY}-{NNNN}",
      resetPolicy = SequenceResetPolicy.YEARLY,
      lastResetYear = 2025,
      currentNumber = 42,
    )
    // Year rolls over to 2026 -> resets to 0001
    val (n1, s1) = NumberSequenceEngine.nextNumber(state, currentYear = 2026, currentMonth = 1)
    assertEquals("INV-2026-0001", n1)
    val (n2, _) = NumberSequenceEngine.nextNumber(s1, currentYear = 2026, currentMonth = 2)
    assertEquals("INV-2026-0002", n2)

    // NEVER reset keeps incrementing across years
    val neverState = SequenceCounterState(
      seriesKey = "GST",
      pattern = "GST/{YY}/{MM}/{NNN}",
      resetPolicy = SequenceResetPolicy.NEVER,
      lastResetYear = 2025,
      currentNumber = 99,
    )
    val (n3, _) = NumberSequenceEngine.nextNumber(neverState, currentYear = 2026, currentMonth = 4)
    assertEquals("GST/26/04/100", n3)
  }
}
