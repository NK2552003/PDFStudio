package com.pdftools.feature.viewcheck

import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Compare
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.usecase.DiffOpKind
import com.pdftools.core.pdf.usecase.PageComparisonResult
import com.pdftools.core.pdf.usecase.PageMatchStatus
import com.pdftools.core.pdf.usecase.VisualDiffBitmapResult
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.ErrorState
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SkeletonBox
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.ToolIconBox
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandAmberStar
import com.pdftools.core.ui.theme.BrandCoralDark
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.PdfPaperWhite
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.launch

private enum class CompareViewTab(val label: String) {
  TEXT_DIFF("Text diff"),
  VISUAL_DIFF("Visual diff"),
}

private enum class VisualCompareMode(val label: String) {
  SIDE_BY_SIDE("Side-by-side"),
  OVERLAY("Overlay"),
  SWIPE("Swipe reveal"),
}

/**
 * Tool 2: Compare PDFs (`ToolIds.COMPARE_PDFS`).
 * Compares Old vs New PDF via WorkManager with similarity-based page matching,
 * Unicode word-level diff with tap-to-jump change list, and visual pixel diff
 * (Side-by-side synced zoom/pan, Red/Green Overlay with blend slider, Swipe-reveal slider)
 * plus PDF & JSON report export.
 */
