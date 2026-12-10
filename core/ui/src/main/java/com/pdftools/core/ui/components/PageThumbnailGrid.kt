package com.pdftools.core.ui.components

import android.graphics.Bitmap
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.changeHighlight
import com.pdftools.core.ui.motion.pageSharedBounds
import com.pdftools.core.ui.motion.pressScale
import com.pdftools.core.ui.motion.rememberTunedFlingBehavior
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfPaperWhite
import java.io.File

/** Represents one tile in [PageThumbnailGrid], supporting single-PDF and multi-PDF (Assemble) grids. */
data class PageGridItem(
  val key: String,
  val renderableFile: File,
  val pageIndex0: Int,
  val label: String = "Page ${pageIndex0 + 1}",
  val subtitle: String? = null,
  val rotationDegrees: Int = 0,
  val selectionBadge: String? = null,
  val isSelected: Boolean = false,
)

/**
 * High-performance lazy-rendering PDF page thumbnail grid backed by [PdfRepository]:
 * - Skeleton crossfade per tile while decoding
 * - Pauses bitmap decoding during fast flings (`isScrollInProgress`) for 60fps scrolling
 * - Selection-mode header with RollingNumber `"n selected"` readout
 * - Tap zoom affordance opens full-page [PdfViewerDialog] with shared-element morph
 * - Change-blindness 600ms highlight flash on rotation or selection updates
 */
@Composable
fun PageThumbnailGrid(
  items: List<PageGridItem>,
  pdfRepository: PdfRepository,
  onItemClick: (index: Int, item: PageGridItem) -> Unit,
  modifier: Modifier = Modifier,
  columns: Int = 3,
  thumbnailWidthPx: Int = 240,
  onMoveLeft: ((index: Int) -> Unit)? = null,
  onMoveRight: ((index: Int) -> Unit)? = null,
  onDuplicate: ((index: Int) -> Unit)? = null,
  onDelete: ((index: Int) -> Unit)? = null,
  onRotate: ((index: Int) -> Unit)? = null,
) {
  val reduceMotion = LocalReduceMotion.current
  val gridState = rememberLazyGridState()
  val tunedFling = rememberTunedFlingBehavior(lowFriction = true)
  val isScrollingFast by remember { derivedStateOf { gridState.isScrollInProgress } }
  val selectedCount = remember(items) { items.count { it.isSelected } }
  var previewTarget by remember { mutableStateOf<PageGridItem?>(null) }

  previewTarget?.let { target ->
    PdfViewerDialog(
      file = target.renderableFile,
      displayName = target.subtitle ?: target.label,
      pdfRepository = pdfRepository,
      initialPage = target.pageIndex0,
      onDismiss = { previewTarget = null },
    )
  }

  Column(
    modifier = modifier,
    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
  ) {
    AnimatedVisibility(
      visible = selectedCount > 0,
      enter = fadeIn(MotionSpec.enterSpec(reduceMotion)),
      exit = fadeOut(MotionSpec.exitSpec(reduceMotion)),
    ) {
      Surface(
        shape = AppShapes.pill,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.75f),
        border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.primary.copy(alpha = 0.35f)),
        modifier = Modifier.testTag("page_grid_selection_bar"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          RollingNumber(
            value = selectedCount,
            suffix = " selected",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onPrimaryContainer,
          )
        }
      }
    }

    LazyVerticalGrid(
      columns = GridCells.Fixed(columns),
      state = gridState,
      flingBehavior = tunedFling,
      modifier = Modifier.weight(1f).fillMaxWidth().testTag("page_thumbnail_grid"),
      contentPadding = PaddingValues(AppSpacing.xs),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      itemsIndexed(items, key = { _, item -> item.key }) { index, item ->
        PageThumbnailCard(
          item = item,
          index = index,
          totalCount = items.size,
          pdfRepository = pdfRepository,
          thumbnailWidthPx = thumbnailWidthPx,
          pauseDecode = isScrollingFast,
          onClick = { onItemClick(index, item) },
          onPreviewFullPage = { previewTarget = item },
          onMoveLeft = onMoveLeft?.let { fn -> { fn(index) } },
          onMoveRight = onMoveRight?.let { fn -> { fn(index) } },
          onDuplicate = onDuplicate?.let { fn -> { fn(index) } },
          onDelete = onDelete?.let { fn -> { fn(index) } },
          onRotate = onRotate?.let { fn -> { fn(index) } },
          modifier = Modifier.animateItem().staggeredEntrance(index),
        )
      }
    }
  }
}

