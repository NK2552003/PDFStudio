package com.example

import android.content.Context
import android.content.res.AssetManager
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.pdf.PdfCorruptedException
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.usecase.MergePdfRequest
import com.pdftools.core.pdf.usecase.MergePdfUseCase
import com.pdftools.core.pdf.usecase.MergeSourceSpec
import com.pdftools.core.pdf.usecase.ProtectPdfRequest
import com.pdftools.core.pdf.usecase.ProtectPdfUseCase
import com.pdftools.core.pdf.usecase.RedactPdfRequest
import com.pdftools.core.pdf.usecase.RedactPdfUseCase
import com.pdftools.core.pdf.usecase.SplitMode
import com.pdftools.core.pdf.usecase.SplitPdfRequest
import com.pdftools.core.pdf.usecase.SplitPdfUseCase
import com.pdftools.core.pdf.usecase.UnlockPdfRequest
import com.pdftools.core.pdf.usecase.UnlockPdfUseCase
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipFile

/**
 * End-to-end verification of Phase 2 flows (Merge, Split, Protect/Unlock, Redact, corrupted PDF)
 * and ToolRegistry implementation flags for all 22 Organize + Security & Privacy tools.
 */
class Phase2EndToEndFlowTest {

  companion object {
    @BeforeAll
    @JvmStatic
    fun initPdfBox() {
      val aarFile = findPdfBoxAar()
      val unpackedDir = File("build/intermediates/assets/debug/mergeDebugAssets")
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val path = firstArg<String>()
        val unpacked = File(unpackedDir, path)
        when {
          unpacked.isFile -> unpacked.inputStream()
          aarFile != null -> {
            val zip = ZipFile(aarFile)
            val entry = zip.getEntry("assets/$path")
              ?: run {
                zip.close()
                throw FileNotFoundException("Asset not found in AAR: $path")
              }
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            zip.close()
            ByteArrayInputStream(bytes)
          }
          else -> throw FileNotFoundException("Missing PDFBox asset: $path")
        }
      }
      val context = mockk<Context>(relaxed = true)
      every { context.assets } returns assetManager
      every { context.applicationContext } returns context
      PDFBoxResourceLoader.init(context)
    }

