package com.pdftools.core.pdf.usecase

import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.common.BitMatrix
import com.google.zxing.qrcode.QRCodeWriter
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ==================== QR CODE GENERATOR ====================

enum class QrContentType(val label: String) {
  TEXT("Text"),
  URL("URL"),
  WIFI("Wi-Fi"),
  VCARD("vCard"),
  EMAIL("Email"),
  PHONE("Phone"),
  SMS("SMS"),
  GEO("Location"),
}

enum class QrErrorCorrection(val label: String, val zxing: ErrorCorrectionLevel) {
  L("Low (7%)", ErrorCorrectionLevel.L),
  M("Medium (15%)", ErrorCorrectionLevel.M),
  Q("Quartile (25%)", ErrorCorrectionLevel.Q),
  H("High (30%)", ErrorCorrectionLevel.H),
}

enum class QrExportFormat(val label: String, val extension: String, val mimeType: String) {
  PNG("PNG", "png", "image/png"),
  SVG("SVG", "svg", "image/svg+xml"),
  PDF("PDF", "pdf", "application/pdf"),
}

data class QrPayloadInput(
  val type: QrContentType = QrContentType.URL,
  val primaryText: String = "",
  val secondaryText: String = "",
  val tertiaryText: String = "",
  val wifiEncryption: String = "WPA",
) {
  fun buildEncodedPayload(): String {
    val p = primaryText.trim()
    val s = secondaryText.trim()
    val t = tertiaryText.trim()
    return when (type) {
      QrContentType.TEXT -> p
      QrContentType.URL ->
        if (p.startsWith("http://", true) || p.startsWith("https://", true)) p
        else if (p.isNotEmpty()) "https://$p" else ""
      QrContentType.WIFI -> "WIFI:T:${wifiEncryption.ifBlank { "WPA" }};S:${escapeWifi(p)};P:${escapeWifi(s)};;"
      QrContentType.VCARD ->
        buildString {
          appendLine("BEGIN:VCARD")
          appendLine("VERSION:3.0")
          appendLine("FN:$p")
          if (s.isNotBlank()) appendLine("TEL:$s")
          if (t.isNotBlank()) appendLine("EMAIL:$t")
          append("END:VCARD")
        }
      QrContentType.EMAIL ->
        if (s.isBlank() && t.isBlank()) "mailto:$p"
        else "mailto:$p?subject=${urlEncode(s)}&body=${urlEncode(t)}"
      QrContentType.PHONE -> "tel:$p"
      QrContentType.SMS -> if (s.isBlank()) "smsto:$p" else "smsto:$p:$s"
      QrContentType.GEO -> "geo:$p,$s"
    }
  }

  private fun escapeWifi(v: String): String = v.replace("\\", "\\\\").replace(";", "\\;").replace(",", "\\,").replace(":", "\\:")
  private fun urlEncode(v: String): String = java.net.URLEncoder.encode(v, "UTF-8").replace("+", "%20")
}

data class QrRenderOptions(
  val sizePx: Int = 1024,
  val foregroundRgb: Int = 0x111827,
  val backgroundRgb: Int = 0xFFFFFF,
  val errorCorrection: QrErrorCorrection = QrErrorCorrection.M,
  val quietZoneModules: Int = 2,
)

@Singleton
class QrCodeUseCase @Inject constructor() {

  fun encodeMatrix(payload: String, options: QrRenderOptions = QrRenderOptions()): BitMatrix {
    require(payload.isNotBlank()) { "Enter content to encode in the QR code." }
    val hints =
      mapOf(
        EncodeHintType.ERROR_CORRECTION to options.errorCorrection.zxing,
        EncodeHintType.CHARACTER_SET to "UTF-8",
        EncodeHintType.MARGIN to options.quietZoneModules.coerceIn(0, 6),
      )
    return QRCodeWriter().encode(payload, BarcodeFormat.QR_CODE, 0, 0, hints)
  }

