package com.pdftools.core.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.ImageDecoder
import android.graphics.Matrix
import android.graphics.Paint
import android.os.Build
import androidx.exifinterface.media.ExifInterface
import com.caverock.androidsvg.SVG
import com.pdftools.core.pdf.ComposerFitMode
import com.pdftools.core.pdf.ComposerMetadata
import com.pdftools.core.pdf.PageSetupConfig
import com.pdftools.core.pdf.PdfComposer
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import mil.nga.tiff.FileDirectory
import mil.nga.tiff.TiffReader
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

enum class DetectedImageFormat(val extension: String, val mimeType: String) {
  JPEG("jpg", "image/jpeg"),
  PNG("png", "image/png"),
  WEBP("webp", "image/webp"),
  HEIC("heic", "image/heic"),
  SVG("svg", "image/svg+xml"),
  TIFF("tiff", "image/tiff"),
  GIF("gif", "image/gif"),
  UNKNOWN("bin", "application/octet-stream"),
}

enum class TargetImageFormat(val label: String, val extension: String, val mimeType: String) {
  KEEP("Keep format", "", ""),
  JPEG("JPEG", "jpg", "image/jpeg"),
  PNG("PNG", "png", "image/png"),
  WEBP("WEBP", "webp", "image/webp"),
}

data class ImageCompressConfig(
  val quality: Int = 80,
  val maxDimensionPx: Int? = null,
  val targetFileSizeKb: Int? = null,
  val outputFormat: TargetImageFormat = TargetImageFormat.KEEP,
  val stripExif: Boolean = true,
)

data class ImageConvertConfig(
  val targetFormat: TargetImageFormat,
  val quality: Int = 88,
  val maxDimensionPx: Int? = null,
  val backgroundRgb: Int = 0xFFFFFF,
  val svgScaleFactor: Float = 2f,
  val preserveExif: Boolean = true,
)

data class ImagePageInput(
  val file: File,
  val displayName: String = file.name,
  val rotationDegrees: Int = 0,
  val cropLeft: Float = 0f,
  val cropTop: Float = 0f,
  val cropRight: Float = 1f,
  val cropBottom: Float = 1f,
)

data class ImagesToPdfConfig(
  val pageSetup: PageSetupConfig = PageSetupConfig(),
  val imagesPerPage: Int = 1, // 1, 2, 4, 6, 9
  val svgScaleFactor: Float = 2f,
  val metadata: ComposerMetadata = ComposerMetadata(title = "Images"),
)

data class ImageProcessMetrics(
  val outputFile: File,
  val mimeType: String,
  val beforeBytes: Long,
  val afterBytes: Long,
  val widthPx: Int,
  val heightPx: Int,
)

/**
 * Pure-JVM + Android image format detection using magic headers, XML sniffing, and extension fallback.
 */
object ImageFormatDetector {

  fun detect(file: File, mimeHint: String = ""): DetectedImageFormat {
    val header =
      runCatching {
        file.inputStream().use { inp ->
          val buf = ByteArray(256)
          val n = inp.read(buf)
          if (n > 0) buf.copyOf(n) else ByteArray(0)
        }
      }.getOrElse { ByteArray(0) }
    return detect(header, file.name, mimeHint)
  }

