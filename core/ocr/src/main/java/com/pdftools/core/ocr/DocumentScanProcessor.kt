package com.pdftools.core.ocr

import android.app.Activity
import android.content.Intent
import android.content.IntentSender
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import com.google.mlkit.vision.documentscanner.GmsDocumentScannerOptions
import com.google.mlkit.vision.documentscanner.GmsDocumentScanning
import com.google.mlkit.vision.documentscanner.GmsDocumentScanningResult
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import org.opencv.android.OpenCVLoader
import org.opencv.android.Utils
import org.opencv.core.Core
import org.opencv.core.CvType
import org.opencv.core.Mat
import org.opencv.core.MatOfPoint
import org.opencv.core.MatOfPoint2f
import org.opencv.core.Point
import org.opencv.core.Scalar
import org.opencv.core.Size
import org.opencv.imgproc.Imgproc
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.hypot
import kotlin.math.max
import kotlin.math.roundToInt

enum class ScanFilter(val label: String) {
  ORIGINAL("Original"),
  ENHANCE("Enhance"),
  GRAYSCALE("Grayscale"),
  BLACK_AND_WHITE("B&W"),
}

data class NormalizedCorner(val x: Float, val y: Float)

data class ScanQuad(
  val topLeft: NormalizedCorner = NormalizedCorner(0.06f, 0.06f),
  val topRight: NormalizedCorner = NormalizedCorner(0.94f, 0.06f),
  val bottomRight: NormalizedCorner = NormalizedCorner(0.94f, 0.94f),
  val bottomLeft: NormalizedCorner = NormalizedCorner(0.06f, 0.94f),
) {
  fun asList(): List<NormalizedCorner> = listOf(topLeft, topRight, bottomRight, bottomLeft)

  fun withCorner(index: Int, x: Float, y: Float): ScanQuad {
    val c = NormalizedCorner(x.coerceIn(0f, 1f), y.coerceIn(0f, 1f))
    return when (index) {
      0 -> copy(topLeft = c)
      1 -> copy(topRight = c)
      2 -> copy(bottomRight = c)
      else -> copy(bottomLeft = c)
    }
  }
}

data class ScanProcessOptions(
  val quad: ScanQuad? = null,
  val autoDeskew: Boolean = true,
  val removeShadows: Boolean = true,
  val contrastBoost: Float = 1.18f,
  val filter: ScanFilter = ScanFilter.ENHANCE,
  val rotationDegrees: Int = 0,
)

/**
 * On-device document scanner & scan straightener powered by OpenCV (with pure Android Canvas/Bitmap
 * fallback when running on JVM/headless test environments without native OpenCV libraries).
 */
@Singleton
class DocumentScanProcessor @Inject constructor() {

  @Volatile private var openCvChecked = false
  @Volatile private var openCvAvailable = false

  fun ensureOpenCv(): Boolean {
    if (!openCvChecked) {
      openCvAvailable = runCatching { OpenCVLoader.initLocal() }.getOrDefault(false)
      openCvChecked = true
    }
    return openCvAvailable
  }

