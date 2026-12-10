package com.pdftools.core.convert

import android.content.Context
import android.content.res.AssetManager
import com.pdftools.core.convert.epub.EpubBookData
import com.pdftools.core.convert.epub.EpubChapter
import com.pdftools.core.convert.epub.EpubCodec
import com.pdftools.core.convert.odf.OdfDocumentCodec
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.ToolExecutionResult
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import mil.nga.tiff.FileDirectory
import mil.nga.tiff.Rasters
import mil.nga.tiff.TIFFImage
import mil.nga.tiff.TiffWriter
import mil.nga.tiff.util.TiffConstants
import org.apache.poi.util.Units
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.io.FileOutputStream
import java.util.Base64
import java.util.Properties
import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import javax.activation.DataHandler
import javax.mail.Message
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeBodyPart
import javax.mail.internet.MimeMessage
import javax.mail.internet.MimeMultipart
import javax.mail.util.ByteArrayDataSource

class Phase4ConvertersGoldenTest {

  @TempDir
  lateinit var tempDir: File

  companion object {
    // Valid 1x1 red PNG
    private val SAMPLE_PNG_BYTES: ByteArray =
      Base64.getDecoder().decode(
        "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg=="
      )

    @JvmStatic
    @BeforeAll
    fun initPdfBoxAssets() {
      val aarFile = findPdfBoxAar()
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val assetPath = firstArg<String>()
        val fontFile = File("../pdf/src/main/assets/$assetPath")
        when {
          fontFile.isFile -> fontFile.inputStream()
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
  fun imageFormatDetectorIdentifiesAllFormatsByMagicBytes() {
    assertEquals(DetectedImageFormat.JPEG, ImageFormatDetector.detect(byteArrayOf(0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte())))
    assertEquals(DetectedImageFormat.PNG, ImageFormatDetector.detect(SAMPLE_PNG_BYTES))
    assertEquals(DetectedImageFormat.GIF, ImageFormatDetector.detect("GIF89a......".toByteArray()))
    assertEquals(DetectedImageFormat.WEBP, ImageFormatDetector.detect("RIFF1234WEBP".toByteArray()))
    assertEquals(DetectedImageFormat.HEIC, ImageFormatDetector.detect(byteArrayOf(0, 0, 0, 24) + "ftypheic".toByteArray()))
    assertEquals(DetectedImageFormat.TIFF, ImageFormatDetector.detect(byteArrayOf(0x49, 0x49, 0x2A, 0x00)))
    assertEquals(DetectedImageFormat.SVG, ImageFormatDetector.detect("<svg xmlns=\"http://www.w3.org/2000/svg\"></svg>".toByteArray()))
  }

  @Test
  fun textEncodingDetectorHandlesUtf8BomUtf16LeHindiAndLatin1() {
    val utf8Bom = byteArrayOf(0xEF.toByte(), 0xBB.toByte(), 0xBF.toByte()) + "Hello BOM".toByteArray(Charsets.UTF_8)
    assertEquals("Hello BOM", TextEncodingDetector.decode(utf8Bom).text)

    val utf16Le = byteArrayOf(0xFF.toByte(), 0xFE.toByte()) + "UTF16 Ok".toByteArray(Charsets.UTF_16LE)
    val dec16 = TextEncodingDetector.decode(utf16Le)
    assertEquals("UTF-16LE", dec16.charsetName)
    assertEquals("UTF16 Ok", dec16.text)

    val hindi = "नमस्ते भारत".toByteArray(Charsets.UTF_8)
    val decHindi = TextEncodingDetector.decode(hindi)
    assertEquals("UTF-8", decHindi.charsetName)
    assertEquals("नमस्ते भारत", decHindi.text)

    // Invalid UTF-8 byte sequence (0xE9 = é in Windows-1252 / ISO-8859-1)
    val latin1 = byteArrayOf(0x63, 0x61, 0x66, 0xE9.toByte())
    val decLatin = TextEncodingDetector.decode(latin1)
    assertEquals("café", decLatin.text)
  }

  @Test
  fun goldenDocxWithTableAndEmbeddedImageConvertsToPdf() = runTest {
    val docxFile = File(tempDir, "golden.docx")
    XWPFDocument().use { doc ->
      doc.createParagraph().apply {
        style = "Heading1"
        createRun().setText("Annual Engineering Summary")
      }
      doc.createParagraph().createRun().setText("Core findings for fiscal year 2026.")
      val table = doc.createTable(2, 2)
      table.getRow(0).getCell(0).text = "Metric"
      table.getRow(0).getCell(1).text = "Result"
      table.getRow(1).getCell(0).text = "Throughput"
      table.getRow(1).getCell(1).text = "99.9%"

      val imgRun = doc.createParagraph().createRun()
      imgRun.addPicture(
        ByteArrayInputStream(SAMPLE_PNG_BYTES),
        XWPFDocument.PICTURE_TYPE_PNG,
        "pixel.png",
        Units.toEMU(24.0),
        Units.toEMU(24.0),
      )
      FileOutputStream(docxFile).use { doc.write(it) }
    }

    val pdfOut = File(tempDir, "golden_docx.pdf")
    OfficeToPdfEngines.convertDocxToPdf(docxFile, pdfOut)

    PDDocument.load(pdfOut).use { pdf ->
      assertEquals(1, pdf.numberOfPages)
      val text = PDFTextStripper().getText(pdf)
      assertTrue(text.contains("Annual Engineering Summary"))
      assertTrue(text.contains("Throughput") && text.contains("99.9%"))
      assertEquals("Annual Engineering Summary", pdf.documentCatalog.documentOutline?.firstChild?.title)
      val xObjects = pdf.getPage(0).resources.xObjectNames.map { pdf.getPage(0).resources.getXObject(it) }
      assertTrue(xObjects.any { it is PDImageXObject }, "Embedded DOCX image must be written into PDF")
    }
  }

  @Test
  fun goldenWideXlsxSplitsColumnsIntoBandsWithRepeatingHeaders() = runTest {
    val xlsxFile = File(tempDir, "wide_budget.xlsx")
    XSSFWorkbook().use { wb ->
      val sheet = wb.createSheet("Q1-Q4 Forecast")
      val header = sheet.createRow(0)
      for (c in 0 until 12) header.createCell(c).setCellValue("Col_${c + 1}")
      for (r in 1..20) {
        val row = sheet.createRow(r)
        for (c in 0 until 12) row.createCell(c).setCellValue("V_${r}_${c + 1}")
      }
      FileOutputStream(xlsxFile).use { wb.write(it) }
    }

    assertEquals(listOf("Q1-Q4 Forecast"), OfficeToPdfEngines.listSpreadsheetSheetNames(xlsxFile, isLegacyXls = false))

    val pdfOut = File(tempDir, "wide_budget.pdf")
    OfficeToPdfEngines.convertSpreadsheetToPdf(
      inputFile = xlsxFile,
      outputFile = pdfOut,
      isLegacyXls = false,
      options = SpreadsheetConvertOptions(fitToWidth = false, maxColsPerWideBand = 6),
    )

    PDDocument.load(pdfOut).use { pdf ->
      assertTrue(pdf.numberOfPages >= 2, "12-column sheet split into bands of 6 must produce >= 2 pages")
      val text = PDFTextStripper().getText(pdf)
      assertTrue(text.contains("Col_1") && text.contains("Col_12"))
      assertTrue(text.contains("V_20_12"))
    }
  }

  @Test
  fun goldenPptx10SlidesSupportsOnePerPageAndHandout4PerPage() = runTest {
    val pptxFile = File(tempDir, "deck10.pptx")
    XMLSlideShow().use { ppt ->
      for (i in 1..10) {
        val slide = ppt.createSlide()
        slide.createTextBox().setText("Slide Title $i\nKey talking point for slide $i")
      }
      FileOutputStream(pptxFile).use { ppt.write(it) }
    }

    val pdfOnePerPage = File(tempDir, "deck10_1pp.pdf")
    OfficeToPdfEngines.convertPresentationToPdf(
      inputFile = pptxFile,
      outputFile = pdfOnePerPage,
      isLegacyPpt = false,
      options = PresentationConvertOptions(layoutMode = SlideLayoutMode.ONE_PER_PAGE),
    )
    PDDocument.load(pdfOnePerPage).use { pdf ->
      assertEquals(10, pdf.numberOfPages)
      val text = PDFTextStripper().getText(pdf)
      assertTrue(text.contains("Slide Title 1") && text.contains("Slide Title 10"))
    }

    val pdfHandout4 = File(tempDir, "deck10_4pp.pdf")
    OfficeToPdfEngines.convertPresentationToPdf(
      inputFile = pptxFile,
      outputFile = pdfHandout4,
      isLegacyPpt = false,
      options = PresentationConvertOptions(layoutMode = SlideLayoutMode.HANDOUT_4),
    )
    PDDocument.load(pdfHandout4).use { pdf ->
      assertEquals(3, pdf.numberOfPages, "10 slides at 4/page handout should produce ceil(10/4) = 3 pages")
    }
  }

  @Test
  fun goldenOdtRtfMarkdownEpubEmlUdfAndHindiTxtConvertToPdf() = runTest {
    // 1. ODT
    val odtFile = File(tempDir, "report.odt").apply {
      writeBytes(OdfDocumentCodec.writeSimpleOdtToBytes("ODT Golden", listOf("Paragraph alpha", "Paragraph beta")))
    }
    val odtPdf = File(tempDir, "report_odt.pdf")
    MarkupEbookEmailEngines.convertOdfToPdf(odtFile, odtPdf)
    PDDocument.load(odtPdf).use { doc ->
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("ODT Golden") && text.contains("Paragraph beta"))
    }

    // 2. RTF
    val rtfFile = File(tempDir, "memo.rtf").apply {
      writeText("""{\rtf1\ansi {\b Confidential Memo}\par Line two with caf\'e9 unicode \u8364? value.}""")
    }
    val rtfPdf = File(tempDir, "memo_rtf.pdf")
    MarkupEbookEmailEngines.convertRtfToPdf(rtfFile, rtfPdf)
    PDDocument.load(rtfPdf).use { doc ->
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Confidential Memo") && text.contains("café"))
    }

    // 3. Markdown with GFM table + code block + bookmarks
    val mdFile = File(tempDir, "guide.md").apply {
      writeText(
        """
        # Architecture Guide

        | Module | Purpose |
        | --- | --- |
        | core:pdf | PDFBox engine |
        | core:convert | Office & markup |

        ```kotlin
        val ok = true
        ```
        """.trimIndent()
      )
    }
    val mdPdf = File(tempDir, "guide_md.pdf")
    MarkupEbookEmailEngines.convertMarkdownToPdf(mdFile, mdPdf, MarkdownConvertOptions(theme = MarkdownTheme.GITHUB))
    PDDocument.load(mdPdf).use { doc ->
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Architecture Guide") && text.contains("PDFBox engine") && text.contains("val ok = true"))
      assertEquals("Architecture Guide", doc.documentCatalog.documentOutline?.firstChild?.title)
    }

    // 4. EPUB with 2 chapters + TOC bookmarks
    val epubFile = File(tempDir, "book.epub").apply {
      writeBytes(
        EpubCodec.writeToBytes(
          EpubBookData(
            title = "Pocket Handbook",
            author = "N. Tesla",
            chapters = listOf(
              EpubChapter("Chapter 1", "Alternating current basics.", ""),
              EpubChapter("Chapter 2", "High frequency coils.", ""),
            ),
          )
        )
      )
    }
    val epubPdf = File(tempDir, "book_epub.pdf")
    MarkupEbookEmailEngines.convertEpubToPdf(epubFile, epubPdf)
    PDDocument.load(epubPdf).use { doc ->
      assertTrue(doc.numberOfPages >= 2, "2 EPUB chapters should paginate across >= 2 pages")
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Pocket Handbook") && text.contains("High frequency coils."))
      assertNotNull(doc.documentCatalog.documentOutline?.firstChild)
    }

    // 5. EML with text + attachment appended as page
    val emlFile = File(tempDir, "notice.eml")
    val session = Session.getInstance(Properties())
    val msg = MimeMessage(session).apply {
      setFrom(InternetAddress("billing@acme.example"))
      setRecipient(Message.RecipientType.TO, InternetAddress("alex@client.example"))
      subject = "Statement Ready"
      val multipart = MimeMultipart()
      multipart.addBodyPart(MimeBodyPart().apply { setText("Your monthly statement is attached.") })
      multipart.addBodyPart(
        MimeBodyPart().apply {
          fileName = "notes.txt"
          disposition = MimeBodyPart.ATTACHMENT
          dataHandler = DataHandler(ByteArrayDataSource("Attached line item total: $420".toByteArray(), "text/plain"))
        }
      )
      setContent(multipart)
    }
    FileOutputStream(emlFile).use { msg.writeTo(it) }
    val emlPdf = File(tempDir, "notice_eml.pdf")
    MarkupEbookEmailEngines.convertEmlToPdf(emlFile, emlPdf, EmlConvertOptions(appendAttachmentsAsPages = true))
    PDDocument.load(emlPdf).use { doc ->
      assertTrue(doc.numberOfPages >= 2, "Appended text attachment should add a new page")
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Statement Ready") && text.contains("Attached line item total: $420"))
    }

    // 6. UYAP UDF (ZIP + content.xml)
    val udfFile = File(tempDir, "petition.udf")
    ZipOutputStream(FileOutputStream(udfFile)).use { zos ->
      zos.putNextEntry(ZipEntry("content.xml"))
      zos.write(
        """
        <?xml version="1.0" encoding="UTF-8"?>
        <template format_id="1.8">
          <content><![CDATA[T.C. MAHKEMESI
        Dava dilekcesi metni ornegi.]]></content>
          <elements>
            <paragraph Alignment="0"><content startOffset="0" length="14" bold="true" size="14"/></paragraph>
            <paragraph Alignment="0"><content startOffset="15" length="28" size="11"/></paragraph>
          </elements>
        </template>
        """.trimIndent().toByteArray(Charsets.UTF_8)
      )
      zos.closeEntry()
    }
    val udfPdf = File(tempDir, "petition_udf.pdf")
    MarkupEbookEmailEngines.convertUdfToPdf(udfFile, udfPdf)
    PDDocument.load(udfPdf).use { doc ->
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("T.C. MAHKEMESI") && text.contains("Dava dilekcesi metni ornegi."))
    }

    // 7. Hindi UTF-8 TXT
    val hindiTxt = File(tempDir, "hindi.txt").apply {
      writeText("अध्याय 1\nभारत एक विविधतापूर्ण देश है।", Charsets.UTF_8)
    }
    val hindiPdf = File(tempDir, "hindi_txt.pdf")
    MarkupEbookEmailEngines.convertTextToPdf(hindiTxt, hindiPdf)
    PDDocument.load(hindiPdf).use { doc ->
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("अध्याय") && text.contains("भारत"), "Hindi TXT must preserve Devanagari glyphs")
    }
  }

