package com.pdftools.core.convert

import android.content.Context
import android.content.res.AssetManager
import android.net.Uri
import android.util.Xml
import com.caverock.androidsvg.SVG
import com.pdftools.core.convert.epub.EpubBookData
import com.pdftools.core.convert.epub.EpubChapter
import com.pdftools.core.convert.epub.EpubCodec
import com.pdftools.core.convert.odf.OdfDocumentCodec
import com.pdftools.core.convert.table.PdfTableDetector
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.preferences.UserPreferences
import com.pdftools.core.data.registry.ToolIds
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import io.mockk.every
import io.mockk.mockk
import io.mockk.mockkStatic
import io.mockk.unmockkStatic
import org.kxml2.io.KXmlParser
import kotlinx.coroutines.test.runTest
import mil.nga.tiff.FileDirectory
import mil.nga.tiff.Rasters
import mil.nga.tiff.TIFFImage
import mil.nga.tiff.TiffReader
import mil.nga.tiff.TiffWriter
import mil.nga.tiff.util.TiffConstants
import org.apache.poi.hssf.usermodel.HSSFWorkbook
import org.apache.poi.xslf.usermodel.XMLSlideShow
import org.apache.poi.xssf.usermodel.XSSFWorkbook
import org.apache.poi.xwpf.usermodel.XWPFDocument
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.Properties
import java.util.zip.ZipFile
import javax.mail.Message
import javax.mail.Session
import javax.mail.internet.InternetAddress
import javax.mail.internet.MimeMessage

class ConvertLibrariesSmokeTest {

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

  @Test
  fun poiXwpfCreateAndReadDocx() {
    val out = ByteArrayOutputStream()
    XWPFDocument().use { doc ->
      doc.createParagraph().createRun().setText("Apache POI XWPF Smoke Test")
      doc.write(out)
    }

    XWPFDocument(ByteArrayInputStream(out.toByteArray())).use { readBack ->
      assertEquals("Apache POI XWPF Smoke Test", readBack.paragraphs.first().text)
    }
  }

  @Test
  fun poiXssfCreateAndReadXlsx() {
    val out = ByteArrayOutputStream()
    XSSFWorkbook().use { wb ->
      val sheet = wb.createSheet("Budget")
      val row = sheet.createRow(0)
      row.createCell(0).setCellValue("Item")
      row.createCell(1).setCellValue(123.45)
      wb.write(out)
    }

    XSSFWorkbook(ByteArrayInputStream(out.toByteArray())).use { readBack ->
      val sheet = readBack.getSheet("Budget")
      assertEquals("Item", sheet.getRow(0).getCell(0).stringCellValue)
      assertEquals(123.45, sheet.getRow(0).getCell(1).numericCellValue, 0.001)
    }
  }

  @Test
  fun poiHssfCreateAndReadXls() {
    val out = ByteArrayOutputStream()
    HSSFWorkbook().use { wb ->
      wb.createSheet("Legacy").createRow(0).createCell(0).setCellValue("XLS OK")
      wb.write(out)
    }

    HSSFWorkbook(ByteArrayInputStream(out.toByteArray())).use { readBack ->
      assertEquals("XLS OK", readBack.getSheet("Legacy").getRow(0).getCell(0).stringCellValue)
    }
  }

  @Test
  fun poiXslfCreateAndReadPptx() {
    val out = ByteArrayOutputStream()
    XMLSlideShow().use { ppt ->
      val slide = ppt.createSlide()
      slide.createTextBox().setText("Apache POI XSLF Slide")
      ppt.write(out)
    }

    XMLSlideShow(ByteArrayInputStream(out.toByteArray())).use { readBack ->
      assertEquals(1, readBack.slides.size)
      val shapeText = readBack.slides.first().shapes.first().toString()
      assertTrue(shapeText.isNotBlank())
    }
  }

  @Test
  fun odfCustomCodecCreateAndReadOdt() {
    val bytes = OdfDocumentCodec.writeSimpleOdtToBytes(
      title = "Quarterly Report",
      paragraphs = listOf("First paragraph", "Second paragraph"),
    )
    val parsed = OdfDocumentCodec.read(ByteArrayInputStream(bytes))
    assertEquals("Quarterly Report", parsed.title)
    assertEquals(listOf("First paragraph", "Second paragraph"), parsed.paragraphs)
  }

  @Test
  fun epubCustomCodecCreateAndReadEpub3() {
    val book = EpubBookData(
      title = "PDF Tools Guide",
      author = "Engineering",
      chapters = listOf(
        EpubChapter(title = "Intro", plainText = "Welcome to PDF Tools.", xhtmlContent = ""),
      ),
    )
    val bytes = EpubCodec.writeToBytes(book)
    val parsed = EpubCodec.read(ByteArrayInputStream(bytes))
    assertEquals("PDF Tools Guide", parsed.title)
    assertEquals("Engineering", parsed.author)
    assertEquals(1, parsed.chapters.size)
    assertTrue(parsed.chapters.first().plainText.contains("Welcome to PDF Tools."))
  }

  @Test
  fun androidJavaMailCreateAndReadEml() {
    val session = Session.getInstance(Properties())
    val msg = MimeMessage(session).apply {
      setFrom(InternetAddress("sender@example.com"))
      setRecipient(Message.RecipientType.TO, InternetAddress("receiver@example.com"))
      subject = "Invoice #42"
      setText("Please see attached PDF.")
    }
    val out = ByteArrayOutputStream()
    msg.writeTo(out)

    val parsed = MimeMessage(session, ByteArrayInputStream(out.toByteArray()))
    assertEquals("Invoice #42", parsed.subject)
    assertTrue(parsed.content.toString().contains("Please see attached PDF."))
  }

