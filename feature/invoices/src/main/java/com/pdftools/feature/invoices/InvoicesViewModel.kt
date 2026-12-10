package com.pdftools.feature.invoices

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.preferences.UserPreferencesRepository
import com.pdftools.core.invoice.data.InvoiceRepository
import com.pdftools.core.invoice.data.RecurringScheduleEntity
import com.pdftools.core.invoice.engine.TaxEngine
import com.pdftools.core.invoice.extract.PdfInvoiceExtractionResult
import com.pdftools.core.invoice.extract.PdfInvoiceExtractor
import com.pdftools.core.invoice.model.EInvoiceProfile
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.InvoiceLineItem
import com.pdftools.core.invoice.model.InvoiceStatus
import com.pdftools.core.invoice.model.InvoiceTemplateId
import com.pdftools.core.invoice.model.InvoiceType
import com.pdftools.core.invoice.model.PartyInfo
import com.pdftools.core.invoice.model.TaxRegime
import com.pdftools.core.invoice.model.VisualInvoiceTemplate
import com.pdftools.core.invoice.pdf.InvoicePdfRenderer
import com.pdftools.core.invoice.pdf.PdfA3EInvoiceEmbedder
import com.pdftools.core.invoice.pdf.PdfA3EmbedResult
import com.pdftools.core.invoice.validate.EInvoiceValidationReport
import com.pdftools.core.invoice.validate.EInvoiceValidator
import com.pdftools.core.invoice.validate.ValidationRuleset
import com.pdftools.core.invoice.worker.RecurringInvoiceScheduler
import com.pdftools.core.invoice.xml.CiiXmlGenerator
import com.pdftools.core.invoice.xml.EInvoiceParseResult
import com.pdftools.core.invoice.xml.EInvoiceXmlParser
import com.pdftools.core.ocr.OcrProvider
import com.pdftools.core.ocr.UnifiedOcrCoordinator
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.PdfWrongPasswordException
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import java.util.concurrent.TimeUnit
import javax.inject.Inject

data class InvoiceWorkOutcome(
  val title: String,
  val summary: String,
  val primaryFile: File? = null,
  val secondaryFile: File? = null,
  val mimeType: String = "application/pdf",
  val validationReport: EInvoiceValidationReport? = null,
  val pdfA3Result: PdfA3EmbedResult? = null,
)

data class InvoicesUiState(
  val draftInvoice: InvoiceDocument = InvoiceRepository.createSampleInvoice(indianGst = false),
  val activeVisualTemplate: VisualInvoiceTemplate = VisualInvoiceTemplate(),
  val visualSampleIndianGst: Boolean = false,
  val isBusy: Boolean = false,
  val progressFraction: Float = 0f,
  val progressMessage: String = "",
  val statusBanner: String? = null,
  val errorMessage: String? = null,
  val previewPdfFile: File? = null,
  val previewDisplayName: String = "Invoice Preview.pdf",
  val lastOutcome: InvoiceWorkOutcome? = null,
  // Tool 3 (Create e-Invoice)
  val selectedEInvoiceProfile: EInvoiceProfile = EInvoiceProfile.EN_16931,
  val afRelationship: String = "Data",
  // Tool 4 (PDF to e-Invoice)
  val pdfToEInvoiceSourceFile: File? = null,
  val pdfToEInvoiceSourceName: String = "",
  val pdfToEInvoicePassword: String? = null,
  val extractionResult: PdfInvoiceExtractionResult? = null,
  val extractionReviewDoc: InvoiceDocument? = null,
  val extractionPreCheckReport: EInvoiceValidationReport? = null,
  // Tool 5 (XML e-Invoice to PDF)
  val xmlImportFile: File? = null,
  val xmlImportName: String = "",
  val xmlParseResult: EInvoiceParseResult? = null,
  val xmlRenderTemplate: InvoiceTemplateId = InvoiceTemplateId.MODERN,
  val xmlRenderHybridPdfA3: Boolean = false,
  // Tool 6 (Validate e-Invoice)
  val validateTargetFile: File? = null,
  val validateTargetName: String = "",
  val selectedRuleset: ValidationRuleset = ValidationRuleset.AUTO,
  val validationReport: EInvoiceValidationReport? = null,
  // Password dialog trigger for encrypted PDFs
  val passwordPromptFileName: String? = null,
  val passwordPromptError: String? = null,
  val pendingPasswordAction: String? = null,
)

