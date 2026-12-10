package com.example

import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.pdf.GlobalCrashHandler
import com.pdftools.core.pdf.PdfCorruptedException
import com.pdftools.core.pdf.PdfPasswordRequiredException
import com.pdftools.core.pdf.PdfWrongPasswordException
import com.pdftools.core.pdf.usecase.CheckPdfAUseCase
import com.pdftools.core.pdf.usecase.MergePdfRequest
import com.pdftools.core.pdf.usecase.MergePdfUseCase
import com.pdftools.core.pdf.usecase.MergeSourceSpec
import com.pdftools.core.pdf.usecase.RepairPdfRequest
import com.pdftools.core.pdf.usecase.RepairPdfUseCase
import com.pdftools.core.pdf.usecase.VerifyPdfSignaturesUseCase
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.nio.file.Path
import java.util.Random
import javax.xml.parsers.DocumentBuilderFactory

/**
 * Phase 8 Release Audit, Tool-by-Tool Smoke Check, Localization Parity,
 * Security Configuration Audit, and PDF Robustness / Fuzz Test Suite.
 */
class Phase8AuditAndFuzzTest {

  private fun findProjectRoot(): File {
    var dir = File(System.getProperty("user.dir") ?: ".").absoluteFile
    repeat(5) {
      if (File(dir, "settings.gradle.kts").exists()) return dir
      dir = dir.parentFile ?: return dir
    }
    return dir
  }

  private val registry = ToolRegistry()

  @Test
  fun everyRegisteredToolHasImplementedTrue() {
    val allTools = registry.getAllTools()
    assertTrue(allTools.isNotEmpty(), "ToolRegistry must not be empty")
    val unimplemented = allTools.filter { !it.implemented }.map { it.id }
    assertTrue(
      unimplemented.isEmpty(),
      "Release gate failed: the following registered tools still have implemented = false: $unimplemented"
    )
    // Verify Phase 8 Extras tools specifically
    val printer = registry.getToolById(ToolIds.PDF_PRINTER)
    val reader = registry.getToolById(ToolIds.PDF_READER)
    val fm = registry.getToolById(ToolIds.FILE_MANAGER)
    assertNotNull(printer)
    assertNotNull(reader)
    assertNotNull(fm)
    assertEquals(ConverterEngine.ON_DEVICE, printer!!.engine)
    assertEquals(ConverterEngine.ON_DEVICE, reader!!.engine)
    assertEquals(ConverterEngine.ON_DEVICE, fm!!.engine)
  }

  @Test
  fun shareTargetMatchingFiltersAccuratelyForAllSupportedTypes() {
    val pdfTools = registry.getToolsForSharedFiles(
      mimeTypes = listOf("application/pdf"),
      fileNames = listOf("report.pdf"),
    )
    assertTrue(pdfTools.any { it.id == ToolIds.MERGE_PDF })
    assertTrue(pdfTools.any { it.id == ToolIds.COMPRESS_PDF })
    assertTrue(pdfTools.any { it.id == ToolIds.SIGN_PDF })
    assertTrue(pdfTools.none { it.primaryCategory == ToolCategory.CONVERT_IMAGES })

    val multiPdfTools = registry.getToolsForSharedFiles(
      mimeTypes = listOf("application/pdf", "application/pdf"),
      fileNames = listOf("a.pdf", "b.pdf"),
    )
    assertTrue(multiPdfTools.first().allowMultiFile, "Multi-file tools should rank first when sharing multiple PDFs")

    val imageTools = registry.getToolsForSharedFiles(
      mimeTypes = listOf("image/jpeg", "image/png"),
      fileNames = listOf("photo1.jpg", "photo2.png"),
    )
    assertTrue(imageTools.any { it.id == ToolIds.IMAGES_TO_PDF })
    assertTrue(imageTools.any { it.id == ToolIds.COMPRESS_IMAGES })

    val docxTools = registry.getToolsForSharedFiles(
      mimeTypes = listOf("application/vnd.openxmlformats-officedocument.wordprocessingml.document"),
      fileNames = listOf("letter.docx"),
    )
    assertTrue(docxTools.any { it.id == ToolIds.DOCX_TO_PDF || it.id == ToolIds.WORD_TO_PDF })
  }

