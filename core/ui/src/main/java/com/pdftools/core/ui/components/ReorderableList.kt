package com.pdftools.core.ui.components

import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.gestures.detectDragGesturesAfterLongPress
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DragHandle
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.zIndex
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.changeHighlight
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

/**
 * Reusable drag-and-drop reorderable list with:
 * - Anticipation drag lift (scale 1.05x + floating shadow via graphicsLayer)
 * - Rubber-banded drag resistance at the top and bottom edges of the list
 * - 600ms change-blindness highlight when an item moves
 * - Accessible 48dp Move Up / Move Down / Remove controls
 */
@Composable
fun <T> ReorderableList(
  items: List<T>,
  keySelector: (T) -> Any,
  onMove: (fromIndex: Int, toIndex: Int) -> Unit,
  onRemove: ((index: Int) -> Unit)? = null,
  modifier: Modifier = Modifier,
  itemContent: @Composable RowScope.(index: Int, item: T) -> Unit,
) {
  val reduceMotion = LocalReduceMotion.current
  val haptic = LocalHapticFeedback.current
  var draggedIndex by remember { mutableIntStateOf(-1) }
  var dragOffsetY by remember { mutableFloatStateOf(0f) }

  Column(
    modifier = modifier.fillMaxWidth().testTag("reorderable_list"),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
  ) {
    items.forEachIndexed { index, item ->
      val isDragging = draggedIndex == index
      val liftScale by animateFloatAsState(
        targetValue = if (isDragging && !reduceMotion) MotionSpec.Exaggeration.DRAG_LIFT_SCALE else 1f,
        animationSpec = MotionSpec.springSnappy(reduceMotion),
        label = "reorderLift_$index",
      )
      val effectiveOffset =
        if (!isDragging) {
          0f
        } else if ((index == 0 && dragOffsetY < 0f) || (index == items.lastIndex && dragOffsetY > 0f)) {
          MotionSpec.rubberBandOffset(dragOffsetY, 360f, reduceMotion)
        } else {
          dragOffsetY
        }

      Surface(
        shape = AppShapes.input,
        color =
          if (isDragging) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.42f)
          else MaterialTheme.colorScheme.surfaceContainer,
        border =
          if (isDragging) BorderStroke(AppSpacing.stroke, MaterialTheme.colorScheme.primary)
          else BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = if (isDragging) GlassElevation.FLOATING.shadowDp else GlassElevation.FLAT.shadowDp,
        modifier =
          Modifier
            .fillMaxWidth()
            .zIndex(if (isDragging) 2f else 0f)
            .changeHighlight(index, MaterialTheme.colorScheme.primary)
            .graphicsLayer {
              translationY = effectiveOffset
              scaleX = liftScale
              scaleY = liftScale
            }
            .pointerInput(keySelector(item), items.size) {
              detectDragGesturesAfterLongPress(
                onDragStart = {
                  haptic.performHapticFeedback(HapticFeedbackType.LongPress)
                  draggedIndex = index
                  dragOffsetY = 0f
                },
                onDragEnd = {
                  draggedIndex = -1
                  dragOffsetY = 0f
                },
                onDragCancel = {
                  draggedIndex = -1
                  dragOffsetY = 0f
                },
                onDrag = { change, dragAmount ->
                  change.consume()
                  dragOffsetY += dragAmount.y
                  val thresholdPx = 72f
                  if (dragOffsetY > thresholdPx && draggedIndex in 0 until items.lastIndex) {
                    val next = draggedIndex + 1
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onMove(draggedIndex, next)
                    draggedIndex = next
                    dragOffsetY = 0f
                  } else if (dragOffsetY < -thresholdPx && draggedIndex > 0) {
                    val prev = draggedIndex - 1
                    haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                    onMove(draggedIndex, prev)
                    draggedIndex = prev
                    dragOffsetY = 0f
                  }
                },
              )
            },
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(
            imageVector = Icons.Rounded.DragHandle,
            contentDescription = "Long press and drag to reorder",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(end = AppSpacing.sm),
          )
          itemContent(index, item)
          if (items.size > 1) {
            IconButton(
              enabled = index > 0,
              onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onMove(index, index - 1)
              },
              modifier = Modifier.size(AppSpacing.minTouchTarget),
            ) {
              Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up")
            }
            IconButton(
              enabled = index < items.lastIndex,
              onClick = {
                haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                onMove(index, index + 1)
              },
              modifier = Modifier.size(AppSpacing.minTouchTarget),
            ) {
              Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down")
            }
          }
          if (onRemove != null) {
            IconButton(
              onClick = { onRemove(index) },
              modifier = Modifier.size(AppSpacing.minTouchTarget),
            ) {
              Icon(
                Icons.Rounded.Close,
                contentDescription = "Remove item",
                tint = MaterialTheme.colorScheme.error,
              )
            }
          }
        }
      }
    }
  }
}
