package com.pdftools.feature.home

import android.content.Intent
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.pdftools.core.ui.R
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing

internal enum class SettingsInfoModal {
  LICENSES,
  PRIVACY,
  SERVER_PRIVACY,
  TERMS,
  FAQ,
  DIAGNOSTICS,
}

private val OPEN_SOURCE_LICENSES = listOf(
  "PDFBox-Android (com.tom-roush:pdfbox-android)" to "Apache License 2.0",
  "OpenPDF (com.github.librepdf:openpdf)" to "LGPL-3.0-or-later / MPL-2.0 (dual licensed; used under MPL 2.0)",
  "Bouncy Castle (bcprov-jdk18on, bcpkix-jdk18on)" to "MIT License",
  "Apache POI & POI-OOXML" to "Apache License 2.0",
  "Aalto XML" to "Apache License 2.0",
  "CommonMark Java" to "BSD-2-Clause License",
  "Jsoup" to "MIT License",
  "AndroidSVG" to "Apache License 2.0",
  "NGA TIFF (mil.nga:tiff)" to "MIT License",
  "ZXing Core" to "Apache License 2.0",
  "OpenCV Android" to "Apache License 2.0",
  "Tesseract4Android" to "Apache License 2.0",
  "Google ML Kit Text Recognition & Document Scanner" to "Google APIs Terms of Service / Apache 2.0 SDK",
  "AndroidX Jetpack (Compose, Room, WorkManager, CameraX, Glance, Biometric, Hilt)" to "Apache License 2.0",
  "Kotlin & kotlinx.serialization / Coroutines" to "Apache License 2.0",
  "OkHttp, Retrofit, Moshi, Coil" to "Apache License 2.0",
  "Jakarta / JavaMail for Android" to "EPL-2.0 / GPL-2.0-with-classpath-exception",
)

@Composable
internal fun SettingsInfoDialog(
  modal: SettingsInfoModal,
  diagnosticsText: String,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val titleRes = when (modal) {
    SettingsInfoModal.LICENSES -> R.string.settings_open_source_licenses
    SettingsInfoModal.PRIVACY -> R.string.settings_privacy_policy
    SettingsInfoModal.SERVER_PRIVACY -> R.string.settings_server_privacy_statement
    SettingsInfoModal.TERMS -> R.string.settings_terms
    SettingsInfoModal.FAQ -> R.string.settings_faq
    SettingsInfoModal.DIAGNOSTICS -> R.string.settings_report_problem
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    shape = AppShapes.dialog,
    title = { Text(stringResource(titleRes)) },
    text = {
      Column(
        modifier = Modifier
          .fillMaxWidth()
          .verticalScroll(rememberScrollState()),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        when (modal) {
          SettingsInfoModal.LICENSES -> {
            Text(
              text = "PDF Tools contains zero AGPL dependencies. All bundled open-source libraries and licenses:",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            OPEN_SOURCE_LICENSES.forEach { (lib, license) ->
              Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                Text(lib, style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.SemiBold)
                Text(license, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
              HorizontalDivider()
            }
          }

          SettingsInfoModal.PRIVACY -> {
            Text(
              text = "1. 100% On-Device by Default\nAll PDF editing, merging, OCR, signing, invoicing, and reading run locally on your device. No account, no sign-in, no ads, and zero analytics trackers.\n\n" +
                "2. Optional Self-Hosted Server\nOnly if you explicitly enter a server URL in Settings > Conversion server will PUB, PS, OFD, or high-fidelity Office files be uploaded to your own server.\n\n" +
                "3. Storage & Backups\nApp cloud backup (allowBackup) is disabled so sensitive PDFs, invoices, and certificates never leave your device automatically. Temporary scratch files live in private no-backup storage and are deleted automatically.\n\n" +
                "4. Diagnostics\nLocal crash logs are OFF by default and scrub file paths and content URIs before saving.",
              style = MaterialTheme.typography.bodySmall,
            )
          }

          SettingsInfoModal.SERVER_PRIVACY -> {
            Text(
              text = "Optional Self-Hosted Conversion Server\n\n" +
                "• Default behavior: PDF Tools works offline without a server. Nothing leaves your phone unless you configure a server URL and confirm an upload.\n\n" +
                "• What leaves your device: Only the file you choose to convert (and its target format), sent over HTTPS to the server URL you entered, authenticated with your encrypted API token.\n\n" +
                "• Retention & deletion: The official PDF Tools server container writes each job to an isolated temporary directory, wipes the uploaded input as soon as conversion finishes, and deletes the converted output immediately after download (or when the 10-minute TTL expires).\n\n" +
                "• Logs: The official server logs only job ID, operation name, file-size bucket, duration, and status code. It never logs filenames, document content, or user identities.\n\n" +
                "• Operator note: Because you choose the server URL, actual retention and security depend on whoever operates that server. If you host it for others and enable it by default in a public app store build, disclose file uploads in Google Play Data safety.",
              style = MaterialTheme.typography.bodySmall,
            )
          }

          SettingsInfoModal.TERMS -> {
            Text(
              text = "PDF Tools is provided as-is for personal and business document management. You remain solely responsible for verifying legal, tax, and archival compliance (such as GST/ZUGFeRD/Factur-X invoices, PDF/A archives, and cryptographic signatures) before filing or distributing documents.",
              style = MaterialTheme.typography.bodySmall,
            )
          }

          SettingsInfoModal.FAQ -> {
            Text(
              text = "Q: Do I need an internet connection?\nA: No. Over 95% of tools run completely offline on your phone. Only PUB, PS, OFD, and optional LibreOffice high-fidelity Office exports require a self-hosted conversion server.\n\n" +
                "Q: Why does Android already have 'Save as PDF'?\nA: Android's built-in printer saves directly to Downloads. PDF Tools – Save as PDF stores printed documents into your private library with page counts and lets you immediately merge, compress, OCR, or sign them.\n\n" +
                "Q: Why can't a recent external file open after a reboot?\nA: Android SAF permissions on external folders can expire. Pick the file again or save a copy in PDF Tools Library.\n\n" +
                "Q: How do I move my invoices and settings to a new phone?\nA: Use Settings > Backup & Restore > Export full backup (JSON) and import it on your new device.",
              style = MaterialTheme.typography.bodySmall,
            )
          }

          SettingsInfoModal.DIAGNOSTICS -> {
            Text(
              text = "Review the non-sensitive diagnostics below before sharing. No document names, file paths, or personal data are included.",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
              text = diagnosticsText,
              style = MaterialTheme.typography.bodySmall,
            )
          }
        }
      }
    },
    confirmButton = {
      if (modal == SettingsInfoModal.DIAGNOSTICS) {
        Button(
          onClick = {
            val intent = Intent(Intent.ACTION_SEND).apply {
              type = "text/plain"
              putExtra(Intent.EXTRA_SUBJECT, "PDF Tools Problem Report")
              putExtra(Intent.EXTRA_TEXT, diagnosticsText)
            }
            runCatching { context.startActivity(Intent.createChooser(intent, "Share diagnostics")) }
            onDismiss()
          },
        ) {
          Text(stringResource(R.string.action_share))
        }
      } else {
        TextButton(onClick = onDismiss) {
          Text(stringResource(R.string.action_close))
        }
      }
    },
    dismissButton = {
      if (modal == SettingsInfoModal.DIAGNOSTICS) {
        TextButton(onClick = onDismiss) {
          Text(stringResource(R.string.action_cancel))
        }
      }
    },
  )
}
