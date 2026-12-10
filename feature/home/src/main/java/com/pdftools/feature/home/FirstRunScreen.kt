package com.pdftools.feature.home

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowForward
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Security
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SquircleToolGlyph
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.launch

private data class OnboardingPageSpec(
  val titleRes: Int,
  val subtitleRes: Int,
  val category: ToolCategory,
  val icon: ImageVector,
)

/**
 * 3-screen first-run onboarding:
 * 1) What PDF Tools does
 * 2) Privacy-first, offline, no account or sign-in required
 * 3) Pick a theme & comfort preferences
 */
@Composable
fun FirstRunScreen(
  totalToolCount: Int,
  themeMode: ThemeMode,
  reduceMotion: Boolean,
  useSystemFont: Boolean,
  onSetThemeMode: (ThemeMode) -> Unit,
  onSetReduceMotion: (Boolean) -> Unit,
  onSetUseSystemFont: (Boolean) -> Unit,
  onFinish: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val effectiveReduceMotion = LocalReduceMotion.current
  val scope = rememberCoroutineScope()

  val pages = listOf(
    OnboardingPageSpec(
      titleRes = R.string.onboarding_page1_title,
      subtitleRes = R.string.onboarding_page1_body,
      category = ToolCategory.ORGANIZE,
      icon = Icons.Rounded.PictureAsPdf,
    ),
    OnboardingPageSpec(
      titleRes = R.string.onboarding_page2_title,
      subtitleRes = R.string.onboarding_page2_body,
      category = ToolCategory.SECURITY_PRIVACY,
      icon = Icons.Rounded.Security,
    ),
    OnboardingPageSpec(
      titleRes = R.string.onboarding_page3_title,
      subtitleRes = R.string.onboarding_page3_body,
      category = ToolCategory.VIEW_CHECK,
      icon = Icons.Rounded.Tune,
    ),
  )

  val pagerState = rememberPagerState(pageCount = { pages.size })

  Scaffold(
    modifier = modifier.fillMaxSize().testTag("first_run_screen"),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing,
    topBar = {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.sm),
        horizontalArrangement = Arrangement.End,
      ) {
        TextButton(
          onClick = onFinish,
          modifier = Modifier.testTag("first_run_skip"),
        ) {
          Text(stringResource(R.string.onboarding_skip), style = MaterialTheme.typography.labelLarge)
        }
      }
    },
    bottomBar = {
      Column(
        modifier =
          Modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.lg),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
          repeat(pages.size) { idx ->
            val selected = pagerState.currentPage == idx
            val width by animateDpAsState(
              targetValue = if (selected) AppSpacing.xl else AppSpacing.sm,
              animationSpec = MotionSpec.springSnappy(effectiveReduceMotion),
              label = "onboardingDot_$idx",
            )
            val color by animateColorAsState(
              targetValue =
                if (selected) MaterialTheme.colorScheme.primary
                else MaterialTheme.colorScheme.outlineVariant,
              animationSpec = MotionSpec.colorSpec(effectiveReduceMotion),
              label = "onboardingDotColor_$idx",
            )
            Box(
              modifier =
                Modifier
                  .height(AppSpacing.sm)
                  .width(width)
                  .clip(AppShapes.pill)
                  .background(color),
            )
          }
        }

        val isLast = pagerState.currentPage == pages.lastIndex
        val activeAccent = categoryAccentFor(pages[pagerState.currentPage].category, isDark)
        PrimaryButton(
          text = stringResource(if (isLast) R.string.onboarding_get_started else R.string.onboarding_next),
          icon = if (isLast) Icons.Rounded.AutoAwesome else Icons.AutoMirrored.Rounded.ArrowForward,
          categoryAccent = activeAccent,
          onClick = {
            if (isLast) {
              onFinish()
            } else {
              scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            }
          },
          modifier = Modifier
            .widthIn(max = AppSpacing.maxContentWidthCompact)
            .fillMaxWidth()
            .testTag("first_run_primary_button"),
        )
      }
    },
  ) { innerPadding ->
    HorizontalPager(
      state = pagerState,
      contentPadding = PaddingValues(horizontal = AppSpacing.screenHorizontalPhone),
      pageSpacing = AppSpacing.lg,
      modifier = Modifier.fillMaxSize().padding(innerPadding),
    ) { pageIndex ->
      val page = pages[pageIndex]
      val accent = categoryAccentFor(page.category, isDark)

      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(vertical = AppSpacing.xl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
      ) {
        SquircleToolGlyph(
          icon = page.icon,
          accent = accent,
          boxSize = AppSpacing.glyphHero + AppSpacing.lg,
          iconSize = AppSpacing.iconXl + AppSpacing.sm,
          modifier = Modifier.staggeredEntrance(0),
        )
        Spacer(modifier = Modifier.height(AppSpacing.xl))
        Text(
          text = stringResource(page.titleRes),
          style = MaterialTheme.typography.headlineMedium,
          color = MaterialTheme.colorScheme.onBackground,
          textAlign = TextAlign.Center,
          modifier = Modifier
            .widthIn(max = AppSpacing.maxContentWidthCompact)
            .staggeredEntrance(1),
        )
        Spacer(modifier = Modifier.height(AppSpacing.md))
        Text(
          text = stringResource(page.subtitleRes),
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
          modifier = Modifier
            .widthIn(max = AppSpacing.maxContentWidthCompact)
            .staggeredEntrance(2),
        )
        Spacer(modifier = Modifier.height(AppSpacing.xl))

        when (pageIndex) {
          0 -> {
            GlassCard(
              elevation = GlassElevation.RAISED,
              modifier = Modifier
                .widthIn(max = AppSpacing.maxContentWidthCompact)
                .fillMaxWidth()
                .staggeredEntrance(3),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text("Ready on-device", style = MaterialTheme.typography.titleMedium)
                RollingNumber(
                  value = totalToolCount,
                  suffix = " tools",
                  style = MaterialTheme.typography.headlineSmall,
                  color = accent.iconTint,
                )
              }
            }
          }
          1 -> {
            GlassCard(
              elevation = GlassElevation.RAISED,
              modifier = Modifier
                .widthIn(max = AppSpacing.maxContentWidthCompact)
                .fillMaxWidth()
                .staggeredEntrance(3),
            ) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
              ) {
                SquircleToolGlyph(
                  icon = Icons.Rounded.Lock,
                  accent = accent,
                  boxSize = AppSpacing.glyphSm,
                  iconSize = AppSpacing.iconMd,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text("Zero broad storage permissions", style = MaterialTheme.typography.titleSmall)
                  Text(
                    "Only files you explicitly pick or share are ever opened.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
              ) {
                SquircleToolGlyph(
                  icon = Icons.Rounded.Speed,
                  accent = categoryAccentFor(ToolCategory.OPTIMIZE_REPAIR, isDark),
                  boxSize = AppSpacing.glyphSm,
                  iconSize = AppSpacing.iconMd,
                )
                Column(modifier = Modifier.weight(1f)) {
                  Text("No account, ads, or analytics", style = MaterialTheme.typography.titleSmall)
                  Text(
                    "Private temp workspace auto-cleans after every job.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                }
              }
            }
          }
          else -> {
            GlassCard(
              elevation = GlassElevation.RAISED,
              modifier = Modifier
                .widthIn(max = AppSpacing.maxContentWidthCompact)
                .fillMaxWidth()
                .staggeredEntrance(3),
            ) {
              Text(
                text = "Theme",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              SegmentedControl(
                options = ThemeMode.entries,
                selected = themeMode,
                onSelect = onSetThemeMode,
                labelFor = { mode ->
                  when (mode) {
                    ThemeMode.DARK -> context.getString(R.string.theme_dark)
                    ThemeMode.LIGHT -> context.getString(R.string.theme_light)
                    ThemeMode.SYSTEM -> context.getString(R.string.theme_system)
                  }
                },
                testTagPrefix = "onboarding_theme",
              )
              SwitchRow(
                title = "Follow system font & size",
                subtitle = "Uses your device typeface and scales cleanly up to 200%",
                checked = useSystemFont,
                onCheckedChange = onSetUseSystemFont,
                switchTestTag = "onboarding_system_font_switch",
              )
              SwitchRow(
                title = "Reduce motion",
                subtitle = "Replaces spring & travel motion with subtle cross-fades",
                checked = reduceMotion,
                onCheckedChange = onSetReduceMotion,
                switchTestTag = "onboarding_reduce_motion_switch",
              )
            }
          }
        }
      }
    }
  }
}
