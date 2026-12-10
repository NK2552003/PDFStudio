package com.pdftools.core.pdf.usecase

import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfCoordinateMapper
import com.pdftools.core.pdf.ToolExecutionProgress
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceCharacteristicsDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDListBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.StringWriter
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

// ─────────────────────────────────────────────────────────────────────────────
// 3. Fill Out PDF (AcroForm fields + Tab Order + Flatten + Free-Text Fallback)
// ─────────────────────────────────────────────────────────────────────────────

enum class FormFieldKind(val label: String) {
  TEXT("Text"),
  DATE("Date"),
  CHECKBOX("Checkbox"),
  RADIO("Radio"),
  DROPDOWN("Dropdown"),
  LIST("List"),
}

data class PdfFormFieldModel(
  val fullyQualifiedName: String,
  val displayLabel: String,
  val kind: FormFieldKind,
  val pageIndex: Int,
  val rect: NormalizedRect,
  val currentValue: String,
  val isChecked: Boolean = false,
  val options: List<String> = emptyList(),
  val readOnly: Boolean = false,
  val multiline: Boolean = false,
  val tabOrder: Int = 0,
)

data class FreeTextPlacement(
  val id: String = UUID.randomUUID().toString(),
  val pageIndex: Int,
  val rect: NormalizedRect,
  val text: String,
  val fontSizePt: Float = 12f,
)

@Singleton
class FillPdfFormUseCase @Inject constructor() {

  suspend fun inspectFormFields(
    inputFile: File,
    password: String? = null,
  ): List<PdfFormFieldModel> =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        val acroForm = doc.documentCatalog?.acroForm ?: return@withContext emptyList()
        val pageMap = (0 until doc.numberOfPages).associateBy { idx -> doc.getPage(idx).cosObject }
        val fields = mutableListOf<PdfFormFieldModel>()