  @Test
  fun englishAndHindiStringsHave100PercentKeyParity() {
    val root = findProjectRoot()
    val pairs = listOf(
      File(root, "core/ui/src/main/res/values/strings.xml") to
        File(root, "core/ui/src/main/res/values-hi/strings.xml"),
      File(root, "app/src/main/res/values/strings.xml") to
        File(root, "app/src/main/res/values-hi/strings.xml"),
    )
    pairs.forEach { (enFile, hiFile) ->
      assertTrue(enFile.exists(), "Missing EN strings: $enFile")
      assertTrue(hiFile.exists(), "Missing HI strings: $hiFile")
      val enKeys = extractStringKeys(enFile)
      val hiKeys = extractStringKeys(hiFile)
      val missingInHi = enKeys - hiKeys
      val extraInHi = hiKeys - enKeys
      assertTrue(missingInHi.isEmpty(), "Missing Hindi keys in ${hiFile.name}: $missingInHi")
      assertTrue(extraInHi.isEmpty(), "Extra Hindi keys in ${hiFile.name}: $extraInHi")
    }
  }

  @Test
  fun releaseManifestAndSecurityConfigsAreHardened() {
    val root = findProjectRoot()
    val manifest = File(root, "app/src/main/AndroidManifest.xml").readText()
    assertTrue(manifest.contains("android:allowBackup=\"false\""), "allowBackup must be false")
    assertTrue(manifest.contains("android:networkSecurityConfig=\"@xml/network_security_config\""))
    assertTrue(manifest.contains("android:foregroundServiceType=\"dataSync\""))
    assertTrue(manifest.contains("PdfToolsPrintService"))
    assertTrue(manifest.contains("ScanToPdfTileService"))
    assertTrue(manifest.contains("PdfToolsWidgetReceiver"))
    assertFalse(manifest.contains("READ_EXTERNAL_STORAGE"), "Must not request broad storage permission")
    assertFalse(manifest.contains("WRITE_EXTERNAL_STORAGE"), "Must not request broad storage permission")
    assertFalse(manifest.contains("MANAGE_EXTERNAL_STORAGE"), "Must not request MANAGE_EXTERNAL_STORAGE")

    val netCfg = File(root, "app/src/main/res/xml/network_security_config.xml").readText()
    assertTrue(netCfg.contains("cleartextTrafficPermitted=\"false\""))

    val filePaths = File(root, "app/src/main/res/xml/file_paths.xml").readText()
    assertFalse(filePaths.contains("path=\".\""), "FileProvider must not expose root directory")

    val crashSample = "Error opening content://com.android.providers/doc/123 at /data/user/0/secret_tax_return.pdf"
    val sanitized = GlobalCrashHandler.sanitizeText(crashSample)
    assertFalse(sanitized.contains("secret_tax_return.pdf"))
    assertFalse(sanitized.contains("com.android.providers"))
  }

  @Test
  fun fuzzMalformedZeroByteTruncatedWrongFormatAndEncryptedPdfsNeverCrashUncaught(@TempDir tempDir: Path) =
    runBlocking {
      val dir = tempDir.toFile()

      // 1. Zero-byte file
      val zeroByte = File(dir, "empty.pdf").apply { writeBytes(ByteArray(0)) }

      // 2. Truncated PDF header
      val truncated = File(dir, "truncated.pdf").apply { writeText("%PDF-1.7\n1 0 obj\n<< /Type /Cata") }

      // 3. Random garbage bytes (16 KB)
      val garbage = File(dir, "garbage.pdf").apply {
        val bytes = ByteArray(16 * 1024)
        Random(42L).nextBytes(bytes)
        writeBytes(bytes)
      }

      // 4. Wrongly named PNG, HTML, and ZIP as .pdf
      val fakePng = File(dir, "fake_png.pdf").apply {
        writeBytes(byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A, 0x00, 0x00))
      }
      val fakeHtml = File(dir, "fake_html.pdf").apply {
        writeText("<!DOCTYPE html><html><body><h1>Not a PDF</h1></body></html>")
      }
      val fakeZip = File(dir, "fake_zip.pdf").apply {
        writeBytes(byteArrayOf(0x50, 0x4B, 0x03, 0x04, 0x14, 0x00, 0x00, 0x00))
      }

      // 5. Encrypted PDF (password = "secret123")
      val encryptedPdf = File(dir, "encrypted.pdf")
      PDDocument().use { doc ->
        doc.addPage(PDPage())
        val policy = StandardProtectionPolicy("ownerSecret", "secret123", AccessPermission())
        policy.encryptionKeyLength = 128
        doc.protect(policy)
        doc.save(encryptedPdf)
      }

