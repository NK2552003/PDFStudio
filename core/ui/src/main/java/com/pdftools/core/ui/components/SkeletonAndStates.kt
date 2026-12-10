package com.pdftools.core.ui.components

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import com.pdftools.core.ui.motion.DohertyLatencyMonitor
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import kotlinx.coroutines.delay

/**
 * Shimmering skeleton placeholder sweeping at 1.4s per cycle.
 * Under Reduce Motion, shimmer pauses on a calm static surface tone.
 */
@Composable
fun SkeletonBox(
  modifier: Modifier = Modifier,
  shape: Shape = AppShapes.input,
) {
  val reduceMotion = LocalReduceMotion.current
  val baseColor = MaterialTheme.colorScheme.surfaceVariant
  val highlightColor = MaterialTheme.colorScheme.surfaceContainerHigh

  val brush =
    if (reduceMotion) {
      Brush.linearGradient(colors = listOf(baseColor, baseColor))
    } else {
      val transition = rememberInfiniteTransition(label = "skeletonShimmer")
      val shimmerX by transition.animateFloat(
        initialValue = -0.5f,
        targetValue = 1.5f,
        animationSpec =
          infiniteRepeatable(
            animation = tween(
              durationMillis = MotionSpec.Duration.SHIMMER_CYCLE,
              easing = LinearEasing,
            ),
            repeatMode = RepeatMode.Restart,
          ),
        label = "skeletonShimmerX",
      )
      Brush.linearGradient(
        colors = listOf(baseColor, highlightColor, baseColor),
        start = Offset(shimmerX * 400f, 0f),
        end = Offset((shimmerX + 0.6f) * 400f, 120f),
      )
    }

  Box(
    modifier = modifier.clip(shape).background(brush),
  )
}

/**
 * Enforces the Skeleton Screen principle:
 * Keeps a skeleton visible for at least 250ms to prevent a visual flash,
 * then crossfades cleanly to content with a 160ms fade.
 */
@Composable
fun SkeletonCrossfade(
  isLoading: Boolean,
  modifier: Modifier = Modifier,
  skeleton: @Composable () -> Unit,
  content: @Composable () -> Unit,
) {
  val reduceMotion = LocalReduceMotion.current
  var showSkeleton by remember { mutableStateOf(isLoading) }
  var shownAtMs by remember { mutableStateOf(if (isLoading) System.currentTimeMillis() else 0L) }

  LaunchedEffect(isLoading) {
    if (isLoading) {
      shownAtMs = System.currentTimeMillis()
      showSkeleton = true
    } else if (showSkeleton) {
      val elapsed = System.currentTimeMillis() - shownAtMs
      val remaining = (MotionSpec.Skeleton.MIN_DISPLAY_MS - elapsed).coerceAtLeast(0L)
      if (remaining > 0L) delay(remaining)
      showSkeleton = false
    }
  }

  AnimatedContent(
    targetState = showSkeleton,
    transitionSpec = {
      val dur = if (reduceMotion) MotionSpec.Duration.INSTANT else MotionSpec.Skeleton.CROSSFADE_MS
      fadeIn(tween(dur, easing = MotionSpec.Easings.EmphasizedDecelerate)) togetherWith
        fadeOut(tween(dur, easing = MotionSpec.Easings.EmphasizedAccelerate))
    },
    modifier = modifier,
    label = "skeletonCrossfade",
  ) { loading ->
    if (loading) skeleton() else content()
  }
}

@Composable
fun ToolGridSkeleton(
  columns: Int = 2,
  rows: Int = 3,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    repeat(rows) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        repeat(columns) {
          SkeletonBox(
            modifier = Modifier.weight(1f).height(AppSpacing.huge + AppSpacing.huge + AppSpacing.xxl),
            shape = AppShapes.card,
          )
        }
      }
    }
  }
}

