package com.pdftools.core.pdf.usecase

import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PageRangeParser
import com.pdftools.core.pdf.PdfCoordinateMapper
import com.pdftools.core.pdf.ToolExecutionProgress
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.multipdf.LayerUtility
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentInformation
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min
import kotlin.math.max
import kotlin.math.roundToInt

// ─────────────────────────────────────────────────────────────────────────────
// 9. Crop PDF (CropBox + MediaBox, current/all/odd/even, optional physical clip)
// ─────────────────────────────────────────────────────────────────────────────

enum class CropScope(val label: String) {
  CURRENT_PAGE("Current page"),
  ALL_PAGES("All pages"),
  ODD_PAGES("Odd pages"),
  EVEN_PAGES("Even pages"),
  PAGE_RANGE("Custom range"),
}

data class CropConfig(
  val cropRect: NormalizedRect,
  val currentPageIndex: Int = 0,
  val scope: CropScope = CropScope.ALL_PAGES,
  val pageRange: String = "",
  val physicallyRemoveCroppedContent: Boolean = false,
)

@Singleton
class CropPdfUseCase @Inject constructor() {

  suspend fun cropPdf(
    inputFile: File,
    outputFile: File,
    config: CropConfig,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val total = doc.numberOfPages
        val targets: Set<Int> =
          when (config.scope) {
            CropScope.CURRENT_PAGE -> setOf(config.currentPageIndex.coerceIn(0, (total - 1).coerceAtLeast(0)))
            CropScope.ALL_PAGES -> (0 until total).toSet()
            CropScope.ODD_PAGES -> (0 until total).filter { it % 2 == 0 }.toSet()
            CropScope.EVEN_PAGES -> (0 until total).filter { it % 2 == 1 }.toSet()
            CropScope.PAGE_RANGE ->
              PageRangeParser.parseZeroBasedOrThrow(config.pageRange, total).toSet()
          }

        if (!config.physicallyRemoveCroppedContent) {
          for (pIdx in 0 until total) {
            if (isCancelled()) error("Cancelled")
            if (pIdx !in targets) continue
            val page = doc.getPage(pIdx)
            val curBox = PdfCoordinateMapper.effectiveBox(page)
            val newBox = PdfCoordinateMapper.normalizedRectToPdfRect(config.cropRect, curBox, page.rotation)
            page.cropBox = newBox
            page.mediaBox = newBox
            onProgress(
              ToolExecutionProgress(
                fraction = 0.1f + 0.85f * ((pIdx + 1f) / total.coerceAtLeast(1)),
                statusMessage = "Cropping page ${pIdx + 1} of $total…",
              )
            )
          }
          doc.save(outputFile)
        } else {
          // Physically clip outside content into a fresh normalized page via FormXObject + clip path
          PDDocument(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()).use { outDoc ->
            outDoc.documentInformation = doc.documentInformation
            val layerUtil = LayerUtility(outDoc)
            for (pIdx in 0 until total) {
              if (isCancelled()) error("Cancelled")
              val srcPage = doc.getPage(pIdx)
              val curBox = PdfCoordinateMapper.effectiveBox(srcPage)
              val form = layerUtil.importPageAsForm(doc, pIdx)
              if (pIdx in targets) {
                val cropBox = PdfCoordinateMapper.normalizedRectToPdfRect(config.cropRect, curBox, srcPage.rotation)
                val destBox = PDRectangle(0f, 0f, cropBox.width, cropBox.height)
                val newPage = PDPage(destBox).apply { rotation = srcPage.rotation }
                outDoc.addPage(newPage)
                PDPageContentStream(outDoc, newPage).use { cs ->
                  cs.saveGraphicsState()
                  cs.addRect(0f, 0f, cropBox.width, cropBox.height)
                  cs.clip()
                  cs.transform(Matrix.getTranslateInstance(-cropBox.lowerLeftX, -cropBox.lowerLeftY))
                  cs.drawForm(form)
                  cs.restoreGraphicsState()
                }
              } else {
                val newPage = PDPage(curBox).apply { rotation = srcPage.rotation }
                outDoc.addPage(newPage)
                PDPageContentStream(outDoc, newPage).use { cs ->
                  cs.drawForm(form)
                }
              }
              onProgress(
                ToolExecutionProgress(
                  fraction = 0.1f + 0.85f * ((pIdx + 1f) / total.coerceAtLeast(1)),
                  statusMessage = "Physically clipping page ${pIdx + 1} of $total…",
                )
              )
            }
            outDoc.save(outputFile)
          }
        }
      }
      outputFile
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 10. Change PDF Page Size (A0–A6, Letter, Legal, Tabloid, Custom mm/in/pt)
// ─────────────────────────────────────────────────────────────────────────────

enum class PageSizePreset(val label: String, val widthPt: Float, val heightPt: Float) {
  A0("A0", PDRectangle.A0.width, PDRectangle.A0.height),
  A1("A1", PDRectangle.A1.width, PDRectangle.A1.height),
  A2("A2", PDRectangle.A2.width, PDRectangle.A2.height),
  A3("A3", PDRectangle.A3.width, PDRectangle.A3.height),
  A4("A4", PDRectangle.A4.width, PDRectangle.A4.height),
  A5("A5", PDRectangle.A5.width, PDRectangle.A5.height),
  A6("A6", PDRectangle.A6.width, PDRectangle.A6.height),
  LETTER("Letter", PDRectangle.LETTER.width, PDRectangle.LETTER.height),
  LEGAL("Legal", PDRectangle.LEGAL.width, PDRectangle.LEGAL.height),
  TABLOID("Tabloid", 792f, 1224f),
  CUSTOM("Custom", 595f, 842f),
}

enum class PageSizeUnit(val label: String, val pointsPerUnit: Float) {
  PT("pt", 1f),
  MM("mm", 72f / 25.4f),
  IN("in", 72f),
}

enum class PageScaleMode(val label: String) {
  FIT("Scale to fit"),
  FILL("Scale to fill"),
  CENTER_NO_SCALE("Center (no scale)"),
}

data class ChangePageSizeConfig(
  val preset: PageSizePreset = PageSizePreset.A4,
  val customWidth: Float = 210f,
  val customHeight: Float = 297f,
  val customUnit: PageSizeUnit = PageSizeUnit.MM,
  val landscape: Boolean = false,
  val scaleMode: PageScaleMode = PageScaleMode.FIT,
  val marginPt: Float = 0f,
  val pageRange: String = "",
) {
  fun resolveTargetRect(): PDRectangle {
    val rawW =
      if (preset == PageSizePreset.CUSTOM) (customWidth * customUnit.pointsPerUnit).coerceIn(72f, 14400f)
      else preset.widthPt
    val rawH =
      if (preset == PageSizePreset.CUSTOM) (customHeight * customUnit.pointsPerUnit).coerceIn(72f, 14400f)
      else preset.heightPt
    return if (landscape) PDRectangle(max(rawW, rawH), min(rawW, rawH))
    else PDRectangle(min(rawW, rawH), max(rawW, rawH))
  }
}

@Singleton
class ChangePageSizeUseCase @Inject constructor() {

