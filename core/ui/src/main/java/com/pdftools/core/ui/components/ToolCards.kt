package com.pdftools.core.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsHoveredAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.StarBorder
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.model.ToolViewMode
import com.pdftools.core.ui.R
import com.pdftools.core.ui.icon.toImageVector
import com.pdftools.core.ui.motion.DohertyLatencyMonitor
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.pressScale
import com.pdftools.core.ui.motion.toolSharedContainer
import com.pdftools.core.ui.motion.toolSharedTile
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor

@Composable
fun ToolCard(
  tool: ToolDefinition,
  displayCategory: ToolCategory,
  viewMode: ToolViewMode,
  isFavorite: Boolean,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  modifier: Modifier = Modifier,
  enableSharedTransition: Boolean = true,
) {
  val wrappedClick = {
    DohertyLatencyMonitor.markInteractionStart("open_${tool.id}")
    onClick()
  }
  when (viewMode) {
    ToolViewMode.LARGE_GRID ->
      LargeGridToolCard(
        tool = tool,
        displayCategory = displayCategory,
        isFavorite = isFavorite,
        onClick = wrappedClick,
        onToggleFavorite = onToggleFavorite,
        enableSharedTransition = enableSharedTransition,
        modifier = modifier,
      )
    ToolViewMode.SMALL_GRID ->
      SmallGridToolCard(
        tool = tool,
        displayCategory = displayCategory,
        isFavorite = isFavorite,
        onClick = wrappedClick,
        onToggleFavorite = onToggleFavorite,
        enableSharedTransition = enableSharedTransition,
        modifier = modifier,
      )
    ToolViewMode.LIST ->
      ListToolCard(
        tool = tool,
        displayCategory = displayCategory,
        isFavorite = isFavorite,
        compact = false,
        showDescription = false,
        onClick = wrappedClick,
        onToggleFavorite = onToggleFavorite,
        enableSharedTransition = enableSharedTransition,
        modifier = modifier,
      )
    ToolViewMode.COMPACT_LIST ->
      ListToolCard(
        tool = tool,
        displayCategory = displayCategory,
        isFavorite = isFavorite,
        compact = true,
        showDescription = false,
        onClick = wrappedClick,
        onToggleFavorite = onToggleFavorite,
        enableSharedTransition = enableSharedTransition,
        modifier = modifier,
      )
    ToolViewMode.DETAILED_LIST ->
      ListToolCard(
        tool = tool,
        displayCategory = displayCategory,
        isFavorite = isFavorite,
        compact = false,
        showDescription = true,
        onClick = wrappedClick,
        onToggleFavorite = onToggleFavorite,
        enableSharedTransition = enableSharedTransition,
        modifier = modifier,
      )
  }
}

/**
 * Clean borderless monochrome app-icon tile used in Home horizontal snap carousels.
 * No outer box card — just the monochrome squircle icon, a neat small star overlay on its corner,
 * and the tool label underneath.
 */
@Composable
fun CarouselToolTile(
  tool: ToolDefinition,
  displayCategory: ToolCategory,
  isFavorite: Boolean,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  modifier: Modifier = Modifier,
  enableSharedTransition: Boolean = true,
) {
  IconOnlyToolTile(
    tool = tool,
    displayCategory = displayCategory,
    isFavorite = isFavorite,
    boxSize = AppSpacing.glyphHero,
    iconSize = AppSpacing.iconLg + AppSpacing.xs,
    compactLabel = false,
    onClick = {
      DohertyLatencyMonitor.markInteractionStart("open_${tool.id}")
      onClick()
    },
    onToggleFavorite = onToggleFavorite,
    enableSharedTransition = enableSharedTransition,
    modifier = modifier.width(AppSpacing.glyphHero + AppSpacing.md),
  )
}

@Composable
private fun LargeGridToolCard(
  tool: ToolDefinition,
  displayCategory: ToolCategory,
  isFavorite: Boolean,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  enableSharedTransition: Boolean,
  modifier: Modifier = Modifier,
) {
  IconOnlyToolTile(
    tool = tool,
    displayCategory = displayCategory,
    isFavorite = isFavorite,
    boxSize = AppSpacing.glyphHero,
    iconSize = AppSpacing.iconLg + AppSpacing.xs,
    compactLabel = false,
    onClick = onClick,
    onToggleFavorite = onToggleFavorite,
    enableSharedTransition = enableSharedTransition,
    modifier = modifier.fillMaxWidth(),
  )
}