@Composable
fun RecentListSkeleton(
  count: Int = 4,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    repeat(count) {
      GlassCard(elevation = GlassElevation.FLAT) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
        ) {
          SkeletonBox(modifier = Modifier.size(AppSpacing.glyphMd), shape = AppShapes.squircle)
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            SkeletonBox(modifier = Modifier.fillMaxWidth(0.68f).height(AppSpacing.lg))
            SkeletonBox(modifier = Modifier.fillMaxWidth(0.45f).height(AppSpacing.md))
          }
        }
      }
    }
  }
}

@Composable
fun ThumbnailGridSkeleton(
  columns: Int = 3,
  rows: Int = 2,
  modifier: Modifier = Modifier,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    repeat(rows) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        repeat(columns) {
          SkeletonBox(
            modifier = Modifier.weight(1f).aspectRatio(0.74f),
            shape = AppShapes.card,
          )
        }
      }
    }
  }
}

@Composable
fun ResultPreviewSkeleton(modifier: Modifier = Modifier) {
  SkeletonBox(
    modifier = modifier.fillMaxWidth().height(AppSpacing.huge * 4),
    shape = AppShapes.card,
  )
}

/**
 * Calm, editorial Empty State: custom vector illustration, headline, one sentence, one primary CTA.
 */
@Composable
fun EmptyState(
  headline: String,
  body: String,
  icon: ImageVector? = null,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  modifier: Modifier = Modifier,
  actionTestTag: String = "empty_state_action",
) {
  val primary = MaterialTheme.colorScheme.primary
  val container = MaterialTheme.colorScheme.primaryContainer
  val outline = MaterialTheme.colorScheme.outlineVariant

  GlassCard(
    elevation = GlassElevation.FLAT,
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.xl, horizontal = AppSpacing.lg),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Box(
        modifier = Modifier.size(AppSpacing.huge + AppSpacing.xxl),
        contentAlignment = Alignment.Center,
      ) {
        Canvas(modifier = Modifier.matchParentSize()) {
          val w = size.width
          val h = size.height
          drawCircle(
            color = container.copy(alpha = 0.45f),
            radius = w * 0.46f,
          )
          drawRoundRect(
            color = outline.copy(alpha = 0.45f),
            topLeft = Offset(w * 0.24f, h * 0.20f),
            size = Size(w * 0.52f, h * 0.62f),
            cornerRadius = CornerRadius(w * 0.12f, w * 0.12f),
            style = Stroke(width = 3f),
          )
        }
        if (icon != null) {
          Icon(
            imageVector = icon,
            contentDescription = null,
            tint = primary,
            modifier = Modifier.size(AppSpacing.iconXl),
          )
        }
      }
      Text(
        text = headline,
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
      )
      Text(
        text = body,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      if (actionLabel != null && onAction != null) {
        Spacer(modifier = Modifier.height(AppSpacing.xs))
        PrimaryButton(
          text = actionLabel,
          onClick = onAction,
          modifier = Modifier.fillMaxWidth().testTag(actionTestTag),
        )
      }
    }
  }
}

/**
 * Designed Error State (Peak-End rule): calm illustration, plain-language cause, Retry primary CTA.
 */
