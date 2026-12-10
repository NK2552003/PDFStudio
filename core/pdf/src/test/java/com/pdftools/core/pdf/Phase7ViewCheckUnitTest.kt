package com.pdftools.core.pdf

import com.pdftools.core.pdf.usecase.DiffOpKind
import com.pdftools.core.pdf.usecase.MultiPdfSearchOptions
import com.pdftools.core.pdf.usecase.PdfDiffEngine
import com.pdftools.core.pdf.usecase.PdfQueryMatcher
import com.pdftools.core.pdf.usecase.PdfViewerPreferencesConfig
import com.pdftools.core.pdf.usecase.SearchQueryMode
import com.pdftools.core.pdf.usecase.ViewerDuplexMode
import com.pdftools.core.pdf.usecase.ViewerInitialZoomMode
import com.pdftools.core.pdf.usecase.ViewerPageLayoutPref
import com.pdftools.core.pdf.usecase.ViewerPageModePref
import com.pdftools.core.pdf.usecase.ViewerPreferencesUseCase
import com.pdftools.core.pdf.usecase.ViewerPrintScaling
import com.pdftools.core.pdf.usecase.ViewerReadingDirection
import com.pdftools.core.pdf.viewer.BoundedPageCache
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import kotlin.system.measureTimeMillis

/**
 * Phase 7 unit tests:
 * - Unicode word diff (ASCII, Hindi Devanagari conjuncts, Arabic, CJK)
 * - Page matching by text similarity (handles added/removed pages)
 * - Visual pixel diff with tolerance & changed bounding boxes
 * - FTS4 query builder + Unicode/regex/phrase/whole-word matcher
 * - BoundedPageCache LRU eviction & strict memory ceiling
 * - ViewerPreferences write + round-trip verification (all 15 properties)
 * - 500-page PDF inspection & text-position spike benchmark
 */
class Phase7ViewCheckUnitTest {

  @TempDir
  lateinit var tempDir: File

  companion object {
    @JvmStatic
    @BeforeAll
    fun setupPdfBox() {
      PdfTestFixtures.initPdfBoxForJvm()
    }
  }

  @Test
  fun wordDiffHandlesUnicodeDevanagariArabicCjkAndCaseOptions() {
    val oldText = "Quarterly report नमस्ते दुनिया مرحبا 世界 total 100"
    val newText = "Quarterly summary नमस्ते भारत مرحبا 世界 total 250"

    val diff = PdfDiffEngine.computeWordDiff(oldText, newText, ignoreWhitespace = true, ignoreCase = false)
    assertTrue(diff.any { it.kind == DiffOpKind.CHANGED && it.oldText.contains("report") && it.newText.contains("summary") })
    assertTrue(diff.any { it.kind == DiffOpKind.CHANGED && it.oldText.contains("दुनिया") && it.newText.contains("भारत") })
    assertTrue(diff.any { it.kind == DiffOpKind.CHANGED && it.oldText.contains("100") && it.newText.contains("250") })

    // Ignore case toggle
    val caseDiffSensitive = PdfDiffEngine.computeWordDiff("Hello World", "hello world", ignoreCase = false)
    val caseDiffInsensitive = PdfDiffEngine.computeWordDiff("Hello World", "hello world", ignoreCase = true)
    assertTrue(caseDiffSensitive.any { it.kind != DiffOpKind.EQUAL })
    assertTrue(caseDiffInsensitive.all { it.kind == DiffOpKind.EQUAL })
  }

  @Test
  fun pageMatchingHandlesAddedAndRemovedPagesByTextSimilarity() {
    val oldPages = listOf(
      "Chapter 1 Introduction to Financial Reporting Standards 2025",
      "Chapter 2 Obsolete Legacy Appendix Removed From Edition",
      "Chapter 3 Revenue Recognition Principles and Examples",
    )
    val newPages = listOf(
      "Chapter 1 Introduction to Financial Reporting Standards 2026",
      "Chapter 3 Revenue Recognition Principles and Updated Examples",
      "Chapter 4 Brand New Sustainability Disclosures Section",
    )

    val aligned = PdfDiffEngine.matchPagesBySimilarity(oldPages, newPages)
    // Expect: (0,0) matched/modified, (1,null) removed, (2,1) matched/modified, (null,2) added
    assertTrue(aligned.any { it.first == 0 && it.second == 0 })
    assertTrue(aligned.any { it.first == 1 && it.second == null })
    assertTrue(aligned.any { it.first == 2 && it.second == 1 })
    assertTrue(aligned.any { it.first == null && it.second == 2 })
  }

