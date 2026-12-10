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
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.FormatAlignCenter
import androidx.compose.material.icons.rounded.FormatAlignLeft
import androidx.compose.material.icons.rounded.FormatAlignRight
import androidx.compose.material.icons.rounded.FormatBold
import androidx.compose.material.icons.rounded.FormatItalic
import androidx.compose.material.icons.rounded.FormatListBulleted
import androidx.compose.material.icons.rounded.FormatListNumbered
import androidx.compose.material.icons.rounded.FormatUnderlined
import androidx.compose.material.icons.rounded.HorizontalRule
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.Link
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Title
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.pdf.ComposerAlign
import com.pdftools.core.pdf.ComposerFontStyle
import com.pdftools.core.pdf.usecase.WriteBlockType
import com.pdftools.core.pdf.usecase.WritePdfBlock
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.FilePill
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageSetupOptionsCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfInkSwatches
import com.pdftools.core.ui.theme.PdfPaperDarkInk
import com.pdftools.core.ui.theme.PdfPaperWhite

private enum class CreateHubSource(val label: String) {
  TYPE_TEXT("Type text"),
  FILES_AND_IMAGES("Files & photos"),
}

@Composable
fun CreatePdfHubUi(
  state: CreateUiState,
  serverBaseUrl: String,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  var source by remember { mutableStateOf(CreateHubSource.TYPE_TEXT) }
  var quickTitle by remember { mutableStateOf("") }
  var quickBody by remember { mutableStateOf("") }

  val filePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isNotEmpty()) viewModel.onFilesPicked(uris)
    }
  val photoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
      if (uris.isNotEmpty()) viewModel.onFilesPicked(uris)
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    SegmentedControl(
      options = CreateHubSource.entries,
      selected = source,
      onSelect = { source = it },
      labelFor = { it.label },
      testTagPrefix = "create_hub_source",
    )

    if (source == CreateHubSource.TYPE_TEXT) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Quick PDF composer", style = MaterialTheme.typography.titleMedium)
        OutlinedTextField(
          value = quickTitle,
          onValueChange = { quickTitle = it },
          label = { Text("Document title") },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth().testTag("create_hub_title_input"),
        )
        OutlinedTextField(
          value = quickBody,
          onValueChange = { quickBody = it },
          label = { Text("Content (supports Unicode, Hindi, Arabic, CJK)") },
          minLines = 6,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth().testTag("create_hub_body_input"),
        )
      }
    } else {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Pick images or documents", style = MaterialTheme.typography.titleMedium)
        Text(
          text = "Supports Word, Excel, PowerPoint, ODF, Markdown, TXT, RTF, EPUB, EML, and all image formats.",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          TonalButton(
            text = "Photos",
            icon = Icons.Rounded.Image,
            onClick = {
              photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            modifier = Modifier.weight(1f).testTag("create_hub_pick_photos"),
          )
          TonalButton(
            text = "Any files",
            icon = Icons.Rounded.UploadFile,
            onClick = { filePicker.launch(arrayOf("*/*")) },
            modifier = Modifier.weight(1f).testTag("create_hub_pick_files"),
          )
        }
        state.selectedFiles.forEachIndexed { idx, file ->
          FilePill(
            displayName = file.displayName,
            sizeBytes = file.sizeBytes,
            onRemove = { viewModel.removeSelectedFile(idx) },
          )
        }
      }
    }

    PageSetupOptionsCard(
      config = state.pageSetup,
      onConfigChange = viewModel::updatePageSetup,
      accent = accent,
      showPageNumbersToggle = true,
      showBatchMode = source == CreateHubSource.FILES_AND_IMAGES && state.selectedFiles.size > 1,
      batchMode = state.batchOutputMode,
      onBatchModeChange = viewModel::updateBatchOutputMode,
    )

    state.statusError?.let { err ->
      Text(err, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Create PDF",
      icon = Icons.Rounded.PictureAsPdf,
      onClick = {
        if (source == CreateHubSource.TYPE_TEXT) {
          viewModel.executeCreateHubFromText(quickTitle, quickBody)
        } else {
          viewModel.executeCreateHubFromPickedFiles(serverBaseUrl)
        }
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("create_hub_submit_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

private enum class WriteEditorTab(val label: String) {
  EDIT("Write"),
  PREVIEW("Live preview"),
  DRAFTS("Drafts"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun WritePdfUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  var activeTab by remember { mutableStateOf(WriteEditorTab.EDIT) }
  var selectedBlockId by remember(state.writeBlocks.size) {
    mutableStateOf(state.writeBlocks.firstOrNull()?.id)
  }

  val imagePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) viewModel.addWriteImageBlock(uri)
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    SegmentedControl(
      options = WriteEditorTab.entries,
      selected = activeTab,
      onSelect = { activeTab = it },
      labelFor = { tab ->
        if (tab == WriteEditorTab.DRAFTS && state.savedDrafts.isNotEmpty()) "${tab.label} (${state.savedDrafts.size})"
        else tab.label
      },
      testTagPrefix = "write_pdf_tab",
    )

    when (activeTab) {
      WriteEditorTab.DRAFTS -> {
        GlassCard(
          elevation = GlassElevation.RAISED,
          contentPadding = PaddingValues(AppSpacing.lg),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Autosaved drafts", style = MaterialTheme.typography.titleMedium)
            TonalButton(
              text = "New draft",
              icon = Icons.Rounded.Add,
              onClick = {
                viewModel.startNewWriteDraft()
                activeTab = WriteEditorTab.EDIT
              },
              modifier = Modifier.testTag("write_new_draft_button"),
            )
          }
          if (state.savedDrafts.isEmpty()) {
            Text(
              text = "Drafts autosave automatically as you type.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          } else {
            state.savedDrafts.forEach { draft ->
              Row(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.input)
                    .background(MaterialTheme.colorScheme.surfaceContainerHigh)
                    .clickable {
                      viewModel.loadWriteDraft(draft)
                      activeTab = WriteEditorTab.EDIT
                    }
                    .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(draft.title, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  Text("Tap to resume editing", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                IconButton(onClick = { viewModel.deleteWriteDraft(draft.id) }) {
                  Icon(Icons.Rounded.Delete, contentDescription = "Delete draft")
                }
              }
            }
          }
        }
      }

      WriteEditorTab.PREVIEW -> {
        Surface(
          shape = AppShapes.card,
          color = PdfPaperWhite,
          shadowElevation = GlassElevation.RAISED.shadowDp,
          modifier = Modifier.fillMaxWidth().testTag("write_live_preview_card"),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth().padding(AppSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            state.writeBlocks.forEach { block ->
              val textColor = Color((0xFF shl 24) or (block.colorRgb and 0xFFFFFF))
              val align =
                when (runCatching { ComposerAlign.valueOf(block.alignName) }.getOrDefault(ComposerAlign.LEFT)) {
                  ComposerAlign.CENTER -> TextAlign.Center
                  ComposerAlign.RIGHT -> TextAlign.End
                  ComposerAlign.LEFT -> TextAlign.Start
                }
              val fontFam =
                when (runCatching { ComposerFontStyle.valueOf(block.fontStyleName) }.getOrDefault(ComposerFontStyle.SANS)) {
                  ComposerFontStyle.SERIF -> FontFamily.Serif
                  ComposerFontStyle.MONO -> FontFamily.Monospace
                  ComposerFontStyle.SANS -> FontFamily.SansSerif
                }
              when (block.type) {
                WriteBlockType.DIVIDER -> HorizontalDivider(color = PdfPaperDarkInk.copy(alpha = 0.25f))
                WriteBlockType.IMAGE -> Text("[Embedded Image]", color = PdfPaperDarkInk, style = MaterialTheme.typography.labelMedium)
                WriteBlockType.LINK ->
                  Text(
                    text = "${block.text.ifBlank { block.linkUrl }} (${block.linkUrl})",
                    color = accent.iconTint,
                    textDecoration = TextDecoration.Underline,
                    modifier = Modifier.fillMaxWidth(),
                    textAlign = align,
                  )
                else -> {
                  val prefix =
                    when (block.type) {
                      WriteBlockType.BULLET_LIST -> "• "
                      WriteBlockType.NUMBERED_LIST -> "1. "
                      else -> ""
                    }
                  val style =
                    when (block.type) {
                      WriteBlockType.HEADING_1 -> MaterialTheme.typography.headlineSmall
                      WriteBlockType.HEADING_2 -> MaterialTheme.typography.titleLarge
                      WriteBlockType.HEADING_3 -> MaterialTheme.typography.titleMedium
                      else -> MaterialTheme.typography.bodyMedium
                    }
                  Text(
                    text = prefix + block.text,
                    style = style,
                    fontFamily = fontFam,
                    fontWeight = if (block.bold) FontWeight.Bold else style.fontWeight,
                    fontStyle = if (block.italic) FontStyle.Italic else FontStyle.Normal,
                    textDecoration = if (block.underline) TextDecoration.Underline else TextDecoration.None,
                    color = textColor,
                    textAlign = align,
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }
            }
          }
        }
      }

      WriteEditorTab.EDIT -> {
        GlassCard(
          elevation = GlassElevation.RAISED,
          contentPadding = PaddingValues(AppSpacing.lg),
          modifier = Modifier.fillMaxWidth(),
        ) {
          OutlinedTextField(
            value = state.writeTitle,
            onValueChange = viewModel::updateWriteTitle,
            label = { Text("Document title (autosaved)") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth().testTag("write_title_input"),
          )

          FlowRow(
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          ) {
            AppChip(label = "H1", selected = false, onClick = { viewModel.addWriteBlock(WriteBlockType.HEADING_1) }, accent = accent)
            AppChip(label = "H2", selected = false, onClick = { viewModel.addWriteBlock(WriteBlockType.HEADING_2) }, accent = accent)
            AppChip(label = "H3", selected = false, onClick = { viewModel.addWriteBlock(WriteBlockType.HEADING_3) }, accent = accent)
            AppChip(label = "Text", selected = false, onClick = { viewModel.addWriteBlock(WriteBlockType.PARAGRAPH) }, accent = accent)
            AppChip(
              label = "Bullets",
              selected = false,
              leadingIcon = Icons.Rounded.FormatListBulleted,
              onClick = { viewModel.addWriteBlock(WriteBlockType.BULLET_LIST) },
              accent = accent,
            )
            AppChip(
              label = "Numbers",
              selected = false,
              leadingIcon = Icons.Rounded.FormatListNumbered,
              onClick = { viewModel.addWriteBlock(WriteBlockType.NUMBERED_LIST) },
              accent = accent,
            )
            AppChip(
              label = "Link",
              selected = false,
              leadingIcon = Icons.Rounded.Link,
              onClick = { viewModel.addWriteBlock(WriteBlockType.LINK) },
              accent = accent,
            )
            AppChip(
              label = "Image",
              selected = false,
              leadingIcon = Icons.Rounded.Image,
              onClick = { imagePicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
              accent = accent,
            )
            AppChip(
              label = "Divider",
              selected = false,
              leadingIcon = Icons.Rounded.HorizontalRule,
              onClick = { viewModel.addWriteBlock(WriteBlockType.DIVIDER) },
              accent = accent,
            )
          }

          val activeBlock = state.writeBlocks.firstOrNull { it.id == selectedBlockId } ?: state.writeBlocks.firstOrNull()
          if (activeBlock != null && activeBlock.type != WriteBlockType.DIVIDER && activeBlock.type != WriteBlockType.IMAGE) {
            fun patchActive(transform: (WritePdfBlock) -> WritePdfBlock) {
              viewModel.updateWriteBlocks(state.writeBlocks.map { if (it.id == activeBlock.id) transform(it) else it })
            }
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              IconButton(onClick = { patchActive { it.copy(bold = !it.bold) } }) {
                Icon(Icons.Rounded.FormatBold, contentDescription = "Bold", tint = if (activeBlock.bold) accent.iconTint else MaterialTheme.colorScheme.onSurfaceVariant)
              }
              IconButton(onClick = { patchActive { it.copy(italic = !it.italic) } }) {
                Icon(Icons.Rounded.FormatItalic, contentDescription = "Italic", tint = if (activeBlock.italic) accent.iconTint else MaterialTheme.colorScheme.onSurfaceVariant)
              }
              IconButton(onClick = { patchActive { it.copy(underline = !it.underline) } }) {
                Icon(Icons.Rounded.FormatUnderlined, contentDescription = "Underline", tint = if (activeBlock.underline) accent.iconTint else MaterialTheme.colorScheme.onSurfaceVariant)
              }
              IconButton(onClick = { patchActive { it.copy(alignName = ComposerAlign.LEFT.name) } }) {
                Icon(Icons.Rounded.FormatAlignLeft, contentDescription = "Align left", tint = if (activeBlock.alignName == ComposerAlign.LEFT.name) accent.iconTint else MaterialTheme.colorScheme.onSurfaceVariant)
              }
              IconButton(onClick = { patchActive { it.copy(alignName = ComposerAlign.CENTER.name) } }) {
                Icon(Icons.Rounded.FormatAlignCenter, contentDescription = "Align center", tint = if (activeBlock.alignName == ComposerAlign.CENTER.name) accent.iconTint else MaterialTheme.colorScheme.onSurfaceVariant)
              }
              IconButton(onClick = { patchActive { it.copy(alignName = ComposerAlign.RIGHT.name) } }) {
                Icon(Icons.Rounded.FormatAlignRight, contentDescription = "Align right", tint = if (activeBlock.alignName == ComposerAlign.RIGHT.name) accent.iconTint else MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
            FlowRow(
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
              verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
            ) {
              ComposerFontStyle.entries.forEach { fontStyle ->
                val fontLabel =
                  when (fontStyle) {
                    ComposerFontStyle.SANS -> "Sans"
                    ComposerFontStyle.SERIF -> "Serif"
                    ComposerFontStyle.MONO -> "Mono"
                  }
                AppChip(
                  label = fontLabel,
                  selected = activeBlock.fontStyleName == fontStyle.name,
                  onClick = { patchActive { it.copy(fontStyleName = fontStyle.name) } },
                  accent = accent,
                )
              }
              listOf(10f, 12f, 16f, 20f).forEach { sz ->
                AppChip(
                  label = "${sz.toInt()}pt",
                  selected = activeBlock.fontSize.toInt() == sz.toInt(),
                  onClick = { patchActive { it.copy(fontSize = sz) } },
                  accent = accent,
                )
              }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              PdfInkSwatches.forEach { swatch ->
                val selected = (activeBlock.colorRgb and 0xFFFFFF) == (swatch.argb and 0xFFFFFF)
                Box(
                  modifier =
                    Modifier
                      .size(AppSpacing.xxl)
                      .clip(CircleShape)
                      .background(swatch.color)
                      .border(
                        width = if (selected) AppSpacing.stroke else AppSpacing.hairline,
                        color = if (selected) accent.iconTint else MaterialTheme.colorScheme.outline,
                        shape = CircleShape,
                      )
                      .clickable { patchActive { it.copy(colorRgb = swatch.argb and 0xFFFFFF) } },
                )
              }
            }
          }
        }

        state.writeBlocks.forEachIndexed { idx, block ->
          val isSelected = block.id == selectedBlockId
          GlassCard(
            elevation = if (isSelected) GlassElevation.RAISED else GlassElevation.FLAT,
            borderColor = if (isSelected) accent.iconTint else null,
            contentPadding = PaddingValues(AppSpacing.md),
            modifier = Modifier.fillMaxWidth().clickable { selectedBlockId = block.id },
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Row(
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Icon(Icons.Rounded.Title, contentDescription = null, tint = accent.iconTint, modifier = Modifier.size(AppSpacing.iconSm))
                Text(block.type.name.replace('_', ' '), style = MaterialTheme.typography.labelMedium, color = accent.iconTint)
              }
              if (state.writeBlocks.size > 1) {
                IconButton(onClick = { viewModel.updateWriteBlocks(state.writeBlocks.filterNot { it.id == block.id }) }) {
                  Icon(Icons.Rounded.Delete, contentDescription = "Remove block")
                }
              }
            }

            when (block.type) {
              WriteBlockType.DIVIDER -> HorizontalDivider()
              WriteBlockType.IMAGE -> Text("Image attached: ${block.imagePath?.substringAfterLast('/') ?: "image"}", style = MaterialTheme.typography.bodySmall)
              WriteBlockType.LINK -> {
                OutlinedTextField(
                  value = block.text,
                  onValueChange = { v ->
                    selectedBlockId = block.id
                    viewModel.updateWriteBlocks(state.writeBlocks.map { if (it.id == block.id) it.copy(text = v) else it })
                  },
                  label = { Text("Link label") },
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                  value = block.linkUrl,
                  onValueChange = { v ->
                    selectedBlockId = block.id
                    viewModel.updateWriteBlocks(state.writeBlocks.map { if (it.id == block.id) it.copy(linkUrl = v) else it })
                  },
                  label = { Text("URL (https://...)") },
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.fillMaxWidth(),
                )
              }
              else -> {
                OutlinedTextField(
                  value = block.text,
                  onValueChange = { v ->
                    selectedBlockId = block.id
                    viewModel.updateWriteBlocks(state.writeBlocks.map { if (it.id == block.id) it.copy(text = v) else it })
                  },
                  placeholder = {
                    Text(
                      when (block.type) {
                        WriteBlockType.BULLET_LIST, WriteBlockType.NUMBERED_LIST -> "One item per line…"
                        else -> "Type content…"
                      }
                    )
                  },
                  minLines = if (block.type == WriteBlockType.PARAGRAPH) 3 else 1,
                  shape = AppShapes.input,
                  modifier = Modifier.fillMaxWidth().testTag("write_block_input_$idx"),
                )
              }
            }
          }
        }
      }
    }

    PageSetupOptionsCard(
      config = state.pageSetup,
      onConfigChange = viewModel::updatePageSetup,
      accent = accent,
      showFitMode = false,
      showImageQuality = false,
      showPageNumbersToggle = true,
    )

    PrimaryButton(
      text = "Export PDF",
      icon = Icons.Rounded.PictureAsPdf,
      onClick = viewModel::exportWritePdf,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("write_export_pdf_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