  fun renderToSvg(payload: String, options: QrRenderOptions = QrRenderOptions()): String {
    val matrix = encodeMatrix(payload, options)
    val fgHex = String.format("#%06X", options.foregroundRgb and 0xFFFFFF)
    val bgHex = String.format("#%06X", options.backgroundRgb and 0xFFFFFF)
    val sb = StringBuilder()
    sb.append("""<svg xmlns="http://www.w3.org/2000/svg" viewBox="0 0 ${matrix.width} ${matrix.height}" width="${options.sizePx}" height="${options.sizePx}" shape-rendering="crispEdges">""")
    sb.append("""<rect width="100%" height="100%" fill="$bgHex"/>""")
    sb.append("""<path fill="$fgHex" d="""")
    for (y in 0 until matrix.height) {
      for (x in 0 until matrix.width) {
        if (matrix.get(x, y)) {
          sb.append("M$x,${y}h1v1h-1z")
        }
      }
    }
    sb.append(""""/></svg>""")
    return sb.toString()
  }

  fun renderToBitmap(
    payload: String,
    options: QrRenderOptions = QrRenderOptions(),
    centerLogo: Bitmap? = null,
  ): Bitmap {
    val effOptions =
      if (centerLogo != null && options.errorCorrection == QrErrorCorrection.L) {
        options.copy(errorCorrection = QrErrorCorrection.H)
      } else {
        options
      }
    val matrix = encodeMatrix(payload, effOptions)
    val size = effOptions.sizePx.coerceIn(128, 2048)
    val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
    val canvas = Canvas(bmp)
    val bgColor = (0xFF shl 24) or (effOptions.backgroundRgb and 0xFFFFFF)
    val fgColor = (0xFF shl 24) or (effOptions.foregroundRgb and 0xFFFFFF)
    canvas.drawColor(bgColor)

    val paint = Paint().apply {
      color = fgColor
      style = Paint.Style.FILL
      isAntiAlias = false
    }
    val cellW = size.toFloat() / matrix.width.toFloat()
    val cellH = size.toFloat() / matrix.height.toFloat()
    for (y in 0 until matrix.height) {
      for (x in 0 until matrix.width) {
        if (matrix.get(x, y)) {
          canvas.drawRect(x * cellW, y * cellH, (x + 1) * cellW + 0.5f, (y + 1) * cellH + 0.5f, paint)
        }
      }
    }

    if (centerLogo != null && !centerLogo.isRecycled) {
      val logoBox = size * 0.22f
      val left = (size - logoBox) / 2f
      val top = (size - logoBox) / 2f
      val pad = logoBox * 0.12f
      val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = bgColor }
      canvas.drawRoundRect(
        RectF(left - pad, top - pad, left + logoBox + pad, top + logoBox + pad),
        pad,
        pad,
        bgPaint,
      )
      canvas.drawBitmap(centerLogo, null, RectF(left, top, left + logoBox, top + logoBox), Paint(Paint.FILTER_BITMAP_FLAG))
    }
    return bmp
  }

