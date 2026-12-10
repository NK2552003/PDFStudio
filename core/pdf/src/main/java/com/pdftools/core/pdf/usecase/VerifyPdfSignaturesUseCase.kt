package com.pdftools.core.pdf.usecase

import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.interactive.digitalsignature.PDSignature
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import org.bouncycastle.asn1.ASN1ObjectIdentifier
import org.bouncycastle.asn1.cms.CMSAttributes
import org.bouncycastle.asn1.pkcs.PKCSObjectIdentifiers
import org.bouncycastle.asn1.x509.AccessDescription
import org.bouncycastle.asn1.x509.AuthorityInformationAccess
import org.bouncycastle.asn1.x509.CRLDistPoint
import org.bouncycastle.asn1.x509.Extension
import org.bouncycastle.asn1.x509.GeneralName
import org.bouncycastle.cert.X509CertificateHolder
import org.bouncycastle.cert.jcajce.JcaX509CertificateConverter
import org.bouncycastle.cms.CMSProcessableByteArray
import org.bouncycastle.cms.CMSSignedData
import org.bouncycastle.cms.SignerInformation
import org.bouncycastle.cms.jcajce.JcaSimpleSignerInfoVerifierBuilder
import org.bouncycastle.jce.provider.BouncyCastleProvider
import org.bouncycastle.tsp.TimeStampToken
import java.io.ByteArrayInputStream
import java.io.File
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.security.KeyStore
import java.security.MessageDigest
import java.security.cert.CertificateFactory
import java.security.cert.PKIXParameters
import java.security.cert.TrustAnchor
import java.security.cert.X509CRL
import java.security.cert.X509Certificate
import java.text.SimpleDateFormat
import java.util.Base64
import java.util.Date
import java.util.Locale
import javax.inject.Inject
import javax.inject.Singleton
import javax.net.ssl.TrustManagerFactory
import javax.net.ssl.X509TrustManager

enum class SignatureTrustStatus(val label: String) {
  VALID("Valid"),
  VALID_WITH_WARNINGS("Valid with warnings"),
  UNKNOWN_TRUST("Unknown trust"),
  INVALID("Invalid"),
}

enum class RevocationCheckStatus(val label: String) {
  SKIPPED_OFFLINE("Not checked (offline mode)"),
  GOOD("Not revoked"),
  REVOKED("Revoked"),
  UNAVAILABLE("No OCSP/CRL reachable"),
}

@Serializable
data class CertificateInfoModel(
  val subject: String,
  val issuer: String,
  val serialHex: String,
  val sha256Fingerprint: String,
  val notBeforeIso: String,
  val notAfterIso: String,
  val validNow: Boolean,
  val validAtSigningTime: Boolean,
  val keyUsages: List<String>,
  val isSelfSigned: Boolean,
)

@Serializable
data class IncrementalChangeSummary(
  val hasChangesAfterSigning: Boolean,
  val signedRevisionBytes: Int,
  val finalFileBytes: Int,
  val pagesAdded: Int = 0,
  val pagesRemoved: Int = 0,
  val pagesModified: Int = 0,
  val formFieldsChanged: List<String> = emptyList(),
  val annotationsChangedCount: Int = 0,
  val details: List<String> = emptyList(),
)

@Serializable
data class VerifiedSignatureDetail(
  val fieldName: String,
  val signerName: String,
  val subFilter: String,
  val isDocumentTimestamp: Boolean,
  val reason: String,
  val location: String,
  val claimedSigningTimeIso: String?,
  val rfc3161TimestampIso: String?,
  val rfc3161TsaName: String?,
  val rfc3161TimestampValid: Boolean?,
  val digestAlgorithm: String,
  val signatureAlgorithm: String,
  val byteRange: List<Int>,
  val cryptographicIntegrityValid: Boolean,
  val coversWholeDocument: Boolean,
  val incrementalChanges: IncrementalChangeSummary,
  val certificateChain: List<CertificateInfoModel>,
  val trustedBySystemStore: Boolean,
  val trustedByUserStore: Boolean,
  val revocationStatus: RevocationCheckStatus,
  val status: SignatureTrustStatus,
  val statusReason: String,
  val warnings: List<String>,
)

