package com.pdftools.feature.create

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.convert.BatchConversionOrchestrator
import com.pdftools.core.convert.BatchInputFile
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.DocumentFormatDetector
import com.pdftools.core.convert.ImageConversionEngine
import com.pdftools.core.convert.ImagePageInput
import com.pdftools.core.convert.ImagesToPdfConfig
import com.pdftools.core.convert.WebViewPdfPrinter
import com.pdftools.core.convert.WebViewportMode
import com.pdftools.core.convert.WebpageToPdfOptions
import com.pdftools.core.convert.WebpageUrlValidator
import com.pdftools.core.data.local.JobProfileEntity
import com.pdftools.core.data.local.WriteDraftEntity
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.repository.CreateDraftsRepository
import com.pdftools.core.ocr.DocumentScanProcessor
import com.pdftools.core.ocr.ScanFilter
import com.pdftools.core.ocr.ScanProcessOptions
import com.pdftools.core.ocr.ScanQuad
import com.pdftools.core.pdf.ComposerAlign
import com.pdftools.core.pdf.ComposerFontStyle
import com.pdftools.core.pdf.ComposerMetadata
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.CardExportRequest
import com.pdftools.core.pdf.usecase.CardPreset
import com.pdftools.core.pdf.usecase.CardSideDesign
import com.pdftools.core.pdf.usecase.CollageConfig
import com.pdftools.core.pdf.usecase.CollageExportFormat
import com.pdftools.core.pdf.usecase.CreateCardUseCase
import com.pdftools.core.pdf.usecase.CreatePdfFormUseCase
import com.pdftools.core.pdf.usecase.DesignedFormField
import com.pdftools.core.pdf.usecase.FormDesignerFieldType
import com.pdftools.core.pdf.usecase.JobApplicationData
import com.pdftools.core.pdf.usecase.JobApplicationPdfUseCase
import com.pdftools.core.pdf.usecase.JobEducationItem
import com.pdftools.core.pdf.usecase.JobExperienceItem
import com.pdftools.core.pdf.usecase.JobTemplateId
import com.pdftools.core.pdf.usecase.OcrEngineChoice
import com.pdftools.core.pdf.usecase.PdfOcrRequest
import com.pdftools.core.pdf.usecase.PdfOcrUseCase
import com.pdftools.core.pdf.usecase.PhotoCollageUseCase
import com.pdftools.core.pdf.usecase.QrCodeUseCase
import com.pdftools.core.pdf.usecase.QrExportFormat
import com.pdftools.core.pdf.usecase.QrPayloadInput
import com.pdftools.core.pdf.usecase.QrRenderOptions
import com.pdftools.core.pdf.usecase.WriteBlockType
import com.pdftools.core.pdf.usecase.WritePdfBlock
import com.pdftools.core.pdf.usecase.WritePdfUseCase
import com.pdftools.core.pdf.worker.PdfWorkCoordinator
import com.pdftools.core.pdf.worker.PdfWorkState
import com.pdftools.core.pdf.worker.PdfWorkTask
import com.pdftools.core.ui.components.BatchOutputMode
import com.pdftools.core.ui.components.SelectedFileItem
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import javax.inject.Inject

data class ImageEditorItem(
  val id: String = UUID.randomUUID().toString(),
  val uri: Uri,
  val file: File,
  val displayName: String,
  val sizeBytes: Long,
  val rotationDegrees: Int = 0,
  val cropLeft: Float = 0f,
  val cropTop: Float = 0f,
  val cropRight: Float = 1f,
  val cropBottom: Float = 1f,
)

data class ScannedPageItem(
  val id: String = UUID.randomUUID().toString(),
  val sourceFile: File,
  val displayName: String,
  val quad: ScanQuad = ScanQuad(),
  val filter: ScanFilter = ScanFilter.ENHANCE,
  val rotationDegrees: Int = 0,
  val autoDeskew: Boolean = true,
  val removeShadows: Boolean = true,
  val contrastBoost: Float = 1.18f,
)

