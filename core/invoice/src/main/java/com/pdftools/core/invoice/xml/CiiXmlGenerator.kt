package com.pdftools.core.invoice.xml

import com.pdftools.core.invoice.engine.MoneyMath
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.model.EInvoiceProfile
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.PartyInfo
import com.pdftools.core.invoice.model.TaxRegime
import java.math.BigDecimal
import java.math.RoundingMode

/**
 * Generates standards-compliant UN/CEFACT CrossIndustryInvoice (CII D16B) XML for
 * ZUGFeRD 2.x / Factur-X 1.0 across all 5 conformance profiles:
 * [EInvoiceProfile.MINIMUM], [EInvoiceProfile.BASIC_WL], [EInvoiceProfile.BASIC],
 * [EInvoiceProfile.EN_16931], and [EInvoiceProfile.EXTENDED].
 */
object CiiXmlGenerator {

  fun generate(
    document: InvoiceDocument,
    profile: EInvoiceProfile = EInvoiceProfile.EN_16931,
    strictConsistencyCheck: Boolean = false,
  ): String {
    val doc = if (strictConsistencyCheck) TaxEngine.assertConsistent(document) else TaxEngine.recalculate(document)
    val currency = doc.currencyCode.ifBlank { "EUR" }
    val sb = StringBuilder(4096)

    sb.appendLine("""<?xml version="1.0" encoding="UTF-8"?>""")
    sb.appendLine(
      """<rsm:CrossIndustryInvoice xmlns:rsm="urn:un:unece:uncefact:data:standard:CrossIndustryInvoice:100" """ +
        """xmlns:qdt="urn:un:unece:uncefact:data:standard:QualifiedDataType:100" """ +
        """xmlns:ram="urn:un:unece:uncefact:data:standard:ReusableAggregateBusinessInformationEntity:100" """ +
        """xmlns:udt="urn:un:unece:uncefact:data:standard:UnqualifiedDataType:100">"""
    )

    // 1. ExchangedDocumentContext
    sb.appendLine("  <rsm:ExchangedDocumentContext>")
    if (profile == EInvoiceProfile.EXTENDED || profile == EInvoiceProfile.EN_16931) {
      sb.appendLine("    <ram:BusinessProcessSpecifiedDocumentContextParameter>")
      sb.appendLine("      <ram:ID>urn:fdc:peppol.eu:2017:poacc:billing:01:1.0</ram:ID>")
      sb.appendLine("    </ram:BusinessProcessSpecifiedDocumentContextParameter>")
    }
    sb.appendLine("    <ram:GuidelineSpecifiedDocumentContextParameter>")
    sb.appendLine("      <ram:ID>${esc(profile.guidelineUrn)}</ram:ID>")
    sb.appendLine("    </ram:GuidelineSpecifiedDocumentContextParameter>")
    sb.appendLine("  </rsm:ExchangedDocumentContext>")

    // 2. ExchangedDocument
    sb.appendLine("  <rsm:ExchangedDocument>")
    sb.appendLine("    <ram:ID>${esc(doc.invoiceNumber)}</ram:ID>")
    sb.appendLine("    <ram:TypeCode>${esc(doc.type.unCefactCode)}</ram:TypeCode>")
    sb.appendLine("    <ram:IssueDateTime>")
    sb.appendLine("""      <udt:DateTimeString format="102">${formatDate102(doc.issueDate)}</udt:DateTimeString>""")
    sb.appendLine("    </ram:IssueDateTime>")
    if (doc.notes.isNotBlank() && profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("    <ram:IncludedNote>")
      sb.appendLine("      <ram:Content>${esc(doc.notes)}</ram:Content>")
      sb.appendLine("    </ram:IncludedNote>")
    }
    sb.appendLine("  </rsm:ExchangedDocument>")

    // 3. SupplyChainTradeTransaction
    sb.appendLine("  <rsm:SupplyChainTradeTransaction>")

    if (profile.supportsLineItems) {
      doc.lineItems.forEachIndexed { idx, item ->
        val lineNet = TaxEngine.computeLineNet(item, currency)
        val effRate = if (doc.taxRegime == TaxRegime.NONE || item.taxCategory.requiresZeroRate) BigDecimal.ZERO else item.taxRatePercent
        sb.appendLine("    <ram:IncludedSupplyChainTradeLineItem>")
        sb.appendLine("      <ram:AssociatedDocumentLineDocument>")
        sb.appendLine("        <ram:LineID>${idx + 1}</ram:LineID>")
        sb.appendLine("      </ram:AssociatedDocumentLineDocument>")
        sb.appendLine("      <ram:SpecifiedTradeProduct>")
        if (item.sku.isNotBlank()) {
          sb.appendLine("        <ram:SellerAssignedID>${esc(item.sku)}</ram:SellerAssignedID>")
        }
        sb.appendLine("        <ram:Name>${esc(item.name.ifBlank { item.description.ifBlank { "Line ${idx + 1}" } })}</ram:Name>")
        if (item.description.isNotBlank() && profile != EInvoiceProfile.BASIC) {
          sb.appendLine("        <ram:Description>${esc(item.description)}</ram:Description>")
        }
        if (item.hsnSacCode.isNotBlank() && (profile == EInvoiceProfile.EN_16931 || profile == EInvoiceProfile.EXTENDED)) {
          sb.appendLine("        <ram:DesignatedProductClassification>")
          sb.appendLine("""          <ram:ClassCode listID="HSN">${esc(item.hsnSacCode)}</ram:ClassCode>""")
          sb.appendLine("        </ram:DesignatedProductClassification>")
        }
        sb.appendLine("      </ram:SpecifiedTradeProduct>")
        sb.appendLine("      <ram:SpecifiedLineTradeAgreement>")
        sb.appendLine("        <ram:NetPriceProductTradePrice>")
        sb.appendLine("          <ram:ChargeAmount>${MoneyMath.round(item.unitPrice, currency).toPlainString()}</ram:ChargeAmount>")
        sb.appendLine("        </ram:NetPriceProductTradePrice>")
        sb.appendLine("      </ram:SpecifiedLineTradeAgreement>")
        sb.appendLine("      <ram:SpecifiedLineTradeDelivery>")
        sb.appendLine("""        <ram:BilledQuantity unitCode="${esc(item.unitCode.ifBlank { "C62" })}">${item.quantity.stripTrailingZeros().toPlainString()}</ram:BilledQuantity>""")
        sb.appendLine("      </ram:SpecifiedLineTradeDelivery>")
        sb.appendLine("      <ram:SpecifiedLineTradeSettlement>")
        sb.appendLine("        <ram:ApplicableTradeTax>")
        sb.appendLine("          <ram:TypeCode>VAT</ram:TypeCode>")
        sb.appendLine("          <ram:CategoryCode>${esc(item.taxCategory.code)}</ram:CategoryCode>")
        sb.appendLine("          <ram:RateApplicablePercent>${effRate.setScale(2, RoundingMode.HALF_UP).toPlainString()}</ram:RateApplicablePercent>")
        sb.appendLine("        </ram:ApplicableTradeTax>")
        sb.appendLine("        <ram:SpecifiedTradeSettlementLineMonetarySummation>")
        sb.appendLine("          <ram:LineTotalAmount>${lineNet.toPlainString()}</ram:LineTotalAmount>")
        sb.appendLine("        </ram:SpecifiedTradeSettlementLineMonetarySummation>")
        sb.appendLine("      </ram:SpecifiedLineTradeSettlement>")
        sb.appendLine("    </ram:IncludedSupplyChainTradeLineItem>")
      }
    }

    sb.appendLine("    <ram:ApplicableHeaderTradeAgreement>")
    if (doc.references.buyerReference.isNotBlank()) {
      sb.appendLine("      <ram:BuyerReference>${esc(doc.references.buyerReference)}</ram:BuyerReference>")
    }
    appendParty(sb, "ram:SellerTradeParty", doc.seller, profile)
    appendParty(sb, "ram:BuyerTradeParty", doc.buyer, profile)
    if (doc.references.purchaseOrderNumber.isNotBlank()) {
      sb.appendLine("      <ram:BuyerOrderReferencedDocument>")
      sb.appendLine("        <ram:IssuerAssignedID>${esc(doc.references.purchaseOrderNumber)}</ram:IssuerAssignedID>")
      sb.appendLine("      </ram:BuyerOrderReferencedDocument>")
    }
    if (doc.references.contractNumber.isNotBlank() && profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("      <ram:ContractReferencedDocument>")
      sb.appendLine("        <ram:IssuerAssignedID>${esc(doc.references.contractNumber)}</ram:IssuerAssignedID>")
      sb.appendLine("      </ram:ContractReferencedDocument>")
    }
    sb.appendLine("    </ram:ApplicableHeaderTradeAgreement>")

    sb.appendLine("    <ram:ApplicableHeaderTradeDelivery>")
    if (doc.deliveryDate.isNotBlank() && profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("      <ram:ActualDeliverySupplyChainEvent>")
      sb.appendLine("        <ram:OccurrenceDateTime>")
      sb.appendLine("""          <udt:DateTimeString format="102">${formatDate102(doc.deliveryDate)}</udt:DateTimeString>""")
      sb.appendLine("        </ram:OccurrenceDateTime>")
      sb.appendLine("      </ram:ActualDeliverySupplyChainEvent>")
    }
    sb.appendLine("    </ram:ApplicableHeaderTradeDelivery>")

    sb.appendLine("    <ram:ApplicableHeaderTradeSettlement>")
    if (doc.payment.paymentReference.isNotBlank() && profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("      <ram:PaymentReference>${esc(doc.payment.paymentReference)}</ram:PaymentReference>")
    }
    sb.appendLine("      <ram:InvoiceCurrencyCode>${esc(currency)}</ram:InvoiceCurrencyCode>")

    if (profile != EInvoiceProfile.MINIMUM) {
      val bank = doc.payment.bankDetails.takeIf { it.iban.isNotBlank() || it.accountNumber.isNotBlank() } ?: doc.seller.bankDetails
      sb.appendLine("      <ram:SpecifiedTradeSettlementPaymentMeans>")
      sb.appendLine("        <ram:TypeCode>${esc(doc.payment.paymentMeans.unCefactCode)}</ram:TypeCode>")
      if (bank.iban.isNotBlank() || bank.accountNumber.isNotBlank()) {
        sb.appendLine("        <ram:PayeePartyCreditorFinancialAccount>")
        if (bank.iban.isNotBlank()) {
          sb.appendLine("          <ram:IBANID>${esc(bank.iban.replace(" ", ""))}</ram:IBANID>")
        } else {
          sb.appendLine("          <ram:ProprietaryID>${esc(bank.accountNumber)}</ram:ProprietaryID>")
        }
        if (bank.accountHolder.isNotBlank()) {
          sb.appendLine("          <ram:AccountName>${esc(bank.accountHolder)}</ram:AccountName>")
        }
        sb.appendLine("        </ram:PayeePartyCreditorFinancialAccount>")
      }
      if (bank.bic.isNotBlank()) {
        sb.appendLine("        <ram:PayeeSpecifiedCreditorFinancialInstitution>")
        sb.appendLine("          <ram:BICID>${esc(bank.bic)}</ram:BICID>")
        sb.appendLine("        </ram:PayeeSpecifiedCreditorFinancialInstitution>")
      }
      sb.appendLine("      </ram:SpecifiedTradeSettlementPaymentMeans>")
    }

    if (profile.supportsFullTaxBreakdown) {
      for (tb in doc.taxBreakdown) {
        sb.appendLine("      <ram:ApplicableTradeTax>")
        sb.appendLine("        <ram:CalculatedAmount>${tb.taxAmount.toPlainString()}</ram:CalculatedAmount>")
        sb.appendLine("        <ram:TypeCode>VAT</ram:TypeCode>")
        if (tb.exemptionReason.isNotBlank()) {
          sb.appendLine("        <ram:ExemptionReason>${esc(tb.exemptionReason)}</ram:ExemptionReason>")
        }
        sb.appendLine("        <ram:BasisAmount>${tb.taxableAmount.toPlainString()}</ram:BasisAmount>")
        sb.appendLine("        <ram:CategoryCode>${esc(tb.category.code)}</ram:CategoryCode>")
        if (tb.exemptionReasonCode.isNotBlank()) {
          sb.appendLine("        <ram:ExemptionReasonCode>${esc(tb.exemptionReasonCode)}</ram:ExemptionReasonCode>")
        }
        sb.appendLine("        <ram:RateApplicablePercent>${tb.ratePercent.setScale(2, RoundingMode.HALF_UP).toPlainString()}</ram:RateApplicablePercent>")
        sb.appendLine("      </ram:ApplicableTradeTax>")
      }

      for (ac in doc.documentAllowancesCharges) {
        val amt = TaxEngine.resolveAllowanceChargeAmount(ac, doc.totals.lineNetTotal, currency)
        sb.appendLine("      <ram:SpecifiedTradeAllowanceCharge>")
        sb.appendLine("        <ram:ChargeIndicator><udt:Indicator>${ac.isCharge}</udt:Indicator></ram:ChargeIndicator>")
        sb.appendLine("        <ram:ActualAmount>${amt.toPlainString()}</ram:ActualAmount>")
        if (ac.reason.isNotBlank()) sb.appendLine("        <ram:Reason>${esc(ac.reason)}</ram:Reason>")
        sb.appendLine("        <ram:CategoryTradeTax>")
        sb.appendLine("          <ram:TypeCode>VAT</ram:TypeCode>")
        sb.appendLine("          <ram:CategoryCode>${esc(ac.taxCategory.code)}</ram:CategoryCode>")
        sb.appendLine("          <ram:RateApplicablePercent>${ac.taxRatePercent.setScale(2, RoundingMode.HALF_UP).toPlainString()}</ram:RateApplicablePercent>")
        sb.appendLine("        </ram:CategoryTradeTax>")
        sb.appendLine("      </ram:SpecifiedTradeAllowanceCharge>")
      }

      if (doc.dueDate.isNotBlank() || doc.payment.paymentTermsText.isNotBlank()) {
        sb.appendLine("      <ram:SpecifiedTradePaymentTerms>")
        if (doc.payment.paymentTermsText.isNotBlank()) {
          sb.appendLine("        <ram:Description>${esc(doc.payment.paymentTermsText)}</ram:Description>")
        }
        if (doc.dueDate.isNotBlank()) {
          sb.appendLine("        <ram:DueDateDateTime>")
          sb.appendLine("""          <udt:DateTimeString format="102">${formatDate102(doc.dueDate)}</udt:DateTimeString>""")
          sb.appendLine("        </ram:DueDateDateTime>")
        }
        sb.appendLine("      </ram:SpecifiedTradePaymentTerms>")
      }
    }

    sb.appendLine("      <ram:SpecifiedTradeSettlementHeaderMonetarySummation>")
    if (profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("        <ram:LineTotalAmount>${doc.totals.lineNetTotal.toPlainString()}</ram:LineTotalAmount>")
      if (doc.totals.documentChargeTotal > BigDecimal.ZERO) {
        sb.appendLine("        <ram:ChargeTotalAmount>${doc.totals.documentChargeTotal.toPlainString()}</ram:ChargeTotalAmount>")
      }
      if (doc.totals.documentAllowanceTotal > BigDecimal.ZERO) {
        sb.appendLine("        <ram:AllowanceTotalAmount>${doc.totals.documentAllowanceTotal.toPlainString()}</ram:AllowanceTotalAmount>")
      }
    }
    sb.appendLine("        <ram:TaxBasisTotalAmount>${doc.totals.netTotal.toPlainString()}</ram:TaxBasisTotalAmount>")
    sb.appendLine("""        <ram:TaxTotalAmount currencyID="${esc(currency)}">${doc.totals.taxTotal.toPlainString()}</ram:TaxTotalAmount>""")
    sb.appendLine("        <ram:GrandTotalAmount>${doc.totals.grossTotal.toPlainString()}</ram:GrandTotalAmount>")
    if (doc.totals.paidAmount > BigDecimal.ZERO && profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("        <ram:TotalPrepaidAmount>${doc.totals.paidAmount.toPlainString()}</ram:TotalPrepaidAmount>")
    }
    sb.appendLine("        <ram:DuePayableAmount>${doc.totals.amountDue.toPlainString()}</ram:DuePayableAmount>")
    sb.appendLine("      </ram:SpecifiedTradeSettlementHeaderMonetarySummation>")

    if (doc.references.precedingInvoiceNumber.isNotBlank() && profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("      <ram:InvoiceReferencedDocument>")
      sb.appendLine("        <ram:IssuerAssignedID>${esc(doc.references.precedingInvoiceNumber)}</ram:IssuerAssignedID>")
      sb.appendLine("      </ram:InvoiceReferencedDocument>")
    }

    sb.appendLine("    </ram:ApplicableHeaderTradeSettlement>")
    sb.appendLine("  </rsm:SupplyChainTradeTransaction>")
    sb.appendLine("</rsm:CrossIndustryInvoice>")

    return sb.toString()
  }

