package com.pdftools.core.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.OpenWith
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import com.pdftools.core.pdf.NormalizedPoint
import com.pdftools.core.pdf.NormalizedRect
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfPaperWhite
import java.io.File
import kotlin.math.roundToInt

/**
 * Generic undo/redo stack for [PdfCanvasEditor] state snapshots.
 */
@Immutable
data class CanvasHistoryStack<T>(
  val past: List<T> = emptyList(),
  val current: T,
  val future: List<T> = emptyList(),
) {
  val canUndo: Boolean get() = past.isNotEmpty()
  val canRedo: Boolean get() = future.isNotEmpty()

  fun push(next: T, maxDepth: Int = 40): CanvasHistoryStack<T> =
    CanvasHistoryStack(
      past = (past + current).takeLast(maxDepth),
      current = next,
      future = emptyList(),
    )

  fun undo(): CanvasHistoryStack<T> {
    val prev = past.lastOrNull() ?: return this
    return CanvasHistoryStack(
      past = past.dropLast(1),
      current = prev,
      future = listOf(current) + future,
    )
  }

  fun redo(): CanvasHistoryStack<T> {
    val next = future.firstOrNull() ?: return this
    return CanvasHistoryStack(
      past = past + current,
      current = next,
      future = future.drop(1),
    )
  }
}

enum class CanvasObjectKind {
  TEXT,
  IMAGE,
  RECTANGLE,
  ELLIPSE,
  LINE,
  ARROW,
  HIGHLIGHT,
  WHITEOUT,
  INK,
  STICKY_NOTE,
  STAMP,
  FORM_FIELD,
  CROP_BOX,
}

/**
 * Shared visual overlay model rendered on top of a PDF page inside [PdfCanvasEditor].
 * All coordinates are normalized [0..1] in visual screen space (top-left origin) and map cleanly
 * to PDF points via [com.pdftools.core.pdf.PdfCoordinateMapper].
 */
@Immutable
data class CanvasOverlayItem(
  val id: String,
  val pageIndex: Int,
  val kind: CanvasObjectKind,
  val rect: NormalizedRect,
  val label: String = "",
  val colorArgb: Int = 0xFF1565D8.toInt(),
  val fillAlpha: Float = 0.22f,
  val rotationDegrees: Float = 0f,
  val strokePoints: List<NormalizedPoint> = emptyList(),
  val draggable: Boolean = true,
  val resizable: Boolean = true,
  val rotatable: Boolean = true,
)

/**
 * Reusable interactive PDF page canvas editor shared across Edit PDF, Annotate PDF,
 * Fill Out PDF, Make PDF Fillable, and Crop PDF.
 *
 * Provides:
 * - High-DPI page rendering via [PdfRepository] with shimmer skeleton loading
 * - Zoom controls (1.0x–3.5x), per-page navigation, and undo/redo history controls
 * - Interactive overlay layer with tap-to-select, drag-to-move, bottom-right resize handle,
 *   rotation handle, and optional freehand ink drawing capture
 * - Bidirectional normalized screen <-> PDF coordinate mapping
 */
