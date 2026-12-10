package com.pdftools.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.defaultMinSize
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.automirrored.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeTopAppBar
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.SwitchDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.material3.TopAppBarScrollBehavior
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.changeHighlight
import com.pdftools.core.ui.motion.pressScale
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.CategoryAccent
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalCategoryAccent
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import com.pdftools.core.ui.theme.tabular
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * Unified ScreenScaffold with optional large collapsing title, frosted glass top bar,
 * full edge-to-edge safe areas (status bar, navigation bar, IME, display cutout),
 * and a sticky thumb-zone bottom bar anchored above the navigation inset.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ScreenScaffold(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  largeCollapsingTitle: Boolean = false,
  floatingTopBar: Boolean = false,
  leadingGlyph: (@Composable () -> Unit)? = null,
  onNavigateBack: (() -> Unit)? = null,
  backContentDescription: String = "Back",
  backTestTag: String = "screen_back_button",
  actions: @Composable RowScope.() -> Unit = {},
  snackbarHost: @Composable () -> Unit = {},
  bottomBar: @Composable () -> Unit = {},
  content: @Composable (PaddingValues, Dp) -> Unit,
) {
  val isDark = LocalIsDarkTheme.current

  if (floatingTopBar) {
    val statusTop = WindowInsets.statusBars.asPaddingValues().calculateTopPadding()
    val navBottom = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()
    val floatingInnerPadding =
      PaddingValues(
        top = statusTop + AppSpacing.floatingBarHeight + AppSpacing.lg,
        bottom = navBottom,
      )

    BoxWithConstraints(
      modifier = modifier.fillMaxSize().background(MaterialTheme.colorScheme.background),
    ) {
      val horizontalPadding = AppSpacing.screenHorizontal(maxWidth)

      // Full-bleed scrollable content glides cleanly underneath both floating bars
      content(floatingInnerPadding, horizontalPadding)

      // Floating frosted-glass header pill (matching DockBar geometry)
      FloatingGlassHeader(
        title = title,
        subtitle = subtitle,
        leadingGlyph = leadingGlyph,
        onNavigateBack = onNavigateBack,
        backContentDescription = backContentDescription,
        backTestTag = backTestTag,
        actions = actions,
        horizontalMargin = horizontalPadding,
        modifier = Modifier.align(Alignment.TopCenter),
      )

      // Floating bottom bar / dock anchored above navigation bar insets
      Box(
        modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth(),
        contentAlignment = Alignment.BottomCenter,
      ) {
        bottomBar()
      }

      // Snackbar host above floating bottom bar
      Box(
        modifier =
          Modifier
            .align(Alignment.BottomCenter)
            .navigationBarsPadding()
            .padding(bottom = AppSpacing.dockHeight + AppSpacing.xl),
      ) {
        snackbarHost()
      }
    }
    return
  }

  val scrollBehavior: TopAppBarScrollBehavior =
    if (largeCollapsingTitle) TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    else TopAppBarDefaults.pinnedScrollBehavior()

  val glassContainerColor =
    MaterialTheme.colorScheme.surface.copy(
      alpha = if (isDark) GlassElevation.RAISED.darkGlassAlpha else GlassElevation.RAISED.lightGlassAlpha,
    )
  val scrolledGlassColor =
    MaterialTheme.colorScheme.surfaceContainer.copy(
      alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
    )

  Scaffold(
    modifier = modifier.fillMaxSize().nestedScroll(scrollBehavior.nestedScrollConnection),
    containerColor = MaterialTheme.colorScheme.background,
    contentWindowInsets = WindowInsets.safeDrawing,
    snackbarHost = snackbarHost,
    topBar = {
      if (largeCollapsingTitle) {
        LargeTopAppBar(
          title = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
            ) {
              leadingGlyph?.invoke()
              Column {
                Text(
                  text = title,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                  Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          },
          navigationIcon = {
            if (onNavigateBack != null) {
              IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.size(AppSpacing.minTouchTarget).testTag(backTestTag),
              ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = backContentDescription)
              }
            }
          },
          actions = actions,
          scrollBehavior = scrollBehavior,
          colors =
            TopAppBarDefaults.largeTopAppBarColors(
              containerColor = glassContainerColor,
              scrolledContainerColor = scrolledGlassColor,
            ),
        )
      } else {
        TopAppBar(
          title = {
            Row(
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
            ) {
              leadingGlyph?.invoke()
              Column {
                Text(
                  text = title,
                  style = MaterialTheme.typography.titleLarge,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                if (!subtitle.isNullOrBlank()) {
                  Text(
                    text = subtitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                }
              }
            }
          },
          navigationIcon = {
            if (onNavigateBack != null) {
              IconButton(
                onClick = onNavigateBack,
                modifier = Modifier.size(AppSpacing.minTouchTarget).testTag(backTestTag),
              ) {
                Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = backContentDescription)
              }
            }
          },
          actions = actions,
          scrollBehavior = scrollBehavior,
          colors =
            TopAppBarDefaults.topAppBarColors(
              containerColor = glassContainerColor,
              scrolledContainerColor = scrolledGlassColor,
            ),
        )
      }
    },
    bottomBar = bottomBar,
  ) { innerPadding ->
    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
      val horizontalPadding = AppSpacing.screenHorizontal(maxWidth)
      content(innerPadding, horizontalPadding)
    }
  }
}

