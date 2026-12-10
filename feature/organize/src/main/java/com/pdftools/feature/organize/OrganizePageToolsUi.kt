package com.pdftools.feature.organize

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.Rotate90DegreesCw
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateMapOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.pdf.PageRangeParser
import com.pdftools.core.pdf.PageRangeResult
import com.pdftools.core.pdf.usecase.AssemblePagePick
import com.pdftools.core.pdf.usecase.SplitMode
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.DestructiveButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageGridItem
import com.pdftools.core.ui.components.PageRangeInput
import com.pdftools.core.ui.components.PageThumbnailGrid
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ReorderableList
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

// ---------------------------------------------------------------------------
// 1. Merge PDF
// ---------------------------------------------------------------------------

@Composable
internal fun MergeOptionsUi(docs: List<LoadedPdfDocument>, viewModel: OrganizeViewModel) {
  var outputName by remember { mutableStateOf("merged_document") }
  var addBookmarks by remember { mutableStateOf(true) }
  val perFileRanges = remember { mutableStateMapOf<Int, String>() }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    SectionHeader(title = "Order & page ranges", count = docs.size)

    ReorderableList(
      items = docs,
      keySelector = { it.uri.toString() + it.info.displayName },
      onMove = { from, to ->
        val fromRange = perFileRanges[from]
        val toRange = perFileRanges[to]
        if (toRange != null) perFileRanges[from] = toRange else perFileRanges.remove(from)
        if (fromRange != null) perFileRanges[to] = fromRange else perFileRanges.remove(to)
        viewModel.moveFile(from, to)
      },
      onRemove = if (docs.size > 1) { idx -> viewModel.removeFile(idx) } else null,
    ) { index, doc ->
      Column(
        modifier = Modifier.weight(1f),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        Text(
          text = doc.info.displayName,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Text(
          text = "${doc.info.pageCount} page(s)",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        PageRangeInput(
          value = perFileRanges[index] ?: "",
          onValueChange = { perFileRanges[index] = it },
          pageCount = doc.info.pageCount,
          label = "Pages (blank = all)",
          allowEmptyAsAll = true,
          showPresets = false,
        )
      }
    }

    GlassCard(elevation = GlassElevation.FLAT) {
      SwitchRow(
        title = "Add bookmark per source file",
        subtitle = "Creates a top-level outline entry for each merged PDF",
        checked = addBookmarks,
        onCheckedChange = { addBookmarks = it },
      )
      OutlinedTextField(
        value = outputName,
        onValueChange = { outputName = it },
        label = { Text("Output filename (without .pdf)") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth().testTag("merge_output_name"),
      )
    }

    PrimaryButton(
      text = "Merge ${docs.size} PDF(s)",
      onClick = { viewModel.runMerge(perFileRanges.toMap(), addBookmarks, outputName) },
      modifier = Modifier.fillMaxWidth().testTag("execute_merge_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 2. Assemble PDF (cross-file page picker in any order)
// ---------------------------------------------------------------------------

@Composable
internal fun AssembleOptionsUi(docs: List<LoadedPdfDocument>, viewModel: OrganizeViewModel) {
  val picks = remember { mutableStateListOf<AssemblePagePick>() }
  var outputName by remember { mutableStateOf("assembled_document") }

  val allGridItems =
    remember(docs, picks.toList()) {
      buildList {
        docs.forEachIndexed { docIdx, doc ->
          for (p in 0 until doc.info.pageCount) {
            val pickPositions =
              picks.mapIndexedNotNull { idx, pick ->
                if (pick.sourceIndex == docIdx && pick.pageIndex0 == p) idx + 1 else null
              }
            add(
              PageGridItem(
                key = "src_${docIdx}_p_$p",
                renderableFile = doc.renderableFile,
                pageIndex0 = p,
                label = "P${p + 1}",
                subtitle = doc.info.displayName.removeSuffix(".pdf"),
                isSelected = pickPositions.isNotEmpty(),
                selectionBadge = pickPositions.lastOrNull()?.toString(),
              )
            )
          }
        }
      }
    }

  val indexLookup =
    remember(docs) {
      buildList {
        docs.forEachIndexed { docIdx, doc ->
          for (p in 0 until doc.info.pageCount) add(docIdx to p)
        }
      }
    }

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        Text("Tap pages in order •", style = MaterialTheme.typography.titleSmall)
        RollingNumber(
          value = picks.size,
          suffix = " picked",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      if (picks.isNotEmpty()) {
        TonalButton(text = "Clear", onClick = { picks.clear() })
      }
    }

    PageThumbnailGrid(
      items = allGridItems,
      pdfRepository = viewModel.pdfRepository,
      onItemClick = { flatIdx, _ ->
        val (srcIdx, pageIdx) = indexLookup[flatIdx]
        val existingIdx = picks.indexOfLast { it.sourceIndex == srcIdx && it.pageIndex0 == pageIdx }
        if (existingIdx >= 0) {
          picks.removeAt(existingIdx)
        } else {
          picks.add(AssemblePagePick(sourceIndex = srcIdx, pageIndex0 = pageIdx))
        }
      },
      modifier = Modifier.weight(1f),
    )

    OutlinedTextField(
      value = outputName,
      onValueChange = { outputName = it },
      label = { Text("Output filename") },
      singleLine = true,
      shape = AppShapes.input,
      modifier = Modifier.fillMaxWidth(),
    )

    PrimaryButton(
      text = "Build PDF (${picks.size} pages)",
      onClick = { viewModel.runAssemble(picks.toList(), outputName) },
      enabled = picks.isNotEmpty(),
      modifier = Modifier.fillMaxWidth().testTag("execute_assemble_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 3. Split PDF (5 modes)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SplitOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var modeIndex by remember { mutableIntStateOf(0) }
  var rangesText by remember {
    mutableStateOf(
      "1-${(doc.info.pageCount / 2).coerceAtLeast(1)}; ${(doc.info.pageCount / 2 + 1).coerceAtMost(doc.info.pageCount)}-${doc.info.pageCount}"
    )
  }
  var everyNText by remember { mutableStateOf("2") }
  var maxSizeMbText by remember { mutableStateOf("2") }
  var baseName by remember { mutableStateOf(doc.info.displayName.removeSuffix(".pdf")) }

  val modes = listOf("By ranges", "Every N pages", "Single pages", "Max file size", "Bookmarks")

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      SectionHeader(title = "Split mode", count = doc.info.pageCount)

      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        modes.forEachIndexed { idx, label ->
          AppChip(
            label = label,
            selected = modeIndex == idx,
            onClick = { modeIndex = idx },
          )
        }
      }

      when (modeIndex) {
        0 -> {
          OutlinedTextField(
            value = rangesText,
            onValueChange = { rangesText = it },
            label = { Text("Split groups (semicolon or comma separated)") },
            placeholder = { Text("1-3; 4-6; 7-") },
            supportingText = { Text("Each group becomes its own PDF file.") },
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth().testTag("split_ranges_input"),
          )
        }
        1 -> {
          OutlinedTextField(
            value = everyNText,
            onValueChange = { everyNText = it.filter(Char::isDigit) },
            label = { Text("Pages per output PDF") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth().testTag("split_every_n_input"),
          )
        }
        2 -> {
          Text(
            "Extracts each of the ${doc.info.pageCount} pages into an individual PDF packaged in a ZIP.",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
        3 -> {
          OutlinedTextField(
            value = maxSizeMbText,
            onValueChange = { maxSizeMbText = it.filter { ch -> ch.isDigit() || ch == '.' } },
            label = { Text("Approximate max size per file (MB)") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
        }
        4 -> {
          Text(
            text =
              if (doc.info.hasBookmarks) "Top-level bookmarks detected. Each chapter becomes a separate PDF."
              else "No top-level bookmarks were detected in this PDF.",
            style = MaterialTheme.typography.bodyMedium,
            color =
              if (doc.info.hasBookmarks) MaterialTheme.colorScheme.onSurface
              else MaterialTheme.colorScheme.error,
          )
        }
      }

      OutlinedTextField(
        value = baseName,
        onValueChange = { baseName = it },
        label = { Text("Output base name") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth(),
      )
    }

    PrimaryButton(
      text = "Split PDF",
      onClick = {
        val mode =
          when (modeIndex) {
            0 -> SplitMode.ByRanges(rangesText)
            1 -> SplitMode.EveryNPages((everyNText.toIntOrNull() ?: 1).coerceAtLeast(1))
            2 -> SplitMode.SinglePages
            3 -> SplitMode.MaxFileSizeBytes(((maxSizeMbText.toDoubleOrNull() ?: 2.0) * 1024 * 1024).toLong())
            else -> SplitMode.TopLevelBookmarks
          }
        viewModel.runSplit(mode, baseName)
      },
      enabled = modeIndex != 4 || doc.info.hasBookmarks,
      modifier = Modifier.fillMaxWidth().testTag("execute_split_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 4. Rearrange PDF pages (reorder, multi-select, duplicate, delete, undo/redo)
// ---------------------------------------------------------------------------

private data class RearrangeSlot(val uid: Long, val originalPageIndex0: Int)

@Composable
internal fun RearrangeOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var nextUid by remember { mutableIntStateOf(doc.info.pageCount) }
  var slots by remember(doc.info.tempFile) {
    mutableStateOf((0 until doc.info.pageCount).map { RearrangeSlot(it.toLong(), it) })
  }
  val undoStack = remember { mutableStateListOf<List<RearrangeSlot>>() }
  val redoStack = remember { mutableStateListOf<List<RearrangeSlot>>() }
  val selectedUids = remember { mutableStateListOf<Long>() }

  fun commitChange(next: List<RearrangeSlot>) {
    undoStack.add(slots)
    redoStack.clear()
    slots = next
  }

  val gridItems =
    remember(slots, selectedUids.toList()) {
      slots.mapIndexed { idx, slot ->
        PageGridItem(
          key = "${slot.uid}",
          renderableFile = doc.renderableFile,
          pageIndex0 = slot.originalPageIndex0,
          label = "#${idx + 1} (Orig P${slot.originalPageIndex0 + 1})",
          isSelected = slot.uid in selectedUids,
        )
      }
    }

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      RollingNumber(
        value = slots.size,
        suffix = " pages",
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        IconButton(
          enabled = undoStack.isNotEmpty(),
          onClick = {
            redoStack.add(slots)
            slots = undoStack.removeAt(undoStack.lastIndex)
          },
          modifier = Modifier.size(AppSpacing.minTouchTarget),
        ) {
          Icon(Icons.AutoMirrored.Rounded.Undo, contentDescription = "Undo")
        }
        IconButton(
          enabled = redoStack.isNotEmpty(),
          onClick = {
            undoStack.add(slots)
            slots = redoStack.removeAt(redoStack.lastIndex)
          },
          modifier = Modifier.size(AppSpacing.minTouchTarget),
        ) {
          Icon(Icons.AutoMirrored.Rounded.Redo, contentDescription = "Redo")
        }
      }
    }

    if (selectedUids.isNotEmpty()) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        TonalButton(
          text = "Duplicate (${selectedUids.size})",
          onClick = {
            val dupes =
              slots.filter { it.uid in selectedUids }.map {
                RearrangeSlot((++nextUid).toLong(), it.originalPageIndex0)
              }
            commitChange(slots + dupes)
            selectedUids.clear()
          },
          modifier = Modifier.weight(1f),
        )
        DestructiveButton(
          text = "Delete (${selectedUids.size})",
          enabled = slots.size > selectedUids.size,
          onClick = {
            commitChange(slots.filterNot { it.uid in selectedUids })
            selectedUids.clear()
          },
          modifier = Modifier.weight(1f),
        )
      }
    }

    PageThumbnailGrid(
      items = gridItems,
      pdfRepository = viewModel.pdfRepository,
      onItemClick = { idx, _ ->
        val uid = slots[idx].uid
        if (uid in selectedUids) selectedUids.remove(uid) else selectedUids.add(uid)
      },
      onMoveLeft = { idx ->
        if (idx > 0) {
          val copy = slots.toMutableList().apply { add(idx - 1, removeAt(idx)) }
          commitChange(copy)
        }
      },
      onMoveRight = { idx ->
        if (idx < slots.lastIndex) {
          val copy = slots.toMutableList().apply { add(idx + 1, removeAt(idx)) }
          commitChange(copy)
        }
      },
      onDuplicate = { idx ->
        val copy = slots.toMutableList().apply {
          add(idx + 1, RearrangeSlot((++nextUid).toLong(), slots[idx].originalPageIndex0))
        }
        commitChange(copy)
      },
      onDelete = { idx ->
        if (slots.size > 1) {
          val copy = slots.toMutableList().apply { removeAt(idx) }
          commitChange(copy)
        }
      },
      modifier = Modifier.weight(1f),
    )

    PrimaryButton(
      text = "Save rearranged PDF (${slots.size} pages)",
      onClick = { viewModel.runRearrange(slots.map { it.originalPageIndex0 }) },
      enabled = slots.isNotEmpty(),
      modifier = Modifier.fillMaxWidth().testTag("execute_rearrange_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 5. Remove PDF pages (tap-select or range + rolling remaining page counter)
// ---------------------------------------------------------------------------

@Composable
internal fun RemovePagesOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var selectedToRemove by remember { mutableStateOf(setOf<Int>()) }
  var rangeExpr by remember { mutableStateOf("") }
  val remaining = (doc.info.pageCount - selectedToRemove.size).coerceAtLeast(0)

  val gridItems =
    remember(doc, selectedToRemove) {
      (0 until doc.info.pageCount).map { p ->
        val p1 = p + 1
        PageGridItem(
          key = "rm_$p",
          renderableFile = doc.renderableFile,
          pageIndex0 = p,
          label = "Page $p1",
          isSelected = p1 in selectedToRemove,
          selectionBadge = if (p1 in selectedToRemove) "×" else null,
        )
      }
    }

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    GlassCard(
      elevation = GlassElevation.FLAT,
      contentPadding = PaddingValues(AppSpacing.md),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Text("Remaining pages", style = MaterialTheme.typography.titleSmall)
        RollingNumber(
          text = "$remaining / ${doc.info.pageCount} (removing ${selectedToRemove.size})",
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
        )
      }
    }

    PageRangeInput(
      value = rangeExpr,
      onValueChange = { expr ->
        rangeExpr = expr
        val parsed = PageRangeParser.parse(expr, doc.info.pageCount)
        if (parsed is PageRangeResult.Valid) {
          selectedToRemove = parsed.pages.toSet()
        } else if (expr.isBlank()) {
          selectedToRemove = emptySet()
        }
      },
      pageCount = doc.info.pageCount,
      label = "Pages to remove (e.g. 1-2, 5)",
      showPresets = true,
    )

    PageThumbnailGrid(
      items = gridItems,
      pdfRepository = viewModel.pdfRepository,
      onItemClick = { _, item ->
        val p1 = item.pageIndex0 + 1
        selectedToRemove =
          if (p1 in selectedToRemove) selectedToRemove - p1 else selectedToRemove + p1
        rangeExpr = PageRangeParser.formatCompact(selectedToRemove)
      },
      modifier = Modifier.weight(1f),
    )

    PrimaryButton(
      text = "Remove ${selectedToRemove.size} page(s)",
      onClick = { viewModel.runRemovePages(selectedToRemove) },
      enabled = selectedToRemove.isNotEmpty() && remaining >= 1,
      modifier = Modifier.fillMaxWidth().testTag("execute_remove_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 6. Extract PDF pages (single PDF or separate PDFs in ZIP)
// ---------------------------------------------------------------------------

@Composable
internal fun ExtractPagesOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var selectedPages by remember { mutableStateOf(setOf<Int>()) }
  var rangeExpr by remember { mutableStateOf("") }
  var asSeparateFiles by remember { mutableStateOf(false) }

  val gridItems =
    remember(doc, selectedPages) {
      (0 until doc.info.pageCount).map { p ->
        val p1 = p + 1
        PageGridItem(
          key = "ext_$p",
          renderableFile = doc.renderableFile,
          pageIndex0 = p,
          label = "Page $p1",
          isSelected = p1 in selectedPages,
        )
      }
    }

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    PageRangeInput(
      value = rangeExpr,
      onValueChange = { expr ->
        rangeExpr = expr
        val parsed = PageRangeParser.parse(expr, doc.info.pageCount)
        if (parsed is PageRangeResult.Valid) {
          selectedPages = parsed.pages.toSet()
        } else if (expr.isBlank()) {
          selectedPages = emptySet()
        }
      },
      pageCount = doc.info.pageCount,
      label = "Pages to extract",
    )

    SwitchRow(
      title = "Save each page as a separate PDF (ZIP)",
      checked = asSeparateFiles,
      onCheckedChange = { asSeparateFiles = it },
    )

    PageThumbnailGrid(
      items = gridItems,
      pdfRepository = viewModel.pdfRepository,
      onItemClick = { _, item ->
        val p1 = item.pageIndex0 + 1
        selectedPages = if (p1 in selectedPages) selectedPages - p1 else selectedPages + p1
        rangeExpr = PageRangeParser.formatCompact(selectedPages)
      },
      modifier = Modifier.weight(1f),
    )

    PrimaryButton(
      text = "Extract ${selectedPages.size} page(s)",
      onClick = { viewModel.runExtractPages(selectedPages.sorted(), asSeparateFiles) },
      enabled = selectedPages.isNotEmpty(),
      modifier = Modifier.fillMaxWidth().testTag("execute_extract_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 7. Rotate PDF pages (per-page, selected, or all; 90/180/270; live preview)
// ---------------------------------------------------------------------------

@Composable
internal fun RotatePagesOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  val rotationDeltas = remember(doc) { mutableStateMapOf<Int, Int>() }
  var selectedIndices by remember { mutableStateOf(setOf<Int>()) }

  fun applyDelta(delta: Int, toSelectedOnly: Boolean) {
    val targets =
      if (toSelectedOnly && selectedIndices.isNotEmpty()) selectedIndices
      else (0 until doc.info.pageCount).toSet()
    targets.forEach { idx ->
      rotationDeltas[idx] = ((rotationDeltas[idx] ?: 0) + delta) % 360
    }
  }

  val gridItems =
    remember(doc, rotationDeltas.toMap(), selectedIndices) {
      (0 until doc.info.pageCount).map { p ->
        PageGridItem(
          key = "rot_$p",
          renderableFile = doc.renderableFile,
          pageIndex0 = p,
          label = "Page ${p + 1}",
          rotationDegrees = rotationDeltas[p] ?: 0,
          isSelected = p in selectedIndices,
        )
      }
    }

  Column(
    modifier = Modifier.fillMaxSize(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    Text(
      text =
        if (selectedIndices.isEmpty()) "Rotate all pages (or tap pages to select specific ones)"
        else "Rotating ${selectedIndices.size} selected page(s)",
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )

    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      listOf(90, 180, 270).forEach { deg ->
        TonalButton(
          text = "${deg}°",
          icon = Icons.Rounded.Rotate90DegreesCw,
          onClick = { applyDelta(deg, toSelectedOnly = selectedIndices.isNotEmpty()) },
          modifier = Modifier.weight(1f),
        )
      }
    }

    PageThumbnailGrid(
      items = gridItems,
      pdfRepository = viewModel.pdfRepository,
      onItemClick = { _, item ->
        selectedIndices =
          if (item.pageIndex0 in selectedIndices) selectedIndices - item.pageIndex0
          else selectedIndices + item.pageIndex0
      },
      onRotate = { idx ->
        rotationDeltas[idx] = ((rotationDeltas[idx] ?: 0) + 90) % 360
      },
      modifier = Modifier.weight(1f),
    )

    PrimaryButton(
      text = "Apply rotation",
      onClick = { viewModel.runRotatePages(rotationDeltas.toMap()) },
      enabled = rotationDeltas.values.any { it % 360 != 0 },
      modifier = Modifier.fillMaxWidth().testTag("execute_rotate_button"),
    )
  }
}
