package com.pdftools.feature.home

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.HelpOutline
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.NetworkCheck
import androidx.compose.material.icons.rounded.Policy
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.pdftools.core.convert.ServerConversionClient
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.core.content.ContextCompat
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolViewMode
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.AppToastBanner
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.changeHighlight
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import kotlinx.coroutines.launch

@Composable
fun SettingsScreen(
  uiState: HomeUiState,
  onNavigateBack: () -> Unit,
  onSetThemeMode: (ThemeMode, Offset?) -> Unit,
  onSetViewMode: (ToolViewMode) -> Unit,
  onSetLanguage: (AppLanguage) -> Unit,
  onSetReduceMotion: (Boolean) -> Unit,
  onSetUseSystemFont: (Boolean) -> Unit,
  onSetShowDockBar: (Boolean) -> Unit,
  onSetAutoDeleteTempFiles: (Boolean) -> Unit,
  onSetCrashReportsOptIn: (Boolean) -> Unit,
  onSetAppLockEnabled: (Boolean) -> Unit,
  onSetInvoiceAppLockEnabled: (Boolean) -> Unit,
  onSetAppLockTimeoutSeconds: (Int) -> Unit,
  onSetDefaultOutputFolder: (String, String) -> Unit,
  onSetDefaultPageSize: (String) -> Unit,
  onSetDefaultImageQuality: (Int) -> Unit,
  onSetKeepOriginalDates: (Boolean) -> Unit,
  onSetMaxParallelJobs: (Int) -> Unit,
  onSetBatterySaverMode: (Boolean) -> Unit,
  onSetDefaultOcrLanguage: (String) -> Unit,
  onSetDefaultOcrEngine: (String) -> Unit,
  onSetNotificationsEnabled: (Boolean) -> Unit,
  onSaveServerConfig: (url: String, tokenDraft: String, certPinSha256: String, onResult: (Boolean, String) -> Unit) -> Unit,
  onClearServerApiToken: () -> Unit,
  onSetServerAskBeforeSending: (Boolean) -> Unit,
  onSetServerWaitForWifiOver20Mb: (Boolean) -> Unit,
  onRestoreHiddenTools: () -> Unit,
  onTestServerConnection: (url: String, tokenDraft: String, certPinDraft: String, onResult: (Boolean, String) -> Unit) -> Unit,
  onClearTempCache: ((Long) -> Unit) -> Unit,
  onClearHistory: () -> Unit,
  onClearSearchIndex: (() -> Unit) -> Unit,
  onExportFullBackup: suspend () -> String,
  onImportFullBackup: suspend (String) -> Result<String>,
  onBuildDiagnostics: () -> String,
  onRefreshStorage: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val scope = rememberCoroutineScope()
  val prefs = uiState.preferences

  var serverUrlDraft by remember(prefs.serverBaseUrl) { mutableStateOf(prefs.serverBaseUrl) }
  var serverTokenDraft by remember { mutableStateOf("") }
  var showServerToken by remember { mutableStateOf(false) }
  var serverPinDraft by remember(prefs.serverCertPinSha256) { mutableStateOf(prefs.serverCertPinSha256) }
  var serverStatusText by remember { mutableStateOf<String?>(null) }
  var serverStatusOk by remember { mutableStateOf<Boolean?>(null) }
  var toastMessage by remember { mutableStateOf<String?>(null) }
  var themeSegmentCenter by remember { mutableStateOf<Offset?>(null) }
  var activeModal by remember { mutableStateOf<SettingsInfoModal?>(null) }
  val systemAnimDisabled = remember(context) { MotionSpec.isSystemAnimatorDisabled(context) }

  val folderPicker = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocumentTree(),
  ) { uri: Uri? ->
    if (uri != null) {
      runCatching {
        context.contentResolver.takePersistableUriPermission(
          uri,
          Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION,
        )
      }
      val label = uri.lastPathSegment?.substringAfterLast(':') ?: uri.toString()
      onSetDefaultOutputFolder(uri.toString(), label)
      toastMessage = "Default output folder updated."
    }
  }

  val notificationPermissionLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.RequestPermission(),
  ) { granted ->
    onSetNotificationsEnabled(granted)
    toastMessage = if (granted) "Job notifications enabled." else "Notification permission denied."
  }

  val exportBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.CreateDocument("application/json"),
  ) { uri: Uri? ->
    if (uri != null) {
      scope.launch {
        runCatching {
          val payload = onExportFullBackup()
          context.contentResolver.openOutputStream(uri)?.use { out ->
            out.write(payload.toByteArray(Charsets.UTF_8))
          }
        }.onSuccess {
          toastMessage = "Full backup exported successfully."
        }.onFailure { err ->
          toastMessage = err.message ?: "Backup export failed."
        }
      }
    }
  }

  val importBackupLauncher = rememberLauncherForActivityResult(
    contract = ActivityResultContracts.OpenDocument(),
  ) { uri: Uri? ->
    if (uri != null) {
      scope.launch {
        val raw = runCatching {
          context.contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
        }.getOrNull()
        if (raw.isNullOrBlank()) {
          toastMessage = "Selected backup file was empty."
        } else {
          onImportFullBackup(raw)
            .onSuccess { msg -> toastMessage = msg }
            .onFailure { err -> toastMessage = "Restore failed: ${err.message}" }
        }
      }
    }
  }

  LaunchedEffect(Unit) { onRefreshStorage() }

  activeModal?.let { modal ->
    SettingsInfoDialog(
      modal = modal,
      diagnosticsText = if (modal == SettingsInfoModal.DIAGNOSTICS) onBuildDiagnostics() else "",
      onDismiss = { activeModal = null },
    )
  }

  val versionName = remember(context) {
    runCatching {
      val pi = context.packageManager.getPackageInfo(context.packageName, 0)
      val versionCode = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
        pi.longVersionCode
      } else {
        pi.versionCode.toLong()
      }
      "${pi.versionName ?: "1.0"} ($versionCode)"
    }.getOrDefault("1.0")
  }

  PredictiveBackContainer(onBack = onNavigateBack, modifier = modifier) {
    ScreenScaffold(
      title = stringResource(R.string.settings_title),
      largeCollapsingTitle = true,
      onNavigateBack = onNavigateBack,
      backTestTag = "settings_back_button",
    ) { innerPadding, horizontalPadding ->
      Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        Column(
          modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.sectionGap),
        ) {
          // 1. Appearance
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = stringResource(R.string.settings_section_appearance))
            GlassCard(elevation = GlassElevation.RAISED) {
              Text("Theme", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              SegmentedControl(
                options = ThemeMode.entries,
                selected = prefs.themeMode,
                onSelect = { mode -> onSetThemeMode(mode, themeSegmentCenter) },
                labelFor = { mode ->
                  when (mode) {
                    ThemeMode.DARK -> context.getString(R.string.theme_dark)
                    ThemeMode.LIGHT -> context.getString(R.string.theme_light)
                    ThemeMode.SYSTEM -> context.getString(R.string.theme_system)
                  }
                },
                testTagPrefix = "settings_theme",
                modifier = Modifier.onGloballyPositioned { coords ->
                  val pos = coords.positionInRoot()
                  themeSegmentCenter = Offset(pos.x + coords.size.width / 2f, pos.y + coords.size.height / 2f)
                },
              )

              Text(stringResource(R.string.view_mode_label), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                listOf(
                  ToolViewMode.LARGE_GRID to "Large",
                  ToolViewMode.SMALL_GRID to "Small",
                  ToolViewMode.LIST to "List",
                  ToolViewMode.DETAILED_LIST to "Detailed",
                ).forEach { (mode, label) ->
                  AppChip(
                    label = label,
                    selected = prefs.viewMode == mode,
                    onClick = { onSetViewMode(mode) },
                  )
                }
              }

              SwitchRow(
                title = stringResource(R.string.settings_show_dock),
                subtitle = "Floating bottom navigation dock on the home screen",
                checked = prefs.showDockBar,
                onCheckedChange = onSetShowDockBar,
                switchTestTag = "settings_show_dock_switch",
              )

              SwitchRow(
                title = "Follow system font & size",
                subtitle = "Uses Android system typeface and font scaling",
                checked = prefs.useSystemFont,
                onCheckedChange = onSetUseSystemFont,
                switchTestTag = "settings_system_font_switch",
              )

              SwitchRow(
                title = "Reduce motion",
                subtitle = if (systemAnimDisabled) {
                  "System \"Remove animations\" is active — motion reduced automatically"
                } else {
                  "Replaces springs and overshoot with subtle cross-fades"
                },
                checked = prefs.reduceMotion || systemAnimDisabled,
                onCheckedChange = onSetReduceMotion,
                switchTestTag = "settings_reduce_motion_switch",
              )

              Text(stringResource(R.string.settings_language), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                AppLanguage.entries.forEach { lang ->
                  AppChip(
                    label = lang.nativeLabel,
                    selected = prefs.language == lang,
                    onClick = { onSetLanguage(lang) },
                    modifier = Modifier.testTag("settings_lang_${lang.tag}"),
                  )
                }
              }
            }
          }

          // 2. Processing
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = stringResource(R.string.settings_section_processing))
            GlassCard(elevation = GlassElevation.RAISED) {
              TonalButton(
                text = stringResource(R.string.settings_default_output_folder) +
                  prefs.defaultOutputFolderLabel.takeIf { it.isNotBlank() }?.let { ": $it" }.orEmpty(),
                icon = Icons.Rounded.FolderOpen,
                onClick = { folderPicker.launch(null) },
                modifier = Modifier.fillMaxWidth().testTag("settings_output_folder_button"),
              )

              Text(stringResource(R.string.settings_default_page_size), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                listOf("A4", "Letter", "A5", "Legal").forEach { size ->
                  AppChip(
                    label = size,
                    selected = prefs.defaultPageSize == size,
                    onClick = { onSetDefaultPageSize(size) },
                  )
                }
              }

              Text(
                text = "${stringResource(R.string.settings_default_image_quality)}: ${prefs.defaultImageQuality}%",
                style = MaterialTheme.typography.titleSmall,
              )
              Slider(
                value = prefs.defaultImageQuality.toFloat(),
                onValueChange = { onSetDefaultImageQuality(it.toInt()) },
                valueRange = 40f..100f,
              )

              SwitchRow(
                title = stringResource(R.string.settings_keep_original_dates),
                subtitle = "Preserve source modification timestamps when saving",
                checked = prefs.keepOriginalDates,
                onCheckedChange = onSetKeepOriginalDates,
              )

              SwitchRow(
                title = stringResource(R.string.settings_auto_delete_temp),
                subtitle = stringResource(R.string.settings_auto_delete_temp_desc),
                checked = prefs.autoDeleteTempFiles,
                onCheckedChange = onSetAutoDeleteTempFiles,
                switchTestTag = "settings_auto_delete_switch",
              )

              Text("${stringResource(R.string.settings_max_parallel_jobs)}: ${prefs.maxParallelJobs}", style = MaterialTheme.typography.titleSmall)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                listOf(1, 2, 3, 4).forEach { count ->
                  AppChip(
                    label = "$count",
                    selected = prefs.maxParallelJobs == count,
                    onClick = { onSetMaxParallelJobs(count) },
                  )
                }
              }

              SwitchRow(
                title = stringResource(R.string.settings_battery_saver),
                subtitle = "Uses sequential jobs and moderate DPI to extend battery life",
                checked = prefs.batterySaverMode,
                onCheckedChange = onSetBatterySaverMode,
              )
            }
          }

          // 3. OCR
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = stringResource(R.string.settings_section_ocr))
            GlassCard(elevation = GlassElevation.RAISED) {
              Text(stringResource(R.string.settings_ocr_engine), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                listOf("ML_KIT" to "ML Kit (Fast)", "TESSERACT" to "Tesseract (Offline)").forEach { (id, label) ->
                  AppChip(
                    label = label,
                    selected = prefs.defaultOcrEngine == id,
                    onClick = { onSetDefaultOcrEngine(id) },
                  )
                }
              }

              Text(stringResource(R.string.settings_ocr_language), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                listOf("eng" to "English", "hin" to "हिन्दी", "deu" to "Deutsch", "fra" to "Français").forEach { (code, label) ->
                  AppChip(
                    label = label,
                    selected = prefs.defaultOcrLanguage == code,
                    onClick = { onSetDefaultOcrLanguage(code) },
                  )
                }
              }

              Text(
                text = stringResource(R.string.settings_ocr_packs_info),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
            }
          }

          // 4. Conversion Server
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = stringResource(R.string.settings_section_server))
            GlassCard(elevation = GlassElevation.RAISED) {
              Text(
                text = stringResource(R.string.settings_server_desc) +
                  " Formats needing server: PUB, PS, OFD (plus optional high-fidelity Office).",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              OutlinedTextField(
                value = serverUrlDraft,
                onValueChange = { serverUrlDraft = it },
                label = { Text(stringResource(R.string.settings_server_url_label)) },
                placeholder = { Text(stringResource(R.string.settings_server_url_hint)) },
                leadingIcon = { Icon(Icons.Rounded.CloudQueue, contentDescription = null) },
                shape = AppShapes.input,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("settings_server_url_input"),
              )
              val urlValidation = remember(serverUrlDraft) {
                if (serverUrlDraft.isBlank()) null
                else ServerConversionClient.validateServerUrl(serverUrlDraft)
              }
              if (urlValidation != null && urlValidation.isFailure) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                ) {
                  Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                  Text(
                    text = urlValidation.exceptionOrNull()?.message
                      ?: stringResource(R.string.settings_server_https_required),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              } else if (urlValidation?.getOrNull()?.warning != null) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                ) {
                  Icon(Icons.Rounded.Warning, contentDescription = null, tint = MaterialTheme.colorScheme.error)
                  Text(
                    text = urlValidation.getOrNull()?.warning ?: stringResource(R.string.settings_server_http_warning),
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                  )
                }
              }

              OutlinedTextField(
                value = serverTokenDraft,
                onValueChange = { serverTokenDraft = it },
                label = { Text(stringResource(R.string.settings_server_token_label)) },
                placeholder = {
                  Text(
                    stringResource(
                      if (uiState.hasServerApiToken) R.string.settings_server_token_saved_hint
                      else R.string.settings_server_token_hint,
                    )
                  )
                },
                leadingIcon = { Icon(Icons.Rounded.Key, contentDescription = null) },
                trailingIcon = {
                  IconButton(onClick = { showServerToken = !showServerToken }) {
                    Icon(
                      imageVector = if (showServerToken) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                      contentDescription = "Toggle token visibility",
                    )
                  }
                },
                visualTransformation = if (showServerToken) VisualTransformation.None else PasswordVisualTransformation(),
                shape = AppShapes.input,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("settings_server_token_input"),
              )

              if (uiState.hasServerApiToken) {
                Row(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalArrangement = Arrangement.SpaceBetween,
                  verticalAlignment = Alignment.CenterVertically,
                ) {
                  Text(
                    text = "Encrypted API token stored in Android Keystore",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                  )
                  TextButton(
                    onClick = {
                      onClearServerApiToken()
                      serverTokenDraft = ""
                      toastMessage = "Saved API token cleared."
                    },
                    modifier = Modifier.testTag("settings_server_clear_token_button"),
                  ) {
                    Icon(Icons.Rounded.DeleteOutline, contentDescription = null)
                    Spacer(Modifier.padding(horizontal = AppSpacing.xs))
                    Text(stringResource(R.string.settings_server_token_clear))
                  }
                }
              }

              OutlinedTextField(
                value = serverPinDraft,
                onValueChange = { serverPinDraft = it },
                label = { Text(stringResource(R.string.settings_server_pin_label)) },
                placeholder = { Text(stringResource(R.string.settings_server_pin_hint)) },
                leadingIcon = { Icon(Icons.Rounded.Lock, contentDescription = null) },
                shape = AppShapes.input,
                singleLine = true,
                modifier = Modifier.fillMaxWidth().testTag("settings_server_pin_input"),
              )

              SwitchRow(
                title = stringResource(R.string.settings_server_ask_before_sending),
                subtitle = stringResource(R.string.settings_server_ask_before_sending_desc),
                checked = prefs.serverAskBeforeSending,
                onCheckedChange = onSetServerAskBeforeSending,
                switchTestTag = "settings_server_ask_switch",
              )

              SwitchRow(
                title = stringResource(R.string.settings_server_wifi_over_20mb),
                subtitle = stringResource(R.string.settings_server_wifi_over_20mb_desc),
                checked = prefs.serverWaitForWifiOver20Mb,
                onCheckedChange = onSetServerWaitForWifiOver20Mb,
                switchTestTag = "settings_server_wifi_switch",
              )

              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                PrimaryButton(
                  text = stringResource(R.string.settings_save_url),
                  icon = Icons.Rounded.Save,
                  onClick = {
                    onSaveServerConfig(serverUrlDraft, serverTokenDraft, serverPinDraft) { ok, msg ->
                      if (ok) {
                        serverTokenDraft = ""
                      }
                      serverStatusOk = ok
                      serverStatusText = msg
                      toastMessage = msg
                    }
                  },
                  modifier = Modifier.weight(1f).testTag("settings_save_url_button"),
                )
                TonalButton(
                  text = stringResource(R.string.settings_server_test),
                  icon = Icons.Rounded.NetworkCheck,
                  onClick = {
                    serverStatusOk = null
                    serverStatusText = "Testing /v1/health and /v1/capabilities…"
                    onTestServerConnection(serverUrlDraft, serverTokenDraft, serverPinDraft) { ok, msg ->
                      serverStatusOk = ok
                      serverStatusText = msg
                    }
                  },
                  modifier = Modifier.weight(1f).testTag("settings_server_test_button"),
                )
              }
              serverStatusText?.let { status ->
                Text(
                  text = status,
                  style = MaterialTheme.typography.bodySmall,
                  color = when (serverStatusOk) {
                    false -> MaterialTheme.colorScheme.error
                    else -> MaterialTheme.colorScheme.primary
                  },
                  modifier = Modifier.testTag("settings_server_status_text"),
                )
              }

              Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
              ) {
                TextButton(
                  onClick = { activeModal = SettingsInfoModal.SERVER_PRIVACY },
                  modifier = Modifier.testTag("settings_server_privacy_button"),
                ) {
                  Icon(Icons.Rounded.Policy, contentDescription = null)
                  Spacer(Modifier.padding(horizontal = AppSpacing.xs))
                  Text(stringResource(R.string.settings_server_privacy_statement))
                }
              }

              if (prefs.disabledToolIds.isNotEmpty()) {
                TonalButton(
                  text = stringResource(R.string.settings_server_restore_hidden_tools, prefs.disabledToolIds.size),
                  icon = Icons.Rounded.Restore,
                  onClick = {
                    onRestoreHiddenTools()
                    toastMessage = "Hidden server-only tools restored to Home."
                  },
                  modifier = Modifier.fillMaxWidth().testTag("settings_restore_hidden_tools_button"),
                )
              }
            }
          }

          // 5. Privacy & Security
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = "${stringResource(R.string.settings_section_privacy)} & ${stringResource(R.string.settings_section_security)}")
            GlassCard(elevation = GlassElevation.RAISED) {
              Text(
                text = stringResource(R.string.settings_analytics_off),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.primary,
              )
              SwitchRow(
                title = stringResource(R.string.settings_crash_reports),
                subtitle = "Saves sanitized local crash stack traces without filenames or URIs",
                checked = prefs.crashReportsOptIn,
                onCheckedChange = onSetCrashReportsOptIn,
                switchTestTag = "settings_crash_reports_switch",
              )
              SwitchRow(
                title = stringResource(R.string.settings_app_lock),
                subtitle = "Require fingerprint, face, or device PIN when opening PDF Tools",
                checked = prefs.appLockEnabled,
                onCheckedChange = onSetAppLockEnabled,
                switchTestTag = "settings_app_lock_switch",
              )
              SwitchRow(
                title = stringResource(R.string.settings_invoice_lock),
                subtitle = "Require authentication before opening the Invoices section",
                checked = prefs.invoiceAppLockEnabled,
                onCheckedChange = onSetInvoiceAppLockEnabled,
                switchTestTag = "settings_invoice_lock_switch",
              )
              Text(stringResource(R.string.settings_lock_timeout), style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                listOf(0 to "Immediately", 60 to "1 min", 300 to "5 min", 900 to "15 min").forEach { (sec, label) ->
                  AppChip(
                    label = label,
                    selected = prefs.appLockTimeoutSeconds == sec,
                    onClick = { onSetAppLockTimeoutSeconds(sec) },
                  )
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TonalButton(
                  text = stringResource(R.string.clear_history),
                  icon = Icons.Rounded.CleaningServices,
                  onClick = {
                    onClearHistory()
                    toastMessage = "Processing history cleared."
                  },
                  modifier = Modifier.weight(1f),
                )
                TonalButton(
                  text = stringResource(R.string.settings_clear_search_index),
                  icon = Icons.Rounded.CleaningServices,
                  onClick = {
                    onClearSearchIndex { toastMessage = "PDF search index cleared." }
                  },
                  modifier = Modifier.weight(1f),
                )
              }
            }
          }

          // 6. Storage & Notifications
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = "${stringResource(R.string.settings_section_storage)} & ${stringResource(R.string.settings_section_notifications)}")
            GlassCard(elevation = GlassElevation.RAISED) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .changeHighlight(uiState.tempCacheBytes, MaterialTheme.colorScheme.primary),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text("App outputs & library", style = MaterialTheme.typography.bodyMedium)
                RollingNumber(
                  text = formatFileSize(uiState.outputsBytes),
                  style = MaterialTheme.typography.titleSmall,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
              TonalButton(
                text = stringResource(R.string.settings_clear_cache, formatFileSize(uiState.tempCacheBytes)),
                icon = Icons.Rounded.CleaningServices,
                onClick = {
                  onClearTempCache { freed ->
                    toastMessage = context.getString(R.string.settings_cache_cleared, formatFileSize(freed))
                  }
                },
                modifier = Modifier.fillMaxWidth().testTag("settings_clear_cache_button"),
              )
              SwitchRow(
                title = stringResource(R.string.settings_notifications_toggle),
                subtitle = "Show progress and completion notifications for background PDF jobs",
                checked = prefs.notificationsEnabled,
                onCheckedChange = { enable ->
                  if (enable && Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
                    ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
                  ) {
                    notificationPermissionLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
                  } else {
                    onSetNotificationsEnabled(enable)
                  }
                },
                switchTestTag = "settings_notifications_switch",
              )
            }
          }

          // 7. Backup & Restore
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = stringResource(R.string.settings_section_backup))
            GlassCard(elevation = GlassElevation.RAISED) {
              Text(
                text = "Export or restore your settings, favorites, usage counts, clients, items, templates, and invoices in one portable JSON file.",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TonalButton(
                  text = stringResource(R.string.settings_backup_export),
                  icon = Icons.Rounded.Upload,
                  onClick = { exportBackupLauncher.launch("pdf_tools_backup.json") },
                  modifier = Modifier.weight(1f).testTag("settings_backup_export_button"),
                )
                TonalButton(
                  text = stringResource(R.string.settings_backup_import),
                  icon = Icons.Rounded.Download,
                  onClick = { importBackupLauncher.launch(arrayOf("application/json", "text/plain")) },
                  modifier = Modifier.weight(1f).testTag("settings_backup_import_button"),
                )
              }
            }
          }

          // 8. About & Help
          Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
            SectionHeader(title = "${stringResource(R.string.settings_section_about)} & ${stringResource(R.string.settings_section_help)}")
            GlassCard(elevation = GlassElevation.RAISED) {
              Text(
                text = "PDF Tools v$versionName",
                style = MaterialTheme.typography.titleMedium,
              )
              Text(
                text = "100% on-device privacy-first PDF suite · ${uiState.totalToolCount} tools",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                TextButton(
                  onClick = { activeModal = SettingsInfoModal.LICENSES },
                  modifier = Modifier.testTag("settings_licenses_button"),
                ) {
                  Icon(Icons.Rounded.Info, contentDescription = null)
                  Spacer(Modifier.padding(horizontal = AppSpacing.xs))
                  Text(stringResource(R.string.settings_open_source_licenses))
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                TextButton(onClick = { activeModal = SettingsInfoModal.PRIVACY }) {
                  Icon(Icons.Rounded.Policy, contentDescription = null)
                  Spacer(Modifier.padding(horizontal = AppSpacing.xs))
                  Text(stringResource(R.string.settings_privacy_policy))
                }
                TextButton(onClick = { activeModal = SettingsInfoModal.TERMS }) {
                  Text(stringResource(R.string.settings_terms))
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                TextButton(onClick = { activeModal = SettingsInfoModal.FAQ }) {
                  Icon(Icons.Rounded.HelpOutline, contentDescription = null)
                  Spacer(Modifier.padding(horizontal = AppSpacing.xs))
                  Text(stringResource(R.string.settings_faq))
                }
                TextButton(
                  onClick = { activeModal = SettingsInfoModal.DIAGNOSTICS },
                  modifier = Modifier.testTag("settings_report_problem_button"),
                ) {
                  Icon(Icons.Rounded.BugReport, contentDescription = null)
                  Spacer(Modifier.padding(horizontal = AppSpacing.xs))
                  Text(stringResource(R.string.settings_report_problem))
                }
              }
            }
          }

          Spacer(Modifier.height(AppSpacing.xl))
        }

        AppToastBanner(
          message = toastMessage,
          onDismiss = { toastMessage = null },
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
        )
      }
    }
  }
}