/**
 * Floating frosted-glass header capsule mirroring the Floating Dock bar geometry:
 * concentric pill corners, uniform padding, hairline border, and monochrome iconography.
 */
@Composable
fun FloatingGlassHeader(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  leadingGlyph: (@Composable () -> Unit)? = null,
  onNavigateBack: (() -> Unit)? = null,
  backContentDescription: String = "Back",
  backTestTag: String = "screen_back_button",
  actions: @Composable RowScope.() -> Unit = {},
  horizontalMargin: Dp = AppSpacing.screenHorizontalPhone,
) {
  val isDark = LocalIsDarkTheme.current
  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .statusBarsPadding()
        .padding(horizontal = horizontalMargin, vertical = AppSpacing.sm),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = AppShapes.pill,
      color =
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
          alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
        ),
      border =
        BorderStroke(
          AppSpacing.hairline,
          if (isDark) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.36f),
        ),
      shadowElevation = GlassElevation.FLOATING.shadowDp,
      modifier = Modifier.fillMaxWidth().testTag("floating_glass_header"),
    ) {
      Row(
        modifier =
          Modifier
            .fillMaxWidth()
            .heightIn(min = AppSpacing.floatingBarHeight)
            .padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        if (onNavigateBack != null) {
          IconButton(
            onClick = onNavigateBack,
            modifier = Modifier.size(AppSpacing.minTouchTarget).clip(AppShapes.pill).testTag(backTestTag),
          ) {
            Icon(
              imageVector = Icons.AutoMirrored.Rounded.ArrowBack,
              contentDescription = backContentDescription,
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
        if (leadingGlyph != null) {
          Box(modifier = Modifier.padding(start = if (onNavigateBack == null) AppSpacing.xs else AppSpacing.none)) {
            leadingGlyph()
          }
        }
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
          if (!subtitle.isNullOrBlank()) {
            Text(
              text = subtitle,
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.none),
          content = actions,
        )
      }
    }
  }
}

/**
 * macOS-style monochrome squircle glyph with subtle top specular glass highlight.
 * Uses pure monochrome tones by default for a cohesive, distraction-free icon grid.
 */
@Composable
fun SquircleToolGlyph(
  icon: ImageVector,
  accent: CategoryAccent,
  modifier: Modifier = Modifier,
  boxSize: Dp = AppSpacing.glyphMd,
  iconSize: Dp = AppSpacing.iconLg,
  contentDescription: String? = null,
  monochrome: Boolean = true,
) {
  val isDark = LocalIsDarkTheme.current
  val surfaceTop =
    if (isDark) MaterialTheme.colorScheme.surfaceContainerHigh
    else MaterialTheme.colorScheme.surface
  val surfaceBottom =
    if (isDark) MaterialTheme.colorScheme.surfaceContainerLow
    else MaterialTheme.colorScheme.surfaceContainerLow

  val fillBrush =
    if (monochrome) {
      Brush.verticalGradient(colors = listOf(surfaceTop, surfaceBottom))
    } else {
      accent.gradientBrush
    }

  val borderBrush =
    if (monochrome) {
      if (isDark) {
        Brush.verticalGradient(
          colors = listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.05f)),
        )
      } else {
        Brush.verticalGradient(
          colors =
            listOf(
              MaterialTheme.colorScheme.outline.copy(alpha = 0.28f),
              MaterialTheme.colorScheme.outline.copy(alpha = 0.14f),
            ),
        )
      }
    } else {
      Brush.verticalGradient(
        colors = listOf(Color.White.copy(alpha = 0.38f), Color.White.copy(alpha = 0.06f)),
      )
    }

  val shadowTint =
    if (monochrome) {
      if (isDark) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.12f)
    } else {
      accent.gradientEnd.copy(alpha = 0.35f)
    }

  val glyphTint = if (monochrome) MaterialTheme.colorScheme.onSurface else accent.onGradient

  Box(
    modifier =
      modifier
        .size(boxSize)
        .shadow(
          elevation = GlassElevation.RAISED.shadowDp,
          shape = AppShapes.squircle,
          ambientColor = shadowTint,
          spotColor = shadowTint,
        )
        .clip(AppShapes.squircle)
        .background(fillBrush)
        .border(
          width = AppSpacing.hairline,
          brush = borderBrush,
          shape = AppShapes.squircle,
        ),
    contentAlignment = Alignment.Center,
  ) {
    Icon(
      imageVector = icon,
      contentDescription = contentDescription,
      tint = glyphTint,
      modifier = Modifier.size(iconSize),
    )
  }
}

