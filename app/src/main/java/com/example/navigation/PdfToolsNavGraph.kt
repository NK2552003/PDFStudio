@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.navigation

import androidx.compose.animation.ExperimentalSharedTransitionApi
import androidx.compose.animation.SharedTransitionLayout
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.res.stringResource
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.example.IncomingShareIntentPayload
import com.example.security.AppLockGateOverlay
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.LocalOpenInPdfViewer
import com.pdftools.core.ui.components.LocalOpenTool
import com.pdftools.core.ui.components.LocalPdfRepository
import com.pdftools.core.ui.components.LocalRecentFiles
import com.pdftools.core.ui.components.PdfViewerOpenRequest
import com.pdftools.core.ui.components.ToolWorkflowScaffold
import com.pdftools.core.ui.motion.LocalAnimatedVisibilityScope
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.LocalSharedTransitionScope
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.theme.ProvideCategoryAccent
import com.pdftools.feature.convert.ConvertToolHost
import com.pdftools.feature.create.CreateToolHost
import com.pdftools.feature.edit.EditToolHost
import com.pdftools.feature.extras.ExtrasToolHost
import com.pdftools.feature.extras.PrinterJobResultPayload
import com.pdftools.feature.extras.PrinterJobResultScreen
import com.pdftools.feature.home.HistoryScreen
import com.pdftools.feature.home.HomeScreen
import com.pdftools.feature.home.HomeViewModel
import com.pdftools.feature.home.IncomingSharedItem
import com.pdftools.feature.home.SettingsScreen
import com.pdftools.feature.home.ShareTargetSheet
import com.pdftools.feature.invoices.InvoicesToolHost
import com.pdftools.feature.optimize.OptimizeToolHost
import com.pdftools.feature.organize.OrganizeToolHost
import com.pdftools.feature.security.SecurityToolHost
import com.pdftools.feature.viewcheck.ViewCheckToolHost
import com.pdftools.feature.viewer.FullPdfViewerScreen
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File

@Serializable data object HomeRoute
@Serializable data object HistoryRoute
@Serializable data object SettingsRoute
@Serializable data class ToolDetailRoute(val toolId: String)

