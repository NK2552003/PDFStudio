package com.pdftools.core.pdf

import com.pdftools.core.pdf.usecase.DigitalSignPdfRequest
import com.pdftools.core.pdf.usecase.DigitalSignPdfUseCase
import com.pdftools.core.pdf.usecase.FlattenPdfRequest
import com.pdftools.core.pdf.usecase.FlattenPdfUseCase
import com.pdftools.core.pdf.usecase.PasswordGenerationConfig
import com.pdftools.core.pdf.usecase.PasswordGeneratorUseCase
import com.pdftools.core.pdf.usecase.PdfPermissionsSpec
import com.pdftools.core.pdf.usecase.ProtectPdfRequest
import com.pdftools.core.pdf.usecase.ProtectPdfUseCase
import com.pdftools.core.pdf.usecase.RedactPdfRequest
import com.pdftools.core.pdf.usecase.RedactPdfUseCase
import com.pdftools.core.pdf.usecase.RemoveMetadataRequest
import com.pdftools.core.pdf.usecase.RemoveMetadataUseCase
import com.pdftools.core.pdf.usecase.UnlockPdfRequest
import com.pdftools.core.pdf.usecase.UnlockPdfUseCase
import com.pdftools.core.pdf.usecase.VisualSignPdfRequest
import com.pdftools.core.pdf.usecase.VisualSignPdfUseCase
import com.pdftools.core.pdf.usecase.VisualSignaturePlacement
import com.tom_roush.pdfbox.pdmodel.PDDocument
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File

class SecurityUseCasesTest {

  companion object {
    @BeforeAll
    @JvmStatic
    fun setup() {
      PdfTestFixtures.initPdfBoxForJvm()
    }
  }

  @Test
  fun `protect AES-256 and unlock round-trip with wrong password detection`(@TempDir dir: File) = runTest {
    val src = PdfTestFixtures.createTextPdf(File(dir, "plain.pdf"), listOf("Confidential balance sheet"))
    val encrypted = File(dir, "protected.pdf")
    val unlocked = File(dir, "unlocked.pdf")

    ProtectPdfUseCase().execute(
      ProtectPdfRequest(
        inputFile = src,
        userPassword = "User#2026!",
        ownerPassword = "Owner#2026!",
        permissions = PdfPermissionsSpec(allowPrint = true, allowCopy = false, allowEdit = false),
        outputFile = encrypted,
      )
    )

    // Opening without password must throw PdfPasswordRequiredException
    assertThrows(PdfPasswordRequiredException::class.java) {
      kotlinx.coroutines.runBlocking {
        UnlockPdfUseCase().execute(UnlockPdfRequest(encrypted, "", File(dir, "bad1.pdf")))
      }
    }

    // Opening with wrong password must throw PdfWrongPasswordException
    assertThrows(PdfWrongPasswordException::class.java) {
      kotlinx.coroutines.runBlocking {
        UnlockPdfUseCase().execute(UnlockPdfRequest(encrypted, "WrongPass", File(dir, "bad2.pdf")))
      }
    }

    // Opening with correct password succeeds and removes all security
    UnlockPdfUseCase().execute(UnlockPdfRequest(encrypted, "User#2026!", unlocked))
    PDDocument.load(unlocked).use { doc ->
      assertFalse(doc.isEncrypted)
      assertEquals(1, doc.numberOfPages)
    }
    assertTrue(PdfTestFixtures.readAllText(unlocked).contains("Confidential balance sheet"))
  }

  @Test
  fun `true redaction removes underlying text from PDF content stream and scrubs metadata`(@TempDir dir: File) = runTest {
    val src =
      PdfTestFixtures.createTextPdf(
        file = File(dir, "sensitive.pdf"),
        pageTexts = listOf("Public Header\nSSN: 123-45-6789\nKeep This Line"),
        title = "Tax Form",
        author = "Secret Agent",
        includeXmp = true,
      )
    val redacted = File(dir, "redacted.pdf")
    val useCase = RedactPdfUseCase()

    val matches = useCase.findTextMatches(src, query = "\\d{3}-\\d{2}-\\d{4}", isRegex = true)
    assertEquals(1, matches.size)
    assertEquals("123-45-6789", matches.first().matchedText)

    useCase.execute(
      RedactPdfRequest(
        inputFile = src,
        redactions = matches,
        scrubMetadata = true,
        outputFile = redacted,
      )
    )

    val extractedAfter = PdfTestFixtures.readAllText(redacted)
    assertFalse(extractedAfter.contains("123-45-6789"), "Redacted SSN must NOT appear in output text: $extractedAfter")
    assertTrue(extractedAfter.contains("Public Header"), "Non-redacted header must remain")
    assertTrue(extractedAfter.contains("Keep This Line"), "Non-redacted text must remain")

    PDDocument.load(redacted).use { doc ->
      assertNull(doc.documentCatalog.metadata, "XMP metadata stream must be scrubbed")
    }
  }

