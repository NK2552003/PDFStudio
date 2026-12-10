package com.pdftools.core.ui.theme

import androidx.compose.runtime.Immutable
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import com.pdftools.core.data.model.ToolCategory

// macOS-inspired Precision Studio — Dark-First Palette
val DarkCanvas = Color(0xFF0A0F18)
val DarkSurface = Color(0xFF121926)
val DarkSurfaceVariant = Color(0xFF1A2334)
val DarkSurfaceContainerHigh = Color(0xFF222E44)
val DarkOutline = Color(0xFF334460)
val DarkOutlineSubtle = Color(0xFF223047)

val BrandBlueDark = Color(0xFF54A8FF)
val BrandBlueContainerDark = Color(0xFF103159)
val BrandCoralDark = Color(0xFFFF6B63)
val BrandCoralContainerDark = Color(0xFF4F1716)
val BrandAmberStar = Color(0xFFFDB022)
val BrandEmerald = Color(0xFF34D399)
val BrandEmeraldContainerDark = Color(0xFF0B3529)
val BrandDestructiveDark = Color(0xFFFF6B6B)
val BrandDestructiveOnDark = Color(0xFF3F0606)

val DarkOnCanvas = Color(0xFFF4F7FB)
val DarkOnSurfaceMuted = Color(0xFFA0AEC0)

// Crisp Alabaster macOS Light Palette
val LightCanvas = Color(0xFFF3F6FB)
val LightSurface = Color(0xFFFFFFFF)
val LightSurfaceVariant = Color(0xFFE9EFF8)
val LightSurfaceContainerHigh = Color(0xFFDDE5F0)
val LightOutline = Color(0xFFCBD5E1)
val LightOutlineSubtle = Color(0xFFE2E8F0)

val BrandBlueLight = Color(0xFF0B62D6)
val BrandBlueContainerLight = Color(0xFFDCEBFF)
val BrandCoralLight = Color(0xFFC92519)
val BrandCoralContainerLight = Color(0xFFFEE4E2)
val BrandEmeraldLight = Color(0xFF047857)
val BrandEmeraldContainerLight = Color(0xFFD1FAE5)
val BrandDestructiveLight = Color(0xFFC92519)

val LightOnCanvas = Color(0xFF0B1320)
val LightOnSurfaceMuted = Color(0xFF475569)

// Paper canvas color for PDF page thumbnails & previews
val PdfPaperWhite = Color(0xFFFFFFFF)
val PdfPaperDarkInk = Color(0xFF1E293B)

/**
 * Category gradient & accent system.
 * Every squircle icon tile, tool screen header glyph, primary CTA button, and progress ring
 * inherits its category gradient while guaranteeing WCAG AA >= 4.5:1 foreground contrast.
 */
@Immutable
data class CategoryAccent(
  val iconTint: Color,
  val containerBg: Color,
  val gradientStart: Color,
  val gradientEnd: Color,
  val onGradient: Color = Color.White,
) {
  val gradientBrush: Brush
    get() = Brush.linearGradient(colors = listOf(gradientStart, gradientEnd))
}

fun categoryAccentFor(category: ToolCategory, darkTheme: Boolean): CategoryAccent {
  return if (darkTheme) {
    when (category) {
      ToolCategory.FREQUENTLY_USED ->
        CategoryAccent(Color(0xFF60A5FA), Color(0xFF14294A), Color(0xFF1D6CE0), Color(0xFF0B4DB3), Color.White)
      ToolCategory.CREATE ->
        CategoryAccent(Color(0xFF34D399), Color(0xFF0D332B), Color(0xFF05875D), Color(0xFF046648), Color.White)
      ToolCategory.INVOICES ->
        CategoryAccent(Color(0xFF818CF8), Color(0xFF1D224F), Color(0xFF4F46E5), Color(0xFF3730A3), Color.White)
      ToolCategory.EDIT ->
        CategoryAccent(Color(0xFFFBBF24), Color(0xFF3B2B0A), Color(0xFFB45309), Color(0xFF92400E), Color.White)
      ToolCategory.ORGANIZE ->
        CategoryAccent(Color(0xFF38BDF8), Color(0xFF0D2E45), Color(0xFF0369A1), Color(0xFF075985), Color.White)
      ToolCategory.OPTIMIZE_REPAIR ->
        CategoryAccent(Color(0xFF2DD4BF), Color(0xFF0C3332), Color(0xFF0F766E), Color(0xFF115E59), Color.White)
      ToolCategory.SECURITY_PRIVACY ->
        CategoryAccent(Color(0xFFFB7185), Color(0xFF421523), Color(0xFFBE123C), Color(0xFF9F1239), Color.White)
      ToolCategory.VIEW_CHECK ->
        CategoryAccent(Color(0xFFA78BFA), Color(0xFF291D4D), Color(0xFF6D28D9), Color(0xFF5B21B6), Color.White)
      ToolCategory.CONVERT_TO_PDF ->
        CategoryAccent(Color(0xFFFB923C), Color(0xFF42210C), Color(0xFFC2410C), Color(0xFF9A3412), Color.White)
      ToolCategory.CONVERT_FROM_PDF ->
        CategoryAccent(Color(0xFF22D3EE), Color(0xFF0C313E), Color(0xFF0E7490), Color(0xFF155E75), Color.White)
      ToolCategory.CONVERT_IMAGES ->
        CategoryAccent(Color(0xFFF472B6), Color(0xFF421632), Color(0xFFBE185D), Color(0xFF9D174D), Color.White)
      ToolCategory.EXTRAS ->
        CategoryAccent(Color(0xFF94A3B8), Color(0xFF1F2A3C), Color(0xFF475569), Color(0xFF334155), Color.White)
    }
  } else {
    when (category) {
      ToolCategory.FREQUENTLY_USED ->
        CategoryAccent(Color(0xFF0B62D6), Color(0xFFDBEAFE), Color(0xFF1565D8), Color(0xFF0B4DB3), Color.White)
      ToolCategory.CREATE ->
        CategoryAccent(Color(0xFF047857), Color(0xFFD1FAE5), Color(0xFF047857), Color(0xFF065F46), Color.White)
      ToolCategory.INVOICES ->
        CategoryAccent(Color(0xFF4338CA), Color(0xFFE0E7FF), Color(0xFF4F46E5), Color(0xFF3730A3), Color.White)
      ToolCategory.EDIT ->
        CategoryAccent(Color(0xFFB45309), Color(0xFFFEF3C7), Color(0xFFB45309), Color(0xFF92400E), Color.White)
      ToolCategory.ORGANIZE ->
        CategoryAccent(Color(0xFF0369A1), Color(0xFFE0F2FE), Color(0xFF0369A1), Color(0xFF075985), Color.White)
      ToolCategory.OPTIMIZE_REPAIR ->
        CategoryAccent(Color(0xFF0F766E), Color(0xFFCCFBF1), Color(0xFF0F766E), Color(0xFF115E59), Color.White)
      ToolCategory.SECURITY_PRIVACY ->
        CategoryAccent(Color(0xFFBE123C), Color(0xFFFFE4E6), Color(0xFFBE123C), Color(0xFF9F1239), Color.White)
      ToolCategory.VIEW_CHECK ->
        CategoryAccent(Color(0xFF6D28D9), Color(0xFFEDE9FE), Color(0xFF6D28D9), Color(0xFF5B21B6), Color.White)
      ToolCategory.CONVERT_TO_PDF ->
        CategoryAccent(Color(0xFFC2410C), Color(0xFFFFEDD5), Color(0xFFC2410C), Color(0xFF9A3412), Color.White)
      ToolCategory.CONVERT_FROM_PDF ->
        CategoryAccent(Color(0xFF0E7490), Color(0xFFCFFAFE), Color(0xFF0E7490), Color(0xFF155E75), Color.White)
      ToolCategory.CONVERT_IMAGES ->
        CategoryAccent(Color(0xFFBE185D), Color(0xFFFCE7F3), Color(0xFFBE185D), Color(0xFF9D174D), Color.White)
      ToolCategory.EXTRAS ->
        CategoryAccent(Color(0xFF334155), Color(0xFFE2E8F0), Color(0xFF475569), Color(0xFF334155), Color.White)
    }
  }
}

