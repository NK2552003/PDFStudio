package com.pdftools.core.convert

import android.net.Uri
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.pdf.ComposerFitMode
import com.pdftools.core.pdf.ComposerOrientation
import com.pdftools.core.pdf.ComposerPageSize
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.usecase.PdfALevel

enum class MimeType(val value: String, val extension: String) {
  PDF("application/pdf", "pdf"),
  PDF_A("application/pdf", "pdf"),
  JPG("image/jpeg", "jpg"),
  PNG("image/png", "png"),
  WEBP("image/webp", "webp"),
  HEIC("image/heic", "heic"),
  SVG("image/svg+xml", "svg"),
  TIFF("image/tiff", "tiff"),
  GIF("image/gif", "gif"),
  DOC("application/msword", "doc"),
  DOCX("application/vnd.openxmlformats-officedocument.wordprocessingml.document", "docx"),
  XLS("application/vnd.ms-excel", "xls"),
  XLSX("application/vnd.openxmlformats-officedocument.spreadsheetml.sheet", "xlsx"),
  PPT("application/vnd.ms-powerpoint", "ppt"),
  PPTX("application/vnd.openxmlformats-officedocument.presentationml.presentation", "pptx"),
  ODT("application/vnd.oasis.opendocument.text", "odt"),
  ODS("application/vnd.oasis.opendocument.spreadsheet", "ods"),
  ODP("application/vnd.oasis.opendocument.presentation", "odp"),
  ODG("application/vnd.oasis.opendocument.graphics", "odg"),
  TXT("text/plain", "txt"),
  RTF("application/rtf", "rtf"),
  MARKDOWN("text/markdown", "md"),
  HTML("text/html", "html"),
  EPUB("application/epub+zip", "epub"),
  EML("message/rfc822", "eml"),
  PS("application/postscript", "ps"),
  PUB("application/x-mspublisher", "pub"),
  UDF("application/octet-stream", "udf"),
  OFD("application/ofd", "ofd"),
  ZIP("application/zip", "zip"),
  ANY("*/*", "bin"),
}

enum class PageSizePreset { A4, A3, A5, LETTER, LEGAL, FIT_CONTENT, CUSTOM }

enum class PageOrientation { PORTRAIT, LANDSCAPE, AUTO }

// Phase 5 Convert-from-PDF option enums
enum class WordLayoutMode(val label: String) {
  FLOWING("Flowing text"),
  EXACT("Exact layout"),
}

enum class ExcelSheetMode(val label: String) {
  ONE_PER_TABLE("One sheet per table"),
  ONE_PER_PAGE("One sheet per page"),
}

enum class PptConvertMode(val label: String) {
  EDITABLE("Editable"),
  IMAGE_WITH_TEXT("Image + search layer"),
}

enum class TextLayoutMode(val label: String) {
  READING_ORDER("Reading order"),
  PRESERVE_LAYOUT("Preserve layout"),
}

enum class HtmlExportTheme(val label: String) {
  CLEAN("Clean Sans"),
  SERIF("Editorial Serif"),
  DARK("Dark Mode"),
}

enum class PdfImageExportFormat(val label: String, val extension: String, val mime: String) {
  PNG("PNG", "png", "image/png"),
  JPG("JPG", "jpg", "image/jpeg"),
}

enum class TiffCompressionMode(val label: String) {
  NONE("None"),
  LZW("LZW (Lossless)"),
  JPEG("JPEG"),
  CCITT_BW("B&W Scan"),
}

/**
 * Structured summary returned by every Phase 5 Convert-from-PDF engine and displayed on the Result screen.
 */
