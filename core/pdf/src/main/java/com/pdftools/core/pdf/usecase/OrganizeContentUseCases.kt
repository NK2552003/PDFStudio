package com.pdftools.core.pdf.usecase

import android.graphics.Bitmap
import com.pdftools.core.pdf.OutputWriter
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.util.UUID
import javax.inject.Inject

// ---------------------------------------------------------------------------
// 13. Bookmark PDF (Outline tree import & editor)
// ---------------------------------------------------------------------------

data class BookmarkNode(
  val id: String = UUID.randomUUID().toString(),
  val title: String,
  val targetPageOneBased: Int,
  val children: List<BookmarkNode> = emptyList(),
)

data class SaveBookmarksRequest(
  val inputFile: File,
  val password: String? = null,
  val bookmarks: List<BookmarkNode>,
  val outputFile: File,
)

class BookmarkPdfUseCase @Inject constructor() {

  suspend fun readBookmarks(file: File, password: String? = null): List<BookmarkNode> =
    withContext(Dispatchers.IO) {
      PdfBoxLoader.load(file, password).use { doc ->
        val outline = doc.documentCatalog?.documentOutline ?: return@use emptyList()
        readSiblings(outline.firstChild, doc)
      }
    }

  private fun readSiblings(first: PDOutlineItem?, doc: PDDocument): List<BookmarkNode> {
    val result = mutableListOf<BookmarkNode>()
    var current = first
    while (current != null) {
      val page = runCatching { current.findDestinationPage(doc) }.getOrNull()
      val pageNumber = if (page != null) (doc.pages.indexOf(page) + 1).coerceAtLeast(1) else 1
      result.add(
        BookmarkNode(
          title = current.title?.ifBlank { "Untitled" } ?: "Untitled",
          targetPageOneBased = pageNumber,
          children = readSiblings(current.firstChild, doc),
        )
      )
      current = current.nextSibling
    }
    return result
  }

  suspend fun saveBookmarks(
    request: SaveBookmarksRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()
      onProgress(0.2f, "Loading PDF document...")
      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        if (isCancelled()) throw CancellationException("Bookmark save cancelled")
        val outline = PDDocumentOutline()
        val pageCount = doc.numberOfPages.coerceAtLeast(1)
        for (node in request.bookmarks) {
          outline.addLast(buildOutlineItem(node, doc, pageCount))
        }
        doc.documentCatalog.documentOutline = if (request.bookmarks.isEmpty()) null else outline
        onProgress(0.8f, "Writing outline tree...")
        doc.save(request.outputFile)
      }
      onProgress(1f, "Bookmarks saved")
      request.outputFile
    }

  private fun buildOutlineItem(node: BookmarkNode, doc: PDDocument, pageCount: Int): PDOutlineItem {
    val clampedPage = node.targetPageOneBased.coerceIn(1, pageCount)
    val dest = PDPageFitDestination().apply {
      page = doc.getPage(clampedPage - 1)
    }
    return PDOutlineItem().apply {
      title = node.title
      destination = dest
      node.children.forEach { child ->
        addLast(buildOutlineItem(child, doc, pageCount))
      }
    }
  }
}

// ---------------------------------------------------------------------------
// 14. Extract PDF Images
// ---------------------------------------------------------------------------

data class EmbeddedImageInfo(
  val id: String,
  val pageOneBased: Int,
  val objectName: String,
  val width: Int,
  val height: Int,
  val formatExtension: String, // "jpg", "jp2", "png"
  val previewBytes: ByteArray? = null,
)

data class ExtractImagesRequest(
  val inputFile: File,
  val password: String? = null,
  val selectedIds: Set<String>? = null, // null = export all
  val outputDir: File,
  val baseName: String = "images",
)

data class ExtractImagesResult(
  val extractedFiles: List<File>,
  val primaryOutput: File,
  val isZipped: Boolean,
)

class ExtractPdfImagesUseCase @Inject constructor() {

  suspend fun listImages(file: File, password: String? = null): List<EmbeddedImageInfo> =
    withContext(Dispatchers.IO) {
      val list = mutableListOf<EmbeddedImageInfo>()
      PdfBoxLoader.load(file, password).use { doc ->
        for (pageIdx in 0 until doc.numberOfPages) {
          val resources = doc.getPage(pageIdx).resources ?: continue
          collectFromResources(resources, pageIdx + 1, list, mutableSetOf())
        }
      }
      list
    }

