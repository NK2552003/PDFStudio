package com.pdftools.feature.viewer

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.graphics.Bitmap
import android.net.Uri
import android.view.WindowManager
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.foundation.pager.VerticalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.List
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfFilePrintDocumentAdapter
import com.pdftools.core.pdf.viewer.PdfLinkKind
import com.pdftools.core.pdf.viewer.PdfPageAnnotation
import com.pdftools.core.pdf.viewer.PdfPageLink
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.pdftools.core.pdf.viewer.PdfPageTextLayer
import com.pdftools.core.ui.components.ErrorState
import com.pdftools.core.ui.components.PasswordDialog
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ResultPreviewSkeleton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.SkeletonBox
import com.pdftools.core.ui.components.SkeletonCrossfade
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.fileSharedBounds
import com.pdftools.core.ui.motion.rememberTunedFlingBehavior
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandAmberStar
import com.pdftools.core.ui.theme.BrandBlueDark
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.PdfHighlightSwatches
import com.pdftools.core.ui.theme.PdfPaperWhite
import kotlinx.coroutines.launch
import java.io.File

/**
 * Full-featured on-device PDF Viewer / Reader used by:
 * - "PDF Reader" tool ([PdfReaderHomeScreen])
 * - "View as PDF" tool ([ViewAsPdfScreen])
 * - Every "Open" result action across Phases 2-6
 * - Android ACTION_VIEW / ACTION_SEND PDF intents
 */