  suspend fun export(
    payload: String,
    format: QrExportFormat,
    options: QrRenderOptions,
    outputFile: File,
    centerLogo: Bitmap? = null,
  ): File =
    withContext(Dispatchers.IO) {
      outputFile.parentFile?.mkdirs()
      when (format) {
        QrExportFormat.SVG -> {
          outputFile.writeText(renderToSvg(payload, options), Charsets.UTF_8)
        }
        QrExportFormat.PNG -> {
          val bmp = renderToBitmap(payload, options, centerLogo)
          try {
            FileOutputStream(outputFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
          } finally {
            if (!bmp.isRecycled) bmp.recycle()
          }
        }
        QrExportFormat.PDF -> {
          val matrix = encodeMatrix(payload, options)
          PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
            val page = PDPage(PDRectangle.A4)
            doc.addPage(page)
            val qrDrawSize = 300f
            val originX = (page.mediaBox.width - qrDrawSize) / 2f
            val originY = (page.mediaBox.height - qrDrawSize) / 2f
            val cell = qrDrawSize / matrix.width.toFloat()
            PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { cs ->
              // Background
              cs.setNonStrokingColor(
                ((options.backgroundRgb shr 16) and 0xFF) / 255f,
                ((options.backgroundRgb shr 8) and 0xFF) / 255f,
                (options.backgroundRgb and 0xFF) / 255f,
              )
              cs.addRect(originX, originY, qrDrawSize, qrDrawSize)
              cs.fill()
              // Vector QR modules
              cs.setNonStrokingColor(
                ((options.foregroundRgb shr 16) and 0xFF) / 255f,
                ((options.foregroundRgb shr 8) and 0xFF) / 255f,
                (options.foregroundRgb and 0xFF) / 255f,
              )
              for (y in 0 until matrix.height) {
                for (x in 0 until matrix.width) {
                  if (matrix.get(x, y)) {
                    val pdfY = originY + qrDrawSize - (y + 1) * cell
                    cs.addRect(originX + x * cell, pdfY, cell, cell)
                  }
                }
              }
              cs.fill()

              // Optional center logo
              if (centerLogo != null && !centerLogo.isRecycled) {
                val baos = ByteArrayOutputStream()
                centerLogo.compress(Bitmap.CompressFormat.PNG, 100, baos)
                val pdImg = PDImageXObject.createFromByteArray(doc, baos.toByteArray(), "qr_logo")
                val logoSize = qrDrawSize * 0.22f
                val lx = originX + (qrDrawSize - logoSize) / 2f
                val ly = originY + (qrDrawSize - logoSize) / 2f
                cs.drawImage(pdImg, lx, ly, logoSize, logoSize)
              }

              // Caption
              val caption = payload.replace("\n", " ").take(80)
              cs.setNonStrokingColor(0.25f, 0.28f, 0.35f)
              cs.beginText()
              cs.setFont(PDType1Font.HELVETICA, 10f)
              val capW = runCatching { PDType1Font.HELVETICA.getStringWidth(caption) / 1000f * 10f }.getOrDefault(120f)
              cs.newLineAtOffset(((page.mediaBox.width - capW) / 2f).coerceAtLeast(36f), originY - 24f)
              runCatching { cs.showText(caption) }
              cs.endText()
            }
            doc.save(outputFile)
          }
        }
      }
      outputFile
    }
}

// ==================== PHOTO COLLAGE ====================

enum class CollageTemplate(val label: String, val slotCount: Int) {
  TWO_SIDE_BY_SIDE("2 Side-by-side", 2),
  TWO_STACKED("2 Stacked", 2),
  THREE_FEATURED("3 Featured", 3),
  FOUR_GRID("4 Grid (2×2)", 4),
  SIX_GRID("6 Grid (2×3)", 6),
  NINE_GRID("9 Grid (3×3)", 9),
  FREEFORM("Freeform", 4),
}

enum class CollageExportFormat(val label: String, val extension: String, val mimeType: String) {
  PDF("PDF", "pdf", "application/pdf"),
  PNG("PNG", "png", "image/png"),
  JPG("JPG", "jpg", "image/jpeg"),
}

data class CollageCellTransform(
  val panX: Float = 0f,
  val panY: Float = 0f,
  val zoom: Float = 1f,
)

data class CollageTextSticker(
  val text: String,
  val normX: Float = 0.5f,
  val normY: Float = 0.9f,
  val colorRgb: Int = 0xFFFFFF,
  val bgRgb: Int = 0x111827,
  val fontSizeSp: Float = 42f,
)

