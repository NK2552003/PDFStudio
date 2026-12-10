package com.pdftools.core.pdf.usecase

import android.content.Context
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.encryption.AccessPermission
import com.tom_roush.pdfbox.pdmodel.encryption.StandardProtectionPolicy
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureInterface
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.SignatureOptions
import com.tom_roush.pdfbox.util.Matrix
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaCertStore
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.CMSSignedDataGenerator
import org.bouncycastle.cms.jcajce.JcaSignerInfoGeneratorBuilder
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.operator.jcajce.JcaContentSignerBuilder
import org.bouncycastle.operator.jcajce.JcaDigestCalculatorProviderBuilder
import java.io.File
import java.io.FileOutputStream
import java.io.InputStream
import java.security.KeyStore
import java.security.PrivateKey
import java.security.Security
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.cos
import kotlin.math.sin

// ---------------------------------------------------------------------------
// 1. Protect PDF (AES-256 Encryption + Granular Permissions)
// ---------------------------------------------------------------------------

data class PdfPermissionsSpec(
  val allowPrint: Boolean = true,
  val allowCopy: Boolean = false,
  val allowEdit: Boolean = false,
  val allowAnnotate: Boolean = false,
  val allowFillForms: Boolean = true,
)

data class ProtectPdfRequest(
  val inputFile: File,
  val existingPassword: String? = null,
  val userPassword: String,
  val ownerPassword: String,
  val permissions: PdfPermissionsSpec = PdfPermissionsSpec(),
  val outputFile: File,
)

class ProtectPdfUseCase @Inject constructor() {
  suspend fun execute(
    request: ProtectPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      require(request.userPassword.isNotEmpty() || request.ownerPassword.isNotEmpty()) {
        "Provide at least a user or owner password."
      }
      request.outputFile.parentFile?.mkdirs()
      ensureBouncyCastleProvider()

      onProgress(0.2f, "Loading PDF...")
      PdfBoxLoader.load(request.inputFile, request.existingPassword).use { doc ->
        if (isCancelled()) throw CancellationException("Protect cancelled")
        val ap =
          AccessPermission().apply {
            setCanPrint(request.permissions.allowPrint)
            setCanPrintDegraded(request.permissions.allowPrint)
            setCanExtractContent(request.permissions.allowCopy)
            setCanExtractForAccessibility(request.permissions.allowCopy)
            setCanModify(request.permissions.allowEdit)
            setCanAssembleDocument(request.permissions.allowEdit)
            setCanModifyAnnotations(request.permissions.allowAnnotate)
            setCanFillInForm(request.permissions.allowFillForms)
          }

        val effectiveOwner = request.ownerPassword.ifEmpty { request.userPassword }
        val policy =
          StandardProtectionPolicy(effectiveOwner, request.userPassword, ap).apply {
            encryptionKeyLength = 256
            isPreferAES = true
          }

        onProgress(0.6f, "Encrypting with AES-256...")
        doc.protect(policy)
        doc.save(request.outputFile)
      }

      onProgress(1f, "PDF protected with AES-256")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 2. Unlock PDF (Decrypt & save unprotected copy)
// ---------------------------------------------------------------------------

data class UnlockPdfRequest(
  val inputFile: File,
  val password: String,
  val outputFile: File,
)

class UnlockPdfUseCase @Inject constructor() {
  suspend fun execute(
    request: UnlockPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()
      ensureBouncyCastleProvider()
      onProgress(0.3f, "Verifying password and decrypting...")

      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        if (isCancelled()) throw CancellationException("Unlock cancelled")
        doc.isAllSecurityToBeRemoved = true
        onProgress(0.75f, "Writing unlocked PDF...")
        doc.save(request.outputFile)
      }

      onProgress(1f, "PDF unlocked")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 3a. Sign PDF — Visual Signature (Place, resize, rotate across pages)
// ---------------------------------------------------------------------------

/** Normalized [0..1] placement of a visual signature image on a PDF page. */
data class VisualSignaturePlacement(
  val pageIndex0: Int,
  val normalizedX: Float, // left edge [0..1]
  val normalizedY: Float, // top edge [0..1] in UI coordinates (top-down)
  val normalizedWidth: Float, // fraction of page width [0.05..0.9]
  val normalizedHeight: Float, // fraction of page height [0.03..0.5]
  val rotationDegrees: Float = 0f,
)

data class VisualSignPdfRequest(
  val inputFile: File,
  val password: String? = null,
  val signaturePngBytes: ByteArray,
  val placements: List<VisualSignaturePlacement>,
  val outputFile: File,
)

class VisualSignPdfUseCase @Inject constructor() {
  suspend fun execute(
    request: VisualSignPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      require(request.signaturePngBytes.isNotEmpty()) { "Signature image is empty." }
      require(request.placements.isNotEmpty()) { "Choose at least one page to place the signature." }
      request.outputFile.parentFile?.mkdirs()

      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        val img = PDImageXObject.createFromByteArray(doc, request.signaturePngBytes, "visual_sig.png")
        val total = request.placements.size

        request.placements.forEachIndexed { idx, place ->
          if (isCancelled()) throw CancellationException("Visual signing cancelled")
          if (place.pageIndex0 !in 0 until doc.numberOfPages) return@forEachIndexed
          val page = doc.getPage(place.pageIndex0)
          val box = page.cropBox ?: page.mediaBox
          val drawW = (place.normalizedWidth * box.width).coerceAtLeast(16f)
          val drawH = (place.normalizedHeight * box.height).coerceAtLeast(12f)
          val x = box.lowerLeftX + place.normalizedX * box.width
          // Convert top-down UI Y into PDF bottom-up Y
          val y = box.lowerLeftY + box.height - (place.normalizedY * box.height) - drawH

          PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            if (place.rotationDegrees % 360f != 0f) {
              val cx = x + drawW / 2f
              val cy = y + drawH / 2f
              val rad = Math.toRadians(-place.rotationDegrees.toDouble())
              val c = cos(rad).toFloat()
              val s = sin(rad).toFloat()
              cs.transform(Matrix(1f, 0f, 0f, 1f, cx, cy))
              cs.transform(Matrix(c, s, -s, c, 0f, 0f))
              cs.transform(Matrix(1f, 0f, 0f, 1f, -cx, -cy))
            }
            cs.drawImage(img, x, y, drawW, drawH)
            cs.restoreGraphicsState()
          }
          onProgress((idx + 1).toFloat() / total * 0.9f, "Applying signature (${idx + 1}/$total)...")
        }
        doc.save(request.outputFile)
      }

      onProgress(1f, "Signature applied")
      request.outputFile
    }
}

/** Persists user-created visual signatures in app-private storage for instant reuse. */
@Singleton
class SavedSignatureStore @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val dir: File
    get() = File(context.filesDir, "saved_signatures").apply { mkdirs() }

