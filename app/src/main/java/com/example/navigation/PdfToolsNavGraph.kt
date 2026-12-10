@file:OptIn(ExperimentalSharedTransitionApi::class)

package com.example.navigation

import android.net.Uri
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
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.navigation.compose.NavHost
import androidx.navigation.compose.composable
import androidx.navigation.compose.rememberNavController
import androidx.navigation.toRoute
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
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
import com.pdftools.feature.home.HistoryScreen
import com.pdftools.feature.home.HomeScreen
import com.pdftools.feature.home.HomeViewModel
import com.pdftools.feature.home.SettingsScreen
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
  incomingPdfUri: Uri? = null,
  onConsumeIncomingPdfUri: () -> Unit = {},
  onApplyLanguage: (AppLanguage) -> Unit,
  onTriggerThemeReveal: (origin: Offset?, onApply: () -> Unit) -> Unit = { _, apply -> apply() },
) {
  val navController = rememberNavController()
  val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
  val reduceMotion = LocalReduceMotion.current
  var activeViewerRequest by remember { mutableStateOf<PdfViewerOpenRequest?>(null) }

  // Safely copy incoming ACTION_VIEW / ACTION_SEND PDF Uri into app cache off-thread and open in full viewer
  LaunchedEffect(incomingPdfUri) {
    val uri = incomingPdfUri ?: return@LaunchedEffect
    val request =
      withContext(Dispatchers.IO) {
        runCatching {
          val scheme = uri.scheme?.lowercase()
          if (scheme == "file" && !uri.path.isNullOrBlank()) {
            val rawFile = File(uri.path!!).canonicalFile
            if (rawFile.exists() && rawFile.isFile && rawFile.canRead()) {
              val cached = File.createTempFile("intent_", ".pdf", homeViewModel.workspaceManager.tempDir)
              rawFile.inputStream().use { input -> cached.outputStream().use { out -> input.copyTo(out) } }
              PdfViewerOpenRequest(
                file = cached,
                displayName = rawFile.name.ifBlank { "document.pdf" },
                sourceUri = uri.toString(),
              )
            } else {
              null
            }
          } else {
            val meta = homeViewModel.workspaceManager.inspectUri(uri)
            val cached = homeViewModel.workspaceManager.copyUriToTempFile(uri, prefix = "intent_", extension = ".pdf")
            PdfViewerOpenRequest(
              file = cached,
              displayName = meta.displayName.ifBlank { "document.pdf" },
              sourceUri = uri.toString(),
            )
          }
        }.getOrNull()
      }
    onConsumeIncomingPdfUri()
    if (request != null) {
      activeViewerRequest = request
    }
  }

  val openToolHandler: (toolId: String, file: File?) -> Unit = { toolId, handoffFile ->
    if (handoffFile != null && handoffFile.exists()) {
      homeViewModel.workCoordinator.pendingHandoffFile = handoffFile
    }
    homeViewModel.onToolOpened(toolId)
    activeViewerRequest = null
    if (toolId == ToolIds.FILE_MANAGER) {
      navController.navigate(HistoryRoute)
    } else {
      navController.navigate(ToolDetailRoute(toolId = toolId))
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
              onClearHistory = homeViewModel::onClearHistory,
              onClearRecentFiles = homeViewModel::onClearRecentFiles,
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
              onSetLanguage = { lang ->
                homeViewModel.onSetLanguage(lang)
                onApplyLanguage(lang)
              },
              onSetReduceMotion = homeViewModel::onSetReduceMotion,
              onSetUseSystemFont = homeViewModel::onSetUseSystemFont,
              onSetAutoDeleteTempFiles = homeViewModel::onSetAutoDeleteTempFiles,
              onSetAnalyticsOptIn = homeViewModel::onSetAnalyticsOptIn,
              onSaveServerBaseUrl = homeViewModel::onSaveServerBaseUrl,
              onClearTempCache = homeViewModel::onClearTempCache,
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
                  ToolCategory.INVOICES ->
                    InvoicesToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                  ToolCategory.CONVERT_TO_PDF,
                  ToolCategory.CONVERT_FROM_PDF,
                  ToolCategory.CONVERT_IMAGES,
                  ToolCategory.FREQUENTLY_USED ->
                    ConvertToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                  ToolCategory.VIEW_CHECK ->
                    ViewCheckToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
                  ToolCategory.EXTRAS ->
                    ExtrasToolHost(tool, isFavorite, serverUrl, onBack, onFav, onSettings)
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

      // Global Full PDF Viewer / Reader overlay (target of every "Open" action & ACTION_VIEW/SEND intents)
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
      }
    }
  }
}
