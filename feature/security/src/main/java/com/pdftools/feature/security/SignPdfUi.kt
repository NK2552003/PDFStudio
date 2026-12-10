package com.pdftools.feature.security

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Draw
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import com.pdftools.core.pdf.PageRangeParser
import com.pdftools.core.pdf.PageRangeResult
import com.pdftools.core.pdf.usecase.VisualSignaturePlacement
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PageRangeInput
import com.pdftools.core.ui.components.PdfCanvasEditorFrame
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SignaturePad
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import java.io.File

private enum class SignMethodTab(val label: String) {
  VISUAL("Visual signature"),
  DIGITAL("Digital (PKCS#12)"),
}

@Composable
internal fun SignPdfOptionsUi(
  doc: LoadedSecurityDoc,
  savedSignatures: List<File>,
  viewModel: SecurityViewModel,
) {
  var selectedTab by remember { mutableStateOf(SignMethodTab.VISUAL) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    SegmentedControl(
      options = SignMethodTab.entries,
      selected = selectedTab,
      onSelect = { selectedTab = it },
      labelFor = { it.label },
      testTagPrefix = "sign_mode",
    )

    if (selectedTab == SignMethodTab.VISUAL) {
      VisualSignatureOptionsSection(doc, savedSignatures, viewModel)
    } else {
      DigitalSignatureOptionsSection(doc, viewModel)
    }
  }
}

@Composable
private fun VisualSignatureOptionsSection(
  doc: LoadedSecurityDoc,
  savedSignatures: List<File>,
  viewModel: SecurityViewModel,
) {
  var signaturePng by remember { mutableStateOf<ByteArray?>(null) }
  var currentPage by remember { mutableIntStateOf(0) }
  var normX by remember { mutableFloatStateOf(0.55f) }
  var normY by remember { mutableFloatStateOf(0.76f) }
  var normWidth by remember { mutableFloatStateOf(0.32f) }
  var rotationDeg by remember { mutableFloatStateOf(0f) }
  var applyMode by remember { mutableIntStateOf(0) }
  var customRange by remember { mutableStateOf("1-${doc.pageCount.coerceAtLeast(1)}") }

  var pageBitmap by remember(doc.renderableFile, currentPage) { mutableStateOf<Bitmap?>(null) }
  LaunchedEffect(doc.renderableFile, currentPage) {
    pageBitmap = viewModel.pdfRepository.renderPageThumbnail(doc.renderableFile, currentPage, targetWidthPx = 640)
  }

  SignaturePad(
    savedSignatures = savedSignatures,
    onSignatureReady = { signaturePng = it },
    onSaveForReuse = { bytes ->
      viewModel.saveSignatureForReuse(bytes)
      signaturePng = bytes
    },
    onDeleteSaved = viewModel::deleteSavedSignature,
  )

  val sigBytes = signaturePng
  if (sigBytes != null) {
    val sigBmp = remember(sigBytes) { BitmapFactory.decodeByteArray(sigBytes, 0, sigBytes.size) }
    val sigAspect =
      if (sigBmp != null && sigBmp.height > 0) sigBmp.width.toFloat() / sigBmp.height.toFloat()
      else 2.5f
    val normHeight = (normWidth / sigAspect * 0.75f).coerceIn(0.04f, 0.45f)

    SectionHeader(title = "Drag to place signature")

    PdfCanvasEditorFrame(
      currentPage = currentPage,
      pageCount = doc.pageCount,
      onPreviousPage = { currentPage-- },
      onNextPage = { currentPage++ },
      enablePinchZoom = false, // Keep single-finger drag crisp for signature positioning
      showFloatingSelectionMenu = true,
      floatingSelectionMenu = {
        TextButton(
          onClick = {
            normX = 0.55f
            normY = 0.76f
            rotationDeg = 0f
          },
        ) {
          Icon(Icons.Rounded.RestartAlt, contentDescription = null, modifier = Modifier.size(AppSpacing.iconSm))
          Text("Reset position")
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
              contentDescription = "Page preview",
              contentScale = ContentScale.FillBounds,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
        if (sigBmp != null) {
          Box(
            modifier =
              Modifier
                .offset(x = boxW * normX, y = boxH * normY)
                .size(width = boxW * normWidth, height = boxH * normHeight)
                .graphicsLayer { rotationZ = rotationDeg }
                .border(AppSpacing.stroke, MaterialTheme.colorScheme.primary)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.08f))
                .pointerInput(boxW, boxH) {
                  detectDragGestures { change, dragAmount ->
                    change.consume()
                    val wPx = size.width.toFloat().coerceAtLeast(1f) / normWidth
                    val hPx = size.height.toFloat().coerceAtLeast(1f) / normHeight
                    normX = (normX + dragAmount.x / wPx).coerceIn(0f, 1f - normWidth)
                    normY = (normY + dragAmount.y / hPx).coerceIn(0f, 1f - normHeight)
                  }
                },
          ) {
            Image(
              bitmap = sigBmp.asImageBitmap(),
              contentDescription = "Placed signature",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize(),
            )
          }
        }
      }
    }

    GlassCard(elevation = GlassElevation.FLAT) {
      SliderRow(
        label = "Signature size",
        value = normWidth,
        valueRange = 0.10f..0.75f,
        onValueChange = { normWidth = it },
        valueLabel = "${(normWidth * 100).toInt()}%",
      )
      SliderRow(
        label = "Rotation",
        value = rotationDeg,
        valueRange = -45f..45f,
        onValueChange = { rotationDeg = it },
        valueLabel = "${rotationDeg.toInt()}°",
      )

      Text("Apply to pages", style = MaterialTheme.typography.titleSmall)
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        AppChip(label = "Page ${currentPage + 1}", selected = applyMode == 0, onClick = { applyMode = 0 })
        AppChip(label = "All pages", selected = applyMode == 1, onClick = { applyMode = 1 })
        AppChip(label = "Range", selected = applyMode == 2, onClick = { applyMode = 2 })
      }

      if (applyMode == 2) {
        PageRangeInput(
          value = customRange,
          onValueChange = { customRange = it },
          pageCount = doc.pageCount.coerceAtLeast(1),
          label = "Pages to sign",
        )
      }
    }

    PrimaryButton(
      text = "Apply visual signature",
      icon = Icons.Rounded.Draw,
      onClick = {
        val targetPages0: List<Int> =
          when (applyMode) {
            0 -> listOf(currentPage)
            1 -> (0 until doc.pageCount.coerceAtLeast(1)).toList()
            else -> {
              val parsed = PageRangeParser.parse(customRange, doc.pageCount.coerceAtLeast(1))
              if (parsed is PageRangeResult.Valid) parsed.pages.map { it - 1 } else listOf(currentPage)
            }
          }
        val placements =
          targetPages0.map { p0 ->
            VisualSignaturePlacement(
              pageIndex0 = p0,
              normalizedX = normX,
              normalizedY = normY,
              normalizedWidth = normWidth,
              normalizedHeight = normHeight,
              rotationDegrees = rotationDeg,
            )
          }
        viewModel.runVisualSign(sigBytes, placements)
      },
      modifier = Modifier.fillMaxWidth().testTag("execute_visual_sign_button"),
    )
  }
}

