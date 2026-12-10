package com.pdftools.core.invoice.pdf

import com.pdftools.core.invoice.model.EInvoiceProfile
import com.pdftools.core.pdf.usecase.PdfALevel
import com.pdftools.core.pdf.usecase.PdfAValidationReport
import com.pdftools.core.pdf.usecase.PdfAValidator
import com.pdftools.core.pdf.usecase.PdfToPdfARequest
import com.pdftools.core.pdf.usecase.PdfToPdfAUseCase
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDDocumentNameDictionary
import com.tom_roush.pdfbox.pdmodel.PDEmbeddedFilesNameTreeNode
import com.tom_roush.pdfbox.pdmodel.common.PDMetadata
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDComplexFileSpecification
import com.tom_roush.pdfbox.pdmodel.common.filespecification.PDEmbeddedFile
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayInputStream
import java.io.File
import java.util.GregorianCalendar
import javax.inject.Inject
import javax.inject.Singleton

data class PdfA3EmbedResult(
  val outputFile: File,
  val attachmentFileName: String,
  val profile: EInvoiceProfile,
  val afRelationship: String,
  val hasAfArray: Boolean,
  val hasFacturXXmpSchema: Boolean,
  val pdfAValidation: PdfAValidationReport,
)

/**
 * Produces a PDF/A-3b hybrid e-invoice (ZUGFeRD 2.x / Factur-X 1.0):
 * 1. Normalizes the visual PDF to PDF/A-3b via Phase 3's [PdfToPdfAUseCase] (sRGB ICC OutputIntent, PDF 1.7, no JS/encryption)
 * 2. Attaches `factur-x.xml` with MIME `text/xml`, `/Names/EmbeddedFiles`, catalog `/AF` array, and `AFRelationship`
 * 3. Writes combined PDF/A-3b + Factur-X 1.0 `fx:` XMP extension schema metadata
 */
@Singleton
class PdfA3EInvoiceEmbedder @Inject constructor() {

  private val pdfToPdfAUseCase = PdfToPdfAUseCase()

  suspend fun embedXmlIntoPdfA3(
    sourcePdf: File,
    xmlContent: String,
    outputFile: File,
    profile: EInvoiceProfile = EInvoiceProfile.EN_16931,
    attachmentFileName: String = "factur-x.xml",
    afRelationship: String = "Data",
    documentType: String = "INVOICE",
    password: String? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): PdfA3EmbedResult = withContext(Dispatchers.IO) {
    outputFile.parentFile?.mkdirs()
    val tempPdfA3 = File(outputFile.parentFile, ".tmp_pdfa3_${System.nanoTime()}.pdf")

    try {
      onProgress(0.15f, "Converting visual invoice to PDF/A-3b…")
      pdfToPdfAUseCase.execute(
        request = PdfToPdfARequest(
          inputFile = sourcePdf,
          password = password,
          level = PdfALevel.PDFA_3B,
          outputFile = tempPdfA3,
        ),
        onProgress = { p, msg -> onProgress(0.15f + p * 0.45f, msg) },
        isCancelled = isCancelled,
      )

      val resolvedRel = afRelationship.ifBlank {
        when (profile) {
          EInvoiceProfile.MINIMUM, EInvoiceProfile.BASIC_WL -> "Data"
          else -> "Alternative"
        }
      }

      onProgress(0.68f, "Embedding $attachmentFileName with /AF & Factur-X XMP metadata…")
      PDDocument.load(tempPdfA3, MemoryUsageSetting.setupTempFileOnly()).use { pd ->
        val xmlBytes = xmlContent.toByteArray(Charsets.UTF_8)
        val now = GregorianCalendar()

        val efStream = PDEmbeddedFile(pd, ByteArrayInputStream(xmlBytes)).apply {
          subtype = "text/xml"
          size = xmlBytes.size
          creationDate = now
          modDate = now
        }

        val fileSpec = PDComplexFileSpecification().apply {
          file = attachmentFileName
          fileUnicode = attachmentFileName
          fileDescription = "Factur-X / ZUGFeRD ${profile.label} XML Invoice"
          setEmbeddedFile(efStream)
          setEmbeddedFileUnicode(efStream)
          cosObject.setName(COSName.getPDFName("AFRelationship"), resolvedRel)
        }

        val namesDict = pd.documentCatalog.names ?: PDDocumentNameDictionary(pd.documentCatalog)
        val efTree = namesDict.embeddedFiles ?: PDEmbeddedFilesNameTreeNode()
        val existingMap = LinkedHashMap<String, PDComplexFileSpecification>()
        efTree.names?.let { existingMap.putAll(it) }
        existingMap[attachmentFileName] = fileSpec
        efTree.names = existingMap
        namesDict.embeddedFiles = efTree
        pd.documentCatalog.names = namesDict

        val afArray = COSArray().apply { add(fileSpec.cosObject) }
        pd.documentCatalog.cosObject.setItem(COSName.getPDFName("AF"), afArray)

        val title = pd.documentInformation.title.orEmpty().ifBlank { outputFile.nameWithoutExtension }
        val author = pd.documentInformation.author.orEmpty()
        val xmpPacket = buildFacturXXmpPacket(
          title = title,
          author = author,
          xmlFileName = attachmentFileName,
          conformanceLevel = profile.xmpConformanceLevel,
          documentType = documentType,
        )
        val xmpStream = PDMetadata(pd)
        xmpStream.importXMPMetadata(xmpPacket.toByteArray(Charsets.UTF_8))
        pd.documentCatalog.metadata = xmpStream

        onProgress(0.88f, "Saving hybrid PDF/A-3b e-invoice…")
        pd.save(outputFile)
      }

      onProgress(0.95f, "Validating PDF/A-3b structure…")
      var hasAf = false
      var hasFxXmp = false
      val validation = PDDocument.load(outputFile, MemoryUsageSetting.setupTempFileOnly()).use { check ->
        val af = check.documentCatalog.cosObject.getDictionaryObject(COSName.getPDFName("AF"))
        hasAf = af is COSArray && af.size() > 0
        val xmp = runCatching {
          check.documentCatalog.metadata?.exportXMPMetadata()?.use { it.readBytes().toString(Charsets.UTF_8) }
        }.getOrNull().orEmpty()
        hasFxXmp = xmp.contains("fx:DocumentFileName") && xmp.contains("pdfaExtension:schemas")
        PdfAValidator.validate(check, PdfALevel.PDFA_3B)
      }

      onProgress(1f, "Done")
      PdfA3EmbedResult(
        outputFile = outputFile,
        attachmentFileName = attachmentFileName,
        profile = profile,
        afRelationship = resolvedRel,
        hasAfArray = hasAf,
        hasFacturXXmpSchema = hasFxXmp,
        pdfAValidation = validation,
      )
    } finally {
      runCatching { tempPdfA3.delete() }
    }
  }

