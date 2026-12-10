package com.pdftools.feature.invoices

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backup
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.NotificationsActive
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.invoice.engine.AmountInWords
import com.pdftools.core.invoice.engine.IndiaGstHelper
import com.pdftools.core.invoice.engine.MoneyMath
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceFontFamily
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceStatus
import com.pdftools.core.invoice.model.InvoiceTemplateId
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.PartyInfo
import com.pdftools.core.invoice.model.TaxCategory
import com.pdftools.core.invoice.model.TaxRegime
import com.pdftools.core.invoice.model.VisualInvoiceTemplate
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.StickyBottomActionBar
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfInkSwatches
import java.math.BigDecimal
import java.util.UUID

private enum class InvoiceBuilderTab(val label: String) {
  EDITOR("Editor"),
  SAVED("Saved"),
  VAULT("Profiles & Backup"),
}

@Composable
fun CreateInvoiceScreen(
  uiState: InvoicesUiState,
  savedInvoices: List<InvoiceDocument>,
  businessProfiles: List<PartyInfo>,
  clients: List<PartyInfo>,
  catalogItems: List<InvoiceLineItem>,
  visualTemplates: List<VisualInvoiceTemplate>,
  appLockEnabled: Boolean,
  viewModel: InvoicesViewModel,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  val doc = uiState.draftInvoice
  var activeTab by remember { mutableStateOf(InvoiceBuilderTab.EDITOR) }
  var reminderIntervalDays by remember { mutableIntStateOf(30) }

  // Zero-permission Photo Picker for Logo & Signature
  val logoPicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    if (uri != null) viewModel.importImageAsset(uri, "logo")
  }
  val signaturePicker = rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
    if (uri != null) viewModel.importImageAsset(uri, "signature")
  }
  val exportBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
    if (uri != null) viewModel.exportBackupToUri(uri)
  }
  val importBackupLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.importBackupFromUri(uri)
  }

  ScreenScaffold(
    title = "Create Invoice",
    subtitle = "${doc.type.label} · ${doc.invoiceNumber}",
    onNavigateBack = onNavigateBack,
    actions = {
      IconButton(
        onClick = { viewModel.setInvoiceAppLock(!appLockEnabled) },
        modifier = Modifier.testTag("toggle_invoice_biometric_lock"),
      ) {
        Icon(
          imageVector = if (appLockEnabled) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
          contentDescription = if (appLockEnabled) "Biometric lock active" else "Enable biometric lock",
        )
      }
      IconButton(
        onClick = { viewModel.previewDraftInvoicePdf() },
        modifier = Modifier.testTag("preview_invoice_pdf_button"),
      ) {
        Icon(imageVector = Icons.Rounded.Preview, contentDescription = "Live PDF Preview")
      }
    },
    bottomBar = {
      if (activeTab == InvoiceBuilderTab.EDITOR) {
        StickyBottomActionBar {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = "Total Due (${doc.currencyCode})",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Text(
                text = MoneyMath.formatAmount(doc.totals.amountDue, doc.currencyCode),
                style = MaterialTheme.typography.titleLarge,
                color = MaterialTheme.colorScheme.onSurface,
              )
            }
            TonalButton(
              text = "Save",
              icon = Icons.Rounded.Save,
              onClick = { viewModel.saveDraftToRoom() },
              enabled = !uiState.isBusy,
              modifier = Modifier.testTag("save_invoice_draft_button"),
            )
            Spacer(modifier = Modifier.width(AppSpacing.sm))
            PrimaryButton(
              text = "Export PDF",
              icon = Icons.Rounded.PictureAsPdf,
              onClick = { viewModel.exportDraftInvoicePdf(markIssued = true) },
              enabled = !uiState.isBusy,
              modifier = Modifier.testTag("export_invoice_pdf_button"),
            )
          }
        }
      }
    },
  ) { padding, horizontalPadding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(
        start = horizontalPadding,
        end = horizontalPadding,
        top = AppSpacing.md,
        bottom = AppSpacing.huge,
      ),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      item {
        SegmentedControl(
          options = InvoiceBuilderTab.entries,
          selected = activeTab,
          onSelect = { activeTab = it },
          labelFor = { tab ->
            if (tab == InvoiceBuilderTab.SAVED) "${tab.label} (${savedInvoices.size})" else tab.label
          },
          testTagPrefix = "invoice_tab",
        )
      }

      if (uiState.isBusy) {
        item {
          GlassCard(elevation = GlassElevation.RAISED) {
            Text(text = uiState.progressMessage.ifBlank { "Working…" }, style = MaterialTheme.typography.bodyMedium)
            LinearProgressIndicator(
              progress = { uiState.progressFraction.coerceIn(0.05f, 1f) },
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }

      uiState.errorMessage?.let { err ->
        item {
          GlassCard(borderColor = MaterialTheme.colorScheme.error) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
              Text(text = err, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
            }
          }
        }
      }

      uiState.statusBanner?.let { msg ->
        item {
          GlassCard(borderColor = BrandEmerald) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = BrandEmerald)
              Text(text = msg, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
            }
          }
        }
      }

      uiState.lastOutcome?.let { outcome ->
        item {
          OutcomeBannerCard(
            outcome = outcome,
            onPreview = { outcome.primaryFile?.let { viewModel.openPreviewForFile(it) } },
            onShare = { outcome.primaryFile?.let { viewModel.shareFile(context, it, outcome.mimeType) } },
          )
        }
      }

      when (activeTab) {
        InvoiceBuilderTab.EDITOR -> {
          // Document Type & Quick Start
          item {
            GlassCard(elevation = GlassElevation.RAISED) {
              SectionHeader(title = "Document Type & Template")
              LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                items(InvoiceType.entries) { type ->
                  AppChip(
                    label = type.label,
                    selected = doc.type == type,
                    onClick = { viewModel.switchDocumentType(type) },
                  )
                }
              }
              LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                items(InvoiceTemplateId.entries) { tmpl ->
                  AppChip(
                    label = tmpl.label,
                    selected = doc.style.templateId == tmpl,
                    onClick = {
                      viewModel.updateDraft { d ->
                        val nextRegime =
                          if (tmpl == InvoiceTemplateId.INDIA_GST) TaxRegime.INDIA_GST else d.taxRegime
                        val nextCurrency =
                          if (tmpl == InvoiceTemplateId.INDIA_GST) "INR" else d.currencyCode
                        d.copy(
                          currencyCode = nextCurrency,
                          taxRegime = nextRegime,
                          style = d.style.copy(templateId = tmpl),
                        )
                      }
                    },
                  )
                }
              }
              if (doc.style.templateId == InvoiceTemplateId.CUSTOM_VISUAL && visualTemplates.isNotEmpty()) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                  items(visualTemplates) { vt ->
                    AppChip(
                      label = vt.name,
                      selected = doc.style.customVisualTemplateId == vt.id,
                      onClick = {
                        viewModel.updateDraft { d ->
                          d.copy(style = d.style.copy(customVisualTemplateId = vt.id))
                        }
                      },
                    )
                  }
                }
              }
              // Accent color swatches (from design system PdfInkSwatches — zero hardcoded hex literals)
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(text = "Accent:", style = MaterialTheme.typography.labelLarge)
                PdfInkSwatches.forEach { swatch ->
                  val hex = String.format("#%06X", 0xFFFFFF and swatch.argb)
                  val selected = doc.style.accentColorHex.equals(hex, ignoreCase = true)
                  Box(
                    modifier = Modifier
                      .size(AppSpacing.xl)
                      .clip(AppShapes.pill)
                      .background(swatch.color)
                      .border(
                        width = if (selected) AppSpacing.stroke else AppSpacing.hairline,
                        color = if (selected) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.outline,
                        shape = AppShapes.pill,
                      )
                      .clickable {
                        viewModel.updateDraft { d -> d.copy(style = d.style.copy(accentColorHex = hex)) }
                      },
                  )
                }
              }
              LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                items(InvoiceFontFamily.entries) { family ->
                  AppChip(
                    label = family.label,
                    selected = doc.style.fontFamily == family,
                    onClick = { viewModel.updateDraft { d -> d.copy(style = d.style.copy(fontFamily = family)) } },
                  )
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TonalButton(
                  text = "EU Sample",
                  onClick = { viewModel.loadSampleTemplate(indianGst = false) },
                  modifier = Modifier.weight(1f),
                )
                TonalButton(
                  text = "India GST Sample",
                  onClick = { viewModel.loadSampleTemplate(indianGst = true) },
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }

          // Invoice Metadata & Tax Regime
          item {
            GlassCard {
              SectionHeader(title = "Invoice Details")
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = doc.invoiceNumber,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(invoiceNumber = v) } },
                  label = { Text("Number") },
                  singleLine = true,
                  modifier = Modifier.weight(1f).testTag("invoice_number_input"),
                )
                OutlinedTextField(
                  value = doc.currencyCode,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(currencyCode = v.uppercase().take(3)) } },
                  label = { Text("Currency") },
                  singleLine = true,
                  modifier = Modifier.weight(0.55f),
                )
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = doc.issueDate,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(issueDate = v) } },
                  label = { Text("Issue Date") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = doc.dueDate,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(dueDate = v) } },
                  label = { Text("Due Date") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
              }
              SegmentedControl(
                options = TaxRegime.entries,
                selected = doc.taxRegime,
                onSelect = { regime -> viewModel.updateDraft { it.copy(taxRegime = regime) } },
                labelFor = {
                  when (it) {
                    TaxRegime.STANDARD_VAT -> "VAT / Tax"
                    TaxRegime.INDIA_GST -> "India GST"
                    TaxRegime.NONE -> "No Tax"
                  }
                },
                testTagPrefix = "tax_regime",
              )
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = doc.references.buyerReference,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(references = it.references.copy(buyerReference = v)) } },
                  label = { Text("Buyer Ref / Leitweg-ID") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = doc.references.purchaseOrderNumber,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(references = it.references.copy(purchaseOrderNumber = v)) } },
                  label = { Text("PO Number") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }

          // Seller Section
          item {
            PartyEditorCard(
              title = "Seller (Business Profile)",
              party = doc.seller,
              isIndiaGst = doc.taxRegime == TaxRegime.INDIA_GST || doc.style.templateId == InvoiceTemplateId.INDIA_GST,
              savedChoices = businessProfiles,
              onPickSaved = { picked -> viewModel.updateDraft { it.copy(seller = picked) } },
              onSaveToRoom = { viewModel.saveCurrentSellerAsProfile() },
              onUpdate = { updated -> viewModel.updateDraft { it.copy(seller = updated) } },
              extraActions = {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                  TonalButton(
                    text = if (doc.seller.logoImagePath != null) "Logo Attached" else "Add Logo",
                    icon = Icons.Rounded.Image,
                    onClick = {
                      logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f),
                  )
                  TonalButton(
                    text = if (doc.style.signatureImagePath != null) "Signature Added" else "Add Signature",
                    icon = Icons.Rounded.Draw,
                    onClick = {
                      signaturePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                    },
                    modifier = Modifier.weight(1f),
                  )
                }
              },
            )
          }

          // Buyer Section
          item {
            PartyEditorCard(
              title = "Buyer (Client)",
              party = doc.buyer,
              isIndiaGst = doc.taxRegime == TaxRegime.INDIA_GST || doc.style.templateId == InvoiceTemplateId.INDIA_GST,
              savedChoices = clients,
              onPickSaved = { picked -> viewModel.updateDraft { it.copy(buyer = picked) } },
              onSaveToRoom = { viewModel.saveCurrentBuyerAsClient() },
              onUpdate = { updated -> viewModel.updateDraft { it.copy(buyer = updated) } },
            )
          }

          // India GST specific options (Place of Supply, Reverse Charge, IRN placeholder)
          if (doc.taxRegime == TaxRegime.INDIA_GST || doc.style.templateId == InvoiceTemplateId.INDIA_GST) {
            item {
              GlassCard(borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.4f)) {
                SectionHeader(title = "India GST Compliance")
                Text(
                  text = if (doc.totals.isIntraStateGst) {
                    "Supply Type: Intra-State (CGST + SGST split applied)"
                  } else {
                    "Supply Type: Inter-State (IGST applied)"
                  },
                  style = MaterialTheme.typography.labelLarge,
                  color = BrandEmerald,
                )
                OutlinedTextField(
                  value = doc.references.placeOfSupply,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(references = it.references.copy(placeOfSupply = v)) } },
                  label = { Text("Place of Supply (e.g. 27-Maharashtra)") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                SwitchRow(
                  title = "Reverse Charge Applicable",
                  subtitle = "Marks tax payable by recipient under GST Reverse Charge",
                  checked = doc.references.reverseChargeApplicable,
                  onCheckedChange = { c ->
                    viewModel.updateDraft { it.copy(references = it.references.copy(reverseChargeApplicable = c)) }
                  },
                )
                OutlinedTextField(
                  value = doc.references.indiaIrn,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(references = it.references.copy(indiaIrn = v)) } },
                  label = { Text("e-Invoice IRN (Optional manual entry)") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                  value = doc.references.indiaQrPayload,
                  onValueChange = { v -> viewModel.updateDraft { it.copy(references = it.references.copy(indiaQrPayload = v)) } },
                  label = { Text("Signed GST QR Payload (Optional manual entry)") },
                  singleLine = true,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }

          // Line Items Header + Catalog Quick Add
          item {
            SectionHeader(
              title = "Line Items",
              count = doc.lineItems.size,
              actionLabel = "Add Item",
              onAction = {
                viewModel.updateDraft { d ->
                  val defaultRate = if (d.taxRegime == TaxRegime.INDIA_GST) BigDecimal("18") else BigDecimal("19")
                  val next = InvoiceLineItem(
                    lineNumber = d.lineItems.size + 1,
                    name = "",
                    quantity = BigDecimal.ONE,
                    unitPrice = BigDecimal.ZERO,
                    taxCategory = if (d.taxRegime == TaxRegime.NONE) TaxCategory.EXEMPT else TaxCategory.STANDARD,
                    taxRatePercent = if (d.taxRegime == TaxRegime.NONE) BigDecimal.ZERO else defaultRate,
                  )
                  d.copy(lineItems = d.lineItems + next)
                }
              },
              actionTestTag = "add_invoice_line_item_button",
            )
            if (catalogItems.isNotEmpty()) {
              LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                items(catalogItems) { cat ->
                  AppChip(
                    label = "+ ${cat.name}",
                    selected = false,
                    onClick = {
                      viewModel.updateDraft { d ->
                        d.copy(lineItems = d.lineItems + cat.copy(id = UUID.randomUUID().toString(), lineNumber = d.lineItems.size + 1))
                      }
                    },
                  )
                }
              }
            }
          }

          // Line Items Cards
          itemsIndexed(doc.lineItems, key = { _, item -> item.id }) { idx, item ->
            LineItemCard(
              index = idx,
              item = item,
              currencyCode = doc.currencyCode,
              showHsn = doc.taxRegime == TaxRegime.INDIA_GST || doc.style.templateId == InvoiceTemplateId.INDIA_GST,
              onUpdate = { updated ->
                viewModel.updateDraft { d ->
                  val mutable = d.lineItems.toMutableList()
                  mutable[idx] = updated.copy(lineNumber = idx + 1)
                  d.copy(lineItems = mutable)
                }
              },
              onSaveToCatalog = { viewModel.saveLineItemToCatalog(item) },
              onDelete = {
                viewModel.updateDraft { d ->
                  d.copy(lineItems = d.lineItems.filterIndexed { i, _ -> i != idx }.mapIndexed { i, l -> l.copy(lineNumber = i + 1) })
                }
              },
            )
          }

          // Totals Breakdown Card
          item {
            GlassCard(elevation = GlassElevation.RAISED) {
              SectionHeader(title = "Totals & Tax Summary")
              TotalsRow("Subtotal (Net)", MoneyMath.formatAmount(doc.totals.netTotal, doc.currencyCode))
              if (doc.taxRegime == TaxRegime.INDIA_GST) {
                if (doc.totals.isIntraStateGst) {
                  TotalsRow("CGST", MoneyMath.formatAmount(doc.totals.cgstTotal, doc.currencyCode))
                  TotalsRow("SGST", MoneyMath.formatAmount(doc.totals.sgstTotal, doc.currencyCode))
                } else {
                  TotalsRow("IGST", MoneyMath.formatAmount(doc.totals.igstTotal, doc.currencyCode))
                }
              } else {
                TotalsRow("Total Tax", MoneyMath.formatAmount(doc.totals.taxTotal, doc.currencyCode))
              }
              HorizontalDivider()
              TotalsRow("Grand Total", MoneyMath.formatAmount(doc.totals.grossTotal, doc.currencyCode), bold = true)
              if (doc.style.showAmountInWords) {
                Text(
                  text = AmountInWords.format(doc.totals.grossTotal, doc.currencyCode),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }

          // Payment, Bank, UPI & Notes
          item {
            GlassCard {
              SectionHeader(title = "Payment Details & Notes")
              OutlinedTextField(
                value = doc.payment.paymentTermsText,
                onValueChange = { v -> viewModel.updateDraft { it.copy(payment = it.payment.copy(paymentTermsText = v)) } },
                label = { Text("Payment Terms") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = doc.payment.bankDetails.iban,
                  onValueChange = { v ->
                    viewModel.updateDraft {
                      val b = it.payment.bankDetails.copy(iban = v)
                      it.copy(payment = it.payment.copy(bankDetails = b), seller = it.seller.copy(bankDetails = b))
                    }
                  },
                  label = { Text("IBAN") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = doc.payment.bankDetails.bic,
                  onValueChange = { v ->
                    viewModel.updateDraft {
                      val b = it.payment.bankDetails.copy(bic = v)
                      it.copy(payment = it.payment.copy(bankDetails = b), seller = it.seller.copy(bankDetails = b))
                    }
                  },
                  label = { Text("BIC / SWIFT") },
                  singleLine = true,
                  modifier = Modifier.weight(0.75f),
                )
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = doc.payment.bankDetails.ifscCode,
                  onValueChange = { v ->
                    viewModel.updateDraft {
                      val b = it.payment.bankDetails.copy(ifscCode = v.uppercase())
                      it.copy(payment = it.payment.copy(bankDetails = b), seller = it.seller.copy(bankDetails = b))
                    }
                  },
                  label = { Text("IFSC (India)") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = doc.payment.bankDetails.upiId,
                  onValueChange = { v ->
                    viewModel.updateDraft {
                      val b = it.payment.bankDetails.copy(upiId = v)
                      it.copy(payment = it.payment.copy(bankDetails = b), seller = it.seller.copy(bankDetails = b))
                    }
                  },
                  label = { Text("UPI ID (for QR)") },
                  singleLine = true,
                  modifier = Modifier.weight(1f),
                )
              }
              SwitchRow(
                title = "Include UPI Payment QR Code",
                subtitle = "Generates scannable upi://pay vector QR when UPI ID is set",
                checked = doc.style.showUpiQrCode,
                onCheckedChange = { c -> viewModel.updateDraft { it.copy(style = it.style.copy(showUpiQrCode = c)) } },
              )
              OutlinedTextField(
                value = doc.notes,
                onValueChange = { v -> viewModel.updateDraft { it.copy(notes = v) } },
                label = { Text("Notes / Terms") },
                minLines = 2,
                modifier = Modifier.fillMaxWidth(),
              )
              OutlinedTextField(
                value = doc.footer,
                onValueChange = { v -> viewModel.updateDraft { it.copy(footer = v) } },
                label = { Text("Footer (Legal Registration / Jurisdiction)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
              )
              // Recurring reminder scheduler
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
              ) {
                AppChip(label = "Weekly", selected = reminderIntervalDays == 7, onClick = { reminderIntervalDays = 7 })
                AppChip(label = "Monthly", selected = reminderIntervalDays == 30, onClick = { reminderIntervalDays = 30 })
                TonalButton(
                  text = "Set Reminder",
                  icon = Icons.Rounded.NotificationsActive,
                  onClick = { viewModel.scheduleRecurringReminder(reminderIntervalDays) },
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }

        InvoiceBuilderTab.SAVED -> {
          item {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              PrimaryButton(
                text = "New Blank Invoice",
                icon = Icons.Rounded.Add,
                onClick = {
                  viewModel.startNewBlankInvoice()
                  activeTab = InvoiceBuilderTab.EDITOR
                },
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
          if (savedInvoices.isEmpty()) {
            item {
              GlassCard {
                Text(
                  text = "No saved invoices yet. Tap 'Save' or 'Export PDF' in the Editor to store invoices offline in Room.",
                  style = MaterialTheme.typography.bodyMedium,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
          }
          items(savedInvoices, key = { it.id }) { saved ->
            GlassCard {
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "${saved.invoiceNumber} · ${saved.type.label}",
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  Text(
                    text = "${saved.buyer.name.ifBlank { "No buyer" }} · ${saved.issueDate}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Text(
                  text = MoneyMath.formatAmount(saved.totals.grossTotal, saved.currencyCode),
                  style = MaterialTheme.typography.titleMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                items(InvoiceStatus.entries) { status ->
                  AppChip(
                    label = status.label,
                    selected = saved.status == status,
                    onClick = { viewModel.updateSavedInvoiceStatus(saved.id, status) },
                  )
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TonalButton(
                  text = "Edit",
                  onClick = {
                    viewModel.loadSavedInvoice(saved)
                    activeTab = InvoiceBuilderTab.EDITOR
                  },
                  modifier = Modifier.weight(1f),
                )
                TonalButton(
                  text = "Duplicate",
                  icon = Icons.Rounded.ContentCopy,
                  onClick = {
                    viewModel.duplicateSavedInvoice(saved)
                    activeTab = InvoiceBuilderTab.EDITOR
                  },
                  modifier = Modifier.weight(1f),
                )
                IconButton(onClick = { viewModel.createCreditNote(saved) }) {
                  Icon(Icons.Rounded.ReceiptLong, contentDescription = "Create Credit Note")
                }
                IconButton(onClick = { viewModel.deleteSavedInvoice(saved.id) }) {
                  Icon(Icons.Rounded.Delete, contentDescription = "Delete Invoice")
                }
              }
            }
          }
        }

        InvoiceBuilderTab.VAULT -> {
          item {
            GlassCard(elevation = GlassElevation.RAISED) {
              SectionHeader(title = "Privacy & Biometric Lock")
              SwitchRow(
                title = "Require Biometric / PIN Lock for Invoices",
                subtitle = "Protects stored clients, business profiles, and invoices offline on this device",
                checked = appLockEnabled,
                onCheckedChange = { viewModel.setInvoiceAppLock(it) },
                switchTestTag = "invoice_biometric_lock_switch",
              )
            }
          }
          item {
            GlassCard {
              SectionHeader(title = "Offline JSON Backup")
              Text(
                text = "Export or restore all profiles (${businessProfiles.size}), clients (${clients.size}), catalog items (${catalogItems.size}), invoices (${savedInvoices.size}), and visual templates (${visualTemplates.size}).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                PrimaryButton(
                  text = "Export JSON",
                  icon = Icons.Rounded.Backup,
                  onClick = { exportBackupLauncher.launch("pdf_tools_invoices_backup.json") },
                  modifier = Modifier.weight(1f).testTag("export_invoice_backup_button"),
                )
                TonalButton(
                  text = "Import JSON",
                  icon = Icons.Rounded.FolderOpen,
                  onClick = { importBackupLauncher.launch(arrayOf("application/json", "*/*")) },
                  modifier = Modifier.weight(1f).testTag("import_invoice_backup_button"),
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun PartyEditorCard(
  title: String,
  party: PartyInfo,
  isIndiaGst: Boolean,
  savedChoices: List<PartyInfo>,
  onPickSaved: (PartyInfo) -> Unit,
  onSaveToRoom: () -> Unit,
  onUpdate: (PartyInfo) -> Unit,
  extraActions: (@Composable () -> Unit)? = null,
) {
  val gstinValidation = remember(party.gstin) {
    if (party.gstin.isNotBlank()) IndiaGstHelper.validateGstin(party.gstin) else null
  }
  GlassCard {
    SectionHeader(
      title = title,
      actionLabel = "Save",
      onAction = onSaveToRoom,
    )
    if (savedChoices.isNotEmpty()) {
      LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        items(savedChoices) { choice ->
          AppChip(
            label = choice.name.ifBlank { "Profile" },
            selected = choice.id == party.id,
            onClick = { onPickSaved(choice) },
          )
        }
      }
    }
    OutlinedTextField(
      value = party.name,
      onValueChange = { onUpdate(party.copy(name = it)) },
      label = { Text("Name / Company") },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
    )
    OutlinedTextField(
      value = party.address.street,
      onValueChange = { onUpdate(party.copy(address = party.address.copy(street = it))) },
      label = { Text("Street Address") },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
    )
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
      OutlinedTextField(
        value = party.address.postalCode,
        onValueChange = { onUpdate(party.copy(address = party.address.copy(postalCode = it))) },
        label = { Text("Postal") },
        singleLine = true,
        modifier = Modifier.weight(0.6f),
      )
      OutlinedTextField(
        value = party.address.city,
        onValueChange = { onUpdate(party.copy(address = party.address.copy(city = it))) },
        label = { Text("City") },
        singleLine = true,
        modifier = Modifier.weight(1f),
      )
      OutlinedTextField(
        value = party.address.countryCode,
        onValueChange = { onUpdate(party.copy(address = party.address.copy(countryCode = it.uppercase().take(2)))) },
        label = { Text("ISO") },
        singleLine = true,
        modifier = Modifier.weight(0.45f),
      )
    }
    if (isIndiaGst) {
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        OutlinedTextField(
          value = party.gstin,
          onValueChange = { raw ->
            val up = raw.uppercase().take(15)
            val inferredState = if (up.length >= 2 && up.take(2).all(Char::isDigit)) up.take(2) else party.address.stateCode
            val stateName = IndiaGstHelper.STATE_CODES[inferredState] ?: party.address.stateOrRegion
            onUpdate(party.copy(gstin = up, address = party.address.copy(stateCode = inferredState, stateOrRegion = stateName)))
          },
          label = { Text("GSTIN (15-char)") },
          isError = gstinValidation != null && !gstinValidation.isValid,
          supportingText = {
            gstinValidation?.let { res ->
              Text(
                text = if (res.isValid) "Valid GSTIN · ${res.stateCode} ${res.stateName}" else res.errorMessage.orEmpty(),
                color = if (res.isValid) BrandEmerald else MaterialTheme.colorScheme.error,
              )
            }
          },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
          value = party.address.stateCode,
          onValueChange = { sc ->
            val clean = sc.filter(Char::isDigit).take(2)
            onUpdate(party.copy(address = party.address.copy(stateCode = clean, stateOrRegion = IndiaGstHelper.STATE_CODES[clean] ?: party.address.stateOrRegion)))
          },
          label = { Text("State") },
          singleLine = true,
          modifier = Modifier.weight(0.42f),
        )
      }
    } else {
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        OutlinedTextField(
          value = party.vatId,
          onValueChange = { onUpdate(party.copy(vatId = it.uppercase())) },
          label = { Text("VAT / Tax ID") },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
        OutlinedTextField(
          value = party.email,
          onValueChange = { onUpdate(party.copy(email = it)) },
          label = { Text("Email") },
          singleLine = true,
          modifier = Modifier.weight(1f),
        )
      }
    }
    extraActions?.invoke()
  }
}

@Composable
private fun LineItemCard(
  index: Int,
  item: InvoiceLineItem,
  currencyCode: String,
  showHsn: Boolean,
  onUpdate: (InvoiceLineItem) -> Unit,
  onSaveToCatalog: () -> Unit,
  onDelete: () -> Unit,
) {
  var qtyText by remember(item.id, item.quantity) { mutableStateOf(item.quantity.stripTrailingZeros().toPlainString()) }
  var priceText by remember(item.id, item.unitPrice) { mutableStateOf(item.unitPrice.toPlainString()) }
  var taxText by remember(item.id, item.taxRatePercent) { mutableStateOf(item.taxRatePercent.stripTrailingZeros().toPlainString()) }

  GlassCard {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(text = "Item #${index + 1}", style = MaterialTheme.typography.titleMedium)
      Row {
        IconButton(onClick = onSaveToCatalog) {
          Icon(Icons.Rounded.BookmarkAdd, contentDescription = "Save item to catalog")
        }
        IconButton(onClick = onDelete) {
          Icon(Icons.Rounded.Delete, contentDescription = "Remove item")
        }
      }
    }
    OutlinedTextField(
      value = item.name,
      onValueChange = { onUpdate(item.copy(name = it)) },
      label = { Text("Item / Service Name") },
      singleLine = true,
      modifier = Modifier.fillMaxWidth(),
    )
    if (showHsn) {
      OutlinedTextField(
        value = item.hsnSacCode,
        onValueChange = { onUpdate(item.copy(hsnSacCode = it)) },
        label = { Text("HSN / SAC Code") },
        singleLine = true,
        modifier = Modifier.fillMaxWidth(),
      )
    }
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
      OutlinedTextField(
        value = qtyText,
        onValueChange = { v ->
          qtyText = v
          onUpdate(item.copy(quantity = MoneyMath.parseBigDecimalSafe(v, BigDecimal.ZERO)))
        },
        label = { Text("Qty") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.weight(0.7f),
      )
      OutlinedTextField(
        value = priceText,
        onValueChange = { v ->
          priceText = v
          onUpdate(item.copy(unitPrice = MoneyMath.parseBigDecimalSafe(v, BigDecimal.ZERO)))
        },
        label = { Text("Unit ($currencyCode)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.weight(1f),
      )
      OutlinedTextField(
        value = taxText,
        onValueChange = { v ->
          taxText = v
          val parsed = MoneyMath.parseBigDecimalSafe(v, BigDecimal.ZERO)
          onUpdate(
            item.copy(
              taxRatePercent = parsed,
              taxCategory = if (parsed > BigDecimal.ZERO) TaxCategory.STANDARD else item.taxCategory,
            )
          )
        },
        label = { Text("Tax %") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        singleLine = true,
        modifier = Modifier.weight(0.75f),
      )
    }
  }
}

@Composable
private fun TotalsRow(label: String, value: String, bold: Boolean = false) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
      color = if (bold) MaterialTheme.colorScheme.onSurface else MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = value,
      style = if (bold) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyMedium,
      color = MaterialTheme.colorScheme.onSurface,
    )
  }
}

@Composable
internal fun OutcomeBannerCard(
  outcome: InvoiceWorkOutcome,
  onPreview: () -> Unit,
  onShare: () -> Unit,
) {
  GlassCard(elevation = GlassElevation.RAISED, borderColor = BrandEmerald) {
    Text(text = outcome.title, style = MaterialTheme.typography.titleMedium, color = BrandEmerald)
    Text(text = outcome.summary, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
      if (outcome.primaryFile != null && outcome.mimeType == "application/pdf") {
        TonalButton(
          text = "Preview",
          icon = Icons.Rounded.Preview,
          onClick = onPreview,
          modifier = Modifier.weight(1f),
        )
      }
      if (outcome.primaryFile != null) {
        PrimaryButton(
          text = "Share",
          icon = Icons.Rounded.Share,
          onClick = onShare,
          modifier = Modifier.weight(1f),
        )
      }
    }
  }
}
