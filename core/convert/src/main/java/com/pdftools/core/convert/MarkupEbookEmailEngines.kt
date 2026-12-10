package com.pdftools.core.convert

import android.content.Context
import com.pdftools.core.convert.epub.EpubCodec
import com.pdftools.core.convert.odf.OdfDocumentCodec
import com.pdftools.core.pdf.ComposerAlign
import com.pdftools.core.pdf.ComposerFitMode
import com.pdftools.core.pdf.ComposerFontStyle
import com.pdftools.core.pdf.ComposerMetadata
import com.pdftools.core.pdf.ComposerTableOptions
import com.pdftools.core.pdf.ComposerTextRun
import com.pdftools.core.pdf.ComposerTextStyle
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.PdfComposer
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.commonmark.ext.gfm.tables.TablesExtension
import org.commonmark.parser.Parser
import org.commonmark.renderer.html.HtmlRenderer
import org.jsoup.Jsoup
import org.jsoup.nodes.Element
import org.jsoup.nodes.Node
import org.jsoup.nodes.TextNode
import org.w3c.dom.Document
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import java.nio.charset.CharacterCodingException
import java.nio.charset.Charset
import java.nio.charset.CodingErrorAction
import java.util.Properties
import java.util.zip.ZipInputStream
import javax.mail.Multipart
import javax.mail.Part
import javax.mail.Session
import javax.mail.internet.MimeMessage
import javax.xml.parsers.DocumentBuilderFactory

enum class MarkdownTheme(val label: String) {
  LIGHT("Light"),
  GITHUB("GitHub"),
}

data class TextConvertOptions(
  val pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
  val monospace: Boolean = true,
  val fontSize: Float = 10.5f,
)

data class MarkdownConvertOptions(
  val pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
  val theme: MarkdownTheme = MarkdownTheme.GITHUB,
)

data class EmlConvertOptions(
  val pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
  val appendAttachmentsAsPages: Boolean = false,
)

/**
 * Encoding detection for plain-text files (BOMs, strict UTF-8 multi-byte validation for Hindi/Arabic/CJK,
 * fallback to Windows-1252 / ISO-8859-1).
 */
object TextEncodingDetector {
  data class DecodedText(val charsetName: String, val text: String)

  fun decode(bytes: ByteArray): DecodedText {
    if (bytes.size >= 3 && bytes[0] == 0xEF.toByte() && bytes[1] == 0xBB.toByte() && bytes[2] == 0xBF.toByte()) {
      return DecodedText("UTF-8", String(bytes, 3, bytes.size - 3, Charsets.UTF_8))
    }
    if (bytes.size >= 2 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xFE.toByte()) {
      return DecodedText("UTF-16LE", String(bytes, 2, bytes.size - 2, Charsets.UTF_16LE))
    }
    if (bytes.size >= 2 && bytes[0] == 0xFE.toByte() && bytes[1] == 0xFF.toByte()) {
      return DecodedText("UTF-16BE", String(bytes, 2, bytes.size - 2, Charsets.UTF_16BE))
    }

    // Strict UTF-8 validation
    val utf8Result =
      try {
        val decoder =
          Charsets.UTF_8.newDecoder()
            .onMalformedInput(CodingErrorAction.REPORT)
            .onUnmappableCharacter(CodingErrorAction.REPORT)
        decoder.decode(ByteBuffer.wrap(bytes)).toString()
      } catch (_: CharacterCodingException) {
        null
      }
    if (utf8Result != null) {
      return DecodedText("UTF-8", utf8Result)
    }

    val win1252 = runCatching { Charset.forName("windows-1252") }.getOrElse { Charsets.ISO_8859_1 }
    return DecodedText(win1252.name(), String(bytes, win1252))
  }
}

/**
 * On-device converters for ODF (ODT/ODS/ODP/ODG), Text, RTF, Markdown, EPUB, EML, and UYAP UDF.
 */
object MarkupEbookEmailEngines {

  // ==================== ODT / ODS / ODP / ODG ====================

  suspend fun convertOdfToPdf(
    inputFile: File,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.1f, "Parsing OpenDocument archive…")
      val parsed = FileInputStream(inputFile).use { OdfDocumentCodec.read(it) }
      val pictures = extractZipPictures(inputFile)

