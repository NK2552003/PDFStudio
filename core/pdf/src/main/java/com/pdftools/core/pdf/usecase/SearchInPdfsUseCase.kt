package com.pdftools.core.pdf.usecase

import android.graphics.Bitmap
import com.pdftools.core.data.local.IndexedPdfFileEntity
import com.pdftools.core.data.local.IndexedPdfPageEntity
import com.pdftools.core.data.repository.ViewerDataRepository
import com.pdftools.core.ocr.MlKitOcrEngine
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.text.Normalizer
import java.util.regex.Pattern
import javax.inject.Inject
import javax.inject.Singleton

enum class SearchQueryMode(val label: String) {
  EXACT_PHRASE("Exact phrase"),
  ALL_WORDS("All words"),
  ANY_WORD("Any word"),
  REGEX("Regex"),
}

data class MultiPdfSearchOptions(
  val query: String,
  val mode: SearchQueryMode = SearchQueryMode.ALL_WORDS,
  val caseSensitive: Boolean = false,
  val wholeWord: Boolean = false,
  val includeScannedOcr: Boolean = false,
)

data class SearchSnippetMatch(
  val fileKey: String,
  val displayName: String,
  val localPath: String,
  val uriString: String,
  val pageIndex: Int, // 0-based
  val matchCountOnPage: Int,
  val snippet: String,
  val highlightStart: Int,
  val highlightEnd: Int,
)

data class SearchFileResultGroup(
  val fileKey: String,
  val displayName: String,
  val localPath: String,
  val uriString: String,
  val totalMatches: Int,
  val pageMatches: List<SearchSnippetMatch>,
)

data class SearchExecutionSummary(
  val query: String,
  val totalFilesMatched: Int,
  val totalMatches: Int,
  val groups: List<SearchFileResultGroup>,
  val indexedFileCount: Int,
  val indexedPageCount: Int,
)

data class IndexablePdfSource(
  val fileKey: String,
  val displayName: String,
  val uriString: String,
  val localFile: File,
  val lastModifiedMillis: Long = localFile.lastModified(),
)

/**
 * Pure-Kotlin query parser, FTS4 query builder, and Unicode-safe matcher supporting
 * Exact Phrase, All Words, Any Word, Regex, Case sensitivity, Whole Word, and Devanagari/Arabic/CJK.
 */
object PdfQueryMatcher {

  /**
   * Builds a safe SQLite FTS4 `MATCH` expression for pre-filtering indexed pages.
   * Returns null when full scan is required (e.g., Regex mode or non-ASCII scripts where
   * SQLite's default simple tokenizer may not segment CJK/Devanagari conjuncts).
   */
  fun buildSafeFts4Query(rawQuery: String, mode: SearchQueryMode): String? {
    val trimmed = Normalizer.normalize(rawQuery, Normalizer.Form.NFC).trim()
    if (trimmed.isEmpty() || mode == SearchQueryMode.REGEX) return null
    // Non-ASCII scripts (Devanagari, Arabic, CJK) bypass FTS4 simple tokenizer to guarantee 100% recall
    if (trimmed.any { it.code > 127 }) return null

    val words =
      trimmed
        .split(Regex("\\s+"))
        .map { it.replace(Regex("[^\\p{L}\\p{N}_-]"), "") }
        .filter { it.isNotEmpty() }
    if (words.isEmpty()) return null

    return when (mode) {
      SearchQueryMode.EXACT_PHRASE -> "\"${words.joinToString(" ")}\""
      SearchQueryMode.ALL_WORDS -> words.joinToString(" ") { "$it*" }
      SearchQueryMode.ANY_WORD -> words.joinToString(" OR ") { "$it*" }
      SearchQueryMode.REGEX -> null
    }
  }

