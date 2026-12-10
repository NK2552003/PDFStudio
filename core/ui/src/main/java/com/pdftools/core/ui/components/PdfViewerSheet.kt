package com.pdftools.core.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.fileSharedBounds
import com.pdftools.core.ui.motion.rememberTunedFlingBehavior
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.PdfPaperWhite
import kotlinx.coroutines.launch
import java.io.File

import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Request payload to open any PDF in the full Phase 7 built-in PDF Viewer / Reader.
 */
data class PdfViewerOpenRequest(
  val file: File,
  val displayName: String = file.name,
  val initialPage: Int? = null,
  val initialSearchQuery: String? = null,
  val sourceUri: String = file.absolutePath,
)

/** Global launcher provided by [PdfToolsNavGraph] to open any PDF in [FullPdfViewerScreen]. */
val LocalOpenInPdfViewer = staticCompositionLocalOf<((PdfViewerOpenRequest) -> Unit)?> { null }

/** Global handoff provided by [PdfToolsNavGraph] to open another tool with an optional PDF file. */
val LocalOpenTool = staticCompositionLocalOf<((toolId: String, file: File?) -> Unit)?> { null }

enum class PdfViewerMode { CONTINUOUS, PAGED }

/**
 * Full-screen PDF Viewer / Reader overlay.
 * When [LocalOpenInPdfViewer] is provided (standard app runtime), delegates directly to the full
 * Phase 7 [FullPdfViewerScreen] so every "Open" button across Phases 2-6 launches the full reader.
 * Falls back to [PdfViewerSurface] inside standalone previews or isolated tests.
 */
@Composable
fun PdfViewerDialog(
  file: File,
  displayName: String,
  pdfRepository: PdfRepository,
  initialPage: Int = 0,
  onDismiss: () -> Unit,
) {
  val globalOpen = LocalOpenInPdfViewer.current
  if (globalOpen != null) {
    LaunchedEffect(file.absolutePath, initialPage) {
      globalOpen(
        PdfViewerOpenRequest(
          file = file,
          displayName = displayName,
          initialPage = initialPage,
          sourceUri = file.absolutePath,
        )
      )
      onDismiss()
    }
    return
  }

  Dialog(
    onDismissRequest = onDismiss,
    properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
  ) {
    PredictiveBackContainer(onBack = onDismiss) {
      PdfViewerSurface(
        file = file,
        displayName = displayName,
        pdfRepository = pdfRepository,
        initialPage = initialPage,
        onNavigateBack = onDismiss,
        modifier = Modifier.fileSharedBounds(file.absolutePath),
      )
    }
  }
}

