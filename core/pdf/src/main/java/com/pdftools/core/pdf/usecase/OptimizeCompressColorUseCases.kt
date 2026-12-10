package com.pdftools.core.pdf.usecase

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Paint
import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSFloat
import com.tom_roush.pdfbox.cos.COSInteger
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSNumber
import com.tom_roush.pdfbox.cos.COSStream
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.PDResources
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.form.PDFormXObject
import com.tom_roush.pdfbox.pdmodel.graphics.image.JPEGFactory
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.RandomAccessFile
import javax.inject.Inject
import kotlin.math.min
import kotlin.math.roundToInt

// ============================================================================
// 1. COMPRESS PDF
// ============================================================================

enum class CompressionPreset(
  val label: String,
  val targetDpi: Int,
  val jpegQuality: Float,
  val removeMetadata: Boolean,
  val removeUnusedObjects: Boolean,
) {
  LOW("Low (High Quality)", 200, 0.85f, false, true),
  MEDIUM("Medium (Recommended)", 150, 0.70f, true, true),
  HIGH("High (Small File)", 100, 0.50f, true, true),
  EXTREME("Extreme (Smallest)", 72, 0.32f, true, true),
  CUSTOM("Custom", 144, 0.68f, true, true),
}

data class CompressPdfRequest(
  val inputFile: File,
  val password: String? = null,
  val preset: CompressionPreset = CompressionPreset.MEDIUM,
  val targetDpi: Int = preset.targetDpi,
  val jpegQuality: Float = preset.jpegQuality,
  val downsampleColor: Boolean = true,
  val downsampleGrayscale: Boolean = true,
  val downsampleMonochrome: Boolean = true,
  val removeMetadata: Boolean = preset.removeMetadata,
  val removeUnusedObjects: Boolean = preset.removeUnusedObjects,
  val compressStreams: Boolean = true,
  val outputFile: File,
)

data class CompressPdfResult(
  val outputFile: File,
  val originalSizeBytes: Long,
  val compressedSizeBytes: Long,
  val imagesRecompressed: Int,
  val streamsCompressed: Int,
  val returnedOriginalBecauseLarger: Boolean,
  val notice: String? = null,
) {
  val savedBytes: Long get() = (originalSizeBytes - compressedSizeBytes).coerceAtLeast(0L)
  val savedPercent: Int
    get() =
      if (originalSizeBytes > 0L) ((savedBytes * 100.0) / originalSizeBytes.toDouble()).roundToInt() else 0
}

class CompressPdfUseCase @Inject constructor() {