  @Test
  fun `digital signature with PKCS12 BouncyCastle signs and verifies cleanly`(@TempDir dir: File) = runTest {
    val src = PdfTestFixtures.createTextPdf(File(dir, "contract.pdf"), listOf("Agreement Terms Page 1"))
    val p12 = PdfTestFixtures.createPkcs12TestKeystore(File(dir, "signer.p12"), "certpass123")
    val signed = File(dir, "signed.pdf")

    val useCase = DigitalSignPdfUseCase()
    useCase.execute(
      DigitalSignPdfRequest(
        inputFile = src,
        pkcs12File = p12,
        pkcs12Password = "certpass123",
        reason = "Approved in unit test",
        location = "San Francisco",
        visible = true,
        visiblePageIndex0 = 0,
        outputFile = signed,
      )
    )

    val verifications = useCase.verifySignatures(signed)
    assertEquals(1, verifications.size)
    assertTrue(verifications.first().cryptographicValid, "CMS signature must verify cleanly")
    assertEquals("Approved in unit test", verifications.first().reason)
    assertEquals("San Francisco", verifications.first().location)
    assertTrue(verifications.first().signerName.contains("PDF Tools Test Signer"))
  }

  @Test
  fun `visual signature stamps image across multiple pages`(@TempDir dir: File) = runTest {
    val src = PdfTestFixtures.createTextPdf(File(dir, "multi.pdf"), listOf("Page 1", "Page 2"))
    val signed = File(dir, "vis_signed.pdf")
    // Valid minimal 1x1 JPEG bytes accepted by PDImageXObject.createFromByteArray
    val scannedTemp = PdfTestFixtures.createScannedImageOnlyPdf(File(dir, "img_holder.pdf"))
    val extractedImg =
      com.pdftools.core.pdf.usecase.ExtractPdfImagesUseCase().listImages(scannedTemp).first().previewBytes!!

    VisualSignPdfUseCase().execute(
      VisualSignPdfRequest(
        inputFile = src,
        signaturePngBytes = extractedImg,
        placements = listOf(
          VisualSignaturePlacement(0, 0.5f, 0.7f, 0.3f, 0.1f, rotationDegrees = 10f),
          VisualSignaturePlacement(1, 0.5f, 0.7f, 0.3f, 0.1f, rotationDegrees = 0f),
        ),
        outputFile = signed,
      )
    )

    assertEquals(2, PdfTestFixtures.readPageCount(signed))
    val imgs = com.pdftools.core.pdf.usecase.ExtractPdfImagesUseCase().listImages(signed)
    assertEquals(2, imgs.size)
  }

  @Test
  fun `remove metadata strips selective fields or all Info and XMP`(@TempDir dir: File) = runTest {
    val src =
      PdfTestFixtures.createTextPdf(
        File(dir, "meta.pdf"),
        listOf("Body"),
        title = "Secret Title",
        author = "Alice",
        includeXmp = true,
      )
    val useCase = RemoveMetadataUseCase()
    val snap = useCase.inspectMetadata(src)
    assertEquals("Secret Title", snap.infoFields["Title"])
    assertEquals("Alice", snap.infoFields["Author"])
    assertTrue(snap.hasXmpMetadata)

    // Selective removal: remove Author only
    val partial = File(dir, "partial.pdf")
    useCase.execute(RemoveMetadataRequest(src, removeAll = false, fieldsToRemove = setOf("Author"), removeXmp = false, outputFile = partial))
    val partialSnap = useCase.inspectMetadata(partial)
    assertEquals("Secret Title", partialSnap.infoFields["Title"])
    assertFalse("Author" in partialSnap.infoFields)
    assertTrue(partialSnap.hasXmpMetadata)

    // Remove all
    val clean = File(dir, "clean.pdf")
    useCase.execute(RemoveMetadataRequest(src, removeAll = true, outputFile = clean))
    val cleanSnap = useCase.inspectMetadata(clean)
    assertTrue(cleanSnap.infoFields.isEmpty())
    assertFalse(cleanSnap.hasXmpMetadata)
  }

  @Test
  fun `flatten PDF removes AcroForm fields and interactive annotations`(@TempDir dir: File) = runTest {
    val formPdf = PdfTestFixtures.createPdfWithFormsAndAnnotations(File(dir, "form.pdf"))
    val flattened = File(dir, "flattened.pdf")

    PDDocument.load(formPdf).use { before ->
      assertTrue(before.documentCatalog.acroForm.fields.isNotEmpty())
      assertTrue(before.getPage(0).annotations.size >= 2)
    }

    FlattenPdfUseCase().execute(
      FlattenPdfRequest(formPdf, flattenFormFields = true, flattenAnnotations = true, outputFile = flattened)
    )

    PDDocument.load(flattened).use { after ->
      val remainingFields = after.documentCatalog?.acroForm?.fields?.size ?: 0
      assertEquals(0, remainingFields, "All AcroForm fields should be flattened")
      assertEquals(0, after.getPage(0).annotations.size, "All annotations should be flattened")
    }
  }

  @Test
  fun `password generator uses SecureRandom respects length ambiguous exclusion and passphrase mode`() {
    val gen = PasswordGeneratorUseCase()

    val pwd =
      gen.generate(
        PasswordGenerationConfig(
          length = 32,
          includeUppercase = true,
          includeLowercase = true,
          includeDigits = true,
          includeSymbols = true,
          excludeAmbiguous = true,
          passphraseMode = false,
        )
      )
    assertEquals(32, pwd.value.length)
    assertTrue(pwd.entropyBits > 100.0)
    assertFalse(pwd.value.any { it in setOf('I', 'l', '1', 'O', '0', 'o') })

    val phrase =
      gen.generate(
        PasswordGenerationConfig(
          passphraseMode = true,
          wordCount = 6,
          wordSeparator = "-",
          capitalizeWords = true,
          includeNumberInPassphrase = true,
        )
      )
    assertEquals(6, phrase.value.split("-").size)
    assertTrue(phrase.value.any { it.isDigit() })
  }
}