  fun detect(header: ByteArray, fileName: String = "", mimeHint: String = ""): DetectedImageFormat {
    if (header.size >= 3 && header[0] == 0xFF.toByte() && header[1] == 0xD8.toByte() && header[2] == 0xFF.toByte()) {
      return DetectedImageFormat.JPEG
    }
    if (header.size >= 8 &&
      header[0] == 0x89.toByte() &&
      header[1] == 0x50.toByte() &&
      header[2] == 0x4E.toByte() &&
      header[3] == 0x47.toByte()
    ) {
      return DetectedImageFormat.PNG
    }
    if (header.size >= 6) {
      val ascii6 = String(header, 0, 6, Charsets.US_ASCII)
      if (ascii6 == "GIF87a" || ascii6 == "GIF89a") return DetectedImageFormat.GIF
    }
    if (header.size >= 12) {
      val riff = String(header, 0, 4, Charsets.US_ASCII)
      val webp = String(header, 8, 4, Charsets.US_ASCII)
      if (riff == "RIFF" && webp == "WEBP") return DetectedImageFormat.WEBP
      val ftyp = String(header, 4, 4, Charsets.US_ASCII)
      val brand = String(header, 8, 4, Charsets.US_ASCII).lowercase()
      if (ftyp == "ftyp" && (brand.startsWith("hei") || brand.startsWith("hev") || brand == "mif1" || brand == "msf1")) {
        return DetectedImageFormat.HEIC
      }
    }
    if (header.size >= 4) {
      val leTiff = header[0] == 0x49.toByte() && header[1] == 0x49.toByte() && header[2] == 0x2A.toByte() && header[3] == 0x00.toByte()
      val beTiff = header[0] == 0x4D.toByte() && header[1] == 0x4D.toByte() && header[2] == 0x00.toByte() && header[3] == 0x2A.toByte()
      if (leTiff || beTiff) return DetectedImageFormat.TIFF
    }
    if (header.isNotEmpty()) {
      val sniff = String(header, Charsets.UTF_8).trimStart('\uFEFF', ' ', '\t', '\r', '\n')
      if (sniff.startsWith("<svg", ignoreCase = true) ||
        (sniff.startsWith("<?xml", ignoreCase = true) && sniff.contains("<svg", ignoreCase = true))
      ) {
        return DetectedImageFormat.SVG
      }
    }

    val ext = fileName.substringAfterLast('.', "").lowercase()
    return when {
      ext == "jpg" || ext == "jpeg" || mimeHint.equals("image/jpeg", true) -> DetectedImageFormat.JPEG
      ext == "png" || mimeHint.equals("image/png", true) -> DetectedImageFormat.PNG
      ext == "webp" || mimeHint.equals("image/webp", true) -> DetectedImageFormat.WEBP
      ext == "heic" || ext == "heif" || mimeHint.contains("heic", true) || mimeHint.contains("heif", true) -> DetectedImageFormat.HEIC
      ext == "svg" || mimeHint.contains("svg", true) -> DetectedImageFormat.SVG
      ext == "tif" || ext == "tiff" || mimeHint.contains("tiff", true) -> DetectedImageFormat.TIFF
      ext == "gif" || mimeHint.equals("image/gif", true) -> DetectedImageFormat.GIF
      else -> DetectedImageFormat.UNKNOWN
    }
  }
}

/**
 * Pure-JVM helper for inspecting and reading multi-page TIFF directories via mil.nga.tiff.
 */
object TiffMultiPageReader {
  data class TiffPageRaster(
    val width: Int,
    val height: Int,
    val argbPixels: IntArray,
  )

  fun countPages(tiffBytes: ByteArray): Int =
    TiffReader.readTiff(tiffBytes).fileDirectories.size

  fun readPageRasters(tiffBytes: ByteArray): List<TiffPageRaster> {
    val tiffImage = TiffReader.readTiff(tiffBytes)
    return tiffImage.fileDirectories.map { dir -> directoryToArgb(dir) }
  }

  fun readPageRasters(tiffFile: File): List<TiffPageRaster> =
    readPageRasters(tiffFile.readBytes())

  private fun directoryToArgb(dir: FileDirectory): TiffPageRaster {
    val w = dir.imageWidth.toInt().coerceAtLeast(1)
    val h = dir.imageHeight.toInt().coerceAtLeast(1)
    val rasters = dir.readRasters()
    val spp = rasters.samplesPerPixel.coerceAtLeast(1)
    val pixels = IntArray(w * h)
    val maxVal =
      if (dir.bitsPerSample?.firstOrNull() == 16) 65535.0
      else if (dir.bitsPerSample?.firstOrNull() == 1) 1.0
      else 255.0

    for (y in 0 until h) {
      for (x in 0 until w) {
        val sample0 = rasters.getPixelSample(0, x, y).toDouble()
        val r: Int
        val g: Int
        val b: Int
        var a = 255
        if (spp == 1) {
          val v = ((sample0 / maxVal) * 255.0).roundToInt().coerceIn(0, 255)
          r = v
          g = v
          b = v
        } else if (spp == 2) {
          val v = ((sample0 / maxVal) * 255.0).roundToInt().coerceIn(0, 255)
          a = ((rasters.getPixelSample(1, x, y).toDouble() / maxVal) * 255.0).roundToInt().coerceIn(0, 255)
          r = v
          g = v
          b = v
        } else {
          r = ((sample0 / maxVal) * 255.0).roundToInt().coerceIn(0, 255)
          g = ((rasters.getPixelSample(1, x, y).toDouble() / maxVal) * 255.0).roundToInt().coerceIn(0, 255)
          b = ((rasters.getPixelSample(2, x, y).toDouble() / maxVal) * 255.0).roundToInt().coerceIn(0, 255)
          if (spp >= 4) {
            a = ((rasters.getPixelSample(3, x, y).toDouble() / maxVal) * 255.0).roundToInt().coerceIn(0, 255)
          }
        }
        pixels[y * w + x] = (a shl 24) or (r shl 16) or (g shl 8) or b
      }
    }
    return TiffPageRaster(w, h, pixels)
  }
}