        acroForm.fieldTree.forEach { field ->
          val widget = field.widgets.firstOrNull() ?: return@forEach
          val pageObj = widget.page?.cosObject
          val pageIdx =
            if (pageObj != null) pageMap[pageObj] ?: findWidgetPageIndex(doc, widget)
            else findWidgetPageIndex(doc, widget)
          val page = doc.getPage(pageIdx.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0)))
          val box = PdfCoordinateMapper.effectiveBox(page)
          val normRect =
            widget.rectangle?.let { PdfCoordinateMapper.pdfRectToNormalized(it, box, page.rotation) }
              ?: NormalizedRect(0.1f, 0.1f, 0.4f, 0.15f)

          val name = field.fullyQualifiedName ?: return@forEach
          val label = field.alternateFieldName?.takeIf { it.isNotBlank() } ?: name.substringAfterLast('.')
          val isDateHint =
            label.contains("date", ignoreCase = true) ||
              label.contains("dob", ignoreCase = true) ||
              name.contains("date", ignoreCase = true)

          val model =
            when (field) {
              is PDCheckBox ->
                PdfFormFieldModel(
                  fullyQualifiedName = name,
                  displayLabel = label,
                  kind = FormFieldKind.CHECKBOX,
                  pageIndex = pageIdx,
                  rect = normRect,
                  currentValue = field.valueAsString.orEmpty(),
                  isChecked = field.isChecked,
                  readOnly = field.isReadOnly,
                )
              is PDRadioButton ->
                PdfFormFieldModel(
                  fullyQualifiedName = name,
                  displayLabel = label,
                  kind = FormFieldKind.RADIO,
                  pageIndex = pageIdx,
                  rect = normRect,
                  currentValue = field.valueAsString.orEmpty(),
                  options = field.onValues.toList(),
                  readOnly = field.isReadOnly,
                )
              is PDComboBox ->
                PdfFormFieldModel(
                  fullyQualifiedName = name,
                  displayLabel = label,
                  kind = FormFieldKind.DROPDOWN,
                  pageIndex = pageIdx,
                  rect = normRect,
                  currentValue = field.value.firstOrNull().orEmpty(),
                  options = field.options.orEmpty(),
                  readOnly = field.isReadOnly,
                )
              is PDListBox ->
                PdfFormFieldModel(
                  fullyQualifiedName = name,
                  displayLabel = label,
                  kind = FormFieldKind.LIST,
                  pageIndex = pageIdx,
                  rect = normRect,
                  currentValue = field.value.firstOrNull().orEmpty(),
                  options = field.options.orEmpty(),
                  readOnly = field.isReadOnly,
                )
              is PDTextField ->
                PdfFormFieldModel(
                  fullyQualifiedName = name,
                  displayLabel = label,
                  kind = if (isDateHint) FormFieldKind.DATE else FormFieldKind.TEXT,
                  pageIndex = pageIdx,
                  rect = normRect,
                  currentValue = field.value.orEmpty(),
                  readOnly = field.isReadOnly,
                  multiline = field.isMultiline,
                )
              else -> return@forEach
            }
          fields.add(model)
        }

        // Sort into natural visual reading / tab order (page, top-to-bottom, left-to-right)
        fields
          .sortedWith(compareBy<PdfFormFieldModel> { it.pageIndex }.thenBy { (it.rect.top * 40f).toInt() }.thenBy { it.rect.left })
          .mapIndexed { idx, f -> f.copy(tabOrder = idx) }
      }
    }

  suspend fun fillAndSave(
    inputFile: File,
    outputFile: File,
    textValues: Map<String, String>,
    checkboxValues: Map<String, Boolean>,
    freeTextPlacements: List<FreeTextPlacement> = emptyList(),
    flattenAfterFill: Boolean = false,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(ToolExecutionProgress(0.1f, "Opening form PDF…"))
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val acroForm = doc.documentCatalog?.acroForm

        if (acroForm != null) {
          acroForm.needAppearances = true
          val fields = acroForm.fieldTree.toList()
          fields.forEachIndexed { idx, field ->
            if (isCancelled()) error("Cancelled")
            val name = field.fullyQualifiedName ?: return@forEachIndexed
            if (field.isReadOnly) return@forEachIndexed
            runCatching {
              when (field) {
                is PDCheckBox -> {
                  val checked = checkboxValues[name]
                  if (checked != null) {
                    if (checked) field.check() else field.unCheck()
                  }
                }
                is PDRadioButton -> {
                  val value = textValues[name]
                  if (!value.isNullOrBlank()) field.setValue(value)
                }
                is PDComboBox -> {
                  val value = textValues[name]
                  if (value != null) field.setValue(value)
                }
                is PDListBox -> {
                  val value = textValues[name]
                  if (value != null) field.setValue(value)
                }
                is PDTextField -> {
                  val value = textValues[name]
                  if (value != null) field.setValue(PdfDrawingHelpers.sanitizeWinAnsi(value))
                }
              }
            }
            onProgress(
              ToolExecutionProgress(
                fraction = 0.15f + 0.55f * ((idx + 1f) / fields.size.coerceAtLeast(1)),
                statusMessage = "Filling field ${idx + 1} of ${fields.size}…",
              )
            )
          }

          if (flattenAfterFill) {
            onProgress(ToolExecutionProgress(0.75f, "Flattening form fields…"))
            runCatching { acroForm.flatten() }
          }
        }

        // Apply optional free-text placements (for flat PDFs without AcroForm fields)
        if (freeTextPlacements.isNotEmpty()) {
          val grouped = freeTextPlacements.groupBy { it.pageIndex }
          grouped.forEach { (pageIdx, items) ->
            if (pageIdx !in 0 until doc.numberOfPages) return@forEach
            val page = doc.getPage(pageIdx)
            val box = PdfCoordinateMapper.effectiveBox(page)
            val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)
            val matrix = PdfCoordinateMapper.visualToPdfSpaceMatrix(box, page.rotation)
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
              cs.saveGraphicsState()
              cs.transform(matrix)
              cs.setNonStrokingColor(17, 24, 39)
              items.forEach { item ->
                val r = item.rect.clamped()
                val x = r.left * visW
                val y = (1f - r.bottom) * visH + (item.fontSizePt * 0.2f)
                cs.beginText()
                cs.setFont(PDType1Font.HELVETICA, item.fontSizePt)
                cs.newLineAtOffset(x, y)
                cs.showText(PdfDrawingHelpers.sanitizeWinAnsi(item.text))
                cs.endText()
              }
              cs.restoreGraphicsState()
            }
          }
        }

        onProgress(ToolExecutionProgress(0.95f, "Saving filled PDF…"))
        doc.save(outputFile)
      }
      outputFile
    }

  private fun findWidgetPageIndex(doc: PDDocument, widget: PDAnnotationWidget): Int {
    for (i in 0 until doc.numberOfPages) {
      if (doc.getPage(i).annotations.any { it.cosObject === widget.cosObject }) return i
    }
    return 0
  }
}

// ─────────────────────────────────────────────────────────────────────────────
// 4. Make PDF Fillable (Heuristic Field Detection + Write Real AcroForm Fields)
// ─────────────────────────────────────────────────────────────────────────────

enum class ProposedFieldType(val label: String) {
  TEXT("Text Field"),
  CHECKBOX("Checkbox"),
}