data class CreateUiState(
  val toolId: String = "",
  val currentStep: Int = 1, // Most Create tools start directly at Options (1); file-based tools start at Pick (0) or Options (1)
  val selectedFiles: List<SelectedFileItem> = emptyList(),
  val pickedTempFiles: List<BatchInputFile> = emptyList(),
  val workState: PdfWorkState = PdfWorkState.Idle,
  val statusError: String? = null,
  val pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
  val batchOutputMode: BatchOutputMode = BatchOutputMode.MERGED_SINGLE,
  // Write PDF state + Room drafts
  val writeDraftId: Long = 0L,
  val writeTitle: String = "Untitled Document",
  val writeBlocks: List<WritePdfBlock> = listOf(
    WritePdfBlock(id = "h1", type = WriteBlockType.HEADING_1, text = "Document Title", fontSize = 20f, bold = true),
    WritePdfBlock(id = "p1", type = WriteBlockType.PARAGRAPH, text = ""),
  ),
  val savedDrafts: List<WriteDraftEntity> = emptyList(),
  // Camera scan & Straighten scans
  val scannedPages: List<ScannedPageItem> = emptyList(),
  val scanRunOcr: Boolean = false,
  val straightenExportImages: Boolean = false,
  // Images to PDF
  val imageItems: List<ImageEditorItem> = emptyList(),
  val imagesPerPage: Int = 1,
  // Webpage to PDF
  val webpageUrl: String = "",
  val webViewportMode: WebViewportMode = WebViewportMode.DESKTOP,
  val webIncludeBackground: Boolean = true,
  val webWaitSeconds: Int = 2,
  val webRemoveCookieBanners: Boolean = true,
  // Photo collage
  val collageConfig: CollageConfig = CollageConfig(),
  val collageBgPhotoFile: File? = null,
  // Create card
  val cardPreset: CardPreset = CardPreset.BUSINESS,
  val cardFront: CardSideDesign = CardSideDesign(
    title = "Alex Morgan",
    subtitle = "Product Designer",
    bodyLine1 = "alex@studio.example",
    bodyLine2 = "+1 (555) 234-5678",
  ),
  val cardBack: CardSideDesign = CardSideDesign(
    title = "Studio Example",
    subtitle = "Design & Strategy",
    bodyLine1 = "https://studio.example",
    bodyLine2 = "San Francisco, CA",
  ),
  val cardIncludeBack: Boolean = true,
  val cardBleedAndCropMarks: Boolean = true,
  val cardExportPng: Boolean = false,
  // Create PDF form
  val formBasePdfFile: File? = null,
  val formBasePdfName: String? = null,
  val formPageCount: Int = 1,
  val formFields: List<DesignedFormField> = listOf(
    DesignedFormField(
      id = "f_name",
      type = FormDesignerFieldType.TEXT,
      name = "full_name",
      pageIndex = 0,
      rect = NormalizedRect(0.10f, 0.14f, 0.85f, 0.20f),
      defaultValue = "",
      required = true,
    ),
    DesignedFormField(
      id = "f_agree",
      type = FormDesignerFieldType.CHECKBOX,
      name = "agree_terms",
      pageIndex = 0,
      rect = NormalizedRect(0.10f, 0.24f, 0.16f, 0.28f),
    ),
  ),
  // Job application
  val jobFullName: String = "",
  val jobHeadline: String = "",
  val jobEmail: String = "",
  val jobPhone: String = "",
  val jobLocation: String = "",
  val jobWebsite: String = "",
  val jobPhotoFile: File? = null,
  val jobSummary: String = "",
  val jobExperience: List<JobExperienceItem> = listOf(JobExperienceItem()),
  val jobEducation: List<JobEducationItem> = listOf(JobEducationItem()),
  val jobSkillsCsv: String = "",
  val jobLanguagesCsv: String = "",
  val jobCoverRecipient: String = "",
  val jobCoverBody: String = "",
  val jobTemplate: JobTemplateId = JobTemplateId.MODERN,
  val jobProfileSavedNotice: String? = null,
  // QR code
  val qrInput: QrPayloadInput = QrPayloadInput(primaryText = "https://example.com"),
  val qrOptions: QrRenderOptions = QrRenderOptions(),
  val qrExportFormat: QrExportFormat = QrExportFormat.PNG,
  val qrLogoFile: File? = null,
)

