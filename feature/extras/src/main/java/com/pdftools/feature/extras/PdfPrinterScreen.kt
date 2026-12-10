package com.pdftools.feature.extras

import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.text.format.Formatter
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.material.icons.filled.Build
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Print
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.outlined.StarBorder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.FileProvider
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.ViewModel
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.local.LibraryFileEntity
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.repository.LibraryRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import dagger.hilt.android.lifecycle.HiltViewModel
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import java.io.File
import java.text.DateFormat
import java.util.Date
import javax.inject.Inject

@HiltViewModel
class PdfPrinterViewModel @Inject constructor(
  libraryRepository: LibraryRepository,
  val workspaceManager: PdfWorkspaceManager,
) : ViewModel() {

  val printedFiles: StateFlow<List<LibraryFileEntity>> =
    libraryRepository.libraryFilesFlow
      .map { list -> list.filter { it.source == "PRINTER" } }
      .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())
}

/**
 * Checks whether our PrintService is currently enabled in Android system printing settings.
 */
fun isPdfToolsPrintServiceEnabled(context: Context): Boolean {
  val enabledServices = runCatching {
    Settings.Secure.getString(context.contentResolver, "enabled_print_services")
  }.getOrNull().orEmpty()
  val disabledServices = runCatching {
    Settings.Secure.getString(context.contentResolver, "disabled_print_services")
  }.getOrNull().orEmpty()
  val pkg = context.packageName
  if (disabledServices.contains(pkg)) return false
  if (enabledServices.contains(pkg)) return true
  // On Android 9+, print services can be enabled by default unless explicitly listed in disabled_print_services
  return disabledServices.isBlank() && enabledServices.isBlank()
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PdfPrinterScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenInViewer: (File, String) -> Unit,
  onUseInAnotherTool: (File) -> Unit,
  viewModel: PdfPrinterViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val lifecycleOwner = LocalLifecycleOwner.current
  val printedFiles by viewModel.printedFiles.collectAsStateWithLifecycle()
  var isEnabled by remember { mutableStateOf(isPdfToolsPrintServiceEnabled(context)) }
  val dateFormatter = remember { DateFormat.getDateTimeInstance(DateFormat.MEDIUM, DateFormat.SHORT) }

  // Refresh live "Enabled / Not enabled" status whenever user returns from system settings
  DisposableEffect(lifecycleOwner) {
    val observer = LifecycleEventObserver { _, event ->
      if (event == Lifecycle.Event.ON_RESUME) {
        isEnabled = isPdfToolsPrintServiceEnabled(context)
      }
    }
    lifecycleOwner.lifecycle.addObserver(observer)
    onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
  }

  ScreenScaffold(
    title = stringResource(R.string.tool_pdf_printer),
    onNavigateBack = onNavigateBack,
    backContentDescription = stringResource(R.string.cd_back),
    backTestTag = "printer_back_button",
    actions = {
      IconButton(
        onClick = onToggleFavorite,
        modifier = Modifier.testTag("printer_favorite_button"),
      ) {
        Icon(
          imageVector = if (isFavorite) Icons.Filled.Star else Icons.Outlined.StarBorder,
          contentDescription = stringResource(
            if (isFavorite) R.string.cd_favorite_remove else R.string.cd_favorite_add,
            stringResource(R.string.tool_pdf_printer),
          ),
        )
      }
    },
  ) { innerPadding, horizontalPadding ->
    LazyColumn(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(horizontal = horizontalPadding),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      item { Spacer(Modifier.height(AppSpacing.xs)) }

      // Live status & deep-link setup card
      item {
        GlassCard(elevation = GlassElevation.RAISED) {
          Column(
            modifier = Modifier.padding(AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
              ) {
                Icon(
                  imageVector = Icons.Filled.Print,
                  contentDescription = null,
                  tint = MaterialTheme.colorScheme.primary,
                  modifier = Modifier.size(AppSpacing.iconLg),
                )
                Column {
                  Text(
                    text = stringResource(R.string.printer_service_name),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.SemiBold,
                  )
                  Text(
                    text = stringResource(R.string.printer_setup_title),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }

              Surface(
                shape = AppShapes.badge,
                color = if (isEnabled) {
                  MaterialTheme.colorScheme.primaryContainer
                } else {
                  MaterialTheme.colorScheme.errorContainer
                },
                modifier = Modifier.testTag("printer_status_badge"),
              ) {
                Row(
                  modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                ) {
                  Icon(
                    imageVector = if (isEnabled) Icons.Filled.CheckCircle else Icons.Filled.Warning,
                    contentDescription = null,
                    modifier = Modifier.size(AppSpacing.iconSm),
                    tint = if (isEnabled) {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                      MaterialTheme.colorScheme.onErrorContainer
                    },
                  )
                  Text(
                    text = stringResource(
                      if (isEnabled) R.string.printer_status_enabled else R.string.printer_status_not_enabled
                    ),
                    style = MaterialTheme.typography.labelMedium,
                    color = if (isEnabled) {
                      MaterialTheme.colorScheme.onPrimaryContainer
                    } else {
                      MaterialTheme.colorScheme.onErrorContainer
                    },
                  )
                }
              }
            }

            Text(
              text = stringResource(R.string.printer_setup_steps),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            Button(
              onClick = {
                val intent = Intent(Settings.ACTION_PRINT_SETTINGS).apply {
                  addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                }
                runCatching { context.startActivity(intent) }.onFailure {
                  runCatching {
                    context.startActivity(
                      Intent(Settings.ACTION_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
                    )
                  }
                }
              },
              modifier = Modifier
                .fillMaxWidth()
                .testTag("open_printing_settings_button"),
              shape = AppShapes.button,
            ) {
              Icon(Icons.Filled.Settings, contentDescription = null)
              Spacer(Modifier.size(AppSpacing.sm))
              Text(stringResource(R.string.printer_open_system_settings))
            }
          }
        }
      }

      // Honest comparison with Android's built-in "Save as PDF"
      item {
        GlassCard(elevation = GlassElevation.FLAT) {
          Column(
            modifier = Modifier.padding(AppSpacing.lg),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
          ) {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              Icon(
                imageVector = Icons.Filled.Info,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(AppSpacing.iconMd),
              )
              Text(
                text = stringResource(R.string.printer_honest_note_title),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
              )
            }
            Text(
              text = stringResource(R.string.printer_honest_note_body),
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          }
        }
      }

      item {
        Text(
          text = stringResource(R.string.printer_recent_jobs),
          style = MaterialTheme.typography.titleSmall,
          fontWeight = FontWeight.SemiBold,
          modifier = Modifier.padding(top = AppSpacing.sm),
        )
      }

      if (printedFiles.isEmpty()) {
        item {
          GlassCard(elevation = GlassElevation.FLAT) {
            Text(
              text = stringResource(R.string.printer_no_jobs),
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(AppSpacing.lg),
            )
          }
        }
      } else {
        items(printedFiles, key = { it.id }) { entry ->
          val file = File(entry.filePath)
          GlassCard(elevation = GlassElevation.FLAT) {
            Column(
              modifier = Modifier.padding(AppSpacing.md),
              verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              Text(
                text = entry.displayName,
                style = MaterialTheme.typography.titleSmall,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
              )
              Text(
                text = "${entry.sourceApp.ifBlank { "Android Print" }} · ${entry.pageCount} p · " +
                  "${Formatter.formatShortFileSize(context, entry.fileSizeBytes)} · " +
                  dateFormatter.format(Date(entry.createdAtMillis)),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
              ) {
                FilledTonalButton(
                  onClick = { if (file.exists()) onOpenInViewer(file, entry.displayName) },
                  enabled = file.exists(),
                  modifier = Modifier.weight(1f),
                  shape = AppShapes.button,
                ) {
                  Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null, modifier = Modifier.size(AppSpacing.iconSm))
                  Spacer(Modifier.size(AppSpacing.xs))
                  Text(stringResource(R.string.action_open_in_reader), maxLines = 1)
                }
                OutlinedButton(
                  onClick = { if (file.exists()) onUseInAnotherTool(file) },
                  enabled = file.exists(),
                  modifier = Modifier.weight(1f),
                  shape = AppShapes.button,
                ) {
                  Icon(Icons.Filled.Build, contentDescription = null, modifier = Modifier.size(AppSpacing.iconSm))
                  Spacer(Modifier.size(AppSpacing.xs))
                  Text(stringResource(R.string.action_use_in_tool), maxLines = 1)
                }
              }
            }
          }
        }
      }

      item { Spacer(Modifier.height(AppSpacing.xxl)) }
    }
  }
}

data class PrinterJobResultPayload(
  val libraryId: Long,
  val filePath: String,
  val displayName: String,
  val sourceApp: String,
  val pageCount: Int,
  val fileSizeBytes: Long,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PrinterJobResultScreen(
  payload: PrinterJobResultPayload,
  onDismiss: () -> Unit,
  onOpenInViewer: (File, String) -> Unit,
  onUseInAnotherTool: (File) -> Unit,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val snackbarHostState = remember { SnackbarHostState() }
  val file = remember(payload.filePath) { File(payload.filePath) }

  val saveToLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/pdf"),
  ) { targetUri: Uri? ->
    if (targetUri != null && file.exists()) {
      scope.launch {
        runCatching {
          context.contentResolver.openOutputStream(targetUri)?.use { out ->
            file.inputStream().use { input -> input.copyTo(out) }
          }
        }.onSuccess {
          snackbarHostState.showSnackbar("Saved copy to selected folder.")
        }.onFailure { err ->
          snackbarHostState.showSnackbar(err.message ?: "Unable to save copy.")
        }
      }
    }
  }

  ScreenScaffold(
    title = stringResource(R.string.printer_job_saved_title),
    onNavigateBack = onDismiss,
    backContentDescription = stringResource(R.string.cd_back),
    backTestTag = "printer_result_close_button",
    snackbarHost = { SnackbarHost(snackbarHostState) },
  ) { innerPadding, horizontalPadding ->
    Column(
      modifier = Modifier
        .fillMaxSize()
        .padding(innerPadding)
        .padding(horizontal = horizontalPadding, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
    ) {
      GlassCard(elevation = GlassElevation.RAISED) {
        Column(
          modifier = Modifier.padding(AppSpacing.xl),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          Icon(
            imageVector = Icons.Filled.CheckCircle,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(AppSpacing.glyphMd),
          )
          Text(
            text = payload.displayName,
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = stringResource(R.string.printer_job_source, payload.sourceApp.ifBlank { "Android Print" }),
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          Text(
            text = "${payload.pageCount} pages · ${Formatter.formatShortFileSize(context, payload.fileSizeBytes)}",
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.primary,
          )
        }
      }

      Button(
        onClick = { if (file.exists()) onOpenInViewer(file, payload.displayName) },
        enabled = file.exists(),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("printer_result_open_button"),
        shape = AppShapes.button,
      ) {
        Icon(Icons.AutoMirrored.Filled.MenuBook, contentDescription = null)
        Spacer(Modifier.size(AppSpacing.sm))
        Text(stringResource(R.string.action_open_in_reader))
      }

      FilledTonalButton(
        onClick = { if (file.exists()) onUseInAnotherTool(file) },
        enabled = file.exists(),
        modifier = Modifier
          .fillMaxWidth()
          .testTag("printer_result_use_tool_button"),
        shape = AppShapes.button,
      ) {
        Icon(Icons.Filled.Build, contentDescription = null)
        Spacer(Modifier.size(AppSpacing.sm))
        Text(stringResource(R.string.action_use_in_tool))
      }

      Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        OutlinedButton(
          onClick = { saveToLauncher.launch(payload.displayName) },
          enabled = file.exists(),
          modifier = Modifier
            .weight(1f)
            .testTag("printer_result_save_button"),
          shape = AppShapes.button,
        ) {
          Icon(Icons.Filled.Download, contentDescription = null)
          Spacer(Modifier.size(AppSpacing.xs))
          Text(stringResource(R.string.action_save_to))
        }
        OutlinedButton(
          onClick = {
            if (file.exists()) {
              runCatching {
                val uri = FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
                val shareIntent = Intent(Intent.ACTION_SEND).apply {
                  type = "application/pdf"
                  putExtra(Intent.EXTRA_STREAM, uri)
                  addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
                }
                context.startActivity(Intent.createChooser(shareIntent, payload.displayName))
              }
            }
          },
          enabled = file.exists(),
          modifier = Modifier
            .weight(1f)
            .testTag("printer_result_share_button"),
          shape = AppShapes.button,
        ) {
          Icon(Icons.Filled.Share, contentDescription = null)
          Spacer(Modifier.size(AppSpacing.xs))
          Text(stringResource(R.string.action_share))
        }
      }
    }
  }
}