data class ProposedFormField(
  val id: String = UUID.randomUUID().toString(),
  val pageIndex: Int,
  val fieldName: String,
  val type: ProposedFieldType,
  val rect: NormalizedRect,
  val confidenceNote: String = "Detected pattern",
)

@Singleton
class MakePdfFillableUseCase @Inject constructor() {

  private val labelPattern = Regex("""^([A-Za-z][A-Za-z0-9 /\-#]{1,28})\s*[:：]\s*(_{3,}|\.{4,}|- {3,})?$""")
  private val underlinePattern = Regex("""_{4,}""")
  private val checkboxChars = setOf('☐', '□', '▢', '⬜', '[', ']')

  /**
   * Analyzes text positions on every page to detect likely fill-in-the-blank lines
   * ("Name: ______", standalone underlines, and checkbox glyphs "[ ]", "☐").
   */
  suspend fun detectCandidateFields(
    inputFile: File,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
  ): List<ProposedFormField> =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        val proposed = mutableListOf<ProposedFormField>()
        val usedNames = mutableSetOf<String>()

        fun uniqueName(base: String): String {
          val clean = base.lowercase().replace(Regex("[^a-z0-9]+"), "_").trim('_').ifBlank { "field" }
          var candidate = clean
          var n = 2
          while (!usedNames.add(candidate)) {
            candidate = "${clean}_$n"
            n++
          }
          return candidate
        }

        for (pIdx in 0 until doc.numberOfPages) {
          val page = doc.getPage(pIdx)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)

          val stripper =
            object : PDFTextStripper() {
              override fun writeString(string: String, textPositions: MutableList<TextPosition>) {
                val trimmed = string.trim()
                if (trimmed.isEmpty() || textPositions.isEmpty()) return
                val minX = textPositions.minOf { it.xDirAdj }
                val maxX = textPositions.maxOf { it.xDirAdj + it.widthDirAdj }
                val baselineY = textPositions.first().yDirAdj
                val charH = textPositions.maxOf { it.heightDir }.coerceIn(8f, 26f)

                // 1) Checkbox patterns: "[ ] Label" or "☐ Label"
                if (trimmed.startsWith("[ ]") || trimmed.startsWith("[]") || trimmed.firstOrNull() in setOf('☐', '□', '▢')) {
                  val label = trimmed.removePrefix("[ ]").removePrefix("[]").trimStart('☐', '□', '▢', ' ').ifBlank { "check" }
                  val boxSide = (charH * 1.15f).coerceIn(12f, 20f)
                  val normRect =
                    NormalizedRect(
                      left = (minX / visW).coerceIn(0f, 0.96f),
                      top = ((baselineY - boxSide) / visH).coerceIn(0f, 0.96f),
                      right = ((minX + boxSide) / visW).coerceIn(0.02f, 0.99f),
                      bottom = ((baselineY + 2f) / visH).coerceIn(0.02f, 0.99f),
                    )
                  proposed.add(
                    ProposedFormField(
                      pageIndex = pIdx,
                      fieldName = uniqueName("chk_$label"),
                      type = ProposedFieldType.CHECKBOX,
                      rect = normRect,
                      confidenceNote = "Checkbox glyph",
                    )
                  )
                  return
                }

                // 2) "Label: ______" or "Label:" followed by blank space on right
                val labelMatch = labelPattern.find(trimmed)
                if (labelMatch != null) {
                  val label = labelMatch.groupValues[1].trim()
                  val colonIdx = textPositions.indexOfFirst { it.unicode == ":" || it.unicode == "：" }
                  val startX =
                    if (colonIdx >= 0 && colonIdx + 1 < textPositions.size) {
                      textPositions[colonIdx].xDirAdj + textPositions[colonIdx].widthDirAdj + 6f
                    } else {
                      maxX + 8f
                    }
                  val endX =
                    if (underlinePattern.containsMatchIn(trimmed)) maxX.coerceAtLeast(startX + 90f)
                    else (startX + 180f).coerceAtMost(visW * 0.94f)
                  if (endX - startX >= 40f) {
                    val normRect =
                      NormalizedRect(
                        left = (startX / visW).coerceIn(0f, 0.92f),
                        top = ((baselineY - charH * 1.3f) / visH).coerceIn(0f, 0.95f),
                        right = (endX / visW).coerceIn(0.08f, 0.96f),
                        bottom = ((baselineY + charH * 0.35f) / visH).coerceIn(0.03f, 0.98f),
                      )
                    proposed.add(
                      ProposedFormField(
                        pageIndex = pIdx,
                        fieldName = uniqueName(label),
                        type = ProposedFieldType.TEXT,
                        rect = normRect,
                        confidenceNote = "Label + blank line",
                      )
                    )
                  }
                  return
                }

                // 3) Standalone underline blank: "__________"
                if (underlinePattern.containsMatchIn(trimmed) && trimmed.count { it == '_' } >= 5) {
                  val normRect =
                    NormalizedRect(
                      left = (minX / visW).coerceIn(0f, 0.9f),
                      top = ((baselineY - charH * 1.5f) / visH).coerceIn(0f, 0.95f),
                      right = (maxX / visW).coerceIn(0.1f, 0.96f),
                      bottom = ((baselineY + 2f) / visH).coerceIn(0.03f, 0.98f),
                    )
                  proposed.add(
                    ProposedFormField(
                      pageIndex = pIdx,
                      fieldName = uniqueName("field_p${pIdx + 1}"),
                      type = ProposedFieldType.TEXT,
                      rect = normRect,
                      confidenceNote = "Underline rule",
                    )
                  )
                }
              }
            }
          stripper.startPage = pIdx + 1
          stripper.endPage = pIdx + 1
          stripper.writeText(doc, StringWriter())

