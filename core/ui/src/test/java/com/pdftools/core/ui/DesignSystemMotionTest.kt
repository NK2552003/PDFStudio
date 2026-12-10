package com.pdftools.core.ui

import androidx.compose.animation.core.SpringSpec
import androidx.compose.animation.core.TweenSpec
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.ui.components.extractLeadingNumericValue
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandBlueDark
import com.pdftools.core.ui.theme.BrandBlueLight
import com.pdftools.core.ui.theme.DarkCanvas
import com.pdftools.core.ui.theme.DarkOnCanvas
import com.pdftools.core.ui.theme.DarkOnSurfaceMuted
import com.pdftools.core.ui.theme.DarkSurface
import com.pdftools.core.ui.theme.LightCanvas
import com.pdftools.core.ui.theme.LightOnCanvas
import com.pdftools.core.ui.theme.LightOnSurfaceMuted
import com.pdftools.core.ui.theme.LightSurface
import com.pdftools.core.ui.theme.categoryAccentFor
import com.pdftools.core.ui.theme.contrastRatio
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import kotlin.math.abs

/**
 * Unit tests validating the design tokens, WCAG AA contrast >= 4.5:1 across all category
 * gradients & light/dark themes, strict 4dp spacing grid, Reduce Motion fallbacks,
 * Labor Illusion timing, Rubber-Banding physics, and RollingNumber parsing.
 */
class DesignSystemMotionTest {

  @Test
  fun spacingTokensAdhereToStrict4dpGridAndTouchTargets() {
    val gridTokens = listOf(
      AppSpacing.xs,
      AppSpacing.sm,
      AppSpacing.md,
      AppSpacing.lg,
      AppSpacing.screenHorizontalPhone,
      AppSpacing.xl,
      AppSpacing.sectionGap,
      AppSpacing.xxl,
      AppSpacing.screenHorizontalTablet,
      AppSpacing.huge,
      AppSpacing.itemGap,
      AppSpacing.minTouchTarget,
      AppSpacing.primaryButtonHeight,
      AppSpacing.dockHeight,
    )
    gridTokens.forEach { dp ->
      assertEquals(0f, dp.value % 4f, "Token $dp must lie on the strict 4dp grid")
    }
    assertTrue(AppSpacing.minTouchTarget.value >= 48f, "Minimum touch target must be >= 48dp")
    assertTrue(AppSpacing.primaryButtonHeight.value >= 56f, "Primary CTA height must be >= 56dp")
  }

  @Test
  fun allCategoryGradientsAndCoreSurfacesMeetWcagAaContrast() {
    // Core dark & light surface text contrast >= 4.5:1
    assertTrue(contrastRatio(DarkOnCanvas, DarkCanvas) >= 4.5)
    assertTrue(contrastRatio(DarkOnCanvas, DarkSurface) >= 4.5)
    assertTrue(contrastRatio(DarkOnSurfaceMuted, DarkSurface) >= 4.5)
    assertTrue(contrastRatio(BrandBlueDark, DarkSurface) >= 4.5)

    assertTrue(contrastRatio(LightOnCanvas, LightCanvas) >= 4.5)
    assertTrue(contrastRatio(LightOnCanvas, LightSurface) >= 4.5)
    assertTrue(contrastRatio(LightOnSurfaceMuted, LightSurface) >= 4.5)
    assertTrue(contrastRatio(BrandBlueLight, LightSurface) >= 4.5)

    // Every ToolCategory gradient in both dark & light mode meets WCAG AA >= 4.5:1
    for (dark in listOf(true, false)) {
      for (category in ToolCategory.entries) {
        val accent = categoryAccentFor(category, darkTheme = dark)
        val startRatio = contrastRatio(accent.onGradient, accent.gradientStart)
        val endRatio = contrastRatio(accent.onGradient, accent.gradientEnd)
        assertTrue(
          startRatio >= 4.5,
          "Category $category (dark=$dark) gradientStart contrast $startRatio < 4.5",
        )
        assertTrue(
          endRatio >= 4.5,
          "Category $category (dark=$dark) gradientEnd contrast $endRatio < 4.5",
        )
      }
    }
  }

  @Test
  fun reduceMotionDisablesOvershootStaggerRubberBandAndLaborHold() {
    // Springs collapse to crisp TweenSpec when reduceMotion = true
    assertTrue(MotionSpec.springSnappy<Float>(reduceMotion = false) is SpringSpec)
    assertTrue(MotionSpec.springSnappy<Float>(reduceMotion = true) is TweenSpec)
    assertTrue(MotionSpec.springPlayful<Float>(reduceMotion = false) is SpringSpec)
    assertTrue(MotionSpec.springPlayful<Float>(reduceMotion = true) is TweenSpec)

    // Stagger delay collapses to 0ms under Reduce Motion and caps at 8 items otherwise
    assertEquals(0, MotionSpec.staggerDelayMs(5, reduceMotion = true))
    assertEquals(35 * 3, MotionSpec.staggerDelayMs(3, reduceMotion = false))
    assertEquals(35 * 8, MotionSpec.staggerDelayMs(25, reduceMotion = false))

    // Rubber band returns 0 when reduceMotion = true
    assertEquals(0f, MotionSpec.rubberBandOffset(180f, 800f, reduceMotion = true))

    // Labor illusion never delays under Reduce Motion
    assertEquals(0L, MotionSpec.LaborIllusion.requiredHoldMs(elapsedMs = 150L, reduceMotion = true))
  }

  @Test
  fun laborIllusionHoldsFastOpsTo700msAndNeverDelaysSlowOps() {
    assertEquals(550L, MotionSpec.LaborIllusion.requiredHoldMs(elapsedMs = 150L, reduceMotion = false))
    assertEquals(0L, MotionSpec.LaborIllusion.requiredHoldMs(elapsedMs = 700L, reduceMotion = false))
    assertEquals(0L, MotionSpec.LaborIllusion.requiredHoldMs(elapsedMs = 950L, reduceMotion = false))
    assertEquals(0L, MotionSpec.LaborIllusion.requiredHoldMs(elapsedMs = 1500L, reduceMotion = false))
  }

  @Test
  fun rubberBandFormulaAppliesExponentialResistanceAndPreservesSign() {
    val smallPull = MotionSpec.rubberBandOffset(100f, 800f, reduceMotion = false)
    val largePull = MotionSpec.rubberBandOffset(400f, 800f, reduceMotion = false)
    val negPull = MotionSpec.rubberBandOffset(-100f, 800f, reduceMotion = false)

    assertTrue(smallPull > 0f && smallPull < 100f)
    assertTrue(largePull > smallPull && largePull < 400f)
    // Resistance ratio gets stronger as distance grows
    assertTrue((largePull / 400f) < (smallPull / 100f))
    assertEquals(abs(smallPull), abs(negPull), 0.001f)
    assertTrue(negPull < 0f)
  }

  @Test
  fun rollingNumberExtractsLeadingNumericValuesCorrectly() {
    assertEquals(42.0, extractLeadingNumericValue("42 tools"))
    assertEquals(-62.0, extractLeadingNumericValue("-62%"))
    assertEquals(4.25, extractLeadingNumericValue("4.25 MB"))
    assertEquals(12.0, extractLeadingNumericValue("Page 12 / 40"))
  }
}