data class CollageConfig(
  val template: CollageTemplate = CollageTemplate.FOUR_GRID,
  val widthPx: Int = 1600,
  val heightPx: Int = 2000,
  val spacingPx: Float = 24f,
  val cornerRadiusPx: Float = 28f,
  val borderWidthPx: Float = 0f,
  val borderColorRgb: Int = 0xFFFFFF,
  val backgroundRgb: Int = 0xF8FAFC,
  val cellTransforms: Map<Int, CollageCellTransform> = emptyMap(),
  val stickers: List<CollageTextSticker> = emptyList(),
  val format: CollageExportFormat = CollageExportFormat.PDF,
)

@Singleton
class PhotoCollageUseCase @Inject constructor() {

  fun computeNormalizedSlots(template: CollageTemplate): List<RectF> =
    when (template) {
      CollageTemplate.TWO_SIDE_BY_SIDE -> listOf(RectF(0f, 0f, 0.5f, 1f), RectF(0.5f, 0f, 1f, 1f))
      CollageTemplate.TWO_STACKED -> listOf(RectF(0f, 0f, 1f, 0.5f), RectF(0f, 0.5f, 1f, 1f))
      CollageTemplate.THREE_FEATURED ->
        listOf(RectF(0f, 0f, 1f, 0.55f), RectF(0f, 0.55f, 0.5f, 1f), RectF(0.5f, 0.55f, 1f, 1f))
      CollageTemplate.FOUR_GRID ->
        listOf(
          RectF(0f, 0f, 0.5f, 0.5f),
          RectF(0.5f, 0f, 1f, 0.5f),
          RectF(0f, 0.5f, 0.5f, 1f),
          RectF(0.5f, 0.5f, 1f, 1f),
        )
      CollageTemplate.SIX_GRID -> buildGrid(2, 3)
      CollageTemplate.NINE_GRID -> buildGrid(3, 3)
      CollageTemplate.FREEFORM ->
        listOf(
          RectF(0.04f, 0.04f, 0.56f, 0.48f),
          RectF(0.46f, 0.14f, 0.96f, 0.56f),
          RectF(0.06f, 0.50f, 0.54f, 0.94f),
          RectF(0.48f, 0.54f, 0.95f, 0.96f),
        )
    }

  private fun buildGrid(cols: Int, rows: Int): List<RectF> {
    val out = mutableListOf<RectF>()
    val cw = 1f / cols
    val ch = 1f / rows
    for (r in 0 until rows) {
      for (c in 0 until cols) {
        out.add(RectF(c * cw, r * ch, (c + 1) * cw, (r + 1) * ch))
      }
    }
    return out
  }

