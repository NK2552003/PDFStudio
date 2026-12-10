package com.pdftools.core.pdf.viewer

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.pdf.PdfRenderer
import android.os.ParcelFileDescriptor
import com.pdftools.core.ocr.MlKitOcrEngine
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfCoordinateMapper
import com.pdftools.core.pdf.PdfCorruptedException
import com.pdftools.core.pdf.PdfPageSizeInfo
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDColor
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDDeviceRGB
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionURI
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationLink
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.StringWriter
import java.text.Normalizer
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

/**
 * Default [PdfPageRenderer] implementation:
 * - Bitmaps & high-zoom tiles: Android native [PdfRenderer] (OS-bundled PDFium, Apache-2.0 AOSP, 0 MB APK cost)
 *   with a pooled open session per active file for smooth 60fps scrolling on 500-page PDFs.
 * - Text positions, Unicode reading order, outline, links, annotations & highlights: PDFBox-Android (Apache-2.0)
 *   streamed via [MemoryUsageSetting.setupTempFileOnly] to avoid OOM on 100 MB+ PDFs.
 * - Scanned page text fallback: [MlKitOcrEngine].
 */
@Singleton
class HybridPdfPageRenderer @Inject constructor() : PdfPageRenderer {

  override val engineName: String = "Hybrid Android PdfRenderer (System PDFium) + PDFBox-Android"

  private val renderMutex = Mutex()
  private var activeSessionPath: String? = null
  private var activeSessionMod: Long = 0L
  private var activePfd: ParcelFileDescriptor? = null
  private var activeRenderer: PdfRenderer? = null

  // Size bitmap cache to 1/6 of VM max heap (clamped to 12 MB..48 MB)
  private val maxCacheBytes: Long =
    (Runtime.getRuntime().maxMemory() / 6L).coerceIn(12L * 1024L * 1024L, 48L * 1024L * 1024L)

  private val bitmapCache =
    BoundedPageCache<Bitmap>(
      maxBytes = maxCacheBytes,
      sizeOfValue = { bmp ->
        runCatching { bmp.allocationByteCount.toLong() }.getOrElse { bmp.width.toLong() * bmp.height.toLong() * 4L }
      },
      // Leave GC to reclaim Compose-bound bitmaps cleanly without invalidating in-flight draw frames;
      // explicit evictions from closed documents are recycled on evictDocument/clearCache.
      onEvicted = { _, _ -> },
    )

  private val textCache =
    BoundedPageCache<PdfPageTextLayer>(
      maxBytes = 8L * 1024L * 1024L,
      sizeOfValue = { layer -> (layer.fullText.length * 2L + layer.words.size * 64L).coerceAtLeast(128L) },
    )

  override suspend fun inspectDocument(
    file: File,
    displayName: String,
    password: String?,
  ): PdfDocumentSummary =
    withContext(Dispatchers.IO) {
      loadPdDocument(file, displayName, password).use { doc ->
        val pageCount = doc.numberOfPages
        val sizes =
          (0 until pageCount).map { idx ->
            val page = doc.getPage(idx)
            val box = page.cropBox ?: page.mediaBox
            PdfPageSizeInfo(
              pageIndex = idx,
              widthPt = box.width,
              heightPt = box.height,
              rotationDegrees = page.rotation,
            )
          }
        val outline = extractOutline(doc)
        val info = doc.documentInformation
        val markInfo = doc.documentCatalog?.markInfo
        PdfDocumentSummary(
          file = file,
          displayName = displayName,
          pageCount = pageCount,
          pageSizes = sizes,
          outline = outline,
          isEncrypted = doc.isEncrypted,
          isTagged = markInfo?.isMarked == true || doc.documentCatalog?.structureTreeRoot != null,
          title = info?.title.orEmpty(),
          author = info?.author.orEmpty(),
          subject = info?.subject.orEmpty(),
          creator = info?.creator.orEmpty(),
          producer = info?.producer.orEmpty(),
          fileSizeBytes = file.length(),
        )
      }
    }