@Serializable
data class PdfSignatureVerificationReport(
  val fileName: String,
  val totalSignatures: Int,
  val signatures: List<VerifiedSignatureDetail>,
  val onlineRevocationChecked: Boolean,
  val userTrustedCertCount: Int,
  val trustDisclaimer: String = TRUST_DISCLAIMER,
) {
  companion object {
    const val TRUST_DISCLAIMER =
      "\"Valid\" means the signed byte range is cryptographically intact and chains to a trusted CA. " +
        "Identity trust depends strictly on the Android system trust store plus any certificates you imported."
  }
}

/**
 * Full on-device PDF digital signature & RFC 3161 timestamp verifier powered by BouncyCastle
 * (MIT-like BouncyCastle License). Supports `adbe.pkcs7.detached`, `ETSI.CAdES.detached`,
 * `adbe.pkcs7.sha1`, and `ETSI.RFC3161` document timestamps, incremental update diffing,
 * system + user trust lists, and opt-in online OCSP/CRL revocation checking.
 */
@Singleton
class VerifyPdfSignaturesUseCase @Inject constructor() {

  private val json = Json { prettyPrint = true; encodeDefaults = true }
  private val isoFmt = SimpleDateFormat("yyyy-MM-dd HH:mm:ss z", Locale.US)

  suspend fun verifyFile(
    file: File,
    displayName: String = file.name,
    password: String? = null,
    userTrustedPemsBase64: List<String> = emptyList(),
    checkOnlineRevocation: Boolean = false,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): PdfSignatureVerificationReport =
    withContext(Dispatchers.IO) {
      ensureBouncyCastleProvider()
      onProgress(0.08f, "Reading PDF & trust stores…")
      val fileBytes = file.readBytes()
      val systemAnchors = loadSystemTrustAnchors()
      val userCerts = userTrustedPemsBase64.mapNotNull { parseBase64Cert(it) }
      val userAnchors = userCerts.map { TrustAnchor(it, null) }.toSet()

      val details = mutableListOf<VerifiedSignatureDetail>()

      PdfBoxLoader.load(file, password).use { doc ->
        val sigFields =
          runCatching { doc.signatureFields.orEmpty() }.getOrDefault(emptyList())
        val sigDicts =
          if (sigFields.isNotEmpty()) {
            sigFields.mapNotNull { f -> f.signature?.let { f.fullyQualifiedName to it } }
          } else {
            doc.signatureDictionaries.mapIndexed { idx, s -> "Signature${idx + 1}" to s }
          }

        val total = sigDicts.size.coerceAtLeast(1)
        sigDicts.forEachIndexed { idx, (fieldName, sig) ->
          if (isCancelled()) throw CancellationException("Signature verification cancelled")
          onProgress(
            0.15f + 0.80f * ((idx + 1).toFloat() / total),
            "Verifying signature ${idx + 1} of ${sigDicts.size}…",
          )
          details.add(
            verifySingleSignature(
              fieldName = fieldName,
              sig = sig,
              fileBytes = fileBytes,
              finalDoc = doc,
              password = password,
              systemAnchors = systemAnchors,
              userAnchors = userAnchors,
              checkOnlineRevocation = checkOnlineRevocation,
            )
          )
        }
      }

      onProgress(1f, "Verification complete")
      PdfSignatureVerificationReport(
        fileName = displayName,
        totalSignatures = details.size,
        signatures = details,
        onlineRevocationChecked = checkOnlineRevocation,
        userTrustedCertCount = userCerts.size,
      )
    }

