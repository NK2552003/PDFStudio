package com.pdftools.feature.viewcheck

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.ui.components.ErrorState
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.ToolIconBox
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import com.pdftools.feature.viewer.FullPdfViewerScreen
import kotlinx.coroutines.launch
import java.io.File

/**
 * Tool 1: View as PDF (`ToolIds.VIEW_PDF`).
 * Accepts any file format supported by Phase 4 converters (Office, OpenDocument, images,
 * text, RTF, Markdown, HTML, EPUB, EML, or PDF), converts it to a cached PDF with live progress,
 * opens directly in [FullPdfViewerScreen], and offers "Save as PDF".
 */
@Composable
fun ViewAsPdfScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenToolWithFile: (toolId: String, file: File) -> Unit = { _, _ -> },
  viewModel: ViewCheckViewModel = hiltViewModel(),
) {
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val progress by viewModel.workProgress.collectAsStateWithLifecycle()
  val convertedPdf by viewModel.viewAsPdfResult.collectAsStateWithLifecycle()
  val scope = rememberCoroutineScope()
  var viewerOpen by remember { mutableStateOf(false) }

  val savePdfLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { destUri: Uri? ->
      val ready = convertedPdf ?: return@rememberLauncherForActivityResult
      if (destUri != null) {
        scope.launch {
          val res = viewModel.outputWriter.saveToSafUri(ready.file, destUri)
          viewModel.showToast(if (res.isSuccess) "Saved ${ready.displayName}" else "Save failed")
        }
      }
    }

  val pickAnyFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        viewModel.convertAnyFileForViewing(uri, serverBaseUrl)
      }
    }

  // Automatically open in full viewer once conversion succeeds
  LaunchedEffect(convertedPdf) {
    if (convertedPdf != null) {
      viewerOpen = true
    }
  }

  val readyPdf = convertedPdf
  if (viewerOpen && readyPdf != null) {
    FullPdfViewerScreen(
      file = readyPdf.file,
      displayName = readyPdf.displayName,
      sourceUri = readyPdf.uriString,
      onNavigateBack = { viewerOpen = false },
      onOpenToolWithFile = onOpenToolWithFile,
      extraTopAction = {
        IconButton(
          onClick = { savePdfLauncher.launch(readyPdf.displayName) },
          modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("view_as_pdf_save_button"),
        ) {
          Icon(Icons.Rounded.Download, contentDescription = "Save as PDF", tint = MaterialTheme.colorScheme.primary)
        }
      },
    )
    return
  }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = "View as PDF",
      subtitle = "Convert any supported document & open in viewer",
      leadingGlyph = {
        ToolIconBox(
          tool = tool,
          accentCategory = tool.primaryCategory,
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
        )
      },
      onNavigateBack = onNavigateBack,
      actions = {
        FavoriteStarButton(
          toolTitle = "View as PDF",
          isFavorite = isFavorite,
          onToggleFavorite = onToggleFavorite,
        )
      },
    ) { innerPadding, horizontalPadding ->
      Column(
        modifier =
          Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
              start = horizontalPadding,
              end = horizontalPadding,
              top = innerPadding.calculateTopPadding() + AppSpacing.md,
              bottom = innerPadding.calculateBottomPadding() + AppSpacing.xxl,
            )
            .testTag("view_as_pdf_screen"),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
      ) {
        GlassCard(
          elevation = GlassElevation.RAISED,
          contentPadding = PaddingValues(AppSpacing.xl),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
          ) {
            Icon(
              imageVector = Icons.Rounded.Visibility,
              contentDescription = null,
              tint = accent.iconTint,
              modifier = Modifier.size(AppSpacing.glyphMd),
            )
            Text(
              text = "Pick any PDF, Word, Excel, PowerPoint, OpenDocument, image, Markdown, text, RTF, EPUB, or email file. It is converted on-device, cached, and opened right away.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (progress.isRunning) {
              LinearProgressIndicator(
                progress = { progress.fraction.coerceIn(0f, 1f) },
                modifier = Modifier.fillMaxWidth(),
              )
              Text(
                text = progress.statusMessage.ifBlank { "Converting…" },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.primary,
              )
              TonalButton(
                text = "Cancel",
                onClick = { viewModel.cancelActiveWork() },
                modifier = Modifier.fillMaxWidth(),
              )
            } else {
              PrimaryButton(
                text = "Pick file to view as PDF",
                icon = Icons.Rounded.FolderOpen,
                categoryAccent = accent,
                onClick = { pickAnyFileLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth().testTag("view_as_pdf_pick_button"),
              )
            }
          }
        }

        progress.errorMessage?.let { err ->
          ErrorState(
            headline = "Could not open file as PDF",
            cause = err,
            retryLabel = "Pick another file",
            onRetry = { pickAnyFileLauncher.launch(arrayOf("*/*")) },
          )
        }

        if (readyPdf != null && !progress.isRunning) {
          GlassCard(
            elevation = GlassElevation.FLAT,
            contentPadding = PaddingValues(AppSpacing.lg),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              Text("Cached PDF ready", style = MaterialTheme.typography.titleSmall)
              Text(readyPdf.displayName, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Spacer(modifier = Modifier.height(AppSpacing.xs))
              PrimaryButton(
                text = "Open in PDF Viewer",
                icon = Icons.Rounded.Visibility,
                categoryAccent = accent,
                onClick = { viewerOpen = true },
                modifier = Modifier.fillMaxWidth(),
              )
              TonalButton(
                text = "Save as PDF",
                icon = Icons.Rounded.Download,
                onClick = { savePdfLauncher.launch(readyPdf.displayName) },
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }
        }
      }
    }
  }
}
