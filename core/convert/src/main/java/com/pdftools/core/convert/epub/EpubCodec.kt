package com.pdftools.core.convert.epub

import org.jsoup.Jsoup
import org.jsoup.parser.Parser
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.io.OutputStream
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

data class EpubChapter(
  val title: String,
  val plainText: String,
  val xhtmlContent: String,
)

data class EpubAsset(
  val href: String, // relative to OEBPS/, e.g. "images/img_1.png"
  val mimeType: String,
  val bytes: ByteArray,
  val isCover: Boolean = false,
)

data class EpubBookData(
  val title: String,
  val author: String,
  val chapters: List<EpubChapter>,
  val language: String = "en",
  val assets: List<EpubAsset> = emptyList(),
)

/**
 * Lightweight Android-native EPUB 3 reader & writer backed by java.util.zip and jsoup.
 * Supports cover images, embedded chapter images, EPUB 3 nav.xhtml Table of Contents, and PDF metadata.
 */
object EpubCodec {

  fun read(input: InputStream): EpubBookData {
    val entries = linkedMapOf<String, ByteArray>()
    ZipInputStream(input).use { zis ->
      var entry = zis.nextEntry
      while (entry != null) {
        if (!entry.isDirectory) {
          entries[entry.name] = zis.readBytes()
        }
        zis.closeEntry()
        entry = zis.nextEntry
      }
    }

    val containerXml = entries["META-INF/container.xml"]?.toString(Charsets.UTF_8).orEmpty()
    val opfPath =
      Jsoup.parse(containerXml, "", Parser.xmlParser())
        .selectFirst("rootfile")
        ?.attr("full-path")
        ?.takeIf { it.isNotBlank() }
        ?: entries.keys.firstOrNull { it.endsWith(".opf", ignoreCase = true) }
        ?: ""

    val opfDir = opfPath.substringBeforeLast('/', "")
    val opfXml = entries[opfPath]?.toString(Charsets.UTF_8).orEmpty()
    val opfDoc = Jsoup.parse(opfXml, "", Parser.xmlParser())

    val title = opfDoc.selectFirst("dc|title, title")?.text()?.trim().orEmpty().ifBlank { "Untitled Book" }
    val author = opfDoc.selectFirst("dc|creator, creator")?.text()?.trim().orEmpty()
    val language = opfDoc.selectFirst("dc|language, language")?.text()?.trim().orEmpty().ifBlank { "en" }

    val manifest =
      opfDoc.select("manifest > item").associate { item ->
        item.attr("id") to item.attr("href")
      }

    val spineHrefs =
      opfDoc.select("spine > itemref").mapNotNull { ref ->
        manifest[ref.attr("idref")]
      }

    val chapterPaths =
      if (spineHrefs.isNotEmpty()) {
        spineHrefs.map { href -> if (opfDir.isBlank()) href else "$opfDir/$href" }
      } else {
        entries.keys.filter { (it.endsWith(".xhtml", true) || it.endsWith(".html", true)) && !it.endsWith("nav.xhtml", true) }.sorted()
      }

    val chapters =
      chapterPaths.mapIndexedNotNull { index, path ->
        val raw = entries[path]?.toString(Charsets.UTF_8) ?: return@mapIndexedNotNull null
        val htmlDoc = Jsoup.parse(raw)
        val chTitle =
          htmlDoc.selectFirst("h1, h2, title")?.text()?.trim().orEmpty()
            .ifBlank { "Chapter ${index + 1}" }
        val text = htmlDoc.body()?.text()?.trim().orEmpty()
        EpubChapter(title = chTitle, plainText = text, xhtmlContent = raw)
      }

    val assets =
      entries.entries
        .filter { (k, _) -> k.contains("images/", ignoreCase = true) }
        .map { (k, v) ->
          val rel = if (opfDir.isNotBlank() && k.startsWith("$opfDir/")) k.removePrefix("$opfDir/") else k
          val mime = if (k.endsWith(".jpg", true) || k.endsWith(".jpeg", true)) "image/jpeg" else "image/png"
          EpubAsset(rel, mime, v, isCover = k.contains("cover", ignoreCase = true))
        }

    return EpubBookData(
      title = title,
      author = author,
      chapters = chapters,
      language = language,
      assets = assets,
    )
  }

