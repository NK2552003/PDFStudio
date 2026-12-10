package com.pdftools.feature.viewcheck

import android.content.Context
import android.net.Uri
import android.provider.DocumentsContract
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.ConverterRegistry
import com.pdftools.core.convert.DocumentFormatDetector
import com.pdftools.core.data.local.TrustedCertEntity
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.repository.ViewerDataRepository
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.CheckPdfAUseCase
import com.pdftools.core.pdf.usecase.ComparePdfsUseCase
import com.pdftools.core.pdf.usecase.DetailedPdfACheckReport
import com.pdftools.core.pdf.usecase.IndexablePdfSource
import com.pdftools.core.pdf.usecase.MultiPdfSearchOptions
import com.pdftools.core.pdf.usecase.PdfComparisonReport
import com.pdftools.core.pdf.usecase.PdfSignatureVerificationReport
import com.pdftools.core.pdf.usecase.PdfViewerPreferencesConfig
import com.pdftools.core.pdf.usecase.SearchExecutionSummary
import com.pdftools.core.pdf.usecase.SearchInPdfsUseCase
import com.pdftools.core.pdf.usecase.VerifyPdfSignaturesUseCase
import com.pdftools.core.pdf.usecase.ViewerPreferencesUseCase
import com.pdftools.core.pdf.usecase.ViewerPrefsWriteResult
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.pdftools.core.pdf.worker.PdfWorkCoordinator
import com.pdftools.core.pdf.worker.PdfWorkState
import com.pdftools.core.pdf.worker.PdfWorkTask
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.UUID
import javax.inject.Inject

data class PickedLocalPdf(
  val file: File,
  val displayName: String,
  val uriString: String,
)

data class ViewCheckWorkProgress(
  val isRunning: Boolean = false,
  val fraction: Float = 0f,
  val statusMessage: String = "",
  val errorMessage: String? = null,
)

