package com.pdftools.feature.create

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.convert.WebViewportMode
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageSetupOptionsCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ReorderableList
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlin.math.roundToInt

@Composable
fun WebpageToPdfUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Webpage URL", style = MaterialTheme.typography.titleMedium)
      OutlinedTextField(
        value = state.webpageUrl,
        onValueChange = { viewModel.updateWebpageOptions(url = it) },
        label = { Text("https://example.com") },
        singleLine = true,
        shape = AppShapes.input,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth().testTag("webpage_url_input"),
      )

      Text(
        text = "Viewport layout",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      SegmentedControl(
        options = WebViewportMode.entries,
        selected = state.webViewportMode,
        onSelect = { viewModel.updateWebpageOptions(viewport = it) },
        labelFor = { it.label },
        testTagPrefix = "webpage_viewport",
      )

      SwitchRow(
        title = "Include background graphics",
        subtitle = "Keep CSS background colors and images when printing",
        checked = state.webIncludeBackground,
        onCheckedChange = { viewModel.updateWebpageOptions(includeBg = it) },
      )

      SwitchRow(
        title = "Remove cookie banners & sticky ads",
        subtitle = "Best-effort cleanup before paginated PDF printing",
        checked = state.webRemoveCookieBanners,
        onCheckedChange = { viewModel.updateWebpageOptions(removeCookies = it) },
      )

      SliderRow(
        label = "Wait for dynamic content",
        value = state.webWaitSeconds.toFloat(),
        valueRange = 0f..8f,
        steps = 7,
        onValueChange = { viewModel.updateWebpageOptions(waitSeconds = it.roundToInt()) },
        valueLabel = "${state.webWaitSeconds}s",
      )
    }

    PageSetupOptionsCard(
      config = state.pageSetup,
      onConfigChange = viewModel::updatePageSetup,
      accent = accent,
      showFitMode = false,
      showImageQuality = false,
      showPageNumbersToggle = false,
    )

    state.statusError?.let {
      Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Print Webpage to PDF",
      icon = Icons.Rounded.Language,
      onClick = viewModel::executeWebpageToPdf,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("webpage_convert_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun ImagesToPdfUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  var croppingIndex by remember { mutableStateOf<Int?>(null) }

  val photoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
      if (uris.isNotEmpty()) viewModel.onFilesPicked(uris)
    }
  val filePicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isNotEmpty()) viewModel.onFilesPicked(uris)
    }

  croppingIndex?.let { idx ->
    val item = state.imageItems.getOrNull(idx)
    if (item != null) {
      var marginPct by remember(item.id) { mutableFloatStateOf(item.cropLeft) }
      AlertDialog(
        onDismissRequest = { croppingIndex = null },
        title = { Text("Crop ${item.displayName}") },
        text = {
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Text("Trim edges uniformly from all sides before placing on the PDF page.", style = MaterialTheme.typography.bodySmall)
            SliderRow(
              label = "Edge trim",
              value = marginPct,
              valueRange = 0f..0.3f,
              onValueChange = { marginPct = it },
              valueLabel = "${(marginPct * 100).roundToInt()}%",
            )
          }
        },
        confirmButton = {
          TextButton(
            onClick = {
              viewModel.updateImageItemCrop(idx, marginPct, marginPct, 1f - marginPct, 1f - marginPct)
              croppingIndex = null
            }
          ) { Text("Apply") }
        },
        dismissButton = {
          TextButton(onClick = { croppingIndex = null }) { Text("Cancel") }
        },
      )
    }
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Add images", style = MaterialTheme.typography.titleMedium)
      Text(
        text = "Supports JPG, PNG, WEBP, HEIC, SVG, multi-page TIFF, and GIF. Drag to reorder, rotate, or trim each image.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        TonalButton(
          text = "Photo Picker",
          icon = Icons.Rounded.PhotoLibrary,
          onClick = { photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
          modifier = Modifier.weight(1f).testTag("images_pick_photos_button"),
        )
        TonalButton(
          text = "SVG / TIFF / Files",
          icon = Icons.Rounded.UploadFile,
          onClick = { filePicker.launch(arrayOf("image/*", "image/svg+xml", "image/tiff", "image/heic", "image/webp")) },
          modifier = Modifier.weight(1f).testTag("images_pick_files_button"),
        )
      }

      if (state.imageItems.isNotEmpty()) {
        ReorderableList(
          items = state.imageItems,
          keySelector = { it.id },
          onMove = viewModel::moveSelectedFile,
          onRemove = viewModel::removeSelectedFile,
        ) { idx, item ->
          Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
          ) {
            Column(modifier = Modifier.weight(1f)) {
              Text(item.displayName, style = MaterialTheme.typography.titleSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
              Text(
                text = "${formatFileSize(item.sizeBytes)} • ${item.rotationDegrees}°" +
                  if (item.cropLeft > 0.01f) " • Cropped" else "",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
            Row {
              IconButton(onClick = { viewModel.rotateImageItem(idx) }) {
                Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate image 90 degrees")
              }
              IconButton(onClick = { croppingIndex = idx }) {
                Icon(Icons.Rounded.Crop, contentDescription = "Crop image")
              }
            }
          }
        }
      }
    }

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Images per page", style = MaterialTheme.typography.titleMedium)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        listOf(1, 2, 4, 6, 9).forEach { count ->
          AppChip(
            label = if (count == 1) "1 per page" else "$count grid",
            selected = state.imagesPerPage == count,
            onClick = { viewModel.setImagesPerPage(count) },
            accent = accent,
            modifier = Modifier.testTag("images_per_page_$count"),
          )
        }
      }
    }

    PageSetupOptionsCard(
      config = state.pageSetup,
      onConfigChange = viewModel::updatePageSetup,
      accent = accent,
      showFitMode = true,
      showImageQuality = true,
      showPageNumbersToggle = true,
    )

    state.statusError?.let {
      Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Create PDF (${state.imageItems.size} images)",
      icon = Icons.Rounded.PictureAsPdf,
      enabled = state.imageItems.isNotEmpty(),
      onClick = viewModel::executeImagesToPdf,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("images_to_pdf_submit_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
