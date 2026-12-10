package com.pdftools.core.pdf

import android.content.Context
import android.content.res.AssetManager
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import com.lowagie.text.Document
import com.lowagie.text.Paragraph
import com.lowagie.text.pdf.PdfWriter
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.mockk.every
import io.mockk.mockk
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.Test
import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileNotFoundException
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.Security
import java.util.Date
import java.util.zip.ZipFile

class PdfLibrariesSmokeTest {

  companion object {
    @JvmStatic
    @BeforeAll
    fun initPdfBoxAssets() {
      val aarFile = findPdfBoxAar()
      val unpackedDir = File("../app/build/intermediates/assets/debug/mergeDebugAssets")
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val assetPath = firstArg<String>()
        val unpacked = File(unpackedDir, assetPath)
        when {
          unpacked.isFile -> unpacked.inputStream()
          aarFile != null -> {
            val zip = ZipFile(aarFile)
            val entry = zip.getEntry("assets/$assetPath")
              ?: run {
                zip.close()
                throw FileNotFoundException("Asset not found in AAR: $assetPath")
              }
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            zip.close()
            ByteArrayInputStream(bytes)
          }
          else -> throw FileNotFoundException("PDFBox asset not found: $assetPath")
        }
      }
      val context = mockk<Context>()
      every { context.applicationContext } returns context
      every { context.assets } returns assetManager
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
  fun pdfboxCreateAndReadBack() {
    val out = ByteArrayOutputStream()
    PDDocument().use { doc ->
      val page = PDPage()
      doc.addPage(page)
      PDPageContentStream(doc, page).use { cs ->
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 14f)
        cs.newLineAtOffset(50f, 700f)
        cs.showText("PDFBox Smoke Test OK")
        cs.endText()
      }
      doc.save(out)
    }

    val bytes = out.toByteArray()
    assertTrue(bytes.size > 100)

    PDDocument.load(ByteArrayInputStream(bytes)).use { loaded ->
      assertEquals(1, loaded.numberOfPages)
      val text = PDFTextStripper().getText(loaded)
      assertTrue(text.contains("PDFBox Smoke Test OK"), "Extracted text was: $text")
    }
  }

  @Test
  fun openPdfCreateAndReadBackWithPdfBox() {
    val out = ByteArrayOutputStream()
    val document = Document()
    PdfWriter.getInstance(document, out)
    document.open()
    document.add(Paragraph("OpenPDF Smoke Test OK"))
    document.close()

    val bytes = out.toByteArray()
    assertTrue(bytes.size > 100)

    PDDocument.load(ByteArrayInputStream(bytes)).use { loaded ->
      assertEquals(1, loaded.numberOfPages)
      val text = PDFTextStripper().getText(loaded)
      assertTrue(text.contains("OpenPDF Smoke Test OK"), "Extracted text was: $text")
    }
  }

  @Test
  fun bouncyCastleCertificateSignAndVerify() {
    val provider = BouncyCastleProvider()
    if (Security.getProvider(provider.name) == null) {
      Security.addProvider(provider)
    }

    val keyGen = KeyPairGenerator.getInstance("RSA", provider)
    keyGen.initialize(2048)
    val keyPair = keyGen.generateKeyPair()

    val now = System.currentTimeMillis()
    val notBefore = Date(now - 60_000L)
    val notAfter = Date(now + 86_400_000L)
    val subject = X500Name("CN=PDF Tools Smoke Test")

    val certBuilder = JcaX509v3CertificateBuilder(
      subject,
      BigInteger.valueOf(now),
      notBefore,
      notAfter,
      subject,
      keyPair.public,
    )
    val contentSigner = JcaContentSignerBuilder("SHA256withRSA")
      .setProvider(provider)
      .build(keyPair.private)
    val cert = JcaX509CertificateConverter()
      .setProvider(provider)
      .getCertificate(certBuilder.build(contentSigner))

    val payload = "PDF Tools Signed Payload".toByteArray(Charsets.UTF_8)
    val gen = CMSSignedDataGenerator()
    gen.addSignerInfoGenerator(
      JcaSignerInfoGeneratorBuilder(
        JcaDigestCalculatorProviderBuilder().setProvider(provider).build()
      ).build(contentSigner, cert)
    )
    gen.addCertificates(JcaCertStore(listOf(cert)))
    val signedData = gen.generate(CMSProcessableByteArray(payload), true)

    val parsed = CMSSignedData(signedData.encoded)
    val signerInfo = parsed.signerInfos.signers.first()
    val verified = signerInfo.verify(
      JcaSimpleSignerInfoVerifierBuilder().setProvider(provider).build(cert)
    )
    assertTrue(verified, "BouncyCastle CMS signature verification must succeed")
  }

  @Test
  fun zxingQrCodeGeneration() {
    val matrix = QRCodeWriter().encode("https://pdftools.local", BarcodeFormat.QR_CODE, 64, 64)
    assertEquals(64, matrix.width)
    assertEquals(64, matrix.height)
  }
}
