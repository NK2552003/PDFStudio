package com.pdftools.feature.extras

import androidx.compose.runtime.Composable
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.components.LocalOpenInPdfViewer
import com.pdftools.core.ui.components.PdfViewerOpenRequest
import com.pdftools.core.ui.components.ToolWorkflowScaffold
import com.pdftools.feature.viewer.PdfReaderHomeScreen

@Composable
fun ExtrasToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
) {
  val openInViewer = LocalOpenInPdfViewer.current

  if (tool.id == ToolIds.PDF_READER) {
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
    return
  }

  ToolWorkflowScaffold(
    tool = tool,
    isFavorite = isFavorite,
    serverBaseUrl = serverBaseUrl,
    onNavigateBack = onNavigateBack,
    onToggleFavorite = onToggleFavorite,
    onOpenSettings = onOpenSettings,
  )
}
