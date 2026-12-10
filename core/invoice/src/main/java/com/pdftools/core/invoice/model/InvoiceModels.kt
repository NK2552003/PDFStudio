package com.pdftools.core.invoice.model

import kotlinx.serialization.KSerializer
import kotlinx.serialization.Serializable
import kotlinx.serialization.descriptors.PrimitiveKind
import kotlinx.serialization.descriptors.PrimitiveSerialDescriptor
import kotlinx.serialization.descriptors.SerialDescriptor
import kotlinx.serialization.encoding.Decoder
import kotlinx.serialization.encoding.Encoder
import java.math.BigDecimal
import java.util.UUID

/** Serializes [BigDecimal] losslessly as a plain decimal string — never via Double. */
object BigDecimalStringSerializer : KSerializer<BigDecimal> {
  override val descriptor: SerialDescriptor =
    PrimitiveSerialDescriptor("BigDecimal", PrimitiveKind.STRING)

  override fun serialize(encoder: Encoder, value: BigDecimal) {
    encoder.encodeString(value.toPlainString())
  }

  override fun deserialize(decoder: Decoder): BigDecimal {
    val raw = decoder.decodeString().trim()
    return if (raw.isEmpty()) BigDecimal.ZERO else BigDecimal(raw)
  }
}

typealias MoneyDecimal = @Serializable(with = BigDecimalStringSerializer::class) BigDecimal

@Serializable
enum class InvoiceType(
  val label: String,
  val unCefactCode: String,
  val defaultPrefix: String,
) {
  INVOICE("Tax Invoice", "380", "INV"),
  CREDIT_NOTE("Credit Note", "381", "CN"),
  BILL_OF_SUPPLY("Bill of Supply", "380", "BOS"),
  PROFORMA_INVOICE("Proforma Invoice", "325", "PRO"),
  QUOTATION("Quotation", "310", "QTN"),
}

@Serializable
enum class InvoiceStatus(val label: String) {
  DRAFT("Draft"),
  ISSUED("Issued"),
  PAID("Paid"),
  OVERDUE("Overdue"),
  CANCELLED("Cancelled"),
}

@Serializable
enum class InvoiceTemplateId(val label: String, val subtitle: String) {
  CLASSIC("Classic", "Timeless bordered layout with clear typography"),
  MODERN("Modern", "Bold header banner with refined accent geometry"),
  MINIMAL("Minimal", "Ultra-clean whitespace-driven layout"),
  COMPACT("Compact", "High-density layout ideal for long line lists"),
  INDIA_GST("India GST", "GSTIN, HSN/SAC, CGST/SGST/IGST split & UPI QR"),
  CUSTOM_VISUAL("Visual Custom", "User-designed drag-and-drop block layout"),
}

@Serializable
enum class InvoiceFontFamily(val label: String) {
  SANS("Sans-Serif (Noto Sans)"),
  SERIF("Serif (Classic)"),
  MONO("Monospace (Ledger)"),
}

@Serializable
enum class TaxCategory(
  val code: String,
  val label: String,
  val requiresZeroRate: Boolean = false,
  val requiresReasonCode: Boolean = false,
) {
  STANDARD("S", "Standard VAT / GST", false, false),
  ZERO_RATED("Z", "Zero-rated (0%)", true, false),
  EXEMPT("E", "Tax Exempt", true, true),
  REVERSE_CHARGE("AE", "Reverse Charge", true, true),
  INTRA_COMMUNITY("K", "Intra-EU Supply", true, true),
  EXPORT("G", "Export Outside Tax Area", true, true),
  OUTSIDE_SCOPE("O", "Not Subject to Tax", true, true),
}

@Serializable
enum class TaxRegime(val label: String) {
  STANDARD_VAT("VAT / Sales Tax"),
  INDIA_GST("India GST (CGST+SGST / IGST)"),
  NONE("No Tax / Exempt"),
}

@Serializable
enum class EInvoiceProfile(
  val label: String,
  val guidelineUrn: String,
  val xmpConformanceLevel: String,
  val supportsLineItems: Boolean,
  val supportsFullTaxBreakdown: Boolean,
) {
  MINIMUM(
    label = "MINIMUM",
    guidelineUrn = "urn:factur-x.eu:1p0:minimum",
    xmpConformanceLevel = "MINIMUM",
    supportsLineItems = false,
    supportsFullTaxBreakdown = false,
  ),
  BASIC_WL(
    label = "BASIC WL",
    guidelineUrn = "urn:factur-x.eu:1p0:basicwl",
    xmpConformanceLevel = "BASIC WL",
    supportsLineItems = false,
    supportsFullTaxBreakdown = true,
  ),
  BASIC(
    label = "BASIC",
    guidelineUrn = "urn:cen.eu:en16931:2017#compliant#urn:factur-x.eu:1p0:basic",
    xmpConformanceLevel = "BASIC",
    supportsLineItems = true,
    supportsFullTaxBreakdown = true,
  ),
  EN_16931(
    label = "EN 16931 (Comfort)",
    guidelineUrn = "urn:cen.eu:en16931:2017",
    xmpConformanceLevel = "EN 16931",
    supportsLineItems = true,
    supportsFullTaxBreakdown = true,
  ),
  EXTENDED(
    label = "EXTENDED",
    guidelineUrn = "urn:cen.eu:en16931:2017#conformant#urn:factur-x.eu:1p0:extended",
    xmpConformanceLevel = "EXTENDED",
    supportsLineItems = true,
    supportsFullTaxBreakdown = true,
  ),
}

