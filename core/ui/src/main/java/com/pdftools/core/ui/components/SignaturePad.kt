package com.pdftools.core.ui.components

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas as AndroidCanvas
import android.graphics.Color as AndroidColor
import android.graphics.Paint as AndroidPaint
import android.graphics.Path as AndroidPath
import android.graphics.Typeface
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfPaperWhite
import java.io.ByteArrayOutputStream
import java.io.File

private data class DrawnStroke(
  val points: List<Offset>,
  val color: Color,
  val widthPx: Float,
)

enum class TypedSignatureFont(val label: String, val typeface: Typeface) {
  SCRIPT("Script Italic", Typeface.create(Typeface.SERIF, Typeface.BOLD_ITALIC)),
  SERIF("Classic Serif", Typeface.create(Typeface.SERIF, Typeface.ITALIC)),
  SANS("Modern Sans", Typeface.create(Typeface.SANS_SERIF, Typeface.BOLD)),
  MONO("Typewriter", Typeface.create(Typeface.MONOSPACE, Typeface.ITALIC)),
}

private enum class SignatureMode(val label: String) {
  DRAW("Draw"),
  TYPE("Type"),
  IMAGE("Image"),
}

/**
 * Reusable SignaturePad upgraded with macOS glass panels, SegmentedControl,
 * snap-fling Saved Signatures shelf, SliderRow with haptics, and strict design tokens.
 */
