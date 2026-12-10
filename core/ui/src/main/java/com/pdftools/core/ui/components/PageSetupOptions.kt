package com.pdftools.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import com.pdftools.core.pdf.ComposerFitMode
import com.pdftools.core.pdf.ComposerOrientation
import com.pdftools.core.pdf.ComposerPageSize
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlin.math.roundToInt

/**
 * Shared batch output strategy when multiple input files are selected.
 */
enum class BatchOutputMode(val label: String) {
  ONE_PER_FILE("One PDF each (ZIP)"),
  MERGED_SINGLE("Single merged PDF"),
}

/**
 * Shared PageSetupOptions card reused across Create and Convert-to-PDF screens.
 * Uses only :core:ui spacing, shape, and typography tokens.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageSetupOptionsCard(
  config: PageSetupConfig,
  onConfigChange: (PageSetupConfig) -> Unit,
  accent: CategoryAccent,
  modifier: Modifier = Modifier,
  showFitMode: Boolean = true,
  showImageQuality: Boolean = true,
  showPageNumbersToggle: Boolean = false,
  showBatchMode: Boolean = false,
  batchMode: BatchOutputMode = BatchOutputMode.ONE_PER_FILE,
  onBatchModeChange: (BatchOutputMode) -> Unit = {},
  fidelityNote: String? = null,
) {
  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    if (!fidelityNote.isNullOrBlank()) {
      FidelityNoteBanner(note = fidelityNote, accent = accent)
    }

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth().testTag("page_setup_options_card"),
    ) {
      Text(
        text = "Page setup",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        ComposerPageSize.entries.forEach { size ->
          AppChip(
            label = size.label,
            selected = config.pageSize == size,
            onClick = { onConfigChange(config.copy(pageSize = size)) },
            accent = accent,
            modifier = Modifier.testTag("page_size_${size.name.lowercase()}"),
          )
        }
      }

      if (config.pageSize == ComposerPageSize.CUSTOM) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
        ) {
          OutlinedTextField(
            value = config.customWidthMm.roundToInt().toString(),
            onValueChange = { raw ->
              val v = raw.toFloatOrNull() ?: return@OutlinedTextField
              onConfigChange(config.copy(customWidthMm = v.coerceIn(40f, 1500f)))
            },
            label = { Text("Width (mm)") },
            singleLine = true,
            shape = AppShapes.input,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = config.customHeightMm.roundToInt().toString(),
            onValueChange = { raw ->
              val v = raw.toFloatOrNull() ?: return@OutlinedTextField
              onConfigChange(config.copy(customHeightMm = v.coerceIn(40f, 1500f)))
            },
            label = { Text("Height (mm)") },
            singleLine = true,
            shape = AppShapes.input,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
            modifier = Modifier.weight(1f),
          )
        }
      }

      Text(
        text = "Orientation",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      SegmentedControl(
        options = ComposerOrientation.entries,
        selected = config.orientation,
        onSelect = { onConfigChange(config.copy(orientation = it)) },
        labelFor = { it.label },
        testTagPrefix = "orientation_segment",
      )

      SliderRow(
        label = "Margins",
        value = config.marginLeftMm,
        valueRange = 0f..36f,
        steps = 17,
        onValueChange = { mm ->
          val snapped = (mm / 2f).roundToInt() * 2f
          onConfigChange(
            config.copy(
              marginTopMm = snapped,
              marginBottomMm = snapped,
              marginLeftMm = snapped,
              marginRightMm = snapped,
            )
          )
        },
        valueLabel = "${config.marginLeftMm.roundToInt()} mm",
      )

      if (showFitMode) {
        Text(
          text = "Image fit mode",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SegmentedControl(
          options = ComposerFitMode.entries,
          selected = config.fitMode,
          onSelect = { onConfigChange(config.copy(fitMode = it)) },
          labelFor = { it.label },
          testTagPrefix = "fit_mode_segment",
        )
      }

      if (showImageQuality) {
        SliderRow(
          label = "Image quality",
          value = config.imageQuality.toFloat(),
          valueRange = 40f..100f,
          steps = 11,
          onValueChange = { q -> onConfigChange(config.copy(imageQuality = q.roundToInt())) },
          valueLabel = "${config.imageQuality}%",
        )
      }

      if (showPageNumbersToggle) {
        SwitchRow(
          title = "Show page numbers",
          subtitle = "Add page numbering to the bottom footer",
          checked = config.showPageNumbers,
          onCheckedChange = { onConfigChange(config.copy(showPageNumbers = it)) },
          switchTestTag = "page_numbers_switch",
        )
      }

      if (showBatchMode) {
        Text(
          text = "Batch output",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SegmentedControl(
          options = BatchOutputMode.entries,
          selected = batchMode,
          onSelect = onBatchModeChange,
          labelFor = { it.label },
          testTagPrefix = "batch_mode_segment",
        )
      }
    }
  }
}

@Composable
fun FidelityNoteBanner(
  note: String,
  accent: CategoryAccent,
  modifier: Modifier = Modifier,
) {
  GlassCard(
    elevation = GlassElevation.FLAT,
    borderColor = accent.iconTint.copy(alpha = 0.28f),
    contentPadding = PaddingValues(AppSpacing.md),
    modifier = modifier.fillMaxWidth().testTag("fidelity_note_banner"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.Top,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Icon(
        imageVector = Icons.Rounded.Info,
        contentDescription = "Fidelity information",
        tint = accent.iconTint,
      )
      Text(
        text = note,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.weight(1f),
      )
    }
  }
}
