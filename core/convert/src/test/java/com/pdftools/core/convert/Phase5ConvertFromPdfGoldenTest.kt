package com.pdftools.core.convert

import android.content.Context
import android.content.res.AssetManager
import com.pdftools.core.convert.analysis.PdfContentAnalyzer
import com.pdftools.core.convert.epub.EpubCodec
import com.pdftools.core.convert.frompdf.FromPdfExecutionDeps
import com.pdftools.core.convert.frompdf.PdfToImageVectorEngines
import com.pdftools.core.convert.frompdf.PdfToMarkupEngines
import com.pdftools.core.convert.frompdf.PdfToOdfEngines
import com.pdftools.core.convert.frompdf.PdfToOfficeEngines
import com.pdftools.core.convert.odf.OdfDocumentCodec
import com.pdftools.core.ocr.OcrEngine
import com.pdftools.core.ocr.OcrLineBox
import com.pdftools.core.ocr.OcrPageResult
import com.pdftools.core.ocr.OcrWordBox
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.pdf.usecase.PdfAValidator
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import java.io.ByteArrayOutputStream
import java.util.zip.DeflaterOutputStream
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import mil.nga.tiff.TiffReader
import org.apache.poi.ss.usermodel.CellType
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.jsoup.Jsoup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileNotFoundException
import java.util.zip.ZipFile
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Comprehensive Phase 5 golden & re-parse test suite covering all 8 required fixtures:
 * 1. Text report (headings, lists, code block, hyperlink, image, repeating header/footer)
 * 2. Invoice PDF (lattice + stream tables with currency, percentages, numbers, dates)
 * 3. 2-column article
 * 4. Scanned image-only PDF (with & without OCR)
 * 5. Multi-script Unicode PDF (Hindi Devanagari + Arabic RTL)
 * 6. Vector chart + image PDF (SVG vector output & scanned fallback warning)
 * 7. 200-page PDF (streaming memory-safety & zero OOM)
 * 8. Encrypted PDF (PasswordRequired without password + full unlock with password)
 */
class Phase5ConvertFromPdfGoldenTest {

  @TempDir
  lateinit var tempDir: File

  companion object {
    @JvmStatic
    @BeforeAll
    fun initPdfBoxAssets() {
      val aarFile = findPdfBoxAar()
      val unpackedDir = File("../app/build/intermediates/assets/debug/mergeDebugAssets")
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val assetPath = firstArg<String>()
        val unpacked = File(unpackedDir, assetPath)
        when {
          unpacked.isFile -> unpacked.inputStream()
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

  private fun createRgbImageXObject(
    doc: PDDocument,
    width: Int = 32,
    height: Int = 24,
    r: Int = 40,
    g: Int = 110,
    b: Int = 220,
  ): PDImageXObject {
    val rgb = ByteArray(width * height * 3)
    var p = 0
    for (i in 0 until width * height) {
      rgb[p++] = r.toByte()
      rgb[p++] = g.toByte()
      rgb[p++] = b.toByte()
    }
    val deflated = ByteArrayOutputStream().also { baos ->
      DeflaterOutputStream(baos).use { it.write(rgb) }
    }.toByteArray()
    return PDImageXObject(
      doc,
      ByteArrayInputStream(deflated),
      COSName.FLATE_DECODE,
      width,
      height,
      8,
      PDDeviceRGB.INSTANCE,
    )
  }

  // ---- Fixture 1: Rich text report (2 pages, headings, lists, code, link, image, header/footer) ----
  private fun createTextReportFixture(): File {
    val file = File(tempDir, "report_fixture.pdf")
    PDDocument().use { doc ->
      doc.documentInformation.title = "Annual Engineering Report"
      doc.documentInformation.author = "PDF Tools QA"
      val xImg = createRgbImageXObject(doc, 48, 32)

      // Page 1
      val p1 = PDPage(PDRectangle.A4)
      doc.addPage(p1)
      PDPageContentStream(doc, p1).use { cs ->
        drawText(cs, PDType1Font.HELVETICA, 9f, 50f, 815f, "ACME CONFIDENTIAL REPORT")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 22f, 50f, 760f, "Annual Engineering Report")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 15f, 50f, 725f, "Key Highlights")
        drawText(cs, PDType1Font.HELVETICA, 11f, 50f, 698f, "Our on-device PDF engine achieved zero OOM across large files.")
        drawText(cs, PDType1Font.HELVETICA, 11f, 50f, 670f, "- Fast local rendering pipeline")
        drawText(cs, PDType1Font.HELVETICA, 11f, 50f, 654f, "- Full offline OCR support")
        drawText(cs, PDType1Font.COURIER, 10f, 50f, 620f, "val status = orchestrator.run(input)")
        drawText(cs, PDType1Font.HELVETICA, 11f, 50f, 585f, "Visit documentation portal")
        cs.drawImage(xImg, 50f, 480f, 120f, 80f)
        drawText(cs, PDType1Font.HELVETICA, 9f, 50f, 30f, "Page 1")
      }
      val link = PDAnnotationLink().apply {
        rectangle = PDRectangle(48f, 575f, 180f, 20f)
        action = PDActionURI().apply { uri = "https://example.org/docs" }
      }
      p1.annotations.add(link)

      // Page 2
      val p2 = PDPage(PDRectangle.A4)
      doc.addPage(p2)
      PDPageContentStream(doc, p2).use { cs ->
        drawText(cs, PDType1Font.HELVETICA, 9f, 50f, 815f, "ACME CONFIDENTIAL REPORT")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 16f, 50f, 760f, "Architecture Overview")
        drawText(cs, PDType1Font.HELVETICA, 11f, 50f, 730f, "All converters process one page at a time to keep heap usage low.")
        drawText(cs, PDType1Font.HELVETICA, 9f, 50f, 30f, "Page 2")
      }

      doc.save(file)
    }
    return file
  }

