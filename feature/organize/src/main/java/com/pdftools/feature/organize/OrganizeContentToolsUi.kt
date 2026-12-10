package com.pdftools.feature.organize

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.SubdirectoryArrowRight
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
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
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.pdf.usecase.BookmarkNode
import com.pdftools.core.pdf.usecase.EmbeddedImageInfo
import com.pdftools.core.ui.components.EmptyState
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PdfCanvasEditorFrame
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SkeletonCrossfade
import com.pdftools.core.ui.components.ThumbnailGridSkeleton
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfPaperWhite

// ---------------------------------------------------------------------------
// 13. Bookmark PDF (Tree editor: add, rename, nest, reorder, delete, target page)
// ---------------------------------------------------------------------------

private data class FlatBookmarkRow(
  val node: BookmarkNode,
  val depth: Int,
  val parentId: String?,
  val indexInSiblings: Int,
  val siblingCount: Int,
)

@Composable
internal fun BookmarkEditorOptionsUi(
  doc: LoadedPdfDocument,
  bookmarks: List<BookmarkNode>,
  viewModel: OrganizeViewModel,
) {
  var editingDialogParentId by remember { mutableStateOf<String?>(null) }
  var editingExistingNode by remember { mutableStateOf<BookmarkNode?>(null) }
  var showDialog by remember { mutableStateOf(false) }

  fun flatten(nodes: List<BookmarkNode>, depth: Int = 0, parentId: String? = null): List<FlatBookmarkRow> =
    buildList {
      nodes.forEachIndexed { idx, node ->
        add(FlatBookmarkRow(node, depth, parentId, idx, nodes.size))
        addAll(flatten(node.children, depth + 1, node.id))
      }
    }

  fun addNode(nodes: List<BookmarkNode>, parentId: String?, newNode: BookmarkNode): List<BookmarkNode> {
    if (parentId == null) return nodes + newNode
    return nodes.map { node ->
      if (node.id == parentId) node.copy(children = node.children + newNode)
      else node.copy(children = addNode(node.children, parentId, newNode))
    }
  }

  fun editNode(nodes: List<BookmarkNode>, targetId: String, title: String, page: Int): List<BookmarkNode> =
    nodes.map { node ->
      if (node.id == targetId) node.copy(title = title, targetPageOneBased = page)
      else node.copy(children = editNode(node.children, targetId, title, page))
    }

  fun deleteNode(nodes: List<BookmarkNode>, targetId: String): List<BookmarkNode> =
    nodes.filterNot { it.id == targetId }.map { it.copy(children = deleteNode(it.children, targetId)) }

  fun moveSibling(nodes: List<BookmarkNode>, targetId: String, delta: Int): List<BookmarkNode> {
    val idx = nodes.indexOfFirst { it.id == targetId }
    if (idx >= 0) {
      val nextIdx = (idx + delta).coerceIn(0, nodes.lastIndex)
      if (nextIdx != idx) {
        val mutable = nodes.toMutableList()
        val item = mutable.removeAt(idx)
        mutable.add(nextIdx, item)
        return mutable
      }
      return nodes
    }
    return nodes.map { it.copy(children = moveSibling(it.children, targetId, delta)) }
  }

  fun nestIntoPreviousSibling(nodes: List<BookmarkNode>, targetId: String): List<BookmarkNode> {
    val idx = nodes.indexOfFirst { it.id == targetId }
    if (idx > 0) {
      val mutable = nodes.toMutableList()
      val moving = mutable.removeAt(idx)
      val prev = mutable[idx - 1]
      mutable[idx - 1] = prev.copy(children = prev.children + moving)
      return mutable
    }
    return nodes.map { it.copy(children = nestIntoPreviousSibling(it.children, targetId)) }
  }

  val rows = remember(bookmarks) { flatten(bookmarks) }

  if (showDialog) {
    BookmarkEditDialog(
      initialTitle = editingExistingNode?.title ?: "",
      initialPage = editingExistingNode?.targetPageOneBased ?: 1,
      pageCount = doc.info.pageCount,
      isEdit = editingExistingNode != null,
      onConfirm = { title, page ->
        val existing = editingExistingNode
        val next =
          if (existing != null) editNode(bookmarks, existing.id, title, page)
          else addNode(bookmarks, editingDialogParentId, BookmarkNode(title = title, targetPageOneBased = page))
        viewModel.updateBookmarks(next)
        showDialog = false
      },
      onDismiss = { showDialog = false },
    )
  }

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    SectionHeader(
      title = "Outline tree",
      count = rows.size,
      actionLabel = "Add",
      onAction = {
        editingExistingNode = null
        editingDialogParentId = null
        showDialog = true
      },
      actionTestTag = "add_root_bookmark_button",
    )

    if (rows.isEmpty()) {
      Box(modifier = Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
        EmptyState(
          headline = "No bookmarks yet",
          body = "Create a table of contents to jump quickly between chapters.",
          icon = Icons.Rounded.BookmarkBorder,
          actionLabel = "Add bookmark",
          onAction = {
            editingExistingNode = null
            editingDialogParentId = null
            showDialog = true
          },
        )
      }
    } else {
      LazyColumn(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        items(rows, key = { it.node.id }) { row ->
          GlassCard(
            elevation = GlassElevation.FLAT,
            contentPadding = PaddingValues(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
            modifier =
              Modifier
                .fillMaxWidth()
                .padding(start = AppSpacing.lg * row.depth.coerceAtMost(4)),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = row.node.title,
                  style = MaterialTheme.typography.titleSmall,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = "Page ${row.node.targetPageOneBased}",
                  style = MaterialTheme.typography.labelSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              IconButton(
                onClick = {
                  editingExistingNode = null
                  editingDialogParentId = row.node.id
                  showDialog = true
                },
                modifier = Modifier.size(AppSpacing.xxl),
              ) {
                Icon(Icons.Rounded.Add, contentDescription = "Add child bookmark", modifier = Modifier.size(AppSpacing.iconSm))
              }
              if (row.indexInSiblings > 0) {
                IconButton(
                  onClick = { viewModel.updateBookmarks(nestIntoPreviousSibling(bookmarks, row.node.id)) },
                  modifier = Modifier.size(AppSpacing.xxl),
                ) {
                  Icon(Icons.Rounded.SubdirectoryArrowRight, contentDescription = "Nest under previous", modifier = Modifier.size(AppSpacing.iconSm))
                }
              }
              IconButton(
                enabled = row.indexInSiblings > 0,
                onClick = { viewModel.updateBookmarks(moveSibling(bookmarks, row.node.id, -1)) },
                modifier = Modifier.size(AppSpacing.xxl),
              ) {
                Icon(Icons.Rounded.ArrowUpward, contentDescription = "Move up", modifier = Modifier.size(AppSpacing.iconSm))
              }
              IconButton(
                enabled = row.indexInSiblings < row.siblingCount - 1,
                onClick = { viewModel.updateBookmarks(moveSibling(bookmarks, row.node.id, +1)) },
                modifier = Modifier.size(AppSpacing.xxl),
              ) {
                Icon(Icons.Rounded.ArrowDownward, contentDescription = "Move down", modifier = Modifier.size(AppSpacing.iconSm))
              }
              IconButton(
                onClick = {
                  editingExistingNode = row.node
                  showDialog = true
                },
                modifier = Modifier.size(AppSpacing.xxl),
              ) {
                Icon(Icons.Rounded.Edit, contentDescription = "Rename", modifier = Modifier.size(AppSpacing.iconSm))
              }
              IconButton(
                onClick = { viewModel.updateBookmarks(deleteNode(bookmarks, row.node.id)) },
                modifier = Modifier.size(AppSpacing.xxl),
              ) {
                Icon(
                  Icons.Rounded.DeleteOutline,
                  contentDescription = "Delete",
                  tint = MaterialTheme.colorScheme.error,
                  modifier = Modifier.size(AppSpacing.iconSm),
                )
              }
            }
          }
        }
      }
    }

    PrimaryButton(
      text = "Save PDF with bookmarks",
      onClick = { viewModel.runSaveBookmarks() },
      modifier = Modifier.fillMaxWidth().testTag("execute_bookmarks_button"),
    )
  }
}

