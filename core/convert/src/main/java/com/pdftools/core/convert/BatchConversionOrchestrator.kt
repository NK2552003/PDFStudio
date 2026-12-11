package com.pdftools.core.convert

import android.content.Context
import com.pdftools.core.convert.frompdf.FromPdfExecutionDeps
import com.pdftools.core.convert.frompdf.PdfToImageVectorEngines
import com.pdftools.core.convert.frompdf.PdfToMarkupEngines
import com.pdftools.core.convert.frompdf.PdfToOdfEngines
import com.pdftools.core.convert.frompdf.PdfToOfficeEngines
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ocr.UnifiedOcrCoordinator
import com.pdftools.core.pdf.ComposerMetadata
import com.pdftools.core.pdf.OutputWriter
import com.pdftools.core.pdf.PdfComposer
import com.pdftools.core.pdf.ToolExecutionResult
import com.pdftools.core.pdf.usecase.PdfToPdfAUseCase
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.multipdf.PDFMergerUtility
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.jsoup.Jsoup
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

data class BatchInputFile(
  val file: File,
  val displayName: String,
  val mimeType: String,
)

data class SingleConversionOutput(
  val outputFile: File,
  val mimeType: String,
  val stats: ConversionSummaryStats? = null,
)

/**
 * Unified execution engine for all Phase 4 (Convert to PDF & Convert Images) and
 * Phase 5 (Convert from PDF) single and batch conversions.
 * Supports real progress reporting per page, cooperative cancellation, batch-to-single-PDF merging,
 * ZIP packaging when >1 file results, OCR fallback, structured conversion stats, and
 * optional "Retry with server" fallback.
 */
@Singleton
class BatchConversionOrchestrator {
  private val context: Context?
  private val serverClient: ServerConversionClient
  private val ocrCoordinator: UnifiedOcrCoordinator?
  private val pdfToPdfAUseCase: PdfToPdfAUseCase

  @Inject
  constructor(
    @ApplicationContext context: Context,
    serverClient: ServerConversionClient,
    ocrCoordinator: UnifiedOcrCoordinator,
    pdfToPdfAUseCase: PdfToPdfAUseCase,
  ) {
    this.context = context
    this.serverClient = serverClient
    this.ocrCoordinator = ocrCoordinator
    this.pdfToPdfAUseCase = pdfToPdfAUseCase
  }

  constructor() {
    this.context = null
    this.serverClient = ServerConversionClient()
    this.ocrCoordinator = null
    this.pdfToPdfAUseCase = PdfToPdfAUseCase()
  }

  suspend fun convertSingleFile(
    toolId: String,
    inputFile: File,
    displayName: String,
    mimeType: String,
    outputFile: File,
    options: ConvertOptions = ConvertOptions(),
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): Result<Pair<File, String>> =
    convertSingleFileWithStats(
      toolId = toolId,
      inputFile = inputFile,
      displayName = displayName,
      mimeType = mimeType,
      outputFile = outputFile,
      tempDir = outputFile.parentFile ?: File(System.getProperty("java.io.tmpdir") ?: "."),
      options = options,
      customDeps = null,
      onProgress = onProgress,
      isCancelled = isCancelled,
    ).map { it.outputFile to it.mimeType }