@Composable
fun PdfCanvasEditor(
  renderFile: File,
  pageCount: Int,
  currentPage: Int,
  onPageChange: (Int) -> Unit,
  pdfRepository: PdfRepository,
  overlays: List<CanvasOverlayItem>,
  selectedOverlayId: String?,
  onSelectOverlay: (String?) -> Unit,
  onUpdateOverlay: (CanvasOverlayItem) -> Unit,
  onDeleteOverlay: ((String) -> Unit)? = null,
  onTapPage: ((NormalizedPoint) -> Unit)? = null,
  isFreehandDrawMode: Boolean = false,
  freehandColor: Color = Color(0xFF1565D8),
  onFreehandStrokeFinished: ((List<NormalizedPoint>) -> Unit)? = null,
  canUndo: Boolean = false,
  canRedo: Boolean = false,
  onUndo: () -> Unit = {},
  onRedo: () -> Unit = {},
  toolbarContent: (@Composable RowScope.() -> Unit)? = null,
  modifier: Modifier = Modifier,
) {
  var zoom by remember { mutableFloatStateOf(1f) }
  var renderedBitmap by remember(renderFile.absolutePath, currentPage) { mutableStateOf<Bitmap?>(null) }
  var isLoadingPage by remember(renderFile.absolutePath, currentPage) { mutableStateOf(true) }
  var activeStroke by remember(currentPage) { mutableStateOf<List<NormalizedPoint>>(emptyList()) }

  LaunchedEffect(renderFile.absolutePath, currentPage) {
    isLoadingPage = true
    renderedBitmap = pdfRepository.renderPageThumbnail(renderFile, currentPage, targetWidthPx = 1100)
    isLoadingPage = false
  }

  val pageOverlays = remember(overlays, currentPage) { overlays.filter { it.pageIndex == currentPage } }
  val selectedItem = remember(pageOverlays, selectedOverlayId) { pageOverlays.firstOrNull { it.id == selectedOverlayId } }
  val pageAspect =
    remember(renderedBitmap) {
      val bmp = renderedBitmap
      if (bmp != null && bmp.height > 0) (bmp.width.toFloat() / bmp.height.toFloat()).coerceIn(0.45f, 2.2f)
      else 0.707f
    }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
  ) {
    // Top editor bar: Page navigation + Zoom + Undo/Redo
    Surface(
      shape = AppShapes.input,
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth().testTag("pdf_canvas_editor_topbar"),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = { if (currentPage > 0) onPageChange(currentPage - 1) },
            enabled = currentPage > 0,
            modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_prev_page"),
          ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowLeft, contentDescription = "Previous page")
          }
          RollingNumber(
            text = "${currentPage + 1} / ${pageCount.coerceAtLeast(1)}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
          )
          IconButton(
            onClick = { if (currentPage < pageCount - 1) onPageChange(currentPage + 1) },
            enabled = currentPage < pageCount - 1,
            modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_next_page"),
          ) {
            Icon(Icons.AutoMirrored.Rounded.KeyboardArrowRight, contentDescription = "Next page")
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          IconButton(
            onClick = { zoom = (zoom - 0.25f).coerceAtLeast(1f) },
            enabled = zoom > 1f,
            modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_zoom_out"),
          ) {
            Icon(Icons.Rounded.ZoomOut, contentDescription = "Zoom out")
          }
          Text(
            text = "${(zoom * 100).roundToInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          IconButton(
            onClick = { zoom = (zoom + 0.25f).coerceAtMost(3.5f) },
            enabled = zoom < 3.5f,
            modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_zoom_in"),
          ) {
            Icon(Icons.Rounded.ZoomIn, contentDescription = "Zoom in")
          }
          IconButton(
            onClick = onUndo,
            enabled = canUndo,
            modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_undo"),
          ) {
            Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
          }
          IconButton(
            onClick = onRedo,
            enabled = canRedo,
            modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_redo"),
          ) {
            Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
          }
        }
      }
    }

    // Selected object quick context pill
    if (selectedItem != null) {
      Surface(
        shape = AppShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
        shadowElevation = GlassElevation.RAISED.shadowDp,
        modifier = Modifier.fillMaxWidth().testTag("canvas_selection_bar"),
      ) {
        Row(
          modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            text = selectedItem.label.ifBlank { selectedItem.kind.name.replace('_', ' ') },
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
          )
          Row(verticalAlignment = Alignment.CenterVertically) {
            if (selectedItem.rotatable) {
              IconButton(
                onClick = {
                  onUpdateOverlay(selectedItem.copy(rotationDegrees = (selectedItem.rotationDegrees + 15f) % 360f))
                },
                modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_rotate_selected"),
              ) {
                Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate selected")
              }
            }
            if (onDeleteOverlay != null) {
              IconButton(
                onClick = { onDeleteOverlay(selectedItem.id) },
                modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("canvas_delete_selected"),
              ) {
                Icon(
                  Icons.Rounded.DeleteOutline,
                  contentDescription = "Delete selected",
                  tint = MaterialTheme.colorScheme.error,
                )
              }
            }
          }
        }
      }
    }

    // Interactive page canvas viewport
    Surface(
      shape = AppShapes.card,
      color = MaterialTheme.colorScheme.surfaceContainerLowest,
      border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
      modifier = Modifier.fillMaxWidth().testTag("pdf_canvas_viewport"),
    ) {
      Box(
        modifier =
          Modifier
            .fillMaxWidth()
            .padding(AppSpacing.sm),
        contentAlignment = Alignment.Center,
      ) {
        BoxWithConstraints(
          modifier =
            Modifier
              .widthIn(max = AppSpacing.tabletBreakpoint)
              .fillMaxWidth()
              .aspectRatio(pageAspect)
              .graphicsLayer {
                scaleX = zoom
                scaleY = zoom
              }
              .clip(AppShapes.input)
              .background(PdfPaperWhite),
        ) {
          val density = LocalDensity.current
          val widthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
          val heightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)

          if (isLoadingPage || renderedBitmap == null) {
            SkeletonBox(modifier = Modifier.fillMaxSize())
          } else {
            Image(
              bitmap = renderedBitmap!!.asImageBitmap(),
              contentDescription = "PDF page ${currentPage + 1}",
              contentScale = ContentScale.FillBounds,
              modifier = Modifier.fillMaxSize(),
            )
          }

          // Background tap / freehand draw layer
          Box(
            modifier =
              Modifier
                .fillMaxSize()
                .pointerInput(currentPage, isFreehandDrawMode, widthPx, heightPx) {
                  if (isFreehandDrawMode) {
                    detectDragGestures(
                      onDragStart = { start ->
                        activeStroke =
                          listOf(
                            NormalizedPoint(
                              (start.x / widthPx).coerceIn(0f, 1f),
                              (start.y / heightPx).coerceIn(0f, 1f),
                            )
                          )
                      },
                      onDrag = { change, _ ->
                        change.consume()
                        val pt =
                          NormalizedPoint(
                            (change.position.x / widthPx).coerceIn(0f, 1f),
                            (change.position.y / heightPx).coerceIn(0f, 1f),
                          )
                        activeStroke = activeStroke + pt
                      },
                      onDragEnd = {
                        if (activeStroke.size >= 2) {
                          onFreehandStrokeFinished?.invoke(activeStroke)
                        }
                        activeStroke = emptyList()
                      },
                      onDragCancel = { activeStroke = emptyList() },
                    )
                  } else {
                    detectTapGestures { offset ->
                      val pt =
                        NormalizedPoint(
                          (offset.x / widthPx).coerceIn(0f, 1f),
                          (offset.y / heightPx).coerceIn(0f, 1f),
                        )
                      onSelectOverlay(null)
                      onTapPage?.invoke(pt)
                    }
                  }
                },
          )

          // Vector overlay canvas (ink strokes, lines, arrows, shapes, crop dimming)
          Canvas(modifier = Modifier.fillMaxSize()) {
            pageOverlays.forEach { item ->
              val c = Color(item.colorArgb)
              val left = item.rect.left * size.width
              val top = item.rect.top * size.height
              val w = item.rect.width * size.width
              val h = item.rect.height * size.height
              when (item.kind) {
                CanvasObjectKind.INK -> {
                  if (item.strokePoints.size >= 2) {
                    val path = Path().apply {
                      item.strokePoints.forEachIndexed { idx, p ->
                        val px = p.x * size.width
                        val py = p.y * size.height
                        if (idx == 0) moveTo(px, py) else lineTo(px, py)
                      }
                    }
                    drawPath(
                      path = path,
                      color = c,
                      style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
                    )
                  }
                }
                CanvasObjectKind.LINE, CanvasObjectKind.ARROW -> {
                  val start = Offset(left, top)
                  val end = Offset(left + w, top + h)
                  drawLine(color = c, start = start, end = end, strokeWidth = 5f, cap = StrokeCap.Round)
                  if (item.kind == CanvasObjectKind.ARROW) {
                    val dx = end.x - start.x
                    val dy = end.y - start.y
                    val len = kotlin.math.hypot(dx.toDouble(), dy.toDouble()).toFloat().coerceAtLeast(1f)
                    val ux = dx / len
                    val uy = dy / len
                    val headLen = 22f
                    val pA = Offset(end.x - ux * headLen - uy * (headLen * 0.5f), end.y - uy * headLen + ux * (headLen * 0.5f))
                    val pB = Offset(end.x - ux * headLen + uy * (headLen * 0.5f), end.y - uy * headLen - ux * (headLen * 0.5f))
                    drawLine(color = c, start = end, end = pA, strokeWidth = 5f, cap = StrokeCap.Round)
                    drawLine(color = c, start = end, end = pB, strokeWidth = 5f, cap = StrokeCap.Round)
                  }
                }
                CanvasObjectKind.ELLIPSE -> {
                  drawOval(
                    color = c.copy(alpha = item.fillAlpha),
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                  )
                  drawOval(
                    color = c,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    style = Stroke(width = 4f),
                  )
                }
                CanvasObjectKind.CROP_BOX -> {
                  val dim = Color.Black.copy(alpha = 0.45f)
                  drawRect(dim, Offset.Zero, Size(size.width, top))
                  drawRect(dim, Offset(0f, top + h), Size(size.width, (size.height - top - h).coerceAtLeast(0f)))
                  drawRect(dim, Offset(0f, top), Size(left, h))
                  drawRect(dim, Offset(left + w, top), Size((size.width - left - w).coerceAtLeast(0f), h))
                  drawRect(
                    color = c,
                    topLeft = Offset(left, top),
                    size = Size(w, h),
                    style = Stroke(width = 4f),
                  )
                }
                else -> {
                  // Interactive box layer handles text, rect, highlight, whiteout, sticky note, form field
                }
              }
            }

            if (activeStroke.size >= 2) {
              val path = Path().apply {
                activeStroke.forEachIndexed { idx, p ->
                  val px = p.x * size.width
                  val py = p.y * size.height
                  if (idx == 0) moveTo(px, py) else lineTo(px, py)
                }
              }
              drawPath(
                path = path,
                color = freehandColor,
                style = Stroke(width = 6f, cap = StrokeCap.Round, join = StrokeJoin.Round),
              )
            }
          }

          // Draggable / resizable object boxes
          pageOverlays.filter { it.kind != CanvasObjectKind.INK }.forEach { item ->
            val isSelected = item.id == selectedOverlayId
            val leftPx = (item.rect.left * widthPx).roundToInt()
            val topPx = (item.rect.top * heightPx).roundToInt()
            val boxW = with(density) { (item.rect.width * widthPx).coerceAtLeast(36f).toDp() }
            val boxH = with(density) { (item.rect.height * heightPx).coerceAtLeast(28f).toDp() }
            val accentColor = Color(item.colorArgb)
            val fillColor =
              when (item.kind) {
                CanvasObjectKind.WHITEOUT -> PdfPaperWhite
                CanvasObjectKind.HIGHLIGHT -> accentColor.copy(alpha = 0.35f)
                CanvasObjectKind.CROP_BOX -> Color.Transparent
                CanvasObjectKind.LINE, CanvasObjectKind.ARROW, CanvasObjectKind.ELLIPSE -> Color.Transparent
                else -> accentColor.copy(alpha = item.fillAlpha)
              }

            Box(
              modifier =
                Modifier
                  .offset { IntOffset(leftPx, topPx) }
                  .size(width = boxW, height = boxH)
                  .graphicsLayer { rotationZ = item.rotationDegrees }
                  .background(fillColor, AppShapes.badge)
                  .border(
                    width = if (isSelected) AppSpacing.stroke else AppSpacing.hairline,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else accentColor.copy(alpha = 0.85f),
                    shape = AppShapes.badge,
                  )
                  .pointerInput(item.id, item.rect, widthPx, heightPx, isFreehandDrawMode) {
                    if (!isFreehandDrawMode) {
                      detectTapGestures { onSelectOverlay(item.id) }
                    }
                  }
                  .pointerInput(item.id, item.rect, item.draggable, widthPx, heightPx, isFreehandDrawMode) {
                    if (!isFreehandDrawMode && item.draggable) {
                      detectDragGestures(
                        onDragStart = { onSelectOverlay(item.id) },
                        onDrag = { change, dragAmount ->
                          change.consume()
                          val dx = dragAmount.x / widthPx
                          val dy = dragAmount.y / heightPx
                          val wNorm = item.rect.width
                          val hNorm = item.rect.height
                          val newLeft = (item.rect.left + dx).coerceIn(0f, (1f - wNorm).coerceAtLeast(0f))
                          val newTop = (item.rect.top + dy).coerceIn(0f, (1f - hNorm).coerceAtLeast(0f))
                          onUpdateOverlay(
                            item.copy(
                              rect = NormalizedRect(newLeft, newTop, newLeft + wNorm, newTop + hNorm)
                            )
                          )
                        },
                      )
                    }
                  },
            ) {
              if (item.label.isNotBlank() && item.kind != CanvasObjectKind.CROP_BOX && item.kind != CanvasObjectKind.WHITEOUT) {
                Text(
                  text = item.label,
                  style = MaterialTheme.typography.labelSmall,
                  color = if (item.kind == CanvasObjectKind.STAMP) accentColor else Color(0xFF111827),
                  maxLines = 2,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.align(Alignment.Center).padding(AppSpacing.xs),
                )
              }

              // Bottom-right resize handle when selected
              if (isSelected && item.resizable && !isFreehandDrawMode) {
                Box(
                  contentAlignment = Alignment.Center,
                  modifier =
                    Modifier
                      .align(Alignment.BottomEnd)
                      .size(AppSpacing.xl)
                      .clip(AppShapes.pill)
                      .background(MaterialTheme.colorScheme.primary)
                      .pointerInput(item.id, item.rect, widthPx, heightPx) {
                        detectDragGestures { change, dragAmount ->
                          change.consume()
                          val dx = dragAmount.x / widthPx
                          val dy = dragAmount.y / heightPx
                          val newRight = (item.rect.right + dx).coerceIn((item.rect.left + 0.05f).coerceAtMost(1f), 1f)
                          val newBottom = (item.rect.bottom + dy).coerceIn((item.rect.top + 0.03f).coerceAtMost(1f), 1f)
                          onUpdateOverlay(
                            item.copy(
                              rect = item.rect.copy(right = newRight, bottom = newBottom)
                            )
                          )
                        }
                      },
                ) {
                  Icon(
                    imageVector = Icons.Rounded.OpenWith,
                    contentDescription = "Resize handle",
                    tint = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.size(AppSpacing.iconXs),
                  )
                }
              }
            }
          }
        }
      }
    }

    // Optional tool-specific floating bottom palette strip
    if (toolbarContent != null) {
      Surface(
        shape = AppShapes.input,
        color = MaterialTheme.colorScheme.surfaceContainer,
        border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
        modifier = Modifier.fillMaxWidth().testTag("pdf_canvas_bottom_toolbar"),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          content = toolbarContent,
        )
      }
    }
  }
}