  private fun appendParty(sb: StringBuilder, tag: String, party: PartyInfo, profile: EInvoiceProfile) {
    sb.appendLine("      <$tag>")
    sb.appendLine("        <ram:Name>${esc(party.name.ifBlank { "Unnamed Party" })}</ram:Name>")
    if (party.legalRegistrationId.isNotBlank()) {
      sb.appendLine("        <ram:SpecifiedLegalOrganization>")
      sb.appendLine("          <ram:ID>${esc(party.legalRegistrationId)}</ram:ID>")
      sb.appendLine("        </ram:SpecifiedLegalOrganization>")
    }
    if (profile != EInvoiceProfile.MINIMUM && (party.contactName.isNotBlank() || party.email.isNotBlank() || party.phone.isNotBlank())) {
      sb.appendLine("        <ram:DefinedTradeContact>")
      if (party.contactName.isNotBlank()) sb.appendLine("          <ram:PersonName>${esc(party.contactName)}</ram:PersonName>")
      if (party.phone.isNotBlank()) {
        sb.appendLine("          <ram:TelephoneUniversalCommunication><ram:CompleteNumber>${esc(party.phone)}</ram:CompleteNumber></ram:TelephoneUniversalCommunication>")
      }
      if (party.email.isNotBlank()) {
        sb.appendLine("          <ram:EmailURIUniversalCommunication><ram:URIID>${esc(party.email)}</ram:URIID></ram:EmailURIUniversalCommunication>")
      }
      sb.appendLine("        </ram:DefinedTradeContact>")
    }
    sb.appendLine("        <ram:PostalTradeAddress>")
    if (party.address.postalCode.isNotBlank()) sb.appendLine("          <ram:PostcodeCode>${esc(party.address.postalCode)}</ram:PostcodeCode>")
    if (party.address.street.isNotBlank()) sb.appendLine("          <ram:LineOne>${esc(party.address.street)}</ram:LineOne>")
    if (party.address.additionalStreet.isNotBlank()) sb.appendLine("          <ram:LineTwo>${esc(party.address.additionalStreet)}</ram:LineTwo>")
    if (party.address.city.isNotBlank()) sb.appendLine("          <ram:CityName>${esc(party.address.city)}</ram:CityName>")
    sb.appendLine("          <ram:CountryID>${esc(party.address.countryCode.ifBlank { "DE" })}</ram:CountryID>")
    if (party.address.stateOrRegion.isNotBlank()) sb.appendLine("          <ram:CountrySubDivisionName>${esc(party.address.stateOrRegion)}</ram:CountrySubDivisionName>")
    sb.appendLine("        </ram:PostalTradeAddress>")
    val elec = party.electronicAddress.ifBlank { party.email }
    if (elec.isNotBlank() && profile != EInvoiceProfile.MINIMUM) {
      sb.appendLine("        <ram:URIUniversalCommunication>")
      sb.appendLine("""          <ram:URIID schemeID="${esc(party.electronicAddressScheme.ifBlank { "EM" })}">${esc(elec)}</ram:URIID>""")
      sb.appendLine("        </ram:URIUniversalCommunication>")
    }
    val vat = party.vatId.ifBlank { party.gstin }
    if (vat.isNotBlank()) {
      sb.appendLine("        <ram:SpecifiedTaxRegistration>")
      sb.appendLine("""          <ram:ID schemeID="VA">${esc(vat)}</ram:ID>""")
      sb.appendLine("        </ram:SpecifiedTaxRegistration>")
    }
    if (party.taxRegistrationId.isNotBlank()) {
      sb.appendLine("        <ram:SpecifiedTaxRegistration>")
      sb.appendLine("""          <ram:ID schemeID="FC">${esc(party.taxRegistrationId)}</ram:ID>""")
      sb.appendLine("        </ram:SpecifiedTaxRegistration>")
    }
    sb.appendLine("      </$tag>")
  }

  private fun formatDate102(isoDate: String): String {
    val digits = isoDate.filter { it.isDigit() }
    return if (digits.length >= 8) digits.substring(0, 8) else "20260101"
  }

  private fun esc(raw: String): String =
    raw.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&apos;")
}