@Composable
private fun BookmarkEditDialog(
  initialTitle: String,
  initialPage: Int,
  pageCount: Int,
  isEdit: Boolean,
  onConfirm: (String, Int) -> Unit,
  onDismiss: () -> Unit,
) {
  var title by remember { mutableStateOf(initialTitle) }
  var pageStr by remember { mutableStateOf(initialPage.toString()) }

  AlertDialog(
    onDismissRequest = onDismiss,
    shape = AppShapes.dialog,
    title = { Text(if (isEdit) "Edit bookmark" else "New bookmark") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
        OutlinedTextField(
          value = title,
          onValueChange = { title = it },
          label = { Text("Bookmark title") },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth(),
        )
        OutlinedTextField(
          value = pageStr,
          onValueChange = { pageStr = it.filter(Char::isDigit) },
          label = { Text("Target page (1–$pageCount)") },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth(),
        )
      }
    },
    confirmButton = {
      PrimaryButton(
        text = "Save",
        onClick = {
          val page = (pageStr.toIntOrNull() ?: 1).coerceIn(1, pageCount.coerceAtLeast(1))
          onConfirm(title.trim().ifBlank { "Page $page" }, page)
        },
      )
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

// ---------------------------------------------------------------------------
// 14. Extract PDF Images (thumbnail grid, select or export all, ZIP)
// ---------------------------------------------------------------------------

@Composable
internal fun ExtractImagesOptionsUi(
  images: List<EmbeddedImageInfo>,
  isLoading: Boolean,
  viewModel: OrganizeViewModel,
) {
  var selectedIds by remember(images) { mutableStateOf(images.map { it.id }.toSet()) }

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    SectionHeader(
      title = "Embedded images",
      count = images.size,
      actionLabel = if (images.isEmpty()) null else if (selectedIds.size == images.size) "Clear all" else "Select all",
      onAction = {
        selectedIds = if (selectedIds.size == images.size) emptySet() else images.map { it.id }.toSet()
      },
    )

    Box(modifier = Modifier.weight(1f).fillMaxWidth()) {
      SkeletonCrossfade(
        isLoading = isLoading,
        skeleton = { ThumbnailGridSkeleton(columns = 2, rows = 2) },
      ) {
        if (images.isEmpty()) {
          EmptyState(
            headline = "No embedded images found",
            body = "This PDF does not contain extractable raster images.",
            icon = Icons.Rounded.PhotoLibrary,
          )
        } else {
          LazyVerticalGrid(
            columns = GridCells.Fixed(2),
            modifier = Modifier.fillMaxSize(),
            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            items(images, key = { it.id }) { img ->
              val isSel = img.id in selectedIds
              val bmp = remember(img.id) {
                img.previewBytes?.let { runCatching { BitmapFactory.decodeByteArray(it, 0, it.size) }.getOrNull() }
              }
              Surface(
                shape = AppShapes.card,
                border =
                  BorderStroke(
                    if (isSel) AppSpacing.stroke else AppSpacing.hairline,
                    if (isSel) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
                  ),
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.card)
                    .clickable {
                      selectedIds = if (isSel) selectedIds - img.id else selectedIds + img.id
                    },
              ) {
                Column(
                  modifier = Modifier.padding(AppSpacing.sm),
                  verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                ) {
                  Box(
                    modifier =
                      Modifier
                        .fillMaxWidth()
                        .height(AppSpacing.huge * 2 + AppSpacing.md)
                        .clip(AppShapes.input)
                        .background(PdfPaperWhite),
                    contentAlignment = Alignment.Center,
                  ) {
                    if (bmp != null) {
                      Image(
                        bitmap = bmp.asImageBitmap(),
                        contentDescription = img.objectName,
                        contentScale = ContentScale.Fit,
                        modifier = Modifier.fillMaxSize(),
                      )
                    }
                    if (isSel) {
                      Icon(
                        Icons.Rounded.Check,
                        contentDescription = "Selected",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.align(Alignment.TopEnd).padding(AppSpacing.xs),
                      )
                    }
                  }
                  Text("P${img.pageOneBased} • ${img.width}×${img.height}", style = MaterialTheme.typography.labelMedium)
                  Text(
                    img.formatExtension.uppercase(),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                }
              }
            }
          }
        }
      }
    }

    PrimaryButton(
      text = "Export ${selectedIds.size} image(s)",
      onClick = { viewModel.runExtractImages(if (selectedIds.size == images.size) null else selectedIds) },
      enabled = selectedIds.isNotEmpty(),
      modifier = Modifier.fillMaxWidth().testTag("execute_extract_images_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 15. Copy from PDF (PdfCanvasEditorFrame + text overlay + ML Kit OCR fallback)
// ---------------------------------------------------------------------------

@Composable
internal fun CopyFromPdfOptionsUi(
  doc: LoadedPdfDocument,
  uiState: OrganizeUiState,
  viewModel: OrganizeViewModel,
) {
  val context = LocalContext.current
  var currentPage by remember { mutableIntStateOf(0) }
  var pageBitmap by remember(doc.renderableFile, currentPage) { mutableStateOf<Bitmap?>(null) }
  var selectedSpanIndices by remember(currentPage, uiState.activeTextLayer) { mutableStateOf(setOf<Int>()) }

  LaunchedEffect(doc.renderableFile, currentPage) {
    pageBitmap = viewModel.pdfRepository.renderPageThumbnail(doc.renderableFile, currentPage, targetWidthPx = 720)
    viewModel.loadPageText(doc, currentPage)
  }

  fun copyText(text: String) {
    if (text.isBlank()) return
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("PDF Text", text))
    Toast.makeText(context, "Copied ${text.length} characters to clipboard", Toast.LENGTH_SHORT).show()
  }

  val layer = uiState.activeTextLayer

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    PdfCanvasEditorFrame(
      currentPage = currentPage,
      pageCount = doc.info.pageCount,
      onPreviousPage = { currentPage-- },
      onNextPage = { currentPage++ },
      showFloatingSelectionMenu = selectedSpanIndices.isNotEmpty() && layer != null,
      floatingSelectionMenu = {
        val selectedText =
          selectedSpanIndices.sorted().mapNotNull { layer?.spans?.getOrNull(it)?.text }.joinToString(" ")
        TextButton(onClick = { copyText(selectedText) }) {
          Icon(Icons.Rounded.ContentCopy, contentDescription = null, modifier = Modifier.size(AppSpacing.iconSm))
          Text("Copy (${selectedSpanIndices.size})")
        }
        TextButton(onClick = { selectedSpanIndices = emptySet() }) {
          Text("Clear")
        }
      },
    ) {
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val boxW = maxWidth
        val boxH = maxHeight
        pageBitmap?.let { bmp ->
          if (!bmp.isRecycled) {
            Image(
              bitmap = bmp.asImageBitmap(),
              contentDescription = "Page ${currentPage + 1}",
              contentScale = ContentScale.FillBounds,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
        layer?.spans?.forEachIndexed { idx, span ->
          val isSel = idx in selectedSpanIndices
          Box(
            modifier =
              Modifier
                .offset(x = boxW * span.left, y = boxH * span.top)
                .size(
                  width = (boxW * (span.right - span.left)).coerceAtLeast(AppSpacing.md),
                  height = (boxH * (span.bottom - span.top)).coerceAtLeast(AppSpacing.md),
                )
                .background(
                  if (isSel) MaterialTheme.colorScheme.primary.copy(alpha = 0.40f)
                  else MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                )
                .clickable {
                  selectedSpanIndices =
                    if (isSel) selectedSpanIndices - idx else selectedSpanIndices + idx
                },
          )
        }
      }
    }

    if (layer != null && !layer.hasEmbeddedText) {
      GlassCard(
        elevation = GlassElevation.FLAT,
        borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
      ) {
        Text(
          "No embedded text layer detected on page ${currentPage + 1} (likely a scanned PDF).",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PrimaryButton(
          text = if (uiState.isRunningOcr) "Running ML Kit OCR…" else "Run on-device OCR (ML Kit)",
          icon = Icons.Rounded.DocumentScanner,
          enabled = !uiState.isRunningOcr,
          onClick = { viewModel.runOcrFallback(doc, currentPage) },
          modifier = Modifier.fillMaxWidth().testTag("copy_run_ocr_button"),
        )
      }
    }

    uiState.ocrStatusMessage?.let { msg ->
      Text(msg, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
    }

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      if (selectedSpanIndices.isNotEmpty() && layer != null) {
        val selectedText = selectedSpanIndices.sorted().mapNotNull { layer.spans.getOrNull(it)?.text }.joinToString(" ")
        PrimaryButton(
          text = "Copy selected (${selectedSpanIndices.size})",
          icon = Icons.Rounded.ContentCopy,
          onClick = { copyText(selectedText) },
          modifier = Modifier.weight(1f),
        )
      }
      TonalButton(
        text = "Copy all page text",
        icon = Icons.Rounded.ContentCopy,
        enabled = !layer?.fullText.isNullOrBlank(),
        onClick = { copyText(layer?.fullText.orEmpty()) },
        modifier = Modifier.weight(1f).testTag("copy_all_text_button"),
      )
    }

    if (!layer?.fullText.isNullOrBlank()) {
      GlassCard(elevation = GlassElevation.FLAT) {
        SelectionContainer {
          Text(
            text = layer!!.fullText,
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    }
  }
}
