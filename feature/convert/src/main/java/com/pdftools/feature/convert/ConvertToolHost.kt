package com.pdftools.feature.convert

import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PasswordDialog
import com.pdftools.core.ui.components.PdfToolExecutionScaffold
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor

@Composable
fun ConvertToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  viewModel: ConvertViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val title = stringResource(ToolStrings.toolTitleRes(tool.id))

  LaunchedEffect(tool.id) {
    viewModel.initializeForTool(tool.id)
  }

  state.passwordDialogFileName?.let { lockedName ->
    PasswordDialog(
      fileName = lockedName,
      errorMessage = state.passwordError,
      onConfirm = viewModel::submitPassword,
      onDismiss = viewModel::dismissPasswordDialog,
    )
  }

  state.pendingServerConsentHost?.let { host ->
    ServerConsentDialog(
      serverHost = host,
      onConfirm = viewModel::confirmServerConsent,
      onDismiss = viewModel::dismissServerConsent,
    )
  }

  val firstIsPdf =
    state.items.firstOrNull()?.let {
      it.selected.displayName.endsWith(".pdf", true) || it.batchFile.mimeType.equals("application/pdf", true)
    } == true

  val isFromPdfFlow =
    tool.primaryCategory == ToolCategory.CONVERT_FROM_PDF ||
      (tool.id == ToolIds.PDF_CONVERTER_HUB && firstIsPdf)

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
    onRemoveFile = viewModel::removeFile,
    onMoveFile = viewModel::moveFile,
    onContinueToOptions = viewModel::continueToOptions,
    onCancelWork = viewModel::cancelActiveWork,
    onResetToOptions = viewModel::resetToOptions,
    onUseResultInAnotherTool = { file ->
      viewModel.handoffResultForNextTool(file)
      onNavigateBack()
    },
    pickExtraContent = {
      if (tool.engine == ConverterEngine.SERVER && serverBaseUrl.isBlank()) {
        ServerSetupRequiredCard(
          formatLabel = title,
          fidelityNote = state.fidelityNote,
          onOpenSettings = onOpenSettings,
          onHideToolFromHome = { viewModel.hideCurrentToolFromHome(onNavigateBack) },
        )
      }
      state.statusError?.let { err ->
        GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.md)) {
          Text(text = err, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
        }
      }
    },
    errorExtraContent = {
      if (serverBaseUrl.isNotBlank() && !state.lastRunUsedServerFallback) {
        TonalButton(
          text = stringResource(R.string.server_retry_button),
          icon = Icons.Rounded.CloudUpload,
          onClick = { viewModel.executeConversion(title, serverBaseUrl, forceServerFallback = true) },
          modifier = Modifier.testTag("retry_with_server_button"),
        )
      } else if (serverBaseUrl.isBlank()) {
        TonalButton(
          text = stringResource(R.string.server_setup_open_settings),
          icon = Icons.Rounded.Settings,
          onClick = onOpenSettings,
          modifier = Modifier.testTag("error_open_settings_button"),
        )
      }
    },
    optionsContent = {
      when {
        isFromPdfFlow ->
          ConvertFromPdfOptionsUi(
            state = state,
            toolId = tool.id,
            toolTitle = title,
            serverBaseUrl = serverBaseUrl,
            accent = accent,
            viewModel = viewModel,
          )
        tool.id == ToolIds.COMPRESS_IMAGES ->
          CompressImagesOptionsUi(
            state = state,
            toolTitle = title,
            serverBaseUrl = serverBaseUrl,
            accent = accent,
            viewModel = viewModel,
          )
        tool.id in setOf(
          ToolIds.HEIC_TO_JPG,
          ToolIds.HEIC_TO_PNG,
          ToolIds.WEBP_TO_JPG,
          ToolIds.WEBP_TO_PNG,
          ToolIds.SVG_TO_JPG,
          ToolIds.SVG_TO_PNG,
        ) ->
          ConvertImageFormatOptionsUi(
            state = state,
            toolId = tool.id,
            toolTitle = title,
            serverBaseUrl = serverBaseUrl,
            accent = accent,
            viewModel = viewModel,
          )
        else ->
          ConvertToPdfOptionsUi(
            state = state,
            toolId = tool.id,
            toolTitle = title,
            serverBaseUrl = serverBaseUrl,
            accent = accent,
            onOpenSettings = onOpenSettings,
            onHideToolFromHome = { viewModel.hideCurrentToolFromHome(onNavigateBack) },
            viewModel = viewModel,
          )
      }
    },
  )
}