@Composable
fun PdfViewerSurface(
  file: File,
  displayName: String,
  pdfRepository: PdfRepository,
  onNavigateBack: () -> Unit,
  modifier: Modifier = Modifier,
  initialPage: Int = 0,
) {
  val reduceMotion = LocalReduceMotion.current
  val isDark = LocalIsDarkTheme.current
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()

  var pageCount by remember(file.absolutePath) { mutableIntStateOf(0) }
  var isLoadingMeta by remember(file.absolutePath) { mutableStateOf(true) }
  var loadError by remember(file.absolutePath) { mutableStateOf<String?>(null) }
  var mode by remember { mutableStateOf(PdfViewerMode.PAGED) }
  var nightMode by remember { mutableStateOf(false) }
  var activePage by remember(file.absolutePath) { mutableIntStateOf(initialPage.coerceAtLeast(0)) }

  // Pinch-zoom with rubber-banded overscale limits
  val zoomAnim = remember { Animatable(1f) }
  var panOffset by remember { mutableStateOf(Offset.Zero) }

  // Smooth animated night-mode inversion factor (0f = paper, 1f = night invert)
  val nightBlend by animateFloatAsState(
    targetValue = if (nightMode) 1f else 0f,
    animationSpec = MotionSpec.heroSpec(reduceMotion),
    label = "viewerNightMode",
  )

  val colorFilter = remember(nightBlend) {
    if (nightBlend <= 0.01f) {
      null
    } else {
      val s = 1f - (2f * nightBlend)
      val o = 232f * nightBlend
      ColorFilter.colorMatrix(
        ColorMatrix(
          floatArrayOf(
            s, 0f, 0f, 0f, o,
            0f, s, 0f, 0f, o,
            0f, 0f, s, 0f, o,
            0f, 0f, 0f, 1f, 0f,
          )
        )
      )
    }
  }

  LaunchedEffect(file.absolutePath) {
    isLoadingMeta = true
    loadError = null
    runCatching {
      pdfRepository.inspectFile(file, displayName)
    }.onSuccess { meta ->
      pageCount = meta.pageCount.coerceAtLeast(1)
      activePage = initialPage.coerceIn(0, pageCount - 1)
      isLoadingMeta = false
    }.onFailure { err ->
      loadError = err.message ?: "Unable to render PDF."
      isLoadingMeta = false
    }
  }

  val pagerState = rememberPagerState(initialPage = activePage) { pageCount.coerceAtLeast(1) }
  val verticalListState = rememberLazyListState(initialFirstVisibleItemIndex = activePage)
  val thumbStripState = rememberLazyListState()
  val thumbSnapFling = rememberSnapFlingBehavior(lazyListState = thumbStripState)
  val continuousFling = rememberTunedFlingBehavior(lowFriction = false)

  // Pause thumbnail decode while flinging fast to sustain 60fps
  val isStripScrolling by remember { derivedStateOf { thumbStripState.isScrollInProgress } }

  LaunchedEffect(pagerState.currentPage, mode) {
    if (mode == PdfViewerMode.PAGED && pageCount > 0) {
      activePage = pagerState.currentPage
      thumbStripState.animateScrollToItem(activePage)
    }
  }

  LaunchedEffect(verticalListState.firstVisibleItemIndex, mode) {
    if (mode == PdfViewerMode.CONTINUOUS && pageCount > 0) {
      activePage = verticalListState.firstVisibleItemIndex
      thumbStripState.animateScrollToItem(activePage)
    }
  }

  Surface(
    color = MaterialTheme.colorScheme.background,
    modifier = modifier.fillMaxSize().testTag("pdf_viewer_surface"),
  ) {
    Column(modifier = Modifier.fillMaxSize()) {
      // Glass Top Bar
      Surface(
        color =
          MaterialTheme.colorScheme.surface.copy(
            alpha = if (isDark) GlassElevation.RAISED.darkGlassAlpha else GlassElevation.RAISED.lightGlassAlpha,
          ),
        border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Column(
          modifier = Modifier.statusBarsPadding().padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            IconButton(
              onClick = onNavigateBack,
              modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_back_button"),
            ) {
              Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close viewer")
            }
            Column(modifier = Modifier.weight(1f)) {
              Text(
                text = displayName,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              if (pageCount > 0) {
                RollingNumber(
                  text = "Page ${activePage + 1} / $pageCount",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            }
            if (zoomAnim.value > 1.02f) {
              IconButton(
                onClick = {
                  scope.launch {
                    zoomAnim.animateTo(1f, MotionSpec.springSnappy(reduceMotion))
                    panOffset = Offset.Zero
                  }
                },
                modifier = Modifier.size(AppSpacing.minTouchTarget),
              ) {
                Icon(Icons.Rounded.ZoomOutMap, contentDescription = "Reset zoom")
              }
            }
            IconButton(
              onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                nightMode = !nightMode
              },
              modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_night_mode_toggle"),
            ) {
              Icon(
                imageVector = if (nightMode) Icons.Rounded.LightMode else Icons.Rounded.DarkMode,
                contentDescription = if (nightMode) "Disable night mode" else "Enable night mode",
                tint = if (nightMode) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
              )
            }
          }

          SegmentedControl(
            options = PdfViewerMode.entries,
            selected = mode,
            onSelect = { next ->
              mode = next
              scope.launch {
                if (next == PdfViewerMode.PAGED) pagerState.scrollToPage(activePage)
                else verticalListState.scrollToItem(activePage)
              }
            },
            labelFor = { if (it == PdfViewerMode.PAGED) "Paged" else "Continuous" },
            testTagPrefix = "viewer_mode",
          )
        }
      }

      // Main Page Canvas
      Box(
        modifier =
          Modifier
            .weight(1f)
            .fillMaxWidth()
            .pointerInput(Unit) {
              detectTransformGestures { _, pan, zoom, _ ->
                scope.launch {
                  val rawNext = zoomAnim.value * zoom
                  val clamped =
                    when {
                      rawNext < 1f -> 1f + MotionSpec.rubberBandOffset(rawNext - 1f, 1f, reduceMotion) * 0.25f
                      rawNext > 4f -> 4f + MotionSpec.rubberBandOffset(rawNext - 4f, 4f, reduceMotion) * 0.25f
                      else -> rawNext
                    }
                  zoomAnim.snapTo(clamped.coerceIn(0.85f, 4.4f))
                  if (zoomAnim.value > 1.05f) {
                    panOffset += pan
                  } else {
                    panOffset = Offset.Zero
                  }
                }
              }
            },
        contentAlignment = Alignment.Center,
      ) {
        // Spring zoom back into [1f, 4f] after rubber-banded pinch
        LaunchedEffect(zoomAnim.isRunning, zoomAnim.value) {
          if (!zoomAnim.isRunning && (zoomAnim.value < 1f || zoomAnim.value > 4f)) {
            zoomAnim.animateTo(zoomAnim.value.coerceIn(1f, 4f), MotionSpec.springSnappy(reduceMotion))
          }
        }

        if (loadError != null) {
          ErrorState(
            headline = "Could not open document",
            cause = loadError.orEmpty(),
            retryLabel = "Close",
            onRetry = onNavigateBack,
            modifier = Modifier.padding(AppSpacing.screenHorizontalPhone),
          )
        } else {
          SkeletonCrossfade(
            isLoading = isLoadingMeta,
            skeleton = { ResultPreviewSkeleton(modifier = Modifier.padding(AppSpacing.xl)) },
          ) {
            AnimatedContent(
              targetState = mode,
              transitionSpec = {
                fadeIn(MotionSpec.enterSpec(reduceMotion)) togetherWith
                  fadeOut(MotionSpec.exitSpec(reduceMotion))
              },
              label = "viewerModeSwitch",
            ) { activeMode ->
              if (activeMode == PdfViewerMode.PAGED) {
                HorizontalPager(
                  state = pagerState,
                  pageSpacing = AppSpacing.md,
                  contentPadding = PaddingValues(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
                  modifier = Modifier.fillMaxSize().testTag("viewer_pager"),
                ) { pageIdx ->
                  ViewerPageCanvas(
                    file = file,
                    pageIndex = pageIdx,
                    pdfRepository = pdfRepository,
                    colorFilter = colorFilter,
                    zoom = zoomAnim.value,
                    pan = panOffset,
                  )
                }
              } else {
                LazyColumn(
                  state = verticalListState,
                  flingBehavior = continuousFling,
                  contentPadding = PaddingValues(AppSpacing.lg),
                  verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
                  modifier = Modifier.fillMaxSize().testTag("viewer_continuous_list"),
                ) {
                  items(count = pageCount, key = { "page_$it" }) { pageIdx ->
                    ViewerPageCanvas(
                      file = file,
                      pageIndex = pageIdx,
                      pdfRepository = pdfRepository,
                      colorFilter = colorFilter,
                      zoom = zoomAnim.value,
                      pan = panOffset,
                      modifier = Modifier.fillMaxWidth().aspectRatio(0.72f),
                    )
                  }
                }
              }
            }
          }
        }
      }

      // Fast Scroller + Snap-Fling Thumbnail Strip
      if (pageCount > 1) {
        Surface(
          color =
            MaterialTheme.colorScheme.surfaceContainerLow.copy(
              alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
            ),
          border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.navigationBarsPadding().padding(vertical = AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screenHorizontalPhone),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
            ) {
              Slider(
                value = activePage.toFloat(),
                onValueChange = { next ->
                  val idx = next.toInt().coerceIn(0, pageCount - 1)
                  if (idx != activePage) {
                    activePage = idx
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    scope.launch {
                      if (mode == PdfViewerMode.PAGED) pagerState.scrollToPage(idx)
                      else verticalListState.scrollToItem(idx)
                      thumbStripState.scrollToItem(idx)
                    }
                  }
                },
                valueRange = 0f..(pageCount - 1).toFloat(),
                modifier = Modifier.weight(1f),
              )
              RollingNumber(
                text = "${activePage + 1} / $pageCount",
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
              )
            }

            LazyRow(
              state = thumbStripState,
              flingBehavior = thumbSnapFling,
              contentPadding = PaddingValues(horizontal = AppSpacing.screenHorizontalPhone),
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
              modifier = Modifier.fillMaxWidth().testTag("viewer_thumbnail_strip"),
            ) {
              items(count = pageCount, key = { "strip_$it" }) { idx ->
                val isCurrent = idx == activePage
                var thumbBmp by remember(file.absolutePath, idx) { mutableStateOf<Bitmap?>(null) }
                LaunchedEffect(file.absolutePath, idx, isStripScrolling) {
                  if (!isStripScrolling && thumbBmp == null) {
                    thumbBmp = pdfRepository.renderPageThumbnail(file, idx, targetWidthPx = 120)
                  }
                }
                Surface(
                  shape = AppShapes.badge,
                  border =
                    BorderStroke(
                      if (isCurrent) AppSpacing.stroke else AppSpacing.hairline,
                      if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                    ),
                  color = PdfPaperWhite,
                  modifier =
                    Modifier
                      .width(AppSpacing.huge)
                      .height(AppSpacing.huge + AppSpacing.md)
                      .clip(AppShapes.badge)
                      .clickable {
                        activePage = idx
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        scope.launch {
                          if (mode == PdfViewerMode.PAGED) pagerState.animateScrollToPage(idx)
                          else verticalListState.animateScrollToItem(idx)
                        }
                      },
                ) {
                  val bmp = thumbBmp
                  if (bmp != null && !bmp.isRecycled) {
                    Image(
                      bitmap = bmp.asImageBitmap(),
                      contentDescription = "Page ${idx + 1}",
                      contentScale = ContentScale.Fit,
                      colorFilter = colorFilter,
                      modifier = Modifier.fillMaxSize(),
                    )
                  } else {
                    SkeletonBox(modifier = Modifier.fillMaxSize(), shape = AppShapes.badge)
                  }
                }
              }
            }
          }
        }
      }
    }
  }
}

