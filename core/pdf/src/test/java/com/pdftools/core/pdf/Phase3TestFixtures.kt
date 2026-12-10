package com.pdftools.core.pdf

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDCheckBox
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import java.io.File

/**
 * Generates real PDF test fixtures inside a temp directory covering every required Phase 3 edge case:
 * - Multi-page colored vector & text PDF (with metadata)
 * - Encrypted PDF
 * - Rotated (90/180/270 deg) + offset MediaBox PDF
 * - AcroForm PDF (text field + checkbox)
 * - Flat PDF containing fillable line/checkbox patterns ("Name: ______", "[ ] Agree")
 * - Blank / scanned-like PDF (zero text layer)
 * - Large 305-page PDF for streaming/memory tests
 * - Deliberately truncated/corrupted PDF for Repair PDF tests
 */
object Phase3TestFixtures {

  fun createColoredMultiPagePdf(dir: File, name: String = "colored.pdf", pages: Int = 3): File {
    val file = File(dir, name)
    PDDocument().use { doc ->
      doc.documentInformation =
        PDDocumentInformation().apply {
          title = "Quarterly Report"
          author = "Jane Engineer"
          subject = "Phase 3 Test Fixture"
          keywords = "pdf, test, color"
          creator = "FixtureBuilder"
        }
      for (i in 1..pages) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, false).use { cs ->
          // Colored RGB rectangle
          cs.setNonStrokingColor(220, 40, 40)
          cs.addRect(50f, 680f, 200f, 60f)
          cs.fill()
          // Colored blue text
          cs.beginText()
          cs.setNonStrokingColor(20, 90, 210)
          cs.setFont(PDType1Font.HELVETICA_BOLD, 14f)
          cs.newLineAtOffset(56f, 620f)
          cs.showText("Fixture Page $i — Selectable Colored Heading")
          cs.endText()
        }
      }
      doc.save(file)
    }
    return file
  }

  fun createRotatedOffsetPdf(dir: File, name: String = "rotated_offset.pdf"): File {
    val file = File(dir, name)
    val rotations = listOf(0, 90, 180, 270)
    PDDocument().use { doc ->
      rotations.forEachIndexed { idx, rot ->
        val offsetBox = PDRectangle(36f, 48f, 520f, 700f)
        val page = PDPage(offsetBox).apply { rotation = rot }
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 12f)
          cs.newLineAtOffset(60f, 120f)
          cs.showText("Rotated $rot page ${idx + 1}")
          cs.endText()
        }
      }
      doc.save(file)
    }
    return file
  }

  fun createEncryptedPdf(dir: File, password: String = "secret123"): File {
    val file = File(dir, "encrypted.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 12f)
        cs.newLineAtOffset(50f, 700f)
        cs.showText("Confidential Protected Content")
        cs.endText()
      }
      val policy = StandardProtectionPolicy(password, password, AccessPermission())
      policy.encryptionKeyLength = 128
      doc.protect(policy)
      doc.save(file)
    }
    return file
  }

  fun createAcroFormPdf(dir: File, name: String = "acroform.pdf"): File {
    val file = File(dir, name)
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      val acroForm = PDAcroForm(doc)
      val resources = PDResources()
      resources.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
      acroForm.defaultResources = resources
      acroForm.defaultAppearance = "/Helv 11 Tf 0 g"
      doc.documentCatalog.acroForm = acroForm

      val nameField = PDTextField(acroForm).apply { partialName = "full_name" }
      val nameWidget =
        PDAnnotationWidget().apply {
          rectangle = PDRectangle(100f, 700f, 220f, 24f)
          this.page = page
        }
      nameField.widgets = listOf(nameWidget)
      page.annotations.add(nameWidget)
      acroForm.fields.add(nameField)

      val agreeBox = PDCheckBox(acroForm).apply { partialName = "accept_terms" }
      val checkWidget =
        PDAnnotationWidget().apply {
          rectangle = PDRectangle(100f, 650f, 18f, 18f)
          this.page = page
        }
      agreeBox.widgets = listOf(checkWidget)
      page.annotations.add(checkWidget)
      acroForm.fields.add(agreeBox)

      doc.save(file)
    }
    return file
  }

  fun createFlatFillablePatternPdf(dir: File, name: String = "flat_form.pdf"): File {
    val file = File(dir, name)
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 12f)
        cs.setLeading(24f)
        cs.newLineAtOffset(50f, 740f)
        cs.showText("Full Name: ______________________")
        cs.newLine()
        cs.showText("Email: __________________________")
        cs.newLine()
        cs.showText("[ ] Subscribe to newsletter")
        cs.endText()
      }
      doc.save(file)
    }
    return file
  }

  fun createNoTextScannedLikePdf(dir: File, name: String = "scanned_like.pdf", pages: Int = 2): File {
    val file = File(dir, name)
    PDDocument().use { doc ->
      repeat(pages) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          // Draw vector box simulating scanned image page (no text operators)
          cs.setNonStrokingColor(235, 235, 235)
          cs.addRect(40f, 40f, 515f, 760f)
          cs.fill()
        }
      }
      doc.save(file)
    }
    return file
  }

  fun createLargeMultiPagePdf(dir: File, pages: Int = 305): File {
    val file = File(dir, "large_${pages}p.pdf")
    PDDocument().use { doc ->
      for (i in 1..pages) {
        val page = PDPage(PDRectangle.LETTER)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 10f)
          cs.newLineAtOffset(40f, 740f)
          cs.showText("Large PDF stress page $i")
          cs.endText()
        }
      }
      doc.save(file)
    }
    return file
  }

  fun createTruncatedCorruptedPdf(dir: File): File {
    val valid = createColoredMultiPagePdf(dir, name = "valid_before_corrupt.pdf", pages = 2)
    val bytes = valid.readBytes()
    // Strip trailing xref + trailer + %%EOF so standard strict parsers choke, simulating a truncated download
    val latin = String(bytes, Charsets.ISO_8859_1)
    val xrefPos = latin.lastIndexOf("xref")
    val truncated = if (xrefPos > 80) bytes.copyOfRange(0, xrefPos) else bytes.copyOfRange(0, (bytes.size * 0.78).toInt())
    val corrupt = File(dir, "truncated_corrupt.pdf")
    corrupt.writeBytes(truncated)
    return corrupt
  }
}
