package com.pdftools.feature.convert

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.convert.BatchConversionOrchestrator
import com.pdftools.core.convert.BatchInputFile
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.ConverterRegistry
import com.pdftools.core.convert.DocumentFormatDetector
import com.pdftools.core.convert.ExcelSheetMode
import com.pdftools.core.convert.HtmlExportTheme
import com.pdftools.core.convert.MarkdownTheme
import com.pdftools.core.convert.OfficeToPdfEngines
import com.pdftools.core.convert.PdfImageExportFormat
import com.pdftools.core.convert.PptConvertMode
import com.pdftools.core.convert.SlideLayoutMode
import com.pdftools.core.convert.TargetImageFormat
import com.pdftools.core.convert.TextLayoutMode
import com.pdftools.core.convert.TiffCompressionMode
import com.pdftools.core.convert.WordLayoutMode
import com.pdftools.core.convert.ServerConversionClient
import com.pdftools.core.convert.table.PdfTableDetector
import com.pdftools.core.convert.table.RichDetectedTable
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.preferences.UserPreferencesRepository
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.security.ServerCredentialsStore
import com.pdftools.core.ocr.TesseractLanguageManager
import com.pdftools.core.ocr.TesseractLanguagePack
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.pdf.worker.PdfWorkCoordinator
import com.pdftools.core.pdf.worker.PdfWorkState
import com.pdftools.core.pdf.worker.PdfWorkTask
import com.pdftools.core.ui.components.BatchOutputMode
import com.pdftools.core.ui.components.SelectedFileItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class DetectedBatchItem(
  val selected: SelectedFileItem,
  val batchFile: BatchInputFile,
  val formatBadge: String,
  val requiresServer: Boolean,
)

data class ConvertUiState(
  val toolId: String = "",
  val currentStep: Int = 0,
  val items: List<DetectedBatchItem> = emptyList(),
  val workState: PdfWorkState = PdfWorkState.Idle,
  val statusError: String? = null,
  val fidelityNote: String? = null,
  val engine: ConverterEngine = ConverterEngine.ON_DEVICE,
  val pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = false),
  val batchOutputMode: BatchOutputMode = BatchOutputMode.ONE_PER_FILE,
  // Phase 4 — Excel sheet discovery & options
  val discoveredSheetNames: List<String> = emptyList(),
  val selectedSheetIndices: Set<Int> = emptySet(),
  val usePrintArea: Boolean = true,
  val fitToWidth: Boolean = true,
  val showGridLines: Boolean = true,
  val repeatHeaderRow: Boolean = true,
  // Phase 4 — PowerPoint options
  val slideLayoutMode: SlideLayoutMode = SlideLayoutMode.ONE_PER_PAGE,
  // Phase 4 — Text & Markdown & EML options
  val monospaceText: Boolean = true,
  val textFontSizePt: Float = 10.5f,
  val markdownTheme: MarkdownTheme = MarkdownTheme.GITHUB,
  val appendEmlAttachments: Boolean = false,
  // Phase 4 — Images-to-PDF & Convert Images options
  val imagesPerPage: Int = 1,
  val imageQuality: Int = 85,
  val maxDimensionPx: Int? = null,
  val useTargetFileSizeKb: Boolean = false,
  val targetFileSizeKb: Int = 250,
  val targetImageFormat: TargetImageFormat = TargetImageFormat.KEEP,
  val stripExif: Boolean = true,
  val preserveExif: Boolean = true,
  val backgroundRgb: Int = 0xFFFFFF,
  val svgScaleFactor: Float = 2f,
  val lastRunUsedServerFallback: Boolean = false,
  // Phase 9 — Optional conversion server controls & consent state
  val useHighQualityServer: Boolean = false,
  val pendingServerConsentHost: String? = null,
  val pendingConsentToolTitle: String = "",
  val pendingConsentServerUrl: String = "",
  val pendingConsentForceServer: Boolean = false,
  // Phase 5 — Convert from PDF shared options
  val pdfPassword: String = "",
  val passwordDialogFileName: String? = null,
  val passwordError: String? = null,
  val totalPagesOfFirstPdf: Int = 1,
  val pageRange: String = "",
  val outputFileName: String = "",
  val hubTargetToolId: String = ToolIds.PDF_TO_DOCX,
  // Phase 5 — OCR options
  val ocrForScans: Boolean = true,
  val ocrUseTesseract: Boolean = false,
  val ocrLanguage: String = "eng",
  val ocrDpi: Int = 200,
  val ocrDeskew: Boolean = false,
  val availableTesseractLangs: List<TesseractLanguagePack> = emptyList(),
  val installedTesseractLangs: Set<String> = emptySet(),
  val downloadingTesseractLang: String? = null,
  val tesseractDownloadProgress: Float = 0f,
  val tesseractStatusMessage: String? = null,
  // Phase 5 — Word / Excel / PowerPoint / ODF / Text / HTML / Images / TIFF / SVG / PDF/A
  val wordLayoutMode: WordLayoutMode = WordLayoutMode.FLOWING,
  val includeScanBackgroundInWord: Boolean = false,
  val excelSheetMode: ExcelSheetMode = ExcelSheetMode.ONE_PER_TABLE,
  val excelIncludeNonTableText: Boolean = true,
  val detectedTablesPreview: List<RichDetectedTable> = emptyList(),
  val excludedTableIds: Set<String> = emptySet(),
  val isScanningTables: Boolean = false,
  val pptMode: PptConvertMode = PptConvertMode.EDITABLE,
  val textLayoutMode: TextLayoutMode = TextLayoutMode.READING_ORDER,
  val textIncludePageSeparators: Boolean = true,
  val htmlSingleFile: Boolean = true,
  val htmlTheme: HtmlExportTheme = HtmlExportTheme.CLEAN,
  val imageExportFormat: PdfImageExportFormat = PdfImageExportFormat.PNG,
  val imageTransparentBg: Boolean = false,
  val imageGrayscale: Boolean = false,
  val imageCombineLong: Boolean = false,
  val exportDpi: Int = 150,
  val tiffMultiPage: Boolean = true,
  val tiffCompression: TiffCompressionMode = TiffCompressionMode.LZW,
  val svgTextAsText: Boolean = true,
  val pdfALevel: PdfALevel = PdfALevel.PDFA_2B,
) {
  val selectedFiles: List<SelectedFileItem>
    get() = items.map { it.selected }

  val effectiveFromPdfToolId: String
    get() =
      when (toolId) {
        ToolIds.CONVERT_FROM_PDF_HUB -> hubTargetToolId
        ToolIds.PDF_CONVERTER_HUB ->
          if (items.firstOrNull()?.batchFile?.displayName?.endsWith(".pdf", true) == true) hubTargetToolId
          else toolId
        else -> toolId
      }
}

