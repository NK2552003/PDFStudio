package com.pdftools.core.ui.components

import android.content.Intent
import android.graphics.Bitmap
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Cancel
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.data.local.RecentFileEntity
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.worker.PdfWorkState
import com.pdftools.core.ui.R
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.fileSharedBounds
import com.pdftools.core.ui.motion.progressToResultMorph
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.motion.toolSharedContainer
import com.pdftools.core.ui.motion.toolSharedTile
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandAmberStar
import com.pdftools.core.ui.theme.BrandCoralDark
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.PdfPaperWhite
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * Provides recent documents from the app-level history store so any tool screen's
 * [FilePickerBottomSheet] can display recents first without coupling feature modules.
 */
val LocalRecentFiles = compositionLocalOf<List<RecentFileEntity>> { emptyList() }

/**
 * Provides [PdfRepository] to screens that do not carry their own ViewModel (e.g. PDF Reader).
 */
val LocalPdfRepository = compositionLocalOf<PdfRepository?> { null }

/**
 * Shared 4-step workflow screen used by all implemented tools:
 * - Step 0: Pick files (SAF + frosted FilePickerBottomSheet with recents)
 * - Step 1: Tool-specific Options
 * - Step 2: Process (WorkManager live progress + Labor Illusion 700ms hold + Cancel)
 * - Step 3: Result (Peak-End rule: morphed checkmark overshoot, <1s confetti burst,
 *   RollingNumber size/savings, tap-to-preview PDF viewer, single primary CTA + staggered actions,
 *   frosted toast banner on save, designed ErrorState on failure).
 */
