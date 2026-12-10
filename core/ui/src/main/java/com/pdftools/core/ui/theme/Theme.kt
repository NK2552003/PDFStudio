package com.pdftools.core.ui.theme

import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Shapes
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.remember
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec

private val PdfDarkColorScheme = darkColorScheme(
  primary = BrandBlueDark,
  onPrimary = Color(0xFF041C36),
  primaryContainer = BrandBlueContainerDark,
  onPrimaryContainer = Color(0xFFD6EAFF),
  secondary = BrandCoralDark,
  onSecondary = Color(0xFF3E0806),
  secondaryContainer = BrandCoralContainerDark,
  onSecondaryContainer = Color(0xFFFFDAD6),
  tertiary = BrandAmberStar,
  onTertiary = Color(0xFF3B2500),
  error = BrandDestructiveDark,
  onError = BrandDestructiveOnDark,
  errorContainer = BrandCoralContainerDark,
  onErrorContainer = Color(0xFFFFDAD6),
  background = DarkCanvas,
  onBackground = DarkOnCanvas,
  surface = DarkSurface,
  onSurface = DarkOnCanvas,
  surfaceVariant = DarkSurfaceVariant,
  onSurfaceVariant = DarkOnSurfaceMuted,
  surfaceContainerLowest = Color(0xFF070B12),
  surfaceContainerLow = DarkSurface,
  surfaceContainer = DarkSurfaceVariant,
  surfaceContainerHigh = DarkSurfaceContainerHigh,
  surfaceContainerHighest = Color(0xFF28374E),
  outline = DarkOutline,
  outlineVariant = DarkOutlineSubtle,
)

private val PdfLightColorScheme = lightColorScheme(
  primary = BrandBlueLight,
  onPrimary = Color.White,
  primaryContainer = BrandBlueContainerLight,
  onPrimaryContainer = Color(0xFF092B5C),
  secondary = BrandCoralLight,
  onSecondary = Color.White,
  secondaryContainer = BrandCoralContainerLight,
  onSecondaryContainer = Color(0xFF660E09),
  tertiary = Color(0xFFB54708),
  onTertiary = Color.White,
  error = BrandDestructiveLight,
  onError = Color.White,
  errorContainer = BrandCoralContainerLight,
  onErrorContainer = Color(0xFF660E09),
  background = LightCanvas,
  onBackground = LightOnCanvas,
  surface = LightSurface,
  onSurface = LightOnCanvas,
  surfaceVariant = LightSurfaceVariant,
  onSurfaceVariant = LightOnSurfaceMuted,
  surfaceContainerLowest = Color.White,
  surfaceContainerLow = Color(0xFFF8FAFC),
  surfaceContainer = LightSurfaceVariant,
  surfaceContainerHigh = LightSurfaceContainerHigh,
  surfaceContainerHighest = Color(0xFFD4DEE9),
  outline = LightOutline,
  outlineVariant = LightOutlineSubtle,
)

private val PdfToolsShapes = Shapes(
  extraSmall = AppShapes.badge,
  small = AppShapes.chip,
  medium = AppShapes.input,
  large = AppShapes.card,
  extraLarge = AppShapes.dialog,
)

val LocalIsDarkTheme = staticCompositionLocalOf { true }
val LocalUseSystemFont = staticCompositionLocalOf { true }
val LocalCategoryAccent = staticCompositionLocalOf<CategoryAccent?> { null }

@Composable
fun ProvideCategoryAccent(
  category: ToolCategory,
  content: @Composable () -> Unit,
) {
  val isDark = LocalIsDarkTheme.current
  val accent = remember(category, isDark) { categoryAccentFor(category, isDark) }
  CompositionLocalProvider(LocalCategoryAccent provides accent, content = content)
}

@Composable
fun PdfToolsTheme(
  themeMode: ThemeMode = ThemeMode.DARK,
  reduceMotionPreference: Boolean = false,
  useSystemFont: Boolean = true,
  content: @Composable () -> Unit,
) {
  val context = LocalContext.current
  val isDark =
    when (themeMode) {
      ThemeMode.DARK -> true
      ThemeMode.LIGHT -> false
      ThemeMode.SYSTEM -> isSystemInDarkTheme()
    }
  val systemAnimDisabled = remember(context) { MotionSpec.isSystemAnimatorDisabled(context) }
  val effectiveReduceMotion = reduceMotionPreference || systemAnimDisabled
  val colorScheme = if (isDark) PdfDarkColorScheme else PdfLightColorScheme
  val typography = remember(useSystemFont) { buildPdfToolsTypography(useSystemFont) }

  CompositionLocalProvider(
    LocalIsDarkTheme provides isDark,
    LocalReduceMotion provides effectiveReduceMotion,
    LocalUseSystemFont provides useSystemFont,
  ) {
    MaterialTheme(
      colorScheme = colorScheme,
      typography = typography,
      shapes = PdfToolsShapes,
      content = content,
    )
  }
}