  private fun buildFacturXXmpPacket(
    title: String,
    author: String,
    xmlFileName: String,
    conformanceLevel: String,
    documentType: String,
  ): String {
    fun esc(v: String) = v.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;")
    return """
      <?xpacket begin="" id="W5M0MpCehiHzreSzNTczkc9d"?>
      <x:xmpmeta xmlns:x="adobe:ns:meta/">
        <rdf:RDF xmlns:rdf="http://www.w3.org/1999/02/22-rdf-syntax-ns#">
          <rdf:Description rdf:about=""
            xmlns:pdfaid="http://www.aiim.org/pdfa/ns/id/"
            xmlns:dc="http://purl.org/dc/elements/1.1/"
            xmlns:xmp="http://ns.adobe.com/xap/1.0/"
            xmlns:pdf="http://ns.adobe.com/pdf/1.3/"
            xmlns:fx="urn:factur-x:pdfa:CrossIndustryDocument:invoice:1p0#">
            <pdfaid:part>3</pdfaid:part>
            <pdfaid:conformance>B</pdfaid:conformance>
            <dc:title><rdf:Alt><rdf:li xml:lang="x-default">${esc(title)}</rdf:li></rdf:Alt></dc:title>
            <dc:creator><rdf:Seq><rdf:li>${esc(author)}</rdf:li></rdf:Seq></dc:creator>
            <xmp:CreatorTool>PDF Tools Android</xmp:CreatorTool>
            <pdf:Producer>PDF Tools Android (PDFBox)</pdf:Producer>
            <fx:DocumentType>${esc(documentType)}</fx:DocumentType>
            <fx:DocumentFileName>${esc(xmlFileName)}</fx:DocumentFileName>
            <fx:Version>1.0</fx:Version>
            <fx:ConformanceLevel>${esc(conformanceLevel)}</fx:ConformanceLevel>
          </rdf:Description>
          <rdf:Description rdf:about=""
            xmlns:pdfaExtension="http://www.aiim.org/pdfa/ns/extension/"
            xmlns:pdfaSchema="http://www.aiim.org/pdfa/ns/schema#"
            xmlns:pdfaProperty="http://www.aiim.org/pdfa/ns/property#">
            <pdfaExtension:schemas>
              <rdf:Bag>
                <rdf:li rdf:parseType="Resource">
                  <pdfaSchema:schema>Factur-X PDFA Extension Schema</pdfaSchema:schema>
                  <pdfaSchema:namespaceURI>urn:factur-x:pdfa:CrossIndustryDocument:invoice:1p0#</pdfaSchema:namespaceURI>
                  <pdfaSchema:prefix>fx</pdfaSchema:prefix>
                  <pdfaSchema:property>
                    <rdf:Seq>
                      <rdf:li rdf:parseType="Resource">
                        <pdfaProperty:name>DocumentFileName</pdfaProperty:name>
                        <pdfaProperty:valueType>Text</pdfaProperty:valueType>
                        <pdfaProperty:category>external</pdfaProperty:category>
                        <pdfaProperty:description>The name of the embedded XML document</pdfaProperty:description>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <pdfaProperty:name>DocumentType</pdfaProperty:name>
                        <pdfaProperty:valueType>Text</pdfaProperty:valueType>
                        <pdfaProperty:category>external</pdfaProperty:category>
                        <pdfaProperty:description>The type of the hybrid document (INVOICE)</pdfaProperty:description>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <pdfaProperty:name>Version</pdfaProperty:name>
                        <pdfaProperty:valueType>Text</pdfaProperty:valueType>
                        <pdfaProperty:category>external</pdfaProperty:category>
                        <pdfaProperty:description>The Factur-X / ZUGFeRD standard version</pdfaProperty:description>
                      </rdf:li>
                      <rdf:li rdf:parseType="Resource">
                        <pdfaProperty:name>ConformanceLevel</pdfaProperty:name>
                        <pdfaProperty:valueType>Text</pdfaProperty:valueType>
                        <pdfaProperty:category>external</pdfaProperty:category>
                        <pdfaProperty:description>The Factur-X conformance level</pdfaProperty:description>
                      </rdf:li>
                    </rdf:Seq>
                  </pdfaSchema:property>
                </rdf:li>
              </rdf:Bag>
            </pdfaExtension:schemas>
          </rdf:Description>
        </rdf:RDF>
      </x:xmpmeta>
      <?xpacket end="w"?>
    """.trimIndent()
  }
}
