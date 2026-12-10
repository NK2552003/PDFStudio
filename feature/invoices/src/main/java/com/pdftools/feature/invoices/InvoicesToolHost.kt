package com.pdftools.feature.invoices

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.components.PasswordDialog
import com.pdftools.core.ui.components.PdfViewerDialog
import com.pdftools.core.ui.components.ToolWorkflowScaffold
import com.pdftools.core.ui.theme.ProvideCategoryAccent

/**
 * Host entry-point for all 6 Phase 6 Invoice tools, guarded by the optional offline biometric lock.
 */
@Composable
fun InvoicesToolHost(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  viewModel: InvoicesViewModel = hiltViewModel(),
) {
  val uiState by viewModel.uiState.collectAsStateWithLifecycle()
  val savedInvoices by viewModel.savedInvoices.collectAsStateWithLifecycle()
  val businessProfiles by viewModel.businessProfiles.collectAsStateWithLifecycle()
  val clients by viewModel.clients.collectAsStateWithLifecycle()
  val catalogItems by viewModel.catalogItems.collectAsStateWithLifecycle()
  val visualTemplates by viewModel.visualTemplates.collectAsStateWithLifecycle()
  val prefs by viewModel.preferences.collectAsStateWithLifecycle()

  ProvideCategoryAccent(tool.primaryCategory) {
    InvoiceBiometricLockGate(
      lockEnabled = prefs.invoiceAppLockEnabled,
      onNavigateBack = onNavigateBack,
    ) {
      when (tool.id) {
        ToolIds.CREATE_INVOICE -> {
          CreateInvoiceScreen(
            uiState = uiState,
            savedInvoices = savedInvoices,
            businessProfiles = businessProfiles,
            clients = clients,
            catalogItems = catalogItems,
            visualTemplates = visualTemplates,
            appLockEnabled = prefs.invoiceAppLockEnabled,
            viewModel = viewModel,
            onNavigateBack = onNavigateBack,
          )
        }

        ToolIds.CREATE_INVOICE_VISUAL -> {
          VisualInvoiceEditorScreen(
            uiState = uiState,
            savedTemplates = visualTemplates,
            viewModel = viewModel,
            onNavigateBack = onNavigateBack,
          )
        }

        ToolIds.CREATE_E_INVOICE -> {
          CreateEInvoiceScreen(
            uiState = uiState,
            savedInvoices = savedInvoices,
            viewModel = viewModel,
            onNavigateBack = onNavigateBack,
          )
        }

        ToolIds.PDF_TO_E_INVOICE -> {
          PdfToEInvoiceScreen(
            uiState = uiState,
            viewModel = viewModel,
            onNavigateBack = onNavigateBack,
          )
        }

        ToolIds.XML_E_INVOICE_TO_PDF -> {
          XmlEInvoiceToPdfScreen(
            uiState = uiState,
            viewModel = viewModel,
            onNavigateBack = onNavigateBack,
          )
        }

        ToolIds.VALIDATE_E_INVOICE -> {
          ValidateEInvoiceScreen(
            uiState = uiState,
            serverBaseUrl = serverBaseUrl,
            viewModel = viewModel,
            onOpenSettings = onOpenSettings,
            onNavigateBack = onNavigateBack,
          )
        }

        else -> {
          ToolWorkflowScaffold(
            tool = tool,
            isFavorite = isFavorite,
            serverBaseUrl = serverBaseUrl,
            onNavigateBack = onNavigateBack,
            onToggleFavorite = onToggleFavorite,
            onOpenSettings = onOpenSettings,
          )
        }
      }

      // Live PDF Preview overlay
      uiState.previewPdfFile?.let { file ->
        PdfViewerDialog(
          file = file,
          displayName = uiState.previewDisplayName,
          pdfRepository = viewModel.pdfRepository,
          onDismiss = { viewModel.closePreview() },
        )
      }

      // Password prompt for encrypted PDF inputs
      uiState.passwordPromptFileName?.let { fileName ->
        PasswordDialog(
          fileName = fileName,
          errorMessage = uiState.passwordPromptError,
          onConfirm = { pwd -> viewModel.submitPasswordForPendingFile(pwd) },
          onDismiss = { viewModel.dismissPasswordDialog() },
        )
      }
    }
  }
}
