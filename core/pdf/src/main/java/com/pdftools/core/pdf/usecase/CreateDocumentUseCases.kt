package com.pdftools.core.pdf.usecase

import android.content.Context
import com.pdftools.core.pdf.ComposerAlign
import com.pdftools.core.pdf.ComposerFitMode
import com.pdftools.core.pdf.ComposerFontStyle
import com.pdftools.core.pdf.ComposerMetadata
import com.pdftools.core.pdf.ComposerTextRun
import com.pdftools.core.pdf.ComposerTextStyle
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.PdfComposer
import com.pdftools.core.pdf.PdfCoordinateMapper
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAppearanceCharacteristicsDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDComboBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDPushButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDRadioButton
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDSignatureField
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

// ==================== WRITE PDF ====================

@Serializable
enum class WriteBlockType {
  HEADING_1,
  HEADING_2,
  HEADING_3,
  PARAGRAPH,
  BULLET_LIST,
  NUMBERED_LIST,
  LINK,
  IMAGE,
  DIVIDER,
}

@Serializable
data class WritePdfBlock(
  val id: String,
  val type: WriteBlockType = WriteBlockType.PARAGRAPH,
  val text: String = "",
  val linkUrl: String = "",
  val imagePath: String? = null,
  val bold: Boolean = false,
  val italic: Boolean = false,
  val underline: Boolean = false,
  val fontSize: Float = 11f,
  val colorRgb: Int = 0x1A1D24,
  val alignName: String = ComposerAlign.LEFT.name,
  val fontStyleName: String = ComposerFontStyle.SANS.name,
)

@Singleton
class WritePdfUseCase @Inject constructor() {

  suspend fun exportToPdf(
    title: String,
    blocks: List<WritePdfBlock>,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.1f, "Preparing rich document…")
      PdfComposer(
        setup = pageSetup,
        metadata = ComposerMetadata(title = title.ifBlank { "Untitled Document" }),
        context = context,
      ).use { composer ->
        var numberedIndex = 0
        blocks.forEachIndexed { idx, block ->
          onProgress(0.15f + 0.75f * ((idx + 1f) / blocks.size.coerceAtLeast(1)), "Rendering block ${idx + 1} of ${blocks.size}…")
          val align = runCatching { ComposerAlign.valueOf(block.alignName) }.getOrDefault(ComposerAlign.LEFT)
          val fontStyle = runCatching { ComposerFontStyle.valueOf(block.fontStyleName) }.getOrDefault(ComposerFontStyle.SANS)
          val style =
            ComposerTextStyle(
              fontSize = block.fontSize.coerceIn(7f, 48f),
              bold = block.bold,
              italic = block.italic,
              underline = block.underline,
              colorRgb = block.colorRgb,
              fontStyle = fontStyle,
              align = align,
            )

          if (block.type != WriteBlockType.NUMBERED_LIST) numberedIndex = 0

          when (block.type) {
            WriteBlockType.HEADING_1 -> composer.addHeading(block.text, level = 1, addBookmark = true, colorRgb = block.colorRgb, align = align)
            WriteBlockType.HEADING_2 -> composer.addHeading(block.text, level = 2, addBookmark = true, colorRgb = block.colorRgb, align = align)
            WriteBlockType.HEADING_3 -> composer.addHeading(block.text, level = 3, addBookmark = true, colorRgb = block.colorRgb, align = align)
            WriteBlockType.PARAGRAPH -> composer.addParagraph(block.text, style = style)
            WriteBlockType.BULLET_LIST -> {
              block.text.lines().filter { it.isNotBlank() }.forEach { line ->
                composer.addBulletItem(line.trim(), bullet = "•", style = style)
              }
            }
            WriteBlockType.NUMBERED_LIST -> {
              block.text.lines().filter { it.isNotBlank() }.forEach { line ->
                numberedIndex++
                composer.addBulletItem(line.trim(), bullet = "$numberedIndex.", style = style)
              }
            }
            WriteBlockType.LINK -> {
              val url = block.linkUrl.ifBlank { block.text }
              composer.addLinkParagraph(label = block.text.ifBlank { url }, url = url, fontSize = block.fontSize, align = align)
            }
            WriteBlockType.IMAGE -> {
              val imgFile = block.imagePath?.let { File(it) }
              if (imgFile != null && imgFile.isFile) {
                composer.addImageBytes(
                  imageBytes = imgFile.readBytes(),
                  imageName = imgFile.name,
                  maxHeightPt = 280f,
                  fitMode = ComposerFitMode.FIT,
                  align = align,
                )
              }
            }
            WriteBlockType.DIVIDER -> composer.addHorizontalRule()
          }
        }
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }
}

