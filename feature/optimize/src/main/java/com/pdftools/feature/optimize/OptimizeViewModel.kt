package com.pdftools.feature.optimize

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ocr.TesseractLanguageManager
import com.pdftools.core.ocr.TesseractLanguagePack
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfInspectionInfo
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.CompressPdfRequest
import com.pdftools.core.pdf.usecase.CompressPdfUseCase
import com.pdftools.core.pdf.usecase.CompressionPreset
import com.pdftools.core.pdf.usecase.InvertPdfColorsRequest
import com.pdftools.core.pdf.usecase.InvertPdfColorsUseCase
import com.pdftools.core.pdf.usecase.OcrEngineChoice
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.pdf.usecase.PdfOcrRequest
import com.pdftools.core.pdf.usecase.PdfOcrUseCase
import com.pdftools.core.pdf.usecase.PdfToGrayscaleRequest
import com.pdftools.core.pdf.usecase.PdfToGrayscaleUseCase
import com.pdftools.core.pdf.usecase.PdfToPdfARequest
import com.pdftools.core.pdf.usecase.PdfToPdfAUseCase
import com.pdftools.core.pdf.usecase.RasterizePdfRequest
import com.pdftools.core.pdf.usecase.RasterizePdfUseCase
import com.pdftools.core.pdf.usecase.RepairPdfRequest
import com.pdftools.core.pdf.usecase.RepairPdfUseCase
import com.pdftools.core.pdf.usecase.WebOptimizePdfRequest
import com.pdftools.core.pdf.usecase.WebOptimizePdfUseCase
import com.pdftools.core.pdf.worker.PdfWorkCoordinator
import com.pdftools.core.pdf.worker.PdfWorkState
import com.pdftools.core.pdf.worker.PdfWorkTask
import com.pdftools.core.ui.components.SelectedFileItem
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.File
import java.util.UUID
import javax.inject.Inject

data class LoadedOptimizeDoc(
  val uri: Uri,
  val tempFile: File,
  val renderableFile: File,
  val displayName: String,
  val sizeBytes: Long,
  val pageCount: Int,
  val isEncrypted: Boolean,
  val password: String? = null,
)

data class OptimizePasswordPrompt(
  val uri: Uri,
  val tempFile: File,
  val displayName: String,
  val errorMessage: String? = null,
)

data class OptimizeUiState(
  val toolId: String = "",
  val currentStep: Int = 0,
  val selectedFiles: List<SelectedFileItem> = emptyList(),
  val loadedDoc: LoadedOptimizeDoc? = null,
  val isLoadingFile: Boolean = false,
  val fileLoadError: String? = null,
  val pendingPassword: OptimizePasswordPrompt? = null,
  val workState: PdfWorkState = PdfWorkState.Idle,
  // Tesseract language pack management
  val tesseractLanguages: List<TesseractLanguagePack> = emptyList(),
  val installedLanguageCodes: Set<String> = emptySet(),
  val downloadingLanguageCode: String? = null,
  val downloadProgress: Float = 0f,
  val downloadError: String? = null,
)