  fun listSavedSignatures(): List<File> =
    dir.listFiles { f -> f.isFile && f.extension.equals("png", ignoreCase = true) }
      ?.sortedByDescending { it.lastModified() }
      ?: emptyList()

  fun saveSignature(pngBytes: ByteArray, label: String = "sig"): File {
    val clean = label.replace(Regex("[^a-zA-Z0-9_-]"), "_").ifBlank { "sig" }
    val file = File(dir, "${clean}_${System.currentTimeMillis()}.png")
    file.writeBytes(pngBytes)
    return file
  }

  fun deleteSignature(file: File): Boolean = file.delete()
}

// ---------------------------------------------------------------------------
// 3b. Sign PDF — Digital Signature (PKCS#12 + BouncyCastle PAdES-compatible)
// ---------------------------------------------------------------------------

data class DigitalSignPdfRequest(
  val inputFile: File,
  val pdfPassword: String? = null,
  val pkcs12File: File,
  val pkcs12Password: String,
  val reason: String = "Document approved",
  val location: String = "",
  val contactInfo: String = "",
  val visible: Boolean = true,
  val visiblePageIndex0: Int = 0,
  val normalizedX: Float = 0.55f,
  val normalizedY: Float = 0.80f,
  val normalizedWidth: Float = 0.38f,
  val normalizedHeight: Float = 0.12f,
  val outputFile: File,
)

data class SignatureVerificationSummary(
  val signerName: String,
  val reason: String,
  val location: String,
  val signDateMillis: Long?,
  val cryptographicValid: Boolean,
  val subFilter: String,
)

class DigitalSignPdfUseCase @Inject constructor() {

