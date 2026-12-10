package com.pdftools.core.pdf

import android.content.Context
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDFont
import com.tom_roush.pdfbox.pdmodel.font.PDType0Font
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDBorderStyleDictionary
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import java.io.ByteArrayInputStream
import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.util.Calendar
import kotlin.math.max
import kotlin.math.min

enum class ComposerPageSize(
  val label: String,
  val widthPt: Float,
  val heightPt: Float,
) {
  A3("A3", 841.89f, 1190.55f),
  A4("A4", 595.28f, 841.89f),
  A5("A5", 419.53f, 595.28f),
  A6("A6", 297.64f, 419.53f),
  LETTER("Letter", 612f, 792f),
  LEGAL("Legal", 612f, 1008f),
  CUSTOM("Custom", 595.28f, 841.89f),
}

enum class ComposerOrientation(val label: String) {
  PORTRAIT("Portrait"),
  LANDSCAPE("Landscape"),
  AUTO("Auto"),
}

enum class ComposerFitMode(val label: String) {
  FIT("Fit"),
  FILL("Fill"),
  ORIGINAL("Original"),
}

enum class ComposerAlign(val label: String) {
  LEFT("Left"),
  CENTER("Center"),
  RIGHT("Right"),
}

enum class ComposerFontStyle {
  SANS,
  SERIF,
  MONO,
}

data class PageSetupConfig(
  val pageSize: ComposerPageSize = ComposerPageSize.A4,
  val customWidthMm: Float = 210f,
  val customHeightMm: Float = 297f,
  val orientation: ComposerOrientation = ComposerOrientation.PORTRAIT,
  val marginTopMm: Float = 16f,
  val marginBottomMm: Float = 16f,
  val marginLeftMm: Float = 16f,
  val marginRightMm: Float = 16f,
  val imageQuality: Int = 85,
  val fitMode: ComposerFitMode = ComposerFitMode.FIT,
  val showPageNumbers: Boolean = false,
  val headerText: String = "",
  val footerText: String = "",
) {
  companion object {
    const val MM_TO_PT = 72f / 25.4f
  }

  fun toPdRectangle(preferLandscape: Boolean = false): PDRectangle {
    val baseW =
      if (pageSize == ComposerPageSize.CUSTOM) (customWidthMm.coerceIn(40f, 1500f) * MM_TO_PT)
      else pageSize.widthPt
    val baseH =
      if (pageSize == ComposerPageSize.CUSTOM) (customHeightMm.coerceIn(40f, 1500f) * MM_TO_PT)
      else pageSize.heightPt
    val isLandscape =
      when (orientation) {
        ComposerOrientation.LANDSCAPE -> true
        ComposerOrientation.PORTRAIT -> false
        ComposerOrientation.AUTO -> preferLandscape
      }
    return if (isLandscape && baseH > baseW) PDRectangle(baseH, baseW)
    else if (!isLandscape && baseW > baseH) PDRectangle(baseH, baseW)
    else PDRectangle(baseW, baseH)
  }

  val marginTopPt: Float get() = marginTopMm.coerceIn(0f, 80f) * MM_TO_PT
  val marginBottomPt: Float get() = marginBottomMm.coerceIn(0f, 80f) * MM_TO_PT
  val marginLeftPt: Float get() = marginLeftMm.coerceIn(0f, 80f) * MM_TO_PT
  val marginRightPt: Float get() = marginRightMm.coerceIn(0f, 80f) * MM_TO_PT
}

data class ComposerMetadata(
  val title: String = "",
  val author: String = "",
  val subject: String = "",
  val creator: String = "PDF Tools",
  val keywords: String = "",
)

data class ComposerTextStyle(
  val fontSize: Float = 11f,
  val bold: Boolean = false,
  val italic: Boolean = false,
  val underline: Boolean = false,
  val colorRgb: Int = 0x1A1D24,
  val fontStyle: ComposerFontStyle = ComposerFontStyle.SANS,
  val align: ComposerAlign = ComposerAlign.LEFT,
  val lineHeightMultiplier: Float = 1.38f,
)

data class ComposerTextRun(
  val text: String,
  val bold: Boolean = false,
  val italic: Boolean = false,
  val underline: Boolean = false,
  val colorRgb: Int? = null,
  val fontSize: Float? = null,
  val fontStyle: ComposerFontStyle? = null,
  val linkUrl: String? = null,
)

data class ComposerTableOptions(
  val showGridLines: Boolean = true,
  val repeatHeaderRow: Boolean = true,
  val headerBackgroundRgb: Int = 0xEAEFF7,
  val borderColorRgb: Int = 0xC8D1DF,
  val fontSize: Float = 9.5f,
  val cellPaddingPt: Float = 4.5f,
  val columnWeights: List<Float>? = null,
)

/**
 * Loads bundled Noto Sans + Devanagari + Arabic + CJK TrueType font bytes from Android assets
 * or filesystem fallback (for pure JVM unit tests) so non-Latin scripts render reliably.
 */
object UnicodeFontLoader {
  private const val ASSET_PREFIX = "fonts/"
  private const val FONT_LATIN = "noto_sans.ttf"
  private const val FONT_DEVANAGARI = "noto_sans_devanagari.ttf"
  private const val FONT_ARABIC = "noto_sans_arabic.ttf"
  private const val FONT_CJK = "noto_sans_jp.ttf"

  @Volatile private var cachedBytes: Map<String, ByteArray>? = null

  fun loadFontBytes(context: Context?): Map<String, ByteArray> {
    cachedBytes?.let { if (it.isNotEmpty()) return it }
    val result = linkedMapOf<String, ByteArray>()
    val names = listOf(FONT_LATIN, FONT_DEVANAGARI, FONT_ARABIC, FONT_CJK)
    for (name in names) {
      val bytes = readAssetOrDisk(context, name)
      if (bytes != null && bytes.isNotEmpty()) {
        result[name] = bytes
      }
    }
    if (result.isNotEmpty()) {
      cachedBytes = result
    }
    return result
  }