@Composable
fun SignaturePad(
  savedSignatures: List<File>,
  onSignatureReady: (pngBytes: ByteArray) -> Unit,
  onSaveForReuse: (pngBytes: ByteArray) -> Unit,
  onDeleteSaved: (File) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var selectedMode by remember { mutableStateOf(SignatureMode.DRAW) }

  // Draw state
  val strokes = remember { mutableStateListOf<DrawnStroke>() }
  var activePoints by remember { mutableStateOf<List<Offset>>(emptyList()) }
  var penColor by remember { mutableStateOf(Color(0xFF0B1F4B)) }
  var penWidth by remember { mutableFloatStateOf(7f) }
  var canvasSize by remember { mutableStateOf(IntSize(600, 240)) }

  // Type state
  var typedName by remember { mutableStateOf("") }
  var selectedFont by remember { mutableStateOf(TypedSignatureFont.SCRIPT) }

  // Import state
  var importedBytes by remember { mutableStateOf<ByteArray?>(null) }

  val photoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      if (uri != null) {
        val bytes =
          runCatching {
            context.contentResolver.openInputStream(uri)?.use { input ->
              val bmp = BitmapFactory.decodeStream(input) ?: return@use null
              val baos = ByteArrayOutputStream()
              bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
              bmp.recycle()
              baos.toByteArray()
            }
          }.getOrNull()
        if (bytes != null) {
          importedBytes = bytes
          onSignatureReady(bytes)
        }
      }
    }

  fun currentPngBytes(): ByteArray? =
    when (selectedMode) {
      SignatureMode.DRAW -> renderDrawnStrokesToPng(strokes, canvasSize.width, canvasSize.height)
      SignatureMode.TYPE ->
        if (typedName.isNotBlank()) renderTypedSignatureToPng(typedName, selectedFont, penColor.toArgb()) else null
      SignatureMode.IMAGE -> importedBytes
    }

  GlassCard(
    elevation = GlassElevation.FLAT,
    contentPadding = PaddingValues(AppSpacing.lg),
    modifier = modifier.fillMaxWidth().testTag("signature_pad"),
  ) {
    if (savedSignatures.isNotEmpty()) {
      SectionHeader(title = "Saved signatures", count = savedSignatures.size)
      val savedState = rememberLazyListState()
      val savedSnap = rememberSnapFlingBehavior(lazyListState = savedState)
      LazyRow(
        state = savedState,
        flingBehavior = savedSnap,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        items(savedSignatures, key = { it.absolutePath }) { file ->
          val bmp = remember(file.absolutePath) {
            runCatching { BitmapFactory.decodeFile(file.absolutePath) }.getOrNull()
          }
          Surface(
            shape = AppShapes.input,
            color = PdfPaperWhite,
            border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
            modifier =
              Modifier
                .width(AppSpacing.huge * 2 + AppSpacing.xl)
                .height(AppSpacing.huge + AppSpacing.lg)
                .clip(AppShapes.input)
                .clickable {
                  runCatching { file.readBytes() }.getOrNull()?.let(onSignatureReady)
                },
          ) {
            Box(modifier = Modifier.fillMaxSize()) {
              if (bmp != null) {
                Image(
                  bitmap = bmp.asImageBitmap(),
                  contentDescription = "Saved signature",
                  contentScale = ContentScale.Fit,
                  modifier = Modifier.fillMaxSize().padding(AppSpacing.sm),
                )
              }
              IconButton(
                onClick = { onDeleteSaved(file) },
                modifier = Modifier.align(Alignment.TopEnd).size(AppSpacing.xl),
              ) {
                Icon(
                  Icons.Rounded.Close,
                  contentDescription = "Delete saved signature",
                  tint = Color.DarkGray,
                  modifier = Modifier.size(AppSpacing.iconSm),
                )
              }
            }
          }
        }
      }
    }

    SegmentedControl(
      options = SignatureMode.entries,
      selected = selectedMode,
      onSelect = { selectedMode = it },
      labelFor = { it.label },
      testTagPrefix = "signature_mode",
    )

    if (selectedMode == SignatureMode.DRAW || selectedMode == SignatureMode.TYPE) {
      val palette = listOf(Color.Black, Color(0xFF0B1F4B), Color(0xFF1A4B9C), Color(0xFF8C1D18))
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        Text("Ink color", style = MaterialTheme.typography.labelLarge)
        palette.forEach { swatch ->
          Box(
            modifier =
              Modifier
                .size(AppSpacing.xxl)
                .clip(CircleShape)
                .background(swatch)
                .border(
                  width = if (penColor == swatch) AppSpacing.stroke else AppSpacing.hairline,
                  color = if (penColor == swatch) MaterialTheme.colorScheme.primary else Color.Gray,
                  shape = CircleShape,
                )
                .clickable { penColor = swatch },
          )
        }
      }
    }

    when (selectedMode) {
      SignatureMode.DRAW -> {
        Surface(
          shape = AppShapes.card,
          color = PdfPaperWhite,
          border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outline),
          modifier =
            Modifier
              .fillMaxWidth()
              .height(AppSpacing.huge * 4)
              .onSizeChanged { canvasSize = it }
              .testTag("signature_draw_canvas"),
        ) {
          Canvas(
            modifier =
              Modifier
                .fillMaxSize()
                .pointerInput(penColor, penWidth) {
                  detectDragGestures(
                    onDragStart = { offset -> activePoints = listOf(offset) },
                    onDrag = { change, _ ->
                      change.consume()
                      activePoints = activePoints + change.position
                    },
                    onDragEnd = {
                      if (activePoints.isNotEmpty()) {
                        strokes.add(DrawnStroke(activePoints, penColor, penWidth))
                        activePoints = emptyList()
                      }
                    },
                    onDragCancel = { activePoints = emptyList() },
                  )
                },
          ) {
            fun drawBezierStroke(points: List<Offset>, color: Color, width: Float) {
              if (points.isEmpty()) return
              val path = Path().apply {
                moveTo(points.first().x, points.first().y)
                if (points.size == 1) {
                  lineTo(points.first().x + 0.5f, points.first().y + 0.5f)
                } else {
                  for (i in 1 until points.size) {
                    val prev = points[i - 1]
                    val curr = points[i]
                    val mid = Offset((prev.x + curr.x) / 2f, (prev.y + curr.y) / 2f)
                    quadraticTo(prev.x, prev.y, mid.x, mid.y)
                  }
                  lineTo(points.last().x, points.last().y)
                }
              }
              drawPath(
                path = path,
                color = color,
                style = Stroke(width = width, cap = StrokeCap.Round, join = StrokeJoin.Round),
              )
            }

            strokes.forEach { s -> drawBezierStroke(s.points, s.color, s.widthPx) }
            if (activePoints.isNotEmpty()) {
              drawBezierStroke(activePoints, penColor, penWidth)
            }
          }
        }

        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          SliderRow(
            label = "Stroke width",
            value = penWidth,
            valueRange = 3f..16f,
            onValueChange = { penWidth = it },
            valueLabel = "${penWidth.toInt()} px",
            modifier = Modifier.weight(1f),
          )
          IconButton(
            onClick = { if (strokes.isNotEmpty()) strokes.removeAt(strokes.lastIndex) },
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.size(AppSpacing.minTouchTarget),
          ) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo stroke")
          }
          IconButton(
            onClick = { strokes.clear() },
            enabled = strokes.isNotEmpty(),
            modifier = Modifier.size(AppSpacing.minTouchTarget),
          ) {
            Icon(Icons.Rounded.DeleteOutline, contentDescription = "Clear canvas")
          }
        }
      }

      SignatureMode.TYPE -> {
        OutlinedTextField(
          value = typedName,
          onValueChange = { typedName = it },
          label = { Text("Type your signature") },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth().testTag("signature_type_input"),
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          items(TypedSignatureFont.entries) { font ->
            AppChip(
              label = font.label,
              selected = selectedFont == font,
              onClick = { selectedFont = font },
            )
          }
        }
        val previewBmp =
          remember(typedName, selectedFont, penColor) {
            if (typedName.isBlank()) null
            else renderTypedSignatureToPng(typedName, selectedFont, penColor.toArgb())
              .let { BitmapFactory.decodeByteArray(it, 0, it.size) }
          }
        if (previewBmp != null) {
          Surface(
            shape = AppShapes.input,
            color = PdfPaperWhite,
            border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
            modifier = Modifier.fillMaxWidth().height(AppSpacing.huge * 2),
          ) {
            Image(
              bitmap = previewBmp.asImageBitmap(),
              contentDescription = "Typed signature preview",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize().padding(AppSpacing.sm),
            )
          }
        }
      }

      SignatureMode.IMAGE -> {
        TonalButton(
          text = "Choose signature image from gallery",
          icon = Icons.Rounded.Image,
          onClick = {
            photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
          },
          modifier = Modifier.fillMaxWidth().testTag("signature_import_button"),
        )
        val bytes = importedBytes
        if (bytes != null) {
          val bmp = remember(bytes) { BitmapFactory.decodeByteArray(bytes, 0, bytes.size) }
          if (bmp != null) {
            Surface(
              shape = AppShapes.input,
              color = PdfPaperWhite,
              modifier = Modifier.fillMaxWidth().height(AppSpacing.huge * 2 + AppSpacing.md),
            ) {
              Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Imported signature",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(AppSpacing.sm),
              )
            }
          }
        }
      }
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      TonalButton(
        text = "Save for reuse",
        icon = Icons.Rounded.BookmarkAdd,
        onClick = { currentPngBytes()?.let(onSaveForReuse) },
        modifier = Modifier.weight(1f),
      )
      PrimaryButton(
        text = "Use signature",
        onClick = { currentPngBytes()?.let(onSignatureReady) },
        modifier = Modifier.weight(1f).testTag("signature_use_button"),
      )
    }
  }
}

