package com.pdftools.feature.edit

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfInspectionInfo
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.AddHeaderFooterUseCase
import com.pdftools.core.pdf.usecase.AddPageNumbersUseCase
import com.pdftools.core.pdf.usecase.AddWatermarkUseCase
import com.pdftools.core.pdf.usecase.AnnotatePdfUseCase
import com.pdftools.core.pdf.usecase.ChangePageSizeConfig
import com.pdftools.core.pdf.usecase.ChangePageSizeUseCase
import com.pdftools.core.pdf.usecase.ChangePdfInfoUseCase
import com.pdftools.core.pdf.usecase.CropConfig
import com.pdftools.core.pdf.usecase.CropPdfUseCase
import com.pdftools.core.pdf.usecase.DetectedTextRun
import com.pdftools.core.pdf.usecase.EditPdfUseCase
import com.pdftools.core.pdf.usecase.FillPdfFormUseCase
import com.pdftools.core.pdf.usecase.FreeTextPlacement
import com.pdftools.core.pdf.usecase.HeaderFooterConfig
import com.pdftools.core.pdf.usecase.InspectPdfInfoUseCase
import com.pdftools.core.pdf.usecase.MakePdfFillableUseCase
import com.pdftools.core.pdf.usecase.PageNumberConfig
import com.pdftools.core.pdf.usecase.PdfAnnotationDraft
import com.pdftools.core.pdf.usecase.PdfDetailedInfo
import com.pdftools.core.pdf.usecase.PdfDocumentInfoDraft
import com.pdftools.core.pdf.usecase.PdfEditElement
import com.pdftools.core.pdf.usecase.PdfFormFieldModel
import com.pdftools.core.pdf.usecase.PdfOverlayConfig
import com.pdftools.core.pdf.usecase.PdfOverlayUseCase
import com.pdftools.core.pdf.usecase.ProposedFormField
import com.pdftools.core.pdf.usecase.WatermarkConfig
import com.pdftools.core.pdf.worker.PdfWorkCoordinator
import com.pdftools.core.pdf.worker.PdfWorkState
import com.pdftools.core.pdf.worker.PdfWorkTask
import com.pdftools.core.ui.components.CanvasHistoryStack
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

data class LoadedEditDoc(
  val uri: Uri,
  val tempFile: File,
  val renderableFile: File,
  val displayName: String,
  val sizeBytes: Long,
  val pageCount: Int,
  val isEncrypted: Boolean,
  val password: String? = null,
)

data class EditPasswordPrompt(
  val uri: Uri,
  val tempFile: File,
  val displayName: String,
  val errorMessage: String? = null,
)

data class EditUiState(
  val toolId: String = "",
  val currentStep: Int = 0,
  val selectedFiles: List<SelectedFileItem> = emptyList(),
  val loadedDoc: LoadedEditDoc? = null,
  val isLoadingFile: Boolean = false,
  val fileLoadError: String? = null,
  val pendingPassword: EditPasswordPrompt? = null,
  val workState: PdfWorkState = PdfWorkState.Idle,
  // Edit PDF state (with Undo/Redo)
  val editHistory: CanvasHistoryStack<List<PdfEditElement>> = CanvasHistoryStack(current = emptyList()),
  val detectedTextRuns: List<DetectedTextRun> = emptyList(),
  val isDetectingTextRuns: Boolean = false,
  // Annotate PDF state (with Undo/Redo)
  val annotationHistory: CanvasHistoryStack<List<PdfAnnotationDraft>> = CanvasHistoryStack(current = emptyList()),
  // Fill PDF state
  val formFields: List<PdfFormFieldModel> = emptyList(),
  val formTextValues: Map<String, String> = emptyMap(),
  val formCheckboxValues: Map<String, Boolean> = emptyMap(),
  val freeTextPlacements: List<FreeTextPlacement> = emptyList(),
  // Make PDF Fillable state
  val proposedFieldsHistory: CanvasHistoryStack<List<ProposedFormField>> = CanvasHistoryStack(current = emptyList()),
  val isDetectingFormFields: Boolean = false,
  // Secondary overlay PDF (PDF Overlay)
  val overlayPdfFile: File? = null,
  val overlayPdfName: String? = null,
  // Watermark image file
  val watermarkImageFile: File? = null,
  val watermarkImageName: String? = null,
  // Change PDF Info & PDF Info state
  val infoDraft: PdfDocumentInfoDraft = PdfDocumentInfoDraft(),
  val detailedInfo: PdfDetailedInfo? = null,
  val isInspectingInfo: Boolean = false,
)