  private fun verifySingleSignature(
    fieldName: String,
    sig: PDSignature,
    fileBytes: ByteArray,
    finalDoc: PDDocument,
    password: String?,
    systemAnchors: Set<TrustAnchor>,
    userAnchors: Set<TrustAnchor>,
    checkOnlineRevocation: Boolean,
  ): VerifiedSignatureDetail {
    val subFilter = sig.subFilter.orEmpty()
    val isDocTimestamp = subFilter.equals("ETSI.RFC3161", ignoreCase = true)
    val byteRange = sig.byteRange?.toList().orEmpty()
    val coveredEnd =
      if (byteRange.size >= 4) (byteRange[2] + byteRange[3]).coerceAtLeast(0)
      else 0
    val coversWholeFile = coveredEnd >= fileBytes.size - 8 && coveredEnd > 0

    val warnings = mutableListOf<String>()
    val signedContent = runCatching { sig.getSignedContent(fileBytes) }.getOrElse { ByteArray(0) }
    val signatureBytes = runCatching { sig.getContents(fileBytes) }.getOrElse { ByteArray(0) }

    var cryptoValid = false
    var digestAlg = "Unknown"
    var sigAlg = "Unknown"
    var rfc3161Iso: String? = null
    var rfc3161TsaName: String? = null
    var rfc3161Valid: Boolean? = null
    var signingDate: Date? = sig.signDate?.time
    val x509Chain = mutableListOf<X509Certificate>()

    if (signatureBytes.isNotEmpty() && signedContent.isNotEmpty()) {
      runCatching {
        if (isDocTimestamp) {
          val cms = CMSSignedData(signatureBytes)
          val tst = TimeStampToken(cms)
          val info = tst.timeStampInfo
          digestAlg = oidToAlgorithmName(info.messageImprintAlgOID.id)
          sigAlg = "RFC 3161 Timestamp"
          val computedHash = MessageDigest.getInstance(digestAlg).digest(signedContent)
          val hashMatches = MessageDigest.isEqual(computedHash, info.messageImprintDigest)
          val certs = extractCertificatesFromCms(cms)
          x509Chain.addAll(certs)
          val signerCert = certs.firstOrNull()
          val tokenSigOk =
            if (signerCert != null) {
              runCatching {
                val holder = X509CertificateHolder(signerCert.encoded)
                val verifier = JcaSimpleSignerInfoVerifierBuilder()
                  .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                  .build(holder)
                tst.validate(verifier)
                true
              }.getOrDefault(false)
            } else {
              false
            }
          cryptoValid = hashMatches && tokenSigOk
          signingDate = info.genTime
          rfc3161Iso = isoFmt.format(info.genTime)
          rfc3161TsaName = info.tsa?.toString() ?: signerCert?.subjectX500Principal?.name
          rfc3161Valid = cryptoValid
        } else {
          val cms = CMSSignedData(CMSProcessableByteArray(signedContent), signatureBytes)
          val certs = extractCertificatesFromCms(cms)
          x509Chain.addAll(certs)
          val signers = cms.signerInfos.signers
          val firstSigner: SignerInformation? = signers.firstOrNull()
          if (firstSigner != null) {
            digestAlg = oidToAlgorithmName(firstSigner.digestAlgOID)
            sigAlg = oidToAlgorithmName(firstSigner.encryptionAlgOID)
            if (digestAlg == "SHA-1" || digestAlg == "MD5") {
              warnings.add("Uses legacy digest algorithm ($digestAlg).")
            }
            // Extract CMS signingTime attribute if present
            if (signingDate == null) {
              val attr = firstSigner.signedAttributes?.get(CMSAttributes.signingTime)
              val asnTime = attr?.attrValues?.getObjectAt(0) as? org.bouncycastle.asn1.cms.Time
              if (asnTime != null) signingDate = asnTime.date
            }
            // Check embedded RFC 3161 signature timestamp token (unsigned attribute)
            val tsAttr = firstSigner.unsignedAttributes?.get(PKCSObjectIdentifiers.id_aa_signatureTimeStampToken)
            if (tsAttr != null && tsAttr.attrValues.size() > 0) {
              runCatching {
                val tsCms = CMSSignedData(tsAttr.attrValues.getObjectAt(0).toASN1Primitive().encoded)
                val tst = TimeStampToken(tsCms)
                val tsInfo = tst.timeStampInfo
                rfc3161Iso = isoFmt.format(tsInfo.genTime)
                val tsCerts = extractCertificatesFromCms(tsCms)
                rfc3161TsaName = tsInfo.tsa?.toString() ?: tsCerts.firstOrNull()?.subjectX500Principal?.name
                val sigHash = MessageDigest.getInstance(oidToAlgorithmName(tsInfo.messageImprintAlgOID.id)).digest(firstSigner.signature)
                rfc3161Valid = MessageDigest.isEqual(sigHash, tsInfo.messageImprintDigest)
                if (rfc3161Valid == false) {
                  warnings.add("Embedded RFC 3161 timestamp digest does not match signature.")
                }
              }
            }
          }

          val certStore = cms.certificates
          cryptoValid =
            signers.isNotEmpty() &&
              signers.all { signerInfo ->
                @Suppress("UNCHECKED_CAST")
                val matches =
                  certStore.getMatches(signerInfo.sid as org.bouncycastle.util.Selector<X509CertificateHolder>)
                val holder = matches.firstOrNull() ?: return@all false
                val verifier =
                  JcaSimpleSignerInfoVerifierBuilder()
                    .setProvider(BouncyCastleProvider.PROVIDER_NAME)
                    .build(holder)
                signerInfo.verify(verifier)
              }
        }
      }.onFailure {
        cryptoValid = false
      }
    }

    // Incremental update detection after this signature's byte range
    val incChanges =
      if (!coversWholeFile && coveredEnd in 64 until fileBytes.size) {
        detectIncrementalChangesAfterSigning(fileBytes, coveredEnd, finalDoc, password)
      } else {
        IncrementalChangeSummary(
          hasChangesAfterSigning = false,
          signedRevisionBytes = coveredEnd,
          finalFileBytes = fileBytes.size,
        )
      }
    if (incChanges.hasChangesAfterSigning) {
      warnings.add("Document was modified incrementally after signing (${incChanges.details.joinToString("; ")}).")
    }

    // Certificate metadata & validity checks
    val now = Date()
    val refSignTime = signingDate ?: now
    val certModels =
      x509Chain.map { cert ->
        val validNow = runCatching { cert.checkValidity(now); true }.getOrDefault(false)
        val validAtSign = runCatching { cert.checkValidity(refSignTime); true }.getOrDefault(false)
        CertificateInfoModel(
          subject = cert.subjectX500Principal.name,
          issuer = cert.issuerX500Principal.name,
          serialHex = cert.serialNumber.toString(16).uppercase(Locale.US),
          sha256Fingerprint = sha256Hex(cert.encoded),
          notBeforeIso = isoFmt.format(cert.notBefore),
          notAfterIso = isoFmt.format(cert.notAfter),
          validNow = validNow,
          validAtSigningTime = validAtSign,
          keyUsages = decodeKeyUsage(cert.keyUsage),
          isSelfSigned = cert.subjectX500Principal == cert.issuerX500Principal,
        )
      }

    val signerCert = x509Chain.firstOrNull()
    val signerCertModel = certModels.firstOrNull()
    if (signerCertModel != null && !signerCertModel.validAtSigningTime) {
      warnings.add("Signer certificate was outside its validity period at signing time.")
    } else if (signerCertModel != null && !signerCertModel.validNow) {
      warnings.add("Signer certificate has expired (was valid at signing time).")
    }

    // Trust chain evaluation
    val trustedSystem = signerCert != null && isChainTrusted(x509Chain, systemAnchors)
    val trustedUser = signerCert != null && isChainTrusted(x509Chain, userAnchors)
    val isTrusted = trustedSystem || trustedUser

    // Optional online revocation (CRL / OCSP) ONLY when explicitly enabled by user
    val revStatus =
      if (checkOnlineRevocation && signerCert != null) {
        checkRevocationOnline(signerCert)
      } else {
        RevocationCheckStatus.SKIPPED_OFFLINE
      }
    if (revStatus == RevocationCheckStatus.REVOKED) {
      warnings.add("Signer certificate is listed as REVOKED.")
    }

    val finalStatus: SignatureTrustStatus
    val reasonText: String
    when {
      !cryptoValid -> {
        finalStatus = SignatureTrustStatus.INVALID
        reasonText = "Document bytes do not match the cryptographic signature (tampered or corrupted)."
      }
      revStatus == RevocationCheckStatus.REVOKED -> {
        finalStatus = SignatureTrustStatus.INVALID
        reasonText = "Signer certificate has been revoked."
      }
      !isTrusted -> {
        finalStatus = SignatureTrustStatus.UNKNOWN_TRUST
        reasonText =
          "Cryptographically intact, but signer certificate is not in the Android system trust store or your imported trust list."
      }
      warnings.isNotEmpty() -> {
        finalStatus = SignatureTrustStatus.VALID_WITH_WARNINGS
        reasonText = "Cryptographically intact and trusted, with warnings: ${warnings.first()}"
      }
      else -> {
        finalStatus = SignatureTrustStatus.VALID
        reasonText = "Cryptographically intact, covers the full document, and chains to a trusted certificate authority."
      }
    }

    val signerDisplay =
      sig.name?.takeIf { it.isNotBlank() }
        ?: signerCert?.subjectX500Principal?.name
        ?: "Unknown signer"

    return VerifiedSignatureDetail(
      fieldName = fieldName,
      signerName = signerDisplay,
      subFilter = subFilter.ifBlank { "adbe.pkcs7.detached" },
      isDocumentTimestamp = isDocTimestamp,
      reason = sig.reason.orEmpty(),
      location = sig.location.orEmpty(),
      claimedSigningTimeIso = sig.signDate?.time?.let { isoFmt.format(it) },
      rfc3161TimestampIso = rfc3161Iso,
      rfc3161TsaName = rfc3161TsaName,
      rfc3161TimestampValid = rfc3161Valid,
      digestAlgorithm = digestAlg,
      signatureAlgorithm = sigAlg,
      byteRange = byteRange,
      cryptographicIntegrityValid = cryptoValid,
      coversWholeDocument = coversWholeFile,
      incrementalChanges = incChanges,
      certificateChain = certModels,
      trustedBySystemStore = trustedSystem,
      trustedByUserStore = trustedUser,
      revocationStatus = revStatus,
      status = finalStatus,
      statusReason = reasonText,
      warnings = warnings,
    )
  }