@Composable
fun PdfToolsNavGraph(
  homeViewModel: HomeViewModel = hiltViewModel(),
  incomingSharePayload: IncomingShareIntentPayload? = null,
  onConsumeIncomingSharePayload: () -> Unit = {},
  pendingLaunchToolId: String? = null,
  onConsumeLaunchToolId: () -> Unit = {},
  pendingPrinterResult: PrinterJobResultPayload? = null,
  onConsumePrinterResult: () -> Unit = {},
  onRequestBiometricUnlock: (title: String, subtitle: String, onSuccess: () -> Unit, onError: (String) -> Unit) -> Unit =
    { _, _, onSuccess, _ -> onSuccess() },
  onApplyLanguage: (AppLanguage) -> Unit,
  onTriggerThemeReveal: (origin: Offset?, onApply: () -> Unit) -> Unit = { _, apply -> apply() },
) {
  val navController = rememberNavController()
  val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
  val reduceMotion = LocalReduceMotion.current

  var activeViewerRequest by remember { mutableStateOf<PdfViewerOpenRequest?>(null) }
  var activeShareItems by remember { mutableStateOf<List<IncomingSharedItem>>(emptyList()) }
  var activePrinterResult by remember { mutableStateOf<PrinterJobResultPayload?>(null) }
  var invoicesSessionUnlocked by remember { mutableStateOf(false) }
  var invoicesLockError by remember { mutableStateOf<String?>(null) }

  // Handle shortcuts, Glance widget, and Quick Settings Tile launches
  LaunchedEffect(pendingLaunchToolId) {
    val toolId = pendingLaunchToolId ?: return@LaunchedEffect
    onConsumeLaunchToolId()
    homeViewModel.onToolOpened(toolId)
    if (toolId == ToolIds.FILE_MANAGER) {
      navController.navigate(HistoryRoute)
    } else {
      navController.navigate(ToolDetailRoute(toolId = toolId))
    }
  }

  // Handle PrintService result handoff
  LaunchedEffect(pendingPrinterResult) {
    val payload = pendingPrinterResult ?: return@LaunchedEffect
    activePrinterResult = payload
    onConsumePrinterResult()
  }

  // Copy incoming ACTION_VIEW / ACTION_SEND / ACTION_SEND_MULTIPLE files off-thread
  LaunchedEffect(incomingSharePayload) {
    val payload = incomingSharePayload ?: return@LaunchedEffect
    val staged: List<IncomingSharedItem> = withContext(Dispatchers.IO) {
      payload.uris.mapNotNull { uri ->
        runCatching {
          val scheme = uri.scheme?.lowercase()
          if (scheme == "file" && !uri.path.isNullOrBlank()) {
            val rawFile = File(uri.path!!).canonicalFile
            if (rawFile.exists() && rawFile.isFile && rawFile.canRead()) {
              val ext = rawFile.extension.takeIf { it.isNotBlank() }?.let { ".$it" } ?: ".bin"
              val cached = File.createTempFile("share_", ext, homeViewModel.workspaceManager.tempDir)
              rawFile.inputStream().use { input -> cached.outputStream().use { out -> input.copyTo(out) } }
              IncomingSharedItem(
                file = cached,
                displayName = rawFile.name,
                mimeType = payload.mimeType ?: guessMimeFromName(rawFile.name),
                sourceUri = uri.toString(),
              )
            } else null
          } else {
            val meta = homeViewModel.workspaceManager.inspectUri(uri)
            val ext = meta.displayName.substringAfterLast('.', "").takeIf { it.isNotBlank() }?.let { ".$it" } ?: ".bin"
            val cached = homeViewModel.workspaceManager.copyUriToTempFile(uri, prefix = "share_", extension = ext)
            IncomingSharedItem(
              file = cached,
              displayName = meta.displayName.ifBlank { "shared_file$ext" },
              mimeType = meta.mimeType.takeIf { it != "application/octet-stream" }
                ?: payload.mimeType
                ?: guessMimeFromName(meta.displayName),
              sourceUri = uri.toString(),
            )
          }
        }.getOrNull()
      }
    }
    onConsumeIncomingSharePayload()
    if (staged.isNotEmpty()) {
      activeShareItems = staged
    }
  }

  val openToolWithFilesHandler: (toolId: String, files: List<File>) -> Unit = { toolId, files ->
    val existing = files.filter { it.exists() }
    if (existing.isNotEmpty()) {
      homeViewModel.workCoordinator.stageHandoffFiles(existing)
    }
    homeViewModel.onToolOpened(toolId)
    activeViewerRequest = null
    activePrinterResult = null
    activeShareItems = emptyList()
    if (toolId == ToolIds.FILE_MANAGER) {
      navController.navigate(HistoryRoute)
    } else {
      navController.navigate(ToolDetailRoute(toolId = toolId))
    }
  }

  val openToolHandler: (toolId: String, file: File?) -> Unit = { toolId, handoffFile ->
    openToolWithFilesHandler(toolId, listOfNotNull(handoffFile))
  }

  val openUseInAnotherToolSheet: (File) -> Unit = { file ->
    if (file.exists()) {
      activeShareItems = listOf(
        IncomingSharedItem(
          file = file,
          displayName = file.name,
          mimeType = guessMimeFromName(file.name),
          sourceUri = file.toURI().toString(),
        )
      )
    }
  }

  SharedTransitionLayout {
    CompositionLocalProvider(
      LocalSharedTransitionScope provides this,
      LocalRecentFiles provides uiState.recentFiles,
      LocalPdfRepository provides homeViewModel.pdfRepository,
      LocalOpenInPdfViewer provides { req -> activeViewerRequest = req },
      LocalOpenTool provides openToolHandler,
    ) {
      Box(modifier = Modifier.fillMaxSize()) {
        NavHost(
          navController = navController,
          startDestination = HomeRoute,
          enterTransition = {
            if (reduceMotion) fadeIn(MotionSpec.enterSpec(true))
            else fadeIn(MotionSpec.enterSpec(false)) + scaleIn(MotionSpec.enterSpec(false), initialScale = 0.96f)
          },
          exitTransition = {
            if (reduceMotion) fadeOut(MotionSpec.exitSpec(true))
            else fadeOut(MotionSpec.exitSpec(false)) + scaleOut(MotionSpec.exitSpec(false), targetScale = 0.98f)
          },
          popEnterTransition = {
            if (reduceMotion) fadeIn(MotionSpec.enterSpec(true))
            else fadeIn(MotionSpec.enterSpec(false)) + scaleIn(MotionSpec.enterSpec(false), initialScale = 0.98f)
          },
          popExitTransition = {
            if (reduceMotion) fadeOut(MotionSpec.exitSpec(true))
            else fadeOut(MotionSpec.exitSpec(false)) + scaleOut(MotionSpec.exitSpec(false), targetScale = 0.94f)
          },
        ) {
          composable<HomeRoute> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
              HomeScreen(
                uiState = uiState,
                onSearchQueryChange = homeViewModel::onSearchQueryChange,
                onSelectCategory = homeViewModel::onActiveCategoryChanged,
                onSetViewMode = homeViewModel::onSetViewMode,
                onToggleFavorite = homeViewModel::onToggleFavorite,
                onCycleThemeMode = { origin ->
                  onTriggerThemeReveal(origin) { homeViewModel.onCycleThemeMode() }
                },
                onSelectLanguage = { lang ->
                  homeViewModel.onSetLanguage(lang)
                  onApplyLanguage(lang)
                },
                onOpenTool = { tool ->
                  homeViewModel.onToolOpened(tool.id)
                  if (tool.id == ToolIds.FILE_MANAGER) {
                    navController.navigate(HistoryRoute)
                  } else {
                    navController.navigate(ToolDetailRoute(toolId = tool.id))
                  }
                },
                onOpenHistory = { navController.navigate(HistoryRoute) },
                onOpenSettings = { navController.navigate(SettingsRoute) },
              )
            }
          }

          composable<HistoryRoute> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
              HistoryScreen(
                uiState = uiState,
                pdfRepository = homeViewModel.pdfRepository,
                onNavigateBack = { navController.popBackStack() },
                onDeleteHistoryItem = homeViewModel::onDeleteHistoryItem,
                onRestoreHistoryItem = homeViewModel::onRestoreHistoryItem,
                onRenameHistoryItem = homeViewModel::onRenameHistoryItem,
                onDeleteLibraryItem = homeViewModel::onDeleteLibraryItem,
                onRenameLibraryItem = homeViewModel::onRenameLibraryItem,
                onTogglePinFile = homeViewModel::onTogglePinFile,
                onComputeCleanupPreview = homeViewModel::computeCleanupPreview,
                onPerformCleanup = homeViewModel::performCleanup,
                onClearHistory = homeViewModel::onClearHistory,
                onClearRecentFiles = homeViewModel::onClearRecentFiles,
                onRefreshStorage = homeViewModel::refreshStorageStats,
                onUseFilesInTool = openToolWithFilesHandler,
                onOpenUseInAnotherTool = openUseInAnotherToolSheet,
              )
            }
          }

          composable<SettingsRoute> {
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
              SettingsScreen(
                uiState = uiState,
                onNavigateBack = { navController.popBackStack() },
                onSetThemeMode = { mode: ThemeMode, origin: Offset? ->
                  onTriggerThemeReveal(origin) { homeViewModel.onSetThemeMode(mode) }
                },
                onSetViewMode = homeViewModel::onSetViewMode,
                onSetLanguage = { lang ->
                  homeViewModel.onSetLanguage(lang)
                  onApplyLanguage(lang)
                },
                onSetReduceMotion = homeViewModel::onSetReduceMotion,
                onSetUseSystemFont = homeViewModel::onSetUseSystemFont,
                onSetShowDockBar = homeViewModel::onSetShowDockBar,
                onSetAutoDeleteTempFiles = homeViewModel::onSetAutoDeleteTempFiles,
                onSetCrashReportsOptIn = homeViewModel::onSetCrashReportsOptIn,
                onSetAppLockEnabled = homeViewModel::onSetAppLockEnabled,
                onSetInvoiceAppLockEnabled = homeViewModel::onSetInvoiceAppLockEnabled,
                onSetAppLockTimeoutSeconds = homeViewModel::onSetAppLockTimeoutSeconds,
                onSetDefaultOutputFolder = homeViewModel::onSetDefaultOutputFolder,
                onSetDefaultPageSize = homeViewModel::onSetDefaultPageSize,
                onSetDefaultImageQuality = homeViewModel::onSetDefaultImageQuality,
                onSetKeepOriginalDates = homeViewModel::onSetKeepOriginalDates,
                onSetMaxParallelJobs = homeViewModel::onSetMaxParallelJobs,
                onSetBatterySaverMode = homeViewModel::onSetBatterySaverMode,
                onSetDefaultOcrLanguage = homeViewModel::onSetDefaultOcrLanguage,
                onSetDefaultOcrEngine = homeViewModel::onSetDefaultOcrEngine,
                onSetNotificationsEnabled = homeViewModel::onSetNotificationsEnabled,
                onSaveServerConfig = homeViewModel::onSaveServerConfig,
                onClearServerApiToken = homeViewModel::onClearServerApiToken,
                onSetServerAskBeforeSending = homeViewModel::onSetServerAskBeforeSending,
                onSetServerWaitForWifiOver20Mb = homeViewModel::onSetServerWaitForWifiOver20Mb,
                onRestoreHiddenTools = homeViewModel::onRestoreHiddenTools,
                onTestServerConnection = homeViewModel::testServerConnection,
                onClearTempCache = homeViewModel::onClearTempCache,
                onClearHistory = homeViewModel::onClearHistory,
                onClearSearchIndex = homeViewModel::onClearSearchIndex,
                onExportFullBackup = homeViewModel::exportFullBackupJson,
                onImportFullBackup = homeViewModel::importFullBackupJson,
                onBuildDiagnostics = homeViewModel::buildSanitizedDiagnostics,
                onRefreshStorage = homeViewModel::refreshStorageStats,
              )
            }
          }

          composable<ToolDetailRoute> { backStackEntry ->
            val route = backStackEntry.toRoute<ToolDetailRoute>()
            val tool = homeViewModel.getToolById(route.toolId)
            CompositionLocalProvider(LocalAnimatedVisibilityScope provides this) {
              if (tool != null) {
                ProvideCategoryAccent(tool.primaryCategory) {
                  val isFavorite = tool.id in uiState.preferences.favorites
                  val serverUrl = uiState.preferences.serverBaseUrl
                  val onBack = { navController.popBackStack(); Unit }
                  val onFav = { homeViewModel.onToggleFavorite(tool.id) }
                  val onSettings = { navController.navigate(SettingsRoute) }

                  when (tool.primaryCategory) {
                    ToolCategory.ORGANIZE ->
                      OrganizeToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                    ToolCategory.SECURITY_PRIVACY ->
                      SecurityToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                    ToolCategory.EDIT ->
                      EditToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                    ToolCategory.OPTIMIZE_REPAIR ->
                      OptimizeToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                    ToolCategory.CREATE ->
                      CreateToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                    ToolCategory.INVOICES -> {
                      if (uiState.preferences.invoiceAppLockEnabled && !invoicesSessionUnlocked) {
                        val lockTitle = stringResource(R.string.lock_invoices_title)
                        val lockSubtitle = stringResource(R.string.lock_subtitle)
                        AppLockGateOverlay(
                          title = lockTitle,
                          subtitle = lockSubtitle,
                          errorMessage = invoicesLockError,
                          onRequestUnlock = {
                            invoicesLockError = null
                            onRequestBiometricUnlock(
                              lockTitle,
                              lockSubtitle,
                              { invoicesSessionUnlocked = true },
                              { err -> invoicesLockError = err },
                            )
                          },
                        )
                      } else {
                        InvoicesToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                      }
                    }
                    ToolCategory.CONVERT_TO_PDF,
                    ToolCategory.CONVERT_FROM_PDF,
                    ToolCategory.CONVERT_IMAGES,
                    ToolCategory.FREQUENTLY_USED ->
                      ConvertToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                    ToolCategory.VIEW_CHECK ->
                      ViewCheckToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                    ToolCategory.EXTRAS ->
                      ExtrasToolHost(
                        tool = tool,
                        isFavorite = isFavorite,
                        serverBaseUrl = serverUrl,
                        onNavigateBack = onBack,
                        onToggleFavorite = onFav,
                        onOpenSettings = onSettings,
                        onOpenFileManager = {
                          navController.popBackStack()
                          navController.navigate(HistoryRoute)
                        },
                        onUseFileInAnotherTool = openUseInAnotherToolSheet,
                      )
                  }
                }
              } else {
                ToolWorkflowScaffold(
                  tool = homeViewModel.getToolById(ToolIds.MERGE_PDF)!!,
                  isFavorite = false,
                  serverBaseUrl = uiState.preferences.serverBaseUrl,
                  onNavigateBack = { navController.popBackStack() },
                  onToggleFavorite = {},
                  onOpenSettings = { navController.navigate(SettingsRoute) },
                )
              }
            }
          }
        }

        // PDF Printer Job Result overlay
        activePrinterResult?.let { payload ->
          PrinterJobResultScreen(
            payload = payload,
            onDismiss = { activePrinterResult = null },
            onOpenInViewer = { file, name ->
              activePrinterResult = null
              activeViewerRequest = PdfViewerOpenRequest(
                file = file,
                displayName = name,
                initialPage = 0,
                sourceUri = file.toURI().toString(),
              )
            },
            onUseInAnotherTool = { file ->
              activePrinterResult = null
              openUseInAnotherToolSheet(file)
            },
          )
        }

        // Global Full PDF Viewer / Reader overlay
        activeViewerRequest?.let { req ->
          FullPdfViewerScreen(
            file = req.file,
            displayName = req.displayName,
            initialPage = req.initialPage,
            initialSearchQuery = req.initialSearchQuery,
            sourceUri = req.sourceUri,
            onNavigateBack = { activeViewerRequest = null },
            onOpenToolWithFile = { nextToolId, f -> openToolHandler(nextToolId, f) },
          )
        }

        // Multi-format Share Target ("What do you want to do?") bottom sheet
        if (activeShareItems.isNotEmpty()) {
          ShareTargetSheet(
            items = activeShareItems,
            favorites = uiState.preferences.favorites,
            usageCounts = uiState.preferences.usageCounts,
            onOpenInReader = { item ->
              activeShareItems = emptyList()
              activeViewerRequest = PdfViewerOpenRequest(
                file = item.file,
                displayName = item.displayName,
                initialPage = 0,
                sourceUri = item.sourceUri,
              )
            },
            onSelectTool = { tool ->
              val files = activeShareItems.map { it.file }
              activeShareItems = emptyList()
              openToolWithFilesHandler(tool.id, files)
            },
            onDismiss = { activeShareItems = emptyList() },
          )
        }
      }
    }
  }
}