@HiltViewModel
class ConvertViewModel @Inject constructor(
  val pdfRepository: PdfRepository,
  val outputWriter: OutputWriter,
  val converterRegistry: ConverterRegistry,
  private val workspaceManager: PdfWorkspaceManager,
  private val workCoordinator: PdfWorkCoordinator,
  private val orchestrator: BatchConversionOrchestrator,
  private val tesseractLanguageManager: TesseractLanguageManager,
  private val preferencesRepository: UserPreferencesRepository,
  private val serverCredentialsStore: ServerCredentialsStore,
) : ViewModel() {

  private val _uiState = MutableStateFlow(ConvertUiState())
  val uiState: StateFlow<ConvertUiState> = _uiState.asStateFlow()

  private var activeWorkId: UUID? = null
  private var activeJobId: String? = null
  private var observeJob: Job? = null
  private val tempScratchFiles = mutableListOf<File>()

  fun initializeForTool(toolId: String) {
    if (_uiState.value.toolId == toolId) return
    val converter = converterRegistry.getConverter(toolId)
    val defaultLandscape =
      toolId in setOf(
        ToolIds.EXCEL_TO_PDF,
        ToolIds.XLSX_TO_PDF,
        ToolIds.XLS_TO_PDF,
        ToolIds.ODS_TO_PDF,
        ToolIds.POWERPOINT_TO_PDF,
        ToolIds.PPTX_TO_PDF,
        ToolIds.PPT_TO_PDF,
        ToolIds.ODP_TO_PDF,
      )
    val defaultPageSetup =
      PageSetupConfig(
        orientation =
          if (defaultLandscape) com.pdftools.core.pdf.ComposerOrientation.LANDSCAPE
          else com.pdftools.core.pdf.ComposerOrientation.PORTRAIT,
        showPageNumbers = toolId in setOf(ToolIds.TEXT_TO_PDF, ToolIds.MARKDOWN_TO_PDF, ToolIds.EPUB_TO_PDF),
      )

    val defaultImageExport =
      if (toolId == ToolIds.PDF_TO_JPG) PdfImageExportFormat.JPG else PdfImageExportFormat.PNG

    _uiState.value =
      ConvertUiState(
        toolId = toolId,
        currentStep = 0,
        fidelityNote = converter?.fidelityNote,
        engine = converter?.engine ?: ConverterEngine.ON_DEVICE,
        pageSetup = defaultPageSetup,
        availableTesseractLangs = tesseractLanguageManager.supportedLanguages,
        installedTesseractLangs = tesseractLanguageManager.installedLanguageCodes(),
        imageExportFormat = defaultImageExport,
      )
  }

  fun onFilesPicked(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      val added =
        withContext(Dispatchers.IO) {
          uris.map { uri ->
            val inspected = workspaceManager.inspectUri(uri)
            val ext = DocumentFormatDetector.detectExtension(inspected.displayName, inspected.mimeType)
            val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "conv_in_", extension = ".$ext")
            tempScratchFiles.add(tempFile)
            DetectedBatchItem(
              selected = SelectedFileItem(uri, inspected.displayName, tempFile.length()),
              batchFile = BatchInputFile(tempFile, inspected.displayName, inspected.mimeType),
              formatBadge = DocumentFormatDetector.formatBadgeLabel(inspected.displayName, inspected.mimeType),
              requiresServer = DocumentFormatDetector.isServerOnlyExtension(ext),
            )
          }
        }

      // Inspect sheet names if first file is an Excel workbook (Phase 4)
      val firstItem = added.firstOrNull()
      val firstExt =
        firstItem?.let {
          DocumentFormatDetector.detectExtension(it.selected.displayName, it.batchFile.mimeType)
        }.orEmpty()

      val sheetNames =
        if (firstItem != null && (firstExt == "xlsx" || firstExt == "xls")) {
          withContext(Dispatchers.IO) {
            OfficeToPdfEngines.listSpreadsheetSheetNames(firstItem.batchFile.file, isLegacyXls = firstExt == "xls")
          }
        } else {
          emptyList()
        }

      _uiState.update { st ->
        st.copy(
          items = st.items + added,
          discoveredSheetNames = if (sheetNames.isNotEmpty()) sheetNames else st.discoveredSheetNames,
          statusError = null,
        )
      }

      // Inspect first PDF for page count, encryption, and optional table preview (Phase 5)
      if (firstItem != null && firstExt == "pdf") {
        inspectPickedPdf(firstItem.batchFile.file, firstItem.selected.displayName, _uiState.value.pdfPassword.ifBlank { null })
      }
    }
  }

  private fun inspectPickedPdf(file: File, displayName: String, password: String?) {
    viewModelScope.launch {
      try {
        val info = withContext(Dispatchers.IO) { pdfRepository.inspectFile(file, displayName, password) }
        _uiState.update { st ->
          st.copy(
            totalPagesOfFirstPdf = info.pageCount.coerceAtLeast(1),
            passwordDialogFileName = null,
            passwordError = null,
            pdfPassword = password ?: st.pdfPassword,
            statusError = null,
          )
        }
        if (isTableTool(_uiState.value.effectiveFromPdfToolId)) {
          scanTablesPreview()
        }
      } catch (_: PdfPasswordRequiredException) {
        _uiState.update { st ->
          st.copy(
            passwordDialogFileName = displayName,
            passwordError = null,
          )
        }
      } catch (_: PdfWrongPasswordException) {
        _uiState.update { st ->
          st.copy(
            passwordDialogFileName = displayName,
            passwordError = "Incorrect password. Please try again.",
          )
        }
      } catch (e: Exception) {
        _uiState.update { st ->
          st.copy(statusError = e.message ?: "Unable to read PDF.")
        }
      }
    }
  }

  fun submitPassword(password: String) {
    val first = _uiState.value.items.firstOrNull() ?: return
    inspectPickedPdf(first.batchFile.file, first.selected.displayName, password)
  }

  fun dismissPasswordDialog() {
    _uiState.update { it.copy(passwordDialogFileName = null, passwordError = null) }
  }

  fun selectHubTarget(targetToolId: String) {
    val converter = converterRegistry.getConverter(targetToolId)
    _uiState.update { st ->
      st.copy(
        hubTargetToolId = targetToolId,
        fidelityNote = converter?.fidelityNote,
        imageExportFormat =
          when (targetToolId) {
            ToolIds.PDF_TO_JPG -> PdfImageExportFormat.JPG
            ToolIds.PDF_TO_PNG -> PdfImageExportFormat.PNG
            else -> st.imageExportFormat
          },
      )
    }
    if (isTableTool(targetToolId) && _uiState.value.items.isNotEmpty()) {
      scanTablesPreview()
    }
  }

  fun scanTablesPreview() {
    val st = _uiState.value
    val first = st.items.firstOrNull() ?: return
    if (!first.selected.displayName.endsWith(".pdf", true) && !first.batchFile.mimeType.equals("application/pdf", true)) {
      return
    }
    viewModelScope.launch {
      _uiState.update { it.copy(isScanningTables = true) }
      val detected =
        withContext(Dispatchers.IO) {
          runCatching {
            PdfTableDetector.previewTablesInFile(
              file = first.batchFile.file,
              password = st.pdfPassword.ifBlank { null },
              pageRange = st.pageRange,
              maxPagesToScan = 20,
            )
          }.getOrDefault(emptyList())
        }
      _uiState.update { cur ->
        cur.copy(
          detectedTablesPreview = detected,
          excludedTableIds = emptySet(),
          isScanningTables = false,
        )
      }
    }
  }

  fun toggleTableIncluded(tableId: String) {
    _uiState.update { st ->
      val next =
        if (tableId in st.excludedTableIds) st.excludedTableIds - tableId
        else st.excludedTableIds + tableId
      st.copy(excludedTableIds = next)
    }
  }

  fun downloadTesseractLanguage(code: String) {
    if (_uiState.value.downloadingTesseractLang != null) return
    viewModelScope.launch {
      _uiState.update {
        it.copy(
          downloadingTesseractLang = code,
          tesseractDownloadProgress = 0.05f,
          tesseractStatusMessage = "Downloading $code language pack…",
        )
      }
      val result =
        tesseractLanguageManager.downloadLanguage(code) { progress ->
          _uiState.update { it.copy(tesseractDownloadProgress = progress) }
        }
      val installed = tesseractLanguageManager.installedLanguageCodes()
      _uiState.update { st ->
        if (result.isSuccess) {
          st.copy(
            downloadingTesseractLang = null,
            tesseractDownloadProgress = 1f,
            installedTesseractLangs = installed,
            ocrLanguage = code,
            tesseractStatusMessage = "Downloaded $code OCR language pack.",
          )
        } else {
          st.copy(
            downloadingTesseractLang = null,
            tesseractDownloadProgress = 0f,
            installedTesseractLangs = installed,
            tesseractStatusMessage = "Download failed: ${result.exceptionOrNull()?.message ?: "check internet connection"}",
          )
        }
      }
    }
  }

  fun removeFile(index: Int) {
    _uiState.update { st ->
      val next = st.items.toMutableList().apply { if (index in indices) removeAt(index) }
      st.copy(items = next, detectedTablesPreview = if (next.isEmpty()) emptyList() else st.detectedTablesPreview)
    }
  }

  fun moveFile(from: Int, to: Int) {
    _uiState.update { st ->
      val next = st.items.toMutableList().apply {
        if (from in indices && to in indices) add(to, removeAt(from))
      }
      st.copy(items = next)
    }
  }

  fun continueToOptions() {
    val st = _uiState.value
    if (st.items.isEmpty()) {
      _uiState.update { it.copy(statusError = "Pick at least one file first.") }
      return
    }
    if (st.passwordDialogFileName != null) {
      return
    }
    _uiState.update { it.copy(currentStep = 1, statusError = null) }
    if (isTableTool(st.effectiveFromPdfToolId) && st.detectedTablesPreview.isEmpty() && !st.isScanningTables) {
      scanTablesPreview()
    }
  }

  fun updateState(transform: (ConvertUiState) -> ConvertUiState) {
    _uiState.update(transform)
  }

  fun executeConversion(
    toolTitle: String,
    serverBaseUrl: String,
    forceServerFallback: Boolean = false,
  ) {
    val st = _uiState.value
    if (st.items.isEmpty()) {
      _uiState.update { it.copy(statusError = "Select at least one file to convert.") }
      return
    }

    val willUseServer =
      forceServerFallback ||
        st.useHighQualityServer ||
        st.engine == ConverterEngine.SERVER ||
        st.items.any { it.requiresServer }

    viewModelScope.launch {
      val prefs = preferencesRepository.preferencesFlow.first()
      val effectiveUrl = serverBaseUrl.ifBlank { prefs.serverBaseUrl }.trim()

      if (willUseServer) {
        val validation = ServerConversionClient.validateServerUrl(effectiveUrl)
        if (validation.isFailure) {
          _uiState.update {
            it.copy(statusError = validation.exceptionOrNull()?.message ?: "Configure a valid HTTPS server URL in Settings.")
          }
          return@launch
        }
        val host = validation.getOrThrow().host
        if (prefs.serverAskBeforeSending && host !in prefs.serverConsentedHosts) {
          _uiState.update {
            it.copy(
              pendingServerConsentHost = host,
              pendingConsentToolTitle = toolTitle,
              pendingConsentServerUrl = effectiveUrl,
              pendingConsentForceServer = forceServerFallback,
            )
          }
          return@launch
        }
      }

      launchConversionWork(
        toolTitle = toolTitle,
        serverBaseUrl = effectiveUrl,
        forceServerFallback = forceServerFallback || st.useHighQualityServer,
        willUseServer = willUseServer,
        certPinSha256 = prefs.serverCertPinSha256,
        waitForWifiOver20Mb = prefs.serverWaitForWifiOver20Mb,
      )
    }
  }

  fun confirmServerConsent(dontAskAgainForHost: Boolean) {
    val st = _uiState.value
    val host = st.pendingServerConsentHost ?: return
    val toolTitle = st.pendingConsentToolTitle
    val serverUrl = st.pendingConsentServerUrl
    val forceFallback = st.pendingConsentForceServer

    _uiState.update { it.copy(pendingServerConsentHost = null) }

    viewModelScope.launch {
      if (dontAskAgainForHost) {
        preferencesRepository.addConsentedServerHost(host)
      }
      val prefs = preferencesRepository.preferencesFlow.first()
      launchConversionWork(
        toolTitle = toolTitle,
        serverBaseUrl = serverUrl,
        forceServerFallback = forceFallback || st.useHighQualityServer,
        willUseServer = true,
        certPinSha256 = prefs.serverCertPinSha256,
        waitForWifiOver20Mb = prefs.serverWaitForWifiOver20Mb,
      )
    }
  }

  fun dismissServerConsent() {
    _uiState.update { it.copy(pendingServerConsentHost = null) }
  }

  fun hideCurrentToolFromHome(onHidden: () -> Unit) {
    val id = _uiState.value.toolId
    if (id.isBlank()) return
    viewModelScope.launch {
      preferencesRepository.setToolDisabled(id, disabled = true)
      onHidden()
    }
  }

  private suspend fun launchConversionWork(
    toolTitle: String,
    serverBaseUrl: String,
    forceServerFallback: Boolean,
    willUseServer: Boolean,
    certPinSha256: String,
    waitForWifiOver20Mb: Boolean,
  ) {
    val st = _uiState.value
    val apiToken =
      if (willUseServer) withContext(Dispatchers.IO) { serverCredentialsStore.readApiToken() }
      else ""

    val options =
      ConvertOptions.fromPageSetupConfig(st.pageSetup).copy(
        serverBaseUrl = serverBaseUrl,
        serverApiToken = apiToken,
        serverCertPinSha256 = certPinSha256,
        waitForWifiOver20Mb = waitForWifiOver20Mb,
        showGridLines = st.showGridLines,
        repeatHeaderRow = st.repeatHeaderRow,
        fitToWidth = st.fitToWidth,
        usePrintArea = st.usePrintArea,
        selectedSheetIndices = st.selectedSheetIndices,
        slideLayoutMode = st.slideLayoutMode,
        monospaceText = st.monospaceText,
        textFontSizePt = st.textFontSizePt,
        markdownTheme = st.markdownTheme,
        appendEmlAttachments = st.appendEmlAttachments,
        imagesPerPage = st.imagesPerPage,
        imageQuality = st.imageQuality,
        maxResizeDimensionPx = st.maxDimensionPx,
        targetFileSizeKb = if (st.useTargetFileSizeKb) st.targetFileSizeKb else null,
        targetImageFormat = st.targetImageFormat,
        stripExif = st.stripExif,
        preserveExif = st.preserveExif,
        backgroundRgb = st.backgroundRgb,
        svgScaleFactor = st.svgScaleFactor,
        mergeBatchIntoSinglePdf = st.batchOutputMode == BatchOutputMode.MERGED_SINGLE,
        forceServerFallback = forceServerFallback,
        // Phase 5 Convert-from-PDF options
        password = st.pdfPassword,
        pageRange = st.pageRange,
        outputFileName = st.outputFileName,
        targetToolId = st.hubTargetToolId,
        dpi = st.exportDpi,
        ocrForScans = st.ocrForScans,
        ocrUseTesseract = st.ocrUseTesseract,
        ocrLanguage = st.ocrLanguage,
        ocrDpi = st.ocrDpi,
        ocrDeskew = st.ocrDeskew,
        wordLayoutMode = st.wordLayoutMode,
        includeScanBackgroundInWord = st.includeScanBackgroundInWord,
        excelSheetMode = st.excelSheetMode,
        excelIncludeNonTableText = st.excelIncludeNonTableText,
        excludedTableIds = st.excludedTableIds,
        pptMode = st.pptMode,
        textLayoutMode = st.textLayoutMode,
        textIncludePageSeparators = st.textIncludePageSeparators,
        htmlSingleFile = st.htmlSingleFile,
        htmlTheme = st.htmlTheme,
        imageExportFormat = st.imageExportFormat,
        imageTransparentBg = st.imageTransparentBg,
        imageGrayscale = st.imageGrayscale,
        imageCombineLong = st.imageCombineLong,
        tiffMultiPage = st.tiffMultiPage,
        tiffCompression = st.tiffCompression,
        svgTextAsText = st.svgTextAsText,
        pdfALevel = st.pdfALevel,
      )

    observeJob?.cancel()
    activeJobId?.let { workCoordinator.clearJobResult(it) }
    val inputs = st.items.map { it.batchFile }
    val maxSingleInputBytes = inputs.maxOfOrNull { it.file.length() } ?: 0L
    val needWifi =
      willUseServer && waitForWifiOver20Mb && maxSingleInputBytes > ServerConversionClient.WIFI_THRESHOLD_BYTES

    val (workId, jobId) =
      workCoordinator.enqueue(
        PdfWorkTask(
          toolId = st.toolId,
          toolTitle = toolTitle,
          requiresNetwork = willUseServer,
          requiresUnmeteredNetwork = needWifi,
          block = { onProgress, isCancelled ->
            orchestrator.executeBatch(
              toolId = st.toolId,
              inputs = inputs,
              outputDir = workspaceManager.outputDir,
              tempDir = workspaceManager.tempDir,
              options = options,
              onProgress = { frac, msg -> onProgress(ToolExecutionProgress(frac, msg)) },
              isCancelled = isCancelled,
            )
          },
        )
      )

    activeWorkId = workId
    activeJobId = jobId
    _uiState.update {
      it.copy(
        currentStep = 2,
        workState = PdfWorkState.Running(
          0.05f,
          if (needWifi) "Waiting for Wi-Fi (file > 20 MB)…" else "Preparing conversion…",
        ),
        lastRunUsedServerFallback = willUseServer,
      )
    }

    observeJob =
      viewModelScope.launch {
        workCoordinator.observeWork(workId, jobId).collect { workState ->
          val nextStep =
            when (workState) {
              is PdfWorkState.Succeeded,
              is PdfWorkState.Failed,
              PdfWorkState.Cancelled -> 3
              else -> 2
            }
          _uiState.update { it.copy(workState = workState, currentStep = nextStep) }
        }
      }
  }

  fun cancelActiveWork() {
    activeWorkId?.let { workCoordinator.cancel(it) }
  }

  fun resetToOptions() {
    _uiState.update { it.copy(currentStep = 1, workState = PdfWorkState.Idle) }
  }

  fun handoffResultForNextTool(file: File) {
    workCoordinator.pendingHandoffFile = file
  }

  private fun isTableTool(toolId: String): Boolean =
    toolId in setOf(ToolIds.PDF_TO_EXCEL, ToolIds.PDF_TO_XLSX, ToolIds.PDF_TO_ODS)

  override fun onCleared() {
    super.onCleared()
    tempScratchFiles.forEach { f -> runCatching { if (f.exists()) f.delete() } }
    tempScratchFiles.clear()
  }
}