/**
 * Frosted glass card/panel with 20dp corners and 3-level elevation (Flat, Raised, Floating).
 */
@Composable
fun GlassCard(
  modifier: Modifier = Modifier,
  elevation: GlassElevation = GlassElevation.FLAT,
  borderColor: Color? = null,
  contentPadding: PaddingValues = PaddingValues(AppSpacing.lg),
  onClick: (() -> Unit)? = null,
  content: @Composable ColumnScope.() -> Unit,
) {
  val isDark = LocalIsDarkTheme.current
  val baseSurface =
    when (elevation) {
      GlassElevation.FLAT -> MaterialTheme.colorScheme.surface
      GlassElevation.RAISED -> MaterialTheme.colorScheme.surfaceContainerLow
      GlassElevation.FLOATING -> MaterialTheme.colorScheme.surfaceContainerHigh
    }
  val fillAlpha = if (isDark) elevation.darkGlassAlpha else elevation.lightGlassAlpha
  val resolvedBorder =
    borderColor ?: if (isDark) {
      Color.White.copy(alpha = elevation.borderAlpha * 0.65f)
    } else {
      MaterialTheme.colorScheme.outline.copy(alpha = elevation.borderAlpha * 1.4f)
    }

  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()

  Surface(
    shape = AppShapes.card,
    color = baseSurface.copy(alpha = fillAlpha),
    tonalElevation = elevation.tonalDp,
    shadowElevation = elevation.shadowDp,
    border = BorderStroke(AppSpacing.hairline, resolvedBorder),
    modifier =
      modifier
        .then(if (onClick != null) Modifier.pressScale(pressed) else Modifier)
        .clip(AppShapes.card)
        .then(
          if (onClick != null) {
            Modifier.clickable(
              interactionSource = interactionSource,
              indication = androidx.compose.material3.ripple(),
              role = Role.Button,
              onClick = onClick,
            )
          } else {
            Modifier
          }
        ),
  ) {
    Column(
      modifier = Modifier.padding(contentPadding),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
      content = content,
    )
  }
}

/**
 * Primary CTA button (Von Restorff single focal element per viewport):
 * - Inherits active category gradient (or default primary gradient)
 * - 56dp thumb-zone height, 14dp radius
 * - Anticipation 4% press-down compression + spring release
 */