      val malformedFiles = listOf(zeroByte, truncated, garbage, fakePng, fakeHtml, fakeZip)
      val mergeUseCase = MergePdfUseCase()
      val repairUseCase = RepairPdfUseCase()
      val checkPdfA = CheckPdfAUseCase()
      val verifySigs = VerifyPdfSignaturesUseCase()

      malformedFiles.forEachIndexed { idx, badFile ->
        // Merge must reject malformed inputs with a typed domain exception or IOException (never NPE/OOM)
        val mergeOutcome = runCatching {
          mergeUseCase.execute(
            MergePdfRequest(
              sources = listOf(MergeSourceSpec(file = badFile, displayName = badFile.name)),
              outputFile = File(dir, "merged_$idx.pdf"),
            )
          )
        }
        assertTrue(mergeOutcome.isFailure, "Malformed file ${badFile.name} must not merge as valid PDF")
        val mergeEx = mergeOutcome.exceptionOrNull()!!
        assertFalse(mergeEx is NullPointerException, "Unexpected NPE on ${badFile.name}")

        // Repair must return an explicit failure or recovery result without uncaught NPE
        val repairOutcome = runCatching {
          repairUseCase.execute(
            RepairPdfRequest(
              inputFile = badFile,
              outputFile = File(dir, "repaired_$idx.pdf"),
            )
          )
        }
        repairOutcome.exceptionOrNull()?.let { ex ->
          assertFalse(ex is NullPointerException, "Unexpected NPE in repair on ${badFile.name}")
        }

        // Check PDF/A and Verify Signatures must never crash on malformed input
        val pdfAOutcome = runCatching { checkPdfA.checkFile(badFile, badFile.name) }
        pdfAOutcome.exceptionOrNull()?.let { ex ->
          assertFalse(ex is NullPointerException, "Unexpected NPE in CheckPdfA on ${badFile.name}")
        }
        val sigOutcome = runCatching { verifySigs.verifyFile(badFile, badFile.name) }
        sigOutcome.exceptionOrNull()?.let { ex ->
          assertFalse(ex is NullPointerException, "Unexpected NPE in VerifySignatures on ${badFile.name}")
        }
      }

      // Encrypted PDF with missing password -> typed PdfPasswordRequiredException
      val missingPwOutcome = runCatching {
        mergeUseCase.execute(
          MergePdfRequest(
            sources = listOf(MergeSourceSpec(file = encryptedPdf, displayName = encryptedPdf.name, password = null)),
            outputFile = File(dir, "enc_missing.pdf"),
          )
        )
      }
      assertTrue(missingPwOutcome.isFailure)
      val missingEx = missingPwOutcome.exceptionOrNull()
      assertTrue(
        missingEx is PdfPasswordRequiredException || missingEx is PdfWrongPasswordException || missingEx is PdfCorruptedException,
        "Expected typed password error, got: $missingEx"
      )

      // Encrypted PDF with wrong password -> typed PdfWrongPasswordException
      val wrongPwOutcome = runCatching {
        mergeUseCase.execute(
          MergePdfRequest(
            sources = listOf(MergeSourceSpec(file = encryptedPdf, displayName = encryptedPdf.name, password = "wrong")),
            outputFile = File(dir, "enc_wrong.pdf"),
          )
        )
      }
      assertTrue(wrongPwOutcome.isFailure)
      val wrongEx = wrongPwOutcome.exceptionOrNull()
      assertTrue(
        wrongEx is PdfWrongPasswordException || wrongEx is PdfPasswordRequiredException,
        "Expected typed wrong-password error, got: $wrongEx"
      )

      // Encrypted PDF with correct password -> succeeds cleanly
      val okOut = File(dir, "enc_ok.pdf")
      val okResult = mergeUseCase.execute(
        MergePdfRequest(
          sources = listOf(MergeSourceSpec(file = encryptedPdf, displayName = encryptedPdf.name, password = "secret123")),
          outputFile = okOut,
        )
      )
      assertTrue(okResult.exists() && okResult.length() > 0L)
      PDDocument.load(okResult).use { unlockedDoc ->
        assertEquals(1, unlockedDoc.numberOfPages)
      }
    }

  private fun extractStringKeys(xmlFile: File): Set<String> {
    val doc = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(xmlFile)
    val nodes = doc.getElementsByTagName("string")
    val keys = linkedSetOf<String>()
    for (i in 0 until nodes.length) {
      val name = nodes.item(i).attributes?.getNamedItem("name")?.nodeValue
      if (!name.isNullOrBlank()) keys += name
    }
    return keys
  }
}