@Serializable
enum class PaymentMeansCode(val unCefactCode: String, val label: String) {
  SEPA_CREDIT_TRANSFER("58", "SEPA Credit Transfer (IBAN)"),
  BANK_TRANSFER("30", "Bank Transfer / NEFT / RTGS"),
  UPI("42", "UPI Instant Payment (India)"),
  PAYMENT_CARD("48", "Payment Card / Link"),
  CASH("10", "Cash"),
}

@Serializable
data class PostalAddress(
  val street: String = "",
  val additionalStreet: String = "",
  val city: String = "",
  val stateOrRegion: String = "",
  val stateCode: String = "",
  val postalCode: String = "",
  val countryCode: String = "DE",
) {
  fun formattedMultiline(): String =
    listOfNotNull(
      street.takeIf { it.isNotBlank() },
      additionalStreet.takeIf { it.isNotBlank() },
      listOf(postalCode, city).filter { it.isNotBlank() }.joinToString(" ").takeIf { it.isNotBlank() },
      listOf(
        stateOrRegion.takeIf { it.isNotBlank() },
        stateCode.takeIf { it.isNotBlank() }?.let { "State Code: $it" },
        countryCode.takeIf { it.isNotBlank() },
      ).filterNotNull().joinToString(", ").takeIf { it.isNotBlank() },
    ).joinToString("\n")
}

@Serializable
data class BankDetails(
  val accountHolder: String = "",
  val bankName: String = "",
  val iban: String = "",
  val bic: String = "",
  val accountNumber: String = "",
  val ifscCode: String = "",
  val branchName: String = "",
  val upiId: String = "",
  val cardPaymentLinkText: String = "",
)

@Serializable
data class PartyInfo(
  val id: String = UUID.randomUUID().toString(),
  val name: String = "",
  val tradingName: String = "",
  val address: PostalAddress = PostalAddress(),
  val vatId: String = "",
  val gstin: String = "",
  val taxRegistrationId: String = "",
  val legalRegistrationId: String = "",
  val electronicAddress: String = "",
  val electronicAddressScheme: String = "EM",
  val contactName: String = "",
  val email: String = "",
  val phone: String = "",
  val website: String = "",
  val bankDetails: BankDetails = BankDetails(),
  val logoImagePath: String? = null,
) {
  fun resolvedIndiaStateCode(): String {
    val explicit = address.stateCode.trim()
    if (explicit.length == 2 && explicit.all { it.isDigit() }) return explicit
    val cleanGstin = gstin.trim().uppercase()
    if (cleanGstin.length >= 2 && cleanGstin.substring(0, 2).all { it.isDigit() }) {
      return cleanGstin.substring(0, 2)
    }
    return ""
  }

  fun primaryTaxId(): String =
    gstin.ifBlank { vatId }.ifBlank { taxRegistrationId }
}

@Serializable
data class InvoiceLineItem(
  val id: String = UUID.randomUUID().toString(),
  val lineNumber: Int = 1,
  val name: String = "",
  val description: String = "",
  val quantity: MoneyDecimal = BigDecimal.ONE,
  val unitCode: String = "H87",
  val unitLabel: String = "pcs",
  val unitPrice: MoneyDecimal = BigDecimal.ZERO,
  val discountPercent: MoneyDecimal = BigDecimal.ZERO,
  val discountAmount: MoneyDecimal = BigDecimal.ZERO,
  val taxCategory: TaxCategory = TaxCategory.STANDARD,
  val taxRatePercent: MoneyDecimal = BigDecimal("19"),
  val taxExemptionReasonCode: String = "",
  val taxExemptionReason: String = "",
  val hsnSacCode: String = "",
  val sku: String = "",
)

@Serializable
data class DocumentAllowanceCharge(
  val id: String = UUID.randomUUID().toString(),
  val isCharge: Boolean = false,
  val reason: String = "",
  val amount: MoneyDecimal = BigDecimal.ZERO,
  val isPercentage: Boolean = false,
  val taxCategory: TaxCategory = TaxCategory.STANDARD,
  val taxRatePercent: MoneyDecimal = BigDecimal.ZERO,
)