  private fun collectFromResources(
    resources: PDResources,
    pageOneBased: Int,
    out: MutableList<EmbeddedImageInfo>,
    visited: MutableSet<String>,
  ) {
    for (name in resources.xObjectNames) {
      val xObj = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
      when (xObj) {
        is PDImageXObject -> {
          val id = "p${pageOneBased}_${name.name}_${out.size}"
          if (!visited.add(id)) continue
          val ext = detectFormatExtension(xObj)
          val preview = runCatching { extractImageBytes(xObj, ext) }.getOrNull()
          out.add(
            EmbeddedImageInfo(
              id = id,
              pageOneBased = pageOneBased,
              objectName = name.name,
              width = xObj.width,
              height = xObj.height,
              formatExtension = ext,
              previewBytes = preview,
            )
          )
        }
        is PDFormXObject -> {
          xObj.resources?.let { nested ->
            collectFromResources(nested, pageOneBased, out, visited)
          }
        }
      }
    }
  }

  suspend fun exportImages(
    request: ExtractImagesRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): ExtractImagesResult =
    withContext(Dispatchers.IO) {
      request.outputDir.mkdirs()
      val exported = mutableListOf<File>()

      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        val found = mutableListOf<Pair<EmbeddedImageInfo, PDImageXObject>>()
        for (pageIdx in 0 until doc.numberOfPages) {
          val resources = doc.getPage(pageIdx).resources ?: continue
          collectObjectsFromResources(resources, pageIdx + 1, found)
        }

        val toExport =
          if (request.selectedIds == null) found
          else found.filter { it.first.id in request.selectedIds }

        if (toExport.isEmpty()) {
          throw IllegalArgumentException("No embedded images found to extract.")
        }

        toExport.forEachIndexed { idx, (info, imgObj) ->
          if (isCancelled()) throw CancellationException("Image extraction cancelled")
          val outFile =
            File(
              request.outputDir,
              "${request.baseName}_p${info.pageOneBased}_${idx + 1}.${info.formatExtension}",
            )
          val bytes = extractImageBytes(imgObj, info.formatExtension)
          outFile.writeBytes(bytes)
          exported.add(outFile)
          onProgress(
            (idx + 1).toFloat() / toExport.size * 0.85f,
            "Exported image ${idx + 1}/${toExport.size}...",
          )
        }
      }

      val (primary, zipped) =
        if (exported.size > 1) {
          onProgress(0.92f, "Creating ZIP archive...")
          val zipFile = File(request.outputDir, "${request.baseName}_images.zip")
          OutputWriter.zipFiles(exported, zipFile)
          zipFile to true
        } else {
          exported.first() to false
        }

      onProgress(1f, "Extracted ${exported.size} image(s)")
      ExtractImagesResult(extractedFiles = exported, primaryOutput = primary, isZipped = zipped)
    }

  private fun collectObjectsFromResources(
    resources: PDResources,
    pageOneBased: Int,
    out: MutableList<Pair<EmbeddedImageInfo, PDImageXObject>>,
  ) {
    for (name in resources.xObjectNames) {
      val xObj = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
      when (xObj) {
        is PDImageXObject -> {
          val id = "p${pageOneBased}_${name.name}_${out.size}"
          val ext = detectFormatExtension(xObj)
          out.add(
            EmbeddedImageInfo(
              id = id,
              pageOneBased = pageOneBased,
              objectName = name.name,
              width = xObj.width,
              height = xObj.height,
              formatExtension = ext,
            ) to xObj
          )
        }
        is PDFormXObject -> {
          xObj.resources?.let { collectObjectsFromResources(it, pageOneBased, out) }
        }
      }
    }
  }

  private fun detectFormatExtension(img: PDImageXObject): String {
    val suffix = img.suffix?.lowercase()
    return when {
      suffix == "jpg" || suffix == "jpeg" -> "jpg"
      suffix == "jp2" -> "jp2"
      else -> "png"
    }
  }

  private fun extractImageBytes(img: PDImageXObject, ext: String): ByteArray {
    // Keep original JPEG/JP2 bitstream lossless when possible
    if (ext == "jpg" || ext == "jp2") {
      val rawStream =
        runCatching {
          img.cosObject.createRawInputStream().use { it.readBytes() }
        }.getOrNull()
      if (rawStream != null && rawStream.isNotEmpty()) {
        val filters = img.cosObject.getItem(COSName.FILTER)?.toString().orEmpty()
        if (filters.contains("DCTDecode") || filters.contains("JPXDecode")) {
          return rawStream
        }
      }
    }
    // Fallback: decode Bitmap and encode as lossless PNG
    val bitmap = img.image
    val baos = ByteArrayOutputStream()
    bitmap.compress(Bitmap.CompressFormat.PNG, 100, baos)
    return baos.toByteArray()
  }
}

