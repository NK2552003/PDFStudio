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
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.core.os.LocaleListCompat
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.navigation.PdfToolsNavGraph
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.ui.components.DohertyDebugOverlay
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.DarkCanvas
import com.pdftools.core.ui.theme.LightCanvas
import com.pdftools.core.ui.theme.PdfToolsTheme
import com.pdftools.feature.home.FirstRunScreen
import com.pdftools.feature.home.HomeViewModel
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.launch
import kotlin.math.hypot

@AndroidEntryPoint
class MainActivity : AppCompatActivity() {

  private val pendingIntentPdfUri = mutableStateOf<Uri?>(null)

  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    extractPdfUriFromIntent(intent)?.let { pendingIntentPdfUri.value = it }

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
            incomingPdfUri = pendingIntentPdfUri.value,
            onConsumeIncomingPdfUri = { pendingIntentPdfUri.value = null },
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

          // First-run welcome screen shown once until completed or skipped
          AnimatedVisibility(
            visible = !prefs.hasCompletedOnboarding,
            enter = fadeIn(MotionSpec.enterSpec(reduceMotion)),
            exit = fadeOut(MotionSpec.exitSpec(reduceMotion)),
          ) {
            FirstRunScreen(
              totalToolCount = uiState.totalToolCount,
              reduceMotion = prefs.reduceMotion,
              useSystemFont = prefs.useSystemFont,
              onSetReduceMotion = homeViewModel::onSetReduceMotion,
              onSetUseSystemFont = homeViewModel::onSetUseSystemFont,
              onFinish = homeViewModel::onCompleteOnboarding,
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

  override fun onNewIntent(intent: Intent) {
    super.onNewIntent(intent)
    setIntent(intent)
    extractPdfUriFromIntent(intent)?.let { pendingIntentPdfUri.value = it }
  }

  private fun extractPdfUriFromIntent(intent: Intent?): Uri? {
    if (intent == null) return null
    val candidate: Uri? =
      when (intent.action) {
        Intent.ACTION_VIEW -> intent.data
        Intent.ACTION_SEND -> {
          if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            intent.getParcelableExtra(Intent.EXTRA_STREAM, Uri::class.java)
          } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(Intent.EXTRA_STREAM)
          }
        }
        else -> null
      }
    val scheme = candidate?.scheme?.lowercase()
    return if (scheme == "content" || scheme == "file") candidate else null
  }

  private fun applyAppLocale(language: AppLanguage) {
    val locales = LocaleListCompat.forLanguageTags(language.tag)
    if (AppCompatDelegate.getApplicationLocales() != locales) {
      AppCompatDelegate.setApplicationLocales(locales)
    }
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