  suspend fun renderAndExport(
    photos: List<Bitmap>,
    backgroundPhoto: Bitmap? = null,
    config: CollageConfig,
    outputFile: File,
  ): File =
    withContext(Dispatchers.IO) {
      val w = config.widthPx.coerceIn(600, 3200)
      val h = config.heightPx.coerceIn(600, 3200)
      val canvasBmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
      try {
        val canvas = Canvas(canvasBmp)
        canvas.drawColor((0xFF shl 24) or (config.backgroundRgb and 0xFFFFFF))
        if (backgroundPhoto != null && !backgroundPhoto.isRecycled) {
          drawCenterCrop(canvas, backgroundPhoto, RectF(0f, 0f, w.toFloat(), h.toFloat()), CollageCellTransform())
        }

        val slots = computeNormalizedSlots(config.template)
        val halfGap = config.spacingPx / 2f
        val borderPaint =
          Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = config.borderWidthPx
            color = (0xFF shl 24) or (config.borderColorRgb and 0xFFFFFF)
          }

        slots.forEachIndexed { idx, normSlot ->
          val photo = photos.getOrNull(idx) ?: return@forEachIndexed
          if (photo.isRecycled) return@forEachIndexed
          val cell =
            RectF(
              normSlot.left * w + halfGap,
              normSlot.top * h + halfGap,
              normSlot.right * w - halfGap,
              normSlot.bottom * h - halfGap,
            )
          val clipPath = Path().apply {
            addRoundRect(cell, config.cornerRadiusPx, config.cornerRadiusPx, Path.Direction.CW)
          }
          canvas.save()
          canvas.clipPath(clipPath)
          drawCenterCrop(canvas, photo, cell, config.cellTransforms[idx] ?: CollageCellTransform())
          canvas.restore()
          if (config.borderWidthPx > 0.5f) {
            canvas.drawRoundRect(cell, config.cornerRadiusPx, config.cornerRadiusPx, borderPaint)
          }
        }

        // Draw text stickers
        for (sticker in config.stickers) {
          if (sticker.text.isBlank()) continue
          val textPaint =
            Paint(Paint.ANTI_ALIAS_FLAG).apply {
              color = (0xFF shl 24) or (sticker.colorRgb and 0xFFFFFF)
              textSize = sticker.fontSizeSp
              isFakeBoldText = true
              textAlign = Paint.Align.CENTER
            }
          val cx = sticker.normX.coerceIn(0.08f, 0.92f) * w
          val cy = sticker.normY.coerceIn(0.08f, 0.92f) * h
          val tw = textPaint.measureText(sticker.text)
          val pill = RectF(cx - tw / 2f - 24f, cy - sticker.fontSizeSp, cx + tw / 2f + 24f, cy + 16f)
          val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            color = (0xCC shl 24) or (sticker.bgRgb and 0xFFFFFF)
          }
          canvas.drawRoundRect(pill, 18f, 18f, bgPaint)
          canvas.drawText(sticker.text, cx, cy, textPaint)
        }

        outputFile.parentFile?.mkdirs()
        when (config.format) {
          CollageExportFormat.PNG -> FileOutputStream(outputFile).use { canvasBmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
          CollageExportFormat.JPG -> FileOutputStream(outputFile).use { canvasBmp.compress(Bitmap.CompressFormat.JPEG, 92, it) }
          CollageExportFormat.PDF -> {
            val baos = ByteArrayOutputStream()
            canvasBmp.compress(Bitmap.CompressFormat.JPEG, 92, baos)
            PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
              val rect = PDRectangle(595.28f, (595.28f * h / w.toFloat()))
              val page = PDPage(rect)
              doc.addPage(page)
              val pdImg = PDImageXObject.createFromByteArray(doc, baos.toByteArray(), "collage")
              PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { cs ->
                cs.drawImage(pdImg, 0f, 0f, rect.width, rect.height)
              }
              doc.save(outputFile)
            }
          }
        }
      } finally {
        if (!canvasBmp.isRecycled) canvasBmp.recycle()
      }
      outputFile
    }

  private fun drawCenterCrop(canvas: Canvas, bmp: Bitmap, dst: RectF, transform: CollageCellTransform) {
    val baseScale = max(dst.width() / bmp.width.toFloat(), dst.height() / bmp.height.toFloat())
    val scale = baseScale * transform.zoom.coerceIn(0.8f, 3.5f)
    val drawW = bmp.width * scale
    val drawH = bmp.height * scale
    val left = dst.centerX() - drawW / 2f + transform.panX * dst.width()
    val top = dst.centerY() - drawH / 2f + transform.panY * dst.height()
    canvas.drawBitmap(bmp, null, RectF(left, top, left + drawW, top + drawH), Paint(Paint.FILTER_BITMAP_FLAG or Paint.ANTI_ALIAS_FLAG))
  }
}

// ==================== CREATE CARD ====================

enum class CardPreset(val label: String, val widthMm: Float, val heightMm: Float) {
  BUSINESS("Business Card (85×55mm)", 85f, 55f),
  GREETING("Greeting Card (148×105mm)", 148f, 105f),
  ID_CARD("ID Card (85.6×54mm)", 85.6f, 54f),
}

