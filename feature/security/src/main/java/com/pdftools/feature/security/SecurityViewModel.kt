package com.pdftools.feature.security

import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.preferences.UserPreferencesRepository
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfInspectionInfo
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.ToolExecutionProgress
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.DigitalSignPdfRequest
import com.pdftools.core.pdf.usecase.DigitalSignPdfUseCase
import com.pdftools.core.pdf.usecase.FlattenPdfRequest
import com.pdftools.core.pdf.usecase.FlattenPdfUseCase
import com.pdftools.core.pdf.usecase.GeneratedPasswordResult
import com.pdftools.core.pdf.usecase.PasswordGenerationConfig
import com.pdftools.core.pdf.usecase.PasswordGeneratorUseCase
import com.pdftools.core.pdf.usecase.PdfMetadataSnapshot
import com.pdftools.core.pdf.usecase.PdfPermissionsSpec
import com.pdftools.core.pdf.usecase.ProtectPdfRequest
import com.pdftools.core.pdf.usecase.ProtectPdfUseCase
import com.pdftools.core.pdf.usecase.RedactPdfRequest
import com.pdftools.core.pdf.usecase.RedactPdfUseCase
import com.pdftools.core.pdf.usecase.RedactionRect
import com.pdftools.core.pdf.usecase.RemoveMetadataRequest
import com.pdftools.core.pdf.usecase.RemoveMetadataUseCase
import com.pdftools.core.pdf.usecase.SavedSignatureStore
import com.pdftools.core.pdf.usecase.UnlockPdfRequest
import com.pdftools.core.pdf.usecase.UnlockPdfUseCase
import com.pdftools.core.pdf.usecase.VisualSignPdfRequest
import com.pdftools.core.pdf.usecase.VisualSignPdfUseCase
import com.pdftools.core.pdf.usecase.VisualSignaturePlacement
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

data class LoadedSecurityDoc(
  val uri: Uri,
  val tempFile: File,
  val renderableFile: File,
  val displayName: String,
  val sizeBytes: Long,
  val pageCount: Int,
  val isEncrypted: Boolean,
  val password: String? = null,
)

data class SecurityPasswordPrompt(
  val uri: Uri,
  val tempFile: File,
  val displayName: String,
  val errorMessage: String? = null,
)

data class SecurityUiState(
  val toolId: String = "",
  val currentStep: Int = 0,
  val selectedFiles: List<SelectedFileItem> = emptyList(),
  val loadedDoc: LoadedSecurityDoc? = null,
  val isLoadingFile: Boolean = false,
  val fileLoadError: String? = null,
  val pendingPassword: SecurityPasswordPrompt? = null,
  val workState: PdfWorkState = PdfWorkState.Idle,
  // Tool-specific state
  val unlockError: String? = null,
  val savedSignatures: List<File> = emptyList(),
  val metadataSnapshot: PdfMetadataSnapshot? = null,
  val redactionRects: List<RedactionRect> = emptyList(),
  val searchMatchStatus: String? = null,
  val generatedPassword: GeneratedPasswordResult? = null,
)

