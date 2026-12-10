package com.pdftools.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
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
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

@Composable
fun SettingsScreen(
  uiState: HomeUiState,
  onNavigateBack: () -> Unit,
  onSetThemeMode: (ThemeMode, Offset?) -> Unit,
  onSetLanguage: (AppLanguage) -> Unit,
  onSetReduceMotion: (Boolean) -> Unit,
  onSetUseSystemFont: (Boolean) -> Unit,
  onSetAutoDeleteTempFiles: (Boolean) -> Unit,
  onSetAnalyticsOptIn: (Boolean) -> Unit,
  onSaveServerBaseUrl: (String) -> Unit,
  onClearTempCache: ((Long) -> Unit) -> Unit,
  onRefreshStorage: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  var serverUrlDraft by remember(uiState.preferences.serverBaseUrl) {
    mutableStateOf(uiState.preferences.serverBaseUrl)
  }
  var toastMessage by remember { mutableStateOf<String?>(null) }
  var themeSegmentCenter by remember { mutableStateOf<Offset?>(null) }
  val systemAnimDisabled = remember(context) { MotionSpec.isSystemAnimatorDisabled(context) }

  LaunchedEffect(Unit) { onRefreshStorage() }

  PredictiveBackContainer(onBack = onNavigateBack, modifier = modifier) {
    ScreenScaffold(
      title = stringResource(R.string.settings_title),
      largeCollapsingTitle = true,
      onNavigateBack = onNavigateBack,
      backTestTag = "settings_back_button",
    ) { innerPadding, horizontalPadding ->
      Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        Column(
          modifier =
            Modifier
              .fillMaxSize()
              .verticalScroll(rememberScrollState())
              .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.sectionGap),
        ) {
          // 1. Appearance, Typography & Motion
          Column(
            modifier = Modifier.staggeredEntrance(0),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
          ) {
            SectionHeader(title = stringResource(R.string.settings_appearance))
            GlassCard(elevation = GlassElevation.RAISED) {
              Text(
                text = "Theme",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              SegmentedControl(
                options = ThemeMode.entries,
                selected = uiState.preferences.themeMode,
                onSelect = { mode -> onSetThemeMode(mode, themeSegmentCenter) },
                labelFor = { mode ->
                  when (mode) {
                    ThemeMode.DARK -> context.getString(R.string.theme_dark)
                    ThemeMode.LIGHT -> context.getString(R.string.theme_light)
                    ThemeMode.SYSTEM -> context.getString(R.string.theme_system)
                  }
                },
                testTagPrefix = "settings_theme",
                modifier =
                  Modifier.onGloballyPositioned { coords ->
                    val pos = coords.positionInRoot()
                    themeSegmentCenter = Offset(pos.x + coords.size.width / 2f, pos.y + coords.size.height / 2f)
                  },
              )

              SwitchRow(
                title = "Follow system font & size",
                subtitle = "Uses Android system typeface and font scaling (toggle off for Inter)",
                checked = uiState.preferences.useSystemFont,
                onCheckedChange = onSetUseSystemFont,
                switchTestTag = "settings_system_font_switch",
              )

              SwitchRow(
                title = "Reduce motion",
                subtitle =
                  if (systemAnimDisabled) "System \"Remove animations\" is active — motion is reduced automatically"
                  else "Replaces springs, overshoot, and shimmer with subtle cross-fades",
                checked = uiState.preferences.reduceMotion || systemAnimDisabled,
                onCheckedChange = onSetReduceMotion,
                switchTestTag = "settings_reduce_motion_switch",
              )

              Text(
                text = stringResource(R.string.settings_language),
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                AppLanguage.entries.forEach { lang ->
                  AppChip(
                    label = lang.nativeLabel,
                    selected = uiState.preferences.language == lang,
                    onClick = { onSetLanguage(lang) },
                    modifier = Modifier.testTag("settings_lang_${lang.tag}"),
                  )
                }
              }
            }
          }

          // 2. Privacy & Storage
          Column(
            modifier = Modifier.staggeredEntrance(1),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
          ) {
            SectionHeader(title = stringResource(R.string.settings_privacy_section))
            GlassCard(elevation = GlassElevation.RAISED) {
              SwitchRow(
                title = stringResource(R.string.settings_auto_delete_temp),
                subtitle = stringResource(R.string.settings_auto_delete_temp_desc),
                checked = uiState.preferences.autoDeleteTempFiles,
                onCheckedChange = onSetAutoDeleteTempFiles,
                switchTestTag = "settings_auto_delete_switch",
              )

              SwitchRow(
                title = stringResource(R.string.settings_analytics_opt_in),
                subtitle = stringResource(R.string.settings_analytics_opt_in_desc),
                checked = uiState.preferences.analyticsOptIn,
                onCheckedChange = onSetAnalyticsOptIn,
                switchTestTag = "settings_analytics_switch",
              )

              Row(
                modifier =
                  Modifier
                    .fillMaxWidth()
                    .changeHighlight(uiState.tempCacheBytes, MaterialTheme.colorScheme.primary)
                    .padding(vertical = AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text("Temporary workspace cache", style = MaterialTheme.typography.bodyMedium)
                RollingNumber(
                  text = formatFileSize(uiState.tempCacheBytes),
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
            }
          }

          // 3. Optional Self-Hosted Server
          Column(
            modifier = Modifier.staggeredEntrance(2),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
          ) {
            SectionHeader(title = stringResource(R.string.settings_server_section))
            GlassCard(elevation = GlassElevation.RAISED) {
              Text(
                text = stringResource(R.string.settings_server_desc),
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
              PrimaryButton(
                text = stringResource(R.string.settings_save_url),
                icon = Icons.Rounded.Save,
                onClick = {
                  onSaveServerBaseUrl(serverUrlDraft)
                  toastMessage = context.getString(R.string.settings_url_saved)
                },
                modifier = Modifier.fillMaxWidth().testTag("settings_save_url_button"),
              )
            }
          }
        }

        AppToastBanner(
          message = toastMessage,
          onDismiss = { toastMessage = null },
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
        )
      }
    }
  }
}
