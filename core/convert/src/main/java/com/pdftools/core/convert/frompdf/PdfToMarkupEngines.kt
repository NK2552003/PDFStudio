package com.pdftools.core.convert.frompdf

import com.pdftools.core.convert.ConversionSummaryStats
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.HtmlExportTheme
import com.pdftools.core.convert.TextLayoutMode
import com.pdftools.core.convert.analysis.LayoutBlock
import com.pdftools.core.convert.analysis.LayoutReconstructor
import com.pdftools.core.convert.analysis.PdfContentAnalyzer
import com.pdftools.core.convert.epub.EpubAsset
import com.pdftools.core.convert.epub.EpubBookData
import com.pdftools.core.convert.epub.EpubChapter
import com.pdftools.core.convert.epub.EpubCodec
import com.pdftools.core.convert.table.PdfTableDetector
import com.pdftools.core.convert.table.RichDetectedTable
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.Base64
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * On-device PDF -> RTF, Plain Text, Semantic HTML, Markdown (with GFM tables & assets ZIP),
 * and Reflowable EPUB 3 exporters with full Unicode (Devanagari, Arabic, CJK) support.
 */
object PdfToMarkupEngines {

  // ============================================================================================
  // 1. PDF -> TEXT (Reading order or Preserve layout, UTF-8, optional page separators, OCR)
  // ============================================================================================

