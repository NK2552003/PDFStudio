package com.pdftools.core.pdf

import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.serialization.Serializable
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min

/**
 * Pure normalized coordinates in visual screen space:
 * x in [0, 1] left-to-right, y in [0, 1] top-to-bottom.
 */
@Serializable
data class NormalizedPoint(
  val x: Float,
  val y: Float,
)

/**
 * Axis-aligned rectangle in normalized visual screen space (top-left origin).
 */
@Serializable
data class NormalizedRect(
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
) {
  val width: Float get() = (right - left).coerceAtLeast(0f)
  val height: Float get() = (bottom - top).coerceAtLeast(0f)
  val centerX: Float get() = (left + right) / 2f
  val centerY: Float get() = (top + bottom) / 2f

  fun clamped(): NormalizedRect {
    val l = min(left, right).coerceIn(0f, 1f)
    val r = max(left, right).coerceIn(0f, 1f)
    val t = min(top, bottom).coerceIn(0f, 1f)
    val b = max(top, bottom).coerceIn(0f, 1f)
    return NormalizedRect(l, t, r, b)
  }
}

data class PdfPoint(
  val x: Float,
  val y: Float,
)

/**
 * Pure Kotlin bidirectional coordinate mapper between visual screen space (top-left origin,
 * normalized [0..1] or viewport pixels) and PDF user-space points (bottom-left origin),
 * accurately accounting for page rotation (0/90/180/270 deg) and non-zero MediaBox/CropBox origins.
 */
object PdfCoordinateMapper {

  fun normalizeRotation(rotationDegrees: Int): Int {
    val mod = ((rotationDegrees % 360) + 360) % 360
    return when {
      mod in 45..134 -> 90
      mod in 135..224 -> 180
      mod in 225..314 -> 270
      else -> 0
    }
  }

  fun effectiveBox(page: PDPage): PDRectangle = page.cropBox ?: page.mediaBox

  /** Visual width and height in points AFTER applying page rotation. */
  fun visualDimensions(box: PDRectangle, rotationDegrees: Int): Pair<Float, Float> {
    val rot = normalizeRotation(rotationDegrees)
    return if (rot == 90 || rot == 270) {
      box.height to box.width
    } else {
      box.width to box.height
    }
  }

  /** Converts a visual normalized point [0..1] to PDF user-space points. */
  fun normalizedToPdfPoint(
    point: NormalizedPoint,
    box: PDRectangle,
    rotationDegrees: Int,
  ): PdfPoint {
    val llx = box.lowerLeftX
    val lly = box.lowerLeftY
    val w = box.width
    val h = box.height
    return when (normalizeRotation(rotationDegrees)) {
      90 -> PdfPoint(x = llx + point.y * w, y = lly + point.x * h)
      180 -> PdfPoint(x = llx + (1f - point.x) * w, y = lly + point.y * h)
      270 -> PdfPoint(x = llx + (1f - point.y) * w, y = lly + (1f - point.x) * h)
      else -> PdfPoint(x = llx + point.x * w, y = lly + (1f - point.y) * h)
    }
  }

  /** Converts a PDF user-space point back to visual normalized coordinates [0..1]. */
  fun pdfPointToNormalized(
    point: PdfPoint,
    box: PDRectangle,
    rotationDegrees: Int,
  ): NormalizedPoint {
    val llx = box.lowerLeftX
    val lly = box.lowerLeftY
    val w = box.width.takeIf { it > 0.0001f } ?: 1f
    val h = box.height.takeIf { it > 0.0001f } ?: 1f
    val rx = (point.x - llx) / w
    val ry = (point.y - lly) / h
    return when (normalizeRotation(rotationDegrees)) {
      90 -> NormalizedPoint(x = ry, y = rx)
      180 -> NormalizedPoint(x = 1f - rx, y = ry)
      270 -> NormalizedPoint(x = 1f - ry, y = 1f - rx)
      else -> NormalizedPoint(x = rx, y = 1f - ry)
    }
  }