@HiltViewModel
class EditViewModel @Inject constructor(
  val pdfRepository: PdfRepository,
  val outputWriter: OutputWriter,
  private val workspaceManager: PdfWorkspaceManager,
  private val workCoordinator: PdfWorkCoordinator,
  private val editPdfUseCase: EditPdfUseCase,
  private val annotatePdfUseCase: AnnotatePdfUseCase,
  private val fillPdfFormUseCase: FillPdfFormUseCase,
  private val makePdfFillableUseCase: MakePdfFillableUseCase,
  private val addWatermarkUseCase: AddWatermarkUseCase,
  private val addPageNumbersUseCase: AddPageNumbersUseCase,
  private val addHeaderFooterUseCase: AddHeaderFooterUseCase,
  private val pdfOverlayUseCase: PdfOverlayUseCase,
  private val cropPdfUseCase: CropPdfUseCase,
  private val changePageSizeUseCase: ChangePageSizeUseCase,
  private val changePdfInfoUseCase: ChangePdfInfoUseCase,
  private val inspectPdfInfoUseCase: InspectPdfInfoUseCase,
) : ViewModel() {

  private val _uiState = MutableStateFlow(EditUiState())
  val uiState: StateFlow<EditUiState> = _uiState.asStateFlow()

  private var activeWorkId: UUID? = null
  private var activeJobId: String? = null
  private var observeJob: Job? = null
  private val tempScratchFiles = mutableListOf<File>()

  fun initializeForTool(toolId: String) {
    if (_uiState.value.toolId == toolId) return
    _uiState.value = EditUiState(toolId = toolId)

    val handoff = workCoordinator.pendingHandoffFile
    if (handoff != null && handoff.exists()) {
      workCoordinator.pendingHandoffFile = null
      loadLocalFile(handoff)
    }
  }

  fun onFilesPicked(uris: List<Uri>) {
    val uri = uris.firstOrNull() ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true, fileLoadError = null) }
      val picked = workspaceManager.inspectUri(uri)
      try {
        val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "edit_", extension = ".pdf")
        tempScratchFiles.add(tempFile)
        val info = pdfRepository.inspectFile(tempFile, picked.displayName, password = null)
        setLoadedDoc(uri, info, tempFile, password = null)
      } catch (e: PdfPasswordRequiredException) {
        val tempFile = tempScratchFiles.lastOrNull() ?: return@launch
        _uiState.update {
          it.copy(
            isLoadingFile = false,
            pendingPassword = EditPasswordPrompt(uri, tempFile, picked.displayName),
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
      LoadedEditDoc(
        uri = uri,
        tempFile = info.tempFile,
        renderableFile = renderable,
        displayName = info.displayName,
        sizeBytes = info.sizeBytes,
        pageCount = info.pageCount,
        isEncrypted = info.isEncrypted,
        password = password,
      )
    val item = SelectedFileItem(uri, info.displayName, info.sizeBytes)
    _uiState.update {
      it.copy(
        isLoadingFile = false,
        loadedDoc = doc,
        selectedFiles = listOf(item),
        fileLoadError = null,
      )
    }
  }

  fun removeFile() {
    _uiState.update { it.copy(selectedFiles = emptyList(), loadedDoc = null) }
  }

  fun continueToOptions() {
    val doc = _uiState.value.loadedDoc ?: return
    val toolId = _uiState.value.toolId
    _uiState.update { it.copy(currentStep = 1) }

    viewModelScope.launch {
      when (toolId) {
        ToolIds.EDIT_PDF -> detectTextRunsForPage(0)
        ToolIds.ANNOTATE_PDF -> {
          val existing = runCatching { annotatePdfUseCase.inspectAnnotations(doc.tempFile, doc.password) }.getOrDefault(emptyList())
          _uiState.update { it.copy(annotationHistory = CanvasHistoryStack(current = existing)) }
        }
        ToolIds.FILL_PDF -> {
          val fields = runCatching { fillPdfFormUseCase.inspectFormFields(doc.tempFile, doc.password) }.getOrDefault(emptyList())
          val texts = fields.associate { it.fullyQualifiedName to it.currentValue }
          val checks = fields.associate { it.fullyQualifiedName to it.isChecked }
          _uiState.update {
            it.copy(formFields = fields, formTextValues = texts, formCheckboxValues = checks)
          }
        }
        ToolIds.MAKE_PDF_FILLABLE -> {
          _uiState.update { it.copy(isDetectingFormFields = true) }
          val proposed = runCatching { makePdfFillableUseCase.detectCandidateFields(doc.tempFile, doc.password) }.getOrDefault(emptyList())
          _uiState.update {
            it.copy(
              isDetectingFormFields = false,
              proposedFieldsHistory = CanvasHistoryStack(current = proposed),
            )
          }
        }
        ToolIds.CHANGE_PDF_INFO -> {
          val draft = runCatching { changePdfInfoUseCase.readInfo(doc.tempFile, doc.password) }.getOrDefault(PdfDocumentInfoDraft())
          _uiState.update { it.copy(infoDraft = draft) }
        }
        ToolIds.PDF_INFO -> {
          _uiState.update { it.copy(isInspectingInfo = true) }
          val detail = runCatching { inspectPdfInfoUseCase.inspect(doc.tempFile, doc.displayName, doc.password) }.getOrNull()
          _uiState.update { it.copy(isInspectingInfo = false, detailedInfo = detail) }
        }
      }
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

  // --- Staged image / secondary PDF helpers ---

  fun stageImageUri(uri: Uri, onReady: (File, String) -> Unit) {
    viewModelScope.launch {
      runCatching {
        val picked = workspaceManager.inspectUri(uri)
        val tmp = workspaceManager.copyUriToTempFile(uri, prefix = "img_", extension = ".png")
        tempScratchFiles.add(tmp)
        onReady(tmp, picked.displayName)
      }
    }
  }

  fun createTempCameraPhotoFile(): File {
    val file = File.createTempFile("cam_photo_", ".jpg", workspaceManager.tempDir)
    tempScratchFiles.add(file)
    return file
  }

  fun setWatermarkImage(uri: Uri) {
    stageImageUri(uri) { file, name ->
      _uiState.update { it.copy(watermarkImageFile = file, watermarkImageName = name) }
    }
  }

  fun setOverlayPdfUri(uri: Uri) {
    viewModelScope.launch {
      runCatching {
        val picked = workspaceManager.inspectUri(uri)
        val tmp = workspaceManager.copyUriToTempFile(uri, prefix = "overlay_", extension = ".pdf")
        tempScratchFiles.add(tmp)
        _uiState.update { it.copy(overlayPdfFile = tmp, overlayPdfName = picked.displayName) }
      }
    }
  }

  // --- Edit PDF mutations ---

  fun detectTextRunsForPage(pageIndex: Int) {
    val doc = _uiState.value.loadedDoc ?: return
    viewModelScope.launch {
      _uiState.update { it.copy(isDetectingTextRuns = true) }
      val runs = runCatching { editPdfUseCase.detectTextRuns(doc.tempFile, pageIndex, doc.password) }.getOrDefault(emptyList())
      _uiState.update { it.copy(isDetectingTextRuns = false, detectedTextRuns = runs) }
    }
  }

  fun addEditElement(element: PdfEditElement) {
    _uiState.update { it.copy(editHistory = it.editHistory.push(it.editHistory.current + element)) }
  }

  fun updateEditElement(updated: PdfEditElement) {
    _uiState.update { state ->
      val next = state.editHistory.current.map { if (it.id == updated.id) updated else it }
      state.copy(editHistory = state.editHistory.push(next))
    }
  }

  fun deleteEditElement(id: String) {
    _uiState.update { state ->
      state.copy(editHistory = state.editHistory.push(state.editHistory.current.filterNot { it.id == id }))
    }
  }

  fun undoEdit() {
    _uiState.update { it.copy(editHistory = it.editHistory.undo()) }
  }

  fun redoEdit() {
    _uiState.update { it.copy(editHistory = it.editHistory.redo()) }
  }

  // --- Annotate PDF mutations ---

  fun addAnnotation(draft: PdfAnnotationDraft) {
    _uiState.update { it.copy(annotationHistory = it.annotationHistory.push(it.annotationHistory.current + draft)) }
  }

  fun updateAnnotation(draft: PdfAnnotationDraft) {
    _uiState.update { state ->
      val next = state.annotationHistory.current.map { if (it.id == draft.id) draft else it }
      state.copy(annotationHistory = state.annotationHistory.push(next))
    }
  }

  fun deleteAnnotation(id: String) {
    _uiState.update { state ->
      val next =
        state.annotationHistory.current.mapNotNull { item ->
          if (item.id != id) item
          else if (item.existingIndexOnPage != null) item.copy(deleted = true)
          else null
        }
      state.copy(annotationHistory = state.annotationHistory.push(next))
    }
  }

  fun undoAnnotation() {
    _uiState.update { it.copy(annotationHistory = it.annotationHistory.undo()) }
  }

  fun redoAnnotation() {
    _uiState.update { it.copy(annotationHistory = it.annotationHistory.redo()) }
  }

  // --- Fill PDF mutations ---

  fun updateFormTextValue(fieldName: String, value: String) {
    _uiState.update { it.copy(formTextValues = it.formTextValues + (fieldName to value)) }
  }

  fun updateFormCheckboxValue(fieldName: String, checked: Boolean) {
    _uiState.update { it.copy(formCheckboxValues = it.formCheckboxValues + (fieldName to checked)) }
  }

  fun addFreeTextPlacement(placement: FreeTextPlacement) {
    _uiState.update { it.copy(freeTextPlacements = it.freeTextPlacements + placement) }
  }

  fun updateFreeTextPlacement(updated: FreeTextPlacement) {
    _uiState.update { state ->
      state.copy(freeTextPlacements = state.freeTextPlacements.map { if (it.id == updated.id) updated else it })
    }
  }

  fun deleteFreeTextPlacement(id: String) {
    _uiState.update { state ->
      state.copy(freeTextPlacements = state.freeTextPlacements.filterNot { it.id == id })
    }
  }

  // --- Make PDF Fillable mutations ---

  fun addProposedField(field: ProposedFormField) {
    _uiState.update { it.copy(proposedFieldsHistory = it.proposedFieldsHistory.push(it.proposedFieldsHistory.current + field)) }
  }

  fun updateProposedField(updated: ProposedFormField) {
    _uiState.update { state ->
      val next = state.proposedFieldsHistory.current.map { if (it.id == updated.id) updated else it }
      state.copy(proposedFieldsHistory = state.proposedFieldsHistory.push(next))
    }
  }

  fun deleteProposedField(id: String) {
    _uiState.update { state ->
      state.copy(proposedFieldsHistory = state.proposedFieldsHistory.push(state.proposedFieldsHistory.current.filterNot { it.id == id }))
    }
  }

  fun undoProposedField() {
    _uiState.update { it.copy(proposedFieldsHistory = it.proposedFieldsHistory.undo()) }
  }

  fun redoProposedField() {
    _uiState.update { it.copy(proposedFieldsHistory = it.proposedFieldsHistory.redo()) }
  }

  // --- Change PDF Info draft ---

  fun updateInfoDraft(draft: PdfDocumentInfoDraft) {
    _uiState.update { it.copy(infoDraft = draft) }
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

  fun runApplyEdits() {
    val doc = _uiState.value.loadedDoc ?: return
    val elements = _uiState.value.editHistory.current
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_edited", "pdf")
    runWork(ToolIds.EDIT_PDF, "Edit PDF") { onProgress, isCancelled ->
      val res = editPdfUseCase.applyEdits(doc.tempFile, outFile, elements, doc.password, onProgress, isCancelled)
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Applied ${elements.size} edit(s) to PDF",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runSaveAnnotations() {
    val doc = _uiState.value.loadedDoc ?: return
    val drafts = _uiState.value.annotationHistory.current
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_annotated", "pdf")
    runWork(ToolIds.ANNOTATE_PDF, "Annotate PDF") { onProgress, isCancelled ->
      val res = annotatePdfUseCase.saveAnnotations(doc.tempFile, outFile, drafts, doc.password, onProgress, isCancelled)
      val activeCount = drafts.count { !it.deleted }
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Saved $activeCount non-flattened PDF annotation(s)",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runFillForm(flattenAfterFill: Boolean) {
    val doc = _uiState.value.loadedDoc ?: return
    val state = _uiState.value
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_filled", "pdf")
    runWork(ToolIds.FILL_PDF, "Fill out PDF") { onProgress, isCancelled ->
      val res =
        fillPdfFormUseCase.fillAndSave(
          inputFile = doc.tempFile,
          outputFile = outFile,
          textValues = state.formTextValues,
          checkboxValues = state.formCheckboxValues,
          freeTextPlacements = state.freeTextPlacements,
          flattenAfterFill = flattenAfterFill,
          password = doc.password,
          onProgress = onProgress,
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = if (flattenAfterFill) "Filled and flattened PDF form" else "Saved filled interactive PDF form",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runMakeFillable() {
    val doc = _uiState.value.loadedDoc ?: return
    val fields = _uiState.value.proposedFieldsHistory.current
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_fillable", "pdf")
    runWork(ToolIds.MAKE_PDF_FILLABLE, "Make PDF fillable") { onProgress, isCancelled ->
      val res =
        makePdfFillableUseCase.writeAcroFormFields(
          inputFile = doc.tempFile,
          outputFile = outFile,
          fields = fields,
          password = doc.password,
          onProgress = onProgress,
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Created ${fields.size} interactive AcroForm field(s)",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runWatermark(config: WatermarkConfig) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_watermarked", "pdf")
    val resolvedConfig =
      if (config.isImage) config.copy(imageFilePath = _uiState.value.watermarkImageFile?.absolutePath)
      else config
    runWork(ToolIds.ADD_WATERMARK, "Add watermark") { onProgress, isCancelled ->
      val count =
        addWatermarkUseCase.applyWatermark(doc.tempFile, outFile, resolvedConfig, doc.password, onProgress, isCancelled)
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        summary = "Applied watermark to $count page(s)",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = outFile.length(),
      )
    }
  }

  fun runPageNumbers(config: PageNumberConfig) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_numbered", "pdf")
    runWork(ToolIds.ADD_PAGE_NUMBERS, "Add page numbers") { onProgress, isCancelled ->
      val count =
        addPageNumbersUseCase.applyPageNumbers(doc.tempFile, outFile, config, doc.password, onProgress, isCancelled)
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        summary = "Added page numbers to $count page(s)",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = outFile.length(),
      )
    }
  }

  fun runHeaderFooter(config: HeaderFooterConfig) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_header_footer", "pdf")
    runWork(ToolIds.ADD_HEADER_FOOTER, "Add header & footer") { onProgress, isCancelled ->
      val res =
        addHeaderFooterUseCase.applyHeaderFooter(
          inputFile = doc.tempFile,
          outputFile = outFile,
          displayName = doc.displayName,
          config = config,
          password = doc.password,
          onProgress = onProgress,
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Applied headers and footers across document",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runOverlay(config: PdfOverlayConfig) {
    val doc = _uiState.value.loadedDoc ?: return
    val overlayFile = _uiState.value.overlayPdfFile ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_overlay", "pdf")
    runWork(ToolIds.PDF_OVERLAY, "PDF overlay") { onProgress, isCancelled ->
      val res =
        pdfOverlayUseCase.applyOverlay(
          baseFile = doc.tempFile,
          overlayFile = overlayFile,
          outputFile = outFile,
          config = config,
          basePassword = doc.password,
          onProgress = onProgress,
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = if (config.isUnderlay) "Applied PDF underlay" else "Applied PDF overlay",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runCrop(config: CropConfig) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_cropped", "pdf")
    runWork(ToolIds.CROP_PDF, "Crop PDF") { onProgress, isCancelled ->
      val res = cropPdfUseCase.cropPdf(doc.tempFile, outFile, config, doc.password, onProgress, isCancelled)
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = if (config.physicallyRemoveCroppedContent) "Cropped and clipped outside content" else "Cropped PDF page boxes",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runChangePageSize(config: ChangePageSizeConfig) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_resized", "pdf")
    runWork(ToolIds.CHANGE_PAGE_SIZE, "Change page size") { onProgress, isCancelled ->
      val res =
        changePageSizeUseCase.changePageSize(doc.tempFile, outFile, config, doc.password, onProgress, isCancelled)
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Resized pages to ${config.preset.label}",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runChangePdfInfo() {
    val doc = _uiState.value.loadedDoc ?: return
    val draft = _uiState.value.infoDraft
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_info", "pdf")
    runWork(ToolIds.CHANGE_PDF_INFO, "Change PDF info") { onProgress, _ ->
      val res = changePdfInfoUseCase.updateInfo(doc.tempFile, outFile, draft, doc.password, onProgress)
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Updated Info dictionary & XMP metadata",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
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
