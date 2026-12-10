package com.pdftools.feature.organize

import android.graphics.Bitmap
import android.print.PrintAttributes
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import com.pdftools.core.pdf.PdfFilePrintDocumentAdapter
import com.pdftools.core.pdf.usecase.BookletBinding
import com.pdftools.core.pdf.usecase.CreateBookletUseCase
import com.pdftools.core.pdf.usecase.HalveDirection
import com.pdftools.core.pdf.usecase.HalveReadingOrder
import com.pdftools.core.pdf.usecase.NupReadingOrder
import com.pdftools.core.pdf.usecase.SheetOrientation
import com.pdftools.core.pdf.usecase.SheetPageSize
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.Stepper
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfPaperWhite

// ---------------------------------------------------------------------------
// 8. Pages per sheet (N-up)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PagesPerSheetOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var nUp by remember { mutableIntStateOf(4) }
  var pageSize by remember { mutableStateOf(SheetPageSize.A4) }
  var orientation by remember { mutableStateOf(SheetOrientation.LANDSCAPE) }
  var drawBorder by remember { mutableStateOf(true) }
  var marginPt by remember { mutableFloatStateOf(18f) }
  var readingOrder by remember { mutableStateOf(NupReadingOrder.HORIZONTAL_LTR) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      SectionHeader(title = "Sheet layout")
      Text("Pages per sheet", style = MaterialTheme.typography.titleSmall)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        listOf(2, 4, 6, 9, 16).forEach { count ->
          AppChip(label = "$count-up", selected = nUp == count, onClick = { nUp = count })
        }
      }

      Text("Output page size", style = MaterialTheme.typography.titleSmall)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        SheetPageSize.entries.forEach { size ->
          AppChip(label = size.label, selected = pageSize == size, onClick = { pageSize = size })
        }
      }

      Text("Orientation", style = MaterialTheme.typography.titleSmall)
      SegmentedControl(
        options = SheetOrientation.entries,
        selected = orientation,
        onSelect = { orientation = it },
        labelFor = { it.name.lowercase().replaceFirstChar(Char::uppercaseChar) },
        testTagPrefix = "nup_orient",
      )

      Text("Reading order", style = MaterialTheme.typography.titleSmall)
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        val orderLabels = listOf(
          NupReadingOrder.HORIZONTAL_LTR to "Left → Right",
          NupReadingOrder.HORIZONTAL_RTL to "Right → Left",
          NupReadingOrder.VERTICAL_LTR to "Top → Bottom (L→R)",
          NupReadingOrder.VERTICAL_RTL to "Top → Bottom (R→L)",
        )
        orderLabels.forEach { (ord, label) ->
          AppChip(label = label, selected = readingOrder == ord, onClick = { readingOrder = ord })
        }
      }

      SwitchRow(
        title = "Draw cell borders",
        checked = drawBorder,
        onCheckedChange = { drawBorder = it },
      )

      SliderRow(
        label = "Margin",
        value = marginPt,
        valueRange = 0f..48f,
        onValueChange = { marginPt = it },
        valueLabel = "${marginPt.toInt()} pt",
      )
    }

    PrimaryButton(
      text = "Create $nUp-up PDF (${doc.info.pageCount} pages)",
      onClick = { viewModel.runPagesPerSheet(nUp, pageSize, orientation, drawBorder, marginPt, readingOrder) },
      modifier = Modifier.fillMaxWidth().testTag("execute_nup_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 9. Print PDF (Android PrintManager + PrintDocumentAdapter)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PrintPdfOptionsUi(doc: LoadedPdfDocument) {
  val context = LocalContext.current
  var duplexMode by remember { mutableIntStateOf(PrintAttributes.DUPLEX_MODE_NONE) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.RAISED) {
      Text(doc.info.displayName, style = MaterialTheme.typography.headlineSmall)
      Text("${doc.info.pageCount} page(s) ready for Android Print Service", style = MaterialTheme.typography.bodyMedium)
      Text(
        "Select page ranges, number of copies, paper size, and duplex options in the Android system print dialog.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    GlassCard(elevation = GlassElevation.FLAT) {
      Text("Default duplex hint", style = MaterialTheme.typography.titleSmall)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        listOf(
          PrintAttributes.DUPLEX_MODE_NONE to "Single-sided",
          PrintAttributes.DUPLEX_MODE_LONG_EDGE to "Duplex (long edge)",
          PrintAttributes.DUPLEX_MODE_SHORT_EDGE to "Duplex (short edge)",
        ).forEach { (mode, label) ->
          AppChip(label = label, selected = duplexMode == mode, onClick = { duplexMode = mode })
        }
      }
    }

    PrimaryButton(
      text = "Open system Print dialog",
      icon = Icons.Rounded.Print,
      onClick = {
        PdfFilePrintDocumentAdapter.printFile(
          context = context,
          pdfFile = doc.info.tempFile,
          jobName = doc.info.displayName,
          password = doc.password,
          duplexMode = duplexMode,
        )
      },
      modifier = Modifier.fillMaxWidth().testTag("execute_print_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 10. Create Booklet (duplex saddle-stitch imposition)
// ---------------------------------------------------------------------------

@Composable
internal fun BookletOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var binding by remember { mutableStateOf(BookletBinding.LEFT) }
  var sheetSize by remember { mutableStateOf(SheetPageSize.A4) }

  val spreads = remember(doc.info.pageCount, binding) {
    CreateBookletUseCase.computeBookletSpreads(doc.info.pageCount.coerceAtLeast(1), binding)
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      Text("Binding edge", style = MaterialTheme.typography.titleSmall)
      SegmentedControl(
        options = listOf(BookletBinding.LEFT, BookletBinding.RIGHT),
        selected = binding,
        onSelect = { binding = it },
        labelFor = { if (it == BookletBinding.LEFT) "Left (LTR)" else "Right (RTL)" },
        testTagPrefix = "booklet_binding",
      )

      Text("Print sheet size (landscape)", style = MaterialTheme.typography.titleSmall)
      SegmentedControl(
        options = listOf(SheetPageSize.A4, SheetPageSize.LETTER, SheetPageSize.A3),
        selected = sheetSize,
        onSelect = { sheetSize = it },
        labelFor = { it.label },
        testTagPrefix = "booklet_size",
      )
    }

    GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg)) {
      val padded = spreads.size * 2
      Text(
        "Imposition preview (${doc.info.pageCount} pages → padded to $padded, ${spreads.size / 2} duplex sheet(s))",
        style = MaterialTheme.typography.titleSmall,
      )
      spreads.take(6).forEachIndexed { idx, sp ->
        val side = if (idx % 2 == 0) "Sheet ${idx / 2 + 1} Front" else "Sheet ${idx / 2 + 1} Back"
        Text(
          text = "$side: [ ${sp.leftPageOneBased ?: "Blank"} | ${sp.rightPageOneBased ?: "Blank"} ]",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      if (spreads.size > 6) {
        Text("… +${spreads.size - 6} more sides", style = MaterialTheme.typography.labelSmall)
      }
    }

    PrimaryButton(
      text = "Create booklet PDF",
      onClick = { viewModel.runCreateBooklet(binding, sheetSize) },
      modifier = Modifier.fillMaxWidth().testTag("execute_booklet_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 11. Print PDF as Poster (with live tiling grid preview)
// ---------------------------------------------------------------------------

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PosterOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var columns by remember { mutableIntStateOf(2) }
  var rows by remember { mutableIntStateOf(2) }
  var overlapMm by remember { mutableFloatStateOf(5f) }
  var addCropMarks by remember { mutableStateOf(true) }
  var tileSize by remember { mutableStateOf(SheetPageSize.A4) }

  var previewBitmap by remember(doc.renderableFile) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(doc.renderableFile) {
    previewBitmap = viewModel.pdfRepository.renderPageThumbnail(doc.renderableFile, 0, targetWidthPx = 420)
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      Text("Tiling preset", style = MaterialTheme.typography.titleSmall)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        listOf("2×2" to (2 to 2), "3×3" to (3 to 3), "2×3" to (2 to 3), "4×4" to (4 to 4)).forEach { (label, pair) ->
          AppChip(
            label = label,
            selected = columns == pair.first && rows == pair.second,
            onClick = {
              columns = pair.first
              rows = pair.second
            },
          )
        }
      }

      Stepper(label = "Columns", value = columns, range = 1..6, onValueChange = { columns = it })
      Stepper(label = "Rows", value = rows, range = 1..6, onValueChange = { rows = it })
    }

    // Live visual tiling preview
    Surface(
      shape = AppShapes.card,
      color = PdfPaperWhite,
      border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
      shadowElevation = GlassElevation.RAISED.shadowDp,
      modifier = Modifier.fillMaxWidth().height(AppSpacing.huge * 4 + AppSpacing.md),
    ) {
      Box(contentAlignment = Alignment.Center, modifier = Modifier.fillMaxSize().padding(AppSpacing.sm)) {
        Box(modifier = Modifier.aspectRatio(0.75f).fillMaxSize().clip(AppShapes.input).background(PdfPaperWhite)) {
          previewBitmap?.let { bmp ->
            if (!bmp.isRecycled) {
              Image(
                bitmap = bmp.asImageBitmap(),
                contentDescription = "Poster tiling preview",
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize(),
              )
            }
          }
          val gridColor = MaterialTheme.colorScheme.primary
          Canvas(modifier = Modifier.fillMaxSize()) {
            val dash = PathEffect.dashPathEffect(floatArrayOf(10f, 6f))
            for (c in 1 until columns) {
              val x = size.width * c / columns
              drawLine(gridColor, Offset(x, 0f), Offset(x, size.height), strokeWidth = 3f, pathEffect = dash)
            }
            for (r in 1 until rows) {
              val y = size.height * r / rows
              drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 3f, pathEffect = dash)
            }
          }
        }
      }
    }

    GlassCard(elevation = GlassElevation.FLAT) {
      SliderRow(
        label = "Tile overlap",
        value = overlapMm,
        valueRange = 0f..20f,
        onValueChange = { overlapMm = it },
        valueLabel = "${overlapMm.toInt()} mm",
      )
      SwitchRow(
        title = "Add alignment crop marks",
        checked = addCropMarks,
        onCheckedChange = { addCropMarks = it },
      )
    }

    PrimaryButton(
      text = "Generate ${columns * rows * doc.info.pageCount} poster tile(s)",
      onClick = { viewModel.runPrintPoster(columns, rows, overlapMm * 2.8346f, addCropMarks, tileSize) },
      modifier = Modifier.fillMaxWidth().testTag("execute_poster_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 12. Halve PDF pages (vertical/horizontal split + RTL reading order)
// ---------------------------------------------------------------------------

@Composable
internal fun HalvePagesOptionsUi(doc: LoadedPdfDocument, viewModel: OrganizeViewModel) {
  var direction by remember { mutableStateOf(HalveDirection.VERTICAL) }
  var readingOrder by remember { mutableStateOf(HalveReadingOrder.LEFT_TO_RIGHT) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      Text("Split direction", style = MaterialTheme.typography.titleSmall)
      SegmentedControl(
        options = listOf(HalveDirection.VERTICAL, HalveDirection.HORIZONTAL),
        selected = direction,
        onSelect = { next ->
          direction = next
          readingOrder =
            if (next == HalveDirection.VERTICAL) HalveReadingOrder.LEFT_TO_RIGHT
            else HalveReadingOrder.TOP_TO_BOTTOM
        },
        labelFor = { if (it == HalveDirection.VERTICAL) "Vertical (L / R)" else "Horizontal (T / B)" },
        testTagPrefix = "halve_dir",
      )

      Text("Reading order", style = MaterialTheme.typography.titleSmall)
      if (direction == HalveDirection.VERTICAL) {
        SegmentedControl(
          options = listOf(HalveReadingOrder.LEFT_TO_RIGHT, HalveReadingOrder.RIGHT_TO_LEFT),
          selected = readingOrder,
          onSelect = { readingOrder = it },
          labelFor = { if (it == HalveReadingOrder.LEFT_TO_RIGHT) "Left → Right" else "Right → Left (RTL)" },
          testTagPrefix = "halve_order_v",
        )
      } else {
        SegmentedControl(
          options = listOf(HalveReadingOrder.TOP_TO_BOTTOM, HalveReadingOrder.BOTTOM_TO_TOP),
          selected = readingOrder,
          onSelect = { readingOrder = it },
          labelFor = { if (it == HalveReadingOrder.TOP_TO_BOTTOM) "Top → Bottom" else "Bottom → Top" },
          testTagPrefix = "halve_order_h",
        )
      }
    }

    PrimaryButton(
      text = "Halve ${doc.info.pageCount} page(s) → ${doc.info.pageCount * 2} pages",
      onClick = { viewModel.runHalvePages(direction, readingOrder) },
      modifier = Modifier.fillMaxWidth().testTag("execute_halve_button"),
    )
  }
}