@HiltViewModel
class InvoicesViewModel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  val repository: InvoiceRepository,
  val pdfRepository: PdfRepository,
  private val workspaceManager: PdfWorkspaceManager,
  private val pdfRenderer: InvoicePdfRenderer,
  private val pdfA3Embedder: PdfA3EInvoiceEmbedder,
  private val pdfExtractor: PdfInvoiceExtractor,
  private val validator: EInvoiceValidator,
  private val ocrCoordinator: UnifiedOcrCoordinator,
  private val recurringScheduler: RecurringInvoiceScheduler,
  private val preferencesRepository: UserPreferencesRepository,
) : ViewModel() {

  private val _uiState = MutableStateFlow(InvoicesUiState())
  val uiState: StateFlow<InvoicesUiState> = _uiState.asStateFlow()

  val savedInvoices = repository.invoices.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
  val businessProfiles = repository.businessProfiles.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
  val clients = repository.clients.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
  val catalogItems = repository.catalogItems.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
  val visualTemplates = repository.visualTemplates.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
  val recurringSchedules = repository.recurringSchedules.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
  val preferences = preferencesRepository.preferencesFlow.stateIn(
    viewModelScope,
    SharingStarted.WhileSubscribed(5_000),
    com.pdftools.core.data.preferences.UserPreferences(),
  )

  fun setInvoiceAppLock(enabled: Boolean) {
    viewModelScope.launch {
      preferencesRepository.setInvoiceAppLockEnabled(enabled)
      showBanner(if (enabled) "Biometric lock enabled for Invoices" else "Biometric lock disabled")
    }
  }

  fun dismissBanner() = _uiState.update { it.copy(statusBanner = null, errorMessage = null) }

  fun closePreview() = _uiState.update { it.copy(previewPdfFile = null) }

  fun dismissPasswordDialog() = _uiState.update {
    it.copy(passwordPromptFileName = null, passwordPromptError = null, pendingPasswordAction = null)
  }

  // ==================== TOOL 1: CREATE INVOICE ====================

  fun updateDraft(transform: (InvoiceDocument) -> InvoiceDocument) {
    _uiState.update { st ->
      val updated = TaxEngine.recalculate(transform(st.draftInvoice))
      st.copy(draftInvoice = updated, errorMessage = null)
    }
  }

  fun switchDocumentType(type: InvoiceType) {
    viewModelScope.launch {
      val current = _uiState.value.draftInvoice
      val nextNumber = runCatching { repository.allocateNextInvoiceNumber(type) }
        .getOrDefault("${type.defaultPrefix}-2026-0001")
      val nextRegime =
        if (type == InvoiceType.BILL_OF_SUPPLY) TaxRegime.NONE
        else if (current.style.templateId == InvoiceTemplateId.INDIA_GST) TaxRegime.INDIA_GST
        else current.taxRegime
      updateDraft { doc ->
        doc.copy(
          type = type,
          invoiceNumber = nextNumber,
          taxRegime = nextRegime,
        )
      }
    }
  }

  fun loadSampleTemplate(indianGst: Boolean) {
    val sample = InvoiceRepository.createSampleInvoice(indianGst = indianGst)
    _uiState.update { it.copy(draftInvoice = sample, statusBanner = if (indianGst) "Loaded India GST sample" else "Loaded EU VAT sample") }
  }

  fun startNewBlankInvoice(type: InvoiceType = InvoiceType.INVOICE) {
    viewModelScope.launch {
      val num = runCatching { repository.allocateNextInvoiceNumber(type) }.getOrDefault("${type.defaultPrefix}-2026-0001")
      val defaultSeller = businessProfiles.value.firstOrNull() ?: _uiState.value.draftInvoice.seller
      val today = java.time.LocalDate.now()
      val fresh = TaxEngine.recalculate(
        InvoiceDocument(
          id = UUID.randomUUID().toString(),
          type = type,
          status = InvoiceStatus.DRAFT,
          invoiceNumber = num,
          issueDate = today.toString(),
          dueDate = today.plusDays(14).toString(),
          currencyCode = if (defaultSeller.address.countryCode == "IN") "INR" else "EUR",
          taxRegime = if (defaultSeller.address.countryCode == "IN") TaxRegime.INDIA_GST else TaxRegime.STANDARD_VAT,
          seller = defaultSeller,
        )
      )
      _uiState.update { it.copy(draftInvoice = fresh, statusBanner = "Started new ${type.label} ($num)") }
    }
  }

  fun loadSavedInvoice(doc: InvoiceDocument) {
    _uiState.update { it.copy(draftInvoice = TaxEngine.recalculate(doc), statusBanner = "Loaded ${doc.invoiceNumber}") }
  }

  fun saveDraftToRoom(status: InvoiceStatus = _uiState.value.draftInvoice.status) {
    viewModelScope.launch {
      runCatching {
        val saved = repository.saveInvoice(_uiState.value.draftInvoice.copy(status = status))
        _uiState.update { it.copy(draftInvoice = saved, statusBanner = "Saved ${saved.invoiceNumber} (${saved.status.label})") }
      }.onFailure { err ->
        _uiState.update { it.copy(errorMessage = err.message ?: "Failed to save invoice") }
      }
    }
  }

  fun updateSavedInvoiceStatus(id: String, status: InvoiceStatus) {
    viewModelScope.launch {
      repository.updateInvoiceStatus(id, status)
      if (_uiState.value.draftInvoice.id == id) {
        _uiState.update { it.copy(draftInvoice = it.draftInvoice.copy(status = status)) }
      }
      showBanner("Marked invoice as ${status.label}")
    }
  }

  fun duplicateSavedInvoice(doc: InvoiceDocument) {
    viewModelScope.launch {
      runCatching { repository.duplicateInvoice(doc) }
        .onSuccess { dup ->
          _uiState.update { it.copy(draftInvoice = dup, statusBanner = "Duplicated as ${dup.invoiceNumber}") }
        }
        .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
    }
  }

  fun createCreditNote(doc: InvoiceDocument) {
    viewModelScope.launch {
      runCatching { repository.createCreditNoteFrom(doc) }
        .onSuccess { cn ->
          _uiState.update { it.copy(draftInvoice = cn, statusBanner = "Created Credit Note ${cn.invoiceNumber}") }
        }
        .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
    }
  }

  fun deleteSavedInvoice(id: String) {
    viewModelScope.launch {
      repository.deleteInvoice(id)
      showBanner("Deleted invoice record")
    }
  }

  fun saveCurrentSellerAsProfile() {
    viewModelScope.launch {
      val seller = _uiState.value.draftInvoice.seller
      repository.saveBusinessProfile(seller)
      showBanner("Saved business profile '${seller.name.ifBlank { "Default" }}'")
    }
  }

  fun saveCurrentBuyerAsClient() {
    viewModelScope.launch {
      val buyer = _uiState.value.draftInvoice.buyer
      repository.saveClient(buyer)
      showBanner("Saved client '${buyer.name.ifBlank { "Client" }}'")
    }
  }

  fun saveLineItemToCatalog(item: InvoiceLineItem) {
    viewModelScope.launch {
      repository.saveCatalogItem(item.copy(id = UUID.randomUUID().toString()))
      showBanner("Saved '${item.name.ifBlank { "Item" }}' to catalog")
    }
  }

  fun importImageAsset(uri: Uri, target: String) {
    viewModelScope.launch {
      runCatching {
        val ext = if (appContext.contentResolver.getType(uri)?.contains("png") == true) ".png" else ".jpg"
        val copied = workspaceManager.copyUriToTempFile(uri, prefix = "inv_${target}_", extension = ext)
        // Persist in app filesDir so saved invoices keep logo/signature across cache clears
        val assetDir = File(appContext.filesDir, "invoice_assets").apply { mkdirs() }
        val permanent = File(assetDir, "${target}_${System.currentTimeMillis()}$ext")
        copied.copyTo(permanent, overwrite = true)
        copied.delete()
        permanent.absolutePath
      }.onSuccess { path ->
        when (target) {
          "logo" -> updateDraft { it.copy(seller = it.seller.copy(logoImagePath = path)) }
          "signature" -> updateDraft { it.copy(style = it.style.copy(signatureImagePath = path, showSignature = true)) }
        }
        showBanner("Attached ${if (target == "logo") "company logo" else "signature image"}")
      }.onFailure { err ->
        _uiState.update { it.copy(errorMessage = "Could not load image: ${err.message}") }
      }
    }
  }

  fun scheduleRecurringReminder(intervalDays: Int) {
    viewModelScope.launch {
      val doc = _uiState.value.draftInvoice
      val nextDue = System.currentTimeMillis() + TimeUnit.DAYS.toMillis(intervalDays.coerceAtLeast(1).toLong())
      val sched = RecurringScheduleEntity(
        id = UUID.randomUUID().toString(),
        sourceInvoiceId = doc.id,
        invoiceTitle = doc.invoiceNumber,
        buyerName = doc.buyer.name.ifBlank { "Client" },
        intervalDays = intervalDays.coerceAtLeast(1),
        nextDueEpochMillis = nextDue,
        active = true,
      )
      repository.saveRecurringSchedule(sched)
      recurringScheduler.scheduleOneTimeReminder(sched)
      showBanner("Scheduled recurring reminder every $intervalDays day(s)")
    }
  }

  fun previewDraftInvoicePdf() {
    viewModelScope.launch {
      runBusy("Rendering live invoice preview…") {
        val doc = TaxEngine.recalculate(_uiState.value.draftInvoice)
        val visual = resolveVisualTemplateFor(doc)
        val out = File(workspaceManager.tempDir, "preview_${doc.invoiceNumber.replace(Regex("[^A-Za-z0-9_-]"), "_")}.pdf")
        pdfRenderer.renderToFile(
          rawDoc = doc,
          outputFile = out,
          context = appContext,
          visualTemplate = visual,
          strictConsistencyCheck = false,
          onProgress = { p, m -> updateProgress(p, m) },
        )
        _uiState.update {
          it.copy(
            previewPdfFile = out,
            previewDisplayName = "${doc.invoiceNumber}.pdf",
          )
        }
      }
    }
  }

  fun exportDraftInvoicePdf(markIssued: Boolean = true) {
    viewModelScope.launch {
      runBusy("Generating invoice PDF…") {
        val doc = TaxEngine.recalculate(
          if (markIssued && _uiState.value.draftInvoice.status == InvoiceStatus.DRAFT) {
            _uiState.value.draftInvoice.copy(status = InvoiceStatus.ISSUED)
          } else {
            _uiState.value.draftInvoice
          }
        )
        val visual = resolveVisualTemplateFor(doc)
        val safeName = doc.invoiceNumber.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "Invoice" }
        val out = workspaceManager.createOutputFile(safeName, "pdf")
        pdfRenderer.renderToFile(
          rawDoc = doc,
          outputFile = out,
          context = appContext,
          visualTemplate = visual,
          strictConsistencyCheck = true,
          onProgress = { p, m -> updateProgress(p, m) },
        )
        runCatching { repository.saveInvoice(doc, exportedPdfPath = out.absolutePath) }
        _uiState.update {
          it.copy(
            draftInvoice = doc,
            lastOutcome = InvoiceWorkOutcome(
              title = "${doc.type.label} Ready",
              summary = "${doc.invoiceNumber} · ${out.name} (${out.length() / 1024} KB)",
              primaryFile = out,
              mimeType = "application/pdf",
            ),
            statusBanner = "Exported ${out.name}",
          )
        }
      }
    }
  }

  fun exportBackupToUri(targetUri: Uri) {
    viewModelScope.launch {
      runBusy("Exporting offline JSON backup…") {
        val backupJson = repository.exportBackupJson()
        withContext(Dispatchers.IO) {
          appContext.contentResolver.openOutputStream(targetUri)?.use { out ->
            out.write(backupJson.toByteArray(Charsets.UTF_8))
          } ?: error("Cannot open destination URI for backup")
        }
        showBanner("Exported complete invoice JSON backup")
      }
    }
  }

  fun importBackupFromUri(sourceUri: Uri) {
    viewModelScope.launch {
      runBusy("Importing invoice JSON backup…") {
        val raw = withContext(Dispatchers.IO) {
          appContext.contentResolver.openInputStream(sourceUri)?.bufferedReader()?.use { it.readText() }
            ?: error("Cannot read backup file")
        }
        val summary = repository.importBackupJson(raw, replaceExisting = false)
        showBanner(
          "Imported ${summary.invoicesImported} invoices, ${summary.clientsImported} clients, ${summary.templatesImported} templates"
        )
      }
    }
  }

  // ==================== TOOL 2: VISUAL INVOICE EDITOR ====================

  fun updateVisualTemplate(transform: (VisualInvoiceTemplate) -> VisualInvoiceTemplate) {
    _uiState.update { it.copy(activeVisualTemplate = transform(it.activeVisualTemplate)) }
  }

  fun toggleVisualSampleRegime() {
    _uiState.update { it.copy(visualSampleIndianGst = !it.visualSampleIndianGst) }
  }

  fun saveActiveVisualTemplate() {
    viewModelScope.launch {
      val saved = repository.saveVisualTemplate(_uiState.value.activeVisualTemplate)
      _uiState.update {
        it.copy(
          activeVisualTemplate = saved,
          statusBanner = "Saved visual template '${saved.name}'",
        )
      }
    }
  }

  fun loadVisualTemplate(template: VisualInvoiceTemplate) {
    _uiState.update { it.copy(activeVisualTemplate = template, statusBanner = "Loaded template '${template.name}'") }
  }

  fun applyVisualTemplateToInvoice(template: VisualInvoiceTemplate) {
    viewModelScope.launch {
      val saved = repository.saveVisualTemplate(template)
      updateDraft { doc ->
        doc.copy(
          style = doc.style.copy(
            templateId = InvoiceTemplateId.CUSTOM_VISUAL,
            customVisualTemplateId = saved.id,
            accentColorHex = saved.accentColorHex,
          )
        )
      }
      showBanner("Applied '${saved.name}' to active invoice")
    }
  }

  fun previewVisualTemplatePdf() {
    viewModelScope.launch {
      runBusy("Rendering visual layout PDF…") {
        val sample = InvoiceRepository.createSampleInvoice(indianGst = _uiState.value.visualSampleIndianGst).let {
          it.copy(style = it.style.copy(templateId = InvoiceTemplateId.CUSTOM_VISUAL))
        }
        val out = File(workspaceManager.tempDir, "visual_template_preview.pdf")
        pdfRenderer.renderToFile(
          rawDoc = sample,
          outputFile = out,
          context = appContext,
          visualTemplate = _uiState.value.activeVisualTemplate,
          strictConsistencyCheck = false,
          onProgress = { p, m -> updateProgress(p, m) },
        )
        _uiState.update {
          it.copy(previewPdfFile = out, previewDisplayName = "${_uiState.value.activeVisualTemplate.name}.pdf")
        }
      }
    }
  }

  fun exportVisualTemplateToUri(targetUri: Uri) {
    viewModelScope.launch {
      runCatching {
        val raw = repository.exportVisualTemplateJson(_uiState.value.activeVisualTemplate)
        withContext(Dispatchers.IO) {
          appContext.contentResolver.openOutputStream(targetUri)?.use { it.write(raw.toByteArray(Charsets.UTF_8)) }
        }
      }.onSuccess { showBanner("Exported visual template JSON") }
        .onFailure { err -> _uiState.update { it.copy(errorMessage = err.message) } }
    }
  }

  fun importVisualTemplateFromUri(sourceUri: Uri) {
    viewModelScope.launch {
      runCatching {
        val raw = withContext(Dispatchers.IO) {
          appContext.contentResolver.openInputStream(sourceUri)?.bufferedReader()?.use { it.readText() }
            ?: error("Cannot read template file")
        }
        val parsed = repository.parseVisualTemplateJson(raw)
        repository.saveVisualTemplate(parsed)
      }.onSuccess { tmpl ->
        _uiState.update { it.copy(activeVisualTemplate = tmpl, statusBanner = "Imported template '${tmpl.name}'") }
      }.onFailure { err ->
        _uiState.update { it.copy(errorMessage = "Invalid template JSON: ${err.message}") }
      }
    }
  }

  // ==================== TOOL 3: CREATE E-INVOICE (ZUGFERD / FACTUR-X) ====================

  fun setEInvoiceProfile(profile: EInvoiceProfile) {
    _uiState.update { it.copy(selectedEInvoiceProfile = profile) }
  }

  fun setAfRelationship(rel: String) {
    _uiState.update { it.copy(afRelationship = rel) }
  }

  fun generateEInvoicePdfA3() {
    viewModelScope.launch {
      runBusy("Generating ZUGFeRD / Factur-X e-Invoice…") {
        val doc = TaxEngine.recalculate(_uiState.value.draftInvoice)
        val profile = _uiState.value.selectedEInvoiceProfile
        val afRel = _uiState.value.afRelationship
        val safeName = doc.invoiceNumber.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "EInvoice" }

        updateProgress(0.15f, "Generating CII D16B XML (${profile.label})…")
        val xml = CiiXmlGenerator.generate(doc, profile)
        val xmlFile = workspaceManager.createOutputFile("${safeName}_factur-x", "xml")
        withContext(Dispatchers.IO) { xmlFile.writeText(xml, Charsets.UTF_8) }

        updateProgress(0.32f, "Rendering visual PDF invoice…")
        val visualPdf = File(workspaceManager.tempDir, "einvoice_visual_${System.currentTimeMillis()}.pdf")
        try {
          pdfRenderer.renderToFile(
            rawDoc = doc,
            outputFile = visualPdf,
            context = appContext,
            visualTemplate = resolveVisualTemplateFor(doc),
            strictConsistencyCheck = true,
          )

          val outPdfA3 = workspaceManager.createOutputFile("${safeName}_ZUGFeRD_${profile.name}", "pdf")
          val embedResult = pdfA3Embedder.embedXmlIntoPdfA3(
            sourcePdf = visualPdf,
            xmlContent = xml,
            outputFile = outPdfA3,
            profile = profile,
            attachmentFileName = "factur-x.xml",
            afRelationship = afRel,
            documentType = if (doc.type == InvoiceType.CREDIT_NOTE) "CREDIT_NOTE" else "INVOICE",
            onProgress = { p, msg -> updateProgress(0.42f + p * 0.45f, msg) },
          )

          updateProgress(0.92f, "Running core EN 16931 & PDF/A-3 checks…")
          val report = validator.validateFile(outPdfA3, ValidationRuleset.EN_16931)
          runCatching { repository.saveInvoice(doc.copy(status = InvoiceStatus.ISSUED), exportedPdfPath = outPdfA3.absolutePath) }

          _uiState.update {
            it.copy(
              lastOutcome = InvoiceWorkOutcome(
                title = "PDF/A-3b e-Invoice Created",
                summary = "${outPdfA3.name} · Profile: ${profile.label} · /AF: ${embedResult.hasAfArray} · Core check: ${if (report.isValid) "PASS" else "${report.fatalCount} issue(s)"}",
                primaryFile = outPdfA3,
                secondaryFile = xmlFile,
                mimeType = "application/pdf",
                validationReport = report,
                pdfA3Result = embedResult,
              ),
              statusBanner = "Created ${outPdfA3.name} (${profile.label})",
            )
          }
        } finally {
          runCatching { visualPdf.delete() }
        }
      }
    }
  }

  // ==================== TOOL 4: PDF TO E-INVOICE ====================

  fun loadPdfForEInvoiceExtraction(uri: Uri, password: String? = null) {
    viewModelScope.launch {
      runBusy("Inspecting & extracting PDF invoice…") {
        val picked = workspaceManager.inspectUri(uri)
        val tempPdf = workspaceManager.copyUriToTempFile(uri, prefix = "p2e_", extension = ".pdf")
        try {
          pdfRepository.inspectFile(tempPdf, picked.displayName, password)
        } catch (_: PdfPasswordRequiredException) {
          _uiState.update {
            it.copy(
              pdfToEInvoiceSourceFile = tempPdf,
              pdfToEInvoiceSourceName = picked.displayName,
              passwordPromptFileName = picked.displayName,
              passwordPromptError = null,
              pendingPasswordAction = "PDF_TO_EINVOICE",
              isBusy = false,
            )
          }
          return@runBusy
        } catch (_: PdfWrongPasswordException) {
          _uiState.update {
            it.copy(
              passwordPromptFileName = picked.displayName,
              passwordPromptError = "Incorrect password — please try again.",
              pendingPasswordAction = "PDF_TO_EINVOICE",
              isBusy = false,
            )
          }
          return@runBusy
        }

        extractFromLocalPdf(tempPdf, picked.displayName, password)
      }
    }
  }

  private suspend fun extractFromLocalPdf(file: File, displayName: String, password: String?) {
    val result = pdfExtractor.extractFromPdf(
      pdfFile = file,
      password = password,
      ocrEngine = ocrCoordinator.engineFor(OcrProvider.ML_KIT),
      onProgress = { p, msg -> updateProgress(p, msg) },
    )
    _uiState.update {
      it.copy(
        pdfToEInvoiceSourceFile = file,
        pdfToEInvoiceSourceName = displayName,
        pdfToEInvoicePassword = password,
        extractionResult = result,
        extractionReviewDoc = result.draftDocument,
        extractionPreCheckReport = null,
        passwordPromptFileName = null,
        passwordPromptError = null,
        pendingPasswordAction = null,
        statusBanner = "Extracted ${result.fieldConfidences.size - result.missingRequiredCount}/${result.fieldConfidences.size} fields${if (result.usedOcr) " (via OCR)" else ""}",
      )
    }
  }

  fun updateExtractionReviewDoc(transform: (InvoiceDocument) -> InvoiceDocument) {
    _uiState.update { st ->
      val current = st.extractionReviewDoc ?: return@update st
      st.copy(extractionReviewDoc = TaxEngine.recalculate(transform(current)), extractionPreCheckReport = null)
    }
  }

  fun runPreSaveValidationForExtraction() {
    val doc = _uiState.value.extractionReviewDoc ?: return
    val profile = _uiState.value.selectedEInvoiceProfile
    val xml = CiiXmlGenerator.generate(TaxEngine.recalculate(doc), profile)
    val report = validator.validateXml(xml, sourceFileName = "factur-x.xml", ruleset = ValidationRuleset.EN_16931)
    _uiState.update { it.copy(extractionPreCheckReport = report) }
  }

  fun embedReviewedEInvoiceIntoPdf() {
    viewModelScope.launch {
      val sourcePdf = _uiState.value.pdfToEInvoiceSourceFile ?: return@launch
      val reviewDoc = _uiState.value.extractionReviewDoc ?: return@launch
      runBusy("Embedding EN 16931 XML into PDF/A-3b…") {
        val doc = TaxEngine.recalculate(reviewDoc)
        val profile = _uiState.value.selectedEInvoiceProfile
        val xml = CiiXmlGenerator.generate(doc, profile)
        val preReport = validator.validateXml(xml, "factur-x.xml", ValidationRuleset.EN_16931)
        _uiState.update { it.copy(extractionPreCheckReport = preReport) }

        val safeBase = _uiState.value.pdfToEInvoiceSourceName.substringBeforeLast('.').ifBlank { "Converted" }
        val outFile = workspaceManager.createOutputFile("${safeBase}_eInvoice_PDFA3", "pdf")
        val embed = pdfA3Embedder.embedXmlIntoPdfA3(
          sourcePdf = sourcePdf,
          xmlContent = xml,
          outputFile = outFile,
          profile = profile,
          afRelationship = _uiState.value.afRelationship,
          password = _uiState.value.pdfToEInvoicePassword,
          onProgress = { p, msg -> updateProgress(p, msg) },
        )
        val finalReport = validator.validateFile(outFile, ValidationRuleset.EN_16931)
        _uiState.update {
          it.copy(
            lastOutcome = InvoiceWorkOutcome(
              title = "Converted to PDF/A-3b e-Invoice",
              summary = "${outFile.name} · Profile: ${profile.label} · Core rules: ${if (finalReport.isValid) "PASS" else "${finalReport.fatalCount} fatal"}",
              primaryFile = outFile,
              validationReport = finalReport,
              pdfA3Result = embed,
            ),
            statusBanner = "Created hybrid e-Invoice ${outFile.name}",
          )
        }
      }
    }
  }

  // ==================== TOOL 5: XML E-INVOICE TO PDF ====================

  fun loadXmlOrPdfForRender(uri: Uri, password: String? = null) {
    viewModelScope.launch {
      runBusy("Parsing e-Invoice XML…") {
        val picked = workspaceManager.inspectUri(uri)
        val ext = if (picked.displayName.endsWith(".pdf", true)) ".pdf" else ".xml"
        val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "x2p_", extension = ext)
        val parsed = withContext(Dispatchers.IO) { EInvoiceXmlParser.parseFromFile(tempFile, password) }
        _uiState.update {
          it.copy(
            xmlImportFile = tempFile,
            xmlImportName = picked.displayName,
            xmlParseResult = parsed,
            xmlRenderTemplate = if (parsed.document.currencyCode == "INR") InvoiceTemplateId.INDIA_GST else InvoiceTemplateId.MODERN,
            statusBanner = "Parsed ${parsed.detectedProfile} (${parsed.document.invoiceNumber})",
          )
        }
      }
    }
  }

  fun setXmlRenderTemplate(templateId: InvoiceTemplateId) {
    _uiState.update { it.copy(xmlRenderTemplate = templateId) }
  }

  fun setXmlRenderHybrid(enabled: Boolean) {
    _uiState.update { it.copy(xmlRenderHybridPdfA3 = enabled) }
  }

  fun renderParsedXmlToPdf() {
    viewModelScope.launch {
      val parsed = _uiState.value.xmlParseResult ?: return@launch
      runBusy("Rendering readable invoice PDF…") {
        val styledDoc = parsed.document.copy(
          style = parsed.document.style.copy(templateId = _uiState.value.xmlRenderTemplate)
        )
        val safeName = styledDoc.invoiceNumber.replace(Regex("[^A-Za-z0-9._-]"), "_").ifBlank { "Invoice" }
        if (_uiState.value.xmlRenderHybridPdfA3) {
          val tempVisual = File(workspaceManager.tempDir, "x2p_vis_${System.currentTimeMillis()}.pdf")
          try {
            pdfRenderer.renderToFile(
              rawDoc = styledDoc,
              outputFile = tempVisual,
              context = appContext,
              strictConsistencyCheck = false,
              onProgress = { p, m -> updateProgress(p * 0.5f, m) },
            )
            val out = workspaceManager.createOutputFile("${safeName}_hybrid_PDFA3", "pdf")
            val embed = pdfA3Embedder.embedXmlIntoPdfA3(
              sourcePdf = tempVisual,
              xmlContent = parsed.rawXml,
              outputFile = out,
              profile = EInvoiceProfile.EN_16931,
              attachmentFileName = parsed.sourceAttachmentName ?: "factur-x.xml",
              onProgress = { p, m -> updateProgress(0.5f + p * 0.5f, m) },
            )
            _uiState.update {
              it.copy(
                lastOutcome = InvoiceWorkOutcome(
                  title = "Hybrid PDF/A-3 Rendered",
                  summary = "${out.name} · Embedded original ${parsed.syntax.label}",
                  primaryFile = out,
                  pdfA3Result = embed,
                ),
                statusBanner = "Rendered hybrid PDF/A-3 ${out.name}",
              )
            }
          } finally {
            runCatching { tempVisual.delete() }
          }
        } else {
          val out = workspaceManager.createOutputFile(safeName, "pdf")
          pdfRenderer.renderToFile(
            rawDoc = styledDoc,
            outputFile = out,
            context = appContext,
            strictConsistencyCheck = false,
            onProgress = { p, m -> updateProgress(p, m) },
          )
          _uiState.update {
            it.copy(
              lastOutcome = InvoiceWorkOutcome(
                title = "Invoice PDF Rendered",
                summary = "${out.name} · ${parsed.detectedProfile} · Template: ${_uiState.value.xmlRenderTemplate.label}",
                primaryFile = out,
              ),
              statusBanner = "Rendered ${out.name}",
            )
          }
        }
      }
    }
  }

  // ==================== TOOL 6: VALIDATE E-INVOICE ====================

  fun setValidationRuleset(ruleset: ValidationRuleset) {
    _uiState.update { it.copy(selectedRuleset = ruleset) }
    val target = _uiState.value.validateTargetFile
    if (target != null && target.exists()) {
      runValidationOnFile(target, _uiState.value.validateTargetName, ruleset)
    }
  }

  fun pickFileForValidation(uri: Uri) {
    viewModelScope.launch {
      runBusy("Validating e-Invoice…") {
        val picked = workspaceManager.inspectUri(uri)
        val ext = if (picked.displayName.endsWith(".pdf", true)) ".pdf" else ".xml"
        val temp = workspaceManager.copyUriToTempFile(uri, prefix = "val_", extension = ext)
        val report = withContext(Dispatchers.IO) {
          validator.validateFile(temp, _uiState.value.selectedRuleset)
        }
        _uiState.update {
          it.copy(
            validateTargetFile = temp,
            validateTargetName = picked.displayName,
            validationReport = report,
            statusBanner = if (report.isValid) "Core rules passed (${report.warningCount} warning(s))" else "${report.fatalCount} fatal error(s) found",
          )
        }
      }
    }
  }

  private fun runValidationOnFile(file: File, name: String, ruleset: ValidationRuleset) {
    viewModelScope.launch {
      runBusy("Re-validating with ${ruleset.label}…") {
        val report = withContext(Dispatchers.IO) { validator.validateFile(file, ruleset) }
        _uiState.update {
          it.copy(
            validateTargetFile = file,
            validateTargetName = name,
            validationReport = report,
          )
        }
      }
    }
  }

  fun exportValidationReportPdf() {
    viewModelScope.launch {
      val report = _uiState.value.validationReport ?: return@launch
      runBusy("Exporting validation report PDF…") {
        val out = workspaceManager.createOutputFile("ValidationReport_${report.sourceFileName.substringBeforeLast('.')}", "pdf")
        validator.exportReportPdf(report, out, appContext)
        _uiState.update {
          it.copy(
            lastOutcome = InvoiceWorkOutcome(
              title = "Validation Report PDF Ready",
              summary = out.name,
              primaryFile = out,
              validationReport = report,
            ),
            statusBanner = "Exported ${out.name}",
          )
        }
      }
    }
  }

  fun exportValidationReportJson() {
    viewModelScope.launch {
      val report = _uiState.value.validationReport ?: return@launch
      runBusy("Exporting validation report JSON…") {
        val out = workspaceManager.createOutputFile("ValidationReport_${report.sourceFileName.substringBeforeLast('.')}", "json")
        withContext(Dispatchers.IO) { out.writeText(validator.exportReportJson(report), Charsets.UTF_8) }
        _uiState.update {
          it.copy(
            lastOutcome = InvoiceWorkOutcome(
              title = "Validation Report JSON Ready",
              summary = out.name,
              primaryFile = out,
              mimeType = "application/json",
              validationReport = report,
            ),
            statusBanner = "Exported ${out.name}",
          )
        }
      }
    }
  }

  fun submitPasswordForPendingFile(password: String) {
    val action = _uiState.value.pendingPasswordAction
    val file = _uiState.value.pdfToEInvoiceSourceFile
    val name = _uiState.value.pdfToEInvoiceSourceName
    if (action == "PDF_TO_EINVOICE" && file != null) {
      viewModelScope.launch {
        runBusy("Unlocking & extracting PDF…") {
          try {
            pdfRepository.inspectFile(file, name, password)
            extractFromLocalPdf(file, name, password)
          } catch (_: PdfWrongPasswordException) {
            _uiState.update { it.copy(passwordPromptError = "Incorrect password — please try again.") }
          }
        }
      }
    }
  }

  // ==================== SHARED UTILITIES ====================

  fun openPreviewForFile(file: File, displayName: String = file.name) {
    _uiState.update { it.copy(previewPdfFile = file, previewDisplayName = displayName) }
  }

  fun shareFile(context: Context, file: File, mimeType: String = "application/pdf") {
    runCatching {
      val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
      val intent = Intent(Intent.ACTION_SEND).apply {
        type = mimeType
        putExtra(Intent.EXTRA_STREAM, uri)
        addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
      }
      context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
    }.onFailure { err ->
      _uiState.update { it.copy(errorMessage = "Could not share file: ${err.message}") }
    }
  }

  private suspend fun resolveVisualTemplateFor(doc: InvoiceDocument): VisualInvoiceTemplate? {
    if (doc.style.templateId != InvoiceTemplateId.CUSTOM_VISUAL) return null
    val id = doc.style.customVisualTemplateId
    return if (!id.isNullOrBlank()) {
      repository.getVisualTemplate(id) ?: _uiState.value.activeVisualTemplate
    } else {
      _uiState.value.activeVisualTemplate
    }
  }

  private suspend fun runBusy(initialMessage: String, block: suspend () -> Unit) {
    _uiState.update { it.copy(isBusy = true, progressFraction = 0.05f, progressMessage = initialMessage, errorMessage = null) }
    try {
      block()
    } catch (e: Exception) {
      _uiState.update { it.copy(errorMessage = e.message ?: "Operation failed") }
    } finally {
      _uiState.update { it.copy(isBusy = false, progressFraction = 0f, progressMessage = "") }
    }
  }

  private fun updateProgress(fraction: Float, message: String) {
    _uiState.update { it.copy(progressFraction = fraction.coerceIn(0f, 1f), progressMessage = message) }
  }

  private fun showBanner(msg: String) {
    _uiState.update { it.copy(statusBanner = msg) }
  }
}