  suspend fun convertSingleFileWithStats(
    toolId: String,
    inputFile: File,
    displayName: String,
    mimeType: String,
    outputFile: File,
    tempDir: File = outputFile.parentFile ?: File(System.getProperty("java.io.tmpdir") ?: "."),
    options: ConvertOptions = ConvertOptions(),
    customDeps: FromPdfExecutionDeps? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): Result<SingleConversionOutput> =
    withContext(Dispatchers.IO) {
      if (isCancelled()) return@withContext Result.failure(ConversionError.ConversionFailed("Cancelled"))

      val ext = DocumentFormatDetector.detectExtension(displayName, mimeType)

      val resolvedToolId =
        when (toolId) {
          ToolIds.CONVERT_FROM_PDF_HUB ->
            options.targetToolId.ifBlank { ToolIds.PDF_TO_DOCX }
          ToolIds.CONVERT_TO_PDF_HUB ->
            DocumentFormatDetector.detectConvertToPdfToolId(displayName, mimeType)
              ?: return@withContext Result.failure(
                ConversionError.UnsupportedFormat("Cannot auto-detect format for $displayName ($mimeType)")
              )
          ToolIds.PDF_CONVERTER_HUB ->
            if (ext == "pdf" || mimeType.equals("application/pdf", true)) {
              options.targetToolId.ifBlank { ToolIds.PDF_TO_DOCX }
            } else {
              DocumentFormatDetector.detectConvertToPdfToolId(displayName, mimeType)
                ?: return@withContext Result.failure(
                  ConversionError.UnsupportedFormat("Cannot auto-detect format for $displayName ($mimeType)")
                )
            }
          else -> toolId
        }

      // Server fallback or server-only formats
      val isServerOnly =
        resolvedToolId == ToolIds.PUBLISHER_TO_PDF ||
          resolvedToolId == ToolIds.PUB_TO_PDF ||
          resolvedToolId == ToolIds.PS_TO_PDF ||
          resolvedToolId == ToolIds.OFD_TO_PDF

      if (isServerOnly || options.forceServerFallback) {
        val targetExt = targetExtensionForTool(resolvedToolId, inputFile, options)
        val targetMime = targetMimeForExtension(targetExt)
        val host = ServerConversionClient.validateServerUrl(options.serverBaseUrl).getOrNull()?.host
        val serverRes =
          serverClient.convertViaServer(
            serverBaseUrl = options.serverBaseUrl,
            apiToken = options.serverApiToken,
            toolId = resolvedToolId,
            inputFile = inputFile,
            displayName = displayName,
            contentLength = inputFile.length(),
            outputFile = outputFile,
            certPinSha256 = options.serverCertPinSha256,
            waitForWifiOver20Mb = options.waitForWifiOver20Mb,
            existingJobId = options.existingServerJobId,
            onProgress = onProgress,
            isCancelled = isCancelled,
          )
        return@withContext serverRes.map { outFile ->
          SingleConversionOutput(
            outputFile = outFile,
            mimeType = targetMime,
            stats = ConversionSummaryStats(convertedOnServerHost = host),
          )
        }
      }

      val deps = customDeps ?: FromPdfExecutionDeps(ocrCoordinator = ocrCoordinator)

      try {
        val pageSetup = options.toPageSetupConfig()

        val result: SingleConversionOutput =
          when (resolvedToolId) {
            // ================================================================================
            // PHASE 5 — CONVERT FROM PDF (all 20 target tools + hub routed above)
            // ================================================================================
            ToolIds.PDF_TO_WORD, ToolIds.PDF_TO_DOCX -> {
              val res = PdfToOfficeEngines.convertPdfToDocx(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_EXCEL, ToolIds.PDF_TO_XLSX -> {
              val res = PdfToOfficeEngines.convertPdfToXlsx(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_POWERPOINT, ToolIds.PDF_TO_PPTX -> {
              val res = PdfToOfficeEngines.convertPdfToPptx(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_ODT -> {
              val res = PdfToOdfEngines.convertPdfToOdt(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_ODS -> {
              val res = PdfToOdfEngines.convertPdfToOds(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_ODP -> {
              val res = PdfToOdfEngines.convertPdfToOdp(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_TEXT -> {
              val res = PdfToMarkupEngines.convertPdfToText(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_RTF -> {
              val res = PdfToMarkupEngines.convertPdfToRtf(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_HTML -> {
              val res = PdfToMarkupEngines.convertPdfToHtml(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_MARKDOWN -> {
              val res = PdfToMarkupEngines.convertPdfToMarkdown(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_EPUB -> {
              val res = PdfToMarkupEngines.convertPdfToEpub(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_IMAGES -> {
              val res =
                PdfToImageVectorEngines.convertPdfToImages(
                  inputFile = inputFile,
                  outputFile = outputFile,
                  tempDir = tempDir,
                  format = options.imageExportFormat,
                  options = options,
                  deps = deps,
                  onProgress = onProgress,
                  isCancelled = isCancelled,
                )
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_JPG -> {
              val res =
                PdfToImageVectorEngines.convertPdfToImages(
                  inputFile = inputFile,
                  outputFile = outputFile,
                  tempDir = tempDir,
                  format = PdfImageExportFormat.JPG,
                  options = options,
                  deps = deps,
                  onProgress = onProgress,
                  isCancelled = isCancelled,
                )
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_PNG -> {
              val res =
                PdfToImageVectorEngines.convertPdfToImages(
                  inputFile = inputFile,
                  outputFile = outputFile,
                  tempDir = tempDir,
                  format = PdfImageExportFormat.PNG,
                  options = options,
                  deps = deps,
                  onProgress = onProgress,
                  isCancelled = isCancelled,
                )
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_TIFF -> {
              val res = PdfToImageVectorEngines.convertPdfToTiff(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_SVG -> {
              val res = PdfToImageVectorEngines.convertPdfToSvg(inputFile, outputFile, tempDir, options, deps, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }
            ToolIds.PDF_TO_PDFA -> {
              val res = PdfToImageVectorEngines.convertPdfToPdfA(inputFile, outputFile, options, pdfToPdfAUseCase, onProgress, isCancelled)
              SingleConversionOutput(res.outputFile, res.mimeType, res.stats)
            }

            // ================================================================================
            // PHASE 4 — CONVERT TO PDF & CONVERT IMAGES
            // ================================================================================
            ToolIds.DOCX_TO_PDF -> {
              OfficeToPdfEngines.convertDocxToPdf(inputFile, outputFile, pageSetup, context, onProgress, isCancelled)
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.DOC_TO_PDF -> {
              OfficeToPdfEngines.convertDocToPdf(inputFile, outputFile, pageSetup, context, onProgress, isCancelled)
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.WORD_TO_PDF -> {
              if (ext == "doc") {
                OfficeToPdfEngines.convertDocToPdf(inputFile, outputFile, pageSetup, context, onProgress, isCancelled)
              } else {
                OfficeToPdfEngines.convertDocxToPdf(inputFile, outputFile, pageSetup, context, onProgress, isCancelled)
              }
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.XLSX_TO_PDF -> {
              OfficeToPdfEngines.convertSpreadsheetToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                isLegacyXls = false,
                options =
                  SpreadsheetConvertOptions(
                    pageSetup = pageSetup,
                    selectedSheetIndices = options.selectedSheetIndices,
                    usePrintArea = options.usePrintArea,
                    fitToWidth = options.fitToWidth,
                    showGridLines = options.showGridLines,
                    repeatHeaderRow = options.repeatHeaderRow,
                  ),
                context = context,
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.XLS_TO_PDF -> {
              OfficeToPdfEngines.convertSpreadsheetToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                isLegacyXls = true,
                options =
                  SpreadsheetConvertOptions(
                    pageSetup = pageSetup,
                    selectedSheetIndices = options.selectedSheetIndices,
                    usePrintArea = options.usePrintArea,
                    fitToWidth = options.fitToWidth,
                    showGridLines = options.showGridLines,
                    repeatHeaderRow = options.repeatHeaderRow,
                  ),
                context = context,
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.EXCEL_TO_PDF -> {
              OfficeToPdfEngines.convertSpreadsheetToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                isLegacyXls = ext == "xls",
                options =
                  SpreadsheetConvertOptions(
                    pageSetup = pageSetup,
                    selectedSheetIndices = options.selectedSheetIndices,
                    usePrintArea = options.usePrintArea,
                    fitToWidth = options.fitToWidth,
                    showGridLines = options.showGridLines,
                    repeatHeaderRow = options.repeatHeaderRow,
                  ),
                context = context,
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.PPTX_TO_PDF -> {
              OfficeToPdfEngines.convertPresentationToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                isLegacyPpt = false,
                options = PresentationConvertOptions(pageSetup = pageSetup, layoutMode = options.slideLayoutMode),
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.PPT_TO_PDF -> {
              OfficeToPdfEngines.convertPresentationToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                isLegacyPpt = true,
                options = PresentationConvertOptions(pageSetup = pageSetup, layoutMode = options.slideLayoutMode),
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.POWERPOINT_TO_PDF -> {
              OfficeToPdfEngines.convertPresentationToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                isLegacyPpt = ext == "ppt",
                options = PresentationConvertOptions(pageSetup = pageSetup, layoutMode = options.slideLayoutMode),
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.ODT_TO_PDF, ToolIds.ODS_TO_PDF, ToolIds.ODP_TO_PDF, ToolIds.ODG_TO_PDF -> {
              MarkupEbookEmailEngines.convertOdfToPdf(inputFile, outputFile, pageSetup, context, onProgress, isCancelled)
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.TEXT_TO_PDF -> {
              MarkupEbookEmailEngines.convertTextToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                options = TextConvertOptions(pageSetup = pageSetup, monospace = options.monospaceText, fontSize = options.textFontSizePt),
                context = context,
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.RTF_TO_PDF -> {
              MarkupEbookEmailEngines.convertRtfToPdf(inputFile, outputFile, pageSetup, context, onProgress)
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.MARKDOWN_TO_PDF -> {
              if (ext == "html") {
                convertHtmlFileToPdf(inputFile, outputFile, pageSetup, onProgress)
              } else {
                MarkupEbookEmailEngines.convertMarkdownToPdf(
                  inputFile = inputFile,
                  outputFile = outputFile,
                  options = MarkdownConvertOptions(pageSetup = pageSetup, theme = options.markdownTheme),
                  context = context,
                  onProgress = onProgress,
                )
              }
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.EPUB_TO_PDF -> {
              MarkupEbookEmailEngines.convertEpubToPdf(inputFile, outputFile, pageSetup, context, onProgress, isCancelled)
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.EML_TO_PDF -> {
              MarkupEbookEmailEngines.convertEmlToPdf(
                inputFile = inputFile,
                outputFile = outputFile,
                options = EmlConvertOptions(pageSetup = pageSetup, appendAttachmentsAsPages = options.appendEmlAttachments),
                context = context,
                onProgress = onProgress,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.UDF_TO_PDF -> {
              MarkupEbookEmailEngines.convertUdfToPdf(inputFile, outputFile, pageSetup, context, onProgress)
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.IMAGES_TO_PDF,
            ToolIds.JPG_TO_PDF,
            ToolIds.PNG_TO_PDF,
            ToolIds.WEBP_TO_PDF,
            ToolIds.HEIC_TO_PDF,
            ToolIds.SVG_TO_PDF,
            ToolIds.TIFF_TO_PDF -> {
              ImageConversionEngine.imagesToPdf(
                inputs = listOf(ImagePageInput(file = inputFile, displayName = displayName)),
                outputFile = outputFile,
                config =
                  ImagesToPdfConfig(
                    pageSetup = pageSetup,
                    imagesPerPage = options.imagesPerPage,
                    svgScaleFactor = options.svgScaleFactor,
                    metadata = ComposerMetadata(title = displayName.substringBeforeLast('.')),
                  ),
                context = context,
                onProgress = onProgress,
                isCancelled = isCancelled,
              )
              SingleConversionOutput(outputFile, "application/pdf")
            }
            ToolIds.COMPRESS_IMAGES -> {
              onProgress(0.25f, "Compressing $displayName…")
              val metrics =
                ImageConversionEngine.compressImage(
                  inputFile = inputFile,
                  outputFile = outputFile,
                  config =
                    ImageCompressConfig(
                      quality = options.imageQuality,
                      maxDimensionPx = options.maxResizeDimensionPx,
                      targetFileSizeKb = options.targetFileSizeKb,
                      outputFormat = options.targetImageFormat,
                      stripExif = options.stripExif,
                    ),
                )
              onProgress(1f, "Done")
              SingleConversionOutput(metrics.outputFile, metrics.mimeType)
            }
            ToolIds.HEIC_TO_JPG, ToolIds.WEBP_TO_JPG, ToolIds.SVG_TO_JPG -> {
              onProgress(0.25f, "Converting $displayName to JPG…")
              val metrics =
                ImageConversionEngine.convertImage(
                  inputFile = inputFile,
                  outputFile = outputFile,
                  config =
                    ImageConvertConfig(
                      targetFormat = TargetImageFormat.JPEG,
                      quality = options.imageQuality,
                      maxDimensionPx = options.maxResizeDimensionPx,
                      backgroundRgb = options.backgroundRgb,
                      svgScaleFactor = options.svgScaleFactor,
                      preserveExif = options.preserveExif,
                    ),
                )
              onProgress(1f, "Done")
              SingleConversionOutput(metrics.outputFile, "image/jpeg")
            }
            ToolIds.HEIC_TO_PNG, ToolIds.WEBP_TO_PNG, ToolIds.SVG_TO_PNG -> {
              onProgress(0.25f, "Converting $displayName to PNG…")
              val metrics =
                ImageConversionEngine.convertImage(
                  inputFile = inputFile,
                  outputFile = outputFile,
                  config =
                    ImageConvertConfig(
                      targetFormat = TargetImageFormat.PNG,
                      quality = 100,
                      maxDimensionPx = options.maxResizeDimensionPx,
                      backgroundRgb = options.backgroundRgb,
                      svgScaleFactor = options.svgScaleFactor,
                      preserveExif = false,
                    ),
                )
              onProgress(1f, "Done")
              SingleConversionOutput(metrics.outputFile, "image/png")
            }
            else -> throw ConversionError.UnsupportedFormat("Unsupported tool: $resolvedToolId")
          }

        // If an engine emitted a ZIP sibling file instead of the placeholder target file, clean up unused placeholder
        if (result.outputFile != outputFile && outputFile.exists() && outputFile.length() == 0L) {
          runCatching { outputFile.delete() }
        }
        Result.success(result)
      } catch (ce: CancellationException) {
        Result.failure(ConversionError.ConversionFailed("Conversion cancelled.", ce))
      } catch (e: Exception) {
        Result.failure(
          if (e is ConversionError) e
          else ConversionError.ConversionFailed(e.message ?: "Conversion failed for $resolvedToolId", e)
        )
      }
    }

  /**
   * Executes a single or batch conversion (1 or N files), supporting:
   * - Single-file direct output (or ZIP when a single PDF exports multiple images/SVGs/HTML assets)
   * - Multi-image single PDF creation when tool is image-to-PDF and mergeBatchIntoSinglePdf = true
   * - Multi-document merge into one PDF when mergeBatchIntoSinglePdf = true
   * - Automatic ZIP packaging when >1 output files result
   * - Structured [ConversionSummaryStats] merged across every file in the batch
   */
  suspend fun executeBatch(
    toolId: String,
    inputs: List<BatchInputFile>,
    outputDir: File,
    tempDir: File,
    options: ConvertOptions = ConvertOptions(),
    customDeps: FromPdfExecutionDeps? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): ToolExecutionResult =
    withContext(Dispatchers.IO) {
      if (inputs.isEmpty()) {
        return@withContext ToolExecutionResult.Error("Select at least one file to convert.")
      }
      val beforeBytes = inputs.sumOf { it.file.length() }
      val scratchOutputs = mutableListOf<File>()

      try {
        // Fast path: batch images into one PDF with N-per-page layout support
        val isImageToPdfTool =
          toolId in setOf(
            ToolIds.IMAGES_TO_PDF,
            ToolIds.JPG_TO_PDF,
            ToolIds.PNG_TO_PDF,
            ToolIds.WEBP_TO_PDF,
            ToolIds.HEIC_TO_PDF,
            ToolIds.SVG_TO_PDF,
            ToolIds.TIFF_TO_PDF,
          )

        if (isImageToPdfTool && (inputs.size == 1 || options.mergeBatchIntoSinglePdf)) {
          val outName =
            if (options.outputFileName.isNotBlank()) "${options.outputFileName.substringBeforeLast('.')}.pdf"
            else if (inputs.size == 1) "${inputs.first().displayName.substringBeforeLast('.')}.pdf"
            else "images_${inputs.size}_pages.pdf"
          val outFile = createUniqueFile(outputDir, outName)
          ImageConversionEngine.imagesToPdf(
            inputs = inputs.map { ImagePageInput(file = it.file, displayName = it.displayName) },
            outputFile = outFile,
            config =
              ImagesToPdfConfig(
                pageSetup = options.toPageSetupConfig(),
                imagesPerPage = options.imagesPerPage,
                svgScaleFactor = options.svgScaleFactor,
                metadata = ComposerMetadata(title = outFile.nameWithoutExtension),
              ),
            context = context,
            onProgress = onProgress,
            isCancelled = isCancelled,
          )
          return@withContext ToolExecutionResult.Success(
            outputFiles = listOf(outFile),
            primaryMimeType = "application/pdf",
            summary = "Converted ${inputs.size} image(s) to PDF",
            beforeSizeBytes = beforeBytes,
            afterSizeBytes = outFile.length(),
          )
        }

        // Convert each file individually
        val produced = mutableListOf<SingleConversionOutput>()
        val total = inputs.size
        var combinedStats: ConversionSummaryStats? = null

        for ((index, item) in inputs.withIndex()) {
          if (isCancelled()) {
            return@withContext ToolExecutionResult.Error("Conversion cancelled.")
          }
          val baseFraction = index.toFloat() / total.toFloat()
          val slice = 1f / total.toFloat()
          val effectiveTool =
            if (toolId == ToolIds.CONVERT_FROM_PDF_HUB || (toolId == ToolIds.PDF_CONVERTER_HUB && item.displayName.endsWith(".pdf", true))) {
              options.targetToolId.ifBlank { ToolIds.PDF_TO_DOCX }
            } else {
              toolId
            }
          val ext = targetExtensionForTool(effectiveTool, item.file, options)
          val baseName =
            if (total == 1 && options.outputFileName.isNotBlank()) {
              options.outputFileName.substringBeforeLast('.')
            } else {
              item.displayName.substringBeforeLast('.').ifBlank { "converted_${index + 1}" }
            }
          val targetDir =
            if (total == 1) outputDir
            else File(tempDir, "batch_${System.currentTimeMillis()}").apply { mkdirs() }
          val targetFile = createUniqueFile(targetDir, "$baseName.$ext")
          if (total > 1) scratchOutputs.add(targetFile)

          val singleRes =
            convertSingleFileWithStats(
              toolId = toolId,
              inputFile = item.file,
              displayName = item.displayName,
              mimeType = item.mimeType,
              outputFile = targetFile,
              tempDir = tempDir,
              options = options,
              customDeps = customDeps,
              onProgress = { subP, msg ->
                val overall = (baseFraction + subP * slice * 0.9f).coerceIn(0f, 0.95f)
                val prefix = if (total > 1) "[${index + 1}/$total] " else ""
                onProgress(overall, "$prefix$msg")
              },
              isCancelled = isCancelled,
            )

          if (singleRes.isFailure) {
            val err = singleRes.exceptionOrNull()
            return@withContext ToolExecutionResult.Error(
              message = err?.message ?: "Failed to convert ${item.displayName}",
              cause = err,
            )
          }
          val output = singleRes.getOrThrow()
          if (total > 1 && output.outputFile != targetFile) {
            scratchOutputs.add(output.outputFile)
          }
          produced.add(output)
          output.stats?.let { st ->
            combinedStats = combinedStats?.merge(st) ?: st
          }
        }

        // Single output file
        if (produced.size == 1) {
          val out = produced.first()
          onProgress(1f, "Done")
          val headline = "Converted ${inputs.first().displayName}"
          val summary = combinedStats?.formatSummaryLine(headline) ?: headline
          return@withContext ToolExecutionResult.Success(
            outputFiles = listOf(out.outputFile),
            primaryMimeType = out.mimeType,
            summary = summary,
            beforeSizeBytes = beforeBytes,
            afterSizeBytes = out.outputFile.length(),
          )
        }

        // Batch of PDFs merged into a single PDF
        val allPdfs = produced.all { it.mimeType == "application/pdf" }
        if (allPdfs && options.mergeBatchIntoSinglePdf) {
          onProgress(0.94f, "Merging ${produced.size} PDFs…")
          val mergedName =
            if (options.outputFileName.isNotBlank()) "${options.outputFileName.substringBeforeLast('.')}.pdf"
            else "converted_merged_${produced.size}.pdf"
          val mergedFile = createUniqueFile(outputDir, mergedName)
          val merger = PDFMergerUtility()
          produced.forEach { merger.addSource(it.outputFile) }
          merger.destinationFileName = mergedFile.absolutePath
          merger.mergeDocuments(MemoryUsageSetting.setupTempFileOnly())
          onProgress(1f, "Done")
          val headline = "Converted and merged ${produced.size} files into 1 PDF"
          return@withContext ToolExecutionResult.Success(
            outputFiles = listOf(mergedFile),
            primaryMimeType = "application/pdf",
            summary = combinedStats?.formatSummaryLine(headline) ?: headline,
            beforeSizeBytes = beforeBytes,
            afterSizeBytes = mergedFile.length(),
          )
        }

        // Multiple outputs -> package into a ZIP archive
        onProgress(0.95f, "Packaging ${produced.size} files into ZIP…")
        val zipName =
          if (options.outputFileName.isNotBlank()) "${options.outputFileName.substringBeforeLast('.')}.zip"
          else "converted_${produced.size}_files.zip"
        val zipFile = createUniqueFile(outputDir, zipName)
        OutputWriter.zipFiles(produced.map { it.outputFile }, zipFile)
        onProgress(1f, "Done")
        val headline = "Converted ${produced.size} files (bundled as ZIP)"
        ToolExecutionResult.Success(
          outputFiles = listOf(zipFile),
          primaryMimeType = "application/zip",
          summary = combinedStats?.formatSummaryLine(headline) ?: headline,
          beforeSizeBytes = beforeBytes,
          afterSizeBytes = zipFile.length(),
        )
      } catch (e: Exception) {
        ToolExecutionResult.Error(
          message = e.message ?: "Conversion failed.",
          cause = e,
        )
      } finally {
        scratchOutputs.forEach { f ->
          runCatching { if (f.exists()) f.delete() }
        }
      }
    }

  private suspend fun convertHtmlFileToPdf(
    inputFile: File,
    outputFile: File,
    pageSetup: com.pdftools.core.pdf.PageSetupConfig,
    onProgress: suspend (Float, String) -> Unit,
  ) {
    onProgress(0.25f, "Parsing HTML document…")
    val decoded = TextEncodingDetector.decode(inputFile.readBytes())
    val doc = Jsoup.parse(decoded.text)
    PdfComposer(
      setup = pageSetup,
      metadata = ComposerMetadata(title = doc.title().ifBlank { inputFile.nameWithoutExtension }),
      context = context,
    ).use { composer ->
      if (doc.title().isNotBlank()) composer.addHeading(doc.title(), level = 1, addBookmark = true)
      doc.body()?.text()?.split("\n")?.filter { it.isNotBlank() }?.forEach { line ->
        composer.addParagraph(line)
      }
      composer.saveTo(outputFile)
    }
    onProgress(1f, "Done")
  }

  fun targetExtensionForTool(toolId: String, inputFile: File, options: ConvertOptions): String =
    when (toolId) {
      ToolIds.CONVERT_FROM_PDF_HUB ->
        targetExtensionForTool(options.targetToolId.ifBlank { ToolIds.PDF_TO_DOCX }, inputFile, options)
      ToolIds.PDF_TO_WORD, ToolIds.PDF_TO_DOCX -> "docx"
      ToolIds.PDF_TO_EXCEL, ToolIds.PDF_TO_XLSX -> "xlsx"
      ToolIds.PDF_TO_POWERPOINT, ToolIds.PDF_TO_PPTX -> "pptx"
      ToolIds.PDF_TO_ODT -> "odt"
      ToolIds.PDF_TO_ODS -> "ods"
      ToolIds.PDF_TO_ODP -> "odp"
      ToolIds.PDF_TO_TEXT -> "txt"
      ToolIds.PDF_TO_RTF -> "rtf"
      ToolIds.PDF_TO_HTML -> if (options.htmlSingleFile) "html" else "zip"
      ToolIds.PDF_TO_MARKDOWN -> "md"
      ToolIds.PDF_TO_EPUB -> "epub"
      ToolIds.PDF_TO_IMAGES -> options.imageExportFormat.extension
      ToolIds.PDF_TO_JPG -> "jpg"
      ToolIds.PDF_TO_PNG -> "png"
      ToolIds.PDF_TO_TIFF -> if (options.tiffMultiPage) "tiff" else "zip"
      ToolIds.PDF_TO_SVG -> "svg"
      ToolIds.PDF_TO_PDFA -> "pdf"
      ToolIds.COMPRESS_IMAGES ->
        when (options.targetImageFormat) {
          TargetImageFormat.KEEP -> {
            when (ImageFormatDetector.detect(inputFile)) {
              DetectedImageFormat.PNG -> "png"
              DetectedImageFormat.WEBP -> "webp"
              else -> "jpg"
            }
          }
          else -> options.targetImageFormat.extension
        }
      ToolIds.HEIC_TO_JPG, ToolIds.WEBP_TO_JPG, ToolIds.SVG_TO_JPG -> "jpg"
      ToolIds.HEIC_TO_PNG, ToolIds.WEBP_TO_PNG, ToolIds.SVG_TO_PNG -> "png"
      else -> "pdf"
    }

  private fun targetMimeForExtension(ext: String): String =
    when (ext.lowercase()) {
      "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
      "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
      "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
      "odt" -> "application/vnd.oasis.opendocument.text"
      "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
      "odp" -> "application/vnd.oasis.opendocument.presentation"
      "txt" -> "text/plain"
      "rtf" -> "application/rtf"
      "html" -> "text/html"
      "md" -> "text/markdown"
      "epub" -> "application/epub+zip"
      "jpg", "jpeg" -> "image/jpeg"
      "png" -> "image/png"
      "webp" -> "image/webp"
      "tiff", "tif" -> "image/tiff"
      "svg" -> "image/svg+xml"
      "zip" -> "application/zip"
      else -> "application/pdf"
    }

  private fun createUniqueFile(dir: File, fileName: String): File {
    dir.mkdirs()
    val dot = fileName.lastIndexOf('.')
    val rawBase = if (dot > 0) fileName.substring(0, dot) else fileName
    val ext = if (dot > 0) fileName.substring(dot + 1) else "pdf"
    val safeBase = rawBase.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "output" }
    var candidate = File(dir, "$safeBase.$ext")
    var idx = 1
    while (candidate.exists()) {
      candidate = File(dir, "${safeBase}_$idx.$ext")
      idx++
    }
    return candidate
  }
}