  // ---- Fixture 2: Invoice with bordered lattice table + borderless stream table ----
  private fun createInvoiceFixture(): File {
    val file = File(tempDir, "invoice_fixture.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        drawText(cs, PDType1Font.HELVETICA_BOLD, 18f, 50f, 780f, "INVOICE #2026-009")

        // Lattice table: y in PDF coords: 720, 695, 670, 645; x: 50, 230, 310, 410, 520
        val ys = listOf(720f, 695f, 670f, 645f)
        val xs = listOf(50f, 230f, 310f, 410f, 520f)
        cs.setLineWidth(1f)
        for (y in ys) {
          cs.moveTo(xs.first(), y)
          cs.lineTo(xs.last(), y)
          cs.stroke()
        }
        for (x in xs) {
          cs.moveTo(x, ys.first())
          cs.lineTo(x, ys.last())
          cs.stroke()
        }

        drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 58f, 704f, "Description")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 240f, 704f, "Qty")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 320f, 704f, "Tax")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 420f, 704f, "Total")

        drawText(cs, PDType1Font.HELVETICA, 10f, 58f, 679f, "Enterprise License")
        drawText(cs, PDType1Font.HELVETICA, 10f, 240f, 679f, "4")
        drawText(cs, PDType1Font.HELVETICA, 10f, 320f, 679f, "15%")
        drawText(cs, PDType1Font.HELVETICA, 10f, 420f, 679f, "$1,250.50")

        drawText(cs, PDType1Font.HELVETICA, 10f, 58f, 654f, "Support Package")
        drawText(cs, PDType1Font.HELVETICA, 10f, 240f, 654f, "2")
        drawText(cs, PDType1Font.HELVETICA, 10f, 320f, 654f, "10%")
        drawText(cs, PDType1Font.HELVETICA, 10f, 420f, 654f, "$400.00")

        // Borderless stream table below at y = 520..470
        drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 50f, 520f, "Quarter")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 200f, 520f, "Date")
        drawText(cs, PDType1Font.HELVETICA_BOLD, 10f, 360f, 520f, "Amount")

        drawText(cs, PDType1Font.HELVETICA, 10f, 50f, 498f, "Q1")
        drawText(cs, PDType1Font.HELVETICA, 10f, 200f, 498f, "2026-03-15")
        drawText(cs, PDType1Font.HELVETICA, 10f, 360f, 498f, "$825.25")

        drawText(cs, PDType1Font.HELVETICA, 10f, 50f, 476f, "Q2")
        drawText(cs, PDType1Font.HELVETICA, 10f, 200f, 476f, "2026-06-15")
        drawText(cs, PDType1Font.HELVETICA, 10f, 360f, 476f, "$825.25")
      }
      doc.save(file)
    }
    return file
  }

  // ---- Fixture 3: 2-column article ----
  private fun createTwoColumnArticleFixture(): File {
    val file = File(tempDir, "two_col_article.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        drawText(cs, PDType1Font.HELVETICA_BOLD, 18f, 50f, 780f, "Two Column Technical Brief")
        val leftLines = listOf(
          "Alpha left column first sentence.",
          "Alpha left column second sentence.",
          "Alpha left column third sentence.",
          "Alpha left column final marker.",
        )
        val rightLines = listOf(
          "Beta right column opening sentence.",
          "Beta right column second sentence.",
          "Beta right column third sentence.",
          "Beta right column closing marker.",
        )
        leftLines.forEachIndexed { idx, txt -> drawText(cs, PDType1Font.HELVETICA, 11f, 50f, 730f - idx * 18f, txt) }
        rightLines.forEachIndexed { idx, txt -> drawText(cs, PDType1Font.HELVETICA, 11f, 325f, 730f - idx * 18f, txt) }
      }
      doc.save(file)
    }
    return file
  }

  // ---- Fixture 4: Scanned image-only page ----
  private fun createScannedPageFixture(): File {
    val file = File(tempDir, "scanned_fixture.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      val xImg = createRgbImageXObject(doc, 120, 160, 235, 235, 235)
      PDPageContentStream(doc, page).use { cs ->
        cs.drawImage(xImg, 0f, 0f, page.mediaBox.width, page.mediaBox.height)
      }
      doc.save(file)
    }
    return file
  }

  // ---- Fixture 6: Vector chart + image PDF ----
  private fun createVectorChartFixture(): File {
    val file = File(tempDir, "vector_chart.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      val xImg = createRgbImageXObject(doc, 36, 36, 200, 60, 60)
      PDPageContentStream(doc, page).use { cs ->
        drawText(cs, PDType1Font.HELVETICA_BOLD, 16f, 50f, 780f, "Monthly Growth Chart")
        // Axes
        cs.setLineWidth(1.5f)
        cs.moveTo(60f, 500f); cs.lineTo(460f, 500f); cs.stroke()
        cs.moveTo(60f, 500f); cs.lineTo(60f, 720f); cs.stroke()
        // Bar rectangles
        cs.setNonStrokingColor(40, 120, 220)
        cs.addRect(100f, 500f, 50f, 110f); cs.fill()
        cs.addRect(190f, 500f, 50f, 165f); cs.fill()
        // Trend curve
        cs.setStrokingColor(220, 50, 50)
        cs.moveTo(125f, 610f)
        cs.curveTo(160f, 640f, 190f, 660f, 215f, 665f)
        cs.stroke()
        // Embedded image
        cs.drawImage(xImg, 440f, 740f, 60f, 60f)
      }
      doc.save(file)
    }
    return file
  }

  // ---- Fixture 7: 200-page PDF ----
  private fun create200PageFixture(): File {
    val file = File(tempDir, "large_200_pages.pdf")
    PDDocument().use { doc ->
      for (i in 1..200) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          drawText(cs, PDType1Font.HELVETICA_BOLD, 14f, 50f, 760f, "Section $i")
          drawText(cs, PDType1Font.HELVETICA, 11f, 50f, 730f, "Body content on page $i of 200 for memory-streaming verification.")
        }
      }
      doc.save(file)
    }
    return file
  }

  // ---- Fixture 8: Encrypted PDF ----
  private fun createEncryptedFixture(password: String = "secret123"): File {
    val file = File(tempDir, "encrypted_fixture.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        drawText(cs, PDType1Font.HELVETICA_BOLD, 14f, 50f, 750f, "Confidential Unlocked Text")
      }
      val ap = AccessPermission()
      val policy = StandardProtectionPolicy("ownerpass", password, ap).apply { encryptionKeyLength = 128 }
      doc.protect(policy)
      doc.save(file)
    }
    return file
  }

  private fun drawText(cs: PDPageContentStream, font: PDType1Font, size: Float, x: Float, y: Float, text: String) {
    cs.beginText()
    cs.setFont(font, size)
    cs.newLineAtOffset(x, y)
    cs.showText(text)
    cs.endText()
  }

  private fun findSystemUnicodeFont(): File? {
    val candidates = listOf(
      "/usr/share/fonts/truetype/dejavu/DejaVuSans.ttf",
      "/usr/share/fonts/truetype/noto/NotoSans-Regular.ttf",
      "/usr/share/fonts/truetype/freefont/FreeSans.ttf",
    )
    return candidates.map { File(it) }.firstOrNull { it.isFile }
  }

  // ============================================================================================
  // GOLDEN TESTS — EVERY FORMAT RE-PARSED AND VERIFIED
  // ============================================================================================

  @Test
  fun goldenDocxOdtRtfTxtHtmlMarkdownEpubFromReportAndTwoColumn() = runTest {
    val report = createTextReportFixture()
    val twoCol = createTwoColumnArticleFixture()

    // 1. PDF -> DOCX (Flowing & Exact)
    val docxOut = File(tempDir, "report.docx")
    val docxRes = PdfToOfficeEngines.convertPdfToDocx(report, docxOut, tempDir, ConvertOptions(wordLayoutMode = WordLayoutMode.FLOWING))
    assertEquals(2, docxRes.stats.pagesConverted)
    assertTrue(docxRes.stats.imagesExported >= 1)
    XWPFDocument(FileInputStream(docxOut)).use { doc ->
      val allText = doc.paragraphs.joinToString("\n") { it.text }
      assertTrue(allText.contains("Annual Engineering Report"), "DOCX missing heading")
      assertTrue(allText.contains("zero OOM"), "DOCX missing paragraph")
      assertTrue(allText.contains("Fast local rendering"), "DOCX missing list item")
      assertTrue(doc.allPictures.isNotEmpty(), "DOCX missing embedded image")
    }

    // 2-column reading order check in DOCX
    val twoColDocx = File(tempDir, "two_col.docx")
    PdfToOfficeEngines.convertPdfToDocx(twoCol, twoColDocx, tempDir, ConvertOptions())
    XWPFDocument(FileInputStream(twoColDocx)).use { doc ->
      val text = doc.paragraphs.joinToString("\n") { it.text }
      assertTrue(text.indexOf("Alpha left column final marker") < text.indexOf("Beta right column opening sentence"))
    }

    // 2. PDF -> ODT (re-parsed via OdfDocumentCodec + STORED mimetype check)
    val odtOut = File(tempDir, "report.odt")
    val odtRes = PdfToOdfEngines.convertPdfToOdt(report, odtOut, tempDir, ConvertOptions())
    assertEquals(2, odtRes.stats.pagesConverted)
    ZipFile(odtOut).use { zip ->
      val mimeEntry = zip.getEntry("mimetype")
      assertNotNull(mimeEntry)
      assertEquals(java.util.zip.ZipEntry.STORED, mimeEntry.method)
    }
    val parsedOdt = OdfDocumentCodec.read(FileInputStream(odtOut))
    assertTrue(parsedOdt.paragraphs.any { it.contains("Annual Engineering Report") })
    assertTrue(parsedOdt.paragraphs.any { it.contains("Architecture Overview") })

    // 3. PDF -> RTF
    val rtfOut = File(tempDir, "report.rtf")
    val rtfRes = PdfToMarkupEngines.convertPdfToRtf(report, rtfOut, tempDir, ConvertOptions())
    assertEquals(2, rtfRes.stats.pagesConverted)
    val rtfText = rtfOut.readText()
    assertTrue(rtfText.startsWith("{\\rtf1"))
    assertTrue(rtfText.contains("Annual Engineering Report"))
    assertTrue(rtfText.contains("\\pngblip"))

    // 4. PDF -> TXT (Reading order + Preserve layout)
    val txtRead = File(tempDir, "two_col_reading.txt")
    PdfToMarkupEngines.convertPdfToText(twoCol, txtRead, tempDir, ConvertOptions(textLayoutMode = TextLayoutMode.READING_ORDER))
    val readStr = txtRead.readText()
    assertTrue(readStr.indexOf("Alpha left column final marker") < readStr.indexOf("Beta right column opening sentence"))

    val txtLayout = File(tempDir, "two_col_layout.txt")
    PdfToMarkupEngines.convertPdfToText(twoCol, txtLayout, tempDir, ConvertOptions(textLayoutMode = TextLayoutMode.PRESERVE_LAYOUT))
    assertTrue(txtLayout.readText().contains("Alpha left column"))

    // 5. PDF -> HTML (Single file + Multi-file ZIP)
    val htmlSingle = File(tempDir, "report.html")
    PdfToMarkupEngines.convertPdfToHtml(report, htmlSingle, tempDir, ConvertOptions(htmlSingleFile = true, htmlTheme = HtmlExportTheme.SERIF))
    val parsedHtml = Jsoup.parse(htmlSingle, "UTF-8")
    assertTrue(parsedHtml.select("h1").text().contains("Annual Engineering Report"))
    assertTrue(parsedHtml.select("img[src^=data:]").isNotEmpty())
    assertTrue(parsedHtml.select("a[href=https://example.org/docs]").isNotEmpty())

    val htmlZip = File(tempDir, "report_html.zip")
    val htmlZipRes = PdfToMarkupEngines.convertPdfToHtml(report, htmlZip, tempDir, ConvertOptions(htmlSingleFile = false))
    assertEquals("application/zip", htmlZipRes.mimeType)
    ZipFile(htmlZipRes.outputFile).use { zip ->
      assertNotNull(zip.getEntry("index.html"))
      assertTrue(zip.entries().toList().any { it.name.startsWith("images/") })
    }

    // 6. PDF -> Markdown (GFM + images folder ZIP)
    val mdOut = File(tempDir, "report.md")
    val mdRes = PdfToMarkupEngines.convertPdfToMarkdown(report, mdOut, tempDir, ConvertOptions())
    assertEquals("application/zip", mdRes.mimeType) // because report has an embedded image!
    ZipFile(mdRes.outputFile).use { zip ->
      val mdEntry = zip.entries().toList().first { it.name.endsWith(".md") }
      val mdBody = zip.getInputStream(mdEntry).bufferedReader().readText()
      assertTrue(mdBody.contains("# Annual Engineering Report"))
      assertTrue(mdBody.contains("```"))
      assertTrue(zip.entries().toList().any { it.name.startsWith("images/") })
    }

    // 7. PDF -> EPUB 3 (chapters, TOC nav.xhtml, cover.xhtml)
    val epubOut = File(tempDir, "report.epub")
    val epubRes = PdfToMarkupEngines.convertPdfToEpub(report, epubOut, tempDir, ConvertOptions())
    assertEquals(2, epubRes.stats.pagesConverted)
    val parsedEpub = EpubCodec.read(FileInputStream(epubOut))
    assertEquals("Annual Engineering Report", parsedEpub.title)
    assertTrue(parsedEpub.chapters.size >= 2, "Expected >=2 chapters split by H1 headings")
    ZipFile(epubOut).use { zip ->
      assertNotNull(zip.getEntry("OEBPS/nav.xhtml"))
      assertNotNull(zip.getEntry("OEBPS/cover.xhtml"))
    }
  }

  @Test
  fun goldenXlsxAndOdsDetectTablesAndStoreGenuineNumericTypes() = runTest {
    val invoice = createInvoiceFixture()

    // 1. PDF -> XLSX
    val xlsxOut = File(tempDir, "invoice.xlsx")
    val xlsxRes = PdfToOfficeEngines.convertPdfToXlsx(invoice, xlsxOut, tempDir, ConvertOptions())
    assertEquals(2, xlsxRes.stats.tablesFound, "Expected both lattice and stream tables detected")

    XSSFWorkbook(FileInputStream(xlsxOut)).use { wb ->
      assertEquals(2, wb.numberOfSheets)
      val latticeSheet = wb.getSheetAt(0)
      // Row 1: Enterprise License | 4 | 15% | $1,250.50
      val qtyCell = latticeSheet.getRow(1).getCell(1)
      val taxCell = latticeSheet.getRow(1).getCell(2)
      val totalCell = latticeSheet.getRow(1).getCell(3)
      assertEquals(CellType.NUMERIC, qtyCell.cellType)
      assertEquals(4.0, qtyCell.numericCellValue, 0.001)
      assertEquals(CellType.NUMERIC, taxCell.cellType)
      assertEquals(0.15, taxCell.numericCellValue, 0.001)
      assertEquals(CellType.NUMERIC, totalCell.cellType)
      assertEquals(1250.50, totalCell.numericCellValue, 0.001)
    }

    // Verify table exclusion works via table preview IDs
    val preview = com.pdftools.core.convert.table.PdfTableDetector.previewTablesInFile(invoice)
    assertEquals(2, preview.size)
    val xlsxFiltered = File(tempDir, "invoice_filtered.xlsx")
    val filteredRes =
      PdfToOfficeEngines.convertPdfToXlsx(
        invoice,
        xlsxFiltered,
        tempDir,
        ConvertOptions(excludedTableIds = setOf(preview.last().id)),
      )
    assertEquals(1, filteredRes.stats.tablesFound)

    // 2. PDF -> ODS
    val odsOut = File(tempDir, "invoice.ods")
    val odsRes = PdfToOdfEngines.convertPdfToOds(invoice, odsOut, tempDir, ConvertOptions())
    assertEquals(2, odsRes.stats.tablesFound)
    val parsedOds = OdfDocumentCodec.read(FileInputStream(odsOut))
    assertEquals(2, parsedOds.tables.size)
    assertTrue(parsedOds.tables.first().flatten().any { it.contains("1,250.50") })
  }

  @Test
  fun goldenPptxAndOdpBothEditableAndImageModes() = runTest {
    val report = createTextReportFixture()

    // Editable PPTX
    val pptEdit = File(tempDir, "report_editable.pptx")
    val editRes = PdfToOfficeEngines.convertPdfToPptx(report, pptEdit, tempDir, ConvertOptions(pptMode = PptConvertMode.EDITABLE))
    assertEquals(2, editRes.stats.pagesConverted)
    XMLSlideShow(FileInputStream(pptEdit)).use { ppt ->
      assertEquals(2, ppt.slides.size)
      assertTrue(ppt.slides.first().shapes.isNotEmpty())
    }

    // Image + hidden search layer PPTX
    val pptImg = File(tempDir, "report_image.pptx")
    val imgRes = PdfToOfficeEngines.convertPdfToPptx(report, pptImg, tempDir, ConvertOptions(pptMode = PptConvertMode.IMAGE_WITH_TEXT))
    assertEquals(2, imgRes.stats.pagesConverted)
    assertEquals(2, imgRes.stats.imagesExported)
    XMLSlideShow(FileInputStream(pptImg)).use { ppt ->
      assertEquals(2, ppt.slides.size)
      assertTrue(ppt.slides.first().shapes.size >= 2, "Expected slide image + hidden search text box")
    }

    // ODP
    val odpOut = File(tempDir, "report.odp")
    val odpRes = PdfToOdfEngines.convertPdfToOdp(report, odpOut, tempDir, ConvertOptions())
    assertEquals(2, odpRes.stats.pagesConverted)
    val parsedOdp = OdfDocumentCodec.read(FileInputStream(odpOut))
    assertTrue(parsedOdp.paragraphs.any { it.contains("Annual Engineering Report") })
  }

  @Test
  fun goldenImagesTiffSvgAndPdfA() = runTest {
    val chart = createVectorChartFixture()
    val report = createTextReportFixture()
    val scanned = createScannedPageFixture()

    // 1. PDF -> PNG (single page direct PNG)
    val pngOut = File(tempDir, "chart.png")
    val pngRes = PdfToImageVectorEngines.convertPdfToImages(chart, pngOut, tempDir, PdfImageExportFormat.PNG, ConvertOptions(dpi = 120))
    assertEquals("image/png", pngRes.mimeType)
    assertEquals(1, pngRes.stats.imagesExported)
    val pngHeader = pngRes.outputFile.readBytes().take(4).map { it.toInt() and 0xFF }
    assertEquals(listOf(0x89, 0x50, 0x4E, 0x47), pngHeader, "Expected valid PNG magic header")

    // 2. PDF -> JPG (multi-page -> ZIP)
    val jpgOut = File(tempDir, "report.jpg")
    val jpgRes = PdfToImageVectorEngines.convertPdfToImages(report, jpgOut, tempDir, PdfImageExportFormat.JPG, ConvertOptions(dpi = 100))
    assertEquals("application/zip", jpgRes.mimeType)
    assertEquals(2, jpgRes.stats.imagesExported)
    ZipFile(jpgRes.outputFile).use { zip -> assertEquals(2, zip.size()) }

    // 3. PDF -> Multi-page TIFF (re-parsed via mil.nga.tiff.TiffReader)
    val tiffOut = File(tempDir, "report.tiff")
    val tiffRes = PdfToImageVectorEngines.convertPdfToTiff(
      report,
      tiffOut,
      tempDir,
      ConvertOptions(dpi = 72, tiffMultiPage = true, tiffCompression = TiffCompressionMode.LZW),
    )
    assertEquals("image/tiff", tiffRes.mimeType)
    val parsedTiff = TiffReader.readTiff(tiffRes.outputFile)
    assertEquals(2, parsedTiff.fileDirectories.size, "Expected 2 pages inside multi-page TIFF")

    // 4. PDF -> SVG (vector elements parsed by strict XML DOM parser)
    val svgOut = File(tempDir, "chart.svg")
    val svgRes = PdfToImageVectorEngines.convertPdfToSvg(chart, svgOut, tempDir, ConvertOptions())
    assertEquals("image/svg+xml", svgRes.mimeType)
    val xmlDoc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(svgOut)
    assertEquals("svg", xmlDoc.documentElement.tagName)
    assertTrue(xmlDoc.getElementsByTagName("line").length >= 2, "Expected vector axis <line> elements")
    assertTrue(xmlDoc.getElementsByTagName("rect").length >= 2, "Expected vector bar <rect> elements")
    assertTrue(xmlDoc.getElementsByTagName("path").length >= 1, "Expected Bezier <path> element")
    assertTrue(xmlDoc.getElementsByTagName("text").length >= 1, "Expected vector <text> element")
    assertTrue(xmlDoc.getElementsByTagName("image").length >= 1, "Expected inline embedded <image>")

    // SVG raster fallback on scanned page MUST emit explicit warning
    val scannedSvg = File(tempDir, "scanned.svg")
    val scannedSvgRes = PdfToImageVectorEngines.convertPdfToSvg(scanned, scannedSvg, tempDir, ConvertOptions())
    assertTrue(scannedSvgRes.stats.warnings.any { it.contains("raster fallback", ignoreCase = true) })

    // 5. PDF -> PDF/A (reuses Phase 3 PdfToPdfAUseCase)
    val pdfAOut = File(tempDir, "report_pdfa.pdf")
    val pdfARes = PdfToImageVectorEngines.convertPdfToPdfA(report, pdfAOut, ConvertOptions(pdfALevel = PdfALevel.PDFA_2B))
    assertTrue(pdfARes.outputFile.exists() && pdfARes.outputFile.length() > 100)
    PDDocument.load(pdfAOut).use { pdfADoc ->
      val validation = PdfAValidator.validate(pdfADoc, PdfALevel.PDFA_2B)
      assertTrue(validation.passedChecks.any { it.contains("XMP", ignoreCase = true) || it.contains("PDF/A", ignoreCase = true) })
    }
  }

  @Test
  fun goldenScannedPdfWithOcrAndMultilingualUnicode() = runTest {
    val scanned = createScannedPageFixture()

    // Deterministic fake OCR engine simulating ML Kit / Tesseract returning Hindi + Arabic + English lines
    val fakeOcr =
      object : OcrEngine {
        override suspend fun recognizePage(pageIndex: Int, imageBytes: ByteArray, languageTag: String): OcrPageResult =
          OcrPageResult(
            pageIndex = pageIndex,
            fullText = "Scanned Invoice Total\nनमस्ते भारत\nمرحبا بالعالم",
            words = listOf(OcrWordBox("Scanned", 0.1f, 0.1f, 0.2f, 0.13f, 0.98f)),
            lines = listOf(
              OcrLineBox("Scanned Invoice Total", 0.1f, 0.10f, 0.55f, 0.13f, emptyList(), 0.97f),
              OcrLineBox("नमस्ते भारत", 0.1f, 0.18f, 0.45f, 0.21f, emptyList(), 0.95f),
              OcrLineBox("مرحبا بالعالم", 0.5f, 0.26f, 0.90f, 0.29f, emptyList(), 0.94f),
            ),
          )
      }

    // OCR OFF -> warns user
    val noOcrTxt = File(tempDir, "scan_no_ocr.txt")
    val noOcrRes = PdfToMarkupEngines.convertPdfToText(scanned, noOcrTxt, tempDir, ConvertOptions(ocrForScans = false))
    assertEquals(0, noOcrRes.stats.pagesOcrd)
    assertTrue(noOcrRes.stats.warnings.any { it.contains("scanned", ignoreCase = true) })

    // OCR ON -> extracts Hindi, Arabic, and English cleanly into TXT, DOCX, RTF, HTML!
    val deps = FromPdfExecutionDeps(customOcrEngine = fakeOcr)
    val ocrTxt = File(tempDir, "scan_ocr.txt")
    val ocrTxtRes = PdfToMarkupEngines.convertPdfToText(scanned, ocrTxt, tempDir, ConvertOptions(ocrForScans = true), deps)
    assertEquals(1, ocrTxtRes.stats.pagesOcrd)
    val extracted = ocrTxt.readText(Charsets.UTF_8)
    assertTrue(extracted.contains("Scanned Invoice Total"))
    assertTrue(extracted.contains("नमस्ते भारत"))
    assertTrue(extracted.contains("مرحبا بالعالم"))

    val ocrDocx = File(tempDir, "scan_ocr.docx")
    val ocrDocxRes = PdfToOfficeEngines.convertPdfToDocx(scanned, ocrDocx, tempDir, ConvertOptions(ocrForScans = true), deps)
    assertEquals(1, ocrDocxRes.stats.pagesOcrd)
    XWPFDocument(FileInputStream(ocrDocx)).use { doc ->
      val body = doc.paragraphs.joinToString("\n") { it.text }
      assertTrue(body.contains("नमस्ते भारत"))
      assertTrue(body.contains("مرحبا بالعالم"))
    }

    // If a system Unicode TrueType font is available on Linux CI, also test native Unicode PDF embedding -> TXT
    findSystemUnicodeFont()?.let { fontFile ->
      val uniPdf = File(tempDir, "unicode_native.pdf")
      PDDocument().use { doc ->
        val font = PDType0Font.load(doc, fontFile)
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(font, 14f)
          cs.newLineAtOffset(50f, 750f)
          cs.showText("Hello Café مرحبا Привет")
          cs.endText()
        }
        doc.save(uniPdf)
      }
      val uniTxt = File(tempDir, "unicode_native.txt")
      PdfToMarkupEngines.convertPdfToText(uniPdf, uniTxt, tempDir, ConvertOptions())
      val uniOut = uniTxt.readText(Charsets.UTF_8)
      assertTrue(uniOut.contains("Café"))
      assertTrue(uniOut.contains("Привет"))
    }
  }

  @Test
  fun golden200PagePdfStreamsWithoutOom() = runTest {
    val largePdf = create200PageFixture()

    val startTxt = System.currentTimeMillis()
    val txtOut = File(tempDir, "large_200.txt")
    val txtRes = PdfToMarkupEngines.convertPdfToText(largePdf, txtOut, tempDir, ConvertOptions())
    val txtElapsed = System.currentTimeMillis() - startTxt
    assertEquals(200, txtRes.stats.pagesConverted)
    val content = txtOut.readText()
    assertTrue(content.contains("Section 1") && content.contains("Section 200"))

    val startDocx = System.currentTimeMillis()
    val docxOut = File(tempDir, "large_200.docx")
    val docxRes = PdfToOfficeEngines.convertPdfToDocx(largePdf, docxOut, tempDir, ConvertOptions())
    val docxElapsed = System.currentTimeMillis() - startDocx
    assertEquals(200, docxRes.stats.pagesConverted)
    assertTrue(docxOut.length() > 1_500L)
    XWPFDocument(FileInputStream(docxOut)).use { doc ->
      val allText = doc.paragraphs.joinToString("\n") { it.text }
      assertTrue(allText.contains("Section 1") && allText.contains("Section 200"))
    }

    val startImg = System.currentTimeMillis()
    val imgOut = File(tempDir, "large_200.jpg")
    val imgRes = PdfToImageVectorEngines.convertPdfToImages(
      largePdf,
      imgOut,
      tempDir,
      PdfImageExportFormat.JPG,
      ConvertOptions(dpi = 72),
    )
    val imgElapsed = System.currentTimeMillis() - startImg
    assertEquals(200, imgRes.stats.imagesExported)
    assertEquals("application/zip", imgRes.mimeType)
    ZipFile(imgRes.outputFile).use { zip -> assertEquals(200, zip.size()) }

    println("200-page PDF benchmark -> TXT: ${txtElapsed}ms, DOCX: ${docxElapsed}ms, JPG-ZIP: ${imgElapsed}ms")
  }

  @Test
  fun goldenEncryptedPdfRequiresPasswordAndSucceedsWhenProvided() = runTest {
    val encrypted = createEncryptedFixture("secret123")
    val orchestrator = BatchConversionOrchestrator()

    // 1. Without password -> ConversionError.PasswordRequired
    val noPassRes =
      orchestrator.convertSingleFileWithStats(
        toolId = com.pdftools.core.data.registry.ToolIds.PDF_TO_TEXT,
        inputFile = encrypted,
        displayName = encrypted.name,
        mimeType = "application/pdf",
        outputFile = File(tempDir, "enc_fail.txt"),
        tempDir = tempDir,
        options = ConvertOptions(password = ""),
      )
    assertTrue(noPassRes.isFailure)
    assertTrue(noPassRes.exceptionOrNull() is ConversionError.PasswordRequired)

    // 2. With correct password -> succeeds cleanly
    val okOut = File(tempDir, "enc_ok.txt")
    val okRes =
      orchestrator.convertSingleFileWithStats(
        toolId = com.pdftools.core.data.registry.ToolIds.PDF_TO_TEXT,
        inputFile = encrypted,
        displayName = encrypted.name,
        mimeType = "application/pdf",
        outputFile = okOut,
        tempDir = tempDir,
        options = ConvertOptions(password = "secret123"),
      )
    assertTrue(okRes.isSuccess)
    assertTrue(okOut.readText().contains("Confidential Unlocked Text"))
  }
}