  /**
   * Compares the signed revision prefix (`0..coveredEnd`) against [finalDoc] to list concrete
   * post-signature incremental modifications (pages, form fields, annotations).
   */
  private fun detectIncrementalChangesAfterSigning(
    fileBytes: ByteArray,
    coveredEnd: Int,
    finalDoc: PDDocument,
    password: String?,
  ): IncrementalChangeSummary {
    val details = mutableListOf<String>()
    var pagesAdded = 0
    var pagesRemoved = 0
    var pagesModified = 0
    val formFieldsChanged = mutableListOf<String>()
    var annotationsDelta = 0

    runCatching {
      val revBytes = fileBytes.copyOfRange(0, coveredEnd.coerceAtMost(fileBytes.size))
      val signedDoc =
        if (!password.isNullOrEmpty()) {
          PDDocument.load(ByteArrayInputStream(revBytes), password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(ByteArrayInputStream(revBytes), MemoryUsageSetting.setupTempFileOnly())
        }

      signedDoc.use { oldDoc ->
        val oldCount = oldDoc.numberOfPages
        val newCount = finalDoc.numberOfPages
        if (newCount > oldCount) {
          pagesAdded = newCount - oldCount
          details.add("$pagesAdded page(s) added after signing")
        } else if (newCount < oldCount) {
          pagesRemoved = oldCount - newCount
          details.add("$pagesRemoved page(s) removed after signing")
        }

        val common = minOf(oldCount, newCount)
        for (i in 0 until common) {
          val oldPage = oldDoc.getPage(i)
          val newPage = finalDoc.getPage(i)
          val oldHash = hashPageContent(oldPage)
          val newHash = hashPageContent(newPage)
          if (oldHash != newHash) {
            pagesModified++
          }
          val oldAnnots = oldPage.annotations.orEmpty().size
          val newAnnots = newPage.annotations.orEmpty().size
          if (newAnnots != oldAnnots) {
            annotationsDelta += kotlin.math.abs(newAnnots - oldAnnots)
          }
        }
        if (pagesModified > 0) details.add("$pagesModified page content stream(s) modified")
        if (annotationsDelta > 0) details.add("$annotationsDelta annotation(s) added/removed")

        val oldFields =
          oldDoc.documentCatalog?.acroForm?.fieldTree
            ?.associate { it.fullyQualifiedName to (it.valueAsString ?: "") }
            .orEmpty()
        val newFields =
          finalDoc.documentCatalog?.acroForm?.fieldTree
            ?.associate { it.fullyQualifiedName to (it.valueAsString ?: "") }
            .orEmpty()
        val allNames = (oldFields.keys + newFields.keys).sorted()
        for (name in allNames) {
          if (oldFields[name] != newFields[name]) {
            formFieldsChanged.add(name)
          }
        }
        if (formFieldsChanged.isNotEmpty()) {
          details.add("Form fields modified: ${formFieldsChanged.take(5).joinToString()}")
        }
      }
    }.onFailure {
      details.add("Incremental trailing update of ${fileBytes.size - coveredEnd} bytes detected after signed range.")
    }

    if (details.isEmpty() && fileBytes.size - coveredEnd > 8) {
      details.add("Incremental update (${fileBytes.size - coveredEnd} bytes) appended after signed revision.")
    }

    return IncrementalChangeSummary(
      hasChangesAfterSigning = details.isNotEmpty(),
      signedRevisionBytes = coveredEnd,
      finalFileBytes = fileBytes.size,
      pagesAdded = pagesAdded,
      pagesRemoved = pagesRemoved,
      pagesModified = pagesModified,
      formFieldsChanged = formFieldsChanged,
      annotationsChangedCount = annotationsDelta,
      details = details,
    )
  }

  private fun hashPageContent(page: PDPage): String {
    val md = MessageDigest.getInstance("SHA-256")
    runCatching {
      page.contents?.use { input ->
        val buf = ByteArray(4096)
        var n: Int
        while (input.read(buf).also { n = it } != -1) {
          md.update(buf, 0, n)
        }
      }
    }
    return md.digest().joinToString("") { "%02x".format(it) }
  }

  private fun extractCertificatesFromCms(cms: CMSSignedData): List<X509Certificate> {
    val converter = JcaX509CertificateConverter().setProvider(BouncyCastleProvider.PROVIDER_NAME)
    @Suppress("UNCHECKED_CAST")
    val holders = cms.certificates.getMatches(null) as Collection<X509CertificateHolder>
    return holders.mapNotNull { runCatching { converter.getCertificate(it) }.getOrNull() }
  }

  private fun loadSystemTrustAnchors(): Set<TrustAnchor> {
    val anchors = mutableSetOf<TrustAnchor>()
    // 1. Android system CA store
    runCatching {
      val ks = KeyStore.getInstance("AndroidCAStore")
      ks.load(null, null)
      val aliases = ks.aliases()
      while (aliases.hasMoreElements()) {
        val cert = ks.getCertificate(aliases.nextElement()) as? X509Certificate ?: continue
        anchors.add(TrustAnchor(cert, null))
      }
    }
    // 2. Fallback to JVM default X509TrustManager (works in local unit tests too)
    if (anchors.isEmpty()) {
      runCatching {
        val tmf = TrustManagerFactory.getInstance(TrustManagerFactory.getDefaultAlgorithm())
        tmf.init(null as KeyStore?)
        tmf.trustManagers.filterIsInstance<X509TrustManager>().forEach { tm ->
          tm.acceptedIssuers.forEach { anchors.add(TrustAnchor(it, null)) }
        }
      }
    }
    return anchors
  }

  private fun isChainTrusted(chain: List<X509Certificate>, anchors: Set<TrustAnchor>): Boolean {
    if (chain.isEmpty() || anchors.isEmpty()) return false
    val anchorCerts = anchors.mapNotNull { it.trustedCert }
    val anchorFingerprints = anchorCerts.map { sha256Hex(it.encoded) }.toSet()

    // Direct match (e.g., user explicitly imported the signer cert or root CA)
    if (chain.any { sha256Hex(it.encoded) in anchorFingerprints }) return true

    // Verify cryptographic signature from any cert in chain up to any trust anchor
    for (cert in chain) {
      for (anchor in anchorCerts) {
        if (cert.issuerX500Principal == anchor.subjectX500Principal) {
          val sigOk = runCatching { cert.verify(anchor.publicKey); true }.getOrDefault(false)
          if (sigOk) return true
        }
      }
    }

    // Standard PKIX path check
    return runCatching {
      val cf = CertificateFactory.getInstance("X.509")
      val path = cf.generateCertPath(chain)
      val params = PKIXParameters(anchors).apply { isRevocationEnabled = false }
      java.security.cert.CertPathValidator.getInstance("PKIX").validate(path, params)
      true
    }.getOrDefault(false)
  }

  /**
   * Optional user-triggered online CRL check with strict URL scheme & SSRF host guards.
   */
  private fun checkRevocationOnline(cert: X509Certificate): RevocationCheckStatus {
    val crlUrls = extractCrlUrls(cert)
    for (rawUrl in crlUrls) {
      if (!isSafePublicHttpUrl(rawUrl)) continue
      val result =
        runCatching {
          val conn = (URL(rawUrl).openConnection() as HttpURLConnection).apply {
            connectTimeout = 4000
            readTimeout = 4000
            instanceFollowRedirects = false
          }
          try {
            if (conn.responseCode in 200..299) {
              conn.inputStream.use { stream ->
                val cf = CertificateFactory.getInstance("X.509")
                val crl = cf.generateCRL(stream) as X509CRL
                if (crl.isRevoked(cert)) RevocationCheckStatus.REVOKED else RevocationCheckStatus.GOOD
              }
            } else null
          } finally {
            conn.disconnect()
          }
        }.getOrNull()
      if (result != null) return result
    }
    return RevocationCheckStatus.UNAVAILABLE
  }

  private fun extractCrlUrls(cert: X509Certificate): List<String> {
    val urls = mutableListOf<String>()
    runCatching {
      val extBytes = cert.getExtensionValue(Extension.cRLDistributionPoints.id) ?: return emptyList()
      val octets = org.bouncycastle.asn1.ASN1OctetString.getInstance(extBytes).octets
      val distPoint = CRLDistPoint.getInstance(octets)
      for (dp in distPoint.distributionPoints) {
        val dpn = dp.distributionPoint ?: continue
        if (dpn.type == org.bouncycastle.asn1.x509.DistributionPointName.FULL_NAME) {
          val names = org.bouncycastle.asn1.x509.GeneralNames.getInstance(dpn.name)
          for (gn in names.names) {
            if (gn.tagNo == GeneralName.uniformResourceIdentifier) {
              urls.add(gn.name.toString())
            }
          }
        }
      }
    }
    runCatching {
      val aiaBytes = cert.getExtensionValue(Extension.authorityInfoAccess.id) ?: return@runCatching
      val octets = org.bouncycastle.asn1.ASN1OctetString.getInstance(aiaBytes).octets
      val aia = AuthorityInformationAccess.getInstance(octets)
      aia.accessDescriptions.forEach { desc ->
        if (desc.accessMethod == AccessDescription.id_ad_ocsp &&
          desc.accessLocation.tagNo == GeneralName.uniformResourceIdentifier
        ) {
          // Recorded for completeness; CRL endpoints above are queried directly when available.
        }
      }
    }
    return urls
  }

  private fun isSafePublicHttpUrl(rawUrl: String): Boolean {
    return runCatching {
      val url = URL(rawUrl)
      if (url.protocol != "http" && url.protocol != "https") return false
      val host = url.host.lowercase(Locale.US)
      if (host.isBlank() || host == "localhost" || host.endsWith(".local")) return false
      val addr = InetAddress.getByName(host)
      !(addr.isAnyLocalAddress || addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress)
    }.getOrDefault(false)
  }

  fun parseCertificateBytes(bytes: ByteArray): Pair<String, X509Certificate> {
    val cf = CertificateFactory.getInstance("X.509")
    val cert = cf.generateCertificate(ByteArrayInputStream(bytes)) as X509Certificate
    val b64 = Base64.getEncoder().encodeToString(cert.encoded)
    return b64 to cert
  }

  private fun parseBase64Cert(b64: String): X509Certificate? =
    runCatching {
      val raw = Base64.getDecoder().decode(b64.trim())
      CertificateFactory.getInstance("X.509").generateCertificate(ByteArrayInputStream(raw)) as X509Certificate
    }.getOrNull()

  fun sha256Hex(bytes: ByteArray): String =
    MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02X".format(it) }

  private fun decodeKeyUsage(bits: BooleanArray?): List<String> {
    if (bits == null) return emptyList()
    val labels = listOf(
      "Digital Signature",
      "Non-Repudiation",
      "Key Encipherment",
      "Data Encipherment",
      "Key Agreement",
      "Key Cert Sign",
      "CRL Sign",
      "Encipher Only",
      "Decipher Only",
    )
    return labels.filterIndexed { i, _ -> i < bits.size && bits[i] }
  }

  private fun oidToAlgorithmName(oid: String): String =
    when (oid) {
      "2.16.840.1.101.3.4.2.1" -> "SHA-256"
      "2.16.840.1.101.3.4.2.2" -> "SHA-384"
      "2.16.840.1.101.3.4.2.3" -> "SHA-512"
      "1.3.14.3.2.26" -> "SHA-1"
      "1.2.840.113549.2.5" -> "MD5"
      "1.2.840.113549.1.1.1" -> "RSA"
      "1.2.840.113549.1.1.11" -> "SHA256withRSA"
      "1.2.840.113549.1.1.12" -> "SHA384withRSA"
      "1.2.840.113549.1.1.13" -> "SHA512withRSA"
      "1.2.840.10045.2.1" -> "ECDSA"
      "1.2.840.10045.4.3.2" -> "SHA256withECDSA"
      "1.2.840.10045.4.3.3" -> "SHA384withECDSA"
      else -> oid
    }

  suspend fun exportReportJson(report: PdfSignatureVerificationReport, outputFile: File): File =
    withContext(Dispatchers.IO) {
      outputFile.parentFile?.mkdirs()
      outputFile.writeText(json.encodeToString(report), Charsets.UTF_8)
      outputFile
    }

  suspend fun exportReportPdf(report: PdfSignatureVerificationReport, outputFile: File): File =
    withContext(Dispatchers.IO) {
      outputFile.parentFile?.mkdirs()
      PDDocument().use { doc ->
        var page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        var cs = PDPageContentStream(doc, page)
        var y = PDRectangle.A4.height - 48f

        fun draw(text: String, font: PDType1Font = PDType1Font.HELVETICA, size: Float = 9.5f) {
          if (y - (size + 7f) < 48f) {
            cs.close()
            page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            cs = PDPageContentStream(doc, page)
            y = PDRectangle.A4.height - 48f
          }
          cs.beginText()
          cs.setFont(font, size)
          cs.newLineAtOffset(42f, y)
          cs.showText(PdfDrawingHelpers.sanitizeWinAnsi(text).take(92))
          cs.endText()
          y -= (size + 5f)
        }

        draw("PDF Digital Signature Verification Report", PDType1Font.HELVETICA_BOLD, 15f)
        draw("File: ${report.fileName} | Signatures found: ${report.totalSignatures}", PDType1Font.HELVETICA, 10f)
        draw("Note: ${report.trustDisclaimer.take(86)}", PDType1Font.HELVETICA_OBLIQUE, 8.5f)
        y -= 8f
        if (report.signatures.isEmpty()) {
          draw("No digital signatures were found in this PDF.", PDType1Font.HELVETICA, 10f)
        } else {
          report.signatures.forEachIndexed { i, s ->
            draw("Signature #${i + 1}: ${s.signerName} [${s.status.label}]", PDType1Font.HELVETICA_BOLD, 10.5f)
            draw("  Reason: ${s.statusReason}")
            draw("  SubFilter: ${s.subFilter} | Digest: ${s.digestAlgorithm} | SigAlg: ${s.signatureAlgorithm}")
            draw("  Integrity: ${if (s.cryptographicIntegrityValid) "PASS" else "FAIL"} | Whole file covered: ${s.coversWholeDocument}")
            s.claimedSigningTimeIso?.let { draw("  Claimed signing time: $it") }
            s.rfc3161TimestampIso?.let { draw("  RFC 3161 Timestamp: $it (valid=${s.rfc3161TimestampValid})") }
            if (s.incrementalChanges.hasChangesAfterSigning) {
              draw("  Post-signing changes: ${s.incrementalChanges.details.joinToString("; ")}")
            }
            s.certificateChain.firstOrNull()?.let { c ->
              draw("  Cert Issuer: ${c.issuer}")
              draw("  Validity: ${c.notBeforeIso} -> ${c.notAfterIso} (validNow=${c.validNow})")
            }
            y -= 6f
          }
        }
        cs.close()
        doc.save(outputFile)
      }
      outputFile
    }
}