@Composable
fun PrimaryButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  enabled: Boolean = true,
  categoryAccent: CategoryAccent? = LocalCategoryAccent.current,
) {
  val isDark = LocalIsDarkTheme.current
  val haptic = LocalHapticFeedback.current
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val accent = categoryAccent ?: categoryAccentFor(ToolCategory.FREQUENTLY_USED, isDark)
  val bgBrush =
    if (enabled) accent.gradientBrush
    else Brush.linearGradient(
      colors = listOf(
        MaterialTheme.colorScheme.surfaceContainerHigh,
        MaterialTheme.colorScheme.surfaceContainerHigh,
      ),
    )
  val fgColor =
    if (enabled) accent.onGradient
    else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.6f)

  Box(
    modifier =
      modifier
        .heightIn(min = AppSpacing.primaryButtonHeight)
        .pressScale(pressed && enabled)
        .shadow(
          elevation = if (enabled) GlassElevation.RAISED.shadowDp else AppSpacing.none,
          shape = AppShapes.button,
          ambientColor = accent.gradientEnd.copy(alpha = 0.35f),
          spotColor = accent.gradientEnd.copy(alpha = 0.35f),
        )
        .clip(AppShapes.button)
        .background(bgBrush)
        .clickable(
          enabled = enabled,
          interactionSource = interactionSource,
          indication = androidx.compose.material3.ripple(color = Color.White),
          role = Role.Button,
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onClick()
          },
        )
        .padding(horizontal = AppSpacing.xl, vertical = AppSpacing.md),
    contentAlignment = Alignment.Center,
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint = fgColor,
          modifier = Modifier.size(AppSpacing.iconMd),
        )
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = fgColor,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/**
 * Calm secondary button (tonal surface, 48dp+ touch target, 14dp radius).
 */
@Composable
fun TonalButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  enabled: Boolean = true,
) {
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()

  Surface(
    shape = AppShapes.button,
    color =
      if (enabled) MaterialTheme.colorScheme.surfaceContainerHigh
      else MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier =
      modifier
        .heightIn(min = AppSpacing.minTouchTarget)
        .pressScale(pressed && enabled)
        .clip(AppShapes.button)
        .clickable(
          enabled = enabled,
          interactionSource = interactionSource,
          indication = androidx.compose.material3.ripple(),
          role = Role.Button,
          onClick = onClick,
        ),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      if (icon != null) {
        Icon(
          imageVector = icon,
          contentDescription = null,
          tint =
            if (enabled) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
          modifier = Modifier.size(AppSpacing.iconMd),
        )
        Spacer(modifier = Modifier.width(AppSpacing.sm))
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color =
          if (enabled) MaterialTheme.colorScheme.onSurface
          else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.5f),
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/**
 * Destructive action button: separated, red-tinted, plays a 120ms anticipation pre-pulse
 * before invoking [onClick] (e.g. before opening a destructive confirmation dialog).
 */
@Composable
fun DestructiveButton(
  text: String,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  icon: ImageVector? = null,
  enabled: Boolean = true,
  filled: Boolean = false,
) {
  val reduceMotion = LocalReduceMotion.current
  val haptic = LocalHapticFeedback.current
  val scope = rememberCoroutineScope()
  val pulseScale = remember { Animatable(1f) }

  Surface(
    shape = AppShapes.button,
    color =
      if (filled) MaterialTheme.colorScheme.error
      else MaterialTheme.colorScheme.errorContainer.copy(alpha = 0.72f),
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.error.copy(alpha = 0.55f)),
    modifier =
      modifier
        .heightIn(min = AppSpacing.minTouchTarget)
        .graphicsLayer {
          scaleX = pulseScale.value
          scaleY = pulseScale.value
        }
        .clip(AppShapes.button)
        .clickable(
          enabled = enabled,
          role = Role.Button,
          onClick = {
            haptic.performHapticFeedback(HapticFeedbackType.LongPress)
            if (reduceMotion) {
              onClick()
            } else {
              scope.launch {
                pulseScale.animateTo(MotionSpec.Exaggeration.PRESS_SCALE, MotionSpec.springSnappy(false))
                delay(MotionSpec.Duration.PRE_PULSE.toLong())
                pulseScale.animateTo(1f, MotionSpec.springSnappy(false))
                onClick()
              }
            }
          },
        ),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = AppSpacing.lg, vertical = AppSpacing.md),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.Center,
    ) {
      val fg = if (filled) MaterialTheme.colorScheme.onError else MaterialTheme.colorScheme.onErrorContainer
      if (icon != null) {
        Icon(icon, contentDescription = null, tint = fg, modifier = Modifier.size(AppSpacing.iconMd))
        Spacer(modifier = Modifier.width(AppSpacing.sm))
      }
      Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = fg,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    }
  }
}

/**
 * Sticky bottom thumb-zone action bar anchored cleanly above the navigation bar and IME insets.
 */
@Composable
fun StickyBottomActionBar(
  modifier: Modifier = Modifier,
  content: @Composable ColumnScope.() -> Unit,
) {
  val isDark = LocalIsDarkTheme.current
  Surface(
    color =
      MaterialTheme.colorScheme.surface.copy(
        alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
      ),
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    shadowElevation = GlassElevation.FLOATING.shadowDp,
    modifier = modifier.fillMaxWidth(),
  ) {
    Column(
      modifier =
        Modifier
          .fillMaxWidth()
          .navigationBarsPadding()
          .imePadding()
          .padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      content = content,
    )
  }
}

