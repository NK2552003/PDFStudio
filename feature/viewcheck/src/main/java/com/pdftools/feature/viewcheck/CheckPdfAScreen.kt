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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Archive
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Verified
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.usecase.PdfAComplianceStatus
import com.pdftools.core.pdf.usecase.PdfAFindingSeverity
import com.pdftools.core.pdf.usecase.PdfARuleFinding
import com.pdftools.core.ui.components.ErrorState
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.LocalOpenTool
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
 * Tool 4: Check PDF/A Compliance (`ToolIds.CHECK_PDFA`).
 * Auto-detects declared PDF/A level, evaluates ISO 19005-1/2/3 core archival rules via WorkManager,
 * explicitly labels results as "Core rules checked", displays per-rule explanations with page numbers,
 * exports PDF/JSON reports, and offers direct handoff to the Phase 3 "Convert to PDF/A" tool.
 */
@Composable
fun CheckPdfAScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  viewModel: ViewCheckViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val openTool = LocalOpenTool.current
  val scope = rememberCoroutineScope()
  val progress by viewModel.workProgress.collectAsStateWithLifecycle()
  val report by viewModel.pdfAReport.collectAsStateWithLifecycle()

  var selectedPdf by remember { mutableStateOf<PickedLocalPdf?>(null) }

  LaunchedEffect(Unit) {
    viewModel.consumePendingHandoffFile()?.let { picked ->
      selectedPdf = picked
      viewModel.runPdfACheck(picked)
    }
  }

  val pickPdfLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri: Uri? ->
      if (uri != null) {
        scope.launch {
          viewModel.copyPickedUri(uri, prefix = "pdfa_chk_").onSuccess { picked ->
            selectedPdf = picked
            viewModel.runPdfACheck(picked)
          }
        }
      }
    }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = "Check PDF/A",
      subtitle = "ISO 19005 archival core rules inspection",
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
          toolTitle = "Check PDF/A",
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
        modifier = Modifier.fillMaxSize().testTag("check_pdfa_screen"),
      ) {
        item(key = "picker") {
          GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              Text(
                text = selectedPdf?.displayName ?: "Select a PDF to inspect archival compliance",
                style = MaterialTheme.typography.titleSmall,
              )
              Text(
                text = "Automatically detects declared PDF/A-1b, 2b, or 3b level from XMP metadata and runs ISO 19005 core rules on-device.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              if (progress.isRunning) {
                LinearProgressIndicator(progress = { progress.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text(progress.statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                TonalButton(text = "Cancel", onClick = { viewModel.cancelActiveWork() }, modifier = Modifier.fillMaxWidth())
              } else {
                PrimaryButton(
                  text = if (selectedPdf == null) "Select PDF to check" else "Check another PDF",
                  icon = Icons.Rounded.FolderOpen,
                  categoryAccent = accent,
                  onClick = { pickPdfLauncher.launch(arrayOf("application/pdf")) },
                  modifier = Modifier.fillMaxWidth().testTag("check_pdfa_pick_button"),
                )
              }
            }
          }
        }

        progress.errorMessage?.let { err ->
          item(key = "error") {
            ErrorState(headline = "PDF/A check failed", cause = err, retryLabel = "Retry", onRetry = {
              selectedPdf?.let { viewModel.runPdfACheck(it) }
            })
          }
        }

        val rep = report
        if (rep != null) {
          item(key = "status_card") {
            val statusColor =
              when (rep.status) {
                PdfAComplianceStatus.CORE_RULES_PASSED -> BrandEmerald
                PdfAComplianceStatus.NOT_COMPLIANT -> BrandCoralDark
                PdfAComplianceStatus.CANNOT_DETERMINE -> BrandAmberStar
              }
            val statusIcon =
              when (rep.status) {
                PdfAComplianceStatus.CORE_RULES_PASSED -> Icons.Rounded.Verified
                PdfAComplianceStatus.NOT_COMPLIANT -> Icons.Rounded.Error
                PdfAComplianceStatus.CANNOT_DETERMINE -> Icons.Rounded.Warning
              }

            GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
              Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                  Icon(statusIcon, contentDescription = null, tint = statusColor)
                  Column(modifier = Modifier.weight(1f)) {
                    Text(rep.status.label, style = MaterialTheme.typography.titleMedium, color = statusColor)
                    Text(
                      text = "Declared: ${rep.declaredLevel ?: "Not declared"}  •  Profile: ${rep.evaluatedProfile}",
                      style = MaterialTheme.typography.labelMedium,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }

                // Explicit scope disclaimer ("Core rules checked" — never claim full veraPDF certification)
                Surface(
                  shape = AppShapes.chip,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth().padding(AppSpacing.sm),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                    verticalAlignment = Alignment.Top,
                  ) {
                    Icon(Icons.Rounded.Info, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                    Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                      Text(rep.scopeLabel, style = MaterialTheme.typography.labelLarge, color = MaterialTheme.colorScheme.primary)
                      Text(rep.scopeDisclaimer, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                  }
                }

                Text(
                  text = "${rep.passedCount} passed  •  ${rep.errorCount} error(s)  •  ${rep.warningCount} warning(s)  (${rep.totalRulesChecked} rules checked)",
                  style = MaterialTheme.typography.labelLarge,
                )

                HorizontalDivider()

                if (rep.status != PdfAComplianceStatus.CORE_RULES_PASSED && selectedPdf != null) {
                  PrimaryButton(
                    text = "Convert to PDF/A",
                    icon = Icons.Rounded.Archive,
                    categoryAccent = accent,
                    onClick = { openTool?.invoke(ToolIds.PDF_TO_PDFA, selectedPdf!!.file) },
                    modifier = Modifier.fillMaxWidth().testTag("check_pdfa_convert_handoff"),
                  )
                }

                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                  TonalButton(
                    text = "Export PDF",
                    icon = Icons.Rounded.PictureAsPdf,
                    onClick = {
                      viewModel.exportPdfAReport(asJson = false) { f, mime ->
                        val share = viewModel.outputWriter.createShareIntent(f, mime)
                        runCatching { context.startActivity(Intent.createChooser(share, "Share PDF/A Report")) }
                      }
                    },
                    modifier = Modifier.weight(1f),
                  )
                  TonalButton(
                    text = "Export JSON",
                    icon = Icons.Rounded.Description,
                    onClick = {
                      viewModel.exportPdfAReport(asJson = true) { f, mime ->
                        val share = viewModel.outputWriter.createShareIntent(f, mime)
                        runCatching { context.startActivity(Intent.createChooser(share, "Share PDF/A JSON")) }
                      }
                    },
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }

          item(key = "findings_header") {
            SectionHeader(title = "Rule-by-rule findings", accent = accent, count = rep.findings.size)
          }

          items(rep.findings) { finding ->
            PdfAFindingRowCard(finding = finding)
          }
        }
      }
    }
  }
}

@Composable
private fun PdfAFindingRowCard(finding: PdfARuleFinding) {
  val tint =
    when (finding.severity) {
      PdfAFindingSeverity.PASS -> BrandEmerald
      PdfAFindingSeverity.WARNING -> BrandAmberStar
      PdfAFindingSeverity.ERROR -> BrandCoralDark
    }
  val icon =
    when (finding.severity) {
      PdfAFindingSeverity.PASS -> Icons.Rounded.CheckCircle
      PdfAFindingSeverity.WARNING -> Icons.Rounded.Warning
      PdfAFindingSeverity.ERROR -> Icons.Rounded.Error
    }

  Surface(
    shape = AppShapes.card,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth().padding(AppSpacing.md),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
      verticalAlignment = Alignment.Top,
    ) {
      Icon(icon, contentDescription = finding.severity.name, tint = tint)
      Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
          Text(finding.title, style = MaterialTheme.typography.titleSmall, modifier = Modifier.weight(1f))
          finding.pageNumber?.let { p ->
            Text("p.$p", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
          }
        }
        Text(finding.ruleReference, style = MaterialTheme.typography.labelSmall, color = tint)
        Text(finding.explanation, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
      }
    }
  }
}
