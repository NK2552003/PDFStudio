package com.pdftools.feature.viewer

import com.pdftools.core.data.local.UserBookmarkEntity
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.usecase.PdfFormFieldModel
import com.pdftools.core.pdf.usecase.PdfViewerPreferencesConfig
import com.pdftools.core.pdf.viewer.PdfDocumentSummary
import com.pdftools.core.pdf.viewer.PdfPageAnnotation
import com.pdftools.core.pdf.viewer.PdfPageLink
import com.pdftools.core.pdf.viewer.PdfPageTextLayer
import java.io.File

enum class ViewerLayoutMode(val label: String) {
  CONTINUOUS_VERTICAL("Continuous"),
  PAGED_HORIZONTAL("Paged (H)"),
  PAGED_VERTICAL("Paged (V)"),
  TWO_PAGE_SPREAD("Two-page"),
  READING_FIT_WIDTH("Reading"),
}

enum class ViewerNightTheme(val label: String) {
  NORMAL("Day"),
  SEPIA("Sepia"),
  INVERTED("Night"),
}

data class InDocSearchMatch(
  val pageIndex: Int,
  val occurrenceInPage: Int,
  val snippet: String,
  val rects: List<NormalizedRect> = emptyList(),
)

data class PdfViewerUiState(
  val sourceFile: File? = null,
  val renderableFile: File? = null,
  val fileKey: String = "",
  val sourceUri: String = "",
  val displayName: String = "",
  val isLoading: Boolean = true,
  val requiresPassword: Boolean = false,
  val passwordError: String? = null,
  val passwordUsed: String? = null,
  val malformedError: String? = null,
  val summary: PdfDocumentSummary? = null,
  val viewerPrefs: PdfViewerPreferencesConfig? = null,
  val pageCount: Int = 0,
  val currentPage: Int = 0,
  val zoom: Float = 1f,
  val layoutMode: ViewerLayoutMode = ViewerLayoutMode.CONTINUOUS_VERTICAL,
  val nightTheme: ViewerNightTheme = ViewerNightTheme.NORMAL,
  val brightnessOverride: Float = -1f, // -1f = system default, 0.1f..1f = manual
  val keepScreenOn: Boolean = false,
  val trimMargins: Boolean = false,
  val currentTextLayer: PdfPageTextLayer? = null,
  val isRunningOcrFallback: Boolean = false,
  val selectedWordIndices: Set<Int> = emptySet(),
  val currentLinks: List<PdfPageLink> = emptyList(),
  val currentAnnotations: List<PdfPageAnnotation> = emptyList(),
  val formFields: List<PdfFormFieldModel> = emptyList(),
  val formDraftValues: Map<String, String> = emptyMap(),
  val userBookmarks: List<UserBookmarkEntity> = emptyList(),
  val searchHistory: List<String> = emptyList(),
  val isSearchOpen: Boolean = false,
  val searchQuery: String = "",
  val searchCaseSensitive: Boolean = false,
  val searchWholeWord: Boolean = false,
  val isSearching: Boolean = false,
  val searchMatches: List<InDocSearchMatch> = emptyList(),
  val activeSearchMatchIdx: Int = -1,
  val openOutlineOnStart: Boolean = false,
  val openThumbnailsOnStart: Boolean = false,
  val toastMessage: String? = null,
) {
  val selectedText: String
    get() {
      val words = currentTextLayer?.words.orEmpty()
      if (selectedWordIndices.isEmpty() || words.isEmpty()) return ""
      return selectedWordIndices.sorted().mapNotNull { words.getOrNull(it)?.text }.joinToString(" ")
    }

  val selectedRects: List<NormalizedRect>
    get() {
      val words = currentTextLayer?.words.orEmpty()
      return selectedWordIndices.sorted().mapNotNull { words.getOrNull(it)?.rect }
    }
}
