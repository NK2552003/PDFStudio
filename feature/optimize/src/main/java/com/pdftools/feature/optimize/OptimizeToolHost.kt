package com.pdftools.feature.optimize

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PasswordDialog
import com.pdftools.core.ui.components.PdfToolExecutionScaffold
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import com.pdftools.feature.security.SecurityToolHost

@Composable
fun OptimizeToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  viewModel: OptimizeViewModel = hiltViewModel(),
) {
  // Reuse Phase 2's fully implemented Flatten PDF workflow directly
  if (tool.id == ToolIds.FLATTEN_PDF) {
    SecurityToolHost(
      tool = tool,
      isFavorite = isFavorite,
      serverBaseUrl = serverBaseUrl,
      onNavigateBack = onNavigateBack,
      onToggleFavorite = onToggleFavorite,
      onOpenSettings = onOpenSettings,
    )
    return
  }

  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)

  LaunchedEffect(tool.id) {
    viewModel.initializeForTool(tool.id)
  }

  state.pendingPassword?.let { prompt ->
    PasswordDialog(
      fileName = prompt.displayName,
      errorMessage = prompt.errorMessage,
      onDismiss = viewModel::dismissPasswordDialog,
      onConfirm = viewModel::submitPassword,
    )
  }

  PdfToolExecutionScaffold(
    tool = tool,
    isFavorite = isFavorite,
    currentStep = state.currentStep,
    selectedFiles = state.selectedFiles,
    workState = state.workState,
    pdfRepository = viewModel.pdfRepository,
    outputWriter = viewModel.outputWriter,
    onNavigateBack = onNavigateBack,
    onToggleFavorite = onToggleFavorite,
    onFilesPicked = viewModel::onFilesPicked,
    onRemoveFile = { viewModel.removeFile() },
    onMoveFile = { _, _ -> },
    onContinueToOptions = viewModel::continueToOptions,
    onCancelWork = viewModel::cancelActiveWork,
    onResetToOptions = viewModel::resetToOptions,
    onUseResultInAnotherTool = { file ->
      viewModel.handoffResultForNextTool(file)
      onNavigateBack()
    },
    pickExtraContent = {
      state.fileLoadError?.let { err ->
        GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.md)) {
          Text(text = err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
      }
    },
    optionsContent = {
      val doc = state.loadedDoc
      if (doc == null) {
        Text("Select a PDF file first.", style = MaterialTheme.typography.bodyMedium)
      } else {
        when (tool.id) {
          ToolIds.COMPRESS_PDF ->
            CompressPdfOptionsUi(doc = doc, accent = accent, viewModel = viewModel)
          ToolIds.PDF_TO_GRAYSCALE ->
            PdfToGrayscaleOptionsUi(doc = doc, accent = accent, viewModel = viewModel)
          ToolIds.INVERT_PDF_COLORS ->
            InvertColorsOptionsUi(doc = doc, accent = accent, viewModel = viewModel)
          ToolIds.WEB_OPTIMIZE_PDF ->
            WebOptimizeOptionsUi(doc = doc, accent = accent, viewModel = viewModel)
          ToolIds.PDF_OCR ->
            PdfOcrOptionsUi(doc = doc, state = state, accent = accent, viewModel = viewModel)
          ToolIds.REPAIR_PDF ->
            RepairPdfOptionsUi(doc = doc, accent = accent, viewModel = viewModel)
          ToolIds.RASTERIZE_PDF ->
            RasterizePdfOptionsUi(doc = doc, accent = accent, viewModel = viewModel)
          ToolIds.PDF_TO_PDFA ->
            PdfToPdfAOptionsUi(doc = doc, accent = accent, viewModel = viewModel)
          else ->
            Text("Unsupported optimize tool: ${tool.id}", style = MaterialTheme.typography.bodyMedium)
        }
      }
    },
  )
}