  override suspend fun renderPage(
    file: File,
    pageIndex: Int,
    targetWidthPx: Int,
    trimMargins: Boolean,
  ): Bitmap? {
    val clampedWidth = targetWidthPx.coerceIn(72, 2048)
    val key = "${file.absolutePath}:${file.lastModified()}:p$pageIndex:w$clampedWidth:t$trimMargins"
    bitmapCache.get(key)?.let { cached ->
      if (!cached.isRecycled) return cached
    }

    return withContext(Dispatchers.IO) {
      renderMutex.withLock {
        bitmapCache.get(key)?.let { cached ->
          if (!cached.isRecycled) return@withLock cached
        }
        runCatching {
          val renderer = getOrOpenRendererLocked(file) ?: return@withLock null
          if (pageIndex !in 0 until renderer.pageCount) return@withLock null
          renderer.openPage(pageIndex).use { page ->
            val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
            val w = clampedWidth
            val h = (w * aspect).roundToInt().coerceIn(72, 3072)
            val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawColor(Color.WHITE)
            page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)

            val finalBitmap =
              if (trimMargins) {
                cropWhitespaceMargins(bitmap).also { cropped ->
                  if (cropped !== bitmap) bitmap.recycle()
                }
              } else {
                bitmap
              }
            bitmapCache.put(key, finalBitmap)
            finalBitmap
          }
        }.getOrNull()
      }
    }
  }

  /**
   * Renders a high-resolution rectangular tile ([regionRect] in normalized 0..1 page coordinates)
   * using [PdfRenderer.Page.render] matrix clipping so zoomed viewports stay crisp without
   * allocating a full multi-megapixel bitmap.
   */
  override suspend fun renderTile(
    file: File,
    pageIndex: Int,
    fullPageWidthPx: Int,
    fullPageHeightPx: Int,
    regionRect: NormalizedRect,
  ): Bitmap? {
    val clampedRect = regionRect.clamped()
    val tileW = ((clampedRect.right - clampedRect.left) * fullPageWidthPx).roundToInt().coerceIn(64, 1600)
    val tileH = ((clampedRect.bottom - clampedRect.top) * fullPageHeightPx).roundToInt().coerceIn(64, 1600)
    val key =
      "${file.absolutePath}:${file.lastModified()}:tile:p$pageIndex:" +
        "${(clampedRect.left * 100).roundToInt()}_${(clampedRect.top * 100).roundToInt()}_" +
        "${tileW}x$tileH"
    bitmapCache.get(key)?.let { if (!it.isRecycled) return it }

    return withContext(Dispatchers.IO) {
      renderMutex.withLock {
        bitmapCache.get(key)?.let { if (!it.isRecycled) return@withLock it }
        runCatching {
          val renderer = getOrOpenRendererLocked(file) ?: return@withLock null
          if (pageIndex !in 0 until renderer.pageCount) return@withLock null
          renderer.openPage(pageIndex).use { page ->
            val scaleX = fullPageWidthPx.toFloat() / page.width.coerceAtLeast(1)
            val scaleY = fullPageHeightPx.toFloat() / page.height.coerceAtLeast(1)
            val offsetX = -clampedRect.left * fullPageWidthPx
            val offsetY = -clampedRect.top * fullPageHeightPx

            val matrix = Matrix().apply {
              postScale(scaleX, scaleY)
              postTranslate(offsetX, offsetY)
            }
            val bitmap = Bitmap.createBitmap(tileW, tileH, Bitmap.Config.ARGB_8888)
            Canvas(bitmap).drawColor(Color.WHITE)
            page.render(
              bitmap,
              Rect(0, 0, tileW, tileH),
              matrix,
              PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY,
            )
            bitmapCache.put(key, bitmap)
            bitmap
          }
        }.getOrNull()
      }
    }
  }

  override suspend fun extractPageTextLayer(
    file: File,
    pageIndex: Int,
    password: String?,
    ocrFallback: Boolean,
  ): PdfPageTextLayer {
    val key = "${file.absolutePath}:${file.lastModified()}:txt:p$pageIndex:ocr$ocrFallback"
    textCache.get(key)?.let { return it }

    return withContext(Dispatchers.IO) {
      val extracted =
        runCatching {
          loadPdDocument(file, file.name, password).use { doc ->
            if (pageIndex !in 0 until doc.numberOfPages) {
              return@use PdfPageTextLayer(pageIndex, "", emptyList())
            }
            val page = doc.getPage(pageIndex)
            val box = page.cropBox ?: page.mediaBox
            val (visW, visH) = PdfCoordinateMapper.visualDimensions(box, page.rotation)

            val positionedWords = mutableListOf<PdfWordBox>()
            val lineBuilder = StringBuilder()
            var lineCounter = 0

            val stripper =
              object : PDFTextStripper() {
                init {
                  sortByPosition = true
                  startPage = pageIndex + 1
                  endPage = pageIndex + 1
                }

                override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                  val normalized = Normalizer.normalize(text, Normalizer.Form.NFC)
                  if (normalized.isBlank() || textPositions.isEmpty()) {
                    super.writeString(text, textPositions)
                    return
                  }
                  // Group contiguous non-whitespace tokens into words while preserving Unicode clusters
                  var idx = 0
                  val n = textPositions.size
                  while (idx < n) {
                    while (idx < n && textPositions[idx].unicode.isNullOrBlank()) idx++
                    if (idx >= n) break
                    val startIdx = idx
                    val wordSb = StringBuilder()
                    var minX = Float.MAX_VALUE
                    var maxX = Float.MIN_VALUE
                    var minY = Float.MAX_VALUE
                    var maxY = Float.MIN_VALUE
                    while (idx < n && !textPositions[idx].unicode.isNullOrBlank()) {
                      val tp = textPositions[idx]
                      wordSb.append(tp.unicode)
                      val x0 = tp.xDirAdj
                      val x1 = x0 + tp.widthDirAdj
                      val yTop = tp.yDirAdj - tp.heightDir.coerceAtLeast(tp.fontSizeInPt * 0.8f)
                      val yBot = tp.yDirAdj + tp.heightDir * 0.2f
                      minX = min(minX, x0)
                      maxX = max(maxX, x1)
                      minY = min(minY, yTop)
                      maxY = max(maxY, yBot)
                      idx++
                    }
                    val wordText = Normalizer.normalize(wordSb.toString(), Normalizer.Form.NFC).trim()
                    if (wordText.isNotEmpty() && visW > 0f && visH > 0f) {
                      val charStart = lineBuilder.length
                      if (lineBuilder.isNotEmpty() && !lineBuilder.endsWith('\n') && !lineBuilder.endsWith(' ')) {
                        lineBuilder.append(' ')
                      }
                      val actualStart = lineBuilder.length
                      lineBuilder.append(wordText)
                      val rect =
                        NormalizedRect(
                          left = (minX / visW).coerceIn(0f, 1f),
                          top = (minY / visH).coerceIn(0f, 1f),
                          right = (maxX / visW).coerceIn(0f, 1f),
                          bottom = (maxY / visH).coerceIn(0f, 1f),
                        ).clamped()
                      positionedWords.add(
                        PdfWordBox(
                          text = wordText,
                          rect = rect,
                          lineIndex = lineCounter,
                          charStart = actualStart,
                          charEnd = lineBuilder.length,
                        )
                      )
                    }
                    if (idx == startIdx) idx++
                  }
                  super.writeString(text, textPositions)
                }

                override fun writeLineSeparator() {
                  lineCounter++
                  lineBuilder.append('\n')
                  super.writeLineSeparator()
                }
              }

            val writer = StringWriter()
            stripper.writeText(doc, writer)
            val fullText =
              Normalizer.normalize(
                lineBuilder.toString().ifBlank { writer.toString() },
                Normalizer.Form.NFC,
              ).trim()

            val colLeft = positionedWords.minOfOrNull { it.rect.left }?.coerceIn(0.02f, 0.35f) ?: 0.08f
            val colRight = positionedWords.maxOfOrNull { it.rect.right }?.coerceIn(0.65f, 0.98f) ?: 0.92f

            PdfPageTextLayer(
              pageIndex = pageIndex,
              fullText = fullText,
              words = positionedWords,
              textColumnLeft = colLeft,
              textColumnRight = colRight,
              usedOcr = false,
            )
          }
        }.getOrElse { PdfPageTextLayer(pageIndex, "", emptyList()) }

      val finalLayer =
        if (ocrFallback && extracted.fullText.length < 10) {
          runOcrFallback(file, pageIndex) ?: extracted
        } else {
          extracted
        }

      textCache.put(key, finalLayer)
      finalLayer
    }
  }

  private suspend fun runOcrFallback(file: File, pageIndex: Int): PdfPageTextLayer? {
    val bmp = renderPage(file, pageIndex, targetWidthPx = 1024, trimMargins = false) ?: return null
    val pngBytes =
      ByteArrayOutputStream().use { out ->
        bmp.compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
      }
    val ocr = runCatching { MlKitOcrEngine().recognizePage(pageIndex, pngBytes, "eng") }.getOrNull()
      ?: return null
    if (ocr.fullText.isBlank() && ocr.words.isEmpty()) return null

    val words =
      ocr.words.mapIndexed { idx, w ->
        PdfWordBox(
          text = w.text,
          rect = NormalizedRect(w.left, w.top, w.right, w.bottom).clamped(),
          lineIndex = idx,
        )
      }
    val colLeft = words.minOfOrNull { it.rect.left }?.coerceIn(0.02f, 0.35f) ?: 0.08f
    val colRight = words.maxOfOrNull { it.rect.right }?.coerceIn(0.65f, 0.98f) ?: 0.92f
    return PdfPageTextLayer(
      pageIndex = pageIndex,
      fullText = ocr.fullText.trim(),
      words = words,
      textColumnLeft = colLeft,
      textColumnRight = colRight,
      usedOcr = true,
    )
  }

  override suspend fun extractPageLinks(
    file: File,
    pageIndex: Int,
    password: String?,
  ): List<PdfPageLink> =
    withContext(Dispatchers.IO) {
      runCatching {
        loadPdDocument(file, file.name, password).use { doc ->
          if (pageIndex !in 0 until doc.numberOfPages) return@use emptyList()
          val page = doc.getPage(pageIndex)
          val box = page.cropBox ?: page.mediaBox
          val links = mutableListOf<PdfPageLink>()

          for (annot in page.annotations.orEmpty()) {
            if (annot !is PDAnnotationLink) continue
            val pdfRect = annot.rectangle ?: continue
            val normRect = PdfCoordinateMapper.pdfRectToNormalized(pdfRect, box, page.rotation)

            // Security: strictly ignore JavaScript / Launch / embedded-execution actions!
            val action = annot.action
            when (action) {
              is PDActionURI -> {
                val uri = action.uri?.trim().orEmpty()
                if (uri.isEmpty()) continue
                val lower = uri.lowercase(Locale.US)
                // Block javascript:, file:, data: schemes
                if (lower.startsWith("javascript:") || lower.startsWith("file:") || lower.startsWith("data:")) {
                  continue
                }
                val kind =
                  when {
                    lower.startsWith("mailto:") -> PdfLinkKind.EMAIL
                    lower.startsWith("tel:") -> PdfLinkKind.PHONE
                    lower.startsWith("http://") || lower.startsWith("https://") -> PdfLinkKind.EXTERNAL_URL
                    else -> continue
                  }
                links.add(PdfPageLink(kind = kind, rect = normRect, targetUri = uri, label = uri))
              }
              is PDActionGoTo -> {
                val dest = action.destination as? PDPageDestination
                val destPageIdx = dest?.retrievePageNumber()
                if (destPageIdx != null && destPageIdx in 0 until doc.numberOfPages) {
                  links.add(
                    PdfPageLink(
                      kind = PdfLinkKind.INTERNAL_PAGE,
                      rect = normRect,
                      targetPageIndex = destPageIdx,
                      label = "Page ${destPageIdx + 1}",
                    )
                  )
                }
              }
              else -> {
                val directDest = annot.destination as? PDPageDestination
                val destPageIdx = directDest?.retrievePageNumber()
                if (destPageIdx != null && destPageIdx in 0 until doc.numberOfPages) {
                  links.add(
                    PdfPageLink(
                      kind = PdfLinkKind.INTERNAL_PAGE,
                      rect = normRect,
                      targetPageIndex = destPageIdx,
                      label = "Page ${destPageIdx + 1}",
                    )
                  )
                }
              }
            }
          }
          links
        }
      }.getOrDefault(emptyList())
    }

  override suspend fun extractPageAnnotations(
    file: File,
    pageIndex: Int,
    password: String?,
  ): List<PdfPageAnnotation> =
    withContext(Dispatchers.IO) {
      runCatching {
        loadPdDocument(file, file.name, password).use { doc ->
          if (pageIndex !in 0 until doc.numberOfPages) return@use emptyList()
          val page = doc.getPage(pageIndex)
          val box = page.cropBox ?: page.mediaBox
          val out = mutableListOf<PdfPageAnnotation>()
          page.annotations.orEmpty().forEachIndexed { idx, annot ->
            val subtype = annot.subtype.orEmpty()
            if (subtype == "Link" || subtype == "Widget") return@forEachIndexed
            val pdfRect = annot.rectangle ?: return@forEachIndexed
            val normRect = PdfCoordinateMapper.pdfRectToNormalized(pdfRect, box, page.rotation)
            val contents = annot.contents.orEmpty()
            val author = annot.cosObject.getString(COSName.T).orEmpty()
            val mod = annot.modifiedDate.orEmpty()
            out.add(
              PdfPageAnnotation(
                id = "${pageIndex}_$idx",
                subtype = subtype.ifBlank { "Note" },
                rect = normRect,
                author = author,
                contents = contents,
                modifiedDate = mod,
              )
            )
          }
          out
        }
      }.getOrDefault(emptyList())
    }

  override suspend fun addHighlightAnnotation(
    file: File,
    outputFile: File,
    pageIndex: Int,
    rects: List<NormalizedRect>,
    note: String,
    password: String?,
  ): File =
    withContext(Dispatchers.IO) {
      require(rects.isNotEmpty()) { "Select at least one text region to highlight." }
      loadPdDocument(file, file.name, password).use { doc ->
        if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
        val page = doc.getPage(pageIndex.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0)))
        val box = page.cropBox ?: page.mediaBox

        val pdfRects = rects.map { PdfCoordinateMapper.normalizedRectToPdfRect(it, box, page.rotation) }
        val minX = pdfRects.minOf { it.lowerLeftX }
        val minY = pdfRects.minOf { it.lowerLeftY }
        val maxX = pdfRects.maxOf { it.upperRightX }
        val maxY = pdfRects.maxOf { it.upperRightY }

        val quadPoints = FloatArray(pdfRects.size * 8)
        pdfRects.forEachIndexed { i, r ->
          val base = i * 8
          // PDF quadPoints order: top-left, top-right, bottom-left, bottom-right
          quadPoints[base] = r.lowerLeftX
          quadPoints[base + 1] = r.upperRightY
          quadPoints[base + 2] = r.upperRightX
          quadPoints[base + 3] = r.upperRightY
          quadPoints[base + 4] = r.lowerLeftX
          quadPoints[base + 5] = r.lowerLeftY
          quadPoints[base + 6] = r.upperRightX
          quadPoints[base + 7] = r.lowerLeftY
        }

        val highlight = PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT).apply {
          rectangle = com.tom_roush.pdfbox.pdmodel.common.PDRectangle(minX, minY, maxX - minX, maxY - minY)
          this.quadPoints = quadPoints
          color = PDColor(floatArrayOf(1f, 0.92f, 0.23f), PDDeviceRGB.INSTANCE)
          constantOpacity = 0.45f
          if (note.isNotBlank()) contents = note
          cosObject.setString(COSName.T, "PDF Tools Reader")
        }
        page.annotations.add(highlight)
        outputFile.parentFile?.mkdirs()
        doc.save(outputFile)
      }
      evictDocument(outputFile)
      outputFile
    }

  override fun evictDocument(file: File) {
    bitmapCache.removePrefix("${file.absolutePath}:")
    textCache.removePrefix("${file.absolutePath}:")
    if (activeSessionPath == file.absolutePath) {
      closeActiveRenderer()
    }
  }

  override fun clearCache() {
    bitmapCache.clear()
    textCache.clear()
    closeActiveRenderer()
  }

  override fun cacheStats(): PageCacheStats = bitmapCache.stats()

  private fun getOrOpenRendererLocked(file: File): PdfRenderer? {
    val path = file.absolutePath
    val mod = file.lastModified()
    if (activeSessionPath == path && activeSessionMod == mod && activeRenderer != null) {
      return activeRenderer
    }
    closeActiveRenderer()
    return runCatching {
      val pfd = ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY)
      val renderer = PdfRenderer(pfd)
      activeSessionPath = path
      activeSessionMod = mod
      activePfd = pfd
      activeRenderer = renderer
      renderer
    }.getOrNull()
  }

  private fun closeActiveRenderer() {
    runCatching { activeRenderer?.close() }
    runCatching { activePfd?.close() }
    activeRenderer = null
    activePfd = null
    activeSessionPath = null
    activeSessionMod = 0L
  }

  private fun loadPdDocument(file: File, displayName: String, password: String?): PDDocument {
    if (!file.exists() || file.length() == 0L) {
      throw PdfCorruptedException("PDF file is empty or missing.")
    }
    return try {
      if (password != null) {
        PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly())
      } else {
        PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
      }
    } catch (e: InvalidPasswordException) {
      if (password == null) throw PdfPasswordRequiredException(displayName, cause = e)
      else throw PdfWrongPasswordException(cause = e)
    } catch (e: Exception) {
      throw PdfCorruptedException("Could not open $displayName: ${e.message ?: "malformed PDF"}", e)
    }
  }

  private fun extractOutline(doc: PDDocument): List<PdfOutlineNode> {
    val root = doc.documentCatalog?.documentOutline ?: return emptyList()
    fun walk(first: PDOutlineItem?, level: Int): List<PdfOutlineNode> {
      val nodes = mutableListOf<PdfOutlineNode>()
      var current = first
      var guard = 0
      while (current != null && guard++ < 500) {
        val pageIdx =
          runCatching {
            val page = current.findDestinationPage(doc)
            if (page != null) doc.pages.indexOf(page) else 0
          }.getOrDefault(0).coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0))
        nodes.add(
          PdfOutlineNode(
            title = current.title?.trim().orEmpty().ifBlank { "Untitled section" },
            pageIndex = pageIdx,
            level = level,
            children = walk(current.firstChild, level + 1),
          )
        )
        current = current.nextSibling
      }
      return nodes
    }
    return walk(root.firstChild, 0)
  }

  /**
   * Auto-crops surrounding white page margins while keeping a comfortable 2.5% breathing margin.
   */
  private fun cropWhitespaceMargins(src: Bitmap): Bitmap {
    val w = src.width
    val h = src.height
    if (w < 40 || h < 40) return src
    val step = max(2, min(w, h) / 140)
    var minX = w
    var maxX = 0
    var minY = h
    var maxY = 0
    val row = IntArray(w)
    for (y in 0 until h step step) {
      src.getPixels(row, 0, w, 0, y, w, 1)
      for (x in 0 until w step step) {
        val px = row[x]
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        if (r < 245 || g < 245 || b < 245) {
          if (x < minX) minX = x
          if (x > maxX) maxX = x
          if (y < minY) minY = y
          if (y > maxY) maxY = y
        }
      }
    }
    if (maxX <= minX || maxY <= minY) return src
    val padX = (w * 0.025f).roundToInt()
    val padY = (h * 0.025f).roundToInt()
    val left = (minX - padX).coerceAtLeast(0)
    val top = (minY - padY).coerceAtLeast(0)
    val right = (maxX + padX).coerceAtMost(w)
    val bottom = (maxY + padY).coerceAtMost(h)
    val cropW = right - left
    val cropH = bottom - top
    if (cropW < w * 0.25f || cropH < h * 0.25f) return src
    return Bitmap.createBitmap(src, left, top, cropW, cropH)
  }
}