/**
 * Section header with category accent pill, 20/26 semibold heading, rolling count, and optional "See all".
 */
@Composable
fun SectionHeader(
  title: String,
  modifier: Modifier = Modifier,
  accent: CategoryAccent? = null,
  count: Int? = null,
  actionLabel: String? = null,
  onAction: (() -> Unit)? = null,
  actionTestTag: String? = null,
) {
  Row(
    modifier = modifier.fillMaxWidth().semantics { heading() },
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    if (accent != null) {
      Box(
        modifier =
          Modifier
            .size(width = AppSpacing.xs, height = AppSpacing.xl)
            .clip(AppShapes.pill)
            .background(accent.gradientBrush),
      )
    }
    Text(
      text = title,
      style = MaterialTheme.typography.headlineSmall,
      color = MaterialTheme.colorScheme.onBackground,
      maxLines = 1,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.weight(1f),
    )
    if (count != null) {
      Surface(
        shape = AppShapes.pill,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
      ) {
        RollingNumber(
          value = count,
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
        )
      }
    }
    if (actionLabel != null && onAction != null) {
      TextButton(
        onClick = onAction,
        modifier =
          Modifier
            .defaultMinSize(minHeight = AppSpacing.minTouchTarget)
            .then(if (actionTestTag != null) Modifier.testTag(actionTestTag) else Modifier),
      ) {
        Text(text = actionLabel, style = MaterialTheme.typography.labelLarge)
        Icon(
          imageVector = Icons.AutoMirrored.Rounded.KeyboardArrowRight,
          contentDescription = null,
          modifier = Modifier.size(AppSpacing.iconMd),
        )
      }
    }
  }
}

/**
 * Reusable 48dp+ list row with optional leading glyph, title, subtitle, and trailing content.
 */
@Composable
fun ListRow(
  title: String,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  leading: (@Composable () -> Unit)? = null,
  trailing: (@Composable () -> Unit)? = null,
  onClick: (() -> Unit)? = null,
) {
  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = AppSpacing.minTouchTarget)
        .clip(AppShapes.input)
        .then(
          if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier
        )
        .padding(horizontal = AppSpacing.sm, vertical = AppSpacing.sm),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
  ) {
    leading?.invoke()
    Column(
      modifier = Modifier.weight(1f),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
        maxLines = 2,
        overflow = TextOverflow.Ellipsis,
      )
      if (!subtitle.isNullOrBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
          maxLines = 2,
          overflow = TextOverflow.Ellipsis,
        )
      }
    }
    trailing?.invoke()
  }
}

/**
 * Unified Chip component with 48dp accessible touch height and category accent tinting.
 */
@Composable
fun AppChip(
  label: String,
  selected: Boolean,
  onClick: () -> Unit,
  modifier: Modifier = Modifier,
  leadingIcon: ImageVector? = null,
  accent: CategoryAccent? = null,
) {
  val selectedBg = accent?.containerBg ?: MaterialTheme.colorScheme.primaryContainer
  val selectedFg = accent?.iconTint ?: MaterialTheme.colorScheme.onPrimaryContainer

  FilterChip(
    selected = selected,
    onClick = onClick,
    shape = AppShapes.chip,
    leadingIcon =
      leadingIcon?.let { icon ->
        {
          Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(AppSpacing.iconSm),
          )
        }
      },
    label = {
      Text(
        text = label,
        style = MaterialTheme.typography.labelLarge,
        maxLines = 1,
        overflow = TextOverflow.Ellipsis,
      )
    },
    colors =
      FilterChipDefaults.filterChipColors(
        selectedContainerColor = selectedBg,
        selectedLabelColor = selectedFg,
        selectedLeadingIconColor = selectedFg,
      ),
    border =
      FilterChipDefaults.filterChipBorder(
        enabled = true,
        selected = selected,
        borderColor = MaterialTheme.colorScheme.outlineVariant,
        selectedBorderColor = selectedFg.copy(alpha = 0.45f),
      ),
    modifier = modifier.heightIn(min = AppSpacing.minTouchTarget),
  )
}

