package com.pdftools.feature.edit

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
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CheckBox
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material3.Checkbox
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.usecase.FormFieldKind
import com.pdftools.core.pdf.usecase.FreeTextPlacement
import com.pdftools.core.pdf.usecase.ProposedFieldType
import com.pdftools.core.pdf.usecase.ProposedFormField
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

// ============================================================================
// 3. FILL OUT PDF OPTIONS UI (AcroForm fields + Tab Order + Free-Text Fallback)
// ============================================================================

@Composable
fun FillPdfFormOptionsUi(
  doc: LoadedEditDoc,
  state: EditUiState,
  accent: CategoryAccent,
  pdfRepository: PdfRepository,
  viewModel: EditViewModel,
) {
  var currentPage by remember(doc.tempFile) { mutableIntStateOf(0) }
  var focusedFieldIndex by remember(state.formFields) { mutableIntStateOf(0) }
  var flattenAfterFill by remember { mutableStateOf(false) }
  var freeTextDraft by remember { mutableStateOf("") }
  var selectedFreeTextId by remember { mutableStateOf<String?>(null) }

  val hasAcroForm = state.formFields.isNotEmpty()

  val overlays =
    remember(state.formFields, state.formTextValues, state.formCheckboxValues, state.freeTextPlacements) {
      val fieldOverlays =
        state.formFields.map { field ->
          val display =
            if (field.kind == FormFieldKind.CHECKBOX) {
              if (state.formCheckboxValues[field.fullyQualifiedName] == true) "[X] ${field.displayLabel}"
              else "[ ] ${field.displayLabel}"
            } else {
              state.formTextValues[field.fullyQualifiedName]?.ifBlank { field.displayLabel } ?: field.displayLabel
            }
          CanvasOverlayItem(
            id = "acro_${field.fullyQualifiedName}",
            pageIndex = field.pageIndex,
            kind = CanvasObjectKind.FORM_FIELD,
            rect = field.rect,
            label = display,
            draggable = false,
            resizable = false,
            rotatable = false,
          )
        }
      val freeOverlays =
        state.freeTextPlacements.map { p ->
          CanvasOverlayItem(
            id = p.id,
            pageIndex = p.pageIndex,
            kind = CanvasObjectKind.TEXT,
            rect = p.rect,
            label = p.text,
            rotatable = false,
          )
        }
      fieldOverlays + freeOverlays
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
      overlays = overlays,
      selectedOverlayId = selectedFreeTextId,
      onSelectOverlay = { id ->
        if (id != null && id.startsWith("acro_")) {
          val name = id.removePrefix("acro_")
          val idx = state.formFields.indexOfFirst { it.fullyQualifiedName == name }
          if (idx >= 0) focusedFieldIndex = idx
        } else {
          selectedFreeTextId = id
        }
      },
      onUpdateOverlay = { ov ->
        val existing = state.freeTextPlacements.find { it.id == ov.id } ?: return@PdfCanvasEditor
        viewModel.updateFreeTextPlacement(existing.copy(rect = ov.rect))
      },
      onDeleteOverlay = { id ->
        if (!id.startsWith("acro_")) {
          viewModel.deleteFreeTextPlacement(id)
          if (selectedFreeTextId == id) selectedFreeTextId = null
        }
      },
      onTapPage = { pt ->
        if (!hasAcroForm && freeTextDraft.isNotBlank()) {
          viewModel.addFreeTextPlacement(
            FreeTextPlacement(
              pageIndex = currentPage,
              rect =
                NormalizedRect(
                  left = (pt.x - 0.14f).coerceIn(0.02f, 0.72f),
                  top = (pt.y - 0.025f).coerceIn(0.02f, 0.92f),
                  right = (pt.x + 0.18f).coerceIn(0.20f, 0.98f),
                  bottom = (pt.y + 0.035f).coerceIn(0.08f, 0.98f),
                ),
              text = freeTextDraft,
            )
          )
        }
      },
    )

    if (hasAcroForm) {
      GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text(
              text = "Form Fields (${state.formFields.size})",
              style = MaterialTheme.typography.titleSmall,
            )
            TonalButton(
              text = "Next field",
              icon = Icons.AutoMirrored.Rounded.ArrowForward,
              onClick = {
                val nextIdx = (focusedFieldIndex + 1) % state.formFields.size
                focusedFieldIndex = nextIdx
                currentPage = state.formFields[nextIdx].pageIndex
              },
            )
          }

          state.formFields.forEachIndexed { idx, field ->
            val highlighted = idx == focusedFieldIndex
            Surface(
              shape = AppShapes.input,
              color =
                if (highlighted) MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.35f)
                else MaterialTheme.colorScheme.surfaceContainerHigh,
              modifier = Modifier.fillMaxWidth(),
            ) {
              Column(
                modifier = Modifier.padding(AppSpacing.md),
                verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
              ) {
                Text(
                  text = "${idx + 1}. ${field.displayLabel} (Page ${field.pageIndex + 1} · ${field.kind.label})",
                  style = MaterialTheme.typography.labelLarge,
                )
                when (field.kind) {
                  FormFieldKind.CHECKBOX -> {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                      Checkbox(
                        checked = state.formCheckboxValues[field.fullyQualifiedName] == true,
                        enabled = !field.readOnly,
                        onCheckedChange = { checked ->
                          focusedFieldIndex = idx
                          viewModel.updateFormCheckboxValue(field.fullyQualifiedName, checked)
                        },
                      )
                      Text(if (state.formCheckboxValues[field.fullyQualifiedName] == true) "Checked" else "Unchecked")
                    }
                  }
                  FormFieldKind.RADIO, FormFieldKind.DROPDOWN, FormFieldKind.LIST -> {
                    if (field.options.isNotEmpty()) {
                      Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                      ) {
                        field.options.take(6).forEach { opt ->
                          FilterChip(
                            selected = state.formTextValues[field.fullyQualifiedName] == opt,
                            onClick = {
                              focusedFieldIndex = idx
                              viewModel.updateFormTextValue(field.fullyQualifiedName, opt)
                            },
                            label = { Text(opt) },
                          )
                        }
                      }
                    } else {
                      OutlinedTextField(
                        value = state.formTextValues[field.fullyQualifiedName].orEmpty(),
                        onValueChange = {
                          focusedFieldIndex = idx
                          viewModel.updateFormTextValue(field.fullyQualifiedName, it)
                        },
                        enabled = !field.readOnly,
                        modifier = Modifier.fillMaxWidth(),
                      )
                    }
                  }
                  FormFieldKind.TEXT, FormFieldKind.DATE -> {
                    OutlinedTextField(
                      value = state.formTextValues[field.fullyQualifiedName].orEmpty(),
                      onValueChange = {
                        focusedFieldIndex = idx
                        viewModel.updateFormTextValue(field.fullyQualifiedName, it)
                      },
                      placeholder = { Text(if (field.kind == FormFieldKind.DATE) "YYYY-MM-DD" else "Enter value") },
                      enabled = !field.readOnly,
                      singleLine = !field.multiline,
                      modifier = Modifier.fillMaxWidth().testTag("form_field_input_$idx"),
                    )
                  }
                }
              }
            }
          }
        }
      }
    } else {
      // Free-text fallback for flat PDFs without AcroForm fields
      GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          Text("Flat PDF — Free-Text Fill Mode", style = MaterialTheme.typography.titleSmall)
          Text(
            text = "No interactive AcroForm fields were found. Type a value below and tap anywhere on the page above to place it.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          OutlinedTextField(
            value = freeTextDraft,
            onValueChange = { freeTextDraft = it },
            label = { Text("Text to place on form") },
            modifier = Modifier.fillMaxWidth(),
          )
          TonalButton(
            text = "Place text on page ${currentPage + 1}",
            icon = Icons.Rounded.Add,
            enabled = freeTextDraft.isNotBlank(),
            onClick = {
              viewModel.addFreeTextPlacement(
                FreeTextPlacement(
                  pageIndex = currentPage,
                  rect = NormalizedRect(0.20f, 0.30f, 0.70f, 0.36f),
                  text = freeTextDraft,
                )
              )
            },
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text("Flatten form after filling", style = MaterialTheme.typography.titleSmall)
          Text(
            "Locks answers into static page content so they cannot be altered.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        Switch(checked = flattenAfterFill, onCheckedChange = { flattenAfterFill = it })
      }
    }

    PrimaryButton(
      text = "Save Filled PDF",
      onClick = { viewModel.runFillForm(flattenAfterFill) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("save_filled_pdf_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ============================================================================
// 4. MAKE PDF FILLABLE OPTIONS UI (Auto-detect + Interactive Canvas + AcroForm)
// ============================================================================

@Composable
fun MakePdfFillableOptionsUi(
  doc: LoadedEditDoc,
  state: EditUiState,
  accent: CategoryAccent,
  pdfRepository: PdfRepository,
  viewModel: EditViewModel,
) {
  var currentPage by remember(doc.tempFile) { mutableIntStateOf(0) }
  var selectedId by remember { mutableStateOf<String?>(null) }
  var newFieldType by remember { mutableStateOf(ProposedFieldType.TEXT) }
  var newFieldName by remember { mutableStateOf("field_name") }

  val fields = state.proposedFieldsHistory.current
  val overlays =
    remember(fields) {
      fields.map { f ->
        CanvasOverlayItem(
          id = f.id,
          pageIndex = f.pageIndex,
          kind = CanvasObjectKind.FORM_FIELD,
          rect = f.rect,
          label = "${f.fieldName} (${f.type.label})",
          rotatable = false,
        )
      }
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.md)) {
      Text(
        text =
          if (state.isDetectingFormFields) "Scanning document for form lines and checkboxes…"
          else "Detected ${fields.size} candidate field(s) heuristically (labels, underlines, checkboxes). Adjust, rename, add, or delete fields below before writing AcroForm.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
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
        val existing = fields.find { it.id == ov.id } ?: return@PdfCanvasEditor
        viewModel.updateProposedField(existing.copy(rect = ov.rect))
      },
      onDeleteOverlay = { id ->
        viewModel.deleteProposedField(id)
        if (selectedId == id) selectedId = null
      },
      onTapPage = { pt ->
        val rect =
          if (newFieldType == ProposedFieldType.CHECKBOX) {
            NormalizedRect(pt.x, pt.y, (pt.x + 0.045f).coerceAtMost(0.98f), (pt.y + 0.035f).coerceAtMost(0.98f))
          } else {
            NormalizedRect(
              left = (pt.x - 0.14f).coerceIn(0.02f, 0.70f),
              top = (pt.y - 0.02f).coerceIn(0.02f, 0.92f),
              right = (pt.x + 0.18f).coerceIn(0.20f, 0.98f),
              bottom = (pt.y + 0.035f).coerceIn(0.08f, 0.98f),
            )
          }
        viewModel.addProposedField(
          ProposedFormField(
            pageIndex = currentPage,
            fieldName = newFieldName.ifBlank { "field_${fields.size + 1}" },
            type = newFieldType,
            rect = rect,
            confidenceNote = "Manual placement",
          )
        )
      },
      canUndo = state.proposedFieldsHistory.canUndo,
      canRedo = state.proposedFieldsHistory.canRedo,
      onUndo = viewModel::undoProposedField,
      onRedo = viewModel::redoProposedField,
    )

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text("Tap page to add field", style = MaterialTheme.typography.titleSmall)
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          ProposedFieldType.entries.forEach { t ->
            FilterChip(
              selected = newFieldType == t,
              onClick = { newFieldType = t },
              label = { Text(t.label) },
            )
          }
        }
        OutlinedTextField(
          value = newFieldName,
          onValueChange = { newFieldName = it },
          label = { Text("New field name") },
          singleLine = true,
          modifier = Modifier.fillMaxWidth(),
        )
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm), modifier = Modifier.fillMaxWidth()) {
          TonalButton(
            text = "Add Text Field",
            icon = Icons.Rounded.TextFields,
            onClick = {
              viewModel.addProposedField(
                ProposedFormField(
                  pageIndex = currentPage,
                  fieldName = newFieldName.ifBlank { "text_${fields.size + 1}" },
                  type = ProposedFieldType.TEXT,
                  rect = NormalizedRect(0.20f, 0.30f, 0.75f, 0.36f),
                )
              )
            },
            modifier = Modifier.weight(1f),
          )
          TonalButton(
            text = "Add Checkbox",
            icon = Icons.Rounded.CheckBox,
            onClick = {
              viewModel.addProposedField(
                ProposedFormField(
                  pageIndex = currentPage,
                  fieldName = newFieldName.ifBlank { "check_${fields.size + 1}" },
                  type = ProposedFieldType.CHECKBOX,
                  rect = NormalizedRect(0.20f, 0.42f, 0.25f, 0.46f),
                )
              )
            },
            modifier = Modifier.weight(1f),
          )
        }
      }
    }

    if (fields.isNotEmpty()) {
      GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          Text("Fields to write (${fields.size})", style = MaterialTheme.typography.titleSmall)
          fields.forEach { f ->
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              OutlinedTextField(
                value = f.fieldName,
                onValueChange = { viewModel.updateProposedField(f.copy(fieldName = it)) },
                label = { Text("P${f.pageIndex + 1} · ${f.type.label}") },
                singleLine = true,
                modifier = Modifier.weight(1f),
              )
              IconButton(onClick = { viewModel.deleteProposedField(f.id) }) {
                Icon(Icons.Rounded.DeleteOutline, contentDescription = "Delete field")
              }
            }
          }
        }
      }
    }

    PrimaryButton(
      text = "Write Interactive AcroForm (${fields.size} field${if (fields.size == 1) "" else "s"})",
      enabled = fields.isNotEmpty(),
      onClick = viewModel::runMakeFillable,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("make_fillable_button"),
    )

    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
