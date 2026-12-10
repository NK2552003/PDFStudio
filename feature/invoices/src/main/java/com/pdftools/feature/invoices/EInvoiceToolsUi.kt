package com.pdftools.feature.invoices

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Code
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.FactCheck
import androidx.compose.material.icons.rounded.FileOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material.icons.rounded.WarningAmber
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.pdftools.core.invoice.engine.MoneyMath
import com.pdftools.core.invoice.extract.FieldConfidence
import com.pdftools.core.invoice.model.EInvoiceProfile
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceTemplateId
import com.pdftools.core.invoice.validate.EInvoiceValidationReport
import com.pdftools.core.invoice.validate.ValidationFinding
import com.pdftools.core.invoice.validate.ValidationRuleset
import com.pdftools.core.invoice.validate.ValidationSeverity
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
import com.pdftools.core.ui.theme.BrandAmberStar
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.GlassElevation

// ============================================================================================
// TOOL 3: CREATE E-INVOICE (ZUGFeRD 2.x / Factur-X 1.0 PDF/A-3b)
// ============================================================================================

@Composable
fun CreateEInvoiceScreen(
  uiState: InvoicesUiState,
  savedInvoices: List<InvoiceDocument>,
  viewModel: InvoicesViewModel,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  val doc = uiState.draftInvoice

  ScreenScaffold(
    title = "Create e-Invoice",
    subtitle = "ZUGFeRD 2.x / Factur-X 1.0 · PDF/A-3b",
    onNavigateBack = onNavigateBack,
    bottomBar = {
      StickyBottomActionBar {
        PrimaryButton(
          text = "Generate PDF/A-3b e-Invoice",
          icon = Icons.Rounded.VerifiedUser,
          enabled = !uiState.isBusy,
          onClick = { viewModel.generateEInvoicePdfA3() },
          modifier = Modifier.fillMaxWidth().testTag("generate_einvoice_button"),
        )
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
      if (uiState.isBusy) {
        item { BusyProgressCard(uiState.progressMessage, uiState.progressFraction) }
      }
      uiState.errorMessage?.let { err -> item { ErrorBannerCard(err) } }

      // Active Invoice Source Picker
      item {
        GlassCard(elevation = GlassElevation.RAISED) {
          SectionHeader(title = "Source Invoice")
          Text(
            text = "${doc.invoiceNumber} · ${doc.seller.name.ifBlank { "Seller" }} → ${doc.buyer.name.ifBlank { "Buyer" }}",
            style = MaterialTheme.typography.titleMedium,
          )
          Text(
            text = "Grand Total: ${MoneyMath.formatAmount(doc.totals.grossTotal, doc.currencyCode)} · ${doc.lineItems.size} line(s)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (savedInvoices.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              items(savedInvoices) { saved ->
                AppChip(
                  label = saved.invoiceNumber,
                  selected = saved.id == doc.id,
                  onClick = { viewModel.loadSavedInvoice(saved) },
                )
              }
            }
          }
        }
      }

      // Profile selector (all 5 official profiles)
      item {
        GlassCard {
          SectionHeader(title = "Factur-X / ZUGFeRD Profile")
          LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            items(EInvoiceProfile.entries) { profile ->
              AppChip(
                label = profile.label,
                selected = uiState.selectedEInvoiceProfile == profile,
                onClick = { viewModel.setEInvoiceProfile(profile) },
                modifier = Modifier.testTag("profile_chip_${profile.name.lowercase()}"),
              )
            }
          }
          Text(
            text = "Guideline URN: ${uiState.selectedEInvoiceProfile.guidelineUrn}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          SectionHeader(title = "PDF/A-3 AFRelationship")
          SegmentedControl(
            options = listOf("Data", "Alternative"),
            selected = uiState.afRelationship,
            onSelect = { viewModel.setAfRelationship(it) },
            labelFor = { it },
            testTagPrefix = "af_relationship",
          )
          Text(
            text = "Embeds factur-x.xml with MIME text/xml, /AF catalog array, sRGB OutputIntent, embedded TrueType fonts, and Factur-X XMP extension schema.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      uiState.lastOutcome?.let { outcome ->
        item {
          OutcomeBannerCard(
            outcome = outcome,
            onPreview = { outcome.primaryFile?.let { viewModel.openPreviewForFile(it) } },
            onShare = { outcome.primaryFile?.let { viewModel.shareFile(context, it, "application/pdf") } },
          )
        }
        outcome.secondaryFile?.let { xmlFile ->
          item {
            TonalButton(
              text = "Share Standalone XML (${xmlFile.name})",
              icon = Icons.Rounded.Code,
              onClick = { viewModel.shareFile(context, xmlFile, "application/xml") },
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
        outcome.validationReport?.let { rep ->
          item { ValidationSummaryCard(rep) }
        }
      }
    }
  }
}

// ============================================================================================
// TOOL 4: PDF TO E-INVOICE (Extract with Confidence + Review + Embed PDF/A-3b)
// ============================================================================================

@Composable
fun PdfToEInvoiceScreen(
  uiState: InvoicesUiState,
  viewModel: InvoicesViewModel,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  val pdfPicker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.loadPdfForEInvoiceExtraction(uri)
  }

  val extraction = uiState.extractionResult
  val reviewDoc = uiState.extractionReviewDoc

  ScreenScaffold(
    title = "PDF to e-Invoice",
    subtitle = "Extract fields · Review confidence · Embed PDF/A-3b",
    onNavigateBack = onNavigateBack,
    bottomBar = {
      if (reviewDoc != null) {
        StickyBottomActionBar {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            TonalButton(
              text = "Check Rules",
              icon = Icons.Rounded.FactCheck,
              enabled = !uiState.isBusy,
              onClick = { viewModel.runPreSaveValidationForExtraction() },
              modifier = Modifier.weight(0.9f),
            )
            PrimaryButton(
              text = "Embed XML → PDF/A-3b",
              icon = Icons.Rounded.VerifiedUser,
              enabled = !uiState.isBusy,
              onClick = { viewModel.embedReviewedEInvoiceIntoPdf() },
              modifier = Modifier.weight(1.3f).testTag("embed_pdf_to_einvoice_button"),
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
      if (uiState.isBusy) {
        item { BusyProgressCard(uiState.progressMessage, uiState.progressFraction) }
      }
      uiState.errorMessage?.let { err -> item { ErrorBannerCard(err) } }

      // Step 1: Pick PDF
      item {
        GlassCard(elevation = GlassElevation.RAISED) {
          SectionHeader(title = "1. Select Existing PDF Invoice")
          Text(
            text = if (uiState.pdfToEInvoiceSourceName.isNotBlank()) {
              "Loaded: ${uiState.pdfToEInvoiceSourceName}"
            } else {
              "Reads embedded PDF text or runs on-device OCR for scanned invoices. Unreadable fields stay blank and are flagged for review."
            },
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          PrimaryButton(
            text = if (extraction == null) "Pick PDF Invoice" else "Pick Different PDF",
            icon = Icons.Rounded.FileOpen,
            onClick = { pdfPicker.launch(arrayOf("application/pdf")) },
            modifier = Modifier.fillMaxWidth().testTag("pick_pdf_for_einvoice_button"),
          )
        }
      }

      if (extraction != null && reviewDoc != null) {
        // Step 2: Extraction Confidence Summary
        item {
          GlassCard {
            SectionHeader(title = "2. Extraction Confidence")
            Text(
              text = "${extraction.totalPageCount} page(s) · ${if (extraction.usedOcr) "OCR used on ${extraction.scannedPageCount} scanned page(s)" else "Text layer extracted"} · ${extraction.missingRequiredCount} field(s) missing",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            extraction.fieldConfidences.forEach { f ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Text(text = f.label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
                ConfidenceBadge(f.confidence)
              }
            }
            extraction.warnings.forEach { w ->
              Text(text = "• $w", style = MaterialTheme.typography.bodySmall, color = BrandAmberStar)
            }
          }
        }

        // Step 3: Editable Review Form
        item {
          GlassCard {
            SectionHeader(title = "3. Review & Complete Fields")
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              OutlinedTextField(
                value = reviewDoc.invoiceNumber,
                onValueChange = { v -> viewModel.updateExtractionReviewDoc { it.copy(invoiceNumber = v) } },
                label = { Text("Invoice Number *") },
                isError = reviewDoc.invoiceNumber.isBlank(),
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              OutlinedTextField(
                value = reviewDoc.currencyCode,
                onValueChange = { v -> viewModel.updateExtractionReviewDoc { it.copy(currencyCode = v.uppercase().take(3)) } },
                label = { Text("Currency *") },
                singleLine = true,
                modifier = Modifier.weight(0.55f),
              )
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              OutlinedTextField(
                value = reviewDoc.issueDate,
                onValueChange = { v -> viewModel.updateExtractionReviewDoc { it.copy(issueDate = v) } },
                label = { Text("Issue Date (YYYY-MM-DD) *") },
                isError = reviewDoc.issueDate.isBlank(),
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              OutlinedTextField(
                value = reviewDoc.dueDate,
                onValueChange = { v -> viewModel.updateExtractionReviewDoc { it.copy(dueDate = v) } },
                label = { Text("Due Date") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
            }
            OutlinedTextField(
              value = reviewDoc.seller.name,
              onValueChange = { v -> viewModel.updateExtractionReviewDoc { it.copy(seller = it.seller.copy(name = v)) } },
              label = { Text("Seller Name *") },
              isError = reviewDoc.seller.name.isBlank(),
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = reviewDoc.seller.vatId.ifBlank { reviewDoc.seller.gstin },
              onValueChange = { v -> viewModel.updateExtractionReviewDoc { it.copy(seller = it.seller.copy(vatId = v)) } },
              label = { Text("Seller VAT / GSTIN") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = reviewDoc.buyer.name,
              onValueChange = { v -> viewModel.updateExtractionReviewDoc { it.copy(buyer = it.buyer.copy(name = v)) } },
              label = { Text("Buyer Name *") },
              isError = reviewDoc.buyer.name.isBlank(),
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            OutlinedTextField(
              value = reviewDoc.payment.bankDetails.iban,
              onValueChange = { v ->
                viewModel.updateExtractionReviewDoc {
                  it.copy(payment = it.payment.copy(bankDetails = it.payment.bankDetails.copy(iban = v)))
                }
              },
              label = { Text("IBAN") },
              singleLine = true,
              modifier = Modifier.fillMaxWidth(),
            )
            Text(
              text = "Calculated Total: ${MoneyMath.formatAmount(reviewDoc.totals.grossTotal, reviewDoc.currencyCode)} (${reviewDoc.lineItems.size} item(s))",
              style = MaterialTheme.typography.titleMedium,
            )
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              items(EInvoiceProfile.entries) { p ->
                AppChip(
                  label = p.label,
                  selected = uiState.selectedEInvoiceProfile == p,
                  onClick = { viewModel.setEInvoiceProfile(p) },
                )
              }
            }
          }
        }

        uiState.extractionPreCheckReport?.let { rep ->
          item { ValidationSummaryCard(rep) }
        }
      }

      uiState.lastOutcome?.let { outcome ->
        item {
          OutcomeBannerCard(
            outcome = outcome,
            onPreview = { outcome.primaryFile?.let { viewModel.openPreviewForFile(it) } },
            onShare = { outcome.primaryFile?.let { viewModel.shareFile(context, it, "application/pdf") } },
          )
        }
      }
    }
  }
}

// ============================================================================================
// TOOL 5: XML E-INVOICE TO PDF (CII / UBL / XRechnung / PEPPOL / Hybrid PDF)
// ============================================================================================

@Composable
fun XmlEInvoiceToPdfScreen(
  uiState: InvoicesUiState,
  viewModel: InvoicesViewModel,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.loadXmlOrPdfForRender(uri)
  }
  val parsed = uiState.xmlParseResult

  ScreenScaffold(
    title = "XML e-Invoice to PDF",
    subtitle = "XRechnung · ZUGFeRD · Factur-X · PEPPOL UBL",
    onNavigateBack = onNavigateBack,
    bottomBar = {
      if (parsed != null) {
        StickyBottomActionBar {
          PrimaryButton(
            text = if (uiState.xmlRenderHybridPdfA3) "Render Hybrid PDF/A-3" else "Render Readable PDF",
            icon = Icons.Rounded.PictureAsPdf,
            enabled = !uiState.isBusy,
            onClick = { viewModel.renderParsedXmlToPdf() },
            modifier = Modifier.fillMaxWidth().testTag("render_xml_to_pdf_button"),
          )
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
      if (uiState.isBusy) {
        item { BusyProgressCard(uiState.progressMessage, uiState.progressFraction) }
      }
      uiState.errorMessage?.let { err -> item { ErrorBannerCard(err) } }

      item {
        GlassCard(elevation = GlassElevation.RAISED) {
          SectionHeader(title = "Select e-Invoice XML or Hybrid PDF")
          Text(
            text = if (uiState.xmlImportName.isNotBlank()) "Loaded: ${uiState.xmlImportName}"
            else "Import XRechnung (CII/UBL), ZUGFeRD/Factur-X XML, PEPPOL BIS 3.0 UBL, or a hybrid PDF/A-3 to extract and render its XML.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          PrimaryButton(
            text = "Pick XML or Hybrid PDF",
            icon = Icons.Rounded.FileOpen,
            onClick = { picker.launch(arrayOf("text/xml", "application/xml", "application/pdf", "*/*")) },
            modifier = Modifier.fillMaxWidth().testTag("pick_xml_for_pdf_button"),
          )
        }
      }

      if (parsed != null) {
        item {
          GlassCard {
            SectionHeader(title = "Parse Summary")
            Text(text = "Syntax: ${parsed.syntax.label}", style = MaterialTheme.typography.bodyMedium)
            Text(text = "Profile: ${parsed.detectedProfile}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
            Text(
              text = "${parsed.document.type.label} #${parsed.document.invoiceNumber} · ${parsed.document.issueDate}",
              style = MaterialTheme.typography.titleMedium,
            )
            Text(
              text = "Seller: ${parsed.document.seller.name.ifBlank { "—" }}\nBuyer: ${parsed.document.buyer.name.ifBlank { "—" }}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = "Lines: ${parsed.document.lineItems.size} · Gross Total: ${MoneyMath.formatAmount(parsed.document.totals.grossTotal, parsed.document.currencyCode)}",
              style = MaterialTheme.typography.titleMedium,
            )
            if (parsed.unsupportedElements.isNotEmpty()) {
              Text(
                text = "Unmapped XML extensions (${parsed.unsupportedElements.size}): ${parsed.unsupportedElements.joinToString(", ")}",
                style = MaterialTheme.typography.bodySmall,
                color = BrandAmberStar,
              )
            }
            parsed.warnings.forEach { w ->
              Text(text = "• $w", style = MaterialTheme.typography.bodySmall, color = BrandAmberStar)
            }
          }
        }

        item {
          GlassCard {
            SectionHeader(title = "PDF Output Template")
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              items(InvoiceTemplateId.entries.filter { it != InvoiceTemplateId.CUSTOM_VISUAL }) { tmpl ->
                AppChip(
                  label = tmpl.label,
                  selected = uiState.xmlRenderTemplate == tmpl,
                  onClick = { viewModel.setXmlRenderTemplate(tmpl) },
                )
              }
            }
            SwitchRow(
              title = "Re-embed XML as Hybrid PDF/A-3b",
              subtitle = "Attaches original XML inside the rendered PDF/A-3 file",
              checked = uiState.xmlRenderHybridPdfA3,
              onCheckedChange = { viewModel.setXmlRenderHybrid(it) },
            )
          }
        }
      }

      uiState.lastOutcome?.let { outcome ->
        item {
          OutcomeBannerCard(
            outcome = outcome,
            onPreview = { outcome.primaryFile?.let { viewModel.openPreviewForFile(it) } },
            onShare = { outcome.primaryFile?.let { viewModel.shareFile(context, it, "application/pdf") } },
          )
        }
      }
    }
  }
}

// ============================================================================================
// TOOL 6: VALIDATE E-INVOICE (On-Device Core Rules + Optional Server Fallback)
// ============================================================================================

@Composable
fun ValidateEInvoiceScreen(
  uiState: InvoicesUiState,
  serverBaseUrl: String,
  viewModel: InvoicesViewModel,
  onOpenSettings: () -> Unit,
  onNavigateBack: () -> Unit,
) {
  val context = LocalContext.current
  val picker = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.pickFileForValidation(uri)
  }
  val report = uiState.validationReport

  ScreenScaffold(
    title = "Validate e-Invoice",
    subtitle = "EN 16931 · XRechnung · PEPPOL · PDF/A-3",
    onNavigateBack = onNavigateBack,
    bottomBar = {
      if (report != null) {
        StickyBottomActionBar {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            TonalButton(
              text = "Export JSON",
              icon = Icons.Rounded.Code,
              onClick = { viewModel.exportValidationReportJson() },
              modifier = Modifier.weight(1f).testTag("export_validation_json_button"),
            )
            PrimaryButton(
              text = "Export PDF Report",
              icon = Icons.Rounded.PictureAsPdf,
              onClick = { viewModel.exportValidationReportPdf() },
              modifier = Modifier.weight(1.2f).testTag("export_validation_pdf_button"),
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
      if (uiState.isBusy) {
        item { BusyProgressCard(uiState.progressMessage, uiState.progressFraction) }
      }
      uiState.errorMessage?.let { err -> item { ErrorBannerCard(err) } }

      item {
        GlassCard(elevation = GlassElevation.RAISED) {
          SectionHeader(title = "Select XML or Hybrid PDF/A-3")
          LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            items(ValidationRuleset.entries) { rs ->
              AppChip(
                label = when (rs) {
                  ValidationRuleset.AUTO -> "Auto"
                  ValidationRuleset.EN_16931 -> "EN 16931"
                  ValidationRuleset.XRECHNUNG -> "XRechnung"
                  ValidationRuleset.PEPPOL_BIS_3 -> "PEPPOL BIS 3"
                },
                selected = uiState.selectedRuleset == rs,
                onClick = { viewModel.setValidationRuleset(rs) },
              )
            }
          }
          PrimaryButton(
            text = if (uiState.validateTargetName.isBlank()) "Pick XML / PDF to Validate" else "Pick Another File",
            icon = Icons.Rounded.FactCheck,
            onClick = { picker.launch(arrayOf("text/xml", "application/xml", "application/pdf", "*/*")) },
            modifier = Modifier.fillMaxWidth().testTag("pick_einvoice_validate_button"),
          )
          // Honest scope disclosure + optional server fallback notice
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
            Text(
              text = if (serverBaseUrl.isNotBlank()) {
                "${EInvoiceValidationReport.SCOPE_NOTICE_ON_DEVICE}. Server URL configured for full external Schematron/veraPDF."
              } else {
                "${EInvoiceValidationReport.SCOPE_NOTICE_ON_DEVICE}. Configure a server URL in Settings for full Schematron/veraPDF certification."
              },
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.weight(1f),
            )
          }
          if (serverBaseUrl.isBlank()) {
            TonalButton(
              text = "Configure Optional Server",
              icon = Icons.Rounded.CloudUpload,
              onClick = onOpenSettings,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }

      if (report != null) {
        item { ValidationSummaryCard(report) }

        if (report.pdfAChecksPassed.isNotEmpty() || report.pdfAIssues.isNotEmpty()) {
          item {
            GlassCard {
              SectionHeader(title = "PDF/A-3 Structure Checks")
              report.pdfAChecksPassed.forEach { ok ->
                Text(text = "✓ $ok", style = MaterialTheme.typography.bodySmall, color = BrandEmerald)
              }
              report.pdfAIssues.forEach { issue ->
                Text(text = "! $issue", style = MaterialTheme.typography.bodySmall, color = BrandAmberStar)
              }
            }
          }
        }

        items(report.findings) { finding ->
          FindingCard(finding)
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
    }
  }
}

// ============================================================================================
// SHARED E-INVOICE UI BUILDING BLOCKS
// ============================================================================================

@Composable
private fun BusyProgressCard(message: String, fraction: Float) {
  GlassCard(elevation = GlassElevation.RAISED) {
    Text(text = message.ifBlank { "Processing…" }, style = MaterialTheme.typography.bodyMedium)
    LinearProgressIndicator(
      progress = { fraction.coerceIn(0.05f, 1f) },
      modifier = Modifier.fillMaxWidth(),
    )
  }
}

@Composable
private fun ErrorBannerCard(message: String) {
  GlassCard(borderColor = MaterialTheme.colorScheme.error) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Icon(Icons.Rounded.ErrorOutline, contentDescription = null, tint = MaterialTheme.colorScheme.error)
      Text(text = message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
    }
  }
}

@Composable
private fun ConfidenceBadge(confidence: FieldConfidence) {
  val color = when (confidence) {
    FieldConfidence.HIGH -> BrandEmerald
    FieldConfidence.MEDIUM -> MaterialTheme.colorScheme.primary
    FieldConfidence.LOW -> BrandAmberStar
    FieldConfidence.MISSING -> MaterialTheme.colorScheme.error
  }
  Surface(
    shape = AppShapes.badge,
    color = color.copy(alpha = 0.16f),
  ) {
    Text(
      text = confidence.label,
      style = MaterialTheme.typography.labelSmall,
      color = color,
      modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
    )
  }
}

@Composable
private fun ValidationSummaryCard(report: EInvoiceValidationReport) {
  val statusColor = if (report.isValid) BrandEmerald else MaterialTheme.colorScheme.error
  GlassCard(elevation = GlassElevation.RAISED, borderColor = statusColor) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Icon(
        imageVector = if (report.isValid) Icons.Rounded.CheckCircle else Icons.Rounded.ErrorOutline,
        contentDescription = null,
        tint = statusColor,
      )
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = if (report.isValid) "PASS · ${report.scopeNotice}" else "FAIL · ${report.fatalCount} Error(s) Found",
          style = MaterialTheme.typography.titleMedium,
          color = statusColor,
        )
        Text(
          text = "${report.detectedProfile} · ${report.rulesetApplied}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Text(
      text = "Syntax: ${report.syntaxLabel}\nErrors: ${report.fatalCount} · Warnings: ${report.warningCount} · Info: ${report.infoCount}",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
  }
}

@Composable
private fun FindingCard(finding: ValidationFinding) {
  val color = when (finding.severity) {
    ValidationSeverity.FATAL -> MaterialTheme.colorScheme.error
    ValidationSeverity.WARNING -> BrandAmberStar
    ValidationSeverity.INFO -> MaterialTheme.colorScheme.primary
  }
  GlassCard(borderColor = color.copy(alpha = 0.55f)) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Icon(
        imageVector = when (finding.severity) {
          ValidationSeverity.FATAL -> Icons.Rounded.ErrorOutline
          ValidationSeverity.WARNING -> Icons.Rounded.WarningAmber
          ValidationSeverity.INFO -> Icons.Rounded.Info
        },
        contentDescription = null,
        tint = color,
      )
      Text(
        text = "${finding.ruleId} · ${finding.severity.label}",
        style = MaterialTheme.typography.titleSmall,
        color = color,
      )
    }
    Text(text = finding.message, style = MaterialTheme.typography.bodyMedium)
    Text(
      text = "XPath: ${finding.xpath}",
      style = MaterialTheme.typography.labelSmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    Text(
      text = "Suggested fix: ${finding.suggestedFix}",
      style = MaterialTheme.typography.bodySmall,
      color = BrandEmerald,
    )
  }
}