  fun write(book: EpubBookData, output: OutputStream) {
    ZipOutputStream(output).use { zos ->
      // Per EPUB spec, mimetype MUST be first and uncompressed (STORED)
      val mimeBytes = "application/epub+zip".toByteArray(Charsets.US_ASCII)
      val mimeEntry =
        ZipEntry("mimetype").apply {
          method = ZipEntry.STORED
          size = mimeBytes.size.toLong()
          compressedSize = mimeBytes.size.toLong()
          crc = CRC32().apply { update(mimeBytes) }.value
        }
      zos.putNextEntry(mimeEntry)
      zos.write(mimeBytes)
      zos.closeEntry()

      val containerXml =
        """<?xml version="1.0" encoding="UTF-8"?>
<container version="1.0" xmlns="urn:oasis:names:tc:opendocument:xmlns:container">
  <rootfiles>
    <rootfile full-path="OEBPS/content.opf" media-type="application/oebps-package+xml"/>
  </rootfiles>
</container>"""
      writeUtf8Entry(zos, "META-INF/container.xml", containerXml)

      val css =
        """body { font-family: Georgia, serif; line-height: 1.55; margin: 1.2em; color: #1c1c1e; }
h1, h2, h3 { font-family: -apple-system, sans-serif; line-height: 1.25; }
table { border-collapse: collapse; width: 100%; margin: 1em 0; }
th, td { border: 1px solid #ccc; padding: 6px 8px; text-align: left; }
img { max-width: 100%; height: auto; display: block; margin: 0.8em auto; }
pre { background: #f4f4f6; padding: 0.8em; overflow-x: auto; font-size: 0.9em; }"""
      writeUtf8Entry(zos, "OEBPS/styles.css", css)

      val manifestItems = StringBuilder()
      val spineItems = StringBuilder()
      val tocItems = StringBuilder()

      manifestItems.append("""    <item id="css" href="styles.css" media-type="text/css"/>""" + "\n")
      manifestItems.append("""    <item id="nav" href="nav.xhtml" media-type="application/xhtml+xml" properties="nav"/>""" + "\n")

      val coverAsset = book.assets.firstOrNull { it.isCover }
      if (coverAsset != null) {
        manifestItems.append("""    <item id="cover_page" href="cover.xhtml" media-type="application/xhtml+xml"/>""" + "\n")
        spineItems.append("""    <itemref idref="cover_page"/>""" + "\n")
        val coverXhtml =
          """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
  <head><title>${escapeXml(book.title)}</title><link rel="stylesheet" href="styles.css"/></head>
  <body><div style="text-align:center;"><img src="${escapeXml(coverAsset.href)}" alt="Cover"/></div></body>
</html>"""
        writeUtf8Entry(zos, "OEBPS/cover.xhtml", coverXhtml)
      }

      book.assets.forEachIndexed { idx, asset ->
        val id = if (asset.isCover) "cover_img" else "asset_${idx + 1}"
        val props = if (asset.isCover) """ properties="cover-image"""" else ""
        manifestItems.append("""    <item id="$id" href="${escapeXml(asset.href)}" media-type="${escapeXml(asset.mimeType)}"$props/>""" + "\n")
        zos.putNextEntry(ZipEntry("OEBPS/${asset.href}"))
        zos.write(asset.bytes)
        zos.closeEntry()
      }

      book.chapters.forEachIndexed { idx, chapter ->
        val fileName = "chapter_${idx + 1}.xhtml"
        val itemId = "ch${idx + 1}"
        manifestItems.append("""    <item id="$itemId" href="$fileName" media-type="application/xhtml+xml"/>""" + "\n")
        spineItems.append("""    <itemref idref="$itemId"/>""" + "\n")
        tocItems.append("""        <li><a href="$fileName">${escapeXml(chapter.title)}</a></li>""" + "\n")

        val xhtml =
          chapter.xhtmlContent.ifBlank {
            """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml">
  <head><title>${escapeXml(chapter.title)}</title><link rel="stylesheet" href="styles.css"/></head>
  <body><h1>${escapeXml(chapter.title)}</h1><p>${escapeXml(chapter.plainText)}</p></body>
</html>"""
          }
        writeUtf8Entry(zos, "OEBPS/$fileName", xhtml)
      }

      val navXhtml =
        """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml" xmlns:epub="http://www.idpf.org/2007/ops">
  <head><title>Table of Contents</title><link rel="stylesheet" href="styles.css"/></head>
  <body>
    <nav epub:type="toc" id="toc">
      <h1>Table of Contents</h1>
      <ol>
$tocItems      </ol>
    </nav>
  </body>
</html>"""
      writeUtf8Entry(zos, "OEBPS/nav.xhtml", navXhtml)

      val coverMeta = if (coverAsset != null) """    <meta name="cover" content="cover_img"/>""" + "\n" else ""
      val opfXml =
        """<?xml version="1.0" encoding="UTF-8"?>
<package xmlns="http://www.idpf.org/2007/opf" version="3.0" unique-identifier="bookid">
  <metadata xmlns:dc="http://purl.org/dc/elements/1.1/">
    <dc:identifier id="bookid">urn:uuid:pdf-tools-epub</dc:identifier>
    <dc:title>${escapeXml(book.title)}</dc:title>
    <dc:creator>${escapeXml(book.author)}</dc:creator>
    <dc:language>${escapeXml(book.language)}</dc:language>
$coverMeta  </metadata>
  <manifest>
$manifestItems  </manifest>
  <spine>
$spineItems  </spine>
</package>"""
      writeUtf8Entry(zos, "OEBPS/content.opf", opfXml)
    }
  }

  fun writeToBytes(book: EpubBookData): ByteArray {
    val out = ByteArrayOutputStream()
    write(book, out)
    return out.toByteArray()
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
}
