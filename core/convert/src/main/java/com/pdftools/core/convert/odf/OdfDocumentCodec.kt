package com.pdftools.core.convert.odf

import org.w3c.dom.Element
import org.w3c.dom.Node
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream
import javax.xml.parsers.DocumentBuilderFactory

data class OdfParsedDocument(
  val mimeType: String,
  val title: String?,
  val paragraphs: List<String>,
  val tables: List<List<List<String>>>,
  val slideTexts: List<List<String>>,
)

data class OdfRichParagraph(
  val text: String,
  val headingLevel: Int = 0, // 0 = paragraph, 1..3 = heading
  val isBold: Boolean = false,
  val isItalic: Boolean = false,
  val isCode: Boolean = false,
  val isRtl: Boolean = false,
)

data class OdfRichCell(
  val row: Int,
  val col: Int,
  val text: String,
  val numericValue: Double? = null,
  val rowSpan: Int = 1,
  val colSpan: Int = 1,
)

data class OdfRichTable(
  val name: String,
  val rowCount: Int,
  val colCount: Int,
  val cells: List<OdfRichCell>,
)

data class OdfEmbeddedPicture(
  val href: String, // e.g. "Pictures/img_1.png"
  val mimeType: String,
  val bytes: ByteArray,
  val widthCm: Double,
  val heightCm: Double,
)

data class OdfSlideFrame(
  val xCm: Double,
  val yCm: Double,
  val widthCm: Double,
  val heightCm: Double,
  val text: String? = null,
  val picture: OdfEmbeddedPicture? = null,
)

data class OdfSlidePage(
  val name: String,
  val frames: List<OdfSlideFrame>,
)

/**
 * Lightweight, zero-bloat Android-native OpenDocument (ODT, ODS, ODP, ODG) reader & writer.
 * Writes spec-compliant ODF 1.2 ZIP packages (`mimetype` STORED first, `META-INF/manifest.xml`,
 * `meta.xml`, `styles.xml`, `content.xml`, and embedded `Pictures/` assets) that open cleanly in LibreOffice.
 */
object OdfDocumentCodec {

