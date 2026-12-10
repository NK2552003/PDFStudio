package com.pdftools.feature.convert

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import com.pdftools.core.convert.TargetImageFormat
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.FidelityNoteBanner
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfCanvasBackgroundSwatches
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CompressImagesOptionsUi(
  state: ConvertUiState,
  toolTitle: String,
  serverBaseUrl: String,
  accent: CategoryAccent,
  viewModel: ConvertViewModel,
) {
  val totalInputBytes = state.items.sumOf { it.selected.sizeBytes }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text("Batch total (${state.items.size} image(s))", style = MaterialTheme.typography.titleMedium)
        RollingNumber(
          text = formatFileSize(totalInputBytes),
          style = MaterialTheme.typography.labelLarge,
          color = accent.iconTint,
        )
      }

      SliderRow(
        label = "Compression quality",
        value = state.imageQuality.toFloat(),
        valueRange = 15f..100f,
        steps = 16,
        onValueChange = { q -> viewModel.updateState { it.copy(imageQuality = q.roundToInt()) } },
        valueLabel = "${state.imageQuality}%",
      )

      Text("Max dimension", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        listOf<Pair<String, Int?>>("Original" to null, "2400px" to 2400, "1600px" to 1600, "1080px" to 1080, "720px" to 720).forEach { (label, px) ->
          AppChip(
            label = label,
            selected = state.maxDimensionPx == px,
            onClick = { viewModel.updateState { it.copy(maxDimensionPx = px) } },
            accent = accent,
          )
        }
      }

      SwitchRow(
        title = "Target file size (KB)",
        subtitle = "Binary-search quality automatically to stay under your KB limit",
        checked = state.useTargetFileSizeKb,
        onCheckedChange = { on -> viewModel.updateState { it.copy(useTargetFileSizeKb = on) } },
        switchTestTag = "compress_target_kb_switch",
      )

      if (state.useTargetFileSizeKb) {
        OutlinedTextField(
          value = state.targetFileSizeKb.toString(),
          onValueChange = { raw ->
            val kb = raw.toIntOrNull() ?: return@OutlinedTextField
            viewModel.updateState { it.copy(targetFileSizeKb = kb.coerceIn(10, 50_000)) }
          },
          label = { Text("Max size per image (KB)") },
          singleLine = true,
          shape = AppShapes.input,
          keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
          modifier = Modifier.fillMaxWidth().testTag("compress_target_kb_input"),
        )
      }

      Text("Output format", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      SegmentedControl(
        options = listOf(TargetImageFormat.KEEP, TargetImageFormat.JPEG, TargetImageFormat.WEBP),
        selected = if (state.targetImageFormat == TargetImageFormat.PNG) TargetImageFormat.KEEP else state.targetImageFormat,
        onSelect = { fmt -> viewModel.updateState { it.copy(targetImageFormat = fmt) } },
        labelFor = { it.label },
        testTagPrefix = "compress_format_segment",
      )

      SwitchRow(
        title = "Strip EXIF metadata",
        subtitle = "Remove camera GPS, device model, and timestamps for privacy",
        checked = state.stripExif,
        onCheckedChange = { s -> viewModel.updateState { it.copy(stripExif = s) } },
        switchTestTag = "compress_strip_exif_switch",
      )
    }

    PrimaryButton(
      text = if (state.items.size > 1) "Compress ${state.items.size} Images (ZIP)" else "Compress Image",
      icon = Icons.Rounded.Compress,
      onClick = { viewModel.executeConversion(toolTitle, serverBaseUrl) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("compress_images_submit_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConvertImageFormatOptionsUi(
  state: ConvertUiState,
  toolId: String,
  toolTitle: String,
  serverBaseUrl: String,
  accent: CategoryAccent,
  viewModel: ConvertViewModel,
) {
  val isJpgTarget = toolId in setOf(ToolIds.HEIC_TO_JPG, ToolIds.WEBP_TO_JPG, ToolIds.SVG_TO_JPG)
  val isSvgSource = toolId == ToolIds.SVG_TO_JPG || toolId == ToolIds.SVG_TO_PNG

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    state.fidelityNote?.let { note ->
      FidelityNoteBanner(note = note, accent = accent)
    }

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Conversion settings", style = MaterialTheme.typography.titleMedium)

      if (isJpgTarget) {
        SliderRow(
          label = "JPEG quality",
          value = state.imageQuality.toFloat(),
          valueRange = 40f..100f,
          steps = 11,
          onValueChange = { q -> viewModel.updateState { it.copy(imageQuality = q.roundToInt()) } },
          valueLabel = "${state.imageQuality}%",
        )

        Text("Background color (for transparent areas)", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          PdfCanvasBackgroundSwatches.forEach { swatch ->
            val rgb = swatch.argb and 0xFFFFFF
            Box(
              modifier =
                Modifier
                  .size(AppSpacing.xxl)
                  .clip(CircleShape)
                  .background(swatch.color)
                  .border(
                    if ((state.backgroundRgb and 0xFFFFFF) == rgb) AppSpacing.stroke else AppSpacing.hairline,
                    if ((state.backgroundRgb and 0xFFFFFF) == rgb) accent.iconTint else MaterialTheme.colorScheme.outline,
                    CircleShape,
                  )
                  .clickable { viewModel.updateState { it.copy(backgroundRgb = rgb) } },
            )
          }
        }
      }

      if (isSvgSource) {
        SliderRow(
          label = "SVG rasterization scale",
          value = state.svgScaleFactor,
          valueRange = 1f..4f,
          steps = 5,
          onValueChange = { s -> viewModel.updateState { it.copy(svgScaleFactor = s) } },
          valueLabel = "${"%.1f".format(state.svgScaleFactor)}×",
        )
      }

      Text("Resize max dimension", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        listOf<Pair<String, Int?>>("Original" to null, "2400px" to 2400, "1600px" to 1600, "1080px" to 1080).forEach { (label, px) ->
          AppChip(
            label = label,
            selected = state.maxDimensionPx == px,
            onClick = { viewModel.updateState { it.copy(maxDimensionPx = px) } },
            accent = accent,
          )
        }
      }

      if (isJpgTarget && !isSvgSource) {
        SwitchRow(
          title = "Preserve EXIF metadata",
          subtitle = "Keep orientation, camera date, and lens info when converting to JPG",
          checked = state.preserveExif,
          onCheckedChange = { p -> viewModel.updateState { it.copy(preserveExif = p) } },
          switchTestTag = "convert_image_exif_switch",
        )
      }
    }

    PrimaryButton(
      text = if (state.items.size > 1) "Convert ${state.items.size} Images (ZIP)" else "Convert Image",
      icon = Icons.Rounded.AutoAwesome,
      onClick = { viewModel.executeConversion(toolTitle, serverBaseUrl) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("convert_image_submit_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