data class ConversionSummaryStats(
  val pagesConverted: Int = 0,
  val pagesOcrd: Int = 0,
  val tablesFound: Int = 0,
  val imagesExported: Int = 0,
  val warnings: List<String> = emptyList(),
  val convertedOnServerHost: String? = null,
) {
  fun merge(other: ConversionSummaryStats): ConversionSummaryStats =
    ConversionSummaryStats(
      pagesConverted = pagesConverted + other.pagesConverted,
      pagesOcrd = pagesOcrd + other.pagesOcrd,
      tablesFound = tablesFound + other.tablesFound,
      imagesExported = imagesExported + other.imagesExported,
      warnings = (warnings + other.warnings).distinct(),
      convertedOnServerHost = convertedOnServerHost ?: other.convertedOnServerHost,
    )

  fun formatSummaryLine(headline: String): String {
    val parts = mutableListOf<String>()
    if (!convertedOnServerHost.isNullOrBlank()) parts.add("Converted on $convertedOnServerHost")
    if (pagesConverted > 0) parts.add("$pagesConverted page(s)")
    if (pagesOcrd > 0) parts.add("$pagesOcrd OCR'd")
    if (tablesFound > 0) parts.add("$tablesFound table(s)")
    if (imagesExported > 0) parts.add("$imagesExported image(s)")
    val metrics = if (parts.isEmpty()) headline else "$headline • ${parts.joinToString(" · ")}"
    return if (warnings.isEmpty()) {
      metrics
    } else {
      "$metrics\nWarnings: ${warnings.joinToString("; ")}"
    }
  }
}

data class ConvertOptions(
  val pageSize: PageSizePreset = PageSizePreset.A4,
  val orientation: PageOrientation = PageOrientation.PORTRAIT,
  val marginMm: Float = 12f,
  val customWidthMm: Float = 210f,
  val customHeightMm: Float = 297f,
  val fitMode: ComposerFitMode = ComposerFitMode.FIT,
  val imageQuality: Int = 85,
  val dpi: Int = 150,
  val pageRange: String = "",
  val ocrForScans: Boolean = false,
  val detectTables: Boolean = true,
  val maxResizeDimensionPx: Int? = null,
  val bundleAsZip: Boolean = false,
  val serverBaseUrl: String = "",
  // Phase 4 format-specific options
  val showPageNumbers: Boolean = false,
  val showGridLines: Boolean = true,
  val repeatHeaderRow: Boolean = true,
  val fitToWidth: Boolean = true,
  val usePrintArea: Boolean = true,
  val selectedSheetIndices: Set<Int> = emptySet(),
  val slideLayoutMode: SlideLayoutMode = SlideLayoutMode.ONE_PER_PAGE,
  val monospaceText: Boolean = true,
  val textFontSizePt: Float = 10.5f,
  val markdownTheme: MarkdownTheme = MarkdownTheme.GITHUB,
  val appendEmlAttachments: Boolean = false,
  val imagesPerPage: Int = 1,
  val svgScaleFactor: Float = 2f,
  val backgroundRgb: Int = 0xFFFFFF,
  val targetImageFormat: TargetImageFormat = TargetImageFormat.KEEP,
  val targetFileSizeKb: Int? = null,
  val stripExif: Boolean = true,
  val preserveExif: Boolean = true,
  val mergeBatchIntoSinglePdf: Boolean = false,
  val forceServerFallback: Boolean = false,
  // Phase 9 Conversion Server options
  val serverApiToken: String = "",
  val serverCertPinSha256: String = "",
  val waitForWifiOver20Mb: Boolean = true,
  val existingServerJobId: String? = null,
  // Phase 5 Convert-from-PDF options
  val password: String = "",
  val outputFileName: String = "",
  val targetToolId: String = "",
  val ocrLanguage: String = "eng",
  val ocrUseTesseract: Boolean = false,
  val ocrDpi: Int = 200,
  val ocrDeskew: Boolean = false,
  val wordLayoutMode: WordLayoutMode = WordLayoutMode.FLOWING,
  val includeScanBackgroundInWord: Boolean = false,
  val excelSheetMode: ExcelSheetMode = ExcelSheetMode.ONE_PER_TABLE,
  val excelIncludeNonTableText: Boolean = true,
  val excludedTableIds: Set<String> = emptySet(),
  val pptMode: PptConvertMode = PptConvertMode.EDITABLE,
  val textLayoutMode: TextLayoutMode = TextLayoutMode.READING_ORDER,
  val textIncludePageSeparators: Boolean = true,
  val htmlSingleFile: Boolean = true,
  val htmlTheme: HtmlExportTheme = HtmlExportTheme.CLEAN,
  val imageExportFormat: PdfImageExportFormat = PdfImageExportFormat.PNG,
  val imageTransparentBg: Boolean = false,
  val imageGrayscale: Boolean = false,
  val imageCombineLong: Boolean = false,
  val tiffMultiPage: Boolean = true,
  val tiffCompression: TiffCompressionMode = TiffCompressionMode.LZW,
  val svgTextAsText: Boolean = true,
  val pdfALevel: PdfALevel = PdfALevel.PDFA_2B,
) {
  fun toPageSetupConfig(): PageSetupConfig {
    val composerSize =
      when (pageSize) {
        PageSizePreset.A4 -> ComposerPageSize.A4
        PageSizePreset.A3 -> ComposerPageSize.A3
        PageSizePreset.A5 -> ComposerPageSize.A5
        PageSizePreset.LETTER -> ComposerPageSize.LETTER
        PageSizePreset.LEGAL -> ComposerPageSize.LEGAL
        PageSizePreset.FIT_CONTENT -> ComposerPageSize.A4
        PageSizePreset.CUSTOM -> ComposerPageSize.CUSTOM
      }
    val composerOrientation =
      when (orientation) {
        PageOrientation.PORTRAIT -> ComposerOrientation.PORTRAIT
        PageOrientation.LANDSCAPE -> ComposerOrientation.LANDSCAPE
        PageOrientation.AUTO -> ComposerOrientation.AUTO
      }
    return PageSetupConfig(
      pageSize = composerSize,
      orientation = composerOrientation,
      customWidthMm = customWidthMm,
      customHeightMm = customHeightMm,
      marginTopMm = marginMm,
      marginBottomMm = marginMm,
      marginLeftMm = marginMm,
      marginRightMm = marginMm,
      fitMode = fitMode,
      imageQuality = imageQuality,
      showPageNumbers = showPageNumbers,
    )
  }

  companion object {
    fun fromPageSetupConfig(
      config: PageSetupConfig,
      base: ConvertOptions = ConvertOptions(),
    ): ConvertOptions {
      val preset =
        when (config.pageSize) {
          ComposerPageSize.A4 -> PageSizePreset.A4
          ComposerPageSize.A3 -> PageSizePreset.A3
          ComposerPageSize.A5 -> PageSizePreset.A5
          ComposerPageSize.A6 -> PageSizePreset.A5
          ComposerPageSize.LETTER -> PageSizePreset.LETTER
          ComposerPageSize.LEGAL -> PageSizePreset.LEGAL
          ComposerPageSize.CUSTOM -> PageSizePreset.CUSTOM
        }
      val orient =
        when (config.orientation) {
          ComposerOrientation.PORTRAIT -> PageOrientation.PORTRAIT
          ComposerOrientation.LANDSCAPE -> PageOrientation.LANDSCAPE
          ComposerOrientation.AUTO -> PageOrientation.AUTO
        }
      return base.copy(
        pageSize = preset,
        orientation = orient,
        marginMm = config.marginLeftMm,
        customWidthMm = config.customWidthMm,
        customHeightMm = config.customHeightMm,
        fitMode = config.fitMode,
        imageQuality = config.imageQuality,
        showPageNumbers = config.showPageNumbers,
      )
    }
  }
}