/**
 * macOS-inspired SegmentedControl with spring-animated selection pill.
 */
@Composable
fun <T> SegmentedControl(
  options: List<T>,
  selected: T,
  onSelect: (T) -> Unit,
  labelFor: (T) -> String,
  modifier: Modifier = Modifier,
  testTagPrefix: String = "segment",
) {
  val reduceMotion = LocalReduceMotion.current
  val haptic = LocalHapticFeedback.current
  Surface(
    shape = AppShapes.input,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier = modifier.fillMaxWidth(),
  ) {
    Row(
      modifier = Modifier.padding(AppSpacing.xs),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      options.forEachIndexed { idx, option ->
        val isSelected = option == selected
        val bg by animateColorAsState(
          targetValue =
            if (isSelected) MaterialTheme.colorScheme.surface
            else Color.Transparent,
          animationSpec = MotionSpec.colorSpec(reduceMotion),
          label = "segmentBg_$idx",
        )
        val fg by animateColorAsState(
          targetValue =
            if (isSelected) MaterialTheme.colorScheme.onSurface
            else MaterialTheme.colorScheme.onSurfaceVariant,
          animationSpec = MotionSpec.colorSpec(reduceMotion),
          label = "segmentFg_$idx",
        )
        val elev by animateDpAsState(
          targetValue = if (isSelected) GlassElevation.RAISED.shadowDp else AppSpacing.none,
          animationSpec = MotionSpec.springSnappy(reduceMotion),
          label = "segmentElev_$idx",
        )
        Surface(
          shape = AppShapes.chip,
          color = bg,
          shadowElevation = elev,
          modifier =
            Modifier
              .weight(1f)
              .heightIn(min = AppSpacing.minTouchTarget)
              .clip(AppShapes.chip)
              .clickable(role = Role.Tab) {
                if (!isSelected) {
                  haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  onSelect(option)
                }
              }
              .testTag("${testTagPrefix}_$idx"),
        ) {
          Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.sm),
          ) {
            Text(
              text = labelFor(option),
              style = MaterialTheme.typography.labelLarge,
              color = fg,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}

/**
 * Accessible Stepper with 48dp +/- controls, haptic step ticks, and RollingNumber display.
 */
@Composable
fun Stepper(
  label: String,
  value: Int,
  range: IntRange,
  onValueChange: (Int) -> Unit,
  modifier: Modifier = Modifier,
  suffix: String = "",
) {
  val haptic = LocalHapticFeedback.current
  Row(
    modifier = modifier.fillMaxWidth().heightIn(min = AppSpacing.minTouchTarget),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Text(
      text = label,
      style = MaterialTheme.typography.titleMedium,
      color = MaterialTheme.colorScheme.onSurface,
      modifier = Modifier.weight(1f),
    )
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      IconButton(
        onClick = {
          val next = (value - 1).coerceIn(range)
          if (next != value) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onValueChange(next)
          }
        },
        enabled = value > range.first,
        modifier = Modifier.size(AppSpacing.minTouchTarget),
      ) {
        Icon(Icons.Rounded.Remove, contentDescription = "Decrease $label")
      }
      Surface(
        shape = AppShapes.chip,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier.changeHighlight(value, MaterialTheme.colorScheme.primary),
      ) {
        RollingNumber(
          value = value,
          suffix = suffix,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurface,
          modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
        )
      }
      IconButton(
        onClick = {
          val next = (value + 1).coerceIn(range)
          if (next != value) {
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
            onValueChange(next)
          }
        },
        enabled = value < range.last,
        modifier = Modifier.size(AppSpacing.minTouchTarget),
      ) {
        Icon(Icons.Rounded.Add, contentDescription = "Increase $label")
      }
    }
  }
}

/**
 * Fitts's law SliderRow: 48dp-tall hit area, haptic ticks at discrete steps,
 * RollingNumber readout with 600ms change-blindness highlight flash.
 */
@Composable
fun SliderRow(
  label: String,
  value: Float,
  valueRange: ClosedFloatingPointRange<Float>,
  onValueChange: (Float) -> Unit,
  valueLabel: String,
  modifier: Modifier = Modifier,
  steps: Int = 0,
) {
  val haptic = LocalHapticFeedback.current
  var lastTickBucket by remember { mutableIntStateOf(value.toInt()) }

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Text(
        text = label,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurface,
      )
      Surface(
        shape = AppShapes.badge,
        color = MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.55f),
        modifier = Modifier.changeHighlight(valueLabel, MaterialTheme.colorScheme.primary),
      ) {
        RollingNumber(
          text = valueLabel,
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.primary,
          modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
        )
      }
    }
    Box(
      modifier = Modifier.fillMaxWidth().heightIn(min = AppSpacing.minTouchTarget),
      contentAlignment = Alignment.Center,
    ) {
      Slider(
        value = value,
        onValueChange = { next ->
          val bucket = next.toInt()
          if (bucket != lastTickBucket) {
            lastTickBucket = bucket
            haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          }
          onValueChange(next)
        },
        valueRange = valueRange,
        steps = steps,
        colors =
          SliderDefaults.colors(
            thumbColor = MaterialTheme.colorScheme.primary,
            activeTrackColor = MaterialTheme.colorScheme.primary,
          ),
        modifier = Modifier.fillMaxWidth(),
      )
    }
  }
}