@Serializable
data class TaxBreakdownLine(
  val category: TaxCategory,
  val ratePercent: MoneyDecimal,
  val taxableAmount: MoneyDecimal,
  val taxAmount: MoneyDecimal,
  val cgstRatePercent: MoneyDecimal = BigDecimal.ZERO,
  val cgstAmount: MoneyDecimal = BigDecimal.ZERO,
  val sgstRatePercent: MoneyDecimal = BigDecimal.ZERO,
  val sgstAmount: MoneyDecimal = BigDecimal.ZERO,
  val igstRatePercent: MoneyDecimal = BigDecimal.ZERO,
  val igstAmount: MoneyDecimal = BigDecimal.ZERO,
  val exemptionReasonCode: String = "",
  val exemptionReason: String = "",
)

@Serializable
data class InvoiceTotals(
  val lineNetTotal: MoneyDecimal = BigDecimal.ZERO,
  val documentAllowanceTotal: MoneyDecimal = BigDecimal.ZERO,
  val documentChargeTotal: MoneyDecimal = BigDecimal.ZERO,
  val netTotal: MoneyDecimal = BigDecimal.ZERO,
  val taxTotal: MoneyDecimal = BigDecimal.ZERO,
  val cgstTotal: MoneyDecimal = BigDecimal.ZERO,
  val sgstTotal: MoneyDecimal = BigDecimal.ZERO,
  val igstTotal: MoneyDecimal = BigDecimal.ZERO,
  val grossTotal: MoneyDecimal = BigDecimal.ZERO,
  val paidAmount: MoneyDecimal = BigDecimal.ZERO,
  val roundingAdjustment: MoneyDecimal = BigDecimal.ZERO,
  val amountDue: MoneyDecimal = BigDecimal.ZERO,
  val isIntraStateGst: Boolean = false,
)

@Serializable
data class PaymentDetails(
  val paymentMeans: PaymentMeansCode = PaymentMeansCode.SEPA_CREDIT_TRANSFER,
  val paymentTermsText: String = "Net 14 days",
  val paymentReference: String = "",
  val bankDetails: BankDetails = BankDetails(),
)

@Serializable
data class InvoiceReferences(
  val buyerReference: String = "",
  val purchaseOrderNumber: String = "",
  val contractNumber: String = "",
  val projectReference: String = "",
  val precedingInvoiceNumber: String = "",
  val placeOfSupply: String = "",
  val reverseChargeApplicable: Boolean = false,
  val indiaIrn: String = "",
  val indiaAckNumber: String = "",
  val indiaAckDate: String = "",
  val indiaQrPayload: String = "",
)

@Serializable
data class InvoiceAttachment(
  val id: String = UUID.randomUUID().toString(),
  val fileName: String,
  val mimeType: String,
  val localPath: String,
  val description: String = "",
)

@Serializable
data class InvoiceStyleConfig(
  val templateId: InvoiceTemplateId = InvoiceTemplateId.MODERN,
  val customVisualTemplateId: String? = null,
  val accentColorHex: String = "#1D4ED8",
  val fontFamily: InvoiceFontFamily = InvoiceFontFamily.SANS,
  val showUpiQrCode: Boolean = true,
  val showAmountInWords: Boolean = true,
  val showSignature: Boolean = true,
  val signatureImagePath: String? = null,
  val signatureCaption: String = "Authorized Signatory",
)

@Serializable
data class InvoiceDocument(
  val id: String = UUID.randomUUID().toString(),
  val type: InvoiceType = InvoiceType.INVOICE,
  val status: InvoiceStatus = InvoiceStatus.DRAFT,
  val invoiceNumber: String = "INV-2026-0001",
  val issueDate: String = "2026-05-01",
  val dueDate: String = "2026-05-15",
  val deliveryDate: String = "",
  val currencyCode: String = "EUR",
  val languageTag: String = "en",
  val taxRegime: TaxRegime = TaxRegime.STANDARD_VAT,
  val seller: PartyInfo = PartyInfo(),
  val buyer: PartyInfo = PartyInfo(),
  val lineItems: List<InvoiceLineItem> = emptyList(),
  val documentAllowancesCharges: List<DocumentAllowanceCharge> = emptyList(),
  val taxBreakdown: List<TaxBreakdownLine> = emptyList(),
  val totals: InvoiceTotals = InvoiceTotals(),
  val paidAmount: MoneyDecimal = BigDecimal.ZERO,
  val payment: PaymentDetails = PaymentDetails(),
  val references: InvoiceReferences = InvoiceReferences(),
  val notes: String = "",
  val footer: String = "",
  val attachments: List<InvoiceAttachment> = emptyList(),
  val style: InvoiceStyleConfig = InvoiceStyleConfig(),
  val createdAtMillis: Long = System.currentTimeMillis(),
  val updatedAtMillis: Long = System.currentTimeMillis(),
)