  suspend fun changePageSize(
    inputFile: File,
    outputFile: File,
    config: ChangePageSizeConfig,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      val targetRect = config.resolveTargetRect()
      val margin = config.marginPt.coerceIn(0f, min(targetRect.width, targetRect.height) * 0.4f)
      val availW = (targetRect.width - margin * 2f).coerceAtLeast(10f)
      val availH = (targetRect.height - margin * 2f).coerceAtLeast(10f)

      PdfDrawingHelpers.loadDocument(inputFile, password).use { srcDoc ->
        srcDoc.isAllSecurityToBeRemoved = true
        val total = srcDoc.numberOfPages
        val targets = PageRangeParser.parseZeroBasedOrThrow(config.pageRange, total).toSet()

        PDDocument(com.tom_roush.pdfbox.io.MemoryUsageSetting.setupTempFileOnly()).use { outDoc ->
          outDoc.documentInformation = srcDoc.documentInformation
          val layerUtil = LayerUtility(outDoc)

          for (pIdx in 0 until total) {
            if (isCancelled()) error("Cancelled")
            val srcPage = srcDoc.getPage(pIdx)
            val srcBox = PdfCoordinateMapper.effectiveBox(srcPage)
            val form = layerUtil.importPageAsForm(srcDoc, pIdx)

            if (pIdx !in targets) {
              val samePage = PDPage(srcBox).apply { rotation = srcPage.rotation }
              outDoc.addPage(samePage)
              PDPageContentStream(outDoc, samePage).use { cs -> cs.drawForm(form) }
            } else {
              val newPage = PDPage(targetRect)
              outDoc.addPage(newPage)
              val srcW = srcBox.width.coerceAtLeast(1f)
              val srcH = srcBox.height.coerceAtLeast(1f)
              val scale =
                when (config.scaleMode) {
                  PageScaleMode.FIT -> min(availW / srcW, availH / srcH)
                  PageScaleMode.FILL -> max(availW / srcW, availH / srcH)
                  PageScaleMode.CENTER_NO_SCALE -> 1f
                }
              val drawW = srcW * scale
              val drawH = srcH * scale
              val tx = margin + (availW - drawW) / 2f - srcBox.lowerLeftX * scale
              val ty = margin + (availH - drawH) / 2f - srcBox.lowerLeftY * scale

              PDPageContentStream(outDoc, newPage).use { cs ->
                cs.saveGraphicsState()
                cs.addRect(margin, margin, availW, availH)
                cs.clip()
                cs.transform(Matrix(scale, 0f, 0f, scale, tx, ty))
                cs.drawForm(form)
                cs.restoreGraphicsState()
              }
            }

            onProgress(
              ToolExecutionProgress(
                fraction = 0.1f + 0.85f * ((pIdx + 1f) / total.coerceAtLeast(1)),
                statusMessage = "Resizing page ${pIdx + 1} of $total…",
              )
            )
          }

          outDoc.save(outputFile)
        }
      }
      outputFile
    }
}

// ─────────────────────────────────────────────────────────────────────────────
// 11. Change PDF Document Information (Info dictionary + XMP metadata stream)
// ─────────────────────────────────────────────────────────────────────────────

data class PdfDocumentInfoDraft(
  val title: String = "",
  val author: String = "",
  val subject: String = "",
  val keywords: String = "",
  val creator: String = "",
  val producer: String = "",
  val creationDateIso: String = "",
  val modificationDateIso: String = "",
)

@Singleton
class ChangePdfInfoUseCase @Inject constructor() {

