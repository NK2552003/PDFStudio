package com.pdftools.core.pdf.viewer

import android.graphics.Bitmap
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfPageSizeInfo
import kotlinx.serialization.Serializable
import java.io.File

/**
 * Positioned word or text span extracted from a PDF page (normalized 0..1 visual coordinates).
 */
@Serializable
data class PdfWordBox(
  val text: String,
  val rect: NormalizedRect,
  val lineIndex: Int = 0,
  val charStart: Int = 0,
  val charEnd: Int = 0,
)

/**
 * Full extracted text layer for one PDF page, including word boxes, reading-order full text,
 * and detected text-column horizontal bounds for double-tap smart zoom.
 */
data class PdfPageTextLayer(
  val pageIndex: Int,
  val fullText: String,
  val words: List<PdfWordBox>,
  val textColumnLeft: Float = 0.08f,
  val textColumnRight: Float = 0.92f,
  val usedOcr: Boolean = false,
)

enum class PdfLinkKind {
  INTERNAL_PAGE,
  EXTERNAL_URL,
  EMAIL,
  PHONE,
}

data class PdfPageLink(
  val kind: PdfLinkKind,
  val rect: NormalizedRect,
  val targetPageIndex: Int? = null,
  val targetUri: String? = null,
  val label: String = "",
)

data class PdfPageAnnotation(
  val id: String,
  val subtype: String,
  val rect: NormalizedRect,
  val author: String = "",
  val contents: String = "",
  val modifiedDate: String = "",
)

data class PdfOutlineNode(
  val title: String,
  val pageIndex: Int,
  val level: Int,
  val children: List<PdfOutlineNode> = emptyList(),
)

data class PdfDocumentSummary(
  val file: File,
  val displayName: String,
  val pageCount: Int,
  val pageSizes: List<PdfPageSizeInfo>,
  val outline: List<PdfOutlineNode>,
  val isEncrypted: Boolean,
  val isTagged: Boolean,
  val title: String,
  val author: String,
  val subject: String,
  val creator: String,
  val producer: String,
  val fileSizeBytes: Long,
)

/**
 * Swappable PDF page rendering & structural inspection engine interface.
 * Default implementation ([HybridPdfPageRenderer]) uses Android's built-in PDFium-backed
 * [android.graphics.pdf.PdfRenderer] for bitmaps/tiles + PDFBox-Android for Unicode text,
 * links, annotations, outline, and OCR fallback.
 */
interface PdfPageRenderer {
  val engineName: String

  suspend fun inspectDocument(
    file: File,
    displayName: String = file.name,
    password: String? = null,
  ): PdfDocumentSummary

  suspend fun renderPage(
    file: File,
    pageIndex: Int,
    targetWidthPx: Int,
    trimMargins: Boolean = false,
  ): Bitmap?

  suspend fun renderTile(
    file: File,
    pageIndex: Int,
    fullPageWidthPx: Int,
    fullPageHeightPx: Int,
    regionRect: NormalizedRect,
  ): Bitmap?

  suspend fun extractPageTextLayer(
    file: File,
    pageIndex: Int,
    password: String? = null,
    ocrFallback: Boolean = false,
  ): PdfPageTextLayer

  suspend fun extractPageLinks(
    file: File,
    pageIndex: Int,
    password: String? = null,
  ): List<PdfPageLink>

  suspend fun extractPageAnnotations(
    file: File,
    pageIndex: Int,
    password: String? = null,
  ): List<PdfPageAnnotation>

  suspend fun addHighlightAnnotation(
    file: File,
    outputFile: File,
    pageIndex: Int,
    rects: List<NormalizedRect>,
    note: String = "",
    password: String? = null,
  ): File

  fun evictDocument(file: File)
  fun clearCache()
  fun cacheStats(): PageCacheStats
}

data class PageCacheStats(
  val currentBytes: Long,
  val maxBytes: Long,
  val entryCount: Int,
  val hitCount: Int,
  val missCount: Int,
  val evictionCount: Int,
)

/**
 * Memory-bounded LRU cache for rendered page bitmaps / byte buffers.
 * Pure Kotlin (no Android framework dependency) so eviction and memory ceilings are deterministic
 * and directly unit-testable on the JVM.
 */
class BoundedPageCache<V : Any>(
  val maxBytes: Long,
  private val sizeOfValue: (V) -> Long,
  private val onEvicted: (key: String, value: V) -> Unit = { _, _ -> },
) {
  private val map = LinkedHashMap<String, V>(16, 0.75f, true)
  private var currentBytes: Long = 0L
  private var hits: Int = 0
  private var misses: Int = 0
  private var evictions: Int = 0

  @Synchronized
  fun get(key: String): V? {
    val value = map[key]
    if (value != null) {
      hits++
    } else {
      misses++
    }
    return value
  }

  @Synchronized
  fun put(key: String, value: V) {
    val itemBytes = sizeOfValue(value).coerceAtLeast(1L)
    if (itemBytes > maxBytes) {
      // Too big for cache; don't thrash existing entries
      return
    }
    val previous = map.put(key, value)
    if (previous != null) {
      currentBytes -= sizeOfValue(previous).coerceAtLeast(1L)
      if (previous !== value) onEvicted(key, previous)
    }
    currentBytes += itemBytes
    trimToSize(maxBytes)
  }

  @Synchronized
  fun removePrefix(prefix: String) {
    val iterator = map.entries.iterator()
    while (iterator.hasNext()) {
      val entry = iterator.next()
      if (entry.key.startsWith(prefix)) {
        currentBytes -= sizeOfValue(entry.value).coerceAtLeast(1L)
        iterator.remove()
        evictions++
        onEvicted(entry.key, entry.value)
      }
    }
    if (currentBytes < 0L) currentBytes = 0L
  }

  @Synchronized
  fun trimToSize(targetMaxBytes: Long) {
    val iterator = map.entries.iterator()
    while (currentBytes > targetMaxBytes && iterator.hasNext()) {
      val eldest = iterator.next()
      currentBytes -= sizeOfValue(eldest.value).coerceAtLeast(1L)
      iterator.remove()
      evictions++
      onEvicted(eldest.key, eldest.value)
    }
    if (currentBytes < 0L) currentBytes = 0L
  }

  @Synchronized
  fun clear() {
    val snapshot = map.entries.toList()
    map.clear()
    currentBytes = 0L
    snapshot.forEach { (k, v) ->
      evictions++
      onEvicted(k, v)
    }
  }

  @Synchronized
  fun stats(): PageCacheStats =
    PageCacheStats(
      currentBytes = currentBytes,
      maxBytes = maxBytes,
      entryCount = map.size,
      hitCount = hits,
      missCount = misses,
      evictionCount = evictions,
    )
}
