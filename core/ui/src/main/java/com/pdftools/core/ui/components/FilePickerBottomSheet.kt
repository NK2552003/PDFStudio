package com.pdftools.core.ui.components

import android.net.Uri
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.pdftools.core.data.local.RecentFileEntity
import com.pdftools.core.ui.R
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.rubberBand
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Frosted-glass File Picker bottom sheet (28dp radius, scrim fade, rubber-banded drag handle bounce):
 * - Skeleton crossfade on initial open
 * - Recents shown first for one-tap reuse
 * - Selected files displayed as reorderable FilePills with rolling total file size
 * - Full-width SAF device file picker + Continue button in thumb zone
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun FilePickerBottomSheet(
  selectedFiles: List<SelectedFileItem>,
  recentFiles: List<RecentFileEntity>,
  allowMultiFile: Boolean,
  supportsReorder: Boolean,
  onBrowseDevice: () -> Unit,
  onPickRecentUri: (Uri) -> Unit,
  onRemoveFile: (Int) -> Unit,
  onMoveFile: (Int, Int) -> Unit,
  onContinue: () -> Unit,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current
  val scope = rememberCoroutineScope()

  // Anticipation: brief preview bounce on sheet handle when presented
  val handleBounce = remember { Animatable(0f) }
  var isHydrating by remember { mutableStateOf(true) }
  var overscrollDragPx by remember { mutableFloatStateOf(0f) }

  LaunchedEffect(Unit) {
    if (!reduceMotion) {
      handleBounce.animateTo(-6f, MotionSpec.springSnappy(false))
      handleBounce.animateTo(0f, MotionSpec.springPlayful(false))
    }
    delay(MotionSpec.Skeleton.MIN_DISPLAY_MS)
    isHydrating = false
  }

  val totalBytes = remember(selectedFiles) { selectedFiles.sumOf { it.sizeBytes } }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    shape = AppShapes.sheet,
    containerColor =
      MaterialTheme.colorScheme.surfaceContainerLow.copy(
        alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
      ),
    scrimColor = Color.Black.copy(alpha = if (isDark) 0.62f else 0.42f),
    dragHandle = {
      Box(
        modifier =
          Modifier
            .padding(top = AppSpacing.md, bottom = AppSpacing.sm)
            .graphicsLayer { translationY = handleBounce.value }
            .size(width = AppSpacing.sheetHandleWidth, height = AppSpacing.sheetHandleHeight)
            .clip(AppShapes.pill)
            .background(MaterialTheme.colorScheme.outline),
      )
    },
    modifier = modifier.testTag("file_picker_bottom_sheet"),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .rubberBand(overscrollPx = overscrollDragPx, viewportPx = 900f, vertical = true)
          .pointerInput(Unit) {
            detectVerticalDragGestures(
              onDragEnd = {
                scope.launch { overscrollDragPx = 0f }
              },
              onDragCancel = { overscrollDragPx = 0f },
              onVerticalDrag = { _, dragAmount ->
                if (dragAmount < 0f) {
                  overscrollDragPx = (overscrollDragPx + dragAmount).coerceAtLeast(-220f)
                }
              },
            )
          }
          .padding(horizontal = AppSpacing.screenHorizontalPhone)
          .padding(bottom = AppSpacing.lg),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.action_pick_files),
            style = MaterialTheme.typography.headlineMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text =
              if (allowMultiFile) "Pick from recents or browse device storage"
              else "Select a document from recents or device storage",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        if (selectedFiles.isNotEmpty()) {
          Surface(
            shape = AppShapes.pill,
            color = MaterialTheme.colorScheme.primaryContainer,
          ) {
            RollingNumber(
              text = "${selectedFiles.size} • ${formatFileSize(totalBytes)}",
              style = MaterialTheme.typography.labelMedium,
              color = MaterialTheme.colorScheme.onPrimaryContainer,
              modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
            )
          }
        }
      }

      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(max = AppSpacing.huge * 7)
            .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        SkeletonCrossfade(
          isLoading = isHydrating,
          skeleton = { RecentListSkeleton(count = 3) },
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            // Selected files as reorderable FilePills
            if (selectedFiles.isNotEmpty()) {
              SectionHeader(title = "Selected files", count = selectedFiles.size)
              if (supportsReorder && selectedFiles.size > 1) {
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
                    )
                    RollingNumber(
                      text = formatFileSize(item.sizeBytes),
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }
              } else {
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

            // Recent files first for quick re-use
            if (recentFiles.isNotEmpty()) {
              SectionHeader(title = "Recent documents", count = recentFiles.size)
              recentFiles.take(6).forEachIndexed { idx, recent ->
                GlassCard(
                  elevation = GlassElevation.FLAT,
                  borderColor = MaterialTheme.colorScheme.outlineVariant,
                  onClick = { onPickRecentUri(Uri.parse(recent.uriString)) },
                  modifier = Modifier.fillMaxWidth().staggeredEntrance(idx),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.History,
                      contentDescription = null,
                      tint = MaterialTheme.colorScheme.primary,
                      modifier = Modifier.size(AppSpacing.iconLg),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = recent.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        color = MaterialTheme.colorScheme.onSurface,
                        maxLines = 1,
                      )
                      Text(
                        text = "${formatFileSize(recent.fileSizeBytes)} • ${formatTimestamp(recent.lastOpenedAtMillis)}",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                      )
                    }
                  }
                }
              }
            } else if (selectedFiles.isEmpty()) {
              EmptyState(
                headline = "No recent files yet",
                body = "Browse your device storage using Android's secure file picker.",
                icon = Icons.Rounded.FolderOpen,
              )
            }
          }
        }
      }

      // Bottom thumb-zone actions (Von Restorff: single primary CTA)
      if (selectedFiles.isEmpty()) {
        PrimaryButton(
          text = stringResource(R.string.action_pick_files),
          icon = Icons.Rounded.UploadFile,
          onClick = onBrowseDevice,
          modifier = Modifier.fillMaxWidth().testTag("sheet_browse_device_button"),
        )
      } else {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          if (allowMultiFile) {
            TonalButton(
              text = stringResource(R.string.action_add_more_files),
              icon = Icons.Rounded.UploadFile,
              onClick = onBrowseDevice,
              modifier = Modifier.fillMaxWidth().testTag("sheet_add_more_button"),
            )
          }
          PrimaryButton(
            text = stringResource(R.string.action_continue_options),
            onClick = {
              onDismiss()
              onContinue()
            },
            modifier = Modifier.fillMaxWidth().testTag("sheet_continue_button"),
          )
        }
      }
    }
  }
}