sealed class ConversionError(message: String, cause: Throwable? = null) : Exception(message, cause) {
  class NotYetImplemented(val converterId: String) :
    ConversionError("Converter '$converterId' is not yet implemented.")

  class EngineUnavailable(val engine: ConverterEngine, val reason: String) :
    ConversionError("Conversion engine $engine unavailable: $reason")

  class UnsupportedFormat(val mimeType: String) :
    ConversionError("Unsupported format: $mimeType")

  class PasswordRequired(val fileName: String) :
    ConversionError("Password required to open '$fileName'.")

  class ConversionFailed(message: String, cause: Throwable? = null) :
    ConversionError(message, cause)

  class Cancelled(message: String = "Cancelled") :
    ConversionError(message)
}

interface Converter {
  val id: String
  val inputTypes: Set<MimeType>
  val output: MimeType
  val engine: ConverterEngine
  val fidelityNote: String?

  suspend fun convert(
    input: Uri,
    options: ConvertOptions = ConvertOptions(),
    progress: (Float) -> Unit = {},
  ): Result<Uri>
}

abstract class StubConverter(
  override val id: String,
  override val inputTypes: Set<MimeType>,
  override val output: MimeType,
  override val engine: ConverterEngine,
  override val fidelityNote: String? = null,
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
    return Result.failure(ConversionError.NotYetImplemented(id))
  }
}
