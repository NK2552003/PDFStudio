package com.pdftools.core.convert

import com.pdftools.core.convert.converters.CompressImagesConverter
import com.pdftools.core.convert.converters.ConvertFromPdfHubConverter
import com.pdftools.core.convert.converters.ConvertToPdfHubConverter
import com.pdftools.core.convert.converters.DocToPdfConverter
import com.pdftools.core.convert.converters.DocxToPdfConverter
import com.pdftools.core.convert.converters.EmlToPdfConverter
import com.pdftools.core.convert.converters.EpubToPdfConverter
import com.pdftools.core.convert.converters.ExcelToPdfConverter
import com.pdftools.core.convert.converters.HeicToJpgConverter
import com.pdftools.core.convert.converters.HeicToPdfConverter
import com.pdftools.core.convert.converters.HeicToPngConverter
import com.pdftools.core.convert.converters.ImagesToPdfConverter
import com.pdftools.core.convert.converters.JpgToPdfConverter
import com.pdftools.core.convert.converters.MarkdownToPdfConverter
import com.pdftools.core.convert.converters.OdgToPdfConverter
import com.pdftools.core.convert.converters.OdpToPdfConverter
import com.pdftools.core.convert.converters.OdsToPdfConverter
import com.pdftools.core.convert.converters.OdtToPdfConverter
import com.pdftools.core.convert.converters.OfdToPdfConverter
import com.pdftools.core.convert.converters.PdfToDocxConverter
import com.pdftools.core.convert.converters.PdfToEpubConverter
import com.pdftools.core.convert.converters.PdfToExcelConverter
import com.pdftools.core.convert.converters.PdfToHtmlConverter
import com.pdftools.core.convert.converters.PdfToImagesConverter
import com.pdftools.core.convert.converters.PdfToJpgConverter
import com.pdftools.core.convert.converters.PdfToMarkdownConverter
import com.pdftools.core.convert.converters.PdfToOdpConverter
import com.pdftools.core.convert.converters.PdfToOdsConverter
import com.pdftools.core.convert.converters.PdfToOdtConverter
import com.pdftools.core.convert.converters.PdfToPdfAConverter
import com.pdftools.core.convert.converters.PdfToPngConverter
import com.pdftools.core.convert.converters.PdfToPowerPointConverter
import com.pdftools.core.convert.converters.PdfToPptxConverter
import com.pdftools.core.convert.converters.PdfToRtfConverter
import com.pdftools.core.convert.converters.PdfToSvgConverter
import com.pdftools.core.convert.converters.PdfToTextConverter
import com.pdftools.core.convert.converters.PdfToTiffConverter
import com.pdftools.core.convert.converters.PdfToWordConverter
import com.pdftools.core.convert.converters.PdfToXlsxConverter
import com.pdftools.core.convert.converters.PngToPdfConverter
import com.pdftools.core.convert.converters.PowerPointToPdfConverter
import com.pdftools.core.convert.converters.PptToPdfConverter
import com.pdftools.core.convert.converters.PptxToPdfConverter
import com.pdftools.core.convert.converters.PsToPdfConverter
import com.pdftools.core.convert.converters.PubToPdfConverter
import com.pdftools.core.convert.converters.PublisherToPdfConverter
import com.pdftools.core.convert.converters.RtfToPdfConverter
import com.pdftools.core.convert.converters.SvgToJpgConverter
import com.pdftools.core.convert.converters.SvgToPdfConverter
import com.pdftools.core.convert.converters.SvgToPngConverter
import com.pdftools.core.convert.converters.TextToPdfConverter
import com.pdftools.core.convert.converters.TiffToPdfConverter
import com.pdftools.core.convert.converters.UdfToPdfConverter
import com.pdftools.core.convert.converters.WebpToJpgConverter
import com.pdftools.core.convert.converters.WebpToPdfConverter
import com.pdftools.core.convert.converters.WebpToPngConverter
import com.pdftools.core.convert.converters.WordToPdfConverter
import com.pdftools.core.convert.converters.XlsToPdfConverter
import com.pdftools.core.convert.converters.XlsxToPdfConverter
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.preferences.UserPreferences
import com.pdftools.core.pdf.PdfWorkspaceManager
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Selects the registered Converter for any Convert-to-PDF, Convert-from-PDF,
 * or Convert-Images tool, defaulting to ON_DEVICE wherever a library exists.
 */
