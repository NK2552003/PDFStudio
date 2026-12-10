package com.pdftools.feature.viewcheck

import androidx.compose.runtime.Composable
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.components.LocalOpenInPdfViewer
import com.pdftools.core.ui.components.LocalOpenTool
import com.pdftools.core.ui.components.PdfViewerOpenRequest
import com.pdftools.core.ui.components.ToolWorkflowScaffold
import com.pdftools.feature.viewer.PdfReaderHomeScreen

/**
 * Routes every VIEW & CHECK tool (`VIEW_PDF`, `COMPARE_PDFS`, `SEARCH_IN_PDFS`,
 * `CHECK_PDFA`, `VERIFY_SIGNATURES`, `SET_VIEWER_PREFS`) plus `PDF_READER` to its
 * full on-device Phase 7 implementation.
 */
@Composable
fun ViewCheckToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val openInViewer = LocalOpenInPdfViewer.current
  val openTool = LocalOpenTool.current

  when (tool.id) {
    ToolIds.PDF_READER -> {
      PdfReaderHomeScreen(
        tool = tool,
        isFavorite = isFavorite,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
        onOpenInViewer = { file, name, page, uri ->
          openInViewer?.invoke(
            PdfViewerOpenRequest(
              file = file,
              displayName = name,
              initialPage = page,
              sourceUri = uri,
            )
          )
        },
      )
    }

    ToolIds.VIEW_PDF -> {
      ViewAsPdfScreen(
        tool = tool,
        isFavorite = isFavorite,
        serverBaseUrl = serverBaseUrl,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
        onOpenToolWithFile = { nextToolId, f -> openTool?.invoke(nextToolId, f) },
      )
    }

    ToolIds.COMPARE_PDFS -> {
      ComparePdfsScreen(
        tool = tool,
        isFavorite = isFavorite,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
      )
    }

    ToolIds.SEARCH_IN_PDFS -> {
      SearchInPdfsScreen(
        tool = tool,
        isFavorite = isFavorite,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
      )
    }

    ToolIds.CHECK_PDFA -> {
      CheckPdfAScreen(
        tool = tool,
        isFavorite = isFavorite,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
      )
    }

    ToolIds.VERIFY_SIGNATURES -> {
      VerifySignaturesScreen(
        tool = tool,
        isFavorite = isFavorite,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
      )
    }

    ToolIds.SET_VIEWER_PREFS -> {
      SetViewerPrefsScreen(
        tool = tool,
        isFavorite = isFavorite,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
      )
    }

    else -> {
      ToolWorkflowScaffold(
        tool = tool,
        isFavorite = isFavorite,
        serverBaseUrl = serverBaseUrl,
        onNavigateBack = onNavigateBack,
        onToggleFavorite = onToggleFavorite,
        onOpenSettings = onOpenSettings,
      )
    }
  }
}