@Composable
private fun ViewerPageCanvas(
  file: File,
  pageIndex: Int,
  pdfRepository: PdfRepository,
  colorFilter: ColorFilter?,
  zoom: Float,
  pan: Offset,
  modifier: Modifier = Modifier,
) {
  var bitmap by remember(file.absolutePath, pageIndex) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(file.absolutePath, pageIndex) {
    bitmap = pdfRepository.renderPageThumbnail(file, pageIndex, targetWidthPx = 960)
  }

  Surface(
    shape = AppShapes.card,
    color = PdfPaperWhite,
    shadowElevation = GlassElevation.RAISED.shadowDp,
    modifier =
      modifier
        .fillMaxSize()
        .graphicsLayer {
          scaleX = zoom
          scaleY = zoom
          translationX = pan.x
          translationY = pan.y
        },
  ) {
    val bmp = bitmap
    if (bmp != null && !bmp.isRecycled) {
      Image(
        bitmap = bmp.asImageBitmap(),
        contentDescription = "Document page ${pageIndex + 1}",
        contentScale = ContentScale.Fit,
        colorFilter = colorFilter,
        modifier = Modifier.fillMaxSize(),
      )
    } else {
      SkeletonBox(modifier = Modifier.fillMaxSize(), shape = AppShapes.card)
    }
  }
}
