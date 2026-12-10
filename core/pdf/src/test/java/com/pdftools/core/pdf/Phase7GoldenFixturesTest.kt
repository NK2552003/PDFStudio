package com.pdftools.core.pdf

import com.pdftools.core.pdf.usecase.CheckPdfAUseCase
import com.pdftools.core.pdf.usecase.ComparePdfsUseCase
import com.pdftools.core.pdf.usecase.DetailedPdfACheckReport
import com.pdftools.core.pdf.usecase.PageMatchStatus
import com.pdftools.core.pdf.usecase.PdfAComplianceStatus
import com.pdftools.core.pdf.usecase.PdfAFindingSeverity
import com.pdftools.core.pdf.usecase.SignatureTrustStatus
import com.pdftools.core.pdf.usecase.VerifyPdfSignaturesUseCase
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.color.PDOutputIntent
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface
import io.mockk.mockk
import kotlinx.coroutines.test.runTest
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.PrivateKey
import java.security.Security
import java.security.cert.X509Certificate
import java.util.Base64
import java.util.Calendar
import java.util.Date

/**
 * Phase 7 golden fixture tests:
 * 1. Valid self-signed PDF (UNKNOWN_TRUST without user store; VALID with imported cert)
 * 2. Tampered signed PDF (INVALID, cryptographicIntegrityValid == false)
 * 3. Signed PDF with incremental update appending a page (detects hasChangesAfterSigning & pagesAdded == 1)
 * 4. PDF/A-claiming file with unembedded font -> NOT_COMPLIANT with font finding
 * 5. PDF/A-1b compliant fixture (XMP + OutputIntent + no unembedded fonts) -> CORE_RULES_PASSED ("Core rules checked")
 * 6. Two report versions with known diffs, added page, and removed page -> exact Compare report + PDF/JSON export
 */
class Phase7GoldenFixturesTest {

  @TempDir
  lateinit var tempDir: File

