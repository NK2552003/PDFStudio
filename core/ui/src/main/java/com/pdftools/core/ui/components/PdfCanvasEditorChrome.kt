package com.pdftools.core.ui.components

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.ZoomOutMap
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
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
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.changeHighlight
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.PdfPaperWhite
import kotlinx.coroutines.launch

/**
 * Shared interactive PDF canvas frame for Edit, Annotate, Sign, Redact, and Crop screens:
 * - Pinch-zoom (1x..4x) with rubber-banded zoom limits and quick reset button
 * - Optional floating context menu pill that animates into view above/near active selections
 * - Bottom-anchored frosted glass toolbar in the thumb zone (Fitts's law, 48dp touch targets)
 * - Undo/Redo affordances with 600ms change-blindness highlight pulses
 */
@Composable
fun PdfCanvasEditorFrame(
  currentPage: Int,
  pageCount: Int,
  onPreviousPage: () -> Unit,
  onNextPage: () -> Unit,
  modifier: Modifier = Modifier,
  aspectRatio: Float = 0.75f,
  enablePinchZoom: Boolean = true,
  canUndo: Boolean = false,
  canRedo: Boolean = false,
  undoChangeKey: Any? = null,
  onUndo: (() -> Unit)? = null,
  onRedo: (() -> Unit)? = null,
  showFloatingSelectionMenu: Boolean = false,
  floatingSelectionMenu: (@Composable RowScope.() -> Unit)? = null,
  toolbarExtraActions: (@Composable RowScope.() -> Unit)? = null,
  canvasContent: @Composable BoxScope.() -> Unit,
) {
  val reduceMotion = LocalReduceMotion.current
  val isDark = LocalIsDarkTheme.current
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()

  val zoomAnim = remember { Animatable(1f) }
  var panOffset by remember { mutableStateOf(Offset.Zero) }

  // Spring back from rubber-banded overscale
  LaunchedEffect(zoomAnim.isRunning, zoomAnim.value) {
    if (!zoomAnim.isRunning && (zoomAnim.value < 1f || zoomAnim.value > 4f)) {
      zoomAnim.animateTo(zoomAnim.value.coerceIn(1f, 4f), MotionSpec.springSnappy(reduceMotion))
    }
  }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    // Document paper canvas with pinch-zoom + floating selection menu
    Surface(
      shape = AppShapes.card,
      color = PdfPaperWhite,
      shadowElevation = GlassElevation.RAISED.shadowDp,
      border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
      modifier =
        Modifier
          .fillMaxWidth()
          .aspectRatio(aspectRatio)
          .clip(AppShapes.card)
          .changeHighlight(undoChangeKey, MaterialTheme.colorScheme.primary)
          .testTag("pdf_canvas_editor_surface"),
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        Box(
          modifier =
            Modifier
              .fillMaxSize()
              .then(
                if (enablePinchZoom) {
                  Modifier.pointerInput(Unit) {
                    detectTransformGestures { _, pan, zoom, _ ->
                      if (zoom != 1f || zoomAnim.value > 1.02f) {
                        scope.launch {
                          val rawNext = zoomAnim.value * zoom
                          val clamped =
                            when {
                              rawNext < 1f ->
                                1f + MotionSpec.rubberBandOffset(rawNext - 1f, 1f, reduceMotion) * 0.25f
                              rawNext > 4f ->
                                4f + MotionSpec.rubberBandOffset(rawNext - 4f, 4f, reduceMotion) * 0.25f
                              else -> rawNext
                            }
                          zoomAnim.snapTo(clamped.coerceIn(0.85f, 4.35f))
                          panOffset = if (zoomAnim.value > 1.04f) panOffset + pan else Offset.Zero
                        }
                      }
                    }
                  }
                } else {
                  Modifier
                }
              )
              .graphicsLayer {
                scaleX = zoomAnim.value
                scaleY = zoomAnim.value
                translationX = panOffset.x
                translationY = panOffset.y
              },
          content = canvasContent,
        )

        // Floating context menu pill near selection
        if (floatingSelectionMenu != null) {
          androidx.compose.animation.AnimatedVisibility(
            visible = showFloatingSelectionMenu,
            enter =
              fadeIn(MotionSpec.enterSpec(reduceMotion)) +
                scaleIn(MotionSpec.springSnappy(reduceMotion), initialScale = 0.9f),
            exit =
              fadeOut(MotionSpec.exitSpec(reduceMotion)) +
                scaleOut(MotionSpec.exitSpec(reduceMotion), targetScale = 0.92f),
            modifier =
              Modifier
                .align(Alignment.TopCenter)
                .padding(top = AppSpacing.md),
          ) {
            Surface(
              shape = AppShapes.pill,
              color =
                MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                  alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
                ),
              border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
              shadowElevation = GlassElevation.FLOATING.shadowDp,
              modifier = Modifier.testTag("canvas_floating_context_menu"),
            ) {
              Row(
                modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                content = floatingSelectionMenu,
              )
            }
          }
        }

        // Quick reset zoom pill when zoomed in
        if (zoomAnim.value > 1.04f) {
          Surface(
            shape = AppShapes.pill,
            color =
              MaterialTheme.colorScheme.surfaceContainerHigh.copy(
                alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
              ),
            shadowElevation = GlassElevation.RAISED.shadowDp,
            modifier = Modifier.align(Alignment.BottomEnd).padding(AppSpacing.sm),
          ) {
            IconButton(
              onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                scope.launch {
                  zoomAnim.animateTo(1f, MotionSpec.springSnappy(reduceMotion))
                  panOffset = Offset.Zero
                }
              },
              modifier = Modifier.size(AppSpacing.minTouchTarget),
            ) {
              Icon(Icons.Rounded.ZoomOutMap, contentDescription = "Reset canvas zoom")
            }
          }
        }
      }
    }

    // Bottom frosted-glass editor toolbar in thumb zone (Fitts's law)
    Surface(
      shape = AppShapes.card,
      color =
        MaterialTheme.colorScheme.surfaceContainerLow.copy(
          alpha = if (isDark) GlassElevation.RAISED.darkGlassAlpha else GlassElevation.RAISED.lightGlassAlpha,
        ),
      border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
      shadowElevation = GlassElevation.RAISED.shadowDp,
      modifier = Modifier.fillMaxWidth().testTag("canvas_bottom_toolbar"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        // Page stepper
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          IconButton(
            enabled = currentPage > 0,
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onPreviousPage()
            },
            modifier = Modifier.size(AppSpacing.minTouchTarget),
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Previous page")
          }
          RollingNumber(
            text = "${currentPage + 1} / ${pageCount.coerceAtLeast(1)}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          IconButton(
            enabled = currentPage < pageCount - 1,
            onClick = {
              haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
              onNextPage()
            },
            modifier = Modifier.size(AppSpacing.minTouchTarget),
          ) {
            Icon(Icons.AutoMirrored.Rounded.ArrowForward, contentDescription = "Next page")
          }
        }

        // Undo / Redo + custom tool actions
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          if (onUndo != null) {
            IconButton(
              enabled = canUndo,
              onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onUndo()
              },
              modifier = Modifier.size(AppSpacing.minTouchTarget),
            ) {
              Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
            }
          }
          if (onRedo != null) {
            IconButton(
              enabled = canRedo,
              onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onRedo()
              },
              modifier = Modifier.size(AppSpacing.minTouchTarget),
            ) {
              Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
            }
          }
          toolbarExtraActions?.invoke(this)
        }
      }
    }
  }
}