@HiltViewModel
class OptimizeViewModel @Inject constructor(
  val pdfRepository: PdfRepository,
  val outputWriter: OutputWriter,
  private val workspaceManager: PdfWorkspaceManager,
  private val workCoordinator: PdfWorkCoordinator,
  private val languageManager: TesseractLanguageManager,
  private val compressPdfUseCase: CompressPdfUseCase,
  private val pdfToGrayscaleUseCase: PdfToGrayscaleUseCase,
  private val invertPdfColorsUseCase: InvertPdfColorsUseCase,
  private val webOptimizePdfUseCase: WebOptimizePdfUseCase,
  private val pdfOcrUseCase: PdfOcrUseCase,
  private val repairPdfUseCase: RepairPdfUseCase,
  private val rasterizePdfUseCase: RasterizePdfUseCase,
  private val pdfToPdfAUseCase: PdfToPdfAUseCase,
) : ViewModel() {

  private val _uiState = MutableStateFlow(OptimizeUiState())
  val uiState: StateFlow<OptimizeUiState> = _uiState.asStateFlow()

  private var activeWorkId: UUID? = null
  private var activeJobId: String? = null
  private var observeJob: Job? = null
  private val tempScratchFiles = mutableListOf<File>()

  fun initializeForTool(toolId: String) {
    if (_uiState.value.toolId == toolId) return
    _uiState.value =
      OptimizeUiState(
        toolId = toolId,
        tesseractLanguages = languageManager.supportedLanguages,
        installedLanguageCodes = languageManager.installedLanguageCodes(),
      )

    val handoff = workCoordinator.pendingHandoffFile
    if (handoff != null && handoff.exists()) {
      workCoordinator.pendingHandoffFile = null
      loadLocalFile(handoff)
    }
  }

  fun onFilesPicked(uris: List<Uri>) {
    val uri = uris.firstOrNull() ?: return
    val toolId = _uiState.value.toolId
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true, fileLoadError = null) }
      val picked = workspaceManager.inspectUri(uri)
      try {
        val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "opt_", extension = ".pdf")
        tempScratchFiles.add(tempFile)
        if (toolId == ToolIds.REPAIR_PDF) {
          // Repair PDF must accept damaged/corrupted PDFs even if standard inspection fails!
          val pageCount = runCatching { pdfRepository.inspectFile(tempFile, picked.displayName).pageCount }.getOrDefault(0)
          val doc =
            LoadedOptimizeDoc(
              uri = uri,
              tempFile = tempFile,
              renderableFile = tempFile,
              displayName = picked.displayName,
              sizeBytes = tempFile.length(),
              pageCount = pageCount,
              isEncrypted = false,
            )
          _uiState.update {
            it.copy(
              isLoadingFile = false,
              loadedDoc = doc,
              selectedFiles = listOf(SelectedFileItem(uri, picked.displayName, tempFile.length())),
            )
          }
          return@launch
        }
        val info = pdfRepository.inspectFile(tempFile, picked.displayName, password = null)
        setLoadedDoc(uri, info, tempFile, password = null)
      } catch (e: PdfPasswordRequiredException) {
        val tempFile = tempScratchFiles.lastOrNull() ?: return@launch
        _uiState.update {
          it.copy(
            isLoadingFile = false,
            pendingPassword = OptimizePasswordPrompt(uri, tempFile, picked.displayName),
          )
        }
      } catch (e: Exception) {
        _uiState.update {
          it.copy(isLoadingFile = false, fileLoadError = e.message ?: "Could not open ${picked.displayName}")
        }
      }
    }
  }

  private fun loadLocalFile(file: File) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true, fileLoadError = null) }
      runCatching {
        val info = pdfRepository.inspectFile(file, file.name)
        setLoadedDoc(Uri.fromFile(file), info, file, password = null)
      }.onFailure { e ->
        _uiState.update { it.copy(fileLoadError = e.message) }
      }
      _uiState.update { it.copy(isLoadingFile = false) }
    }
  }

  fun submitPassword(password: String) {
    val req = _uiState.value.pendingPassword ?: return
    viewModelScope.launch {
      try {
        val info = pdfRepository.inspectFile(req.tempFile, req.displayName, password = password)
        val renderable = pdfRepository.prepareRenderableFile(req.tempFile, password)
        if (renderable != req.tempFile) tempScratchFiles.add(renderable)
        _uiState.update { it.copy(pendingPassword = null) }
        setLoadedDoc(req.uri, info, renderable, password)
      } catch (e: PdfWrongPasswordException) {
        _uiState.update {
          it.copy(pendingPassword = req.copy(errorMessage = e.message ?: "Incorrect password."))
        }
      } catch (e: Exception) {
        _uiState.update { it.copy(pendingPassword = null, fileLoadError = e.message) }
      }
    }
  }

  fun dismissPasswordDialog() {
    _uiState.update { it.copy(pendingPassword = null) }
  }

  private fun setLoadedDoc(uri: Uri, info: PdfInspectionInfo, renderable: File, password: String?) {
    val doc =
      LoadedOptimizeDoc(
        uri = uri,
        tempFile = info.tempFile,
        renderableFile = renderable,
        displayName = info.displayName,
        sizeBytes = info.sizeBytes,
        pageCount = info.pageCount,
        isEncrypted = info.isEncrypted,
        password = password,
      )
    _uiState.update {
      it.copy(
        isLoadingFile = false,
        loadedDoc = doc,
        selectedFiles = listOf(SelectedFileItem(uri, info.displayName, info.sizeBytes)),
        fileLoadError = null,
      )
    }
  }

  fun removeFile() {
    _uiState.update { it.copy(selectedFiles = emptyList(), loadedDoc = null) }
  }

  fun continueToOptions() {
    if (_uiState.value.loadedDoc == null) return
    _uiState.update {
      it.copy(
        currentStep = 1,
        installedLanguageCodes = languageManager.installedLanguageCodes(),
      )
    }
  }

  fun resetToOptions() {
    _uiState.update { it.copy(currentStep = 1, workState = PdfWorkState.Idle) }
  }

  fun cancelActiveWork() {
    activeWorkId?.let { workCoordinator.cancel(it) }
    _uiState.update { it.copy(currentStep = 1, workState = PdfWorkState.Cancelled) }
  }

  fun handoffResultForNextTool(file: File) {
    workCoordinator.pendingHandoffFile = file
  }

  fun downloadTesseractLanguage(code: String) {
    if (_uiState.value.downloadingLanguageCode != null) return
    viewModelScope.launch {
      _uiState.update { it.copy(downloadingLanguageCode = code, downloadProgress = 0.05f, downloadError = null) }
      val result =
        languageManager.downloadLanguage(code) { progress ->
          _uiState.update { it.copy(downloadProgress = progress) }
        }
      _uiState.update {
        it.copy(
          downloadingLanguageCode = null,
          downloadProgress = 0f,
          installedLanguageCodes = languageManager.installedLanguageCodes(),
          downloadError = result.exceptionOrNull()?.message,
        )
      }
    }
  }

  // --- WorkManager runners ---

  private fun runWork(
    toolId: String,
    toolTitle: String,
    block: suspend (suspend (ToolExecutionProgress) -> Unit, () -> Boolean) -> ToolExecutionResult,
  ) {
    val (workId, jobId) =
      workCoordinator.enqueue(
        PdfWorkTask(
          toolId = toolId,
          toolTitle = toolTitle,
          block = block,
        )
      )
    activeWorkId = workId
    activeJobId = jobId
    _uiState.update { it.copy(currentStep = 2, workState = PdfWorkState.Running(0f, "Queued…")) }

    observeJob?.cancel()
    observeJob =
      viewModelScope.launch {
        workCoordinator.observeWork(workId, jobId).collect { workState ->
          val nextStep =
            when (workState) {
              is PdfWorkState.Running, PdfWorkState.Idle -> 2
              is PdfWorkState.Succeeded, is PdfWorkState.Failed, PdfWorkState.Cancelled -> 3
            }
          _uiState.update { it.copy(currentStep = nextStep, workState = workState) }
        }
      }
  }

  fun runCompress(
    preset: CompressionPreset,
    dpi: Int,
    jpegQuality: Float,
    downsampleColor: Boolean,
    downsampleGrayscale: Boolean,
    downsampleMono: Boolean,
    removeMetadata: Boolean,
    removeUnusedObjects: Boolean,
    compressStreams: Boolean,
  ) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_compressed", "pdf")
    runWork(ToolIds.COMPRESS_PDF, "Compress PDF") { onProgress, isCancelled ->
      val res =
        compressPdfUseCase.execute(
          CompressPdfRequest(
            inputFile = doc.tempFile,
            password = doc.password,
            preset = preset,
            targetDpi = dpi,
            jpegQuality = jpegQuality,
            downsampleColor = downsampleColor,
            downsampleGrayscale = downsampleGrayscale,
            downsampleMonochrome = downsampleMono,
            removeMetadata = removeMetadata,
            removeUnusedObjects = removeUnusedObjects,
            compressStreams = compressStreams,
            outputFile = outFile,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      val summary =
        if (res.returnedOriginalBecauseLarger) {
          res.notice ?: "Original PDF kept because it could not be compressed further."
        } else {
          "Reduced file size by ${res.savedPercent}% (${res.imagesRecompressed} image(s) recompressed)"
        }
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = summary,
        beforeSizeBytes = res.originalSizeBytes,
        afterSizeBytes = res.compressedSizeBytes,
      )
    }
  }

  fun runGrayscale() {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_grayscale", "pdf")
    runWork(ToolIds.PDF_TO_GRAYSCALE, "PDF to Grayscale") { onProgress, isCancelled ->
      val res =
        pdfToGrayscaleUseCase.execute(
          PdfToGrayscaleRequest(doc.tempFile, doc.password, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = "Converted ${res.pagesConverted} page(s) to grayscale (text stays selectable; ${res.colorOperatorsRewritten} color ops, ${res.imagesConverted} images)",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.outputFile.length(),
      )
    }
  }

  fun runInvertColors(invertImages: Boolean) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_inverted", "pdf")
    runWork(ToolIds.INVERT_PDF_COLORS, "Invert PDF colors") { onProgress, isCancelled ->
      val res =
        invertPdfColorsUseCase.execute(
          InvertPdfColorsRequest(doc.tempFile, doc.password, invertImages, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = "Inverted colors on ${res.pagesInverted} page(s) for dark-mode reading",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.outputFile.length(),
      )
    }
  }

  fun runWebOptimize() {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_web", "pdf")
    runWork(ToolIds.WEB_OPTIMIZE_PDF, "Web optimize PDF") { onProgress, isCancelled ->
      val res =
        webOptimizePdfUseCase.execute(
          WebOptimizePdfRequest(doc.tempFile, doc.password, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = "Optimized ${res.pageCount} page(s) for Fast Web View (verified: ${if (res.verifiedReadable) "OK" else "Warning"})",
        beforeSizeBytes = res.originalSizeBytes,
        afterSizeBytes = res.optimizedSizeBytes,
      )
    }
  }

  fun runOcr(
    engineChoice: OcrEngineChoice,
    languageCode: String,
    dpi: Int,
    deskew: Boolean,
    skipExistingText: Boolean,
  ) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_ocr", "pdf")
    runWork(ToolIds.PDF_OCR, "PDF OCR") { onProgress, isCancelled ->
      val res =
        pdfOcrUseCase.execute(
          PdfOcrRequest(
            inputFile = doc.tempFile,
            renderableFile = doc.renderableFile,
            password = doc.password,
            engineChoice = engineChoice,
            languageCode = languageCode,
            dpi = dpi,
            deskew = deskew,
            skipPagesWithExistingText = skipExistingText,
            outputFile = outFile,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = "OCR completed on ${res.pagesOcrd} of ${res.totalPages} page(s) (${res.totalWordsRecognized} words indexed; ${res.pagesSkippedWithText} skipped)",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.outputFile.length(),
      )
    }
  }

  fun runRepair() {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_repaired", "pdf")
    runWork(ToolIds.REPAIR_PDF, "Repair PDF") { onProgress, isCancelled ->
      val report =
        repairPdfUseCase.execute(
          RepairPdfRequest(doc.tempFile, doc.password, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      val detail = report.notes.firstOrNull().orEmpty()
      ToolExecutionResult.Success(
        outputFiles = listOf(report.outputFile),
        summary = "${report.strategyUsed} — recovered ${report.recoveredPages} page(s), lost ${report.lostPages}. $detail".trim(),
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = report.outputFile.length(),
      )
    }
  }

  fun runRasterize(dpi: Int, jpegQuality: Float, grayscale: Boolean, pageRange: String) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_rasterized", "pdf")
    runWork(ToolIds.RASTERIZE_PDF, "Rasterize PDF") { onProgress, isCancelled ->
      val res =
        rasterizePdfUseCase.execute(
          RasterizePdfRequest(
            inputFile = doc.tempFile,
            renderableFile = doc.renderableFile,
            password = doc.password,
            dpi = dpi,
            jpegQuality = jpegQuality,
            grayscale = grayscale,
            pageRange = pageRange,
            outputFile = outFile,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = "Rasterized ${res.pagesRasterized} page(s) to non-selectable image pages at ${res.dpi} DPI",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.outputFile.length(),
      )
    }
  }

  fun runPdfToPdfA(level: PdfALevel) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_${level.name.lowercase()}", "pdf")
    runWork(ToolIds.PDF_TO_PDFA, "PDF to PDF/A") { onProgress, isCancelled ->
      val res =
        pdfToPdfAUseCase.execute(
          PdfToPdfARequest(doc.tempFile, doc.password, level, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      val statusNote =
        if (res.validation.isCompliant) {
          "Passed all ${res.validation.passedChecks.size} internal ${level.label} checks."
        } else {
          "Applied ${res.changesApplied.size} archival changes. Notes: ${res.validation.remainingIssues.joinToString(" ")}"
        }
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = statusNote,
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.outputFile.length(),
      )
    }
  }

  override fun onCleared() {
    observeJob?.cancel()
    activeJobId?.let { workCoordinator.clearJobResult(it) }
    tempScratchFiles.forEach { runCatching { it.delete() } }
    super.onCleared()
  }
}
