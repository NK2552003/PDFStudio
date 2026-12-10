package com.pdftools.feature.home

import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.data.local.HistoryEntity
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.AppToastBanner
import com.pdftools.core.ui.components.EmptyState
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PdfViewerDialog
import com.pdftools.core.ui.components.RecentListSkeleton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SkeletonCrossfade
import com.pdftools.core.ui.components.SquircleToolGlyph
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.components.formatTimestamp
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.fileSharedBounds
import com.pdftools.core.ui.motion.rememberTunedFlingBehavior
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale

private enum class HistoryTab { OUTPUTS, RECENTS }

@Composable
fun HistoryScreen(
  uiState: HomeUiState,
  pdfRepository: PdfRepository,
  onNavigateBack: () -> Unit,
  onDeleteHistoryItem: (Long) -> Unit,
  onRestoreHistoryItem: (HistoryEntity) -> Unit,
  onClearHistory: () -> Unit,
  onClearRecentFiles: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val flingBehavior = rememberTunedFlingBehavior(lowFriction = false)
  var selectedTab by remember { mutableStateOf(HistoryTab.OUTPUTS) }
  var isHydrating by remember { mutableStateOf(true) }
  var deletedItemForUndo by remember { mutableStateOf<HistoryEntity?>(null) }
  var viewerTarget by remember { mutableStateOf<Pair<File, String>?>(null) }

  LaunchedEffect(Unit) {
    delay(MotionSpec.Skeleton.MIN_DISPLAY_MS)
    isHydrating = false
  }

  viewerTarget?.let { (file, name) ->
    PdfViewerDialog(
      file = file,
      displayName = name,
      pdfRepository = pdfRepository,
      onDismiss = { viewerTarget = null },
    )
  }

  val totalCount =
    if (selectedTab == HistoryTab.OUTPUTS) uiState.historyItems.size else uiState.recentFiles.size

  PredictiveBackContainer(onBack = onNavigateBack, modifier = modifier) {
    ScreenScaffold(
      title = stringResource(R.string.history_title),
      largeCollapsingTitle = true,
      onNavigateBack = onNavigateBack,
      backTestTag = "history_back_button",
      actions = {
        Surface(
          shape = AppShapes.pill,
          color = MaterialTheme.colorScheme.primaryContainer,
          modifier = Modifier.padding(end = AppSpacing.sm),
        ) {
          RollingNumber(
            value = totalCount,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
          )
        }
        if (totalCount > 0) {
          TextButton(
            onClick = { if (selectedTab == HistoryTab.OUTPUTS) onClearHistory() else onClearRecentFiles() },
            modifier = Modifier.testTag("history_clear_all"),
          ) {
            Text(text = stringResource(R.string.clear_history), color = MaterialTheme.colorScheme.error)
          }
        }
      },
    ) { innerPadding, horizontalPadding ->
      Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        Column(
          modifier = Modifier.fillMaxSize().padding(horizontal = horizontalPadding),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
        ) {
          val outputsTabLabel = stringResource(R.string.outputs_tab)
          val recentsTabLabel = stringResource(R.string.recent_files_tab)
          SegmentedControl(
            options = HistoryTab.entries,
            selected = selectedTab,
            onSelect = { selectedTab = it },
            labelFor = { tab ->
              when (tab) {
                HistoryTab.OUTPUTS -> outputsTabLabel
                HistoryTab.RECENTS -> recentsTabLabel
              }
            },
            testTagPrefix = "history_tab",
          )

          SkeletonCrossfade(
            isLoading = isHydrating,
            skeleton = { RecentListSkeleton(count = 5) },
            modifier = Modifier.weight(1f),
          ) {
            if (selectedTab == HistoryTab.OUTPUTS) {
              if (uiState.historyItems.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                  EmptyState(
                    headline = stringResource(R.string.history_empty_title),
                    body = stringResource(R.string.history_empty_body),
                    icon = Icons.Rounded.FolderOpen,
                    actionLabel = "Explore tools",
                    onAction = onNavigateBack,
                  )
                }
              } else {
                val grouped = remember(uiState.historyItems) {
                  uiState.historyItems.groupBy { dayGroupLabel(it.createdAtMillis) }
                }
                LazyColumn(
                  flingBehavior = flingBehavior,
                  contentPadding = PaddingValues(bottom = AppSpacing.huge),
                  verticalArrangement = Arrangement.spacedBy(AppSpacing.itemGap),
                  modifier = Modifier.fillMaxSize().testTag("history_outputs_list"),
                ) {
                  var runningIdx = 0
                  grouped.forEach { (dayLabel, items) ->
                    item(key = "day_$dayLabel") {
                      SectionHeader(
                        title = dayLabel,
                        count = items.size,
                        modifier = Modifier.padding(top = AppSpacing.md),
                      )
                    }
                    itemsIndexed(items, key = { _, item -> item.id }) { localIdx, item ->
                      val isFirstRow = runningIdx == 0 && localIdx == 0
                      SwipeToDeleteHistoryRow(
                        item = item,
                        showAnticipationNudge = isFirstRow,
                        onOpen = {
                          val file = File(item.outputFilePath)
                          if (file.exists() && item.outputMimeType == "application/pdf") {
                            viewerTarget = file to item.outputFileName
                          }
                        },
                        onDelete = {
                          deletedItemForUndo = item
                          onDeleteHistoryItem(item.id)
                        },
                        modifier = Modifier.animateItem().staggeredEntrance(runningIdx + localIdx),
                      )
                    }
                    runningIdx += items.size
                  }
                }
              }
            } else {
              if (uiState.recentFiles.isEmpty()) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                  EmptyState(
                    headline = stringResource(R.string.history_empty_title),
                    body = stringResource(R.string.history_empty_body),
                    icon = Icons.Rounded.FolderOpen,
                    actionLabel = "Explore tools",
                    onAction = onNavigateBack,
                  )
                }
              } else {
                val grouped = remember(uiState.recentFiles) {
                  uiState.recentFiles.groupBy { dayGroupLabel(it.lastOpenedAtMillis) }
                }
                LazyColumn(
                  flingBehavior = flingBehavior,
                  contentPadding = PaddingValues(bottom = AppSpacing.huge),
                  verticalArrangement = Arrangement.spacedBy(AppSpacing.itemGap),
                  modifier = Modifier.fillMaxSize().testTag("history_recents_list"),
                ) {
                  var runningIdx = 0
                  grouped.forEach { (dayLabel, files) ->
                    item(key = "recent_day_$dayLabel") {
                      SectionHeader(
                        title = dayLabel,
                        count = files.size,
                        modifier = Modifier.padding(top = AppSpacing.md),
                      )
                    }
                    itemsIndexed(files, key = { _, f -> f.uriString }) { idx, file ->
                      GlassCard(
                        elevation = GlassElevation.FLAT,
                        modifier =
                          Modifier
                            .fillMaxWidth()
                            .animateItem()
                            .staggeredEntrance(runningIdx + idx),
                      ) {
                        Row(
                          verticalAlignment = Alignment.CenterVertically,
                          horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                        ) {
                          SquircleToolGlyph(
                            icon = Icons.Rounded.FolderOpen,
                            accent = categoryAccentFor(ToolCategory.ORGANIZE, isDark),
                            boxSize = AppSpacing.glyphSm,
                            iconSize = AppSpacing.iconMd,
                          )
                          Column(modifier = Modifier.weight(1f)) {
                            Text(
                              text = file.displayName,
                              style = MaterialTheme.typography.titleSmall,
                              maxLines = 1,
                              overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                              text = "${formatFileSize(file.fileSizeBytes)} • ${formatTimestamp(file.lastOpenedAtMillis)}",
                              style = MaterialTheme.typography.bodySmall,
                              color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                          }
                        }
                      }
                    }
                    runningIdx += files.size
                  }
                }
              }
            }
          }
        }

        // Undo toast banner for swipe-deleted history items
        AppToastBanner(
          message = deletedItemForUndo?.let { "Removed ${it.outputFileName}" },
          actionLabel = "Undo",
          onAction = {
            deletedItemForUndo?.let(onRestoreHistoryItem)
            deletedItemForUndo = null
          },
          onDismiss = { deletedItemForUndo = null },
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
        )
      }
    }
  }
}

