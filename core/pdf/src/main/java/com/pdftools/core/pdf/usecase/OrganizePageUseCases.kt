package com.pdftools.core.pdf.usecase

import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PageRangeParser
import com.pdftools.core.pdf.PageRangeResult
import com.pdftools.core.pdf.PdfCorruptedException
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import javax.inject.Inject

/**
 * Shared low-memory PDFBox loader translating encryption and corruption errors into typed exceptions.
 */
object PdfBoxLoader {
  fun load(file: File, password: String? = null, displayName: String = file.name): PDDocument {
    if (!file.exists() || file.length() == 0L) {
      throw PdfCorruptedException("File $displayName is empty or missing.")
    }
    return try {
      if (!password.isNullOrEmpty()) {
        PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly())
      } else {
        PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
      }
    } catch (e: InvalidPasswordException) {
      if (password.isNullOrEmpty()) {
        throw PdfPasswordRequiredException(displayName, cause = e)
      } else {
        throw PdfWrongPasswordException(cause = e)
      }
    } catch (e: Exception) {
      throw PdfCorruptedException("Corrupted or unreadable PDF ($displayName): ${e.message}", e)
    }
  }
}

// ---------------------------------------------------------------------------
// 1. Merge PDF
// ---------------------------------------------------------------------------

data class MergeSourceSpec(
  val file: File,
  val displayName: String = file.name,
  val pageRange: String? = null,
  val password: String? = null,
)

data class MergePdfRequest(
  val sources: List<MergeSourceSpec>,
  val outputFile: File,
  val addBookmarksPerFile: Boolean = true,
)