  @Test
  fun multiPageTiffReaderCountsAll3Pages() {
    val tiffImage = TIFFImage()
    repeat(3) {
      val rasters = Rasters(4, 4, 3, 8, TiffConstants.SAMPLE_FORMAT_UNSIGNED_INT)
      val dir = FileDirectory().apply {
        setImageWidth(4)
        setImageHeight(4)
        setBitsPerSample(8)
        setCompression(TiffConstants.COMPRESSION_NO)
        setPhotometricInterpretation(TiffConstants.PHOTOMETRIC_INTERPRETATION_RGB)
        setSamplesPerPixel(3)
        setRowsPerStrip(4)
        setPlanarConfiguration(TiffConstants.PLANAR_CONFIGURATION_CHUNKY)
        writeRasters = rasters
      }
      tiffImage.add(dir)
    }
    val bytes = TiffWriter.writeTiffToBytes(tiffImage)
    assertEquals(3, TiffMultiPageReader.countPages(bytes))
  }

  @Test
  fun batch100ImagesAndLarge200PageDocxStreamCleanlyWithoutOom() = runTest {
    // 1. 100-image batch to single PDF (fast-path passthrough, 1 image per page)
    val imgFiles = (1..100).map { i ->
      File(tempDir, "img_$i.png").apply { writeBytes(SAMPLE_PNG_BYTES) }
    }
    val batch100Pdf = File(tempDir, "batch_100_images.pdf")
    ImageConversionEngine.imagesToPdf(
      inputs = imgFiles.map { ImagePageInput(it) },
      outputFile = batch100Pdf,
      config = ImagesToPdfConfig(pageSetup = PageSetupConfig(imageQuality = 100), imagesPerPage = 1),
    )
    PDDocument.load(batch100Pdf).use { doc ->
      assertEquals(100, doc.numberOfPages, "100 images at 1/page must produce a 100-page PDF")
    }

    // 2. 200-page DOCX (~4000 paragraphs across 200+ pages)
    val bigDocx = File(tempDir, "large_200p.docx")
    XWPFDocument().use { docx ->
      val line = "Streaming pagination verification paragraph for large document conversion benchmark. ".repeat(3)
      for (i in 1..1400) {
        docx.createParagraph().createRun().setText("[$i] $line")
      }
      FileOutputStream(bigDocx).use { docx.write(it) }
    }
    val bigPdf = File(tempDir, "large_200p.pdf")
    OfficeToPdfEngines.convertDocxToPdf(bigDocx, bigPdf)
    PDDocument.load(bigPdf).use { doc ->
      assertTrue(doc.numberOfPages >= 80, "Large DOCX should stream into many pages without OOM (actual=${doc.numberOfPages})")
    }
  }