      PdfComposer(
        setup = pageSetup,
        metadata = ComposerMetadata(title = parsed.title?.ifBlank { null } ?: inputFile.nameWithoutExtension),
        context = context,
      ).use { composer ->
        if (!parsed.title.isNullOrBlank()) {
          composer.addHeading(parsed.title, level = 1, addBookmark = true)
        }

        when {
          parsed.mimeType.contains("spreadsheet", true) || inputFile.extension.equals("ods", true) -> {
            parsed.tables.forEachIndexed { idx, table ->
              if (isCancelled()) error("Cancelled")
              onProgress(0.2f + 0.7f * ((idx + 1f) / parsed.tables.size.coerceAtLeast(1)), "Rendering table ${idx + 1}…")
              if (idx > 0) composer.startNewPage()
              composer.addHeading("Sheet ${idx + 1}", level = 2, addBookmark = true)
              composer.addTable(table, ComposerTableOptions(showGridLines = true, repeatHeaderRow = true))
            }
          }
          parsed.mimeType.contains("presentation", true) || parsed.mimeType.contains("graphics", true) ||
            inputFile.extension.equals("odp", true) || inputFile.extension.equals("odg", true) -> {
            parsed.slideTexts.forEachIndexed { idx, lines ->
              if (isCancelled()) error("Cancelled")
              onProgress(0.2f + 0.65f * ((idx + 1f) / parsed.slideTexts.size.coerceAtLeast(1)), "Rendering page ${idx + 1}…")
              if (idx > 0) composer.startNewPage()
              composer.addHeading("Page ${idx + 1}", level = 2, addBookmark = true)
              lines.forEach { composer.addParagraph(it) }
            }
          }
          else -> {
            val total = parsed.paragraphs.size.coerceAtLeast(1)
            parsed.paragraphs.forEachIndexed { idx, para ->
              if (isCancelled()) error("Cancelled")
              if (idx % 15 == 0) onProgress(0.2f + 0.55f * ((idx + 1f) / total), "Rendering paragraph ${idx + 1}…")
              composer.addParagraph(para)
            }
            parsed.tables.forEach { tbl ->
              composer.addTable(tbl, ComposerTableOptions(showGridLines = true))
            }
          }
        }

        pictures.forEachIndexed { idx, (name, bytes) ->
          if (isCancelled()) error("Cancelled")
          composer.addImageBytes(bytes, imageName = name.ifBlank { "odf_img_$idx" }, maxHeightPt = 280f)
        }
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  private fun extractZipPictures(zipFile: File): List<Pair<String, ByteArray>> {
    val out = mutableListOf<Pair<String, ByteArray>>()
    runCatching {
      ZipInputStream(FileInputStream(zipFile)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          val lower = entry.name.lowercase()
          if (!entry.isDirectory && (lower.endsWith(".png") || lower.endsWith(".jpg") || lower.endsWith(".jpeg"))) {
            out.add(entry.name.substringAfterLast('/') to zis.readBytes())
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
    }
    return out
  }

  // ==================== TEXT TO PDF ====================

  suspend fun convertTextToPdf(
    inputFile: File,
    outputFile: File,
    options: TextConvertOptions = TextConvertOptions(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.1f, "Detecting text encoding…")
      val decoded = TextEncodingDetector.decode(inputFile.readBytes())
      val fontStyle = if (options.monospace) ComposerFontStyle.MONO else ComposerFontStyle.SANS
      val style = ComposerTextStyle(fontSize = options.fontSize.coerceIn(7f, 24f), fontStyle = fontStyle)

      PdfComposer(
        setup = options.pageSetup,
        metadata = ComposerMetadata(title = inputFile.nameWithoutExtension, subject = "Encoding: ${decoded.charsetName}"),
        context = context,
      ).use { composer ->
        val lines = decoded.text.replace("\r\n", "\n").replace("\r", "\n").split("\n")
        val total = lines.size.coerceAtLeast(1)
        lines.forEachIndexed { idx, line ->
          if (isCancelled()) error("Cancelled")
          if (idx % 40 == 0) onProgress(0.15f + 0.78f * ((idx + 1f) / total), "Writing line ${idx + 1} of $total…")
          composer.addParagraph(line, style = style, spaceAfterPt = 2.5f)
        }
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  // ==================== RTF TO PDF ====================

  data class RtfParsedResult(
    val paragraphs: List<List<ComposerTextRun>>,
    val tables: List<List<List<String>>>,
    val embeddedImages: List<ByteArray>,
  )

  fun parseRtf(rtfText: String): RtfParsedResult {
    data class StyleState(
      val bold: Boolean = false,
      val italic: Boolean = false,
      val underline: Boolean = false,
      val fontSize: Float = 11f,
      val skipDestination: Boolean = false,
      val inPict: Boolean = false,
      val unicodeSkipCount: Int = 1,
    )

    val skipDestinations = setOf("fonttbl", "colortbl", "stylesheet", "info", "header", "footer", "object", "datastore", "themedata", "colorschememapping")
    val stack = ArrayDeque<StyleState>()
    var state = StyleState()

    val paragraphs = mutableListOf<List<ComposerTextRun>>()
    var currentRuns = mutableListOf<ComposerTextRun>()
    val currentBuf = StringBuilder()

    val tables = mutableListOf<List<List<String>>>()
    var currentTableRows = mutableListOf<List<String>>()
    var currentRowCells = mutableListOf<String>()
    var inTableRow = false

    val embeddedImages = mutableListOf<ByteArray>()
    val pictHex = StringBuilder()

    fun flushBuf() {
      if (currentBuf.isEmpty()) return
      val txt = currentBuf.toString()
      currentBuf.clear()
      currentRuns.add(
        ComposerTextRun(
          text = txt,
          bold = state.bold,
          italic = state.italic,
          underline = state.underline,
          fontSize = state.fontSize,
        )
      )
    }

    fun flushParagraph() {
      flushBuf()
      if (currentRuns.isNotEmpty()) {
        paragraphs.add(currentRuns.toList())
        currentRuns = mutableListOf()
      }
    }

    var i = 0
    val n = rtfText.length
    while (i < n) {
      val ch = rtfText[i]
      when (ch) {
        '{' -> {
          flushBuf()
          stack.addLast(state)
          i++
        }
        '}' -> {
          flushBuf()
          if (state.inPict && pictHex.length > 32) {
            decodeHexBytes(pictHex.toString())?.let { embeddedImages.add(it) }
            pictHex.clear()
          }
          state = if (stack.isNotEmpty()) stack.removeLast() else StyleState()
          i++
        }
        '\\' -> {
          if (i + 1 >= n) break
          val next = rtfText[i + 1]
          when {
            next == '\\' || next == '{' || next == '}' -> {
              if (!state.skipDestination && !state.inPict) currentBuf.append(next)
              i += 2
            }
            next == '\'' && i + 3 < n -> {
              val hex = rtfText.substring(i + 2, i + 4)
              val code = hex.toIntOrNull(16)
              if (code != null && !state.skipDestination && !state.inPict) {
                currentBuf.append(code.toChar())
              }
              i += 4
            }
            next == '*' -> {
              state = state.copy(skipDestination = true)
              i += 2
            }
            next == '~' -> {
              if (!state.skipDestination && !state.inPict) currentBuf.append(' ')
              i += 2
            }
            next == '\n' || next == '\r' -> {
              flushParagraph()
              i += 2
            }
            next.isLetter() -> {
              var j = i + 1
              while (j < n && rtfText[j].isLetter()) j++
              val word = rtfText.substring(i + 1, j)
              var neg = false
              if (j < n && rtfText[j] == '-') {
                neg = true
                j++
              }
              val numStart = j
              while (j < n && rtfText[j].isDigit()) j++
              val param =
                if (j > numStart) rtfText.substring(numStart, j).toIntOrNull()?.let { if (neg) -it else it }
                else null
              if (j < n && rtfText[j] == ' ') j++ // consume single delimiter space
              i = j

              when (word) {
                in skipDestinations -> state = state.copy(skipDestination = true)
                "pict" -> {
                  pictHex.clear()
                  state = state.copy(inPict = true, skipDestination = false)
                }
                "b" -> {
                  flushBuf()
                  state = state.copy(bold = param != 0)
                }
                "i" -> {
                  flushBuf()
                  state = state.copy(italic = param != 0)
                }
                "ul" -> {
                  flushBuf()
                  state = state.copy(underline = param != 0)
                }
                "ulnone" -> {
                  flushBuf()
                  state = state.copy(underline = false)
                }
                "plain" -> {
                  flushBuf()
                  state = state.copy(bold = false, italic = false, underline = false, fontSize = 11f)
                }
                "fs" -> {
                  if (param != null && param > 0) {
                    flushBuf()
                    state = state.copy(fontSize = (param / 2f).coerceIn(7f, 36f))
                  }
                }
                "par", "line" -> {
                  if (!state.skipDestination && !inTableRow) flushParagraph()
                  else if (inTableRow) currentBuf.append(' ')
                }
                "tab" -> if (!state.skipDestination) currentBuf.append("    ")
                "bullet" -> if (!state.skipDestination) currentBuf.append("• ")
                "trowd" -> {
                  flushParagraph()
                  inTableRow = true
                  currentRowCells = mutableListOf()
                }
                "cell" -> {
                  flushBuf()
                  val cellText = currentRuns.joinToString("") { it.text }.trim()
                  currentRuns = mutableListOf()
                  currentRowCells.add(cellText)
                }
                "row" -> {
                  if (currentRowCells.isNotEmpty()) {
                    currentTableRows.add(currentRowCells.toList())
                    currentRowCells = mutableListOf()
                  }
                  inTableRow = false
                }
                "uc" -> if (param != null) state = state.copy(unicodeSkipCount = param.coerceIn(0, 4))
                "u" -> {
                  if (param != null && !state.skipDestination && !state.inPict) {
                    val codePoint = if (param < 0) param + 65536 else param
                    currentBuf.append(codePoint.toChar())
                    // Skip replacement fallback chars
                    var skipped = 0
                    while (i < n && skipped < state.unicodeSkipCount) {
                      if (rtfText[i] == '\\' && i + 3 < n && rtfText[i + 1] == '\'') i += 4 else i++
                      skipped++
                    }
                  }
                }
              }
            }
            else -> i += 2
          }
        }
        '\r', '\n' -> i++
        else -> {
          if (state.inPict) {
            if (ch in '0'..'9' || ch in 'a'..'f' || ch in 'A'..'F') pictHex.append(ch)
          } else if (!state.skipDestination) {
            if (!inTableRow && currentTableRows.isNotEmpty()) {
              tables.add(currentTableRows.toList())
              currentTableRows = mutableListOf()
            }
            currentBuf.append(ch)
          }
          i++
        }
      }
    }
    flushParagraph()
    if (currentTableRows.isNotEmpty()) tables.add(currentTableRows.toList())
    return RtfParsedResult(paragraphs, tables, embeddedImages)
  }

  private fun decodeHexBytes(hex: String): ByteArray? {
    if (hex.length < 8) return null
    val len = hex.length / 2
    val bytes = ByteArray(len)
    for (i in 0 until len) {
      val b = hex.substring(i * 2, i * 2 + 2).toIntOrNull(16) ?: return null
      bytes[i] = b.toByte()
    }
    // Check PNG or JPEG header
    val isJpg = bytes.size > 3 && bytes[0] == 0xFF.toByte() && bytes[1] == 0xD8.toByte()
    val isPng = bytes.size > 4 && bytes[0] == 0x89.toByte() && bytes[1] == 0x50.toByte()
    return if (isJpg || isPng) bytes else null
  }

  suspend fun convertRtfToPdf(
    inputFile: File,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.15f, "Parsing RTF document…")
      val parsed = parseRtf(inputFile.readText(Charsets.ISO_8859_1))
      onProgress(0.45f, "Composing PDF pages…")
      PdfComposer(setup = pageSetup, metadata = ComposerMetadata(title = inputFile.nameWithoutExtension), context = context).use { composer ->
        parsed.paragraphs.forEach { runs ->
          composer.addRichParagraph(runs)
        }
        parsed.tables.forEach { tbl ->
          composer.addTable(tbl, ComposerTableOptions(showGridLines = true))
        }
        parsed.embeddedImages.forEachIndexed { idx, bytes ->
          composer.addImageBytes(bytes, imageName = "rtf_img_$idx", maxHeightPt = 280f)
        }
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  // ==================== MARKDOWN TO PDF ====================

  fun renderMarkdownToStyledHtml(markdown: String, theme: MarkdownTheme = MarkdownTheme.GITHUB, title: String = "Document"): String {
    val extensions = listOf(TablesExtension.create())
    val parser = Parser.builder().extensions(extensions).build()
    val renderer = HtmlRenderer.builder().extensions(extensions).build()
    val bodyHtml = renderer.render(parser.parse(markdown))

    val css =
      when (theme) {
        MarkdownTheme.GITHUB ->
          """
          body { font-family: -apple-system, 'Noto Sans', sans-serif; color: #1f2328; line-height: 1.6; max-width: 820px; margin: 0 auto; padding: 24px; }
          h1, h2 { border-bottom: 1px solid #d0d7de; padding-bottom: .3em; }
          code { background: #f6f8fa; padding: 2px 5px; border-radius: 4px; font-family: monospace; font-size: 0.9em; }
          pre { background: #f6f8fa; border: 1px solid #d0d7de; border-radius: 6px; padding: 12px; overflow-x: auto; }
          pre code { background: transparent; padding: 0; }
          table { border-collapse: collapse; width: 100%; margin: 12px 0; }
          th, td { border: 1px solid #d0d7de; padding: 6px 10px; text-align: left; }
          th { background: #f6f8fa; }
          blockquote { border-left: 4px solid #d0d7de; padding-left: 12px; color: #57606a; margin-left: 0; }
          a { color: #0969da; }
          img { max-width: 100%; height: auto; }
          """.trimIndent()
        MarkdownTheme.LIGHT ->
          """
          body { font-family: 'Noto Sans', sans-serif; color: #111827; line-height: 1.65; max-width: 820px; margin: 0 auto; padding: 24px; }
          code, pre { background: #f3f4f6; font-family: monospace; border-radius: 4px; }
          pre { padding: 12px; }
          table { border-collapse: collapse; width: 100%; margin: 12px 0; }
          th, td { border: 1px solid #e5e7eb; padding: 6px 10px; }
          th { background: #eef2ff; }
          a { color: #2563eb; }
          img { max-width: 100%; height: auto; }
          """.trimIndent()
      }
    return """<!DOCTYPE html><html><head><meta charset="utf-8"><title>${title.replace("<", "")}</title><style>$css</style></head><body>$bodyHtml</body></html>"""
  }

  suspend fun convertMarkdownToPdf(
    inputFile: File,
    outputFile: File,
    options: MarkdownConvertOptions = MarkdownConvertOptions(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.15f, "Parsing Markdown…")
      val decoded = TextEncodingDetector.decode(inputFile.readBytes())
      val html = renderMarkdownToStyledHtml(decoded.text, options.theme, inputFile.nameWithoutExtension)
      val htmlDoc = Jsoup.parse(html)
      onProgress(0.45f, "Building paginated PDF with bookmarks…")
      PdfComposer(
        setup = options.pageSetup,
        metadata = ComposerMetadata(title = htmlDoc.selectFirst("h1")?.text()?.ifBlank { null } ?: inputFile.nameWithoutExtension),
        context = context,
      ).use { composer ->
        renderHtmlElementTree(composer, htmlDoc.body(), baseDir = inputFile.parentFile, inlineImages = emptyMap())
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  // ==================== EPUB TO PDF ====================

  suspend fun convertEpubToPdf(
    inputFile: File,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.1f, "Reading EPUB spine & chapters…")
      val book = FileInputStream(inputFile).use { EpubCodec.read(it) }
      val archiveImages = extractZipPictures(inputFile).toMap()

      PdfComposer(
        setup = pageSetup,
        metadata = ComposerMetadata(title = book.title, author = book.author),
        context = context,
      ).use { composer ->
        // Cover page
        composer.addSpacer(48f)
        val coverImg =
          archiveImages.entries.firstOrNull { it.key.contains("cover", ignoreCase = true) }?.value
        if (coverImg != null) {
          composer.addImageBytes(coverImg, imageName = "epub_cover", maxHeightPt = 280f, align = ComposerAlign.CENTER)
        }
        composer.addHeading(book.title, level = 1, addBookmark = true, align = ComposerAlign.CENTER)
        if (book.author.isNotBlank()) {
          composer.addParagraph(book.author, ComposerTextStyle(fontSize = 13f, italic = true, colorRgb = 0x4B5563, align = ComposerAlign.CENTER))
        }

        // Chapters with TOC outline bookmarks
        val total = book.chapters.size.coerceAtLeast(1)
        book.chapters.forEachIndexed { idx, chapter ->
          if (isCancelled()) error("Cancelled")
          onProgress(0.2f + 0.72f * ((idx + 1f) / total), "Converting chapter ${idx + 1} of $total…")
          composer.startNewPage()
          composer.addHeading(chapter.title, level = 1, addBookmark = true)
          if (chapter.xhtmlContent.isNotBlank()) {
            val doc = Jsoup.parse(chapter.xhtmlContent)
            // Remove duplicate h1 if identical to chapter title
            val firstH1 = doc.body()?.selectFirst("h1")
            if (firstH1 != null && firstH1.text().trim().equals(chapter.title.trim(), ignoreCase = true)) {
              firstH1.remove()
            }
            doc.body()?.let { renderHtmlElementTree(composer, it, baseDir = null, inlineImages = archiveImages) }
          } else if (chapter.plainText.isNotBlank()) {
            chapter.plainText.split("\n\n").forEach { para -> composer.addParagraph(para.trim()) }
          }
        }
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  // ==================== EML TO PDF ====================

  suspend fun convertEmlToPdf(
    inputFile: File,
    outputFile: File,
    options: EmlConvertOptions = EmlConvertOptions(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.12f, "Parsing EML email message…")
      val session = Session.getInstance(Properties())
      val message = FileInputStream(inputFile).use { MimeMessage(session, it) }

      val subject = message.subject.orEmpty().ifBlank { inputFile.nameWithoutExtension }
      val from = message.from?.joinToString(", ") { it.toString() }.orEmpty()
      val to = message.allRecipients?.joinToString(", ") { it.toString() }.orEmpty()
      val dateStr = message.sentDate?.toString().orEmpty()

      var htmlBody: String? = null
      var plainBody: String? = null
      val inlineImages = linkedMapOf<String, ByteArray>()
      data class EmailAttachment(val name: String, val contentType: String, val bytes: ByteArray)
      val attachments = mutableListOf<EmailAttachment>()

      fun walkPart(part: Part) {
        val contentType = part.contentType.orEmpty().lowercase()
        val disposition = part.disposition.orEmpty()
        val fileName = part.fileName
        val cid = part.getHeader("Content-ID")?.firstOrNull()?.trim('<', '>')

        when {
          part.isMimeType("multipart/*") -> {
            val mp = part.content as? Multipart ?: return
            for (idx in 0 until mp.count) walkPart(mp.getBodyPart(idx))
          }
          disposition.equals(Part.ATTACHMENT, true) || (!fileName.isNullOrBlank() && cid == null) -> {
            val bytes = runCatching { part.inputStream.use { it.readBytes() } }.getOrElse { ByteArray(0) }
            attachments.add(EmailAttachment(fileName ?: "attachment", contentType, bytes))
          }
          cid != null && contentType.startsWith("image/") -> {
            val bytes = runCatching { part.inputStream.use { it.readBytes() } }.getOrElse { ByteArray(0) }
            if (bytes.isNotEmpty()) inlineImages[cid] = bytes
          }
          part.isMimeType("text/html") && htmlBody == null -> {
            htmlBody = runCatching { part.content?.toString() }.getOrNull()
          }
          part.isMimeType("text/plain") && plainBody == null -> {
            plainBody = runCatching { part.content?.toString() }.getOrNull()
          }
        }
      }
      walkPart(message)

      onProgress(0.5f, "Rendering email content…")
      PdfComposer(
        setup = options.pageSetup,
        metadata = ComposerMetadata(title = subject, author = from),
        context = context,
      ).use { composer ->
        composer.addHeading(subject, level = 1, addBookmark = true)
        val headerRows =
          buildList {
            if (from.isNotBlank()) add(listOf("From", from))
            if (to.isNotBlank()) add(listOf("To", to))
            if (dateStr.isNotBlank()) add(listOf("Date", dateStr))
            if (attachments.isNotEmpty()) {
              add(listOf("Attachments", attachments.joinToString(", ") { "${it.name} (${it.bytes.size / 1024} KB)" }))
            }
          }
        if (headerRows.isNotEmpty()) {
          composer.addTable(
            rows = headerRows,
            options = ComposerTableOptions(showGridLines = true, repeatHeaderRow = false, columnWeights = listOf(1f, 4f), fontSize = 9.5f),
            hasHeaderRow = false,
          )
        }
        composer.addHorizontalRule()

        if (!htmlBody.isNullOrBlank()) {
          val doc = Jsoup.parse(htmlBody!!)
          doc.body()?.let { renderHtmlElementTree(composer, it, baseDir = null, inlineImages = inlineImages) }
        } else if (!plainBody.isNullOrBlank()) {
          plainBody!!.replace("\r\n", "\n").split("\n").forEach { line ->
            composer.addParagraph(line, spaceAfterPt = 3f)
          }
        }

        if (options.appendAttachmentsAsPages && attachments.isNotEmpty()) {
          attachments.forEachIndexed { idx, att ->
            onProgress(0.75f + 0.18f * ((idx + 1f) / attachments.size), "Appending ${att.name}…")
            composer.startNewPage()
            composer.addHeading("Attachment: ${att.name}", level = 2, addBookmark = true)
            when {
              att.contentType.startsWith("image/") && att.bytes.isNotEmpty() -> {
                composer.addImageBytes(att.bytes, imageName = att.name, maxHeightPt = 520f)
              }
              att.contentType.startsWith("text/") && att.bytes.isNotEmpty() -> {
                val decoded = TextEncodingDetector.decode(att.bytes).text
                decoded.lines().forEach { composer.addParagraph(it, ComposerTextStyle(fontStyle = ComposerFontStyle.MONO, fontSize = 9.5f), spaceAfterPt = 2f) }
              }
              else -> {
                composer.addParagraph("Binary attachment (${att.contentType}, ${att.bytes.size} bytes).", ComposerTextStyle(italic = true, colorRgb = 0x6B7280))
              }
            }
          }
        }
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  // ==================== UDF (UYAP ZIP + XML) TO PDF ====================

  suspend fun convertUdfToPdf(
    inputFile: File,
    outputFile: File,
    pageSetup: PageSetupConfig = PageSetupConfig(showPageNumbers = true),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(0.15f, "Extracting UDF XML content…")
      var contentXml: ByteArray? = null
      ZipInputStream(FileInputStream(inputFile)).use { zis ->
        var entry = zis.nextEntry
        while (entry != null) {
          if (entry.name.equals("content.xml", ignoreCase = true) || entry.name.endsWith("/content.xml", true)) {
            contentXml = zis.readBytes()
            break
          }
          zis.closeEntry()
          entry = zis.nextEntry
        }
      }
      val xmlBytes = contentXml ?: error("Invalid UDF archive: content.xml was not found.")
      val doc: Document =
        DocumentBuilderFactory.newInstance().apply { isNamespaceAware = false }
          .newDocumentBuilder()
          .parse(ByteArrayInputStream(xmlBytes))

      val rawContent =
        doc.getElementsByTagName("content").let { list ->
          if (list.length > 0) list.item(0).textContent.orEmpty() else ""
        }

      onProgress(0.55f, "Composing PDF from UDF text…")
      PdfComposer(setup = pageSetup, metadata = ComposerMetadata(title = inputFile.nameWithoutExtension), context = context).use { composer ->
        if (rawContent.isNotBlank()) {
          rawContent.replace("\r\n", "\n").split("\n").forEach { line ->
            composer.addParagraph(line, spaceAfterPt = 4f)
          }
        } else {
          // Fallback: read paragraph/text elements directly
          val paras = doc.getElementsByTagName("paragraph")
          for (i in 0 until paras.length) {
            val txt = paras.item(i).textContent?.trim().orEmpty()
            if (txt.isNotEmpty()) composer.addParagraph(txt)
          }
        }
        onProgress(0.95f, "Saving PDF…")
        composer.saveTo(outputFile)
      }
      onProgress(1f, "Done")
      outputFile
    }

  // ==================== SHARED HTML DOM -> PdfComposer RENDERER ====================

  private fun renderHtmlElementTree(
    composer: PdfComposer,
    root: Element,
    baseDir: File?,
    inlineImages: Map<String, ByteArray>,
  ) {
    for (child in root.childNodes()) {
      when (child) {
        is TextNode -> {
          val t = child.text().trim()
          if (t.isNotEmpty()) composer.addParagraph(t)
        }
        is Element -> {
          when (child.tagName().lowercase()) {
            "h1" -> composer.addHeading(child.text(), level = 1, addBookmark = true)
            "h2" -> composer.addHeading(child.text(), level = 2, addBookmark = true)
            "h3", "h4", "h5", "h6" -> composer.addHeading(child.text(), level = 3, addBookmark = true)
            "hr" -> composer.addHorizontalRule()
            "pre" -> composer.addCodeBlock(child.text())
            "blockquote" -> {
              composer.addParagraph(
                text = child.text().trim(),
                style = ComposerTextStyle(italic = true, colorRgb = 0x4B5563),
                indentLeftPt = 18f,
              )
            }
            "ul" -> {
              child.select("> li").forEach { li ->
                composer.addBulletItem(li.text().trim(), bullet = "•")
              }
            }
            "ol" -> {
              child.select("> li").forEachIndexed { idx, li ->
                composer.addBulletItem(li.text().trim(), bullet = "${idx + 1}.")
              }
            }
            "table" -> {
              val rows =
                child.select("tr").map { tr ->
                  tr.select("th, td").map { it.text().trim() }
                }.filter { it.isNotEmpty() }
              if (rows.isNotEmpty()) {
                composer.addTable(rows, ComposerTableOptions(showGridLines = true, repeatHeaderRow = true))
              }
            }
            "img" -> {
              val src = child.attr("src").trim()
              val imgBytes = resolveHtmlImage(src, baseDir, inlineImages)
              if (imgBytes != null) {
                composer.addImageBytes(imgBytes, imageName = src.substringAfterLast('/').ifBlank { "html_img" }, maxHeightPt = 280f)
              }
            }
            "p" -> {
              val runs = collectInlineRuns(child)
              if (runs.isNotEmpty()) composer.addRichParagraph(runs)
              child.select("img").forEach { img ->
                val src = img.attr("src").trim()
                resolveHtmlImage(src, baseDir, inlineImages)?.let {
                  composer.addImageBytes(it, imageName = src.substringAfterLast('/'), maxHeightPt = 280f)
                }
              }
            }
            "div", "section", "article", "main", "header", "footer", "body" -> {
              renderHtmlElementTree(composer, child, baseDir, inlineImages)
            }
            "a" -> {
              val href = child.attr("href").trim()
              if (href.startsWith("http://", true) || href.startsWith("https://", true) || href.startsWith("mailto:", true)) {
                composer.addLinkParagraph(child.text().ifBlank { href }, href)
              } else if (child.text().isNotBlank()) {
                composer.addParagraph(child.text())
              }
            }
            else -> {
              val txt = child.text().trim()
              if (txt.isNotEmpty()) composer.addParagraph(txt)
            }
          }
        }
      }
    }
  }

  private fun collectInlineRuns(
    node: Node,
    bold: Boolean = false,
    italic: Boolean = false,
    underline: Boolean = false,
    mono: Boolean = false,
    linkUrl: String? = null,
  ): List<ComposerTextRun> {
    val out = mutableListOf<ComposerTextRun>()
    when (node) {
      is TextNode -> {
        val t = node.text()
        if (t.isNotEmpty()) {
          out.add(
            ComposerTextRun(
              text = t,
              bold = bold,
              italic = italic,
              underline = underline || linkUrl != null,
              colorRgb = if (linkUrl != null) 0x1D4ED8 else null,
              fontStyle = if (mono) ComposerFontStyle.MONO else null,
              linkUrl = linkUrl,
            )
          )
        }
      }
      is Element -> {
        val tag = node.tagName().lowercase()
        if (tag == "br") {
          out.add(ComposerTextRun("\n"))
          return out
        }
        val b = bold || tag == "strong" || tag == "b"
        val i = italic || tag == "em" || tag == "i"
        val u = underline || tag == "u"
        val m = mono || tag == "code"
        val href =
          if (tag == "a") node.attr("href").trim().takeIf { it.startsWith("http", true) || it.startsWith("mailto:", true) }
          else linkUrl
        for (c in node.childNodes()) {
          out.addAll(collectInlineRuns(c, b, i, u, m, href))
        }
      }
    }
    return out
  }

  private fun resolveHtmlImage(src: String, baseDir: File?, inlineImages: Map<String, ByteArray>): ByteArray? {
    if (src.isBlank()) return null
    if (src.startsWith("cid:", ignoreCase = true)) {
      return inlineImages[src.removePrefix("cid:").removePrefix("CID:")]
    }
    if (src.startsWith("data:image/", ignoreCase = true) && src.contains("base64,", ignoreCase = true)) {
      val b64 = src.substringAfter("base64,")
      return runCatching { java.util.Base64.getDecoder().decode(b64) }.getOrNull()
    }
    inlineImages[src.substringAfterLast('/')]?.let { return it }
    if (baseDir != null) {
      val candidate = File(baseDir, src)
      if (candidate.isFile) return runCatching { candidate.readBytes() }.getOrNull()
    }
    return null
  }
}
