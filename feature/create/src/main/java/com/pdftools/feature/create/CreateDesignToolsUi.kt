package com.pdftools.feature.create

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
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
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.CreditCard
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.usecase.CardPreset
import com.pdftools.core.pdf.usecase.CardSideDesign
import com.pdftools.core.pdf.usecase.CollageCellTransform
import com.pdftools.core.pdf.usecase.CollageExportFormat
import com.pdftools.core.pdf.usecase.CollageTemplate
import com.pdftools.core.pdf.usecase.CollageTextSticker
import com.pdftools.core.pdf.usecase.DesignedFormField
import com.pdftools.core.pdf.usecase.FormDesignerFieldType
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfCanvasBackgroundSwatches
import com.pdftools.core.ui.theme.PdfInkSwatches
import com.pdftools.core.ui.theme.PdfPaperDarkInk
import com.pdftools.core.ui.theme.PdfPaperWhite
import java.util.UUID
import kotlin.math.roundToInt

// ==================== 7. PHOTO COLLAGE ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PhotoCollageUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  val cfg = state.collageConfig
  var stickerInput by remember { mutableStateOf("") }
  var selectedSlotIdx by remember { mutableIntStateOf(0) }

  val photosPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia(maxItems = 9)) { uris ->
      if (uris.isNotEmpty()) viewModel.onFilesPicked(uris)
    }
  val bgPhotoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      viewModel.setCollageBackgroundPhoto(uri)
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Photos (${state.imageItems.size}/9)", style = MaterialTheme.typography.titleMedium)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        TonalButton(
          text = "Pick 2–9 Photos",
          icon = Icons.Rounded.PhotoLibrary,
          onClick = { photosPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
          modifier = Modifier.weight(1f).testTag("collage_pick_photos_button"),
        )
        TonalButton(
          text = if (state.collageBgPhotoFile != null) "Clear BG Photo" else "BG Photo",
          icon = Icons.Rounded.Image,
          onClick = {
            if (state.collageBgPhotoFile != null) viewModel.setCollageBackgroundPhoto(null)
            else bgPhotoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
          },
          modifier = Modifier.weight(1f),
        )
      }

      Text("Layout template", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        CollageTemplate.entries.forEach { tpl ->
          AppChip(
            label = tpl.label,
            selected = cfg.template == tpl,
            onClick = { viewModel.updateCollageConfig { it.copy(template = tpl) } },
            accent = accent,
          )
        }
      }
    }

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Spacing, corners & borders", style = MaterialTheme.typography.titleMedium)
      SliderRow(
        label = "Grid spacing",
        value = cfg.spacingPx,
        valueRange = 0f..64f,
        onValueChange = { v -> viewModel.updateCollageConfig { it.copy(spacingPx = v) } },
        valueLabel = "${cfg.spacingPx.roundToInt()} px",
      )
      SliderRow(
        label = "Corner radius",
        value = cfg.cornerRadiusPx,
        valueRange = 0f..80f,
        onValueChange = { v -> viewModel.updateCollageConfig { it.copy(cornerRadiusPx = v) } },
        valueLabel = "${cfg.cornerRadiusPx.roundToInt()} px",
      )
      SliderRow(
        label = "Photo border width",
        value = cfg.borderWidthPx,
        valueRange = 0f..24f,
        onValueChange = { v -> viewModel.updateCollageConfig { it.copy(borderWidthPx = v) } },
        valueLabel = "${cfg.borderWidthPx.roundToInt()} px",
      )

      Text("Background color", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        PdfCanvasBackgroundSwatches.forEach { swatch ->
          val selected = (cfg.backgroundRgb and 0xFFFFFF) == (swatch.argb and 0xFFFFFF)
          Box(
            modifier =
              Modifier
                .size(AppSpacing.xxl)
                .clip(CircleShape)
                .background(swatch.color)
                .border(
                  if (selected) AppSpacing.stroke else AppSpacing.hairline,
                  if (selected) accent.iconTint else MaterialTheme.colorScheme.outline,
                  CircleShape,
                )
                .clickable { viewModel.updateCollageConfig { it.copy(backgroundRgb = swatch.argb and 0xFFFFFF) } },
          )
        }
      }

      if (state.imageItems.isNotEmpty()) {
        Text("Pan & zoom cell #${selectedSlotIdx + 1}", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          state.imageItems.indices.forEach { idx ->
            AppChip(
              label = "Photo ${idx + 1}",
              selected = selectedSlotIdx == idx,
              onClick = { selectedSlotIdx = idx },
              accent = accent,
            )
          }
        }
        val currentTr = cfg.cellTransforms[selectedSlotIdx] ?: CollageCellTransform()
        SliderRow(
          label = "Zoom",
          value = currentTr.zoom,
          valueRange = 1f..2.5f,
          onValueChange = { z ->
            viewModel.updateCollageConfig {
              it.copy(cellTransforms = it.cellTransforms + (selectedSlotIdx to currentTr.copy(zoom = z)))
            }
          },
          valueLabel = "${(currentTr.zoom * 100).roundToInt()}%",
        )
        SliderRow(
          label = "Horizontal pan",
          value = currentTr.panX,
          valueRange = -0.5f..0.5f,
          onValueChange = { px ->
            viewModel.updateCollageConfig {
              it.copy(cellTransforms = it.cellTransforms + (selectedSlotIdx to currentTr.copy(panX = px)))
            }
          },
          valueLabel = "${(currentTr.panX * 100).roundToInt()}%",
        )
      }

      Text("Text stickers", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        OutlinedTextField(
          value = stickerInput,
          onValueChange = { stickerInput = it },
          label = { Text("Sticker caption") },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.weight(1f),
        )
        TonalButton(
          text = "Add",
          icon = Icons.Rounded.Add,
          onClick = {
            if (stickerInput.isNotBlank()) {
              val nextY = (0.15f + cfg.stickers.size * 0.15f).coerceAtMost(0.92f)
              viewModel.updateCollageConfig { it.copy(stickers = it.stickers + CollageTextSticker(text = stickerInput.trim(), normY = nextY)) }
              stickerInput = ""
            }
          },
        )
      }
      cfg.stickers.forEachIndexed { idx, sticker ->
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text("Sticker: ${sticker.text}", style = MaterialTheme.typography.bodySmall)
          IconButton(onClick = {
            viewModel.updateCollageConfig {
              it.copy(stickers = it.stickers.filterIndexed { i, _ -> i != idx })
            }
          }) { Icon(Icons.Rounded.Delete, contentDescription = "Remove sticker") }
        }
      }

      Text("Export format", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      SegmentedControl(
        options = CollageExportFormat.entries,
        selected = cfg.format,
        onSelect = { fmt -> viewModel.updateCollageConfig { it.copy(format = fmt) } },
        labelFor = { it.label },
        testTagPrefix = "collage_export_format",
      )
    }

    state.statusError?.let {
      Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Export Collage (${cfg.format.label})",
      icon = Icons.Rounded.GridView,
      enabled = state.imageItems.size >= 2,
      onClick = viewModel::executePhotoCollage,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("collage_export_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ==================== 8. CREATE CARD ====================

private enum class CardSideTab(val label: String) {
  FRONT("Front side"),
  BACK("Back side"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreateCardUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  var activeSideTab by remember { mutableStateOf(CardSideTab.FRONT) }
  val isFront = activeSideTab == CardSideTab.FRONT
  val activeDesign = if (isFront) state.cardFront else state.cardBack

  fun updateActiveDesign(transform: (CardSideDesign) -> CardSideDesign) {
    viewModel.updateCardState { st ->
      if (isFront) st.copy(cardFront = transform(st.cardFront))
      else st.copy(cardBack = transform(st.cardBack))
    }
  }

  val logoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      viewModel.setCardLogo(isFront, uri)
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    // Live card preview
    val previewAspect = (state.cardPreset.widthMm / state.cardPreset.heightMm).coerceIn(1.2f, 1.8f)
    val bgColor = Color((0xFF shl 24) or (activeDesign.backgroundRgb and 0xFFFFFF))
    val accColor = Color((0xFF shl 24) or (activeDesign.accentRgb and 0xFFFFFF))
    val txtColor = Color((0xFF shl 24) or (activeDesign.textRgb and 0xFFFFFF))

    Surface(
      shape = AppShapes.card,
      color = bgColor,
      shadowElevation = GlassElevation.FLOATING.shadowDp,
      modifier = Modifier.fillMaxWidth().aspectRatio(previewAspect).testTag("card_live_preview"),
    ) {
      Column(modifier = Modifier.fillMaxSize()) {
        Box(modifier = Modifier.fillMaxWidth().height(AppSpacing.sm).background(accColor))
        Column(
          modifier = Modifier.fillMaxSize().padding(AppSpacing.xl),
          verticalArrangement = Arrangement.SpaceBetween,
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            Text(activeDesign.title.ifBlank { "Card Title" }, style = MaterialTheme.typography.headlineSmall, color = txtColor, fontWeight = FontWeight.Bold)
            Text(activeDesign.subtitle, style = MaterialTheme.typography.titleSmall, color = accColor)
          }
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
            if (activeDesign.bodyLine1.isNotBlank()) Text(activeDesign.bodyLine1, style = MaterialTheme.typography.bodySmall, color = txtColor)
            if (activeDesign.bodyLine2.isNotBlank()) Text(activeDesign.bodyLine2, style = MaterialTheme.typography.bodySmall, color = txtColor)
          }
        }
      }
    }

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Card size preset", style = MaterialTheme.typography.titleMedium)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        CardPreset.entries.forEach { preset ->
          AppChip(
            label = preset.label,
            selected = state.cardPreset == preset,
            onClick = { viewModel.updateCardState { it.copy(cardPreset = preset) } },
            accent = accent,
          )
        }
      }

      SegmentedControl(
        options = CardSideTab.entries,
        selected = activeSideTab,
        onSelect = { activeSideTab = it },
        labelFor = { it.label },
        testTagPrefix = "card_side_tab",
      )

      OutlinedTextField(
        value = activeDesign.title,
        onValueChange = { v -> updateActiveDesign { it.copy(title = v) } },
        label = { Text("Headline / Name") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth().testTag("card_title_input"),
      )
      OutlinedTextField(
        value = activeDesign.subtitle,
        onValueChange = { v -> updateActiveDesign { it.copy(subtitle = v) } },
        label = { Text("Subtitle / Role") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth(),
      )
      OutlinedTextField(
        value = activeDesign.bodyLine1,
        onValueChange = { v -> updateActiveDesign { it.copy(bodyLine1 = v) } },
        label = { Text("Line 1 (Email / Website / Greeting)") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth(),
      )
      OutlinedTextField(
        value = activeDesign.bodyLine2,
        onValueChange = { v -> updateActiveDesign { it.copy(bodyLine2 = v) } },
        label = { Text("Line 2 (Phone / Address)") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth(),
      )

      TonalButton(
        text = if (activeDesign.logoBytes != null) "Remove Logo" else "Add Logo Image",
        icon = Icons.Rounded.Image,
        onClick = {
          if (activeDesign.logoBytes != null) viewModel.setCardLogo(isFront, null)
          else logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
        },
        modifier = Modifier.fillMaxWidth(),
      )

      Text("Background color", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        PdfCanvasBackgroundSwatches.forEach { swatch ->
          val rgb = swatch.argb and 0xFFFFFF
          val isLightBg = rgb == (PdfCanvasBackgroundSwatches[0].argb and 0xFFFFFF) ||
            rgb == (PdfCanvasBackgroundSwatches[1].argb and 0xFFFFFF) ||
            rgb == (PdfCanvasBackgroundSwatches[2].argb and 0xFFFFFF)
          Box(
            modifier =
              Modifier
                .size(AppSpacing.xxl)
                .clip(CircleShape)
                .background(swatch.color)
                .border(
                  if ((activeDesign.backgroundRgb and 0xFFFFFF) == rgb) AppSpacing.stroke else AppSpacing.hairline,
                  if ((activeDesign.backgroundRgb and 0xFFFFFF) == rgb) accent.iconTint else MaterialTheme.colorScheme.outline,
                  CircleShape,
                )
                .clickable {
                  val autoText = if (isLightBg) (PdfInkSwatches.first().argb and 0xFFFFFF) else (PdfCanvasBackgroundSwatches.first().argb and 0xFFFFFF)
                  updateActiveDesign { it.copy(backgroundRgb = rgb, textRgb = autoText) }
                },
          )
        }
      }

      Text("Accent stripe color", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        PdfInkSwatches.forEach { swatch ->
          val rgb = swatch.argb and 0xFFFFFF
          Box(
            modifier =
              Modifier
                .size(AppSpacing.xxl)
                .clip(CircleShape)
                .background(swatch.color)
                .border(
                  if ((activeDesign.accentRgb and 0xFFFFFF) == rgb) AppSpacing.stroke else AppSpacing.hairline,
                  if ((activeDesign.accentRgb and 0xFFFFFF) == rgb) accent.iconTint else MaterialTheme.colorScheme.outline,
                  CircleShape,
                )
                .clickable { updateActiveDesign { it.copy(accentRgb = rgb) } },
          )
        }
      }

      SwitchRow(
        title = "Include back side (2-page PDF)",
        subtitle = "Print double-sided card front and back",
        checked = state.cardIncludeBack,
        onCheckedChange = { v -> viewModel.updateCardState { it.copy(cardIncludeBack = v) } },
      )
      SwitchRow(
        title = "Add 3mm print bleed & crop marks",
        subtitle = "Professional trim marks for print shops",
        checked = state.cardBleedAndCropMarks,
        onCheckedChange = { v -> viewModel.updateCardState { it.copy(cardBleedAndCropMarks = v) } },
      )
      SwitchRow(
        title = "Export front as high-res PNG instead of PDF",
        subtitle = "300 DPI PNG image for sharing online",
        checked = state.cardExportPng,
        onCheckedChange = { v -> viewModel.updateCardState { it.copy(cardExportPng = v) } },
      )
    }

    PrimaryButton(
      text = if (state.cardExportPng) "Export Card PNG" else "Export Print-Ready PDF",
      icon = Icons.Rounded.CreditCard,
      onClick = viewModel::executeCreateCard,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("card_export_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ==================== 9. CREATE PDF FORM ====================

private enum class FormBuilderMode(val label: String) {
  DESIGN("Design fields"),
  PREVIEW_FILL("Fill preview"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CreatePdfFormUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  var builderMode by remember { mutableStateOf(FormBuilderMode.DESIGN) }
  var previewValues by remember { mutableStateOf<Map<String, String>>(emptyMap()) }
  var previewChecks by remember { mutableStateOf<Map<String, Boolean>>(emptyMap()) }

  val basePdfPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) viewModel.onFilesPicked(listOf(uri))
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    SegmentedControl(
      options = FormBuilderMode.entries,
      selected = builderMode,
      onSelect = { builderMode = it },
      labelFor = { it.label },
      testTagPrefix = "form_builder_mode",
    )

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Base document", style = MaterialTheme.typography.titleMedium)
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text(
          text = state.formBasePdfName ?: "Blank A4 page",
          style = MaterialTheme.typography.bodyMedium,
          modifier = Modifier.weight(1f),
        )
        TonalButton(
          text = if (state.formBasePdfName != null) "Use Blank" else "Pick Existing PDF",
          icon = Icons.Rounded.UploadFile,
          onClick = {
            if (state.formBasePdfName != null) viewModel.clearFormBasePdf()
            else basePdfPicker.launch(arrayOf("application/pdf"))
          },
        )
      }
    }

    if (builderMode == FormBuilderMode.PREVIEW_FILL) {
      Surface(
        shape = AppShapes.card,
        color = PdfPaperWhite,
        shadowElevation = GlassElevation.RAISED.shadowDp,
        modifier = Modifier.fillMaxWidth().testTag("form_fill_preview_surface"),
      ) {
        Column(
          modifier = Modifier.fillMaxWidth().padding(AppSpacing.xl),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
        ) {
          Text("Interactive Fill Mode Preview", style = MaterialTheme.typography.titleMedium, color = PdfPaperDarkInk)
          state.formFields.forEach { field ->
            when (field.type) {
              FormDesignerFieldType.CHECKBOX -> {
                Row(verticalAlignment = Alignment.CenterVertically) {
                  Checkbox(
                    checked = previewChecks[field.id] ?: false,
                    onCheckedChange = { previewChecks = previewChecks + (field.id to it) },
                  )
                  Text(field.name + if (field.required) " *" else "", color = PdfPaperDarkInk)
                }
              }
              FormDesignerFieldType.RADIO_GROUP, FormDesignerFieldType.DROPDOWN -> {
                Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  Text(field.name, style = MaterialTheme.typography.labelLarge, color = PdfPaperDarkInk)
                  FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                    field.options.forEach { opt ->
                      AppChip(
                        label = opt,
                        selected = previewValues[field.id] == opt,
                        onClick = { previewValues = previewValues + (field.id to opt) },
                        accent = accent,
                      )
                    }
                  }
                }
              }
              FormDesignerFieldType.BUTTON -> {
                TonalButton(text = field.defaultValue.ifBlank { field.name }, onClick = {})
              }
              else -> {
                OutlinedTextField(
                  value = previewValues[field.id] ?: field.defaultValue,
                  onValueChange = { previewValues = previewValues + (field.id to it) },
                  label = { Text("${field.name} (${field.type.label})" + if (field.required) " *" else "") },
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
            }
          }
        }
      }
    } else {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Add AcroForm field", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          FormDesignerFieldType.entries.forEach { fieldType ->
            AppChip(
              label = fieldType.label,
              selected = false,
              leadingIcon = Icons.Rounded.Add,
              onClick = {
                val count = state.formFields.size
                val top = (0.10f + (count % 8) * 0.10f).coerceAtMost(0.84f)
                val height = if (fieldType == FormDesignerFieldType.CHECKBOX) 0.04f else 0.055f
                val width = if (fieldType == FormDesignerFieldType.CHECKBOX) 0.06f else 0.72f
                val field =
                  DesignedFormField(
                    id = UUID.randomUUID().toString(),
                    type = fieldType,
                    name = "${fieldType.name.lowercase()}_${count + 1}",
                    pageIndex = 0,
                    rect = NormalizedRect(0.10f, top, (0.10f + width).coerceAtMost(0.92f), (top + height).coerceAtMost(0.95f)),
                    defaultValue = if (fieldType == FormDesignerFieldType.BUTTON) "Submit" else "",
                  )
                viewModel.updateFormFields(state.formFields + field)
              },
              accent = accent,
            )
          }
        }
      }

      state.formFields.forEachIndexed { idx, field ->
        GlassCard(
          elevation = GlassElevation.FLAT,
          contentPadding = PaddingValues(AppSpacing.md),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs), verticalAlignment = Alignment.CenterVertically) {
              Icon(Icons.Rounded.CheckBox, contentDescription = null, tint = accent.iconTint, modifier = Modifier.size(AppSpacing.iconSm))
              Text("#${idx + 1} • ${field.type.label}", style = MaterialTheme.typography.titleSmall)
            }
            IconButton(onClick = { viewModel.updateFormFields(state.formFields.filterNot { it.id == field.id }) }) {
              Icon(Icons.Rounded.Delete, contentDescription = "Remove form field")
            }
          }
          OutlinedTextField(
            value = field.name,
            onValueChange = { v ->
              viewModel.updateFormFields(state.formFields.map { if (it.id == field.id) it.copy(name = v) else it })
            },
            label = { Text("Field name") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
          if (field.type == FormDesignerFieldType.DROPDOWN || field.type == FormDesignerFieldType.RADIO_GROUP) {
            OutlinedTextField(
              value = field.options.joinToString(", "),
              onValueChange = { csv ->
                val opts = csv.split(",").map { it.trim() }.filter { it.isNotBlank() }
                viewModel.updateFormFields(state.formFields.map { if (it.id == field.id) it.copy(options = opts.ifEmpty { listOf("Option 1") }) else it })
              },
              label = { Text("Choices (comma-separated)") },
              singleLine = true,
              shape = AppShapes.input,
              modifier = Modifier.fillMaxWidth(),
            )
          } else {
            OutlinedTextField(
              value = field.defaultValue,
              onValueChange = { v ->
                viewModel.updateFormFields(state.formFields.map { if (it.id == field.id) it.copy(defaultValue = v) else it })
              },
              label = { Text("Default value / label") },
              singleLine = true,
              shape = AppShapes.input,
              modifier = Modifier.fillMaxWidth(),
            )
          }
          SwitchRow(
            title = "Required field",
            checked = field.required,
            onCheckedChange = { req ->
              viewModel.updateFormFields(state.formFields.map { if (it.id == field.id) it.copy(required = req) else it })
            },
          )
        }
      }
    }

    state.statusError?.let {
      Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Export Fillable AcroForm PDF (${state.formFields.size} fields)",
      icon = Icons.Rounded.PictureAsPdf,
      enabled = state.formFields.isNotEmpty(),
      onClick = viewModel::executeCreatePdfForm,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("form_export_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