  @Test
  fun commonmarkAndJsoupParseRoundTrip() {
    val extensions = listOf(TablesExtension.create())
    val parser = Parser.builder().extensions(extensions).build()
    val renderer = HtmlRenderer.builder().extensions(extensions).build()
    val html = renderer.render(parser.parse("# Report\n\n| ColA | ColB |\n|---|---|\n| 1 | 2 |"))
    val doc = Jsoup.parse(html)
    assertEquals("Report", doc.selectFirst("h1")?.text())
    assertEquals("2", doc.select("td").last()?.text())
  }

  @Test
  fun ngaTiffCreateAndReadBack() {
    val rasters = Rasters(4, 4, 3, 8, TiffConstants.SAMPLE_FORMAT_UNSIGNED_INT)
    for (y in 0 until 4) {
      for (x in 0 until 4) {
        rasters.setPixelSample(0, x, y, 255)
        rasters.setPixelSample(1, x, y, 64)
        rasters.setPixelSample(2, x, y, 32)
      }
    }
    val directory = FileDirectory().apply {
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
    val tiffImage = TIFFImage(directory)
    val bytes = TiffWriter.writeTiffToBytes(tiffImage)
    val readBack = TiffReader.readTiff(bytes)
    assertEquals(4, readBack.fileDirectory.imageWidth.toInt())
    assertEquals(4, readBack.fileDirectory.imageHeight.toInt())
  }

  @Test
  fun androidSvgParseSimpleVector() {
    mockkStatic(Xml::class)
    try {
      every { Xml.newPullParser() } answers {
        object : KXmlParser() {
          override fun setFeature(name: String, state: Boolean) {
            if (name == FEATURE_PROCESS_DOCDECL && !state) return
            super.setFeature(name, state)
          }
        }
      }
      val svgXml = """<svg xmlns="http://www.w3.org/2000/svg" width="100" height="50"><rect width="100" height="50" fill="#ff0000"/></svg>"""
      val svg = SVG.getFromString(svgXml)
      assertNotNull(svg)
      assertEquals(100f, svg.documentWidth)
      assertEquals(50f, svg.documentHeight)
    } finally {
      unmockkStatic(Xml::class)
    }
  }

  @Test
  fun pdfTableDetectorFindsRowsAndColumns() {
    val doc = PDDocument()
    try {
      val page = PDPage()
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        cs.setFont(PDType1Font.HELVETICA, 12f)
        fun draw(x: Float, y: Float, text: String) {
          cs.beginText()
          cs.newLineAtOffset(x, y)
          cs.showText(text)
          cs.endText()
        }
        draw(50f, 700f, "Name")
        draw(200f, 700f, "Qty")
        draw(320f, 700f, "Price")
        draw(50f, 680f, "Paper")
        draw(200f, 680f, "10")
        draw(320f, 680f, "25.00")
      }
      val tables = PdfTableDetector.detectTables(doc)
      assertEquals(1, tables.size)
      assertEquals(2, tables.first().rows.size)
      assertEquals(listOf("Name", "Qty", "Price"), tables.first().rows[0])
      assertEquals(listOf("Paper", "10", "25.00"), tables.first().rows[1])
    } finally {
      doc.close()
    }
  }

  @Test
  fun converterRegistryCoversAll59ConvertersAndEngineChecks() = runTest {
    val registry = ConverterRegistry()
    assertEquals(59, registry.getAllConverters().size)

    val dummyUri = mockk<Uri>(relaxed = true)

    // Phase 4 ON_DEVICE converters resolve with ON_DEVICE engine
    val docxResult = registry.resolveForExecution(ToolIds.DOCX_TO_PDF, UserPreferences())
    assertTrue(docxResult.isSuccess)
    assertEquals(ConverterEngine.ON_DEVICE, docxResult.getOrThrow().engine)

    val udfResult = registry.resolveForExecution(ToolIds.UDF_TO_PDF, UserPreferences())
    assertTrue(udfResult.isSuccess)
    assertEquals(ConverterEngine.ON_DEVICE, udfResult.getOrThrow().engine)

    // Phase 5 real ON_DEVICE converter resolves and is no longer a StubConverter
    val pdfToDocxResult = registry.resolveForExecution(ToolIds.PDF_TO_DOCX, UserPreferences())
    assertTrue(pdfToDocxResult.isSuccess)
    assertEquals(ConverterEngine.ON_DEVICE, pdfToDocxResult.getOrThrow().engine)
    assertTrue(pdfToDocxResult.getOrThrow() !is StubConverter)
    val convertRes = pdfToDocxResult.getOrThrow().convert(dummyUri)
    assertTrue(convertRes.isFailure)
    assertTrue(convertRes.exceptionOrNull() !is ConversionError.NotYetImplemented)

    // SERVER converter fails with EngineUnavailable when server URL is empty
    val psBlocked = registry.resolveForExecution(ToolIds.PS_TO_PDF, UserPreferences(serverBaseUrl = ""))
    assertTrue(psBlocked.exceptionOrNull() is ConversionError.EngineUnavailable)

    // SERVER converter resolves once server URL is configured
    val psAllowed = registry.resolveForExecution(
      ToolIds.PS_TO_PDF,
      UserPreferences(serverBaseUrl = "https://pdf.local:8080"),
    )
    assertTrue(psAllowed.isSuccess)
    assertEquals(ConverterEngine.SERVER, psAllowed.getOrThrow().engine)
  }
}