  companion object {
    @JvmStatic
    @BeforeAll
    fun setup() {
      PdfTestFixtures.initPdfBoxForJvm()
      if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
        Security.addProvider(BouncyCastleProvider())
      }
    }
  }

  private fun generateSelfSignedKeyAndCert(cn: String = "CN=PDF Tools Test Signer, O=PDF Tools"): Pair<PrivateKey, X509Certificate> {
    val kpg = KeyPairGenerator.getInstance("RSA")
    kpg.initialize(2048)
    val kp = kpg.generateKeyPair()
    val now = Date()
    val exp = Date(now.time + 365L * 24 * 60 * 60 * 1000)
    val name = X500Name(cn)
    val builder = JcaX509v3CertificateBuilder(name, BigInteger.valueOf(System.currentTimeMillis()), now, exp, name, kp.public)
    val signer = JcaContentSignerBuilder("SHA256withRSA").setProvider(BouncyCastleProvider.PROVIDER_NAME).build(kp.private)
    val cert = JcaX509CertificateConverter().setProvider(BouncyCastleProvider.PROVIDER_NAME).getCertificate(builder.build(signer))
    return kp.private to cert
  }

  private fun createSignedPdf(
    outputFile: File,
    privateKey: PrivateKey,
    cert: X509Certificate,
    subFilter: COSName = PDSignature.SUBFILTER_ADBE_PKCS7_DETACHED,
  ): File {
    val unsigned = File(tempDir, "unsigned_${System.nanoTime()}.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, false).use { cs ->
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 14f)
        cs.newLineAtOffset(72f, 720f)
        cs.showText("Signed Contract Agreement v1.0")
        cs.endText()
      }
      doc.save(unsigned)
    }

    PDDocument.load(unsigned).use { doc ->
      val sig = PDSignature().apply {
        setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
        setSubFilter(subFilter)
        name = "Test Signer"
        location = "Bengaluru"
        reason = "Approval"
        signDate = Calendar.getInstance()
      }
      val sigInterface = SignatureInterface { content: InputStream ->
        val bytes = content.readBytes()
        val gen = CMSSignedDataGenerator()
        val contentSigner = JcaContentSignerBuilder("SHA256withRSA").setProvider(BouncyCastleProvider.PROVIDER_NAME).build(privateKey)
        gen.addSignerInfoGenerator(
          JcaSignerInfoGeneratorBuilder(
            JcaDigestCalculatorProviderBuilder().setProvider(BouncyCastleProvider.PROVIDER_NAME).build()
          ).build(contentSigner, cert)
        )
        gen.addCertificates(JcaCertStore(listOf(cert)))
        gen.generate(CMSProcessableByteArray(bytes), false).encoded
      }
      doc.addSignature(sig, sigInterface)
      outputFile.outputStream().use { out -> doc.saveIncremental(out) }
    }
    return outputFile
  }

  @Test
  fun goldenSignatureFixturesValidTamperedAndIncrementalUpdate() = runTest {
    val (privKey, cert) = generateSelfSignedKeyAndCert()
    val certBase64 = Base64.getEncoder().encodeToString(cert.encoded)
    val verifier = VerifyPdfSignaturesUseCase()

    // 1. Valid signed PDF (CAdES detached)
    val validFile = createSignedPdf(File(tempDir, "valid_signed.pdf"), privKey, cert, PDSignature.SUBFILTER_ETSI_CADES_DETACHED)

    val reportUntrusted = verifier.verifyFile(validFile, userTrustedPemsBase64 = emptyList())
    assertEquals(1, reportUntrusted.totalSignatures)
    assertTrue(reportUntrusted.signatures.first().cryptographicIntegrityValid)
    assertTrue(reportUntrusted.signatures.first().coversWholeDocument)
    assertEquals(SignatureTrustStatus.UNKNOWN_TRUST, reportUntrusted.signatures.first().status)

    val reportTrusted = verifier.verifyFile(validFile, userTrustedPemsBase64 = listOf(certBase64))
    assertEquals(SignatureTrustStatus.VALID, reportTrusted.signatures.first().status)
    assertTrue(reportTrusted.signatures.first().trustedByUserStore)

    // Export PDF & JSON signature reports
    val sigPdfReport = verifier.exportReportPdf(reportTrusted, File(tempDir, "sig_report.pdf"))
    val sigJsonReport = verifier.exportReportJson(reportTrusted, File(tempDir, "sig_report.json"))
    assertTrue(sigPdfReport.exists() && sigPdfReport.length() > 200)
    assertTrue(sigJsonReport.exists() && sigJsonReport.readText().contains("Test Signer"))

    // 2. Tampered signed PDF (modify byte inside signed ByteRange)
    val tamperedFile = File(tempDir, "tampered_signed.pdf")
    val tamperedBytes = validFile.readBytes()
    val idx = String(tamperedBytes, Charsets.ISO_8859_1).indexOf("Signed Contract")
    assertTrue(idx > 0)
    tamperedBytes[idx] = 'X'.code.toByte()
    tamperedFile.writeBytes(tamperedBytes)

    val reportTampered = verifier.verifyFile(tamperedFile, userTrustedPemsBase64 = listOf(certBase64))
    assertFalse(reportTampered.signatures.first().cryptographicIntegrityValid)
    assertEquals(SignatureTrustStatus.INVALID, reportTampered.signatures.first().status)

    // 3. Incremental update after signing (append a second page cleanly)
    val incTarget = File(tempDir, "incremental_real.pdf")
    PDDocument.load(validFile).use { doc ->
      val extraPage = PDPage(PDRectangle.A4)
      doc.addPage(extraPage)
      extraPage.cosObject.isNeedToBeUpdated = true
      doc.pages.cosObject.isNeedToBeUpdated = true
      doc.documentCatalog.cosObject.isNeedToBeUpdated = true
      incTarget.outputStream().use { out -> doc.saveIncremental(out) }
    }
    val reportInc = verifier.verifyFile(incTarget, userTrustedPemsBase64 = listOf(certBase64))
    assertEquals(1, reportInc.totalSignatures)
    val incDetail = reportInc.signatures.first()
    assertTrue(incDetail.cryptographicIntegrityValid, "Original signed byte range remains intact")
    assertFalse(incDetail.coversWholeDocument, "Signature no longer covers entire file after incremental append")
    assertTrue(incDetail.incrementalChanges.hasChangesAfterSigning)
    assertEquals(1, incDetail.incrementalChanges.pagesAdded)
    assertEquals(SignatureTrustStatus.VALID_WITH_WARNINGS, incDetail.status)
  }

  @Test
  fun goldenPdfAFixturesNonCompliantUnembeddedFontAndCoreCompliant() = runTest {
    val checker = CheckPdfAUseCase()

    // 4. PDF claiming PDF/A-1b in XMP, but using unembedded Standard 14 Helvetica font -> NOT_COMPLIANT
    val badPdfA = File(tempDir, "bad_pdfa_unembedded_font.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 12f)
        cs.newLineAtOffset(72f, 700f)
        cs.showText("Unembedded Helvetica fails PDF/A")
        cs.endText()
      }
      val xmp = """
        <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
        <x:xmpmeta xmlns:x="adobe:ns:meta/">
          <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            <rdf:Description rdf:about="" xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/">
              <pdfaid:part>1</pdfaid:part>
              <pdfaid:conformance>B</pdfaid:conformance>
            </rdf:Description>
          </rdf:RDF>
        </x:xmpmeta>
        <?xpacket end="w"?>
      """.trimIndent()
      doc.documentCatalog.metadata = PDMetadata(doc, ByteArrayInputStream(xmp.toByteArray(Charsets.UTF_8)))
      doc.save(badPdfA)
    }

    val badReport = checker.checkFile(badPdfA)
    assertEquals("PDF/A-1b", badReport.declaredLevel)
    assertEquals(DetailedPdfACheckReport.SCOPE_LABEL_CORE_ONLY, badReport.scopeLabel)
    assertEquals(PdfAComplianceStatus.NOT_COMPLIANT, badReport.status)
    assertTrue(badReport.findings.any { it.severity == PdfAFindingSeverity.ERROR && it.title.contains("Font", ignoreCase = true) })

    // 5. PDF/A-1b core-compliant fixture (vector content without unembedded fonts + OutputIntent + XMP)
    val goodPdfA = File(tempDir, "good_pdfa_1b.pdf")
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        cs.addRect(72f, 680f, 200f, 40f)
        cs.stroke()
      }
      val xmp = """
        <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
        <x:xmpmeta xmlns:x="adobe:ns:meta/">
          <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
            <rdf:Description rdf:about="" xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/" xmlns:dc="http://purl.org/dc/elements/1.1/">
              <pdfaid:part>1</pdfaid:part>
              <pdfaid:conformance>B</pdfaid:conformance>
              <dc:title><rdf:Alt><rdf:li xml:lang="x-default">Archive Doc</rdf:li></rdf:Alt></dc:title>
            </rdf:Description>
          </rdf:RDF>
        </x:xmpmeta>
        <?xpacket end="w"?>
      """.trimIndent()
      doc.documentCatalog.metadata = PDMetadata(doc, ByteArrayInputStream(xmp.toByteArray(Charsets.UTF_8)))
      doc.documentInformation.title = "Archive Doc"
      val iccHeader = ByteArray(128).apply {
        "acsp".toByteArray(Charsets.US_ASCII).copyInto(this, destinationOffset = 36)
      }
      val oi = PDOutputIntent(doc, ByteArrayInputStream(iccHeader)).apply {
        info = "sRGB IEC61966-2.1"
        outputCondition = "sRGB"
        outputConditionIdentifier = "sRGB"
        registryName = "http://www.color.org"
      }
      doc.documentCatalog.addOutputIntent(oi)
      doc.save(goodPdfA)
    }

    val goodReport = checker.checkFile(goodPdfA)
    assertEquals("PDF/A-1b", goodReport.declaredLevel)
    assertEquals(PdfAComplianceStatus.CORE_RULES_PASSED, goodReport.status)
    assertEquals(0, goodReport.errorCount)
    assertEquals(DetailedPdfACheckReport.SCOPE_LABEL_CORE_ONLY, goodReport.scopeLabel)

    val pdfReport = checker.exportReportPdf(goodReport, File(tempDir, "pdfa_report.pdf"))
    val jsonReport = checker.exportReportJson(goodReport, File(tempDir, "pdfa_report.json"))
    assertTrue(pdfReport.exists() && pdfReport.length() > 200)
    assertTrue(jsonReport.exists() && jsonReport.readText().contains("Core rules checked"))
  }

  @Test
  fun goldenCompareTwoReportVersionsWithKnownDiffsAddedAndRemovedPages() = runTest {
    val oldReport = File(tempDir, "report_v1.pdf")
    val newReport = File(tempDir, "report_v2.pdf")

    PDDocument().use { doc ->
      listOf(
        "Executive Summary Q1 revenue reached 120 million dollars across all regions",
        "Legacy Appendix Deprecated Regional Breakdown 2022 Only",
        "Balance Sheet Total assets equal 500 million dollars as of March",
      ).forEach { line ->
        val p = PDPage(PDRectangle.A4)
        doc.addPage(p)
        PDPageContentStream(doc, p).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 12f)
          cs.newLineAtOffset(72f, 720f)
          cs.showText(line)
          cs.endText()
        }
      }
      doc.save(oldReport)
    }

    PDDocument().use { doc ->
      listOf(
        "Executive Summary Q1 revenue reached 145 million dollars across all regions",
        "Balance Sheet Total assets equal 500 million dollars as of March",
        "ESG Sustainability Metrics Carbon footprint reduced by twenty percent",
      ).forEach { line ->
        val p = PDPage(PDRectangle.A4)
        doc.addPage(p)
        PDPageContentStream(doc, p).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 12f)
          cs.newLineAtOffset(72f, 720f)
          cs.showText(line)
          cs.endText()
        }
      }
      doc.save(newReport)
    }

    val compareUseCase = ComparePdfsUseCase(pageRenderer = mockk<PdfPageRenderer>(relaxed = true))
    val report =
      compareUseCase.compareDocuments(
        oldFile = oldReport,
        newFile = newReport,
        includeVisualScan = false, // Pure JVM test without Android Bitmap
      )

    assertEquals(1, report.matchedPages, "Balance Sheet page should match identically")
    assertEquals(1, report.modifiedPages, "Executive Summary page should be detected as modified (120 -> 145)")
    assertEquals(1, report.removedPages, "Legacy Appendix page should be detected as removed")
    assertEquals(1, report.addedPages, "ESG Sustainability page should be detected as added")
    assertTrue(report.pages.any { it.status == PageMatchStatus.MODIFIED && it.changedSegments.isNotEmpty() })

    val pdfOut = compareUseCase.exportReportPdf(report, File(tempDir, "cmp_report.pdf"))
    val jsonOut = compareUseCase.exportReportJson(report, File(tempDir, "cmp_report.json"))
    assertTrue(pdfOut.exists() && pdfOut.length() > 200)
    assertTrue(jsonOut.exists() && jsonOut.readText().contains("report_v1.pdf"))
  }
}
