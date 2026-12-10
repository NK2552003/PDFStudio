package com.pdftools.core.pdf.usecase

import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

enum class PdfAComplianceStatus(val label: String) {
  CORE_RULES_PASSED("Core rules passed (not full veraPDF)"),
  NOT_COMPLIANT("Not compliant"),
  CANNOT_DETERMINE("Cannot determine"),
}

enum class PdfAFindingSeverity { PASS, WARNING, ERROR }

@Serializable
data class PdfARuleFinding(
  val ruleReference: String,
  val severity: PdfAFindingSeverity,
  val title: String,
  val explanation: String,
  val pageNumber: Int? = null, // 1-based when page-specific
)

@Serializable
data class DetailedPdfACheckReport(
  val fileName: String,
  val declaredLevel: String?, // e.g., "PDF/A-1b", "PDF/A-2b", "PDF/A-3b", or null if undeclared
  val evaluatedProfile: String,
  val status: PdfAComplianceStatus,
  val scopeLabel: String = SCOPE_LABEL_CORE_ONLY,
  val scopeDisclaimer: String = SCOPE_DISCLAIMER,
  val totalRulesChecked: Int,
  val passedCount: Int,
  val errorCount: Int,
  val warningCount: Int,
  val findings: List<PdfARuleFinding>,
) {
  companion object {
    const val SCOPE_LABEL_CORE_ONLY = "Core rules checked"
    const val SCOPE_DISCLAIMER =
      "Core rules checked on-device (ISO 19005-1/2/3). Full veraPDF validation requires desktop JVM/JAXB " +
        "and is not bundled on Android; a passing result indicates core archival checks succeeded, not full veraPDF certification."
  }
}

/**
 * Extended on-device PDF/A validator (ISO 19005-1, -2, -3).
 *
 * veraPDF spike note: `org.verapdf:pdfbox-validation-model` (dual GPLv3/MPLv2) pulls desktop
 * `org.apache.pdfbox` + `java.awt` + JAXB + ~12 MB of transitive desktop libraries that clash with
 * `pdfbox-android` on Android ART. This engine extends the Phase 3 internal validator across all
 * required core categories and labels output strictly as "Core rules checked".
 */
@Singleton
class CheckPdfAUseCase @Inject constructor() {

  private val json = Json { prettyPrint = true; encodeDefaults = true }

  suspend fun checkFile(
    file: File,
    displayName: String = file.name,
    password: String? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): DetailedPdfACheckReport =
    withContext(Dispatchers.IO) {
      onProgress(0.08f, "Opening document for PDF/A inspection…")
      PdfBoxLoader.load(file, password).use { doc ->
        checkDocument(doc, displayName, onProgress, isCancelled)
      }
    }

