package com.pdftools.feature.edit

import android.Manifest
import android.content.pm.PackageManager
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.ShapeLine
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.ContextCompat
import com.pdftools.core.pdf.NormalizedPoint
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.usecase.DetectedTextRun
import com.pdftools.core.pdf.usecase.PdfAnnotationDraft
import com.pdftools.core.pdf.usecase.PdfAnnotationKind
import com.pdftools.core.pdf.usecase.PdfEditElement
import com.pdftools.core.pdf.usecase.PdfEditShapeType
import com.pdftools.core.pdf.usecase.PdfStandardFontFamily
import com.pdftools.core.pdf.usecase.PdfTextAlign
import com.pdftools.core.ui.components.CanvasObjectKind
import com.pdftools.core.ui.components.CanvasOverlayItem
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PdfCanvasEditor
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfColorSwatch
import com.pdftools.core.ui.theme.PdfHighlightSwatches
import com.pdftools.core.ui.theme.PdfInkSwatches
import com.pdftools.core.ui.theme.PdfPaperWhite
import java.io.File
import kotlin.math.roundToInt

private enum class EditCanvasMode(val label: String) {
  SELECT("Select"),
  TEXT("Text"),
  IMAGE("Image"),
  SHAPE("Shape"),
  FREEHAND("Draw"),
  HIGHLIGHT("Highlight"),
  WHITEOUT("Whiteout"),
  EXISTING_TEXT("Edit Text"),
}

// ============================================================================
// 1. EDIT PDF OPTIONS UI
// ============================================================================