@Composable
fun FullPdfViewerScreen(
  file: File,
  displayName: String = file.name,
  initialPage: Int? = null,
  initialSearchQuery: String? = null,
  sourceUri: String = file.absolutePath,
  onNavigateBack: () -> Unit,
  onOpenToolWithFile: (toolId: String, file: File) -> Unit = { _, _ -> },
  extraTopAction: (@Composable () -> Unit)? = null,
  viewModel: PdfViewerViewModel = hiltViewModel(),
) {
  val state by viewModel.uiState.collectAsStateWithLifecycle()
  val context = LocalContext.current
  val reduceMotion = LocalReduceMotion.current
  val isDark = LocalIsDarkTheme.current
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }

  // Sheet / dialog states
  var showOutlineSheet by remember { mutableStateOf(false) }
  var showDisplaySheet by remember { mutableStateOf(false) }
  var showGridSheet by remember { mutableStateOf(false) }
  var showActionsSheet by remember { mutableStateOf(false) }
  var showToolPickerSheet by remember { mutableStateOf(false) }
  var showFormSheet by remember { mutableStateOf(false) }
  var showGoToPageDialog by remember { mutableStateOf(false) }
  var showInfoDialog by remember { mutableStateOf(false) }
  var showRenameDialog by remember { mutableStateOf(false) }
  var showDeleteConfirm by remember { mutableStateOf(false) }
  var pendingExternalLink by remember { mutableStateOf<PdfPageLink?>(null) }
  var activeAnnotation by remember { mutableStateOf<PdfPageAnnotation?>(null) }

  // Open document on file change
  LaunchedEffect(file.absolutePath, initialPage, initialSearchQuery) {
    viewModel.openFile(
      file = file,
      displayName = displayName,
      initialPage = initialPage,
      initialSearchQuery = initialSearchQuery,
      sourceUri = sourceUri,
    )
  }

  // Respect PDF ViewerPreferences PageMode (/UseOutlines or /UseThumbs) on initial open
  LaunchedEffect(state.openOutlineOnStart, state.openThumbnailsOnStart) {
    if (state.openOutlineOnStart) {
      showOutlineSheet = true
      viewModel.consumeStartPanelFlags()
    } else if (state.openThumbnailsOnStart) {
      showGridSheet = true
      viewModel.consumeStartPanelFlags()
    }
  }

  // Toast messages
  LaunchedEffect(state.toastMessage) {
    val msg = state.toastMessage
    if (!msg.isNullOrBlank()) {
      snackbarHostState.showSnackbar(msg)
      viewModel.clearToast()
    }
  }

  // Window brightness & Keep Screen On
  val activity = remember(context) { context.findActivity() }
  DisposableEffect(activity, state.keepScreenOn, state.brightnessOverride) {
    val window = activity?.window
    val originalBrightness = window?.attributes?.screenBrightness ?: WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
    if (window != null) {
      if (state.keepScreenOn) {
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      } else {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
      }
      if (state.brightnessOverride >= 0.05f) {
        val lp = window.attributes
        lp.screenBrightness = state.brightnessOverride.coerceIn(0.05f, 1f)
        window.attributes = lp
      }
    }
    onDispose {
      if (window != null) {
        window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val lp = window.attributes
        lp.screenBrightness = originalBrightness
        window.attributes = lp
      }
    }
  }

  // Save copy launcher (SAF)
  val saveCopyLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
      if (uri != null) viewModel.saveCopyToUri(uri)
    }

  // Smooth animated color filter for Day / Sepia / Night
  val sepiaBlend by animateFloatAsState(
    targetValue = if (state.nightTheme == ViewerNightTheme.SEPIA) 1f else 0f,
    animationSpec = MotionSpec.heroSpec(reduceMotion),
    label = "viewerSepiaBlend",
  )
  val invertBlend by animateFloatAsState(
    targetValue = if (state.nightTheme == ViewerNightTheme.INVERTED) 1f else 0f,
    animationSpec = MotionSpec.heroSpec(reduceMotion),
    label = "viewerInvertBlend",
  )
  val pageColorFilter = remember(sepiaBlend, invertBlend) {
    buildViewerColorFilter(sepiaBlend = sepiaBlend, invertBlend = invertBlend)
  }

  // Pinch-zoom & pan state with rubber-banded limits
  val zoomAnim = remember { Animatable(state.zoom.coerceIn(1f, 5f)) }
  var panOffset by remember { mutableStateOf(Offset.Zero) }

  LaunchedEffect(state.zoom) {
    if (!zoomAnim.isRunning && kotlin.math.abs(zoomAnim.value - state.zoom) > 0.05f) {
      zoomAnim.snapTo(state.zoom.coerceIn(1f, 5f))
    }
  }

  LaunchedEffect(zoomAnim.isRunning, zoomAnim.value) {
    if (!zoomAnim.isRunning && (zoomAnim.value < 1f || zoomAnim.value > 5f)) {
      val clamped = zoomAnim.value.coerceIn(1f, 5f)
      zoomAnim.animateTo(clamped, MotionSpec.springSnappy(reduceMotion))
      viewModel.onZoomChanged(clamped)
    }
  }

  // Pagers and scroll controllers
  val safePageCount = state.pageCount.coerceAtLeast(1)
  val horizPagerState = rememberPagerState(initialPage = state.currentPage.coerceIn(0, safePageCount - 1)) { safePageCount }
  val vertPagerState = rememberPagerState(initialPage = state.currentPage.coerceIn(0, safePageCount - 1)) { safePageCount }
  val continuousListState = rememberLazyListState(initialFirstVisibleItemIndex = state.currentPage.coerceIn(0, safePageCount - 1))
  val spreadCount = ((safePageCount + 1) / 2).coerceAtLeast(1)
  val spreadPagerState = rememberPagerState(initialPage = (state.currentPage / 2).coerceIn(0, spreadCount - 1)) { spreadCount }
  val thumbStripState = rememberLazyListState()
  val thumbSnapFling = rememberSnapFlingBehavior(lazyListState = thumbStripState)
  val continuousFling = rememberTunedFlingBehavior(lowFriction = false)

  val isStripScrolling by remember { derivedStateOf { thumbStripState.isScrollInProgress } }
  val isMainListScrolling by remember { derivedStateOf { continuousListState.isScrollInProgress } }

  // Sync user scroll -> ViewModel
  LaunchedEffect(horizPagerState.currentPage, state.layoutMode, state.pageCount) {
    if (state.layoutMode == ViewerLayoutMode.PAGED_HORIZONTAL && state.pageCount > 0) {
      viewModel.onPageChanged(horizPagerState.currentPage)
    }
  }
  LaunchedEffect(vertPagerState.currentPage, state.layoutMode, state.pageCount) {
    if (state.layoutMode == ViewerLayoutMode.PAGED_VERTICAL && state.pageCount > 0) {
      viewModel.onPageChanged(vertPagerState.currentPage)
    }
  }
  LaunchedEffect(continuousListState.firstVisibleItemIndex, state.layoutMode, state.pageCount) {
    if ((state.layoutMode == ViewerLayoutMode.CONTINUOUS_VERTICAL || state.layoutMode == ViewerLayoutMode.READING_FIT_WIDTH) && state.pageCount > 0) {
      viewModel.onPageChanged(continuousListState.firstVisibleItemIndex)
    }
  }
  LaunchedEffect(spreadPagerState.currentPage, state.layoutMode, state.pageCount) {
    if (state.layoutMode == ViewerLayoutMode.TWO_PAGE_SPREAD && state.pageCount > 0) {
      viewModel.onPageChanged((spreadPagerState.currentPage * 2).coerceIn(0, state.pageCount - 1))
    }
  }

  // Sync programmatic page jump (outline, search, go-to-page, bookmarks, thumbnails) -> active pager/list
  fun jumpToPage(target: Int) {
    if (state.pageCount <= 0) return
    val clamped = target.coerceIn(0, state.pageCount - 1)
    viewModel.onPageChanged(clamped)
    scope.launch {
      when (state.layoutMode) {
        ViewerLayoutMode.PAGED_HORIZONTAL -> horizPagerState.scrollToPage(clamped)
        ViewerLayoutMode.PAGED_VERTICAL -> vertPagerState.scrollToPage(clamped)
        ViewerLayoutMode.TWO_PAGE_SPREAD -> spreadPagerState.scrollToPage((clamped / 2).coerceIn(0, spreadCount - 1))
        ViewerLayoutMode.CONTINUOUS_VERTICAL,
        ViewerLayoutMode.READING_FIT_WIDTH -> continuousListState.scrollToItem(clamped)
      }
      thumbStripState.animateScrollToItem(clamped)
    }
  }

  LaunchedEffect(state.currentPage, state.pageCount) {
    if (state.pageCount > 0) {
      thumbStripState.animateScrollToItem(state.currentPage.coerceIn(0, state.pageCount - 1))
    }
  }

  BackHandler {
    when {
      state.selectedWordIndices.isNotEmpty() -> viewModel.clearWordSelection()
      state.isSearchOpen -> viewModel.setSearchOpen(false)
      else -> onNavigateBack()
    }
  }

  PredictiveBackContainer(onBack = onNavigateBack) {
    Surface(
      color = MaterialTheme.colorScheme.background,
      modifier = Modifier.fillMaxSize().fileSharedBounds(file.absolutePath).testTag("full_pdf_viewer_screen"),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        Column(modifier = Modifier.fillMaxSize()) {
          // ── Glass Top Toolbar ────────────────────────────────────────────────────────
          Surface(
            color =
              MaterialTheme.colorScheme.surface.copy(
                alpha = if (isDark) GlassElevation.RAISED.darkGlassAlpha else GlassElevation.RAISED.lightGlassAlpha,
              ),
            border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Column(modifier = Modifier.statusBarsPadding()) {
              Row(
                modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                IconButton(
                  onClick = onNavigateBack,
                  modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_back_button"),
                ) {
                  Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Close viewer")
                }

                Column(
                  modifier =
                    Modifier
                      .weight(1f)
                      .clip(AppShapes.chip)
                      .clickable(enabled = state.pageCount > 0) { showGoToPageDialog = true }
                      .padding(horizontal = AppSpacing.xs, vertical = AppSpacing.xs),
                ) {
                  Text(
                    text = state.displayName,
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  if (state.pageCount > 0) {
                    RollingNumber(
                      text = "Page ${state.currentPage + 1} / ${state.pageCount}",
                      style = MaterialTheme.typography.labelSmall,
                      color = MaterialTheme.colorScheme.primary,
                    )
                  }
                }

                extraTopAction?.invoke()

                if (state.formFields.isNotEmpty()) {
                  IconButton(
                    onClick = { showFormSheet = true },
                    modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_forms_button"),
                  ) {
                    Icon(Icons.Rounded.EditNote, contentDescription = "Fill inline form fields", tint = MaterialTheme.colorScheme.primary)
                  }
                }

                if (zoomAnim.value > 1.05f) {
                  IconButton(
                    onClick = {
                      scope.launch {
                        zoomAnim.animateTo(1f, MotionSpec.springSnappy(reduceMotion))
                        panOffset = Offset.Zero
                        viewModel.onZoomChanged(1f)
                      }
                    },
                    modifier = Modifier.size(AppSpacing.minTouchTarget),
                  ) {
                    Icon(Icons.Rounded.ZoomOutMap, contentDescription = "Reset zoom")
                  }
                }

                IconButton(
                  onClick = { viewModel.setSearchOpen(!state.isSearchOpen) },
                  modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_search_toggle"),
                ) {
                  Icon(Icons.Rounded.Search, contentDescription = "Search in document")
                }

                IconButton(
                  onClick = { showOutlineSheet = true },
                  modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_outline_button"),
                ) {
                  Icon(Icons.AutoMirrored.Rounded.List, contentDescription = "Outline and bookmarks")
                }

                IconButton(
                  onClick = { showGridSheet = true },
                  modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_grid_button"),
                ) {
                  Icon(Icons.Rounded.GridView, contentDescription = "Page grid overview")
                }

                IconButton(
                  onClick = { showDisplaySheet = true },
                  modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_display_button"),
                ) {
                  Icon(Icons.Rounded.Tune, contentDescription = "Display and reading settings")
                }

                IconButton(
                  onClick = { showActionsSheet = true },
                  modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("viewer_more_actions"),
                ) {
                  Icon(Icons.Rounded.MoreVert, contentDescription = "More document actions")
                }
              }

              // Reading progress indicator bar
              if (state.pageCount > 1) {
                LinearProgressIndicator(
                  progress = { (state.currentPage + 1f) / state.pageCount.toFloat() },
                  modifier = Modifier.fillMaxWidth().height(AppSpacing.stroke),
                )
              }
            }
          }

          // ── In-Document Search Bar ───────────────────────────────────────────────────
          AnimatedVisibility(visible = state.isSearchOpen) {
            InDocSearchBar(
              state = state,
              onQueryChange = { q -> viewModel.updateSearchOptions(query = q) },
              onToggleCase = { viewModel.updateSearchOptions(caseSensitive = !state.searchCaseSensitive) },
              onToggleWholeWord = { viewModel.updateSearchOptions(wholeWord = !state.searchWholeWord) },
              onPrev = {
                viewModel.jumpSearchMatch(-1)
                val active = viewModel.uiState.value.searchMatches.getOrNull(viewModel.uiState.value.activeSearchMatchIdx)
                if (active != null) jumpToPage(active.pageIndex)
              },
              onNext = {
                viewModel.jumpSearchMatch(1)
                val active = viewModel.uiState.value.searchMatches.getOrNull(viewModel.uiState.value.activeSearchMatchIdx)
                if (active != null) jumpToPage(active.pageIndex)
              },
              onPickHistory = { q -> viewModel.updateSearchOptions(query = q) },
              onClose = { viewModel.setSearchOpen(false) },
            )
          }

          // ── Text Selection Floating Action Bar ───────────────────────────────────────
          AnimatedVisibility(visible = state.selectedText.isNotBlank()) {
            TextSelectionActionBar(
              selectedText = state.selectedText,
              onCopy = {
                val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                cm?.setPrimaryClip(ClipData.newPlainText("PDF Text", state.selectedText))
                viewModel.showToast("Copied text to clipboard")
                viewModel.clearWordSelection()
              },
              onShare = {
                val share =
                  Intent(Intent.ACTION_SEND).apply {
                    type = "text/plain"
                    putExtra(Intent.EXTRA_TEXT, state.selectedText)
                  }
                runCatching { context.startActivity(Intent.createChooser(share, "Share selected text")) }
              },
              onLookup = {
                val lookup =
                  Intent(Intent.ACTION_WEB_SEARCH).apply {
                    putExtra("query", state.selectedText.take(120))
                  }
                runCatching { context.startActivity(lookup) }
                  .onFailure { viewModel.showToast("No search app installed to look up text") }
              },
              onHighlight = { viewModel.highlightSelectedText() },
              onClear = { viewModel.clearWordSelection() },
            )
          }

          // ── Main Document Viewport ───────────────────────────────────────────────────
          BoxWithConstraints(
            modifier =
              Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(state.currentTextLayer) {
                  detectTransformGestures { _, pan, zoomChange, _ ->
                    scope.launch {
                      val rawNext = zoomAnim.value * zoomChange
                      val bounded =
                        when {
                          rawNext < 1f -> 1f + MotionSpec.rubberBandOffset(rawNext - 1f, 1f, reduceMotion) * 0.25f
                          rawNext > 5f -> 5f + MotionSpec.rubberBandOffset(rawNext - 5f, 5f, reduceMotion) * 0.25f
                          else -> rawNext
                        }
                      zoomAnim.snapTo(bounded.coerceIn(0.85f, 5.4f))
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
            val isWideForSpread = maxWidth > maxHeight || maxWidth >= AppSpacing.huge * 10
            val effectiveMode =
              if (state.layoutMode == ViewerLayoutMode.TWO_PAGE_SPREAD && !isWideForSpread) {
                ViewerLayoutMode.TWO_PAGE_SPREAD // Render side-by-side even in compact if user explicitly selected Two-page
              } else {
                state.layoutMode
              }

            when {
              state.malformedError != null -> {
                Column(
                  modifier = Modifier.fillMaxWidth().padding(AppSpacing.screenHorizontalPhone),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
                ) {
                  ErrorState(
                    headline = "Unable to open this PDF",
                    cause = state.malformedError.orEmpty(),
                    retryLabel = "Try repair",
                    onRetry = {
                      val src = state.sourceFile ?: file
                      onNavigateBack()
                      onOpenToolWithFile(ToolIds.REPAIR_PDF, src)
                    },
                  )
                }
              }

              else -> {
                SkeletonCrossfade(
                  isLoading = state.isLoading || state.renderableFile == null,
                  skeleton = { ResultPreviewSkeleton(modifier = Modifier.padding(AppSpacing.xl)) },
                ) {
                  val renderFile = state.renderableFile ?: return@SkeletonCrossfade
                  val readingOrderSpeech =
                    remember(state.currentPage, state.currentTextLayer, state.summary?.isTagged) {
                      val txt = state.currentTextLayer?.fullText?.take(1200).orEmpty()
                      if (txt.isNotBlank()) "Page ${state.currentPage + 1} of ${state.pageCount}. $txt"
                      else "Page ${state.currentPage + 1} of ${state.pageCount}. No selectable text layer; tap display settings to run OCR."
                    }

                  val onSmartDoubleTap: () -> Unit = {
                    scope.launch {
                      if (zoomAnim.value > 1.25f) {
                        zoomAnim.animateTo(1f, MotionSpec.springSnappy(reduceMotion))
                        panOffset = Offset.Zero
                        viewModel.onZoomChanged(1f)
                      } else {
                        // Smart zoom to detected text-column width
                        val layer = state.currentTextLayer
                        val colWidth =
                          if (layer != null) (layer.textColumnRight - layer.textColumnLeft).coerceIn(0.35f, 0.92f)
                          else 0.72f
                        val targetZoom = (0.96f / colWidth).coerceIn(1.75f, 3.0f)
                        zoomAnim.animateTo(targetZoom, MotionSpec.springSnappy(reduceMotion))
                        viewModel.onZoomChanged(targetZoom)
                      }
                    }
                  }

                  val handleLinkTap: (PdfPageLink) -> Unit = { link ->
                    when (link.kind) {
                      PdfLinkKind.INTERNAL_PAGE -> {
                        val dest = link.targetPageIndex
                        if (dest != null) jumpToPage(dest)
                      }
                      PdfLinkKind.EXTERNAL_URL -> {
                        pendingExternalLink = link
                      }
                      PdfLinkKind.EMAIL, PdfLinkKind.PHONE -> {
                        val uriStr = link.targetUri
                        if (!uriStr.isNullOrBlank()) {
                          runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uriStr))) }
                        }
                      }
                    }
                  }

                  AnimatedContent(
                    targetState = effectiveMode,
                    transitionSpec = {
                      fadeIn(MotionSpec.enterSpec(reduceMotion)) togetherWith
                        fadeOut(MotionSpec.exitSpec(reduceMotion))
                    },
                    label = "fullViewerModeSwitch",
                    modifier = Modifier.fillMaxSize().semantics { contentDescription = readingOrderSpeech },
                  ) { activeMode ->
                    when (activeMode) {
                      ViewerLayoutMode.PAGED_HORIZONTAL -> {
                        HorizontalPager(
                          state = horizPagerState,
                          pageSpacing = AppSpacing.md,
                          contentPadding = PaddingValues(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                          modifier = Modifier.fillMaxSize().testTag("viewer_horizontal_pager"),
                        ) { pageIdx ->
                          InteractivePdfPageCanvas(
                            renderFile = renderFile,
                            pageIndex = pageIdx,
                            pageRenderer = viewModel.pageRenderer,
                            colorFilter = pageColorFilter,
                            zoom = zoomAnim.value,
                            pan = panOffset,
                            trimMargins = state.trimMargins,
                            pauseDecode = false,
                            textLayer = if (pageIdx == state.currentPage) state.currentTextLayer else null,
                            selectedWordIndices = if (pageIdx == state.currentPage) state.selectedWordIndices else emptySet(),
                            links = if (pageIdx == state.currentPage) state.currentLinks else emptyList(),
                            annotations = if (pageIdx == state.currentPage) state.currentAnnotations else emptyList(),
                            searchHighlightQuery = if (state.isSearchOpen) state.searchQuery else "",
                            onDoubleTap = onSmartDoubleTap,
                            onWordTap = { idx -> viewModel.toggleWordSelection(idx) },
                            onLinkTap = handleLinkTap,
                            onAnnotationTap = { ann -> activeAnnotation = ann },
                            modifier = Modifier.fillMaxSize(),
                          )
                        }
                      }

                      ViewerLayoutMode.PAGED_VERTICAL -> {
                        VerticalPager(
                          state = vertPagerState,
                          pageSpacing = AppSpacing.md,
                          contentPadding = PaddingValues(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                          modifier = Modifier.fillMaxSize().testTag("viewer_vertical_pager"),
                        ) { pageIdx ->
                          InteractivePdfPageCanvas(
                            renderFile = renderFile,
                            pageIndex = pageIdx,
                            pageRenderer = viewModel.pageRenderer,
                            colorFilter = pageColorFilter,
                            zoom = zoomAnim.value,
                            pan = panOffset,
                            trimMargins = state.trimMargins,
                            pauseDecode = false,
                            textLayer = if (pageIdx == state.currentPage) state.currentTextLayer else null,
                            selectedWordIndices = if (pageIdx == state.currentPage) state.selectedWordIndices else emptySet(),
                            links = if (pageIdx == state.currentPage) state.currentLinks else emptyList(),
                            annotations = if (pageIdx == state.currentPage) state.currentAnnotations else emptyList(),
                            searchHighlightQuery = if (state.isSearchOpen) state.searchQuery else "",
                            onDoubleTap = onSmartDoubleTap,
                            onWordTap = { idx -> viewModel.toggleWordSelection(idx) },
                            onLinkTap = handleLinkTap,
                            onAnnotationTap = { ann -> activeAnnotation = ann },
                            modifier = Modifier.fillMaxSize(),
                          )
                        }
                      }

                      ViewerLayoutMode.TWO_PAGE_SPREAD -> {
                        HorizontalPager(
                          state = spreadPagerState,
                          pageSpacing = AppSpacing.md,
                          contentPadding = PaddingValues(AppSpacing.sm),
                          modifier = Modifier.fillMaxSize().testTag("viewer_spread_pager"),
                        ) { spreadIdx ->
                          val leftPage = spreadIdx * 2
                          val rightPage = leftPage + 1
                          Row(
                            modifier = Modifier.fillMaxSize(),
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                            verticalAlignment = Alignment.CenterVertically,
                          ) {
                            InteractivePdfPageCanvas(
                              renderFile = renderFile,
                              pageIndex = leftPage,
                              pageRenderer = viewModel.pageRenderer,
                              colorFilter = pageColorFilter,
                              zoom = zoomAnim.value,
                              pan = panOffset,
                              trimMargins = state.trimMargins,
                              pauseDecode = false,
                              textLayer = if (leftPage == state.currentPage) state.currentTextLayer else null,
                              selectedWordIndices = if (leftPage == state.currentPage) state.selectedWordIndices else emptySet(),
                              links = if (leftPage == state.currentPage) state.currentLinks else emptyList(),
                              annotations = if (leftPage == state.currentPage) state.currentAnnotations else emptyList(),
                              searchHighlightQuery = if (state.isSearchOpen) state.searchQuery else "",
                              onDoubleTap = onSmartDoubleTap,
                              onWordTap = { idx -> viewModel.toggleWordSelection(idx) },
                              onLinkTap = handleLinkTap,
                              onAnnotationTap = { ann -> activeAnnotation = ann },
                              modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                            if (rightPage < state.pageCount) {
                              InteractivePdfPageCanvas(
                                renderFile = renderFile,
                                pageIndex = rightPage,
                                pageRenderer = viewModel.pageRenderer,
                                colorFilter = pageColorFilter,
                                zoom = zoomAnim.value,
                                pan = panOffset,
                                trimMargins = state.trimMargins,
                                pauseDecode = false,
                                textLayer = if (rightPage == state.currentPage) state.currentTextLayer else null,
                                selectedWordIndices = if (rightPage == state.currentPage) state.selectedWordIndices else emptySet(),
                                links = if (rightPage == state.currentPage) state.currentLinks else emptyList(),
                                annotations = if (rightPage == state.currentPage) state.currentAnnotations else emptyList(),
                                searchHighlightQuery = if (state.isSearchOpen) state.searchQuery else "",
                                onDoubleTap = onSmartDoubleTap,
                                onWordTap = { idx -> viewModel.toggleWordSelection(idx) },
                                onLinkTap = handleLinkTap,
                                onAnnotationTap = { ann -> activeAnnotation = ann },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                              )
                            } else {
                              Spacer(modifier = Modifier.weight(1f))
                            }
                          }
                        }
                      }

                      ViewerLayoutMode.CONTINUOUS_VERTICAL,
                      ViewerLayoutMode.READING_FIT_WIDTH -> {
                        val pad = if (activeMode == ViewerLayoutMode.READING_FIT_WIDTH) AppSpacing.none else AppSpacing.md
                        LazyColumn(
                          state = continuousListState,
                          flingBehavior = continuousFling,
                          contentPadding = PaddingValues(pad),
                          verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
                          modifier = Modifier.fillMaxSize().testTag("viewer_continuous_list"),
                        ) {
                          items(count = state.pageCount, key = { "page_$it" }) { pageIdx ->
                            val sizeInfo = state.summary?.pageSizes?.getOrNull(pageIdx)
                            val aspect =
                              if (sizeInfo != null && sizeInfo.heightPt > 1f) {
                                (sizeInfo.widthPt / sizeInfo.heightPt).coerceIn(0.45f, 2.2f)
                              } else {
                                0.72f
                              }
                            InteractivePdfPageCanvas(
                              renderFile = renderFile,
                              pageIndex = pageIdx,
                              pageRenderer = viewModel.pageRenderer,
                              colorFilter = pageColorFilter,
                              zoom = zoomAnim.value,
                              pan = panOffset,
                              trimMargins = state.trimMargins || activeMode == ViewerLayoutMode.READING_FIT_WIDTH,
                              pauseDecode = isMainListScrolling && kotlin.math.abs(pageIdx - state.currentPage) > 2,
                              textLayer = if (pageIdx == state.currentPage) state.currentTextLayer else null,
                              selectedWordIndices = if (pageIdx == state.currentPage) state.selectedWordIndices else emptySet(),
                              links = if (pageIdx == state.currentPage) state.currentLinks else emptyList(),
                              annotations = if (pageIdx == state.currentPage) state.currentAnnotations else emptyList(),
                              searchHighlightQuery = if (state.isSearchOpen) state.searchQuery else "",
                              onDoubleTap = onSmartDoubleTap,
                              onWordTap = { idx -> viewModel.toggleWordSelection(idx) },
                              onLinkTap = handleLinkTap,
                              onAnnotationTap = { ann -> activeAnnotation = ann },
                              modifier = Modifier.fillMaxWidth().aspectRatio(aspect),
                            )
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          // ── Bottom Fast Scroller + Snap-Fling Thumbnail Strip ────────────────────────
          if (state.pageCount > 1 && state.renderableFile != null) {
            val renderFile = state.renderableFile!!
            Surface(
              color =
                MaterialTheme.colorScheme.surfaceContainerLow.copy(
                  alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
                ),
              border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.navigationBarsPadding().padding(vertical = AppSpacing.xs),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
              ) {
                Row(
                  modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screenHorizontalPhone),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                ) {
                  Slider(
                    value = state.currentPage.toFloat(),
                    onValueChange = { v ->
                      val idx = v.toInt().coerceIn(0, state.pageCount - 1)
                      if (idx != state.currentPage) {
                        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                        jumpToPage(idx)
                      }
                    },
                    valueRange = 0f..(state.pageCount - 1).toFloat(),
                    modifier = Modifier.weight(1f).testTag("viewer_fast_scroller"),
                  )
                  RollingNumber(
                    text = "${state.currentPage + 1} / ${state.pageCount}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }

                LazyRow(
                  state = thumbStripState,
                  flingBehavior = thumbSnapFling,
                  contentPadding = PaddingValues(horizontal = AppSpacing.screenHorizontalPhone),
                  horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                  modifier = Modifier.fillMaxWidth().testTag("viewer_thumbnail_strip"),
                ) {
                  items(count = state.pageCount, key = { "strip_$it" }) { idx ->
                    val isCurrent = idx == state.currentPage
                    var thumbBmp by remember(renderFile.absolutePath, idx) { mutableStateOf<Bitmap?>(null) }
                    LaunchedEffect(renderFile.absolutePath, idx, isStripScrolling) {
                      if (!isStripScrolling && thumbBmp == null) {
                        thumbBmp = viewModel.pageRenderer.renderPage(renderFile, idx, targetWidthPx = 110)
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
                          .width(AppSpacing.glyphSm)
                          .height(AppSpacing.huge)
                          .clip(AppShapes.badge)
                          .clickable {
                            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                            jumpToPage(idx)
                          },
                    ) {
                      val bmp = thumbBmp
                      if (bmp != null && !bmp.isRecycled) {
                        Image(
                          bitmap = bmp.asImageBitmap(),
                          contentDescription = "Thumbnail page ${idx + 1}",
                          contentScale = ContentScale.Fit,
                          colorFilter = pageColorFilter,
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

        SnackbarHost(
          hostState = snackbarHostState,
          modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(AppSpacing.md),
        )
      }
    }
  }

  // ── Modal Sheets & Dialogs ─────────────────────────────────────────────────────────────

  if (state.requiresPassword) {
    PasswordDialog(
      fileName = state.displayName,
      errorMessage = state.passwordError,
      onConfirm = { pw -> viewModel.submitPassword(pw) },
      onDismiss = onNavigateBack,
    )
  }

  if (showOutlineSheet) {
    OutlineAndBookmarksSheet(
      outline = state.summary?.outline.orEmpty(),
      userBookmarks = state.userBookmarks,
      currentPage = state.currentPage,
      onJumpToPage = ::jumpToPage,
      onAddBookmark = { title, note -> viewModel.addBookmarkForCurrentPage(title, note) },
      onDeleteBookmark = { id -> viewModel.deleteBookmark(id) },
      onDismiss = { showOutlineSheet = false },
    )
  }

  if (showDisplaySheet) {
    DisplaySettingsSheet(
      state = state,
      onSelectLayout = { mode -> viewModel.setLayoutMode(mode) },
      onSelectNightTheme = { theme -> viewModel.setNightTheme(theme) },
      onBrightnessChange = { b -> viewModel.setBrightnessOverride(b) },
      onKeepScreenOnChange = { on -> viewModel.setKeepScreenOn(on) },
      onTrimMarginsChange = { trim -> viewModel.setTrimMargins(trim) },
      onRunOcrFallback = { viewModel.runOcrOnCurrentPage() },
      onDismiss = { showDisplaySheet = false },
    )
  }

  if (showGridSheet && state.renderableFile != null) {
    ThumbnailGridOverviewSheet(
      renderableFile = state.renderableFile!!,
      pageCount = state.pageCount,
      currentPage = state.currentPage,
      pageRenderer = viewModel.pageRenderer,
      colorFilter = pageColorFilter,
      onSelectPage = ::jumpToPage,
      onDismiss = { showGridSheet = false },
    )
  }

  if (showFormSheet && state.formFields.isNotEmpty()) {
    InlineFormFieldsSheet(
      fields = state.formFields,
      draftValues = state.formDraftValues,
      onValueChange = { k, v -> viewModel.updateFormDraftValue(k, v) },
      onSave = { flatten -> viewModel.saveFilledFormFields(flatten) },
      onDismiss = { showFormSheet = false },
    )
  }

  if (showActionsSheet) {
    val activeFile = state.sourceFile ?: file
    ViewerActionsSheet(
      displayName = state.displayName,
      onShare = {
        runCatching {
          val intent = viewModel.outputWriter.createShareIntent(activeFile, "application/pdf")
          context.startActivity(Intent.createChooser(intent, "Share PDF"))
        }.onFailure { viewModel.showToast("Could not share file") }
      },
      onPrint = {
        PdfFilePrintDocumentAdapter.printFile(
          context = context,
          pdfFile = state.renderableFile ?: activeFile,
          jobName = state.displayName,
          password = state.passwordUsed,
        )
      },
      onSaveCopy = { saveCopyLauncher.launch(state.displayName.ifBlank { "document.pdf" }) },
      onRename = { showRenameDialog = true },
      onDelete = { showDeleteConfirm = true },
      onDocumentInfo = { showInfoDialog = true },
      onUseInAnotherTool = { showToolPickerSheet = true },
      onDismiss = { showActionsSheet = false },
    )
  }

  if (showToolPickerSheet) {
    val activeFile = state.sourceFile ?: file
    ToolPickerForFileSheet(
      tools = remember { viewModel.allPdfCapableTools() },
      onPickTool = { picked ->
        onNavigateBack()
        onOpenToolWithFile(picked.id, activeFile)
      },
      onDismiss = { showToolPickerSheet = false },
    )
  }

  if (showGoToPageDialog && state.pageCount > 0) {
    GoToPageDialog(
      currentPage1Based = state.currentPage + 1,
      pageCount = state.pageCount,
      onJump = ::jumpToPage,
      onDismiss = { showGoToPageDialog = false },
    )
  }

  if (showInfoDialog && state.summary != null) {
    DocumentInfoDialog(summary = state.summary!!, onDismiss = { showInfoDialog = false })
  }

  if (showRenameDialog) {
    RenameFileDialog(
      currentName = state.displayName,
      onRename = { newName -> viewModel.renameLocalFile(newName) },
      onDismiss = { showRenameDialog = false },
    )
  }

  if (showDeleteConfirm) {
    AlertDialog(
      onDismissRequest = { showDeleteConfirm = false },
      title = { Text("Delete file?") },
      text = { Text("Remove \"${state.displayName}\" from recent reading and local storage?") },
      confirmButton = {
        TextButton(
          onClick = {
            showDeleteConfirm = false
            viewModel.deleteCurrentFile(onDeleted = onNavigateBack)
          },
        ) { Text("Delete") }
      },
      dismissButton = { TextButton(onClick = { showDeleteConfirm = false }) { Text("Cancel") } },
    )
  }

  pendingExternalLink?.let { link ->
    ExternalLinkConfirmDialog(
      link = link,
      onConfirm = {
        val uri = link.targetUri
        if (!uri.isNullOrBlank()) {
          runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(uri))) }
            .onFailure { viewModel.showToast("Could not open link") }
        }
        pendingExternalLink = null
      },
      onDismiss = { pendingExternalLink = null },
    )
  }

  activeAnnotation?.let { ann ->
    AnnotationCommentDialog(annotation = ann, onDismiss = { activeAnnotation = null })
  }
}

@Composable
private fun InteractivePdfPageCanvas(
  renderFile: File,
  pageIndex: Int,
  pageRenderer: PdfPageRenderer,
  colorFilter: ColorFilter?,
  zoom: Float,
  pan: Offset,
  trimMargins: Boolean,
  pauseDecode: Boolean,
  textLayer: PdfPageTextLayer?,
  selectedWordIndices: Set<Int>,
  links: List<PdfPageLink>,
  annotations: List<PdfPageAnnotation>,
  searchHighlightQuery: String,
  onDoubleTap: () -> Unit,
  onWordTap: (Int) -> Unit,
  onLinkTap: (PdfPageLink) -> Unit,
  onAnnotationTap: (PdfPageAnnotation) -> Unit,
  modifier: Modifier = Modifier,
) {
  val density = LocalDensity.current
  var baseBitmap by remember(renderFile.absolutePath, pageIndex, trimMargins) { mutableStateOf<Bitmap?>(null) }
  var tileBitmap by remember(renderFile.absolutePath, pageIndex) { mutableStateOf<Bitmap?>(null) }

  // Base page render (off-thread, cancelled automatically if scrolled off screen)
  LaunchedEffect(renderFile.absolutePath, pageIndex, trimMargins, pauseDecode) {
    if (!pauseDecode) {
      baseBitmap = pageRenderer.renderPage(renderFile, pageIndex, targetWidthPx = 1080, trimMargins = trimMargins)
    }
  }

  // Crisp tile re-render at high zoom (>= 1.6f)
  LaunchedEffect(renderFile.absolutePath, pageIndex, zoom >= 1.6f, pan.x.toInt() / 48, pan.y.toInt() / 48) {
    if (zoom >= 1.6f && !pauseDecode) {
      val bmp = baseBitmap
      if (bmp != null && !bmp.isRecycled) {
        val hiW = (bmp.width * zoom.coerceAtMost(3f)).toInt().coerceAtMost(2600)
        val hiH = (bmp.height * zoom.coerceAtMost(3f)).toInt().coerceAtMost(3400)
        tileBitmap =
          pageRenderer.renderTile(
            file = renderFile,
            pageIndex = pageIndex,
            fullPageWidthPx = hiW,
            fullPageHeightPx = hiH,
            regionRect = NormalizedRect(0f, 0f, 1f, 1f),
          )
      }
    } else {
      tileBitmap = null
    }
  }

  val highlightColor = BrandAmberStar.copy(alpha = 0.42f)
  val searchMatchColor = BrandAmberStar.copy(alpha = 0.48f)
  val linkUnderlineColor = BrandBlueDark.copy(alpha = 0.45f)
  val annotBadgeColor = MaterialTheme.colorScheme.tertiary.copy(alpha = 0.35f)

  val searchWordRects =
    remember(textLayer, searchHighlightQuery) {
      val q = searchHighlightQuery.trim()
      if (q.length < 2 || textLayer == null) emptyList()
      else textLayer.words.filter { it.text.contains(q, ignoreCase = true) }.map { it.rect }
    }

  Surface(
    shape = AppShapes.card,
    color = PdfPaperWhite,
    shadowElevation = GlassElevation.RAISED.shadowDp,
    modifier =
      modifier
        .graphicsLayer {
          scaleX = zoom
          scaleY = zoom
          translationX = pan.x
          translationY = pan.y
        },
  ) {
    Box(
      modifier =
        Modifier
          .fillMaxSize()
          .pointerInput(textLayer, links, annotations) {
            detectTapGestures(
              onDoubleTap = { onDoubleTap() },
              onTap = { tapOffset ->
                val w = size.width.toFloat().coerceAtLeast(1f)
                val h = size.height.toFloat().coerceAtLeast(1f)
                val nx = (tapOffset.x / w).coerceIn(0f, 1f)
                val ny = (tapOffset.y / h).coerceIn(0f, 1f)

                // 1. Check link hit-testing first
                val hitLink = links.firstOrNull { nx in it.rect.left..it.rect.right && ny in it.rect.top..it.rect.bottom }
                if (hitLink != null) {
                  onLinkTap(hitLink)
                  return@detectTapGestures
                }

                // 2. Check annotation comments
                val hitAnnot =
                  annotations.firstOrNull {
                    nx in (it.rect.left - 0.02f)..(it.rect.right + 0.02f) &&
                      ny in (it.rect.top - 0.02f)..(it.rect.bottom + 0.02f)
                  }
                if (hitAnnot != null) {
                  onAnnotationTap(hitAnnot)
                  return@detectTapGestures
                }

                // 3. Tap word to toggle selection
                val words = textLayer?.words.orEmpty()
                val hitWordIdx =
                  words.indexOfFirst { word ->
                    nx in (word.rect.left - 0.01f)..(word.rect.right + 0.01f) &&
                      ny in (word.rect.top - 0.012f)..(word.rect.bottom + 0.012f)
                  }
                if (hitWordIdx >= 0) {
                  onWordTap(hitWordIdx)
                }
              },
            )
          },
    ) {
      val displayBmp = tileBitmap?.takeUnless { it.isRecycled } ?: baseBitmap?.takeUnless { it.isRecycled }
      if (displayBmp != null) {
        Image(
          bitmap = displayBmp.asImageBitmap(),
          contentDescription = "Document page ${pageIndex + 1}",
          contentScale = ContentScale.Fit,
          colorFilter = colorFilter,
          modifier = Modifier.fillMaxSize(),
        )
      } else {
        SkeletonBox(modifier = Modifier.fillMaxSize(), shape = AppShapes.card)
      }

      // Vector overlay for search matches, selected words, links, and annotation badges
      if (selectedWordIndices.isNotEmpty() || searchWordRects.isNotEmpty() || links.isNotEmpty() || annotations.isNotEmpty()) {
        val strokePx = with(density) { AppSpacing.stroke.toPx() }
        Canvas(modifier = Modifier.fillMaxSize()) {
          searchWordRects.forEach { r ->
            drawRect(
              color = searchMatchColor,
              topLeft = Offset(r.left * size.width, r.top * size.height),
              size = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height),
            )
          }
          val words = textLayer?.words.orEmpty()
          selectedWordIndices.forEach { idx ->
            val r = words.getOrNull(idx)?.rect ?: return@forEach
            drawRect(
              color = highlightColor,
              topLeft = Offset(r.left * size.width, r.top * size.height),
              size = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height),
            )
          }
          links.forEach { link ->
            val r = link.rect
            val y = r.bottom * size.height
            drawLine(
              color = linkUnderlineColor,
              start = Offset(r.left * size.width, y),
              end = Offset(r.right * size.width, y),
              strokeWidth = strokePx,
            )
          }
          annotations.forEach { ann ->
            val r = ann.rect
            drawRect(
              color = annotBadgeColor,
              topLeft = Offset(r.left * size.width, r.top * size.height),
              size = Size(((r.right - r.left) * size.width).coerceAtLeast(strokePx * 4f), ((r.bottom - r.top) * size.height).coerceAtLeast(strokePx * 4f)),
            )
          }
        }
      }
    }
  }
}

private fun buildViewerColorFilter(sepiaBlend: Float, invertBlend: Float): ColorFilter? {
  if (sepiaBlend <= 0.01f && invertBlend <= 0.01f) return null
  if (invertBlend >= sepiaBlend) {
    val s = 1f - (2f * invertBlend)
    val o = 235f * invertBlend
    return ColorFilter.colorMatrix(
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
  val t = sepiaBlend.coerceIn(0f, 1f)
  val r0 = 1f - 0.04f * t
  val g0 = 1f - 0.11f * t
  val b0 = 1f - 0.24f * t
  return ColorFilter.colorMatrix(
    ColorMatrix(
      floatArrayOf(
        r0, 0f, 0f, 0f, 10f * t,
        0f, g0, 0f, 0f, 4f * t,
        0f, 0f, b0, 0f, -8f * t,
        0f, 0f, 0f, 1f, 0f,
      )
    )
  )
}

private tailrec fun Context.findActivity(): Activity? =
  when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> null
  }