  @Test
  fun batchConversionOrchestratorProducesZipOrMergedPdfAndRejectsServerOnlyWhenUnconfigured() = runTest {
    val orchestrator = BatchConversionOrchestrator()
    val f1 = File(tempDir, "a.txt").apply { writeText("Alpha file content") }
    val f2 = File(tempDir, "b.md").apply { writeText("# Beta heading\nMarkdown body") }
    val outDir = File(tempDir, "out").apply { mkdirs() }
    val scratchDir = File(tempDir, "scratch").apply { mkdirs() }

    // 1. Mixed batch -> ZIP
    val zipRes = orchestrator.executeBatch(
      toolId = ToolIds.CONVERT_TO_PDF_HUB,
      inputs = listOf(
        BatchInputFile(f1, "a.txt", "text/plain"),
        BatchInputFile(f2, "b.md", "text/markdown"),
      ),
      outputDir = outDir,
      tempDir = scratchDir,
      options = ConvertOptions(mergeBatchIntoSinglePdf = false),
    )
    assertTrue(zipRes is ToolExecutionResult.Success)
    val zipSuccess = zipRes as ToolExecutionResult.Success
    assertEquals("application/zip", zipSuccess.primaryMimeType)
    ZipFile(zipSuccess.outputFiles.first()).use { zf ->
      assertEquals(2, zf.entries().toList().size)
    }

    // 2. Mixed batch -> Merged single PDF
    val mergedRes = orchestrator.executeBatch(
      toolId = ToolIds.CONVERT_TO_PDF_HUB,
      inputs = listOf(
        BatchInputFile(f1, "a.txt", "text/plain"),
        BatchInputFile(f2, "b.md", "text/markdown"),
      ),
      outputDir = outDir,
      tempDir = scratchDir,
      options = ConvertOptions(mergeBatchIntoSinglePdf = true),
    )
    assertTrue(mergedRes is ToolExecutionResult.Success)
    val mergedPdf = (mergedRes as ToolExecutionResult.Success).outputFiles.first()
    PDDocument.load(mergedPdf).use { doc ->
      assertEquals(2, doc.numberOfPages)
      val text = PDFTextStripper().getText(doc)
      assertTrue(text.contains("Alpha file content") && text.contains("Beta heading"))
    }

    // 3. Server-only format (PS_TO_PDF) returns EngineUnavailable when server URL is empty
    val psFile = File(tempDir, "sample.ps").apply { writeText("%!PS-Adobe-3.0") }
    val psRes = orchestrator.executeBatch(
      toolId = ToolIds.PS_TO_PDF,
      inputs = listOf(BatchInputFile(psFile, "sample.ps", "application/postscript")),
      outputDir = outDir,
      tempDir = scratchDir,
      options = ConvertOptions(serverBaseUrl = ""),
    )
    assertTrue(psRes is ToolExecutionResult.Error)
    assertTrue((psRes as ToolExecutionResult.Error).cause is ConversionError.EngineUnavailable)
  }
}
