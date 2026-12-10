package com.pdftools.feature.viewer

import android.graphics.Bitmap
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.OpenInNew
import androidx.compose.material.icons.rounded.BookmarkAdd
import androidx.compose.material.icons.rounded.BookmarkBorder
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.DriveFileRenameOutline
import androidx.compose.material.icons.rounded.EditNote
import androidx.compose.material.icons.rounded.Highlight
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextSnippet
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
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
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.data.local.UserBookmarkEntity
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.usecase.FormFieldKind
import com.pdftools.core.pdf.usecase.PdfFormFieldModel
import com.pdftools.core.pdf.viewer.PdfDocumentSummary
import com.pdftools.core.pdf.viewer.PdfOutlineNode
import com.pdftools.core.pdf.viewer.PdfPageAnnotation
import com.pdftools.core.pdf.viewer.PdfPageLink
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SkeletonBox
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandAmberStar
import com.pdftools.core.ui.theme.BrandCoralDark
import com.pdftools.core.ui.theme.PdfPaperWhite
import java.io.File

@Composable
internal fun InDocSearchBar(
  state: PdfViewerUiState,
  onQueryChange: (String) -> Unit,
  onToggleCase: () -> Unit,
  onToggleWholeWord: () -> Unit,
  onPrev: () -> Unit,
  onNext: () -> Unit,
  onPickHistory: (String) -> Unit,
  onClose: () -> Unit,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shape = AppShapes.card,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs).testTag("viewer_search_bar"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        OutlinedTextField(
          value = state.searchQuery,
          onValueChange = onQueryChange,
          placeholder = { Text("Search in document…") },
          singleLine = true,
          shape = AppShapes.input,
          keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
          keyboardActions = KeyboardActions(onSearch = { onQueryChange(state.searchQuery) }),
          modifier = Modifier.weight(1f).testTag("viewer_search_input"),
        )
        IconButton(onClick = onPrev, enabled = state.searchMatches.isNotEmpty(), modifier = Modifier.size(AppSpacing.minTouchTarget)) {
          Icon(Icons.Rounded.KeyboardArrowUp, contentDescription = "Previous match")
        }
        IconButton(onClick = onNext, enabled = state.searchMatches.isNotEmpty(), modifier = Modifier.size(AppSpacing.minTouchTarget)) {
          Icon(Icons.Rounded.KeyboardArrowDown, contentDescription = "Next match")
        }
        IconButton(onClick = onClose, modifier = Modifier.size(AppSpacing.minTouchTarget)) {
          Icon(Icons.Rounded.Close, contentDescription = "Close search")
        }
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          AppChip(
            label = "Match case",
            selected = state.searchCaseSensitive,
            onClick = onToggleCase,
          )
          AppChip(
            label = "Whole word",
            selected = state.searchWholeWord,
            onClick = onToggleWholeWord,
          )
        }
        val statusText =
          when {
            state.isSearching -> "Searching…"
            state.searchMatches.isNotEmpty() -> "${state.activeSearchMatchIdx + 1} / ${state.searchMatches.size} pages"
            state.searchQuery.length >= 2 -> "No matches"
            else -> ""
          }
        if (statusText.isNotEmpty()) {
          Text(
            text = statusText,
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      if (state.isSearching) {
        LinearProgressIndicator(modifier = Modifier.fillMaxWidth())
      }

      if (state.searchQuery.isEmpty() && state.searchHistory.isNotEmpty()) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          state.searchHistory.take(4).forEach { recent ->
            AppChip(label = recent, selected = false, onClick = { onPickHistory(recent) })
          }
        }
      }
    }
  }
}

