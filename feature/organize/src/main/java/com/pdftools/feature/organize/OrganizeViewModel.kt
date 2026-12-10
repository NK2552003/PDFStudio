package com.pdftools.feature.organize

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ocr.MlKitOcrEngine
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfInspectionInfo
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.AssemblePagePick
import com.pdftools.core.pdf.usecase.AssemblePdfRequest
import com.pdftools.core.pdf.usecase.AssemblePdfUseCase
import com.pdftools.core.pdf.usecase.BookmarkNode
import com.pdftools.core.pdf.usecase.BookmarkPdfUseCase
import com.pdftools.core.pdf.usecase.BookletBinding
import com.pdftools.core.pdf.usecase.CopyFromPdfUseCase
import com.pdftools.core.pdf.usecase.CreateBookletRequest
import com.pdftools.core.pdf.usecase.CreateBookletUseCase
import com.pdftools.core.pdf.usecase.EmbeddedImageInfo
import com.pdftools.core.pdf.usecase.ExtractImagesRequest
import com.pdftools.core.pdf.usecase.ExtractPagesRequest
import com.pdftools.core.pdf.usecase.ExtractPagesUseCase
import com.pdftools.core.pdf.usecase.ExtractPdfImagesUseCase
import com.pdftools.core.pdf.usecase.HalveDirection
import com.pdftools.core.pdf.usecase.HalvePagesRequest
import com.pdftools.core.pdf.usecase.HalvePagesUseCase
import com.pdftools.core.pdf.usecase.HalveReadingOrder
import com.pdftools.core.pdf.usecase.MergePdfRequest
import com.pdftools.core.pdf.usecase.MergePdfUseCase
import com.pdftools.core.pdf.usecase.MergeSourceSpec
import com.pdftools.core.pdf.usecase.NupReadingOrder
import com.pdftools.core.pdf.usecase.PageTextLayer
import com.pdftools.core.pdf.usecase.PagesPerSheetRequest
import com.pdftools.core.pdf.usecase.PagesPerSheetUseCase
import com.pdftools.core.pdf.usecase.PdfTextSpan
import com.pdftools.core.pdf.usecase.PrintPosterRequest
import com.pdftools.core.pdf.usecase.PrintPosterUseCase
import com.pdftools.core.pdf.usecase.RearrangePagesRequest
import com.pdftools.core.pdf.usecase.RearrangePagesUseCase
import com.pdftools.core.pdf.usecase.RemovePagesRequest
import com.pdftools.core.pdf.usecase.RemovePagesUseCase
import com.pdftools.core.pdf.usecase.RotatePagesRequest
import com.pdftools.core.pdf.usecase.RotatePagesUseCase
import com.pdftools.core.pdf.usecase.SaveBookmarksRequest
import com.pdftools.core.pdf.usecase.SheetOrientation
import com.pdftools.core.pdf.usecase.SheetPageSize
import com.pdftools.core.pdf.usecase.SplitMode
import com.pdftools.core.pdf.usecase.SplitPdfRequest
import com.pdftools.core.pdf.usecase.SplitPdfUseCase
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

data class LoadedPdfDocument(
  val uri: Uri,
  val info: PdfInspectionInfo,
  val renderableFile: File,
  val password: String? = null,
)

data class PendingPasswordRequest(
  val uri: Uri,
  val tempFile: File,
  val displayName: String,
  val errorMessage: String? = null,
)

data class OrganizeUiState(
  val toolId: String = "",
  val currentStep: Int = 0, // 0=Pick, 1=Options, 2=Process, 3=Result
  val selectedFiles: List<SelectedFileItem> = emptyList(),
  val loadedDocs: List<LoadedPdfDocument> = emptyList(),
  val isLoadingFile: Boolean = false,
  val fileLoadError: String? = null,
  val pendingPassword: PendingPasswordRequest? = null,
  val workState: PdfWorkState = PdfWorkState.Idle,
  // Content-tool specific state
  val bookmarks: List<BookmarkNode> = emptyList(),
  val embeddedImages: List<EmbeddedImageInfo> = emptyList(),
  val activeTextLayer: PageTextLayer? = null,
  val isRunningOcr: Boolean = false,
  val ocrStatusMessage: String? = null,
)