/**
 * Accessible SwitchRow with tactile spring feedback and 48dp+ row touch target.
 */
@Composable
fun SwitchRow(
  title: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
  modifier: Modifier = Modifier,
  subtitle: String? = null,
  switchTestTag: String? = null,
) {
  val haptic = LocalHapticFeedback.current
  val reduceMotion = LocalReduceMotion.current
  val thumbScale by animateFloatAsState(
    targetValue = if (checked && !reduceMotion) 1.04f else 1f,
    animationSpec = MotionSpec.springPlayful(reduceMotion),
    label = "switchThumbSpring",
  )

  Row(
    modifier =
      modifier
        .fillMaxWidth()
        .heightIn(min = AppSpacing.minTouchTarget)
        .clip(AppShapes.input)
        .clickable(role = Role.Switch) {
          haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          onCheckedChange(!checked)
        }
        .padding(vertical = AppSpacing.xs),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    Column(
      modifier = Modifier.weight(1f).padding(end = AppSpacing.md),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      Text(
        text = title,
        style = MaterialTheme.typography.titleMedium,
        color = MaterialTheme.colorScheme.onSurface,
      )
      if (!subtitle.isNullOrBlank()) {
        Text(
          text = subtitle,
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
    Switch(
      checked = checked,
      onCheckedChange = {
        haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
        onCheckedChange(it)
      },
      colors =
        SwitchDefaults.colors(
          checkedTrackColor = MaterialTheme.colorScheme.primary,
          checkedThumbColor = MaterialTheme.colorScheme.onPrimary,
        ),
      modifier =
        Modifier
          .graphicsLayer {
            scaleX = thumbScale
            scaleY = thumbScale
          }
          .then(if (switchTestTag != null) Modifier.testTag(switchTestTag) else Modifier),
    )
  }
}

/**
 * Compact glass FilePill displaying file name, rolling size, change highlight on update,
 * tap-to-preview support, and accessible remove affordance.
 */
@Composable
fun FilePill(
  displayName: String,
  sizeBytes: Long,
  modifier: Modifier = Modifier,
  subtitleExtra: String? = null,
  onClick: (() -> Unit)? = null,
  onRemove: (() -> Unit)? = null,
) {
  Surface(
    shape = AppShapes.input,
    color = MaterialTheme.colorScheme.surfaceContainer,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier =
      modifier
        .fillMaxWidth()
        .changeHighlight("$displayName:$sizeBytes", MaterialTheme.colorScheme.primary)
        .clip(AppShapes.input)
        .then(if (onClick != null) Modifier.clickable(role = Role.Button, onClick = onClick) else Modifier),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Surface(
        shape = AppShapes.squircle,
        color = MaterialTheme.colorScheme.primaryContainer,
        modifier = Modifier.size(AppSpacing.glyphSm),
      ) {
        Box(contentAlignment = Alignment.Center) {
          Icon(
            imageVector = Icons.Rounded.Description,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.primary,
            modifier = Modifier.size(AppSpacing.iconMd),
          )
        }
      }
      Column(modifier = Modifier.weight(1f)) {
        Text(
          text = displayName,
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.onSurface,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          RollingNumber(
            text = formatFileSize(sizeBytes),
            style = MaterialTheme.typography.bodySmall.tabular(),
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
          if (!subtitleExtra.isNullOrBlank()) {
            Text(
              text = "• $subtitleExtra",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
      if (onRemove != null) {
        IconButton(
          onClick = onRemove,
          modifier = Modifier.size(AppSpacing.minTouchTarget),
        ) {
          Icon(
            imageVector = Icons.Rounded.Close,
            contentDescription = "Remove $displayName",
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.size(AppSpacing.iconMd),
          )
        }
      }
    }
  }
}

/**
 * macOS-inspired frosted glass DockBar anchored above navigation insets.
 * Von Restorff: only the active item displays the glowing pill highlight.
 */
data class DockItem(
  val id: String,
  val label: String,
  val icon: ImageVector,
  val badgeCount: Int = 0,
)

@Composable
fun DockBar(
  items: List<DockItem>,
  activeId: String,
  onSelect: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current
  val haptic = LocalHapticFeedback.current

  Box(
    modifier =
      modifier
        .fillMaxWidth()
        .navigationBarsPadding()
        .padding(horizontal = AppSpacing.screenHorizontalPhone, vertical = AppSpacing.sm),
    contentAlignment = Alignment.Center,
  ) {
    Surface(
      shape = AppShapes.pill,
      color =
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
          alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
        ),
      border =
        BorderStroke(
          AppSpacing.hairline,
          if (isDark) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.36f),
        ),
      shadowElevation = GlassElevation.FLOATING.shadowDp,
      modifier = Modifier.testTag("macos_dock_bar"),
    ) {
      // Uniform inner inset on all 4 sides keeps active/hover pill strictly concentric with outer capsule
      Row(
        modifier = Modifier.padding(AppSpacing.xs),
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        items.forEach { item ->
          val isActive = item.id == activeId
          val interactionSource = remember { MutableInteractionSource() }
          val isHovered by interactionSource.collectIsHoveredAsState()
          val isPressed by interactionSource.collectIsPressedAsState()

          val pressScale by animateFloatAsState(
            targetValue = if (isPressed && !reduceMotion) MotionSpec.Exaggeration.PRESS_SCALE else 1f,
            animationSpec = MotionSpec.springSnappy(reduceMotion),
            label = "dockScale_${item.id}",
          )
          val pillBg by animateColorAsState(
            targetValue =
              when {
                isActive ->
                  MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.10f)
                isHovered ->
                  MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.08f else 0.06f)
                else -> Color.Transparent
              },
            animationSpec = MotionSpec.colorSpec(reduceMotion),
            label = "dockBg_${item.id}",
          )
          val pillBorder by animateColorAsState(
            targetValue =
              when {
                isActive ->
                  MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.22f else 0.16f)
                isHovered ->
                  MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.14f else 0.10f)
                else -> Color.Transparent
              },
            animationSpec = MotionSpec.colorSpec(reduceMotion),
            label = "dockBorder_${item.id}",
          )
          val iconTint by animateColorAsState(
            targetValue =
              when {
                isActive -> MaterialTheme.colorScheme.onSurface
                isHovered -> MaterialTheme.colorScheme.onSurface.copy(alpha = 0.90f)
                else -> MaterialTheme.colorScheme.onSurfaceVariant
              },
            animationSpec = MotionSpec.colorSpec(reduceMotion),
            label = "dockTint_${item.id}",
          )

          Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier =
              Modifier
                .defaultMinSize(minWidth = AppSpacing.dockHeight, minHeight = AppSpacing.minTouchTarget)
                .graphicsLayer {
                  scaleX = pressScale
                  scaleY = pressScale
                }
                .clip(AppShapes.pill)
                .background(pillBg)
                .border(
                  width = AppSpacing.hairline,
                  color = pillBorder,
                  shape = AppShapes.pill,
                )
                .clickable(
                  interactionSource = interactionSource,
                  indication = androidx.compose.material3.ripple(),
                  role = Role.Tab,
                ) {
                  haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
                  onSelect(item.id)
                }
                .padding(horizontal = AppSpacing.md, vertical = AppSpacing.sm)
                .testTag("dock_item_${item.id}"),
          ) {
            Icon(
              imageVector = item.icon,
              contentDescription = item.label,
              tint = iconTint,
              modifier = Modifier.size(AppSpacing.iconMd),
            )
            Text(
              text = item.label,
              style = MaterialTheme.typography.labelSmall,
              color = iconTint,
              maxLines = 1,
              overflow = TextOverflow.Ellipsis,
            )
          }
        }
      }
    }
  }
}