  suspend fun convertPdfToText(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for text extraction…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      val sb = StringBuilder()

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.08f + 0.85f * (pos.toFloat() / total), "Extracting text from page ${pageIdx + 1} of ${pd.numberOfPages}…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = false)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            if (pos > 0) sb.append("\n\n")
            if (options.textIncludePageSeparators && indices.size > 1) {
              sb.append("--- Page ${pageIdx + 1} ---\n")
            }

            val pageText =
              if (options.textLayoutMode == TextLayoutMode.PRESERVE_LAYOUT) {
                LayoutReconstructor.renderPreserveLayoutText(analysis, ocr)
              } else {
                val reconstructed = LayoutReconstructor.reconstruct(analysis, emptyList(), ocr, includeImages = false)
                reconstructed.blocks.joinToString("\n\n") { blk ->
                  when (blk) {
                    is LayoutBlock.Heading -> blk.text
                    is LayoutBlock.Paragraph -> blk.text
                    is LayoutBlock.ListItem -> "${if (blk.ordered) blk.marker else "•"} ${blk.text}"
                    is LayoutBlock.CodeBlock -> blk.code
                    is LayoutBlock.Table -> blk.table.rows.joinToString("\n") { it.joinToString("\t") }
                    is LayoutBlock.Image -> ""
                  }
                }.ifBlank { ocr?.fullText ?: analysis.rawText }
              }

            sb.append(pageText.trimEnd())
            pagesConverted++
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      outputFile.parentFile?.mkdirs()
      outputFile.writeText(sb.toString(), Charsets.UTF_8)
      onProgress(1f, "Text extraction complete")

      FromPdfResult(
        outputFile = outputFile,
        mimeType = "text/plain",
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, 0, 0, warnings.distinct()),
      )
    }

  // ============================================================================================
  // 2. PDF -> RTF (styles, paragraphs, tables, embedded images, full Unicode \uN? escaping)
  // ============================================================================================

  suspend fun convertPdfToRtf(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for RTF conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0
      var imagesExported = 0

      val rtf = StringBuilder()
      rtf.append("{\\rtf1\\ansi\\ansicpg1252\\deff0\\uc1\n")
      rtf.append("{\\fonttbl{\\f0\\fnil\\fcharset0 Arial;}{\\f1\\fmodern\\fcharset0 Courier New;}{\\f2\\froman\\fcharset0 Times New Roman;}}\n")
      rtf.append("{\\colortbl;\\red17\\green17\\blue17;\\red26\\green86\\blue219;\\red102\\green102\\blue102;}\n")

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.08f + 0.85f * (pos.toFloat() / total), "Converting page ${pageIdx + 1} to RTF…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = true)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            val pageTables = if (options.detectTables && ocr == null) PdfTableDetector.detectRichTables(analysis, pageIdx + 1) else emptyList()
            tablesFound += pageTables.size
            val reconstructed = LayoutReconstructor.reconstruct(analysis, pageTables, ocr, includeImages = true)

            if (pos > 0) rtf.append("\\page\n")

            for (block in reconstructed.blocks) {
              when (block) {
                is LayoutBlock.Heading -> {
                  val halfPt = when (block.level) {
                    1 -> 36
                    2 -> 28
                    else -> 24
                  }
                  val dir = if (block.isRtl) "\\rtlpar\\qr " else ""
                  rtf.append("\\pard$dir\\sb180\\sa80\\f0\\fs$halfPt\\b ${escapeRtfUnicode(block.text)}\\b0\\par\n")
                }
                is LayoutBlock.Paragraph -> {
                  val dir = if (block.isRtl) "\\rtlpar\\qr " else ""
                  rtf.append("\\pard$dir\\sa100\\f0\\fs22 ")
                  if (block.runs.isNotEmpty()) {
                    for (r in block.runs) {
                      val open = buildString {
                        if (r.isBold) append("\\b ")
                        if (r.isItalic) append("\\i ")
                        if (r.isUnderlined) append("\\ul ")
                      }
                      val close = buildString {
                        if (r.isUnderlined) append("\\ulnone ")
                        if (r.isItalic) append("\\i0 ")
                        if (r.isBold) append("\\b0 ")
                      }
                      rtf.append(open).append(escapeRtfUnicode(r.text)).append(close)
                    }
                  } else {
                    rtf.append(escapeRtfUnicode(block.text))
                  }
                  rtf.append("\\par\n")
                }
                is LayoutBlock.ListItem -> {
                  val prefix = if (block.ordered) "${block.marker} " else "\\bullet  "
                  rtf.append("\\pard\\li360\\sa60\\f0\\fs22 $prefix${escapeRtfUnicode(block.text)}\\par\n")
                }
                is LayoutBlock.CodeBlock -> {
                  val escaped = escapeRtfUnicode(block.code).replace("\n", "\\line ")
                  rtf.append("\\pard\\li240\\sa80\\f1\\fs18 $escaped\\par\n")
                }
                is LayoutBlock.Table -> {
                  appendRtfTable(rtf, block.table)
                }
                is LayoutBlock.Image -> {
                  val blip = if (block.image.mimeType.contains("jpeg")) "\\jpegblip" else "\\pngblip"
                  val wTwips = (block.image.width * 20f).toInt().coerceIn(800, 9000)
                  val hTwips = (block.image.height * 20f).toInt().coerceIn(600, 11000)
                  rtf.append("\\pard\\qc{\\pict$blip\\picw${block.image.pixelWidth}\\pich${block.image.pixelHeight}\\picwgoal$wTwips\\pichgoal$hTwips ")
                  rtf.append(bytesToHex(block.image.bytes))
                  rtf.append("}\\par\n")
                  imagesExported++
                }
              }
            }
            pagesConverted++
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      rtf.append("}")
      outputFile.parentFile?.mkdirs()
      outputFile.writeText(rtf.toString(), Charsets.US_ASCII)
      onProgress(1f, "RTF conversion complete")

      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/rtf",
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, tablesFound, imagesExported, warnings.distinct()),
      )
    }

  private fun appendRtfTable(sb: StringBuilder, table: RichDetectedTable) {
    val colWidth = (9000 / table.colCount.coerceAtLeast(1)).coerceAtLeast(1000)
    for (rIdx in 0 until table.rowCount) {
      sb.append("\\trowd\\trgaph108 ")
      for (cIdx in 0 until table.colCount) {
        sb.append("\\cellx${(cIdx + 1) * colWidth}")
      }
      sb.append("\n")
      val row = table.rows.getOrNull(rIdx).orEmpty()
      for (cIdx in 0 until table.colCount) {
        val txt = escapeRtfUnicode(row.getOrNull(cIdx).orEmpty())
        val bold = if (rIdx == 0) "\\b " else ""
        val boldEnd = if (rIdx == 0) "\\b0" else ""
        sb.append("\\intbl\\f0\\fs20 $bold$txt$boldEnd\\cell ")
      }
      sb.append("\\row\n")
    }
    sb.append("\\pard\\sa80\\par\n")
  }

  private fun escapeRtfUnicode(text: String): String {
    val sb = StringBuilder(text.length + 16)
    for (ch in text) {
      when {
        ch == '\\' -> sb.append("\\\\")
        ch == '{' -> sb.append("\\{")
        ch == '}' -> sb.append("\\}")
        ch == '\n' -> sb.append("\\line ")
        ch.code in 32..126 -> sb.append(ch)
        else -> {
          val signed = ch.code.toShort().toInt()
          sb.append("\\u").append(signed).append('?')
        }
      }
    }
    return sb.toString()
  }

  private fun bytesToHex(bytes: ByteArray): String {
    val hexChars = "0123456789abcdef"
    val sb = StringBuilder(bytes.size * 2)
    for (b in bytes) {
      val v = b.toInt() and 0xFF
      sb.append(hexChars[v ushr 4]).append(hexChars[v and 0x0F])
    }
    return sb.toString()
  }

  // ============================================================================================
  // 3. PDF -> HTML (semantic HTML5, tables, links, Base64 single-file or ZIP + assets, CSS themes)
  // ============================================================================================

  suspend fun convertPdfToHtml(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for HTML conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0
      var imagesExported = 0

      val body = StringBuilder()
      val extractedAssets = mutableListOf<Pair<String, ByteArray>>()
      var docTitle = inputFile.nameWithoutExtension
      var rtlDoc = false

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          docTitle = pd.documentInformation.title?.takeIf { it.isNotBlank() } ?: docTitle
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.08f + 0.84f * (pos.toFloat() / total), "Converting page ${pageIdx + 1} to HTML…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = true)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            val pageTables = if (options.detectTables && ocr == null) PdfTableDetector.detectRichTables(analysis, pageIdx + 1) else emptyList()
            tablesFound += pageTables.size
            val reconstructed = LayoutReconstructor.reconstruct(analysis, pageTables, ocr, includeImages = true)
            if (reconstructed.isPredominantlyRtl) rtlDoc = true

            body.append("  <section class=\"pdf-page\" data-page=\"${pageIdx + 1}\">\n")
            var inUl = false
            var inOl = false
            fun closeLists() {
              if (inUl) { body.append("    </ul>\n"); inUl = false }
              if (inOl) { body.append("    </ol>\n"); inOl = false }
            }

            for (block in reconstructed.blocks) {
              if (block !is LayoutBlock.ListItem) closeLists()
              when (block) {
                is LayoutBlock.Heading -> {
                  val tag = "h${block.level.coerceIn(1, 3)}"
                  val dirAttr = if (block.isRtl) " dir=\"rtl\"" else ""
                  body.append("    <$tag$dirAttr>${escapeHtml(block.text)}</$tag>\n")
                }
                is LayoutBlock.Paragraph -> {
                  val dirAttr = if (block.isRtl) " dir=\"rtl\"" else ""
                  body.append("    <p$dirAttr>")
                  if (block.runs.isNotEmpty()) {
                    for (r in block.runs) {
                      val link = analysis.links.firstOrNull { lk ->
                        val cx = r.x + r.width * 0.5f
                        cx >= lk.x - 4f && cx <= lk.x + lk.width + 4f && r.y >= lk.y - 4f && r.y <= lk.y + lk.height + 6f
                      }
                      var htmlSeg = escapeHtml(r.text)
                      if (r.isBold) htmlSeg = "<strong>$htmlSeg</strong>"
                      if (r.isItalic) htmlSeg = "<em>$htmlSeg</em>"
                      if (r.isUnderlined) htmlSeg = "<u>$htmlSeg</u>"
                      if (link != null) htmlSeg = "<a href=\"${escapeHtml(link.url)}\">$htmlSeg</a>"
                      body.append(htmlSeg)
                    }
                  } else {
                    body.append(escapeHtml(block.text))
                  }
                  body.append("</p>\n")
                }
                is LayoutBlock.ListItem -> {
                  if (block.ordered) {
                    if (inUl) { body.append("    </ul>\n"); inUl = false }
                    if (!inOl) { body.append("    <ol>\n"); inOl = true }
                  } else {
                    if (inOl) { body.append("    </ol>\n"); inOl = false }
                    if (!inUl) { body.append("    <ul>\n"); inUl = true }
                  }
                  val dirAttr = if (block.isRtl) " dir=\"rtl\"" else ""
                  body.append("      <li$dirAttr>${escapeHtml(block.text)}</li>\n")
                }
                is LayoutBlock.CodeBlock -> {
                  body.append("    <pre><code>${escapeHtml(block.code)}</code></pre>\n")
                }
                is LayoutBlock.Table -> {
                  appendHtmlTable(body, block.table)
                }
                is LayoutBlock.Image -> {
                  imagesExported++
                  val ext = if (block.image.mimeType.contains("jpeg")) "jpg" else "png"
                  if (options.htmlSingleFile) {
                    val b64 = Base64.getEncoder().encodeToString(block.image.bytes)
                    body.append("    <figure><img src=\"data:${block.image.mimeType};base64,$b64\" alt=\"Page ${pageIdx + 1} image $imagesExported\"/></figure>\n")
                  } else {
                    val rel = "images/page_${pageIdx + 1}_img_$imagesExported.$ext"
                    extractedAssets.add(rel to block.image.bytes)
                    body.append("    <figure><img src=\"$rel\" alt=\"Page ${pageIdx + 1} image $imagesExported\"/></figure>\n")
                  }
                }
              }
            }
            closeLists()
            body.append("  </section>\n")
            pagesConverted++
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      val htmlDir = if (rtlDoc) " dir=\"rtl\"" else ""
      val fullHtml =
        """<!DOCTYPE html>
<html lang="en"$htmlDir>
<head>
  <meta charset="UTF-8"/>
  <meta name="viewport" content="width=device-width, initial-scale=1.0"/>
  <title>${escapeHtml(docTitle)}</title>
  <style>
${cssForHtmlTheme(options.htmlTheme)}
  </style>
</head>
<body>
<main class="container">
$body</main>
</body>
</html>"""

      outputFile.parentFile?.mkdirs()
      val (finalFile, finalMime) =
        if (!options.htmlSingleFile && extractedAssets.isNotEmpty()) {
          val zipTarget =
            if (outputFile.extension.equals("zip", true)) outputFile
            else File(outputFile.parentFile, "${outputFile.nameWithoutExtension}.zip")
          ZipOutputStream(FileOutputStream(zipTarget)).use { zos ->
            zos.putNextEntry(ZipEntry("index.html"))
            zos.write(fullHtml.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            for ((path, bytes) in extractedAssets) {
              zos.putNextEntry(ZipEntry(path))
              zos.write(bytes)
              zos.closeEntry()
            }
          }
          zipTarget to "application/zip"
        } else {
          outputFile.writeText(fullHtml, Charsets.UTF_8)
          outputFile to "text/html"
        }

      onProgress(1f, "HTML conversion complete")
      FromPdfResult(
        outputFile = finalFile,
        mimeType = finalMime,
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, tablesFound, imagesExported, warnings.distinct()),
      )
    }

  private fun appendHtmlTable(sb: StringBuilder, table: RichDetectedTable) {
    sb.append("    <table>\n")
    val byPos = table.cells.associateBy { it.row to it.col }
    val covered = mutableSetOf<Pair<Int, Int>>()
    for (c in table.cells) {
      for (rr in c.row until c.row + c.rowSpan) {
        for (cc in c.col until c.col + c.colSpan) {
          if (rr != c.row || cc != c.col) covered.add(rr to cc)
        }
      }
    }
    for (r in 0 until table.rowCount) {
      sb.append("      <tr>")
      val tag = if (r == 0) "th" else "td"
      for (c in 0 until table.colCount) {
        if ((r to c) in covered) continue
        val cell = byPos[r to c]
        val spans = buildString {
          if (cell != null && cell.rowSpan > 1) append(" rowspan=\"${cell.rowSpan}\"")
          if (cell != null && cell.colSpan > 1) append(" colspan=\"${cell.colSpan}\"")
        }
        sb.append("<$tag$spans>${escapeHtml(cell?.text.orEmpty())}</$tag>")
      }
      sb.append("</tr>\n")
    }
    sb.append("    </table>\n")
  }

  private fun cssForHtmlTheme(theme: HtmlExportTheme): String =
    when (theme) {
      HtmlExportTheme.CLEAN ->
        """    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; line-height: 1.6; color: #1c1c1e; background: #fafafa; margin: 0; padding: 24px; }
    .container { max-width: 820px; margin: 0 auto; background: #fff; padding: 36px; border-radius: 12px; box-shadow: 0 2px 12px rgba(0,0,0,0.06); }
    table { border-collapse: collapse; width: 100%; margin: 16px 0; }
    th, td { border: 1px solid #d1d5db; padding: 8px 10px; text-align: left; }
    th { background: #f3f4f6; font-weight: 600; }
    pre { background: #f3f4f6; padding: 14px; border-radius: 8px; overflow-x: auto; }
    img { max-width: 100%; height: auto; }
    .pdf-page + .pdf-page { border-top: 1px solid #e5e7eb; margin-top: 28px; padding-top: 24px; }"""
      HtmlExportTheme.SERIF ->
        """    body { font-family: Georgia, 'Times New Roman', serif; line-height: 1.7; color: #222; background: #f8f5ef; margin: 0; padding: 24px; }
    .container { max-width: 760px; margin: 0 auto; background: #fffdf8; padding: 40px; border: 1px solid #e7dfd0; }
    table { border-collapse: collapse; width: 100%; margin: 16px 0; }
    th, td { border: 1px solid #c9bfa9; padding: 8px; text-align: left; }
    pre { background: #f2ece1; padding: 12px; overflow-x: auto; }
    img { max-width: 100%; height: auto; }"""
      HtmlExportTheme.DARK ->
        """    body { font-family: -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif; line-height: 1.6; color: #f2f2f7; background: #0f1115; margin: 0; padding: 24px; }
    .container { max-width: 820px; margin: 0 auto; background: #1c1e24; padding: 36px; border-radius: 12px; }
    a { color: #60a5fa; }
    table { border-collapse: collapse; width: 100%; margin: 16px 0; }
    th, td { border: 1px solid #374151; padding: 8px 10px; text-align: left; }
    th { background: #262933; }
    pre { background: #111318; padding: 14px; border-radius: 8px; overflow-x: auto; }
    img { max-width: 100%; height: auto; }"""
    }

  // ============================================================================================
  // 4. PDF -> MARKDOWN (headings, lists, GFM tables, fenced code blocks, images ZIP)
  // ============================================================================================

  suspend fun convertPdfToMarkdown(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for Markdown conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0
      var imagesExported = 0

      val md = StringBuilder()
      val imageAssets = mutableListOf<Pair<String, ByteArray>>()

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.08f + 0.84f * (pos.toFloat() / total), "Converting page ${pageIdx + 1} to Markdown…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = true)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            val pageTables = if (options.detectTables && ocr == null) PdfTableDetector.detectRichTables(analysis, pageIdx + 1) else emptyList()
            tablesFound += pageTables.size
            val reconstructed = LayoutReconstructor.reconstruct(analysis, pageTables, ocr, includeImages = true)

            if (pos > 0) md.append("\n---\n\n")

            var orderedNum = 0
            for (block in reconstructed.blocks) {
              when (block) {
                is LayoutBlock.Heading -> {
                  orderedNum = 0
                  val hashes = "#".repeat(block.level.coerceIn(1, 3))
                  md.append("$hashes ${block.text}\n\n")
                }
                is LayoutBlock.Paragraph -> {
                  orderedNum = 0
                  md.append("${block.text}\n\n")
                }
                is LayoutBlock.ListItem -> {
                  if (block.ordered) {
                    orderedNum++
                    md.append("$orderedNum. ${block.text}\n")
                  } else {
                    orderedNum = 0
                    md.append("- ${block.text}\n")
                  }
                }
                is LayoutBlock.CodeBlock -> {
                  orderedNum = 0
                  md.append("```\n${block.code}\n```\n\n")
                }
                is LayoutBlock.Table -> {
                  orderedNum = 0
                  appendMarkdownTable(md, block.table)
                  md.append("\n")
                }
                is LayoutBlock.Image -> {
                  orderedNum = 0
                  imagesExported++
                  val ext = if (block.image.mimeType.contains("jpeg")) "jpg" else "png"
                  val relPath = "images/page_${pageIdx + 1}_img_$imagesExported.$ext"
                  imageAssets.add(relPath to block.image.bytes)
                  md.append("![Image $imagesExported]($relPath)\n\n")
                }
              }
            }
            pagesConverted++
          }
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      val mdText = md.toString().trimEnd() + "\n"
      outputFile.parentFile?.mkdirs()

      val (finalFile, finalMime) =
        if (imageAssets.isNotEmpty() || options.bundleAsZip) {
          val zipFile =
            if (outputFile.extension.equals("zip", true)) outputFile
            else File(outputFile.parentFile, "${outputFile.nameWithoutExtension}.zip")
          ZipOutputStream(FileOutputStream(zipFile)).use { zos ->
            zos.putNextEntry(ZipEntry("${inputFile.nameWithoutExtension}.md"))
            zos.write(mdText.toByteArray(Charsets.UTF_8))
            zos.closeEntry()
            for ((path, bytes) in imageAssets) {
              zos.putNextEntry(ZipEntry(path))
              zos.write(bytes)
              zos.closeEntry()
            }
          }
          zipFile to "application/zip"
        } else {
          outputFile.writeText(mdText, Charsets.UTF_8)
          outputFile to "text/markdown"
        }

      onProgress(1f, "Markdown conversion complete")
      FromPdfResult(
        outputFile = finalFile,
        mimeType = finalMime,
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, tablesFound, imagesExported, warnings.distinct()),
      )
    }

  private fun appendMarkdownTable(sb: StringBuilder, table: RichDetectedTable) {
    if (table.rows.isEmpty() || table.colCount <= 0) return
    fun sanitizeCell(raw: String) = raw.replace("|", "\\|").replace("\n", " ").trim()
    val header = table.rows.first()
    sb.append("| ")
    for (c in 0 until table.colCount) {
      sb.append(sanitizeCell(header.getOrNull(c).orEmpty())).append(" | ")
    }
    sb.append("\n| ")
    repeat(table.colCount) { sb.append("--- | ") }
    sb.append("\n")
    for (rIdx in 1 until table.rows.size) {
      val row = table.rows[rIdx]
      sb.append("| ")
      for (c in 0 until table.colCount) {
        sb.append(sanitizeCell(row.getOrNull(c).orEmpty())).append(" | ")
      }
      sb.append("\n")
    }
  }

  // ============================================================================================
  // 5. PDF -> EPUB 3 (chapters from bookmarks or headings, TOC, cover from page 1, metadata)
  // ============================================================================================

  suspend fun convertPdfToEpub(
    inputFile: File,
    outputFile: File,
    tempDir: File,
    options: ConvertOptions,
    deps: FromPdfExecutionDeps = FromPdfExecutionDeps(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): FromPdfResult =
    withContext(Dispatchers.IO) {
      onProgress(0.04f, "Opening PDF for EPUB conversion…")
      val warnings = mutableListOf<String>()
      var pagesConverted = 0
      var pagesOcrd = 0
      var tablesFound = 0
      var imagesExported = 0

      val assets = mutableListOf<EpubAsset>()
      val chapters = mutableListOf<EpubChapter>()
      var title = inputFile.nameWithoutExtension
      var author = "Unknown"
      var detectedRtl = false

      val doc = FromPdfPipelineHelper.loadDocument(inputFile, options.password.ifBlank { null })
      var renderableFile: File = inputFile
      try {
        doc.use { pd ->
          renderableFile = FromPdfPipelineHelper.ensureRenderableFile(inputFile, pd, tempDir)
          title = pd.documentInformation.title?.takeIf { it.isNotBlank() } ?: title
          author = pd.documentInformation.author?.takeIf { it.isNotBlank() } ?: author
          val indices = FromPdfPipelineHelper.resolvePageIndices(options.pageRange, pd.numberOfPages)
          val total = indices.size.coerceAtLeast(1)

          // Extract bookmark start pages (0-based pageIndex -> chapter title)
          val bookmarkTitles = extractBookmarkStartPages(pd)

          // Render page 1 as EPUB cover image
          val firstPageIdx = indices.first()
          val firstBox = pd.getPage(firstPageIdx).let { it.cropBox ?: it.mediaBox }
          val coverRender =
            deps.rasterizer.renderPage(
              renderablePdfFile = renderableFile,
              pageIndex0 = firstPageIdx,
              pageWidthPt = firstBox.width,
              pageHeightPt = firstBox.height,
              spec = PageRenderSpec(dpi = 120, format = "jpg", jpegQuality = 82),
            )
          assets.add(EpubAsset("images/cover.jpg", "image/jpeg", coverRender.encodedBytes, isCover = true))
          imagesExported++

          var currentChapterTitle = bookmarkTitles[firstPageIdx] ?: title
          val currentBody = StringBuilder()
          val currentPlain = StringBuilder()

          fun flushChapter() {
            if (currentBody.isBlank() && currentPlain.isBlank()) return
            val dirAttr = if (detectedRtl) " dir=\"rtl\"" else ""
            val xhtml =
              """<?xml version="1.0" encoding="UTF-8"?>
<html xmlns="http://www.w3.org/1999/xhtml"$dirAttr>
  <head><title>${escapeHtml(currentChapterTitle)}</title><link rel="stylesheet" href="styles.css"/></head>
  <body>
$currentBody  </body>
</html>"""
            chapters.add(EpubChapter(currentChapterTitle, currentPlain.toString().trim(), xhtml))
            currentBody.clear()
            currentPlain.clear()
          }

          indices.forEachIndexed { pos, pageIdx ->
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.10f + 0.82f * (pos.toFloat() / total), "Building EPUB from page ${pageIdx + 1} of ${pd.numberOfPages}…")

            val analysis = PdfContentAnalyzer.analyzePage(pd, pageIdx, extractImages = true)
            val ocr = FromPdfPipelineHelper.maybeRunOcrForPage(analysis, renderableFile, options, deps, warnings)
            if (ocr != null) pagesOcrd++

            val pageTables = if (options.detectTables && ocr == null) PdfTableDetector.detectRichTables(analysis, pageIdx + 1) else emptyList()
            tablesFound += pageTables.size
            val reconstructed = LayoutReconstructor.reconstruct(analysis, pageTables, ocr, includeImages = true)
            if (reconstructed.isPredominantlyRtl) detectedRtl = true

            // Split chapter on PDF bookmark boundary
            val bmTitle = bookmarkTitles[pageIdx]
            if (bmTitle != null && pos > 0) {
              flushChapter()
              currentChapterTitle = bmTitle
            }

            for (block in reconstructed.blocks) {
              when (block) {
                is LayoutBlock.Heading -> {
                  if (block.level == 1 && currentBody.isNotEmpty() && bookmarkTitles.isEmpty()) {
                    flushChapter()
                    currentChapterTitle = block.text
                  } else if (currentBody.isEmpty() && bmTitle == null && block.level == 1) {
                    currentChapterTitle = block.text
                  }
                  val tag = "h${block.level.coerceIn(1, 3)}"
                  currentBody.append("    <$tag>${escapeHtml(block.text)}</$tag>\n")
                  currentPlain.append(block.text).append('\n')
                }
                is LayoutBlock.Paragraph -> {
                  currentBody.append("    <p>${escapeHtml(block.text)}</p>\n")
                  currentPlain.append(block.text).append('\n')
                }
                is LayoutBlock.ListItem -> {
                  val prefix = if (block.ordered) "${block.marker} " else "• "
                  currentBody.append("    <p>$prefix${escapeHtml(block.text)}</p>\n")
                  currentPlain.append("$prefix${block.text}\n")
                }
                is LayoutBlock.CodeBlock -> {
                  currentBody.append("    <pre><code>${escapeHtml(block.code)}</code></pre>\n")
                  currentPlain.append(block.code).append('\n')
                }
                is LayoutBlock.Table -> {
                  appendHtmlTable(currentBody, block.table)
                  currentPlain.append(block.table.rows.joinToString("\n") { it.joinToString(" | ") }).append('\n')
                }
                is LayoutBlock.Image -> {
                  imagesExported++
                  val ext = if (block.image.mimeType.contains("jpeg")) "jpg" else "png"
                  val href = "images/img_$imagesExported.$ext"
                  assets.add(EpubAsset(href, block.image.mimeType, block.image.bytes, isCover = false))
                  currentBody.append("    <p><img src=\"$href\" alt=\"Illustration $imagesExported\"/></p>\n")
                }
              }
            }
            pagesConverted++
          }
          flushChapter()
        }
      } finally {
        if (renderableFile !== inputFile) runCatching { renderableFile.delete() }
      }

      if (chapters.isEmpty()) {
        chapters.add(EpubChapter(title, "Empty document", ""))
      }

      onProgress(0.95f, "Packaging EPUB 3 archive…")
      outputFile.parentFile?.mkdirs()
      FileOutputStream(outputFile).use { fos ->
        EpubCodec.write(
          EpubBookData(
            title = title,
            author = author,
            chapters = chapters,
            assets = assets,
          ),
          fos,
        )
      }
      onProgress(1f, "EPUB conversion complete")

      FromPdfResult(
        outputFile = outputFile,
        mimeType = "application/epub+zip",
        stats = ConversionSummaryStats(pagesConverted, pagesOcrd, tablesFound, imagesExported, warnings.distinct()),
      )
    }

  private fun extractBookmarkStartPages(doc: PDDocument): Map<Int, String> {
    val map = linkedMapOf<Int, String>()
    runCatching {
      val root = doc.documentCatalog?.documentOutline ?: return@runCatching
      var node = root.firstChild
      while (node != null) {
        val title = node.title?.trim().orEmpty()
        val page =
          runCatching { node.findDestinationPage(doc) }.getOrNull()
            ?: (node.destination as? PDPageDestination)?.page
        val idx = if (page != null) doc.pages.indexOf(page) else -1
        if (idx >= 0 && title.isNotBlank() && !map.containsKey(idx)) {
          map[idx] = title
        }
        node = node.nextSibling
      }
    }
    return map
  }

  private fun escapeHtml(raw: String): String =
    raw.replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")
}