@HiltViewModel
class OrganizeViewModel @Inject constructor(
  val pdfRepository: PdfRepository,
  val outputWriter: OutputWriter,
  private val workspaceManager: PdfWorkspaceManager,
  private val workCoordinator: PdfWorkCoordinator,
  private val mergePdfUseCase: MergePdfUseCase,
  private val assemblePdfUseCase: AssemblePdfUseCase,
  private val splitPdfUseCase: SplitPdfUseCase,
  private val rearrangePagesUseCase: RearrangePagesUseCase,
  private val removePagesUseCase: RemovePagesUseCase,
  private val extractPagesUseCase: ExtractPagesUseCase,
  private val rotatePagesUseCase: RotatePagesUseCase,
  private val pagesPerSheetUseCase: PagesPerSheetUseCase,
  private val createBookletUseCase: CreateBookletUseCase,
  private val printPosterUseCase: PrintPosterUseCase,
  private val halvePagesUseCase: HalvePagesUseCase,
  private val bookmarkPdfUseCase: BookmarkPdfUseCase,
  private val extractPdfImagesUseCase: ExtractPdfImagesUseCase,
  private val copyFromPdfUseCase: CopyFromPdfUseCase,
) : ViewModel() {

  private val ocrEngine = MlKitOcrEngine()
  private val _uiState = MutableStateFlow(OrganizeUiState())
  val uiState: StateFlow<OrganizeUiState> = _uiState.asStateFlow()

  private var activeWorkId: UUID? = null
  private var activeJobId: String? = null
  private var observeJob: Job? = null
  private val tempScratchFiles = mutableListOf<File>()

  fun initializeForTool(toolId: String) {
    if (_uiState.value.toolId == toolId) return
    _uiState.value = OrganizeUiState(toolId = toolId)
    // Pick up any file handed off via "Use result in another tool"
    val handoff = workCoordinator.pendingHandoffFile
    if (handoff != null && handoff.exists()) {
      workCoordinator.pendingHandoffFile = null
      loadLocalFile(handoff, allowMulti = false)
    }
  }

  fun onFilesPicked(uris: List<Uri>, allowMulti: Boolean) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true, fileLoadError = null) }
      for (uri in uris) {
        val picked = workspaceManager.inspectUri(uri)
        try {
          val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "org_", extension = ".pdf")
          tempScratchFiles.add(tempFile)
          val info = pdfRepository.inspectFile(tempFile, picked.displayName, password = null)
          addInspectedDocument(uri, info, tempFile, password = null, allowMulti = allowMulti)
        } catch (e: PdfPasswordRequiredException) {
          val tempFile = tempScratchFiles.lastOrNull() ?: continue
          _uiState.update {
            it.copy(
              isLoadingFile = false,
              pendingPassword = PendingPasswordRequest(uri, tempFile, picked.displayName),
            )
          }
          return@launch
        } catch (e: Exception) {
          _uiState.update {
            it.copy(
              isLoadingFile = false,
              fileLoadError = e.message ?: "Failed to open ${picked.displayName}",
            )
          }
          return@launch
        }
      }
      _uiState.update { it.copy(isLoadingFile = false) }
    }
  }

  private fun loadLocalFile(file: File, allowMulti: Boolean) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true, fileLoadError = null) }
      runCatching {
        val info = pdfRepository.inspectFile(file, file.name)
        addInspectedDocument(Uri.fromFile(file), info, file, null, allowMulti)
      }.onFailure { e ->
        _uiState.update { it.copy(fileLoadError = e.message) }
      }
      _uiState.update { it.copy(isLoadingFile = false) }
    }
  }

  fun submitPassword(password: String, allowMulti: Boolean) {
    val req = _uiState.value.pendingPassword ?: return
    viewModelScope.launch {
      try {
        val info = pdfRepository.inspectFile(req.tempFile, req.displayName, password = password)
        val renderable = pdfRepository.prepareRenderableFile(req.tempFile, password)
        if (renderable != req.tempFile) tempScratchFiles.add(renderable)
        _uiState.update { it.copy(pendingPassword = null) }
        addInspectedDocument(req.uri, info, renderable, password, allowMulti)
      } catch (e: PdfWrongPasswordException) {
        _uiState.update {
          it.copy(pendingPassword = req.copy(errorMessage = e.message ?: "Incorrect password."))
        }
      } catch (e: Exception) {
        _uiState.update {
          it.copy(pendingPassword = null, fileLoadError = e.message ?: "Unable to unlock PDF.")
        }
      }
    }
  }

  fun dismissPasswordDialog() {
    _uiState.update { it.copy(pendingPassword = null) }
  }

  private fun addInspectedDocument(
    uri: Uri,
    info: PdfInspectionInfo,
    renderable: File,
    password: String?,
    allowMulti: Boolean,
  ) {
    val loaded = LoadedPdfDocument(uri = uri, info = info, renderableFile = renderable, password = password)
    val item = SelectedFileItem(uri = uri, displayName = info.displayName, sizeBytes = info.sizeBytes)
    _uiState.update { state ->
      val nextDocs = if (allowMulti) state.loadedDocs + loaded else listOf(loaded)
      val nextFiles = if (allowMulti) state.selectedFiles + item else listOf(item)
      state.copy(loadedDocs = nextDocs, selectedFiles = nextFiles, fileLoadError = null)
    }
  }

  fun removeFile(index: Int) {
    _uiState.update { state ->
      if (index !in state.selectedFiles.indices) return@update state
      state.copy(
        selectedFiles = state.selectedFiles.toMutableList().apply { removeAt(index) },
        loadedDocs = state.loadedDocs.toMutableList().apply { removeAt(index) },
      )
    }
  }

  fun moveFile(from: Int, to: Int) {
    _uiState.update { state ->
      if (from !in state.selectedFiles.indices || to !in state.selectedFiles.indices) return@update state
      val files = state.selectedFiles.toMutableList().apply { add(to, removeAt(from)) }
      val docs = state.loadedDocs.toMutableList().apply { add(to, removeAt(from)) }
      state.copy(selectedFiles = files, loadedDocs = docs)
    }
  }

  fun continueToOptions() {
    val state = _uiState.value
    if (state.loadedDocs.isEmpty()) return
    _uiState.update { it.copy(currentStep = 1) }

    val primary = state.loadedDocs.first()
    when (state.toolId) {
      ToolIds.BOOKMARK_PDF -> loadBookmarks(primary)
      ToolIds.EXTRACT_PDF_IMAGES -> loadEmbeddedImages(primary)
      ToolIds.COPY_FROM_PDF -> loadPageText(primary, 0)
    }
  }

  fun backToPick() {
    _uiState.update { it.copy(currentStep = 0, workState = PdfWorkState.Idle) }
  }

  fun resetToOptions() {
    _uiState.update { it.copy(currentStep = 1, workState = PdfWorkState.Idle) }
  }

  fun handoffResultForNextTool(file: File) {
    workCoordinator.pendingHandoffFile = file
  }

  fun cancelActiveWork() {
    activeWorkId?.let { workCoordinator.cancel(it) }
    _uiState.update { it.copy(currentStep = 1, workState = PdfWorkState.Cancelled) }
  }

  // --- Content inspectors ---

  private fun loadBookmarks(doc: LoadedPdfDocument) {
    viewModelScope.launch {
      val list = runCatching { bookmarkPdfUseCase.readBookmarks(doc.info.tempFile, doc.password) }.getOrDefault(emptyList())
      _uiState.update { it.copy(bookmarks = list) }
    }
  }

  fun updateBookmarks(updated: List<BookmarkNode>) {
    _uiState.update { it.copy(bookmarks = updated) }
  }

  private fun loadEmbeddedImages(doc: LoadedPdfDocument) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true) }
      val imgs = runCatching { extractPdfImagesUseCase.listImages(doc.info.tempFile, doc.password) }.getOrDefault(emptyList())
      _uiState.update { it.copy(embeddedImages = imgs, isLoadingFile = false) }
    }
  }

  fun loadPageText(doc: LoadedPdfDocument, pageIndex0: Int) {
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true, ocrStatusMessage = null) }
      val layer =
        runCatching { copyFromPdfUseCase.extractPageTextLayer(doc.info.tempFile, pageIndex0, doc.password) }
          .getOrDefault(PageTextLayer(pageIndex0, "", emptyList(), false))
      _uiState.update { it.copy(activeTextLayer = layer, isLoadingFile = false) }
    }
  }

  fun runOcrFallback(doc: LoadedPdfDocument, pageIndex0: Int) {
    viewModelScope.launch {
      _uiState.update { it.copy(isRunningOcr = true, ocrStatusMessage = "Running ML Kit OCR...") }
      runCatching {
        val bitmap =
          pdfRepository.renderPageThumbnail(doc.renderableFile, pageIndex0, targetWidthPx = 1240)
            ?: error("Could not render page for OCR.")
        val ocr = ocrEngine.recognizeBitmap(pageIndex0, bitmap)
        val spans = ocr.words.map { PdfTextSpan(it.text, it.left, it.top, it.right, it.bottom) }
        PageTextLayer(
          pageIndex0 = pageIndex0,
          fullText = ocr.fullText,
          spans = spans,
          hasEmbeddedText = ocr.fullText.isNotBlank(),
        )
      }.onSuccess { layer ->
        _uiState.update {
          it.copy(
            activeTextLayer = layer,
            isRunningOcr = false,
            ocrStatusMessage =
              if (layer.fullText.isBlank()) "OCR found no readable text on this page."
              else "OCR recognized ${layer.spans.size} word(s).",
          )
        }
      }.onFailure { err ->
        _uiState.update {
          it.copy(isRunningOcr = false, ocrStatusMessage = "OCR failed: ${err.message}")
        }
      }
    }
  }

  // --- WorkManager runners for every Organize tool ---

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
    _uiState.update { it.copy(currentStep = 2, workState = PdfWorkState.Running(0f, "Queued...")) }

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

  fun runMerge(perFileRanges: Map<Int, String>, addBookmarks: Boolean, outputName: String) {
    val docs = _uiState.value.loadedDocs
    val outFile = workspaceManager.createOutputFile(outputName.ifBlank { "merged" }, "pdf")
    val beforeSize = docs.sumOf { it.info.sizeBytes }
    runWork(ToolIds.MERGE_PDF, "Merge PDF") { onProgress, isCancelled ->
      val specs =
        docs.mapIndexed { idx, d ->
          MergeSourceSpec(
            file = d.info.tempFile,
            displayName = d.info.displayName,
            pageRange = perFileRanges[idx]?.takeIf { it.isNotBlank() },
            password = d.password,
          )
        }
      val result =
        mergePdfUseCase.execute(
          MergePdfRequest(specs, outFile, addBookmarks),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(result),
        summary = "Merged ${docs.size} PDFs into ${result.name}",
        beforeSizeBytes = beforeSize,
        afterSizeBytes = result.length(),
      )
    }
  }

  fun runAssemble(picks: List<AssemblePagePick>, outputName: String) {
    val docs = _uiState.value.loadedDocs
    val outFile = workspaceManager.createOutputFile(outputName.ifBlank { "assembled" }, "pdf")
    runWork(ToolIds.ASSEMBLE_PDF, "Assemble PDF") { onProgress, isCancelled ->
      val result =
        assemblePdfUseCase.execute(
          AssemblePdfRequest(
            sourceFiles = docs.map { it.info.tempFile },
            passwords = docs.mapIndexed { i, d -> i to d.password }.toMap(),
            picks = picks,
            outputFile = outFile,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(result),
        summary = "Assembled ${picks.size} page(s) into ${result.name}",
        afterSizeBytes = result.length(),
      )
    }
  }

  fun runSplit(mode: SplitMode, baseName: String) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val workDir = File(workspaceManager.outputDir, "split_${System.currentTimeMillis()}").apply { mkdirs() }
    runWork(ToolIds.SPLIT_PDF, "Split PDF") { onProgress, isCancelled ->
      val res =
        splitPdfUseCase.execute(
          SplitPdfRequest(
            inputFile = doc.info.tempFile,
            password = doc.password,
            mode = mode,
            outputDir = workDir,
            baseName = baseName.ifBlank { doc.info.displayName.removeSuffix(".pdf") },
            zipIfMultiple = true,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      val mime = if (res.isZipped) "application/zip" else "application/pdf"
      ToolExecutionResult.Success(
        outputFiles = listOf(res.primaryOutput),
        primaryMimeType = mime,
        summary = "Split into ${res.partFiles.size} PDF(s)" + if (res.isZipped) " (ZIP archive)" else "",
        beforeSizeBytes = doc.info.sizeBytes,
        afterSizeBytes = res.primaryOutput.length(),
      )
    }
  }

  fun runRearrange(newOrderZeroBased: List<Int>) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_rearranged", "pdf")
    runWork(ToolIds.REARRANGE_PAGES, "Rearrange PDF pages") { onProgress, isCancelled ->
      val res =
        rearrangePagesUseCase.execute(
          RearrangePagesRequest(doc.info.tempFile, doc.password, newOrderZeroBased, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Saved ${newOrderZeroBased.size} rearranged page(s)",
        beforeSizeBytes = doc.info.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runRemovePages(pagesToRemoveOneBased: Set<Int>) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_trimmed", "pdf")
    runWork(ToolIds.REMOVE_PAGES, "Remove PDF pages") { onProgress, isCancelled ->
      val res =
        removePagesUseCase.execute(
          RemovePagesRequest(doc.info.tempFile, doc.password, pagesToRemoveOneBased, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      val remaining = doc.info.pageCount - pagesToRemoveOneBased.size
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Removed ${pagesToRemoveOneBased.size} page(s) ($remaining remaining)",
        beforeSizeBytes = doc.info.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runExtractPages(pagesOneBased: List<Int>, separateFiles: Boolean) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val workDir = File(workspaceManager.outputDir, "extract_${System.currentTimeMillis()}").apply { mkdirs() }
    runWork(ToolIds.EXTRACT_PAGES, "Extract PDF pages") { onProgress, isCancelled ->
      val res =
        extractPagesUseCase.execute(
          ExtractPagesRequest(
            inputFile = doc.info.tempFile,
            password = doc.password,
            pagesToExtractOneBased = pagesOneBased,
            outputDir = workDir,
            baseName = "${doc.info.displayName.removeSuffix(".pdf")}_extracted",
            asSeparateFiles = separateFiles,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res.primaryOutput),
        primaryMimeType = if (res.isZipped) "application/zip" else "application/pdf",
        summary = "Extracted ${pagesOneBased.size} page(s)" + if (res.isZipped) " as ZIP" else "",
        afterSizeBytes = res.primaryOutput.length(),
      )
    }
  }

  fun runRotatePages(rotationDeltas: Map<Int, Int>) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_rotated", "pdf")
    runWork(ToolIds.ROTATE_PAGES, "Rotate PDF pages") { onProgress, isCancelled ->
      val res =
        rotatePagesUseCase.execute(
          RotatePagesRequest(doc.info.tempFile, doc.password, rotationDeltas, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Rotated ${rotationDeltas.count { it.value % 360 != 0 }} page(s)",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runPagesPerSheet(
    pagesPerSheet: Int,
    pageSize: SheetPageSize,
    orientation: SheetOrientation,
    drawBorder: Boolean,
    marginPt: Float,
    readingOrder: NupReadingOrder,
  ) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_${pagesPerSheet}up", "pdf")
    runWork(ToolIds.PAGES_PER_SHEET, "Pages per sheet") { onProgress, isCancelled ->
      val res =
        pagesPerSheetUseCase.execute(
          PagesPerSheetRequest(
            inputFile = doc.info.tempFile,
            password = doc.password,
            pagesPerSheet = pagesPerSheet,
            pageSize = pageSize,
            orientation = orientation,
            drawBorder = drawBorder,
            marginPt = marginPt,
            readingOrder = readingOrder,
            outputFile = outFile,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Created $pagesPerSheet-up ${pageSize.label} layout",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runCreateBooklet(binding: BookletBinding, sheetSize: SheetPageSize) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_booklet", "pdf")
    runWork(ToolIds.CREATE_BOOKLET, "Create booklet") { onProgress, isCancelled ->
      val res =
        createBookletUseCase.execute(
          CreateBookletRequest(doc.info.tempFile, doc.password, binding, sheetSize, outputFile = outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Imposed duplex booklet (${binding.name.lowercase()} binding)",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runPrintPoster(columns: Int, rows: Int, overlapPt: Float, cropMarks: Boolean, pageSize: SheetPageSize) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_poster_${columns}x${rows}", "pdf")
    runWork(ToolIds.PRINT_POSTER, "Print PDF as poster") { onProgress, isCancelled ->
      val res =
        printPosterUseCase.execute(
          PrintPosterRequest(
            inputFile = doc.info.tempFile,
            password = doc.password,
            columns = columns,
            rows = rows,
            overlapPt = overlapPt,
            addCropMarks = cropMarks,
            tilePageSize = pageSize,
            outputFile = outFile,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Tiled into ${columns}×${rows} poster sheets",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runHalvePages(direction: HalveDirection, readingOrder: HalveReadingOrder) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_halved", "pdf")
    runWork(ToolIds.HALVE_PAGES, "Halve PDF pages") { onProgress, isCancelled ->
      val res =
        halvePagesUseCase.execute(
          HalvePagesRequest(doc.info.tempFile, doc.password, direction, readingOrder, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Halved ${doc.info.pageCount} pages into ${doc.info.pageCount * 2} pages",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runSaveBookmarks() {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val tree = _uiState.value.bookmarks
    val outFile = workspaceManager.createOutputFile("${doc.info.displayName.removeSuffix(".pdf")}_bookmarked", "pdf")
    runWork(ToolIds.BOOKMARK_PDF, "Bookmark PDF") { onProgress, isCancelled ->
      val res =
        bookmarkPdfUseCase.saveBookmarks(
          SaveBookmarksRequest(doc.info.tempFile, doc.password, tree, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Saved outline tree to ${res.name}",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runExtractImages(selectedIds: Set<String>?) {
    val doc = _uiState.value.loadedDocs.firstOrNull() ?: return
    val workDir = File(workspaceManager.outputDir, "images_${System.currentTimeMillis()}").apply { mkdirs() }
    runWork(ToolIds.EXTRACT_PDF_IMAGES, "Extract PDF images") { onProgress, isCancelled ->
      val res =
        extractPdfImagesUseCase.exportImages(
          ExtractImagesRequest(
            inputFile = doc.info.tempFile,
            password = doc.password,
            selectedIds = selectedIds,
            outputDir = workDir,
            baseName = doc.info.displayName.removeSuffix(".pdf"),
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      val mime =
        if (res.isZipped) "application/zip"
        else if (res.primaryOutput.extension.equals("jpg", true)) "image/jpeg"
        else "image/png"
      ToolExecutionResult.Success(
        outputFiles = listOf(res.primaryOutput),
        primaryMimeType = mime,
        summary = "Extracted ${res.extractedFiles.size} image(s)" + if (res.isZipped) " (ZIP)" else "",
        afterSizeBytes = res.primaryOutput.length(),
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