data class CardSideDesign(
  val title: String = "",
  val subtitle: String = "",
  val bodyLine1: String = "",
  val bodyLine2: String = "",
  val backgroundRgb: Int = 0x0F172A,
  val accentRgb: Int = 0x38BDF8,
  val textRgb: Int = 0xF8FAFC,
  val logoBytes: ByteArray? = null,
)

data class CardExportRequest(
  val preset: CardPreset = CardPreset.BUSINESS,
  val front: CardSideDesign,
  val back: CardSideDesign? = null,
  val includeBleedAndCropMarks: Boolean = true,
)

@Singleton
class CreateCardUseCase @Inject constructor() {

  companion object {
    private const val MM_TO_PT = 72f / 25.4f
    private const val BLEED_MM = 3f
    private const val CROP_MARGIN_MM = 8f
  }

  suspend fun exportPdf(request: CardExportRequest, outputFile: File): File =
    withContext(Dispatchers.IO) {
      val trimW = request.preset.widthMm * MM_TO_PT
      val trimH = request.preset.heightMm * MM_TO_PT
      val margin = if (request.includeBleedAndCropMarks) CROP_MARGIN_MM * MM_TO_PT else 0f
      val bleed = if (request.includeBleedAndCropMarks) BLEED_MM * MM_TO_PT else 0f

      PDDocument(MemoryUsageSetting.setupTempFileOnly()).use { doc ->
        val sides = listOfNotNull(request.front, request.back)
        for (side in sides) {
          val pageRect = PDRectangle(trimW + margin * 2, trimH + margin * 2)
          val page = PDPage(pageRect)
          doc.addPage(page)
          PDPageContentStream(doc, page, PDPageContentStream.AppendMode.OVERWRITE, true).use { cs ->
            // Card fill (including bleed when enabled)
            val fillX = margin - bleed
            val fillY = margin - bleed
            val fillW = trimW + bleed * 2
            val fillH = trimH + bleed * 2
            setFillRgb(cs, side.backgroundRgb)
            cs.addRect(fillX, fillY, fillW, fillH)
            cs.fill()

            // Accent stripe along top
            setFillRgb(cs, side.accentRgb)
            cs.addRect(fillX, margin + trimH - 10f, fillW, 10f + bleed)
            cs.fill()

            // Optional logo on right
            if (side.logoBytes != null && side.logoBytes.isNotEmpty()) {
              runCatching {
                val img = PDImageXObject.createFromByteArray(doc, side.logoBytes, "card_logo")
                val maxBox = min(trimW * 0.24f, trimH * 0.42f)
                val s = min(maxBox / img.width.toFloat(), maxBox / img.height.toFloat())
                val dw = img.width * s
                val dh = img.height * s
                cs.drawImage(img, margin + trimW - dw - 14f, margin + trimH - dh - 24f, dw, dh)
              }
            }

            // Text layers
            val textX = margin + 16f
            var y = margin + trimH - 34f
            setFillRgb(cs, side.textRgb)
            if (side.title.isNotBlank()) {
              drawAsciiSafe(cs, PDType1Font.HELVETICA_BOLD, 15f, textX, y, side.title)
              y -= 17f
            }
            if (side.subtitle.isNotBlank()) {
              setFillRgb(cs, side.accentRgb)
              drawAsciiSafe(cs, PDType1Font.HELVETICA_OBLIQUE, 10f, textX, y, side.subtitle)
              y -= 18f
            }
            setFillRgb(cs, side.textRgb)
            if (side.bodyLine1.isNotBlank()) {
              drawAsciiSafe(cs, PDType1Font.HELVETICA, 9f, textX, y, side.bodyLine1)
              y -= 13f
            }
            if (side.bodyLine2.isNotBlank()) {
              drawAsciiSafe(cs, PDType1Font.HELVETICA, 9f, textX, y, side.bodyLine2)
            }

            // Print crop marks
            if (request.includeBleedAndCropMarks) {
              cs.setStrokingColor(0.15f, 0.15f, 0.15f)
              cs.setLineWidth(0.45f)
              val mark = 10f
              val gap = 3f
              // Bottom-left
              cs.moveTo(margin - gap - mark, margin); cs.lineTo(margin - gap, margin)
              cs.moveTo(margin, margin - gap - mark); cs.lineTo(margin, margin - gap)
              // Bottom-right
              cs.moveTo(margin + trimW + gap, margin); cs.lineTo(margin + trimW + gap + mark, margin)
              cs.moveTo(margin + trimW, margin - gap - mark); cs.lineTo(margin + trimW, margin - gap)
              // Top-left
              cs.moveTo(margin - gap - mark, margin + trimH); cs.lineTo(margin - gap, margin + trimH)
              cs.moveTo(margin, margin + trimH + gap); cs.lineTo(margin, margin + trimH + gap + mark)
              // Top-right
              cs.moveTo(margin + trimW + gap, margin + trimH); cs.lineTo(margin + trimW + gap + mark, margin + trimH)
              cs.moveTo(margin + trimW, margin + trimH + gap); cs.lineTo(margin + trimW, margin + trimH + gap + mark)
              cs.stroke()
            }
          }
        }
        outputFile.parentFile?.mkdirs()
        doc.save(outputFile)
      }
      outputFile
    }