@Composable
fun PdfToolExecutionScaffold(
  tool: ToolDefinition,
  isFavorite: Boolean,
  currentStep: Int, // 0=Pick, 1=Options, 2=Process, 3=Result
  selectedFiles: List<SelectedFileItem>,
  workState: PdfWorkState,
  pdfRepository: PdfRepository,
  outputWriter: OutputWriter,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onFilesPicked: (List<android.net.Uri>) -> Unit,
  onRemoveFile: (Int) -> Unit,
  onMoveFile: (Int, Int) -> Unit,
  onContinueToOptions: () -> Unit,
  onCancelWork: () -> Unit,
  onResetToOptions: () -> Unit,
  onUseResultInAnotherTool: (File) -> Unit,
  modifier: Modifier = Modifier,
  showStepHeader: Boolean = true,
  pickExtraContent: @Composable () -> Unit = {},
  errorExtraContent: @Composable () -> Unit = {},
  optionsContent: @Composable () -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current
  val recentFiles = LocalRecentFiles.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)

  val title = stringResource(ToolStrings.toolTitleRes(tool.id))
  val description = stringResource(ToolStrings.toolDescriptionRes(tool.id))
  val categoryTitle = stringResource(ToolStrings.categoryTitleRes(tool.primaryCategory))

  var showFilePickerSheet by remember { mutableStateOf(false) }
  var toastMessage by remember { mutableStateOf<String?>(null) }
  var viewerFile by remember { mutableStateOf<Pair<File, String>?>(null) }

  // Labor illusion: track processing start time so sub-1.2s completions hold for >= 700ms
  // before revealing the Result celebration (never faking progress percentages).
  var processStartedAtMs by remember(tool.id) { mutableLongStateOf(0L) }
  var effectiveStep by remember(tool.id) { mutableStateOf(currentStep) }
  var cancelAnimating by remember(tool.id) { mutableStateOf(false) }

  LaunchedEffect(currentStep, workState) {
    if (currentStep == 2) {
      if (processStartedAtMs == 0L) processStartedAtMs = System.currentTimeMillis()
      cancelAnimating = false
      effectiveStep = 2
    } else if (currentStep == 3 && effectiveStep == 2) {
      val elapsed = if (processStartedAtMs > 0L) System.currentTimeMillis() - processStartedAtMs else 0L
      val holdMs =
        if (workState is PdfWorkState.Succeeded) {
          MotionSpec.LaborIllusion.requiredHoldMs(elapsed, reduceMotion)
        } else {
          0L
        }
      if (holdMs > 0L) delay(holdMs)
      processStartedAtMs = 0L
      effectiveStep = 3
    } else {
      if (currentStep < 2) processStartedAtMs = 0L
      effectiveStep = currentStep
    }
  }

  LaunchedEffect(toastMessage) {
    if (toastMessage != null) {
      delay(3400L)
      toastMessage = null
    }
  }

  val multiFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isNotEmpty()) onFilesPicked(uris)
    }

  val singleFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) onFilesPicked(listOf(uri))
    }

  val launchPicker = {
    val mimeTypes = tool.acceptedMimeTypes.ifEmpty { arrayOf("application/pdf") }
    if (tool.allowMultiFile) {
      multiFileLauncher.launch(mimeTypes)
    } else {
      singleFileLauncher.launch(mimeTypes)
    }
  }

  var pendingSaveFile by remember { mutableStateOf<File?>(null) }
  val saveDocumentLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("*/*")) { uri ->
      val src = pendingSaveFile
      if (uri != null && src != null) {
        scope.launch {
          val res = outputWriter.saveToSafUri(src, uri)
          toastMessage =
            if (res.isSuccess) "Saved ${src.name} to selected folder"
            else "Could not save file: ${res.exceptionOrNull()?.message ?: "unknown error"}"
        }
      }
      pendingSaveFile = null
    }

  val inputBytesTotal = remember(selectedFiles) { selectedFiles.sumOf { it.sizeBytes } }

  if (showFilePickerSheet) {
    FilePickerBottomSheet(
      selectedFiles = selectedFiles,
      recentFiles = recentFiles,
      allowMultiFile = tool.allowMultiFile,
      supportsReorder = tool.supportsReorder,
      onBrowseDevice = {
        showFilePickerSheet = false
        launchPicker()
      },
      onPickRecentUri = { uri ->
        onFilesPicked(listOf(uri))
        if (!tool.allowMultiFile) showFilePickerSheet = false
      },
      onRemoveFile = onRemoveFile,
      onMoveFile = onMoveFile,
      onContinue = onContinueToOptions,
      onDismiss = { showFilePickerSheet = false },
    )
  }

  viewerFile?.let { (file, name) ->
    PdfViewerDialog(
      file = file,
      displayName = name,
      pdfRepository = pdfRepository,
      onDismiss = { viewerFile = null },
    )
  }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = title,
      subtitle = categoryTitle,
      largeCollapsingTitle = false,
      leadingGlyph = {
        ToolIconBox(
          tool = tool,
          accentCategory = tool.primaryCategory,
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
          modifier = Modifier.toolSharedTile(tool.id),
        )
      },
      onNavigateBack = onNavigateBack,
      backContentDescription = stringResource(R.string.cd_back),
      backTestTag = "tool_back_button",
      actions = {
        FavoriteStarButton(
          toolTitle = title,
          isFavorite = isFavorite,
          onToggleFavorite = onToggleFavorite,
          modifier = Modifier.testTag("tool_screen_favorite"),
        )
      },
      bottomBar = {
        if (effectiveStep == 0 && selectedFiles.isNotEmpty()) {
          StickyBottomActionBar {
            PrimaryButton(
              text = stringResource(R.string.action_continue_options),
              onClick = onContinueToOptions,
              categoryAccent = accent,
              modifier = Modifier.fillMaxWidth().testTag("continue_options_button"),
            )
          }
        }
      },
      modifier = modifier.toolSharedContainer(tool.id),
    ) { innerPadding, horizontalPadding ->
      Box(
        modifier =
          Modifier
            .fillMaxSize()
            .padding(innerPadding),
      ) {
        Column(
          modifier =
            Modifier
              .fillMaxSize()
              .padding(horizontal = horizontalPadding, vertical = AppSpacing.md),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
        ) {
          if (showStepHeader) {
            WorkflowStepBar(currentStep = effectiveStep, accent = accent)
          }

          AnimatedContent(
            targetState = effectiveStep,
            transitionSpec = {
              fadeIn(MotionSpec.enterSpec(reduceMotion)) togetherWith
                fadeOut(MotionSpec.exitSpec(reduceMotion))
            },
            modifier = Modifier.weight(1f).fillMaxWidth(),
            label = "toolWorkflowStep",
          ) { step ->
            when (step) {
              0 -> {
                PickFilesStepContent(
                  tool = tool,
                  accent = accent,
                  description = description,
                  selectedFiles = selectedFiles,
                  hasRecents = recentFiles.isNotEmpty(),
                  onOpenQuickPicker = {
                    if (recentFiles.isNotEmpty()) showFilePickerSheet = true else launchPicker()
                  },
                  onBrowseDevice = launchPicker,
                  onRemoveFile = onRemoveFile,
                  onMoveFile = onMoveFile,
                  pickExtraContent = pickExtraContent,
                )
              }

              1 -> {
                Box(modifier = Modifier.fillMaxSize()) {
                  optionsContent()
                }
              }

              2 -> {
                ProcessingStepContent(
                  tool = tool,
                  accent = accent,
                  workState = workState,
                  isCancelling = cancelAnimating,
                  onCancel = {
                    cancelAnimating = true
                    onCancelWork()
                  },
                )
              }

              else -> {
                ResultStepContent(
                  tool = tool,
                  accent = accent,
                  workState = workState,
                  inputTotalBytes = inputBytesTotal,
                  pdfRepository = pdfRepository,
                  onPreviewPdf = { file -> viewerFile = file to file.name },
                  onSaveToSaf = { file ->
                    pendingSaveFile = file
                    saveDocumentLauncher.launch(file.name)
                  },
                  onShare = { file, mime ->
                    val intent = outputWriter.createShareIntent(file, mime)
                    context.startActivity(Intent.createChooser(intent, "Share ${file.name}"))
                  },
                  onOpen = { file, mime ->
                    if (mime == "application/pdf") {
                      viewerFile = file to file.name
                    } else {
                      runCatching {
                        context.startActivity(outputWriter.createOpenIntent(file, mime))
                      }.onFailure {
                        toastMessage = "No external viewer installed for $mime"
                      }
                    }
                  },
                  onUseInAnotherTool = onUseResultInAnotherTool,
                  onRetry = onResetToOptions,
                  errorExtraContent = errorExtraContent,
                )
              }
            }
          }
        }

        // Frosted confirmation toast banner
        AppToastBanner(
          message = toastMessage,
          onDismiss = { toastMessage = null },
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
        )
      }
    }
  }
}

