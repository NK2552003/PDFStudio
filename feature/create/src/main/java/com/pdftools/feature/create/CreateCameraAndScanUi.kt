package com.pdftools.feature.create

import android.Manifest
import android.app.Activity
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageCapture
import androidx.camera.core.ImageCaptureException
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.CameraAlt
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.DocumentScanner
import androidx.compose.material.icons.rounded.PhotoLibrary
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.RotateRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.LocalLifecycleOwner
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ocr.MlKitDocumentScannerHelper
import com.pdftools.core.ocr.ScanFilter
import com.pdftools.core.ocr.ScanProcessOptions
import com.pdftools.core.ocr.ScanQuad
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageSetupOptionsCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ReorderableList
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import kotlin.math.hypot

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun CameraToPdfUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  var showCameraXCapture by remember { mutableStateOf(false) }
  var scannerNotice by remember { mutableStateOf<String?>(null) }

  val mlKitLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.StartIntentSenderForResult()) { result ->
      if (result.resultCode == Activity.RESULT_OK) {
        val uris = MlKitDocumentScannerHelper.parseScannedImageUris(result.data)
        if (uris.isNotEmpty()) viewModel.addScannedImageUris(uris)
      }
    }

  val cameraPermissionLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
      if (granted) {
        showCameraXCapture = true
        scannerNotice = null
      } else {
        scannerNotice = "Camera permission denied. You can still import photos from your gallery."
      }
    }

  val galleryPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickMultipleVisualMedia()) { uris ->
      if (uris.isNotEmpty()) viewModel.addScannedImageUris(uris)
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
      Text("Capture document pages", style = MaterialTheme.typography.titleMedium)
      Text(
        text = "Use ML Kit Document Scanner for auto edge detection and perspective correction, or capture directly with CameraX + OpenCV.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      PrimaryButton(
        text = "Launch Document Scanner",
        icon = Icons.Rounded.DocumentScanner,
        onClick = {
          val activity = context as? Activity
          if (activity != null) {
            scope.launch {
              val intentSender = MlKitDocumentScannerHelper.requestScanIntentSender(activity).getOrNull()
              if (intentSender != null) {
                mlKitLauncher.launch(IntentSenderRequest.Builder(intentSender).build())
              } else {
                scannerNotice = "ML Kit scanner unavailable on this device — opening built-in CameraX scanner."
                if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
                  showCameraXCapture = true
                } else {
                  cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
                }
              }
            }
          }
        },
        categoryAccent = accent,
        modifier = Modifier.fillMaxWidth().testTag("camera_launch_mlkit_button"),
      )

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        TonalButton(
          text = if (showCameraXCapture) "Hide CameraX" else "CameraX Capture",
          icon = Icons.Rounded.CameraAlt,
          onClick = {
            if (showCameraXCapture) {
              showCameraXCapture = false
            } else if (ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED) {
              showCameraXCapture = true
            } else {
              cameraPermissionLauncher.launch(Manifest.permission.CAMERA)
            }
          },
          modifier = Modifier.weight(1f).testTag("camera_toggle_camerax_button"),
        )
        TonalButton(
          text = "From Gallery",
          icon = Icons.Rounded.PhotoLibrary,
          onClick = { galleryPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly)) },
          modifier = Modifier.weight(1f).testTag("camera_import_gallery_button"),
        )
      }

      scannerNotice?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = accent.iconTint)
      }
    }

    if (showCameraXCapture) {
      CameraXCaptureCard(
        accent = accent,
        onPhotoCaptured = { file ->
          viewModel.addCapturedScanFile(file)
        },
      )
    }

    if (state.scannedPages.isNotEmpty()) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Scanned pages (${state.scannedPages.size})", style = MaterialTheme.typography.titleMedium)
        ReorderableList(
          items = state.scannedPages,
          keySelector = { it.id },
          onMove = viewModel::moveScannedPage,
          onRemove = viewModel::removeScannedPage,
        ) { idx, page ->
          Column(
            modifier = Modifier.weight(1f),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.SpaceBetween,
              verticalAlignment = Alignment.CenterVertically,
            ) {
              Text(page.displayName, style = MaterialTheme.typography.titleSmall)
              IconButton(onClick = { viewModel.updateScannedPage(idx) { it.copy(rotationDegrees = (it.rotationDegrees + 90) % 360) } }) {
                Icon(Icons.Rounded.RotateRight, contentDescription = "Rotate page")
              }
            }
            FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
              ScanFilter.entries.forEach { f ->
                AppChip(
                  label = f.label,
                  selected = page.filter == f,
                  onClick = { viewModel.updateScannedPage(idx) { it.copy(filter = f) } },
                  accent = accent,
                )
              }
            }
          }
        }

        SwitchRow(
          title = "Make PDF searchable (OCR)",
          subtitle = "Run on-device ML Kit OCR after assembling pages",
          checked = state.scanRunOcr,
          onCheckedChange = viewModel::setScanRunOcr,
          switchTestTag = "camera_ocr_switch",
        )
      }
    }

    PageSetupOptionsCard(
      config = state.pageSetup,
      onConfigChange = viewModel::updatePageSetup,
      accent = accent,
      showPageNumbersToggle = true,
    )

    state.statusError?.let {
      Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Create Scanned PDF",
      icon = Icons.Rounded.PictureAsPdf,
      enabled = state.scannedPages.isNotEmpty(),
      onClick = { viewModel.exportScannedPages(ToolIds.CAMERA_TO_PDF) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("camera_export_pdf_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@Composable
private fun CameraXCaptureCard(
  accent: CategoryAccent,
  onPhotoCaptured: (File) -> Unit,
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val imageCapture = remember { ImageCapture.Builder().setCaptureMode(ImageCapture.CAPTURE_MODE_MINIMIZE_LATENCY).build() }
  val previewView = remember { PreviewView(context) }
  var captureError by remember { mutableStateOf<String?>(null) }

  DisposableEffect(lifecycleOwner) {
    val providerFuture = ProcessCameraProvider.getInstance(context)
    val executor = ContextCompat.getMainExecutor(context)
    providerFuture.addListener({
      runCatching {
        val provider = providerFuture.get()
        val preview = Preview.Builder().build().also { it.surfaceProvider = previewView.surfaceProvider }
        provider.unbindAll()
        provider.bindToLifecycle(lifecycleOwner, CameraSelector.DEFAULT_BACK_CAMERA, preview, imageCapture)
      }.onFailure {
        captureError = "Camera preview unavailable on this device: ${it.message}"
      }
    }, executor)
    onDispose {
      runCatching { providerFuture.get().unbindAll() }
    }
  }

  GlassCard(
    elevation = GlassElevation.RAISED,
    contentPadding = PaddingValues(AppSpacing.md),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Box(
      modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).clip(AppShapes.input),
      contentAlignment = Alignment.BottomCenter,
    ) {
      AndroidView(factory = { previewView }, modifier = Modifier.fillMaxSize())
      PrimaryButton(
        text = "Capture Page",
        icon = Icons.Rounded.CameraAlt,
        onClick = {
          val file = File.createTempFile("camx_scan_", ".jpg", context.cacheDir)
          val opts = ImageCapture.OutputFileOptions.Builder(file).build()
          imageCapture.takePicture(
            opts,
            ContextCompat.getMainExecutor(context),
            object : ImageCapture.OnImageSavedCallback {
              override fun onImageSaved(output: ImageCapture.OutputFileResults) {
                onPhotoCaptured(file)
              }

              override fun onError(exception: ImageCaptureException) {
                captureError = exception.message ?: "Capture failed"
              }
            },
          )
        },
        categoryAccent = accent,
        modifier = Modifier.padding(AppSpacing.md).testTag("camerax_capture_button"),
      )
    }
    captureError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
  }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun StraightenScansUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  var selectedIdx by remember(state.scannedPages.size) { mutableIntStateOf(0) }
  val activePage = state.scannedPages.getOrNull(selectedIdx)
  var beforeAfterSplit by remember { mutableFloatStateOf(0.55f) }
  var showCornerEditor by remember { mutableStateOf(false) }

  var originalBmp by remember { mutableStateOf<Bitmap?>(null) }
  var enhancedBmp by remember { mutableStateOf<Bitmap?>(null) }

  LaunchedEffect(activePage) {
    if (activePage == null) {
      originalBmp = null
      enhancedBmp = null
      return@LaunchedEffect
    }
    val (orig, enh) =
      withContext(Dispatchers.IO) {
        val raw = BitmapFactory.decodeFile(activePage.sourceFile.absolutePath) ?: return@withContext null to null
        val previewMax = 720
        val scale = (previewMax.toFloat() / maxOf(raw.width, raw.height).coerceAtLeast(1)).coerceAtMost(1f)
        val scaled =
          if (scale < 1f) Bitmap.createScaledBitmap(raw, (raw.width * scale).toInt(), (raw.height * scale).toInt(), true)
          else raw
        if (scaled !== raw) raw.recycle()
        val processed =
          viewModel.scanProcessor.processScan(
            scaled,
            ScanProcessOptions(
              quad = activePage.quad,
              autoDeskew = activePage.autoDeskew,
              removeShadows = activePage.removeShadows,
              contrastBoost = activePage.contrastBoost,
              filter = activePage.filter,
              rotationDegrees = activePage.rotationDegrees,
            ),
          )
        scaled to processed
      }
    originalBmp = orig
    enhancedBmp = enh
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    if (state.scannedPages.isEmpty()) {
      Text("Pick scanned photos or a PDF first.", style = MaterialTheme.typography.bodyMedium)
      return
    }

    if (state.scannedPages.size > 1) {
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        state.scannedPages.forEachIndexed { idx, p ->
          AppChip(
            label = "Page ${idx + 1}",
            selected = idx == selectedIdx,
            onClick = { selectedIdx = idx },
            accent = accent,
          )
        }
      }
    }

    if (activePage != null) {
      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.md),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          horizontalArrangement = Arrangement.SpaceBetween,
          verticalAlignment = Alignment.CenterVertically,
        ) {
          Text(if (showCornerEditor) "Drag 4 corner handles" else "Before / After preview", style = MaterialTheme.typography.titleMedium)
          AppChip(
            label = if (showCornerEditor) "Preview" else "Adjust corners",
            selected = showCornerEditor,
            onClick = { showCornerEditor = !showCornerEditor },
            accent = accent,
            modifier = Modifier.testTag("straighten_toggle_corners"),
          )
        }

        if (showCornerEditor && originalBmp != null) {
          CornerQuadEditor(
            bitmap = originalBmp!!,
            quad = activePage.quad,
            accent = accent,
            onQuadChange = { q -> viewModel.updateScannedPage(selectedIdx) { it.copy(quad = q) } },
          )
        } else if (originalBmp != null && enhancedBmp != null) {
          BeforeAfterPreviewBox(
            before = originalBmp!!,
            after = enhancedBmp!!,
            splitFraction = beforeAfterSplit,
            accent = accent,
          )
          SliderRow(
            label = "Before / After wipe",
            value = beforeAfterSplit,
            valueRange = 0f..1f,
            onValueChange = { beforeAfterSplit = it },
            valueLabel = "${(beforeAfterSplit * 100).toInt()}%",
          )
        }
      }

      GlassCard(
        elevation = GlassElevation.RAISED,
        contentPadding = PaddingValues(AppSpacing.lg),
        modifier = Modifier.fillMaxWidth(),
      ) {
        Text("Enhancement options", style = MaterialTheme.typography.titleMedium)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          ScanFilter.entries.forEach { f ->
            AppChip(
              label = f.label,
              selected = activePage.filter == f,
              onClick = { viewModel.updateScannedPage(selectedIdx) { it.copy(filter = f) } },
              accent = accent,
            )
          }
        }
        SwitchRow(
          title = "Auto deskew",
          subtitle = "Detect text line tilt and rotate straight",
          checked = activePage.autoDeskew,
          onCheckedChange = { v -> viewModel.updateScannedPage(selectedIdx) { it.copy(autoDeskew = v) } },
        )
        SwitchRow(
          title = "Remove shadows & lighting gradient",
          subtitle = "Normalize uneven paper background with OpenCV",
          checked = activePage.removeShadows,
          onCheckedChange = { v -> viewModel.updateScannedPage(selectedIdx) { it.copy(removeShadows = v) } },
        )
        SliderRow(
          label = "Contrast boost",
          value = activePage.contrastBoost,
          valueRange = 0.8f..1.8f,
          onValueChange = { c -> viewModel.updateScannedPage(selectedIdx) { it.copy(contrastBoost = c) } },
          valueLabel = "${(activePage.contrastBoost * 100).toInt()}%",
        )
        SwitchRow(
          title = "Export as straightened images (JPG/ZIP)",
          subtitle = "Off = export as a single straightened PDF",
          checked = state.straightenExportImages,
          onCheckedChange = viewModel::setStraightenExportImages,
          switchTestTag = "straighten_export_images_switch",
        )
      }
    }

    PrimaryButton(
      text = if (state.straightenExportImages) "Export Straightened Images" else "Export Straightened PDF",
      icon = Icons.Rounded.AutoFixHigh,
      onClick = { viewModel.exportScannedPages(ToolIds.STRAIGHTEN_SCANS) },
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("straighten_export_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

@Composable
private fun BeforeAfterPreviewBox(
  before: Bitmap,
  after: Bitmap,
  splitFraction: Float,
  accent: CategoryAccent,
) {
  Box(
    modifier = Modifier.fillMaxWidth().aspectRatio(0.75f).clip(AppShapes.input),
    contentAlignment = Alignment.Center,
  ) {
    Image(
      bitmap = after.asImageBitmap(),
      contentDescription = "Enhanced scan",
      contentScale = ContentScale.Fit,
      modifier = Modifier.fillMaxSize(),
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
      val splitX = size.width * splitFraction
      drawLine(
        color = accent.iconTint,
        start = Offset(splitX, 0f),
        end = Offset(splitX, size.height),
        strokeWidth = 4f,
      )
    }
    if (splitFraction > 0.85f) {
      Image(
        bitmap = before.asImageBitmap(),
        contentDescription = "Original scan",
        contentScale = ContentScale.Fit,
        modifier = Modifier.fillMaxSize(),
      )
    }
  }
}

@Composable
private fun CornerQuadEditor(
  bitmap: Bitmap,
  quad: ScanQuad,
  accent: CategoryAccent,
  onQuadChange: (ScanQuad) -> Unit,
) {
  var boxSize by remember { mutableStateOf(IntSize.Zero) }
  var draggedCorner by remember { mutableIntStateOf(-1) }

  Box(
    modifier =
      Modifier
        .fillMaxWidth()
        .aspectRatio((bitmap.width.toFloat() / bitmap.height.coerceAtLeast(1)).coerceIn(0.55f, 1.4f))
        .clip(AppShapes.input)
        .onSizeChanged { boxSize = it }
        .pointerInput(quad, boxSize) {
          detectDragGestures(
            onDragStart = { start ->
              if (boxSize.width <= 0 || boxSize.height <= 0) return@detectDragGestures
              val corners = quad.asList()
              var bestIdx = 0
              var bestDist = Float.MAX_VALUE
              corners.forEachIndexed { idx, c ->
                val cx = c.x * boxSize.width
                val cy = c.y * boxSize.height
                val d = hypot(start.x - cx, start.y - cy)
                if (d < bestDist) {
                  bestDist = d
                  bestIdx = idx
                }
              }
              draggedCorner = bestIdx
            },
            onDragEnd = { draggedCorner = -1 },
            onDragCancel = { draggedCorner = -1 },
            onDrag = { change, _ ->
              change.consume()
              if (draggedCorner in 0..3 && boxSize.width > 0 && boxSize.height > 0) {
                val nx = (change.position.x / boxSize.width).coerceIn(0f, 1f)
                val ny = (change.position.y / boxSize.height).coerceIn(0f, 1f)
                onQuadChange(quad.withCorner(draggedCorner, nx, ny))
              }
            },
          )
        },
  ) {
    Image(
      bitmap = bitmap.asImageBitmap(),
      contentDescription = "Scan corner editor",
      contentScale = ContentScale.FillBounds,
      modifier = Modifier.fillMaxSize(),
    )
    Canvas(modifier = Modifier.fillMaxSize()) {
      val pts = quad.asList().map { Offset(it.x * size.width, it.y * size.height) }
      val path =
        Path().apply {
          moveTo(pts[0].x, pts[0].y)
          lineTo(pts[1].x, pts[1].y)
          lineTo(pts[2].x, pts[2].y)
          lineTo(pts[3].x, pts[3].y)
          close()
        }
      drawPath(path, color = accent.iconTint, style = Stroke(width = 4f))
      pts.forEach { pt ->
        drawCircle(color = accent.iconTint, radius = 18f, center = pt)
      }
    }
  }
}