  suspend fun exportFrontPng(request: CardExportRequest, outputFile: File, dpi: Int = 300): File =
    withContext(Dispatchers.IO) {
      val wPx = ((request.preset.widthMm / 25.4f) * dpi).roundToInt().coerceIn(300, 2400)
      val hPx = ((request.preset.heightMm / 25.4f) * dpi).roundToInt().coerceIn(200, 2400)
      val bmp = Bitmap.createBitmap(wPx, hPx, Bitmap.Config.ARGB_8888)
      try {
        val canvas = Canvas(bmp)
        val side = request.front
        canvas.drawColor((0xFF shl 24) or (side.backgroundRgb and 0xFFFFFF))
        val accentPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = (0xFF shl 24) or (side.accentRgb and 0xFFFFFF) }
        canvas.drawRect(0f, 0f, wPx.toFloat(), hPx * 0.14f, accentPaint)

        val titlePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = (0xFF shl 24) or (side.textRgb and 0xFFFFFF)
          textSize = hPx * 0.14f
          isFakeBoldText = true
        }
        val subPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = (0xFF shl 24) or (side.accentRgb and 0xFFFFFF)
          textSize = hPx * 0.085f
        }
        val bodyPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
          color = (0xFF shl 24) or (side.textRgb and 0xFFFFFF)
          textSize = hPx * 0.075f
        }
        val padX = wPx * 0.08f
        canvas.drawText(side.title, padX, hPx * 0.42f, titlePaint)
        canvas.drawText(side.subtitle, padX, hPx * 0.56f, subPaint)
        canvas.drawText(side.bodyLine1, padX, hPx * 0.74f, bodyPaint)
        canvas.drawText(side.bodyLine2, padX, hPx * 0.86f, bodyPaint)

        outputFile.parentFile?.mkdirs()
        FileOutputStream(outputFile).use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) }
      } finally {
        if (!bmp.isRecycled) bmp.recycle()
      }
      outputFile
    }

  private fun setFillRgb(cs: PDPageContentStream, rgb: Int) {
    cs.setNonStrokingColor(((rgb shr 16) and 0xFF) / 255f, ((rgb shr 8) and 0xFF) / 255f, (rgb and 0xFF) / 255f)
  }

  private fun drawAsciiSafe(cs: PDPageContentStream, font: PDType1Font, size: Float, x: Float, y: Float, raw: String) {
    val safe = raw.filter { it.code in 0x20..0x7E }
    if (safe.isEmpty()) return
    cs.beginText()
    cs.setFont(font, size)
    cs.newLineAtOffset(x, y)
    runCatching { cs.showText(safe) }
    cs.endText()
  }
}