  /**
   * Matches [pageText] against [options] and returns `(matchCount, firstMatchRange)` or null if no match.
   */
  fun matchPageText(pageText: String, options: MultiPdfSearchOptions): Pair<Int, IntRange>? {
    val text = Normalizer.normalize(pageText, Normalizer.Form.NFC)
    val query = Normalizer.normalize(options.query, Normalizer.Form.NFC).trim()
    if (text.isEmpty() || query.isEmpty()) return null

    val flags =
      (if (options.caseSensitive) 0 else Pattern.CASE_INSENSITIVE or Pattern.UNICODE_CASE) or
        Pattern.UNICODE_CHARACTER_CLASS

    fun compileTerm(term: String): Pattern {
      val escaped = Pattern.quote(term)
      val expr =
        if (options.wholeWord) {
          "(?<![\\p{L}\\p{M}\\p{N}_])$escaped(?![\\p{L}\\p{M}\\p{N}_])"
        } else {
          escaped
        }
      return Pattern.compile(expr, flags)
    }

    return when (options.mode) {
      SearchQueryMode.EXACT_PHRASE -> {
        val m = compileTerm(query).matcher(text)
        var count = 0
        var firstRange: IntRange? = null
        while (m.find()) {
          if (firstRange == null) firstRange = m.start() until m.end()
          count++
        }
        if (count > 0 && firstRange != null) count to firstRange else null
      }

      SearchQueryMode.ALL_WORDS -> {
        val terms = query.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return null
        var totalHits = 0
        var earliest: IntRange? = null
        for (term in terms) {
          val m = compileTerm(term).matcher(text)
          var termHits = 0
          while (m.find()) {
            val range = m.start() until m.end()
            if (earliest == null || range.first < earliest.first) earliest = range
            termHits++
          }
          if (termHits == 0) return null
          totalHits += termHits
        }
        if (earliest != null) totalHits to earliest else null
      }

      SearchQueryMode.ANY_WORD -> {
        val terms = query.split(Regex("\\s+")).filter { it.isNotBlank() }
        if (terms.isEmpty()) return null
        var totalHits = 0
        var earliest: IntRange? = null
        for (term in terms) {
          val m = compileTerm(term).matcher(text)
          while (m.find()) {
            val range = m.start() until m.end()
            if (earliest == null || range.first < earliest.first) earliest = range
            totalHits++
          }
        }
        if (totalHits > 0 && earliest != null) totalHits to earliest else null
      }

      SearchQueryMode.REGEX -> {
        val pattern =
          runCatching { Pattern.compile(query, flags) }.getOrElse {
            throw IllegalArgumentException("Invalid regular expression: ${it.message}")
          }
        val m = pattern.matcher(text)
        var count = 0
        var firstRange: IntRange? = null
        while (m.find()) {
          if (firstRange == null) firstRange = m.start() until m.end()
          count++
          if (m.start() == m.end()) break
        }
        if (count > 0 && firstRange != null) count to firstRange else null
      }
    }
  }

  /**
   * Extracts a clean surrounding snippet with highlight offsets inside the snippet string.
   */
  fun buildSnippet(pageText: String, range: IntRange, radiusChars: Int = 55): Triple<String, Int, Int> {
    val clean = Normalizer.normalize(pageText, Normalizer.Form.NFC)
    val start = (range.first - radiusChars).coerceAtLeast(0)
    val end = (range.last + 1 + radiusChars).coerceAtMost(clean.length)
    val prefix = if (start > 0) "…" else ""
    val suffix = if (end < clean.length) "…" else ""
    val body = clean.substring(start, end).replace('\n', ' ').replace('\r', ' ')
    val hlStart = prefix.length + (range.first - start).coerceAtLeast(0)
    val hlEnd = (prefix.length + (range.last + 1 - start)).coerceIn(hlStart, prefix.length + body.length)
    return Triple("$prefix$body$suffix", hlStart, hlEnd)
  }
}