@Composable
private fun DigitalSignatureOptionsSection(doc: LoadedSecurityDoc, viewModel: SecurityViewModel) {
  var pkcs12Uri by remember { mutableStateOf<Uri?>(null) }
  var pkcs12Password by remember { mutableStateOf("") }
  var reason by remember { mutableStateOf("Approved and signed") }
  var location by remember { mutableStateOf("") }
  var visible by remember { mutableStateOf(true) }
  var targetPageStr by remember { mutableStateOf("1") }

  val certPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) pkcs12Uri = uri
    }

  GlassCard(elevation = GlassElevation.FLAT) {
    TonalButton(
      text = if (pkcs12Uri == null) "Select PKCS#12 certificate (.p12 / .pfx)" else "Certificate selected ✓",
      icon = Icons.Rounded.Key,
      onClick = { certPicker.launch(arrayOf("application/x-pkcs12", "application/octet-stream", "*/*")) },
      modifier = Modifier.fillMaxWidth().testTag("pick_pkcs12_button"),
    )

    OutlinedTextField(
      value = pkcs12Password,
      onValueChange = { pkcs12Password = it },
      label = { Text("Certificate passphrase") },
      singleLine = true,
      shape = AppShapes.input,
      visualTransformation = PasswordVisualTransformation(),
      modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
      value = reason,
      onValueChange = { reason = it },
      label = { Text("Reason") },
      singleLine = true,
      shape = AppShapes.input,
      modifier = Modifier.fillMaxWidth(),
    )

    OutlinedTextField(
      value = location,
      onValueChange = { location = it },
      label = { Text("Location (optional)") },
      singleLine = true,
      shape = AppShapes.input,
      modifier = Modifier.fillMaxWidth(),
    )

    SwitchRow(
      title = "Visible signature stamp",
      subtitle = "Includes signer CN, reason, location, and signing timestamp",
      checked = visible,
      onCheckedChange = { visible = it },
    )

    if (visible && doc.pageCount > 1) {
      OutlinedTextField(
        value = targetPageStr,
        onValueChange = { targetPageStr = it.filter(Char::isDigit) },
        label = { Text("Stamp page (1–${doc.pageCount})") },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }

  PrimaryButton(
    text = "Sign PDF digitally (BouncyCastle PAdES)",
    icon = Icons.Rounded.VerifiedUser,
    onClick = {
      val uri = pkcs12Uri ?: return@PrimaryButton
      val p0 = ((targetPageStr.toIntOrNull() ?: 1) - 1).coerceIn(0, (doc.pageCount - 1).coerceAtLeast(0))
      viewModel.runDigitalSign(uri, pkcs12Password, reason, location, visible, p0)
    },
    enabled = pkcs12Uri != null,
    modifier = Modifier.fillMaxWidth().testTag("execute_digital_sign_button"),
  )
}
