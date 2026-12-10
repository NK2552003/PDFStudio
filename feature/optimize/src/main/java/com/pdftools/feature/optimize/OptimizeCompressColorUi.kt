package com.pdftools.feature.optimize

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.pdftools.core.pdf.usecase.CompressionPreset
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlin.math.roundToInt

// ============================================================================
// 1. COMPRESS PDF OPTIONS UI
// ============================================================================

@Composable
fun CompressPdfOptionsUi(
  doc: LoadedOptimizeDoc,
  accent: CategoryAccent,
  viewModel: OptimizeViewModel,
) {
  var preset by remember { mutableStateOf(CompressionPreset.MEDIUM) }
  var dpi by remember { mutableFloatStateOf(preset.targetDpi.toFloat()) }
  var quality by remember { mutableFloatStateOf(preset.jpegQuality) }
  var downsampleColor by remember { mutableStateOf(true) }
  var downsampleGray by remember { mutableStateOf(true) }
  var downsampleMono by remember { mutableStateOf(true) }
  var removeMetadata by remember { mutableStateOf(preset.removeMetadata) }
  var removeUnused by remember { mutableStateOf(preset.removeUnusedObjects) }
  var compressStreams by remember { mutableStateOf(true) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("Original file size", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          RollingNumber(text = formatFileSize(doc.sizeBytes), style = MaterialTheme.typography.labelLarge, color = accent.iconTint)
        }

        Text("Compression Preset", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          CompressionPreset.entries.forEach { p ->
            FilterChip(
              selected = preset == p,
              onClick = {
                preset = p
                if (p != CompressionPreset.CUSTOM) {
                  dpi = p.targetDpi.toFloat()
                  quality = p.jpegQuality
                  removeMetadata = p.removeMetadata
                  removeUnused = p.removeUnusedObjects
                }
              },
              label = { Text(p.label) },
              modifier = Modifier.testTag("compress_preset_${p.name.lowercase()}"),
            )
          }
        }

        Text("Image DPI limit: ${dpi.roundToInt()} DPI", style = MaterialTheme.typography.labelMedium)
        Slider(
          value = dpi,
          onValueChange = {
            dpi = it
            preset = CompressionPreset.CUSTOM
          },
          valueRange = 72f..300f,
        )

        Text("JPEG quality: ${(quality * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(
          value = quality,
          onValueChange = {
            quality = it
            preset = CompressionPreset.CUSTOM
          },
          valueRange = 0.25f..0.95f,
        )
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Optimization Controls", style = MaterialTheme.typography.titleSmall)
        OptionToggleRow("Downsample color images", downsampleColor) { downsampleColor = it }
        OptionToggleRow("Downsample grayscale images", downsampleGray) { downsampleGray = it }
        OptionToggleRow("Downsample monochrome images", downsampleMono) { downsampleMono = it }
        OptionToggleRow("Strip document metadata & XMP", removeMetadata) { removeMetadata = it }
        OptionToggleRow("Remove unused catalog objects", removeUnused) { removeUnused = it }
        OptionToggleRow("Re-compress Flate page streams", compressStreams) { compressStreams = it }
        Text(
          "Safety guarantee: if the compressed output is not smaller than the original, PDF Tools keeps the original file and notifies you.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    PrimaryButton(
      text = "Compress PDF",
      onClick = {
        viewModel.runCompress(
          preset = preset,
          dpi = dpi.roundToInt(),
          jpegQuality = quality,
          downsampleColor = downsampleColor,
          downsampleGrayscale = downsampleGray,
          downsampleMono = downsampleMono,
          removeMetadata = removeMetadata,
          removeUnusedObjects = removeUnused,
          compressStreams = compressStreams,
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("compress_pdf_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 2. PDF TO GRAYSCALE OPTIONS UI
// ============================================================================

@Composable
fun PdfToGrayscaleOptionsUi(
  doc: LoadedOptimizeDoc,
  accent: CategoryAccent,
  viewModel: OptimizeViewModel,
) {
  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Vector & Image Luminance Conversion", style = MaterialTheme.typography.titleSmall)
        Text(
          text = "Rewrites RGB/CMYK content stream operators (rg/RG/k/K/scn) to DeviceGray using standard luminance (0.299R + 0.587G + 0.114B) and converts embedded images to grayscale across all ${doc.pageCount} page(s). Text remains sharp and selectable.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    PrimaryButton(
      text = "Convert to Grayscale",
      onClick = viewModel::runGrayscale,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("convert_grayscale_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 3. INVERT PDF COLORS OPTIONS UI
// ============================================================================

@Composable
fun InvertColorsOptionsUi(
  doc: LoadedOptimizeDoc,
  accent: CategoryAccent,
  viewModel: OptimizeViewModel,
) {
  var invertImages by remember { mutableStateOf(true) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Dark-Mode Reading Conversion", style = MaterialTheme.typography.titleSmall)
        Text(
          text = "Places a dark backdrop behind each page and inverts vector and text colors across ${doc.pageCount} page(s) while preserving selectable text.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OptionToggleRow("Also invert embedded images", invertImages) { invertImages = it }
      }
    }

    PrimaryButton(
      text = "Invert PDF Colors",
      onClick = { viewModel.runInvertColors(invertImages) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("invert_colors_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 4. WEB OPTIMIZE PDF OPTIONS UI
// ============================================================================

@Composable
fun WebOptimizeOptionsUi(
  doc: LoadedOptimizeDoc,
  accent: CategoryAccent,
  viewModel: OptimizeViewModel,
) {
  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Fast Web View Optimization", style = MaterialTheme.typography.titleSmall)
        Text(
          text = "Rebuilds the PDF cleanly with Page 1 objects prioritized up front, Flate-compresses uncompressed page streams, removes bloat, and re-opens the output with PDFBox to verify structural integrity across ${doc.pageCount} page(s).",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    PrimaryButton(
      text = "Web Optimize PDF",
      onClick = viewModel::runWebOptimize,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("web_optimize_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@Composable
internal fun OptionToggleRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.CenterVertically,
  ) {
    Text(text = label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
