package com.pdftools.core.pdf

import android.content.Context
import android.content.res.AssetManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationTextMarkup
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDDocumentOutline
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.outline.PDOutlineItem
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDAcroForm
import com.tom_roush.pdfbox.pdmodel.interactive.form.PDTextField
import com.tom_roush.pdfbox.text.PDFTextStripper
import io.mockk.every
import io.mockk.mockk
import org.bouncycastle.asn1.x500.X500Name
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cert.jcajce.JcaX509v3CertificateBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import java.io.File
import java.io.FileOutputStream
import java.math.BigInteger
import java.security.KeyPairGenerator
import java.security.KeyStore
import java.security.Security
import java.util.Date

/**
 * Shared pure-JVM test fixtures creating real PDF documents:
 * multi-page, 300+ page, encrypted (AES-256), corrupted, scanned (image-only),
 * PDF with AcroForm fields & annotations, PDF with bookmarks, and PKCS#12 keystore.
 */
object PdfTestFixtures {

  @Volatile private var pdfBoxReady = false

  fun initPdfBoxForJvm() {
    if (pdfBoxReady) return
    synchronized(this) {
      if (pdfBoxReady) return
      val cl = PdfTestFixtures::class.java.classLoader!!
      val aarFile = findPdfBoxAar()
      val unpackedDir = File("../app/build/intermediates/assets/debug/mergeDebugAssets")
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val path = firstArg<String>()
        val unpacked = File(unpackedDir, path)
        when {
          unpacked.isFile -> unpacked.inputStream()
          cl.getResourceAsStream(path) != null -> cl.getResourceAsStream(path)!!
          cl.getResourceAsStream("assets/$path") != null -> cl.getResourceAsStream("assets/$path")!!
          aarFile != null -> {
            val zip = java.util.zip.ZipFile(aarFile)
            val entry = zip.getEntry("assets/$path")
              ?: run {
                zip.close()
                throw java.io.FileNotFoundException("Asset not found in AAR: $path")
              }
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            zip.close()
            java.io.ByteArrayInputStream(bytes)
          }
          else -> throw java.io.FileNotFoundException("Missing PDFBox asset: $path")
        }
      }
      val context = mockk<Context>(relaxed = true)
      every { context.assets } returns assetManager
      every { context.applicationContext } returns context
      PDFBoxResourceLoader.init(context)
      if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
        Security.addProvider(BouncyCastleProvider())
      }
      pdfBoxReady = true
    }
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

  fun createTextPdf(
    file: File,
    pageTexts: List<String>,
    title: String? = "Sample PDF",
    author: String? = "Jane Doe",
    includeXmp: Boolean = false,
  ): File {
    initPdfBoxForJvm()
    PDDocument().use { doc ->
      doc.documentInformation.title = title
      doc.documentInformation.author = author
      doc.documentInformation.subject = "Unit Test Subject"
      doc.documentInformation.keywords = "test, pdf, secret"

      if (includeXmp) {
        val xmpXml =
          """<?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
             <x:xmpmeta xmlns:x="adobe:ns:meta/">
               <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
                 <rdf:Description xmlns:dc="http://purl.org/dc/elements/1.1/">
                   <dc:creator>Jane Doe</dc:creator>
                 </rdf:Description>
               </rdf:RDF>
             </x:xmpmeta><?xpacket end="w"?>""".trimIndent()
        val metadata = PDMetadata(doc)
        metadata.importXMPMetadata(xmpXml.toByteArray(Charsets.UTF_8))
        doc.documentCatalog.metadata = metadata
      }

      for (text in pageTexts) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 12f)
          cs.newLineAtOffset(50f, 750f)
          text.lines().forEachIndexed { idx, line ->
            if (idx > 0) cs.newLineAtOffset(0f, -18f)
            cs.showText(line)
          }
          cs.endText()
        }
      }
      doc.save(file)
    }
    return file
  }

  fun create300PlusPagePdf(file: File, pages: Int = 310): File {
    initPdfBoxForJvm()
    PDDocument().use { doc ->
      for (i in 1..pages) {
        val page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        PDPageContentStream(doc, page).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 10f)
          cs.newLineAtOffset(40f, 760f)
          cs.showText("Stress page $i of $pages")
          cs.endText()
        }
      }
      doc.save(file)
    }
    return file
  }

  fun createEncryptedPdf(file: File, userPassword: String, ownerPassword: String): File {
    val plain = File(file.parentFile, "plain_${file.name}")
    createTextPdf(plain, listOf("Encrypted confidential line 1", "Encrypted confidential line 2"))
    PDDocument.load(plain).use { doc ->
      val policy =
        StandardProtectionPolicy(ownerPassword, userPassword, AccessPermission()).apply {
          encryptionKeyLength = 256
          isPreferAES = true
        }
      doc.protect(policy)
      doc.save(file)
    }
    plain.delete()
    return file
  }

  fun createCorruptedPdf(file: File): File {
    file.writeText("%PDF-1.7\nThis is intentionally truncated and corrupted binary garbage\n")
    return file
  }

  /** Creates a valid 1x1 JPEG-embedded scanned PDF with zero embedded text layer. */
  fun createScannedImageOnlyPdf(file: File): File {
    initPdfBoxForJvm()
    // Minimal valid 1x1 white baseline JPEG
    val tinyJpeg =
      byteArrayOf(
        0xFF.toByte(), 0xD8.toByte(), 0xFF.toByte(), 0xE0.toByte(), 0x00, 0x10, 0x4A, 0x46, 0x49, 0x46, 0x00, 0x01,
        0x01, 0x00, 0x00, 0x01, 0x00, 0x01, 0x00, 0x00, 0xFF.toByte(), 0xDB.toByte(), 0x00, 0x43, 0x00,
        0x03, 0x02, 0x02, 0x03, 0x02, 0x02, 0x03, 0x03, 0x03, 0x03, 0x04, 0x03, 0x03, 0x04, 0x05, 0x08,
        0x05, 0x05, 0x04, 0x04, 0x05, 0x0A, 0x07, 0x07, 0x06, 0x08, 0x0C, 0x0A, 0x0C, 0x0C, 0x0B, 0x0A,
        0x0B, 0x0B, 0x0D, 0x0E, 0x12, 0x10, 0x0D, 0x0E, 0x11, 0x0E, 0x0B, 0x0B, 0x10, 0x16, 0x10, 0x11,
        0x13, 0x14, 0x15, 0x15, 0x15, 0x0C, 0x0F, 0x17, 0x18, 0x16, 0x14, 0x18, 0x12, 0x14, 0x15, 0x14,
        0xFF.toByte(), 0xC0.toByte(), 0x00, 0x0B, 0x08, 0x00, 0x01, 0x00, 0x01, 0x01, 0x01, 0x11, 0x00,
        0xFF.toByte(), 0xC4.toByte(), 0x00, 0x14, 0x00, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x09, 0xFF.toByte(), 0xC4.toByte(), 0x00, 0x14,
        0x10, 0x01, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00, 0x00,
        0x00, 0x00, 0xFF.toByte(), 0xDA.toByte(), 0x00, 0x08, 0x01, 0x01, 0x00, 0x00, 0x3F, 0x00, 0xD2.toByte(),
        0xCF.toByte(), 0x20, 0xFF.toByte(), 0xD9.toByte(),
      )
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      val img = PDImageXObject.createFromByteArray(doc, tinyJpeg, "scan.jpg")
      PDPageContentStream(doc, page).use { cs ->
        cs.drawImage(img, 50f, 500f, 200f, 200f)
      }
      doc.save(file)
    }
    return file
  }

  fun createPdfWithBookmarks(file: File): File {
    initPdfBoxForJvm()
    PDDocument().use { doc ->
      val pages = (1..6).map { i ->
        PDPage(PDRectangle.A4).also { p ->
          doc.addPage(p)
          PDPageContentStream(doc, p).use { cs ->
            cs.beginText()
            cs.setFont(PDType1Font.HELVETICA, 12f)
            cs.newLineAtOffset(50f, 750f)
            cs.showText("Chapter content page $i")
            cs.endText()
          }
        }
      }
      val outline = PDDocumentOutline()
      val ch1 = PDOutlineItem().apply {
        title = "Chapter 1"
        destination = PDPageFitDestination().apply { page = pages[0] }
      }
      val ch2 = PDOutlineItem().apply {
        title = "Chapter 2"
        destination = PDPageFitDestination().apply { page = pages[2] }
      }
      val ch3 = PDOutlineItem().apply {
        title = "Chapter 3"
        destination = PDPageFitDestination().apply { page = pages[4] }
      }
      outline.addLast(ch1)
      outline.addLast(ch2)
      outline.addLast(ch3)
      doc.documentCatalog.documentOutline = outline
      doc.save(file)
    }
    return file
  }

  fun createPdfWithFormsAndAnnotations(file: File): File {
    initPdfBoxForJvm()
    PDDocument().use { doc ->
      val page = PDPage(PDRectangle.A4)
      doc.addPage(page)
      val acroForm = PDAcroForm(doc)
      val dr = PDResources()
      dr.put(COSName.getPDFName("Helv"), PDType1Font.HELVETICA)
      acroForm.defaultResources = dr
      acroForm.defaultAppearance = "/Helv 12 Tf 0 g"
      doc.documentCatalog.acroForm = acroForm

      val textField = PDTextField(acroForm).apply {
        partialName = "ApplicantName"
        defaultAppearance = "/Helv 12 Tf 0 g"
      }
      val widget = textField.widgets.first()
      widget.rectangle = PDRectangle(50f, 700f, 200f, 24f)
      widget.page = page
      page.annotations.add(widget)
      acroForm.fields.add(textField)
      textField.value = "Alice Smith"

      val highlight = PDAnnotationTextMarkup(PDAnnotationTextMarkup.SUB_TYPE_HIGHLIGHT).apply {
        rectangle = PDRectangle(50f, 650f, 150f, 20f)
        contents = "Review note"
      }
      page.annotations.add(highlight)
      doc.save(file)
    }
    return file
  }

  fun createPkcs12TestKeystore(file: File, password: String): File {
    initPdfBoxForJvm()
    val kpg = KeyPairGenerator.getInstance("RSA", BouncyCastleProvider.PROVIDER_NAME)
    kpg.initialize(2048)
    val kp = kpg.generateKeyPair()
    val now = System.currentTimeMillis()
    val dn = X500Name("CN=PDF Tools Test Signer, O=PDFTools, C=US")
    val builder =
      JcaX509v3CertificateBuilder(
        dn,
        BigInteger.valueOf(now),
        Date(now - 60_000L),
        Date(now + 365L * 86400_000L),
        dn,
        kp.public,
      )
    val signer =
      JcaContentSignerBuilder("SHA256withRSA")
        .setProvider(BouncyCastleProvider.PROVIDER_NAME)
        .build(kp.private)
    val cert =
      JcaX509CertificateConverter()
        .setProvider(BouncyCastleProvider.PROVIDER_NAME)
        .getCertificate(builder.build(signer))

    val ks = KeyStore.getInstance("PKCS12", BouncyCastleProvider.PROVIDER_NAME)
    ks.load(null, null)
    ks.setKeyEntry("test_signer", kp.private, password.toCharArray(), arrayOf(cert))
    FileOutputStream(file).use { ks.store(it, password.toCharArray()) }
    return file
  }

  fun readPageCount(file: File, password: String? = null): Int =
    (if (password != null) PDDocument.load(file, password) else PDDocument.load(file)).use { it.numberOfPages }

  fun readAllText(file: File, password: String? = null): String =
    (if (password != null) PDDocument.load(file, password) else PDDocument.load(file)).use { doc ->
      PDFTextStripper().getText(doc)
    }
}