private fun guessMimeFromName(fileName: String): String =
  when (fileName.substringAfterLast('.', "").lowercase()) {
    "pdf" -> "application/pdf"
    "jpg", "jpeg" -> "image/jpeg"
    "png" -> "image/png"
    "webp" -> "image/webp"
    "heic", "heif" -> "image/heic"
    "svg" -> "image/svg+xml"
    "tif", "tiff" -> "image/tiff"
    "docx" -> "application/vnd.openxmlformats-officedocument.wordprocessingml.document"
    "doc" -> "application/msword"
    "pptx" -> "application/vnd.openxmlformats-officedocument.presentationml.presentation"
    "ppt" -> "application/vnd.ms-powerpoint"
    "xlsx" -> "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet"
    "xls" -> "application/vnd.ms-excel"
    "odt" -> "application/vnd.oasis.opendocument.text"
    "ods" -> "application/vnd.oasis.opendocument.spreadsheet"
    "odp" -> "application/vnd.oasis.opendocument.presentation"
    "odg" -> "application/vnd.oasis.opendocument.graphics"
    "md", "markdown" -> "text/markdown"
    "rtf" -> "application/rtf"
    "epub" -> "application/epub+zip"
    "eml" -> "message/rfc822"
    "html", "htm" -> "text/html"
    "txt" -> "text/plain"
    "zip" -> "application/zip"
    else -> "application/octet-stream"
  }