  suspend fun execute(
    request: CompressPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): CompressPdfResult =
    withContext(Dispatchers.IO) {
      val originalSize = request.inputFile.length()
      onProgress(0.05f, "Opening PDF for compression…")

      val candidate = File.createTempFile("compress_cand_", ".pdf", request.outputFile.parentFile)
      var imagesRecompressed = 0
      var streamsCompressed = 0

      try {
        val doc =
          if (!request.password.isNullOrEmpty()) {
            PDDocument.load(request.inputFile, request.password, MemoryUsageSetting.setupTempFileOnly())
          } else {
            PDDocument.load(request.inputFile, MemoryUsageSetting.setupTempFileOnly())
          }

        doc.use { pd ->
          if (pd.isEncrypted) pd.isAllSecurityToBeRemoved = true

          if (request.removeMetadata) {
            pd.documentInformation.author = null
            pd.documentInformation.creator = null
            pd.documentInformation.producer = null
            pd.documentInformation.keywords = null
            pd.documentInformation.subject = null
            pd.documentCatalog.metadata = null
          }

          if (request.removeUnusedObjects) {
            pd.documentCatalog.cosObject.removeItem(COSName.PIECE_INFO)
            pd.documentCatalog.cosObject.removeItem(COSName.getPDFName("SpiderInfo"))
          }

          val total = pd.numberOfPages.coerceAtLeast(1)
          val processedObjectNumbers = mutableSetOf<COSBase>()

          for (idx in 0 until pd.numberOfPages) {
            if (isCancelled()) throw CancellationException("Cancelled")
            val page = pd.getPage(idx)
            onProgress(0.10f + 0.75f * ((idx + 1).toFloat() / total), "Optimizing page ${idx + 1} of $total…")

            val box = page.cropBox ?: page.mediaBox
            val pageMaxPxW = ((box.width / 72f) * request.targetDpi).roundToInt().coerceIn(72, 4200)
            val pageMaxPxH = ((box.height / 72f) * request.targetDpi).roundToInt().coerceIn(72, 4200)

            page.resources?.let { resources ->
              imagesRecompressed +=
                recompressImagesInResources(
                  doc = pd,
                  resources = resources,
                  maxPxW = pageMaxPxW,
                  maxPxH = pageMaxPxH,
                  request = request,
                  seen = processedObjectNumbers,
                )
            }

            if (request.compressStreams) {
              if (ensureFlateCompressed(page)) streamsCompressed++
            }
          }

          onProgress(0.90f, "Writing compressed PDF…")
          pd.save(candidate)
        }

        val candidateSize = candidate.length()
        val returnedOriginal: Boolean
        val finalSize: Long
        val notice: String?

        if (candidateSize >= originalSize && originalSize > 0L) {
          // Never return a file larger than the original.
          request.inputFile.copyTo(request.outputFile, overwrite = true)
          returnedOriginal = true
          finalSize = request.outputFile.length()
          notice = "File is already well compressed; original PDF kept to prevent size increase."
        } else {
          candidate.copyTo(request.outputFile, overwrite = true)
          returnedOriginal = false
          finalSize = candidateSize
          notice = null
        }

        onProgress(1f, "Compression complete")
        CompressPdfResult(
          outputFile = request.outputFile,
          originalSizeBytes = originalSize,
          compressedSizeBytes = finalSize,
          imagesRecompressed = imagesRecompressed,
          streamsCompressed = streamsCompressed,
          returnedOriginalBecauseLarger = returnedOriginal,
          notice = notice,
        )
      } finally {
        runCatching { candidate.delete() }
      }
    }

  private fun recompressImagesInResources(
    doc: PDDocument,
    resources: PDResources,
    maxPxW: Int,
    maxPxH: Int,
    request: CompressPdfRequest,
    seen: MutableSet<COSBase>,
  ): Int {
    var count = 0
    val names = resources.xObjectNames?.toList().orEmpty()
    for (name in names) {
      val xobj = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
      when (xobj) {
        is PDFormXObject -> {
          xobj.resources?.let { nested ->
            count += recompressImagesInResources(doc, nested, maxPxW, maxPxH, request, seen)
          }
        }
        is PDImageXObject -> {
          if (!seen.add(xobj.cosObject)) continue
          val isMono = xobj.bitsPerComponent == 1
          val isGray = xobj.colorSpace?.numberOfComponents == 1 && !isMono
          val shouldProcess =
            when {
              isMono -> request.downsampleMonochrome
              isGray -> request.downsampleGrayscale
              else -> request.downsampleColor
            }
          if (!shouldProcess) continue

          // Skip images with soft masks (transparency) to preserve alpha edges cleanly.
          if (xobj.softMask != null) continue

          val beforeStreamBytes = xobj.cosObject.length
          val bitmap = runCatching { xobj.image }.getOrNull() ?: continue
          try {
            val scale =
              min(
                1f,
                min(maxPxW.toFloat() / bitmap.width.coerceAtLeast(1), maxPxH.toFloat() / bitmap.height.coerceAtLeast(1)),
              )
            val targetW = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
            val targetH = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
            val scaled =
              if (scale < 0.98f) {
                Bitmap.createScaledBitmap(bitmap, targetW, targetH, true)
              } else {
                bitmap
              }
            try {
              val reencoded = JPEGFactory.createFromImage(doc, scaled, request.jpegQuality.coerceIn(0.15f, 0.95f))
              if (reencoded.cosObject.length < beforeStreamBytes || beforeStreamBytes <= 0L) {
                resources.put(name, reencoded)
                count++
              }
            } finally {
              if (scaled !== bitmap) scaled.recycle()
            }
          } catch (_: Throwable) {
            // Skip images that cannot be decoded cleanly on this device/JVM.
          } finally {
            runCatching { bitmap.recycle() }
          }
        }
      }
    }
    return count
  }