@Composable
internal fun TextSelectionActionBar(
  selectedText: String,
  onCopy: () -> Unit,
  onShare: () -> Unit,
  onLookup: () -> Unit,
  onHighlight: () -> Unit,
  onClear: () -> Unit,
) {
  Surface(
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    shape = AppShapes.card,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.primary),
    modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs).testTag("viewer_selection_bar"),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text(
          text = selectedText,
          style = MaterialTheme.typography.bodySmall,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        IconButton(onClick = onClear, modifier = Modifier.size(AppSpacing.minTouchTarget)) {
          Icon(Icons.Rounded.Close, contentDescription = "Clear selection")
        }
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        TonalButton(text = "Copy", icon = Icons.Rounded.ContentCopy, onClick = onCopy, modifier = Modifier.weight(1f))
        TonalButton(text = "Highlight", icon = Icons.Rounded.Highlight, onClick = onHighlight, modifier = Modifier.weight(1f))
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        TonalButton(text = "Share", icon = Icons.Rounded.Share, onClick = onShare, modifier = Modifier.weight(1f))
        TonalButton(text = "Look up", icon = Icons.Rounded.Search, onClick = onLookup, modifier = Modifier.weight(1f))
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun OutlineAndBookmarksSheet(
  outline: List<PdfOutlineNode>,
  userBookmarks: List<UserBookmarkEntity>,
  currentPage: Int,
  onJumpToPage: (Int) -> Unit,
  onAddBookmark: (title: String, note: String) -> Unit,
  onDeleteBookmark: (Long) -> Unit,
  onDismiss: () -> Unit,
) {
  var tab by remember { mutableIntStateOf(if (outline.isNotEmpty()) 0 else 1) }
  var titleInput by remember { mutableStateOf("Page ${currentPage + 1}") }
  var noteInput by remember { mutableStateOf("") }

  ModalBottomSheet(onDismissRequest = onDismiss, shape = AppShapes.sheet) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Text("Contents & Bookmarks", style = MaterialTheme.typography.titleLarge)
      SegmentedControl(
        options = listOf(0, 1),
        selected = tab,
        onSelect = { tab = it },
        labelFor = { if (it == 0) "Outline (${outline.size})" else "My Bookmarks (${userBookmarks.size})" },
        testTagPrefix = "viewer_bookmarks_tab",
      )

      if (tab == 0) {
        if (outline.isEmpty()) {
          Text(
            text = "This PDF has no embedded table of contents. Switch to My Bookmarks to save your own pages.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          val flat = remember(outline) { flattenOutline(outline) }
          LazyColumn(
            modifier = Modifier.fillMaxWidth().height(AppSpacing.huge * 6),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          ) {
            items(flat) { node ->
              Row(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.input)
                    .clickable {
                      onJumpToPage(node.pageIndex)
                      onDismiss()
                    }
                    .padding(
                      start = AppSpacing.md * (node.level.coerceAtMost(4) + 1),
                      end = AppSpacing.md,
                      top = AppSpacing.sm,
                      bottom = AppSpacing.sm,
                    ),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = node.title,
                  style = MaterialTheme.typography.bodyMedium,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                  modifier = Modifier.weight(1f),
                )
                Text(
                  text = "p.${node.pageIndex + 1}",
                  style = MaterialTheme.typography.labelMedium,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }
      } else {
        OutlinedTextField(
          value = titleInput,
          onValueChange = { titleInput = it },
          label = { Text("Bookmark title") },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth().testTag("bookmark_title_input"),
        )
        OutlinedTextField(
          value = noteInput,
          onValueChange = { noteInput = it },
          label = { Text("Note (optional)") },
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth().testTag("bookmark_note_input"),
        )
        PrimaryButton(
          text = "Save bookmark for page ${currentPage + 1}",
          icon = Icons.Rounded.BookmarkAdd,
          onClick = {
            onAddBookmark(titleInput, noteInput)
            noteInput = ""
          },
          modifier = Modifier.fillMaxWidth().testTag("save_bookmark_button"),
        )

        if (userBookmarks.isNotEmpty()) {
          HorizontalDivider()
          LazyColumn(
            modifier = Modifier.fillMaxWidth().height(AppSpacing.huge * 4),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          ) {
            items(userBookmarks, key = { it.id }) { bm ->
              Row(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .clip(AppShapes.input)
                    .clickable {
                      onJumpToPage(bm.pageIndex)
                      onDismiss()
                    }
                    .padding(AppSpacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text(bm.title, style = MaterialTheme.typography.titleSmall)
                  if (bm.note.isNotBlank()) {
                    Text(bm.note, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                  }
                  Text("Page ${bm.pageIndex + 1}", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                }
                IconButton(onClick = { onDeleteBookmark(bm.id) }, modifier = Modifier.size(AppSpacing.minTouchTarget)) {
                  Icon(Icons.Rounded.Delete, contentDescription = "Delete bookmark")
                }
              }
            }
          }
        }
      }
      Spacer(modifier = Modifier.height(AppSpacing.lg))
    }
  }
}

private fun flattenOutline(nodes: List<PdfOutlineNode>): List<PdfOutlineNode> {
  val out = mutableListOf<PdfOutlineNode>()
  fun dfs(list: List<PdfOutlineNode>) {
    for (n in list) {
      out.add(n)
      dfs(n.children)
    }
  }
  dfs(nodes)
  return out
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DisplaySettingsSheet(
  state: PdfViewerUiState,
  onSelectLayout: (ViewerLayoutMode) -> Unit,
  onSelectNightTheme: (ViewerNightTheme) -> Unit,
  onBrightnessChange: (Float) -> Unit,
  onKeepScreenOnChange: (Boolean) -> Unit,
  onTrimMarginsChange: (Boolean) -> Unit,
  onRunOcrFallback: () -> Unit,
  onDismiss: () -> Unit,
) {
  ModalBottomSheet(onDismissRequest = onDismiss, shape = AppShapes.sheet) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Text("Reading & Display Settings", style = MaterialTheme.typography.titleLarge)

      Text("View mode", style = MaterialTheme.typography.labelLarge)
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          ViewerLayoutMode.entries.take(3).forEach { m ->
            AppChip(label = m.label, selected = state.layoutMode == m, onClick = { onSelectLayout(m) })
          }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          ViewerLayoutMode.entries.drop(3).forEach { m ->
            AppChip(label = m.label, selected = state.layoutMode == m, onClick = { onSelectLayout(m) })
          }
        }
      }

      Text("Color theme", style = MaterialTheme.typography.labelLarge)
      SegmentedControl(
        options = ViewerNightTheme.entries,
        selected = state.nightTheme,
        onSelect = onSelectNightTheme,
        labelFor = { it.label },
        testTagPrefix = "viewer_night",
      )

      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text("Screen brightness", style = MaterialTheme.typography.labelLarge)
          Text(
            text = if (state.brightnessOverride < 0f) "System" else "${(state.brightnessOverride * 100).toInt()}%",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
        }
        Slider(
          value = if (state.brightnessOverride < 0f) 0.5f else state.brightnessOverride,
          onValueChange = onBrightnessChange,
          valueRange = 0.1f..1f,
        )
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Keep screen on while reading", style = MaterialTheme.typography.bodyMedium)
        Switch(checked = state.keepScreenOn, onCheckedChange = onKeepScreenOnChange)
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically,
      ) {
        Text("Auto-trim page whitespace margins", style = MaterialTheme.typography.bodyMedium)
        Switch(checked = state.trimMargins, onCheckedChange = onTrimMarginsChange)
      }

      TonalButton(
        text = if (state.isRunningOcrFallback) "Running OCR on page…" else "OCR scan current page for text",
        icon = Icons.Rounded.TextSnippet,
        enabled = !state.isRunningOcrFallback,
        onClick = {
          onRunOcrFallback()
          onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
      )

      Spacer(modifier = Modifier.height(AppSpacing.lg))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ThumbnailGridOverviewSheet(
  renderableFile: File,
  pageCount: Int,
  currentPage: Int,
  pageRenderer: PdfPageRenderer,
  colorFilter: ColorFilter?,
  onSelectPage: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  ModalBottomSheet(onDismissRequest = onDismiss, shape = AppShapes.sheet) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Text("All Pages ($pageCount)", style = MaterialTheme.typography.titleLarge)
      LazyVerticalGrid(
        columns = GridCells.Fixed(3),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        contentPadding = PaddingValues(bottom = AppSpacing.xxl),
        modifier = Modifier.fillMaxWidth().height(AppSpacing.huge * 9),
      ) {
        items(pageCount, key = { "grid_p_$it" }) { idx ->
          var bmp by remember(renderableFile.absolutePath, idx) { mutableStateOf<Bitmap?>(null) }
          LaunchedEffect(renderableFile.absolutePath, idx) {
            bmp = pageRenderer.renderPage(renderableFile, idx, targetWidthPx = 180)
          }
          val isCurrent = idx == currentPage
          Surface(
            shape = AppShapes.chip,
            border =
              BorderStroke(
                if (isCurrent) AppSpacing.stroke else AppSpacing.hairline,
                if (isCurrent) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant,
              ),
            color = PdfPaperWhite,
            modifier =
              Modifier
                .fillMaxWidth()
                .aspectRatio(0.72f)
                .clip(AppShapes.chip)
                .clickable {
                  onSelectPage(idx)
                  onDismiss()
                },
          ) {
            Box(modifier = Modifier.fillMaxSize()) {
              val b = bmp
              if (b != null && !b.isRecycled) {
                Image(
                  bitmap = b.asImageBitmap(),
                  contentDescription = "Page ${idx + 1}",
                  contentScale = ContentScale.Fit,
                  colorFilter = colorFilter,
                  modifier = Modifier.fillMaxSize(),
                )
              } else {
                SkeletonBox(modifier = Modifier.fillMaxSize(), shape = AppShapes.chip)
              }
              Surface(
                color = MaterialTheme.colorScheme.surface.copy(alpha = 0.85f),
                shape = AppShapes.badge,
                modifier = Modifier.align(Alignment.BottomEnd).padding(AppSpacing.xs),
              ) {
                Text(
                  text = "${idx + 1}",
                  style = MaterialTheme.typography.labelSmall,
                  modifier = Modifier.padding(horizontal = AppSpacing.xs),
                )
              }
            }
          }
        }
      }
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun InlineFormFieldsSheet(
  fields: List<PdfFormFieldModel>,
  draftValues: Map<String, String>,
  onValueChange: (String, String) -> Unit,
  onSave: (flatten: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var flatten by remember { mutableStateOf(false) }
  ModalBottomSheet(onDismissRequest = onDismiss, shape = AppShapes.sheet) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState())
          .padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Text("Inline Form Fields (${fields.size})", style = MaterialTheme.typography.titleLarge)
      fields.forEach { field ->
        val cur = draftValues[field.fullyQualifiedName] ?: field.currentValue
        when (field.kind) {
          FormFieldKind.CHECKBOX -> {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text("${field.displayLabel} (p.${field.pageIndex + 1})", style = MaterialTheme.typography.bodyMedium)
              Checkbox(
                checked = cur.equals("true", ignoreCase = true) || cur.equals("Yes", ignoreCase = true),
                onCheckedChange = { onValueChange(field.fullyQualifiedName, if (it) "true" else "false") },
              )
            }
          }
          else -> {
            OutlinedTextField(
              value = cur,
              onValueChange = { onValueChange(field.fullyQualifiedName, it) },
              label = { Text("${field.displayLabel} (p.${field.pageIndex + 1})") },
              shape = AppShapes.input,
              readOnly = field.readOnly,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text("Flatten form after saving", style = MaterialTheme.typography.bodyMedium)
        Switch(checked = flatten, onCheckedChange = { flatten = it })
      }
      PrimaryButton(
        text = "Save filled PDF",
        icon = Icons.Rounded.EditNote,
        onClick = {
          onSave(flatten)
          onDismiss()
        },
        modifier = Modifier.fillMaxWidth(),
      )
      Spacer(modifier = Modifier.height(AppSpacing.lg))
    }
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ViewerActionsSheet(
  displayName: String,
  onShare: () -> Unit,
  onPrint: () -> Unit,
  onSaveCopy: () -> Unit,
  onRename: () -> Unit,
  onDelete: () -> Unit,
  onDocumentInfo: () -> Unit,
  onUseInAnotherTool: () -> Unit,
  onDismiss: () -> Unit,
) {
  ModalBottomSheet(onDismissRequest = onDismiss, shape = AppShapes.sheet) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      Text(displayName, style = MaterialTheme.typography.titleMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
      Spacer(modifier = Modifier.height(AppSpacing.xs))

      ActionSheetRow(Icons.Rounded.Share, "Share PDF") { onDismiss(); onShare() }
      ActionSheetRow(Icons.Rounded.Print, "Print") { onDismiss(); onPrint() }
      ActionSheetRow(Icons.Rounded.Download, "Save a copy") { onDismiss(); onSaveCopy() }
      ActionSheetRow(Icons.Rounded.SwapHoriz, "Use in another tool") { onDismiss(); onUseInAnotherTool() }
      ActionSheetRow(Icons.Rounded.Info, "Document info") { onDismiss(); onDocumentInfo() }
      ActionSheetRow(Icons.Rounded.DriveFileRenameOutline, "Rename") { onDismiss(); onRename() }
      ActionSheetRow(Icons.Rounded.Delete, "Delete file", isDestructive = true) { onDismiss(); onDelete() }
      Spacer(modifier = Modifier.height(AppSpacing.lg))
    }
  }
}

@Composable
private fun ActionSheetRow(
  icon: androidx.compose.ui.graphics.vector.ImageVector,
  label: String,
  isDestructive: Boolean = false,
  onClick: () -> Unit,
) {
  val tint = if (isDestructive) BrandCoralDark else MaterialTheme.colorScheme.onSurface
  Row(
    modifier =
      Modifier
        .fillMaxWidth()
        .clip(AppShapes.input)
        .clickable(onClick = onClick)
        .padding(horizontal = AppSpacing.md, vertical = AppSpacing.md),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    Icon(icon, contentDescription = null, tint = tint)
    Text(label, style = MaterialTheme.typography.bodyLarge, color = tint)
  }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ToolPickerForFileSheet(
  tools: List<ToolDefinition>,
  onPickTool: (ToolDefinition) -> Unit,
  onDismiss: () -> Unit,
) {
  var filter by remember { mutableStateOf("") }
  ModalBottomSheet(onDismissRequest = onDismiss, shape = AppShapes.sheet) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Text("Use PDF in another tool", style = MaterialTheme.typography.titleLarge)
      OutlinedTextField(
        value = filter,
        onValueChange = { filter = it },
        placeholder = { Text("Filter tools…") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth(),
      )
      LazyColumn(
        modifier = Modifier.fillMaxWidth().height(AppSpacing.huge * 7),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        items(tools, key = { it.id }) { tool ->
          val title = stringResource(ToolStrings.toolTitleRes(tool.id))
          if (filter.isNotBlank() && !title.contains(filter, ignoreCase = true) && !tool.id.contains(filter, ignoreCase = true)) {
            return@items
          }
          Row(
            modifier =
              Modifier
                .fillMaxWidth()
                .clip(AppShapes.input)
                .clickable {
                  onDismiss()
                  onPickTool(tool)
                }
                .padding(AppSpacing.md),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Text(title, style = MaterialTheme.typography.bodyLarge)
            Icon(Icons.AutoMirrored.Rounded.OpenInNew, contentDescription = null, tint = MaterialTheme.colorScheme.onSurfaceVariant)
          }
        }
      }
      Spacer(modifier = Modifier.height(AppSpacing.lg))
    }
  }
}

@Composable
internal fun GoToPageDialog(
  currentPage1Based: Int,
  pageCount: Int,
  onJump: (Int) -> Unit,
  onDismiss: () -> Unit,
) {
  var value by remember { mutableStateOf(currentPage1Based.toString()) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Go to page") },
    text = {
      OutlinedTextField(
        value = value,
        onValueChange = { s -> value = s.filter { it.isDigit() } },
        label = { Text("Page (1 - $pageCount)") },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth().testTag("goto_page_input"),
      )
    },
    confirmButton = {
      TextButton(
        onClick = {
          val n = value.toIntOrNull()?.coerceIn(1, pageCount) ?: currentPage1Based
          onJump(n - 1)
          onDismiss()
        },
      ) { Text("Go") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
internal fun ExternalLinkConfirmDialog(
  link: PdfPageLink,
  onConfirm: () -> Unit,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    icon = { Icon(Icons.Rounded.Warning, contentDescription = null, tint = BrandAmberStar) },
    title = { Text("Open external link?") },
    text = {
      Text(
        "This PDF wants to open:\n\n${link.targetUri.orEmpty()}\n\nOnly continue if you trust this document.",
        style = MaterialTheme.typography.bodyMedium,
      )
    },
    confirmButton = { TextButton(onClick = { onDismiss(); onConfirm() }) { Text("Open") } },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}

@Composable
internal fun AnnotationCommentDialog(
  annotation: PdfPageAnnotation,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text(annotation.subtype.ifBlank { "Annotation" }) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        if (annotation.author.isNotBlank()) {
          Text("Author: ${annotation.author}", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Text(
          text = annotation.contents.ifBlank { "(No comment text)" },
          style = MaterialTheme.typography.bodyMedium,
        )
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
  )
}

@Composable
internal fun DocumentInfoDialog(
  summary: PdfDocumentSummary,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Document Info") },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        InfoLine("File", summary.displayName)
        InfoLine("Pages", summary.pageCount.toString())
        InfoLine("Size", formatFileSize(summary.fileSizeBytes))
        InfoLine("Encrypted", if (summary.isEncrypted) "Yes" else "No")
        InfoLine("Tagged PDF", if (summary.isTagged) "Yes (accessible reading order)" else "No")
        if (summary.title.isNotBlank()) InfoLine("Title", summary.title)
        if (summary.author.isNotBlank()) InfoLine("Author", summary.author)
        if (summary.creator.isNotBlank()) InfoLine("Creator", summary.creator)
        if (summary.producer.isNotBlank()) InfoLine("Producer", summary.producer)
      }
    },
    confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
  )
}

@Composable
private fun InfoLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Spacer(modifier = Modifier.width(AppSpacing.sm))
    Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
  }
}

@Composable
internal fun RenameFileDialog(
  currentName: String,
  onRename: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember { mutableStateOf(currentName.removeSuffix(".pdf")) }
  AlertDialog(
    onDismissRequest = onDismiss,
    title = { Text("Rename PDF") },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        label = { Text("File name") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth(),
      )
    },
    confirmButton = {
      TextButton(onClick = { onRename(name); onDismiss() }) { Text("Rename") }
    },
    dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
  )
}
