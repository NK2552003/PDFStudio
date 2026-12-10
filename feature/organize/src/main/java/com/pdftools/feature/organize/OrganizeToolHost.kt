package com.pdftools.feature.organize

import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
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
fun OrganizeToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  viewModel: OrganizeViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current

  LaunchedEffect(tool.id) {
    viewModel.initializeForTool(tool.id)
  }

  uiState.pendingPassword?.let { req ->
    PasswordDialog(
      fileName = req.displayName,
      errorMessage = req.errorMessage,
      onConfirm = { pwd -> viewModel.submitPassword(pwd, allowMulti = tool.allowMultiFile) },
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
    onFilesPicked = { uris -> viewModel.onFilesPicked(uris, allowMulti = tool.allowMultiFile) },
    onRemoveFile = viewModel::removeFile,
    onMoveFile = viewModel::moveFile,
    onContinueToOptions = viewModel::continueToOptions,
    onCancelWork = viewModel::cancelActiveWork,
    onResetToOptions = viewModel::resetToOptions,
    onUseResultInAnotherTool = { file ->
      viewModel.handoffResultForNextTool(file)
      Toast.makeText(context, "Output staged — select any tool from Home to continue.", Toast.LENGTH_LONG).show()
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
    val docs = uiState.loadedDocs
    if (docs.isEmpty()) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Pick a PDF file to continue.", style = MaterialTheme.typography.bodyMedium)
      }
      return@PdfToolExecutionScaffold
    }

    when (tool.id) {
      ToolIds.MERGE_PDF -> MergeOptionsUi(docs, viewModel)
      ToolIds.ASSEMBLE_PDF -> AssembleOptionsUi(docs, viewModel)
      ToolIds.SPLIT_PDF -> SplitOptionsUi(docs.first(), viewModel)
      ToolIds.REARRANGE_PAGES -> RearrangeOptionsUi(docs.first(), viewModel)
      ToolIds.REMOVE_PAGES -> RemovePagesOptionsUi(docs.first(), viewModel)
      ToolIds.EXTRACT_PAGES -> ExtractPagesOptionsUi(docs.first(), viewModel)
      ToolIds.ROTATE_PAGES -> RotatePagesOptionsUi(docs.first(), viewModel)
      ToolIds.PAGES_PER_SHEET -> PagesPerSheetOptionsUi(docs.first(), viewModel)
      ToolIds.PRINT_PDF -> PrintPdfOptionsUi(docs.first())
      ToolIds.CREATE_BOOKLET -> BookletOptionsUi(docs.first(), viewModel)
      ToolIds.PRINT_POSTER -> PosterOptionsUi(docs.first(), viewModel)
      ToolIds.HALVE_PAGES -> HalvePagesOptionsUi(docs.first(), viewModel)
      ToolIds.BOOKMARK_PDF -> BookmarkEditorOptionsUi(docs.first(), uiState.bookmarks, viewModel)
      ToolIds.EXTRACT_PDF_IMAGES -> ExtractImagesOptionsUi(uiState.embeddedImages, uiState.isLoadingFile, viewModel)
      ToolIds.COPY_FROM_PDF -> CopyFromPdfOptionsUi(docs.first(), uiState, viewModel)
      else -> MergeOptionsUi(docs, viewModel)
    }
  }
}
