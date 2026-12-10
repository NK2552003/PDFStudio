package com.pdftools.feature.convert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.convert.MarkdownTheme
import com.pdftools.core.convert.SlideLayoutMode
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageSetupOptionsCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlin.math.roundToInt

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConvertToPdfOptionsUi(
  state: ConvertUiState,
  toolId: String,
  toolTitle: String,
  serverBaseUrl: String,
  accent: CategoryAccent,
  onOpenSettings: () -> Unit,
  viewModel: ConvertViewModel,
) {
  val requiresServer =
    state.engine == ConverterEngine.SERVER || state.items.any { it.requiresServer }
  val serverConfigured = serverBaseUrl.isNotBlank()

  val isExcel = toolId in setOf(ToolIds.EXCEL_TO_PDF, ToolIds.XLSX_TO_PDF, ToolIds.XLS_TO_PDF)
  val isPpt = toolId in setOf(ToolIds.POWERPOINT_TO_PDF, ToolIds.PPTX_TO_PDF, ToolIds.PPT_TO_PDF)
  val isText = toolId == ToolIds.TEXT_TO_PDF
  val isMarkdown = toolId == ToolIds.MARKDOWN_TO_PDF
  val isEml = toolId == ToolIds.EML_TO_PDF
  val isImageToPdf =
    toolId in setOf(
      ToolIds.IMAGES_TO_PDF,
      ToolIds.JPG_TO_PDF,
      ToolIds.PNG_TO_PDF,
      ToolIds.WEBP_TO_PDF,
      ToolIds.HEIC_TO_PDF,
      ToolIds.SVG_TO_PDF,
      ToolIds.TIFF_TO_PDF,
    )

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    // Auto-detected format badges for mixed or multi-file batches
    GlassCard(
      elevation = GlassElevation.FLAT,
      contentPadding = PaddingValues(AppSpacing.md),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Detected input format(s)", style = MaterialTheme.typography.titleSmall)
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        state.items.forEach { item ->
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = item.selected.displayName,
              style = MaterialTheme.typography.bodySmall,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
              modifier = Modifier.weight(1f),
            )
            Surface(
              shape = AppShapes.badge,
              color = accent.containerBg,
            ) {
              Text(
                text = if (item.requiresServer) "${item.formatBadge} • Server" else "${item.formatBadge} • On-device",
                style = MaterialTheme.typography.labelSmall,
                color = accent.iconTint,
                modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
              )
            }
          }
        }
      }
    }

    // Server-required callout when unconfigured
    if (requiresServer && !serverConfigured) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth().testTag("server_required_card"),
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.error)
          Text("This format needs the optional conversion server", style = MaterialTheme.typography.titleMedium)
        }
        Text(
          text = state.fidelityNote
            ?: "Configure your self-hosted Docker conversion server URL in Settings to convert PUB, PS, or OFD files.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        TonalButton(
          text = "Open Settings",
          icon = Icons.Rounded.Settings,
          onClick = onOpenSettings,
          modifier = Modifier.fillMaxWidth().testTag("server_open_settings_button"),
        )
      }
    }

    // Format-specific option cards
    if (isExcel) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Spreadsheet options", style = MaterialTheme.typography.titleMedium)
        if (state.discoveredSheetNames.isNotEmpty()) {
          Text("Sheets to include (leave all unselected for all sheets)", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            state.discoveredSheetNames.forEachIndexed { idx, name ->
              val selected = idx in state.selectedSheetIndices
              AppChip(
                label = name,
                selected = selected,
                onClick = {
                  val next = if (selected) state.selectedSheetIndices - idx else state.selectedSheetIndices + idx
                  viewModel.updateState { it.copy(selectedSheetIndices = next) }
                },
                accent = accent,
              )
            }
          }
        }
        SwitchRow(
          title = "Respect print area",
          subtitle = "Use the sheet's defined print area when present",
          checked = state.usePrintArea,
          onCheckedChange = { v -> viewModel.updateState { it.copy(usePrintArea = v) } },
        )
        SwitchRow(
          title = "Fit columns to page width",
          subtitle = "Scale or split wide sheets across clean horizontal bands",
          checked = state.fitToWidth,
          onCheckedChange = { v -> viewModel.updateState { it.copy(fitToWidth = v) } },
        )
        SwitchRow(
          title = "Show gridlines",
          checked = state.showGridLines,
          onCheckedChange = { v -> viewModel.updateState { it.copy(showGridLines = v) } },
        )
        SwitchRow(
          title = "Repeat header row on every page",
          checked = state.repeatHeaderRow,
          onCheckedChange = { v -> viewModel.updateState { it.copy(repeatHeaderRow = v) } },
        )
      }
    }

    if (isPpt) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Slide layout", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          SlideLayoutMode.entries.forEach { mode ->
            AppChip(
              label = mode.label,
              selected = state.slideLayoutMode == mode,
              onClick = { viewModel.updateState { it.copy(slideLayoutMode = mode) } },
              accent = accent,
            )
          }
        }
      }
    }

    if (isText) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Plain text typography", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
          title = "Monospace font",
          subtitle = "Preserve indentation and tabular alignment (off = proportional sans)",
          checked = state.monospaceText,
          onCheckedChange = { v -> viewModel.updateState { it.copy(monospaceText = v) } },
        )
        SliderRow(
          label = "Font size",
          value = state.textFontSizePt,
          valueRange = 8f..16f,
          steps = 7,
          onValueChange = { sz -> viewModel.updateState { it.copy(textFontSizePt = sz.roundToInt().toFloat()) } },
          valueLabel = "${state.textFontSizePt.roundToInt()} pt",
        )
      }
    }

    if (isMarkdown) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Markdown theme", style = MaterialTheme.typography.titleMedium)
        SegmentedControl(
          options = MarkdownTheme.entries,
          selected = state.markdownTheme,
          onSelect = { th -> viewModel.updateState { it.copy(markdownTheme = th) } },
          labelFor = { it.label },
          testTagPrefix = "markdown_theme",
        )
      }
    }

    if (isEml) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Email options", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
          title = "Append attachments as extra pages",
          subtitle = "Embed image and text attachments after the email body",
          checked = state.appendEmlAttachments,
          onCheckedChange = { v -> viewModel.updateState { it.copy(appendEmlAttachments = v) } },
          switchTestTag = "eml_append_attachments_switch",
        )
      }
    }

    if (isImageToPdf) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Images per page", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          listOf(1, 2, 4, 6, 9).forEach { count ->
            AppChip(
              label = if (count == 1) "1 per page" else "$count grid",
              selected = state.imagesPerPage == count,
              onClick = { viewModel.updateState { it.copy(imagesPerPage = count) } },
              accent = accent,
            )
          }
        }
        if (toolId == ToolIds.SVG_TO_PDF) {
          SliderRow(
            label = "SVG resolution scale",
            value = state.svgScaleFactor,
            valueRange = 1f..4f,
            steps = 5,
            onValueChange = { s -> viewModel.updateState { it.copy(svgScaleFactor = s) } },
            valueLabel = "${"%.1f".format(state.svgScaleFactor)}×",
          )
        }
      }
    }

    // Shared PageSetupOptionsCard + fidelityNote
    PageSetupOptionsCard(
      config = state.pageSetup,
      onConfigChange = { cfg -> viewModel.updateState { it.copy(pageSetup = cfg) } },
      accent = accent,
      showFitMode = isImageToPdf,
      showImageQuality = isImageToPdf,
      showPageNumbersToggle = true,
      showBatchMode = state.items.size > 1,
      batchMode = state.batchOutputMode,
      onBatchModeChange = { mode -> viewModel.updateState { it.copy(batchOutputMode = mode) } },
      fidelityNote = if (!requiresServer || serverConfigured) state.fidelityNote else null,
    )

    PrimaryButton(
      text =
        if (state.items.size > 1) "Convert ${state.items.size} Files to PDF"
        else "Convert to PDF",
      icon = Icons.Rounded.PictureAsPdf,
      enabled = !requiresServer || serverConfigured,
      onClick = { viewModel.executeConversion(toolTitle, serverBaseUrl) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("convert_to_pdf_submit_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