@Composable
private fun SmallGridToolCard(
  tool: ToolDefinition,
  displayCategory: ToolCategory,
  isFavorite: Boolean,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  enableSharedTransition: Boolean,
  modifier: Modifier = Modifier,
) {
  IconOnlyToolTile(
    tool = tool,
    displayCategory = displayCategory,
    isFavorite = isFavorite,
    boxSize = AppSpacing.glyphMd,
    iconSize = AppSpacing.iconMd,
    compactLabel = true,
    onClick = onClick,
    onToggleFavorite = onToggleFavorite,
    enableSharedTransition = enableSharedTransition,
    modifier = modifier.fillMaxWidth(),
  )
}

/**
 * Borderless monochrome icon tile with a compact star badge tucked cleanly over the icon's top-right corner.
 */
@Composable
private fun IconOnlyToolTile(
  tool: ToolDefinition,
  displayCategory: ToolCategory,
  isFavorite: Boolean,
  boxSize: Dp,
  iconSize: Dp,
  compactLabel: Boolean,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  enableSharedTransition: Boolean,
  modifier: Modifier = Modifier,
) {
  val accentCategory =
    if (displayCategory == ToolCategory.FREQUENTLY_USED) tool.primaryCategory else displayCategory
  val title = stringResource(ToolStrings.toolTitleRes(tool.id))
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()
  val hovered by interactionSource.collectIsHoveredAsState()
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current

  val hoverBg by
    animateColorAsState(
      targetValue =
        if (hovered) MaterialTheme.colorScheme.onSurface.copy(alpha = if (isDark) 0.06f else 0.04f)
        else Color.Transparent,
      animationSpec = MotionSpec.colorSpec(reduceMotion),
      label = "iconTileHoverBg_${tool.id}",
    )

  Column(
    horizontalAlignment = Alignment.CenterHorizontally,
    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    modifier =
      modifier
        .then(if (enableSharedTransition) Modifier.toolSharedContainer(tool.id) else Modifier)
        .pressScale(pressed)
        .clip(AppShapes.card)
        .background(hoverBg)
        .clickable(
          interactionSource = interactionSource,
          indication = androidx.compose.material3.ripple(),
          role = Role.Button,
          onClick = onClick,
        )
        .padding(horizontal = AppSpacing.xs, vertical = AppSpacing.sm)
        .testTag("tool_card_${tool.id}"),
  ) {
    // Tight icon wrapper so the small star badge hugs the squircle's top-right corner cleanly
    Box(
      contentAlignment = Alignment.Center,
      modifier = Modifier.size(boxSize + AppSpacing.sm),
    ) {
      ToolIconBox(
        tool = tool,
        accentCategory = accentCategory,
        boxSize = boxSize,
        iconSize = iconSize,
        modifier = if (enableSharedTransition) Modifier.toolSharedTile(tool.id) else Modifier,
      )

      if (tool.usesServerBadge) {
        CompactCornerServerBadge(
          modifier = Modifier.align(Alignment.TopStart),
        )
      }

      CompactIconStarBadge(
        toolTitle = title,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        modifier = Modifier.align(Alignment.TopEnd).testTag("favorite_star_${tool.id}"),
      )
    }

    Text(
      text = title,
      style = if (compactLabel) MaterialTheme.typography.labelSmall else MaterialTheme.typography.labelMedium,
      color = MaterialTheme.colorScheme.onSurface,
      textAlign = TextAlign.Center,
      maxLines = 2,
      overflow = TextOverflow.Ellipsis,
      modifier = Modifier.fillMaxWidth().padding(horizontal = AppSpacing.xs),
    )
  }
}