  private fun readAssetOrDisk(context: Context?, fileName: String): ByteArray? {
    if (context != null) {
      runCatching {
        return context.assets.open("$ASSET_PREFIX$fileName").use { it.readBytes() }
      }
    }
    // JVM unit-test lookup across module working directories
    val cwd = File(System.getProperty("user.dir") ?: ".")
    val candidates =
      listOf(
        File(cwd, "core/pdf/src/main/assets/fonts/$fileName"),
        File(cwd, "src/main/assets/fonts/$fileName"),
        File(cwd.parentFile ?: cwd, "core/pdf/src/main/assets/fonts/$fileName"),
        File(cwd.parentFile?.parentFile ?: cwd, "core/pdf/src/main/assets/fonts/$fileName"),
      )
    val found = candidates.firstOrNull { it.isFile && it.length() > 1000L }
    return found?.readBytes()
  }

  internal fun detectScriptKey(ch: Char): String {
    val code = ch.code
    return when {
      code in 0x0900..0x097F || code in 0xA8E0..0xA8FF -> FONT_DEVANAGARI
      code in 0x0600..0x06FF || code in 0x0750..0x077F || code in 0xFB50..0xFDFF || code in 0xFE70..0xFEFF -> FONT_ARABIC
      code in 0x3000..0x30FF || code in 0x4E00..0x9FFF || code in 0x3400..0x4DBF || code in 0xAC00..0xD7AF || code in 0xFF00..0xFFEF -> FONT_CJK
      else -> FONT_LATIN
    }
  }

  internal fun isRtlChar(ch: Char): Boolean {
    val dir = Character.getDirectionality(ch)
    return dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT ||
      dir == Character.DIRECTIONALITY_RIGHT_TO_LEFT_ARABIC
  }

  internal fun hasRtl(text: String): Boolean = text.any { isRtlChar(it) }

  internal const val KEY_LATIN = FONT_LATIN
  internal const val KEY_DEVANAGARI = FONT_DEVANAGARI
  internal const val KEY_ARABIC = FONT_ARABIC
  internal const val KEY_CJK = FONT_CJK
}

/**
 * Shared PDF-writing layer built on PDFBox-Android (zero java.awt dependencies on ART):
 * - Automatic pagination, page sizes, orientations, and margins
 * - Bundled Noto Sans + Devanagari + Arabic + CJK TrueType font embedding with script fallback
 * - Rich wrapped text, headings with PDF outline bookmarks, lists, clickable links, tables, images,
 *   and headers/footers/page numbers.
 */