  private val isoDateFormat = SimpleDateFormat("yyyy-MM-dd", Locale.US)

  suspend fun readInfo(inputFile: File, password: String? = null): PdfDocumentInfoDraft =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        val info = doc.documentInformation
        PdfDocumentInfoDraft(
          title = info.title.orEmpty(),
          author = info.author.orEmpty(),
          subject = info.subject.orEmpty(),
          keywords = info.keywords.orEmpty(),
          creator = info.creator.orEmpty(),
          producer = info.producer.orEmpty(),
          creationDateIso = info.creationDate?.time?.let { isoDateFormat.format(it) }.orEmpty(),
          modificationDateIso = info.modificationDate?.time?.let { isoDateFormat.format(it) }.orEmpty(),
        )
      }
    }

  suspend fun updateInfo(
    inputFile: File,
    outputFile: File,
    draft: PdfDocumentInfoDraft,
    password: String? = null,
    onProgress: suspend (ToolExecutionProgress) -> Unit = {},
  ): File =
    withContext(Dispatchers.IO) {
      onProgress(ToolExecutionProgress(0.2f, "Updating Info dictionary & XMP metadata…"))
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        val info = PDDocumentInformation().apply {
          title = draft.title.ifBlank { null }
          author = draft.author.ifBlank { null }
          subject = draft.subject.ifBlank { null }
          keywords = draft.keywords.ifBlank { null }
          creator = draft.creator.ifBlank { null }
          producer = draft.producer.ifBlank { null }
          parseIsoCalendar(draft.creationDateIso)?.let { creationDate = it }
          modificationDate = parseIsoCalendar(draft.modificationDateIso) ?: Calendar.getInstance()
        }
        doc.documentInformation = info

        // Write synchronized XMP packet to catalog metadata stream
        val xmpXml = buildXmpPacket(draft)
        val metadata = PDMetadata(doc)
        metadata.importXMPMetadata(xmpXml.toByteArray(Charsets.UTF_8))
        doc.documentCatalog.metadata = metadata

        onProgress(ToolExecutionProgress(0.85f, "Saving updated PDF…"))
        doc.save(outputFile)
      }
      outputFile
    }

  private fun parseIsoCalendar(iso: String): Calendar? {
    val trimmed = iso.trim()
    if (trimmed.isEmpty()) return null
    return runCatching {
      val date = isoDateFormat.parse(trimmed) ?: return null
      Calendar.getInstance().apply { time = date }
    }.getOrNull()
  }

  private fun escapeXml(value: String): String =
    value
      .replace("&", "&amp;")
      .replace("<", "&lt;")
      .replace(">", "&gt;")
      .replace("\"", "&quot;")

  private fun buildXmpPacket(d: PdfDocumentInfoDraft): String {
    val modDate = d.modificationDateIso.ifBlank { isoDateFormat.format(Calendar.getInstance().time) }
    val createDate = d.creationDateIso.ifBlank { modDate }
    return """
      <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
      <x:xmpmeta xmlns:x="adobe:ns:meta/">
        <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
          <rdf:Description rdf:about=""
            xmlns:dc="http://purl.org/dc/elements/1.1/"
            xmlns:pdf="http://ns.adobe.com/pdf/1.3/"
            xmlns:xmp="http://ns.adobe.com/xap/1.0/">
            <dc:title><rdf:Alt><rdf:li xml:lang="x-default">${escapeXml(d.title)}</rdf:li></rdf:Alt></dc:title>
            <dc:creator><rdf:Seq><rdf:li>${escapeXml(d.author)}</rdf:li></rdf:Seq></dc:creator>
            <dc:description><rdf:Alt><rdf:li xml:lang="x-default">${escapeXml(d.subject)}</rdf:li></rdf:Alt></dc:description>
            <pdf:Keywords>${escapeXml(d.keywords)}</pdf:Keywords>
            <pdf:Producer>${escapeXml(d.producer)}</pdf:Producer>
            <xmp:CreatorTool>${escapeXml(d.creator)}</xmp:CreatorTool>
            <xmp:CreateDate>${escapeXml(createDate)}T00:00:00Z</xmp:CreateDate>
            <xmp:ModifyDate>${escapeXml(modDate)}T00:00:00Z</xmp:ModifyDate>
          </rdf:Description>
        </rdf:RDF>
      </x:xmpmeta>
      <?xpacket end="w"?>
    """.trimIndent()
  }
}

