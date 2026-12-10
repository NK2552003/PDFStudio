@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.pdftools.core.ui.motion

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.BoundsTransform
import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionScope
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.graphics.graphicsLayer
import kotlinx.coroutines.CancellationException

/**
 * Provides [SharedTransitionScope] from the root [SharedTransitionLayout] in `PdfToolsNavGraph`.
 */
val LocalSharedTransitionScope = compositionLocalOf<SharedTransitionScope?> { null }

/**
 * Provides the active [AnimatedVisibilityScope] for the current navigation destination or
 * animated content pane so any child composable can participate in shared-element transitions.
 */
val LocalAnimatedVisibilityScope = compositionLocalOf<AnimatedVisibilityScope?> { null }

private fun sharedBoundsTransform(reduceMotion: Boolean): BoundsTransform =
  BoundsTransform { _, _ ->
    MotionSpec.springSnappy(reduceMotion)
  }

/**
 * Shared element morph for a tool's macOS squircle icon tile -> tool screen header glyph.
 */
fun Modifier.toolSharedTile(toolId: String): Modifier = composed {
  val sharedScope = LocalSharedTransitionScope.current
  val animScope = LocalAnimatedVisibilityScope.current
  val reduceMotion = LocalReduceMotion.current
  if (sharedScope != null && animScope != null && !reduceMotion) {
    with(sharedScope) {
      sharedElement(
        state = rememberSharedContentState(key = "tool_tile_$toolId"),
        animatedVisibilityScope = animScope,
        boundsTransform = sharedBoundsTransform(reduceMotion = false),
      )
    }
  } else {
    this
  }
}

/**
 * Shared container bounds morph for a tool tile surface -> tool screen background container.
 */
fun Modifier.toolSharedContainer(toolId: String): Modifier = composed {
  val sharedScope = LocalSharedTransitionScope.current
  val animScope = LocalAnimatedVisibilityScope.current
  val reduceMotion = LocalReduceMotion.current
  if (sharedScope != null && animScope != null && !reduceMotion) {
    with(sharedScope) {
      sharedBounds(
        sharedContentState = rememberSharedContentState(key = "tool_container_$toolId"),
        animatedVisibilityScope = animScope,
        boundsTransform = sharedBoundsTransform(reduceMotion = false),
      )
    }
  } else {
    this
  }
}

/**
 * Shared bounds morph for a FilePill or Recent History row -> PDF Viewer/Reader.
 */
fun Modifier.fileSharedBounds(fileKey: String): Modifier = composed {
  val sharedScope = LocalSharedTransitionScope.current
  val animScope = LocalAnimatedVisibilityScope.current
  val reduceMotion = LocalReduceMotion.current
  if (sharedScope != null && animScope != null && !reduceMotion) {
    with(sharedScope) {
      sharedBounds(
        sharedContentState = rememberSharedContentState(key = "file_viewer_$fileKey"),
        animatedVisibilityScope = animScope,
        boundsTransform = sharedBoundsTransform(reduceMotion = false),
      )
    }
  } else {
    this
  }
}

/**
 * Shared bounds morph for a page thumbnail -> full-page preview.
 */
fun Modifier.pageSharedBounds(pageKey: String): Modifier = composed {
  val sharedScope = LocalSharedTransitionScope.current
  val animScope = LocalAnimatedVisibilityScope.current
  val reduceMotion = LocalReduceMotion.current
  if (sharedScope != null && animScope != null && !reduceMotion) {
    with(sharedScope) {
      sharedBounds(
        sharedContentState = rememberSharedContentState(key = "page_preview_$pageKey"),
        animatedVisibilityScope = animScope,
        boundsTransform = sharedBoundsTransform(reduceMotion = false),
      )
    }
  } else {
    this
  }
}

/**
 * Container transform morph for FAB / Primary button -> Bottom Sheet / Dialog.
 */
fun Modifier.sheetSharedContainer(sheetKey: String): Modifier = composed {
  val sharedScope = LocalSharedTransitionScope.current
  val animScope = LocalAnimatedVisibilityScope.current
  val reduceMotion = LocalReduceMotion.current
  if (sharedScope != null && animScope != null && !reduceMotion) {
    with(sharedScope) {
      sharedBounds(
        sharedContentState = rememberSharedContentState(key = "sheet_container_$sheetKey"),
        animatedVisibilityScope = animScope,
        boundsTransform = sharedBoundsTransform(reduceMotion = false),
      )
    }
  } else {
    this
  }
}

/**
 * Morphs the Progress screen's circular progress ring directly into the Result screen's checkmark badge.
 */
fun Modifier.progressToResultMorph(key: String): Modifier = composed {
  val sharedScope = LocalSharedTransitionScope.current
  val animScope = LocalAnimatedVisibilityScope.current
  val reduceMotion = LocalReduceMotion.current
  if (sharedScope != null && animScope != null && !reduceMotion) {
    with(sharedScope) {
      sharedBounds(
        sharedContentState = rememberSharedContentState(key = "progress_result_$key"),
        animatedVisibilityScope = animScope,
        boundsTransform = BoundsTransform { _, _ -> MotionSpec.springPlayful(reduceMotion = false) },
      )
    }
  } else {
    this
  }
}

/**
 * Wraps a drill-down screen with Android Predictive Back gesture scrubbing:
 * scrubbing back scales & shifts the container via graphicsLayer (interruptible & re-targetable)
 * and springs cleanly back if the user cancels the back gesture.
 */
@Composable
fun PredictiveBackContainer(
  enabled: Boolean = true,
  onBack: () -> Unit,
  modifier: Modifier = Modifier,
  content: @Composable () -> Unit,
) {
  val reduceMotion = LocalReduceMotion.current
  val progressAnim = remember { Animatable(0f) }

  PredictiveBackHandler(enabled = enabled) { backEvents ->
    try {
      backEvents.collect { event ->
        progressAnim.snapTo(event.progress.coerceIn(0f, 1f))
      }
      onBack()
    } catch (_: CancellationException) {
      progressAnim.animateTo(0f, MotionSpec.springSnappy(reduceMotion))
    }
  }

  val p = progressAnim.value
  Box(
    modifier =
      modifier
        .fillMaxSize()
        .graphicsLayer {
          if (!reduceMotion && p > 0f) {
            val s = 1f - (p * 0.08f)
            scaleX = s
            scaleY = s
            translationX = p * size.width * 0.06f
            alpha = 1f - (p * 0.12f)
          }
        },
  ) {
    content()
  }
}
