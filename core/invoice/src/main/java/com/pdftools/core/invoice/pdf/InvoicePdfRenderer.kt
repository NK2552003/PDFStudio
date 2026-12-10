package com.pdftools.core.invoice.pdf

import android.content.Context
import com.pdftools.core.invoice.engine.AmountInWords
import com.pdftools.core.invoice.engine.IndiaGstHelper
import com.pdftools.core.invoice.engine.MoneyMath
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceFontFamily
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceTemplateId
import com.pdftools.core.invoice.model.TaxRegime
import com.pdftools.core.invoice.model.VisualBlockType
import com.pdftools.core.invoice.model.VisualInvoiceBlock
import com.pdftools.core.invoice.model.VisualInvoiceTemplate
import com.pdftools.core.invoice.model.VisualTableColumnConfig
import com.pdftools.core.pdf.UnicodeFontLoader
import com.pdftools.core.pdf.usecase.QrCodeUseCase
import com.pdftools.core.pdf.usecase.QrErrorCorrection
import com.pdftools.core.pdf.usecase.QrRenderOptions
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.math.BigDecimal
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min

/**
 * Pure on-device A4 invoice PDF renderer built on PDFBox-Android with:
 * - Embedded Unicode TrueType fonts (Noto Sans + Devanagari + Arabic + CJK fallbacks)
 * - 5 built-in templates (Classic, Modern, Minimal, Compact, India GST) + Custom Visual drag-and-drop template
 * - Automatic multi-page pagination with repeating table headers
 * - Crisp vector QR code rendering for UPI / IRN payment payloads via [QrCodeUseCase]
 * - Strict BigDecimal consistency check via [TaxEngine]
 */
@Singleton
class InvoicePdfRenderer @Inject constructor() {

  private val qrCodeUseCase = QrCodeUseCase()

  private class FontBundle(
    val document: PDDocument,
    val primaryFont: PDFont,
    val boldFont: PDFont,
    val scriptFonts: Map<String, PDFont>,
  ) {
    fun fontForChar(ch: Char, bold: Boolean): PDFont {
      val code = ch.code
      val key = when {
        code in 0x0900..0x097F || code in 0xA8E0..0xA8FF -> "noto_sans_devanagari.ttf"
        code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF -> "noto_sans_arabic.ttf"
        code in 0x3000..0x30FF || code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xAC00..0xD7AF -> "noto_sans_jp.ttf"
        else -> null
      }
      if (key != null) {
        scriptFonts[key]?.let { return it }
      }
      return if (bold) boldFont else primaryFont
    }

    fun canEncode(font: PDFont, text: String): Boolean =
      runCatching { font.encode(text); true }.getOrDefault(false)

    fun safeText(font: PDFont, raw: String): String {
      val sb = StringBuilder(raw.length)
      for (ch in raw) {
        if (ch.code < 0x20) continue
        val s = ch.toString()
        if (canEncode(font, s)) {
          sb.append(ch)
        } else if (ch == '₹') {
          sb.append("Rs.")
        } else if (ch == '€') {
          sb.append("EUR ")
        } else if (ch == '£') {
          sb.append("GBP ")
        } else if (ch == '—' || ch == '–') {
          sb.append('-')
        } else if (ch.isWhitespace()) {
          sb.append(' ')
        }
      }
      return sb.toString()
    }

    fun measureWidth(text: String, fontSize: Float, bold: Boolean): Float {
      if (text.isEmpty()) return 0f
      var total = 0f
      for ((font, seg) in splitByScript(text, bold)) {
        val clean = safeText(font, seg)
        if (clean.isEmpty()) continue
        total += runCatching { font.getStringWidth(clean) / 1000f * fontSize }.getOrDefault(clean.length * fontSize * 0.52f)
      }
      return total
    }

    fun splitByScript(text: String, bold: Boolean): List<Pair<PDFont, String>> {
      if (text.isEmpty()) return emptyList()
      val out = mutableListOf<Pair<PDFont, String>>()
      var curFont = fontForChar(text[0], bold)
      val sb = StringBuilder()
      for (ch in text) {
        val nextFont = if (ch.isWhitespace()) curFont else fontForChar(ch, bold)
        if (nextFont !== curFont && sb.isNotEmpty()) {
          out += curFont to sb.toString()
          sb.clear()
          curFont = nextFont
        }
        sb.append(ch)
      }
      if (sb.isNotEmpty()) out += curFont to sb.toString()
      return out
    }
  }

