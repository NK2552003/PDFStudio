package com.pdftools.feature.create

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
import com.pdftools.core.ui.components.PdfToolExecutionScaffold
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor

@Composable
fun CreateToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  viewModel: CreateViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)

  LaunchedEffect(tool.id) {
    viewModel.initializeForTool(tool.id)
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
    onRemoveFile = viewModel::removeSelectedFile,
    onMoveFile = viewModel::moveSelectedFile,
    onContinueToOptions = viewModel::continueToOptions,
    onCancelWork = viewModel::cancelActiveWork,
    onResetToOptions = viewModel::resetToOptions,
    onUseResultInAnotherTool = { file ->
      viewModel.handoffResultForNextTool(file)
      onNavigateBack()
    },
    pickExtraContent = {
      state.statusError?.let { err ->
        GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.md)) {
          Text(text = err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
      }
    },
    optionsContent = {
      when (tool.id) {
        ToolIds.CREATE_PDF ->
          CreatePdfHubUi(state = state, serverBaseUrl = serverBaseUrl, accent = accent, viewModel = viewModel)
        ToolIds.WRITE_PDF ->
          WritePdfUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.CAMERA_TO_PDF ->
          CameraToPdfUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.STRAIGHTEN_SCANS ->
          StraightenScansUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.WEBPAGE_TO_PDF ->
          WebpageToPdfUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.IMAGES_TO_PDF ->
          ImagesToPdfUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.PHOTO_COLLAGE ->
          PhotoCollageUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.CREATE_CARD ->
          CreateCardUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.CREATE_PDF_FORM ->
          CreatePdfFormUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.JOB_APPLICATION_PDF ->
          JobApplicationUi(state = state, accent = accent, viewModel = viewModel)
        ToolIds.GENERATE_QR_CODE ->
          GenerateQrCodeUi(state = state, accent = accent, viewModel = viewModel)
        else ->
          Text("Unsupported create tool: ${tool.id}", style = MaterialTheme.typography.bodyMedium)
      }
    },
  )
}