// ─────────────────────────────────────────────────────────────────────────────
// 12. PDF Info (Full Document Properties Inspector + Share/Copy Text Summary)
// ─────────────────────────────────────────────────────────────────────────────

data class PdfFontSummary(
  val name: String,
  val isEmbedded: Boolean,
)

data class PdfDetailedInfo(
  val fileName: String,
  val fileSizeBytes: Long,
  val pageCount: Int,
  val pdfVersion: String,
  val isEncrypted: Boolean,
  val permissionsSummary: String,
  val uniquePageSizes: List<String>,
  val fonts: List<PdfFontSummary>,
  val imageCount: Int,
  val formFieldCount: Int,
  val annotationCount: Int,
  val bookmarkCount: Int,
  val attachmentNames: List<String>,
  val signatureCount: Int,
  val metadata: PdfDocumentInfoDraft,
) {
  fun toPlainTextReport(): String =
    buildString {
      appendLine("=== PDF Information ===")
      appendLine("File: $fileName")
      appendLine("Size: $fileSizeBytes bytes")
      appendLine("Pages: $pageCount")
      appendLine("PDF Version: $pdfVersion")
      appendLine("Encrypted: ${if (isEncrypted) "Yes" else "No"}")
      appendLine("Permissions: $permissionsSummary")
      appendLine("Page Sizes: ${uniquePageSizes.joinToString(", ").ifBlank { "Unknown" }}")
      appendLine("Images: $imageCount")
      appendLine("Form Fields: $formFieldCount")
      appendLine("Annotations: $annotationCount")
      appendLine("Bookmarks: $bookmarkCount")
      appendLine("Attachments: ${attachmentNames.size} ${if (attachmentNames.isNotEmpty()) "(${attachmentNames.joinToString(", ")})" else ""}")
      appendLine("Digital Signatures: $signatureCount")
      appendLine()
      appendLine("=== Fonts (${fonts.size}) ===")
      if (fonts.isEmpty()) appendLine("None")
      else fonts.forEach { appendLine("- ${it.name} (${if (it.isEmbedded) "Embedded" else "Not embedded"})") }
      appendLine()
      appendLine("=== Metadata ===")
      appendLine("Title: ${metadata.title.ifBlank { "—" }}")
      appendLine("Author: ${metadata.author.ifBlank { "—" }}")
      appendLine("Subject: ${metadata.subject.ifBlank { "—" }}")
      appendLine("Keywords: ${metadata.keywords.ifBlank { "—" }}")
      appendLine("Creator: ${metadata.creator.ifBlank { "—" }}")
      appendLine("Producer: ${metadata.producer.ifBlank { "—" }}")
      appendLine("Created: ${metadata.creationDateIso.ifBlank { "—" }}")
      appendLine("Modified: ${metadata.modificationDateIso.ifBlank { "—" }}")
    }
}