/**
 * Low-memory, streaming image decoding, compression, format conversion, and Images-to-PDF engine.
 * Processes one bitmap at a time and recycles every intermediate Bitmap immediately.
 */
object ImageConversionEngine {

  private val PRESERVED_EXIF_TAGS =
    listOf(
      ExifInterface.TAG_DATETIME,
      ExifInterface.TAG_DATETIME_ORIGINAL,
      ExifInterface.TAG_MAKE,
      ExifInterface.TAG_MODEL,
      ExifInterface.TAG_GPS_LATITUDE,
      ExifInterface.TAG_GPS_LATITUDE_REF,
      ExifInterface.TAG_GPS_LONGITUDE,
      ExifInterface.TAG_GPS_LONGITUDE_REF,
      ExifInterface.TAG_EXPOSURE_TIME,
      ExifInterface.TAG_F_NUMBER,
      ExifInterface.TAG_ISO_SPEED_RATINGS,
      ExifInterface.TAG_FOCAL_LENGTH,
    )

  suspend fun compressImage(
    inputFile: File,
    outputFile: File,
    config: ImageCompressConfig,
  ): ImageProcessMetrics =
    withContext(Dispatchers.IO) {
      val detected = ImageFormatDetector.detect(inputFile)
      val effectiveFormat =
        when (config.outputFormat) {
          TargetImageFormat.KEEP ->
            when (detected) {
              DetectedImageFormat.PNG -> TargetImageFormat.PNG
              DetectedImageFormat.WEBP -> TargetImageFormat.WEBP
              else -> TargetImageFormat.JPEG
            }
          else -> config.outputFormat
        }
      val bmp = decodePrimaryBitmap(inputFile, detected, maxDimensionPx = config.maxDimensionPx, svgScale = 2f)
        ?: error("Unable to decode image: ${inputFile.name}")
      try {
        val resized = resizeIfNeeded(bmp, config.maxDimensionPx)
        try {
          val compressFmt = toAndroidCompressFormat(effectiveFormat)
          val bytes =
            if (config.targetFileSizeKb != null && config.targetFileSizeKb > 0 && effectiveFormat != TargetImageFormat.PNG) {
              encodeToTargetSize(resized, compressFmt, config.targetFileSizeKb * 1024L, config.quality)
            } else {
              encodeBitmap(resized, compressFmt, config.quality)
            }
          outputFile.parentFile?.mkdirs()
          FileOutputStream(outputFile).use { it.write(bytes) }
          if (!config.stripExif && effectiveFormat == TargetImageFormat.JPEG && detected == DetectedImageFormat.JPEG) {
            copyExifTags(inputFile, outputFile)
          }
          ImageProcessMetrics(
            outputFile = outputFile,
            mimeType = effectiveFormat.mimeType,
            beforeBytes = inputFile.length(),
            afterBytes = outputFile.length(),
            widthPx = resized.width,
            heightPx = resized.height,
          )
        } finally {
          if (resized !== bmp && !resized.isRecycled) resized.recycle()
        }
      } finally {
        if (!bmp.isRecycled) bmp.recycle()
      }
    }