private fun renderDrawnStrokesToPng(
  strokes: List<DrawnStroke>,
  widthPx: Int,
  heightPx: Int,
): ByteArray? {
  if (strokes.isEmpty()) return null
  val w = widthPx.coerceIn(200, 1400)
  val h = heightPx.coerceIn(100, 600)
  val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
  val canvas = AndroidCanvas(bmp)
  canvas.drawColor(AndroidColor.TRANSPARENT)

  val paint =
    AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
      style = AndroidPaint.Style.STROKE
      strokeCap = AndroidPaint.Cap.ROUND
      strokeJoin = AndroidPaint.Join.ROUND
    }

  for (stroke in strokes) {
    if (stroke.points.isEmpty()) continue
    paint.color = stroke.color.toArgb()
    paint.strokeWidth = stroke.widthPx
    val path = AndroidPath().apply {
      moveTo(stroke.points.first().x, stroke.points.first().y)
      for (i in 1 until stroke.points.size) {
        val prev = stroke.points[i - 1]
        val curr = stroke.points[i]
        quadTo(prev.x, prev.y, (prev.x + curr.x) / 2f, (prev.y + curr.y) / 2f)
      }
      lineTo(stroke.points.last().x, stroke.points.last().y)
    }
    canvas.drawPath(path, paint)
  }

  val baos = ByteArrayOutputStream()
  bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
  bmp.recycle()
  return baos.toByteArray()
}

private fun renderTypedSignatureToPng(
  text: String,
  font: TypedSignatureFont,
  colorArgb: Int,
): ByteArray {
  val paint =
    AndroidPaint(AndroidPaint.ANTI_ALIAS_FLAG).apply {
      typeface = font.typeface
      textSize = 96f
      color = colorArgb
    }
  val textWidth = paint.measureText(text).toInt().coerceIn(200, 1400)
  val fm = paint.fontMetrics
  val height = ((fm.descent - fm.ascent) + 40f).toInt().coerceIn(100, 320)
  val bmp = Bitmap.createBitmap(textWidth + 60, height, Bitmap.Config.ARGB_8888)
  val canvas = AndroidCanvas(bmp)
  canvas.drawColor(AndroidColor.TRANSPARENT)
  canvas.drawText(text, 30f, 20f - fm.ascent, paint)
  val baos = ByteArrayOutputStream()
  bmp.compress(Bitmap.CompressFormat.PNG, 100, baos)
  bmp.recycle()
  return baos.toByteArray()
}