@Singleton
class InspectPdfInfoUseCase @Inject constructor() {

  private val isoFmt = SimpleDateFormat("yyyy-MM-dd", Locale.US)

  suspend fun inspect(
    inputFile: File,
    displayName: String = inputFile.name,
    password: String? = null,
  ): PdfDetailedInfo =
    withContext(Dispatchers.IO) {
      PdfDrawingHelpers.loadDocument(inputFile, password).use { doc ->
        val pageSizes = LinkedHashSet<String>()
        val fontMap = LinkedHashMap<String, Boolean>()
        var imageCount = 0
        var annotationCount = 0

        for (i in 0 until doc.numberOfPages) {
          val page = doc.getPage(i)
          val box = PdfCoordinateMapper.effectiveBox(page)
          val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)
          val wMm = (visW * 25.4f / 72f).roundToInt()
          val hMm = (visH * 25.4f / 72f).roundToInt()
          pageSizes.add("${visW.roundToInt()}×${visH.roundToInt()} pt (${wMm}×${hMm} mm)")

          annotationCount += page.annotations.size

          val res = page.resources
          if (res != null) {
            res.fontNames?.forEach { fname ->
              runCatching {
                val font = res.getFont(fname)
                if (font != null) {
                  val name = font.name.orEmpty().ifBlank { fname.name }
                  fontMap[name] = (fontMap[name] == true) || font.isEmbedded
                }
              }
            }
            res.xObjectNames?.forEach { xname ->
              runCatching {
                if (res.isImageXObject(xname) || res.getXObject(xname) is PDImageXObject) {
                  imageCount++
                }
              }
            }
          }
        }

        val perms = doc.currentAccessPermission
        val permTokens = buildList {
          if (perms.canPrint()) add("Print")
          if (perms.canExtractContent()) add("Copy")
          if (perms.canModify()) add("Modify")
          if (perms.canModifyAnnotations()) add("Annotate")
          if (perms.canFillInForm()) add("Fill Forms")
        }

        val formFieldCount = doc.documentCatalog?.acroForm?.fieldTree?.count() ?: 0
        val bookmarkCount = countBookmarks(doc.documentCatalog?.documentOutline?.firstChild)
        val attachmentNames =
          runCatching {
            doc.documentCatalog?.names?.embeddedFiles?.names?.keys?.toList().orEmpty()
          }.getOrDefault(emptyList())
        val sigCount = runCatching { doc.signatureDictionaries.size }.getOrDefault(0)

        val info = doc.documentInformation
        val meta =
          PdfDocumentInfoDraft(
            title = info.title.orEmpty(),
            author = info.author.orEmpty(),
            subject = info.subject.orEmpty(),
            keywords = info.keywords.orEmpty(),
            creator = info.creator.orEmpty(),
            producer = info.producer.orEmpty(),
            creationDateIso = info.creationDate?.time?.let { isoFmt.format(it) }.orEmpty(),
            modificationDateIso = info.modificationDate?.time?.let { isoFmt.format(it) }.orEmpty(),
          )

        PdfDetailedInfo(
          fileName = displayName,
          fileSizeBytes = inputFile.length(),
          pageCount = doc.numberOfPages,
          pdfVersion = doc.version.toString(),
          isEncrypted = doc.isEncrypted,
          permissionsSummary = if (permTokens.isEmpty()) "Restricted" else permTokens.joinToString(", "),
          uniquePageSizes = pageSizes.toList(),
          fonts = fontMap.entries.map { PdfFontSummary(it.key, it.value) },
          imageCount = imageCount,
          formFieldCount = formFieldCount,
          annotationCount = annotationCount,
          bookmarkCount = bookmarkCount,
          attachmentNames = attachmentNames,
          signatureCount = sigCount,
          metadata = meta,
        )
      }
    }

  private fun countBookmarks(first: com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem?): Int {
    var count = 0
    var cur = first
    while (cur != null) {
      count++
      count += countBookmarks(cur.firstChild)
      cur = cur.nextSibling
    }
    return count
  }
}