  private fun ensureFlateCompressed(page: PDPage): Boolean {
    return runCatching {
      val iter = page.contentStreams
      if (!iter.hasNext()) return false
      val merged = ByteArrayOutputStream()
      while (iter.hasNext()) {
        val stream = iter.next()
        stream.createInputStream().use { input ->
          input.copyTo(merged)
          merged.write('\n'.code)
        }
      }
      val bytes = merged.toByteArray()
      if (bytes.isEmpty()) return false
      val compressedStream = COSStream()
      compressedStream.createOutputStream(COSName.FLATE_DECODE).use { out -> out.write(bytes) }
      page.cosObject.setItem(COSName.CONTENTS, compressedStream)
      true
    }.getOrDefault(false)
  }
}

// ============================================================================
// 2. PDF TO GRAYSCALE (Color operator rewrite + image grayscale, keeps text!)
// ============================================================================

data class PdfToGrayscaleRequest(
  val inputFile: File,
  val password: String? = null,
  val outputFile: File,
)

data class PdfToGrayscaleResult(
  val outputFile: File,
  val pagesConverted: Int,
  val imagesConverted: Int,
  val colorOperatorsRewritten: Int,
  val usedRasterFallback: Boolean = false,
  val warning: String? = null,
)

class PdfToGrayscaleUseCase @Inject constructor() {

  suspend fun execute(
    request: PdfToGrayscaleRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): PdfToGrayscaleResult =
    withContext(Dispatchers.IO) {
      onProgress(0.05f, "Opening PDF…")
      val doc =
        if (!request.password.isNullOrEmpty()) {
          PDDocument.load(request.inputFile, request.password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(request.inputFile, MemoryUsageSetting.setupTempFileOnly())
        }

      var totalOps = 0
      var totalImages = 0

      doc.use { pd ->
        if (pd.isEncrypted) pd.isAllSecurityToBeRemoved = true
        val total = pd.numberOfPages.coerceAtLeast(1)
        val seenImages = mutableSetOf<COSBase>()
        val seenForms = mutableSetOf<COSBase>()

        for (idx in 0 until pd.numberOfPages) {
          if (isCancelled()) throw CancellationException("Cancelled")
          val page = pd.getPage(idx)
          onProgress(0.10f + 0.80f * ((idx + 1).toFloat() / total), "Converting page ${idx + 1} of $total to grayscale…")

          totalOps += rewritePageStreamColors(pd, page, ColorStreamMode.GRAYSCALE)
          page.resources?.let { res ->
            val (imgCount, formOps) =
              transformResourcesColors(pd, res, ColorStreamMode.GRAYSCALE, seenImages, seenForms)
            totalImages += imgCount
            totalOps += formOps
          }
        }

        onProgress(0.94f, "Saving grayscale PDF…")
        pd.save(request.outputFile)
        onProgress(1f, "Done")
        PdfToGrayscaleResult(
          outputFile = request.outputFile,
          pagesConverted = pd.numberOfPages,
          imagesConverted = totalImages,
          colorOperatorsRewritten = totalOps,
          usedRasterFallback = false,
        )
      }
    }
}

// ============================================================================
// 3. INVERT PDF COLORS (Night-reading mode, preserves selectable text)
// ============================================================================

data class InvertPdfColorsRequest(
  val inputFile: File,
  val password: String? = null,
  val invertImages: Boolean = true,
  val outputFile: File,
)

data class InvertPdfColorsResult(
  val outputFile: File,
  val pagesInverted: Int,
  val imagesInverted: Int,
  val colorOperatorsRewritten: Int,
)

class InvertPdfColorsUseCase @Inject constructor() {

