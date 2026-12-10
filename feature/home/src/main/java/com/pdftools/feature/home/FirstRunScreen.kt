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
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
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
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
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
  val title: String,
  val subtitle: String,
  val category: ToolCategory,
  val icon: ImageVector,
)

/**
 * First-run welcome screen with snap-fling HorizontalPager, macOS squircle showcase,
 * quick accessibility/motion setup, and a single primary CTA in the thumb zone.
 */
@Composable
fun FirstRunScreen(
  totalToolCount: Int,
  reduceMotion: Boolean,
  useSystemFont: Boolean,
  onSetReduceMotion: (Boolean) -> Unit,
  onSetUseSystemFont: (Boolean) -> Unit,
  onFinish: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val effectiveReduceMotion = LocalReduceMotion.current
  val scope = rememberCoroutineScope()

  val pages = listOf(
    OnboardingPageSpec(
      title = "Every PDF tool, crafted like a studio",
      subtitle = "Merge, split, sign, redact, convert, and inspect documents from one cohesive workspace.",
      category = ToolCategory.ORGANIZE,
      icon = Icons.Rounded.PictureAsPdf,
    ),
    OnboardingPageSpec(
      title = "Private & fast on your device",
      subtitle = "Files are processed locally using Android Storage Access Framework with automatic temp cleanup.",
      category = ToolCategory.SECURITY_PRIVACY,
      icon = Icons.Rounded.Security,
    ),
    OnboardingPageSpec(
      title = "Tailored to your comfort",
      subtitle = "Follows your system font and text scale automatically, with full Reduce Motion support.",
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
          Text("Skip", style = MaterialTheme.typography.labelLarge)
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
        // Animated pill page indicator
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
          text = if (isLast) "Start using PDF Tools" else "Continue",
          icon = if (isLast) Icons.Rounded.AutoAwesome else Icons.AutoMirrored.Rounded.ArrowForward,
          categoryAccent = activeAccent,
          onClick = {
            if (isLast) {
              onFinish()
            } else {
              scope.launch { pagerState.animateScrollToPage(pagerState.currentPage + 1) }
            }
          },
          modifier = Modifier.fillMaxWidth().testTag("first_run_primary_button"),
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
        modifier = Modifier.fillMaxSize().padding(vertical = AppSpacing.xl),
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
          text = page.title,
          style = MaterialTheme.typography.displaySmall,
          color = MaterialTheme.colorScheme.onBackground,
          textAlign = TextAlign.Center,
          modifier = Modifier.staggeredEntrance(1),
        )
        Spacer(modifier = Modifier.height(AppSpacing.md))
        Text(
          text = page.subtitle,
          style = MaterialTheme.typography.bodyLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          textAlign = TextAlign.Center,
          modifier = Modifier.staggeredEntrance(2),
        )
        Spacer(modifier = Modifier.height(AppSpacing.xl))

        when (pageIndex) {
          0 -> {
            GlassCard(
              elevation = GlassElevation.RAISED,
              modifier = Modifier.fillMaxWidth().staggeredEntrance(3),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text("Available tools", style = MaterialTheme.typography.titleMedium)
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
              modifier = Modifier.fillMaxWidth().staggeredEntrance(3),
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
                    "Only files you explicitly pick are ever opened.",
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
                  Text("Background WorkManager jobs", style = MaterialTheme.typography.titleSmall)
                  Text(
                    "Large PDFs stream safely off the main thread with instant cancel.",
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
              modifier = Modifier.fillMaxWidth().staggeredEntrance(3),
            ) {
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