@Composable
fun EditPdfOptionsUi(
  doc: LoadedEditDoc,
  state: EditUiState,
  accent: CategoryAccent,
  pdfRepository: PdfRepository,
  outputWriter: OutputWriter,
  viewModel: EditViewModel,
) {
  val context = LocalContext.current
  var currentPage by remember(doc.tempFile) { mutableIntStateOf(0) }
  var mode by remember { mutableStateOf(EditCanvasMode.TEXT) }
  var selectedId by remember { mutableStateOf<String?>(null) }

  // Text controls
  var textInput by remember { mutableStateOf("Sample Text") }
  var fontFamily by remember { mutableStateOf(PdfStandardFontFamily.HELVETICA) }
  var fontSize by remember { mutableFloatStateOf(16f) }
  var bold by remember { mutableStateOf(false) }
  var italic by remember { mutableStateOf(false) }
  var alignment by remember { mutableStateOf(PdfTextAlign.LEFT) }
  var selectedInk by remember { mutableStateOf(PdfInkSwatches.first()) }
  var selectedHighlight by remember { mutableStateOf(PdfHighlightSwatches.first()) }
  var shapeType by remember { mutableStateOf(PdfEditShapeType.RECTANGLE) }
  var editingRun by remember { mutableStateOf<DetectedTextRun?>(null) }
  var replacementRunText by remember { mutableStateOf("") }
  var pendingCameraFile by remember { mutableStateOf<File?>(null) }
  var cameraPermissionDenied by remember { mutableStateOf(false) }

  LaunchedEffect(currentPage, doc.tempFile) {
    viewModel.detectTextRunsForPage(currentPage)
  }

  val photoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        viewModel.stageImageUri(uri) { file, _ ->
          viewModel.addEditElement(
            PdfEditElement.ImageBox(
              pageIndex = currentPage,
              rect = NormalizedRect(0.20f, 0.25f, 0.65f, 0.55f),
              imageFilePath = file.absolutePath,
            )
          )
        }
      }
    }

  val takePictureLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.TakePicture()) { success ->
      val file = pendingCameraFile
      if (success && file != null && file.exists() && file.length() > 0L) {
        viewModel.addEditElement(
          PdfEditElement.ImageBox(
            pageIndex = currentPage,
            rect = NormalizedRect(0.20f, 0.25f, 0.65f, 0.55f),
            imageFilePath = file.absolutePath,
          )
        )
      }
      pendingCameraFile = null
    }

  val launchCamera = {
    val file = viewModel.createTempCameraPhotoFile()
    pendingCameraFile = file
    val uri = outputWriter.getShareUri(file)
    takePictureLauncher.launch(uri)
  }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        cameraPermissionDenied = false
        launchCamera()
      } else {
        cameraPermissionDenied = true
      }
    }

  val overlays =
    remember(state.editHistory.current) {
      state.editHistory.current.map { it.toCanvasOverlay() }
    }

  editingRun?.let { run ->
    AlertDialog(
      onDismissRequest = { editingRun = null },
      title = { Text("Replace Detected Text") },
      text = {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          Text(
            text = "Covers the original run with whiteout and draws new text using the closest standard font (${run.matchedFamily.label}, ${run.fontSizePt.roundToInt()}pt). Embedded/subset font glyph styling is approximate.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(
            value = replacementRunText,
            onValueChange = { replacementRunText = it },
            label = { Text("New text") },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.addEditElement(
              PdfEditElement.TextBox(
                pageIndex = run.pageIndex,
                rect = run.rect,
                text = replacementRunText,
                fontFamily = run.matchedFamily,
                fontSizePt = run.fontSizePt,
                colorArgb = selectedInk.argb,
                bold = run.bold,
                italic = run.italic,
                whiteoutBackground = true,
              )
            )
            editingRun = null
          }
        ) { Text("Replace") }
      },
      dismissButton = {
        TextButton(onClick = { editingRun = null }) { Text("Cancel") }
      },
    )
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    // Mode toolbar
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      EditCanvasMode.entries.forEach { m ->
        FilterChip(
          selected = mode == m,
          onClick = { mode = m },
          label = { Text(m.label) },
          modifier = Modifier.testTag("edit_mode_${m.name.lowercase()}"),
        )
      }
    }

    // Shared Interactive PDF Canvas Editor
    PdfCanvasEditor(
      renderFile = doc.renderableFile,
      pageCount = doc.pageCount,
      currentPage = currentPage,
      onPageChange = { currentPage = it },
      pdfRepository = pdfRepository,
      overlays = overlays,
      selectedOverlayId = selectedId,
      onSelectOverlay = { selectedId = it },
      onUpdateOverlay = { updatedOverlay ->
        val existing = state.editHistory.current.find { it.id == updatedOverlay.id } ?: return@PdfCanvasEditor
        viewModel.updateEditElement(existing.applyOverlayUpdate(updatedOverlay))
      },
      onDeleteOverlay = { id ->
        viewModel.deleteEditElement(id)
        if (selectedId == id) selectedId = null
      },
      onTapPage = { pt ->
        val defaultRect =
          NormalizedRect(
            left = (pt.x - 0.16f).coerceIn(0.02f, 0.65f),
            top = (pt.y - 0.04f).coerceIn(0.02f, 0.88f),
            right = (pt.x + 0.18f).coerceIn(0.22f, 0.98f),
            bottom = (pt.y + 0.06f).coerceIn(0.10f, 0.98f),
          )
        when (mode) {
          EditCanvasMode.TEXT -> {
            if (textInput.isNotBlank()) {
              viewModel.addEditElement(
                PdfEditElement.TextBox(
                  pageIndex = currentPage,
                  rect = defaultRect,
                  text = textInput,
                  fontFamily = fontFamily,
                  fontSizePt = fontSize,
                  colorArgb = selectedInk.argb,
                  bold = bold,
                  italic = italic,
                  alignment = alignment,
                )
              )
            }
          }
          EditCanvasMode.SHAPE -> {
            viewModel.addEditElement(
              PdfEditElement.ShapeElement(
                pageIndex = currentPage,
                rect = defaultRect,
                shapeType = shapeType,
                strokeColorArgb = selectedInk.argb,
              )
            )
          }
          EditCanvasMode.HIGHLIGHT -> {
            viewModel.addEditElement(
              PdfEditElement.HighlightBox(
                pageIndex = currentPage,
                rect = defaultRect,
                colorArgb = selectedHighlight.argb,
              )
            )
          }
          EditCanvasMode.WHITEOUT -> {
            viewModel.addEditElement(
              PdfEditElement.WhiteoutBox(
                pageIndex = currentPage,
                rect = defaultRect,
              )
            )
          }
          else -> Unit
        }
      },
      isFreehandDrawMode = mode == EditCanvasMode.FREEHAND,
      freehandColor = selectedInk.color,
      onFreehandStrokeFinished = { pts ->
        if (pts.size >= 2) {
          viewModel.addEditElement(
            PdfEditElement.FreehandInk(
              pageIndex = currentPage,
              points = pts,
              colorArgb = selectedInk.argb,
            )
          )
        }
      },
      canUndo = state.editHistory.canUndo,
      canRedo = state.editHistory.canRedo,
      onUndo = viewModel::undoEdit,
      onRedo = viewModel::redoEdit,
    )

    // Contextual Tool Inspector Card
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        when (mode) {
          EditCanvasMode.TEXT -> {
            Text("Tap page to place text box", style = MaterialTheme.typography.titleSmall)
            OutlinedTextField(
              value = textInput,
              onValueChange = { textInput = it },
              label = { Text("Text content") },
              modifier = Modifier.fillMaxWidth().testTag("edit_text_input"),
            )
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              PdfStandardFontFamily.entries.forEach { fam ->
                FilterChip(selected = fontFamily == fam, onClick = { fontFamily = fam }, label = { Text(fam.label) })
              }
              FilterChip(selected = bold, onClick = { bold = !bold }, label = { Text("Bold") })
              FilterChip(selected = italic, onClick = { italic = !italic }, label = { Text("Italic") })
            }
            Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              PdfTextAlign.entries.forEach { al ->
                FilterChip(selected = alignment == al, onClick = { alignment = al }, label = { Text(al.label) })
              }
            }
            Text("Font size: ${fontSize.roundToInt()} pt", style = MaterialTheme.typography.labelMedium)
            Slider(value = fontSize, onValueChange = { fontSize = it }, valueRange = 8f..48f)
            ColorSwatchRow(swatches = PdfInkSwatches, selected = selectedInk, onSelect = { selectedInk = it })
            TonalButton(
              text = "Add text box to center",
              icon = Icons.Rounded.TextFields,
              onClick = {
                if (textInput.isNotBlank()) {
                  viewModel.addEditElement(
                    PdfEditElement.TextBox(
                      pageIndex = currentPage,
                      rect = NormalizedRect(0.20f, 0.35f, 0.75f, 0.45f),
                      text = textInput,
                      fontFamily = fontFamily,
                      fontSizePt = fontSize,
                      colorArgb = selectedInk.argb,
                      bold = bold,
                      italic = italic,
                      alignment = alignment,
                    )
                  )
                }
              },
              modifier = Modifier.fillMaxWidth().testTag("edit_add_text_center"),
            )
          }

          EditCanvasMode.IMAGE -> {
            Text("Insert image from Gallery or Camera", style = MaterialTheme.typography.titleSmall)
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              TonalButton(
                text = "Gallery",
                icon = Icons.Rounded.Image,
                onClick = {
                  photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
                },
                modifier = Modifier.weight(1f).testTag("edit_pick_gallery_image"),
              )
              TonalButton(
                text = "Camera",
                icon = Icons.Rounded.CameraAlt,
                onClick = {
                  val granted =
                    ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
                      PackageManager.PERMISSION_GRANTED
                  if (granted) launchCamera() else cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                },
                modifier = Modifier.weight(1f).testTag("edit_capture_camera_image"),
              )
            }
            if (cameraPermissionDenied) {
              Text(
                text = "Camera permission denied. You can still pick images from your photo gallery.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
              )
            }
          }

          EditCanvasMode.SHAPE -> {
            Text("Tap page to place shape", style = MaterialTheme.typography.titleSmall)
            Row(
              modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              PdfEditShapeType.entries.forEach { st ->
                FilterChip(selected = shapeType == st, onClick = { shapeType = st }, label = { Text(st.name) })
              }
            }
            ColorSwatchRow(swatches = PdfInkSwatches, selected = selectedInk, onSelect = { selectedInk = it })
          }

          EditCanvasMode.FREEHAND -> {
            Text("Draw directly on the page above", style = MaterialTheme.typography.titleSmall)
            ColorSwatchRow(swatches = PdfInkSwatches, selected = selectedInk, onSelect = { selectedInk = it })
          }

          EditCanvasMode.HIGHLIGHT -> {
            Text("Tap page to place highlight", style = MaterialTheme.typography.titleSmall)
            ColorSwatchRow(
              swatches = PdfHighlightSwatches,
              selected = selectedHighlight,
              onSelect = { selectedHighlight = it },
            )
          }

          EditCanvasMode.WHITEOUT -> {
            Text(
              "Tap page to place a whiteout cover rectangle. Drag or resize it on the canvas.",
              style = MaterialTheme.typography.bodyMedium,
            )
          }

          EditCanvasMode.EXISTING_TEXT -> {
            Text("Detected text runs on page ${currentPage + 1}", style = MaterialTheme.typography.titleSmall)
            Text(
              text = "Note: Editing existing PDF text covers the old run and draws replacement text in the closest standard font (approximate for embedded/subset fonts).",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            if (state.isDetectingTextRuns) {
              Text("Scanning page text…", style = MaterialTheme.typography.bodySmall)
            } else if (state.detectedTextRuns.isEmpty()) {
              Text(
                "No selectable text runs detected on this page (may be scanned).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            } else {
              Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                state.detectedTextRuns.take(15).forEach { run ->
                  Surface(
                    shape = AppShapes.chip,
                    color = MaterialTheme.colorScheme.surfaceContainerHigh,
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .clickable {
                          editingRun = run
                          replacementRunText = run.text
                        },
                  ) {
                    Row(
                      modifier = Modifier.padding(AppSpacing.sm),
                      horizontalArrangement = Arrangement.SpaceBetween,
                      verticalAlignment = Alignment.CenterVertically,
                    ) {
                      Text(
                        text = run.text,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                      )
                      Text(
                        text = "${run.matchedFamily.label} ${run.fontSizePt.roundToInt()}pt",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                }
              }
            }
          }

          EditCanvasMode.SELECT -> {
            Text(
              "Tap any placed object on the page to drag, resize, rotate, or delete it. Total objects: ${state.editHistory.current.size}",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }
    }

    PrimaryButton(
      text = "Save Edited PDF (${state.editHistory.current.size} edit${if (state.editHistory.current.size == 1) "" else "s"})",
      enabled = state.editHistory.current.isNotEmpty(),
      onClick = viewModel::runApplyEdits,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("apply_edits_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 2. ANNOTATE PDF OPTIONS UI (Real non-flattened PDF annotations + list panel)
// ============================================================================

@Composable
fun AnnotatePdfOptionsUi(
  doc: LoadedEditDoc,
  state: EditUiState,
  accent: CategoryAccent,
  pdfRepository: PdfRepository,
  viewModel: EditViewModel,
) {
  var currentPage by remember(doc.tempFile) { mutableIntStateOf(0) }
  var selectedKind by remember { mutableStateOf(PdfAnnotationKind.HIGHLIGHT) }
  var selectedId by remember { mutableStateOf<String?>(null) }
  var noteText by remember { mutableStateOf("Review note") }
  var author by remember { mutableStateOf("Reviewer") }
  var customStamp by remember { mutableStateOf("APPROVED") }
  var selectedColor by remember { mutableStateOf(PdfHighlightSwatches.first()) }
  var editingAnnotation by remember { mutableStateOf<PdfAnnotationDraft?>(null) }
  var editingNoteContent by remember { mutableStateOf("") }

  val activeDrafts = remember(state.annotationHistory.current) {
    state.annotationHistory.current.filterNot { it.deleted }
  }
  val overlays = remember(activeDrafts) { activeDrafts.map { it.toCanvasOverlay() } }

  editingAnnotation?.let { draft ->
    AlertDialog(
      onDismissRequest = { editingAnnotation = null },
      title = { Text("Edit ${draft.kind.label}") },
      text = {
        OutlinedTextField(
          value = editingNoteContent,
          onValueChange = { editingNoteContent = it },
          label = { Text("Annotation comment / text") },
          modifier = Modifier.fillMaxWidth(),
        )
      },
      confirmButton = {
        TextButton(
          onClick = {
            viewModel.updateAnnotation(draft.copy(contents = editingNoteContent))
            editingAnnotation = null
          }
        ) { Text("Update") }
      },
      dismissButton = {
        TextButton(onClick = { editingAnnotation = null }) { Text("Cancel") }
      },
    )
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      PdfAnnotationKind.entries.forEach { kind ->
        FilterChip(
          selected = selectedKind == kind,
          onClick = { selectedKind = kind },
          label = { Text(kind.label) },
        )
      }
    }

    PdfCanvasEditor(
      renderFile = doc.renderableFile,
      pageCount = doc.pageCount,
      currentPage = currentPage,
      onPageChange = { currentPage = it },
      pdfRepository = pdfRepository,
      overlays = overlays,
      selectedOverlayId = selectedId,
      onSelectOverlay = { selectedId = it },
      onUpdateOverlay = { ov ->
        val existing = activeDrafts.find { it.id == ov.id } ?: return@PdfCanvasEditor
        viewModel.updateAnnotation(existing.copy(rect = ov.rect))
      },
      onDeleteOverlay = { id ->
        viewModel.deleteAnnotation(id)
        if (selectedId == id) selectedId = null
      },
      onTapPage = { pt ->
        val rect =
          NormalizedRect(
            left = (pt.x - 0.14f).coerceIn(0.02f, 0.72f),
            top = (pt.y - 0.03f).coerceIn(0.02f, 0.90f),
            right = (pt.x + 0.16f).coerceIn(0.20f, 0.98f),
            bottom = (pt.y + 0.05f).coerceIn(0.09f, 0.98f),
          )
        viewModel.addAnnotation(
          PdfAnnotationDraft(
            pageIndex = currentPage,
            kind = selectedKind,
            rect = rect,
            contents = noteText,
            author = author,
            colorArgb = selectedColor.argb,
            customStampLabel = customStamp,
          )
        )
      },
      isFreehandDrawMode = selectedKind == PdfAnnotationKind.INK,
      freehandColor = selectedColor.color,
      onFreehandStrokeFinished = { pts ->
        if (pts.size >= 2) {
          val minX = pts.minOf { it.x }
          val maxX = pts.maxOf { it.x }
          val minY = pts.minOf { it.y }
          val maxY = pts.maxOf { it.y }
          viewModel.addAnnotation(
            PdfAnnotationDraft(
              pageIndex = currentPage,
              kind = PdfAnnotationKind.INK,
              rect = NormalizedRect(minX, minY, (maxX).coerceAtLeast(minX + 0.02f), (maxY).coerceAtLeast(minY + 0.02f)),
              contents = noteText,
              author = author,
              colorArgb = selectedColor.argb,
              inkPoints = pts,
            )
          )
        }
      },
      canUndo = state.annotationHistory.canUndo,
      canRedo = state.annotationHistory.canRedo,
      onUndo = viewModel::undoAnnotation,
      onRedo = viewModel::redoAnnotation,
    )

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Tap page to add real PDF annotation (${selectedKind.label})", style = MaterialTheme.typography.titleSmall)
        OutlinedTextField(
          value = noteText,
          onValueChange = { noteText = it },
          label = { Text("Comment / Free text") },
          modifier = Modifier.fillMaxWidth(),
        )
        if (selectedKind == PdfAnnotationKind.STAMP_CUSTOM) {
          OutlinedTextField(
            value = customStamp,
            onValueChange = { customStamp = it },
            label = { Text("Custom stamp label") },
            modifier = Modifier.fillMaxWidth(),
          )
        }
        ColorSwatchRow(
          swatches = PdfHighlightSwatches + PdfInkSwatches.take(3),
          selected = selectedColor,
          onSelect = { selectedColor = it },
        )
      }
    }

    // Annotation list panel (inspect, edit, delete existing or newly added annotations)
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Document Annotations (${activeDrafts.size})", style = MaterialTheme.typography.titleSmall)
        if (activeDrafts.isEmpty()) {
          Text(
            "No annotations yet. Tap anywhere on the page above to place one.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          activeDrafts.forEach { ann ->
            Surface(
              shape = AppShapes.chip,
              color = MaterialTheme.colorScheme.surfaceContainerHigh,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(
                modifier = Modifier.padding(AppSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(
                    text = "Page ${ann.pageIndex + 1} · ${ann.kind.label}",
                    style = MaterialTheme.typography.labelLarge,
                  )
                  if (ann.contents.isNotBlank()) {
                    Text(
                      text = ann.contents,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      maxLines = 2,
                      overflow = TextOverflow.Ellipsis,
                    )
                  }
                }
                IconButton(
                  onClick = {
                    editingAnnotation = ann
                    editingNoteContent = ann.contents
                  }
                ) {
                  Icon(Icons.Rounded.EditNote, contentDescription = "Edit annotation comment")
                }
                IconButton(onClick = { viewModel.deleteAnnotation(ann.id) }) {
                  Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete annotation")
                }
              }
            }
          }
        }
      }
    }

    PrimaryButton(
      text = "Save Annotations to PDF",
      onClick = viewModel::runSaveAnnotations,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("save_annotations_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@Composable
internal fun ColorSwatchRow(
  swatches: List<PdfColorSwatch>,
  selected: PdfColorSwatch,
  onSelect: (PdfColorSwatch) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()),
    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    verticalAlignment = Alignment.CenterVertically,
  ) {
    swatches.forEach { swatch ->
      val isSelected = swatch.argb == selected.argb
      Box(
        modifier =
          Modifier
            .size(AppSpacing.glyphSm)
            .clip(CircleShape)
            .background(swatch.color)
            .border(
              width = if (isSelected) AppSpacing.stroke else AppSpacing.hairline,
              color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline,
              shape = CircleShape,
            )
            .clickable { onSelect(swatch) },
      )
    }
  }
}

private fun PdfEditElement.toCanvasOverlay(): CanvasOverlayItem =
  when (this) {
    is PdfEditElement.TextBox ->
      CanvasOverlayItem(
        id = id,
        pageIndex = pageIndex,
        kind = CanvasObjectKind.TEXT,
        rect = rect,
        label = text,
        colorArgb = colorArgb,
        rotationDegrees = rotationDegrees,
      )
    is PdfEditElement.ImageBox ->
      CanvasOverlayItem(
        id = id,
        pageIndex = pageIndex,
        kind = CanvasObjectKind.IMAGE,
        rect = rect,
        label = "Image",
        rotationDegrees = rotationDegrees,
      )
    is PdfEditElement.ShapeElement ->
      CanvasOverlayItem(
        id = id,
        pageIndex = pageIndex,
        kind =
          when (shapeType) {
            PdfEditShapeType.LINE -> CanvasObjectKind.LINE
            PdfEditShapeType.ARROW -> CanvasObjectKind.ARROW
            PdfEditShapeType.RECTANGLE -> CanvasObjectKind.RECTANGLE
            PdfEditShapeType.ELLIPSE -> CanvasObjectKind.ELLIPSE
          },
        rect = rect,
        colorArgb = strokeColorArgb,
        rotationDegrees = rotationDegrees,
      )
    is PdfEditElement.FreehandInk -> {
      val minX = points.minOfOrNull { it.x } ?: 0f
      val maxX = points.maxOfOrNull { it.x } ?: 0.1f
      val minY = points.minOfOrNull { it.y } ?: 0f
      val maxY = points.maxOfOrNull { it.y } ?: 0.1f
      CanvasOverlayItem(
        id = id,
        pageIndex = pageIndex,
        kind = CanvasObjectKind.INK,
        rect = NormalizedRect(minX, minY, maxX, maxY),
        colorArgb = colorArgb,
        strokePoints = points,
        draggable = false,
        resizable = false,
        rotatable = false,
      )
    }
    is PdfEditElement.HighlightBox ->
      CanvasOverlayItem(
        id = id,
        pageIndex = pageIndex,
        kind = CanvasObjectKind.HIGHLIGHT,
        rect = rect,
        colorArgb = colorArgb,
        fillAlpha = opacity,
        rotatable = false,
      )
    is PdfEditElement.WhiteoutBox ->
      CanvasOverlayItem(
        id = id,
        pageIndex = pageIndex,
        kind = CanvasObjectKind.WHITEOUT,
        rect = rect,
        rotatable = false,
      )
  }

private fun PdfEditElement.applyOverlayUpdate(ov: CanvasOverlayItem): PdfEditElement =
  when (this) {
    is PdfEditElement.TextBox -> copy(rect = ov.rect, rotationDegrees = ov.rotationDegrees)
    is PdfEditElement.ImageBox -> copy(rect = ov.rect, rotationDegrees = ov.rotationDegrees)
    is PdfEditElement.ShapeElement -> copy(rect = ov.rect, rotationDegrees = ov.rotationDegrees)
    is PdfEditElement.HighlightBox -> copy(rect = ov.rect)
    is PdfEditElement.WhiteoutBox -> copy(rect = ov.rect)
    is PdfEditElement.FreehandInk -> this
  }

private fun PdfAnnotationDraft.toCanvasOverlay(): CanvasOverlayItem =
  CanvasOverlayItem(
    id = id,
    pageIndex = pageIndex,
    kind =
      when (kind) {
        PdfAnnotationKind.HIGHLIGHT, PdfAnnotationKind.UNDERLINE, PdfAnnotationKind.STRIKEOUT, PdfAnnotationKind.SQUIGGLY ->
          CanvasObjectKind.HIGHLIGHT
        PdfAnnotationKind.STICKY_NOTE -> CanvasObjectKind.STICKY_NOTE
        PdfAnnotationKind.FREE_TEXT -> CanvasObjectKind.TEXT
        PdfAnnotationKind.INK -> CanvasObjectKind.INK
        PdfAnnotationKind.STAMP_APPROVED, PdfAnnotationKind.STAMP_DRAFT, PdfAnnotationKind.STAMP_CONFIDENTIAL, PdfAnnotationKind.STAMP_CUSTOM ->
          CanvasObjectKind.STAMP
        PdfAnnotationKind.SHAPE_CIRCLE -> CanvasObjectKind.ELLIPSE
        PdfAnnotationKind.SHAPE_LINE -> CanvasObjectKind.LINE
        PdfAnnotationKind.SHAPE_RECTANGLE -> CanvasObjectKind.RECTANGLE
      },
    rect = rect,
    label = if (kind.name.startsWith("STAMP")) customStampLabel else contents.ifBlank { kind.label },
    colorArgb = colorArgb,
    strokePoints = inkPoints,
    rotatable = false,
  )