@Composable
private fun ListToolCard(
  tool: ToolDefinition,
  displayCategory: ToolCategory,
  isFavorite: Boolean,
  compact: Boolean,
  showDescription: Boolean,
  onClick: () -> Unit,
  onToggleFavorite: () -> Unit,
  enableSharedTransition: Boolean,
  modifier: Modifier = Modifier,
) {
  val accentCategory =
    if (displayCategory == ToolCategory.FREQUENTLY_USED) tool.primaryCategory else displayCategory
  val title = stringResource(ToolStrings.toolTitleRes(tool.id))
  val description = stringResource(ToolStrings.toolDescriptionRes(tool.id))
  val interactionSource = remember { MutableInteractionSource() }
  val pressed by interactionSource.collectIsPressedAsState()

  GlassCard(
    elevation = GlassElevation.FLAT,
    contentPadding =
      PaddingValues(
        horizontal = if (compact) AppSpacing.md else AppSpacing.lg,
        vertical = if (compact) AppSpacing.sm else AppSpacing.md,
      ),
    modifier =
      modifier
        .fillMaxWidth()
        .then(if (enableSharedTransition) Modifier.toolSharedContainer(tool.id) else Modifier)
        .pressScale(pressed)
        .clip(AppShapes.card)
        .clickable(
          interactionSource = interactionSource,
          indication = androidx.compose.material3.ripple(),
          role = Role.Button,
          onClick = onClick,
        )
        .testTag("tool_card_${tool.id}"),
  ) {
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      ToolIconBox(
        tool = tool,
        accentCategory = accentCategory,
        boxSize = if (compact) AppSpacing.glyphSm else AppSpacing.glyphMd,
        iconSize = if (compact) AppSpacing.iconMd else AppSpacing.iconLg,
        modifier = if (enableSharedTransition) Modifier.toolSharedTile(tool.id) else Modifier,
      )
      Spacer(modifier = Modifier.width(if (compact) AppSpacing.md else AppSpacing.lg))
      Column(modifier = Modifier.weight(1f)) {
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          Text(
            text = title,
            style =
              if (compact) MaterialTheme.typography.bodyMedium
              else MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f, fill = false),
          )
          if (tool.usesServerBadge) {
            ServerBadge(compact = compact)
          }
        }
        if (showDescription) {
          Spacer(modifier = Modifier.height(AppSpacing.xs))
          Text(
            text = description,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
          )
          Spacer(modifier = Modifier.height(AppSpacing.sm))
          Surface(
            shape = AppShapes.badge,
            color = MaterialTheme.colorScheme.surfaceVariant,
          ) {
            Text(
              text =
                stringResource(
                  if (tool.usesServerBadge) R.string.badge_uses_server
                  else R.string.badge_on_device
                ),
              style = MaterialTheme.typography.labelSmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.padding(horizontal = AppSpacing.sm, vertical = AppSpacing.xs),
            )
          }
        }
      }
      FavoriteStarButton(
        toolTitle = title,
        isFavorite = isFavorite,
        onToggleFavorite = onToggleFavorite,
        iconSize = AppSpacing.iconMd,
        modifier = Modifier.testTag("favorite_star_${tool.id}"),
      )
    }
  }
}

@Composable
fun ToolIconBox(
  tool: ToolDefinition,
  accentCategory: ToolCategory,
  boxSize: Dp,
  iconSize: Dp,
  modifier: Modifier = Modifier,
  monochrome: Boolean = true,
) {
  val isDark = LocalIsDarkTheme.current
  val accent = remember(accentCategory, isDark) { categoryAccentFor(accentCategory, isDark) }
  SquircleToolGlyph(
    icon = tool.icon.toImageVector(),
    accent = accent,
    boxSize = boxSize,
    iconSize = iconSize,
    monochrome = monochrome,
    modifier = modifier,
  )
}

/**
 * Compact monochrome star badge neatly overlaid on the top-right corner of a squircle tool icon.
 * Pops briefly via [MotionSpec.Exaggeration.FAVORITE_STAR_POP] when favorited.
 */
@Composable
private fun CompactIconStarBadge(
  toolTitle: String,
  isFavorite: Boolean,
  onToggleFavorite: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current
  val haptic = LocalHapticFeedback.current
  val scaleAnim = remember { Animatable(1f) }
  var prevFav by remember { mutableStateOf(isFavorite) }

  LaunchedEffect(isFavorite) {
    if (isFavorite && !prevFav && !reduceMotion) {
      scaleAnim.snapTo(0.8f)
      scaleAnim.animateTo(MotionSpec.Exaggeration.FAVORITE_STAR_POP, MotionSpec.springSnappy(false))
      scaleAnim.animateTo(1f, MotionSpec.springPlayful(false))
    } else {
      scaleAnim.snapTo(1f)
    }
    prevFav = isFavorite
  }

  val badgeBg by
    animateColorAsState(
      targetValue =
        if (isFavorite) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.94f else 0.96f),
      animationSpec = MotionSpec.colorSpec(reduceMotion),
      label = "cornerStarBg",
    )

  val badgeBorder by
    animateColorAsState(
      targetValue =
        if (isFavorite) MaterialTheme.colorScheme.onSurface
        else if (isDark) Color.White.copy(alpha = 0.16f)
        else MaterialTheme.colorScheme.outline.copy(alpha = 0.32f),
      animationSpec = MotionSpec.colorSpec(reduceMotion),
      label = "cornerStarBorder",
    )

  val starTint by
    animateColorAsState(
      targetValue =
        if (isFavorite) MaterialTheme.colorScheme.surface
        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.78f),
      animationSpec = MotionSpec.colorSpec(reduceMotion),
      label = "cornerStarTint",
    )

  val cdText =
    stringResource(
      if (isFavorite) R.string.cd_favorite_remove else R.string.cd_favorite_add,
      toolTitle,
    )

  Box(
    contentAlignment = Alignment.Center,
    modifier =
      modifier
        .size(AppSpacing.cornerBadgeSize)
        .graphicsLayer {
          scaleX = scaleAnim.value
          scaleY = scaleAnim.value
        }
        .clip(AppShapes.pill)
        .background(badgeBg)
        .border(AppSpacing.hairline, badgeBorder, AppShapes.pill)
        .semantics { contentDescription = cdText }
        .clickable(role = Role.Button) {
          haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
          onToggleFavorite()
        },
  ) {
    Icon(
      imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
      contentDescription = null,
      tint = starTint,
      modifier = Modifier.size(AppSpacing.iconXs),
    )
  }
}

