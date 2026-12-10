package com.pdftools.feature.edit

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

@Composable
fun EditToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  viewModel: EditViewModel = hiltViewModel(),
) {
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
    showStepHeader = tool.id != ToolIds.PDF_INFO,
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
          ToolIds.EDIT_PDF ->
            EditPdfOptionsUi(
              doc = doc,
              state = state,
              accent = accent,
              pdfRepository = viewModel.pdfRepository,
              outputWriter = viewModel.outputWriter,
              viewModel = viewModel,
            )
          ToolIds.ANNOTATE_PDF ->
            AnnotatePdfOptionsUi(
              doc = doc,
              state = state,
              accent = accent,
              pdfRepository = viewModel.pdfRepository,
              viewModel = viewModel,
            )
          ToolIds.FILL_PDF ->
            FillPdfFormOptionsUi(
              doc = doc,
              state = state,
              accent = accent,
              pdfRepository = viewModel.pdfRepository,
              viewModel = viewModel,
            )
          ToolIds.MAKE_PDF_FILLABLE ->
            MakePdfFillableOptionsUi(
              doc = doc,
              state = state,
              accent = accent,
              pdfRepository = viewModel.pdfRepository,
              viewModel = viewModel,
            )
          ToolIds.ADD_WATERMARK ->
            AddWatermarkOptionsUi(
              doc = doc,
              state = state,
              accent = accent,
              viewModel = viewModel,
            )
          ToolIds.ADD_PAGE_NUMBERS ->
            AddPageNumbersOptionsUi(
              doc = doc,
              accent = accent,
              viewModel = viewModel,
            )
          ToolIds.ADD_HEADER_FOOTER ->
            AddHeaderFooterOptionsUi(
              doc = doc,
              accent = accent,
              viewModel = viewModel,
            )
          ToolIds.PDF_OVERLAY ->
            PdfOverlayOptionsUi(
              doc = doc,
              state = state,
              accent = accent,
              viewModel = viewModel,
            )
          ToolIds.CROP_PDF ->
            CropPdfOptionsUi(
              doc = doc,
              accent = accent,
              pdfRepository = viewModel.pdfRepository,
              viewModel = viewModel,
            )
          ToolIds.CHANGE_PAGE_SIZE ->
            ChangePageSizeOptionsUi(
              doc = doc,
              accent = accent,
              viewModel = viewModel,
            )
          ToolIds.CHANGE_PDF_INFO ->
            ChangePdfInfoOptionsUi(
              state = state,
              accent = accent,
              viewModel = viewModel,
            )
          ToolIds.PDF_INFO ->
            PdfInfoOptionsUi(
              state = state,
              accent = accent,
            )
          else ->
            Text("Unsupported edit tool: ${tool.id}", style = MaterialTheme.typography.bodyMedium)
        }
      }
    },
  )
}