@Composable
fun ComparePdfsScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  viewModel: ViewCheckViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val scope = rememberCoroutineScope()
  val progress by viewModel.workProgress.collectAsStateWithLifecycle()
  val report by viewModel.compareReport.collectAsStateWithLifecycle()

  var oldPdf by remember { mutableStateOf<PickedLocalPdf?>(null) }
  var newPdf by remember { mutableStateOf<PickedLocalPdf?>(null) }
  var ignoreWhitespace by remember { mutableStateOf(true) }
  var ignoreCase by remember { mutableStateOf(false) }
  var visualTolerance by remember { mutableFloatStateOf(12f) }

  var activeTab by remember { mutableStateOf(CompareViewTab.TEXT_DIFF) }
  var visualMode by remember { mutableStateOf(VisualCompareMode.SIDE_BY_SIDE) }
  var selectedPairIdx by remember { mutableIntStateOf(0) }
  var overlayAlpha by remember { mutableFloatStateOf(0.75f) }
  var swipeSplit by remember { mutableFloatStateOf(0.5f) }
  var syncedZoom by remember { mutableFloatStateOf(1f) }
  var syncedPan by remember { mutableStateOf(Offset.Zero) }

  LaunchedEffect(Unit) {
    viewModel.consumePendingHandoffFile()?.let { oldPdf = it }
  }

  val pickOldLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        scope.launch { viewModel.copyPickedUri(uri, prefix = "cmp_old_").onSuccess { oldPdf = it } }
      }
    }
  val pickNewLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        scope.launch { viewModel.copyPickedUri(uri, prefix = "cmp_new_").onSuccess { newPdf = it } }
      }
    }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = "Compare PDFs",
      subtitle = "Word-level text & visual pixel diff",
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
          toolTitle = "Compare PDFs",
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
            .testTag("compare_pdfs_screen"),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        // ── Input Pickers & Options ──────────────────────────────────────────────────
        GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              TonalButton(
                text = oldPdf?.displayName?.take(18) ?: "Pick Old PDF",
                icon = Icons.Rounded.FolderOpen,
                onClick = { pickOldLauncher.launch(arrayOf("application/pdf")) },
                modifier = Modifier.weight(1f).testTag("compare_pick_old"),
              )
              TonalButton(
                text = newPdf?.displayName?.take(18) ?: "Pick New PDF",
                icon = Icons.Rounded.FolderOpen,
                onClick = { pickNewLauncher.launch(arrayOf("application/pdf")) },
                modifier = Modifier.weight(1f).testTag("compare_pick_new"),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Ignore whitespace", style = MaterialTheme.typography.bodyMedium)
              Switch(checked = ignoreWhitespace, onCheckedChange = { ignoreWhitespace = it })
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text("Ignore letter case", style = MaterialTheme.typography.bodyMedium)
              Switch(checked = ignoreCase, onCheckedChange = { ignoreCase = it })
            }

            Column {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("Visual pixel tolerance", style = MaterialTheme.typography.labelLarge)
                Text("${visualTolerance.toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
              }
              Slider(
                value = visualTolerance,
                onValueChange = { visualTolerance = it },
                valueRange = 0f..50f,
                modifier = Modifier.testTag("compare_tolerance_slider"),
              )
            }

            if (progress.isRunning) {
              LinearProgressIndicator(progress = { progress.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
              Text(progress.statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
              TonalButton(text = "Cancel", onClick = { viewModel.cancelActiveWork() }, modifier = Modifier.fillMaxWidth())
            } else {
              PrimaryButton(
                text = "Compare documents",
                icon = Icons.Rounded.Compare,
                categoryAccent = accent,
                enabled = oldPdf != null && newPdf != null,
                onClick = {
                  val o = oldPdf ?: return@PrimaryButton
                  val n = newPdf ?: return@PrimaryButton
                  selectedPairIdx = 0
                  viewModel.runComparePdfs(o, n, ignoreWhitespace, ignoreCase, visualTolerance.toInt())
                },
                modifier = Modifier.fillMaxWidth().testTag("compare_run_button"),
              )
            }
          }
        }

        progress.errorMessage?.let { err ->
          ErrorState(headline = "Comparison failed", cause = err, retryLabel = "Retry", onRetry = {
            val o = oldPdf
            val n = newPdf
            if (o != null && n != null) viewModel.runComparePdfs(o, n, ignoreWhitespace, ignoreCase, visualTolerance.toInt())
          })
        }

        val rep = report
        if (rep != null && oldPdf != null && newPdf != null) {
          // Summary Strip
          GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
              Text(
                text = "${rep.modifiedPages} modified • ${rep.addedPages} added • ${rep.removedPages} removed • ${rep.matchedPages} identical",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = "+${rep.totalAddedWords} added words, -${rep.totalRemovedWords} removed words",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TonalButton(
                  text = "Export PDF report",
                  icon = Icons.Rounded.PictureAsPdf,
                  onClick = {
                    viewModel.exportCompareReport(asJson = false) { f, mime ->
                      val share = viewModel.outputWriter.createShareIntent(f, mime)
                      runCatching { context.startActivity(Intent.createChooser(share, "Share Comparison Report")) }
                    }
                  },
                  modifier = Modifier.weight(1f),
                )
                TonalButton(
                  text = "Export JSON",
                  icon = Icons.Rounded.Description,
                  onClick = {
                    viewModel.exportCompareReport(asJson = true) { f, mime ->
                      val share = viewModel.outputWriter.createShareIntent(f, mime)
                      runCatching { context.startActivity(Intent.createChooser(share, "Share JSON Diff")) }
                    }
                  },
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }

          SegmentedControl(
            options = CompareViewTab.entries,
            selected = activeTab,
            onSelect = { activeTab = it },
            labelFor = { it.label },
            testTagPrefix = "compare_tab",
          )

          // Page pair selector chips (tap any change to jump)
          SectionHeader(title = "Aligned Pages (${rep.pages.size})", accent = accent)
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            rep.pages.chunked(3).forEachIndexed { rowIdx, chunk ->
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                chunk.forEachIndexed { colIdx, pair ->
                  val idx = rowIdx * 3 + colIdx
                  val label =
                    when (pair.status) {
                      PageMatchStatus.ADDED -> "+ New p.${(pair.newPageIndex ?: 0) + 1}"
                      PageMatchStatus.REMOVED -> "- Old p.${(pair.oldPageIndex ?: 0) + 1}"
                      PageMatchStatus.MODIFIED -> "Δ p.${(pair.oldPageIndex ?: 0) + 1}→${(pair.newPageIndex ?: 0) + 1}"
                      PageMatchStatus.MATCHED -> "= p.${(pair.oldPageIndex ?: 0) + 1}"
                    }
                  AppChip(
                    label = label,
                    selected = selectedPairIdx == idx,
                    onClick = { selectedPairIdx = idx },
                  )
                }
              }
            }
          }

          val activePair = rep.pages.getOrNull(selectedPairIdx.coerceIn(0, (rep.pages.size - 1).coerceAtLeast(0)))
          if (activePair != null) {
            if (activeTab == CompareViewTab.TEXT_DIFF) {
              TextDiffPageCard(pair = activePair)
            } else {
              VisualDiffPagePane(
                oldFile = oldPdf!!.file,
                newFile = newPdf!!.file,
                pair = activePair,
                visualMode = visualMode,
                onSelectMode = { visualMode = it },
                tolerance = visualTolerance.toInt(),
                overlayAlpha = overlayAlpha,
                onOverlayAlphaChange = { overlayAlpha = it },
                swipeSplit = swipeSplit,
                onSwipeSplitChange = { swipeSplit = it },
                zoom = syncedZoom,
                pan = syncedPan,
                onTransform = { z, p ->
                  syncedZoom = z
                  syncedPan = p
                },
                viewModel = viewModel,
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun TextDiffPageCard(pair: PageComparisonResult) {
  val statusTint =
    when (pair.status) {
      PageMatchStatus.MATCHED -> BrandEmerald
      PageMatchStatus.MODIFIED -> BrandAmberStar
      PageMatchStatus.ADDED -> BrandEmerald
      PageMatchStatus.REMOVED -> BrandCoralDark
    }

  GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(
          text = "Old p.${pair.oldPageIndex?.plus(1)?.toString() ?: "—"}  →  New p.${pair.newPageIndex?.plus(1)?.toString() ?: "—"}",
          style = MaterialTheme.typography.titleSmall,
        )
        Text(
          text = "${pair.status.name} (${(pair.textSimilarity * 100).toInt()}%)",
          style = MaterialTheme.typography.labelMedium,
          color = statusTint,
        )
      }
      Text(
        text = "+${pair.addedWords} added words  •  -${pair.removedWords} removed words  •  Visual delta ${"%.1f".format(pair.visualChangedPercent)}%",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      HorizontalDivider()
      if (pair.changedSegments.isEmpty()) {
        Text("No text differences on this page.", style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
      } else {
        pair.changedSegments.take(40).forEach { seg ->
          val styled =
            buildAnnotatedString {
              when (seg.kind) {
                DiffOpKind.ADDED -> {
                  withStyle(SpanStyle(color = BrandEmerald)) { append("+ ${seg.newText}") }
                }
                DiffOpKind.REMOVED -> {
                  withStyle(SpanStyle(color = BrandCoralDark, textDecoration = TextDecoration.LineThrough)) { append("- ${seg.oldText}") }
                }
                DiffOpKind.CHANGED -> {
                  withStyle(SpanStyle(color = BrandCoralDark, textDecoration = TextDecoration.LineThrough)) { append(seg.oldText) }
                  append("  →  ")
                  withStyle(SpanStyle(color = BrandEmerald)) { append(seg.newText) }
                }
                DiffOpKind.EQUAL -> append(seg.newText)
              }
            }
          Text(
            text = styled,
            style = MaterialTheme.typography.bodyMedium,
            modifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.xs),
          )
        }
      }
    }
  }
}

@Composable
private fun VisualDiffPagePane(
  oldFile: java.io.File,
  newFile: java.io.File,
  pair: PageComparisonResult,
  visualMode: VisualCompareMode,
  onSelectMode: (VisualCompareMode) -> Unit,
  tolerance: Int,
  overlayAlpha: Float,
  onOverlayAlphaChange: (Float) -> Unit,
  swipeSplit: Float,
  onSwipeSplitChange: (Float) -> Unit,
  zoom: Float,
  pan: Offset,
  onTransform: (Float, Offset) -> Unit,
  viewModel: ViewCheckViewModel,
) {
  var oldBmp by remember(oldFile.absolutePath, pair.oldPageIndex) { mutableStateOf<Bitmap?>(null) }
  var newBmp by remember(newFile.absolutePath, pair.newPageIndex) { mutableStateOf<Bitmap?>(null) }
  var diffResult by remember(oldFile.absolutePath, newFile.absolutePath, pair.oldPageIndex, pair.newPageIndex, tolerance) {
    mutableStateOf<VisualDiffBitmapResult?>(null)
  }

  LaunchedEffect(oldFile.absolutePath, newFile.absolutePath, pair.oldPageIndex, pair.newPageIndex, tolerance) {
    oldBmp = pair.oldPageIndex?.let { viewModel.pageRenderer.renderPage(oldFile, it, targetWidthPx = 640) }
    newBmp = pair.newPageIndex?.let { viewModel.pageRenderer.renderPage(newFile, it, targetWidthPx = 640) }
    diffResult =
      if (pair.oldPageIndex != null && pair.newPageIndex != null) {
        viewModel.comparePdfsUseCase.computeVisualDiffForPages(
          oldFile = oldFile,
          oldPageIndex = pair.oldPageIndex!!,
          newFile = newFile,
          newPageIndex = pair.newPageIndex!!,
          tolerance0To100 = tolerance,
          widthPx = 640,
        )
      } else {
        null
      }
  }

  Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
    SegmentedControl(
      options = VisualCompareMode.entries,
      selected = visualMode,
      onSelect = onSelectMode,
      labelFor = { it.label },
      testTagPrefix = "compare_vis_mode",
    )

    val transformModifier =
      Modifier
        .fillMaxWidth()
        .clipToBounds()
        .pointerInput(zoom, pan) {
          detectTransformGestures { _, panDelta, zoomDelta, _ ->
            val nextZoom = (zoom * zoomDelta).coerceIn(1f, 4f)
            val nextPan = if (nextZoom > 1.05f) pan + panDelta else Offset.Zero
            onTransform(nextZoom, nextPan)
          }
        }

    when (visualMode) {
      VisualCompareMode.SIDE_BY_SIDE -> {
        Row(modifier = transformModifier, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          DiffPageBitmapBox("Old", oldBmp, zoom, pan, modifier = Modifier.weight(1f).aspectRatio(0.72f))
          DiffPageBitmapBox("New", newBmp, zoom, pan, modifier = Modifier.weight(1f).aspectRatio(0.72f))
        }
      }

      VisualCompareMode.OVERLAY -> {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Overlay blend (Red = removed, Green = added)", style = MaterialTheme.typography.labelMedium)
            Text("${(overlayAlpha * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
          }
          Slider(value = overlayAlpha, onValueChange = onOverlayAlphaChange, valueRange = 0.1f..1f)

          Surface(
            shape = AppShapes.card,
            color = PdfPaperWhite,
            border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
            modifier = transformModifier.aspectRatio(0.72f),
          ) {
            Box(
              modifier =
                Modifier
                  .fillMaxSize()
                  .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                  },
            ) {
              val base = newBmp ?: oldBmp
              if (base != null && !base.isRecycled) {
                Image(bitmap = base.asImageBitmap(), contentDescription = "Base page", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
              }
              val ov = diffResult?.overlayBitmap
              if (ov != null && !ov.isRecycled) {
                Image(
                  bitmap = ov.asImageBitmap(),
                  contentDescription = "Visual pixel diff overlay",
                  contentScale = ContentScale.Fit,
                  alpha = overlayAlpha,
                  modifier = Modifier.fillMaxSize(),
                )
              }
            }
          }
        }
      }

      VisualCompareMode.SWIPE -> {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Swipe reveal (Old left / New right)", style = MaterialTheme.typography.labelMedium)
            Text("${(swipeSplit * 100).toInt()}%", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
          }
          Slider(value = swipeSplit, onValueChange = onSwipeSplitChange, valueRange = 0.05f..0.95f)

          Surface(
            shape = AppShapes.card,
            color = PdfPaperWhite,
            border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
            modifier = transformModifier.aspectRatio(0.72f),
          ) {
            Box(
              modifier =
                Modifier
                  .fillMaxSize()
                  .graphicsLayer {
                    scaleX = zoom
                    scaleY = zoom
                    translationX = pan.x
                    translationY = pan.y
                  },
            ) {
              val nb = newBmp
              if (nb != null && !nb.isRecycled) {
                Image(bitmap = nb.asImageBitmap(), contentDescription = "New page", contentScale = ContentScale.Fit, modifier = Modifier.fillMaxSize())
              }
              val ob = oldBmp
              if (ob != null && !ob.isRecycled) {
                Image(
                  bitmap = ob.asImageBitmap(),
                  contentDescription = "Old page reveal",
                  contentScale = ContentScale.Fit,
                  modifier =
                    Modifier
                      .fillMaxSize()
                      .drawWithContent {
                        clipRect(right = size.width * swipeSplit) {
                          this@drawWithContent.drawContent()
                        }
                      },
                )
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun DiffPageBitmapBox(
  label: String,
  bitmap: Bitmap?,
  zoom: Float,
  pan: Offset,
  modifier: Modifier = Modifier,
) {
  Surface(
    shape = AppShapes.card,
    color = PdfPaperWhite,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.clipToBounds(),
  ) {
    Box(modifier = Modifier.fillMaxSize()) {
      if (bitmap != null && !bitmap.isRecycled) {
        Image(
          bitmap = bitmap.asImageBitmap(),
          contentDescription = "$label page",
          contentScale = ContentScale.Fit,
          modifier =
            Modifier
              .fillMaxSize()
              .graphicsLayer {
                scaleX = zoom
                scaleY = zoom
                translationX = pan.x
                translationY = pan.y
              },
        )
      } else {
        SkeletonBox(modifier = Modifier.fillMaxSize(), shape = AppShapes.card)
      }
      Surface(
        color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
        shape = AppShapes.badge,
        modifier = Modifier.align(Alignment.TopStart).padding(AppSpacing.xs),
      ) {
        Text(label, style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = AppSpacing.xs))
      }
    }
  }
}