  @Test
  fun visualPixelDiffRespectsToleranceAndEmitsChangedRegions() {
    val w = 40
    val h = 40
    val white = 0xFFFFFFFF.toInt()
    val nearWhite = 0xFFFBFBFB.toInt()
    val black = 0xFF000000.toInt()

    val oldPx = IntArray(w * h) { white }
    val newPx = IntArray(w * h) { nearWhite }
    // Add a distinct black block in bottom-right quadrant
    for (y in 24 until 36) {
      for (x in 24 until 36) {
        newPx[y * w + x] = black
      }
    }

    val strict = PdfDiffEngine.computeVisualPixelDiff(oldPx, newPx, w, h, tolerance0To100 = 0)
    val tolerant = PdfDiffEngine.computeVisualPixelDiff(oldPx, newPx, w, h, tolerance0To100 = 10)

    assertTrue(strict.changedPercent > tolerant.changedPercent)
    assertTrue(tolerant.changedPercent in 5f..15f, "Expected ~9% changed pixels, got ${tolerant.changedPercent}")
    assertTrue(tolerant.changedRegions.isNotEmpty())
  }

  @Test
  fun ftsQueryBuilderAndUnicodeMatcherCoverAllModes() {
    assertEquals("\"annual revenue\"", PdfQueryMatcher.buildSafeFts4Query("annual revenue", SearchQueryMode.EXACT_PHRASE))
    assertEquals("annual* revenue*", PdfQueryMatcher.buildSafeFts4Query("annual revenue", SearchQueryMode.ALL_WORDS))
    assertEquals("annual* OR revenue*", PdfQueryMatcher.buildSafeFts4Query("annual revenue", SearchQueryMode.ANY_WORD))
    assertNull(PdfQueryMatcher.buildSafeFts4Query("rev\\d+", SearchQueryMode.REGEX))
    assertNull(PdfQueryMatcher.buildSafeFts4Query("नमस्ते", SearchQueryMode.EXACT_PHRASE))

    val pageText = "Invoice INV-2026-0042 for नमस्ते Traders total amount 5000 INR."
    // Exact phrase
    assertNotNull(PdfQueryMatcher.matchPageText(pageText, MultiPdfSearchOptions("नमस्ते Traders", SearchQueryMode.EXACT_PHRASE)))
    // Whole word
    assertNull(PdfQueryMatcher.matchPageText(pageText, MultiPdfSearchOptions("Trade", SearchQueryMode.EXACT_PHRASE, wholeWord = true)))
    assertNotNull(PdfQueryMatcher.matchPageText(pageText, MultiPdfSearchOptions("Traders", SearchQueryMode.EXACT_PHRASE, wholeWord = true)))
    // Regex
    val regexHit = PdfQueryMatcher.matchPageText(pageText, MultiPdfSearchOptions("INV-\\d{4}-\\d{4}", SearchQueryMode.REGEX))
    assertNotNull(regexHit)
    assertEquals(1, regexHit!!.first)
    // All words vs Any word
    assertNotNull(PdfQueryMatcher.matchPageText(pageText, MultiPdfSearchOptions("Invoice INR", SearchQueryMode.ALL_WORDS)))
    assertNull(PdfQueryMatcher.matchPageText(pageText, MultiPdfSearchOptions("Invoice MissingWord", SearchQueryMode.ALL_WORDS)))
    assertNotNull(PdfQueryMatcher.matchPageText(pageText, MultiPdfSearchOptions("Invoice MissingWord", SearchQueryMode.ANY_WORD)))
  }