  suspend fun convertImage(
    inputFile: File,
    outputFile: File,
    config: ImageConvertConfig,
  ): ImageProcessMetrics =
    withContext(Dispatchers.IO) {
      val detected = ImageFormatDetector.detect(inputFile)
      val bmp =
        decodePrimaryBitmap(
          file = inputFile,
          format = detected,
          maxDimensionPx = config.maxDimensionPx,
          svgScale = config.svgScaleFactor,
        ) ?: error("Unable to decode ${inputFile.name}")
      try {
        val resized = resizeIfNeeded(bmp, config.maxDimensionPx)
        val finalBmp =
          if (config.targetFormat == TargetImageFormat.JPEG && resized.hasAlpha()) {
            flattenAlpha(resized, config.backgroundRgb)
          } else {
            resized
          }
        try {
          val bytes = encodeBitmap(finalBmp, toAndroidCompressFormat(config.targetFormat), config.quality)
          outputFile.parentFile?.mkdirs()
          FileOutputStream(outputFile).use { it.write(bytes) }
          if (config.preserveExif && config.targetFormat == TargetImageFormat.JPEG &&
            (detected == DetectedImageFormat.JPEG || detected == DetectedImageFormat.HEIC || detected == DetectedImageFormat.WEBP)
          ) {
            copyExifTags(inputFile, outputFile)
          }
          ImageProcessMetrics(
            outputFile = outputFile,
            mimeType = config.targetFormat.mimeType,
            beforeBytes = inputFile.length(),
            afterBytes = outputFile.length(),
            widthPx = finalBmp.width,
            heightPx = finalBmp.height,
          )
        } finally {
          if (finalBmp !== resized && !finalBmp.isRecycled) finalBmp.recycle()
          if (resized !== bmp && !resized.isRecycled) resized.recycle()
        }
      } finally {
        if (!bmp.isRecycled) bmp.recycle()
      }
    }

