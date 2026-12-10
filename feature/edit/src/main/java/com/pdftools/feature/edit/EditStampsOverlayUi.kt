package com.pdftools.feature.edit

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.pdftools.core.pdf.usecase.HeaderFooterConfig
import com.pdftools.core.pdf.usecase.HeaderFooterTokenFormatter
import com.pdftools.core.pdf.usecase.NinePointAnchor
import com.pdftools.core.pdf.usecase.OverlayMappingMode
import com.pdftools.core.pdf.usecase.PageNumberConfig
import com.pdftools.core.pdf.usecase.PageNumberFormat
import com.pdftools.core.pdf.usecase.PageNumberFormatter
import com.pdftools.core.pdf.usecase.PageNumberPosition
import com.pdftools.core.pdf.usecase.PdfOverlayConfig
import com.pdftools.core.pdf.usecase.PdfStandardFontFamily
import com.pdftools.core.pdf.usecase.WatermarkConfig
import com.pdftools.core.pdf.usecase.WatermarkLayer
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageRangeInput
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfInkSwatches
import kotlin.math.roundToInt

// ============================================================================
// 5. ADD WATERMARK OPTIONS UI
// ============================================================================

@Composable
fun AddWatermarkOptionsUi(
  doc: LoadedEditDoc,
  state: EditUiState,
  accent: CategoryAccent,
  viewModel: EditViewModel,
) {
  var isImage by remember { mutableStateOf(false) }
  var text by remember { mutableStateOf("CONFIDENTIAL") }
  var fontFamily by remember { mutableStateOf(PdfStandardFontFamily.HELVETICA) }
  var fontSize by remember { mutableFloatStateOf(44f) }
  var colorSwatch by remember { mutableStateOf(PdfInkSwatches[2]) }
  var opacity by remember { mutableFloatStateOf(0.30f) }
  var rotation by remember { mutableFloatStateOf(-35f) }
  var anchor by remember { mutableStateOf(NinePointAnchor.CENTER) }
  var tiled by remember { mutableStateOf(false) }
  var layer by remember { mutableStateOf(WatermarkLayer.IN_FRONT) }
  var pageRange by remember { mutableStateOf("") }

  val imagePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) viewModel.setWatermarkImage(uri)
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Watermark Type", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          FilterChip(selected = !isImage, onClick = { isImage = false }, label = { Text("Text Watermark") })
          FilterChip(selected = isImage, onClick = { isImage = true }, label = { Text("Image Watermark") })
        }

        if (!isImage) {
          OutlinedTextField(
            value = text,
            onValueChange = { text = it },
            label = { Text("Watermark text") },
            modifier = Modifier.fillMaxWidth().testTag("watermark_text_input"),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            PdfStandardFontFamily.entries.forEach { fam ->
              FilterChip(selected = fontFamily == fam, onClick = { fontFamily = fam }, label = { Text(fam.label) })
            }
          }
          Text("Font size: ${fontSize.roundToInt()} pt", style = MaterialTheme.typography.labelMedium)
          Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 14f..96f)
          ColorSwatchRow(swatches = PdfInkSwatches, selected = colorSwatch, onSelect = { colorSwatch = it })
        } else {
          TonalButton(
            text = state.watermarkImageName ?: "Pick watermark image",
            icon = Icons.Rounded.Image,
            onClick = {
              imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Placement & Appearance", style = MaterialTheme.typography.titleSmall)
        Text("Opacity: ${(opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.08f..1.0f)

        Text("Rotation: ${rotation.roundToInt()}°", style = MaterialTheme.typography.labelMedium)
        Slider(value = rotation, onValueChange = { rotation = it }, valueRange = -180f..180f)

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Tile across entire page", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = tiled, onCheckedChange = { tiled = it })
        }

        if (!tiled) {
          Text("9-Point Grid Position", style = MaterialTheme.typography.labelMedium)
          val rows = NinePointAnchor.entries.chunked(3)
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            rows.forEach { rowItems ->
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
              ) {
                rowItems.forEach { a ->
                  FilterChip(
                    selected = anchor == a,
                    onClick = { anchor = a },
                    label = { Text(a.label, style = MaterialTheme.typography.labelSmall) },
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          WatermarkLayer.entries.forEach { l ->
            FilterChip(selected = layer == l, onClick = { layer = l }, label = { Text(l.label) })
          }
        }

        PageRangeInput(
          value = pageRange,
          onValueChange = { pageRange = it },
          pageCount = doc.pageCount,
          label = "Page range (leave empty for all pages)",
        )
      }
    }

    PrimaryButton(
      text = "Apply Watermark",
      enabled = if (isImage) state.watermarkImageFile != null else text.isNotBlank(),
      onClick = {
        viewModel.runWatermark(
          WatermarkConfig(
            isImage = isImage,
            text = text,
            fontFamily = fontFamily,
            fontSizePt = fontSize,
            colorArgb = colorSwatch.argb,
            opacity = opacity,
            rotationDegrees = rotation,
            anchor = anchor,
            tiled = tiled,
            layer = layer,
            pageRange = pageRange,
          )
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("apply_watermark_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 6. ADD PAGE NUMBERS OPTIONS UI
// ============================================================================

@Composable
fun AddPageNumbersOptionsUi(
  doc: LoadedEditDoc,
  accent: CategoryAccent,
  viewModel: EditViewModel,
) {
  var position by remember { mutableStateOf(PageNumberPosition.BOTTOM_CENTER) }
  var format by remember { mutableStateOf(PageNumberFormat.PAGE_N_OF_TOTAL) }
  var startNumberText by remember { mutableStateOf("1") }
  var fontFamily by remember { mutableStateOf(PdfStandardFontFamily.HELVETICA) }
  var fontSize by remember { mutableFloatStateOf(11f) }
  var colorSwatch by remember { mutableStateOf(PdfInkSwatches.first()) }
  var marginPt by remember { mutableFloatStateOf(28f) }
  var skipFirst by remember { mutableStateOf(false) }
  var pageRange by remember { mutableStateOf("") }

  val startNum = startNumberText.toIntOrNull()?.coerceAtLeast(1) ?: 1
  val previewLabel = PageNumberFormatter.format(startNum, doc.pageCount + startNum - 1, format)

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Preview: $previewLabel", style = MaterialTheme.typography.titleSmall, color = accent.iconTint)

        Text("Position", style = MaterialTheme.typography.labelMedium)
        PageNumberPosition.entries.chunked(3).forEach { row ->
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            row.forEach { pos ->
              FilterChip(
                selected = position == pos,
                onClick = { position = pos },
                label = { Text(pos.label, style = MaterialTheme.typography.labelSmall) },
                modifier = Modifier.weight(1f),
              )
            }
          }
        }

        Text("Format", style = MaterialTheme.typography.labelMedium)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          PageNumberFormat.entries.forEach { fmt ->
            FilterChip(selected = format == fmt, onClick = { format = fmt }, label = { Text(fmt.label) })
          }
        }

        OutlinedTextField(
          value = startNumberText,
          onValueChange = { startNumberText = it.filter { ch -> ch.isDigit() } },
          label = { Text("Starting number") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Skip first page (cover page)", style = MaterialTheme.typography.bodyMedium)
          Switch(checked = skipFirst, onCheckedChange = { skipFirst = it })
        }

        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          PdfStandardFontFamily.entries.forEach { f ->
            FilterChip(selected = fontFamily == f, onClick = { fontFamily = f }, label = { Text(f.label) })
          }
        }
        Text("Font size: ${fontSize.roundToInt()} pt · Margin: ${marginPt.roundToInt()} pt", style = MaterialTheme.typography.labelMedium)
        Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 7f..24f)
        Slider(value = marginPt, onValueChange = { marginPt = it }, valueRange = 12f..80f)
        ColorSwatchRow(swatches = PdfInkSwatches, selected = colorSwatch, onSelect = { colorSwatch = it })

        PageRangeInput(
          value = pageRange,
          onValueChange = { pageRange = it },
          pageCount = doc.pageCount,
          label = "Page range (optional)",
        )
      }
    }

    PrimaryButton(
      text = "Add Page Numbers",
      onClick = {
        viewModel.runPageNumbers(
          PageNumberConfig(
            position = position,
            format = format,
            startNumber = startNum,
            fontFamily = fontFamily,
            fontSizePt = fontSize,
            colorArgb = colorSwatch.argb,
            marginPt = marginPt,
            skipFirstPage = skipFirst,
            pageRange = pageRange,
          )
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("apply_page_numbers_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 7. ADD HEADER & FOOTER OPTIONS UI (with Live Token Preview)
// ============================================================================

@Composable
fun AddHeaderFooterOptionsUi(
  doc: LoadedEditDoc,
  accent: CategoryAccent,
  viewModel: EditViewModel,
) {
  var hLeft by remember { mutableStateOf("") }
  var hCenter by remember { mutableStateOf("{title}") }
  var hRight by remember { mutableStateOf("{date}") }
  var fLeft by remember { mutableStateOf("{filename}") }
  var fCenter by remember { mutableStateOf("") }
  var fRight by remember { mutableStateOf("Page {page} of {total}") }
  var fontFamily by remember { mutableStateOf(PdfStandardFontFamily.HELVETICA) }
  var fontSize by remember { mutableFloatStateOf(10f) }
  var colorSwatch by remember { mutableStateOf(PdfInkSwatches.first()) }
  var marginPt by remember { mutableFloatStateOf(28f) }
  var pageRange by remember { mutableStateOf("") }

  val tokens = listOf("{page}", "{total}", "{date}", "{filename}", "{title}")

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    // Live preview card
    GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Live Page 1 Preview", style = MaterialTheme.typography.titleSmall, color = accent.iconTint)
        Surface(shape = AppShapes.input, color = MaterialTheme.colorScheme.surfaceContainerHigh, modifier = Modifier.fillMaxWidth()) {
          Column(modifier = Modifier.padding(AppSpacing.md), verticalArrangement = Arrangement.spacedBy(AppSpacing.lg)) {
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(HeaderFooterTokenFormatter.resolve(hLeft, 1, doc.pageCount, doc.displayName, ""), style = MaterialTheme.typography.labelSmall)
              Text(HeaderFooterTokenFormatter.resolve(hCenter, 1, doc.pageCount, doc.displayName, ""), style = MaterialTheme.typography.labelSmall)
              Text(HeaderFooterTokenFormatter.resolve(hRight, 1, doc.pageCount, doc.displayName, ""), style = MaterialTheme.typography.labelSmall)
            }
            Text(
              text = "— Document Content —",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.align(Alignment.CenterHorizontally),
            )
            Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
              Text(HeaderFooterTokenFormatter.resolve(fLeft, 1, doc.pageCount, doc.displayName, ""), style = MaterialTheme.typography.labelSmall)
              Text(HeaderFooterTokenFormatter.resolve(fCenter, 1, doc.pageCount, doc.displayName, ""), style = MaterialTheme.typography.labelSmall)
              Text(HeaderFooterTokenFormatter.resolve(fRight, 1, doc.pageCount, doc.displayName, ""), style = MaterialTheme.typography.labelSmall)
            }
          }
        }
        Text("Supported tokens: ${tokens.joinToString("  ")}", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Header (Left / Center / Right)", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(value = hLeft, onValueChange = { hLeft = it }, label = { Text("Header left") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = hCenter, onValueChange = { hCenter = it }, label = { Text("Header center") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = hRight, onValueChange = { hRight = it }, label = { Text("Header right") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Spacer(modifier = Modifier.height(AppSpacing.xs))
        Text("Footer (Left / Center / Right)", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(value = fLeft, onValueChange = { fLeft = it }, label = { Text("Footer left") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = fCenter, onValueChange = { fCenter = it }, label = { Text("Footer center") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        OutlinedTextField(value = fRight, onValueChange = { fRight = it }, label = { Text("Footer right") }, singleLine = true, modifier = Modifier.fillMaxWidth())

        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          PdfStandardFontFamily.entries.forEach { fam ->
            FilterChip(selected = fontFamily == fam, onClick = { fontFamily = fam }, label = { Text(fam.label) })
          }
        }
        Text("Size: ${fontSize.roundToInt()} pt · Margin: ${marginPt.roundToInt()} pt", style = MaterialTheme.typography.labelMedium)
        Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 7f..20f)
        Slider(value = marginPt, onValueChange = { marginPt = it }, valueRange = 12f..80f)
        ColorSwatchRow(swatches = PdfInkSwatches, selected = colorSwatch, onSelect = { colorSwatch = it })
        PageRangeInput(value = pageRange, onValueChange = { pageRange = it }, pageCount = doc.pageCount, label = "Page range (optional)")
      }
    }

    PrimaryButton(
      text = "Apply Header & Footer",
      onClick = {
        viewModel.runHeaderFooter(
          HeaderFooterConfig(
            headerLeft = hLeft,
            headerCenter = hCenter,
            headerRight = hRight,
            footerLeft = fLeft,
            footerCenter = fCenter,
            footerRight = fRight,
            fontFamily = fontFamily,
            fontSizePt = fontSize,
            colorArgb = colorSwatch.argb,
            marginPt = marginPt,
            pageRange = pageRange,
          )
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("apply_header_footer_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 8. PDF OVERLAY OPTIONS UI
// ============================================================================

@Composable
fun PdfOverlayOptionsUi(
  doc: LoadedEditDoc,
  state: EditUiState,
  accent: CategoryAccent,
  viewModel: EditViewModel,
) {
  var isUnderlay by remember { mutableStateOf(false) }
  var mappingMode by remember { mutableStateOf(OverlayMappingMode.ALL_PAGES_FIRST) }
  var opacity by remember { mutableFloatStateOf(0.75f) }
  var pageRange by remember { mutableStateOf("") }

  val overlayPdfPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.setOverlayPdfUri(uri)
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Second PDF (Letterhead / Background / Overlay)", style = MaterialTheme.typography.titleSmall)
        TonalButton(
          text = state.overlayPdfName ?: "Pick Overlay PDF",
          icon = Icons.Rounded.UploadFile,
          onClick = { overlayPdfPicker.launch(arrayOf("application/pdf")) },
          modifier = Modifier.fillMaxWidth().testTag("pick_overlay_pdf_button"),
        )

        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          FilterChip(selected = !isUnderlay, onClick = { isUnderlay = false }, label = { Text("Overlay (in front)") })
          FilterChip(selected = isUnderlay, onClick = { isUnderlay = true }, label = { Text("Underlay (behind)") })
        }

        Text("Page mapping", style = MaterialTheme.typography.labelMedium)
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          OverlayMappingMode.entries.forEach { m ->
            FilterChip(
              selected = mappingMode == m,
              onClick = { mappingMode = m },
              label = { Text(m.label) },
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }

        Text("Opacity: ${(opacity * 100).roundToInt()}%", style = MaterialTheme.typography.labelMedium)
        Slider(value = opacity, onValueChange = { opacity = it }, valueRange = 0.1f..1.0f)

        PageRangeInput(
          value = pageRange,
          onValueChange = { pageRange = it },
          pageCount = doc.pageCount,
          label = "Base PDF page range (optional)",
        )
      }
    }

    PrimaryButton(
      text = if (isUnderlay) "Apply Underlay PDF" else "Apply Overlay PDF",
      enabled = state.overlayPdfFile != null,
      onClick = {
        viewModel.runOverlay(
          PdfOverlayConfig(
            isUnderlay = isUnderlay,
            mappingMode = mappingMode,
            opacity = opacity,
            pageRange = pageRange,
          )
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("apply_overlay_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