@Singleton
class SearchInPdfsUseCase @Inject constructor(
  private val viewerDataRepository: ViewerDataRepository,
  private val pageRenderer: PdfPageRenderer,
) {

  /**
   * Incrementally indexes [sources] into Room FTS4, skipping unchanged files unless OCR is newly
   * requested on a file previously indexed without OCR.
   */
  suspend fun indexSources(
    sources: List<IndexablePdfSource>,
    includeScannedOcr: Boolean,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): Pair<Int, Int> =
    withContext(Dispatchers.IO) {
      var newlyIndexedFiles = 0
      var totalIndexedPages = 0
      val total = sources.size.coerceAtLeast(1)

      sources.forEachIndexed { fileIdx, src ->
        if (isCancelled()) throw CancellationException("Indexing cancelled")
        val existing = viewerDataRepository.getIndexedFile(src.fileKey)
        val fileSize = src.localFile.length()
        val unchanged =
          existing != null &&
            existing.fileSizeBytes == fileSize &&
            existing.lastModifiedMillis == src.lastModifiedMillis &&
            (!includeScannedOcr || existing.indexedWithOcr)

        if (unchanged) {
          totalIndexedPages += existing.pageCount
          onProgress((fileIdx + 1).toFloat() / total * 0.65f, "Up to date: ${src.displayName}")
          return@forEachIndexed
        }

        onProgress(fileIdx.toFloat() / total * 0.65f, "Indexing ${src.displayName}…")
        val pages = mutableListOf<IndexedPdfPageEntity>()
        val pageCount =
          PdfBoxLoader.load(src.localFile, null).use { doc ->
            val stripper = PDFTextStripper().apply { sortByPosition = true }
            val count = doc.numberOfPages
            for (p in 0 until count) {
              if (isCancelled()) throw CancellationException("Indexing cancelled")
              stripper.startPage = p + 1
              stripper.endPage = p + 1
              var text = Normalizer.normalize(runCatching { stripper.getText(doc) }.getOrDefault(""), Normalizer.Form.NFC).trim()

              if (includeScannedOcr && text.length < 10) {
                val bmp = pageRenderer.renderPage(src.localFile, p, targetWidthPx = 960)
                if (bmp != null) {
                  val png = ByteArrayOutputStream().use { out ->
                    bmp.compress(Bitmap.CompressFormat.PNG, 95, out)
                    out.toByteArray()
                  }
                  val ocr = runCatching { MlKitOcrEngine().recognizePage(p, png, "eng") }.getOrNull()
                  if (ocr != null && ocr.fullText.isNotBlank()) {
                    text = Normalizer.normalize(ocr.fullText.trim(), Normalizer.Form.NFC)
                  }
                }
              }
              pages.add(
                IndexedPdfPageEntity(
                  fileKey = src.fileKey,
                  displayName = src.displayName,
                  pageIndex = p,
                  pageText = text,
                )
              )
            }
            count
          }

        viewerDataRepository.replaceFileIndex(
          file =
            IndexedPdfFileEntity(
              fileKey = src.fileKey,
              displayName = src.displayName,
              uriString = src.uriString,
              localPath = src.localFile.absolutePath,
              fileSizeBytes = fileSize,
              lastModifiedMillis = src.lastModifiedMillis,
              pageCount = pageCount,
              indexedWithOcr = includeScannedOcr,
            ),
          pages = pages,
        )
        newlyIndexedFiles++
        totalIndexedPages += pageCount
      }
      newlyIndexedFiles to totalIndexedPages
    }

  suspend fun indexAndSearch(
    sources: List<IndexablePdfSource>,
    options: MultiPdfSearchOptions,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): SearchExecutionSummary =
    withContext(Dispatchers.IO) {
      if (sources.isNotEmpty()) {
        indexSources(sources, options.includeScannedOcr, onProgress, isCancelled)
      }
      onProgress(0.75f, "Searching full-text index…")
      val summary = searchExistingIndex(options, allowedFileKeys = sources.map { it.fileKey }.toSet().takeIf { it.isNotEmpty() })
      onProgress(1f, "Found ${summary.totalMatches} match(es) in ${summary.totalFilesMatched} file(s)")
      summary
    }

  suspend fun searchExistingIndex(
    options: MultiPdfSearchOptions,
    allowedFileKeys: Set<String>? = null,
  ): SearchExecutionSummary =
    withContext(Dispatchers.IO) {
      val indexedFiles = viewerDataRepository.getAllIndexedFiles().associateBy { it.fileKey }
      val ftsQuery = PdfQueryMatcher.buildSafeFts4Query(options.query, options.mode)
      val candidates =
        if (ftsQuery != null) viewerDataRepository.searchFtsPages(ftsQuery)
        else viewerDataRepository.getAllIndexedPages()

      val grouped = LinkedHashMap<String, MutableList<SearchSnippetMatch>>()
      var totalMatches = 0

      for (page in candidates) {
        if (allowedFileKeys != null && page.fileKey !in allowedFileKeys) continue
        val hit = PdfQueryMatcher.matchPageText(page.pageText, options) ?: continue
        val (count, firstRange) = hit
        val (snippet, hlStart, hlEnd) = PdfQueryMatcher.buildSnippet(page.pageText, firstRange)
        val meta = indexedFiles[page.fileKey]
        val match =
          SearchSnippetMatch(
            fileKey = page.fileKey,
            displayName = page.displayName,
            localPath = meta?.localPath.orEmpty(),
            uriString = meta?.uriString.orEmpty(),
            pageIndex = page.pageIndex,
            matchCountOnPage = count,
            snippet = snippet,
            highlightStart = hlStart,
            highlightEnd = hlEnd,
          )
        grouped.getOrPut(page.fileKey) { mutableListOf() }.add(match)
        totalMatches += count
      }

      val groups =
        grouped.entries.map { (key, list) ->
          val meta = indexedFiles[key]
          SearchFileResultGroup(
            fileKey = key,
            displayName = meta?.displayName ?: list.first().displayName,
            localPath = meta?.localPath.orEmpty(),
            uriString = meta?.uriString.orEmpty(),
            totalMatches = list.sumOf { it.matchCountOnPage },
            pageMatches = list.sortedBy { it.pageIndex },
          )
        }

      SearchExecutionSummary(
        query = options.query,
        totalFilesMatched = groups.size,
        totalMatches = totalMatches,
        groups = groups,
        indexedFileCount = indexedFiles.size,
        indexedPageCount = viewerDataRepository.getTotalIndexedPageCount(),
      )
    }

  suspend fun clearIndex() = viewerDataRepository.clearSearchIndex()

  fun exportResultsAsCsv(summary: SearchExecutionSummary, outputFile: File): File {
    outputFile.parentFile?.mkdirs()
    fun csvCell(s: String) = "\"${s.replace("\"", "\"\"")}\""
    val sb = StringBuilder()
    sb.appendLine("File,Page,Matches,Snippet")
    for (g in summary.groups) {
      for (m in g.pageMatches) {
        sb.appendLine("${csvCell(g.displayName)},${m.pageIndex + 1},${m.matchCountOnPage},${csvCell(m.snippet)}")
      }
    }
    outputFile.writeText(sb.toString(), Charsets.UTF_8)
    return outputFile
  }

  fun exportResultsAsText(summary: SearchExecutionSummary, outputFile: File): File {
    outputFile.parentFile?.mkdirs()
    val sb = StringBuilder()
    sb.appendLine("Search Results for: \"${summary.query}\"")
    sb.appendLine("Matched ${summary.totalMatches} occurrence(s) across ${summary.totalFilesMatched} file(s)")
    sb.appendLine("=".repeat(60))
    for (g in summary.groups) {
      sb.appendLine("\n${g.displayName} (${g.totalMatches} matches)")
      for (m in g.pageMatches) {
        sb.appendLine("  Page ${m.pageIndex + 1} (${m.matchCountOnPage}x): ${m.snippet}")
      }
    }
    outputFile.writeText(sb.toString(), Charsets.UTF_8)
    return outputFile
  }
}
