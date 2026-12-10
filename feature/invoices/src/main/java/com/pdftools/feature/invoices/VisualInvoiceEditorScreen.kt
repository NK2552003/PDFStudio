package com.pdftools.feature.invoices

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Preview
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import com.pdftools.core.invoice.data.InvoiceRepository
import com.pdftools.core.invoice.engine.MoneyMath
import com.pdftools.core.invoice.model.InvoiceDocument
import com.pdftools.core.invoice.model.VisualBlockType
import com.pdftools.core.invoice.model.VisualInvoiceBlock
import com.pdftools.core.invoice.model.VisualInvoiceTemplate
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.StickyBottomActionBar
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfPaperDarkInk
import com.pdftools.core.ui.theme.PdfPaperWhite
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Tool 2: Create Invoice Visually — Drag-and-drop A4 block layout designer with snapping,
 * alignment guides, live sample-invoice data binding, items-table column controls, Room storage,
 * and JSON template import/export.
 */
@Composable
fun VisualInvoiceEditorScreen(
  uiState: InvoicesUiState,
  savedTemplates: List<VisualInvoiceTemplate>,
  viewModel: InvoicesViewModel,
  onNavigateBack: () -> Unit,
) {
  val template = uiState.activeVisualTemplate
  val sampleDoc = remember(uiState.visualSampleIndianGst) {
    InvoiceRepository.createSampleInvoice(indianGst = uiState.visualSampleIndianGst)
  }
  var selectedBlockId by remember(template.id) { mutableStateOf(template.blocks.firstOrNull()?.id) }
  var guideX by remember { mutableStateOf<Float?>(null) }
  var guideY by remember { mutableStateOf<Float?>(null) }

  val exportJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
    if (uri != null) viewModel.exportVisualTemplateToUri(uri)
  }
  val importJsonLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
    if (uri != null) viewModel.importVisualTemplateFromUri(uri)
  }

  val selectedBlock = template.blocks.firstOrNull { it.id == selectedBlockId }

  ScreenScaffold(
    title = "Visual Invoice Designer",
    subtitle = "${template.name} · ${template.blocks.size} blocks",
    onNavigateBack = onNavigateBack,
    actions = {
      IconButton(
        onClick = { viewModel.previewVisualTemplatePdf() },
        modifier = Modifier.testTag("visual_preview_pdf_button"),
      ) {
        Icon(Icons.Rounded.Preview, contentDescription = "Preview Visual PDF")
      }
      IconButton(
        onClick = { viewModel.saveActiveVisualTemplate() },
        modifier = Modifier.testTag("visual_save_template_button"),
      ) {
        Icon(Icons.Rounded.Save, contentDescription = "Save Visual Template")
      }
    },
    bottomBar = {
      StickyBottomActionBar {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          TonalButton(
            text = "Preview PDF",
            icon = Icons.Rounded.Preview,
            onClick = { viewModel.previewVisualTemplatePdf() },
            modifier = Modifier.weight(1f),
          )
          PrimaryButton(
            text = "Use in Create Invoice",
            icon = Icons.Rounded.Check,
            onClick = { viewModel.applyVisualTemplateToInvoice(template) },
            modifier = Modifier.weight(1.3f).testTag("apply_visual_template_button"),
          )
        }
      }
    },
  ) { padding, horizontalPadding ->
    LazyColumn(
      modifier = Modifier.fillMaxSize().padding(padding),
      contentPadding = PaddingValues(
        start = horizontalPadding,
        end = horizontalPadding,
        top = AppSpacing.md,
        bottom = AppSpacing.huge,
      ),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      // Template name + live sample toggle + saved templates
      item {
        GlassCard(elevation = GlassElevation.RAISED) {
          OutlinedTextField(
            value = template.name,
            onValueChange = { v -> viewModel.updateVisualTemplate { it.copy(name = v) } },
            label = { Text("Template Name") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().testTag("visual_template_name_input"),
          )
          Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            AppChip(
              label = if (uiState.visualSampleIndianGst) "Live Sample: India GST" else "Live Sample: EU VAT",
              selected = true,
              onClick = { viewModel.toggleVisualSampleRegime() },
            )
            TonalButton(
              text = "Export JSON",
              icon = Icons.Rounded.Download,
              onClick = { exportJsonLauncher.launch("${template.name.replace(" ", "_")}.json") },
              modifier = Modifier.weight(1f),
            )
            TonalButton(
              text = "Import",
              icon = Icons.Rounded.FolderOpen,
              onClick = { importJsonLauncher.launch(arrayOf("application/json", "*/*")) },
            )
          }
          if (savedTemplates.isNotEmpty()) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              items(savedTemplates) { saved ->
                AppChip(
                  label = saved.name,
                  selected = saved.id == template.id,
                  onClick = { viewModel.loadVisualTemplate(saved) },
                )
              }
            }
          }
        }
      }

      // Interactive A4 Page Canvas with drag-to-move, magnetic snapping & alignment guides
      item {
        GlassCard(elevation = GlassElevation.FLOATING, contentPadding = PaddingValues(AppSpacing.sm)) {
          Text(
            text = "Drag any block to reposition (auto-snaps to grid & neighbor edges)",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          BoxWithConstraints(
            modifier = Modifier
              .fillMaxWidth()
              .aspectRatio(210f / 297f)
              .clip(AppShapes.input)
              .background(PdfPaperWhite)
              .border(AppSpacing.hairline, MaterialTheme.colorScheme.outline, AppShapes.input)
              .testTag("visual_invoice_canvas"),
          ) {
            val density = LocalDensity.current
            val canvasWidthPx = with(density) { maxWidth.toPx() }.coerceAtLeast(1f)
            val canvasHeightPx = with(density) { maxHeight.toPx() }.coerceAtLeast(1f)
            val guideColor = MaterialTheme.colorScheme.primary
            val gridColor = MaterialTheme.colorScheme.outline.copy(alpha = 0.2f)

            // Subtle dot/line grid + dynamic alignment snap guides
            Canvas(modifier = Modifier.fillMaxSize()) {
              val step = template.snapGridFraction.coerceIn(0.01f, 0.1f) * 2f
              var gx = step
              while (gx < 1f) {
                drawLine(gridColor, Offset(size.width * gx, 0f), Offset(size.width * gx, size.height), strokeWidth = 1f)
                gx += step
              }
              guideX?.let { x ->
                drawLine(guideColor, Offset(size.width * x, 0f), Offset(size.width * x, size.height), strokeWidth = 2.5f)
              }
              guideY?.let { y ->
                drawLine(guideColor, Offset(0f, size.height * y), Offset(size.width, size.height * y), strokeWidth = 2.5f)
              }
            }

            template.blocks.forEach { block ->
              val isSelected = block.id == selectedBlockId
              val xPx = (block.xFraction * canvasWidthPx).roundToInt()
              val yPx = (block.yFraction * canvasHeightPx).roundToInt()
              val wDp = with(density) { (block.widthFraction * canvasWidthPx).toDp() }
              val hDp = with(density) { (block.heightFraction * canvasHeightPx).toDp() }

              Box(
                modifier = Modifier
                  .offset { IntOffset(xPx, yPx) }
                  .size(width = wDp, height = hDp)
                  .clip(AppShapes.badge)
                  .background(
                    if (isSelected) MaterialTheme.colorScheme.primary.copy(alpha = 0.10f)
                    else PdfPaperWhite.copy(alpha = 0.92f)
                  )
                  .border(
                    width = if (isSelected) AppSpacing.stroke else AppSpacing.hairline,
                    color = if (isSelected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline.copy(alpha = 0.6f),
                    shape = AppShapes.badge,
                  )
                  .pointerInput(block.id, template.blocks) {
                    detectDragGestures(
                      onDragStart = { selectedBlockId = block.id },
                      onDragEnd = {
                        guideX = null
                        guideY = null
                      },
                      onDragCancel = {
                        guideX = null
                        guideY = null
                      },
                      onDrag = { change, dragAmount ->
                        change.consume()
                        val dxFrac = dragAmount.x / canvasWidthPx
                        val dyFrac = dragAmount.y / canvasHeightPx
                        viewModel.updateVisualTemplate { cur ->
                          val current = cur.blocks.firstOrNull { it.id == block.id } ?: return@updateVisualTemplate cur
                          var nx = (current.xFraction + dxFrac).coerceIn(0.02f, (0.98f - current.widthFraction).coerceAtLeast(0.02f))
                          var ny = (current.yFraction + dyFrac).coerceIn(0.02f, (0.98f - current.heightFraction).coerceAtLeast(0.02f))

                          // Magnetic snap to grid & sibling edges
                          val snapStep = cur.snapGridFraction.coerceIn(0.01f, 0.05f)
                          val snappedGridX = (nx / snapStep).roundToInt() * snapStep
                          val snappedGridY = (ny / snapStep).roundToInt() * snapStep
                          if (abs(nx - snappedGridX) < 0.008f) nx = snappedGridX
                          if (abs(ny - snappedGridY) < 0.008f) ny = snappedGridY

                          var matchedX: Float? = null
                          var matchedY: Float? = null
                          cur.blocks.filter { it.id != block.id }.forEach { other ->
                            if (abs(nx - other.xFraction) < 0.012f) {
                              nx = other.xFraction
                              matchedX = other.xFraction
                            }
                            if (abs(ny - other.yFraction) < 0.012f) {
                              ny = other.yFraction
                              matchedY = other.yFraction
                            }
                          }
                          guideX = matchedX
                          guideY = matchedY
                          cur.copy(
                            blocks = cur.blocks.map { b ->
                              if (b.id == block.id) b.copy(xFraction = nx, yFraction = ny) else b
                            }
                          )
                        }
                      },
                    )
                  }
                  .clickable { selectedBlockId = block.id }
                  .padding(AppSpacing.xs),
              ) {
                Text(
                  text = previewSnippetForBlock(block, sampleDoc),
                  style = MaterialTheme.typography.labelSmall.copy(
                    fontWeight = if (block.bold || block.type == VisualBlockType.TOTALS) FontWeight.SemiBold else FontWeight.Normal,
                  ),
                  color = PdfPaperDarkInk,
                  maxLines = 4,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
      }

      // Add Block Palette
      item {
        GlassCard {
          SectionHeader(title = "Add Block")
          LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            items(VisualBlockType.entries) { blockType ->
              AppChip(
                label = "+ ${blockType.label}",
                selected = false,
                leadingIcon = Icons.Rounded.Add,
                onClick = {
                  val newBlock = VisualInvoiceBlock(
                    id = "blk_${UUID.randomUUID().toString().take(8)}",
                    type = blockType,
                    xFraction = 0.08f,
                    yFraction = 0.45f,
                    widthFraction = if (blockType == VisualBlockType.ITEMS_TABLE || blockType == VisualBlockType.DIVIDER_LINE) 0.84f else 0.36f,
                    heightFraction = if (blockType == VisualBlockType.DIVIDER_LINE) 0.015f else 0.12f,
                    title = blockType.label,
                    customText = if (blockType == VisualBlockType.FREE_TEXT) "Custom text block" else "",
                    showBorder = blockType == VisualBlockType.ITEMS_TABLE || blockType == VisualBlockType.TOTALS,
                  )
                  viewModel.updateVisualTemplate { it.copy(blocks = it.blocks + newBlock) }
                  selectedBlockId = newBlock.id
                },
              )
            }
          }
        }
      }

      // Selected Block Inspector (Resize, Font, Alignment, Border, Items Table Columns)
      if (selectedBlock != null) {
        item {
          GlassCard(elevation = GlassElevation.RAISED) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(
                text = "Block: ${selectedBlock.type.label}",
                style = MaterialTheme.typography.titleMedium,
              )
              IconButton(
                onClick = {
                  viewModel.updateVisualTemplate { t -> t.copy(blocks = t.blocks.filterNot { it.id == selectedBlock.id }) }
                  selectedBlockId = null
                },
              ) {
                Icon(Icons.Rounded.Delete, contentDescription = "Delete block")
              }
            }

            if (selectedBlock.type == VisualBlockType.FREE_TEXT) {
              OutlinedTextField(
                value = selectedBlock.customText,
                onValueChange = { txt ->
                  viewModel.updateVisualTemplate { t ->
                    t.copy(blocks = t.blocks.map { if (it.id == selectedBlock.id) it.copy(customText = txt) else it })
                  }
                },
                label = { Text("Free Text Content") },
                modifier = Modifier.fillMaxWidth(),
              )
            }

            SliderRow(
              label = "Width",
              value = selectedBlock.widthFraction,
              valueRange = 0.10f..0.94f,
              valueLabel = "${(selectedBlock.widthFraction * 100).roundToInt()}%",
              onValueChange = { w ->
                viewModel.updateVisualTemplate { t ->
                  t.copy(blocks = t.blocks.map { if (it.id == selectedBlock.id) it.copy(widthFraction = w) else it })
                }
              },
            )
            SliderRow(
              label = "Height",
              value = selectedBlock.heightFraction,
              valueRange = 0.01f..0.55f,
              valueLabel = "${(selectedBlock.heightFraction * 100).roundToInt()}%",
              onValueChange = { h ->
                viewModel.updateVisualTemplate { t ->
                  t.copy(blocks = t.blocks.map { if (it.id == selectedBlock.id) it.copy(heightFraction = h) else it })
                }
              },
            )
            SliderRow(
              label = "Font Size",
              value = selectedBlock.fontSizePt,
              valueRange = 7f..18f,
              valueLabel = "${selectedBlock.fontSizePt.roundToInt()} pt",
              onValueChange = { pt ->
                viewModel.updateVisualTemplate { t ->
                  t.copy(blocks = t.blocks.map { if (it.id == selectedBlock.id) it.copy(fontSizePt = pt) else it })
                }
              },
            )

            SegmentedControl(
              options = listOf("LEFT", "CENTER", "RIGHT"),
              selected = selectedBlock.align,
              onSelect = { a ->
                viewModel.updateVisualTemplate { t ->
                  t.copy(blocks = t.blocks.map { if (it.id == selectedBlock.id) it.copy(align = a) else it })
                }
              },
              labelFor = { it },
              testTagPrefix = "block_align",
            )

            SwitchRow(
              title = "Bold Typography",
              checked = selectedBlock.bold,
              onCheckedChange = { b ->
                viewModel.updateVisualTemplate { t ->
                  t.copy(blocks = t.blocks.map { if (it.id == selectedBlock.id) it.copy(bold = b) else it })
                }
              },
            )
            SwitchRow(
              title = "Show Border Box",
              checked = selectedBlock.showBorder,
              onCheckedChange = { b ->
                viewModel.updateVisualTemplate { t ->
                  t.copy(blocks = t.blocks.map { if (it.id == selectedBlock.id) it.copy(showBorder = b) else it })
                }
              },
            )

            // Items Table Column Configuration
            if (selectedBlock.type == VisualBlockType.ITEMS_TABLE) {
              SectionHeader(title = "Table Columns")
              LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                items(selectedBlock.tableColumns) { col ->
                  AppChip(
                    label = col.label,
                    selected = col.visible,
                    onClick = {
                      viewModel.updateVisualTemplate { t ->
                        t.copy(
                          blocks = t.blocks.map { blk ->
                            if (blk.id == selectedBlock.id) {
                              blk.copy(
                                tableColumns = blk.tableColumns.map { c ->
                                  if (c.key == col.key) c.copy(visible = !c.visible) else c
                                }
                              )
                            } else blk
                          }
                        )
                      }
                    },
                  )
                }
              }
            }
          }
        }
      }
    }
  }
}

