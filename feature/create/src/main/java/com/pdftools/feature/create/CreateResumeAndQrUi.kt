package com.pdftools.feature.create

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Image
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.QrCode2
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import com.pdftools.core.pdf.usecase.JobEducationItem
import com.pdftools.core.pdf.usecase.JobExperienceItem
import com.pdftools.core.pdf.usecase.JobTemplateId
import com.pdftools.core.pdf.usecase.QrContentType
import com.pdftools.core.pdf.usecase.QrErrorCorrection
import com.pdftools.core.pdf.usecase.QrExportFormat
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.PdfCanvasBackgroundSwatches
import com.pdftools.core.ui.theme.PdfInkSwatches
import com.pdftools.core.ui.theme.PdfPaperDarkInk
import com.pdftools.core.ui.theme.PdfPaperWhite
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlin.math.roundToInt

// ==================== 10. CREATE PDF JOB APPLICATION ====================

private enum class JobStepSection(val label: String) {
  PERSONAL("Personal"),
  CAREER("Experience"),
  COVER("Cover & Style"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun JobApplicationUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  var step by remember { mutableStateOf(JobStepSection.PERSONAL) }
  val photoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      viewModel.setJobPhoto(uri)
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    SegmentedControl(
      options = JobStepSection.entries,
      selected = step,
      onSelect = { step = it },
      labelFor = { it.label },
      testTagPrefix = "job_step_tab",
    )

    when (step) {
      JobStepSection.PERSONAL -> {
        GlassCard(
          elevation = GlassElevation.RAISED,
          contentPadding = PaddingValues(AppSpacing.lg),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Personal details", style = MaterialTheme.typography.titleMedium)
            TonalButton(
              text = "Save Profile",
              icon = Icons.Rounded.Save,
              onClick = viewModel::saveJobProfileToRoom,
              modifier = Modifier.testTag("job_save_profile_button"),
            )
          }
          state.jobProfileSavedNotice?.let {
            Text(it, style = MaterialTheme.typography.labelMedium, color = BrandEmerald)
          }

          OutlinedTextField(
            value = state.jobFullName,
            onValueChange = { v -> viewModel.updateJobState { it.copy(jobFullName = v) } },
            label = { Text("Full name *") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth().testTag("job_fullname_input"),
          )
          OutlinedTextField(
            value = state.jobHeadline,
            onValueChange = { v -> viewModel.updateJobState { it.copy(jobHeadline = v) } },
            label = { Text("Professional headline (e.g. Senior Android Engineer)") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            OutlinedTextField(
              value = state.jobEmail,
              onValueChange = { v -> viewModel.updateJobState { it.copy(jobEmail = v) } },
              label = { Text("Email") },
              singleLine = true,
              shape = AppShapes.input,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = state.jobPhone,
              onValueChange = { v -> viewModel.updateJobState { it.copy(jobPhone = v) } },
              label = { Text("Phone") },
              singleLine = true,
              shape = AppShapes.input,
              modifier = Modifier.weight(1f),
            )
          }
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            OutlinedTextField(
              value = state.jobLocation,
              onValueChange = { v -> viewModel.updateJobState { it.copy(jobLocation = v) } },
              label = { Text("Location") },
              singleLine = true,
              shape = AppShapes.input,
              modifier = Modifier.weight(1f),
            )
            OutlinedTextField(
              value = state.jobWebsite,
              onValueChange = { v -> viewModel.updateJobState { it.copy(jobWebsite = v) } },
              label = { Text("Portfolio / LinkedIn") },
              singleLine = true,
              shape = AppShapes.input,
              modifier = Modifier.weight(1f),
            )
          }
          TonalButton(
            text = if (state.jobPhotoFile != null) "Remove Portrait Photo" else "Add Portrait Photo",
            icon = Icons.Rounded.Image,
            onClick = {
              if (state.jobPhotoFile != null) viewModel.setJobPhoto(null)
              else photoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
            },
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = state.jobSummary,
            onValueChange = { v -> viewModel.updateJobState { it.copy(jobSummary = v) } },
            label = { Text("Profile summary") },
            minLines = 3,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      JobStepSection.CAREER -> {
        GlassCard(
          elevation = GlassElevation.RAISED,
          contentPadding = PaddingValues(AppSpacing.lg),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Work experience", style = MaterialTheme.typography.titleMedium)
            TonalButton(
              text = "Add role",
              icon = Icons.Rounded.Add,
              onClick = { viewModel.updateJobState { it.copy(jobExperience = it.jobExperience + JobExperienceItem()) } },
            )
          }

          state.jobExperience.forEachIndexed { idx, exp ->
            GlassCard(
              elevation = GlassElevation.FLAT,
              contentPadding = PaddingValues(AppSpacing.md),
              modifier = Modifier.fillMaxWidth(),
            ) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Role #${idx + 1}", style = MaterialTheme.typography.labelLarge, color = accent.iconTint)
                if (state.jobExperience.size > 1) {
                  IconButton(onClick = {
                    viewModel.updateJobState { st -> st.copy(jobExperience = st.jobExperience.filterIndexed { i, _ -> i != idx }) }
                  }) { Icon(Icons.Rounded.Delete, contentDescription = "Remove experience") }
                }
              }
              OutlinedTextField(
                value = exp.role,
                onValueChange = { v ->
                  viewModel.updateJobState { st ->
                    st.copy(jobExperience = st.jobExperience.mapIndexed { i, it -> if (i == idx) it.copy(role = v) else it })
                  }
                },
                label = { Text("Job title") },
                singleLine = true,
                shape = AppShapes.input,
                modifier = Modifier.fillMaxWidth(),
              )
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = exp.company,
                  onValueChange = { v ->
                    viewModel.updateJobState { st ->
                      st.copy(jobExperience = st.jobExperience.mapIndexed { i, it -> if (i == idx) it.copy(company = v) else it })
                    }
                  },
                  label = { Text("Company") },
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = exp.period,
                  onValueChange = { v ->
                    viewModel.updateJobState { st ->
                      st.copy(jobExperience = st.jobExperience.mapIndexed { i, it -> if (i == idx) it.copy(period = v) else it })
                    }
                  },
                  label = { Text("Period") },
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.weight(1f),
                )
              }
              OutlinedTextField(
                value = exp.description,
                onValueChange = { v ->
                  viewModel.updateJobState { st ->
                    st.copy(jobExperience = st.jobExperience.mapIndexed { i, it -> if (i == idx) it.copy(description = v) else it })
                  }
                },
                label = { Text("Achievements (one per line)") },
                minLines = 2,
                shape = AppShapes.input,
                modifier = Modifier.fillMaxWidth(),
              )
            }
          }

          HorizontalDivider()
          Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
          ) {
            Text("Education", style = MaterialTheme.typography.titleMedium)
            TonalButton(
              text = "Add degree",
              icon = Icons.Rounded.Add,
              onClick = { viewModel.updateJobState { it.copy(jobEducation = it.jobEducation + JobEducationItem()) } },
            )
          }

          state.jobEducation.forEachIndexed { idx, edu ->
            GlassCard(
              elevation = GlassElevation.FLAT,
              contentPadding = PaddingValues(AppSpacing.md),
              modifier = Modifier.fillMaxWidth(),
            ) {
              OutlinedTextField(
                value = edu.degree,
                onValueChange = { v ->
                  viewModel.updateJobState { st ->
                    st.copy(jobEducation = st.jobEducation.mapIndexed { i, it -> if (i == idx) it.copy(degree = v) else it })
                  }
                },
                label = { Text("Degree") },
                singleLine = true,
                shape = AppShapes.input,
                modifier = Modifier.fillMaxWidth(),
              )
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                OutlinedTextField(
                  value = edu.school,
                  onValueChange = { v ->
                    viewModel.updateJobState { st ->
                      st.copy(jobEducation = st.jobEducation.mapIndexed { i, it -> if (i == idx) it.copy(school = v) else it })
                    }
                  },
                  label = { Text("Institution") },
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.weight(1f),
                )
                OutlinedTextField(
                  value = edu.period,
                  onValueChange = { v ->
                    viewModel.updateJobState { st ->
                      st.copy(jobEducation = st.jobEducation.mapIndexed { i, it -> if (i == idx) it.copy(period = v) else it })
                    }
                  },
                  label = { Text("Years") },
                  singleLine = true,
                  shape = AppShapes.input,
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }

          OutlinedTextField(
            value = state.jobSkillsCsv,
            onValueChange = { v -> viewModel.updateJobState { it.copy(jobSkillsCsv = v) } },
            label = { Text("Skills (comma-separated)") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = state.jobLanguagesCsv,
            onValueChange = { v -> viewModel.updateJobState { it.copy(jobLanguagesCsv = v) } },
            label = { Text("Languages (comma-separated)") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
        }
      }

      JobStepSection.COVER -> {
        GlassCard(
          elevation = GlassElevation.RAISED,
          contentPadding = PaddingValues(AppSpacing.lg),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Text("Template style", style = MaterialTheme.typography.titleMedium)
          SegmentedControl(
            options = JobTemplateId.entries,
            selected = state.jobTemplate,
            onSelect = { tpl -> viewModel.updateJobState { it.copy(jobTemplate = tpl) } },
            labelFor = { it.label },
            testTagPrefix = "job_template",
          )

          OutlinedTextField(
            value = state.jobCoverRecipient,
            onValueChange = { v -> viewModel.updateJobState { it.copy(jobCoverRecipient = v) } },
            label = { Text("Cover letter recipient (optional)") },
            singleLine = true,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
          OutlinedTextField(
            value = state.jobCoverBody,
            onValueChange = { v -> viewModel.updateJobState { it.copy(jobCoverBody = v) } },
            label = { Text("Cover letter body (optional, added as page 2)") },
            minLines = 5,
            shape = AppShapes.input,
            modifier = Modifier.fillMaxWidth(),
          )
        }

        // Compact live preview
        Surface(
          shape = AppShapes.card,
          color = PdfPaperWhite,
          shadowElevation = GlassElevation.RAISED.shadowDp,
          modifier = Modifier.fillMaxWidth().testTag("job_live_preview"),
        ) {
          val tplColor = Color((0xFF shl 24) or (state.jobTemplate.accentRgb and 0xFFFFFF))
          Column(
            modifier = Modifier.fillMaxWidth().padding(AppSpacing.xl),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          ) {
            Text(state.jobFullName.ifBlank { "Your Name" }, style = MaterialTheme.typography.headlineSmall, color = tplColor, fontWeight = FontWeight.Bold)
            if (state.jobHeadline.isNotBlank()) Text(state.jobHeadline, style = MaterialTheme.typography.titleSmall, color = PdfPaperDarkInk)
            val contact = listOf(state.jobEmail, state.jobPhone, state.jobLocation).filter { it.isNotBlank() }.joinToString(" • ")
            if (contact.isNotBlank()) Text(contact, style = MaterialTheme.typography.bodySmall, color = PdfPaperDarkInk.copy(alpha = 0.7f))
            HorizontalDivider(color = tplColor)
            if (state.jobSummary.isNotBlank()) Text(state.jobSummary, style = MaterialTheme.typography.bodySmall, color = PdfPaperDarkInk)
          }
        }
      }
    }

    state.statusError?.let {
      Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Generate ${state.jobTemplate.label} Application PDF",
      icon = Icons.Rounded.PictureAsPdf,
      onClick = viewModel::executeJobApplicationPdf,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("job_generate_pdf_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}

// ==================== 11. GENERATE QR CODE ====================

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun GenerateQrCodeUi(
  state: CreateUiState,
  accent: CategoryAccent,
  viewModel: CreateViewModel,
) {
  val context = LocalContext.current
  val qrInput = state.qrInput
  val qrOptions = state.qrOptions
  val encodedPayload = remember(qrInput) { qrInput.buildEncodedPayload() }
  var previewBitmap by remember { mutableStateOf<Bitmap?>(null) }
  var copiedNotice by remember { mutableStateOf(false) }

  val logoPicker =
    rememberLauncherForActivityResult(ActivityResultContracts.PickVisualMedia()) { uri ->
      viewModel.setQrLogo(uri)
    }

  LaunchedEffect(encodedPayload, qrOptions, state.qrLogoFile) {
    if (encodedPayload.isBlank()) {
      previewBitmap = null
      return@LaunchedEffect
    }
    previewBitmap =
      withContext(Dispatchers.Default) {
        val logoBmp = state.qrLogoFile?.takeIf { it.isFile }?.let { BitmapFactory.decodeFile(it.absolutePath) }
        try {
          viewModel.qrCodeUseCase.renderToBitmap(
            payload = encodedPayload,
            options = qrOptions.copy(sizePx = 512),
            centerLogo = logoBmp,
          )
        } catch (_: Exception) {
          null
        } finally {
          if (logoBmp != null && !logoBmp.isRecycled) logoBmp.recycle()
        }
      }
  }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    // Live QR preview
    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.xl),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Column(
        modifier = Modifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        previewBitmap?.let { bmp ->
          Surface(
            shape = AppShapes.card,
            color = PdfPaperWhite,
            shadowElevation = GlassElevation.RAISED.shadowDp,
            modifier = Modifier.fillMaxWidth(0.68f).aspectRatio(1f).testTag("qr_live_preview"),
          ) {
            Image(
              bitmap = bmp.asImageBitmap(),
              contentDescription = "Live QR code preview",
              contentScale = ContentScale.Fit,
              modifier = Modifier.fillMaxSize().padding(AppSpacing.md),
            )
          }
        }
        TonalButton(
          text = if (copiedNotice) "Copied payload!" else "Copy QR payload",
          icon = Icons.Rounded.ContentCopy,
          enabled = encodedPayload.isNotBlank(),
          onClick = {
            val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
            cm?.setPrimaryClip(ClipData.newPlainText("QR Payload", encodedPayload))
            copiedNotice = true
          },
        )
      }
    }

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("QR content type", style = MaterialTheme.typography.titleMedium)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        QrContentType.entries.forEach { t ->
          AppChip(
            label = t.label,
            selected = qrInput.type == t,
            onClick = {
              copiedNotice = false
              viewModel.updateQrState(input = qrInput.copy(type = t))
            },
            accent = accent,
            modifier = Modifier.testTag("qr_type_${t.name.lowercase()}"),
          )
        }
      }

      val primaryLabel =
        when (qrInput.type) {
          QrContentType.TEXT -> "Text content"
          QrContentType.URL -> "Website URL"
          QrContentType.WIFI -> "Wi-Fi Network Name (SSID)"
          QrContentType.VCARD -> "Full Name"
          QrContentType.EMAIL -> "Recipient Email"
          QrContentType.PHONE -> "Phone Number"
          QrContentType.SMS -> "Phone Number"
          QrContentType.GEO -> "Latitude (e.g. 37.7749)"
        }
      OutlinedTextField(
        value = qrInput.primaryText,
        onValueChange = { viewModel.updateQrState(input = qrInput.copy(primaryText = it)) },
        label = { Text(primaryLabel) },
        singleLine = qrInput.type != QrContentType.TEXT,
        shape = AppShapes.input,
        modifier = Modifier.fillMaxWidth().testTag("qr_primary_input"),
      )

      if (qrInput.type in setOf(QrContentType.WIFI, QrContentType.VCARD, QrContentType.EMAIL, QrContentType.SMS, QrContentType.GEO)) {
        val secondaryLabel =
          when (qrInput.type) {
            QrContentType.WIFI -> "Wi-Fi Password"
            QrContentType.VCARD -> "Phone"
            QrContentType.EMAIL -> "Subject"
            QrContentType.SMS -> "Message"
            QrContentType.GEO -> "Longitude (e.g. -122.4194)"
            else -> ""
          }
        OutlinedTextField(
          value = qrInput.secondaryText,
          onValueChange = { viewModel.updateQrState(input = qrInput.copy(secondaryText = it)) },
          label = { Text(secondaryLabel) },
          singleLine = true,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      if (qrInput.type == QrContentType.VCARD || qrInput.type == QrContentType.EMAIL) {
        OutlinedTextField(
          value = qrInput.tertiaryText,
          onValueChange = { viewModel.updateQrState(input = qrInput.copy(tertiaryText = it)) },
          label = { Text(if (qrInput.type == QrContentType.VCARD) "Email" else "Message body") },
          singleLine = qrInput.type == QrContentType.VCARD,
          shape = AppShapes.input,
          modifier = Modifier.fillMaxWidth(),
        )
      }

      if (qrInput.type == QrContentType.WIFI) {
        FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          listOf("WPA", "WEP", "nopass").forEach { enc ->
            AppChip(
              label = enc,
              selected = qrInput.wifiEncryption == enc,
              onClick = { viewModel.updateQrState(input = qrInput.copy(wifiEncryption = enc)) },
              accent = accent,
            )
          }
        }
      }
    }

    GlassCard(
      elevation = GlassElevation.RAISED,
      contentPadding = PaddingValues(AppSpacing.lg),
      modifier = Modifier.fillMaxWidth(),
    ) {
      Text("Styling & export", style = MaterialTheme.typography.titleMedium)

      Text("Foreground color", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        PdfInkSwatches.forEach { swatch ->
          val rgb = swatch.argb and 0xFFFFFF
          Box(
            modifier =
              Modifier
                .size(AppSpacing.xxl)
                .clip(CircleShape)
                .background(swatch.color)
                .border(
                  if ((qrOptions.foregroundRgb and 0xFFFFFF) == rgb) AppSpacing.stroke else AppSpacing.hairline,
                  if ((qrOptions.foregroundRgb and 0xFFFFFF) == rgb) accent.iconTint else MaterialTheme.colorScheme.outline,
                  CircleShape,
                )
                .clickable { viewModel.updateQrState(options = qrOptions.copy(foregroundRgb = rgb)) },
          )
        }
      }

      Text("Background color", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        PdfCanvasBackgroundSwatches.take(3).forEach { swatch ->
          val rgb = swatch.argb and 0xFFFFFF
          Box(
            modifier =
              Modifier
                .size(AppSpacing.xxl)
                .clip(CircleShape)
                .background(swatch.color)
                .border(
                  if ((qrOptions.backgroundRgb and 0xFFFFFF) == rgb) AppSpacing.stroke else AppSpacing.hairline,
                  if ((qrOptions.backgroundRgb and 0xFFFFFF) == rgb) accent.iconTint else MaterialTheme.colorScheme.outline,
                  CircleShape,
                )
                .clickable { viewModel.updateQrState(options = qrOptions.copy(backgroundRgb = rgb)) },
          )
        }
      }

      SliderRow(
        label = "Output resolution",
        value = qrOptions.sizePx.toFloat(),
        valueRange = 256f..2048f,
        steps = 6,
        onValueChange = { s -> viewModel.updateQrState(options = qrOptions.copy(sizePx = (s / 256f).roundToInt() * 256)) },
        valueLabel = "${qrOptions.sizePx} px",
      )

      Text("Error correction level", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        QrErrorCorrection.entries.forEach { ec ->
          AppChip(
            label = ec.label,
            selected = qrOptions.errorCorrection == ec,
            onClick = { viewModel.updateQrState(options = qrOptions.copy(errorCorrection = ec)) },
            accent = accent,
          )
        }
      }

      TonalButton(
        text = if (state.qrLogoFile != null) "Remove Center Logo" else "Add Center Logo",
        icon = Icons.Rounded.Image,
        onClick = {
          if (state.qrLogoFile != null) viewModel.setQrLogo(null)
          else {
            viewModel.updateQrState(options = qrOptions.copy(errorCorrection = QrErrorCorrection.H))
            logoPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly))
          }
        },
        modifier = Modifier.fillMaxWidth(),
      )

      Text("Export format", style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.onSurfaceVariant)
      SegmentedControl(
        options = QrExportFormat.entries,
        selected = state.qrExportFormat,
        onSelect = { viewModel.updateQrState(format = it) },
        labelFor = { it.label },
        testTagPrefix = "qr_export_format",
      )
    }

    state.statusError?.let {
      Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
    }

    PrimaryButton(
      text = "Export QR Code (${state.qrExportFormat.label})",
      icon = Icons.Rounded.QrCode2,
      enabled = encodedPayload.isNotBlank(),
      onClick = viewModel::executeQrExport,
      categoryAccent = accent,
      modifier = Modifier.fillMaxWidth().testTag("qr_export_button"),
    )
    Spacer(modifier = Modifier.height(AppSpacing.xl))
  }
}