@HiltViewModel
class SecurityViewModel @Inject constructor(
  val pdfRepository: PdfRepository,
  val outputWriter: OutputWriter,
  private val workspaceManager: PdfWorkspaceManager,
  private val workCoordinator: PdfWorkCoordinator,
  private val preferencesRepository: UserPreferencesRepository,
  private val savedSignatureStore: SavedSignatureStore,
  private val protectPdfUseCase: ProtectPdfUseCase,
  private val unlockPdfUseCase: UnlockPdfUseCase,
  private val visualSignPdfUseCase: VisualSignPdfUseCase,
  private val digitalSignPdfUseCase: DigitalSignPdfUseCase,
  private val redactPdfUseCase: RedactPdfUseCase,
  private val removeMetadataUseCase: RemoveMetadataUseCase,
  private val flattenPdfUseCase: FlattenPdfUseCase,
  val passwordGeneratorUseCase: PasswordGeneratorUseCase,
) : ViewModel() {

  private val _uiState = MutableStateFlow(SecurityUiState())
  val uiState: StateFlow<SecurityUiState> = _uiState.asStateFlow()

  private var activeWorkId: UUID? = null
  private var activeJobId: String? = null
  private var observeJob: Job? = null
  private val tempScratchFiles = mutableListOf<File>()

  fun initializeForTool(toolId: String) {
    if (_uiState.value.toolId == toolId) return
    val initialGenerated =
      if (toolId == ToolIds.GENERATE_PASSWORD) {
        passwordGeneratorUseCase.generate(PasswordGenerationConfig())
      } else {
        null
      }
    _uiState.value =
      SecurityUiState(
        toolId = toolId,
        savedSignatures = savedSignatureStore.listSavedSignatures(),
        generatedPassword = initialGenerated,
      )

    if (toolId != ToolIds.GENERATE_PASSWORD) {
      val handoff = workCoordinator.pendingHandoffFile
      if (handoff != null && handoff.exists()) {
        workCoordinator.pendingHandoffFile = null
        loadLocalFile(handoff)
      }
    }
  }

  fun onFilesPicked(uris: List<Uri>) {
    val uri = uris.firstOrNull() ?: return
    val toolId = _uiState.value.toolId
    viewModelScope.launch {
      _uiState.update { it.copy(isLoadingFile = true, fileLoadError = null, unlockError = null) }
      val picked = workspaceManager.inspectUri(uri)
      try {
        val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "sec_", extension = ".pdf")
        tempScratchFiles.add(tempFile)
        val info = pdfRepository.inspectFile(tempFile, picked.displayName, password = null)
        setLoadedDoc(uri, info, tempFile, password = null)
      } catch (e: PdfPasswordRequiredException) {
        val tempFile = tempScratchFiles.lastOrNull() ?: return@launch
        if (toolId == ToolIds.UNLOCK_PDF) {
          // For Unlock PDF, keep the encrypted file directly and let the user enter password on Options step
          val doc =
            LoadedSecurityDoc(
              uri = uri,
              tempFile = tempFile,
              renderableFile = tempFile,
              displayName = picked.displayName,
              sizeBytes = tempFile.length(),
              pageCount = 0,
              isEncrypted = true,
            )
          val item = SelectedFileItem(uri, picked.displayName, tempFile.length())
          _uiState.update {
            it.copy(
              isLoadingFile = false,
              loadedDoc = doc,
              selectedFiles = listOf(item),
              currentStep = 1,
            )
          }
        } else {
          _uiState.update {
            it.copy(
              isLoadingFile = false,
              pendingPassword = SecurityPasswordPrompt(uri, tempFile, picked.displayName),
            )
          }
        }
      } catch (e: Exception) {
        _uiState.update {
          it.copy(isLoadingFile = false, fileLoadError = e.message ?: "Failed to open ${picked.displayName}")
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
      LoadedSecurityDoc(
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
    _uiState.update { it.copy(currentStep = 1, unlockError = null) }
    if (_uiState.value.toolId == ToolIds.REMOVE_PDF_METADATA) {
      viewModelScope.launch {
        val snap = runCatching { removeMetadataUseCase.inspectMetadata(doc.tempFile, doc.password) }.getOrNull()
        _uiState.update { it.copy(metadataSnapshot = snap) }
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

  // --- Saved Signatures ---

  fun saveSignatureForReuse(pngBytes: ByteArray) {
    savedSignatureStore.saveSignature(pngBytes)
    _uiState.update { it.copy(savedSignatures = savedSignatureStore.listSavedSignatures()) }
  }

  fun deleteSavedSignature(file: File) {
    savedSignatureStore.deleteSignature(file)
    _uiState.update { it.copy(savedSignatures = savedSignatureStore.listSavedSignatures()) }
  }

  // --- Redaction helpers ---

  fun addRedactionRect(rect: RedactionRect) {
    _uiState.update { it.copy(redactionRects = it.redactionRects + rect) }
  }

  fun removeRedactionAt(index: Int) {
    _uiState.update { state ->
      if (index !in state.redactionRects.indices) return@update state
      state.copy(redactionRects = state.redactionRects.toMutableList().apply { removeAt(index) })
    }
  }

  fun clearRedactions() {
    _uiState.update { it.copy(redactionRects = emptyList(), searchMatchStatus = null) }
  }

  fun searchAndMarkRedactions(query: String, isRegex: Boolean, ignoreCase: Boolean) {
    val doc = _uiState.value.loadedDoc ?: return
    viewModelScope.launch {
      runCatching {
        redactPdfUseCase.findTextMatches(doc.tempFile, query, isRegex, ignoreCase, doc.password)
      }.onSuccess { matches ->
        _uiState.update {
          it.copy(
            redactionRects = (it.redactionRects + matches).distinct(),
            searchMatchStatus = "Found and marked ${matches.size} match(es) across document.",
          )
        }
      }.onFailure { err ->
        _uiState.update { it.copy(searchMatchStatus = "Search error: ${err.message}") }
      }
    }
  }

  // --- Password Generator ---

  fun generatePassword(config: PasswordGenerationConfig) {
    val generated = passwordGeneratorUseCase.generate(config)
    _uiState.update { it.copy(generatedPassword = generated) }
    viewModelScope.launch {
      runCatching { preferencesRepository.recordToolUsage(ToolIds.GENERATE_PASSWORD) }
    }
  }

  // --- WorkManager runners ---

  private fun runWork(
    toolId: String,
    toolTitle: String,
    tempToCleanup: List<File> = emptyList(),
    onPasswordFailureStayOnOptions: Boolean = false,
    block: suspend (suspend (ToolExecutionProgress) -> Unit, () -> Boolean) -> ToolExecutionResult,
  ) {
    val (workId, jobId) =
      workCoordinator.enqueue(
        PdfWorkTask(
          toolId = toolId,
          toolTitle = toolTitle,
          tempFilesToCleanup = tempToCleanup,
          block = block,
        )
      )
    activeWorkId = workId
    activeJobId = jobId
    _uiState.update { it.copy(currentStep = 2, workState = PdfWorkState.Running(0f, "Queued..."), unlockError = null) }

    observeJob?.cancel()
    observeJob =
      viewModelScope.launch {
        workCoordinator.observeWork(workId, jobId).collect { workState ->
          if (onPasswordFailureStayOnOptions && workState is PdfWorkState.Failed && workState.error.isPasswordError) {
            _uiState.update {
              it.copy(
                currentStep = 1,
                workState = PdfWorkState.Idle,
                unlockError = workState.error.message,
              )
            }
          } else {
            val nextStep =
              when (workState) {
                is PdfWorkState.Running, PdfWorkState.Idle -> 2
                is PdfWorkState.Succeeded, is PdfWorkState.Failed, PdfWorkState.Cancelled -> 3
              }
            _uiState.update { it.copy(currentStep = nextStep, workState = workState) }
          }
        }
      }
  }

  fun runProtect(userPassword: String, ownerPassword: String, permissions: PdfPermissionsSpec) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_protected", "pdf")
    runWork(ToolIds.PROTECT_PDF, "Protect PDF") { onProgress, isCancelled ->
      val res =
        protectPdfUseCase.execute(
          ProtectPdfRequest(
            inputFile = doc.tempFile,
            existingPassword = doc.password,
            userPassword = userPassword,
            ownerPassword = ownerPassword,
            permissions = permissions,
            outputFile = outFile,
          ),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Protected with AES-256 encryption",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runUnlock(password: String) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_unlocked", "pdf")
    runWork(ToolIds.UNLOCK_PDF, "Unlock PDF", onPasswordFailureStayOnOptions = true) { onProgress, isCancelled ->
      val res =
        unlockPdfUseCase.execute(
          UnlockPdfRequest(doc.tempFile, password, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Decrypted and saved unprotected PDF",
        beforeSizeBytes = doc.sizeBytes,
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runVisualSign(signaturePng: ByteArray, placements: List<VisualSignaturePlacement>) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_signed", "pdf")
    runWork(ToolIds.SIGN_PDF, "Sign PDF") { onProgress, isCancelled ->
      val res =
        visualSignPdfUseCase.execute(
          VisualSignPdfRequest(doc.tempFile, doc.password, signaturePng, placements, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Applied visual signature to ${placements.size} page(s)",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runDigitalSign(
    pkcs12Uri: Uri,
    pkcs12Password: String,
    reason: String,
    location: String,
    visible: Boolean,
    pageIndex0: Int,
  ) {
    val doc = _uiState.value.loadedDoc ?: return
    viewModelScope.launch {
      val certTemp =
        runCatching { workspaceManager.copyUriToTempFile(pkcs12Uri, prefix = "cert_", extension = ".p12") }
          .getOrNull() ?: return@launch
      val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_digisigned", "pdf")
      runWork(ToolIds.SIGN_PDF, "Digital Sign PDF", tempToCleanup = listOf(certTemp)) { onProgress, isCancelled ->
        val res =
          digitalSignPdfUseCase.execute(
            DigitalSignPdfRequest(
              inputFile = doc.tempFile,
              pdfPassword = doc.password,
              pkcs12File = certTemp,
              pkcs12Password = pkcs12Password,
              reason = reason,
              location = location,
              visible = visible,
              visiblePageIndex0 = pageIndex0,
              outputFile = outFile,
            ),
            onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
            isCancelled = isCancelled,
          )
        ToolExecutionResult.Success(
          outputFiles = listOf(res),
          summary = "Signed with BouncyCastle PAdES PKCS#12 certificate",
          afterSizeBytes = res.length(),
        )
      }
    }
  }

  fun runRedact(scrubMetadata: Boolean) {
    val doc = _uiState.value.loadedDoc ?: return
    val rects = _uiState.value.redactionRects
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_redacted", "pdf")
    runWork(ToolIds.REDACT_PDF, "Redact PDF") { onProgress, isCancelled ->
      val res =
        redactPdfUseCase.execute(
          RedactPdfRequest(doc.tempFile, doc.password, rects, scrubMetadata, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res.outputFile),
        summary = "Permanently redacted ${res.redactedRegionsCount} region(s) across ${res.pagesAffected} page(s)",
        afterSizeBytes = res.outputFile.length(),
      )
    }
  }

  fun runRemoveMetadata(removeAll: Boolean, fieldsToRemove: Set<String>, removeXmp: Boolean) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_clean", "pdf")
    runWork(ToolIds.REMOVE_PDF_METADATA, "Remove PDF metadata") { onProgress, isCancelled ->
      val res =
        removeMetadataUseCase.execute(
          RemoveMetadataRequest(doc.tempFile, doc.password, removeAll, fieldsToRemove, removeXmp, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = if (removeAll) "Stripped all Info & XMP metadata" else "Removed ${fieldsToRemove.size} metadata field(s)",
        afterSizeBytes = res.length(),
      )
    }
  }

  fun runFlatten(flattenForms: Boolean, flattenAnnotations: Boolean) {
    val doc = _uiState.value.loadedDoc ?: return
    val outFile = workspaceManager.createOutputFile("${doc.displayName.removeSuffix(".pdf")}_flattened", "pdf")
    runWork(ToolIds.FLATTEN_PDF, "Flatten PDF") { onProgress, isCancelled ->
      val res =
        flattenPdfUseCase.execute(
          FlattenPdfRequest(doc.tempFile, doc.password, flattenForms, flattenAnnotations, outFile),
          onProgress = { f, msg -> onProgress(ToolExecutionProgress(f, msg)) },
          isCancelled = isCancelled,
        )
      ToolExecutionResult.Success(
        outputFiles = listOf(res),
        summary = "Flattened PDF content into static page streams",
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