@Singleton
class ConverterRegistry private constructor(
  private val orchestrator: BatchConversionOrchestrator,
  private val workspaceManager: PdfWorkspaceManager?,
  private val serverClient: ServerConversionClient,
  @Suppress("UNUSED_PARAMETER") internalInit: Boolean,
) {
  @Inject
  constructor(
    orchestrator: BatchConversionOrchestrator,
    workspaceManager: PdfWorkspaceManager,
    serverClient: ServerConversionClient,
  ) : this(orchestrator, workspaceManager, serverClient, true)

  /** Convenience constructors for pure-JVM unit tests. */
  constructor() : this(BatchConversionOrchestrator(), null, ServerConversionClient(), true)
  constructor(serverClient: ServerConversionClient) : this(BatchConversionOrchestrator(), null, serverClient, true)

  private val converters: List<Converter> = listOf(
    // Convert to PDF (31 — real Phase 4 implementations)
    ConvertToPdfHubConverter(orchestrator, workspaceManager),
    WordToPdfConverter(orchestrator, workspaceManager),
    PowerPointToPdfConverter(orchestrator, workspaceManager),
    ExcelToPdfConverter(orchestrator, workspaceManager),
    PublisherToPdfConverter(orchestrator, workspaceManager),
    ImagesToPdfConverter(orchestrator, workspaceManager),
    JpgToPdfConverter(orchestrator, workspaceManager),
    PngToPdfConverter(orchestrator, workspaceManager),
    WebpToPdfConverter(orchestrator, workspaceManager),
    HeicToPdfConverter(orchestrator, workspaceManager),
    SvgToPdfConverter(orchestrator, workspaceManager),
    TiffToPdfConverter(orchestrator, workspaceManager),
    DocxToPdfConverter(orchestrator, workspaceManager),
    PptxToPdfConverter(orchestrator, workspaceManager),
    XlsxToPdfConverter(orchestrator, workspaceManager),
    DocToPdfConverter(orchestrator, workspaceManager),
    PptToPdfConverter(orchestrator, workspaceManager),
    XlsToPdfConverter(orchestrator, workspaceManager),
    OdtToPdfConverter(orchestrator, workspaceManager),
    OdgToPdfConverter(orchestrator, workspaceManager),
    OdsToPdfConverter(orchestrator, workspaceManager),
    OdpToPdfConverter(orchestrator, workspaceManager),
    TextToPdfConverter(orchestrator, workspaceManager),
    RtfToPdfConverter(orchestrator, workspaceManager),
    EpubToPdfConverter(orchestrator, workspaceManager),
    PsToPdfConverter(orchestrator, workspaceManager),
    MarkdownToPdfConverter(orchestrator, workspaceManager),
    PubToPdfConverter(orchestrator, workspaceManager),
    UdfToPdfConverter(orchestrator, workspaceManager),
    OfdToPdfConverter(orchestrator, workspaceManager),
    EmlToPdfConverter(orchestrator, workspaceManager),

    // Convert from PDF (21 — real Phase 5 implementations)
    ConvertFromPdfHubConverter(orchestrator, workspaceManager),
    PdfToWordConverter(orchestrator, workspaceManager),
    PdfToPowerPointConverter(orchestrator, workspaceManager),
    PdfToExcelConverter(orchestrator, workspaceManager),
    PdfToImagesConverter(orchestrator, workspaceManager),
    PdfToJpgConverter(orchestrator, workspaceManager),
    PdfToPngConverter(orchestrator, workspaceManager),
    PdfToSvgConverter(orchestrator, workspaceManager),
    PdfToTiffConverter(orchestrator, workspaceManager),
    PdfToDocxConverter(orchestrator, workspaceManager),
    PdfToPptxConverter(orchestrator, workspaceManager),
    PdfToXlsxConverter(orchestrator, workspaceManager),
    PdfToOdtConverter(orchestrator, workspaceManager),
    PdfToOdsConverter(orchestrator, workspaceManager),
    PdfToOdpConverter(orchestrator, workspaceManager),
    PdfToTextConverter(orchestrator, workspaceManager),
    PdfToRtfConverter(orchestrator, workspaceManager),
    PdfToEpubConverter(orchestrator, workspaceManager),
    PdfToHtmlConverter(orchestrator, workspaceManager),
    PdfToMarkdownConverter(orchestrator, workspaceManager),
    PdfToPdfAConverter(orchestrator, workspaceManager),

    // Convert images (7 — real Phase 4 implementations)
    CompressImagesConverter(orchestrator, workspaceManager),
    HeicToJpgConverter(orchestrator, workspaceManager),
    HeicToPngConverter(orchestrator, workspaceManager),
    WebpToJpgConverter(orchestrator, workspaceManager),
    WebpToPngConverter(orchestrator, workspaceManager),
    SvgToJpgConverter(orchestrator, workspaceManager),
    SvgToPngConverter(orchestrator, workspaceManager),
  )

  private val byId: Map<String, Converter> = converters.associateBy { it.id }

  fun getAllConverters(): List<Converter> = converters

  fun getConverter(toolId: String): Converter? = byId[toolId]

  /**
   * Resolves a converter for execution taking Settings and optional High-Quality/Retry server flags into account.
   * Returns a [ServerConverter] (`engine = SERVER`) when:
   * - the tool is SERVER-only (PUB, PS, OFD), OR
   * - [preferHighQualityServer] is true (user picked "High quality (server)" or "Retry with server").
   */
  fun resolveForExecution(
    toolId: String,
    preferences: UserPreferences,
    preferHighQualityServer: Boolean = false,
  ): Result<Converter> {
    val converter =
      byId[toolId]
        ?: return Result.failure(ConversionError.UnsupportedFormat(toolId))

    val needsServer = converter.engine == ConverterEngine.SERVER || preferHighQualityServer
    if (needsServer) {
      if (preferences.serverBaseUrl.isBlank()) {
        return Result.failure(
          ConversionError.EngineUnavailable(
            engine = ConverterEngine.SERVER,
            reason = "This format needs the optional conversion server. Configure your server URL in Settings.",
          )
        )
      }
      val serverConverter =
        ServerConverter(
          id = converter.id,
          inputTypes = converter.inputTypes,
          output = converter.output,
          fidelityNote = converter.fidelityNote,
          client = serverClient,
          workspaceManager = workspaceManager,
        )
      return Result.success(serverConverter)
    }
    return Result.success(converter)
  }

  /** Convenience helper returning the resolved Converter directly (using ServerConverter when server-only or opted in). */
  fun resolveForExecution(
    toolId: String,
    preferHighQualityServer: Boolean = false,
  ): Converter? {
    val converter = byId[toolId] ?: return null
    val needsServer = converter.engine == ConverterEngine.SERVER || preferHighQualityServer
    return if (needsServer) {
      ServerConverter(
        id = converter.id,
        inputTypes = converter.inputTypes,
        output = converter.output,
        fidelityNote = converter.fidelityNote,
        client = serverClient,
        workspaceManager = workspaceManager,
      )
    } else {
      converter
    }
  }
}