// ==================== VISUAL LAYOUT TEMPLATE MODEL (TOOL 2) ====================

@Serializable
enum class VisualBlockType(val label: String) {
  LOGO("Logo"),
  SELLER("Seller Info"),
  BUYER("Buyer Info"),
  META_TABLE("Invoice Meta"),
  ITEMS_TABLE("Items Table"),
  TOTALS("Totals Summary"),
  PAYMENT_INFO("Payment & Bank"),
  UPI_QR("UPI / Payment QR"),
  NOTES("Notes"),
  FOOTER("Footer"),
  FREE_TEXT("Free Text"),
  IMAGE("Custom Image"),
  DIVIDER_LINE("Divider Line"),
}

@Serializable
data class VisualTableColumnConfig(
  val key: String,
  val label: String,
  val widthWeight: Float,
  val visible: Boolean = true,
)

@Serializable
data class VisualInvoiceBlock(
  val id: String = UUID.randomUUID().toString(),
  val type: VisualBlockType,
  val xFraction: Float,
  val yFraction: Float,
  val widthFraction: Float,
  val heightFraction: Float,
  val title: String = "",
  val customText: String = "",
  val imagePath: String? = null,
  val fontSizePt: Float = 9.5f,
  val bold: Boolean = false,
  val textColorHex: String = "#111827",
  val backgroundColorHex: String = "",
  val borderColorHex: String = "",
  val showBorder: Boolean = false,
  val align: String = "LEFT",
  val tableColumns: List<VisualTableColumnConfig> = defaultTableColumns(),
) {
  companion object {
    fun defaultTableColumns(): List<VisualTableColumnConfig> = listOf(
      VisualTableColumnConfig("index", "#", 0.06f, true),
      VisualTableColumnConfig("description", "Description", 0.36f, true),
      VisualTableColumnConfig("hsn", "HSN/SAC", 0.11f, false),
      VisualTableColumnConfig("qty", "Qty", 0.10f, true),
      VisualTableColumnConfig("unitPrice", "Rate", 0.14f, true),
      VisualTableColumnConfig("tax", "Tax", 0.10f, true),
      VisualTableColumnConfig("amount", "Amount", 0.13f, true),
    )
  }
}

@Serializable
data class VisualInvoiceTemplate(
  val id: String = UUID.randomUUID().toString(),
  val name: String = "Custom Studio Layout",
  val accentColorHex: String = "#1D4ED8",
  val snapGridFraction: Float = 0.02f,
  val blocks: List<VisualInvoiceBlock> = defaultBlocks(),
  val updatedAtMillis: Long = System.currentTimeMillis(),
) {
  companion object {
    fun defaultBlocks(): List<VisualInvoiceBlock> = listOf(
      VisualInvoiceBlock("blk_logo", VisualBlockType.LOGO, 0.06f, 0.04f, 0.22f, 0.08f, title = "Company Logo"),
      VisualInvoiceBlock("blk_meta", VisualBlockType.META_TABLE, 0.56f, 0.04f, 0.38f, 0.12f, title = "Invoice Details", showBorder = true, borderColorHex = "#CBD5E1"),
      VisualInvoiceBlock("blk_seller", VisualBlockType.SELLER, 0.06f, 0.14f, 0.42f, 0.14f, title = "From"),
      VisualInvoiceBlock("blk_buyer", VisualBlockType.BUYER, 0.52f, 0.18f, 0.42f, 0.14f, title = "Bill To", showBorder = true, borderColorHex = "#E2E8F0"),
      VisualInvoiceBlock("blk_line", VisualBlockType.DIVIDER_LINE, 0.06f, 0.33f, 0.88f, 0.01f, borderColorHex = "#1D4ED8"),
      VisualInvoiceBlock("blk_items", VisualBlockType.ITEMS_TABLE, 0.06f, 0.35f, 0.88f, 0.30f, title = "Line Items", showBorder = true, borderColorHex = "#CBD5E1"),
      VisualInvoiceBlock("blk_payment", VisualBlockType.PAYMENT_INFO, 0.06f, 0.67f, 0.46f, 0.14f, title = "Payment Information"),
      VisualInvoiceBlock("blk_totals", VisualBlockType.TOTALS, 0.56f, 0.67f, 0.38f, 0.15f, title = "Summary", showBorder = true, borderColorHex = "#CBD5E1"),
      VisualInvoiceBlock("blk_notes", VisualBlockType.NOTES, 0.06f, 0.83f, 0.88f, 0.07f, title = "Notes & Terms"),
      VisualInvoiceBlock("blk_footer", VisualBlockType.FOOTER, 0.06f, 0.92f, 0.88f, 0.04f, align = "CENTER", fontSizePt = 8f, textColorHex = "#64748B"),
    )
  }
}