class PdfComposer(
  private val setup: PageSetupConfig = PageSetupConfig(),
  private val metadata: ComposerMetadata = ComposerMetadata(),
  context: Context? = null,
) : Closeable {

  private val document: PDDocument = PDDocument(MemoryUsageSetting.setupTempFileOnly())
  private val fontBytesMap: Map<String, ByteArray> = UnicodeFontLoader.loadFontBytes(context)
  private val loadedType0Fonts = mutableMapOf<String, PDType0Font>()

  private var currentPage: PDPage? = null
  private var currentStream: PDPageContentStream? = null
  private var currentPageIndex: Int = -1
  private var cursorY: Float = 0f
  private var pageWidth: Float = 0f
  private var pageHeight: Float = 0f

  private val bookmarks = mutableListOf<BookmarkEntry>()
  private var closed = false

  private data class BookmarkEntry(
    val title: String,
    val level: Int,
    val pageIndex: Int,
    val topY: Float,
  )

  private data class StyledSegment(
    val text: String,
    val font: PDFont,
    val fontSize: Float,
    val bold: Boolean,
    val italic: Boolean,
    val underline: Boolean,
    val colorRgb: Int,
    val linkUrl: String?,
  )

  init {
    applyMetadata(metadata)
    startNewPage()
  }

  private fun applyMetadata(meta: ComposerMetadata) {
    val info = PDDocumentInformation()
    if (meta.title.isNotBlank()) info.title = meta.title
    if (meta.author.isNotBlank()) info.author = meta.author
    if (meta.subject.isNotBlank()) info.subject = meta.subject
    if (meta.creator.isNotBlank()) info.creator = meta.creator
    if (meta.keywords.isNotBlank()) info.keywords = meta.keywords
    info.creationDate = Calendar.getInstance()
    document.documentInformation = info
  }

  val pageCount: Int get() = document.numberOfPages

  val contentWidth: Float
    get() = (pageWidth - setup.marginLeftPt - setup.marginRightPt).coerceAtLeast(72f)

  val usableBottomY: Float
    get() = setup.marginBottomPt + if (setup.showPageNumbers || setup.footerText.isNotBlank()) 16f else 0f

  val usableTopY: Float
    get() = pageHeight - setup.marginTopPt - if (setup.headerText.isNotBlank()) 16f else 0f

  fun startNewPage(customRect: PDRectangle? = null, preferLandscape: Boolean = false) {
    closeActiveStream()
    val rect = customRect ?: setup.toPdRectangle(preferLandscape = preferLandscape)
    val page = PDPage(rect)
    document.addPage(page)
    currentPage = page
    currentPageIndex = document.numberOfPages - 1
    pageWidth = rect.width
    pageHeight = rect.height
    currentStream = PDPageContentStream(document, page, PDPageContentStream.AppendMode.OVERWRITE, true)
    cursorY = usableTopY
  }

  private fun closeActiveStream() {
    runCatching { currentStream?.close() }
    currentStream = null
  }

  private fun ensureSpace(heightNeeded: Float) {
    if (cursorY - heightNeeded < usableBottomY && cursorY < usableTopY - 4f) {
      startNewPage()
    }
  }

  fun addSpacer(heightPt: Float) {
    if (heightPt <= 0f) return
    cursorY -= heightPt
    if (cursorY < usableBottomY) {
      startNewPage()
    }
  }

  fun addHorizontalRule(colorRgb: Int = 0xD0D7E2, thicknessPt: Float = 0.75f, spacingPt: Float = 8f) {
    ensureSpace(spacingPt * 2 + thicknessPt)
    val cs = currentStream ?: return
    val y = cursorY - spacingPt
    setStrokeColor(cs, colorRgb)
    cs.setLineWidth(thicknessPt)
    cs.moveTo(setup.marginLeftPt, y)
    cs.lineTo(pageWidth - setup.marginRightPt, y)
    cs.stroke()
    cursorY = y - spacingPt
  }

  fun addHeading(
    text: String,
    level: Int = 1,
    addBookmark: Boolean = true,
    colorRgb: Int = 0x111827,
    align: ComposerAlign = ComposerAlign.LEFT,
  ) {
    val clean = text.trim()
    if (clean.isEmpty()) return
    val size =
      when (level.coerceIn(1, 3)) {
        1 -> 20f
        2 -> 15.5f
        else -> 13f
      }
    val topSpace = if (cursorY >= usableTopY - 4f) 0f else (22f - level * 4f).coerceAtLeast(8f)
    val approxHeight = size * 1.5f + topSpace
    ensureSpace(approxHeight)
    cursorY -= topSpace
    if (addBookmark) {
      bookmarks.add(BookmarkEntry(title = clean, level = level.coerceIn(1, 3), pageIndex = currentPageIndex, topY = cursorY))
    }
    addParagraph(
      text = clean,
      style = ComposerTextStyle(fontSize = size, bold = true, colorRgb = colorRgb, align = align, lineHeightMultiplier = 1.3f),
      spaceAfterPt = 6f,
    )
  }

  fun addBookmark(title: String, level: Int = 1) {
    if (title.isBlank()) return
    bookmarks.add(BookmarkEntry(title = title.trim(), level = level.coerceIn(1, 3), pageIndex = currentPageIndex, topY = cursorY))
  }

  fun addParagraph(
    text: String,
    style: ComposerTextStyle = ComposerTextStyle(),
    spaceAfterPt: Float = 6f,
    indentLeftPt: Float = 0f,
  ) {
    if (text.isEmpty()) {
      addSpacer(style.fontSize * 0.7f)
      return
    }
    addRichParagraph(
      runs = listOf(
        ComposerTextRun(
          text = text,
          bold = style.bold,
          italic = style.italic,
          underline = style.underline,
          colorRgb = style.colorRgb,
          fontSize = style.fontSize,
          fontStyle = style.fontStyle,
        )
      ),
      baseStyle = style,
      spaceAfterPt = spaceAfterPt,
      indentLeftPt = indentLeftPt,
    )
  }

  fun addBulletItem(
    text: String,
    bullet: String = "•",
    style: ComposerTextStyle = ComposerTextStyle(),
    indentLevel: Int = 0,
  ) {
    val indent = 14f + (indentLevel.coerceIn(0, 4) * 14f)
    addParagraph(
      text = "$bullet  $text",
      style = style,
      spaceAfterPt = 4f,
      indentLeftPt = indent,
    )
  }

  fun addLinkParagraph(
    label: String,
    url: String,
    fontSize: Float = 11f,
    align: ComposerAlign = ComposerAlign.LEFT,
  ) {
    addRichParagraph(
      runs = listOf(
        ComposerTextRun(
          text = label.ifBlank { url },
          underline = true,
          colorRgb = 0x1D4ED8,
          fontSize = fontSize,
          linkUrl = url,
        )
      ),
      baseStyle = ComposerTextStyle(fontSize = fontSize, align = align, colorRgb = 0x1D4ED8),
      spaceAfterPt = 5f,
    )
  }

  fun addCodeBlock(code: String, fontSize: Float = 9f) {
    val lines = code.replace("\r\n", "\n").replace("\r", "\n").split("\n")
    val lineHeight = fontSize * 1.38f
    val pad = 8f
    val maxWidth = (contentWidth - pad * 2).coerceAtLeast(60f)

    // Wrap long code lines cleanly
    val wrappedLines = mutableListOf<String>()
    val monoFont = resolveStandardOrUnicodeFont("A", ComposerFontStyle.MONO, bold = false, italic = false)
    for (rawLine in lines) {
      val expanded = rawLine.replace("\t", "    ")
      if (expanded.isEmpty()) {
        wrappedLines.add("")
      } else {
        wrappedLines.addAll(wrapPlainString(expanded, monoFont, fontSize, maxWidth))
      }
    }

    var idx = 0
    while (idx < wrappedLines.size) {
      val avail = (cursorY - usableBottomY - pad * 2).coerceAtLeast(lineHeight)
      val linesFit = max(1, (avail / lineHeight).toInt())
      val chunk = wrappedLines.subList(idx, min(wrappedLines.size, idx + linesFit))
      val boxHeight = chunk.size * lineHeight + pad * 2
      ensureSpace(boxHeight)

      val cs = currentStream ?: break
      val boxBottom = cursorY - boxHeight
      setFillColor(cs, 0xF3F4F6)
      cs.addRect(setup.marginLeftPt, boxBottom, contentWidth, boxHeight)
      cs.fill()
      setStrokeColor(cs, 0xDCE1EB)
      cs.setLineWidth(0.5f)
      cs.addRect(setup.marginLeftPt, boxBottom, contentWidth, boxHeight)
      cs.stroke()

      var lineY = cursorY - pad - fontSize
      for (codeLine in chunk) {
        if (codeLine.isNotEmpty()) {
          val segs = splitIntoScriptSegments(
            ComposerTextRun(text = codeLine, fontStyle = ComposerFontStyle.MONO, fontSize = fontSize, colorRgb = 0x1F2937),
            ComposerTextStyle(fontSize = fontSize, fontStyle = ComposerFontStyle.MONO, colorRgb = 0x1F2937),
          )
          drawLineSegments(cs, segs, setup.marginLeftPt + pad, lineY)
        }
        lineY -= lineHeight
      }
      cursorY = boxBottom - 8f
      idx += chunk.size
      if (idx < wrappedLines.size) startNewPage()
    }
  }

  fun addRichParagraph(
    runs: List<ComposerTextRun>,
    baseStyle: ComposerTextStyle = ComposerTextStyle(),
    spaceAfterPt: Float = 6f,
    indentLeftPt: Float = 0f,
  ) {
    if (runs.isEmpty()) return
    val maxWidth = (contentWidth - indentLeftPt).coerceAtLeast(48f)

    // Split by explicit newlines first
    val logicalLines = mutableListOf<List<ComposerTextRun>>()
    var acc = mutableListOf<ComposerTextRun>()
    for (run in runs) {
      val normalized = run.text.replace("\r\n", "\n").replace("\r", "\n")
      val parts = normalized.split("\n")
      parts.forEachIndexed { idx, part ->
        if (part.isNotEmpty()) {
          acc.add(run.copy(text = part))
        }
        if (idx < parts.lastIndex) {
          logicalLines.add(acc)
          acc = mutableListOf()
        }
      }
    }
    if (acc.isNotEmpty() || logicalLines.isEmpty()) {
      logicalLines.add(acc)
    }

    for (logical in logicalLines) {
      if (logical.isEmpty()) {
        addSpacer(baseStyle.fontSize * 0.8f)
        continue
      }
      val allSegments = logical.flatMap { splitIntoScriptSegments(it, baseStyle) }
      val wrappedVisualLines = wrapSegments(allSegments, maxWidth)
      for (visualLine in wrappedVisualLines) {
        val maxFontSize = visualLine.maxOfOrNull { it.fontSize } ?: baseStyle.fontSize
        val lineHeight = maxFontSize * baseStyle.lineHeightMultiplier
        ensureSpace(lineHeight)
        val cs = currentStream ?: return
        val baselineY = cursorY - maxFontSize
        val lineWidth = visualLine.sumOf { measureWidth(it.font, it.text, it.fontSize).toDouble() }.toFloat()
        val isRtlLine = visualLine.any { UnicodeFontLoader.hasRtl(it.text) }
        val startX =
          when {
            baseStyle.align == ComposerAlign.CENTER ->
              setup.marginLeftPt + indentLeftPt + ((maxWidth - lineWidth) / 2f).coerceAtLeast(0f)
            baseStyle.align == ComposerAlign.RIGHT || (baseStyle.align == ComposerAlign.LEFT && isRtlLine) ->
              setup.marginLeftPt + indentLeftPt + (maxWidth - lineWidth).coerceAtLeast(0f)
            else -> setup.marginLeftPt + indentLeftPt
          }
        drawLineSegments(cs, visualLine, startX, baselineY)
        cursorY -= lineHeight
      }
    }
    if (spaceAfterPt > 0f) {
      cursorY -= spaceAfterPt
    }
  }

  /**
   * Draws an image from encoded JPEG/PNG bytes scaled according to [fitMode] or explicit max bounds.
   */
  fun addImageBytes(
    imageBytes: ByteArray,
    imageName: String = "img",
    maxHeightPt: Float? = null,
    fitMode: ComposerFitMode = setup.fitMode,
    align: ComposerAlign = ComposerAlign.CENTER,
    spaceAfterPt: Float = 8f,
  ) {
    if (imageBytes.isEmpty()) return
    val pdImage = createPdImage(imageBytes, imageName) ?: return
    val imgW = pdImage.width.toFloat().coerceAtLeast(1f)
    val imgH = pdImage.height.toFloat().coerceAtLeast(1f)

    val maxW = contentWidth
    val fullPageH = (usableTopY - usableBottomY).coerceAtLeast(72f)
    val targetMaxH = (maxHeightPt ?: fullPageH).coerceAtMost(fullPageH)

    var drawW: Float
    var drawH: Float
    when (fitMode) {
      ComposerFitMode.ORIGINAL -> {
        drawW = imgW * 0.75f
        drawH = imgH * 0.75f
        if (drawW > maxW || drawH > targetMaxH) {
          val scale = min(maxW / drawW, targetMaxH / drawH)
          drawW *= scale
          drawH *= scale
        }
      }
      ComposerFitMode.FILL -> {
        val scale = max(maxW / imgW, targetMaxH / imgH)
        drawW = (imgW * scale).coerceAtMost(maxW)
        drawH = (imgH * scale).coerceAtMost(targetMaxH)
      }
      ComposerFitMode.FIT -> {
        val scale = min(maxW / imgW, targetMaxH / imgH)
        drawW = imgW * scale
        drawH = imgH * scale
      }
    }

    ensureSpace(drawH)
    val cs = currentStream ?: return
    val x =
      when (align) {
        ComposerAlign.LEFT -> setup.marginLeftPt
        ComposerAlign.RIGHT -> pageWidth - setup.marginRightPt - drawW
        ComposerAlign.CENTER -> setup.marginLeftPt + ((contentWidth - drawW) / 2f).coerceAtLeast(0f)
      }
    val y = cursorY - drawH
    cs.drawImage(pdImage, x, y, drawW, drawH)
    cursorY = y - spaceAfterPt
  }

  /**
   * Draws a full-page image onto a dedicated page sized according to [setup] (with Auto orientation).
   */
  fun addFullPageImage(
    imageBytes: ByteArray,
    imageName: String = "page_img",
    fitMode: ComposerFitMode = setup.fitMode,
    startNew: Boolean = true,
  ) {
    if (imageBytes.isEmpty()) return
    val pdImage = createPdImage(imageBytes, imageName) ?: return
    val imgW = pdImage.width.toFloat().coerceAtLeast(1f)
    val imgH = pdImage.height.toFloat().coerceAtLeast(1f)
    if (startNew) {
      startNewPage(preferLandscape = imgW > imgH)
    }
    val availW = contentWidth
    val availH = (usableTopY - usableBottomY).coerceAtLeast(72f)
    val cs = currentStream ?: return

    when (fitMode) {
      ComposerFitMode.ORIGINAL -> {
        var drawW = imgW * 0.75f
        var drawH = imgH * 0.75f
        val scale = min(1f, min(availW / drawW, availH / drawH))
        drawW *= scale
        drawH *= scale
        val x = setup.marginLeftPt + (availW - drawW) / 2f
        val y = usableBottomY + (availH - drawH) / 2f
        cs.drawImage(pdImage, x, y, drawW, drawH)
      }
      ComposerFitMode.FILL -> {
        val scale = max(availW / imgW, availH / imgH)
        val drawW = imgW * scale
        val drawH = imgH * scale
        val x = setup.marginLeftPt + (availW - drawW) / 2f
        val y = usableBottomY + (availH - drawH) / 2f
        cs.saveGraphicsState()
        cs.addRect(setup.marginLeftPt, usableBottomY, availW, availH)
        cs.clip()
        cs.drawImage(pdImage, x, y, drawW, drawH)
        cs.restoreGraphicsState()
      }
      ComposerFitMode.FIT -> {
        val scale = min(availW / imgW, availH / imgH)
        val drawW = imgW * scale
        val drawH = imgH * scale
        val x = setup.marginLeftPt + (availW - drawW) / 2f
        val y = usableBottomY + (availH - drawH) / 2f
        cs.drawImage(pdImage, x, y, drawW, drawH)
      }
    }
    cursorY = usableBottomY
  }

  /**
   * Draws a multi-row table with automatic wrapping, pagination, gridlines, and optional repeating header row.
   */
  fun addTable(
    rows: List<List<String>>,
    options: ComposerTableOptions = ComposerTableOptions(),
    hasHeaderRow: Boolean = true,
  ) {
    if (rows.isEmpty()) return
    val colCount = rows.maxOfOrNull { it.size }?.coerceAtLeast(1) ?: return
    val weights =
      if (options.columnWeights != null && options.columnWeights.size == colCount) {
        options.columnWeights
      } else {
        List(colCount) { 1f }
      }
    val totalWeight = weights.sum().coerceAtLeast(1f)
    val colWidths = weights.map { (it / totalWeight) * contentWidth }

    val lineHeight = options.fontSize * 1.32f
    val pad = options.cellPaddingPt
    val headerRow = if (hasHeaderRow) rows.first() else null

    fun prepareRow(cells: List<String>, isHeader: Boolean): Pair<List<List<List<StyledSegment>>>, Float> {
      val style = ComposerTextStyle(fontSize = options.fontSize, bold = isHeader, colorRgb = 0x111827)
      var maxLines = 1
      val wrappedCells =
        (0 until colCount).map { c ->
          val raw = cells.getOrElse(c) { "" }.trim()
          val cellWidth = (colWidths[c] - pad * 2).coerceAtLeast(18f)
          if (raw.isEmpty()) {
            emptyList()
          } else {
            val segs = splitIntoScriptSegments(ComposerTextRun(text = raw, bold = isHeader, fontSize = options.fontSize), style)
            val lines = wrapSegments(segs, cellWidth)
            if (lines.size > maxLines) maxLines = lines.size
            lines
          }
        }
      val rowHeight = maxLines * lineHeight + pad * 2
      return wrappedCells to rowHeight
    }

    fun drawRow(cells: List<String>, isHeader: Boolean) {
      val (wrappedCells, rowHeight) = prepareRow(cells, isHeader)
      val cs = currentStream ?: return
      val rowBottom = cursorY - rowHeight

      if (isHeader) {
        setFillColor(cs, options.headerBackgroundRgb)
        cs.addRect(setup.marginLeftPt, rowBottom, contentWidth, rowHeight)
        cs.fill()
      }

      var x = setup.marginLeftPt
      for (c in 0 until colCount) {
        val w = colWidths[c]
        if (options.showGridLines) {
          setStrokeColor(cs, options.borderColorRgb)
          cs.setLineWidth(0.5f)
          cs.addRect(x, rowBottom, w, rowHeight)
          cs.stroke()
        }
        val lines = wrappedCells[c]
        var textY = cursorY - pad - options.fontSize
        for (line in lines) {
          drawLineSegments(cs, line, x + pad, textY)
          textY -= lineHeight
        }
        x += w
      }
      cursorY = rowBottom
    }

    rows.forEachIndexed { rowIdx, row ->
      val isHeader = hasHeaderRow && rowIdx == 0
      val (_, rowHeight) = prepareRow(row, isHeader)
      if (cursorY - rowHeight < usableBottomY && cursorY < usableTopY - 4f) {
        startNewPage()
        if (options.repeatHeaderRow && headerRow != null && !isHeader) {
          drawRow(headerRow, isHeader = true)
        }
      }
      drawRow(row, isHeader = isHeader)
    }
    cursorY -= 8f
  }

  fun saveTo(outputFile: File): File {
    closeActiveStream()
    stampHeadersFootersAndPageNumbers()
    writeOutlines()
    outputFile.parentFile?.mkdirs()
    document.save(outputFile)
    close()
    return outputFile
  }

  override fun close() {
    if (closed) return
    closed = true
    closeActiveStream()
    runCatching { document.close() }
  }

  private fun stampHeadersFootersAndPageNumbers() {
    if (!setup.showPageNumbers && setup.headerText.isBlank() && setup.footerText.isBlank()) return
    val total = document.numberOfPages
    val font = resolveStandardOrUnicodeFont("1", ComposerFontStyle.SANS, bold = false, italic = false)
    val fontSize = 8.5f
    for (i in 0 until total) {
      val page = document.getPage(i)
      val box = page.mediaBox
      PDPageContentStream(document, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
        setFillColor(cs, 0x6B7280)
        if (setup.headerText.isNotBlank()) {
          val text = setup.headerText
          val y = box.height - (setup.marginTopPt * 0.65f).coerceAtLeast(14f)
          drawSimpleSafeText(cs, font, fontSize, setup.marginLeftPt, y, text)
        }
        if (setup.footerText.isNotBlank()) {
          val y = (setup.marginBottomPt * 0.45f).coerceAtLeast(12f)
          drawSimpleSafeText(cs, font, fontSize, setup.marginLeftPt, y, setup.footerText)
        }
        if (setup.showPageNumbers) {
          val label = "${i + 1} / $total"
          val w = measureWidth(font, label, fontSize)
          val x =
            if (setup.footerText.isBlank()) (box.width - w) / 2f
            else box.width - setup.marginRightPt - w
          val y = (setup.marginBottomPt * 0.45f).coerceAtLeast(12f)
          drawSimpleSafeText(cs, font, fontSize, x, y, label)
        }
      }
    }
  }

  private fun writeOutlines() {
    if (bookmarks.isEmpty()) return
    val outline = PDDocumentOutline()
    document.documentCatalog.documentOutline = outline
    var lastL1: PDOutlineItem? = null
    var lastL2: PDOutlineItem? = null
    for (b in bookmarks) {
      if (b.pageIndex !in 0 until document.numberOfPages) continue
      val dest = PDPageXYZDestination().apply {
        page = document.getPage(b.pageIndex)
        top = b.topY.toInt()
      }
      val item = PDOutlineItem().apply {
        title = b.title.take(120)
        destination = dest
      }
      when {
        b.level <= 1 || lastL1 == null -> {
          outline.addLast(item)
          lastL1 = item
          lastL2 = null
        }
        b.level == 2 || lastL2 == null -> {
          lastL1.addLast(item)
          lastL2 = item
        }
        else -> {
          lastL2.addLast(item)
        }
      }
    }
  }

  // --- Font loading, script segmentation, wrapping, and drawing ---

  private fun getOrLoadUnicodeFont(scriptKey: String): PDType0Font? {
    loadedType0Fonts[scriptKey]?.let { return it }
    val bytes = fontBytesMap[scriptKey] ?: fontBytesMap[UnicodeFontLoader.KEY_LATIN] ?: return null
    return runCatching {
      PDType0Font.load(document, ByteArrayInputStream(bytes), true).also {
        loadedType0Fonts[scriptKey] = it
      }
    }.getOrNull()
  }

  private fun resolveStandardOrUnicodeFont(
    sample: String,
    fontStyle: ComposerFontStyle,
    bold: Boolean,
    italic: Boolean,
  ): PDFont {
    val needsUnicode = sample.any { it.code > 0x00FF }
    if (needsUnicode) {
      val firstNonAscii = sample.firstOrNull { it.code > 0x00FF } ?: 'A'
      val scriptKey = UnicodeFontLoader.detectScriptKey(firstNonAscii)
      getOrLoadUnicodeFont(scriptKey)?.let { return it }
    }
    // Prefer bundled Noto Sans for Latin SANS regular so mixed Unicode lines share metrics cleanly,
    // while using crisp standard Type1 bold/italic/serif/mono when requested for ASCII/Latin-1 text.
    if (!needsUnicode) {
      if (fontStyle == ComposerFontStyle.MONO) {
        return when {
          bold && italic -> PDType1Font.COURIER_BOLD_OBLIQUE
          bold -> PDType1Font.COURIER_BOLD
          italic -> PDType1Font.COURIER_OBLIQUE
          else -> PDType1Font.COURIER
        }
      }
      if (fontStyle == ComposerFontStyle.SERIF) {
        return when {
          bold && italic -> PDType1Font.TIMES_BOLD_ITALIC
          bold -> PDType1Font.TIMES_BOLD
          italic -> PDType1Font.TIMES_ITALIC
          else -> PDType1Font.TIMES_ROMAN
        }
      }
      if (bold || italic) {
        return when {
          bold && italic -> PDType1Font.HELVETICA_BOLD_OBLIQUE
          bold -> PDType1Font.HELVETICA_BOLD
          else -> PDType1Font.HELVETICA_OBLIQUE
        }
      }
      getOrLoadUnicodeFont(UnicodeFontLoader.KEY_LATIN)?.let { return it }
    }
    return PDType1Font.HELVETICA
  }

  private fun splitIntoScriptSegments(
    run: ComposerTextRun,
    baseStyle: ComposerTextStyle,
  ): List<StyledSegment> {
    val cleanText = sanitizeControlChars(run.text)
    if (cleanText.isEmpty()) return emptyList()

    val bold = run.bold || baseStyle.bold
    val italic = run.italic || baseStyle.italic
    val underline = run.underline || baseStyle.underline
    val color = run.colorRgb ?: baseStyle.colorRgb
    val size = run.fontSize ?: baseStyle.fontSize
    val family = run.fontStyle ?: baseStyle.fontStyle

    // Group adjacent characters that share the same script bucket
    val groups = mutableListOf<Pair<String, String>>()
    val sb = StringBuilder()
    var currentBucket = ""
    for (ch in cleanText) {
      val bucket =
        if (ch.isWhitespace() && currentBucket.isNotEmpty()) currentBucket
        else UnicodeFontLoader.detectScriptKey(ch)
      if (currentBucket.isNotEmpty() && bucket != currentBucket) {
        groups.add(currentBucket to sb.toString())
        sb.clear()
      }
      currentBucket = bucket
      sb.append(ch)
    }
    if (sb.isNotEmpty()) {
      groups.add(currentBucket to sb.toString())
    }

    return groups.map { (bucket, chunk) ->
      val font =
        if (bucket != UnicodeFontLoader.KEY_LATIN) {
          getOrLoadUnicodeFont(bucket) ?: resolveStandardOrUnicodeFont(chunk, family, bold, italic)
        } else {
          resolveStandardOrUnicodeFont(chunk, family, bold, italic)
        }
      StyledSegment(
        text = chunk,
        font = font,
        fontSize = size,
        bold = bold,
        italic = italic,
        underline = underline,
        colorRgb = color,
        linkUrl = run.linkUrl,
      )
    }
  }

  private fun wrapSegments(
    segments: List<StyledSegment>,
    maxWidth: Float,
  ): List<List<StyledSegment>> {
    val lines = mutableListOf<List<StyledSegment>>()
    var currentLine = mutableListOf<StyledSegment>()
    var currentWidth = 0f

    for (seg in segments) {
      val tokens = tokenizeForWrap(seg.text)
      for (token in tokens) {
        val tokenWidth = measureWidth(seg.font, token, seg.fontSize)
        if (currentWidth + tokenWidth > maxWidth && currentLine.isNotEmpty()) {
          lines.add(currentLine)
          currentLine = mutableListOf()
          currentWidth = 0f
          val trimmed = token.trimStart()
          if (trimmed.isEmpty()) continue
          val trimmedW = measureWidth(seg.font, trimmed, seg.fontSize)
          if (trimmedW > maxWidth) {
            val parts = breakLongToken(trimmed, seg.font, seg.fontSize, maxWidth)
            parts.dropLast(1).forEach { part -> lines.add(listOf(seg.copy(text = part))) }
            val last = parts.last()
            currentLine.add(seg.copy(text = last))
            currentWidth = measureWidth(seg.font, last, seg.fontSize)
          } else {
            currentLine.add(seg.copy(text = trimmed))
            currentWidth = trimmedW
          }
        } else if (tokenWidth > maxWidth) {
          val parts = breakLongToken(token, seg.font, seg.fontSize, maxWidth)
          parts.dropLast(1).forEach { part -> lines.add(listOf(seg.copy(text = part))) }
          val last = parts.last()
          currentLine.add(seg.copy(text = last))
          currentWidth = measureWidth(seg.font, last, seg.fontSize)
        } else {
          currentLine.add(seg.copy(text = token))
          currentWidth += tokenWidth
        }
      }
    }
    if (currentLine.isNotEmpty()) {
      lines.add(currentLine)
    }
    return lines
  }

  private fun wrapPlainString(text: String, font: PDFont, fontSize: Float, maxWidth: Float): List<String> {
    if (measureWidth(font, text, fontSize) <= maxWidth) return listOf(text)
    return breakLongToken(text, font, fontSize, maxWidth)
  }

  private fun tokenizeForWrap(text: String): List<String> {
    val result = mutableListOf<String>()
    val sb = StringBuilder()
    for (ch in text) {
      val isCjk = ch.code in 0x3000..0x9FFF || ch.code in 0xAC00..0xD7AF
      if (isCjk) {
        if (sb.isNotEmpty()) {
          result.add(sb.toString())
          sb.clear()
        }
        result.add(ch.toString())
      } else if (ch == ' ') {
        sb.append(ch)
        result.add(sb.toString())
        sb.clear()
      } else {
        sb.append(ch)
      }
    }
    if (sb.isNotEmpty()) result.add(sb.toString())
    return result
  }

  private fun breakLongToken(token: String, font: PDFont, fontSize: Float, maxWidth: Float): List<String> {
    val out = mutableListOf<String>()
    val sb = StringBuilder()
    for (ch in token) {
      val candidate = sb.toString() + ch
      if (measureWidth(font, candidate, fontSize) > maxWidth && sb.isNotEmpty()) {
        out.add(sb.toString())
        sb.clear()
      }
      sb.append(ch)
    }
    if (sb.isNotEmpty()) out.add(sb.toString())
    return out.ifEmpty { listOf(token) }
  }

  private fun drawLineSegments(
    cs: PDPageContentStream,
    line: List<StyledSegment>,
    startX: Float,
    baselineY: Float,
  ) {
    var x = startX
    val page = currentPage
    for (seg in line) {
      val safeText = filterEncodable(seg.font, seg.text)
      if (safeText.isEmpty()) continue
      val w = measureWidth(seg.font, safeText, seg.fontSize)
      setFillColor(cs, seg.colorRgb)
      cs.beginText()
      cs.setFont(seg.font, seg.fontSize)
      cs.newLineAtOffset(x, baselineY)
      runCatching { cs.showText(safeText) }
      cs.endText()

      // Faux-bold stroke fallback for Unicode Type0 fonts (Noto Sans Regular doesn't bundle Bold)
      if (seg.bold && seg.font is PDType0Font) {
        cs.beginText()
        cs.setFont(seg.font, seg.fontSize)
        cs.newLineAtOffset(x + 0.35f, baselineY)
        runCatching { cs.showText(safeText) }
        cs.endText()
      }

      if (seg.underline && w > 0.5f) {
        setStrokeColor(cs, seg.colorRgb)
        cs.setLineWidth(0.6f)
        cs.moveTo(x, baselineY - 1.5f)
        cs.lineTo(x + w, baselineY - 1.5f)
        cs.stroke()
      }

      if (!seg.linkUrl.isNullOrBlank() && page != null && w > 1f) {
        val link = PDAnnotationLink().apply {
          rectangle = PDRectangle(x, baselineY - 2f, w, seg.fontSize + 3f)
          borderStyle = PDBorderStyleDictionary().apply { width = 0f }
          action = PDActionURI().apply { uri = seg.linkUrl }
        }
        page.annotations.add(link)
      }
      x += w
    }
  }

  private fun drawSimpleSafeText(
    cs: PDPageContentStream,
    font: PDFont,
    fontSize: Float,
    x: Float,
    y: Float,
    text: String,
  ) {
    val safe = filterEncodable(font, sanitizeControlChars(text))
    if (safe.isEmpty()) return
    cs.beginText()
    cs.setFont(font, fontSize)
    cs.newLineAtOffset(x, y)
    runCatching { cs.showText(safe) }
    cs.endText()
  }

  private fun measureWidth(font: PDFont, text: String, fontSize: Float): Float {
    val safe = filterEncodable(font, text)
    if (safe.isEmpty()) return 0f
    return runCatching { font.getStringWidth(safe) / 1000f * fontSize }
      .getOrElse { safe.length * fontSize * 0.52f }
  }

  private fun filterEncodable(font: PDFont, text: String): String {
    if (text.isEmpty()) return ""
    // Fast path: try encoding whole string
    val wholeOk = runCatching { font.encode(text); true }.getOrDefault(false)
    if (wholeOk) return text
    // Per-character fallback
    val sb = StringBuilder(text.length)
    for (ch in text) {
      val s = ch.toString()
      val ok = runCatching { font.encode(s); true }.getOrDefault(false)
      if (ok) sb.append(ch) else if (ch.isWhitespace()) sb.append(' ')
    }
    return sb.toString()
  }

  private fun sanitizeControlChars(raw: String): String {
    val sb = StringBuilder(raw.length)
    for (ch in raw) {
      when {
        ch == '\t' -> sb.append("    ")
        ch.code >= 0x20 -> sb.append(ch)
      }
    }
    return sb.toString()
  }

  private fun setFillColor(cs: PDPageContentStream, rgb: Int) {
    val r = ((rgb shr 16) and 0xFF) / 255f
    val g = ((rgb shr 8) and 0xFF) / 255f
    val b = (rgb and 0xFF) / 255f
    cs.setNonStrokingColor(r, g, b)
  }

  private fun createPdImage(imageBytes: ByteArray, imageName: String): PDImageXObject? {
    runCatching { PDImageXObject.createFromByteArray(document, imageBytes, imageName) }.getOrNull()?.let { return it }
    return runCatching {
      val imageIoClass = Class.forName("javax.imageio.ImageIO")
      val readMethod = imageIoClass.getMethod("read", InputStream::class.java)
      val buffered = readMethod.invoke(null, ByteArrayInputStream(imageBytes)) ?: return null
      val bufferedClass = Class.forName("java.awt.image.BufferedImage")
      val w = bufferedClass.getMethod("getWidth").invoke(buffered) as Int
      val h = bufferedClass.getMethod("getHeight").invoke(buffered) as Int
      val typeRgb = bufferedClass.getField("TYPE_INT_RGB").getInt(null)
      val rgb =
        bufferedClass
          .getConstructor(Int::class.javaPrimitiveType, Int::class.javaPrimitiveType, Int::class.javaPrimitiveType)
          .newInstance(w, h, typeRgb)
      val graphics = bufferedClass.getMethod("createGraphics").invoke(rgb)
      val graphicsClass = Class.forName("java.awt.Graphics2D")
      val colorWhite = Class.forName("java.awt.Color").getField("WHITE").get(null)
      graphicsClass.getMethod("setColor", Class.forName("java.awt.Color")).invoke(graphics, colorWhite)
      graphicsClass
        .getMethod(
          "fillRect",
          Int::class.javaPrimitiveType,
          Int::class.javaPrimitiveType,
          Int::class.javaPrimitiveType,
          Int::class.javaPrimitiveType,
        )
        .invoke(graphics, 0, 0, w, h)
      graphicsClass
        .getMethod(
          "drawImage",
          Class.forName("java.awt.Image"),
          Int::class.javaPrimitiveType,
          Int::class.javaPrimitiveType,
          Class.forName("java.awt.image.ImageObserver"),
        )
        .invoke(graphics, buffered, 0, 0, null)
      graphicsClass.getMethod("dispose").invoke(graphics)
      val baos = java.io.ByteArrayOutputStream()
      imageIoClass
        .getMethod(
          "write",
          Class.forName("java.awt.image.RenderedImage"),
          String::class.java,
          java.io.OutputStream::class.java,
        )
        .invoke(null, rgb, "jpg", baos)
      PDImageXObject.createFromByteArray(document, baos.toByteArray(), imageName)
    }.getOrNull()
  }

  private fun setStrokeColor(cs: PDPageContentStream, rgb: Int) {
    val r = ((rgb shr 16) and 0xFF) / 255f
    val g = ((rgb shr 8) and 0xFF) / 255f
    val b = (rgb and 0xFF) / 255f
    cs.setStrokingColor(r, g, b)
  }
}