@HiltViewModel
class CreateViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  val pdfRepository: PdfRepository,
  val outputWriter: OutputWriter,
  val scanProcessor: DocumentScanProcessor,
  val qrCodeUseCase: QrCodeUseCase,
  private val workspaceManager: PdfWorkspaceManager,
  private val workCoordinator: PdfWorkCoordinator,
  private val draftsRepository: CreateDraftsRepository,
  private val writePdfUseCase: WritePdfUseCase,
  private val createPdfFormUseCase: CreatePdfFormUseCase,
  private val jobApplicationPdfUseCase: JobApplicationPdfUseCase,
  private val photoCollageUseCase: PhotoCollageUseCase,
  private val createCardUseCase: CreateCardUseCase,
  private val webViewPdfPrinter: WebViewPdfPrinter,
  private val pdfOcrUseCase: PdfOcrUseCase,
  private val batchOrchestrator: BatchConversionOrchestrator,
) : ViewModel() {

  private val json = Json { ignoreUnknownKeys = true; encodeDefaults = true }
  private val _uiState = MutableStateFlow(CreateUiState())
  val uiState: StateFlow<CreateUiState> = _uiState.asStateFlow()

  private var activeWorkId: UUID? = null
  private var activeJobId: String? = null
  private var observeWorkJob: Job? = null
  private var autosaveJob: Job? = null
  private val scratchFiles = mutableListOf<File>()

  init {
    viewModelScope.launch {
      draftsRepository.observeWriteDrafts().collect { drafts ->
        _uiState.update { it.copy(savedDrafts = drafts) }
      }
    }
    viewModelScope.launch {
      val profile = draftsRepository.getJobProfile()
      if (profile != null) {
        applyJobProfile(profile)
      }
    }
  }

  fun initializeForTool(toolId: String) {
    if (_uiState.value.toolId == toolId) return
    val startsAtPick = toolId == ToolIds.STRAIGHTEN_SCANS
    _uiState.update {
      it.copy(
        toolId = toolId,
        currentStep = if (startsAtPick) 0 else 1,
        workState = PdfWorkState.Idle,
        statusError = null,
      )
    }
  }

  // ==================== FILE PICKING ====================

  fun onFilesPicked(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      val toolId = _uiState.value.toolId
      val copied = mutableListOf<Pair<SelectedFileItem, BatchInputFile>>()
      withContext(Dispatchers.IO) {
        for (uri in uris) {
          val inspected = workspaceManager.inspectUri(uri)
          val ext = DocumentFormatDetector.detectExtension(inspected.displayName, inspected.mimeType)
          val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "create_", extension = ".$ext")
          scratchFiles.add(tempFile)
          copied.add(
            SelectedFileItem(uri, inspected.displayName, tempFile.length()) to
              BatchInputFile(tempFile, inspected.displayName, inspected.mimeType)
          )
        }
      }

      when (toolId) {
        ToolIds.IMAGES_TO_PDF, ToolIds.PHOTO_COLLAGE -> {
          val newImgs =
            copied.map { (sel, batch) ->
              ImageEditorItem(
                uri = sel.uri,
                file = batch.file,
                displayName = sel.displayName,
                sizeBytes = sel.sizeBytes,
              )
            }
          _uiState.update { st ->
            val maxItems = if (toolId == ToolIds.PHOTO_COLLAGE) 9 else 200
            st.copy(
              selectedFiles = (st.selectedFiles + copied.map { it.first }).take(maxItems),
              imageItems = (st.imageItems + newImgs).take(maxItems),
              statusError = null,
            )
          }
        }
        ToolIds.STRAIGHTEN_SCANS -> {
          addScannedSourcesFromBatch(copied.map { it.second })
          _uiState.update { st ->
            st.copy(
              selectedFiles = st.selectedFiles + copied.map { it.first },
              currentStep = 1,
              statusError = null,
            )
          }
        }
        ToolIds.CREATE_PDF_FORM -> {
          val first = copied.firstOrNull() ?: return@launch
          val pages =
            withContext(Dispatchers.IO) {
              runCatching { pdfRepository.inspectFile(first.second.file).pageCount }.getOrDefault(1)
            }
          _uiState.update {
            it.copy(
              formBasePdfFile = first.second.file,
              formBasePdfName = first.first.displayName,
              formPageCount = pages.coerceAtLeast(1),
              statusError = null,
            )
          }
        }
        else -> {
          _uiState.update { st ->
            st.copy(
              selectedFiles = st.selectedFiles + copied.map { it.first },
              pickedTempFiles = st.pickedTempFiles + copied.map { it.second },
              statusError = null,
            )
          }
        }
      }
    }
  }

  fun removeSelectedFile(index: Int) {
    _uiState.update { st ->
      val newSel = st.selectedFiles.toMutableList().apply { if (index in indices) removeAt(index) }
      val newTemp = st.pickedTempFiles.toMutableList().apply { if (index in indices) removeAt(index) }
      val newImgs = st.imageItems.toMutableList().apply { if (index in indices) removeAt(index) }
      st.copy(selectedFiles = newSel, pickedTempFiles = newTemp, imageItems = newImgs)
    }
  }

  fun moveSelectedFile(from: Int, to: Int) {
    _uiState.update { st ->
      val newSel = st.selectedFiles.toMutableList().apply {
        if (from in indices && to in indices) add(to, removeAt(from))
      }
      val newTemp = st.pickedTempFiles.toMutableList().apply {
        if (from in indices && to in indices) add(to, removeAt(from))
      }
      val newImgs = st.imageItems.toMutableList().apply {
        if (from in indices && to in indices) add(to, removeAt(from))
      }
      st.copy(selectedFiles = newSel, pickedTempFiles = newTemp, imageItems = newImgs)
    }
  }

  fun continueToOptions() {
    _uiState.update { it.copy(currentStep = 1) }
  }

  fun updatePageSetup(config: PageSetupConfig) {
    _uiState.update { it.copy(pageSetup = config) }
  }

  fun updateBatchOutputMode(mode: BatchOutputMode) {
    _uiState.update { it.copy(batchOutputMode = mode) }
  }

  // ==================== 1. CREATE PDF HUB ====================

  fun executeCreateHubFromText(title: String, body: String) {
    if (body.isBlank()) {
      _uiState.update { it.copy(statusError = "Enter some text or pick files to create a PDF.") }
      return
    }
    val blocks =
      buildList {
        if (title.isNotBlank()) add(WritePdfBlock(id = "h", type = WriteBlockType.HEADING_1, text = title, fontSize = 20f, bold = true))
        body.split("\n\n").forEachIndexed { idx, para ->
          add(WritePdfBlock(id = "p_$idx", type = WriteBlockType.PARAGRAPH, text = para.trim()))
        }
      }
    runWritePdfExport(title.ifBlank { "New Document" }, blocks)
  }

  fun executeCreateHubFromPickedFiles(serverBaseUrl: String) {
    val files = _uiState.value.pickedTempFiles
    if (files.isEmpty()) {
      _uiState.update { it.copy(statusError = "Pick one or more files first.") }
      return
    }
    val options =
      ConvertOptions.fromPageSetupConfig(_uiState.value.pageSetup).copy(
        mergeBatchIntoSinglePdf = _uiState.value.batchOutputMode == BatchOutputMode.MERGED_SINGLE,
        serverBaseUrl = serverBaseUrl,
      )
    enqueueTask(ToolIds.CREATE_PDF, "Create PDF") { onProgress, isCancelled ->
      batchOrchestrator.executeBatch(
        toolId = ToolIds.CONVERT_TO_PDF_HUB,
        inputs = files,
        outputDir = workspaceManager.outputDir,
        tempDir = workspaceManager.tempDir,
        options = options,
        onProgress = { frac, msg -> onProgress(ToolExecutionProgress(frac, msg)) },
        isCancelled = isCancelled,
      )
    }
  }

  // ==================== 2. WRITE PDF (RICH EDITOR + ROOM AUTOSAVE) ====================

  fun updateWriteTitle(title: String) {
    _uiState.update { it.copy(writeTitle = title) }
    scheduleWriteAutosave()
  }

  fun updateWriteBlocks(blocks: List<WritePdfBlock>) {
    _uiState.update { it.copy(writeBlocks = blocks) }
    scheduleWriteAutosave()
  }

  fun addWriteBlock(type: WriteBlockType) {
    val defaultFontSize =
      when (type) {
        WriteBlockType.HEADING_1 -> 20f
        WriteBlockType.HEADING_2 -> 16f
        WriteBlockType.HEADING_3 -> 13.5f
        else -> 11f
      }
    val block =
      WritePdfBlock(
        id = UUID.randomUUID().toString(),
        type = type,
        fontSize = defaultFontSize,
        bold = type == WriteBlockType.HEADING_1 || type == WriteBlockType.HEADING_2 || type == WriteBlockType.HEADING_3,
      )
    updateWriteBlocks(_uiState.value.writeBlocks + block)
  }

  fun addWriteImageBlock(uri: Uri) {
    viewModelScope.launch {
      val file =
        withContext(Dispatchers.IO) {
          workspaceManager.copyUriToTempFile(uri, prefix = "write_img_", extension = ".jpg")
        }
      scratchFiles.add(file)
      val block =
        WritePdfBlock(
          id = UUID.randomUUID().toString(),
          type = WriteBlockType.IMAGE,
          imagePath = file.absolutePath,
        )
      updateWriteBlocks(_uiState.value.writeBlocks + block)
    }
  }

  fun loadWriteDraft(draft: WriteDraftEntity) {
    val blocks =
      runCatching { json.decodeFromString<List<WritePdfBlock>>(draft.blocksJson) }
        .getOrElse { listOf(WritePdfBlock(id = "p1", text = "")) }
    _uiState.update {
      it.copy(
        writeDraftId = draft.id,
        writeTitle = draft.title,
        writeBlocks = blocks.ifEmpty { listOf(WritePdfBlock(id = "p1", text = "")) },
      )
    }
  }

  fun startNewWriteDraft() {
    _uiState.update {
      it.copy(
        writeDraftId = 0L,
        writeTitle = "Untitled Document",
        writeBlocks = listOf(
          WritePdfBlock(id = UUID.randomUUID().toString(), type = WriteBlockType.HEADING_1, text = "", fontSize = 20f, bold = true),
          WritePdfBlock(id = UUID.randomUUID().toString(), type = WriteBlockType.PARAGRAPH, text = ""),
        ),
      )
    }
  }

  fun deleteWriteDraft(id: Long) {
    viewModelScope.launch {
      draftsRepository.deleteWriteDraft(id)
      if (_uiState.value.writeDraftId == id) startNewWriteDraft()
    }
  }

  private fun scheduleWriteAutosave() {
    autosaveJob?.cancel()
    autosaveJob =
      viewModelScope.launch {
        delay(600L)
        val st = _uiState.value
        val blocksJson = json.encodeToString(st.writeBlocks)
        val newId =
          draftsRepository.saveWriteDraft(
            WriteDraftEntity(
              id = st.writeDraftId,
              title = st.writeTitle.ifBlank { "Untitled Document" },
              blocksJson = blocksJson,
            )
          )
        if (st.writeDraftId == 0L) {
          _uiState.update { it.copy(writeDraftId = newId) }
        }
      }
  }

  fun exportWritePdf() {
    val st = _uiState.value
    runWritePdfExport(st.writeTitle, st.writeBlocks)
  }

  private fun runWritePdfExport(title: String, blocks: List<WritePdfBlock>) {
    val setup = _uiState.value.pageSetup
    enqueueTask(ToolIds.WRITE_PDF, "Write PDF") { onProgress, _ ->
      val outFile = workspaceManager.createOutputFile(title.ifBlank { "document" }, "pdf")
      writePdfUseCase.exportToPdf(
        title = title,
        blocks = blocks,
        outputFile = outFile,
        pageSetup = setup,
        context = context,
        onProgress = { frac, msg -> onProgress(ToolExecutionProgress(frac, msg)) },
      )
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        primaryMimeType = "application/pdf",
        summary = "Created ${outFile.name}",
        afterSizeBytes = outFile.length(),
      )
    }
  }

  // ==================== 3 & 4. CAMERA TO PDF & STRAIGHTEN SCANS ====================

  fun addScannedImageUris(uris: List<Uri>) {
    if (uris.isEmpty()) return
    viewModelScope.launch {
      val items =
        withContext(Dispatchers.IO) {
          uris.mapIndexed { idx, uri ->
            val file = workspaceManager.copyUriToTempFile(uri, prefix = "scan_", extension = ".jpg")
            scratchFiles.add(file)
            val bmp = BitmapFactory.decodeFile(file.absolutePath)
            val quad = if (bmp != null) {
              try { scanProcessor.detectDocumentQuad(bmp) } finally { bmp.recycle() }
            } else ScanQuad()
            ScannedPageItem(
              sourceFile = file,
              displayName = "Scan page ${_uiState.value.scannedPages.size + idx + 1}",
              quad = quad,
            )
          }
        }
      _uiState.update { it.copy(scannedPages = it.scannedPages + items, statusError = null) }
    }
  }

  fun addCapturedScanFile(file: File) {
    scratchFiles.add(file)
    viewModelScope.launch {
      val quad =
        withContext(Dispatchers.IO) {
          val bmp = BitmapFactory.decodeFile(file.absolutePath)
          if (bmp != null) {
            try { scanProcessor.detectDocumentQuad(bmp) } finally { bmp.recycle() }
          } else ScanQuad()
        }
      _uiState.update { st ->
        val next = ScannedPageItem(sourceFile = file, displayName = "Page ${st.scannedPages.size + 1}", quad = quad)
        st.copy(scannedPages = st.scannedPages + next, statusError = null)
      }
    }
  }

  private suspend fun addScannedSourcesFromBatch(inputs: List<BatchInputFile>) {
    val newPages =
      withContext(Dispatchers.IO) {
        val list = mutableListOf<ScannedPageItem>()
        for (inp in inputs) {
          val ext = DocumentFormatDetector.detectExtension(inp.displayName, inp.mimeType)
          if (ext == "pdf") {
            val info = runCatching { pdfRepository.inspectFile(inp.file) }.getOrNull()
            val count = (info?.pageCount ?: 1).coerceAtMost(40)
            for (p in 0 until count) {
              val bmp = pdfRepository.renderPageThumbnail(inp.file, p, targetWidthPx = 1200) ?: continue
              val imgFile = File.createTempFile("scan_pdf_p${p}_", ".jpg", workspaceManager.tempDir)
              scratchFiles.add(imgFile)
              FileOutputStream(imgFile).use { bmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
              val quad = scanProcessor.detectDocumentQuad(bmp)
              bmp.recycle()
              list.add(ScannedPageItem(sourceFile = imgFile, displayName = "${inp.displayName} (p.${p + 1})", quad = quad))
            }
          } else {
            val bmp = BitmapFactory.decodeFile(inp.file.absolutePath)
            val quad = if (bmp != null) {
              try { scanProcessor.detectDocumentQuad(bmp) } finally { bmp.recycle() }
            } else ScanQuad()
            list.add(ScannedPageItem(sourceFile = inp.file, displayName = inp.displayName, quad = quad))
          }
        }
        list
      }
    _uiState.update { it.copy(scannedPages = it.scannedPages + newPages) }
  }

  fun updateScannedPage(index: Int, transform: (ScannedPageItem) -> ScannedPageItem) {
    _uiState.update { st ->
      if (index !in st.scannedPages.indices) return@update st
      val list = st.scannedPages.toMutableList()
      list[index] = transform(list[index])
      st.copy(scannedPages = list)
    }
  }

  fun removeScannedPage(index: Int) {
    _uiState.update { st ->
      val list = st.scannedPages.toMutableList().apply { if (index in indices) removeAt(index) }
      st.copy(scannedPages = list)
    }
  }

  fun moveScannedPage(from: Int, to: Int) {
    _uiState.update { st ->
      val list = st.scannedPages.toMutableList().apply {
        if (from in indices && to in indices) add(to, removeAt(from))
      }
      st.copy(scannedPages = list)
    }
  }

  fun setScanRunOcr(enabled: Boolean) {
    _uiState.update { it.copy(scanRunOcr = enabled) }
  }

  fun setStraightenExportImages(exportImages: Boolean) {
    _uiState.update { it.copy(straightenExportImages = exportImages) }
  }

  fun exportScannedPages(toolId: String) {
    val pages = _uiState.value.scannedPages
    if (pages.isEmpty()) {
      _uiState.update { it.copy(statusError = "Scan or add at least one page first.") }
      return
    }
    val runOcr = toolId == ToolIds.CAMERA_TO_PDF && _uiState.value.scanRunOcr
    val exportImages = toolId == ToolIds.STRAIGHTEN_SCANS && _uiState.value.straightenExportImages
    val setup = _uiState.value.pageSetup

    enqueueTask(toolId, if (toolId == ToolIds.CAMERA_TO_PDF) "Create PDF with Camera" else "Straighten Scans") { onProgress, isCancelled ->
      val processedFiles = mutableListOf<File>()
      try {
        pages.forEachIndexed { idx, item ->
          if (isCancelled()) return@enqueueTask ToolExecutionResult.Error("Cancelled")
          onProgress(ToolExecutionProgress((idx + 0.5f) / pages.size * 0.7f, "Enhancing page ${idx + 1} of ${pages.size}…"))
          val srcBmp = BitmapFactory.decodeFile(item.sourceFile.absolutePath)
            ?: error("Unable to read ${item.displayName}")
          val outBmp =
            try {
              scanProcessor.processScan(
                srcBmp,
                ScanProcessOptions(
                  quad = item.quad,
                  autoDeskew = item.autoDeskew,
                  removeShadows = item.removeShadows,
                  contrastBoost = item.contrastBoost,
                  filter = item.filter,
                  rotationDegrees = item.rotationDegrees,
                ),
              )
            } finally {
              srcBmp.recycle()
            }
          val processedFile = File.createTempFile("enh_${idx}_", ".jpg", workspaceManager.tempDir)
          try {
            FileOutputStream(processedFile).use { outBmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
          } finally {
            outBmp.recycle()
          }
          processedFiles.add(processedFile)
        }

        if (exportImages) {
          if (processedFiles.size == 1) {
            val dest = workspaceManager.createOutputFile("straightened_scan", "jpg")
            processedFiles.first().copyTo(dest, overwrite = true)
            ToolExecutionResult.Success(
              outputFiles = listOf(dest),
              primaryMimeType = "image/jpeg",
              summary = "Straightened 1 scan image",
              afterSizeBytes = dest.length(),
            )
          } else {
            val zip = workspaceManager.createOutputFile("straightened_scans_${processedFiles.size}", "zip")
            OutputWriter.zipFiles(processedFiles, zip)
            ToolExecutionResult.Success(
              outputFiles = listOf(zip),
              primaryMimeType = "application/zip",
              summary = "Straightened ${processedFiles.size} scans (ZIP)",
              afterSizeBytes = zip.length(),
            )
          }
        } else {
          onProgress(ToolExecutionProgress(0.76f, "Assembling PDF pages…"))
          val pdfFile =
            if (runOcr) File.createTempFile("scan_pre_ocr_", ".pdf", workspaceManager.tempDir)
            else workspaceManager.createOutputFile("scanned_document", "pdf")

          ImageConversionEngine.imagesToPdf(
            inputs = processedFiles.mapIndexed { idx, f -> ImagePageInput(file = f, displayName = "Page ${idx + 1}") },
            outputFile = pdfFile,
            config = ImagesToPdfConfig(pageSetup = setup, imagesPerPage = 1, metadata = ComposerMetadata(title = "Scanned Document")),
            context = context,
            onProgress = { frac, msg -> onProgress(ToolExecutionProgress(0.76f + frac * 0.14f, msg)) },
            isCancelled = isCancelled,
          )

          if (runOcr) {
            onProgress(ToolExecutionProgress(0.90f, "Running OCR searchable text layer…"))
            val ocrOut = workspaceManager.createOutputFile("scanned_searchable", "pdf")
            val ocrRes =
              pdfOcrUseCase.execute(
                request =
                  PdfOcrRequest(
                    inputFile = pdfFile,
                    outputFile = ocrOut,
                    engineChoice = OcrEngineChoice.ML_KIT,
                    languageCode = "eng",
                    skipPagesWithExistingText = false,
                  ),
                onProgress = { frac, msg -> onProgress(ToolExecutionProgress(0.90f + frac * 0.10f, msg)) },
                isCancelled = isCancelled,
              )
            runCatching { pdfFile.delete() }
            ToolExecutionResult.Success(
              outputFiles = listOf(ocrRes.outputFile),
              primaryMimeType = "application/pdf",
              summary = "Created searchable ${ocrRes.totalPages}-page scanned PDF (${ocrRes.totalWordsRecognized} words recognized)",
              afterSizeBytes = ocrRes.outputFile.length(),
            )
          } else {
            ToolExecutionResult.Success(
              outputFiles = listOf(pdfFile),
              primaryMimeType = "application/pdf",
              summary = "Created ${pages.size}-page scanned PDF",
              afterSizeBytes = pdfFile.length(),
            )
          }
        }
      } finally {
        processedFiles.forEach { runCatching { it.delete() } }
      }
    }
  }

  // ==================== 5. WEBPAGE TO PDF ====================

  fun updateWebpageOptions(
    url: String = _uiState.value.webpageUrl,
    viewport: WebViewportMode = _uiState.value.webViewportMode,
    includeBg: Boolean = _uiState.value.webIncludeBackground,
    waitSeconds: Int = _uiState.value.webWaitSeconds,
    removeCookies: Boolean = _uiState.value.webRemoveCookieBanners,
  ) {
    _uiState.update {
      it.copy(
        webpageUrl = url,
        webViewportMode = viewport,
        webIncludeBackground = includeBg,
        webWaitSeconds = waitSeconds,
        webRemoveCookieBanners = removeCookies,
        statusError = null,
      )
    }
  }

  fun executeWebpageToPdf() {
    val st = _uiState.value
    val validated = WebpageUrlValidator.normalizeAndValidate(st.webpageUrl)
    if (validated.isFailure) {
      _uiState.update { it.copy(statusError = validated.exceptionOrNull()?.message ?: "Invalid URL") }
      return
    }
    val url = validated.getOrThrow()
    val hostSlug = runCatching { java.net.URI(url).host?.replace('.', '_') }.getOrNull() ?: "webpage"

    enqueueTask(ToolIds.WEBPAGE_TO_PDF, "Webpage to PDF") { onProgress, _ ->
      val outFile = workspaceManager.createOutputFile(hostSlug, "pdf")
      webViewPdfPrinter.printUrlToPdf(
        options =
          WebpageToPdfOptions(
            url = url,
            pageSetup = st.pageSetup,
            viewportMode = st.webViewportMode,
            includeBackgroundGraphics = st.webIncludeBackground,
            waitSeconds = st.webWaitSeconds,
            removeCookieBannersAndAds = st.webRemoveCookieBanners,
          ),
        outputFile = outFile,
        onProgress = { frac, msg -> onProgress(ToolExecutionProgress(frac, msg)) },
      )
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        primaryMimeType = "application/pdf",
        summary = "Printed $url to PDF",
        afterSizeBytes = outFile.length(),
      )
    }
  }

  // ==================== 6. IMAGES TO PDF ====================

  fun setImagesPerPage(count: Int) {
    _uiState.update { it.copy(imagesPerPage = count.coerceIn(1, 9)) }
  }

  fun rotateImageItem(index: Int) {
    _uiState.update { st ->
      if (index !in st.imageItems.indices) return@update st
      val list = st.imageItems.toMutableList()
      val item = list[index]
      list[index] = item.copy(rotationDegrees = (item.rotationDegrees + 90) % 360)
      st.copy(imageItems = list)
    }
  }

  fun updateImageItemCrop(index: Int, left: Float, top: Float, right: Float, bottom: Float) {
    _uiState.update { st ->
      if (index !in st.imageItems.indices) return@update st
      val list = st.imageItems.toMutableList()
      list[index] = list[index].copy(cropLeft = left, cropTop = top, cropRight = right, cropBottom = bottom)
      st.copy(imageItems = list)
    }
  }

  fun executeImagesToPdf() {
    val items = _uiState.value.imageItems
    if (items.isEmpty()) {
      _uiState.update { it.copy(statusError = "Add at least one image first.") }
      return
    }
    val setup = _uiState.value.pageSetup
    val perPage = _uiState.value.imagesPerPage
    val beforeBytes = items.sumOf { it.sizeBytes }

    enqueueTask(ToolIds.IMAGES_TO_PDF, "Images to PDF") { onProgress, isCancelled ->
      val outFile = workspaceManager.createOutputFile("images_${items.size}", "pdf")
      ImageConversionEngine.imagesToPdf(
        inputs = items.map {
          ImagePageInput(
            file = it.file,
            displayName = it.displayName,
            rotationDegrees = it.rotationDegrees,
            cropLeft = it.cropLeft,
            cropTop = it.cropTop,
            cropRight = it.cropRight,
            cropBottom = it.cropBottom,
          )
        },
        outputFile = outFile,
        config = ImagesToPdfConfig(pageSetup = setup, imagesPerPage = perPage),
        context = context,
        onProgress = { frac, msg -> onProgress(ToolExecutionProgress(frac, msg)) },
        isCancelled = isCancelled,
      )
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        primaryMimeType = "application/pdf",
        summary = "Created PDF from ${items.size} image(s)",
        beforeSizeBytes = beforeBytes,
        afterSizeBytes = outFile.length(),
      )
    }
  }

  // ==================== 7. PHOTO COLLAGE ====================

  fun updateCollageConfig(transform: (CollageConfig) -> CollageConfig) {
    _uiState.update { it.copy(collageConfig = transform(it.collageConfig)) }
  }

  fun setCollageBackgroundPhoto(uri: Uri?) {
    if (uri == null) {
      _uiState.update { it.copy(collageBgPhotoFile = null) }
      return
    }
    viewModelScope.launch {
      val file = withContext(Dispatchers.IO) { workspaceManager.copyUriToTempFile(uri, "collage_bg_", ".jpg") }
      scratchFiles.add(file)
      _uiState.update { it.copy(collageBgPhotoFile = file) }
    }
  }

  fun executePhotoCollage() {
    val items = _uiState.value.imageItems
    if (items.size < 2) {
      _uiState.update { it.copy(statusError = "Pick between 2 and 9 photos for a collage.") }
      return
    }
    val cfg = _uiState.value.collageConfig
    val bgFile = _uiState.value.collageBgPhotoFile
    enqueueTask(ToolIds.PHOTO_COLLAGE, "Create Photo Collage") { onProgress, _ ->
      onProgress(ToolExecutionProgress(0.25f, "Loading photos…"))
      val bitmaps = items.take(9).mapNotNull { BitmapFactory.decodeFile(it.file.absolutePath) }
      val bgBmp = bgFile?.let { BitmapFactory.decodeFile(it.absolutePath) }
      try {
        onProgress(ToolExecutionProgress(0.6f, "Composing collage…"))
        val outFile = workspaceManager.createOutputFile("photo_collage", cfg.format.extension)
        photoCollageUseCase.renderAndExport(bitmaps, bgBmp, cfg, outFile)
        onProgress(ToolExecutionProgress(1f, "Done"))
        ToolExecutionResult.Success(
          outputFiles = listOf(outFile),
          primaryMimeType = cfg.format.mimeType,
          summary = "Exported ${cfg.template.label} collage as ${cfg.format.label}",
          afterSizeBytes = outFile.length(),
        )
      } finally {
        bitmaps.forEach { if (!it.isRecycled) it.recycle() }
        if (bgBmp != null && !bgBmp.isRecycled) bgBmp.recycle()
      }
    }
  }

  // ==================== 8. CREATE CARD ====================

  fun updateCardState(transform: (CreateUiState) -> CreateUiState) {
    _uiState.update(transform)
  }

  fun setCardLogo(isFront: Boolean, uri: Uri?) {
    if (uri == null) {
      _uiState.update {
        if (isFront) it.copy(cardFront = it.cardFront.copy(logoBytes = null))
        else it.copy(cardBack = it.cardBack.copy(logoBytes = null))
      }
      return
    }
    viewModelScope.launch {
      val bytes =
        withContext(Dispatchers.IO) {
          context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        }
      _uiState.update {
        if (isFront) it.copy(cardFront = it.cardFront.copy(logoBytes = bytes))
        else it.copy(cardBack = it.cardBack.copy(logoBytes = bytes))
      }
    }
  }

  fun executeCreateCard() {
    val st = _uiState.value
    val req =
      CardExportRequest(
        preset = st.cardPreset,
        front = st.cardFront,
        back = if (st.cardIncludeBack) st.cardBack else null,
        includeBleedAndCropMarks = st.cardBleedAndCropMarks,
      )
    enqueueTask(ToolIds.CREATE_CARD, "Create Card") { onProgress, _ ->
      onProgress(ToolExecutionProgress(0.4f, "Rendering print-ready card…"))
      val outFile =
        if (st.cardExportPng) {
          workspaceManager.createOutputFile("card_${st.cardPreset.name.lowercase()}", "png").also {
            createCardUseCase.exportFrontPng(req, it)
          }
        } else {
          workspaceManager.createOutputFile("card_${st.cardPreset.name.lowercase()}", "pdf").also {
            createCardUseCase.exportPdf(req, it)
          }
        }
      onProgress(ToolExecutionProgress(1f, "Done"))
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        primaryMimeType = if (st.cardExportPng) "image/png" else "application/pdf",
        summary = "Created ${st.cardPreset.label}",
        afterSizeBytes = outFile.length(),
      )
    }
  }

  // ==================== 9. CREATE PDF FORM ====================

  fun updateFormFields(fields: List<DesignedFormField>) {
    _uiState.update { it.copy(formFields = fields) }
  }

  fun clearFormBasePdf() {
    _uiState.update { it.copy(formBasePdfFile = null, formBasePdfName = null, formPageCount = 1) }
  }

  fun executeCreatePdfForm() {
    val st = _uiState.value
    if (st.formFields.isEmpty()) {
      _uiState.update { it.copy(statusError = "Add at least one form field first.") }
      return
    }
    enqueueTask(ToolIds.CREATE_PDF_FORM, "Create PDF Form") { onProgress, _ ->
      val outFile = workspaceManager.createOutputFile("fillable_form", "pdf")
      createPdfFormUseCase.buildFormPdf(
        basePdfFile = st.formBasePdfFile,
        pageSetup = st.pageSetup,
        fields = st.formFields,
        outputFile = outFile,
        onProgress = { frac, msg -> onProgress(ToolExecutionProgress(frac, msg)) },
      )
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        primaryMimeType = "application/pdf",
        summary = "Created AcroForm PDF with ${st.formFields.size} field(s)",
        afterSizeBytes = outFile.length(),
      )
    }
  }

  // ==================== 10. JOB APPLICATION PDF ====================

  fun updateJobState(transform: (CreateUiState) -> CreateUiState) {
    _uiState.update { transform(it).copy(jobProfileSavedNotice = null) }
  }

  fun setJobPhoto(uri: Uri?) {
    if (uri == null) {
      _uiState.update { it.copy(jobPhotoFile = null) }
      return
    }
    viewModelScope.launch {
      val file = withContext(Dispatchers.IO) { workspaceManager.copyUriToTempFile(uri, "job_photo_", ".jpg") }
      scratchFiles.add(file)
      _uiState.update { it.copy(jobPhotoFile = file) }
    }
  }

  fun saveJobProfileToRoom() {
    val st = _uiState.value
    viewModelScope.launch {
      draftsRepository.saveJobProfile(
        JobProfileEntity(
          id = 1,
          fullName = st.jobFullName,
          headline = st.jobHeadline,
          email = st.jobEmail,
          phone = st.jobPhone,
          location = st.jobLocation,
          website = st.jobWebsite,
          photoUri = st.jobPhotoFile?.absolutePath,
          summary = st.jobSummary,
          experienceJson = json.encodeToString(st.jobExperience),
          educationJson = json.encodeToString(st.jobEducation),
          skillsCsv = st.jobSkillsCsv,
          languagesCsv = st.jobLanguagesCsv,
          coverLetterRecipient = st.jobCoverRecipient,
          coverLetterBody = st.jobCoverBody,
          templateId = st.jobTemplate.id,
        )
      )
      _uiState.update { it.copy(jobProfileSavedNotice = "Profile saved for reuse") }
    }
  }

  private fun applyJobProfile(p: JobProfileEntity) {
    val exp = runCatching { json.decodeFromString<List<JobExperienceItem>>(p.experienceJson) }.getOrElse { listOf(JobExperienceItem()) }
    val edu = runCatching { json.decodeFromString<List<JobEducationItem>>(p.educationJson) }.getOrElse { listOf(JobEducationItem()) }
    val tpl = JobTemplateId.entries.firstOrNull { it.id == p.templateId } ?: JobTemplateId.MODERN
    _uiState.update {
      it.copy(
        jobFullName = p.fullName,
        jobHeadline = p.headline,
        jobEmail = p.email,
        jobPhone = p.phone,
        jobLocation = p.location,
        jobWebsite = p.website,
        jobPhotoFile = p.photoUri?.let { path -> File(path).takeIf { f -> f.isFile } },
        jobSummary = p.summary,
        jobExperience = exp.ifEmpty { listOf(JobExperienceItem()) },
        jobEducation = edu.ifEmpty { listOf(JobEducationItem()) },
        jobSkillsCsv = p.skillsCsv,
        jobLanguagesCsv = p.languagesCsv,
        jobCoverRecipient = p.coverLetterRecipient,
        jobCoverBody = p.coverLetterBody,
        jobTemplate = tpl,
      )
    }
  }

  fun executeJobApplicationPdf() {
    val st = _uiState.value
    if (st.jobFullName.isBlank()) {
      _uiState.update { it.copy(statusError = "Enter your full name before generating the CV.") }
      return
    }
    saveJobProfileToRoom()
    enqueueTask(ToolIds.JOB_APPLICATION_PDF, "Create PDF Job Application") { onProgress, _ ->
      val photoBytes = st.jobPhotoFile?.takeIf { it.isFile }?.readBytes()
      val data =
        JobApplicationData(
          fullName = st.jobFullName,
          headline = st.jobHeadline,
          email = st.jobEmail,
          phone = st.jobPhone,
          location = st.jobLocation,
          website = st.jobWebsite,
          photoBytes = photoBytes,
          summary = st.jobSummary,
          experience = st.jobExperience.filter { it.role.isNotBlank() || it.company.isNotBlank() },
          education = st.jobEducation.filter { it.degree.isNotBlank() || it.school.isNotBlank() },
          skills = st.jobSkillsCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
          languages = st.jobLanguagesCsv.split(",").map { it.trim() }.filter { it.isNotBlank() },
          coverLetterRecipient = st.jobCoverRecipient,
          coverLetterBody = st.jobCoverBody,
          template = st.jobTemplate,
        )
      val outFile = workspaceManager.createOutputFile("${st.jobFullName}_application", "pdf")
      jobApplicationPdfUseCase.generate(
        data = data,
        outputFile = outFile,
        pageSetup = st.pageSetup,
        context = context,
        onProgress = { frac, msg -> onProgress(ToolExecutionProgress(frac, msg)) },
      )
      ToolExecutionResult.Success(
        outputFiles = listOf(outFile),
        primaryMimeType = "application/pdf",
        summary = "Generated ${st.jobTemplate.label} CV & application PDF",
        afterSizeBytes = outFile.length(),
      )
    }
  }

  // ==================== 11. GENERATE QR CODE ====================

  fun updateQrState(
    input: QrPayloadInput = _uiState.value.qrInput,
    options: QrRenderOptions = _uiState.value.qrOptions,
    format: QrExportFormat = _uiState.value.qrExportFormat,
  ) {
    _uiState.update { it.copy(qrInput = input, qrOptions = options, qrExportFormat = format, statusError = null) }
  }

  fun setQrLogo(uri: Uri?) {
    if (uri == null) {
      _uiState.update { it.copy(qrLogoFile = null) }
      return
    }
    viewModelScope.launch {
      val file = withContext(Dispatchers.IO) { workspaceManager.copyUriToTempFile(uri, "qr_logo_", ".png") }
      scratchFiles.add(file)
      _uiState.update { it.copy(qrLogoFile = file) }
    }
  }

  fun executeQrExport() {
    val st = _uiState.value
    val payload = st.qrInput.buildEncodedPayload()
    if (payload.isBlank()) {
      _uiState.update { it.copy(statusError = "Enter QR content before exporting.") }
      return
    }
    enqueueTask(ToolIds.GENERATE_QR_CODE, "Generate QR Code") { onProgress, _ ->
      onProgress(ToolExecutionProgress(0.4f, "Encoding QR code…"))
      val logoBmp = st.qrLogoFile?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath) }
      try {
        val outFile = workspaceManager.createOutputFile("qr_${st.qrInput.type.name.lowercase()}", st.qrExportFormat.extension)
        qrCodeUseCase.export(payload, st.qrExportFormat, st.qrOptions, outFile, logoBmp)
        onProgress(ToolExecutionProgress(1f, "Done"))
        ToolExecutionResult.Success(
          outputFiles = listOf(outFile),
          primaryMimeType = st.qrExportFormat.mimeType,
          summary = "Exported ${st.qrInput.type.label} QR code (${st.qrExportFormat.label})",
          afterSizeBytes = outFile.length(),
        )
      } finally {
        if (logoBmp != null && !logoBmp.isRecycled) logoBmp.recycle()
      }
    }
  }

  // ==================== WORKMANAGER PIPELINE ====================

  private fun enqueueTask(
    toolId: String,
    toolTitle: String,
    block: suspend (onProgress: suspend (ToolExecutionProgress) -> Unit, isCancelled: () -> Boolean) -> ToolExecutionResult,
  ) {
    observeWorkJob?.cancel()
    activeJobId?.let { workCoordinator.clearJobResult(it) }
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
    _uiState.update { it.copy(currentStep = 2, workState = PdfWorkState.Running(0.05f, "Starting…"), statusError = null) }

    observeWorkJob =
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

  override fun onCleared() {
    super.onCleared()
    scratchFiles.forEach { f -> runCatching { if (f.exists()) f.delete() } }
    scratchFiles.clear()
  }
}
