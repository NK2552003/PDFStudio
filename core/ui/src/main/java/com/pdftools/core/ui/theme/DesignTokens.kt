package com.pdftools.core.ui.theme

import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.GenericShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.sign

/**
 * Strict 4dp spacing grid tokens.
 * Screens MUST reference these tokens rather than hardcoded dp literals.
 */
@Immutable
object AppSpacing {
  val none: Dp = 0.dp
  val hairline: Dp = 1.dp
  val stroke: Dp = 2.dp
  val xs: Dp = 4.dp
  val sm: Dp = 8.dp
  val md: Dp = 12.dp
  val lg: Dp = 16.dp
  val screenHorizontalPhone: Dp = 20.dp
  val xl: Dp = 24.dp
  val sectionGap: Dp = 28.dp
  val xxl: Dp = 32.dp
  val screenHorizontalTablet: Dp = 32.dp
  val huge: Dp = 48.dp

  // Semantic layout tokens
  val itemGap: Dp = 12.dp
  val minTouchTarget: Dp = 48.dp
  val primaryButtonHeight: Dp = 56.dp
  val dockHeight: Dp = 64.dp
  val tabletBreakpoint: Dp = 600.dp
  val wideBreakpoint: Dp = 900.dp

  // Icon & glyph sizing tokens (all on 4dp grid)
  val iconXs: Dp = 12.dp
  val iconSm: Dp = 16.dp
  val iconMd: Dp = 20.dp
  val iconLg: Dp = 24.dp
  val iconXl: Dp = 32.dp
  val cornerBadgeSize: Dp = 20.dp
  val floatingBarHeight: Dp = 56.dp
  val glyphSm: Dp = 36.dp
  val glyphMd: Dp = 48.dp
  val glyphLg: Dp = 56.dp
  val glyphHero: Dp = 64.dp
  val sheetHandleWidth: Dp = 40.dp
  val sheetHandleHeight: Dp = 4.dp
  val maxContentWidthCompact: Dp = 440.dp
  val continueCardWidth: Dp = 220.dp

  fun screenHorizontal(maxWidth: Dp): Dp =
    if (maxWidth >= tabletBreakpoint) screenHorizontalTablet else screenHorizontalPhone
}

/**
 * Continuous macOS-style superellipse (squircle) shape using Lamé curve (n = 4.5).
 */
val SquircleShape: Shape = GenericShape { size, _ ->
  val w = size.width
  val h = size.height
  val a = w / 2f
  val b = h / 2f
  val n = 4.5
  val steps = 48
  for (i in 0..steps) {
    val theta = (2.0 * Math.PI * i) / steps
    val cosT = kotlin.math.cos(theta)
    val sinT = kotlin.math.sin(theta)
    val x = (a + a * sign(cosT) * abs(cosT).pow(2.0 / n)).toFloat()
    val y = (b + b * sign(sinT) * abs(sinT).pow(2.0 / n)).toFloat()
    if (i == 0) moveTo(x, y) else lineTo(x, y)
  }
  close()
}

/**
 * Unified shape hierarchy across every screen.
 * - Squircle for icon tiles & hero glyphs
 * - 20dp for cards and section panels
 * - 14dp for inputs, buttons, and segmented controls
 * - 28dp for bottom sheets and dialogs
 */
@Immutable
object AppShapes {
  val squircle: Shape = SquircleShape
  val card: RoundedCornerShape = RoundedCornerShape(20.dp)
  val input: RoundedCornerShape = RoundedCornerShape(14.dp)
  val button: RoundedCornerShape = RoundedCornerShape(14.dp)
  val chip: RoundedCornerShape = RoundedCornerShape(12.dp)
  val badge: RoundedCornerShape = RoundedCornerShape(8.dp)
  val sheet: RoundedCornerShape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp)
  val dialog: RoundedCornerShape = RoundedCornerShape(28.dp)
  val dock: RoundedCornerShape = RoundedCornerShape(28.dp)
  val pill: Shape = CircleShape
}

/**
 * 3-level elevation and frosted-glass token system:
 * - Flat: inline resting cards / lists (no expensive blur)
 * - Raised: interactive section panels, glass top bars, sticky action bars
 * - Floating: bottom sheets, dialogs, dock bar, floating context menus, dragged cards
 */
enum class GlassElevation(
  val shadowDp: Dp,
  val tonalDp: Dp,
  val darkGlassAlpha: Float,
  val lightGlassAlpha: Float,
  val borderAlpha: Float,
) {
  FLAT(
    shadowDp = 0.dp,
    tonalDp = 0.dp,
    darkGlassAlpha = 0.72f,
    lightGlassAlpha = 0.88f,
    borderAlpha = 0.14f,
  ),
  RAISED(
    shadowDp = 6.dp,
    tonalDp = 2.dp,
    darkGlassAlpha = 0.82f,
    lightGlassAlpha = 0.92f,
    borderAlpha = 0.22f,
  ),
  FLOATING(
    shadowDp = 16.dp,
    tonalDp = 6.dp,
    darkGlassAlpha = 0.90f,
    lightGlassAlpha = 0.96f,
    borderAlpha = 0.28f,
  ),
}
