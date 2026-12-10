package com.pdftools.feature.edit

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.usecase.ChangePageSizeConfig
import com.pdftools.core.pdf.usecase.CropConfig
import com.pdftools.core.pdf.usecase.CropScope
import com.pdftools.core.pdf.usecase.PageScaleMode
import com.pdftools.core.pdf.usecase.PageSizePreset
import com.pdftools.core.pdf.usecase.PageSizeUnit
import com.pdftools.core.ui.components.CanvasObjectKind
import com.pdftools.core.ui.components.CanvasOverlayItem
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageRangeInput
import com.pdftools.core.ui.components.PdfCanvasEditor
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlin.math.roundToInt

// ============================================================================
// 9. CROP PDF OPTIONS UI (Visual Crop Box + Numeric Margins + Aspect Presets)
// ============================================================================

@Composable
fun CropPdfOptionsUi(
  doc: LoadedEditDoc,
  accent: CategoryAccent,
  pdfRepository: PdfRepository,
  viewModel: EditViewModel,
) {
  var currentPage by remember(doc.tempFile) { mutableIntStateOf(0) }
  var cropRect by remember { mutableStateOf(NormalizedRect(0.08f, 0.08f, 0.92f, 0.92f)) }
  var scope by remember { mutableStateOf(CropScope.ALL_PAGES) }
  var pageRange by remember { mutableStateOf("") }
  var physicalClip by remember { mutableStateOf(false) }

  val cropOverlay =
    remember(currentPage, cropRect) {
      listOf(
        CanvasOverlayItem(
          id = "crop_box",
          pageIndex = currentPage,
          kind = CanvasObjectKind.CROP_BOX,
          rect = cropRect,
          label = "Crop Region",
          rotatable = false,
        )
      )
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    PdfCanvasEditor(
      renderFile = doc.renderableFile,
      pageCount = doc.pageCount,
      currentPage = currentPage,
      onPageChange = { currentPage = it },
      pdfRepository = pdfRepository,
      overlays = cropOverlay,
      selectedOverlayId = "crop_box",
      onSelectOverlay = {},
      onUpdateOverlay = { updated ->
        val r = updated.rect.clamped()
        if (r.width >= 0.08f && r.height >= 0.08f) cropRect = r
      },
    )

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Aspect & Margin Presets", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          FilterChip(
            selected = false,
            onClick = { cropRect = NormalizedRect(0.05f, 0.05f, 0.95f, 0.95f) },
            label = { Text("5% trim") },
          )
          FilterChip(
            selected = false,
            onClick = { cropRect = NormalizedRect(0.10f, 0.10f, 0.90f, 0.90f) },
            label = { Text("10% trim") },
          )
          FilterChip(
            selected = false,
            onClick = { cropRect = NormalizedRect(0.05f, 0.12f, 0.95f, 0.88f) },
            label = { Text("A4 / Letter") },
          )
          FilterChip(
            selected = false,
            onClick = { cropRect = NormalizedRect(0.15f, 0.20f, 0.85f, 0.80f) },
            label = { Text("Square 1:1") },
          )
        }

        Text(
          "Margins — Left: ${(cropRect.left * 100).roundToInt()}% · Top: ${(cropRect.top * 100).roundToInt()}% · Right: ${((1f - cropRect.right) * 100).roundToInt()}% · Bottom: ${((1f - cropRect.bottom) * 100).roundToInt()}%",
          style = MaterialTheme.typography.labelMedium,
        )
        Text("Left margin", style = MaterialTheme.typography.bodySmall)
        Slider(
          value = cropRect.left,
          onValueChange = { v -> cropRect = cropRect.copy(left = v.coerceAtMost(cropRect.right - 0.1f)) },
          valueRange = 0f..0.45f,
        )
        Text("Top margin", style = MaterialTheme.typography.bodySmall)
        Slider(
          value = cropRect.top,
          onValueChange = { v -> cropRect = cropRect.copy(top = v.coerceAtMost(cropRect.bottom - 0.1f)) },
          valueRange = 0f..0.45f,
        )
        Text("Right edge", style = MaterialTheme.typography.bodySmall)
        Slider(
          value = cropRect.right,
          onValueChange = { v -> cropRect = cropRect.copy(right = v.coerceAtLeast(cropRect.left + 0.1f)) },
          valueRange = 0.55f..1f,
        )
        Text("Bottom edge", style = MaterialTheme.typography.bodySmall)
        Slider(
          value = cropRect.bottom,
          onValueChange = { v -> cropRect = cropRect.copy(bottom = v.coerceAtLeast(cropRect.top + 0.1f)) },
          valueRange = 0.55f..1f,
        )

        Text("Apply crop to", style = MaterialTheme.typography.labelMedium)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          CropScope.entries.forEach { s ->
            FilterChip(selected = scope == s, onClick = { scope = s }, label = { Text(s.label) })
          }
        }
        if (scope == CropScope.PAGE_RANGE) {
          PageRangeInput(value = pageRange, onValueChange = { pageRange = it }, pageCount = doc.pageCount)
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Column(modifier = Modifier.weight(1f)) {
            Text("Physically clip outside content", style = MaterialTheme.typography.titleSmall)
            Text(
              "Applies a hard clip path in a clean page stream rather than only adjusting CropBox/MediaBox.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
          Switch(checked = physicalClip, onCheckedChange = { physicalClip = it })
        }
      }
    }

    PrimaryButton(
      text = "Crop PDF",
      onClick = {
        viewModel.runCrop(
          CropConfig(
            cropRect = cropRect,
            currentPageIndex = currentPage,
            scope = scope,
            pageRange = pageRange,
            physicallyRemoveCroppedContent = physicalClip,
          )
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("apply_crop_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 10. CHANGE PDF PAGE SIZE OPTIONS UI
// ============================================================================

@Composable
fun ChangePageSizeOptionsUi(
  doc: LoadedEditDoc,
  accent: CategoryAccent,
  viewModel: EditViewModel,
) {
  var preset by remember { mutableStateOf(PageSizePreset.A4) }
  var customW by remember { mutableStateOf("210") }
  var customH by remember { mutableStateOf("297") }
  var customUnit by remember { mutableStateOf(PageSizeUnit.MM) }
  var landscape by remember { mutableStateOf(false) }
  var scaleMode by remember { mutableStateOf(PageScaleMode.FIT) }
  var marginPt by remember { mutableFloatStateOf(0f) }
  var pageRange by remember { mutableStateOf("") }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Target Page Size", style = MaterialTheme.typography.titleSmall)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          PageSizePreset.entries.forEach { p ->
            FilterChip(selected = preset == p, onClick = { preset = p }, label = { Text(p.label) })
          }
        }

        if (preset == PageSizePreset.CUSTOM) {
          Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm), modifier = Modifier.fillMaxWidth()) {
            OutlinedTextField(
              value = customW,
              onValueChange = { customW = it },
              label = { Text("Width") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = customH,
              onValueChange = { customH = it },
              label = { Text("Height") },
              singleLine = true,
              modifier = Modifier.weight(1f),
            )
          }
          Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            PageSizeUnit.entries.forEach { u ->
              FilterChip(selected = customUnit == u, onClick = { customUnit = u }, label = { Text(u.label) })
            }
          }
        }

        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          FilterChip(selected = !landscape, onClick = { landscape = false }, label = { Text("Portrait") })
          FilterChip(selected = landscape, onClick = { landscape = true }, label = { Text("Landscape") })
        }

        Text("Content Scaling", style = MaterialTheme.typography.labelMedium)
        Row(
          modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          PageScaleMode.entries.forEach { m ->
            FilterChip(selected = scaleMode == m, onClick = { scaleMode = m }, label = { Text(m.label) })
          }
        }

        Text("Page Margin: ${marginPt.roundToInt()} pt", style = MaterialTheme.typography.labelMedium)
        Slider(value = marginPt, onValueChange = { marginPt = it }, valueRange = 0f..96f)

        PageRangeInput(
          value = pageRange,
          onValueChange = { pageRange = it },
          pageCount = doc.pageCount,
          label = "Page range (optional)",
        )
      }
    }

    PrimaryButton(
      text = "Resize Pages to ${preset.label}",
      onClick = {
        viewModel.runChangePageSize(
          ChangePageSizeConfig(
            preset = preset,
            customWidth = customW.toFloatOrNull() ?: 210f,
            customHeight = customH.toFloatOrNull() ?: 297f,
            customUnit = customUnit,
            landscape = landscape,
            scaleMode = scaleMode,
            marginPt = marginPt,
            pageRange = pageRange,
          )
        )
      },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("apply_page_size_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 11. CHANGE PDF INFO OPTIONS UI
// ============================================================================

@Composable
fun ChangePdfInfoOptionsUi(
  state: EditUiState,
  accent: CategoryAccent,
  viewModel: EditViewModel,
) {
  val d = state.infoDraft
  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("PDF Info Dictionary & XMP Metadata", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
          value = d.title,
          onValueChange = { viewModel.updateInfoDraft(d.copy(title = it)) },
          label = { Text("Title") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth().testTag("info_title_input"),
        )
        OutlinedTextField(
          value = d.author,
          onValueChange = { viewModel.updateInfoDraft(d.copy(author = it)) },
          label = { Text("Author") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = d.subject,
          onValueChange = { viewModel.updateInfoDraft(d.copy(subject = it)) },
          label = { Text("Subject") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = d.keywords,
          onValueChange = { viewModel.updateInfoDraft(d.copy(keywords = it)) },
          label = { Text("Keywords") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = d.creator,
          onValueChange = { viewModel.updateInfoDraft(d.copy(creator = it)) },
          label = { Text("Creator") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = d.producer,
          onValueChange = { viewModel.updateInfoDraft(d.copy(producer = it)) },
          label = { Text("Producer") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm), modifier = Modifier.fillMaxWidth()) {
          OutlinedTextField(
            value = d.creationDateIso,
            onValueChange = { viewModel.updateInfoDraft(d.copy(creationDateIso = it)) },
            label = { Text("Created (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
          OutlinedTextField(
            value = d.modificationDateIso,
            onValueChange = { viewModel.updateInfoDraft(d.copy(modificationDateIso = it)) },
            label = { Text("Modified (YYYY-MM-DD)") },
            singleLine = true,
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    PrimaryButton(
      text = "Save Updated PDF Metadata",
      onClick = viewModel::runChangePdfInfo,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("save_pdf_info_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 12. PDF INFO INSPECTOR UI (Read-only properties + Copy/Share Text Report)
// ============================================================================

@Composable
fun PdfInfoOptionsUi(
  state: EditUiState,
  accent: CategoryAccent,
) {
  val context = LocalContext.current
  var copiedNotice by remember { mutableStateOf(false) }
  val info = state.detailedInfo

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    if (state.isInspectingInfo || info == null) {
      GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.xl)) {
        Text("Inspecting PDF structure, fonts, images, and metadata…", style = MaterialTheme.typography.bodyMedium)
      }
      return
    }

    GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Document Summary", style = MaterialTheme.typography.titleMedium, color = accent.iconTint)
        InfoRow("File Name", info.fileName)
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("File Size", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
          RollingNumber(text = formatFileSize(info.fileSizeBytes), style = MaterialTheme.typography.labelLarge)
        }
        InfoRow("Pages", info.pageCount.toString())
        InfoRow("PDF Version", info.pdfVersion)
        InfoRow("Encrypted", if (info.isEncrypted) "Yes" else "No")
        InfoRow("Permissions", info.permissionsSummary)
        InfoRow("Page Sizes", info.uniquePageSizes.joinToString("\n").ifBlank { "Unknown" })
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Embedded Assets & Structure", style = MaterialTheme.typography.titleSmall)
        InfoRow("Images", info.imageCount.toString())
        InfoRow("Form Fields", info.formFieldCount.toString())
        InfoRow("Annotations", info.annotationCount.toString())
        InfoRow("Bookmarks", info.bookmarkCount.toString())
        InfoRow("Attachments", if (info.attachmentNames.isEmpty()) "0" else "${info.attachmentNames.size} (${info.attachmentNames.joinToString()})")
        InfoRow("Digital Signatures", info.signatureCount.toString())
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Text("Fonts (${info.fonts.size})", style = MaterialTheme.typography.titleSmall)
        if (info.fonts.isEmpty()) {
          Text("No fonts referenced.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        } else {
          info.fonts.forEach { f ->
            InfoRow(f.name, if (f.isEmbedded) "Embedded" else "Not embedded")
          }
        }
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Text("Metadata", style = MaterialTheme.typography.titleSmall)
        InfoRow("Title", info.metadata.title.ifBlank { "—" })
        InfoRow("Author", info.metadata.author.ifBlank { "—" })
        InfoRow("Subject", info.metadata.subject.ifBlank { "—" })
        InfoRow("Keywords", info.metadata.keywords.ifBlank { "—" })
        InfoRow("Creator", info.metadata.creator.ifBlank { "—" })
        InfoRow("Producer", info.metadata.producer.ifBlank { "—" })
        InfoRow("Created", info.metadata.creationDateIso.ifBlank { "—" })
        InfoRow("Modified", info.metadata.modificationDateIso.ifBlank { "—" })
      }
    }

    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
      TonalButton(
        text = if (copiedNotice) "Copied!" else "Copy Report",
        icon = Icons.Rounded.ContentCopy,
        onClick = {
          val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
          cm?.setPrimaryClip(ClipData.newPlainText("PDF Info", info.toPlainTextReport()))
          copiedNotice = true
        },
        modifier = Modifier.weight(1f).testTag("copy_pdf_info_button"),
      )
      PrimaryButton(
        text = "Share Report",
        icon = Icons.Rounded.Share,
        categoryAccent = accent,
        onClick = {
          val intent =
            Intent(Intent.ACTION_SEND).apply {
              type = "text/plain"
              putExtra(Intent.EXTRA_SUBJECT, "PDF Info — ${info.fileName}")
              putExtra(Intent.EXTRA_TEXT, info.toPlainTextReport())
            }
          context.startActivity(Intent.createChooser(intent, "Share PDF Info"))
        },
        modifier = Modifier.weight(1f).testTag("share_pdf_info_button"),
      )
    }

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@Composable
private fun InfoRow(label: String, value: String) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    horizontalArrangement = Arrangement.SpaceBetween,
    verticalAlignment = Alignment.Top,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.weight(0.42f),
    )
    Text(
      text = value,
      style = MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(0.58f),
    )
  }
}