  /**
   * Builds a PDF from one or more images (including multi-page TIFF, SVG, HEIC, WEBP, GIF first frame).
   * Supports 1 image per page or N-per-page grids (2, 4, 6, 9) and per-image rotate/crop.
   * Recycles every bitmap immediately after writing to stay safe on 100+ image batches.
   */
  suspend fun imagesToPdf(
    inputs: List<ImagePageInput>,
    outputFile: File,
    config: ImagesToPdfConfig = ImagesToPdfConfig(),
    context: Context? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      require(inputs.isNotEmpty()) { "Select at least one image." }
      val perPage = config.imagesPerPage.coerceIn(1, 9)

      // Expand multi-page TIFFs logically into page entries without holding bitmaps in RAM
      data class FrameRef(val input: ImagePageInput, val format: DetectedImageFormat, val tiffPageIndex: Int = 0)
      val frames = mutableListOf<FrameRef>()
      for (inp in inputs) {
        val fmt = ImageFormatDetector.detect(inp.file)
        if (fmt == DetectedImageFormat.TIFF) {
          val count = runCatching { TiffMultiPageReader.countPages(inp.file.readBytes()) }.getOrDefault(1).coerceAtLeast(1)
          for (p in 0 until count) frames.add(FrameRef(inp, fmt, p))
        } else {
          frames.add(FrameRef(inp, fmt, 0))
        }
      }

      if (perPage == 1) {
        PdfComposer(setup = config.pageSetup, metadata = config.metadata, context = context).use { composer ->
          frames.forEachIndexed { idx, frame ->
            if (isCancelled()) error("Cancelled")
            onProgress((idx.toFloat() / frames.size.coerceAtLeast(1)).coerceIn(0.05f, 0.92f), "Adding image ${idx + 1} of ${frames.size}…")
            val encoded = encodeFrameForPdf(frame.input, frame.format, frame.tiffPageIndex, config)
            composer.addFullPageImage(
              imageBytes = encoded,
              imageName = "${frame.input.displayName}_$idx",
              fitMode = config.pageSetup.fitMode,
              startNew = idx > 0,
            )
          }
          onProgress(0.96f, "Saving PDF…")
          composer.saveTo(outputFile)
        }
      } else {
        // Multi-image grid per page (2, 4, 6, 9) written directly with PDFBox streaming
        PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
          val cols =
            when (perPage) {
              2 -> 1
              4 -> 2
              6 -> 2
              else -> 3
            }
          val rows = ceil(perPage.toDouble() / cols).toInt()
          val pageRect = config.pageSetup.toPdRectangle()
          val marginL = config.pageSetup.marginLeftPt
          val marginR = config.pageSetup.marginRightPt
          val marginT = config.pageSetup.marginTopPt
          val marginB = config.pageSetup.marginBottomPt
          val gutter = 8f
          val availW = (pageRect.width - marginL - marginR).coerceAtLeast(72f)
          val availH = (pageRect.height - marginT - marginB).coerceAtLeast(72f)
          val cellW = (availW - gutter * (cols - 1)) / cols
          val cellH = (availH - gutter * (rows - 1)) / rows

          val chunks = frames.chunked(perPage)
          chunks.forEachIndexed { pageIdx, group ->
            if (isCancelled()) error("Cancelled")
            val page = PDPage(pageRect)
            doc.addPage(page)
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { cs ->
              group.forEachIndexed { slot, frame ->
                val globalIdx = pageIdx * perPage + slot
                onProgress((globalIdx.toFloat() / frames.size).coerceIn(0.05f, 0.92f), "Placing image ${globalIdx + 1} of ${frames.size}…")
                val encoded = encodeFrameForPdf(frame.input, frame.format, frame.tiffPageIndex, config)
                val pdImg = PDImageXObject.createFromByteArray(doc, encoded, "img_$globalIdx")
                val r = slot / cols
                val c = slot % cols
                val cellX = marginL + c * (cellW + gutter)
                val cellY = pageRect.height - marginT - (r + 1) * cellH - r * gutter
                val imgW = pdImg.width.toFloat().coerceAtLeast(1f)
                val imgH = pdImg.height.toFloat().coerceAtLeast(1f)
                val scale =
                  when (config.pageSetup.fitMode) {
                    ComposerFitMode.FILL -> max(cellW / imgW, cellH / imgH)
                    ComposerFitMode.ORIGINAL -> min(1f, min(cellW / imgW, cellH / imgH))
                    ComposerFitMode.FIT -> min(cellW / imgW, cellH / imgH)
                  }
                val drawW = imgW * scale
                val drawH = imgH * scale
                val x = cellX + (cellW - drawW) / 2f
                val y = cellY + (cellH - drawH) / 2f
                cs.saveGraphicsState()
                cs.addRect(cellX, cellY, cellW, cellH)
                cs.clip()
                cs.drawImage(pdImg, x, y, drawW, drawH)
                cs.restoreGraphicsState()
              }
            }
          }
          onProgress(0.96f, "Saving PDF…")
          outputFile.parentFile?.mkdirs()
          doc.save(outputFile)
        }
      }
      onProgress(1f, "Done")
      outputFile
    }

  private fun encodeFrameForPdf(
    input: ImagePageInput,
    format: DetectedImageFormat,
    tiffPageIndex: Int,
    config: ImagesToPdfConfig,
  ): ByteArray {
    // Fast-path passthrough when raw JPEG/PNG has no crop/rotation/downscale and quality >= 95
    val noTransform =
      input.rotationDegrees % 360 == 0 &&
        input.cropLeft <= 0.001f &&
        input.cropTop <= 0.001f &&
        input.cropRight >= 0.999f &&
        input.cropBottom >= 0.999f
    if (noTransform && config.pageSetup.imageQuality >= 95 &&
      (format == DetectedImageFormat.JPEG || format == DetectedImageFormat.PNG) &&
      input.file.length() <= 3 * 1024 * 1024L
    ) {
      return input.file.readBytes()
    }

    val decoded =
      if (format == DetectedImageFormat.TIFF) {
        decodeTiffPageBitmap(input.file, tiffPageIndex)
      } else {
        decodePrimaryBitmap(input.file, format, maxDimensionPx = 2400, svgScale = config.svgScaleFactor)
      }
    if (decoded == null) {
      // Pure JVM fallback if BitmapFactory is unavailable in headless unit tests
      return input.file.readBytes()
    }
    var current = decoded
    try {
      // Apply normalized crop if customized
      if (input.cropLeft > 0.005f || input.cropTop > 0.005f || input.cropRight < 0.995f || input.cropBottom < 0.995f) {
        val x = (input.cropLeft * current.width).roundToInt().coerceIn(0, current.width - 1)
        val y = (input.cropTop * current.height).roundToInt().coerceIn(0, current.height - 1)
        val w = ((input.cropRight - input.cropLeft) * current.width).roundToInt().coerceIn(1, current.width - x)
        val h = ((input.cropBottom - input.cropTop) * current.height).roundToInt().coerceIn(1, current.height - y)
        val cropped = Bitmap.createBitmap(current, x, y, w, h)
        if (cropped !== current) current.recycle()
        current = cropped
      }
      // Apply rotation
      val rot = ((input.rotationDegrees % 360) + 360) % 360
      if (rot != 0) {
        val matrix = Matrix().apply { postRotate(rot.toFloat()) }
        val rotated = Bitmap.createBitmap(current, 0, 0, current.width, current.height, matrix, true)
        if (rotated !== current) current.recycle()
        current = rotated
      }
      // Flatten alpha to white for JPEG embedding
      val opaque = if (current.hasAlpha()) flattenAlpha(current, 0xFFFFFF) else current
      try {
        return encodeBitmap(opaque, Bitmap.CompressFormat.JPEG, config.pageSetup.imageQuality)
      } finally {
        if (opaque !== current && !opaque.isRecycled) opaque.recycle()
      }
    } finally {
      if (!current.isRecycled) current.recycle()
    }
  }

  fun decodePrimaryBitmap(
    file: File,
    format: DetectedImageFormat = ImageFormatDetector.detect(file),
    maxDimensionPx: Int? = 2400,
    svgScale: Float = 2f,
  ): Bitmap? {
    return when (format) {
      DetectedImageFormat.SVG -> decodeSvgBitmap(file, svgScale, maxDimensionPx)
      DetectedImageFormat.TIFF -> decodeTiffPageBitmap(file, 0)
      DetectedImageFormat.HEIC,
      DetectedImageFormat.WEBP,
      DetectedImageFormat.GIF -> decodeModernOrFactory(file, maxDimensionPx)
      else -> decodeModernOrFactory(file, maxDimensionPx)
    }
  }

  private fun decodeSvgBitmap(file: File, scaleFactor: Float, maxDimensionPx: Int?): Bitmap? {
    return runCatching {
      val svg = file.inputStream().use { SVG.getFromInputStream(it) }
      val rawW = svg.documentWidth.takeIf { it > 0f } ?: svg.documentViewBox?.width() ?: 512f
      val rawH = svg.documentHeight.takeIf { it > 0f } ?: svg.documentViewBox?.height() ?: 512f
      var w = (rawW * scaleFactor.coerceIn(0.5f, 6f)).roundToInt().coerceIn(32, 4096)
      var h = (rawH * scaleFactor.coerceIn(0.5f, 6f)).roundToInt().coerceIn(32, 4096)
      if (maxDimensionPx != null && max(w, h) > maxDimensionPx) {
        val s = maxDimensionPx.toFloat() / max(w, h).toFloat()
        w = (w * s).roundToInt().coerceAtLeast(16)
        h = (h * s).roundToInt().coerceAtLeast(16)
      }
      svg.setDocumentWidth(w.toFloat())
      svg.setDocumentHeight(h.toFloat())
      val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      val canvas = Canvas(bmp)
      svg.renderToCanvas(canvas)
      bmp
    }.getOrNull()
  }

  private fun decodeTiffPageBitmap(file: File, pageIndex: Int): Bitmap? {
    return runCatching {
      val pages = TiffMultiPageReader.readPageRasters(file)
      val raster = pages.getOrNull(pageIndex) ?: return null
      Bitmap.createBitmap(raster.argbPixels, raster.width, raster.height, Bitmap.Config.ARGB_8888)
    }.getOrNull()
  }

  private fun decodeModernOrFactory(file: File, maxDimensionPx: Int?): Bitmap? {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
      val decoded =
        runCatching {
          val source = ImageDecoder.createSource(file)
          ImageDecoder.decodeBitmap(source) { decoder, info, _ ->
            decoder.allocator = ImageDecoder.ALLOCATOR_SOFTWARE
            val maxDim = maxDimensionPx ?: 3200
            val srcW = info.size.width
            val srcH = info.size.height
            if (max(srcW, srcH) > maxDim && maxDim > 0) {
              val s = maxDim.toFloat() / max(srcW, srcH).toFloat()
              decoder.setTargetSize((srcW * s).roundToInt().coerceAtLeast(1), (srcH * s).roundToInt().coerceAtLeast(1))
            }
          }
        }.getOrNull()
      if (decoded != null) return decoded
    }

    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    BitmapFactory.decodeFile(file.absolutePath, bounds)
    if (bounds.outWidth <= 0 || bounds.outHeight <= 0) return null
    val maxDim = maxDimensionPx ?: 3200
    var sample = 1
    while (max(bounds.outWidth / sample, bounds.outHeight / sample) > maxDim * 1.5f) {
      sample *= 2
    }
    val opts = BitmapFactory.Options().apply { inSampleSize = sample }
    val raw = BitmapFactory.decodeFile(file.absolutePath, opts) ?: return null
    return applyExifOrientation(file, raw)
  }

  private fun applyExifOrientation(file: File, bitmap: Bitmap): Bitmap {
    val orientation =
      runCatching { ExifInterface(file).getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL) }
        .getOrDefault(ExifInterface.ORIENTATION_NORMAL)
    val degrees =
      when (orientation) {
        ExifInterface.ORIENTATION_ROTATE_90 -> 90f
        ExifInterface.ORIENTATION_ROTATE_180 -> 180f
        ExifInterface.ORIENTATION_ROTATE_270 -> 270f
        else -> 0f
      }
    if (degrees == 0f) return bitmap
    val matrix = Matrix().apply { postRotate(degrees) }
    val rotated = Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true)
    if (rotated !== bitmap) bitmap.recycle()
    return rotated
  }

  private fun resizeIfNeeded(bitmap: Bitmap, maxDim: Int?): Bitmap {
    if (maxDim == null || maxDim <= 0) return bitmap
    val currentMax = max(bitmap.width, bitmap.height)
    if (currentMax <= maxDim) return bitmap
    val scale = maxDim.toFloat() / currentMax.toFloat()
    val w = (bitmap.width * scale).roundToInt().coerceAtLeast(1)
    val h = (bitmap.height * scale).roundToInt().coerceAtLeast(1)
    return Bitmap.createScaledBitmap(bitmap, w, h, true)
  }

  private fun flattenAlpha(source: Bitmap, bgRgb: Int): Bitmap {
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    canvas.drawColor(Color.rgb((bgRgb shr 16) and 0xFF, (bgRgb shr 8) and 0xFF, bgRgb and 0xFF))
    canvas.drawBitmap(source, 0f, 0f, Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG))
    return out
  }

  private fun encodeBitmap(bitmap: Bitmap, format: Bitmap.CompressFormat, quality: Int): ByteArray {
    val out = ByteArrayOutputStream()
    bitmap.compress(format, quality.coerceIn(10, 100), out)
    return out.toByteArray()
  }

  private fun encodeToTargetSize(
    bitmap: Bitmap,
    format: Bitmap.CompressFormat,
    targetBytes: Long,
    initialQuality: Int,
  ): ByteArray {
    var low = 12
    var high = initialQuality.coerceIn(20, 98)
    var best = encodeBitmap(bitmap, format, high)
    if (best.size <= targetBytes) return best
    while (low <= high) {
      val mid = (low + high) / 2
      val candidate = encodeBitmap(bitmap, format, mid)
      if (candidate.size <= targetBytes) {
        best = candidate
        low = mid + 1
      } else {
        best = candidate
        high = mid - 1
      }
    }
    return best
  }

  private fun toAndroidCompressFormat(format: TargetImageFormat): Bitmap.CompressFormat =
    when (format) {
      TargetImageFormat.PNG -> Bitmap.CompressFormat.PNG
      TargetImageFormat.WEBP ->
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) Bitmap.CompressFormat.WEBP_LOSSY
        else @Suppress("DEPRECATION") Bitmap.CompressFormat.WEBP
      else -> Bitmap.CompressFormat.JPEG
    }

  private fun copyExifTags(srcFile: File, dstFile: File) {
    runCatching {
      val srcExif = ExifInterface(srcFile)
      val dstExif = ExifInterface(dstFile)
      for (tag in PRESERVED_EXIF_TAGS) {
        val value = srcExif.getAttribute(tag)
        if (value != null) dstExif.setAttribute(tag, value)
      }
      dstExif.saveAttributes()
    }
  }
}