  suspend fun checkDocument(
    doc: PDDocument,
    displayName: String,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): DetailedPdfACheckReport {
    val findings = mutableListOf<PdfARuleFinding>()

    // 1. Detect declared PDF/A level from XMP metadata
    onProgress(0.15f, "Inspecting XMP PDF/A identification…")
    val xmpXml =
      runCatching {
        doc.documentCatalog.metadata?.exportXMPMetadata()?.use { it.readBytes().toString(Charsets.UTF_8) }
      }.getOrNull().orEmpty()

    val detectedPart = extractXmpField(xmpXml, "pdfaid:part")?.toIntOrNull()
    val detectedConf = extractXmpField(xmpXml, "pdfaid:conformance")?.uppercase()
    val declaredLevel =
      if (detectedPart in 1..3 && detectedConf in setOf("A", "B", "U")) {
        "PDF/A-$detectedPart${detectedConf!!.lowercase()}"
      } else {
        null
      }
    val targetPart = detectedPart ?: 2
    val evaluatedProfile = declaredLevel ?: "PDF/A-2b (baseline — no level declared)"

    if (declaredLevel != null) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.7.11",
          severity = PdfAFindingSeverity.PASS,
          title = "PDF/A XMP identification present",
          explanation = "XMP metadata declares conformance level $declaredLevel.",
        )
      )
    } else {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005 §6.7.11",
          severity = PdfAFindingSeverity.ERROR,
          title = "No PDF/A level declared in XMP",
          explanation = "Document lacks pdfaid:part and pdfaid:conformance XMP tags required to identify a PDF/A file.",
        )
      )
    }

    // 2. Encryption forbidden
    if (!doc.isEncrypted) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.1.3",
          severity = PdfAFindingSeverity.PASS,
          title = "Document is unencrypted",
          explanation = "No /Encrypt dictionary is present.",
        )
      )
    } else {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.1.3",
          severity = PdfAFindingSeverity.ERROR,
          title = "Encryption is forbidden in PDF/A",
          explanation = "Encrypted PDFs cannot guarantee long-term archival accessibility.",
        )
      )
    }

    // 3. Document structure & Trailer /ID
    onProgress(0.28f, "Checking document structure & trailer ID…")
    val trailerId = doc.document.documentID
    val hasValidId = trailerId != null && trailerId.size() >= 2
    if (hasValidId) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.1.3",
          severity = PdfAFindingSeverity.PASS,
          title = "Document trailer ID present",
          explanation = "PDF trailer contains a valid two-element /ID array.",
        )
      )
    } else {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.1.3",
          severity = PdfAFindingSeverity.WARNING,
          title = "Missing trailer /ID array",
          explanation = "PDF/A recommends/requires a permanent & changing /ID array in the file trailer.",
        )
      )
    }

    if (targetPart == 1 && doc.version > 1.49f) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-1 §6.1.2",
          severity = PdfAFindingSeverity.WARNING,
          title = "PDF version exceeds 1.4 for PDF/A-1",
          explanation = "PDF/A-1 is based on PDF 1.4, but file header reports PDF ${doc.version}.",
        )
      )
    }

    // 4. OutputIntent & ICC profile verification
    onProgress(0.40f, "Verifying OutputIntent & color spaces…")
    val intents = doc.documentCatalog.outputIntents.orEmpty()
    val pdfAIntent = intents.firstOrNull {
      val s = (it.cosObject as? COSDictionary)?.getCOSName(COSName.S)?.name
      s == "GTS_PDFA1" || !it.outputConditionIdentifier.isNullOrBlank()
    }
    var hasValidOutputIntent = false
    if (pdfAIntent != null) {
      val iccBytes: ByteArray? =
        runCatching { pdfAIntent.destOutputIntent?.createInputStream()?.use { it.readBytes() } }.getOrNull()
      val validIcc =
        iccBytes != null &&
          iccBytes.size >= 128 &&
          String(iccBytes, 36, 4, Charsets.US_ASCII) == "acsp"
      if (validIcc) {
        hasValidOutputIntent = true
        findings.add(
          PdfARuleFinding(
            ruleReference = "ISO 19005-$targetPart §6.2.2",
            severity = PdfAFindingSeverity.PASS,
            title = "Valid GTS_PDFA1 OutputIntent ICC profile",
            explanation = "OutputIntent '${pdfAIntent.outputConditionIdentifier ?: "sRGB"}' contains a valid ICC profile (${iccBytes!!.size} bytes).",
          )
        )
      } else {
        findings.add(
          PdfARuleFinding(
            ruleReference = "ISO 19005-$targetPart §6.2.2",
            severity = PdfAFindingSeverity.ERROR,
            title = "OutputIntent missing valid ICC DestOutputProfile",
            explanation = "An OutputIntent entry exists, but its DestOutputProfile stream is absent or lacks a valid ICC 'acsp' header.",
          )
        )
      }
    } else {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.2.2",
          severity = PdfAFindingSeverity.ERROR,
          title = "Missing PDF/A OutputIntent",
          explanation = "No GTS_PDFA1 OutputIntent with an embedded ICC profile was found in the document catalog.",
        )
      )
    }

    // 5. XMP vs Info dictionary consistency
    onProgress(0.50f, "Checking XMP and Info metadata consistency…")
    val info = doc.documentInformation
    val mismatches = mutableListOf<String>()
    if (xmpXml.isNotBlank() && info != null) {
      compareMetadataField("Title", info.title, extractXmpTitle(xmpXml), mismatches)
      compareMetadataField("Author", info.author, extractXmpCreator(xmpXml), mismatches)
      compareMetadataField("Creator", info.creator, extractXmpField(xmpXml, "xmp:CreatorTool"), mismatches)
      compareMetadataField("Producer", info.producer, extractXmpField(xmpXml, "pdf:Producer"), mismatches)
    }
    if (xmpXml.isBlank()) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.7.2",
          severity = PdfAFindingSeverity.ERROR,
          title = "Missing XMP metadata stream",
          explanation = "PDF/A requires an XMP metadata packet attached to the document catalog.",
        )
      )
    } else if (mismatches.isEmpty()) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.7.3",
          severity = PdfAFindingSeverity.PASS,
          title = "XMP and Info dictionary are consistent",
          explanation = "Document Info properties match their corresponding XMP metadata values.",
        )
      )
    } else {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.7.3",
          severity = PdfAFindingSeverity.ERROR,
          title = "XMP and Document Info metadata mismatch",
          explanation = "Inconsistent metadata fields: ${mismatches.joinToString("; ")}.",
        )
      )
    }

    // 6. JavaScript, Launch, Multimedia & external actions
    onProgress(0.60f, "Scanning for JavaScript & external actions…")
    val namesDict = doc.documentCatalog.cosObject.getCOSDictionary(COSName.NAMES)
    val hasCatalogJs = namesDict?.containsKey(COSName.JAVA_SCRIPT) == true
    val hasCatalogAa = doc.documentCatalog.cosObject.containsKey(COSName.AA)
    val openAct = doc.documentCatalog.cosObject.getCOSDictionary(COSName.OPEN_ACTION)
    val openActSub = openAct?.getCOSName(COSName.S)?.name
    val hasForbiddenOpenAct = openActSub in setOf("JavaScript", "Launch", "Sound", "Movie", "ImportData", "ResetForm")

    if (!hasCatalogJs && !hasCatalogAa && !hasForbiddenOpenAct) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.6.1",
          severity = PdfAFindingSeverity.PASS,
          title = "No catalog JavaScript or forbidden actions",
          explanation = "Catalog contains no JavaScript name tree, Additional Actions (/AA), or Launch actions.",
        )
      )
    } else {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.6.1",
          severity = PdfAFindingSeverity.ERROR,
          title = "Forbidden JavaScript or interactive action detected",
          explanation = "PDF/A prohibits JavaScript, Additional Actions (/AA), Launch, Sound, and Movie triggers.",
        )
      )
    }

    // 7. Embedded files rules (forbidden in 1b; must have AFRelationship in 3b)
    val embeddedFiles = namesDict?.getCOSDictionary(COSName.EMBEDDED_FILES)
    if (embeddedFiles != null) {
      if (targetPart == 1) {
        findings.add(
          PdfARuleFinding(
            ruleReference = "ISO 19005-1 §6.8",
            severity = PdfAFindingSeverity.ERROR,
            title = "Embedded files are forbidden in PDF/A-1",
            explanation = "Attachments (/EmbeddedFiles) are only permitted in PDF/A-2 (PDF/A files) and PDF/A-3.",
          )
        )
      } else if (targetPart == 3) {
        val afArray = doc.documentCatalog.cosObject.getDictionaryObject(COSName.getPDFName("AF")) as? COSArray
        if (afArray == null || afArray.size() == 0) {
          findings.add(
            PdfARuleFinding(
              ruleReference = "ISO 19005-3 §6.8",
              severity = PdfAFindingSeverity.ERROR,
              title = "PDF/A-3 embedded file missing /AF catalog entry",
              explanation = "Embedded files in PDF/A-3 must be linked via the catalog /AF array with /AFRelationship.",
            )
          )
        } else {
          findings.add(
            PdfARuleFinding(
              ruleReference = "ISO 19005-3 §6.8",
              severity = PdfAFindingSeverity.PASS,
              title = "PDF/A-3 Associated Files (/AF) declared",
              explanation = "Catalog declares ${afArray.size()} associated file(s).",
            )
          )
        }
      }
    }

    // 8. Per-page checks: Fonts embedded, Transparency (1b), Color spaces, Forbidden annotations, External streams
    val totalPages = doc.numberOfPages.coerceAtLeast(1)
    var unembeddedFontErrors = 0
    var transparencyErrors = 0
    var deviceColorWarnings = 0
    var forbiddenPageActionErrors = 0

    for (i in 0 until doc.numberOfPages) {
      if (isCancelled()) throw CancellationException("PDF/A check cancelled")
      onProgress(0.65f + 0.30f * ((i + 1).toFloat() / totalPages), "Inspecting page ${i + 1} of $totalPages…")
      val page = doc.getPage(i)
      val pageNum1 = i + 1

      // 8a. Fonts embedded (page resources + nested Form XObjects)
      val unembeddedOnPage = mutableSetOf<String>()
      collectUnembeddedFonts(page.resources, unembeddedOnPage, depth = 0)
      if (unembeddedOnPage.isNotEmpty()) {
        unembeddedFontErrors++
        if (unembeddedFontErrors <= 15) {
          findings.add(
            PdfARuleFinding(
              ruleReference = "ISO 19005-$targetPart §6.3.4",
              severity = PdfAFindingSeverity.ERROR,
              title = "Unembedded font(s) on page $pageNum1",
              explanation = "Font(s) not embedded: ${unembeddedOnPage.take(4).joinToString()}. All fonts used for rendering must be embedded in PDF/A.",
              pageNumber = pageNum1,
            )
          )
        }
      }

      // 8b. Transparency forbidden in PDF/A-1
      if (targetPart == 1) {
        val group = page.cosObject.getCOSDictionary(COSName.GROUP)
        val hasGroupTransparency = group?.getCOSName(COSName.S) == COSName.TRANSPARENCY
        var hasAlphaTransparency = false
        val res = page.resources
        res?.extGStateNames?.forEach { gsName ->
          val gs = runCatching { res.getExtGState(gsName) }.getOrNull()
          if (gs != null) {
            if ((gs.nonStrokingAlphaConstant ?: 1f) < 0.999f || (gs.strokingAlphaConstant ?: 1f) < 0.999f) {
              hasAlphaTransparency = true
            }
            val sMask = gs.cosObject.getDictionaryObject(COSName.SMASK)
            if (sMask != null && sMask != COSName.NONE) {
              hasAlphaTransparency = true
            }
          }
        }
        res?.xObjectNames?.forEach { xName ->
          val xo = runCatching { res.getXObject(xName) }.getOrNull()
          if (xo is PDImageXObject && xo.cosObject.containsKey(COSName.SMASK)) {
            hasAlphaTransparency = true
          }
        }
        if (hasGroupTransparency || hasAlphaTransparency) {
          transparencyErrors++
          if (transparencyErrors <= 10) {
            findings.add(
              PdfARuleFinding(
                ruleReference = "ISO 19005-1 §6.4",
                severity = PdfAFindingSeverity.ERROR,
                title = "Transparency used on page $pageNum1",
                explanation = "PDF/A-1b forbids transparency groups, soft masks (/SMask), and alpha < 1.0.",
                pageNumber = pageNum1,
              )
            )
          }
        }
      }

      // 8c. Color spaces: uncalibrated DeviceRGB/DeviceCMYK without OutputIntent
      if (!hasValidOutputIntent) {
        val usesDeviceColor =
          page.resources?.colorSpaceNames?.any { csName ->
            val cs = runCatching { page.resources.getColorSpace(csName)?.name }.getOrNull()
            cs == "DeviceRGB" || cs == "DeviceCMYK" || cs == "DeviceGray"
          } == true
        if (usesDeviceColor && deviceColorWarnings < 5) {
          deviceColorWarnings++
          findings.add(
            PdfARuleFinding(
              ruleReference = "ISO 19005-$targetPart §6.2.3",
              severity = PdfAFindingSeverity.ERROR,
              title = "Uncalibrated device color space without OutputIntent",
              explanation = "Page $pageNum1 uses DeviceRGB/CMYK/Gray color without a matching GTS_PDFA1 OutputIntent.",
              pageNumber = pageNum1,
            )
          )
        }
      }

      // 8d. Forbidden annotation actions & page /AA
      if (page.cosObject.containsKey(COSName.AA)) {
        forbiddenPageActionErrors++
        findings.add(
          PdfARuleFinding(
            ruleReference = "ISO 19005-$targetPart §6.6.1",
            severity = PdfAFindingSeverity.ERROR,
            title = "Forbidden page Additional Actions (/AA)",
            explanation = "Page $pageNum1 contains an /AA trigger dictionary disallowed in PDF/A.",
            pageNumber = pageNum1,
          )
        )
      }
      page.annotations.orEmpty().forEach { annot ->
        val action = annot.cosObject.getCOSDictionary(COSName.A)
        val subtype = action?.getCOSName(COSName.S)?.name
        if (subtype in setOf("JavaScript", "Launch", "Sound", "Movie", "ImportData", "ResetForm")) {
          forbiddenPageActionErrors++
          if (forbiddenPageActionErrors <= 10) {
            findings.add(
              PdfARuleFinding(
                ruleReference = "ISO 19005-$targetPart §6.6.1",
                severity = PdfAFindingSeverity.ERROR,
                title = "Forbidden '$subtype' annotation action on page $pageNum1",
                explanation = "Annotation executes '$subtype', which violates archival self-containment.",
                pageNumber = pageNum1,
              )
            )
          }
        }
      }

      // 8e. External stream file references (/F)
      val contentObj = page.cosObject.getDictionaryObject(COSName.CONTENTS)
      if (contentObj is COSStream && contentObj.containsKey(COSName.F)) {
        findings.add(
          PdfARuleFinding(
            ruleReference = "ISO 19005-$targetPart §6.1.7",
            severity = PdfAFindingSeverity.ERROR,
            title = "External content stream reference on page $pageNum1",
            explanation = "Stream dictionary contains /F external file reference; PDF/A files must be self-contained.",
            pageNumber = pageNum1,
          )
        )
      }
    }

    if (unembeddedFontErrors == 0) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-$targetPart §6.3.4",
          severity = PdfAFindingSeverity.PASS,
          title = "All referenced fonts are embedded",
          explanation = "Every font inspected across all $totalPages page(s) and Form XObjects is embedded.",
        )
      )
    }
    if (targetPart == 1 && transparencyErrors == 0) {
      findings.add(
        PdfARuleFinding(
          ruleReference = "ISO 19005-1 §6.4",
          severity = PdfAFindingSeverity.PASS,
          title = "No prohibited transparency found",
          explanation = "No transparency groups, soft masks, or sub-1.0 alpha states were found.",
        )
      )
    }
    if (detectedConf == "A") {
      val hasStructTree = doc.documentCatalog?.structureTreeRoot != null && doc.documentCatalog?.markInfo?.isMarked == true
      if (!hasStructTree) {
        findings.add(
          PdfARuleFinding(
            ruleReference = "ISO 19005-$targetPart §6.8 (Level A)",
            severity = PdfAFindingSeverity.ERROR,
            title = "PDF/A Level A requires Tagged PDF structure tree",
            explanation = "Document declares Level A conformance but lacks a /StructTreeRoot or /MarkInfo /Marked true.",
          )
        )
      } else {
        findings.add(
          PdfARuleFinding(
            ruleReference = "ISO 19005-$targetPart §6.8 (Level A)",
            severity = PdfAFindingSeverity.PASS,
            title = "Tagged PDF structure tree present",
            explanation = "Catalog declares /MarkInfo /Marked and /StructTreeRoot.",
          )
        )
      }
    }

    val errorCount = findings.count { it.severity == PdfAFindingSeverity.ERROR }
    val warningCount = findings.count { it.severity == PdfAFindingSeverity.WARNING }
    val passCount = findings.count { it.severity == PdfAFindingSeverity.PASS }

    val status =
      when {
        declaredLevel == null && errorCount == 1 -> PdfAComplianceStatus.CANNOT_DETERMINE
        errorCount > 0 -> PdfAComplianceStatus.NOT_COMPLIANT
        else -> PdfAComplianceStatus.CORE_RULES_PASSED
      }

    onProgress(1f, "PDF/A check finished")
    return DetailedPdfACheckReport(
      fileName = displayName,
      declaredLevel = declaredLevel,
      evaluatedProfile = evaluatedProfile,
      status = status,
      totalRulesChecked = findings.size,
      passedCount = passCount,
      errorCount = errorCount,
      warningCount = warningCount,
      findings = findings,
    )
  }

  suspend fun exportReportJson(report: DetailedPdfACheckReport, outputFile: File): File =
    withContext(Dispatchers.IO) {
      outputFile.parentFile?.mkdirs()
      outputFile.writeText(json.encodeToString(report), Charsets.UTF_8)
      outputFile
    }

  suspend fun exportReportPdf(report: DetailedPdfACheckReport, outputFile: File): File =
    withContext(Dispatchers.IO) {
      outputFile.parentFile?.mkdirs()
      PDDocument().use { doc ->
        var page = PDPage(PDRectangle.A4)
        doc.addPage(page)
        var cs = PDPageContentStream(doc, page)
        var y = PDRectangle.A4.height - 48f

        fun draw(text: String, font: PDType1Font = PDType1Font.HELVETICA, size: Float = 10f) {
          if (y - (size + 8f) < 48f) {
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

        draw("PDF/A Validation Report (${report.scopeLabel})", PDType1Font.HELVETICA_BOLD, 15f)
        draw("File: ${report.fileName}", PDType1Font.HELVETICA, 10f)
        draw("Declared Level: ${report.declaredLevel ?: "None"} | Profile Checked: ${report.evaluatedProfile}", PDType1Font.HELVETICA, 10f)
        draw("Status: ${report.status.label} (${report.passedCount} pass, ${report.errorCount} error, ${report.warningCount} warning)", PDType1Font.HELVETICA_BOLD, 10f)
        draw(report.scopeDisclaimer.take(92), PDType1Font.HELVETICA_OBLIQUE, 8.5f)
        y -= 8f
        for (f in report.findings) {
          val pageTag = f.pageNumber?.let { " [p.$it]" } ?: ""
          draw("[${f.severity.name}] ${f.ruleReference}$pageTag: ${f.title}", PDType1Font.HELVETICA_BOLD, 9.5f)
          draw("   ${f.explanation}", PDType1Font.HELVETICA, 8.8f)
        }
        cs.close()
        doc.save(outputFile)
      }
      outputFile
    }

  private fun collectUnembeddedFonts(resources: PDResources?, out: MutableSet<String>, depth: Int) {
    if (resources == null || depth > 4) return
    resources.fontNames?.forEach { fn ->
      val font = runCatching { resources.getFont(fn) }.getOrNull() ?: return@forEach
      if (!font.isEmbedded) {
        out.add(font.name ?: fn.name)
      }
    }
    resources.xObjectNames?.forEach { xName ->
      val xo = runCatching { resources.getXObject(xName) }.getOrNull()
      if (xo is PDFormXObject) {
        collectUnembeddedFonts(xo.resources, out, depth + 1)
      }
    }
  }

  private fun extractXmpField(xml: String, tag: String): String? {
    if (xml.isBlank()) return null
    val elemRegex = Regex("<$tag[^>]*>([^<]+)</$tag>", RegexOption.IGNORE_CASE)
    elemRegex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }?.let { return it }
    val attrRegex = Regex("""$tag\s*=\s*"([^"]+)"""", RegexOption.IGNORE_CASE)
    return attrRegex.find(xml)?.groupValues?.getOrNull(1)?.trim()?.takeIf { it.isNotEmpty() }
  }

  private fun extractXmpTitle(xml: String): String? {
    val block = Regex("<dc:title>(.*?)</dc:title>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
      .find(xml)?.groupValues?.getOrNull(1) ?: return null
    return Regex("<rdf:li[^>]*>([^<]*)</rdf:li>", RegexOption.IGNORE_CASE).find(block)?.groupValues?.getOrNull(1)?.trim()
  }

  private fun extractXmpCreator(xml: String): String? {
    val block = Regex("<dc:creator>(.*?)</dc:creator>", setOf(RegexOption.DOT_MATCHES_ALL, RegexOption.IGNORE_CASE))
      .find(xml)?.groupValues?.getOrNull(1) ?: return null
    return Regex("<rdf:li[^>]*>([^<]*)</rdf:li>", RegexOption.IGNORE_CASE).find(block)?.groupValues?.getOrNull(1)?.trim()
  }

  private fun compareMetadataField(name: String, infoVal: String?, xmpVal: String?, mismatches: MutableList<String>) {
    val a = infoVal?.trim().orEmpty()
    val b = xmpVal?.trim().orEmpty()
    if (a.isNotEmpty() && b.isNotEmpty() && a != b) {
      mismatches.add("$name (Info='$a' vs XMP='$b')")
    }
  }
}