/**
 * Swipe-to-delete history card with:
 * - Anticipation 8dp nudge on first appearance to hint swipe affordance
 * - Rubber-banded horizontal swipe drag
 * - Shared bounds for opening the PDF in the in-app viewer
 */
@Composable
private fun SwipeToDeleteHistoryRow(
  item: HistoryEntity,
  showAnticipationNudge: Boolean,
  onOpen: () -> Unit,
  onDelete: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current
  val density = LocalDensity.current
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val dragOffsetX = remember { Animatable(0f) }
  val nudgePx = with(density) { MotionSpec.Exaggeration.SWIPE_NUDGE_DP.toPx() }
  val deleteThresholdPx = with(density) { (AppSpacing.huge * 2).toPx() }

  LaunchedEffect(showAnticipationNudge) {
    if (showAnticipationNudge && !reduceMotion) {
      delay(360)
      dragOffsetX.animateTo(-nudgePx, MotionSpec.springSnappy(false))
      dragOffsetX.animateTo(0f, MotionSpec.springPlayful(false))
    }
  }

  Box(modifier = modifier.fillMaxWidth().clip(AppShapes.card)) {
    // Destructive background reveal
    Box(
      modifier =
        Modifier
          .matchParentSize()
          .background(MaterialTheme.colorScheme.errorContainer)
          .padding(horizontal = AppSpacing.lg),
      contentAlignment = Alignment.CenterEnd,
    ) {
      Icon(
        imageVector = Icons.Rounded.DeleteOutline,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onErrorContainer,
      )
    }

    GlassCard(
      elevation = GlassElevation.FLAT,
      onClick = onOpen,
      modifier =
        Modifier
          .fillMaxWidth()
          .fileSharedBounds(item.outputFilePath)
          .graphicsLayer {
            val raw = dragOffsetX.value
            translationX =
              if (raw > 0f) MotionSpec.rubberBandOffset(raw, 400f, reduceMotion)
              else raw
          }
          .pointerInput(item.id) {
            detectHorizontalDragGestures(
              onDragEnd = {
                scope.launch {
                  if (dragOffsetX.value < -deleteThresholdPx) {
                    haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                    onDelete()
                  } else {
                    dragOffsetX.animateTo(0f, MotionSpec.springSnappy(reduceMotion))
                  }
                }
              },
              onDragCancel = {
                scope.launch { dragOffsetX.animateTo(0f, MotionSpec.springSnappy(reduceMotion)) }
              },
              onHorizontalDrag = { _, dragAmount ->
                scope.launch {
                  dragOffsetX.snapTo((dragOffsetX.value + dragAmount).coerceIn(-deleteThresholdPx * 1.4f, 60f))
                }
              },
            )
          },
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        SquircleToolGlyph(
          icon = Icons.Rounded.Description,
          accent = categoryAccentFor(ToolCategory.FREQUENTLY_USED, isDark),
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
        )
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = item.outputFileName,
            style = MaterialTheme.typography.titleSmall,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          Text(
            text =
              "${stringResource(ToolStrings.toolTitleRes(item.toolId))} • " +
                "${formatFileSize(item.fileSizeBytes)} • ${formatTimestamp(item.createdAtMillis)}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(
          onClick = onDelete,
          modifier = Modifier.size(AppSpacing.minTouchTarget),
        ) {
          Icon(
            imageVector = Icons.Rounded.DeleteOutline,
            contentDescription = stringResource(R.string.action_delete),
            tint = MaterialTheme.colorScheme.error,
          )
        }
      }
    }
  }
}

private fun dayGroupLabel(timestampMs: Long): String {
  val now = Calendar.getInstance()
  val target = Calendar.getInstance().apply { timeInMillis = timestampMs }
  val sameYear = now.get(Calendar.YEAR) == target.get(Calendar.YEAR)
  val dayDiff = now.get(Calendar.DAY_OF_YEAR) - target.get(Calendar.DAY_OF_YEAR)
  return when {
    sameYear && dayDiff == 0 -> "Today"
    sameYear && dayDiff == 1 -> "Yesterday"
    else -> SimpleDateFormat("MMM d, yyyy", Locale.getDefault()).format(Date(timestampMs))
  }
}
