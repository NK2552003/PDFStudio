package com.pdftools.feature.security

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Shield
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import com.pdftools.core.pdf.usecase.RedactionRect
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.DestructiveButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PdfCanvasEditorFrame
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun RedactPdfOptionsUi(
  doc: LoadedSecurityDoc,
  uiState: SecurityUiState,
  viewModel: SecurityViewModel,
) {
  var currentPage by remember { mutableIntStateOf(0) }
  var searchQuery by remember { mutableStateOf("") }
  var useRegex by remember { mutableStateOf(false) }
  var ignoreCase by remember { mutableStateOf(true) }
  var scrubMetadata by remember { mutableStateOf(true) }
  var previewBlackout by remember { mutableStateOf(false) }
  var showConfirmDialog by remember { mutableStateOf(false) }

  var dragStart by remember { mutableStateOf<Offset?>(null) }
  var dragCurrent by remember { mutableStateOf<Offset?>(null) }

  var pageBitmap by remember(doc.renderableFile, currentPage) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(doc.renderableFile, currentPage) {
    pageBitmap = viewModel.pdfRepository.renderPageThumbnail(doc.renderableFile, currentPage, targetWidthPx = 720)
  }

  if (showConfirmDialog) {
    AlertDialog(
      onDismissRequest = { showConfirmDialog = false },
      shape = AppShapes.dialog,
      icon = { Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
      title = { Text("Apply permanent redaction?") },
      text = {
        Text(
          "True redaction permanently removes underlying text, images, and metadata in the ${uiState.redactionRects.size} marked region(s). This action cannot be undone on the saved file."
        )
      },
      confirmButton = {
        DestructiveButton(
          text = "Redact permanently",
          filled = true,
          onClick = {
            showConfirmDialog = false
            viewModel.runRedact(scrubMetadata)
          },
          modifier = Modifier.testTag("confirm_redact_button"),
        )
      },
      dismissButton = {
        TextButton(onClick = { showConfirmDialog = false }) { Text("Cancel") }
      },
    )
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        OutlinedTextField(
          value = searchQuery,
          onValueChange = { searchQuery = it },
          label = { Text("Search text or regex to redact") },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.weight(1f).testTag("redact_search_input"),
        )
        TonalButton(
          text = "Mark",
          icon = Icons.Rounded.Search,
          enabled = searchQuery.isNotBlank(),
          onClick = { viewModel.searchAndMarkRedactions(searchQuery, useRegex, ignoreCase) },
          modifier = Modifier.testTag("redact_search_button"),
        )
      }

      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        AppChip(label = "Regex", selected = useRegex, onClick = { useRegex = !useRegex })
        AppChip(label = "Ignore case", selected = ignoreCase, onClick = { ignoreCase = !ignoreCase })
        AppChip(label = "Preview blackout", selected = previewBlackout, onClick = { previewBlackout = !previewBlackout })
      }

      uiState.searchMatchStatus?.let { status ->
        Text(status, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
      }
    }

    val pageRedactions = remember(uiState.redactionRects, currentPage) {
      uiState.redactionRects.filter { it.pageIndex0 == currentPage }
    }

    PdfCanvasEditorFrame(
      currentPage = currentPage,
      pageCount = doc.pageCount,
      onPreviousPage = { currentPage-- },
      onNextPage = { currentPage++ },
      enablePinchZoom = false, // Keep single-finger drag for drawing redaction rectangles
      undoChangeKey = uiState.redactionRects.size,
      showFloatingSelectionMenu = uiState.redactionRects.isNotEmpty(),
      floatingSelectionMenu = {
        RollingNumber(
          value = uiState.redactionRects.size,
          suffix = " marked",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.error,
        )
        TextButton(onClick = { previewBlackout = !previewBlackout }) {
          Text(if (previewBlackout) "Show outline" else "Blackout")
        }
        TextButton(onClick = viewModel::clearRedactions) {
          Icon(
            Icons.Rounded.DeleteOutline,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.error,
            modifier = Modifier.size(AppSpacing.iconSm),
          )
          Text("Clear", color = MaterialTheme.colorScheme.error)
        }
      },
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        pageBitmap?.let { bmp ->
          if (!bmp.isRecycled) {
            Image(
              bitmap = bmp.asImageBitmap(),
              contentDescription = "Redaction page canvas",
              contentScale = ContentScale.FillBounds,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
        Canvas(
          modifier =
            Modifier
              .fillMaxSize()
              .pointerInput(currentPage) {
                detectDragGestures(
                  onDragStart = { pos ->
                    dragStart = pos
                    dragCurrent = pos
                  },
                  onDrag = { change, _ ->
                    change.consume()
                    dragCurrent = change.position
                  },
                  onDragEnd = {
                    val s = dragStart
                    val e = dragCurrent
                    if (s != null && e != null && size.width > 0 && size.height > 0) {
                      val left = (minOf(s.x, e.x) / size.width).coerceIn(0f, 1f)
                      val right = (maxOf(s.x, e.x) / size.width).coerceIn(0f, 1f)
                      val top = (minOf(s.y, e.y) / size.height).coerceIn(0f, 1f)
                      val bottom = (maxOf(s.y, e.y) / size.height).coerceIn(0f, 1f)
                      if (right - left > 0.015f && bottom - top > 0.01f) {
                        viewModel.addRedactionRect(RedactionRect(currentPage, left, top, right, bottom))
                      }
                    }
                    dragStart = null
                    dragCurrent = null
                  },
                  onDragCancel = {
                    dragStart = null
                    dragCurrent = null
                  },
                )
              },
        ) {
          for (r in pageRedactions) {
            val tl = Offset(r.left * size.width, r.top * size.height)
            val sz = Size((r.right - r.left) * size.width, (r.bottom - r.top) * size.height)
            if (previewBlackout) {
              drawRect(color = Color.Black, topLeft = tl, size = sz)
            } else {
              drawRect(color = Color.Red.copy(alpha = 0.28f), topLeft = tl, size = sz)
              drawRect(color = Color.Red, topLeft = tl, size = sz, style = Stroke(width = 2.5f))
            }
          }
          val s = dragStart
          val e = dragCurrent
          if (s != null && e != null) {
            val tl = Offset(minOf(s.x, e.x), minOf(s.y, e.y))
            val sz = Size(kotlin.math.abs(e.x - s.x), kotlin.math.abs(e.y - s.y))
            drawRect(color = Color.Red.copy(alpha = 0.22f), topLeft = tl, size = sz)
            drawRect(color = Color.Red, topLeft = tl, size = sz, style = Stroke(width = 2.5f))
          }
        }
      }
    }

    GlassCard(elevation = GlassElevation.FLAT) {
      SwitchRow(
        title = "Scrub document metadata (Info & XMP)",
        checked = scrubMetadata,
        onCheckedChange = { scrubMetadata = it },
      )
    }

    // Destructive permanent redaction CTA with 120ms anticipation pre-pulse before confirmation dialog
    DestructiveButton(
      text = "Apply true redaction (${uiState.redactionRects.size})",
      icon = Icons.Rounded.Shield,
      filled = true,
      enabled = uiState.redactionRects.isNotEmpty(),
      onClick = { showConfirmDialog = true },
      modifier = Modifier.fillMaxWidth().testTag("execute_redact_button"),
    )
  }
}