          onProgress(
            ToolExecutionProgress(
              fraction = (pIdx + 1f) / doc.numberOfPages.coerceAtLeast(1),
              statusMessage = "Scanning page ${pIdx + 1} for fillable regions…",
            )
          )
        }
        proposed
      }
    }

  /**
   * Writes real interactive AcroForm fields ([PDTextField] & [PDCheckBox]) into [outputFile].
   */
  suspend fun writeAcroFormFields(
    inputFile: File,
    outputFile: File,
    fields: List<ProposedFormField>,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(ToolExecutionProgress(0.1f, "Creating interactive AcroForm…"))
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val acroForm =
          doc.documentCatalog.acroForm ?: PDAcroForm(doc).also {
            doc.documentCatalog.acroForm = it
          }
        val resources = acroForm.defaultResources ?: PDResources().also { acroForm.defaultResources = it }
        resources.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
        acroForm.defaultAppearance = "/Helv 11 Tf 0 g"
        acroForm.needAppearances = true

        val existingNames = acroForm.fieldTree.mapNotNull { it.fullyQualifiedName }.toMutableSet()

        fields.forEachIndexed { idx, spec ->
          if (isCancelled()) error("Cancelled")
          if (spec.pageIndex !in 0 until doc.numberOfPages) return@forEachIndexed
          val page: PDPage = doc.getPage(spec.pageIndex)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val pdfRect: PDRectangle = PdfCoordinateMapper.normalizedRectToPdfRect(spec.rect, box, page.rotation)

          var uniqueName = spec.fieldName.replace(Regex("[^a-zA-Z0-9_\\-]"), "_").ifBlank { "field_${idx + 1}" }
          var suffix = 2
          while (!existingNames.add(uniqueName)) {
            uniqueName = "${spec.fieldName}_$suffix"
            suffix++
          }

          val appearanceChars =
            PDAppearanceCharacteristicsDictionary(com.tom_roush.pdfbox.cos.COSDictionary()).apply {
              borderColour = PDColor(floatArrayOf(0.2f, 0.45f, 0.85f), PDDeviceRGB.INSTANCE)
              background = PDColor(floatArrayOf(0.95f, 0.97f, 1f), PDDeviceRGB.INSTANCE)
            }

          when (spec.type) {
            ProposedFieldType.TEXT -> {
              val tf = PDTextField(acroForm).apply {
                partialName = uniqueName
                defaultAppearance = "/Helv 11 Tf 0 g"
              }
              val widget = tf.widgets.first().apply {
                rectangle = pdfRect
                this.page = page
                appearanceCharacteristics = appearanceChars
                isPrinted = true
              }
              page.annotations.add(widget)
              acroForm.fields.add(tf)
            }
            ProposedFieldType.CHECKBOX -> {
              val cb = PDCheckBox(acroForm).apply {
                partialName = uniqueName
              }
              val widget = cb.widgets.first().apply {
                rectangle = pdfRect
                this.page = page
                appearanceCharacteristics = appearanceChars
                isPrinted = true
              }
              page.annotations.add(widget)
              acroForm.fields.add(cb)
            }
          }

          onProgress(
            ToolExecutionProgress(
              fraction = 0.15f + 0.75f * ((idx + 1f) / fields.size.coerceAtLeast(1)),
              statusMessage = "Adding field ${idx + 1} of ${fields.size}…",
            )
          )
        }

        onProgress(ToolExecutionProgress(0.95f, "Saving fillable PDF…"))
        doc.save(outputFile)
      }
      outputFile
    }
}
