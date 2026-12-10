package com.example

import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.Bundle
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.appcompat.app.AppCompatActivity
import androidx.appcompat.app.AppCompatDelegate
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.stringResource
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.navigation.PdfToolsNavGraph
import com.example.security.AppBiometricAuthenticator
import com.example.security.AppLockGateOverlay
import com.example.shortcuts.DynamicShortcutManager
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.DohertyDebugOverlay
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.DarkCanvas
import com.pdftools.core.ui.theme.LightCanvas
import com.pdftools.core.ui.theme.PdfToolsTheme
import com.pdftools.feature.extras.PrinterJobResultPayload
import com.pdftools.feature.home.FirstRunScreen
import com.pdftools.feature.home.HomeViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlin.math.hypot

data class IncomingShareIntentPayload(
  val uris: List<Uri>,
  val mimeType: String?,
  val isDirectView: Boolean,
)

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

  private val pendingSharePayload = mutableStateOf<IncomingShareIntentPayload?>(null)
  private val pendingLaunchToolId = mutableStateOf<String?>(null)
  private val pendingPrinterResult = mutableStateOf<PrinterJobResultPayload?>(null)

  private val appLockRequired = mutableStateOf(false)
  private val appLockError = mutableStateOf<String?>(null)
  private val lastBackgroundTimestamp = mutableLongStateOf(0L)
  private var appLockEnabledSnapshot: Boolean = false
  private var appLockTimeoutSecondsSnapshot: Int = 60

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    handleIncomingIntent(intent)

    setContent {
      val homeViewModel: HomeViewModel = hiltViewModel()
      val uiState by homeViewModel.uiState.collectAsStateWithLifecycle()
      val prefs = uiState.preferences
      val isDark =
        when (prefs.themeMode) {
          ThemeMode.DARK -> true
          ThemeMode.LIGHT -> false
          ThemeMode.SYSTEM -> isSystemInDarkTheme()
        }

      // Sync app lock settings & trigger initial lock on cold start if enabled
      var didInitLock by remember { mutableStateOf(false) }
      LaunchedEffect(prefs.appLockEnabled, prefs.appLockTimeoutSeconds) {
        appLockEnabledSnapshot = prefs.appLockEnabled
        appLockTimeoutSecondsSnapshot = prefs.appLockTimeoutSeconds
        if (!didInitLock) {
          didInitLock = true
          if (prefs.appLockEnabled) {
            appLockRequired.value = true
          }
        } else if (!prefs.appLockEnabled) {
          appLockRequired.value = false
        }
      }

      // Keep top-2 dynamic launcher shortcuts synced with user usage & favorites
      LaunchedEffect(prefs.usageCounts, prefs.favorites) {
        DynamicShortcutManager.refreshDynamicShortcuts(
          context = applicationContext,
          usageCounts = prefs.usageCounts,
          favorites = prefs.favorites,
        )
      }

      // Keep privacy-preserving local crash reporter opt-in synced
      LaunchedEffect(prefs.crashReportsOptIn) {
        PdfToolsApplication.crashReportsOptIn = prefs.crashReportsOptIn
      }

      LaunchedEffect(isDark) {
        enableEdgeToEdge(
          statusBarStyle =
            if (isDark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
          navigationBarStyle =
            if (isDark) SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
            else SystemBarStyle.light(android.graphics.Color.TRANSPARENT, android.graphics.Color.TRANSPARENT),
        )
      }

      PdfToolsTheme(
        themeMode = prefs.themeMode,
        reduceMotionPreference = prefs.reduceMotion,
        useSystemFont = prefs.useSystemFont,
      ) {
        val reduceMotion = LocalReduceMotion.current
        val scope = rememberCoroutineScope()
        var revealOrigin by remember { mutableStateOf<Offset?>(null) }
        var revealColor by remember { mutableStateOf(Color.Transparent) }
        val revealProgress = remember { Animatable(0f) }

        Box(modifier = Modifier.fillMaxSize()) {
          PdfToolsNavGraph(
            homeViewModel = homeViewModel,
            incomingSharePayload = pendingSharePayload.value,
            onConsumeIncomingSharePayload = { pendingSharePayload.value = null },
            pendingLaunchToolId = pendingLaunchToolId.value,
            onConsumeLaunchToolId = { pendingLaunchToolId.value = null },
            pendingPrinterResult = pendingPrinterResult.value,
            onConsumePrinterResult = { pendingPrinterResult.value = null },
            onRequestBiometricUnlock = { title, subtitle, onSuccess, onError ->
              AppBiometricAuthenticator.authenticate(
                activity = this@MainActivity,
                title = title,
                subtitle = subtitle,
                onAuthenticated = onSuccess,
                onError = onError,
              )
            },
            onApplyLanguage = { language -> applyAppLocale(language) },
            onTriggerThemeReveal = { origin, applyChange ->
              if (reduceMotion || origin == null) {
                applyChange()
              } else {
                revealOrigin = origin
                revealColor = if (isDark) LightCanvas else DarkCanvas
                scope.launch {
                  revealProgress.snapTo(0f)
                  revealProgress.animateTo(0.55f, MotionSpec.enterSpec(false))
                  applyChange()
                  revealProgress.animateTo(1f, MotionSpec.exitSpec(false))
                  revealOrigin = null
                  revealProgress.snapTo(0f)
                }
              }
            },
          )

          // First-run 3-screen welcome onboarding shown once until completed or skipped
          AnimatedVisibility(
            visible = !prefs.hasCompletedOnboarding,
            enter = fadeIn(MotionSpec.enterSpec(reduceMotion)),
            exit = fadeOut(MotionSpec.exitSpec(reduceMotion)),
          ) {
            FirstRunScreen(
              totalToolCount = uiState.totalToolCount,
              themeMode = prefs.themeMode,
              reduceMotion = prefs.reduceMotion,
              useSystemFont = prefs.useSystemFont,
              onSetThemeMode = homeViewModel::onSetThemeMode,
              onSetReduceMotion = homeViewModel::onSetReduceMotion,
              onSetUseSystemFont = homeViewModel::onSetUseSystemFont,
              onFinish = homeViewModel::onCompleteOnboarding,
            )
          }

          // App-wide Biometric / PIN Lock Overlay
          if (appLockRequired.value && prefs.appLockEnabled) {
            val lockTitle = stringResource(R.string.lock_title)
            val lockSubtitle = stringResource(R.string.lock_subtitle)
            AppLockGateOverlay(
              title = lockTitle,
              subtitle = lockSubtitle,
              errorMessage = appLockError.value,
              onRequestUnlock = {
                appLockError.value = null
                AppBiometricAuthenticator.authenticate(
                  activity = this@MainActivity,
                  title = lockTitle,
                  subtitle = lockSubtitle,
                  onAuthenticated = {
                    appLockRequired.value = false
                    appLockError.value = null
                  },
                  onError = { msg -> appLockError.value = msg },
                )
              },
            )
          }

          // Live circular reveal overlay on theme switch
          revealOrigin?.let { origin ->
            CircularThemeRevealOverlay(
              origin = origin,
              progress = revealProgress.value,
              color = revealColor,
            )
          }

          // Debug-only Doherty threshold (>400ms) monitor HUD
          DohertyDebugOverlay(
            isDebugBuild = BuildConfig.DEBUG,
            modifier =
              Modifier
                .align(Alignment.TopCenter)
                .statusBarsPadding()
                .padding(top = AppSpacing.xs),
          )
        }
      }
    }
  }

  override fun onStop() {
    super.onStop()
    lastBackgroundTimestamp.longValue = System.currentTimeMillis()
  }

  override fun onStart() {
    super.onStart()
    if (appLockEnabledSnapshot && lastBackgroundTimestamp.longValue > 0L) {
      val elapsedSec = (System.currentTimeMillis() - lastBackgroundTimestamp.longValue) / 1000L
      if (elapsedSec >= appLockTimeoutSecondsSnapshot) {
        appLockRequired.value = true
      }
    }
  }

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    handleIncomingIntent(intent)
  }

  private fun handleIncomingIntent(intent: Intent?) {
    if (intent == null) return
    when (intent.action) {
      ACTION_LAUNCH_TOOL -> {
        val toolId = intent.getStringExtra(EXTRA_LAUNCH_TOOL_ID)
        if (!toolId.isNullOrBlank()) {
          pendingLaunchToolId.value = toolId
        }
      }

      ACTION_OPEN_PRINTER_RESULT -> {
        val path = intent.getStringExtra(EXTRA_PRINTER_FILE_PATH)
        if (!path.isNullOrBlank()) {
          pendingPrinterResult.value = PrinterJobResultPayload(
            libraryId = intent.getLongExtra(EXTRA_PRINTER_LIBRARY_ID, 0L),
            filePath = path,
            displayName = intent.getStringExtra(EXTRA_PRINTER_DISPLAY_NAME) ?: "Printed.pdf",
            sourceApp = intent.getStringExtra(EXTRA_PRINTER_SOURCE_APP) ?: "Android Print",
            pageCount = intent.getIntExtra(EXTRA_PRINTER_PAGE_COUNT, 1),
            fileSizeBytes = intent.getLongExtra(EXTRA_PRINTER_FILE_SIZE, 0L),
          )
        }
      }

      Intent.ACTION_VIEW -> {
        val uri = intent.data
        if (isSupportedUri(uri)) {
          pendingSharePayload.value = IncomingShareIntentPayload(
            uris = listOf(uri!!),
            mimeType = intent.type,
            isDirectView = true,
          )
        }
      }

      Intent.ACTION_SEND -> {
        val uri: Uri? = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
        } else {
          @Suppress("DEPRECATION")
          intent.getParcelableExtra(Intent.EXTRA_STREAM)
        }
        if (isSupportedUri(uri)) {
          pendingSharePayload.value = IncomingShareIntentPayload(
            uris = listOf(uri!!),
            mimeType = intent.type,
            isDirectView = false,
          )
        }
      }

      Intent.ACTION_SEND_MULTIPLE -> {
        val uris: List<Uri> = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
          intent.getParcelableArrayListExtra(Intent.EXTRA_STREAM, Uri::class.java).orEmpty()
        } else {
          @Suppress("DEPRECATION")
          intent.getParcelableArrayListExtra<Uri>(Intent.EXTRA_STREAM).orEmpty()
        }.filter { isSupportedUri(it) }
        if (uris.isNotEmpty()) {
          pendingSharePayload.value = IncomingShareIntentPayload(
            uris = uris,
            mimeType = intent.type,
            isDirectView = false,
          )
        }
      }
    }
  }

  private fun isSupportedUri(uri: Uri?): Boolean {
    val scheme = uri?.scheme?.lowercase()
    return scheme == "content" || scheme == "file"
  }

  private fun applyAppLocale(language: AppLanguage) {
    val locales = LocaleListCompat.forLanguageTags(language.tag)
    if (AppCompatDelegate.getApplicationLocales() != locales) {
      AppCompatDelegate.setApplicationLocales(locales)
    }
  }

  companion object {
    const val ACTION_LAUNCH_TOOL = "com.pdftools.ACTION_LAUNCH_TOOL"
    const val EXTRA_LAUNCH_TOOL_ID = "extra_launch_tool_id"

    const val ACTION_OPEN_PRINTER_RESULT = "com.pdftools.ACTION_OPEN_PRINTER_RESULT"
    const val EXTRA_PRINTER_LIBRARY_ID = "extra_printer_library_id"
    const val EXTRA_PRINTER_FILE_PATH = "extra_printer_file_path"
    const val EXTRA_PRINTER_DISPLAY_NAME = "extra_printer_display_name"
    const val EXTRA_PRINTER_SOURCE_APP = "extra_printer_source_app"
    const val EXTRA_PRINTER_PAGE_COUNT = "extra_printer_page_count"
    const val EXTRA_PRINTER_FILE_SIZE = "extra_printer_file_size"
  }
}

@Composable
private fun CircularThemeRevealOverlay(
  origin: Offset,
  progress: Float,
  color: Color,
) {
  Canvas(modifier = Modifier.fillMaxSize()) {
    val maxRadius = hypot(size.width.toDouble(), size.height.toDouble()).toFloat()
    val alpha = if (progress <= 0.55f) (progress / 0.55f) * 0.55f else ((1f - progress) / 0.45f) * 0.55f
    drawCircle(
      color = color.copy(alpha = alpha.coerceIn(0f, 0.55f)),
      radius = maxRadius * progress,
      center = origin,
    )
  }
}
