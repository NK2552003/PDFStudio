package com.pdftools.core.pdf

import android.content.Context
import android.content.res.AssetManager
import com.pdftools.core.pdf.usecase.CardExportRequest
import com.pdftools.core.pdf.usecase.CardPreset
import com.pdftools.core.pdf.usecase.CardSideDesign
import com.pdftools.core.pdf.usecase.CreateCardUseCase
import com.pdftools.core.pdf.usecase.CreatePdfFormUseCase
import com.pdftools.core.pdf.usecase.DesignedFormField
import com.pdftools.core.pdf.usecase.FormDesignerFieldType
import com.pdftools.core.pdf.usecase.JobApplicationData
import com.pdftools.core.pdf.usecase.JobApplicationPdfUseCase
import com.pdftools.core.pdf.usecase.JobEducationItem
import com.pdftools.core.pdf.usecase.JobExperienceItem
import com.pdftools.core.pdf.usecase.JobTemplateId
import com.pdftools.core.pdf.usecase.QrCodeUseCase
import com.pdftools.core.pdf.usecase.QrContentType
import com.pdftools.core.pdf.usecase.QrErrorCorrection
import com.pdftools.core.pdf.usecase.QrExportFormat
import com.pdftools.core.pdf.usecase.QrPayloadInput
import com.pdftools.core.pdf.usecase.QrRenderOptions
import com.pdftools.core.pdf.usecase.WriteBlockType
import com.pdftools.core.pdf.usecase.WritePdfBlock
import com.pdftools.core.pdf.usecase.WritePdfUseCase
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipFile

class Phase4PdfComposerAndCreateTest {

  @TempDir
  lateinit var tempDir: File

  companion object {
    @JvmStatic
    @BeforeAll
    fun initPdfBoxAssets() {
      val aarFile = findPdfBoxAar()
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val assetPath = firstArg<String>()
        val localFont = File("src/main/assets/$assetPath")
        when {
          localFont.isFile -> localFont.inputStream()
          aarFile != null -> {
            val zip = ZipFile(aarFile)
            val entry = zip.getEntry("assets/$assetPath")
              ?: run {
                zip.close()
                throw FileNotFoundException("Asset not found in AAR: $assetPath")
              }
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            zip.close()
            ByteArrayInputStream(bytes)
          }
          else -> throw FileNotFoundException("PDFBox asset not found: $assetPath")
        }
      }
      val context = mockk<Context>()
      every { context.applicationContext } returns context
      every { context.assets } returns assetManager
      PDFBoxResourceLoader.init(context)
    }

