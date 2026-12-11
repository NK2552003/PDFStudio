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
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.TableChart
import androidx.compose.material.icons.rounded.Transform
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.convert.ExcelSheetMode
import com.pdftools.core.convert.HtmlExportTheme
import com.pdftools.core.convert.PdfImageExportFormat
import com.pdftools.core.convert.PptConvertMode
import com.pdftools.core.convert.TextLayoutMode
import com.pdftools.core.convert.TiffCompressionMode
import com.pdftools.core.convert.WordLayoutMode
import com.pdftools.core.convert.table.TableDetectionMethod
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageRangeInput
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlin.math.roundToInt

private data class FromPdfTargetOption(
  val toolId: String,
  val label: String,
)

private val FROM_PDF_HUB_TARGETS =
  listOf(
    FromPdfTargetOption(ToolIds.PDF_TO_DOCX, "Word (.docx)"),
    FromPdfTargetOption(ToolIds.PDF_TO_XLSX, "Excel (.xlsx)"),
    FromPdfTargetOption(ToolIds.PDF_TO_PPTX, "PowerPoint (.pptx)"),
    FromPdfTargetOption(ToolIds.PDF_TO_ODT, "ODT"),
    FromPdfTargetOption(ToolIds.PDF_TO_ODS, "ODS"),
    FromPdfTargetOption(ToolIds.PDF_TO_ODP, "ODP"),
    FromPdfTargetOption(ToolIds.PDF_TO_TEXT, "Text (.txt)"),
    FromPdfTargetOption(ToolIds.PDF_TO_RTF, "RTF"),
    FromPdfTargetOption(ToolIds.PDF_TO_HTML, "HTML"),
    FromPdfTargetOption(ToolIds.PDF_TO_MARKDOWN, "Markdown"),
    FromPdfTargetOption(ToolIds.PDF_TO_EPUB, "EPUB"),
    FromPdfTargetOption(ToolIds.PDF_TO_JPG, "JPG"),
    FromPdfTargetOption(ToolIds.PDF_TO_PNG, "PNG"),
    FromPdfTargetOption(ToolIds.PDF_TO_TIFF, "TIFF"),
    FromPdfTargetOption(ToolIds.PDF_TO_SVG, "SVG"),
    FromPdfTargetOption(ToolIds.PDF_TO_PDFA, "PDF/A"),
  )

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ConvertFromPdfOptionsUi(
  state: ConvertUiState,
  toolId: String,
  toolTitle: String,
  serverBaseUrl: String,
  accent: CategoryAccent,
  viewModel: ConvertViewModel,
) {
  val isHub = toolId == ToolIds.CONVERT_FROM_PDF_HUB || toolId == ToolIds.PDF_CONVERTER_HUB
  val effectiveToolId = state.effectiveFromPdfToolId

  val isWord = effectiveToolId in setOf(ToolIds.PDF_TO_WORD, ToolIds.PDF_TO_DOCX)
  val isExcel = effectiveToolId in setOf(ToolIds.PDF_TO_EXCEL, ToolIds.PDF_TO_XLSX, ToolIds.PDF_TO_ODS)
  val isPpt = effectiveToolId in setOf(ToolIds.PDF_TO_POWERPOINT, ToolIds.PDF_TO_PPTX, ToolIds.PDF_TO_ODP)
  val isText = effectiveToolId == ToolIds.PDF_TO_TEXT
  val isHtml = effectiveToolId == ToolIds.PDF_TO_HTML
  val isImages = effectiveToolId in setOf(ToolIds.PDF_TO_IMAGES, ToolIds.PDF_TO_JPG, ToolIds.PDF_TO_PNG)
  val isTiff = effectiveToolId == ToolIds.PDF_TO_TIFF
  val isSvg = effectiveToolId == ToolIds.PDF_TO_SVG
  val isPdfA = effectiveToolId == ToolIds.PDF_TO_PDFA

  val supportsOcr = !isImages && !isTiff && !isSvg && !isPdfA
  val effectiveFidelityNote =
    state.fidelityNote ?: viewModel.converterRegistry.getConverter(effectiveToolId)?.fidelityNote

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    // 1. Convert PDF to... Hub target format picker
    if (isHub) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth().testTag("convert_from_pdf_hub_picker"),
      ) {
        Text("Convert PDF to", style = MaterialTheme.typography.titleMedium)
        Text(
          text = "Choose the output format for ${state.items.size} PDF file(s). Multiple results are automatically zipped.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          FROM_PDF_HUB_TARGETS.forEach { target ->
            AppChip(
              label = target.label,
              selected = state.hubTargetToolId == target.toolId,
              onClick = { viewModel.selectHubTarget(target.toolId) },
              modifier = Modifier.testTag("hub_target_${target.toolId}"),
            )
          }
        }
      }
    }

    // 2. Honest fidelity note card (shown BEFORE conversion whenever output may differ)
    if (!effectiveFidelityNote.isNullOrBlank()) {
      GlassCard(
        elevation = GlassElevation.FLAT,
        contentPadding = PaddingValues(AppSpacing.md),
        modifier = Modifier.fillMaxWidth().testTag("fidelity_note_card"),
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          verticalAlignment = Alignment.Top,
        ) {
          Icon(
            imageVector = Icons.Rounded.Info,
            contentDescription = null,
            tint = accent.iconTint,
          )
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            Text(
              text = "On-device conversion fidelity",
              style = MaterialTheme.typography.titleSmall,
            )
            Text(
              text = effectiveFidelityNote,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    // 2b. Opt-in "High quality (server)" upgrade toggle when user configured a server
    HighQualityServerOptionCard(
      toolId = effectiveToolId,
      serverBaseUrl = serverBaseUrl,
      checked = state.useHighQualityServer,
      onCheckedChange = { v -> viewModel.updateState { it.copy(useHighQualityServer = v) } },
    )

    // 3. Page range & output filename (for non-PDF/A conversions)
    if (!isPdfA) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Pages & output", style = MaterialTheme.typography.titleMedium)
        PageRangeInput(
          value = state.pageRange,
          onValueChange = { next -> viewModel.updateState { it.copy(pageRange = next) } },
          pageCount = state.totalPagesOfFirstPdf,
          allowEmptyAsAll = true,
        )
        OutlinedTextField(
          value = state.outputFileName,
          onValueChange = { next -> viewModel.updateState { it.copy(outputFileName = next) } },
          label = { Text("Output file name (optional)") },
          placeholder = {
            Text(state.items.firstOrNull()?.selected?.displayName?.substringBeforeLast('.') ?: "converted")
          },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth().testTag("output_filename_input"),
        )
      }
    }

    // 4. Format-specific option cards
    if (isWord) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Word document options", style = MaterialTheme.typography.titleMedium)
        SegmentedControl(
          options = WordLayoutMode.entries,
          selected = state.wordLayoutMode,
          onSelect = { mode -> viewModel.updateState { it.copy(wordLayoutMode = mode) } },
          labelFor = { it.label },
        )
        Text(
          text =
            if (state.wordLayoutMode == WordLayoutMode.FLOWING) {
              "Flowing text reconstructs headings, lists, paragraphs, and tables for clean editing."
            } else {
              "Exact layout preserves tight line breaks and visual positioning as closely as possible."
            },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        SwitchRow(
          title = "Embed scanned page background",
          subtitle = "Include full-page image alongside recognized text on scanned pages",
          checked = state.includeScanBackgroundInWord,
          onCheckedChange = { v -> viewModel.updateState { it.copy(includeScanBackgroundInWord = v) } },
        )
      }
    }

    if (isExcel) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Spreadsheet options", style = MaterialTheme.typography.titleMedium)
        SegmentedControl(
          options = ExcelSheetMode.entries,
          selected = state.excelSheetMode,
          onSelect = { mode -> viewModel.updateState { it.copy(excelSheetMode = mode) } },
          labelFor = { it.label },
        )
        SwitchRow(
          title = "Include non-table text fallback",
          subtitle = "Export page text when no structured table grid is found",
          checked = state.excelIncludeNonTableText,
          onCheckedChange = { v -> viewModel.updateState { it.copy(excelIncludeNonTableText = v) } },
        )
      }

      // Table-Selection Preview Card
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth().testTag("excel_table_preview_card"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Row(
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Icon(Icons.Rounded.TableChart, contentDescription = null, tint = accent.iconTint)
            Text("Detected tables", style = MaterialTheme.typography.titleMedium)
          }
          RollingNumber(
            text = "${state.detectedTablesPreview.size - state.excludedTableIds.size}/${state.detectedTablesPreview.size}",
            style = MaterialTheme.typography.labelLarge,
            color = accent.iconTint,
          )
        }

        if (state.isScanningTables) {
          LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
          Text(
            text = "Scanning PDF pages for lattice and stream tables…",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else if (state.detectedTablesPreview.isEmpty()) {
          Text(
            text = "No bordered or column-aligned tables found yet. Enable OCR below for scanned tables, or re-scan after adjusting the page range.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            state.detectedTablesPreview.forEach { table ->
              val included = table.id !in state.excludedTableIds
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
              ) {
                Checkbox(
                  checked = included,
                  onCheckedChange = { viewModel.toggleTableIncluded(table.id) },
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = table.previewLabel,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                  val firstHeader = table.rows.firstOrNull()?.filter { it.isNotBlank() }?.take(4)?.joinToString(" | ").orEmpty()
                  if (firstHeader.isNotBlank()) {
                    Text(
                      text = firstHeader,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 1,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
                Surface(shape = AppShapes.badge, color = accent.containerBg) {
                  Text(
                    text = if (table.method == TableDetectionMethod.LATTICE) "Grid" else "Stream",
                    style = MaterialTheme.typography.labelSmall,
                    color = accent.iconTint,
                    modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                  )
                }
              }
            }
          }
        }

        TonalButton(
          text = "Re-scan tables",
          icon = Icons.Rounded.Refresh,
          onClick = { viewModel.scanTablesPreview() },
          modifier = Modifier.fillMaxWidth().testTag("rescan_tables_button"),
        )
      }
    }

    if (isPpt) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Presentation options", style = MaterialTheme.typography.titleMedium)
        SegmentedControl(
          options = PptConvertMode.entries,
          selected = state.pptMode,
          onSelect = { mode -> viewModel.updateState { it.copy(pptMode = mode) } },
          labelFor = { it.label },
        )
        Text(
          text =
            if (state.pptMode == PptConvertMode.EDITABLE) {
              "Editable mode builds native text boxes, shapes, and embedded pictures on every slide."
            } else {
              "Image + search layer preserves exact visual appearance with an invisible searchable text overlay."
            },
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        if (state.pptMode == PptConvertMode.IMAGE_WITH_TEXT) {
          SliderRow(
            label = "Slide image DPI",
            valueLabel = "${state.exportDpi} DPI",
            value = state.exportDpi.toFloat(),
            onValueChange = { v -> viewModel.updateState { it.copy(exportDpi = v.roundToInt()) } },
            valueRange = 100f..300f,
          )
        }
      }
    }

    if (isText) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Text extraction options", style = MaterialTheme.typography.titleMedium)
        SegmentedControl(
          options = TextLayoutMode.entries,
          selected = state.textLayoutMode,
          onSelect = { mode -> viewModel.updateState { it.copy(textLayoutMode = mode) } },
          labelFor = { it.label },
        )
        SwitchRow(
          title = "Insert page separators",
          subtitle = "Add a clear page marker between extracted pages",
          checked = state.textIncludePageSeparators,
          onCheckedChange = { v -> viewModel.updateState { it.copy(textIncludePageSeparators = v) } },
        )
      }
    }

    if (isHtml) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("HTML export options", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
          title = "Single self-contained HTML file",
          subtitle = "Embed images inline as Base64 (turn off for ZIP with separate images/ folder)",
          checked = state.htmlSingleFile,
          onCheckedChange = { v -> viewModel.updateState { it.copy(htmlSingleFile = v) } },
        )
        Text("Stylesheet theme", style = MaterialTheme.typography.labelLarge)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          HtmlExportTheme.entries.forEach { theme ->
            AppChip(
              label = theme.label,
              selected = state.htmlTheme == theme,
              onClick = { viewModel.updateState { it.copy(htmlTheme = theme) } },
            )
          }
        }
      }
    }

    if (isImages) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Image export options", style = MaterialTheme.typography.titleMedium)
        if (effectiveToolId == ToolIds.PDF_TO_IMAGES) {
          SegmentedControl(
            options = PdfImageExportFormat.entries,
            selected = state.imageExportFormat,
            onSelect = { fmt -> viewModel.updateState { it.copy(imageExportFormat = fmt) } },
            labelFor = { it.label },
          )
        }
        val activeFmt =
          when (effectiveToolId) {
            ToolIds.PDF_TO_JPG -> PdfImageExportFormat.JPG
            ToolIds.PDF_TO_PNG -> PdfImageExportFormat.PNG
            else -> state.imageExportFormat
          }
        SliderRow(
          label = "Resolution",
          valueLabel = "${state.exportDpi} DPI",
          value = state.exportDpi.toFloat(),
          onValueChange = { v -> viewModel.updateState { it.copy(exportDpi = v.roundToInt()) } },
          valueRange = 72f..600f,
        )
        if (activeFmt == PdfImageExportFormat.JPG) {
          SliderRow(
            label = "JPG quality",
            valueLabel = "${state.imageQuality}%",
            value = state.imageQuality.toFloat(),
            onValueChange = { v -> viewModel.updateState { it.copy(imageQuality = v.roundToInt()) } },
            valueRange = 40f..100f,
          )
        } else {
          SwitchRow(
            title = "Transparent background",
            subtitle = "Keep unprinted page areas transparent in PNG output",
            checked = state.imageTransparentBg,
            onCheckedChange = { v -> viewModel.updateState { it.copy(imageTransparentBg = v) } },
          )
        }
        SwitchRow(
          title = "Grayscale output",
          subtitle = "Convert exported pages to monochrome grayscale",
          checked = state.imageGrayscale,
          onCheckedChange = { v -> viewModel.updateState { it.copy(imageGrayscale = v) } },
        )
        SwitchRow(
          title = "Combine pages into one long image",
          subtitle = "Stitch selected pages vertically instead of a ZIP of individual images",
          checked = state.imageCombineLong,
          onCheckedChange = { v -> viewModel.updateState { it.copy(imageCombineLong = v) } },
        )
      }
    }

    if (isTiff) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("TIFF export options", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
          title = "Multi-page TIFF",
          subtitle = "Combine all pages into one .tiff file (turn off for one TIFF per page in a ZIP)",
          checked = state.tiffMultiPage,
          onCheckedChange = { v -> viewModel.updateState { it.copy(tiffMultiPage = v) } },
        )
        Text("Compression", style = MaterialTheme.typography.labelLarge)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          TiffCompressionMode.entries.forEach { mode ->
            AppChip(
              label = mode.label,
              selected = state.tiffCompression == mode,
              onClick = { viewModel.updateState { it.copy(tiffCompression = mode) } },
            )
          }
        }
        SliderRow(
          label = "Resolution",
          valueLabel = "${state.exportDpi} DPI",
          value = state.exportDpi.toFloat(),
          onValueChange = { v -> viewModel.updateState { it.copy(exportDpi = v.roundToInt()) } },
          valueRange = 72f..600f,
        )
      }
    }

    if (isSvg) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("SVG vector export options", style = MaterialTheme.typography.titleMedium)
        SwitchRow(
          title = "Keep text as SVG <text>",
          subtitle = "Preserve selectable text nodes alongside vector lines, rectangles, and curves",
          checked = state.svgTextAsText,
          onCheckedChange = { v -> viewModel.updateState { it.copy(svgTextAsText = v) } },
        )
        SliderRow(
          label = "Raster fallback DPI",
          valueLabel = "${state.exportDpi} DPI",
          value = state.exportDpi.toFloat(),
          onValueChange = { v -> viewModel.updateState { it.copy(exportDpi = v.roundToInt()) } },
          valueRange = 96f..300f,
        )
      }
    }

    if (isPdfA) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("PDF/A archival standard", style = MaterialTheme.typography.titleMedium)
        FlowRow(
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          PdfALevel.entries.forEach { level ->
            AppChip(
              label = level.label,
              selected = state.pdfALevel == level,
              onClick = { viewModel.updateState { it.copy(pdfALevel = level) } },
            )
          }
        }
      }
    }

    // 5. Shared OCR options card for scanned pages
    if (supportsOcr) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth().testTag("ocr_options_card"),
      ) {
        Row(
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Icon(Icons.Rounded.AutoAwesome, contentDescription = null, tint = accent.iconTint)
          Text("OCR for scanned pages", style = MaterialTheme.typography.titleMedium)
        }
        SwitchRow(
          title = "Auto-OCR scanned pages",
          subtitle = "Automatically recognize text on image-only pages or broken font maps",
          checked = state.ocrForScans,
          onCheckedChange = { v -> viewModel.updateState { it.copy(ocrForScans = v) } },
        )

        if (state.ocrForScans) {
          SegmentedControl(
            options = listOf(false, true),
            selected = state.ocrUseTesseract,
            onSelect = { useTess -> viewModel.updateState { it.copy(ocrUseTesseract = useTess) } },
            labelFor = { useTess -> if (useTess) "Tesseract (multi-lang)" else "ML Kit (fast)" },
          )

          Text("OCR language", style = MaterialTheme.typography.labelLarge)
          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          ) {
            state.availableTesseractLangs.forEach { pack ->
              val isInstalled = pack.code in state.installedTesseractLangs
              val chipLabel =
                if (state.ocrUseTesseract && isInstalled) "${pack.displayName} ✓"
                else pack.displayName
              AppChip(
                label = chipLabel,
                selected = state.ocrLanguage == pack.code,
                onClick = { viewModel.updateState { it.copy(ocrLanguage = pack.code) } },
              )
            }
          }

          if (state.ocrUseTesseract) {
            val selectedPack = state.availableTesseractLangs.firstOrNull { it.code == state.ocrLanguage }
            val installed = state.ocrLanguage in state.installedTesseractLangs
            if (installed) {
              Row(
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = accent.iconTint)
                Text(
                  text = "${selectedPack?.displayName ?: state.ocrLanguage} offline pack ready",
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
              }
            } else if (state.downloadingTesseractLang == state.ocrLanguage) {
              LinearProgressIndicator(
                progress = { state.tesseractDownloadProgress },
                modifier = Modifier.fillMaxWidth(),
              )
            } else {
              TonalButton(
                text = "Download ${selectedPack?.displayName ?: state.ocrLanguage} pack (~${selectedPack?.approxSizeMb ?: 2f} MB)",
                icon = Icons.Rounded.Download,
                onClick = { viewModel.downloadTesseractLanguage(state.ocrLanguage) },
                modifier = Modifier.fillMaxWidth().testTag("download_ocr_pack_button"),
              )
            }
            state.tesseractStatusMessage?.let { msg ->
              Text(
                text = msg,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          SliderRow(
            label = "OCR raster DPI",
            valueLabel = "${state.ocrDpi} DPI",
            value = state.ocrDpi.toFloat(),
            onValueChange = { v -> viewModel.updateState { it.copy(ocrDpi = v.roundToInt()) } },
            valueRange = 150f..400f,
          )
          SwitchRow(
            title = "Deskew scans before OCR",
            subtitle = "Straighten tilted camera scans for higher recognition accuracy",
            checked = state.ocrDeskew,
            onCheckedChange = { v -> viewModel.updateState { it.copy(ocrDeskew = v) } },
          )
        }
      }
    }

    // 6. Primary action button
    PrimaryButton(
      text =
        if (state.items.size > 1) "Convert ${state.items.size} PDFs"
        else "Convert now",
      icon = Icons.Rounded.Transform,
      onClick = { viewModel.executeConversion(toolTitle, serverBaseUrl) },
      modifier = Modifier.fillMaxWidth().testTag("convert_from_pdf_start_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xxl))
  }
}
