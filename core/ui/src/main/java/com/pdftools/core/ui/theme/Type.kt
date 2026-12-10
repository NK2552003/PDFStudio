package com.pdftools.core.ui.theme

import androidx.compose.material3.Typography
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.Font
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.sp
import com.pdftools.core.ui.R

val InterFontFamily = FontFamily(
  Font(R.font.inter, FontWeight.Normal),
  Font(R.font.inter, FontWeight.Medium),
  Font(R.font.inter, FontWeight.SemiBold),
  Font(R.font.inter, FontWeight.Bold),
)

val DisplayFontFamily = InterFontFamily
val BodyFontFamily = InterFontFamily

val MonoFontFamily = FontFamily(
  Font(R.font.jetbrains_mono, FontWeight.Normal),
  Font(R.font.jetbrains_mono, FontWeight.Medium),
)

/**
 * Applies OpenType tabular numerals ("tnum") so rolling counters, sizes, and percentages
 * never jitter horizontally when digits animate.
 */
fun TextStyle.tabular(): TextStyle = copy(fontFeatureSettings = "tnum")

/**
 * Builds the unified typography scale:
 * - Display: 34/40 Bold (tight negative tracking)
 * - Title:   24/30 SemiBold (tight negative tracking)
 * - Section: 20/26 SemiBold (tight negative tracking)
 * - Body:    16/24 Regular
 * - Label:   14/20 Medium
 * - Caption: 12/16 Regular
 *
 * When [useSystemFont] is true (default), uses [FontFamily.Default] so the app respects the
 * user's Android system font, bold-text settings, and font scaling up to 200%.
 * When false, switches to the bundled Inter typeface.
 */
fun buildPdfToolsTypography(useSystemFont: Boolean = true): Typography {
  val family = if (useSystemFont) FontFamily.Default else InterFontFamily
  val mono = if (useSystemFont) FontFamily.Monospace else MonoFontFamily

  return Typography(
    // Display: 34/40 Bold
    displaySmall = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.Bold,
      fontSize = 34.sp,
      lineHeight = 40.sp,
      letterSpacing = (-0.8).sp,
    ),
    // Title: 24/30 SemiBold
    headlineMedium = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.SemiBold,
      fontSize = 24.sp,
      lineHeight = 30.sp,
      letterSpacing = (-0.5).sp,
    ),
    // Section: 20/26 SemiBold
    headlineSmall = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.SemiBold,
      fontSize = 20.sp,
      lineHeight = 26.sp,
      letterSpacing = (-0.3).sp,
    ),
    titleLarge = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.SemiBold,
      fontSize = 20.sp,
      lineHeight = 26.sp,
      letterSpacing = (-0.3).sp,
    ),
    titleMedium = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.SemiBold,
      fontSize = 16.sp,
      lineHeight = 22.sp,
      letterSpacing = (-0.15).sp,
    ),
    titleSmall = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.Medium,
      fontSize = 14.sp,
      lineHeight = 20.sp,
      letterSpacing = (-0.1).sp,
    ),
    // Body: 16/24 Regular
    bodyLarge = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.Normal,
      fontSize = 16.sp,
      lineHeight = 24.sp,
    ),
    bodyMedium = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.Normal,
      fontSize = 14.sp,
      lineHeight = 20.sp,
    ),
    // Caption: 12/16 Regular
    bodySmall = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.Normal,
      fontSize = 12.sp,
      lineHeight = 16.sp,
    ),
    // Label: 14/20 Medium
    labelLarge = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.Medium,
      fontSize = 14.sp,
      lineHeight = 20.sp,
    ),
    labelMedium = TextStyle(
      fontFamily = family,
      fontWeight = FontWeight.Medium,
      fontSize = 12.sp,
      lineHeight = 16.sp,
    ),
    labelSmall = TextStyle(
      fontFamily = mono,
      fontWeight = FontWeight.Medium,
      fontSize = 12.sp,
      lineHeight = 16.sp,
      fontFeatureSettings = "tnum",
    ),
  )
}

val PdfToolsTypography: Typography = buildPdfToolsTypography(useSystemFont = true)
