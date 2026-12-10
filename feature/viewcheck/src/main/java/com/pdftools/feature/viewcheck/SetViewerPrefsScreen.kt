package com.pdftools.feature.viewcheck

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.KeyboardType
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.usecase.PdfViewerPreferencesConfig
import com.pdftools.core.pdf.usecase.ViewerDuplexMode
import com.pdftools.core.pdf.usecase.ViewerInitialZoomMode
import com.pdftools.core.pdf.usecase.ViewerPageLayoutPref
import com.pdftools.core.pdf.usecase.ViewerPageModePref
import com.pdftools.core.pdf.usecase.ViewerPrintScaling
import com.pdftools.core.pdf.usecase.ViewerReadingDirection
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.ErrorState
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.LocalOpenInPdfViewer
import com.pdftools.core.ui.components.PdfViewerOpenRequest
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.ToolIconBox
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.launch

/**
 * Tool 6: Set PDF Viewer Preferences (`ToolIds.SET_VIEWER_PREFS`).
 * Loads current ViewerPreferences & OpenAction, allows editing all 15 properties,
 * writes & round-trip verifies them via WorkManager, and offers Live Preview in the built-in viewer.
 */
@Composable
fun SetViewerPrefsScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  viewModel: ViewCheckViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val openInViewer = LocalOpenInPdfViewer.current
  val scope = rememberCoroutineScope()
  val progress by viewModel.workProgress.collectAsStateWithLifecycle()
  val writeResult by viewModel.viewerPrefsResult.collectAsStateWithLifecycle()

  var selectedPdf by remember { mutableStateOf<PickedLocalPdf?>(null) }
  var config by remember { mutableStateOf(PdfViewerPreferencesConfig()) }
  var loadError by remember { mutableStateOf<String?>(null) }
  var openPageInput by remember { mutableStateOf("1") }
  var zoomPctInput by remember { mutableStateOf("100") }
  var copiesInput by remember { mutableStateOf("1") }

  fun applyLoadedPdf(picked: PickedLocalPdf) {
    selectedPdf = picked
    loadError = null
    scope.launch {
      viewModel.loadViewerPreferences(picked)
        .onSuccess { loaded ->
          config = loaded
          openPageInput = loaded.openToPage1Based.toString()
          zoomPctInput = loaded.initialZoomPercent.toString()
          copiesInput = loaded.numCopies.toString()
        }
        .onFailure { err ->
          loadError = err.message ?: "Could not read ViewerPreferences"
        }
    }
  }

  LaunchedEffect(Unit) {
    viewModel.consumePendingHandoffFile()?.let { applyLoadedPdf(it) }
  }

  val pickPdfLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        scope.launch {
          viewModel.copyPickedUri(uri, prefix = "vprefs_").onSuccess { applyLoadedPdf(it) }
        }
      }
    }

  val saveOutputLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/pdf")) { uri: Uri? ->
      val out = writeResult?.outputFile ?: return@rememberLauncherForActivityResult
      if (uri != null) {
        scope.launch {
          viewModel.outputWriter.saveToSafUri(out, uri)
          viewModel.showToast("Saved ${out.name}")
        }
      }
    }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = "Viewer Preferences",
      subtitle = "Set layout, zoom, UI & print defaults",
      leadingGlyph = {
        ToolIconBox(
          tool = tool,
          accentCategory = tool.primaryCategory,
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
        )
      },
      onNavigateBack = onNavigateBack,
      actions = {
        FavoriteStarButton(
          toolTitle = "Viewer Preferences",
          isFavorite = isFavorite,
          onToggleFavorite = onToggleFavorite,
        )
      },
    ) { innerPadding, horizontalPadding ->
      Column(
        modifier =
          Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(
              start = horizontalPadding,
              end = horizontalPadding,
              top = innerPadding.calculateTopPadding() + AppSpacing.md,
              bottom = innerPadding.calculateBottomPadding() + AppSpacing.xxl,
            )
            .testTag("set_viewer_prefs_screen"),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        GlassCard(
          elevation = GlassElevation.RAISED,
          contentPadding = PaddingValues(AppSpacing.lg),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            Text(
              text = selectedPdf?.displayName ?: "No PDF selected yet",
              style = MaterialTheme.typography.titleSmall,
            )
            PrimaryButton(
              text = if (selectedPdf == null) "Select PDF" else "Change PDF",
              icon = Icons.Rounded.FolderOpen,
              categoryAccent = accent,
              onClick = { pickPdfLauncher.launch(arrayOf("application/pdf")) },
              modifier = Modifier.fillMaxWidth().testTag("vprefs_pick_pdf"),
            )
          }
        }

        loadError?.let { err ->
          ErrorState(headline = "Could not load preferences", cause = err, retryLabel = "Dismiss", onRetry = { loadError = null })
        }

        val activePdf = selectedPdf
        if (activePdf != null) {
          SectionHeader(title = "Layout & Initial View", accent = accent)
          GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
              Text("Page layout", style = MaterialTheme.typography.labelLarge)
              Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  ViewerPageLayoutPref.entries.take(2).forEach { opt ->
                    AppChip(label = opt.label, selected = config.pageLayout == opt, onClick = { config = config.copy(pageLayout = opt) })
                  }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  ViewerPageLayoutPref.entries.drop(2).forEach { opt ->
                    AppChip(label = opt.label, selected = config.pageLayout == opt, onClick = { config = config.copy(pageLayout = opt) })
                  }
                }
              }

              Text("Page mode on open", style = MaterialTheme.typography.labelLarge)
              Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  ViewerPageModePref.entries.take(3).forEach { opt ->
                    AppChip(label = opt.label, selected = config.pageMode == opt, onClick = { config = config.copy(pageMode = opt) })
                  }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  ViewerPageModePref.entries.drop(3).forEach { opt ->
                    AppChip(label = opt.label, selected = config.pageMode == opt, onClick = { config = config.copy(pageMode = opt) })
                  }
                }
              }

              Text("Initial zoom", style = MaterialTheme.typography.labelLarge)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                ViewerInitialZoomMode.entries.take(2).forEach { opt ->
                  AppChip(label = opt.label, selected = config.initialZoomMode == opt, onClick = { config = config.copy(initialZoomMode = opt) })
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                ViewerInitialZoomMode.entries.drop(2).forEach { opt ->
                  AppChip(label = opt.label, selected = config.initialZoomMode == opt, onClick = { config = config.copy(initialZoomMode = opt) })
                }
              }

              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = openPageInput,
                  onValueChange = { s ->
                    openPageInput = s.filter { it.isDigit() }
                    val p = openPageInput.toIntOrNull()?.coerceAtLeast(1) ?: 1
                    config = config.copy(openToPage1Based = p)
                  },
                  label = { Text("Open to page") },
                  keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.weight(1f).testTag("vprefs_open_page"),
                )
                if (config.initialZoomMode == ViewerInitialZoomMode.CUSTOM_PERCENT) {
                  OutlinedTextField(
                    value = zoomPctInput,
                    onValueChange = { s ->
                      zoomPctInput = s.filter { it.isDigit() }
                      val z = zoomPctInput.toIntOrNull()?.coerceIn(25, 400) ?: 100
                      config = config.copy(initialZoomPercent = z)
                    },
                    label = { Text("Zoom %") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    singleLine = true,
                    shape = AppShapes.input,
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }

          SectionHeader(title = "Window & UI Flags", accent = accent)
          GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
              PrefToggleRow("Hide toolbar", config.hideToolbar) { config = config.copy(hideToolbar = it) }
              PrefToggleRow("Hide menubar", config.hideMenubar) { config = config.copy(hideMenubar = it) }
              PrefToggleRow("Hide window UI", config.hideWindowUI) { config = config.copy(hideWindowUI = it) }
              PrefToggleRow("Fit window to first page", config.fitWindow) { config = config.copy(fitWindow = it) }
              PrefToggleRow("Center window on screen", config.centerWindow) { config = config.copy(centerWindow = it) }
              PrefToggleRow("Display document title in title bar", config.displayDocTitle) { config = config.copy(displayDocTitle = it) }
            }
          }

          SectionHeader(title = "Reading Direction & Print Defaults", accent = accent)
          GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
              Text("Reading direction", style = MaterialTheme.typography.labelLarge)
              SegmentedControl(
                options = ViewerReadingDirection.entries,
                selected = config.readingDirection,
                onSelect = { config = config.copy(readingDirection = it) },
                labelFor = { it.label },
                testTagPrefix = "vprefs_dir",
              )

              Text("Print scaling", style = MaterialTheme.typography.labelLarge)
              SegmentedControl(
                options = ViewerPrintScaling.entries,
                selected = config.printScaling,
                onSelect = { config = config.copy(printScaling = it) },
                labelFor = { it.label },
                testTagPrefix = "vprefs_scale",
              )

              Text("Duplex mode", style = MaterialTheme.typography.labelLarge)
              Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  ViewerDuplexMode.entries.take(2).forEach { opt ->
                    AppChip(label = opt.label, selected = config.duplex == opt, onClick = { config = config.copy(duplex = opt) })
                  }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  ViewerDuplexMode.entries.drop(2).forEach { opt ->
                    AppChip(label = opt.label, selected = config.duplex == opt, onClick = { config = config.copy(duplex = opt) })
                  }
                }
              }

              OutlinedTextField(
                value = copiesInput,
                onValueChange = { s ->
                  copiesInput = s.filter { it.isDigit() }
                  val c = copiesInput.toIntOrNull()?.coerceIn(1, 99) ?: 1
                  config = config.copy(numCopies = c)
                },
                label = { Text("Default print copies (1-99)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                singleLine = true,
                shape = AppShapes.input,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }

          if (progress.isRunning) {
            LinearProgressIndicator(progress = { progress.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
            Text(progress.statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
          } else {
            PrimaryButton(
              text = "Apply & verify Viewer Preferences",
              icon = Icons.Rounded.Save,
              categoryAccent = accent,
              onClick = { viewModel.saveViewerPreferences(activePdf, config) },
              modifier = Modifier.fillMaxWidth().testTag("vprefs_apply_button"),
            )
          }
        }

        progress.errorMessage?.let { err ->
          ErrorState(headline = "Could not save preferences", cause = err, retryLabel = "Retry", onRetry = {
            selectedPdf?.let { viewModel.saveViewerPreferences(it, config) }
          })
        }

        writeResult?.let { res ->
          GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = BrandEmerald)
                Text(
                  text = if (res.roundTripMatched) "Saved & round-trip verified" else "Saved ViewerPreferences",
                  style = MaterialTheme.typography.titleSmall,
                )
              }
              Text(
                text = "Layout: ${res.verified.pageLayout.label} • Mode: ${res.verified.pageMode.label} • Page ${res.verified.openToPage1Based} • Copies: ${res.verified.numCopies}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              HorizontalDivider()
              PrimaryButton(
                text = "Live preview in PDF Viewer",
                icon = Icons.Rounded.Visibility,
                categoryAccent = accent,
                onClick = {
                  openInViewer?.invoke(
                    PdfViewerOpenRequest(
                      file = res.outputFile,
                      displayName = res.outputFile.name,
                      sourceUri = res.outputFile.absolutePath,
                    )
                  )
                },
                modifier = Modifier.fillMaxWidth().testTag("vprefs_live_preview_button"),
              )
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TonalButton(
                  text = "Save copy",
                  icon = Icons.Rounded.Download,
                  onClick = { saveOutputLauncher.launch(res.outputFile.name) },
                  modifier = Modifier.weight(1f),
                )
                TonalButton(
                  text = "Share",
                  icon = Icons.Rounded.Share,
                  onClick = {
                    val intent = viewModel.outputWriter.createShareIntent(res.outputFile, "application/pdf")
                    runCatching { context.startActivity(Intent.createChooser(intent, "Share PDF")) }
                  },
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }
        }
        Spacer(modifier = Modifier.height(AppSpacing.md))
      }
    }
  }
}

@Composable
private fun PrefToggleRow(
  label: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(label, style = MaterialTheme.typography.bodyMedium, modifier = Modifier.weight(1f))
    Switch(checked = checked, onCheckedChange = onCheckedChange)
  }
}
