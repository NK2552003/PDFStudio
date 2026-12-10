package com.pdftools.feature.security

import android.widget.Toast
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PasswordDialog
import com.pdftools.core.ui.components.PdfToolExecutionScaffold
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

@Composable
fun SecurityToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  viewModel: SecurityViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  LaunchedEffect(tool.id) {
    viewModel.initializeForTool(tool.id)
  }

  if (tool.id == ToolIds.GENERATE_PASSWORD) {
    GeneratePasswordScreen(
      tool = tool,
      isFavorite = isFavorite,
      generatedResult = uiState.generatedPassword,
      onNavigateBack = onNavigateBack,
      onToggleFavorite = onToggleFavorite,
      onGenerate = viewModel::generatePassword,
    )
    return
  }

  uiState.pendingPassword?.let { prompt ->
    PasswordDialog(
      fileName = prompt.displayName,
      errorMessage = prompt.errorMessage,
      onConfirm = viewModel::submitPassword,
      onDismiss = viewModel::dismissPasswordDialog,
    )
  }

  PdfToolExecutionScaffold(
    tool = tool,
    isFavorite = isFavorite,
    currentStep = uiState.currentStep,
    selectedFiles = uiState.selectedFiles,
    workState = uiState.workState,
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
      Toast.makeText(context, "Output staged — open any PDF tool from Home.", Toast.LENGTH_LONG).show()
      onNavigateBack()
    },
    pickExtraContent = {
      if (uiState.isLoadingFile) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }
      uiState.fileLoadError?.let { err ->
        GlassCard(
          elevation = GlassElevation.FLAT,
          borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
          contentPadding = PaddingValues(AppSpacing.md),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text(
            text = err,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }
    },
  ) {
    val doc = uiState.loadedDoc ?: return@PdfToolExecutionScaffold
    when (tool.id) {
      ToolIds.PROTECT_PDF -> ProtectPdfOptionsUi(doc, viewModel)
      ToolIds.UNLOCK_PDF -> UnlockPdfOptionsUi(doc, uiState.unlockError, viewModel)
      ToolIds.SIGN_PDF -> SignPdfOptionsUi(doc, uiState.savedSignatures, viewModel)
      ToolIds.REDACT_PDF -> RedactPdfOptionsUi(doc, uiState, viewModel)
      ToolIds.REMOVE_PDF_METADATA -> RemoveMetadataOptionsUi(uiState.metadataSnapshot, viewModel)
      ToolIds.FLATTEN_PDF -> FlattenPdfOptionsUi(doc, viewModel)
      else -> ProtectPdfOptionsUi(doc, viewModel)
    }
  }
}