  /** Converts a screen pixel coordinate inside a viewport of [viewportWidth]x[viewportHeight] to PDF points. */
  fun screenPxToPdfPoint(
    screenX: Float,
    screenY: Float,
    viewportWidth: Float,
    viewportHeight: Float,
    box: PDRectangle,
    rotationDegrees: Int,
  ): PdfPoint {
    val nx = if (viewportWidth > 0f) screenX / viewportWidth else 0f
    val ny = if (viewportHeight > 0f) screenY / viewportHeight else 0f
    return normalizedToPdfPoint(NormalizedPoint(nx, ny), box, rotationDegrees)
  }

  /** Converts a PDF point to viewport pixel coordinates. */
  fun pdfPointToScreenPx(
    point: PdfPoint,
    viewportWidth: Float,
    viewportHeight: Float,
    box: PDRectangle,
    rotationDegrees: Int,
  ): Pair<Float, Float> {
    val norm = pdfPointToNormalized(point, box, rotationDegrees)
    return (norm.x * viewportWidth) to (norm.y * viewportHeight)
  }

  /** Converts a visual normalized rectangle to an axis-aligned PDF [PDRectangle]. */
  fun normalizedRectToPdfRect(
    rect: NormalizedRect,
    box: PDRectangle,
    rotationDegrees: Int,
  ): PDRectangle {
    val c = rect.clamped()
    val p1 = normalizedToPdfPoint(NormalizedPoint(c.left, c.top), box, rotationDegrees)
    val p2 = normalizedToPdfPoint(NormalizedPoint(c.right, c.bottom), box, rotationDegrees)
    val minX = min(p1.x, p2.x)
    val minY = min(p1.y, p2.y)
    val maxX = max(p1.x, p2.x)
    val maxY = max(p1.y, p2.y)
    return PDRectangle(minX, minY, abs(maxX - minX), abs(maxY - minY))
  }

  /** Converts a PDF [PDRectangle] back into visual normalized coordinates [0..1]. */
  fun pdfRectToNormalized(
    pdfRect: PDRectangle,
    box: PDRectangle,
    rotationDegrees: Int,
  ): NormalizedRect {
    val n1 = pdfPointToNormalized(PdfPoint(pdfRect.lowerLeftX, pdfRect.lowerLeftY), box, rotationDegrees)
    val n2 = pdfPointToNormalized(PdfPoint(pdfRect.upperRightX, pdfRect.upperRightY), box, rotationDegrees)
    return NormalizedRect(
      left = min(n1.x, n2.x),
      top = min(n1.y, n2.y),
      right = max(n1.x, n2.x),
      bottom = max(n1.y, n2.y),
    )
  }

  /**
   * Builds a PDF transformation [Matrix] that maps visual-space coordinates (origin at visual
   * bottom-left `(0, 0)` with visual dimensions `(visualW, visualH)`) directly into the page's
   * native PDF user-space coordinates (accounting for CropBox/MediaBox origin and page rotation).
   *
   * Applying `contentStream.transform(visualToPdfSpaceMatrix(box, rotation))` lets callers draw
   * upright text, shapes, stamps, and images in intuitive visual coordinates regardless of page
   * rotation or offset MediaBox!
   */
  fun visualToPdfSpaceMatrix(box: PDRectangle, rotationDegrees: Int): Matrix {
    val llx = box.lowerLeftX
    val lly = box.lowerLeftY
    val w = box.width
    val h = box.height
    return when (normalizeRotation(rotationDegrees)) {
      // Visual (0,0) = bottom-left = PDF (urx, lly); +vx goes PDF +y; +vy goes PDF -x
      90 -> Matrix(0f, 1f, -1f, 0f, llx + w, lly)
      // Visual (0,0) = bottom-left = PDF (urx, ury); +vx goes PDF -x; +vy goes PDF -y
      180 -> Matrix(-1f, 0f, 0f, -1f, llx + w, lly + h)
      // Visual (0,0) = bottom-left = PDF (llx, ury); +vx goes PDF -y; +vy goes PDF +x
      270 -> Matrix(0f, -1f, 1f, 0f, llx, lly + h)
      // Visual (0,0) = bottom-left = PDF (llx, lly)
      else -> Matrix(1f, 0f, 0f, 1f, llx, lly)
    }
  }
}