    private fun findPdfBoxAar(): File? {
      val roots = listOfNotNull(
        System.getenv("GRADLE_USER_HOME")?.let { File(it, "caches/modules-2/files-2.1/com.tom-roush/pdfbox-android") },
        File("/opt/gradle/.gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
        File(System.getProperty("user.home"), ".gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
      )
      return roots.firstOrNull { it.isDirectory }
        ?.walkTopDown()
        ?.firstOrNull { it.isFile && it.extension == "aar" }
    }
  }

  @Test
  fun all22OrganizeAndSecurityToolsMarkedImplementedInRegistry() {
    val registry = ToolRegistry()
    val expectedImplemented = setOf(
      // 15 Organize
      ToolIds.MERGE_PDF,
      ToolIds.ASSEMBLE_PDF,
      ToolIds.SPLIT_PDF,
      ToolIds.REARRANGE_PAGES,
      ToolIds.REMOVE_PAGES,
      ToolIds.EXTRACT_PAGES,
      ToolIds.ROTATE_PAGES,
      ToolIds.PAGES_PER_SHEET,
      ToolIds.PRINT_PDF,
      ToolIds.CREATE_BOOKLET,
      ToolIds.PRINT_POSTER,
      ToolIds.HALVE_PAGES,
      ToolIds.BOOKMARK_PDF,
      ToolIds.EXTRACT_PDF_IMAGES,
      ToolIds.COPY_FROM_PDF,
      // 7 Security & privacy
      ToolIds.PROTECT_PDF,
      ToolIds.UNLOCK_PDF,
      ToolIds.SIGN_PDF,
      ToolIds.REDACT_PDF,
      ToolIds.REMOVE_PDF_METADATA,
      ToolIds.FLATTEN_PDF,
      ToolIds.GENERATE_PASSWORD,
    )
    assertEquals(22, expectedImplemented.size)

    val organizeTools = registry.getToolsForCategory(ToolCategory.ORGANIZE)
    assertEquals(15, organizeTools.size)
    assertTrue(organizeTools.all { it.implemented })

    val securityTools = registry.getToolsForCategory(ToolCategory.SECURITY_PRIVACY)
    assertEquals(7, securityTools.size)
    assertTrue(securityTools.all { it.implemented })

    expectedImplemented.forEach { id ->
      val def = registry.getToolById(id)
      assertTrue(def?.implemented == true, "Tool $id must be marked implemented=true")
    }
  }

  @Test
  fun endToEndMergeSplitProtectUnlockAndRedactFlow(@TempDir workDir: File) = runBlocking {
    val fileA = createSamplePdf(File(workDir, "doc_a.pdf"), listOf("Account Owner: John", "Secret Code: ALPHA-9999"))
    val fileB = createSamplePdf(File(workDir, "doc_b.pdf"), listOf("Invoice Summary", "Final Page"))

    // 1. Merge flow
    val merged = File(workDir, "merged.pdf")
    MergePdfUseCase().execute(
      MergePdfRequest(
        sources = listOf(MergeSourceSpec(fileA, "doc_a.pdf"), MergeSourceSpec(fileB, "doc_b.pdf")),
        outputFile = merged,
        addBookmarksPerFile = true,
      )
    )
    assertEquals(4, pageCount(merged))

    // 2. Split flow
    val splitRes =
      SplitPdfUseCase().execute(
        SplitPdfRequest(merged, mode = SplitMode.EveryNPages(2), outputDir = File(workDir, "split_out"))
      )
    assertEquals(2, splitRes.partFiles.size)
    assertTrue(splitRes.isZipped)
    assertTrue(splitRes.primaryOutput.exists())

    // 3. Protect -> Unlock flow
    val protectedFile = File(workDir, "protected.pdf")
    ProtectPdfUseCase().execute(
      ProtectPdfRequest(
        inputFile = merged,
        userPassword = "E2E#Password!",
        ownerPassword = "E2E#Owner!",
        outputFile = protectedFile,
      )
    )
    val lockedFailed =
      runCatching {
        UnlockPdfUseCase().execute(UnlockPdfRequest(protectedFile, "", File(workDir, "should_fail.pdf")))
      }.exceptionOrNull()
    assertTrue(lockedFailed is PdfPasswordRequiredException)

    val unlockedFile = File(workDir, "unlocked.pdf")
    UnlockPdfUseCase().execute(UnlockPdfRequest(protectedFile, "E2E#Password!", unlockedFile))
    assertEquals(4, pageCount(unlockedFile))

    // 4. Redact flow (re-extract text and verify secret is completely gone)
    val redactUseCase = RedactPdfUseCase()
    val matches = redactUseCase.findTextMatches(unlockedFile, query = "ALPHA-9999", isRegex = false)
    assertEquals(1, matches.size)
    val redactedFile = File(workDir, "redacted.pdf")
    redactUseCase.execute(RedactPdfRequest(unlockedFile, redactions = matches, scrubMetadata = true, outputFile = redactedFile))

    val extracted = extractText(redactedFile)
    assertFalse(extracted.contains("ALPHA-9999"), "Redacted token must not be present")
    assertTrue(extracted.contains("Invoice Summary"), "Remaining content must be preserved")

    // 5. Corrupted PDF handling
    val corrupted = File(workDir, "broken.pdf").apply { writeText("not a valid pdf") }
    val corruptErr =
      runCatching {
        MergePdfUseCase().execute(MergePdfRequest(listOf(MergeSourceSpec(corrupted)), File(workDir, "fail.pdf")))
      }.exceptionOrNull()
    assertTrue(corruptErr is PdfCorruptedException)
  }

  private fun createSamplePdf(file: File, pages: List<String>): File {
    PDDocument().use { doc ->
      for (text in pages) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 12f)
          cs.newLineAtOffset(50f, 750f)
          cs.showText(text)
          cs.endText()
        }
      }
      doc.save(file)
    }
    return file
  }

  private fun pageCount(file: File): Int = PDDocument.load(file).use { it.numberOfPages }

  private fun extractText(file: File): String = PDDocument.load(file).use { PDFTextStripper().getText(it) }
}