  fun read(input: InputStream): OdfParsedDocument {
    var mimeType = "application/vnd.oasis.opendocument.text"
    var contentXml: ByteArray? = null
    var metaXml: ByteArray? = null

    ZipInputStream(input).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        when (entry.name) {
          "mimetype" -> mimeType = zis.readBytes().toString(Charsets.UTF_8).trim()
          "content.xml" -> contentXml = zis.readBytes()
          "meta.xml" -> metaXml = zis.readBytes()
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    val factory = DocumentBuilderFactory.newInstance().apply {
      isNamespaceAware = true
    }
    val builder = factory.newDocumentBuilder()

    val title = metaXml?.let { bytes ->
      val doc = builder.parse(ByteArrayInputStream(bytes))
      val nodes = doc.getElementsByTagNameNS("*", "title")
      if (nodes.length > 0) nodes.item(0).textContent?.trim() else null
    }

    val paragraphs = mutableListOf<String>()
    val tables = mutableListOf<List<List<String>>>()
    val slides = mutableListOf<List<String>>()

    contentXml?.let { bytes ->
      val doc = builder.parse(ByteArrayInputStream(bytes))

      val hNodes = doc.getElementsByTagNameNS("*", "h")
      for (i in 0 until hNodes.length) {
        val text = hNodes.item(i).textContent?.trim().orEmpty()
        if (text.isNotEmpty()) paragraphs.add(text)
      }
      val pNodes = doc.getElementsByTagNameNS("*", "p")
      for (i in 0 until pNodes.length) {
        val text = pNodes.item(i).textContent?.trim().orEmpty()
        if (text.isNotEmpty()) paragraphs.add(text)
      }

      val tableNodes = doc.getElementsByTagNameNS("*", "table")
      for (t in 0 until tableNodes.length) {
        val tableEl = tableNodes.item(t) as? Element ?: continue
        val rows = mutableListOf<List<String>>()
        val rowNodes = tableEl.getElementsByTagNameNS("*", "table-row")
        for (r in 0 until rowNodes.length) {
          val rowEl = rowNodes.item(r) as? Element ?: continue
          val cells = mutableListOf<String>()
          val childNodes = rowEl.childNodes
          for (c in 0 until childNodes.length) {
            val cell = childNodes.item(c)
            if (cell.nodeType == Node.ELEMENT_NODE && cell.localName == "table-cell") {
              cells.add(cell.textContent?.trim().orEmpty())
            }
          }
          if (cells.any { it.isNotEmpty() }) rows.add(cells)
        }
        if (rows.isNotEmpty()) tables.add(rows)
      }

      val pageNodes = doc.getElementsByTagNameNS("*", "page")
      for (p in 0 until pageNodes.length) {
        val pageEl = pageNodes.item(p) as? Element ?: continue
        val pageLines = mutableListOf<String>()
        val pageParagraphs = pageEl.getElementsByTagNameNS("*", "p")
        for (i in 0 until pageParagraphs.length) {
          val line = pageParagraphs.item(i).textContent?.trim().orEmpty()
          if (line.isNotEmpty()) pageLines.add(line)
        }
        slides.add(pageLines)
      }
    }

    return OdfParsedDocument(
      mimeType = mimeType,
      title = title,
      paragraphs = paragraphs,
      tables = tables,
      slideTexts = slides,
    )
  }

  /**
   * Writes a full OpenDocument Text (`.odt`) archive with headings, styled paragraphs, tables, and embedded images.
   */
  fun writeRichOdt(
    title: String,
    author: String,
    paragraphs: List<OdfRichParagraph>,
    tables: List<OdfRichTable>,
    pictures: List<OdfEmbeddedPicture>,
    output: OutputStream,
  ) {
    val mime = "application/vnd.oasis.opendocument.text"
    ZipOutputStream(output).use { zos ->
      writeStoredMimetype(zos, mime)
      writeUtf8Entry(zos, "meta.xml", buildMetaXml(title, author))
      writeUtf8Entry(zos, "styles.xml", buildOdtStylesXml())

      val body = StringBuilder()
      for (p in paragraphs) {
        val style =
          when {
            p.headingLevel == 1 -> "Heading_20_1"
            p.headingLevel == 2 -> "Heading_20_2"
            p.headingLevel >= 3 -> "Heading_20_3"
            p.isCode -> "CodeBlock"
            p.isBold && p.isItalic -> "BoldItalicPara"
            p.isBold -> "BoldPara"
            p.isItalic -> "ItalicPara"
            p.isRtl -> "RtlPara"
            else -> "Standard"
          }
        if (p.headingLevel in 1..3) {
          body.append("      <text:h text:style-name=\"$style\" text:outline-level=\"${p.headingLevel}\">${escapeXml(p.text)}</text:h>\n")
        } else {
          body.append("      <text:p text:style-name=\"$style\">${escapeXml(p.text)}</text:p>\n")
        }
      }

      for (tbl in tables) {
        body.append(buildOdfTableXml(tbl, isSpreadsheet = false))
      }

      for (pic in pictures) {
        body.append(
          """      <text:p><draw:frame draw:name="${escapeXml(pic.href)}" text:anchor-type="as-char" svg:width="${"%.2f".format(pic.widthCm)}cm" svg:height="${"%.2f".format(pic.heightCm)}cm"><draw:image xlink:href="${escapeXml(pic.href)}" xlink:type="simple" xlink:show="embed" xlink:actuate="onLoad"/></draw:frame></text:p>""" + "\n"
        )
        zos.putNextEntry(ZipEntry(pic.href))
        zos.write(pic.bytes)
        zos.closeEntry()
      }

      val contentXml =
        """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content
  xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
  xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
  xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
  xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
  xmlns:svg="urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0"
  xmlns:xlink="http://www.w3.org/1999/xlink"
  office:version="1.2">
  <office:body>
    <office:text>
$body    </office:text>
  </office:body>
</office:document-content>"""
      writeUtf8Entry(zos, "content.xml", contentXml)
      writeUtf8Entry(zos, "META-INF/manifest.xml", buildManifestXml(mime, pictures))
    }
  }

  /**
   * Writes a full OpenDocument Spreadsheet (`.ods`) archive with typed numeric/string cells and merged spans.
   */
  fun writeRichOds(
    title: String,
    author: String,
    sheets: List<OdfRichTable>,
    output: OutputStream,
  ) {
    val mime = "application/vnd.oasis.opendocument.spreadsheet"
    ZipOutputStream(output).use { zos ->
      writeStoredMimetype(zos, mime)
      writeUtf8Entry(zos, "meta.xml", buildMetaXml(title, author))
      writeUtf8Entry(zos, "styles.xml", buildOdtStylesXml())

      val sheetsXml = StringBuilder()
      for (sheet in sheets) {
        sheetsXml.append(buildOdfTableXml(sheet, isSpreadsheet = true))
      }

      val contentXml =
        """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content
  xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
  xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
  xmlns:table="urn:oasis:names:tc:opendocument:xmlns:table:1.0"
  office:version="1.2">
  <office:body>
    <office:spreadsheet>
$sheetsXml    </office:spreadsheet>
  </office:body>
</office:document-content>"""
      writeUtf8Entry(zos, "content.xml", contentXml)
      writeUtf8Entry(zos, "META-INF/manifest.xml", buildManifestXml(mime, emptyList()))
    }
  }

  /**
   * Writes a full OpenDocument Presentation (`.odp`) archive with positioned text and image frames per slide.
   */
  fun writeRichOdp(
    title: String,
    author: String,
    slideWidthCm: Double,
    slideHeightCm: Double,
    slides: List<OdfSlidePage>,
    output: OutputStream,
  ) {
    val mime = "application/vnd.oasis.opendocument.presentation"
    val allPics = slides.flatMap { s -> s.frames.mapNotNull { it.picture } }
    ZipOutputStream(output).use { zos ->
      writeStoredMimetype(zos, mime)
      writeUtf8Entry(zos, "meta.xml", buildMetaXml(title, author))
      writeUtf8Entry(zos, "styles.xml", buildOdpStylesXml(slideWidthCm, slideHeightCm))

      for (pic in allPics) {
        zos.putNextEntry(ZipEntry(pic.href))
        zos.write(pic.bytes)
        zos.closeEntry()
      }

      val pagesXml = StringBuilder()
      for (slide in slides) {
        pagesXml.append("      <draw:page draw:name=\"${escapeXml(slide.name)}\" draw:master-page-name=\"Default\">\n")
        for (frame in slide.frames) {
          val geom =
            "svg:x=\"${"%.2f".format(frame.xCm)}cm\" svg:y=\"${"%.2f".format(frame.yCm)}cm\" " +
              "svg:width=\"${"%.2f".format(frame.widthCm)}cm\" svg:height=\"${"%.2f".format(frame.heightCm)}cm\""
          if (frame.picture != null) {
            pagesXml.append(
              """        <draw:frame $geom><draw:image xlink:href="${escapeXml(frame.picture.href)}" xlink:type="simple" xlink:show="embed" xlink:actuate="onLoad"/></draw:frame>""" + "\n"
            )
          } else if (!frame.text.isNullOrBlank()) {
            val paras = frame.text.lines().joinToString("") { "<text:p>${escapeXml(it)}</text:p>" }
            pagesXml.append("        <draw:frame $geom><draw:text-box>$paras</draw:text-box></draw:frame>\n")
          }
        }
        pagesXml.append("      </draw:page>\n")
      }

      val contentXml =
        """<?xml version="1.0" encoding="UTF-8"?>
<office:document-content
  xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
  xmlns:text="urn:oasis:names:tc:opendocument:xmlns:text:1.0"
  xmlns:draw="urn:oasis:names:tc:opendocument:xmlns:drawing:1.0"
  xmlns:svg="urn:oasis:names:tc:opendocument:xmlns:svg-compatible:1.0"
  xmlns:xlink="http://www.w3.org/1999/xlink"
  office:version="1.2">
  <office:body>
    <office:presentation>
$pagesXml    </office:presentation>
  </office:body>
</office:document-content>"""
      writeUtf8Entry(zos, "content.xml", contentXml)
      writeUtf8Entry(zos, "META-INF/manifest.xml", buildManifestXml(mime, allPics))
    }
  }

  /**
   * Backwards-compatible helper preserved for Phase 1.5/4 smoke tests.
   */
  fun writeSimpleOdt(title: String, paragraphs: List<String>, output: OutputStream) {
    writeRichOdt(
      title = title,
      author = "",
      paragraphs = paragraphs.map { OdfRichParagraph(text = it) },
      tables = emptyList(),
      pictures = emptyList(),
      output = output,
    )
  }

  fun writeSimpleOdtToBytes(title: String, paragraphs: List<String>): ByteArray {
    val out = ByteArrayOutputStream()
    writeSimpleOdt(title, paragraphs, out)
    return out.toByteArray()
  }

  private fun buildOdfTableXml(table: OdfRichTable, isSpreadsheet: Boolean): String {
    val sb = StringBuilder()
    sb.append("      <table:table table:name=\"${escapeXml(table.name)}\">\n")
    repeat(table.colCount.coerceAtLeast(1)) {
      sb.append("        <table:table-column/>\n")
    }
    val cellByPos = table.cells.associateBy { it.row to it.col }
    val covered = mutableSetOf<Pair<Int, Int>>()
    for (c in table.cells) {
      for (rr in c.row until c.row + c.rowSpan) {
        for (cc in c.col until c.col + c.colSpan) {
          if (rr != c.row || cc != c.col) covered.add(rr to cc)
        }
      }
    }

    for (r in 0 until table.rowCount) {
      sb.append("        <table:table-row>\n")
      for (c in 0 until table.colCount) {
        if ((r to c) in covered) {
          sb.append("          <table:covered-table-cell/>\n")
          continue
        }
        val cell = cellByPos[r to c]
        val spanAttrs =
          buildString {
            if (cell != null && cell.colSpan > 1) append(" table:number-columns-spanned=\"${cell.colSpan}\"")
            if (cell != null && cell.rowSpan > 1) append(" table:number-rows-spanned=\"${cell.rowSpan}\"")
          }
        if (isSpreadsheet && cell?.numericValue != null) {
          sb.append("          <table:table-cell office:value-type=\"float\" office:value=\"${cell.numericValue}\"$spanAttrs><text:p>${escapeXml(cell.text)}</text:p></table:table-cell>\n")
        } else {
          val txt = escapeXml(cell?.text.orEmpty())
          sb.append("          <table:table-cell office:value-type=\"string\"$spanAttrs><text:p>$txt</text:p></table:table-cell>\n")
        }
      }
      sb.append("        </table:table-row>\n")
    }
    sb.append("      </table:table>\n")
    return sb.toString()
  }

  private fun buildMetaXml(title: String, author: String): String =
    """<?xml version="1.0" encoding="UTF-8"?>
<office:document-meta xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0" xmlns:dc="http://purl.org/dc/elements/1.1/" office:version="1.2">
  <office:meta>
    <dc:title>${escapeXml(title)}</dc:title>
    <dc:creator>${escapeXml(author)}</dc:creator>
  </office:meta>
</office:document-meta>"""

  private fun buildOdtStylesXml(): String =
    """<?xml version="1.0" encoding="UTF-8"?>
<office:document-styles
  xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
  xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0"
  xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0"
  office:version="1.2">
  <office:styles>
    <style:style style:name="Standard" style:family="paragraph"><style:text-properties fo:font-size="11pt"/></style:style>
    <style:style style:name="Heading_20_1" style:family="paragraph"><style:text-properties fo:font-size="18pt" fo:font-weight="bold"/></style:style>
    <style:style style:name="Heading_20_2" style:family="paragraph"><style:text-properties fo:font-size="14pt" fo:font-weight="bold"/></style:style>
    <style:style style:name="Heading_20_3" style:family="paragraph"><style:text-properties fo:font-size="12pt" fo:font-weight="bold"/></style:style>
    <style:style style:name="BoldPara" style:family="paragraph"><style:text-properties fo:font-weight="bold"/></style:style>
    <style:style style:name="ItalicPara" style:family="paragraph"><style:text-properties fo:font-style="italic"/></style:style>
    <style:style style:name="BoldItalicPara" style:family="paragraph"><style:text-properties fo:font-weight="bold" fo:font-style="italic"/></style:style>
    <style:style style:name="CodeBlock" style:family="paragraph"><style:text-properties fo:font-family="Courier New" fo:font-size="9pt"/></style:style>
    <style:style style:name="RtlPara" style:family="paragraph"><style:paragraph-properties style:writing-mode="rl-tb" fo:text-align="end"/></style:style>
  </office:styles>
</office:document-styles>"""

  private fun buildOdpStylesXml(widthCm: Double, heightCm: Double): String =
    """<?xml version="1.0" encoding="UTF-8"?>
<office:document-styles
  xmlns:office="urn:oasis:names:tc:opendocument:xmlns:office:1.0"
  xmlns:style="urn:oasis:names:tc:opendocument:xmlns:style:1.0"
  xmlns:fo="urn:oasis:names:tc:opendocument:xmlns:xsl-fo-compatible:1.0"
  office:version="1.2">
  <office:automatic-styles>
    <style:page-layout style:name="PM1">
      <style:page-layout-properties fo:page-width="${"%.2f".format(widthCm)}cm" fo:page-height="${"%.2f".format(heightCm)}cm"/>
    </style:page-layout>
  </office:automatic-styles>
  <office:master-styles>
    <style:master-page style:name="Default" style:page-layout-name="PM1"/>
  </office:master-styles>
</office:document-styles>"""

  private fun buildManifestXml(rootMime: String, pictures: List<OdfEmbeddedPicture>): String {
    val picEntries =
      pictures.joinToString("\n") { p ->
        """  <manifest:file-entry manifest:full-path="${escapeXml(p.href)}" manifest:media-type="${escapeXml(p.mimeType)}"/>"""
      }
    return """<?xml version="1.0" encoding="UTF-8"?>
<manifest:manifest xmlns:manifest="urn:oasis:names:tc:opendocument:xmlns:manifest:1.0" manifest:version="1.2">
  <manifest:file-entry manifest:full-path="/" manifest:media-type="$rootMime"/>
  <manifest:file-entry manifest:full-path="content.xml" manifest:media-type="text/xml"/>
  <manifest:file-entry manifest:full-path="styles.xml" manifest:media-type="text/xml"/>
  <manifest:file-entry manifest:full-path="meta.xml" manifest:media-type="text/xml"/>
$picEntries
</manifest:manifest>"""
  }

  private fun writeStoredMimetype(zos: ZipOutputStream, mime: String) {
    val bytes = mime.toByteArray(Charsets.US_ASCII)
    val entry =
      ZipEntry("mimetype").apply {
        method = ZipEntry.STORED
        size = bytes.size.toLong()
        compressedSize = bytes.size.toLong()
        crc = CRC32().apply { update(bytes) }.value
      }
    zos.putNextEntry(entry)
    zos.write(bytes)
    zos.closeEntry()
  }

  private fun writeUtf8Entry(zos: ZipOutputStream, name: String, content: String) {
    zos.putNextEntry(ZipEntry(name))
    zos.write(content.toByteArray(Charsets.UTF_8))
    zos.closeEntry()
  }

  private fun escapeXml(raw: String): String =
    raw.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
      .replace("'", "&apos;")
}