// ---------------------------------------------------------------------------
// 15. Copy from PDF (positioned text layer extraction + empty-layer detection)
// ---------------------------------------------------------------------------

/** Normalized [0..1] bounding box for a selectable word/token on a PDF page. */
data class PdfTextSpan(
  val text: String,
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
)

data class PageTextLayer(
  val pageIndex0: Int,
  val fullText: String,
  val spans: List<PdfTextSpan>,
  val hasEmbeddedText: Boolean,
)

class CopyFromPdfUseCase @Inject constructor() {

  suspend fun extractPageTextLayer(
    file: File,
    pageIndex0: Int,
    password: String? = null,
  ): PageTextLayer =
    withContext(Dispatchers.IO) {
      PdfBoxLoader.load(file, password).use { doc ->
        if (pageIndex0 !in 0 until doc.numberOfPages) {
          throw IllegalArgumentException("Page ${pageIndex0 + 1} out of bounds.")
        }
        val page = doc.getPage(pageIndex0)
        val box = page.cropBox ?: page.mediaBox
        val pageW = box.width.coerceAtLeast(1f)
        val pageH = box.height.coerceAtLeast(1f)

        val collectedSpans = mutableListOf<PdfTextSpan>()
        val stripper =
          object : PDFTextStripper() {
            override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
              if (text.isBlank() || textPositions.isEmpty()) return
              var wordBuilder = StringBuilder()
              var minX = Float.MAX_VALUE
              var minY = Float.MAX_VALUE
              var maxX = Float.MIN_VALUE
              var maxY = Float.MIN_VALUE

              fun flushWord() {
                val w = wordBuilder.toString().trim()
                if (w.isNotEmpty() && minX < maxX && minY < maxY) {
                  collectedSpans.add(
                    PdfTextSpan(
                      text = w,
                      left = (minX / pageW).coerceIn(0f, 1f),
                      top = (minY / pageH).coerceIn(0f, 1f),
                      right = (maxX / pageW).coerceIn(0f, 1f),
                      bottom = (maxY / pageH).coerceIn(0f, 1f),
                    )
                  )
                }
                wordBuilder = StringBuilder()
                minX = Float.MAX_VALUE
                minY = Float.MAX_VALUE
                maxX = Float.MIN_VALUE
                maxY = Float.MIN_VALUE
              }

              for (tp in textPositions) {
                val ch = tp.unicode
                if (ch.isBlank()) {
                  flushWord()
                } else {
                  wordBuilder.append(ch)
                  val x0 = tp.xDirAdj
                  val x1 = tp.xDirAdj + tp.widthDirAdj
                  val yTop = tp.yDirAdj - tp.heightDir
                  val yBot = tp.yDirAdj
                  if (x0 < minX) minX = x0
                  if (x1 > maxX) maxX = x1
                  if (yTop < minY) minY = yTop
                  if (yBot > maxY) maxY = yBot
                }
              }
              flushWord()
              super.writeString(text, textPositions)
            }
          }
        stripper.startPage = pageIndex0 + 1
        stripper.endPage = pageIndex0 + 1
        val fullText = stripper.getText(doc).trim()
        PageTextLayer(
          pageIndex0 = pageIndex0,
          fullText = fullText,
          spans = collectedSpans,
          hasEmbeddedText = fullText.isNotBlank(),
        )
      }
    }
}