private fun previewSnippetForBlock(block: VisualInvoiceBlock, sample: InvoiceDocument): String =
  when (block.type) {
    VisualBlockType.LOGO -> "[LOGO] ${sample.seller.name.take(18)}"
    VisualBlockType.SELLER -> "FROM:\n${sample.seller.name}\n${sample.seller.address.city}"
    VisualBlockType.BUYER -> "BILL TO:\n${sample.buyer.name}\n${sample.buyer.address.city}"
    VisualBlockType.META_TABLE -> "${sample.type.label}\n#${sample.invoiceNumber}\nDate: ${sample.issueDate}"
    VisualBlockType.ITEMS_TABLE -> {
      val cols = block.tableColumns.filter { it.visible }.joinToString(" | ") { it.label }
      val first = sample.lineItems.firstOrNull()?.name ?: "Sample Item"
      "$cols\n1. $first (${sample.lineItems.size} items)"
    }
    VisualBlockType.TOTALS -> "Net: ${MoneyMath.formatAmount(sample.totals.netTotal, sample.currencyCode)}\nTOTAL: ${MoneyMath.formatAmount(sample.totals.grossTotal, sample.currencyCode)}"
    VisualBlockType.PAYMENT_INFO -> "BANK / PAYMENT\n${sample.payment.bankDetails.iban.ifBlank { sample.payment.bankDetails.ifscCode }}"
    VisualBlockType.UPI_QR -> "[UPI QR]\n${sample.payment.bankDetails.upiId.ifBlank { "upi://pay" }}"
    VisualBlockType.NOTES -> "Notes: ${sample.notes.take(40)}"
    VisualBlockType.FOOTER -> sample.footer.ifBlank { "Footer" }
    VisualBlockType.FREE_TEXT -> block.customText.ifBlank { "Free Text" }
    VisualBlockType.IMAGE -> "[Image Block]"
    VisualBlockType.DIVIDER_LINE -> "────────────"
  }
