package com.pdftools.core.pdf

import com.pdftools.core.pdf.usecase.AssemblePagePick
import com.pdftools.core.pdf.usecase.AssemblePdfRequest
import com.pdftools.core.pdf.usecase.AssemblePdfUseCase
import com.pdftools.core.pdf.usecase.BookmarkNode
import com.pdftools.core.pdf.usecase.BookmarkPdfUseCase
import com.pdftools.core.pdf.usecase.BookletBinding
import com.pdftools.core.pdf.usecase.CopyFromPdfUseCase
import com.pdftools.core.pdf.usecase.CreateBookletRequest
import com.pdftools.core.pdf.usecase.CreateBookletUseCase
import com.pdftools.core.pdf.usecase.ExtractImagesRequest
import com.pdftools.core.pdf.usecase.ExtractPagesRequest
import com.pdftools.core.pdf.usecase.ExtractPagesUseCase
import com.pdftools.core.pdf.usecase.ExtractPdfImagesUseCase
import com.pdftools.core.pdf.usecase.HalveDirection
import com.pdftools.core.pdf.usecase.HalvePagesRequest
import com.pdftools.core.pdf.usecase.HalvePagesUseCase
import com.pdftools.core.pdf.usecase.HalveReadingOrder
import com.pdftools.core.pdf.usecase.MergePdfRequest
import com.pdftools.core.pdf.usecase.MergePdfUseCase
import com.pdftools.core.pdf.usecase.MergeSourceSpec
import com.pdftools.core.pdf.usecase.NupReadingOrder
import com.pdftools.core.pdf.usecase.PagesPerSheetRequest
import com.pdftools.core.pdf.usecase.PagesPerSheetUseCase
import com.pdftools.core.pdf.usecase.PrintPosterRequest
import com.pdftools.core.pdf.usecase.PrintPosterUseCase
import com.pdftools.core.pdf.usecase.RearrangePagesRequest
import com.pdftools.core.pdf.usecase.RearrangePagesUseCase
import com.pdftools.core.pdf.usecase.RemovePagesRequest
import com.pdftools.core.pdf.usecase.RemovePagesUseCase
import com.pdftools.core.pdf.usecase.RotatePagesRequest
import com.pdftools.core.pdf.usecase.RotatePagesUseCase
import com.pdftools.core.pdf.usecase.SaveBookmarksRequest
import com.pdftools.core.pdf.usecase.SheetOrientation
import com.pdftools.core.pdf.usecase.SheetPageSize
import com.pdftools.core.pdf.usecase.SplitMode
import com.pdftools.core.pdf.usecase.SplitPdfRequest
import com.pdftools.core.pdf.usecase.SplitPdfUseCase
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class OrganizeUseCasesTest {

  companion object {
    @BeforeAll
    @JvmStatic
    fun setup() {
      PdfTestFixtures.initPdfBoxForJvm()
    }
  }

  @Test
  fun `merge PDF combines sources with page ranges and per-file bookmarks`(@TempDir dir: File) = runTest {
    val pdfA = PdfTestFixtures.createTextPdf(File(dir, "a.pdf"), listOf("A1", "A2", "A3"))
    val pdfB = PdfTestFixtures.createTextPdf(File(dir, "b.pdf"), listOf("B1", "B2", "B3", "B4"))
    val merged = File(dir, "merged.pdf")

    MergePdfUseCase().execute(
      MergePdfRequest(
        sources = listOf(
          MergeSourceSpec(pdfA, "Alpha.pdf", pageRange = "1-2"),
          MergeSourceSpec(pdfB, "Beta.pdf", pageRange = "2, 4"),
        ),
        outputFile = merged,
        addBookmarksPerFile = true,
      )
    )

    assertEquals(4, PdfTestFixtures.readPageCount(merged))
    val bookmarks = BookmarkPdfUseCase().readBookmarks(merged)
    assertEquals(listOf("Alpha", "Beta"), bookmarks.map { it.title })
    assertEquals(listOf(1, 3), bookmarks.map { it.targetPageOneBased })
  }

  @Test
  fun `assemble PDF picks pages across multiple files in custom order`(@TempDir dir: File) = runTest {
    val pdfA = PdfTestFixtures.createTextPdf(File(dir, "a.pdf"), listOf("A1", "A2"))
    val pdfB = PdfTestFixtures.createTextPdf(File(dir, "b.pdf"), listOf("B1", "B2"))
    val out = File(dir, "assembled.pdf")

    AssemblePdfUseCase().execute(
      AssemblePdfRequest(
        sourceFiles = listOf(pdfA, pdfB),
        picks = listOf(
          AssemblePagePick(1, 1),
          AssemblePagePick(0, 0),
          AssemblePagePick(1, 0),
        ),
        outputFile = out,
      )
    )

    assertEquals(3, PdfTestFixtures.readPageCount(out))
    val text = PdfTestFixtures.readAllText(out)
    assertTrue(text.indexOf("B2") < text.indexOf("A1"))
    assertTrue(text.indexOf("A1") < text.indexOf("B1"))
  }

  @Test
  fun `split PDF by ranges every N single pages and bookmarks with ZIP`(@TempDir dir: File) = runTest {
    val bookmarked = PdfTestFixtures.createPdfWithBookmarks(File(dir, "book.pdf"))

    val byRanges =
      SplitPdfUseCase().execute(
        SplitPdfRequest(bookmarked, mode = SplitMode.ByRanges("1-2; 3-6"), outputDir = File(dir, "r"))
      )
    assertEquals(2, byRanges.partFiles.size)
    assertTrue(byRanges.isZipped)
    assertTrue(byRanges.primaryOutput.name.endsWith(".zip"))
    assertEquals(2, PdfTestFixtures.readPageCount(byRanges.partFiles[0]))
    assertEquals(4, PdfTestFixtures.readPageCount(byRanges.partFiles[1]))

    val every2 =
      SplitPdfUseCase().execute(
        SplitPdfRequest(bookmarked, mode = SplitMode.EveryNPages(2), outputDir = File(dir, "n"))
      )
    assertEquals(3, every2.partFiles.size)

    val singles =
      SplitPdfUseCase().execute(
        SplitPdfRequest(bookmarked, mode = SplitMode.SinglePages, outputDir = File(dir, "s"))
      )
    assertEquals(6, singles.partFiles.size)

    val byBookmarks =
      SplitPdfUseCase().execute(
        SplitPdfRequest(bookmarked, mode = SplitMode.TopLevelBookmarks, outputDir = File(dir, "b"))
      )
    assertEquals(3, byBookmarks.partFiles.size)
    assertEquals(2, PdfTestFixtures.readPageCount(byBookmarks.partFiles[0]))
    assertEquals(2, PdfTestFixtures.readPageCount(byBookmarks.partFiles[1]))
    assertEquals(2, PdfTestFixtures.readPageCount(byBookmarks.partFiles[2]))
  }

  @Test
  fun `rearrange remove extract and rotate produce exact page counts and rotations`(@TempDir dir: File) = runTest {
    val src = PdfTestFixtures.createTextPdf(File(dir, "src.pdf"), listOf("P1", "P2", "P3", "P4", "P5"))

    val rearranged = File(dir, "rearranged.pdf")
    RearrangePagesUseCase().execute(
      RearrangePagesRequest(src, newPageOrderZeroBased = listOf(4, 0, 0, 2), outputFile = rearranged)
    )
    assertEquals(4, PdfTestFixtures.readPageCount(rearranged))

    val removed = File(dir, "removed.pdf")
    RemovePagesUseCase().execute(
      RemovePagesRequest(src, pagesToRemoveOneBased = setOf(2, 4), outputFile = removed)
    )
    assertEquals(3, PdfTestFixtures.readPageCount(removed))

    val extractedSingle =
      ExtractPagesUseCase().execute(
        ExtractPagesRequest(src, pagesToExtractOneBased = listOf(1, 3, 5), outputDir = File(dir, "e1"), asSeparateFiles = false)
      )
    assertEquals(1, extractedSingle.files.size)
    assertEquals(3, PdfTestFixtures.readPageCount(extractedSingle.primaryOutput))

    val extractedSeparate =
      ExtractPagesUseCase().execute(
        ExtractPagesRequest(src, pagesToExtractOneBased = listOf(2, 5), outputDir = File(dir, "e2"), asSeparateFiles = true)
      )
    assertEquals(2, extractedSeparate.files.size)
    assertTrue(extractedSeparate.isZipped)

    val rotated = File(dir, "rotated.pdf")
    RotatePagesUseCase().execute(
      RotatePagesRequest(src, pageRotationDeltas = mapOf(0 to 90, 1 to 180, 2 to 270), outputFile = rotated)
    )
    PDDocument.load(rotated).use { doc ->
      assertEquals(90, doc.getPage(0).rotation)
      assertEquals(180, doc.getPage(1).rotation)
      assertEquals(270, doc.getPage(2).rotation)
      assertEquals(0, doc.getPage(3).rotation)
    }
  }

  @Test
  fun `n-up booklet poster and halve page ordering and counts`(@TempDir dir: File) = runTest {
    val src = PdfTestFixtures.createTextPdf(File(dir, "six.pdf"), (1..6).map { "Page $it" })

    // N-up reading order check
    assertEquals(
      listOf(0 to 0, 1 to 0, 0 to 1, 1 to 1),
      PagesPerSheetUseCase.computeSlotOrder(2, 2, NupReadingOrder.HORIZONTAL_LTR),
    )
    assertEquals(
      listOf(1 to 0, 0 to 0, 1 to 1, 0 to 1),
      PagesPerSheetUseCase.computeSlotOrder(2, 2, NupReadingOrder.HORIZONTAL_RTL),
    )

    val fourUp = File(dir, "4up.pdf")
    PagesPerSheetUseCase().execute(
      PagesPerSheetRequest(src, pagesPerSheet = 4, pageSize = SheetPageSize.A4, orientation = SheetOrientation.LANDSCAPE, outputFile = fourUp)
    )
    assertEquals(2, PdfTestFixtures.readPageCount(fourUp))

    // Booklet imposition order check (6 pages -> padded to 8 -> 2 sheets = 4 sides)
    val leftSpreads = CreateBookletUseCase.computeBookletSpreads(6, BookletBinding.LEFT)
    assertEquals(4, leftSpreads.size)
    assertEquals(null to 1, leftSpreads[0].leftPageOneBased to leftSpreads[0].rightPageOneBased)
    assertEquals(2 to null, leftSpreads[1].leftPageOneBased to leftSpreads[1].rightPageOneBased)
    assertEquals(6 to 3, leftSpreads[2].leftPageOneBased to leftSpreads[2].rightPageOneBased)
    assertEquals(4 to 5, leftSpreads[3].leftPageOneBased to leftSpreads[3].rightPageOneBased)

    val rightSpreads = CreateBookletUseCase.computeBookletSpreads(4, BookletBinding.RIGHT)
    assertEquals(1 to 4, rightSpreads[0].leftPageOneBased to rightSpreads[0].rightPageOneBased)
    assertEquals(3 to 2, rightSpreads[1].leftPageOneBased to rightSpreads[1].rightPageOneBased)

    val bookletOut = File(dir, "booklet.pdf")
    CreateBookletUseCase().execute(CreateBookletRequest(src, binding = BookletBinding.LEFT, outputFile = bookletOut))
    assertEquals(4, PdfTestFixtures.readPageCount(bookletOut))

    // Poster 2x2 on 2-page PDF -> 8 tiles
    val twoPage = PdfTestFixtures.createTextPdf(File(dir, "two.pdf"), listOf("Poster 1", "Poster 2"))
    val posterOut = File(dir, "poster.pdf")
    PrintPosterUseCase().execute(PrintPosterRequest(twoPage, columns = 2, rows = 2, addCropMarks = true, outputFile = posterOut))
    assertEquals(8, PdfTestFixtures.readPageCount(posterOut))

    // Halve 2-page PDF -> 4 pages (RTL supported)
    val halvedOut = File(dir, "halved.pdf")
    HalvePagesUseCase().execute(
      HalvePagesRequest(twoPage, direction = HalveDirection.VERTICAL, readingOrder = HalveReadingOrder.RIGHT_TO_LEFT, outputFile = halvedOut)
    )
    assertEquals(4, PdfTestFixtures.readPageCount(halvedOut))
  }

  @Test
  fun `bookmarks images scanned copy-text 300+ page stress and corrupted PDF error`(@TempDir dir: File) = runTest {
    // Bookmarks tree round-trip
    val src = PdfTestFixtures.createTextPdf(File(dir, "bm.pdf"), listOf("Intro", "Ch 1", "Sub 1.1", "End"))
    val bmOut = File(dir, "bm_out.pdf")
    val tree = listOf(
      BookmarkNode(title = "Intro", targetPageOneBased = 1),
      BookmarkNode(
        title = "Chapter 1",
        targetPageOneBased = 2,
        children = listOf(BookmarkNode(title = "Section 1.1", targetPageOneBased = 3)),
      ),
    )
    BookmarkPdfUseCase().saveBookmarks(SaveBookmarksRequest(src, bookmarks = tree, outputFile = bmOut))
    val readBack = BookmarkPdfUseCase().readBookmarks(bmOut)
    assertEquals(2, readBack.size)
    assertEquals("Section 1.1", readBack[1].children.first().title)
    assertEquals(3, readBack[1].children.first().targetPageOneBased)

    // Scanned PDF: image extraction succeeds & CopyFromPdf detects missing text layer for OCR fallback
    val scanned = PdfTestFixtures.createScannedImageOnlyPdf(File(dir, "scanned.pdf"))
    val imgs = ExtractPdfImagesUseCase().listImages(scanned)
    assertEquals(1, imgs.size)
    assertEquals("jpg", imgs.first().formatExtension)
    val exported = ExtractPdfImagesUseCase().exportImages(ExtractImagesRequest(scanned, outputDir = File(dir, "imgs")))
    assertEquals(1, exported.extractedFiles.size)
    assertTrue(exported.primaryOutput.exists() && exported.primaryOutput.length() > 0)

    val scannedLayer = CopyFromPdfUseCase().extractPageTextLayer(scanned, 0)
    assertFalse(scannedLayer.hasEmbeddedText)

    val textLayer = CopyFromPdfUseCase().extractPageTextLayer(src, 0)
    assertTrue(textLayer.hasEmbeddedText)
    assertTrue(textLayer.fullText.contains("Intro"))

    // 300+ page PDF stress test (310 pages -> split into 4 chunks of 100)
    val largePdf = PdfTestFixtures.create300PlusPagePdf(File(dir, "large_310.pdf"), 310)
    assertEquals(310, PdfTestFixtures.readPageCount(largePdf))
    val splitLarge =
      SplitPdfUseCase().execute(
        SplitPdfRequest(largePdf, mode = SplitMode.EveryNPages(100), outputDir = File(dir, "large_split"))
      )
    assertEquals(4, splitLarge.partFiles.size)
    assertEquals(10, PdfTestFixtures.readPageCount(splitLarge.partFiles.last()))

    // Corrupted PDF throws typed PdfCorruptedException
    val corrupt = PdfTestFixtures.createCorruptedPdf(File(dir, "corrupt.pdf"))
    assertThrows(PdfCorruptedException::class.java) {
      kotlinx.coroutines.runBlocking {
        RotatePagesUseCase().execute(RotatePagesRequest(corrupt, pageRotationDeltas = mapOf(0 to 90), outputFile = File(dir, "fail.pdf")))
      }
    }
  }
}