class MergePdfUseCase @Inject constructor() {
  suspend fun execute(
    request: MergePdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      require(request.sources.isNotEmpty()) { "Select at least one PDF to merge." }
      request.outputFile.parentFile?.mkdirs()

      val openDocs = mutableListOf<PDDocument>()
      try {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { merged ->
          val outline = if (request.addBookmarksPerFile) PDDocumentOutline() else null
          val totalSources = request.sources.size

          request.sources.forEachIndexed { idx, spec ->
            if (isCancelled()) throw CancellationException("Merge cancelled")
            onProgress(
              (idx.toFloat() / totalSources) * 0.85f,
              "Merging ${spec.displayName} (${idx + 1}/$totalSources)...",
            )
            val src = PdfBoxLoader.load(spec.file, spec.password, spec.displayName)
            openDocs.add(src)
            val pageCount = src.numberOfPages
            if (pageCount == 0) return@forEachIndexed

            val targetPages: List<Int> =
              if (spec.pageRange.isNullOrBlank()) {
                (1..pageCount).toList()
              } else {
                when (val parsed = PageRangeParser.parse(spec.pageRange, pageCount, deduplicate = false)) {
                  is PageRangeResult.Valid -> parsed.pages
                  is PageRangeResult.Invalid ->
                    throw IllegalArgumentException("${spec.displayName}: ${parsed.message}")
                }
              }

            var firstImportedPageIndex = -1
            for (pageNum in targetPages) {
              if (isCancelled()) throw CancellationException("Merge cancelled")
              val imported = merged.importPage(src.getPage(pageNum - 1))
              if (firstImportedPageIndex < 0) {
                firstImportedPageIndex = merged.pages.indexOf(imported)
              }
            }

            if (outline != null && firstImportedPageIndex >= 0) {
              val dest = PDPageFitDestination().apply {
                page = merged.getPage(firstImportedPageIndex)
              }
              val item = PDOutlineItem().apply {
                title = spec.displayName.removeSuffix(".pdf").removeSuffix(".PDF")
                destination = dest
              }
              outline.addLast(item)
            }
          }

          if (merged.numberOfPages == 0) {
            throw IllegalArgumentException("No pages were selected to merge.")
          }

          if (outline != null && outline.firstChild != null) {
            merged.documentCatalog.documentOutline = outline
          }

          onProgress(0.92f, "Writing merged PDF...")
          merged.save(request.outputFile)
        }
      } finally {
        openDocs.forEach { runCatching { it.close() } }
      }

      onProgress(1f, "Merge complete")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 2. Assemble PDF
// ---------------------------------------------------------------------------

data class AssemblePagePick(
  val sourceIndex: Int,
  val pageIndex0: Int,
  val rotationDeltaDegrees: Int = 0,
)

data class AssemblePdfRequest(
  val sourceFiles: List<File>,
  val passwords: Map<Int, String?> = emptyMap(),
  val picks: List<AssemblePagePick>,
  val outputFile: File,
)

class AssemblePdfUseCase @Inject constructor() {
  suspend fun execute(
    request: AssemblePdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      require(request.picks.isNotEmpty()) { "Pick at least one page to assemble." }
      request.outputFile.parentFile?.mkdirs()

      val loadedDocs = mutableMapOf<Int, PDDocument>()
      try {
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { output ->
          val total = request.picks.size
          request.picks.forEachIndexed { idx, pick ->
            if (isCancelled()) throw CancellationException("Assemble cancelled")
            val srcDoc =
              loadedDocs.getOrPut(pick.sourceIndex) {
                val file = request.sourceFiles.getOrNull(pick.sourceIndex)
                  ?: throw IllegalArgumentException("Invalid source index ${pick.sourceIndex}")
                PdfBoxLoader.load(file, request.passwords[pick.sourceIndex])
              }
            if (pick.pageIndex0 !in 0 until srcDoc.numberOfPages) {
              throw IllegalArgumentException("Page ${pick.pageIndex0 + 1} out of bounds.")
            }
            val imported = output.importPage(srcDoc.getPage(pick.pageIndex0))
            if (pick.rotationDeltaDegrees % 360 != 0) {
              imported.rotation = ((imported.rotation + pick.rotationDeltaDegrees) % 360 + 360) % 360
            }
            onProgress((idx + 1).toFloat() / total * 0.9f, "Assembling page ${idx + 1}/$total...")
          }
          onProgress(0.95f, "Saving assembled PDF...")
          output.save(request.outputFile)
        }
      } finally {
        loadedDocs.values.forEach { runCatching { it.close() } }
      }
      onProgress(1f, "Assemble complete")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 3. Split PDF
// ---------------------------------------------------------------------------

sealed interface SplitMode {
  data class ByRanges(val rangeExpression: String) : SplitMode
  data class EveryNPages(val pagesPerSplit: Int) : SplitMode
  data object SinglePages : SplitMode
  data class MaxFileSizeBytes(val maxBytes: Long) : SplitMode
  data object TopLevelBookmarks : SplitMode
}

data class SplitPdfRequest(
  val inputFile: File,
  val password: String? = null,
  val mode: SplitMode,
  val outputDir: File,
  val baseName: String = "split",
  val zipIfMultiple: Boolean = true,
)

data class SplitPdfResult(
  val partFiles: List<File>,
  val primaryOutput: File,
  val isZipped: Boolean,
)

class SplitPdfUseCase @Inject constructor() {
  suspend fun execute(
    request: SplitPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): SplitPdfResult =
    withContext(Dispatchers.IO) {
      request.outputDir.mkdirs()
      val parts = mutableListOf<File>()

      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val totalPages = src.numberOfPages
        if (totalPages == 0) throw IllegalArgumentException("PDF has no pages.")

        val groups: List<Pair<String, List<Int>>> =
          when (val mode = request.mode) {
            is SplitMode.SinglePages ->
              (1..totalPages).map { p -> "${request.baseName}_page_$p" to listOf(p) }
            is SplitMode.EveryNPages -> {
              val n = mode.pagesPerSplit.coerceAtLeast(1)
              (1..totalPages).chunked(n).mapIndexed { i, chunk ->
                "${request.baseName}_part_${i + 1}" to chunk
              }
            }
            is SplitMode.ByRanges -> {
              val parsedGroups =
                PageRangeParser.parseSplitGroups(mode.rangeExpression, totalPages).getOrThrow()
              parsedGroups.mapIndexed { i, pages ->
                "${request.baseName}_part_${i + 1}" to pages
              }
            }
            is SplitMode.TopLevelBookmarks -> {
              computeBookmarkRanges(src, totalPages, request.baseName)
            }
            is SplitMode.MaxFileSizeBytes -> {
              val maxBytes = mode.maxBytes.coerceAtLeast(32 * 1024L)
              splitByMaxSize(src, maxBytes, request.outputDir, request.baseName, parts, onProgress, isCancelled)
              emptyList()
            }
          }

        if (groups.isNotEmpty()) {
          groups.forEachIndexed { idx, (name, pageList) ->
            if (isCancelled()) throw CancellationException("Split cancelled")
            onProgress(
              (idx.toFloat() / groups.size) * 0.85f,
              "Creating part ${idx + 1}/${groups.size}...",
            )
            val partFile = File(request.outputDir, "${sanitizeName(name)}.pdf")
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { partDoc ->
              for (p in pageList) {
                partDoc.importPage(src.getPage(p - 1))
              }
              partDoc.save(partFile)
            }
            parts.add(partFile)
          }
        }
      }

      if (parts.isEmpty()) {
        throw IllegalStateException("Split produced no output files.")
      }

      val (primary, zipped) =
        if (request.zipIfMultiple && parts.size > 1) {
          onProgress(0.92f, "Packaging ${parts.size} files into ZIP...")
          val zipFile = File(request.outputDir, "${sanitizeName(request.baseName)}_split.zip")
          OutputWriter.zipFiles(parts, zipFile)
          zipFile to true
        } else {
          parts.first() to false
        }

      onProgress(1f, "Split complete (${parts.size} parts)")
      SplitPdfResult(partFiles = parts, primaryOutput = primary, isZipped = zipped)
    }

  private fun computeBookmarkRanges(
    doc: PDDocument,
    totalPages: Int,
    baseName: String,
  ): List<Pair<String, List<Int>>> {
    val outline = doc.documentCatalog?.documentOutline
    val entries = mutableListOf<Pair<Int, String>>()
    var current = outline?.firstChild
    while (current != null) {
      val page = runCatching { current.findDestinationPage(doc) }.getOrNull()
      if (page != null) {
        val pageIdx = doc.pages.indexOf(page)
        if (pageIdx >= 0) {
          entries.add((pageIdx + 1) to (current.title ?: "Section"))
        }
      }
      current = current.nextSibling
    }
    if (entries.isEmpty()) {
      throw IllegalArgumentException("This PDF has no top-level bookmarks to split by.")
    }
    val sorted = entries.distinctBy { it.first }.sortedBy { it.first }
    val result = mutableListOf<Pair<String, List<Int>>>()
    if (sorted.first().first > 1) {
      result.add("${baseName}_00_intro" to (1 until sorted.first().first).toList())
    }
    sorted.forEachIndexed { idx, (startPage, title) ->
      val endPage =
        if (idx < sorted.lastIndex) (sorted[idx + 1].first - 1).coerceAtLeast(startPage)
        else totalPages
      result.add("${baseName}_${idx + 1}_${sanitizeName(title).take(32)}" to (startPage..endPage).toList())
    }
    return result
  }

  private suspend fun splitByMaxSize(
    src: PDDocument,
    maxBytes: Long,
    outputDir: File,
    baseName: String,
    outParts: MutableList<File>,
    onProgress: suspend (Float, String) -> Unit,
    isCancelled: () -> Boolean,
  ) {
    val totalPages = src.numberOfPages
    var startIdx = 0
    var partNum = 1

    while (startIdx < totalPages) {
      if (isCancelled()) throw CancellationException("Split cancelled")
      val currentPages = mutableListOf<Int>()
      var endIdx = startIdx

      while (endIdx < totalPages) {
        currentPages.add(endIdx)
        val candidateSize = measureSubsetSize(src, currentPages)
        if (candidateSize > maxBytes && currentPages.size > 1) {
          currentPages.removeAt(currentPages.lastIndex)
          break
        }
        endIdx++
        if (candidateSize >= maxBytes) break
      }

      val partFile = File(outputDir, "${sanitizeName(baseName)}_part_$partNum.pdf")
      PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { partDoc ->
        for (pIdx in currentPages) {
          partDoc.importPage(src.getPage(pIdx))
        }
        partDoc.save(partFile)
      }
      outParts.add(partFile)
      partNum++
      startIdx = currentPages.last() + 1
      onProgress((startIdx.toFloat() / totalPages) * 0.85f, "Split part ${outParts.size} ($startIdx/$totalPages pages)")
    }
  }

  private fun measureSubsetSize(src: PDDocument, zeroBasedPages: List<Int>): Long {
    val baos = ByteArrayOutputStream()
    PDDocument().use { temp ->
      for (idx in zeroBasedPages) {
        temp.importPage(src.getPage(idx))
      }
      temp.save(baos)
    }
    return baos.size().toLong()
  }

  private fun sanitizeName(raw: String): String =
    raw.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "part" }
}

// ---------------------------------------------------------------------------
// 4. Rearrange PDF pages (reorder, duplicate, delete)
// ---------------------------------------------------------------------------

data class RearrangePagesRequest(
  val inputFile: File,
  val password: String? = null,
  val newPageOrderZeroBased: List<Int>,
  val outputFile: File,
)

class RearrangePagesUseCase @Inject constructor() {
  suspend fun execute(
    request: RearrangePagesRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      require(request.newPageOrderZeroBased.isNotEmpty()) { "At least one page must remain." }
      request.outputFile.parentFile?.mkdirs()

      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val total = request.newPageOrderZeroBased.size
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
          request.newPageOrderZeroBased.forEachIndexed { idx, pageIdx ->
            if (isCancelled()) throw CancellationException("Rearrange cancelled")
            if (pageIdx !in 0 until src.numberOfPages) {
              throw IllegalArgumentException("Page ${pageIdx + 1} is out of bounds.")
            }
            out.importPage(src.getPage(pageIdx))
            onProgress((idx + 1).toFloat() / total * 0.9f, "Arranging page ${idx + 1}/$total...")
          }
          out.save(request.outputFile)
        }
      }
      onProgress(1f, "Rearrange complete")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 5. Remove PDF pages
// ---------------------------------------------------------------------------

data class RemovePagesRequest(
  val inputFile: File,
  val password: String? = null,
  val pagesToRemoveOneBased: Set<Int>,
  val outputFile: File,
)

class RemovePagesUseCase @Inject constructor() {
  suspend fun execute(
    request: RemovePagesRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()
      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val keepIndices =
          (0 until src.numberOfPages).filter { idx -> (idx + 1) !in request.pagesToRemoveOneBased }
        if (keepIndices.isEmpty()) {
          throw IllegalArgumentException("Cannot remove every page — at least 1 page must remain.")
        }
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
          keepIndices.forEachIndexed { i, pageIdx ->
            if (isCancelled()) throw CancellationException("Remove pages cancelled")
            out.importPage(src.getPage(pageIdx))
            onProgress((i + 1).toFloat() / keepIndices.size * 0.9f, "Keeping page ${pageIdx + 1}...")
          }
          out.save(request.outputFile)
        }
      }
      onProgress(1f, "Pages removed")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 6. Extract PDF pages
// ---------------------------------------------------------------------------

data class ExtractPagesRequest(
  val inputFile: File,
  val password: String? = null,
  val pagesToExtractOneBased: List<Int>,
  val outputDir: File,
  val baseName: String = "extracted",
  val asSeparateFiles: Boolean = false,
)

data class ExtractPagesResult(
  val files: List<File>,
  val primaryOutput: File,
  val isZipped: Boolean,
)

class ExtractPagesUseCase @Inject constructor() {
  suspend fun execute(
    request: ExtractPagesRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): ExtractPagesResult =
    withContext(Dispatchers.IO) {
      require(request.pagesToExtractOneBased.isNotEmpty()) { "Select at least one page to extract." }
      request.outputDir.mkdirs()
      val produced = mutableListOf<File>()

      PdfBoxLoader.load(request.inputFile, request.password).use { src ->
        val total = request.pagesToExtractOneBased.size
        if (!request.asSeparateFiles) {
          val outFile = File(request.outputDir, "${request.baseName}.pdf")
          PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
            request.pagesToExtractOneBased.forEachIndexed { idx, p ->
              if (isCancelled()) throw CancellationException("Extract cancelled")
              if (p !in 1..src.numberOfPages) {
                throw IllegalArgumentException("Page $p is outside 1–${src.numberOfPages}.")
              }
              out.importPage(src.getPage(p - 1))
              onProgress((idx + 1).toFloat() / total * 0.9f, "Extracting page $p...")
            }
            out.save(outFile)
          }
          produced.add(outFile)
        } else {
          request.pagesToExtractOneBased.forEachIndexed { idx, p ->
            if (isCancelled()) throw CancellationException("Extract cancelled")
            if (p !in 1..src.numberOfPages) {
              throw IllegalArgumentException("Page $p is outside 1–${src.numberOfPages}.")
            }
            val partFile = File(request.outputDir, "${request.baseName}_page_$p.pdf")
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
              out.importPage(src.getPage(p - 1))
              out.save(partFile)
            }
            produced.add(partFile)
            onProgress((idx + 1).toFloat() / total * 0.85f, "Extracted page $p ($idx/$total)...")
          }
        }
      }

      val (primary, zipped) =
        if (request.asSeparateFiles && produced.size > 1) {
          val zipFile = File(request.outputDir, "${request.baseName}_pages.zip")
          OutputWriter.zipFiles(produced, zipFile)
          zipFile to true
        } else {
          produced.first() to false
        }

      onProgress(1f, "Extraction complete")
      ExtractPagesResult(files = produced, primaryOutput = primary, isZipped = zipped)
    }
}

// ---------------------------------------------------------------------------
// 7. Rotate PDF pages
// ---------------------------------------------------------------------------

data class RotatePagesRequest(
  val inputFile: File,
  val password: String? = null,
  /** Map of 0-based page index -> clockwise rotation delta in degrees (90, 180, 270). */
  val pageRotationDeltas: Map<Int, Int>,
  val outputFile: File,
)

class RotatePagesUseCase @Inject constructor() {
  suspend fun execute(
    request: RotatePagesRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()
      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        val total = doc.numberOfPages.coerceAtLeast(1)
        for (i in 0 until doc.numberOfPages) {
          if (isCancelled()) throw CancellationException("Rotate cancelled")
          val delta = request.pageRotationDeltas[i] ?: 0
          if (delta % 360 != 0) {
            val page = doc.getPage(i)
            page.rotation = ((page.rotation + delta) % 360 + 360) % 360
          }
          onProgress((i + 1).toFloat() / total * 0.9f, "Rotating page ${i + 1}/$total...")
        }
        doc.save(request.outputFile)
      }
      onProgress(1f, "Rotation complete")
      request.outputFile
    }
}