  /**
   * Automatically detects the 4 normalized document corners in [source].
   */
  suspend fun detectDocumentQuad(source: Bitmap): ScanQuad =
    withContext(Dispatchers.Default) {
      if (!ensureOpenCv()) {
        return@withContext ScanQuad()
      }
      val rgba = Mat()
      val gray = Mat()
      val blurred = Mat()
      val edges = Mat()
      val hierarchy = Mat()
      try {
        Utils.bitmapToMat(source, rgba)
        val scale = (640.0 / max(source.width, source.height).coerceAtLeast(1)).coerceAtMost(1.0)
        val resized = Mat()
        if (scale < 1.0) {
          Imgproc.resize(rgba, resized, Size(source.width * scale, source.height * scale))
        } else {
          rgba.copyTo(resized)
        }
        try {
          Imgproc.cvtColor(resized, gray, Imgproc.COLOR_RGBA2GRAY)
          Imgproc.GaussianBlur(gray, blurred, Size(5.0, 5.0), 0.0)
          Imgproc.Canny(blurred, edges, 50.0, 150.0)
          val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_RECT, Size(3.0, 3.0))
          Imgproc.dilate(edges, edges, kernel)
          kernel.release()

          val contours = ArrayList<MatOfPoint>()
          Imgproc.findContours(edges, contours, hierarchy, Imgproc.RETR_EXTERNAL, Imgproc.CHAIN_APPROX_SIMPLE)

          val minArea = resized.width() * resized.height() * 0.14
          var bestQuad: Array<Point>? = null
          var bestArea = minArea

          for (contour in contours) {
            val area = Imgproc.contourArea(contour)
            if (area > bestArea) {
              val curve = MatOfPoint2f(*contour.toArray())
              val peri = Imgproc.arcLength(curve, true)
              val approx = MatOfPoint2f()
              Imgproc.approxPolyDP(curve, approx, 0.02 * peri, true)
              if (approx.total() == 4L) {
                bestArea = area
                bestQuad = approx.toArray()
              }
              curve.release()
              approx.release()
            }
            contour.release()
          }

          if (bestQuad != null) {
            val ordered = orderCornersClockwise(bestQuad)
            val rw = resized.width().toFloat().coerceAtLeast(1f)
            val rh = resized.height().toFloat().coerceAtLeast(1f)
            return@withContext ScanQuad(
              topLeft = NormalizedCorner((ordered[0].x / rw).toFloat().coerceIn(0f, 1f), (ordered[0].y / rh).toFloat().coerceIn(0f, 1f)),
              topRight = NormalizedCorner((ordered[1].x / rw).toFloat().coerceIn(0f, 1f), (ordered[1].y / rh).toFloat().coerceIn(0f, 1f)),
              bottomRight = NormalizedCorner((ordered[2].x / rw).toFloat().coerceIn(0f, 1f), (ordered[2].y / rh).toFloat().coerceIn(0f, 1f)),
              bottomLeft = NormalizedCorner((ordered[3].x / rw).toFloat().coerceIn(0f, 1f), (ordered[3].y / rh).toFloat().coerceIn(0f, 1f)),
            )
          }
        } finally {
          resized.release()
        }
      } catch (_: Throwable) {
        // Fallback to clean inset quad
      } finally {
        rgba.release()
        gray.release()
        blurred.release()
        edges.release()
        hierarchy.release()
      }
      ScanQuad()
    }

  /**
   * Full document straightening pipeline: perspective correction -> optional deskew ->
   * shadow removal -> filter & contrast -> rotation.
   */
  suspend fun processScan(source: Bitmap, options: ScanProcessOptions): Bitmap =
    withContext(Dispatchers.Default) {
      var working =
        if (options.quad != null) {
          applyPerspectiveWarp(source, options.quad)
        } else {
          source.copy(Bitmap.Config.ARGB_8888, true)
        }

      if (options.autoDeskew && options.quad == null) {
        val angle = estimateSkewAngleDegrees(working)
        if (abs(angle) in 0.4f..18f) {
          val rotated = rotateBitmap(working, -angle)
          if (rotated !== working) working.recycle()
          working = rotated
        }
      }

      if (options.removeShadows || options.filter != ScanFilter.ORIGINAL || abs(options.contrastBoost - 1f) > 0.02f) {
        val enhanced = applyEnhancementAndFilter(working, options)
        if (enhanced !== working) working.recycle()
        working = enhanced
      }

      val rot = ((options.rotationDegrees % 360) + 360) % 360
      if (rot != 0) {
        val rotated = rotateBitmap(working, rot.toFloat())
        if (rotated !== working) working.recycle()
        working = rotated
      }

      working
    }

  fun applyPerspectiveWarp(source: Bitmap, quad: ScanQuad): Bitmap {
    val w = source.width.toFloat().coerceAtLeast(1f)
    val h = source.height.toFloat().coerceAtLeast(1f)
    val tl = Point((quad.topLeft.x * w).toDouble(), (quad.topLeft.y * h).toDouble())
    val tr = Point((quad.topRight.x * w).toDouble(), (quad.topRight.y * h).toDouble())
    val br = Point((quad.bottomRight.x * w).toDouble(), (quad.bottomRight.y * h).toDouble())
    val bl = Point((quad.bottomLeft.x * w).toDouble(), (quad.bottomLeft.y * h).toDouble())

    val dstW = max(hypot(tr.x - tl.x, tr.y - tl.y), hypot(br.x - bl.x, br.y - bl.y)).roundToInt().coerceIn(64, 4096)
    val dstH = max(hypot(bl.x - tl.x, bl.y - tl.y), hypot(br.x - tr.x, br.y - tr.y)).roundToInt().coerceIn(64, 4096)

    if (ensureOpenCv()) {
      val srcMat = Mat()
      val dstMat = Mat()
      val srcPts = MatOfPoint2f(tl, tr, br, bl)
      val dstPts =
        MatOfPoint2f(
          Point(0.0, 0.0),
          Point(dstW.toDouble() - 1.0, 0.0),
          Point(dstW.toDouble() - 1.0, dstH.toDouble() - 1.0),
          Point(0.0, dstH.toDouble() - 1.0),
        )
      var transform: Mat? = null
      try {
        Utils.bitmapToMat(source, srcMat)
        transform = Imgproc.getPerspectiveTransform(srcPts, dstPts)
        Imgproc.warpPerspective(srcMat, dstMat, transform, Size(dstW.toDouble(), dstH.toDouble()))
        val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
        Utils.matToBitmap(dstMat, out)
        return out
      } catch (_: Throwable) {
        // Fallback below
      } finally {
        srcMat.release()
        dstMat.release()
        srcPts.release()
        dstPts.release()
        transform?.release()
      }
    }

    // Pure Android Canvas poly-to-poly perspective fallback
    val out = Bitmap.createBitmap(dstW, dstH, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val matrix = Matrix()
    val srcArr =
      floatArrayOf(
        tl.x.toFloat(), tl.y.toFloat(),
        tr.x.toFloat(), tr.y.toFloat(),
        br.x.toFloat(), br.y.toFloat(),
        bl.x.toFloat(), bl.y.toFloat(),
      )
    val dstArr = floatArrayOf(0f, 0f, dstW.toFloat(), 0f, dstW.toFloat(), dstH.toFloat(), 0f, dstH.toFloat())
    matrix.setPolyToPoly(srcArr, 0, dstArr, 0, 4)
    canvas.drawBitmap(source, matrix, Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
    return out
  }

  fun estimateSkewAngleDegrees(source: Bitmap): Float {
    if (!ensureOpenCv()) return 0f
    val rgba = Mat()
    val gray = Mat()
    val edges = Mat()
    val lines = Mat()
    try {
      Utils.bitmapToMat(source, rgba)
      Imgproc.cvtColor(rgba, gray, Imgproc.COLOR_RGBA2GRAY)
      Imgproc.Canny(gray, edges, 50.0, 150.0)
      Imgproc.HoughLinesP(edges, lines, 1.0, Math.PI / 180.0, 80, source.width * 0.2, 20.0)
      val angles = mutableListOf<Double>()
      for (i in 0 until lines.rows()) {
        val vec = lines.get(i, 0) ?: continue
        val dx = vec[2] - vec[0]
        val dy = vec[3] - vec[1]
        val deg = Math.toDegrees(atan2(dy, dx))
        if (abs(deg) <= 20.0) angles.add(deg)
      }
      if (angles.isEmpty()) return 0f
      angles.sort()
      return angles[angles.size / 2].toFloat()
    } catch (_: Throwable) {
      return 0f
    } finally {
      rgba.release()
      gray.release()
      edges.release()
      lines.release()
    }
  }

  private fun applyEnhancementAndFilter(source: Bitmap, options: ScanProcessOptions): Bitmap {
    if (ensureOpenCv()) {
      val rgba = Mat()
      val rgb = Mat()
      try {
        Utils.bitmapToMat(source, rgba)
        Imgproc.cvtColor(rgba, rgb, Imgproc.COLOR_RGBA2RGB)

        val shadowRemoved =
          if (options.removeShadows) {
            removeShadowsOpenCv(rgb)
          } else {
            rgb.clone()
          }

        val resultMat = Mat()
        try {
          when (options.filter) {
            ScanFilter.ORIGINAL -> shadowRemoved.copyTo(resultMat)
            ScanFilter.GRAYSCALE -> {
              val g = Mat()
              Imgproc.cvtColor(shadowRemoved, g, Imgproc.COLOR_RGB2GRAY)
              g.convertTo(g, -1, options.contrastBoost.toDouble(), 6.0)
              Imgproc.cvtColor(g, resultMat, Imgproc.COLOR_GRAY2RGBA)
              g.release()
            }
            ScanFilter.BLACK_AND_WHITE -> {
              val g = Mat()
              val bw = Mat()
              Imgproc.cvtColor(shadowRemoved, g, Imgproc.COLOR_RGB2GRAY)
              Imgproc.adaptiveThreshold(
                g,
                bw,
                255.0,
                Imgproc.ADAPTIVE_THRESH_GAUSSIAN_C,
                Imgproc.THRESH_BINARY,
                21,
                11.0,
              )
              Imgproc.cvtColor(bw, resultMat, Imgproc.COLOR_GRAY2RGBA)
              g.release()
              bw.release()
            }
            ScanFilter.ENHANCE -> {
              val lab = Mat()
              Imgproc.cvtColor(shadowRemoved, lab, Imgproc.COLOR_RGB2Lab)
              val channels = ArrayList<Mat>()
              Core.split(lab, channels)
              val clahe = Imgproc.createCLAHE(2.2, Size(8.0, 8.0))
              clahe.apply(channels[0], channels[0])
              Core.merge(channels, lab)
              val enhancedRgb = Mat()
              Imgproc.cvtColor(lab, enhancedRgb, Imgproc.COLOR_Lab2RGB)
              enhancedRgb.convertTo(enhancedRgb, -1, options.contrastBoost.toDouble(), 4.0)
              Imgproc.cvtColor(enhancedRgb, resultMat, Imgproc.COLOR_RGB2RGBA)
              channels.forEach { it.release() }
              lab.release()
              enhancedRgb.release()
            }
          }

          if (resultMat.channels() == 3) {
            Imgproc.cvtColor(resultMat, resultMat, Imgproc.COLOR_RGB2RGBA)
          }
          val out = Bitmap.createBitmap(resultMat.cols(), resultMat.rows(), Bitmap.Config.ARGB_8888)
          Utils.matToBitmap(resultMat, out)
          return out
        } finally {
          shadowRemoved.release()
          resultMat.release()
        }
      } catch (_: Throwable) {
        // Fallback below
      } finally {
        rgba.release()
        rgb.release()
      }
    }

    // Pure Android ColorMatrix fallback
    val out = Bitmap.createBitmap(source.width, source.height, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(out)
    val paint = Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG)
    val cm = ColorMatrix()
    when (options.filter) {
      ScanFilter.ORIGINAL -> {
        if (options.removeShadows) applyContrastMatrix(cm, options.contrastBoost, 8f)
      }
      ScanFilter.GRAYSCALE -> {
        cm.setSaturation(0f)
        applyContrastMatrix(cm, options.contrastBoost, 6f)
      }
      ScanFilter.BLACK_AND_WHITE -> {
        cm.setSaturation(0f)
        applyContrastMatrix(cm, 2.4f, -150f)
      }
      ScanFilter.ENHANCE -> {
        applyContrastMatrix(cm, (options.contrastBoost * 1.12f).coerceAtMost(2f), 10f)
      }
    }
    paint.colorFilter = ColorMatrixColorFilter(cm)
    canvas.drawBitmap(source, 0f, 0f, paint)
    return out
  }

  private fun removeShadowsOpenCv(rgb: Mat): Mat {
    val channels = ArrayList<Mat>()
    Core.split(rgb, channels)
    val normPlanes = ArrayList<Mat>()
    val kernel = Imgproc.getStructuringElement(Imgproc.MORPH_ELLIPSE, Size(7.0, 7.0))
    try {
      for (plane in channels) {
        val dilated = Mat()
        val bg = Mat()
        val diff = Mat()
        val norm = Mat()
        Imgproc.dilate(plane, dilated, kernel)
        Imgproc.medianBlur(dilated, bg, 21)
        Core.absdiff(plane, bg, diff)
        Core.subtract(Mat(diff.size(), CvType.CV_8UC1, Scalar(255.0)), diff, diff)
        Core.normalize(diff, norm, 0.0, 255.0, Core.NORM_MINMAX, CvType.CV_8UC1)
        normPlanes.add(norm)
        dilated.release()
        bg.release()
        diff.release()
      }
      val merged = Mat()
      Core.merge(normPlanes, merged)
      return merged
    } finally {
      kernel.release()
      channels.forEach { it.release() }
      normPlanes.forEach { it.release() }
    }
  }

  private fun applyContrastMatrix(target: ColorMatrix, contrast: Float, brightness: Float) {
    val t = (-0.5f * contrast + 0.5f) * 255f + brightness
    val cMatrix =
      ColorMatrix(
        floatArrayOf(
          contrast, 0f, 0f, 0f, t,
          0f, contrast, 0f, 0f, t,
          0f, 0f, contrast, 0f, t,
          0f, 0f, 0f, 1f, 0f,
        )
      )
    target.postConcat(cMatrix)
  }

  private fun rotateBitmap(source: Bitmap, degrees: Float): Bitmap {
    val matrix = Matrix().apply { postRotate(degrees) }
    return Bitmap.createBitmap(source, 0, 0, source.width, source.height, matrix, true)
  }

  private fun orderCornersClockwise(pts: Array<Point>): Array<Point> {
    val sortedSum = pts.sortedBy { it.x + it.y }
    val tl = sortedSum.first()
    val br = sortedSum.last()
    val remaining = pts.filter { it !== tl && it !== br }
    val tr = remaining.minByOrNull { it.y - it.x } ?: pts[1]
    val bl = remaining.maxByOrNull { it.y - it.x } ?: pts[3]
    return arrayOf(tl, tr, br, bl)
  }
}

/**
 * Helper around Play Services ML Kit Document Scanner with graceful fallback signal
 * when Google Play Services / ML Kit Document Scanner is unavailable on the device.
 */
object MlKitDocumentScannerHelper {
  suspend fun requestScanIntentSender(
    activity: Activity,
    pageLimit: Int = 20,
  ): Result<IntentSender> =
    suspendCancellableCoroutine { cont ->
      try {
        val options =
          GmsDocumentScannerOptions.Builder()
            .setGalleryImportAllowed(true)
            .setPageLimit(pageLimit.coerceIn(1, 50))
            .setResultFormats(GmsDocumentScannerOptions.RESULT_FORMAT_JPEG)
            .setScannerMode(GmsDocumentScannerOptions.SCANNER_MODE_FULL)
            .build()
        val scanner = GmsDocumentScanning.getClient(options)
        scanner
          .getStartScanIntent(activity)
          .addOnSuccessListener { sender ->
            if (cont.isActive) cont.resume(Result.success(sender))
          }
          .addOnFailureListener { err ->
            if (cont.isActive) cont.resume(Result.failure(err))
          }
      } catch (t: Throwable) {
        if (cont.isActive) cont.resume(Result.failure(t))
      }
    }

  fun parseScannedImageUris(resultIntent: Intent?): List<Uri> {
    val scanResult = GmsDocumentScanningResult.fromActivityResultIntent(resultIntent) ?: return emptyList()
    return scanResult.pages?.map { it.imageUri }.orEmpty()
  }
}