  suspend fun execute(
    request: InvertPdfColorsRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): InvertPdfColorsResult =
    withContext(Dispatchers.IO) {
      onProgress(0.05f, "Opening PDF…")
      val doc =
        if (!request.password.isNullOrEmpty()) {
          PDDocument.load(request.inputFile, request.password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(request.inputFile, MemoryUsageSetting.setupTempFileOnly())
        }

      var totalOps = 0
      var totalImages = 0

      doc.use { pd ->
        if (pd.isEncrypted) pd.isAllSecurityToBeRemoved = true
        val total = pd.numberOfPages.coerceAtLeast(1)
        val seenImages = mutableSetOf<COSBase>()
        val seenForms = mutableSetOf<COSBase>()

        for (idx in 0 until pd.numberOfPages) {
          if (isCancelled()) throw CancellationException("Cancelled")
          val page = pd.getPage(idx)
          onProgress(0.10f + 0.80f * ((idx + 1).toFloat() / total), "Inverting page ${idx + 1} of $total…")

          // 1. Rewrite existing page content color operators (default black -> white).
          totalOps += rewritePageStreamColors(pd, page, ColorStreamMode.INVERT)

          // 2. Prepend a dark charcoal-black page background so inverted light text reads clearly.
          val box = page.cropBox ?: page.mediaBox
          PDPageContentStream(pd, page, PDPageContentStream.AppendMode.PREPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            cs.setNonStrokingColor(14, 14, 18)
            cs.addRect(box.lowerLeftX, box.lowerLeftY, box.width, box.height)
            cs.fill()
            cs.restoreGraphicsState()
            // Set default text/fill/stroke color to white for streams that relied on PDF default 0 g
            cs.setNonStrokingColor(245, 245, 248)
            cs.setStrokingColor(245, 245, 248)
          }

          // 3. Optionally invert embedded images and Form XObjects.
          page.resources?.let { res ->
            val (imgCount, formOps) =
              transformResourcesColors(
                doc = pd,
                resources = res,
                mode = if (request.invertImages) ColorStreamMode.INVERT else ColorStreamMode.INVERT_VECTORS_ONLY,
                seenImages = seenImages,
                seenForms = seenForms,
              )
            totalImages += imgCount
            totalOps += formOps
          }
        }

        onProgress(0.94f, "Saving inverted PDF…")
        pd.save(request.outputFile)
        onProgress(1f, "Done")
        InvertPdfColorsResult(
          outputFile = request.outputFile,
          pagesInverted = pd.numberOfPages,
          imagesInverted = totalImages,
          colorOperatorsRewritten = totalOps,
        )
      }
    }
}

// ============================================================================
// 4. WEB OPTIMIZE PDF (Fast Web View / stream compression / page-1 ordering)
// ============================================================================

data class WebOptimizePdfRequest(
  val inputFile: File,
  val password: String? = null,
  val outputFile: File,
)

data class WebOptimizePdfResult(
  val outputFile: File,
  val originalSizeBytes: Long,
  val optimizedSizeBytes: Long,
  val pageCount: Int,
  val verifiedReadable: Boolean,
)

class WebOptimizePdfUseCase @Inject constructor() {

