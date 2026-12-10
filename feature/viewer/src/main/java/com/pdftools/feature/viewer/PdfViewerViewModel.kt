package com.pdftools.feature.viewer

import android.content.Context
import android.net.Uri
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.local.UserBookmarkEntity
import com.pdftools.core.data.local.ViewerReadingStateEntity
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.data.repository.ViewerDataRepository
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfCorruptedException
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.usecase.FillPdfFormUseCase
import com.pdftools.core.pdf.usecase.MultiPdfSearchOptions
import com.pdftools.core.pdf.usecase.PdfQueryMatcher
import com.pdftools.core.pdf.usecase.SearchQueryMode
import com.pdftools.core.pdf.usecase.ViewerInitialZoomMode
import com.pdftools.core.pdf.usecase.ViewerPageLayoutPref
import com.pdftools.core.pdf.usecase.ViewerPageModePref
import com.pdftools.core.pdf.usecase.ViewerPreferencesUseCase
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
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
import java.io.File
import java.text.Normalizer
import javax.inject.Inject

@HiltViewModel
class PdfViewerViewModel @Inject constructor(
  @ApplicationContext private val context: Context,
  val pageRenderer: PdfPageRenderer,
  val pdfRepository: PdfRepository,
  val outputWriter: OutputWriter,
  val workspaceManager: PdfWorkspaceManager,
  val viewerDataRepository: ViewerDataRepository,
  val viewerPreferencesUseCase: ViewerPreferencesUseCase,
  val fillPdfFormUseCase: FillPdfFormUseCase,
  val toolRegistry: ToolRegistry,
) : ViewModel() {

  private val _uiState = MutableStateFlow(PdfViewerUiState())
  val uiState: StateFlow<PdfViewerUiState> = _uiState.asStateFlow()

  val recentReadingStates: StateFlow<List<ViewerReadingStateEntity>> =
    viewerDataRepository.recentReadingStates.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5000),
      initialValue = emptyList(),
    )

  private var bookmarksJob: Job? = null
  private var pageMetadataJob: Job? = null
  private var prefetchJob: Job? = null
  private var searchJob: Job? = null

  init {
    viewModelScope.launch {
      viewerDataRepository.searchHistory.collect { list ->
        _uiState.update { it.copy(searchHistory = list.map { h -> h.query }) }
      }
    }
  }

  fun allPdfCapableTools(): List<ToolDefinition> =
    toolRegistry.getAllTools().filter { it.implemented && it.id != "pdf_reader" && it.id != "view_pdf" }

  fun openFile(
    file: File,
    displayName: String = file.name,
    initialPage: Int? = null,
    initialSearchQuery: String? = null,
    sourceUri: String = file.absolutePath,
    password: String? = null,
  ) {
    val fileKey = sourceUri.ifBlank { file.absolutePath }
    _uiState.update {
      it.copy(
        sourceFile = file,
        fileKey = fileKey,
        sourceUri = sourceUri,
        displayName = displayName,
        isLoading = true,
        requiresPassword = false,
        passwordError = null,
        malformedError = null,
        selectedWordIndices = emptySet(),
      )
    }

    bookmarksJob?.cancel()
    bookmarksJob = viewModelScope.launch {
      viewerDataRepository.observeBookmarks(fileKey).collect { list ->
        _uiState.update { it.copy(userBookmarks = list) }
      }
    }

    viewModelScope.launch {
      try {
        val summary = pageRenderer.inspectDocument(file, displayName, password)
        val renderable = pdfRepository.prepareRenderableFile(file, password)
        val pdfPrefs = runCatching { viewerPreferencesUseCase.readPreferences(file, password) }.getOrNull()
        val savedState = viewerDataRepository.getReadingState(fileKey)
        val forms = runCatching { fillPdfFormUseCase.inspectFormFields(file, password) }.getOrDefault(emptyList())

        // Respect PDF ViewerPreferences on first open, or restore last-read page/zoom from Room
        val resolvedTitle =
          if (pdfPrefs?.displayDocTitle == true && summary.title.isNotBlank()) summary.title else displayName
        val prefPage = ((pdfPrefs?.openToPage1Based ?: 1) - 1).coerceIn(0, (summary.pageCount - 1).coerceAtLeast(0))
        val startPage =
          when {
            initialPage != null && initialPage >= 0 -> initialPage.coerceIn(0, (summary.pageCount - 1).coerceAtLeast(0))
            savedState != null -> savedState.lastPage.coerceIn(0, (summary.pageCount - 1).coerceAtLeast(0))
            else -> prefPage
          }

        val startZoom =
          when {
            savedState != null -> savedState.lastZoom.coerceIn(1f, 4f)
            pdfPrefs?.initialZoomMode == ViewerInitialZoomMode.CUSTOM_PERCENT ->
              (pdfPrefs.initialZoomPercent / 100f).coerceIn(1f, 4f)
            else -> 1f
          }

        val prefLayout =
          when (pdfPrefs?.pageLayout) {
            ViewerPageLayoutPref.SINGLE_PAGE -> ViewerLayoutMode.PAGED_HORIZONTAL
            ViewerPageLayoutPref.TWO_UP_CONTINUOUS, ViewerPageLayoutPref.TWO_UP_PAGED -> ViewerLayoutMode.TWO_PAGE_SPREAD
            else -> ViewerLayoutMode.CONTINUOUS_VERTICAL
          }
        val startLayout =
          savedState?.layoutMode?.let { name -> ViewerLayoutMode.entries.firstOrNull { it.name == name } }
            ?: if (pdfPrefs?.initialZoomMode == ViewerInitialZoomMode.FIT_WIDTH) ViewerLayoutMode.READING_FIT_WIDTH else prefLayout
        val startNight =
          savedState?.nightMode?.let { name -> ViewerNightTheme.entries.firstOrNull { it.name == name } }
            ?: ViewerNightTheme.NORMAL

        _uiState.update {
          it.copy(
            sourceFile = file,
            renderableFile = renderable,
            displayName = resolvedTitle,
            isLoading = false,
            requiresPassword = false,
            passwordError = null,
            passwordUsed = password,
            malformedError = null,
            summary = summary,
            viewerPrefs = pdfPrefs,
            pageCount = summary.pageCount,
            currentPage = startPage,
            zoom = startZoom,
            layoutMode = startLayout,
            nightTheme = startNight,
            trimMargins = savedState?.trimMargins ?: false,
            formFields = forms,
            formDraftValues = forms.associate { f -> f.fullyQualifiedName to f.currentValue },
            openOutlineOnStart = pdfPrefs?.pageMode == ViewerPageModePref.OUTLINES,
            openThumbnailsOnStart = pdfPrefs?.pageMode == ViewerPageModePref.THUMBS,
          )
        }

        persistReadingState()
        loadPageDetails(startPage)
        prefetchAround(startPage)

        if (!initialSearchQuery.isNullOrBlank()) {
          _uiState.update { it.copy(isSearchOpen = true, searchQuery = initialSearchQuery) }
          runInDocSearch(initialSearchQuery)
        }
      } catch (e: PdfPasswordRequiredException) {
        _uiState.update { it.copy(isLoading = false, requiresPassword = true, passwordError = null) }
      } catch (e: PdfWrongPasswordException) {
        _uiState.update { it.copy(isLoading = false, requiresPassword = true, passwordError = e.message) }
      } catch (e: PdfCorruptedException) {
        _uiState.update { it.copy(isLoading = false, malformedError = e.message ?: "Malformed or damaged PDF.") }
      } catch (e: Exception) {
        _uiState.update { it.copy(isLoading = false, malformedError = e.message ?: "Unable to open PDF document.") }
      }
    }
  }

  fun submitPassword(password: String) {
    val st = _uiState.value
    val f = st.sourceFile ?: return
    openFile(f, st.displayName, st.currentPage, null, st.sourceUri, password)
  }

  fun onPageChanged(newPage: Int) {
    val count = _uiState.value.pageCount
    if (count <= 0) return
    val clamped = newPage.coerceIn(0, count - 1)
    if (clamped == _uiState.value.currentPage) return
    _uiState.update { it.copy(currentPage = clamped, selectedWordIndices = emptySet()) }
    persistReadingState()
    loadPageDetails(clamped)
    prefetchAround(clamped)
  }

  fun onZoomChanged(newZoom: Float) {
    val clamped = newZoom.coerceIn(1f, 5f)
    _uiState.update { it.copy(zoom = clamped) }
    persistReadingState()
  }

  fun setLayoutMode(mode: ViewerLayoutMode) {
    _uiState.update { it.copy(layoutMode = mode) }
    persistReadingState()
  }

  fun setNightTheme(theme: ViewerNightTheme) {
    _uiState.update { it.copy(nightTheme = theme) }
    persistReadingState()
  }

  fun setBrightnessOverride(value: Float) {
    _uiState.update { it.copy(brightnessOverride = value) }
  }

  fun setKeepScreenOn(enabled: Boolean) {
    _uiState.update { it.copy(keepScreenOn = enabled) }
  }

  fun setTrimMargins(enabled: Boolean) {
    _uiState.update { it.copy(trimMargins = enabled) }
    persistReadingState()
  }

  fun consumeStartPanelFlags() {
    _uiState.update { it.copy(openOutlineOnStart = false, openThumbnailsOnStart = false) }
  }

  private fun loadPageDetails(pageIdx: Int) {
    val st = _uiState.value
    val file = st.sourceFile ?: return
    pageMetadataJob?.cancel()
    pageMetadataJob = viewModelScope.launch {
      val layer = pageRenderer.extractPageTextLayer(file, pageIdx, st.passwordUsed, ocrFallback = false)
      val links = pageRenderer.extractPageLinks(file, pageIdx, st.passwordUsed)
      val annots = pageRenderer.extractPageAnnotations(file, pageIdx, st.passwordUsed)
      _uiState.update {
        it.copy(
          currentTextLayer = layer,
          currentLinks = links,
          currentAnnotations = annots,
        )
      }
    }
  }

  fun runOcrOnCurrentPage() {
    val st = _uiState.value
    val file = st.renderableFile ?: st.sourceFile ?: return
    _uiState.update { it.copy(isRunningOcrFallback = true) }
    viewModelScope.launch {
      val layer = pageRenderer.extractPageTextLayer(file, st.currentPage, st.passwordUsed, ocrFallback = true)
      _uiState.update {
        it.copy(
          isRunningOcrFallback = false,
          currentTextLayer = layer,
          toastMessage =
            if (layer.fullText.isNotBlank()) "OCR extracted ${layer.words.size} word(s) on page ${st.currentPage + 1}"
            else "No readable text detected via OCR on this page.",
        )
      }
    }
  }

  private fun prefetchAround(pageIdx: Int) {
    val st = _uiState.value
    val renderable = st.renderableFile ?: return
    val count = st.pageCount
    val trim = st.trimMargins
    prefetchJob?.cancel()
    prefetchJob = viewModelScope.launch(Dispatchers.IO) {
      val neighbors = listOf(pageIdx + 1, pageIdx - 1, pageIdx + 2).filter { it in 0 until count }
      for (n in neighbors) {
        pageRenderer.renderPage(renderable, n, targetWidthPx = 960, trimMargins = trim)
      }
    }
  }

  // ── Text Selection & Highlight Annotation ─────────────────────────────────────────────

  fun toggleWordSelection(wordIdx: Int) {
    _uiState.update { st ->
      val next =
        if (wordIdx in st.selectedWordIndices) st.selectedWordIndices - wordIdx
        else st.selectedWordIndices + wordIdx
      st.copy(selectedWordIndices = next)
    }
  }

  fun selectWordRange(startIdx: Int, endIdx: Int) {
    val lo = minOf(startIdx, endIdx).coerceAtLeast(0)
    val hi = maxOf(startIdx, endIdx)
    _uiState.update { it.copy(selectedWordIndices = (lo..hi).toSet()) }
  }

  fun clearWordSelection() {
    _uiState.update { it.copy(selectedWordIndices = emptySet()) }
  }

  fun highlightSelectedText(note: String = "") {
    val st = _uiState.value
    val file = st.sourceFile ?: return
    val rects = st.selectedRects
    if (rects.isEmpty()) return

    viewModelScope.launch {
      val outFile = workspaceManager.createOutputFile("${file.nameWithoutExtension}_highlighted", "pdf")
      runCatching {
        pageRenderer.addHighlightAnnotation(
          file = file,
          outputFile = outFile,
          pageIndex = st.currentPage,
          rects = rects,
          note = note.ifBlank { st.selectedText.take(120) },
          password = st.passwordUsed,
        )
      }.onSuccess { updated ->
        _uiState.update { it.copy(selectedWordIndices = emptySet(), toastMessage = "Highlight annotation added") }
        openFile(updated, st.displayName, initialPage = st.currentPage, sourceUri = st.sourceUri)
      }.onFailure { err ->
        showToast("Could not add highlight: ${err.message}")
      }
    }
  }

  // ── Inline AcroForm Filling (reuses Phase 3 FillPdfFormUseCase) ───────────────────────

  fun updateFormDraftValue(fieldName: String, value: String) {
    _uiState.update { st ->
      st.copy(formDraftValues = st.formDraftValues + (fieldName to value))
    }
  }

  fun saveFilledFormFields(flatten: Boolean = false) {
    val st = _uiState.value
    val file = st.sourceFile ?: return
    viewModelScope.launch {
      val outFile = workspaceManager.createOutputFile("${file.nameWithoutExtension}_filled", "pdf")
      val checkboxNames =
        st.formFields.filter { it.kind == com.pdftools.core.pdf.usecase.FormFieldKind.CHECKBOX }.map { it.fullyQualifiedName }.toSet()
      val checkboxValues =
        st.formDraftValues
          .filterKeys { it in checkboxNames }
          .mapValues { (_, v) -> v.equals("true", ignoreCase = true) || v.equals("Yes", ignoreCase = true) }
      val textValues = st.formDraftValues.filterKeys { it !in checkboxNames }
      runCatching {
        fillPdfFormUseCase.fillAndSave(
          inputFile = file,
          outputFile = outFile,
          textValues = textValues,
          checkboxValues = checkboxValues,
          freeTextPlacements = emptyList(),
          flattenAfterFill = flatten,
          password = st.passwordUsed,
        )
      }.onSuccess { saved ->
        showToast("Saved filled form to ${saved.name}")
        openFile(saved, st.displayName, initialPage = st.currentPage, sourceUri = st.sourceUri)
      }.onFailure { err ->
        showToast("Could not save form: ${err.message}")
      }
    }
  }

  // ── User Bookmarks (Room) ─────────────────────────────────────────────────────────────

  fun addBookmarkForCurrentPage(title: String, note: String) {
    val st = _uiState.value
    if (st.fileKey.isBlank()) return
    viewModelScope.launch {
      viewerDataRepository.addOrUpdateBookmark(
        UserBookmarkEntity(
          fileKey = st.fileKey,
          pageIndex = st.currentPage,
          title = title.ifBlank { "Page ${st.currentPage + 1}" },
          note = note.trim(),
        )
      )
      showToast("Bookmark saved for page ${st.currentPage + 1}")
    }
  }

  fun deleteBookmark(id: Long) {
    viewModelScope.launch { viewerDataRepository.deleteBookmark(id) }
  }

  // ── Incremental In-Document Search ────────────────────────────────────────────────────

  fun setSearchOpen(open: Boolean) {
    _uiState.update { it.copy(isSearchOpen = open) }
    if (!open) {
      searchJob?.cancel()
    }
  }

  fun updateSearchOptions(
    query: String = _uiState.value.searchQuery,
    caseSensitive: Boolean = _uiState.value.searchCaseSensitive,
    wholeWord: Boolean = _uiState.value.searchWholeWord,
  ) {
    _uiState.update {
      it.copy(
        searchQuery = query,
        searchCaseSensitive = caseSensitive,
        searchWholeWord = wholeWord,
      )
    }
    if (query.trim().length >= 2) {
      runInDocSearch(query, caseSensitive, wholeWord)
    } else {
      _uiState.update { it.copy(searchMatches = emptyList(), activeSearchMatchIdx = -1, isSearching = false) }
    }
  }

  fun runInDocSearch(
    query: String = _uiState.value.searchQuery,
    caseSensitive: Boolean = _uiState.value.searchCaseSensitive,
    wholeWord: Boolean = _uiState.value.searchWholeWord,
  ) {
    val st = _uiState.value
    val file = st.sourceFile ?: return
    val trimmed = query.trim()
    if (trimmed.isEmpty()) return

    searchJob?.cancel()
    searchJob = viewModelScope.launch {
      _uiState.update { it.copy(isSearching = true, searchMatches = emptyList(), activeSearchMatchIdx = -1) }
      viewerDataRepository.recordSearchQuery(trimmed)

      val options =
        MultiPdfSearchOptions(
          query = trimmed,
          mode = SearchQueryMode.EXACT_PHRASE,
          caseSensitive = caseSensitive,
          wholeWord = wholeWord,
        )

      val found = mutableListOf<InDocSearchMatch>()
      withContext(Dispatchers.IO) {
        runCatching {
          com.pdftools.core.pdf.usecase.PdfBoxLoader.load(file, st.passwordUsed).use { doc ->
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            for (p in 0 until doc.numberOfPages) {
              stripper.startPage = p + 1
              stripper.endPage = p + 1
              val text = Normalizer.normalize(runCatching { stripper.getText(doc) }.getOrDefault(""), Normalizer.Form.NFC)
              val hit = PdfQueryMatcher.matchPageText(text, options) ?: continue
              val (count, range) = hit
              val (snippet, _, _) = PdfQueryMatcher.buildSnippet(text, range, radiusChars = 42)
              found.add(InDocSearchMatch(pageIndex = p, occurrenceInPage = count, snippet = snippet))
              // Stream incremental results every few matches so UI updates live
              if (found.size <= 5 || found.size % 5 == 0) {
                val snap = found.toList()
                _uiState.update { cur ->
                  cur.copy(
                    searchMatches = snap,
                    activeSearchMatchIdx = if (cur.activeSearchMatchIdx < 0) 0 else cur.activeSearchMatchIdx,
                  )
                }
              }
            }
          }
        }
      }

      _uiState.update { cur ->
        cur.copy(
          isSearching = false,
          searchMatches = found,
          activeSearchMatchIdx = if (found.isNotEmpty()) 0 else -1,
        )
      }
      found.firstOrNull()?.let { onPageChanged(it.pageIndex) }
    }
  }

  fun jumpSearchMatch(delta: Int) {
    val matches = _uiState.value.searchMatches
    if (matches.isEmpty()) return
    val nextIdx = ((_uiState.value.activeSearchMatchIdx + delta) % matches.size + matches.size) % matches.size
    _uiState.update { it.copy(activeSearchMatchIdx = nextIdx) }
    onPageChanged(matches[nextIdx].pageIndex)
  }

  // ── File Actions: Save Copy, Rename, Delete ───────────────────────────────────────────

  fun saveCopyToUri(destUri: Uri) {
    val file = _uiState.value.sourceFile ?: return
    viewModelScope.launch {
      val res = outputWriter.saveToSafUri(file, destUri)
      showToast(if (res.isSuccess) "Saved copy of ${file.name}" else "Save failed: ${res.exceptionOrNull()?.message}")
    }
  }

  fun renameLocalFile(newName: String) {
    val st = _uiState.value
    val src = st.sourceFile ?: return
    val sanitized = newName.trim().removeSuffix(".pdf").replace(Regex("[^a-zA-Z0-9._ -]"), "_")
    if (sanitized.isBlank()) return
    val target = File(src.parentFile, "$sanitized.pdf")
    if (src.renameTo(target)) {
      _uiState.update {
        it.copy(
          sourceFile = target,
          renderableFile = if (it.renderableFile == src) target else it.renderableFile,
          displayName = target.name,
          toastMessage = "Renamed to ${target.name}",
        )
      }
      persistReadingState()
    } else {
      showToast("Unable to rename this file (read-only location)")
    }
  }

  fun deleteCurrentFile(onDeleted: () -> Unit) {
    val st = _uiState.value
    val src = st.sourceFile ?: return
    viewModelScope.launch {
      pageRenderer.evictDocument(src)
      viewerDataRepository.deleteReadingState(st.fileKey)
      runCatching { if (src.exists()) src.delete() }
      onDeleted()
    }
  }

  fun showToast(msg: String) {
    _uiState.update { it.copy(toastMessage = msg) }
  }

  fun clearToast() {
    _uiState.update { it.copy(toastMessage = null) }
  }

  private fun persistReadingState() {
    val st = _uiState.value
    val file = st.sourceFile ?: return
    if (st.fileKey.isBlank() || st.pageCount <= 0) return
    viewModelScope.launch {
      viewerDataRepository.saveReadingState(
        ViewerReadingStateEntity(
          fileKey = st.fileKey,
          displayName = st.displayName,
          uriString = st.sourceUri,
          localPath = file.absolutePath,
          pageCount = st.pageCount,
          lastPage = st.currentPage,
          lastZoom = st.zoom,
          layoutMode = st.layoutMode.name,
          nightMode = st.nightTheme.name,
          trimMargins = st.trimMargins,
          updatedAtMillis = System.currentTimeMillis(),
        )
      )
    }
  }
}
