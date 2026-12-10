package com.pdftools.feature.viewcheck

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AddModerator
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.GppBad
import androidx.compose.material.icons.rounded.GppGood
import androidx.compose.material.icons.rounded.GppMaybe
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.compose.ui.text.style.TextOverflow
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.usecase.SignatureTrustStatus
import com.pdftools.core.pdf.usecase.VerifiedSignatureDetail
import com.pdftools.core.ui.components.EmptyState
import com.pdftools.core.ui.components.ErrorState
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.ToolIconBox
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandAmberStar
import com.pdftools.core.ui.theme.BrandCoralDark
import com.pdftools.core.ui.theme.BrandEmerald
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.launch

/**
 * Tool 5: Verify Digital Signatures (`ToolIds.VERIFY_SIGNATURES`).
 * Uses BouncyCastle via WorkManager to verify PKCS#7 / CAdES / RFC 3161 signatures,
 * checks byte-range digest integrity & incremental post-signing modifications,
 * supports Android system trust store + user-importable X.509 certificates (Room),
 * offers opt-in online CRL/OCSP revocation checking, displays explicit trust disclaimer,
 * and exports PDF & JSON reports.
 */
@Composable
fun VerifySignaturesScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  viewModel: ViewCheckViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val scope = rememberCoroutineScope()
  val progress by viewModel.workProgress.collectAsStateWithLifecycle()
  val report by viewModel.signatureReport.collectAsStateWithLifecycle()
  val trustedCerts by viewModel.trustedCerts.collectAsStateWithLifecycle()

  var selectedPdf by remember { mutableStateOf<PickedLocalPdf?>(null) }
  var checkOnlineRevocation by remember { mutableStateOf(false) }

  LaunchedEffect(Unit) {
    viewModel.consumePendingHandoffFile()?.let { picked ->
      selectedPdf = picked
      viewModel.runVerifySignatures(picked, checkOnlineRevocation)
    }
  }

  val pickPdfLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        scope.launch {
          viewModel.copyPickedUri(uri, prefix = "sig_").onSuccess { picked ->
            selectedPdf = picked
            viewModel.runVerifySignatures(picked, checkOnlineRevocation)
          }
        }
      }
    }

  val importCertLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        viewModel.importTrustedCertificate(uri)
      }
    }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = "Verify Signatures",
      subtitle = "PKCS#7, CAdES & RFC 3161 trust verification",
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
          toolTitle = "Verify Signatures",
          isFavorite = isFavorite,
          onToggleFavorite = onToggleFavorite,
        )
      },
    ) { innerPadding, horizontalPadding ->
      LazyColumn(
        contentPadding =
          PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = innerPadding.calculateTopPadding() + AppSpacing.md,
            bottom = innerPadding.calculateBottomPadding() + AppSpacing.xxl,
          ),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
        modifier = Modifier.fillMaxSize().testTag("verify_signatures_screen"),
      ) {
        item(key = "controls") {
          GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              Text(
                text = selectedPdf?.displayName ?: "Select a signed PDF to verify",
                style = MaterialTheme.typography.titleSmall,
              )

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                Column(modifier = Modifier.weight(1f)) {
                  Text("Check online revocation (CRL/OCSP)", style = MaterialTheme.typography.bodyMedium)
                  Text(
                    text = "Optional network call to certificate CRL endpoints. Off by default for privacy.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
                Switch(
                  checked = checkOnlineRevocation,
                  onCheckedChange = { checkOnlineRevocation = it },
                  modifier = Modifier.testTag("sig_online_revocation_switch"),
                )
              }

              if (progress.isRunning) {
                LinearProgressIndicator(progress = { progress.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text(progress.statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                TonalButton(text = "Cancel", onClick = { viewModel.cancelActiveWork() }, modifier = Modifier.fillMaxWidth())
              } else {
                PrimaryButton(
                  text = if (selectedPdf == null) "Select signed PDF" else "Verify PDF",
                  icon = Icons.Rounded.FolderOpen,
                  categoryAccent = accent,
                  onClick = { pickPdfLauncher.launch(arrayOf("application/pdf")) },
                  modifier = Modifier.fillMaxWidth().testTag("verify_sig_pick_button"),
                )
                if (selectedPdf != null) {
                  TonalButton(
                    text = "Re-verify current PDF",
                    icon = Icons.Rounded.VerifiedUser,
                    onClick = { viewModel.runVerifySignatures(selectedPdf!!, checkOnlineRevocation) },
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }
            }
          }
        }

        // User Trust List management
        item(key = "trust_list") {
          GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("User Trusted Certificates (${trustedCerts.size})", style = MaterialTheme.typography.titleSmall)
              }
              Text(
                text = "Import corporate, government, or self-signed CA root certificates (.cer, .crt, .pem) to trust them alongside Android's system CA store.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              TonalButton(
                text = "Import trusted certificate (.cer / .pem)",
                icon = Icons.Rounded.AddModerator,
                onClick = { importCertLauncher.launch(arrayOf("*/*")) },
                modifier = Modifier.fillMaxWidth().testTag("sig_import_cert_button"),
              )
              trustedCerts.forEach { cert ->
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.SpaceBetween,
                ) {
                  Column(modifier = Modifier.weight(1f)) {
                    Text(cert.subjectName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(cert.issuerName, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
                  }
                  IconButton(
                    onClick = { viewModel.deleteTrustedCertificate(cert.sha256Fingerprint) },
                    modifier = Modifier.size(AppSpacing.minTouchTarget),
                  ) {
                    Icon(Icons.Rounded.Delete, contentDescription = "Remove trusted certificate")
                  }
                }
              }
            }
          }
        }

        progress.errorMessage?.let { err ->
          item(key = "error") {
            ErrorState(headline = "Signature verification failed", cause = err, retryLabel = "Retry", onRetry = {
              selectedPdf?.let { viewModel.runVerifySignatures(it, checkOnlineRevocation) }
            })
          }
        }

        val rep = report
        if (rep != null) {
          item(key = "disclaimer_and_export") {
            GlassCard(elevation = GlassElevation.FLAT, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
              Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm), verticalAlignment = Alignment.Top) {
                  Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                  Text(rep.trustDisclaimer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                }
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                  TonalButton(
                    text = "Export PDF",
                    icon = Icons.Rounded.PictureAsPdf,
                    onClick = {
                      viewModel.exportSignatureReport(asJson = false) { f, mime ->
                        val share = viewModel.outputWriter.createShareIntent(f, mime)
                        runCatching { context.startActivity(Intent.createChooser(share, "Share Signature Report")) }
                      }
                    },
                    modifier = Modifier.weight(1f),
                  )
                  TonalButton(
                    text = "Export JSON",
                    icon = Icons.Rounded.Description,
                    onClick = {
                      viewModel.exportSignatureReport(asJson = true) { f, mime ->
                        val share = viewModel.outputWriter.createShareIntent(f, mime)
                        runCatching { context.startActivity(Intent.createChooser(share, "Share Signature JSON")) }
                      }
                    },
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }

          if (rep.signatures.isEmpty()) {
            item(key = "no_sigs") {
              EmptyState(
                headline = "No digital signatures found",
                body = "\"${rep.fileName}\" does not contain any cryptographic PDF signature or document timestamp dictionaries.",
                icon = Icons.Rounded.VerifiedUser,
              )
            }
          } else {
            item(key = "sigs_header") {
              SectionHeader(title = "Signatures (${rep.totalSignatures})", accent = accent)
            }
            items(rep.signatures) { sig ->
              SignatureDetailCard(sig = sig)
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SignatureDetailCard(sig: VerifiedSignatureDetail) {
  val statusTint =
    when (sig.status) {
      SignatureTrustStatus.VALID -> BrandEmerald
      SignatureTrustStatus.VALID_WITH_WARNINGS -> BrandAmberStar
      SignatureTrustStatus.UNKNOWN_TRUST -> BrandAmberStar
      SignatureTrustStatus.INVALID -> BrandCoralDark
    }
  val statusIcon =
    when (sig.status) {
      SignatureTrustStatus.VALID -> Icons.Rounded.GppGood
      SignatureTrustStatus.VALID_WITH_WARNINGS,
      SignatureTrustStatus.UNKNOWN_TRUST -> Icons.Rounded.GppMaybe
      SignatureTrustStatus.INVALID -> Icons.Rounded.GppBad
    }

  Surface(
    shape = AppShapes.card,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(AppSpacing.hairline, statusTint),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(AppSpacing.lg),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Icon(statusIcon, contentDescription = sig.status.label, tint = statusTint)
        Column(modifier = Modifier.weight(1f)) {
          Text(sig.signerName.ifBlank { sig.fieldName }, style = MaterialTheme.typography.titleSmall)
          Text(sig.status.label, style = MaterialTheme.typography.labelMedium, color = statusTint)
        }
      }

      Text(sig.statusReason, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      HorizontalDivider()

      SigDetailLine("Field / SubFilter", "${sig.fieldName} • ${sig.subFilter}")
      SigDetailLine("Cryptographic integrity", if (sig.cryptographicIntegrityValid) "Intact (digest matches)" else "FAILED (bytes modified)")
      SigDetailLine("Covers whole document", if (sig.coversWholeDocument) "Yes" else "No (incremental updates appended)")
      SigDetailLine("Algorithms", "${sig.digestAlgorithm} / ${sig.signatureAlgorithm}")
      sig.claimedSigningTimeIso?.let { SigDetailLine("Claimed signing time", it) }
      sig.rfc3161TimestampIso?.let { ts ->
        val validLabel = if (sig.rfc3161TimestampValid == true) "Verified" else "Unverified"
        SigDetailLine("RFC 3161 timestamp", "$ts ($validLabel)")
      }
      SigDetailLine(
        "Trust store",
        when {
          sig.trustedBySystemStore -> "Trusted by Android system store"
          sig.trustedByUserStore -> "Trusted by user trust list"
          else -> "Not anchored in system or user trust store"
        },
      )
      SigDetailLine("Revocation check", sig.revocationStatus.label)
      if (sig.reason.isNotBlank()) SigDetailLine("Reason", sig.reason)
      if (sig.location.isNotBlank()) SigDetailLine("Location", sig.location)

      if (sig.incrementalChanges.hasChangesAfterSigning) {
        HorizontalDivider()
        Text("Changes after this signature:", style = MaterialTheme.typography.labelMedium, color = BrandAmberStar)
        sig.incrementalChanges.details.forEach { d ->
          Text("• $d", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
        }
      }

      if (sig.certificateChain.isNotEmpty()) {
        HorizontalDivider()
        Text("Certificate chain (${sig.certificateChain.size})", style = MaterialTheme.typography.labelMedium)
        sig.certificateChain.forEachIndexed { idx, cert ->
          Text(
            text = "${idx + 1}. ${cert.subject} (Issuer: ${cert.issuer}) • Valid: ${cert.notBeforeIso} → ${cert.notAfterIso}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (cert.keyUsages.isNotEmpty()) {
            Text(
              text = "   Key usage: ${cert.keyUsages.joinToString(", ")}",
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      if (sig.warnings.isNotEmpty()) {
        HorizontalDivider()
        sig.warnings.forEach { w ->
          Text("Warning: $w", style = MaterialTheme.typography.bodySmall, color = BrandAmberStar)
        }
      }
    }
  }
}

@Composable
private fun SigDetailLine(label: String, value: String) {
  Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
    Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    Text(value, style = MaterialTheme.typography.bodySmall, maxLines = 2, overflow = TextOverflow.Ellipsis)
  }
}