@Composable
fun ErrorState(
  headline: String,
  cause: String,
  retryLabel: String = "Try again",
  onRetry: () -> Unit,
  modifier: Modifier = Modifier,
  retryTestTag: String = "error_state_retry",
) {
  val errorColor = MaterialTheme.colorScheme.error
  val errorContainer = MaterialTheme.colorScheme.errorContainer

  GlassCard(
    elevation = GlassElevation.RAISED,
    borderColor = errorColor.copy(alpha = 0.35f),
    modifier =
      modifier
        .fillMaxWidth()
        .semantics { liveRegion = LiveRegionMode.Polite }
        .testTag("error_state_card"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(vertical = AppSpacing.lg),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Box(
        modifier = Modifier.size(AppSpacing.huge + AppSpacing.xl),
        contentAlignment = Alignment.Center,
      ) {
        Canvas(modifier = Modifier.matchParentSize()) {
          val r = size.minDimension * 0.44f
          drawCircle(color = errorContainer.copy(alpha = 0.7f), radius = r)
          drawCircle(
            color = errorColor.copy(alpha = 0.45f),
            radius = r,
            style = Stroke(width = 3f),
          )
          val cx = center.x
          val cy = center.y
          drawLine(
            color = errorColor,
            start = Offset(cx, cy - r * 0.38f),
            end = Offset(cx, cy + r * 0.08f),
            strokeWidth = 6f,
          )
          drawCircle(
            color = errorColor,
            radius = 4f,
            center = Offset(cx, cy + r * 0.30f),
          )
        }
      }
      Text(
        text = headline,
        style = MaterialTheme.typography.headlineSmall,
        color = MaterialTheme.colorScheme.onSurface,
        textAlign = TextAlign.Center,
      )
      Text(
        text = cause,
        style = MaterialTheme.typography.bodyMedium,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        textAlign = TextAlign.Center,
      )
      Spacer(modifier = Modifier.height(AppSpacing.xs))
      PrimaryButton(
        text = retryLabel,
        icon = Icons.Rounded.Refresh,
        onClick = onRetry,
        modifier = Modifier.fillMaxWidth().testTag(retryTestTag),
      )
    }
  }
}

/**
 * Frosted glass confirmation Toast/Snackbar banner with saved location and optional action.
 */
@Composable
fun AppToastBanner(
  message: String?,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  onDismiss: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val reduceMotion = LocalReduceMotion.current
  val isDark = LocalIsDarkTheme.current
  AnimatedVisibility(
    visible = !message.isNullOrBlank(),
    enter = fadeIn(MotionSpec.enterSpec(reduceMotion)),
    exit = fadeOut(MotionSpec.exitSpec(reduceMotion)),
    modifier = modifier,
  ) {
    Surface(
      shape = AppShapes.card,
      color =
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
          alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
        ),
      border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
      shadowElevation = GlassElevation.FLOATING.shadowDp,
      modifier =
        Modifier
          .fillMaxWidth()
          .semantics { liveRegion = LiveRegionMode.Polite }
          .testTag("app_toast_banner"),
    ) {
      Row(
        modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        Icon(
          imageVector = Icons.Rounded.CheckCircle,
          contentDescription = null,
          tint = BrandEmerald,
          modifier = Modifier.size(AppSpacing.iconLg),
        )
        Text(
          text = message.orEmpty(),
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.weight(1f),
        )
        if (actionLabel != null && onAction != null) {
          TextButton(onClick = onAction) {
            Text(actionLabel)
          }
        }
        IconButton(
          onClick = onDismiss,
          modifier = Modifier.size(AppSpacing.minTouchTarget),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Dismiss notification",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}

/**
 * Debug-build-only Doherty threshold (>400ms) warning pill.
 */
@Composable
fun DohertyDebugOverlay(
  isDebugBuild: Boolean,
  modifier: Modifier = Modifier,
) {
  if (!isDebugBuild) return
  val event by DohertyLatencyMonitor.slowEvent.collectAsState()
  val active = event ?: return
  Surface(
    shape = AppShapes.pill,
    color = MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.94f),
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.error),
    shadowElevation = GlassElevation.FLOATING.shadowDp,
    modifier = modifier.testTag("doherty_debug_overlay"),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Icon(
        imageVector = Icons.Rounded.Speed,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.onErrorContainer,
        modifier = Modifier.size(AppSpacing.iconSm),
      )
      Text(
        text = "${active.action}: ${active.elapsedMs}ms (>400ms)",
        style = MaterialTheme.typography.labelSmall,
        color = MaterialTheme.colorScheme.onErrorContainer,
      )
      IconButton(
        onClick = DohertyLatencyMonitor::dismissOverlay,
        modifier = Modifier.size(AppSpacing.xl),
      ) {
        Icon(
          imageVector = Icons.Rounded.Close,
          contentDescription = "Dismiss latency warning",
          tint = MaterialTheme.colorScheme.onErrorContainer,
          modifier = Modifier.size(AppSpacing.iconSm),
        )
      }
    }
  }
}