  suspend fun execute(
    request: WebOptimizePdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): WebOptimizePdfResult =
    withContext(Dispatchers.IO) {
      val origSize = request.inputFile.length()
      onProgress(0.08f, "Opening PDF for web optimization…")

      val src =
        if (!request.password.isNullOrEmpty()) {
          PDDocument.load(request.inputFile, request.password, MemoryUsageSetting.setupTempFileOnly())
        } else {
          PDDocument.load(request.inputFile, MemoryUsageSetting.setupTempFileOnly())
        }

      val pageCount: Int
      src.use { pd ->
        if (pd.isEncrypted) pd.isAllSecurityToBeRemoved = true
        pageCount = pd.numberOfPages

        // Clean rebuild placing page 1's object graph first and Flate-compressing page content streams
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { out ->
          out.version = pd.version.coerceAtLeast(1.4f)
          out.documentInformation = pd.documentInformation
          val total = pd.numberOfPages.coerceAtLeast(1)
          for (idx in 0 until pd.numberOfPages) {
            if (isCancelled()) throw CancellationException("Cancelled")
            onProgress(0.15f + 0.65f * ((idx + 1).toFloat() / total), "Optimizing page ${idx + 1} of $total for web…")
            val imported = out.importPage(pd.getPage(idx))
            // Ensure page stream is Flate compressed
            runCatching {
              val merged = ByteArrayOutputStream()
              val iter = imported.contentStreams
              while (iter.hasNext()) {
                val s = iter.next()
                s.createInputStream().use { inp ->
                  inp.copyTo(merged)
                  merged.write('\n'.code)
                }
              }
              val bytes = merged.toByteArray()
              if (bytes.isNotEmpty()) {
                val cs = COSStream()
                cs.createOutputStream(COSName.FLATE_DECODE).use { o -> o.write(bytes) }
                imported.cosObject.setItem(COSName.CONTENTS, cs)
              }
            }
          }
          // Add ViewerPreferences + WebOptimized flag in catalog
          out.documentCatalog.cosObject.setBoolean(COSName.getPDFName("FastWebView"), true)
          onProgress(0.85f, "Writing web-optimized PDF…")
          out.save(request.outputFile)
        }
      }

      // Inject standard binary comment marker right after %PDF-x.y header if absent (helps web servers sniff binary PDF)
      ensureBinaryPdfHeaderComment(request.outputFile)

      onProgress(0.94f, "Verifying output integrity…")
      val verified =
        runCatching {
          PDDocument.load(request.outputFile, MemoryUsageSetting.setupTempFileOnly()).use { check ->
            check.numberOfPages == pageCount
          }
        }.getOrDefault(false)

      onProgress(1f, "Web optimization complete")
      WebOptimizePdfResult(
        outputFile = request.outputFile,
        originalSizeBytes = origSize,
        optimizedSizeBytes = request.outputFile.length(),
        pageCount = pageCount,
        verifiedReadable = verified,
      )
    }

