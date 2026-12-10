package com.pdftools.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.model.ToolViewMode
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SquircleToolGlyph
import com.pdftools.core.ui.components.ToolCard
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.rememberTunedFlingBehavior
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor

/**
 * Full-screen "See all" Category Grid view:
 * Collapsing large title, category squircle glyph, rolling tool count, staggered squircle grid,
 * tuned fling behavior, and Predictive Back scrubbing.
 */
@Composable
fun CategoryGridOverlay(
  category: ToolCategory,
  tools: List<ToolDefinition>,
  favorites: Set<String>,
  onNavigateBack: () -> Unit,
  onOpenTool: (ToolDefinition) -> Unit,
  onToggleFavorite: (String) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(category, isDark)
  val title = stringResource(ToolStrings.categoryTitleRes(category))
  val flingBehavior = rememberTunedFlingBehavior(lowFriction = false)

  PredictiveBackContainer(onBack = onNavigateBack, modifier = modifier) {
    ScreenScaffold(
      title = title,
      floatingTopBar = true,
      leadingGlyph = {
        SquircleToolGlyph(
          icon = Icons.Rounded.Apps,
          accent = accent,
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
          monochrome = true,
        )
      },
      onNavigateBack = onNavigateBack,
      backTestTag = "category_grid_back_button",
      actions = {
        Surface(
          shape = AppShapes.pill,
          color = MaterialTheme.colorScheme.surfaceContainer,
          modifier = Modifier.padding(end = AppSpacing.sm),
        ) {
          RollingNumber(
            value = tools.size,
            suffix = " tools",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
          )
        }
      },
    ) { innerPadding, horizontalPadding ->
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val columns =
          when {
            maxWidth >= AppSpacing.wideBreakpoint -> 6
            maxWidth >= AppSpacing.tabletBreakpoint -> 5
            else -> 3
          }

        LazyVerticalGrid(
          columns = GridCells.Fixed(columns),
          flingBehavior = flingBehavior,
          contentPadding =
            PaddingValues(
              start = horizontalPadding,
              end = horizontalPadding,
              top = innerPadding.calculateTopPadding() + AppSpacing.sm,
              bottom = innerPadding.calculateBottomPadding() + AppSpacing.xl,
            ),
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.itemGap),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.itemGap),
          modifier = Modifier.fillMaxSize().testTag("category_see_all_grid_${category.id}"),
        ) {
          itemsIndexed(tools, key = { _, t -> "see_all_${t.id}" }) { index, tool ->
            ToolCard(
              tool = tool,
              displayCategory = category,
              viewMode = ToolViewMode.LARGE_GRID,
              isFavorite = tool.id in favorites,
              onClick = { onOpenTool(tool) },
              onToggleFavorite = { onToggleFavorite(tool.id) },
              modifier = Modifier.animateItem().staggeredEntrance(index),
            )
          }
        }
      }
    }
  }
}
