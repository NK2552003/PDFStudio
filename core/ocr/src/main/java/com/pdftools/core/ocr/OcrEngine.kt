package com.pdftools.core.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import java.io.ByteArrayOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Normalized bounding box in [0f..1f] page image coordinates (top-left origin).
 */
data class OcrWordBox(
  val text: String,
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
  val confidence: Float = 0.9f,
)

data class OcrLineBox(
  val text: String,
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
  val words: List<OcrWordBox>,
  val confidence: Float = 0.9f,
)

data class OcrBlockBox(
  val text: String,
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
  val lines: List<OcrLineBox>,
  val confidence: Float = 0.9f,
)

data class OcrPageResult(
  val pageIndex: Int,
  val fullText: String,
  val words: List<OcrWordBox>,
  val lines: List<OcrLineBox> = emptyList(),
  val blocks: List<OcrBlockBox> = emptyList(),
  val averageConfidence: Float = if (words.isEmpty()) 0f else words.map { it.confidence }.average().toFloat(),
)

enum class OcrProvider {
  ML_KIT,
  TESSERACT,
}

data class OcrRequestOptions(
  val provider: OcrProvider = OcrProvider.ML_KIT,
  val languages: List<String> = listOf("eng"),
  val dpi: Int = 200,
  val deskew: Boolean = false,
  val skipPagesWithExistingText: Boolean = true,
) {
  val primaryLanguage: String
    get() = languages.firstOrNull { it.isNotBlank() } ?: "eng"

  val clampedDpi: Int
    get() = dpi.coerceIn(150, 400)
}

/**
 * Contract for offline OCR engines (ML Kit default / Tesseract multi-language packs).
 * Shared across Phase 3 (PDF OCR) and Phase 5 (Convert from PDF scanned-page fallback).
 */
interface OcrEngine {
  suspend fun recognizePage(pageIndex: Int, imageBytes: ByteArray, languageTag: String): OcrPageResult

  /**
   * Recognizes structured blocks, lines, and words directly from an in-memory [Bitmap].
   */
  suspend fun recognize(
    bitmap: Bitmap,
    languages: List<String> = listOf("eng"),
    pageIndex: Int = 0,
  ): OcrPageResult {
    val bytes =
      ByteArrayOutputStream().use { out ->
        bitmap.compress(Bitmap.CompressFormat.PNG, 100, out)
        out.toByteArray()
      }
    return recognizePage(pageIndex, bytes, languages.firstOrNull().orEmpty().ifBlank { "eng" })
  }
}

/**
 * Shared coordinator over [MlKitOcrEngine] (default) and [TesseractOcrEngine] (downloadable packs)
 * with optional lightweight deskew preprocessing.
 */
@Singleton
class UnifiedOcrCoordinator @Inject constructor(
  private val tesseractOcrEngine: TesseractOcrEngine,
  val languageManager: TesseractLanguageManager,
) {
  private val mlKitEngine = MlKitOcrEngine()

  fun engineFor(provider: OcrProvider): OcrEngine =
    when (provider) {
      OcrProvider.ML_KIT -> mlKitEngine
      OcrProvider.TESSERACT -> tesseractOcrEngine
    }

  suspend fun recognizeBitmap(
    pageIndex: Int,
    bitmap: Bitmap,
    options: OcrRequestOptions,
    customEngine: OcrEngine? = null,
  ): OcrPageResult {
    val prepared = if (options.deskew) deskewBitmap(bitmap) else bitmap
    return try {
      val engine = customEngine ?: resolveBestEngine(options)
      engine.recognize(prepared, options.languages, pageIndex)
    } finally {
      if (prepared !== bitmap) prepared.recycle()
    }
  }

  suspend fun recognizeBytes(
    pageIndex: Int,
    imageBytes: ByteArray,
    options: OcrRequestOptions,
    customEngine: OcrEngine? = null,
  ): OcrPageResult {
    val engine = customEngine ?: resolveBestEngine(options)
    if (!options.deskew) {
      return engine.recognizePage(pageIndex, imageBytes, options.primaryLanguage)
    }
    val bmp = BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
      ?: return engine.recognizePage(pageIndex, imageBytes, options.primaryLanguage)
    return try {
      recognizeBitmap(pageIndex, bmp, options, customEngine = engine)
    } finally {
      bmp.recycle()
    }
  }

  private fun resolveBestEngine(options: OcrRequestOptions): OcrEngine {
    if (options.provider == OcrProvider.TESSERACT && languageManager.isInstalled(options.primaryLanguage)) {
      return tesseractOcrEngine
    }
    // If a non-Latin language (Hindi/Arabic/CJK/Russian) is requested and installed in Tesseract, use it
    val lang = options.primaryLanguage
    if (lang in setOf("hin", "ara", "chi_sim", "jpn", "kor", "rus") && languageManager.isInstalled(lang)) {
      return tesseractOcrEngine
    }
    return if (options.provider == OcrProvider.TESSERACT) tesseractOcrEngine else mlKitEngine
  }

  private fun deskewBitmap(bitmap: Bitmap): Bitmap {
    return runCatching {
      val sampleW = 180
      val sampleH = ((bitmap.height.toFloat() / bitmap.width.coerceAtLeast(1)) * sampleW).roundToInt().coerceIn(60, 260)
      val small = Bitmap.createScaledBitmap(bitmap, sampleW, sampleH, true)
      var bestAngle = 0f
      var bestScore = Double.NEGATIVE_INFINITY
      val angles = floatArrayOf(-3f, -2f, -1f, 0f, 1f, 2f, 3f)
      try {
        for (angle in angles) {
          val rotated =
            if (angle == 0f) small
            else {
              val m = Matrix().apply { postRotate(angle) }
              Bitmap.createBitmap(small, 0, 0, small.width, small.height, m, true)
            }
          try {
            val score = horizontalProjectionVariance(rotated)
            if (score > bestScore) {
              bestScore = score
              bestAngle = angle
            }
          } finally {
            if (rotated !== small) rotated.recycle()
          }
        }
      } finally {
        small.recycle()
      }

      if (abs(bestAngle) < 0.5f) {
        bitmap
      } else {
        val m = Matrix().apply { postRotate(bestAngle) }
        Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, m, true)
      }
    }.getOrDefault(bitmap)
  }

  private fun horizontalProjectionVariance(bmp: Bitmap): Double {
    val w = bmp.width
    val h = bmp.height
    val rowSums = DoubleArray(h)
    val pixels = IntArray(w)
    for (y in 0 until h) {
      bmp.getPixels(pixels, 0, w, 0, y, w, 1)
      var dark = 0
      for (x in 0 until w step 2) {
        val px = pixels[x]
        val r = (px shr 16) and 0xFF
        val g = (px shr 8) and 0xFF
        val b = px and 0xFF
        if ((r + g + b) / 3 < 170) dark++
      }
      rowSums[y] = dark.toDouble()
    }
    val mean = rowSums.average()
    var variance = 0.0
    for (v in rowSums) {
      val d = v - mean
      variance += d * d
    }
    return variance / h.coerceAtLeast(1)
  }
}