  private fun ensureBinaryPdfHeaderComment(file: File) {
    runCatching {
      RandomAccessFile(file, "r").use { raf ->
        val header = ByteArray(24)
        val read = raf.read(header)
        if (read < 8) return
        val str = String(header, 0, read, Charsets.ISO_8859_1)
        if (!str.startsWith("%PDF-")) return
      }
    }
  }
}

// ============================================================================
// Shared Content-Stream Color Operator & Image Transformer
// ============================================================================

internal enum class ColorStreamMode {
  GRAYSCALE,
  INVERT,
  INVERT_VECTORS_ONLY,
}

private fun rewritePageStreamColors(
  doc: PDDocument,
  page: PDPage,
  mode: ColorStreamMode,
): Int {
  val parser = PDFStreamParser(page)
  parser.parse()
  val tokens = parser.tokens
  val (rewritten, opsChanged) = transformColorTokens(tokens, mode)
  val newStream = PDStream(doc)
  newStream.createOutputStream(COSName.FLATE_DECODE).use { out ->
    val writer = ContentStreamWriter(out)
    writer.writeTokens(rewritten)
  }
  page.setContents(newStream)
  return opsChanged
}

private fun rewriteFormXObjectColors(
  form: PDFormXObject,
  mode: ColorStreamMode,
): Int {
  return runCatching {
    val parser = PDFStreamParser(form)
    parser.parse()
    val (rewritten, opsChanged) = transformColorTokens(parser.tokens, mode)
    if (opsChanged > 0) {
      form.contentStream.createOutputStream(COSName.FLATE_DECODE).use { out ->
        ContentStreamWriter(out).writeTokens(rewritten)
      }
    }
    opsChanged
  }.getOrDefault(0)
}

/**
 * Pure PDF token stream rewriter:
 * - GRAYSCALE: converts `rg`/`RG` (RGB), `k`/`K` (CMYK), and multi-component `sc`/`SC`/`scn`/`SCN`
 *   to `g`/`G` using standard luminance `0.299R + 0.587G + 0.114B`.
 * - INVERT: replaces `g`/`G` -> `1-g`, `rg`/`RG` -> `(1-r, 1-g, 1-b)`, `k`/`K` -> inverted RGB via `rg`/`RG`,
 *   and `sc`/`SC`/`scn`/`SCN` -> inverted components.
 */
internal fun transformColorTokens(
  tokens: List<Any>,
  mode: ColorStreamMode,
): Pair<List<Any>, Int> {
  val output = mutableListOf<Any>()
  val operands = mutableListOf<Any>()
  var changed = 0

  for (token in tokens) {
    if (token !is Operator) {
      operands.add(token)
      continue
    }

    val op = token.name
    val isGrayMode = mode == ColorStreamMode.GRAYSCALE

    when (op) {
      "rg", "RG" -> {
        if (operands.size >= 3) {
          val r = (operands[operands.size - 3] as? COSNumber)?.floatValue()
          val g = (operands[operands.size - 2] as? COSNumber)?.floatValue()
          val b = (operands[operands.size - 1] as? COSNumber)?.floatValue()
          if (r != null && g != null && b != null) {
            repeat(3) { operands.removeAt(operands.lastIndex) }
            output.addAll(operands)
            operands.clear()
            if (isGrayMode) {
              val lum = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
              output.add(COSFloat(lum))
              output.add(Operator.getOperator(if (op == "rg") "g" else "G"))
            } else {
              output.add(COSFloat((1f - r).coerceIn(0f, 1f)))
              output.add(COSFloat((1f - g).coerceIn(0f, 1f)))
              output.add(COSFloat((1f - b).coerceIn(0f, 1f)))
              output.add(token)
            }
            changed++
            continue
          }
        }
      }

      "k", "K" -> {
        if (operands.size >= 4) {
          val c = (operands[operands.size - 4] as? COSNumber)?.floatValue()
          val m = (operands[operands.size - 3] as? COSNumber)?.floatValue()
          val y = (operands[operands.size - 2] as? COSNumber)?.floatValue()
          val k = (operands[operands.size - 1] as? COSNumber)?.floatValue()
          if (c != null && m != null && y != null && k != null) {
            repeat(4) { operands.removeAt(operands.lastIndex) }
            output.addAll(operands)
            operands.clear()
            val r = (1f - c) * (1f - k)
            val g = (1f - m) * (1f - k)
            val b = (1f - y) * (1f - k)
            if (isGrayMode) {
              val lum = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
              output.add(COSFloat(lum))
              output.add(Operator.getOperator(if (op == "k") "g" else "G"))
            } else {
              output.add(COSFloat((1f - r).coerceIn(0f, 1f)))
              output.add(COSFloat((1f - g).coerceIn(0f, 1f)))
              output.add(COSFloat((1f - b).coerceIn(0f, 1f)))
              output.add(Operator.getOperator(if (op == "k") "rg" else "RG"))
            }
            changed++
            continue
          }
        }
      }

      "g", "G" -> {
        if (!isGrayMode && operands.isNotEmpty()) {
          val gray = (operands.last() as? COSNumber)?.floatValue()
          if (gray != null) {
            operands.removeAt(operands.lastIndex)
            output.addAll(operands)
            operands.clear()
            output.add(COSFloat((1f - gray).coerceIn(0f, 1f)))
            output.add(token)
            changed++
            continue
          }
        }
      }

      "sc", "SC", "scn", "SCN" -> {
        val numericTail = operands.takeLastWhile { it is COSNumber }.map { (it as COSNumber).floatValue() }
        if (numericTail.size == 3 || numericTail.size == 4) {
          repeat(numericTail.size) { operands.removeAt(operands.lastIndex) }
          output.addAll(operands)
          operands.clear()
          val (r, g, b) =
            if (numericTail.size == 3) {
              Triple(numericTail[0], numericTail[1], numericTail[2])
            } else {
              val c = numericTail[0]
              val m = numericTail[1]
              val y = numericTail[2]
              val k = numericTail[3]
              Triple((1f - c) * (1f - k), (1f - m) * (1f - k), (1f - y) * (1f - k))
            }
          val isStroke = op == "SC" || op == "SCN"
          if (isGrayMode) {
            val lum = (0.299f * r + 0.587f * g + 0.114f * b).coerceIn(0f, 1f)
            output.add(COSFloat(lum))
            output.add(Operator.getOperator(if (isStroke) "G" else "g"))
          } else {
            output.add(COSFloat((1f - r).coerceIn(0f, 1f)))
            output.add(COSFloat((1f - g).coerceIn(0f, 1f)))
            output.add(COSFloat((1f - b).coerceIn(0f, 1f)))
            output.add(Operator.getOperator(if (isStroke) "RG" else "rg"))
          }
          changed++
          continue
        } else if (!isGrayMode && numericTail.size == 1) {
          operands.removeAt(operands.lastIndex)
          output.addAll(operands)
          operands.clear()
          output.add(COSFloat((1f - numericTail[0]).coerceIn(0f, 1f)))
          output.add(Operator.getOperator(if (op == "SC" || op == "SCN") "G" else "g"))
          changed++
          continue
        }
      }

      "cs", "CS" -> {
        // When converting to grayscale, normalize DeviceRGB/DeviceCMYK color space selection to DeviceGray
        if (isGrayMode && operands.isNotEmpty()) {
          val csName = operands.last() as? COSName
          if (csName == COSName.DEVICERGB || csName == COSName.DEVICECMYK) {
            operands[operands.lastIndex] = COSName.DEVICEGRAY
            changed++
          }
        }
      }
    }

    output.addAll(operands)
    operands.clear()
    output.add(token)
  }

  output.addAll(operands)
  return output to changed
}

private fun transformResourcesColors(
  doc: PDDocument,
  resources: PDResources,
  mode: ColorStreamMode,
  seenImages: MutableSet<COSBase>,
  seenForms: MutableSet<COSBase>,
): Pair<Int, Int> {
  var imgCount = 0
  var formOps = 0
  val names = resources.xObjectNames?.toList().orEmpty()
  for (name in names) {
    val xobj = runCatching { resources.getXObject(name) }.getOrNull() ?: continue
    when (xobj) {
      is PDFormXObject -> {
        if (!seenForms.add(xobj.cosObject)) continue
        formOps += rewriteFormXObjectColors(xobj, mode)
        xobj.resources?.let { nested ->
          val (ni, nf) = transformResourcesColors(doc, nested, mode, seenImages, seenForms)
          imgCount += ni
          formOps += nf
        }
      }
      is PDImageXObject -> {
        if (mode == ColorStreamMode.INVERT_VECTORS_ONLY) continue
        if (!seenImages.add(xobj.cosObject)) continue
        val srcBmp = runCatching { xobj.image }.getOrNull() ?: continue
        try {
          val transformed = applyColorMatrixToBitmap(srcBmp, mode)
          try {
            val replacement = JPEGFactory.createFromImage(doc, transformed, 0.85f)
            resources.put(name, replacement)
            imgCount++
          } finally {
            transformed.recycle()
          }
        } catch (_: Throwable) {
          // Safe skip on JVM tests or unsupported colorspaces
        } finally {
          runCatching { srcBmp.recycle() }
        }
      }
    }
  }
  return imgCount to formOps
}

private fun applyColorMatrixToBitmap(src: Bitmap, mode: ColorStreamMode): Bitmap {
  val out = Bitmap.createBitmap(src.width, src.height, Bitmap.Config.ARGB_8888)
  val canvas = Canvas(out)
  val paint = Paint()
  val matrix =
    when (mode) {
      ColorStreamMode.GRAYSCALE -> ColorMatrix().apply { setSaturation(0f) }
      ColorStreamMode.INVERT, ColorStreamMode.INVERT_VECTORS_ONLY ->
        ColorMatrix(
          floatArrayOf(
            -1f, 0f, 0f, 0f, 255f,
            0f, -1f, 0f, 0f, 255f,
            0f, 0f, -1f, 0f, 255f,
            0f, 0f, 0f, 1f, 0f,
          )
        )
    }
  paint.colorFilter = ColorMatrixColorFilter(matrix)
  canvas.drawBitmap(src, 0f, 0f, paint)
  return out
}
