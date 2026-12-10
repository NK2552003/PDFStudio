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
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CloudDownload
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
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
import com.pdftools.core.pdf.usecase.OcrEngineChoice
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageRangeInput
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlin.math.roundToInt

// ============================================================================
// 5. PDF OCR OPTIONS UI (ML Kit + Downloadable Tesseract Language Packs)
// ============================================================================

@Composable
fun PdfOcrOptionsUi(
  doc: LoadedOptimizeDoc,
  state: OptimizeUiState,
  accent: CategoryAccent,
  viewModel: OptimizeViewModel,
) {
  var engineChoice by remember { mutableStateOf(OcrEngineChoice.ML_KIT) }
  var selectedLang by remember { mutableStateOf("eng") }
  var dpi by remember { mutableFloatStateOf(200f) }
  var deskew by remember { mutableStateOf(false) }
  var skipExisting by remember { mutableStateOf(true) }

  val isReady =
    engineChoice == OcrEngineChoice.ML_KIT || (selectedLang in state.installedLanguageCodes)

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("OCR Recognition Engine", style = MaterialTheme.typography.titleSmall)
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          OcrEngineChoice.entries.forEach { choice ->
            FilterChip(
              selected = engineChoice == choice,
              onClick = { engineChoice = choice },
              label = { Text(choice.label) },
              modifier = Modifier.fillMaxWidth().testTag("ocr_engine_${choice.name.lowercase()}"),
            )
          }
        }

        if (engineChoice == OcrEngineChoice.TESSERACT) {
          Text("Language Packs (downloaded offline on demand)", style = MaterialTheme.typography.labelMedium)
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            state.tesseractLanguages.forEach { pack ->
              val installed = pack.code in state.installedLanguageCodes
              val downloading = state.downloadingLanguageCode == pack.code
              Surface(
                shape = AppShapes.chip,
                color =
                  if (selectedLang == pack.code) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.45f)
                  else MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
              ) {
                Column(modifier = Modifier.padding(AppSpacing.sm), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    FilterChip(
                      selected = selectedLang == pack.code,
                      onClick = { selectedLang = pack.code },
                      label = { Text("${pack.displayName} (${pack.code})") },
                    )
                    if (installed) {
                      Row(
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                      ) {
                        Icon(Icons.Rounded.CheckCircle, contentDescription = "Installed", tint = BrandEmerald)
                        Text("Ready", style = MaterialTheme.typography.labelSmall, color = BrandEmerald)
                      }
                    } else {
                      TonalButton(
                        text = if (downloading) "Downloading…" else "${pack.approxSizeMb} MB",
                        icon = Icons.Rounded.CloudDownload,
                        enabled = state.downloadingLanguageCode == null,
                        onClick = {
                          selectedLang = pack.code
                          viewModel.downloadTesseractLanguage(pack.code)
                        },
                      )
                    }
                  }
                  if (downloading) {
                    LinearProgressIndicator(
                      progress = { state.downloadProgress },
                      modifier = Modifier.fillMaxWidth(),
                    )
                  }
                }
              }
            }
          }
          state.downloadError?.let { err ->
            Text(text = "Download error: $err", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
          }
        }
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Scan Quality & Options", style = MaterialTheme.typography.titleSmall)
        Text("Render DPI: ${dpi.roundToInt()} DPI", style = MaterialTheme.typography.labelMedium)
        Slider(value = dpi, onValueChange = { dpi = it }, valueRange = 150f..300f)
        OptionToggleRow("Deskew slightly tilted scans", deskew) { deskew = it }
        OptionToggleRow("Skip pages that already have selectable text", skipExisting) { skipExisting = it }
        Text(
          "Overlays an invisible PDF text layer (RenderingMode.NEITHER) aligned to each recognized word so the PDF becomes searchable and selectable.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    PrimaryButton(
      text =
        if (isReady) "Run OCR on ${doc.pageCount} Page(s)"
        else "Download '$selectedLang' Pack First",
      enabled = isReady,
      onClick = {
        viewModel.runOcr(
          engineChoice = engineChoice,
          languageCode = selectedLang,
          dpi = dpi.roundToInt(),
          deskew = deskew,
          skipExistingText = skipExisting,
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("run_ocr_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 6. REPAIR PDF OPTIONS UI
// ============================================================================

@Composable
fun RepairPdfOptionsUi(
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
        Text("5-Stage Progressive PDF Recovery", style = MaterialTheme.typography.titleSmall)
        Text(
          text = "File: ${doc.displayName}\n\nPDF Tools will attempt recovery in order:\n1. Lenient PDFBox parse & clean rewrite\n2. Truncated header / %%EOF patching\n3. Raw object offset scan & xref reconstruction\n4. Page-tree recovery & per-page extraction\n5. Deep content-stream text salvage\n\nA recovery report showing recovered vs. lost pages will be displayed on completion.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    PrimaryButton(
      text = "Attempt PDF Repair",
      onClick = viewModel::runRepair,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("repair_pdf_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 7. RASTERIZE PDF OPTIONS UI
// ============================================================================

@Composable
fun RasterizePdfOptionsUi(
  doc: LoadedOptimizeDoc,
  accent: CategoryAccent,
  viewModel: OptimizeViewModel,
) {
  var dpi by remember { mutableFloatStateOf(150f) }
  var quality by remember { mutableFloatStateOf(0.85f) }
  var grayscale by remember { mutableStateOf(false) }
  var pageRange by remember { mutableStateOf("") }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Rasterize to Image-Only PDF", style = MaterialTheme.typography.titleSmall)
        Text(
          "Renders every page into a static image and rebuilds a non-selectable PDF. Useful for locking typography and preventing copy/paste.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        Text("Resolution: ${dpi.roundToInt()} DPI", style = MaterialTheme.typography.labelMedium)
        Slider(value = dpi, onValueChange = { dpi = it }, valueRange = 72f..600f)

        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          listOf(72, 150, 200, 300, 600).forEach { preset ->
            FilterChip(
              selected = dpi.roundToInt() == preset,
              onClick = { dpi = preset.toFloat() },
              label = { Text("$preset DPI") },
            )
          }
        }

        Text("JPEG quality: ${(quality * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(value = quality, onValueChange = { quality = it }, valueRange = 0.40f..0.98f)

        OptionToggleRow("Convert rasterized pages to grayscale", grayscale) { grayscale = it }

        PageRangeInput(
          value = pageRange,
          onValueChange = { pageRange = it },
          pageCount = doc.pageCount,
          label = "Page range (optional)",
        )
      }
    }

    PrimaryButton(
      text = "Rasterize PDF (${dpi.roundToInt()} DPI)",
      onClick = { viewModel.runRasterize(dpi.roundToInt(), quality, grayscale, pageRange) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("rasterize_pdf_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 8. PDF TO PDF/A OPTIONS UI
// ============================================================================

@Composable
fun PdfToPdfAOptionsUi(
  doc: LoadedOptimizeDoc,
  accent: CategoryAccent,
  viewModel: OptimizeViewModel,
) {
  var level by remember { mutableStateOf(PdfALevel.PDFA_2B) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Archival Standard", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          PdfALevel.entries.forEach { lvl ->
            FilterChip(
              selected = level == lvl,
              onClick = { level = lvl },
              label = { Text(lvl.label) },
              modifier = Modifier.testTag("pdfa_level_${lvl.name.lowercase()}"),
            )
          }
        }
        Text(
          text = "Applies on-device archival normalization across ${doc.pageCount} page(s):\n• Strips encryption & forbidden JS/Launch/multimedia actions\n• Removes transparency groups when targeting PDF/A-1b\n• Attaches GTS_PDFA1 sRGB OutputIntent ICC profile\n• Writes valid XMP pdfaid:part & pdfaid:conformance metadata\n• Runs internal validation and reports any remaining unembedded font issues honestly.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }

    PrimaryButton(
      text = "Convert to ${level.label}",
      onClick = { viewModel.runPdfToPdfA(level) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("convert_pdfa_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