  suspend fun renderToFile(
    rawDoc: InvoiceDocument,
    outputFile: File,
    context: Context? = null,
    visualTemplate: VisualInvoiceTemplate? = null,
    strictConsistencyCheck: Boolean = false,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File = withContext(Dispatchers.IO) {
    onProgress(0.10f, "Verifying invoice totals…")
    val doc = if (strictConsistencyCheck) TaxEngine.assertConsistent(rawDoc) else TaxEngine.recalculate(rawDoc)
    outputFile.parentFile?.mkdirs()

    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { pd ->
      pd.documentInformation.apply {
        title = "${doc.type.label} ${doc.invoiceNumber}"
        author = doc.seller.name
        subject = "${doc.type.label} for ${doc.buyer.name}"
        creator = "PDF Tools Android"
      }

      onProgress(0.25f, "Loading embedded Unicode fonts…")
      val fonts = loadFontBundle(pd, context, doc.style.fontFamily)

      onProgress(0.50f, "Laying out ${doc.style.templateId.label} template…")
      if (doc.style.templateId == InvoiceTemplateId.CUSTOM_VISUAL && visualTemplate != null) {
        renderVisualTemplate(pd, doc, visualTemplate, fonts)
      } else {
        renderStandardTemplate(pd, doc, fonts)
      }

      onProgress(0.88f, "Saving invoice PDF…")
      pd.save(outputFile)
    }
    onProgress(1f, "Done")
    outputFile
  }

  private fun loadFontBundle(
    pd: PDDocument,
    context: Context?,
    family: InvoiceFontFamily,
  ): FontBundle {
    val bytesMap = UnicodeFontLoader.loadFontBytes(context)
    val scriptFonts = mutableMapOf<String, PDFont>()
    for ((name, bytes) in bytesMap) {
      runCatching {
        PDType0Font.load(pd, ByteArrayInputStream(bytes), true)
      }.getOrNull()?.let { scriptFonts[name] = it }
    }

    val latinType0 = scriptFonts["noto_sans.ttf"]
    val primary: PDFont = when {
      latinType0 != null -> latinType0
      family == InvoiceFontFamily.SERIF -> PDType1Font.TIMES_ROMAN
      family == InvoiceFontFamily.MONO -> PDType1Font.COURIER
      else -> PDType1Font.HELVETICA
    }
    val bold: PDFont = when {
      latinType0 != null -> latinType0
      family == InvoiceFontFamily.SERIF -> PDType1Font.TIMES_BOLD
      family == InvoiceFontFamily.MONO -> PDType1Font.COURIER_BOLD
      else -> PDType1Font.HELVETICA_BOLD
    }
    return FontBundle(pd, primary, bold, scriptFonts)
  }

  private fun fmtMoney(amount: BigDecimal, currencyCode: String): String =
    MoneyMath.formatAmount(amount, currencyCode, useAsciiCodeInsteadOfSymbol = true)

  private fun fmtPlain(amount: BigDecimal, currencyCode: String): String =
    MoneyMath.round(amount, currencyCode).toPlainString()

  // ==================== STANDARD 5 TEMPLATES ====================

  private fun renderStandardTemplate(
    pd: PDDocument,
    doc: InvoiceDocument,
    fonts: FontBundle,
  ) {
    val pageRect = PDRectangle.A4
    val pageW = pageRect.width
    val pageH = pageRect.height
    val compact = doc.style.templateId == InvoiceTemplateId.COMPACT
    val margin = if (compact) 32f else 42f
    val contentW = pageW - margin * 2f
    val accent = parseHexColor(doc.style.accentColorHex, 0x1D4ED8)
    val ink = 0x111827
    val muted = 0x475569
    val lineColor = 0xCBD5E1
    val softBg = 0xF8FAFC
    val isIndiaGst = doc.style.templateId == InvoiceTemplateId.INDIA_GST || doc.taxRegime == TaxRegime.INDIA_GST

    var page = PDPage(pageRect)
    pd.addPage(page)
    var cs = PDPageContentStream(pd, page)
    var cursorY = pageH - margin

    fun newPage(drawContinuationHeader: Boolean = true) {
      drawPageFooter(cs, doc, fonts, margin, pageW, pd.numberOfPages, muted, lineColor)
      cs.close()
      page = PDPage(pageRect)
      pd.addPage(page)
      cs = PDPageContentStream(pd, page)
      cursorY = pageH - margin
      if (drawContinuationHeader) {
        drawText(cs, fonts, "${doc.type.label} ${doc.invoiceNumber} (continued)", margin, cursorY, 8.5f, true, muted)
        cursorY -= 14f
        drawHLine(cs, margin, margin + contentW, cursorY, lineColor, 0.6f)
        cursorY -= 12f
      }
    }

    try {
      // 1. Header per template style
      when (doc.style.templateId) {
        InvoiceTemplateId.MODERN -> {
          val bannerH = 82f
          fillRect(cs, 0f, pageH - bannerH, pageW, bannerH, accent)
          var logoEndX = margin
          loadImage(pd, doc.seller.logoImagePath)?.let { img ->
            val maxH = 44f
            val ratio = img.width.toFloat() / img.height.coerceAtLeast(1)
            val drawW = min(96f, maxH * ratio)
            val drawH = drawW / ratio.coerceAtLeast(0.1f)
            cs.drawImage(img, margin, pageH - bannerH + (bannerH - drawH) / 2f, drawW, drawH)
            logoEndX = margin + drawW + 12f
          }
          drawText(cs, fonts, doc.seller.name.ifBlank { "Seller" }, logoEndX, pageH - 34f, 16f, true, 0xFFFFFF)
          val sub = listOfNotNull(
            doc.seller.email.takeIf { it.isNotBlank() },
            doc.seller.phone.takeIf { it.isNotBlank() },
          ).joinToString("  •  ")
          if (sub.isNotBlank()) drawText(cs, fonts, sub, logoEndX, pageH - 52f, 8.5f, false, 0xE2E8F0)
          drawTextRight(cs, fonts, doc.type.label.uppercase(), pageW - margin, pageH - 34f, 15f, true, 0xFFFFFF)
          drawTextRight(cs, fonts, "#${doc.invoiceNumber}", pageW - margin, pageH - 52f, 10f, false, 0xE2E8F0)
          cursorY = pageH - bannerH - 22f
        }
        InvoiceTemplateId.MINIMAL -> {
          drawText(cs, fonts, doc.seller.name.ifBlank { "Seller" }, margin, cursorY, 15f, true, ink)
          drawTextRight(cs, fonts, doc.type.label, pageW - margin, cursorY, 16f, true, accent)
          cursorY -= 16f
          drawTextRight(cs, fonts, doc.invoiceNumber, pageW - margin, cursorY, 9.5f, false, muted)
          cursorY -= 12f
          drawHLine(cs, margin, margin + contentW, cursorY, accent, 1.2f)
          cursorY -= 18f
        }
        InvoiceTemplateId.INDIA_GST -> {
          fillRect(cs, margin, cursorY - 40f, contentW, 46f, softBg)
          strokeRect(cs, margin, cursorY - 40f, contentW, 46f, accent, 1f)
          var textStartX = margin + 10f
          loadImage(pd, doc.seller.logoImagePath)?.let { img ->
            val h = 34f
            val w = min(72f, h * (img.width.toFloat() / img.height.coerceAtLeast(1)))
            cs.drawImage(img, margin + 8f, cursorY - 34f, w, h)
            textStartX = margin + w + 16f
          }
          drawText(cs, fonts, doc.seller.name.ifBlank { "Supplier" }, textStartX, cursorY - 12f, 13.5f, true, ink)
          val gstLine = buildString {
            if (doc.seller.gstin.isNotBlank()) append("GSTIN: ${doc.seller.gstin}")
            val st = doc.seller.resolvedIndiaStateCode()
            if (st.isNotBlank()) {
              if (isNotEmpty()) append("  |  ")
              append("State: $st-${IndiaGstHelper.STATE_CODES[st] ?: doc.seller.address.stateOrRegion}")
            }
          }
          if (gstLine.isNotBlank()) drawText(cs, fonts, gstLine, textStartX, cursorY - 28f, 8.5f, true, accent)
          drawTextRight(cs, fonts, doc.type.label.uppercase(), pageW - margin - 10f, cursorY - 12f, 12.5f, true, accent)
          drawTextRight(cs, fonts, "No: ${doc.invoiceNumber}", pageW - margin - 10f, cursorY - 28f, 9f, false, muted)
          cursorY -= 54f
        }
        else -> {
          var startX = margin
          loadImage(pd, doc.seller.logoImagePath)?.let { img ->
            val h = if (compact) 30f else 40f
            val w = min(84f, h * (img.width.toFloat() / img.height.coerceAtLeast(1)))
            cs.drawImage(img, margin, cursorY - h + 10f, w, h)
            startX = margin + w + 10f
          }
          drawText(cs, fonts, doc.seller.name.ifBlank { "Seller" }, startX, cursorY, if (compact) 13f else 16f, true, ink)
          drawTextRight(cs, fonts, doc.type.label.uppercase(), pageW - margin, cursorY, if (compact) 13f else 16f, true, accent)
          cursorY -= if (compact) 14f else 18f
          drawTextRight(cs, fonts, "Invoice #: ${doc.invoiceNumber}", pageW - margin, cursorY, 9.5f, true, ink)
          cursorY -= 12f
          drawHLine(cs, margin, margin + contentW, cursorY, accent, 1.5f)
          cursorY -= 14f
        }
      }

      // 2. Party addresses & Metadata block
      val colW = (contentW - 20f) / 2f
      val rightColX = margin + colW + 20f
      val startY = cursorY

      var leftY = startY
      drawText(cs, fonts, "FROM", margin, leftY, 7.5f, true, accent)
      leftY -= 11f
      leftY = drawWrappedBlock(cs, fonts, formatPartyBlock(doc.seller), margin, leftY, colW, if (compact) 8f else 8.8f, ink, 11.5f)
      leftY -= 8f
      drawText(cs, fonts, "BILL TO", margin, leftY, 7.5f, true, accent)
      leftY -= 11f
      leftY = drawWrappedBlock(cs, fonts, formatPartyBlock(doc.buyer), margin, leftY, colW, if (compact) 8f else 8.8f, ink, 11.5f)

      var rightY = startY
      val metaRows = buildList {
        add("Invoice Number" to doc.invoiceNumber)
        add("Issue Date" to doc.issueDate)
        if (doc.dueDate.isNotBlank()) add("Due Date" to doc.dueDate)
        if (doc.deliveryDate.isNotBlank()) add("Delivery Date" to doc.deliveryDate)
        add("Currency" to doc.currencyCode)
        if (doc.references.purchaseOrderNumber.isNotBlank()) add("PO Number" to doc.references.purchaseOrderNumber)
        if (doc.references.buyerReference.isNotBlank()) add("Buyer Ref" to doc.references.buyerReference)
        if (doc.references.precedingInvoiceNumber.isNotBlank()) add("Ref Invoice" to doc.references.precedingInvoiceNumber)
        if (isIndiaGst) {
          val pos = doc.references.placeOfSupply.ifBlank {
            val st = doc.buyer.resolvedIndiaStateCode()
            if (st.isNotBlank()) "$st-${IndiaGstHelper.STATE_CODES[st].orEmpty()}" else ""
          }
          if (pos.isNotBlank()) add("Place of Supply" to pos)
          add("Supply Type" to if (doc.totals.isIntraStateGst) "Intra-State (CGST+SGST)" else "Inter-State (IGST)")
          if (doc.references.reverseChargeApplicable) add("Reverse Charge" to "Yes (Applicable)")
        }
      }
      val rowH = if (compact) 13f else 15f
      val boxH = metaRows.size * rowH + 12f
      fillRect(cs, rightColX, rightY - boxH + 8f, colW, boxH, softBg)
      strokeRect(cs, rightColX, rightY - boxH + 8f, colW, boxH, lineColor, 0.7f)
      var my = rightY - 6f
      for ((k, v) in metaRows) {
        drawText(cs, fonts, k, rightColX + 8f, my, 8f, false, muted)
        drawTextRight(cs, fonts, v, rightColX + colW - 8f, my, 8.2f, true, ink)
        my -= rowH
      }
      rightY -= (boxH + 6f)

      cursorY = min(leftY, rightY) - 12f

      // 3. Line items table
      val showHsn = isIndiaGst || doc.lineItems.any { it.hsnSacCode.isNotBlank() }
      val columns = buildList {
        add(Triple("#", 0.05f, "LEFT"))
        add(Triple("Item & Description", if (showHsn) 0.34f else 0.44f, "LEFT"))
        if (showHsn) add(Triple("HSN/SAC", 0.11f, "LEFT"))
        add(Triple("Qty", 0.10f, "RIGHT"))
        add(Triple("Rate", 0.14f, "RIGHT"))
        add(Triple("Tax", 0.10f, "RIGHT"))
        add(Triple("Amount", 0.16f, "RIGHT"))
      }

      fun drawTableHeader() {
        val headerH = if (compact) 18f else 22f
        fillRect(cs, margin, cursorY - headerH + 6f, contentW, headerH, accent)
        var x = margin
        for ((label, weight, align) in columns) {
          val w = contentW * weight
          if (align == "RIGHT") {
            drawTextRight(cs, fonts, label, x + w - 5f, cursorY - headerH + 12f, 8f, true, 0xFFFFFF)
          } else {
            drawText(cs, fonts, label, x + 5f, cursorY - headerH + 12f, 8f, true, 0xFFFFFF)
          }
          x += w
        }
        cursorY -= (headerH + 2f)
      }

      if (cursorY < margin + 120f) newPage(drawContinuationHeader = true)
      drawTableHeader()

      val itemFontSize = if (compact) 7.8f else 8.6f
      val lineStep = if (compact) 10f else 11.5f
      doc.lineItems.forEachIndexed { idx, item ->
        val descLines = wrapText(
          fonts,
          buildString {
            append(item.name.ifBlank { item.description })
            if (item.name.isNotBlank() && item.description.isNotBlank() && item.description != item.name) {
              append("\n").append(item.description)
            }
          },
          contentW * columns[1].second - 10f,
          itemFontSize,
          false,
        ).ifEmpty { listOf("-") }
        val neededH = max(if (compact) 16f else 20f, descLines.size * lineStep + 8f)
        if (cursorY - neededH < margin + 52f) {
          newPage(drawContinuationHeader = true)
          drawTableHeader()
        }
        if (idx % 2 == 1) {
          fillRect(cs, margin, cursorY - neededH + 4f, contentW, neededH, softBg)
        }
        val lineNet = TaxEngine.computeLineNet(item, doc.currencyCode)
        var x = margin
        var colIdx = 0
        fun nextColW() = contentW * columns[colIdx++].second

        val wIdx = nextColW()
        drawText(cs, fonts, "${idx + 1}", x + 5f, cursorY - 9f, itemFontSize, false, muted)
        x += wIdx

        val wDesc = nextColW()
        var dy = cursorY - 9f
        descLines.forEachIndexed { lineI, textLine ->
          drawText(cs, fonts, textLine, x + 5f, dy, itemFontSize, lineI == 0 && item.name.isNotBlank(), if (lineI == 0) ink else muted)
          dy -= lineStep
        }
        x += wDesc

        if (showHsn) {
          val wHsn = nextColW()
          drawText(cs, fonts, item.hsnSacCode.ifBlank { "-" }, x + 5f, cursorY - 9f, itemFontSize, false, muted)
          x += wHsn
        }

        val wQty = nextColW()
        val qtyStr = "${item.quantity.stripTrailingZeros().toPlainString()} ${item.unitLabel}".trim()
        drawTextRight(cs, fonts, qtyStr, x + wQty - 5f, cursorY - 9f, itemFontSize, false, ink)
        x += wQty

        val wRate = nextColW()
        drawTextRight(cs, fonts, fmtPlain(item.unitPrice, doc.currencyCode), x + wRate - 5f, cursorY - 9f, itemFontSize, false, ink)
        x += wRate

        val wTax = nextColW()
        val taxStr = if (item.taxCategory.requiresZeroRate || doc.taxRegime == TaxRegime.NONE) {
          "${item.taxCategory.code} 0%"
        } else {
          "${item.taxRatePercent.stripTrailingZeros().toPlainString()}%"
        }
        drawTextRight(cs, fonts, taxStr, x + wTax - 5f, cursorY - 9f, itemFontSize, false, muted)
        x += wTax

        val wAmt = nextColW()
        drawTextRight(cs, fonts, fmtPlain(lineNet, doc.currencyCode), x + wAmt - 5f, cursorY - 9f, itemFontSize, true, ink)

        cursorY -= neededH
        drawHLine(cs, margin, margin + contentW, cursorY + 4f, lineColor, 0.4f)
      }

      cursorY -= 12f
      if (cursorY < margin + 175f) newPage(drawContinuationHeader = true)

      // 4. Tax Breakdown + Totals + Payment/QR Block
      val summaryTopY = cursorY
      val totalsW = contentW * 0.44f
      val totalsX = margin + contentW - totalsW
      val leftBlockW = contentW - totalsW - 18f

      val totalRows = buildList {
        add(Triple("Subtotal (Net)", fmtMoney(doc.totals.netTotal, doc.currencyCode), false))
        if (doc.totals.documentAllowanceTotal > BigDecimal.ZERO) {
          add(Triple("Document Discount", "-${fmtMoney(doc.totals.documentAllowanceTotal, doc.currencyCode)}", false))
        }
        if (doc.totals.documentChargeTotal > BigDecimal.ZERO) {
          add(Triple("Additional Charges", fmtMoney(doc.totals.documentChargeTotal, doc.currencyCode), false))
        }
        if (isIndiaGst) {
          if (doc.totals.isIntraStateGst) {
            add(Triple("CGST", fmtMoney(doc.totals.cgstTotal, doc.currencyCode), false))
            add(Triple("SGST", fmtMoney(doc.totals.sgstTotal, doc.currencyCode), false))
          } else {
            add(Triple("IGST", fmtMoney(doc.totals.igstTotal, doc.currencyCode), false))
          }
        } else {
          for (tb in doc.taxBreakdown) {
            val label = "Tax (${tb.category.code} ${tb.ratePercent.stripTrailingZeros().toPlainString()}%)"
            add(Triple(label, fmtMoney(tb.taxAmount, doc.currencyCode), false))
          }
        }
        add(Triple("Grand Total", fmtMoney(doc.totals.grossTotal, doc.currencyCode), true))
        if (doc.totals.paidAmount > BigDecimal.ZERO) {
          add(Triple("Paid", fmtMoney(doc.totals.paidAmount, doc.currencyCode), false))
          add(Triple("Amount Due", fmtMoney(doc.totals.amountDue, doc.currencyCode), true))
        }
      }

      var ty = summaryTopY
      for ((label, value, isBold) in totalRows) {
        if (isBold && label == "Grand Total") {
          fillRect(cs, totalsX, ty - 14f, totalsW, 20f, accent)
          drawText(cs, fonts, label, totalsX + 8f, ty - 8f, 9.5f, true, 0xFFFFFF)
          drawTextRight(cs, fonts, value, totalsX + totalsW - 8f, ty - 8f, 10f, true, 0xFFFFFF)
          ty -= 24f
        } else {
          drawText(cs, fonts, label, totalsX + 8f, ty - 6f, 8.5f, isBold, if (isBold) ink else muted)
          drawTextRight(cs, fonts, value, totalsX + totalsW - 8f, ty - 6f, 8.8f, isBold, ink)
          ty -= 15f
        }
      }

      var ly = summaryTopY
      if (doc.style.showAmountInWords) {
        val words = AmountInWords.format(doc.totals.grossTotal, doc.currencyCode)
        drawText(cs, fonts, "AMOUNT IN WORDS", margin, ly - 4f, 7.5f, true, accent)
        ly -= 14f
        ly = drawWrappedBlock(cs, fonts, words, margin, ly, leftBlockW, 8.2f, ink, 11f)
        ly -= 8f
      }

      val bank = doc.payment.bankDetails.takeIf {
        it.iban.isNotBlank() || it.accountNumber.isNotBlank() || it.upiId.isNotBlank() || it.bankName.isNotBlank()
      } ?: doc.seller.bankDetails

      val payLines = buildList {
        if (doc.payment.paymentTermsText.isNotBlank()) add("Terms: ${doc.payment.paymentTermsText}")
        if (bank.bankName.isNotBlank()) add("Bank: ${bank.bankName}${if (bank.branchName.isNotBlank()) " (${bank.branchName})" else ""}")
        if (bank.iban.isNotBlank()) add("IBAN: ${bank.iban}${if (bank.bic.isNotBlank()) "  BIC: ${bank.bic}" else ""}")
        if (bank.accountNumber.isNotBlank()) add("A/C: ${bank.accountNumber}${if (bank.ifscCode.isNotBlank()) "  IFSC: ${bank.ifscCode}" else ""}")
        if (bank.upiId.isNotBlank()) add("UPI ID: ${bank.upiId}")
        if (bank.cardPaymentLinkText.isNotBlank()) add("Pay Online: ${bank.cardPaymentLinkText}")
      }

      val qrPayload = when {
        doc.references.indiaQrPayload.isNotBlank() -> doc.references.indiaQrPayload
        doc.style.showUpiQrCode && bank.upiId.isNotBlank() ->
          IndiaGstHelper.buildUpiPaymentUri(bank.upiId, doc.seller.name, doc.totals.amountDue, doc.invoiceNumber)
        else -> ""
      }

      if (payLines.isNotEmpty() || qrPayload.isNotBlank()) {
        drawText(cs, fonts, "PAYMENT DETAILS", margin, ly - 2f, 7.5f, true, accent)
        ly -= 12f
        val qrSize = 68f
        val textW = if (qrPayload.isNotBlank()) leftBlockW - qrSize - 10f else leftBlockW
        val payStartY = ly
        if (payLines.isNotEmpty()) {
          ly = drawWrappedBlock(cs, fonts, payLines.joinToString("\n"), margin, ly, textW, 8f, ink, 11f)
        }
        if (qrPayload.isNotBlank()) {
          val qrX = margin + leftBlockW - qrSize
          val qrY = payStartY - qrSize + 6f
          drawVectorQr(cs, qrPayload, qrX, qrY, qrSize)
          drawText(cs, fonts, if (doc.references.indiaQrPayload.isNotBlank()) "GST e-Invoice QR" else "Scan UPI to Pay", qrX + 2f, qrY - 9f, 6.8f, true, muted)
          ly = min(ly, qrY - 14f)
        }
      }

      if (isIndiaGst && (doc.references.indiaIrn.isNotBlank() || doc.references.indiaAckNumber.isNotBlank())) {
        ly -= 6f
        drawText(cs, fonts, "E-INVOICE IRN DETAILS", margin, ly, 7.5f, true, accent)
        ly -= 11f
        val irnText = buildList {
          if (doc.references.indiaIrn.isNotBlank()) add("IRN: ${doc.references.indiaIrn}")
          if (doc.references.indiaAckNumber.isNotBlank()) add("Ack No: ${doc.references.indiaAckNumber}  Date: ${doc.references.indiaAckDate}")
        }.joinToString("\n")
        ly = drawWrappedBlock(cs, fonts, irnText, margin, ly, leftBlockW, 7.5f, muted, 10f)
      }

      cursorY = min(ly, ty) - 14f

      if (doc.notes.isNotBlank()) {
        if (cursorY < margin + 70f) newPage(drawContinuationHeader = true)
        drawText(cs, fonts, "NOTES", margin, cursorY, 7.5f, true, accent)
        cursorY -= 11f
        cursorY = drawWrappedBlock(cs, fonts, doc.notes, margin, cursorY, contentW * 0.65f, 8.2f, muted, 11f)
      }

      if (doc.style.showSignature) {
        val sigBoxX = pageW - margin - 140f
        val sigBaseY = max(margin + 32f, min(cursorY + 12f, margin + 88f))
        loadImage(pd, doc.style.signatureImagePath)?.let { sigImg ->
          val h = 34f
          val w = min(120f, h * (sigImg.width.toFloat() / sigImg.height.coerceAtLeast(1)))
          cs.drawImage(sigImg, sigBoxX + (140f - w) / 2f, sigBaseY + 12f, w, h)
        }
        drawHLine(cs, sigBoxX, sigBoxX + 140f, sigBaseY + 8f, lineColor, 0.7f)
        drawTextRight(cs, fonts, doc.style.signatureCaption.ifBlank { "Authorized Signatory" }, sigBoxX + 140f, sigBaseY - 4f, 8f, false, muted)
      }

      drawPageFooter(cs, doc, fonts, margin, pageW, pd.numberOfPages, muted, lineColor)
    } finally {
      cs.close()
    }
  }

  // ==================== CUSTOM VISUAL TEMPLATE ====================

  private fun renderVisualTemplate(
    pd: PDDocument,
    doc: InvoiceDocument,
    template: VisualInvoiceTemplate,
    fonts: FontBundle,
  ) {
    val pageRect = PDRectangle.A4
    val pageW = pageRect.width
    val pageH = pageRect.height
    val accent = parseHexColor(template.accentColorHex, parseHexColor(doc.style.accentColorHex, 0x1D4ED8))
    val page = PDPage(pageRect)
    pd.addPage(page)

    PDPageContentStream(pd, page).use { cs ->
      for (block in template.blocks) {
        val x = block.xFraction.coerceIn(0f, 0.95f) * pageW
        val w = block.widthFraction.coerceIn(0.04f, 1f - block.xFraction) * pageW
        val h = block.heightFraction.coerceIn(0.008f, 0.95f) * pageH
        val yTop = pageH - (block.yFraction.coerceIn(0f, 0.96f) * pageH)
        val yBottom = (yTop - h).coerceAtLeast(12f)

        if (block.backgroundColorHex.isNotBlank()) {
          fillRect(cs, x, yBottom, w, h, parseHexColor(block.backgroundColorHex, 0xF8FAFC))
        }
        if (block.showBorder && block.type != VisualBlockType.DIVIDER_LINE) {
          strokeRect(cs, x, yBottom, w, h, parseHexColor(block.borderColorHex, 0xCBD5E1), 0.75f)
        }
        val textColor = parseHexColor(block.textColorHex, 0x111827)
        val pad = 5f
        val innerX = x + pad
        val innerW = (w - pad * 2f).coerceAtLeast(24f)
        var curY = yTop - pad - block.fontSizePt

        when (block.type) {
          VisualBlockType.DIVIDER_LINE -> drawHLine(cs, x, x + w, yTop - h / 2f, parseHexColor(block.borderColorHex, accent), 1.4f)
          VisualBlockType.LOGO -> {
            val img = loadImage(pd, doc.seller.logoImagePath ?: block.imagePath)
            if (img != null) {
              val ratio = img.width.toFloat() / img.height.coerceAtLeast(1)
              var drawW = innerW
              var drawH = drawW / ratio
              if (drawH > h - pad * 2f) {
                drawH = (h - pad * 2f).coerceAtLeast(12f)
                drawW = drawH * ratio
              }
              cs.drawImage(img, innerX, yBottom + (h - drawH) / 2f, drawW, drawH)
            } else {
              drawText(cs, fonts, doc.seller.name.ifBlank { block.title.ifBlank { "LOGO" } }, innerX, curY, block.fontSizePt + 3f, true, accent)
            }
          }
          VisualBlockType.IMAGE -> {
            val img = loadImage(pd, block.imagePath)
            if (img != null) {
              cs.drawImage(img, innerX, yBottom + pad, innerW, (h - pad * 2f).coerceAtLeast(12f))
            } else {
              drawText(cs, fonts, block.title.ifBlank { "[Image]" }, innerX, curY, block.fontSizePt, false, 0x64748B)
            }
          }
          VisualBlockType.SELLER -> {
            if (block.title.isNotBlank()) {
              drawText(cs, fonts, block.title.uppercase(), innerX, curY, 7.5f, true, accent)
              curY -= 11f
            }
            drawWrappedBlock(cs, fonts, formatPartyBlock(doc.seller), innerX, curY, innerW, block.fontSizePt, textColor, block.fontSizePt + 2.8f)
          }
          VisualBlockType.BUYER -> {
            if (block.title.isNotBlank()) {
              drawText(cs, fonts, block.title.uppercase(), innerX, curY, 7.5f, true, accent)
              curY -= 11f
            }
            drawWrappedBlock(cs, fonts, formatPartyBlock(doc.buyer), innerX, curY, innerW, block.fontSizePt, textColor, block.fontSizePt + 2.8f)
          }
          VisualBlockType.META_TABLE -> {
            val rows = listOf(
              doc.type.label to "#${doc.invoiceNumber}",
              "Issue Date" to doc.issueDate,
              "Due Date" to doc.dueDate,
              "Currency" to doc.currencyCode,
            )
            for ((k, v) in rows) {
              if (curY < yBottom + 4f) break
              drawText(cs, fonts, k, innerX, curY, block.fontSizePt, false, 0x475569)
              drawTextRight(cs, fonts, v, x + w - pad, curY, block.fontSizePt, true, textColor)
              curY -= (block.fontSizePt + 4f)
            }
          }
          VisualBlockType.ITEMS_TABLE -> renderVisualItemsTable(cs, doc, block, fonts, x, yTop, w, yBottom, accent, textColor)
          VisualBlockType.TOTALS -> {
            val rows = listOf(
              "Subtotal" to fmtMoney(doc.totals.netTotal, doc.currencyCode),
              "Tax" to fmtMoney(doc.totals.taxTotal, doc.currencyCode),
              "Total" to fmtMoney(doc.totals.grossTotal, doc.currencyCode),
              "Amount Due" to fmtMoney(doc.totals.amountDue, doc.currencyCode),
            )
            rows.forEachIndexed { idx, (k, v) ->
              if (curY >= yBottom + 4f) {
                val bold = idx >= 2
                drawText(cs, fonts, k, innerX, curY, block.fontSizePt, bold, if (bold) accent else textColor)
                drawTextRight(cs, fonts, v, x + w - pad, curY, block.fontSizePt, bold, textColor)
                curY -= (block.fontSizePt + 4.5f)
              }
            }
          }
          VisualBlockType.PAYMENT_INFO -> {
            if (block.title.isNotBlank()) {
              drawText(cs, fonts, block.title.uppercase(), innerX, curY, 7.5f, true, accent)
              curY -= 11f
            }
            val bank = doc.payment.bankDetails.takeIf { it.iban.isNotBlank() || it.accountNumber.isNotBlank() || it.upiId.isNotBlank() } ?: doc.seller.bankDetails
            val text = listOfNotNull(
              doc.payment.paymentTermsText.takeIf { it.isNotBlank() },
              bank.bankName.takeIf { it.isNotBlank() }?.let { "Bank: $it" },
              bank.iban.takeIf { it.isNotBlank() }?.let { "IBAN: $it" },
              bank.accountNumber.takeIf { it.isNotBlank() }?.let { "A/C: $it  IFSC: ${bank.ifscCode}" },
              bank.upiId.takeIf { it.isNotBlank() }?.let { "UPI: $it" },
            ).joinToString("\n")
            drawWrappedBlock(cs, fonts, text, innerX, curY, innerW, block.fontSizePt, textColor, block.fontSizePt + 2.5f)
          }
          VisualBlockType.UPI_QR -> {
            val upi = doc.payment.bankDetails.upiId.ifBlank { doc.seller.bankDetails.upiId }
            val payload = doc.references.indiaQrPayload.ifBlank {
              if (upi.isNotBlank()) IndiaGstHelper.buildUpiPaymentUri(upi, doc.seller.name, doc.totals.amountDue, doc.invoiceNumber)
              else "INVOICE:${doc.invoiceNumber}:${doc.totals.grossTotal.toPlainString()}:${doc.currencyCode}"
            }
            val side = min(innerW, h - pad * 2f).coerceAtLeast(28f)
            drawVectorQr(cs, payload, innerX + (innerW - side) / 2f, yBottom + (h - side) / 2f, side)
          }
          VisualBlockType.NOTES -> {
            if (block.title.isNotBlank()) {
              drawText(cs, fonts, block.title.uppercase(), innerX, curY, 7.5f, true, accent)
              curY -= 11f
            }
            drawWrappedBlock(cs, fonts, doc.notes.ifBlank { block.customText }, innerX, curY, innerW, block.fontSizePt, textColor, block.fontSizePt + 2.5f)
          }
          VisualBlockType.FOOTER -> {
            val txt = doc.footer.ifBlank { block.customText.ifBlank { "${doc.seller.name} • ${doc.invoiceNumber}" } }
            drawAlignedText(cs, fonts, txt, innerX, innerW, curY, block.fontSizePt, block.bold, textColor, block.align)
          }
          VisualBlockType.FREE_TEXT -> {
            val txt = block.customText.ifBlank { block.title }
            drawWrappedBlock(cs, fonts, txt, innerX, curY, innerW, block.fontSizePt, textColor, block.fontSizePt + 3f)
          }
        }
      }
    }
  }

  private fun renderVisualItemsTable(
    cs: PDPageContentStream,
    doc: InvoiceDocument,
    block: VisualInvoiceBlock,
    fonts: FontBundle,
    x: Float,
    yTop: Float,
    w: Float,
    yBottom: Float,
    accent: Int,
    textColor: Int,
  ) {
    val visibleCols = block.tableColumns.filter { it.visible }.ifEmpty { VisualInvoiceBlock.defaultTableColumns().filter { it.visible } }
    val totalWeight = visibleCols.sumOf { it.widthWeight.toDouble() }.toFloat().coerceAtLeast(0.01f)
    val headerH = 18f
    fillRect(cs, x, yTop - headerH, w, headerH, accent)
    var cx = x
    for (col in visibleCols) {
      val cw = w * (col.widthWeight / totalWeight)
      drawText(cs, fonts, col.label, cx + 4f, yTop - 12f, 7.8f, true, 0xFFFFFF)
      cx += cw
    }
    var ry = yTop - headerH - 12f
    for ((idx, item) in doc.lineItems.withIndex()) {
      if (ry < yBottom + 6f) break
      cx = x
      val lineNet = TaxEngine.computeLineNet(item, doc.currencyCode)
      for (col in visibleCols) {
        val cw = w * (col.widthWeight / totalWeight)
        val cell = cellValueForColumn(col, idx, item, lineNet, doc.currencyCode)
        drawText(cs, fonts, cell.take(36), cx + 4f, ry, 7.8f, false, textColor)
        cx += cw
      }
      ry -= 14f
    }
  }

  private fun cellValueForColumn(
    col: VisualTableColumnConfig,
    idx: Int,
    item: InvoiceLineItem,
    lineNet: BigDecimal,
    currency: String,
  ): String = when (col.key) {
    "index" -> "${idx + 1}"
    "description" -> item.name.ifBlank { item.description }
    "hsn" -> item.hsnSacCode.ifBlank { "-" }
    "qty" -> item.quantity.stripTrailingZeros().toPlainString()
    "unitPrice" -> fmtPlain(item.unitPrice, currency)
    "tax" -> "${item.taxRatePercent.stripTrailingZeros().toPlainString()}%"
    "amount" -> fmtPlain(lineNet, currency)
    else -> ""
  }

  // ==================== DRAWING HELPERS ====================

  private fun drawVectorQr(cs: PDPageContentStream, payload: String, x: Float, y: Float, sizePt: Float) {
    val matrix = runCatching {
      qrCodeUseCase.encodeMatrix(payload, QrRenderOptions(errorCorrection = QrErrorCorrection.M, quietZoneModules = 1))
    }.getOrNull() ?: return
    val cols = matrix.width
    val rows = matrix.height
    if (cols <= 0 || rows <= 0) return

    fillRect(cs, x, y, sizePt, sizePt, 0xFFFFFF)
    val cellW = sizePt / cols
    val cellH = sizePt / rows
    setFillColor(cs, 0x000000)
    for (r in 0 until rows) {
      for (c in 0 until cols) {
        if (matrix.get(c, r)) {
          val rx = x + c * cellW
          val ry = y + (rows - 1 - r) * cellH
          cs.addRect(rx, ry, cellW + 0.1f, cellH + 0.1f)
        }
      }
    }
    cs.fill()
  }

  private fun drawPageFooter(
    cs: PDPageContentStream,
    doc: InvoiceDocument,
    fonts: FontBundle,
    margin: Float,
    pageW: Float,
    pageNum: Int,
    muted: Int,
    lineColor: Int,
  ) {
    val footerY = 24f
    drawHLine(cs, margin, pageW - margin, footerY + 12f, lineColor, 0.5f)
    val leftText = doc.footer.ifBlank { "${doc.seller.name}  •  ${doc.invoiceNumber}" }
    drawText(cs, fonts, leftText.take(90), margin, footerY, 7.5f, false, muted)
    drawTextRight(cs, fonts, "Page $pageNum", pageW - margin, footerY, 7.5f, false, muted)
  }

  private fun formatPartyBlock(party: com.pdftools.core.invoice.model.PartyInfo): String =
    buildList {
      if (party.name.isNotBlank()) add(party.name)
      val addr = party.address.formattedMultiline()
      if (addr.isNotBlank()) add(addr)
      if (party.gstin.isNotBlank()) add("GSTIN: ${party.gstin}")
      if (party.vatId.isNotBlank()) add("VAT ID: ${party.vatId}")
      if (party.taxRegistrationId.isNotBlank()) add("Tax ID: ${party.taxRegistrationId}")
      if (party.email.isNotBlank()) add(party.email)
      if (party.phone.isNotBlank()) add(party.phone)
    }.joinToString("\n").ifBlank { "-" }

  private fun loadImage(pd: PDDocument, path: String?): PDImageXObject? {
    if (path.isNullOrBlank()) return null
    val f = File(path)
    if (!f.isFile || f.length() == 0L) return null
    return runCatching { PDImageXObject.createFromByteArray(pd, f.readBytes(), f.name) }.getOrNull()
  }

  private fun wrapText(
    fonts: FontBundle,
    text: String,
    maxWidth: Float,
    fontSize: Float,
    bold: Boolean,
  ): List<String> {
    val out = mutableListOf<String>()
    for (para in text.split('\n')) {
      val trimmed = para.trimEnd()
      if (trimmed.isEmpty()) {
        out += ""
        continue
      }
      val words = trimmed.split(Regex("\\s+"))
      val cur = StringBuilder()
      for (w in words) {
        val candidate = if (cur.isEmpty()) w else "$cur $w"
        if (fonts.measureWidth(candidate, fontSize, bold) <= maxWidth || cur.isEmpty()) {
          cur.clear()
          cur.append(candidate)
        } else {
          out += cur.toString()
          cur.clear()
          cur.append(w)
        }
      }
      if (cur.isNotEmpty()) out += cur.toString()
    }
    return out
  }

  private fun drawWrappedBlock(
    cs: PDPageContentStream,
    fonts: FontBundle,
    text: String,
    x: Float,
    startY: Float,
    maxWidth: Float,
    fontSize: Float,
    colorRgb: Int,
    lineHeight: Float,
  ): Float {
    var y = startY
    val lines = wrapText(fonts, text, maxWidth, fontSize, false)
    lines.forEachIndexed { idx, line ->
      drawText(cs, fonts, line, x, y, fontSize, idx == 0 && lines.size > 1, colorRgb)
      y -= lineHeight
    }
    return y
  }

  private fun drawAlignedText(
    cs: PDPageContentStream,
    fonts: FontBundle,
    text: String,
    x: Float,
    width: Float,
    y: Float,
    fontSize: Float,
    bold: Boolean,
    colorRgb: Int,
    align: String,
  ) {
    val tw = fonts.measureWidth(text, fontSize, bold)
    val startX = when (align.uppercase()) {
      "RIGHT" -> x + width - tw
      "CENTER" -> x + (width - tw) / 2f
      else -> x
    }
    drawText(cs, fonts, text, startX, y, fontSize, bold, colorRgb)
  }

  private fun drawTextRight(
    cs: PDPageContentStream,
    fonts: FontBundle,
    text: String,
    rightX: Float,
    y: Float,
    fontSize: Float,
    bold: Boolean,
    colorRgb: Int,
  ) {
    val w = fonts.measureWidth(text, fontSize, bold)
    drawText(cs, fonts, text, rightX - w, y, fontSize, bold, colorRgb)
  }

  private fun drawText(
    cs: PDPageContentStream,
    fonts: FontBundle,
    text: String,
    x: Float,
    y: Float,
    fontSize: Float,
    bold: Boolean,
    colorRgb: Int,
  ) {
    if (text.isEmpty()) return
    setFillColor(cs, colorRgb)
    var curX = x
    for ((font, seg) in fonts.splitByScript(text, bold)) {
      val clean = fonts.safeText(font, seg)
      if (clean.isEmpty()) continue
      cs.beginText()
      cs.setFont(font, fontSize)
      cs.newLineAtOffset(curX, y)
      cs.showText(clean)
      cs.endText()
      curX += runCatching { font.getStringWidth(clean) / 1000f * fontSize }.getOrDefault(clean.length * fontSize * 0.5f)
    }
  }

  private fun fillRect(cs: PDPageContentStream, x: Float, y: Float, w: Float, h: Float, rgb: Int) {
    setFillColor(cs, rgb)
    cs.addRect(x, y, w, h)
    cs.fill()
  }

  private fun strokeRect(cs: PDPageContentStream, x: Float, y: Float, w: Float, h: Float, rgb: Int, lineWidth: Float) {
    setStrokeColor(cs, rgb)
    cs.setLineWidth(lineWidth)
    cs.addRect(x, y, w, h)
    cs.stroke()
  }

  private fun drawHLine(cs: PDPageContentStream, x1: Float, x2: Float, y: Float, rgb: Int, lineWidth: Float) {
    setStrokeColor(cs, rgb)
    cs.setLineWidth(lineWidth)
    cs.moveTo(x1, y)
    cs.lineTo(x2, y)
    cs.stroke()
  }

  private fun setFillColor(cs: PDPageContentStream, rgb: Int) {
    cs.setNonStrokingColor(((rgb shr 16) and 0xFF) / 255f, ((rgb shr 8) and 0xFF) / 255f, (rgb and 0xFF) / 255f)
  }

  private fun setStrokeColor(cs: PDPageContentStream, rgb: Int) {
    cs.setStrokingColor(((rgb shr 16) and 0xFF) / 255f, ((rgb shr 8) and 0xFF) / 255f, (rgb and 0xFF) / 255f)
  }

  private fun parseHexColor(hex: String, fallback: Int): Int {
    val clean = hex.trim().removePrefix("#")
    return when (clean.length) {
      6 -> clean.toIntOrNull(16) ?: fallback
      8 -> clean.substring(2).toIntOrNull(16) ?: fallback
      else -> fallback
    }
  }
}