/**
 * WCAG 2.1 relative luminance & contrast ratio helper (used by accessibility tests).
 */
fun contrastRatio(foreground: Color, background: Color): Double {
  fun channel(c: Float): Double =
    if (c <= 0.03928f) c / 12.92 else Math.pow(((c + 0.055) / 1.055), 2.4)
  fun luminance(color: Color): Double =
    0.2126 * channel(color.red) + 0.7152 * channel(color.green) + 0.0722 * channel(color.blue)
  val l1 = luminance(foreground)
  val l2 = luminance(background)
  val lighter = maxOf(l1, l2)
  val darker = minOf(l1, l2)
  return (lighter + 0.05) / (darker + 0.05)
}

@Immutable
data class PdfColorSwatch(
  val name: String,
  val color: Color,
  val argb: Int,
)

/** Standard drawing, text, annotation, and watermark color swatches defined in the design system. */
val PdfInkSwatches: List<PdfColorSwatch> =
  listOf(
    PdfColorSwatch("Ink Black", Color(0xFF111827), 0xFF111827.toInt()),
    PdfColorSwatch("Cobalt Blue", Color(0xFF1565D8), 0xFF1565D8.toInt()),
    PdfColorSwatch("Crimson Red", Color(0xFFDC2626), 0xFFDC2626.toInt()),
    PdfColorSwatch("Emerald Green", Color(0xFF059669), 0xFF059669.toInt()),
    PdfColorSwatch("Amber Gold", Color(0xFFD97706), 0xFFD97706.toInt()),
    PdfColorSwatch("Royal Violet", Color(0xFF7C3AED), 0xFF7C3AED.toInt()),
    PdfColorSwatch("Slate Gray", Color(0xFF64748B), 0xFF64748B.toInt()),
  )

val PdfHighlightSwatches: List<PdfColorSwatch> =
  listOf(
    PdfColorSwatch("Yellow", Color(0xFFFDE047), 0xFFFDE047.toInt()),
    PdfColorSwatch("Mint", Color(0xFF86EFAC), 0xFF86EFAC.toInt()),
    PdfColorSwatch("Sky", Color(0xFF7DD3FC), 0xFF7DD3FC.toInt()),
    PdfColorSwatch("Rose", Color(0xFFFDA4AF), 0xFFFDA4AF.toInt()),
    PdfColorSwatch("Peach", Color(0xFFFDBA74), 0xFFFDBA74.toInt()),
  )

val PdfCanvasBackgroundSwatches: List<PdfColorSwatch> =
  listOf(
    PdfColorSwatch("Pure White", Color(0xFFFFFFFF), 0xFFFFFFFF.toInt()),
    PdfColorSwatch("Warm Paper", Color(0xFFFAF6EE), 0xFFFAF6EE.toInt()),
    PdfColorSwatch("Ice Slate", Color(0xFFF1F5F9), 0xFFF1F5F9.toInt()),
    PdfColorSwatch("Midnight Navy", Color(0xFF0F172A), 0xFF0F172A.toInt()),
    PdfColorSwatch("Deep Emerald", Color(0xFF064E3B), 0xFF064E3B.toInt()),
    PdfColorSwatch("Charcoal", Color(0xFF18181B), 0xFF18181B.toInt()),
  )