  suspend fun execute(
    request: DigitalSignPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      ensureBouncyCastleProvider()
      request.outputFile.parentFile?.mkdirs()

      onProgress(0.15f, "Loading PKCS#12 certificate...")
      val keyStore = KeyStore.getInstance("PKCS12", BouncyCastleProvider.PROVIDER_NAME)
      val pwdChars = request.pkcs12Password.toCharArray()
      request.pkcs12File.inputStream().use { keyStore.load(it, pwdChars) }

      val alias =
        keyStore.aliases().asSequence().firstOrNull { keyStore.isKeyEntry(it) }
          ?: throw IllegalArgumentException("No private key entry found in PKCS#12 file.")
      val privateKey = keyStore.getKey(alias, pwdChars) as PrivateKey
      val certChain =
        keyStore.getCertificateChain(alias)?.mapNotNull { it as? X509Certificate }
          ?: listOfNotNull(keyStore.getCertificate(alias) as? X509Certificate)
      if (certChain.isEmpty()) {
        throw IllegalArgumentException("No X.509 certificate found in PKCS#12 keystore.")
      }
      val signerCert = certChain.first()
      val signerLabel = signerCert.subjectX500Principal.name

      if (isCancelled()) throw CancellationException("Digital signing cancelled")
      onProgress(0.45f, "Preparing PAdES signature...")

      val signCalendar = Calendar.getInstance()
      val workingSource =
        if (request.visible) {
          // Stamp visible signature box before incremental cryptographic signature
          val stamped = File.createTempFile("pre_digsig_", ".pdf", request.outputFile.parentFile)
          PdfBoxLoader.load(request.inputFile, request.pdfPassword).use { doc ->
            val pageIdx = request.visiblePageIndex0.coerceIn(0, (doc.numberOfPages - 1).coerceAtLeast(0))
            val page = doc.getPage(pageIdx)
            val box = page.cropBox ?: page.mediaBox
            val drawW = (request.normalizedWidth * box.width).coerceAtLeast(120f)
            val drawH = (request.normalizedHeight * box.height).coerceAtLeast(48f)
            val x = box.lowerLeftX + request.normalizedX * box.width
            val y = box.lowerLeftY + box.height - (request.normalizedY * box.height) - drawH
            drawVisibleDigitalStamp(doc, page, x, y, drawW, drawH, signerLabel, request.reason, request.location, signCalendar)
            doc.save(stamped)
          }
          stamped
        } else {
          request.inputFile
        }

      try {
        PdfBoxLoader.load(workingSource, if (request.visible) null else request.pdfPassword).use { doc ->
          if (isCancelled()) throw CancellationException("Digital signing cancelled")

          val signature =
            PDSignature().apply {
              setFilter(PDSignature.FILTER_ADOBE_PPKLITE)
              setSubFilter(COSName.getPDFName("ETSI.CAdES.detached"))
              name = signerLabel
              reason = request.reason
              location = request.location
              contactInfo = request.contactInfo
              signDate = signCalendar
            }

          val sigInterface =
            SignatureInterface { content: InputStream ->
              signCmsDetached(content.readBytes(), privateKey, certChain)
            }

          val sigOptions = SignatureOptions().apply {
            preferredSignatureSize = SignatureOptions.DEFAULT_SIGNATURE_SIZE * 2
          }

          onProgress(0.75f, "Computing cryptographic CMS signature...")
          doc.addSignature(signature, sigInterface, sigOptions)
          FileOutputStream(request.outputFile).use { fos ->
            doc.saveIncremental(fos)
          }
          sigOptions.close()
        }
      } finally {
        if (workingSource != request.inputFile) {
          workingSource.delete()
        }
      }

      onProgress(1f, "Digitally signed (PAdES)")
      request.outputFile
    }

  /**
   * Verifies every embedded CMS/PKCS#7 digital signature in [file] against its signed byte range.
   */
  suspend fun verifySignatures(file: File, password: String? = null): List<SignatureVerificationSummary> =
    withContext(Dispatchers.IO) {
      ensureBouncyCastleProvider()
      val results = mutableListOf<SignatureVerificationSummary>()
      val fileBytes = file.readBytes()

      PdfBoxLoader.load(file, password).use { doc ->
        for (sig in doc.signatureDictionaries) {
          val signedContent = sig.getSignedContent(fileBytes)
          val signatureBytes = sig.getContents(fileBytes)
          val valid =
            runCatching {
              val cms = CMSSignedData(CMSProcessableByteArray(signedContent), signatureBytes)
              val certStore = cms.certificates
              val signers = cms.signerInfos.signers
              signers.isNotEmpty() &&
                signers.all { signerInfo ->
                  @Suppress("UNCHECKED_CAST")
                  val matches =
                    certStore.getMatches(
                      signerInfo.sid as org.bouncycastle.util.Selector<X509CertificateHolder>
                    )
                  val holder = matches.firstOrNull() ?: return@all false
                  val verifier =
                    JcaSimpleSignerInfoVerifierBuilder()
                      .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                      .build(holder)
                  signerInfo.verify(verifier)
                }
            }.getOrDefault(false)

          results.add(
            SignatureVerificationSummary(
              signerName = sig.name ?: "Unknown signer",
              reason = sig.reason.orEmpty(),
              location = sig.location.orEmpty(),
              signDateMillis = sig.signDate?.timeInMillis,
              cryptographicValid = valid,
              subFilter = sig.subFilter.orEmpty(),
            )
          )
        }
      }
      results
    }