@Composable
private fun PageThumbnailCard(
  item: PageGridItem,
  index: Int,
  totalCount: Int,
  pdfRepository: PdfRepository,
  thumbnailWidthPx: Int,
  pauseDecode: Boolean,
  onClick: () -> Unit,
  onPreviewFullPage: () -> Unit,
  onMoveLeft: (() -> Unit)?,
  onMoveRight: (() -> Unit)?,
  onDuplicate: (() -> Unit)?,
  onDelete: (() -> Unit)?,
  onRotate: (() -> Unit)?,
  modifier: Modifier = Modifier,
) {
  val haptic = LocalHapticFeedback.current
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()

  var bitmap by remember(item.renderableFile.absolutePath, item.pageIndex0, item.rotationDegrees) {
    mutableStateOf<Bitmap?>(null)
  }
  var loading by remember(item.renderableFile.absolutePath, item.pageIndex0, item.rotationDegrees) {
    mutableStateOf(true)
  }

  LaunchedEffect(item.renderableFile.absolutePath, item.pageIndex0, item.rotationDegrees, pauseDecode) {
    if (!pauseDecode && bitmap == null) {
      loading = true
      bitmap =
        pdfRepository.renderPageThumbnail(
          file = item.renderableFile,
          pageIndex = item.pageIndex0,
          targetWidthPx = thumbnailWidthPx,
          rotationOverrideDegrees = item.rotationDegrees,
        )
      loading = false
    }
  }

  val borderColor =
    if (item.isSelected) MaterialTheme.colorScheme.primary
    else MaterialTheme.colorScheme.outlineVariant

  Surface(
    shape = AppShapes.card,
    color = MaterialTheme.colorScheme.surface,
    border = BorderStroke(if (item.isSelected) AppSpacing.stroke else AppSpacing.hairline, borderColor),
    shadowElevation = if (item.isSelected) GlassElevation.RAISED.shadowDp else GlassElevation.FLAT.shadowDp,
    modifier =
      modifier
        .fillMaxWidth()
        .pressScale(pressed)
        .changeHighlight("${item.isSelected}:${item.rotationDegrees}", MaterialTheme.colorScheme.primary)
        .clip(AppShapes.card)
        .clickable(
          interactionSource = interactionSource,
          indication = androidx.compose.material3.ripple(),
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
          },
        )
        .testTag("page_thumb_${item.pageIndex0}"),
  ) {
    Column(
      modifier = Modifier.padding(AppSpacing.sm),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .aspectRatio(0.74f)
            .pageSharedBounds("${item.renderableFile.absolutePath}_${item.pageIndex0}")
            .clip(AppShapes.input)
            .background(PdfPaperWhite),
        contentAlignment = Alignment.Center,
      ) {
        val bmp = bitmap
        if (bmp != null && !bmp.isRecycled) {
          Image(
            bitmap = bmp.asImageBitmap(),
            contentDescription = item.label,
            contentScale = ContentScale.Fit,
            modifier = Modifier.fillMaxSize(),
          )
        } else if (loading) {
          SkeletonBox(modifier = Modifier.fillMaxSize(), shape = AppShapes.input)
        } else {
          Text(
            text = "${item.pageIndex0 + 1}",
            style = MaterialTheme.typography.titleMedium,
            color = Color.DarkGray,
          )
        }

        // Full-page preview icon (top-start)
        Surface(
          shape = CircleShape,
          color = Color.Black.copy(alpha = 0.45f),
          modifier =
            Modifier
              .align(Alignment.TopStart)
              .padding(AppSpacing.xs)
              .size(AppSpacing.xl)
              .clip(CircleShape)
              .clickable(onClick = onPreviewFullPage),
        ) {
          Box(contentAlignment = Alignment.Center) {
            Icon(
              imageVector = Icons.Rounded.ZoomIn,
              contentDescription = "Preview ${item.label}",
              tint = Color.White,
              modifier = Modifier.size(AppSpacing.iconSm),
            )
          }
        }

        if (item.isSelected || item.selectionBadge != null) {
          Surface(
            shape = CircleShape,
            color = MaterialTheme.colorScheme.primary,
            modifier =
              Modifier
                .align(Alignment.TopEnd)
                .padding(AppSpacing.xs)
                .size(AppSpacing.xl),
          ) {
            Box(contentAlignment = Alignment.Center) {
              if (item.selectionBadge != null) {
                Text(
                  text = item.selectionBadge,
                  style = MaterialTheme.typography.labelSmall,
                  fontWeight = FontWeight.Bold,
                  color = MaterialTheme.colorScheme.onPrimary,
                )
              } else {
                Icon(
                  imageVector = Icons.Rounded.Check,
                  contentDescription = "Selected",
                  tint = MaterialTheme.colorScheme.onPrimary,
                  modifier = Modifier.size(AppSpacing.iconSm),
                )
              }
            }
          }
        }

        if (item.rotationDegrees % 360 != 0) {
          Surface(
            shape = AppShapes.badge,
            color = MaterialTheme.colorScheme.secondaryContainer.copy(alpha = 0.94f),
            modifier = Modifier.align(Alignment.BottomStart).padding(AppSpacing.xs),
          ) {
            Text(
              text = "${((item.rotationDegrees % 360) + 360) % 360}°",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSecondaryContainer,
              modifier = Modifier.padding(horizontal = AppSpacing.xs, vertical = AppSpacing.hairline),
            )
          }
        }
      }

      Text(
        text = item.label,
        style = MaterialTheme.typography.labelMedium,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
      if (!item.subtitle.isNullOrBlank()) {
        Text(
          text = item.subtitle,
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
      }

      if (onMoveLeft != null || onMoveRight != null || onDuplicate != null || onDelete != null || onRotate != null) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceEvenly,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          if (onMoveLeft != null) {
            IconButton(
              onClick = onMoveLeft,
              enabled = index > 0,
              modifier = Modifier.size(AppSpacing.xxl),
            ) {
              Icon(
                Icons.AutoMirrored.Rounded.ArrowBack,
                contentDescription = "Move earlier",
                modifier = Modifier.size(AppSpacing.iconSm),
              )
            }
          }
          if (onMoveRight != null) {
            IconButton(
              onClick = onMoveRight,
              enabled = index < totalCount - 1,
              modifier = Modifier.size(AppSpacing.xxl),
            ) {
              Icon(
                Icons.AutoMirrored.Rounded.ArrowForward,
                contentDescription = "Move later",
                modifier = Modifier.size(AppSpacing.iconSm),
              )
            }
          }
          if (onRotate != null) {
            IconButton(onClick = onRotate, modifier = Modifier.size(AppSpacing.xxl)) {
              Icon(
                Icons.Rounded.RotateRight,
                contentDescription = "Rotate 90°",
                modifier = Modifier.size(AppSpacing.iconSm),
              )
            }
          }
          if (onDuplicate != null) {
            IconButton(onClick = onDuplicate, modifier = Modifier.size(AppSpacing.xxl)) {
              Icon(
                Icons.Rounded.ContentCopy,
                contentDescription = "Duplicate page",
                modifier = Modifier.size(AppSpacing.iconSm),
              )
            }
          }
          if (onDelete != null) {
            IconButton(onClick = onDelete, modifier = Modifier.size(AppSpacing.xxl)) {
              Icon(
                Icons.Rounded.DeleteOutline,
                contentDescription = "Delete page",
                tint = MaterialTheme.colorScheme.error,
                modifier = Modifier.size(AppSpacing.iconSm),
              )
            }
          }
        }
      }
    }
  }
}