    private fun findPdfBoxAar(): File? {
      val roots = listOfNotNull(
        System.getenv("GRADLE_USER_HOME")?.let { File(it, "caches/modules-2/files-2.1/com.tom-roush/pdfbox-android") },
        File("/opt/gradle/.gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
        File(System.getProperty("user.home"), ".gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
      )
      return roots.firstOrNull { it.isDirectory }
        ?.walkTopDown()
        ?.firstOrNull { it.isFile && it.extension == "aar" }
    }
  }

  @Test
  fun pdfComposerRendersHindiArabicAndCjkWithEmbeddedUnicodeFonts() {
    val out = File(tempDir, "unicode_multilingual.pdf")
    PdfComposer(
      setup = PageSetupConfig(showPageNumbers = true, headerText = "Multilingual Spec"),
      metadata = ComposerMetadata(title = "Unicode Check", author = "PDF Tools"),
    ).use { composer ->
      composer.addHeading("Multilingual Test", level = 1, addBookmark = true)
      composer.addParagraph("English: Hello from PDF Tools.")
      composer.addParagraph("Hindi (Devanagari): नमस्ते दुनिया, यह पीडीएफ परीक्षण है।")
      composer.addParagraph("Arabic: مرحبا بالعالم هذا اختبار مستند")
      composer.addParagraph("Japanese (CJK): こんにちは世界、PDFツールのテストです。")
      composer.addLinkParagraph("Visit PDF Tools", "https://example.org/pdftools")
      composer.saveTo(out)
    }

    assertTrue(out.exists() && out.length() > 10_000L, "Embedded TTF PDF should be non-empty")
    PDDocument.load(out).use { doc ->
      assertEquals(1, doc.numberOfPages)
      val extracted = PDFTextStripper().getText(doc)
      assertTrue(extracted.contains("English: Hello from PDF Tools."))
      assertTrue(extracted.contains("नमस्ते"), "Hindi Devanagari text should be embedded and extractable")
      assertTrue(extracted.contains("こんにちは世界"), "CJK text should be embedded and extractable")
      assertTrue(
        extracted.any { it.code in 0x0600..0x06FF },
        "Arabic codepoints should be embedded and extractable",
      )
      val outline = doc.documentCatalog.documentOutline
      assertNotNull(outline, "Heading bookmark outline should exist")
      assertEquals("Multilingual Test", outline.firstChild?.title)
      val links = doc.getPage(0).annotations.filterIsInstance<PDAnnotationLink>()
      assertTrue(links.isNotEmpty(), "Clickable URI link annotation should be added")
    }
  }

  @Test
  fun pdfComposerRepeatsTableHeaderAcrossPaginatedPages() {
    val out = File(tempDir, "table_pagination.pdf")
    val rows = buildList {
      add(listOf("Item ID", "Description", "Amount"))
      for (i in 1..60) {
        add(listOf("ROW-$i", "Production line item description number $i", "$$i.00"))
      }
    }

    PdfComposer(setup = PageSetupConfig(showPageNumbers = true)).use { composer ->
      composer.addHeading("Quarterly Ledger", level = 1, addBookmark = true)
      composer.addTable(rows, ComposerTableOptions(showGridLines = true, repeatHeaderRow = true))
      composer.saveTo(out)
    }

    PDDocument.load(out).use { doc ->
      assertTrue(doc.numberOfPages >= 2, "60 rows must paginate across multiple pages")
      val page2Text = PDFTextStripper().apply {
        startPage = 2
        endPage = 2
      }.getText(doc)
      assertTrue(page2Text.contains("Item ID"), "Header row should repeat on page 2")
      assertTrue(page2Text.contains("ROW-60") || doc.numberOfPages >= 3)
    }
  }

  @Test
  fun writePdfUseCaseExportsHeadingsListsLinksAndBookmarks() = runTest {
    val out = File(tempDir, "write_doc.pdf")
    val blocks = listOf(
      WritePdfBlock(id = "1", type = WriteBlockType.HEADING_1, text = "Project Proposal"),
      WritePdfBlock(id = "2", type = WriteBlockType.PARAGRAPH, text = "Executive summary of our Phase 4 rollout.", bold = true),
      WritePdfBlock(id = "3", type = WriteBlockType.BULLET_LIST, text = "On-device conversion\nZero cloud lock-in"),
      WritePdfBlock(id = "4", type = WriteBlockType.NUMBERED_LIST, text = "Pick files\nConfigure options\nExport"),
      WritePdfBlock(id = "5", type = WriteBlockType.DIVIDER),
      WritePdfBlock(id = "6", type = WriteBlockType.LINK, text = "Documentation", linkUrl = "https://example.com/docs"),
    )

    WritePdfUseCase().exportToPdf(title = "Project Proposal", blocks = blocks, outputFile = out)

    PDDocument.load(out).use { doc ->
      assertEquals(1, doc.numberOfPages)
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Project Proposal"))
      assertTrue(text.contains("On-device conversion"))
      assertTrue(text.contains("1.") && text.contains("Pick files"))
      assertEquals("Project Proposal", doc.documentCatalog.documentOutline?.firstChild?.title)
    }
  }

  @Test
  fun createPdfFormUseCaseCreatesRealAcroFormFieldsOfAllTypes() = runTest {
    val out = File(tempDir, "designed_form.pdf")
    val fields = listOf(
      DesignedFormField(
        id = "f1",
        type = FormDesignerFieldType.TEXT,
        name = "full_name",
        rect = NormalizedRect(0.10f, 0.12f, 0.55f, 0.17f),
        defaultValue = "Ada Lovelace",
        required = true,
      ),
      DesignedFormField(
        id = "f2",
        type = FormDesignerFieldType.CHECKBOX,
        name = "agree_terms",
        rect = NormalizedRect(0.10f, 0.22f, 0.15f, 0.26f),
        defaultValue = "Yes",
      ),
      DesignedFormField(
        id = "f3",
        type = FormDesignerFieldType.RADIO_GROUP,
        name = "plan_tier",
        rect = NormalizedRect(0.10f, 0.30f, 0.55f, 0.36f),
        options = listOf("Standard", "Pro", "Enterprise"),
      ),
      DesignedFormField(
        id = "f4",
        type = FormDesignerFieldType.DROPDOWN,
        name = "country",
        rect = NormalizedRect(0.10f, 0.40f, 0.55f, 0.45f),
        options = listOf("United States", "India", "Germany"),
        defaultValue = "India",
      ),
      DesignedFormField(
        id = "f5",
        type = FormDesignerFieldType.DATE,
        name = "start_date",
        rect = NormalizedRect(0.10f, 0.50f, 0.40f, 0.55f),
      ),
      DesignedFormField(
        id = "f6",
        type = FormDesignerFieldType.SIGNATURE,
        name = "applicant_signature",
        rect = NormalizedRect(0.10f, 0.60f, 0.55f, 0.70f),
      ),
      DesignedFormField(
        id = "f7",
        type = FormDesignerFieldType.BUTTON,
        name = "submit_btn",
        rect = NormalizedRect(0.10f, 0.76f, 0.35f, 0.82f),
        defaultValue = "Submit",
      ),
    )

    CreatePdfFormUseCase().buildFormPdf(
      basePdfFile = null,
      fields = fields,
      outputFile = out,
    )

    PDDocument.load(out).use { doc ->
      val acroForm = doc.documentCatalog.acroForm
      assertNotNull(acroForm, "AcroForm catalog entry must exist")
      assertEquals(7, acroForm.fields.size)
      assertNotNull(acroForm.getField("full_name"))
      assertEquals("Ada Lovelace", acroForm.getField("full_name").valueAsString)
      assertNotNull(acroForm.getField("agree_terms"))
      assertNotNull(acroForm.getField("plan_tier"))
      assertNotNull(acroForm.getField("country"))
      assertNotNull(acroForm.getField("applicant_signature"))
      assertNotNull(acroForm.getField("submit_btn"))
    }
  }

  @Test
  fun jobApplicationPdfUseCaseGeneratesAll3TemplatesWithCoverLetter() = runTest {
    for (template in JobTemplateId.entries) {
      val out = File(tempDir, "resume_${template.id}.pdf")
      JobApplicationPdfUseCase().generate(
        data = JobApplicationData(
          fullName = "Priya Sharma",
          headline = "Principal Android Engineer",
          email = "priya@example.com",
          phone = "+1 555 0199",
          location = "Bengaluru, IN",
          summary = "10+ years building low-latency mobile document engines.",
          experience = listOf(
            JobExperienceItem(
              role = "Staff Android Engineer",
              company = "Acme Docs",
              period = "2021 - Present",
              description = "Led PDF rendering pipeline and Kotlin Compose migration.",
            )
          ),
          education = listOf(
            JobEducationItem(
              degree = "B.Tech Computer Science",
              school = "IIT Delhi",
              period = "2012 - 2016",
            )
          ),
          skills = listOf("Kotlin", "Jetpack Compose", "PDFBox", "OpenCV"),
          languages = listOf("English", "Hindi"),
          coverLetterRecipient = "Hiring Team",
          coverLetterBody = "Excited to bring deep mobile document expertise to your engineering group.",
          template = template,
        ),
        outputFile = out,
      )

      PDDocument.load(out).use { doc ->
        assertEquals(2, doc.numberOfPages, "Resume + Cover Letter should produce 2 pages for ${template.id}")
        val text = PDFTextStripper().getText(doc)
        assertTrue(text.contains("Priya Sharma"))
        assertTrue(text.contains("Staff Android Engineer"))
        assertTrue(text.contains("Hiring Team"))
      }
    }
  }

  @Test
  fun createCardUseCaseGeneratesFrontAndBackWithBleedAndCropMarks() = runTest {
    val out = File(tempDir, "business_card.pdf")
    CreateCardUseCase().exportPdf(
      request = CardExportRequest(
        preset = CardPreset.BUSINESS,
        front = CardSideDesign(
          title = "Maya Lin",
          subtitle = "Creative Director",
          bodyLine1 = "maya@studio.example",
          bodyLine2 = "+1 415 555 0142",
        ),
        back = CardSideDesign(
          title = "Studio Lin",
          subtitle = "Architecture & Print",
          bodyLine1 = "San Francisco, CA",
        ),
        includeBleedAndCropMarks = true,
      ),
      outputFile = out,
    )

    PDDocument.load(out).use { doc ->
      assertEquals(2, doc.numberOfPages, "Front + Back card should have 2 pages")
      val rect = doc.getPage(0).mediaBox
      val expectedTrimW = CardPreset.BUSINESS.widthMm * (72f / 25.4f)
      assertTrue(rect.width > expectedTrimW + 30f, "MediaBox should expand to include crop mark margins")
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Maya Lin"))
      assertTrue(text.contains("Studio Lin"))
    }
  }

  @Test
  fun qrCodeUseCaseEncodesAllPayloadsAndExportsVectorSvgAndPdf() = runTest {
    val qr = QrCodeUseCase()

    assertEquals(
      "https://example.com",
      QrPayloadInput(QrContentType.URL, "example.com").buildEncodedPayload(),
    )
    assertEquals(
      "WIFI:T:WPA;S:OfficeNet;P:s\\;ecret;;",
      QrPayloadInput(QrContentType.WIFI, "OfficeNet", "s;ecret", wifiEncryption = "WPA").buildEncodedPayload(),
    )
    val vcard = QrPayloadInput(QrContentType.VCARD, "Alex Kim", "+15550101", "alex@example.com").buildEncodedPayload()
    assertTrue(vcard.contains("BEGIN:VCARD") && vcard.contains("FN:Alex Kim") && vcard.contains("EMAIL:alex@example.com"))
    assertEquals(
      "geo:37.7749,-122.4194",
      QrPayloadInput(QrContentType.GEO, "37.7749", "-122.4194").buildEncodedPayload(),
    )

    val svg = qr.renderToSvg(
      payload = "https://pdftools.example/qr",
      options = QrRenderOptions(sizePx = 512, foregroundRgb = 0x0F172A, backgroundRgb = 0xFFFFFF, errorCorrection = QrErrorCorrection.H),
    )
    assertTrue(svg.startsWith("<svg") && svg.contains("viewBox=") && svg.contains("#0F172A") && svg.endsWith("</svg>"))

    val pdfFile = File(tempDir, "qr_vector.pdf")
    qr.export(
      payload = "https://pdftools.example/qr",
      format = QrExportFormat.PDF,
      options = QrRenderOptions(errorCorrection = QrErrorCorrection.Q),
      outputFile = pdfFile,
    )
    PDDocument.load(pdfFile).use { doc ->
      assertEquals(1, doc.numberOfPages)
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("pdftools.example/qr"))
    }
  }
}
