package com.pdftools.core.convert.converters

import android.net.Uri
import com.pdftools.core.convert.BatchConversionOrchestrator
import com.pdftools.core.convert.ConversionError
import com.pdftools.core.convert.ConvertOptions
import com.pdftools.core.convert.Converter
import com.pdftools.core.convert.DocumentFormatDetector
import com.pdftools.core.convert.MimeType
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.PdfWorkspaceManager
import java.io.File

private const val NOTE_OFFICE_POI =
  "Converted on-device with Apache POI + PDFBox. Paragraphs, styles, tables, and embedded images are preserved; complex floating text boxes or desktop-only fonts may shift slightly."
private const val NOTE_ODF_CUSTOM =
  "Converted on-device via built-in ODF XML parser. Headings, paragraphs, tables, and slide text are preserved; complex vector shapes may simplify."
private const val NOTE_SERVER_ONLY =
  "This format needs the optional conversion server (LibreOffice / Ghostscript). Configure your server URL in Settings."

/**
 * Base class for real Phase 4 on-device and server-routed converters implementing [Converter].
 * Handles both Android content:// URIs (via [PdfWorkspaceManager]) and file:// URIs (for JVM tests).
 */
abstract class BaseRealConverter(
  override val id: String,
  override val inputTypes: Set<MimeType>,
  override val output: MimeType,
  override val engine: ConverterEngine,
  override val fidelityNote: String? = null,
  private val orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  private val workspaceManager: PdfWorkspaceManager? = null,
) : Converter {

  override suspend fun convert(
    input: Uri,
    options: ConvertOptions,
    progress: (Float) -> Unit,
  ): Result<Uri> {
    if (engine == ConverterEngine.SERVER && options.serverBaseUrl.isBlank()) {
      return Result.failure(
        ConversionError.EngineUnavailable(
          engine = ConverterEngine.SERVER,
          reason = "This format needs the optional conversion server. Configure your server URL in Settings.",
        )
      )
    }

    var tempInput: File? = null
    return try {
      val (inputFile, displayName, mime) = resolveInput(input)
      if (input.scheme != "file") tempInput = inputFile

      val baseName = displayName.substringBeforeLast('.').ifBlank { "converted" }
      val outputFile =
        workspaceManager?.createOutputFile(baseName, output.extension)
          ?: File.createTempFile("${baseName}_", ".${output.extension}")

      val res =
        orchestrator.convertSingleFile(
          toolId = id,
          inputFile = inputFile,
          displayName = displayName,
          mimeType = mime,
          outputFile = outputFile,
          options = options,
          onProgress = { fraction, _ -> progress(fraction) },
        )
      res.map { (outFile, _) -> Uri.fromFile(outFile) }
    } catch (e: Exception) {
      Result.failure(
        if (e is ConversionError) e
        else ConversionError.ConversionFailed(e.message ?: "Conversion failed for $id", e)
      )
    } finally {
      tempInput?.let { f -> runCatching { if (f.exists()) f.delete() } }
    }
  }

  private suspend fun resolveInput(uri: Uri): Triple<File, String, String> {
    if (uri.scheme == "file" && !uri.path.isNullOrBlank()) {
      val file = File(uri.path!!)
      val ext = DocumentFormatDetector.detectExtension(file.name, "")
      return Triple(file, file.name, mimeForExt(ext))
    }
    val wm =
      workspaceManager
        ?: throw ConversionError.ConversionFailed("WorkspaceManager required to open content URI: $uri")
    val picked = wm.inspectUri(uri)
    val ext = DocumentFormatDetector.detectExtension(picked.displayName, picked.mimeType)
    val tempFile = wm.copyUriToTempFile(uri, prefix = "conv_", extension = ".$ext")
    return Triple(tempFile, picked.displayName, picked.mimeType)
  }

  private fun mimeForExt(ext: String): String =
    MimeType.entries.firstOrNull { it.extension.equals(ext, true) }?.value ?: "application/octet-stream"
}

class ConvertToPdfHubConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.CONVERT_TO_PDF_HUB,
  inputTypes = setOf(MimeType.ANY),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Auto-detects file format and converts on-device (routes PUB, PS, and OFD to your optional conversion server).",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class WordToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.WORD_TO_PDF,
  inputTypes = setOf(MimeType.DOCX, MimeType.DOC),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_OFFICE_POI,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PowerPointToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.POWERPOINT_TO_PDF,
  inputTypes = setOf(MimeType.PPTX, MimeType.PPT),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with Apache POI + PDFBox. Slide text, shapes, tables, and images render to PDF; animations and SmartArt simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class ExcelToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.EXCEL_TO_PDF,
  inputTypes = setOf(MimeType.XLSX, MimeType.XLS),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with Apache POI + PDFBox. Worksheets paginate cleanly with repeating headers; complex pivot charts simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PublisherToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PUBLISHER_TO_PDF,
  inputTypes = setOf(MimeType.PUB),
  output = MimeType.PDF,
  engine = ConverterEngine.SERVER,
  fidelityNote = NOTE_SERVER_ONLY,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class ImagesToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.IMAGES_TO_PDF,
  inputTypes = setOf(MimeType.JPG, MimeType.PNG, MimeType.WEBP, MimeType.HEIC, MimeType.TIFF, MimeType.SVG, MimeType.GIF),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class JpgToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.JPG_TO_PDF,
  inputTypes = setOf(MimeType.JPG),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PngToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PNG_TO_PDF,
  inputTypes = setOf(MimeType.PNG),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class WebpToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.WEBP_TO_PDF,
  inputTypes = setOf(MimeType.WEBP),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class HeicToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.HEIC_TO_PDF,
  inputTypes = setOf(MimeType.HEIC),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class SvgToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.SVG_TO_PDF,
  inputTypes = setOf(MimeType.SVG),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Rendered on-device using AndroidSVG; external web fonts or CSS animations are omitted.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class TiffToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.TIFF_TO_PDF,
  inputTypes = setOf(MimeType.TIFF),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Multi-page TIFF files expand into one PDF page per TIFF directory.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class DocxToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.DOCX_TO_PDF,
  inputTypes = setOf(MimeType.DOCX),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_OFFICE_POI,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PptxToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PPTX_TO_PDF,
  inputTypes = setOf(MimeType.PPTX),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with Apache POI XSLF + PDFBox. Slide text, shapes, tables, and images are preserved; animations simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class XlsxToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.XLSX_TO_PDF,
  inputTypes = setOf(MimeType.XLSX),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with Apache POI XSSF + PDFBox. Cell tables paginate cleanly; pivot charts simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class DocToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.DOC_TO_PDF,
  inputTypes = setOf(MimeType.DOC),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with Apache POI HWPF. Legacy Word 97–2003 text and tables are preserved; complex visual layouts may simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PptToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PPT_TO_PDF,
  inputTypes = setOf(MimeType.PPT),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with Apache POI HSLF. Legacy PowerPoint slide transitions and SmartArt simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class XlsToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.XLS_TO_PDF,
  inputTypes = setOf(MimeType.XLS),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with Apache POI HSSF. Legacy Excel 97–2003 sheets paginate cleanly; complex charts simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class OdtToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.ODT_TO_PDF,
  inputTypes = setOf(MimeType.ODT),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_ODF_CUSTOM,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class OdgToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.ODG_TO_PDF,
  inputTypes = setOf(MimeType.ODG),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_ODF_CUSTOM,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class OdsToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.ODS_TO_PDF,
  inputTypes = setOf(MimeType.ODS),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_ODF_CUSTOM,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class OdpToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.ODP_TO_PDF,
  inputTypes = setOf(MimeType.ODP),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_ODF_CUSTOM,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class TextToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.TEXT_TO_PDF,
  inputTypes = setOf(MimeType.TXT),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class RtfToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.RTF_TO_PDF,
  inputTypes = setOf(MimeType.RTF),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device with built-in RTF parser; embedded OLE objects in legacy RTF files are omitted.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class EpubToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.EPUB_TO_PDF,
  inputTypes = setOf(MimeType.EPUB),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converted on-device via built-in EPUB reader + jsoup with chapter bookmarks. DRM-protected EPUBs are not supported.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PsToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PS_TO_PDF,
  inputTypes = setOf(MimeType.PS),
  output = MimeType.PDF,
  engine = ConverterEngine.SERVER,
  fidelityNote = "PostScript (.ps/.eps) requires Ghostscript on the optional self-hosted conversion server.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class MarkdownToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.MARKDOWN_TO_PDF,
  inputTypes = setOf(MimeType.MARKDOWN),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PubToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PUB_TO_PDF,
  inputTypes = setOf(MimeType.PUB),
  output = MimeType.PDF,
  engine = ConverterEngine.SERVER,
  fidelityNote = "Microsoft Publisher (.pub) requires LibreOffice on the optional self-hosted conversion server.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class UdfToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.UDF_TO_PDF,
  inputTypes = setOf(MimeType.UDF),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Parsed on-device from UYAP UDF ZIP+XML (content.xml). Paragraphs and tables are preserved; proprietary desktop headers may simplify.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class OfdToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.OFD_TO_PDF,
  inputTypes = setOf(MimeType.OFD),
  output = MimeType.PDF,
  engine = ConverterEngine.SERVER,
  fidelityNote = "OFDRW requires desktop java.awt/javax.imageio unavailable on Android; handled by the optional conversion server.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class EmlToPdfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.EML_TO_PDF,
  inputTypes = setOf(MimeType.EML),
  output = MimeType.PDF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Parsed on-device with Android JavaMail + jsoup, rendering headers, HTML/text body, inline images, and optional attachments.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)