// ==================== CREATE PDF FORM ====================

enum class FormDesignerFieldType(val label: String) {
  TEXT("Text field"),
  CHECKBOX("Checkbox"),
  RADIO_GROUP("Radio group"),
  DROPDOWN("Dropdown"),
  DATE("Date field"),
  SIGNATURE("Signature"),
  BUTTON("Button"),
}

data class DesignedFormField(
  val id: String,
  val type: FormDesignerFieldType,
  val name: String,
  val pageIndex: Int = 0,
  val rect: NormalizedRect,
  val defaultValue: String = "",
  val required: Boolean = false,
  val fontName: String = "Helv",
  val fontSize: Float = 11f,
  val options: List<String> = listOf("Option 1", "Option 2", "Option 3"),
)

@Singleton
class CreatePdfFormUseCase @Inject constructor() {

  suspend fun buildFormPdf(
    basePdfFile: File?,
    basePassword: String? = null,
    pageSetup: PageSetupConfig = PageSetupConfig(),
    fields: List<DesignedFormField>,
    outputFile: File,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.1f, "Preparing form document…")
      val doc =
        if (basePdfFile != null && basePdfFile.isFile) {
          PDDocument.load(basePdfFile, basePassword ?: "", MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument(MemoryUsageSetting.setupTempFileOnly()).apply {
            addPage(PDPage(pageSetup.toPdRectangle()))
          }
        }
      doc.use { pdDoc ->
        val maxPageNeeded = (fields.maxOfOrNull { it.pageIndex } ?: 0) + 1
        while (pdDoc.numberOfPages < maxPageNeeded) {
          pdDoc.addPage(PDPage(pageSetup.toPdRectangle()))
        }

        val acroForm =
          pdDoc.documentCatalog.acroForm ?: PDAcroForm(pdDoc).also {
            pdDoc.documentCatalog.acroForm = it
          }
        val resources = acroForm.defaultResources ?: PDResources().also { acroForm.defaultResources = it }
        resources.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
        resources.put(COSName.getPDFName("TiRo"), PDType1Font.TIMES_ROMAN)
        resources.put(COSName.getPDFName("Cour"), PDType1Font.COURIER)
        acroForm.defaultAppearance = "/Helv 11 Tf 0 g"
        acroForm.needAppearances = true

        val usedNames = mutableSetOf<String>()
        fields.forEachIndexed { idx, spec ->
          onProgress(0.15f + 0.75f * ((idx + 1f) / fields.size.coerceAtLeast(1)), "Adding ${spec.name}…")
          val page = pdDoc.getPage(spec.pageIndex.coerceIn(0, pdDoc.numberOfPages - 1))
          val pdfRect = PdfCoordinateMapper.normalizedRectToPdfRect(spec.rect, PdfCoordinateMapper.effectiveBox(page), page.rotation)
          var uniqueName = spec.name.ifBlank { "${spec.type.name.lowercase()}_${idx + 1}" }
          var suffix = 2
          while (!usedNames.add(uniqueName)) {
            uniqueName = "${spec.name}_${suffix++}"
          }
          val da = "/${spec.fontName} ${spec.fontSize.toInt().coerceIn(7, 24)} Tf 0 g"

          when (spec.type) {
            FormDesignerFieldType.TEXT, FormDesignerFieldType.DATE -> {
              val field = PDTextField(acroForm).apply {
                partialName = uniqueName
                defaultAppearance = da
                isRequired = spec.required
                if (spec.defaultValue.isNotBlank()) value = spec.defaultValue
                else if (spec.type == FormDesignerFieldType.DATE) value = "YYYY-MM-DD"
              }
              val widget = field.widgets.first()
              widget.rectangle = pdfRect
              widget.page = page
              styleWidget(widget, borderRgb = floatArrayOf(0.35f, 0.42f, 0.55f), bgRgb = floatArrayOf(0.96f, 0.97f, 1.0f))
              page.annotations.add(widget)
              acroForm.fields.add(field)
            }
            FormDesignerFieldType.CHECKBOX -> {
              val boxSize = minOf(pdfRect.width, pdfRect.height).coerceIn(12f, 28f)
              val square = PDRectangle(pdfRect.lowerLeftX, pdfRect.lowerLeftY, boxSize, boxSize)
              val cb = PDCheckBox(acroForm).apply {
                partialName = uniqueName
                isRequired = spec.required
              }
              val widget = cb.widgets.first()
              widget.rectangle = square
              widget.page = page
              styleWidget(widget, borderRgb = floatArrayOf(0.25f, 0.32f, 0.45f), bgRgb = floatArrayOf(1f, 1f, 1f))
              page.annotations.add(widget)
              acroForm.fields.add(cb)
              if (spec.defaultValue.equals("true", true) || spec.defaultValue.equals("yes", true)) {
                runCatching { cb.check() }
              }
            }
            FormDesignerFieldType.RADIO_GROUP -> {
              val radio = PDRadioButton(acroForm).apply {
                partialName = uniqueName
                isRequired = spec.required
              }
              val opts = spec.options.ifEmpty { listOf("Yes", "No") }
              radio.exportValues = opts
              val widgets = mutableListOf<PDAnnotationWidget>()
              val stepY = (pdfRect.height / opts.size.coerceAtLeast(1)).coerceAtLeast(18f)
              opts.forEachIndexed { oIdx, optLabel ->
                val y = pdfRect.upperRightY - (oIdx + 1) * stepY + 2f
                val w = PDAnnotationWidget().apply {
                  rectangle = PDRectangle(pdfRect.lowerLeftX, y, 14f, 14f)
                  this.page = page
                  cosObject.setName(COSName.AS, "Off")
                }
                styleWidget(w, borderRgb = floatArrayOf(0.25f, 0.32f, 0.45f), bgRgb = floatArrayOf(1f, 1f, 1f))
                page.annotations.add(w)
                widgets.add(w)
                // Draw option label next to each radio button
                PDPageContentStream(pdDoc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                  cs.beginText()
                  cs.setFont(PDType1Font.HELVETICA, spec.fontSize.coerceIn(8f, 14f))
                  cs.newLineAtOffset(pdfRect.lowerLeftX + 18f, y + 3f)
                  runCatching { cs.showText(optLabel.take(40)) }
                  cs.endText()
                }
              }
              radio.widgets = widgets
              acroForm.fields.add(radio)
            }
            FormDesignerFieldType.DROPDOWN -> {
              val combo = PDComboBox(acroForm).apply {
                partialName = uniqueName
                defaultAppearance = da
                isRequired = spec.required
                options = spec.options.ifEmpty { listOf("Option 1", "Option 2") }
                if (spec.defaultValue.isNotBlank() && spec.defaultValue in options) {
                  setValue(spec.defaultValue)
                }
              }
              val widget = combo.widgets.first()
              widget.rectangle = pdfRect
              widget.page = page
              styleWidget(widget, borderRgb = floatArrayOf(0.35f, 0.42f, 0.55f), bgRgb = floatArrayOf(0.97f, 0.98f, 1f))
              page.annotations.add(widget)
              acroForm.fields.add(combo)
            }
            FormDesignerFieldType.SIGNATURE -> {
              val sig = PDSignatureField(acroForm).apply {
                partialName = uniqueName
                isRequired = spec.required
              }
              val widget = sig.widgets.first()
              widget.rectangle = pdfRect
              widget.page = page
              styleWidget(widget, borderRgb = floatArrayOf(0.20f, 0.42f, 0.78f), bgRgb = floatArrayOf(0.94f, 0.96f, 1f))
              page.annotations.add(widget)
              acroForm.fields.add(sig)
            }
            FormDesignerFieldType.BUTTON -> {
              val btn = PDPushButton(acroForm).apply {
                partialName = uniqueName
              }
              val widget = btn.widgets.first()
              widget.rectangle = pdfRect
              widget.page = page
              val apChar = PDAppearanceCharacteristicsDictionary(COSDictionary()).apply {
                normalCaption = spec.defaultValue.ifBlank { spec.name }
                borderColour = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(
                  floatArrayOf(0.15f, 0.35f, 0.75f),
                  com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE,
                )
                background = com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor(
                  floatArrayOf(0.88f, 0.92f, 0.99f),
                  com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB.INSTANCE,
                )
              }
              widget.appearanceCharacteristics = apChar
              page.annotations.add(widget)
              acroForm.fields.add(btn)
            }
          }
        }

        onProgress(0.95f, "Saving interactive PDF form…")
        outputFile.parentFile?.mkdirs()
        pdDoc.save(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  private fun styleWidget(widget: PDAnnotationWidget, borderRgb: FloatArray, bgRgb: FloatArray) {
    val mk = COSDictionary().apply {
      setItem(COSName.BC, COSArray().apply { borderRgb.forEach { add(com.tom_roush.pdfbox.cos.COSFloat(it)) } })
      setItem(COSName.BG, COSArray().apply { bgRgb.forEach { add(com.tom_roush.pdfbox.cos.COSFloat(it)) } })
    }
    widget.cosObject.setItem(COSName.MK, mk)
  }
}

// ==================== JOB APPLICATION PDF ====================

enum class JobTemplateId(val id: String, val label: String, val accentRgb: Int) {
  MODERN("modern", "Modern", 0x1D4ED8),
  CLASSIC("classic", "Classic", 0x1F2937),
  EXECUTIVE("executive", "Executive", 0x0F766E),
}

@Serializable
data class JobExperienceItem(
  val role: String = "",
  val company: String = "",
  val period: String = "",
  val description: String = "",
)

@Serializable
data class JobEducationItem(
  val degree: String = "",
  val school: String = "",
  val period: String = "",
  val details: String = "",
)

data class JobApplicationData(
  val fullName: String,
  val headline: String = "",
  val email: String = "",
  val phone: String = "",
  val location: String = "",
  val website: String = "",
  val photoBytes: ByteArray? = null,
  val summary: String = "",
  val experience: List<JobExperienceItem> = emptyList(),
  val education: List<JobEducationItem> = emptyList(),
  val skills: List<String> = emptyList(),
  val languages: List<String> = emptyList(),
  val coverLetterRecipient: String = "",
  val coverLetterBody: String = "",
  val template: JobTemplateId = JobTemplateId.MODERN,
)

@Singleton
class JobApplicationPdfUseCase @Inject constructor() {

  suspend fun generate(
    data: JobApplicationData,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.15f, "Composing ${data.template.label} application…")
      val accent = data.template.accentRgb
      val bodyFont = if (data.template == JobTemplateId.CLASSIC) ComposerFontStyle.SERIF else ComposerFontStyle.SANS
      val headerAlign = if (data.template == JobTemplateId.CLASSIC) ComposerAlign.CENTER else ComposerAlign.LEFT

      PdfComposer(
        setup = pageSetup,
        metadata = ComposerMetadata(title = "${data.fullName} — Application", author = data.fullName),
        context = context,
      ).use { composer ->
        if (data.photoBytes != null && data.photoBytes.isNotEmpty()) {
          composer.addImageBytes(
            imageBytes = data.photoBytes,
            imageName = "portrait",
            maxHeightPt = 78f,
            fitMode = ComposerFitMode.FIT,
            align = if (data.template == JobTemplateId.CLASSIC) ComposerAlign.CENTER else ComposerAlign.RIGHT,
            spaceAfterPt = 6f,
          )
        }

        composer.addHeading(
          text = data.fullName.ifBlank { "Candidate Name" },
          level = 1,
          addBookmark = true,
          colorRgb = accent,
          align = headerAlign,
        )
        if (data.headline.isNotBlank()) {
          composer.addParagraph(
            text = data.headline,
            style = ComposerTextStyle(fontSize = 12f, italic = true, colorRgb = 0x4B5563, fontStyle = bodyFont, align = headerAlign),
            spaceAfterPt = 4f,
          )
        }
        val contactLine = listOf(data.email, data.phone, data.location, data.website).filter { it.isNotBlank() }.joinToString("  •  ")
        if (contactLine.isNotBlank()) {
          composer.addParagraph(
            text = contactLine,
            style = ComposerTextStyle(fontSize = 9.5f, colorRgb = 0x374151, fontStyle = bodyFont, align = headerAlign),
            spaceAfterPt = 8f,
          )
        }
        composer.addHorizontalRule(colorRgb = accent, thicknessPt = 1.2f, spacingPt = 6f)

        onProgress(0.35f, "Writing profile summary & experience…")
        if (data.summary.isNotBlank()) {
          composer.addHeading("Professional Summary", level = 2, colorRgb = accent)
          composer.addParagraph(data.summary, ComposerTextStyle(fontSize = 10.5f, fontStyle = bodyFont))
        }

        if (data.experience.isNotEmpty()) {
          composer.addHeading("Experience", level = 2, colorRgb = accent)
          data.experience.forEach { exp ->
            val headerRuns =
              buildList {
                add(ComposerTextRun(exp.role.ifBlank { "Role" }, bold = true, fontSize = 11f, colorRgb = 0x111827, fontStyle = bodyFont))
                if (exp.company.isNotBlank()) {
                  add(ComposerTextRun("  —  ${exp.company}", italic = true, fontSize = 10.5f, colorRgb = 0x374151, fontStyle = bodyFont))
                }
                if (exp.period.isNotBlank()) {
                  add(ComposerTextRun("  (${exp.period})", fontSize = 9.5f, colorRgb = 0x6B7280, fontStyle = bodyFont))
                }
              }
            composer.addRichParagraph(headerRuns, ComposerTextStyle(fontSize = 10.5f, fontStyle = bodyFont), spaceAfterPt = 3f)
            if (exp.description.isNotBlank()) {
              exp.description.lines().filter { it.isNotBlank() }.forEach { bullet ->
                composer.addBulletItem(bullet.trimStart('-', '•', ' '), style = ComposerTextStyle(fontSize = 10f, fontStyle = bodyFont))
              }
            }
            composer.addSpacer(4f)
          }
        }

        onProgress(0.6f, "Writing education & skills…")
        if (data.education.isNotEmpty()) {
          composer.addHeading("Education", level = 2, colorRgb = accent)
          data.education.forEach { edu ->
            val runs =
              buildList {
                add(ComposerTextRun(edu.degree.ifBlank { "Degree" }, bold = true, fontSize = 10.5f, colorRgb = 0x111827, fontStyle = bodyFont))
                if (edu.school.isNotBlank()) {
                  add(ComposerTextRun("  —  ${edu.school}", fontSize = 10.5f, colorRgb = 0x374151, fontStyle = bodyFont))
                }
                if (edu.period.isNotBlank()) {
                  add(ComposerTextRun("  (${edu.period})", fontSize = 9.5f, colorRgb = 0x6B7280, fontStyle = bodyFont))
                }
              }
            composer.addRichParagraph(runs, ComposerTextStyle(fontSize = 10.5f, fontStyle = bodyFont), spaceAfterPt = 2f)
            if (edu.details.isNotBlank()) {
              composer.addParagraph(edu.details, ComposerTextStyle(fontSize = 9.5f, colorRgb = 0x4B5563, fontStyle = bodyFont), spaceAfterPt = 4f)
            }
          }
        }

        if (data.skills.isNotEmpty()) {
          composer.addHeading("Skills", level = 2, colorRgb = accent)
          composer.addParagraph(
            text = data.skills.joinToString("  •  "),
            style = ComposerTextStyle(fontSize = 10f, fontStyle = bodyFont),
          )
        }

        if (data.languages.isNotEmpty()) {
          composer.addHeading("Languages", level = 2, colorRgb = accent)
          composer.addParagraph(
            text = data.languages.joinToString("  •  "),
            style = ComposerTextStyle(fontSize = 10f, fontStyle = bodyFont),
          )
        }

        if (data.coverLetterBody.isNotBlank()) {
          onProgress(0.8f, "Adding cover letter…")
          composer.startNewPage()
          composer.addHeading("Cover Letter", level = 1, addBookmark = true, colorRgb = accent)
          if (data.coverLetterRecipient.isNotBlank()) {
            composer.addParagraph(
              text = data.coverLetterRecipient,
              style = ComposerTextStyle(fontSize = 10.5f, bold = true, fontStyle = bodyFont),
              spaceAfterPt = 10f,
            )
          }
          data.coverLetterBody.split("\n\n").forEach { para ->
            composer.addParagraph(para.trim(), ComposerTextStyle(fontSize = 10.5f, fontStyle = bodyFont), spaceAfterPt = 8f)
          }
          composer.addSpacer(12f)
          composer.addParagraph("Sincerely,", ComposerTextStyle(fontSize = 10.5f, fontStyle = bodyFont), spaceAfterPt = 4f)
          composer.addParagraph(data.fullName, ComposerTextStyle(fontSize = 11f, bold = true, colorRgb = accent, fontStyle = bodyFont))
        }

        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }
}
