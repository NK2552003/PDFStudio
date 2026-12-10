package com.pdftools.feature.viewer

import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.local.ViewerReadingStateEntity
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.pdftools.core.ui.components.EmptyState
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SkeletonBox
import com.pdftools.core.ui.components.ToolIconBox
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.fileSharedBounds
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.PdfPaperWhite
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File

/**
 * Standalone entry screen for the "PDF Reader" tool (`ToolIds.PDF_READER`):
 * lets users open any PDF via SAF or resume any recent document with live thumbnails
 * and shared-element transitions directly into [FullPdfViewerScreen].
 */
@Composable
fun PdfReaderHomeScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenInViewer: (file: File, displayName: String, initialPage: Int?, sourceUri: String) -> Unit,
  viewModel: PdfViewerViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val recentStates by viewModel.recentReadingStates.collectAsStateWithLifecycle()

  val openDocLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        scope.launch {
          val copied =
            withContext(Dispatchers.IO) {
              runCatching {
                val meta = viewModel.workspaceManager.inspectUri(uri)
                val local = viewModel.workspaceManager.copyUriToTempFile(uri, prefix = "reader_", extension = ".pdf")
                Triple(local, meta.displayName, uri.toString())
              }.getOrNull()
            }
          if (copied != null) {
            onOpenInViewer(copied.first, copied.second, null, copied.third)
          }
        }
      }
    }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = "PDF Reader",
      subtitle = "Read, search, annotate & resume",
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
          toolTitle = "PDF Reader",
          isFavorite = isFavorite,
          onToggleFavorite = onToggleFavorite,
        )
      },
    ) { innerPadding, horizontalPadding ->
      LazyColumn(
        contentPadding =
          PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = innerPadding.calculateTopPadding() + AppSpacing.md,
            bottom = innerPadding.calculateBottomPadding() + AppSpacing.xxl,
          ),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
        modifier = Modifier.fillMaxSize().testTag("pdf_reader_home"),
      ) {
        item(key = "open_card") {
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
                imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                contentDescription = null,
                tint = accent.iconTint,
                modifier = Modifier.size(AppSpacing.glyphMd),
              )
              Text(
                text = "Open any PDF on your device with continuous, paged, spread, night, and sepia modes.",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              PrimaryButton(
                text = "Open PDF file",
                icon = Icons.Rounded.FolderOpen,
                categoryAccent = accent,
                onClick = { openDocLauncher.launch(arrayOf("application/pdf")) },
                modifier = Modifier.fillMaxWidth().testTag("reader_pick_pdf_button"),
              )
            }
          }
        }

        item(key = "recents_header") {
          SectionHeader(
            title = "Continue reading",
            accent = accent,
            count = recentStates.size,
          )
        }

        if (recentStates.isEmpty()) {
          item(key = "recents_empty") {
            EmptyState(
              headline = "No recent documents yet",
              body = "PDFs you read will appear here with thumbnails and saved reading positions.",
              icon = Icons.Rounded.PictureAsPdf,
            )
          }
        } else {
          items(recentStates, key = { it.fileKey }) { item ->
            RecentReadingCard(
              item = item,
              pageRenderer = viewModel.pageRenderer,
              onClick = {
                val f = File(item.localPath)
                if (f.exists()) {
                  onOpenInViewer(f, item.displayName, item.lastPage, item.uriString)
                } else {
                  openDocLauncher.launch(arrayOf("application/pdf"))
                }
              },
            )
          }
        }
      }
    }
  }
}

@Composable
private fun RecentReadingCard(
  item: ViewerReadingStateEntity,
  pageRenderer: PdfPageRenderer,
  onClick: () -> Unit,
) {
  val localFile = remember(item.localPath) { File(item.localPath) }
  var thumb by remember(item.localPath, item.lastPage) { mutableStateOf<Bitmap?>(null) }

  LaunchedEffect(item.localPath, item.lastPage) {
    if (localFile.exists()) {
      thumb = pageRenderer.renderPage(localFile, item.lastPage.coerceAtLeast(0), targetWidthPx = 140)
    }
  }

  Surface(
    shape = AppShapes.card,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier =
      Modifier
        .fillMaxWidth()
        .fileSharedBounds(item.localPath)
        .clip(AppShapes.card)
        .clickable(onClick = onClick)
        .testTag("recent_reading_card_${item.displayName}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(AppSpacing.md),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Surface(
        shape = AppShapes.badge,
        color = PdfPaperWhite,
        border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.width(AppSpacing.huge).aspectRatio(0.72f),
      ) {
        val bmp = thumb
        if (bmp != null && !bmp.isRecycled) {
          Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = item.displayName,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
          )
        } else {
          SkeletonBox(modifier = Modifier.fillMaxSize(), shape = AppShapes.badge)
        }
      }

      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Text(
          text = item.displayName,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        val total = item.pageCount.coerceAtLeast(1)
        Text(
          text = "Page ${item.lastPage + 1} of $total  •  ${(item.lastZoom * 100).toInt()}%",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }
  }
}