@Composable
private fun PickFilesStepContent(
  tool: ToolDefinition,
  accent: CategoryAccent,
  description: String,
  selectedFiles: List<SelectedFileItem>,
  hasRecents: Boolean,
  onOpenQuickPicker: () -> Unit,
  onBrowseDevice: () -> Unit,
  onRemoveFile: (Int) -> Unit,
  onMoveFile: (Int, Int) -> Unit,
  pickExtraContent: @Composable () -> Unit,
) {
  val totalBytes = remember(selectedFiles) { selectedFiles.sumOf { it.sizeBytes } }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(
      elevation = GlassElevation.RAISED,
      borderColor = accent.iconTint.copy(alpha = 0.25f),
      contentPadding = PaddingValues(AppSpacing.xl),
      modifier = Modifier.fillMaxWidth().staggeredEntrance(0),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        ToolIconBox(
          tool = tool,
          accentCategory = tool.primaryCategory,
          boxSize = AppSpacing.glyphLg,
          iconSize = AppSpacing.iconXl,
        )
        Text(
          text = description,
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
        )

        if (selectedFiles.isEmpty()) {
          PrimaryButton(
            text = stringResource(R.string.action_pick_files),
            icon = Icons.Rounded.UploadFile,
            onClick = onOpenQuickPicker,
            categoryAccent = accent,
            modifier = Modifier.fillMaxWidth().testTag("pick_files_button"),
          )
        } else {
          TonalButton(
            text = stringResource(R.string.action_add_more_files),
            icon = Icons.Rounded.UploadFile,
            onClick = onBrowseDevice,
            modifier = Modifier.fillMaxWidth().testTag("pick_files_button"),
          )
        }

        if (hasRecents && selectedFiles.isNotEmpty()) {
          TonalButton(
            text = "Pick from recent files",
            icon = Icons.Rounded.FolderOpen,
            onClick = onOpenQuickPicker,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }

    pickExtraContent()

    if (selectedFiles.isNotEmpty()) {
      SectionHeader(
        title = "Selected documents",
        accent = accent,
        count = selectedFiles.size,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = "Total size",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        RollingNumber(
          text = formatFileSize(totalBytes),
          style = MaterialTheme.typography.labelLarge,
          color = accent.iconTint,
        )
      }

      if (tool.supportsReorder && selectedFiles.size > 1) {
        ReorderableList(
          items = selectedFiles,
          keySelector = { it.uri.toString() + it.displayName },
          onMove = onMoveFile,
          onRemove = onRemoveFile,
        ) { _, item ->
          Column(modifier = Modifier.weight(1f)) {
            Text(
              text = item.displayName,
              style = MaterialTheme.typography.titleSmall,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
            RollingNumber(
              text = formatFileSize(item.sizeBytes),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          selectedFiles.forEachIndexed { idx, item ->
            FilePill(
              displayName = item.displayName,
              sizeBytes = item.sizeBytes,
              onRemove = { onRemoveFile(idx) },
              modifier = Modifier.staggeredEntrance(idx),
            )
          }
        }
      }
    }

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

/**
 * Progress step implementing the Labor Illusion:
 * - Category-gradient animated circular progress ring (shared morph key into Result checkmark)
 * - Live step label + RollingNumber percentage
 * - Responsive Cancel button that animates cleanly to "Cancelling..."
 */
@Composable
private fun ProcessingStepContent(
  tool: ToolDefinition,
  accent: CategoryAccent,
  workState: PdfWorkState,
  isCancelling: Boolean,
  onCancel: () -> Unit,
) {
  val reduceMotion = LocalReduceMotion.current
  val rawProgress =
    when (workState) {
      is PdfWorkState.Running -> workState.progress.coerceIn(0f, 1f)
      is PdfWorkState.Succeeded -> 1f
      else -> 0.08f
    }
  val animatedProgress by animateFloatAsState(
    targetValue = rawProgress,
    animationSpec = MotionSpec.heroSpec(reduceMotion),
    label = "workProgressRing",
  )
  val statusText =
    when {
      isCancelling -> "Cancelling…"
      workState is PdfWorkState.Running -> workState.statusMessage.ifBlank { "Processing pages…" }
      workState is PdfWorkState.Succeeded -> "Finalizing output…"
      else -> "Preparing document…"
    }

  val trackColor = MaterialTheme.colorScheme.surfaceContainerHighest
  val gradientBrush = Brush.sweepGradient(listOf(accent.gradientStart, accent.gradientEnd, accent.gradientStart))

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.Center,
    horizontalAlignment = Alignment.CenterHorizontally,
  ) {
    GlassCard(
      elevation = GlassElevation.RAISED,
      borderColor = accent.iconTint.copy(alpha = 0.28f),
      contentPadding = PaddingValues(AppSpacing.xxl),
      modifier =
        Modifier
          .fillMaxWidth()
          .semantics { liveRegion = LiveRegionMode.Polite }
          .testTag("processing_card"),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xl),
      ) {
        // Circular category-gradient progress ring morphing into Result checkmark
        Box(
          modifier =
            Modifier
              .size(AppSpacing.huge * 2 + AppSpacing.xl)
              .progressToResultMorph(tool.id),
          contentAlignment = Alignment.Center,
        ) {
          Canvas(modifier = Modifier.fillMaxSize()) {
            val strokePx = size.minDimension * 0.09f
            val inset = strokePx / 2f
            val arcSize = Size(size.width - strokePx, size.height - strokePx)
            drawArc(
              color = trackColor,
              startAngle = 0f,
              sweepAngle = 360f,
              useCenter = false,
              topLeft = Offset(inset, inset),
              size = arcSize,
              style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
            drawArc(
              brush = gradientBrush,
              startAngle = -90f,
              sweepAngle = (animatedProgress * 360f).coerceAtLeast(18f),
              useCenter = false,
              topLeft = Offset(inset, inset),
              size = arcSize,
              style = Stroke(width = strokePx, cap = StrokeCap.Round),
            )
          }

          Column(horizontalAlignment = Alignment.CenterHorizontally) {
            RollingNumber(
              value = (animatedProgress * 100f).roundToInt().coerceIn(0, 100),
              suffix = "%",
              style = MaterialTheme.typography.headlineMedium,
              color = MaterialTheme.colorScheme.onSurface,
            )
          }
        }

        Column(
          horizontalAlignment = Alignment.CenterHorizontally,
          verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          Text(
            text = statusText,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            textAlign = TextAlign.Center,
          )
          Text(
            text = "Processed locally on your device",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }

        TonalButton(
          text = if (isCancelling) "Cancelling…" else "Cancel",
          icon = Icons.Rounded.Cancel,
          enabled = !isCancelling,
          onClick = onCancel,
          modifier = Modifier.fillMaxWidth().testTag("cancel_work_button"),
        )
      }
    }
  }
}

/**
 * Peak-End Rule Result screen:
 * - Animated checkmark badge (1.15x playful overshoot) + <1s particle burst (disabled under Reduce Motion)
 * - RollingNumber for original -> output size & % saved when smaller
 * - Output preview card scaling from 0.8f with tap-to-open PdfViewerDialog
 * - Von Restorff: single filled gradient PrimaryButton ("Save to…") + staggered TonalButton actions
 */
@Composable
private fun ResultStepContent(
  tool: ToolDefinition,
  accent: CategoryAccent,
  workState: PdfWorkState,
  inputTotalBytes: Long,
  pdfRepository: PdfRepository,
  onPreviewPdf: (File) -> Unit,
  onSaveToSaf: (File) -> Unit,
  onShare: (File, String) -> Unit,
  onOpen: (File, String) -> Unit,
  onUseInAnotherTool: (File) -> Unit,
  onRetry: () -> Unit,
  errorExtraContent: @Composable () -> Unit = {},
) {
  val reduceMotion = LocalReduceMotion.current
  val haptic = LocalHapticFeedback.current

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    when (workState) {
      is PdfWorkState.Succeeded -> {
        val result: ToolExecutionResult.Success = workState.result
        val primaryFile = result.outputFiles.firstOrNull()

        // Peak-End animated celebration state
        val checkScale = remember(primaryFile?.absolutePath) { Animatable(if (reduceMotion) 1f else 0.4f) }
        val confettiProgress = remember(primaryFile?.absolutePath) { Animatable(0f) }

        LaunchedEffect(primaryFile?.absolutePath, reduceMotion) {
          haptic.performHapticFeedback(HapticFeedbackType.LongPress)
          if (!reduceMotion) {
            checkScale.animateTo(MotionSpec.Exaggeration.CHECKMARK_OVERSHOOT, MotionSpec.springPlayful(false))
            checkScale.animateTo(1f, MotionSpec.springSnappy(false))
            confettiProgress.animateTo(1f, MotionSpec.celebrationSpec(false))
          } else {
            checkScale.snapTo(1f)
          }
        }

        GlassCard(
          elevation = GlassElevation.RAISED,
          borderColor = accent.iconTint.copy(alpha = 0.35f),
          contentPadding = PaddingValues(AppSpacing.xl),
          modifier = Modifier.fillMaxWidth().testTag("result_success_card"),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
          ) {
            // Checkmark badge + subtle <1s confetti burst
            Box(
              modifier =
                Modifier
                  .size(AppSpacing.huge * 2)
                  .progressToResultMorph(tool.id),
              contentAlignment = Alignment.Center,
            ) {
              if (!reduceMotion && confettiProgress.value > 0f && confettiProgress.value < 1f) {
                val p = confettiProgress.value
                val burstColors = listOf(accent.gradientStart, accent.gradientEnd, BrandEmerald, BrandAmberStar, BrandCoralDark)
                Canvas(modifier = Modifier.fillMaxSize()) {
                  val count = 12
                  val maxR = size.minDimension * 0.48f
                  for (i in 0 until count) {
                    val angle = (2.0 * PI * i / count).toFloat()
                    val dist = maxR * (0.35f + p * 0.65f)
                    val cx = center.x + cos(angle) * dist
                    val cy = center.y + sin(angle) * dist
                    val alpha = (1f - p).coerceIn(0f, 1f)
                    drawCircle(
                      color = burstColors[i % burstColors.size].copy(alpha = alpha),
                      radius = (5f * (1f - p * 0.4f)).coerceAtLeast(2f),
                      center = Offset(cx, cy),
                    )
                  }
                }
              }

              Box(
                modifier =
                  Modifier
                    .size(AppSpacing.glyphLg)
                    .graphicsLayer {
                      scaleX = checkScale.value
                      scaleY = checkScale.value
                    }
                    .clip(CircleShape)
                    .background(accent.gradientBrush),
                contentAlignment = Alignment.Center,
              ) {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = "Success",
                  tint = accent.onGradient,
                  modifier = Modifier.size(AppSpacing.iconXl),
                )
              }
            }

            Column(
              horizontalAlignment = Alignment.CenterHorizontally,
              verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            ) {
              Text(
                text = "Document ready",
                style = MaterialTheme.typography.headlineMedium,
                color = MaterialTheme.colorScheme.onSurface,
              )
              Text(
                text = result.summary.ifBlank { primaryFile?.name.orEmpty() },
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                textAlign = TextAlign.Center,
              )
            }

            if (primaryFile != null) {
              // File size & savings pill with RollingNumber
              val outBytes = primaryFile.length()
              val savedPct =
                if (inputTotalBytes > 0L && outBytes in 1L until inputTotalBytes) {
                  (((inputTotalBytes - outBytes).toDouble() / inputTotalBytes.toDouble()) * 100.0).roundToInt()
                } else {
                  0
                }
              Row(
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Surface(
                  shape = AppShapes.pill,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                ) {
                  RollingNumber(
                    text = formatFileSize(outBytes),
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
                  )
                }
                if (savedPct > 0) {
                  Surface(
                    shape = AppShapes.pill,
                    color = BrandEmerald.copy(alpha = 0.18f),
                  ) {
                    RollingNumber(
                      value = -savedPct,
                      suffix = "%",
                      style = MaterialTheme.typography.labelLarge,
                      color = BrandEmerald,
                      modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
                    )
                  }
                }
              }

              // Output PDF preview scaling from 0.8f with tap-to-open viewer
              if (result.primaryMimeType == "application/pdf") {
                var previewBmp by remember(primaryFile.absolutePath) { mutableStateOf<Bitmap?>(null) }
                var previewLoading by remember(primaryFile.absolutePath) { mutableStateOf(true) }
                val previewScale = remember(primaryFile.absolutePath) { Animatable(if (reduceMotion) 1f else 0.8f) }

                LaunchedEffect(primaryFile.absolutePath) {
                  previewLoading = true
                  previewBmp = pdfRepository.renderPageThumbnail(primaryFile, 0, targetWidthPx = 480)
                  previewLoading = false
                  if (!reduceMotion) {
                    previewScale.animateTo(1f, MotionSpec.springPlayful(false))
                  } else {
                    previewScale.snapTo(1f)
                  }
                }

                SkeletonCrossfade(
                  isLoading = previewLoading,
                  skeleton = { ResultPreviewSkeleton() },
                ) {
                  previewBmp?.let { bmp ->
                    if (!bmp.isRecycled) {
                      Surface(
                        shape = AppShapes.card,
                        color = PdfPaperWhite,
                        shadowElevation = GlassElevation.RAISED.shadowDp,
                        modifier =
                          Modifier
                            .fillMaxWidth()
                            .height(AppSpacing.huge * 4 + AppSpacing.xl)
                            .graphicsLayer {
                              scaleX = previewScale.value
                              scaleY = previewScale.value
                            }
                            .fileSharedBounds(primaryFile.absolutePath)
                            .clip(AppShapes.card)
                            .clickable { onPreviewPdf(primaryFile) }
                            .testTag("result_preview_card"),
                      ) {
                        Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize()) {
                          Image(
                            bitmap = bmp.asImageBitmap(),
                            contentDescription = "Output PDF preview, tap to open viewer",
                            contentScale = ContentScale.Fit,
                            modifier = Modifier.fillMaxSize().aspectRatio(0.74f),
                          )
                        }
                      }
                    }
                  }
                }
              }

              Text(
                text = primaryFile.name,
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )

              // Von Restorff: ONE filled primary CTA ("Save to…")
              PrimaryButton(
                text = "Save to…",
                icon = Icons.Rounded.Download,
                onClick = { onSaveToSaf(primaryFile) },
                categoryAccent = accent,
                modifier = Modifier.fillMaxWidth().staggeredEntrance(0).testTag("result_save_button"),
              )

              // Staggered secondary tonal actions (Open, Share, Use in tool)
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
              ) {
                TonalButton(
                  text = "Open",
                  icon = Icons.AutoMirrored.Rounded.OpenInNew,
                  onClick = { onOpen(primaryFile, result.primaryMimeType) },
                  modifier = Modifier.weight(1f).staggeredEntrance(1).testTag("result_open_button"),
                )
                TonalButton(
                  text = "Share",
                  icon = Icons.Rounded.Share,
                  onClick = { onShare(primaryFile, result.primaryMimeType) },
                  modifier = Modifier.weight(1f).staggeredEntrance(2).testTag("result_share_button"),
                )
              }

              if (result.primaryMimeType == "application/pdf") {
                TonalButton(
                  text = "Use in another tool",
                  icon = Icons.Rounded.SwapHoriz,
                  onClick = { onUseInAnotherTool(primaryFile) },
                  modifier = Modifier.fillMaxWidth().staggeredEntrance(3).testTag("result_chain_button"),
                )
              }
            }
          }
        }
      }

      is PdfWorkState.Failed -> {
        ErrorState(
          headline = "Could not complete operation",
          cause = workState.error.message,
          retryLabel = "Back to options",
          onRetry = onRetry,
          retryTestTag = "result_error_card",
        )
        errorExtraContent()
      }

      else -> {
        EmptyState(
          headline = "Operation cancelled",
          body = "No changes were saved. You can adjust your options and run again anytime.",
          icon = Icons.Rounded.Cancel,
          actionLabel = "Back to options",
          onAction = onRetry,
        )
      }
    }

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@Composable
internal fun WorkflowStepBar(
  currentStep: Int,
  accent: CategoryAccent,
) {
  val reduceMotion = LocalReduceMotion.current
  val labels = listOf(
    stringResource(R.string.step_pick_files),
    stringResource(R.string.step_options),
    stringResource(R.string.step_process),
    stringResource(R.string.step_result),
  )
  val targetFraction = ((currentStep + 1) / 4f).coerceIn(0.25f, 1f)
  val animatedFraction by animateFloatAsState(
    targetValue = targetFraction,
    animationSpec = MotionSpec.heroSpec(reduceMotion),
    label = "workflowStepBarFraction",
  )

  Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      labels.forEachIndexed { idx, label ->
        Text(
          text = label,
          style = MaterialTheme.typography.labelSmall,
          color =
            if (idx <= currentStep) accent.iconTint
            else MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Box(
      modifier =
        Modifier
          .fillMaxWidth()
          .height(AppSpacing.xs)
          .clip(AppShapes.pill)
          .background(MaterialTheme.colorScheme.surfaceContainerHighest),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth(animatedFraction)
            .height(AppSpacing.xs)
            .clip(AppShapes.pill)
            .background(accent.gradientBrush),
      )
    }
  }
}