  @Test
  fun boundedPageCacheEnforcesMemoryCeilingAndEvictsLruEntries() {
    val evictedKeys = mutableListOf<String>()
    // 10 MB ceiling; each simulated 150-DPI A4 ARGB_8888 page is ~4 MB
    val cache =
      BoundedPageCache<ByteArray>(
        maxBytes = 10L * 1024L * 1024L,
        sizeOfValue = { it.size.toLong() },
        onEvicted = { key, _ -> evictedKeys.add(key) },
      )

    for (page in 0 until 50) {
      cache.put("doc.pdf#p$page", ByteArray(4 * 1024 * 1024))
      assertTrue(cache.stats().currentBytes <= cache.maxBytes, "Cache exceeded maxBytes at page $page")
    }

    val stats = cache.stats()
    assertEquals(2, stats.entryCount)
    assertEquals(48, stats.evictionCount)
    assertEquals(48, evictedKeys.size)
    assertNotNull(cache.get("doc.pdf#p49"))
    assertNull(cache.get("doc.pdf#p0"))
  }

  @Test
  fun viewerPreferencesRoundTripAllFifteenProperties() = runTest {
    val src = File(tempDir, "prefs_in.pdf")
    PDDocument().use { doc ->
      repeat(5) { idx ->
        val p = PDPage(PDRectangle.A4)
        doc.addPage(p)
        PDPageContentStream(doc, p).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 12f)
          cs.newLineAtOffset(72f, 720f)
          cs.showText("Page ${idx + 1}")
          cs.endText()
        }
      }
      doc.save(src)
    }

    val desired =
      PdfViewerPreferencesConfig(
        pageLayout = ViewerPageLayoutPref.TWO_UP_PAGED,
        pageMode = ViewerPageModePref.OUTLINES,
        initialZoomMode = ViewerInitialZoomMode.CUSTOM_PERCENT,
        initialZoomPercent = 135,
        openToPage1Based = 3,
        hideToolbar = true,
        hideMenubar = true,
        hideWindowUI = false,
        fitWindow = true,
        centerWindow = true,
        displayDocTitle = true,
        readingDirection = ViewerReadingDirection.R2L,
        printScaling = ViewerPrintScaling.NONE,
        duplex = ViewerDuplexMode.DUPLEX_FLIP_LONG_EDGE,
        numCopies = 4,
      )

    val useCase = ViewerPreferencesUseCase()
    val out = File(tempDir, "prefs_out.pdf")
    val result = useCase.writeAndVerify(src, out, desired)

    assertTrue(result.roundTripMatched, "Expected all 15 ViewerPreferences properties to round-trip exactly: ${result.verified}")
    assertEquals(desired, result.verified)
  }

  @Test
  fun spikeBenchmark500PagePdfStreamingMemoryAndTextExtraction() {
    val bigPdf = File(tempDir, "benchmark_500_pages.pdf")
    PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
      for (i in 1..500) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 11f)
          cs.newLineAtOffset(72f, 760f)
          cs.showText("Benchmark Document Page $i of 500 — Invoice REF-$i")
          cs.endText()
        }
      }
      doc.save(bigPdf)
    }

    var pagesRead = 0
    val elapsedMs =
      measureTimeMillis {
        PDDocument.load(bigPdf, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
          assertEquals(500, doc.numberOfPages)
          val stripper = PDFTextStripper().apply { sortByPosition = true }
          for (p in 1..500) {
            stripper.startPage = p
            stripper.endPage = p
            val txt = stripper.getText(doc)
            assertTrue(txt.contains("Page $p of 500"))
            pagesRead++
          }
        }
      }

    assertEquals(500, pagesRead)
    val avgPerPageMs = elapsedMs.toDouble() / 500.0
    println("SPIKE_BENCHMARK_500P: totalMs=$elapsedMs avgTextExtractPerPageMs=${"%.2f".format(avgPerPageMs)} fileBytes=${bigPdf.length()}")
    assertTrue(avgPerPageMs < 50.0, "Text extraction per page should stay well under 50ms, was $avgPerPageMs ms")
  }
}