  private fun signCmsDetached(
    contentBytes: ByteArray,
    privateKey: PrivateKey,
    certChain: List<X509Certificate>,
  ): ByteArray {
    val algorithm =
      when (privateKey.algorithm.uppercase(Locale.US)) {
        "EC", "ECDSA" -> "SHA256withECDSA"
        else -> "SHA256withRSA"
      }
    val gen = CMSSignedDataGenerator()
    val signer =
      JcaContentSignerBuilder(algorithm)
        .setProvider(BouncyCastleProvider.PROVIDER_NAME)
        .build(privateKey)
    gen.addSignerInfoGenerator(
      JcaSignerInfoGeneratorBuilder(
        JcaDigestCalculatorProviderBuilder()
          .setProvider(BouncyCastleProvider.PROVIDER_NAME)
          .build()
      ).build(signer, certChain.first())
    )
    gen.addCertificates(JcaCertStore(certChain))
    val signedData = gen.generate(CMSProcessableByteArray(contentBytes), false)
    return signedData.encoded
  }

  private fun drawVisibleDigitalStamp(
    doc: PDDocument,
    page: com.tom_roush.pdfbox.pdmodel.PDPage,
    x: Float,
    y: Float,
    w: Float,
    h: Float,
    signer: String,
    reason: String,
    location: String,
    date: Calendar,
  ) {
    val dateFmt = SimpleDateFormat("yyyy-MM-dd HH:mm z", Locale.US).format(date.time)
    val safeSigner = sanitizeAscii(signer).take(46)
    val safeReason = sanitizeAscii(reason).take(46)
    val safeLoc = sanitizeAscii(location).take(46)

    PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
      cs.saveGraphicsState()
      cs.setNonStrokingColor(0.95f, 0.97f, 1.0f)
      cs.addRect(x, y, w, h)
      cs.fill()
      cs.setStrokingColor(0.16f, 0.36f, 0.72f)
      cs.setLineWidth(1.2f)
      cs.addRect(x, y, w, h)
      cs.stroke()

      val pad = 6f
      var cursorY = y + h - 13f
      cs.setNonStrokingColor(0.10f, 0.24f, 0.55f)
      cs.beginText()
      cs.setFont(PDType1Font.HELVETICA_BOLD, 8.5f)
      cs.newLineAtOffset(x + pad, cursorY)
      cs.showText("Digitally signed by:")
      cs.endText()

      cursorY -= 11f
      cs.setNonStrokingColor(0.1f, 0.1f, 0.1f)
      cs.beginText()
      cs.setFont(PDType1Font.HELVETICA, 7.5f)
      cs.newLineAtOffset(x + pad, cursorY)
      cs.showText(safeSigner)
      cs.endText()

      if (safeReason.isNotBlank() && cursorY - 10f > y + 4f) {
        cursorY -= 10f
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 7f)
        cs.newLineAtOffset(x + pad, cursorY)
        cs.showText("Reason: $safeReason")
        cs.endText()
      }
      if (safeLoc.isNotBlank() && cursorY - 10f > y + 4f) {
        cursorY -= 10f
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA, 7f)
        cs.newLineAtOffset(x + pad, cursorY)
        cs.showText("Location: $safeLoc")
        cs.endText()
      }
      if (cursorY - 10f > y + 2f) {
        cursorY -= 10f
        cs.beginText()
        cs.setFont(PDType1Font.HELVETICA_OBLIQUE, 6.8f)
        cs.newLineAtOffset(x + pad, cursorY)
        cs.showText("Date: $dateFmt")
        cs.endText()
      }
      cs.restoreGraphicsState()
    }
  }

  private fun sanitizeAscii(input: String): String =
    input.map { ch -> if (ch.code in 32..126) ch else ' ' }.joinToString("")
}

internal fun ensureBouncyCastleProvider() {
  if (Security.getProvider(BouncyCastleProvider.PROVIDER_NAME) == null) {
    Security.addProvider(BouncyCastleProvider())
  }
}