@HiltViewModel
class ViewCheckViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  val workspaceManager: PdfWorkspaceManager,
  val outputWriter: OutputWriter,
  val workCoordinator: PdfWorkCoordinator,
  val pageRenderer: PdfPageRenderer,
  val converterRegistry: ConverterRegistry,
  val viewerDataRepository: ViewerDataRepository,
  val comparePdfsUseCase: ComparePdfsUseCase,
  val searchInPdfsUseCase: SearchInPdfsUseCase,
  val checkPdfAUseCase: CheckPdfAUseCase,
  val verifySignaturesUseCase: VerifyPdfSignaturesUseCase,
  val viewerPreferencesUseCase: ViewerPreferencesUseCase,
) : ViewModel() {

  private val _workProgress = MutableStateFlow(ViewCheckWorkProgress())
  val workProgress: StateFlow<ViewCheckWorkProgress> = _workProgress.asStateFlow()

  private var activeWorkId: UUID? = null
  private var activeJobObserver: Job? = null

  // ── Shared User Trust List (Room) ─────────────────────────────────────────────────────
  val trustedCerts: StateFlow<List<TrustedCertEntity>> =
    viewerDataRepository.trustedCertificates.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  // ── Tool 1: View as PDF state ─────────────────────────────────────────────────────────
  private val _viewAsPdfResult = MutableStateFlow<PickedLocalPdf?>(null)
  val viewAsPdfResult: StateFlow<PickedLocalPdf?> = _viewAsPdfResult.asStateFlow()

  // ── Tool 2: Compare PDFs state ────────────────────────────────────────────────────────
  private val _compareReport = MutableStateFlow<PdfComparisonReport?>(null)
  val compareReport: StateFlow<PdfComparisonReport?> = _compareReport.asStateFlow()

  // ── Tool 3: Search in PDFs state ──────────────────────────────────────────────────────
  private val _searchSummary = MutableStateFlow<SearchExecutionSummary?>(null)
  val searchSummary: StateFlow<SearchExecutionSummary?> = _searchSummary.asStateFlow()

  // ── Tool 4: Check PDF/A state ─────────────────────────────────────────────────────────
  private val _pdfAReport = MutableStateFlow<DetailedPdfACheckReport?>(null)
  val pdfAReport: StateFlow<DetailedPdfACheckReport?> = _pdfAReport.asStateFlow()

  // ── Tool 5: Verify Signatures state ───────────────────────────────────────────────────
  private val _signatureReport = MutableStateFlow<PdfSignatureVerificationReport?>(null)
  val signatureReport: StateFlow<PdfSignatureVerificationReport?> = _signatureReport.asStateFlow()

  // ── Tool 6: Viewer Preferences state ──────────────────────────────────────────────────
  private val _viewerPrefsResult = MutableStateFlow<ViewerPrefsWriteResult?>(null)
  val viewerPrefsResult: StateFlow<ViewerPrefsWriteResult?> = _viewerPrefsResult.asStateFlow()

  private val _toastMessage = MutableStateFlow<String?>(null)
  val toastMessage: StateFlow<String?> = _toastMessage.asStateFlow()

  fun clearToast() {
    _toastMessage.value = null
  }

  fun showToast(msg: String) {
    _toastMessage.value = msg
  }

  fun consumePendingHandoffFile(): PickedLocalPdf? {
    val file = workCoordinator.pendingHandoffFile ?: return null
    workCoordinator.pendingHandoffFile = null
    if (!file.exists()) return null
    return PickedLocalPdf(file = file, displayName = file.name, uriString = file.absolutePath)
  }

  fun cancelActiveWork() {
    activeWorkId?.let { workCoordinator.cancel(it) }
    activeJobObserver?.cancel()
    _workProgress.value = ViewCheckWorkProgress(isRunning = false, statusMessage = "Cancelled")
  }

  suspend fun copyPickedUri(uri: Uri, prefix: String = "vc_", defaultExt: String = ".pdf"): Result<PickedLocalPdf> =
    withContext(Dispatchers.IO) {
      runCatching {
        val meta = workspaceManager.inspectUri(uri)
        val ext =
          meta.displayName.substringAfterLast('.', "").takeIf { it.isNotBlank() && it.length <= 6 }?.let { ".$it" }
            ?: defaultExt
        val file = workspaceManager.copyUriToTempFile(uri, prefix = prefix, extension = ext)
        PickedLocalPdf(file = file, displayName = meta.displayName, uriString = uri.toString())
      }
    }

  /**
   * Walks a user-granted SAF directory tree (`ACTION_OPEN_DOCUMENT_TREE`) using `DocumentsContract`
   * (zero broad storage permissions — Google Play compliant) and collects all PDF files.
   */
  suspend fun collectPdfsFromTreeUri(treeUri: Uri): List<PickedLocalPdf> =
    withContext(Dispatchers.IO) {
      val collected = mutableListOf<PickedLocalPdf>()
      val rootDocId = runCatching { DocumentsContract.getTreeDocumentId(treeUri) }.getOrNull() ?: return@withContext emptyList()

      suspend fun walk(parentDocId: String, depth: Int) {
        if (depth > 4 || collected.size >= 80) return
        val childrenUri = DocumentsContract.buildChildDocumentsUriUsingTree(treeUri, parentDocId)
        val projection =
          arrayOf(
            DocumentsContract.Document.COLUMN_DOCUMENT_ID,
            DocumentsContract.Document.COLUMN_DISPLAY_NAME,
            DocumentsContract.Document.COLUMN_MIME_TYPE,
          )
        runCatching {
          context.contentResolver.query(childrenUri, projection, null, null, null)?.use { cursor ->
            while (cursor.moveToNext() && collected.size < 80) {
              val docId = cursor.getString(0) ?: continue
              val name = cursor.getString(1) ?: "document.pdf"
              val mime = cursor.getString(2) ?: ""
              if (mime == DocumentsContract.Document.MIME_TYPE_DIR) {
                walk(docId, depth + 1)
              } else if (mime == "application/pdf" || name.endsWith(".pdf", ignoreCase = true)) {
                val docUri = DocumentsContract.buildDocumentUriUsingTree(treeUri, docId)
                runCatching {
                  val local = workspaceManager.copyUriToTempFile(docUri, prefix = "tree_", extension = ".pdf")
                  collected.add(PickedLocalPdf(file = local, displayName = name, uriString = docUri.toString()))
                }
              }
            }
          }
        }
      }

      walk(rootDocId, 0)
      collected
    }

  // ── Tool 1: View as PDF (auto-convert any Phase 4 supported format via ConverterRegistry) ──

  fun convertAnyFileForViewing(uri: Uri, serverBaseUrl: String) {
    _viewAsPdfResult.value = null
    runViaWorkManager(
      toolId = ToolIds.VIEW_PDF,
      toolTitle = "View as PDF",
    ) { onProgress, isCancelled ->
      onProgress(ToolExecutionProgress(0.08f, "Inspecting selected file…"))
      val meta = workspaceManager.inspectUri(uri)
      val ext = DocumentFormatDetector.detectExtension(meta.displayName, meta.mimeType)

      if (ext == "pdf") {
        onProgress(ToolExecutionProgress(0.6f, "Opening PDF…"))
        val local = workspaceManager.copyUriToTempFile(uri, prefix = "view_", extension = ".pdf")
        val picked = PickedLocalPdf(local, meta.displayName, uri.toString())
        _viewAsPdfResult.value = picked
        return@runViaWorkManager ToolExecutionResult.Success(
          outputFiles = listOf(local),
          primaryMimeType = "application/pdf",
          summary = "Opened ${meta.displayName}",
        )
      }

      val converterToolId =
        DocumentFormatDetector.detectConvertToPdfToolId(meta.displayName, meta.mimeType)
          ?: return@runViaWorkManager ToolExecutionResult.Error(
            "Unsupported format (${meta.displayName}). Supported formats: PDF, DOCX, DOC, XLSX, XLS, PPTX, PPT, ODT, ODS, ODP, ODG, JPG, PNG, WebP, HEIC, SVG, TIFF, TXT, RTF, Markdown, HTML, EPUB, EML."
          )

      val converter =
        converterRegistry.getConverter(converterToolId)
          ?: return@runViaWorkManager ToolExecutionResult.Error("No on-device converter available for .$ext")

      onProgress(ToolExecutionProgress(0.20f, "Converting ${meta.displayName} to PDF…"))
      if (isCancelled()) return@runViaWorkManager ToolExecutionResult.Error("Cancelled")

      val convertResult =
        converter.convert(
          input = uri,
          options = ConvertOptions(serverBaseUrl = serverBaseUrl),
          progress = { p ->
            _workProgress.update { it.copy(fraction = 0.2f + 0.75f * p, statusMessage = "Converting ${meta.displayName} (${(p * 100).toInt()}%)…") }
          },
        )

      val outUri = convertResult.getOrElse { err ->
        return@runViaWorkManager ToolExecutionResult.Error(err.message ?: "Could not convert ${meta.displayName} to PDF.")
      }

      val pdfFile =
        if (outUri.scheme == "file" && outUri.path != null) File(outUri.path!!)
        else workspaceManager.copyUriToTempFile(outUri, prefix = "view_conv_", extension = ".pdf")

      val pdfName = meta.displayName.substringBeforeLast('.') + ".pdf"
      _viewAsPdfResult.value = PickedLocalPdf(pdfFile, pdfName, outUri.toString())
      ToolExecutionResult.Success(
        outputFiles = listOf(pdfFile),
        primaryMimeType = "application/pdf",
        summary = "Converted ${meta.displayName} to PDF for viewing",
      )
    }
  }

  // ── Tool 2: Compare PDFs ──────────────────────────────────────────────────────────────

  fun runComparePdfs(
    oldPdf: PickedLocalPdf,
    newPdf: PickedLocalPdf,
    ignoreWhitespace: Boolean,
    ignoreCase: Boolean,
    visualTolerance: Int,
  ) {
    _compareReport.value = null
    runViaWorkManager(
      toolId = ToolIds.COMPARE_PDFS,
      toolTitle = "Compare PDFs",
    ) { onProgress, isCancelled ->
      val report =
        comparePdfsUseCase.compareDocuments(
          oldFile = oldPdf.file,
          newFile = newPdf.file,
          oldDisplayName = oldPdf.displayName,
          newDisplayName = newPdf.displayName,
          ignoreWhitespace = ignoreWhitespace,
          ignoreCase = ignoreCase,
          visualTolerance = visualTolerance,
          includeVisualScan = true,
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      _compareReport.value = report
      ToolExecutionResult.Success(
        outputFiles = emptyList(),
        summary = "${report.modifiedPages} modified, ${report.addedPages} added, ${report.removedPages} removed page(s)",
      )
    }
  }

  fun exportCompareReport(asJson: Boolean, onReady: (File, String) -> Unit) {
    val report = _compareReport.value ?: return
    viewModelScope.launch {
      val ext = if (asJson) "json" else "pdf"
      val mime = if (asJson) "application/json" else "application/pdf"
      val outFile = workspaceManager.createOutputFile("compare_report_diff", ext)
      runCatching {
        if (asJson) comparePdfsUseCase.exportReportJson(report, outFile)
        else comparePdfsUseCase.exportReportPdf(report, outFile)
      }.onSuccess { f ->
        showToast("Exported ${f.name}")
        onReady(f, mime)
      }.onFailure { err ->
        showToast("Export failed: ${err.message}")
      }
    }
  }

  // ── Tool 3: Search in PDFs (Room FTS4 + WorkManager) ──────────────────────────────────

  fun runMultiPdfSearch(
    files: List<PickedLocalPdf>,
    options: MultiPdfSearchOptions,
  ) {
    _searchSummary.value = null
    runViaWorkManager(
      toolId = ToolIds.SEARCH_IN_PDFS,
      toolTitle = "Search in PDFs",
    ) { onProgress, isCancelled ->
      val sources =
        files.map { f ->
          IndexablePdfSource(
            fileKey = f.uriString.ifBlank { f.file.absolutePath },
            displayName = f.displayName,
            uriString = f.uriString,
            localFile = f.file,
          )
        }
      val summary =
        searchInPdfsUseCase.indexAndSearch(
          sources = sources,
          options = options,
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      _searchSummary.value = summary
      ToolExecutionResult.Success(
        outputFiles = emptyList(),
        summary = "${summary.totalMatches} match(es) across ${summary.totalFilesMatched} file(s)",
      )
    }
  }

  fun clearSearchIndex() {
    viewModelScope.launch {
      searchInPdfsUseCase.clearIndex()
      _searchSummary.value = null
      showToast("Full-text search index cleared")
    }
  }

  fun exportSearchResults(asCsv: Boolean, onReady: (File, String) -> Unit) {
    val summary = _searchSummary.value ?: return
    viewModelScope.launch {
      val ext = if (asCsv) "csv" else "txt"
      val mime = if (asCsv) "text/csv" else "text/plain"
      val outFile = workspaceManager.createOutputFile("pdf_search_matches", ext)
      runCatching {
        if (asCsv) searchInPdfsUseCase.exportResultsAsCsv(summary, outFile)
        else searchInPdfsUseCase.exportResultsAsText(summary, outFile)
      }.onSuccess { f ->
        showToast("Exported ${f.name}")
        onReady(f, mime)
      }.onFailure { err ->
        showToast("Export failed: ${err.message}")
      }
    }
  }

  // ── Tool 4: Check PDF/A ───────────────────────────────────────────────────────────────

  fun runPdfACheck(pdf: PickedLocalPdf) {
    _pdfAReport.value = null
    runViaWorkManager(
      toolId = ToolIds.CHECK_PDFA,
      toolTitle = "Check PDF/A",
    ) { onProgress, isCancelled ->
      val report =
        checkPdfAUseCase.checkFile(
          file = pdf.file,
          displayName = pdf.displayName,
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      _pdfAReport.value = report
      ToolExecutionResult.Success(
        outputFiles = emptyList(),
        summary = "${report.status.label} (${report.errorCount} error(s))",
      )
    }
  }

  fun exportPdfAReport(asJson: Boolean, onReady: (File, String) -> Unit) {
    val report = _pdfAReport.value ?: return
    viewModelScope.launch {
      val ext = if (asJson) "json" else "pdf"
      val mime = if (asJson) "application/json" else "application/pdf"
      val outFile = workspaceManager.createOutputFile("pdfa_check_report", ext)
      runCatching {
        if (asJson) checkPdfAUseCase.exportReportJson(report, outFile)
        else checkPdfAUseCase.exportReportPdf(report, outFile)
      }.onSuccess { f ->
        showToast("Exported ${f.name}")
        onReady(f, mime)
      }.onFailure { err ->
        showToast("Export failed: ${err.message}")
      }
    }
  }

  // ── Tool 5: Verify Signatures + User Trust List ───────────────────────────────────────

  fun runVerifySignatures(pdf: PickedLocalPdf, checkOnlineRevocation: Boolean) {
    _signatureReport.value = null
    runViaWorkManager(
      toolId = ToolIds.VERIFY_SIGNATURES,
      toolTitle = "Verify Signatures",
    ) { onProgress, isCancelled ->
      val userCerts = viewerDataRepository.getAllTrustedCertificates().map { it.pemBase64 }
      val report =
        verifySignaturesUseCase.verifyFile(
          file = pdf.file,
          displayName = pdf.displayName,
          userTrustedPemsBase64 = userCerts,
          checkOnlineRevocation = checkOnlineRevocation,
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      _signatureReport.value = report
      ToolExecutionResult.Success(
        outputFiles = emptyList(),
        summary = "Verified ${report.totalSignatures} signature(s)",
      )
    }
  }

  fun importTrustedCertificate(uri: Uri) {
    viewModelScope.launch(Dispatchers.IO) {
      runCatching {
        val rawBytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
          ?: error("Unable to read certificate file")
        val cf = CertificateFactory.getInstance("X.509")
        val cert = cf.generateCertificate(ByteArrayInputStream(rawBytes)) as X509Certificate
        val der = cert.encoded
        val sha256 = MessageDigest.getInstance("SHA-256").digest(der).joinToString("") { "%02X".format(it) }
        val base64 = Base64.getEncoder().encodeToString(der)
        val meta = workspaceManager.inspectUri(uri)
        viewerDataRepository.addTrustedCertificate(
          TrustedCertEntity(
            sha256Fingerprint = sha256,
            subjectName = cert.subjectX500Principal.name.ifBlank { meta.displayName },
            issuerName = cert.issuerX500Principal.name,
            pemBase64 = base64,
          )
        )
        meta.displayName
      }.onSuccess { name ->
        showToast("Added \"$name\" to trusted certificates")
      }.onFailure { err ->
        showToast("Invalid X.509 certificate: ${err.message}")
      }
    }
  }

  fun deleteTrustedCertificate(fingerprintSha256: String) {
    viewModelScope.launch {
      viewerDataRepository.removeTrustedCertificate(fingerprintSha256)
      showToast("Removed trusted certificate")
    }
  }

  fun exportSignatureReport(asJson: Boolean, onReady: (File, String) -> Unit) {
    val report = _signatureReport.value ?: return
    viewModelScope.launch {
      val ext = if (asJson) "json" else "pdf"
      val mime = if (asJson) "application/json" else "application/pdf"
      val outFile = workspaceManager.createOutputFile("signature_verify_report", ext)
      runCatching {
        if (asJson) verifySignaturesUseCase.exportReportJson(report, outFile)
        else verifySignaturesUseCase.exportReportPdf(report, outFile)
      }.onSuccess { f ->
        showToast("Exported ${f.name}")
        onReady(f, mime)
      }.onFailure { err ->
        showToast("Export failed: ${err.message}")
      }
    }
  }

  // ── Tool 6: Set Viewer Preferences ────────────────────────────────────────────────────

  suspend fun loadViewerPreferences(pdf: PickedLocalPdf): Result<PdfViewerPreferencesConfig> =
    runCatching { viewerPreferencesUseCase.readPreferences(pdf.file) }

  fun saveViewerPreferences(pdf: PickedLocalPdf, config: PdfViewerPreferencesConfig) {
    _viewerPrefsResult.value = null
    runViaWorkManager(
      toolId = ToolIds.SET_VIEWER_PREFS,
      toolTitle = "Set Viewer Preferences",
    ) { onProgress, _ ->
      val outFile = workspaceManager.createOutputFile("${pdf.displayName.removeSuffix(".pdf")}_prefs", "pdf")
      val res =
        viewerPreferencesUseCase.writeAndVerify(
          inputFile = pdf.file,
          outputFile = outFile,
          config = config,
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
        )
      _viewerPrefsResult.value = res
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        primaryMimeType = "application/pdf",
        summary =
          if (res.roundTripMatched) "Saved & verified ViewerPreferences"
          else "Saved ViewerPreferences",
      )
    }
  }

  // ── Shared WorkManager Runner ─────────────────────────────────────────────────────────

  private fun runViaWorkManager(
    toolId: String,
    toolTitle: String,
    block: suspend (
      onProgress: suspend (ToolExecutionProgress) -> Unit,
      isCancelled: () -> Boolean,
    ) -> ToolExecutionResult,
  ) {
    activeJobObserver?.cancel()
    _workProgress.value = ViewCheckWorkProgress(isRunning = true, fraction = 0.05f, statusMessage = "Starting $toolTitle…")

    val (workId, jobId) =
      workCoordinator.enqueue(
        PdfWorkTask(
          toolId = toolId,
          toolTitle = toolTitle,
          block = block,
        )
      )
    activeWorkId = workId
    activeJobObserver =
      viewModelScope.launch {
        workCoordinator.observeWork(workId, jobId).collect { state ->
          when (state) {
            is PdfWorkState.Idle -> Unit
            is PdfWorkState.Running -> {
              _workProgress.value =
                ViewCheckWorkProgress(
                  isRunning = true,
                  fraction = state.progress,
                  statusMessage = state.statusMessage,
                )
            }
            is PdfWorkState.Succeeded -> {
              _workProgress.value =
                ViewCheckWorkProgress(
                  isRunning = false,
                  fraction = 1f,
                  statusMessage = state.result.summary,
                )
              workCoordinator.clearJobResult(jobId)
            }
            is PdfWorkState.Failed -> {
              _workProgress.value =
                ViewCheckWorkProgress(
                  isRunning = false,
                  fraction = 0f,
                  statusMessage = "",
                  errorMessage = state.error.message,
                )
              workCoordinator.clearJobResult(jobId)
            }
            is PdfWorkState.Cancelled -> {
              _workProgress.value = ViewCheckWorkProgress(isRunning = false, statusMessage = "Cancelled")
              workCoordinator.clearJobResult(jobId)
            }
          }
        }
      }
  }
}