@Composable
private fun CompactCornerServerBadge(
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val cdText = stringResource(R.string.badge_uses_server)
  Box(
    contentAlignment = Alignment.Center,
    modifier =
      modifier
        .size(AppSpacing.cornerBadgeSize)
        .clip(AppShapes.pill)
        .background(MaterialTheme.colorScheme.surfaceContainerHigh.copy(alpha = if (isDark) 0.94f else 0.96f))
        .border(
          AppSpacing.hairline,
          if (isDark) Color.White.copy(alpha = 0.16f) else MaterialTheme.colorScheme.outline.copy(alpha = 0.32f),
          AppShapes.pill,
        )
        .semantics { contentDescription = cdText },
  ) {
    Icon(
      imageVector = Icons.Rounded.CloudQueue,
      contentDescription = null,
      tint = MaterialTheme.colorScheme.onSurfaceVariant,
      modifier = Modifier.size(AppSpacing.iconXs),
    )
  }
}

/**
 * Exaggeration principle: Favorite star pops to 1.35x using the playful spring when favorited,
 * degrading cleanly to a color cross-fade under Reduce Motion. Rendered in pure monochrome.
 */
@Composable
fun FavoriteStarButton(
  toolTitle: String,
  isFavorite: Boolean,
  onToggleFavorite: () -> Unit,
  modifier: Modifier = Modifier,
  iconSize: Dp = AppSpacing.iconMd,
) {
  val reduceMotion = LocalReduceMotion.current
  val haptic = LocalHapticFeedback.current
  val scaleAnim = remember { Animatable(1f) }
  var prevFav by remember { mutableStateOf(isFavorite) }

  LaunchedEffect(isFavorite) {
    if (isFavorite && !prevFav && !reduceMotion) {
      scaleAnim.snapTo(0.85f)
      scaleAnim.animateTo(MotionSpec.Exaggeration.FAVORITE_STAR_POP, MotionSpec.springSnappy(false))
      scaleAnim.animateTo(1f, MotionSpec.springPlayful(false))
    } else {
      scaleAnim.snapTo(1f)
    }
    prevFav = isFavorite
  }

  val tint by
    animateColorAsState(
      targetValue =
        if (isFavorite) MaterialTheme.colorScheme.onSurface
        else MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.55f),
      animationSpec = MotionSpec.colorSpec(reduceMotion),
      label = "favoriteStarTint",
    )

  IconButton(
    onClick = {
      haptic.performHapticFeedback(HapticFeedbackType.TextHandleMove)
      onToggleFavorite()
    },
    modifier = modifier.size(AppSpacing.minTouchTarget),
  ) {
    Icon(
      imageVector = if (isFavorite) Icons.Rounded.Star else Icons.Rounded.StarBorder,
      contentDescription =
        stringResource(
          if (isFavorite) R.string.cd_favorite_remove else R.string.cd_favorite_add,
          toolTitle,
        ),
      tint = tint,
      modifier =
        Modifier
          .size(iconSize)
          .graphicsLayer {
            scaleX = scaleAnim.value
            scaleY = scaleAnim.value
          },
    )
  }
}

@Composable
fun ServerBadge(
  compact: Boolean = false,
  modifier: Modifier = Modifier,
) {
  Surface(
    modifier = modifier,
    shape = AppShapes.pill,
    color = MaterialTheme.colorScheme.surfaceContainerHigh,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
  ) {
    Row(
      modifier = Modifier.padding(horizontal = if (compact) AppSpacing.sm else AppSpacing.md, vertical = AppSpacing.xs),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      Icon(
        imageVector = Icons.Rounded.CloudQueue,
        contentDescription = stringResource(R.string.badge_uses_server),
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.size(AppSpacing.iconSm),
      )
      if (!compact) {
        Text(
          text = stringResource(R.string.badge_uses_server),
          style = MaterialTheme.typography.labelSmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    }
  }
}
