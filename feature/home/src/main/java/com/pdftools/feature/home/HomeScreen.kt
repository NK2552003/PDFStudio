package com.pdftools.feature.home

import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.snapping.rememberSnapFlingBehavior
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.GridItemSpan
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.itemsIndexed
import androidx.compose.foundation.lazy.grid.rememberLazyGridState
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ListAlt
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.automirrored.rounded.ViewList
import androidx.compose.material.icons.rounded.Apps
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.DownloadDone
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PictureAsPdf
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.SearchOff
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.ViewHeadline
import androidx.compose.material3.Badge
import androidx.compose.material3.BadgedBox
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.model.ToolViewMode
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.CarouselToolTile
import com.pdftools.core.ui.components.DockBar
import com.pdftools.core.ui.components.DockItem
import com.pdftools.core.ui.components.EmptyState
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SquircleToolGlyph
import com.pdftools.core.ui.components.ToolCard
import com.pdftools.core.ui.motion.DohertyLatencyMonitor
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.rememberTunedFlingBehavior
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.strings.ToolStrings
import androidx.compose.foundation.layout.width
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.LocalOpenInPdfViewer
import com.pdftools.core.ui.components.PdfViewerOpenRequest
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import java.io.File
import kotlinx.coroutines.launch

@Composable
fun HomeScreen(
  uiState: HomeUiState,
  onSearchQueryChange: (String) -> Unit,
  onSelectCategory: (ToolCategory) -> Unit,
  onSetViewMode: (ToolViewMode) -> Unit,
  onToggleFavorite: (String) -> Unit,
  onCycleThemeMode: (Offset?) -> Unit,
  onSelectLanguage: (AppLanguage) -> Unit,
  onOpenTool: (ToolDefinition) -> Unit,
  onOpenHistory: () -> Unit,
  onOpenSettings: () -> Unit,
  modifier: Modifier = Modifier,
) {
  val gridState = rememberLazyGridState()
  val chipRowState = rememberLazyListState()
  val coroutineScope = rememberCoroutineScope()
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current
  val listFlingBehavior = rememberTunedFlingBehavior(lowFriction = false)
  val openInViewer = LocalOpenInPdfViewer.current

  var seeAllCategory by remember { mutableStateOf<ToolCategory?>(null) }
  var themeToggleCenter by remember { mutableStateOf<Offset?>(null) }

  LaunchedEffect(Unit) {
    DohertyLatencyMonitor.markFeedbackRendered("home_ready")
  }

  val viewMode = uiState.preferences.viewMode
  val isCarouselMode = !uiState.isSearching && viewMode == ToolViewMode.LARGE_GRID

  val hasContinueReading = uiState.readingStates.any { File(it.localPath).exists() }

  // Precompute grid item index for every category section header so chips jump cleanly
  val sectionHeaderIndices =
    remember(uiState.sections, uiState.isSearching, isCarouselMode, hasContinueReading) {
      if (uiState.isSearching) {
        emptyMap()
      } else {
        val map = mutableMapOf<ToolCategory, Int>()
        var runningIndex = 1 // Index 0 = Hero/Search/Chips/ViewSwitcher
        uiState.sections.forEach { section ->
          map[section.category] = runningIndex
          runningIndex += if (isCarouselMode) 2 else (1 + section.tools.size)
          if (section.category == ToolCategory.EXTRAS && hasContinueReading) {
            runningIndex += 1
          }
        }
        map
      }
    }

  val visibleCategory by
    remember(sectionHeaderIndices) {
      derivedStateOf {
        val firstVisible = gridState.firstVisibleItemIndex
        sectionHeaderIndices.entries
          .lastOrNull { (_, idx) -> idx <= firstVisible + 1 }
          ?.key ?: ToolCategory.FREQUENTLY_USED
      }
    }

  LaunchedEffect(visibleCategory, uiState.isSearching) {
    if (!uiState.isSearching) {
      onSelectCategory(visibleCategory)
      val chipIndex = ToolCategory.entries.indexOf(visibleCategory)
      if (chipIndex >= 0) {
        chipRowState.animateScrollToItem((chipIndex - 1).coerceAtLeast(0))
      }
    }
  }

  val dockItems = remember(uiState.historyItems.size) {
    listOf(
      DockItem("home", "Tools", Icons.Rounded.Apps),
      DockItem("history", "Recents", Icons.Rounded.History, badgeCount = uiState.historyItems.size),
      DockItem("reader", "Reader", Icons.AutoMirrored.Rounded.MenuBook),
      DockItem("settings", "Settings", Icons.Rounded.Settings),
    )
  }

  Box(modifier = modifier.fillMaxSize()) {
    ScreenScaffold(
      title = stringResource(R.string.title_pdf_tools),
      floatingTopBar = true,
      leadingGlyph = {
        SquircleToolGlyph(
          icon = Icons.Rounded.PictureAsPdf,
          accent = categoryAccentFor(ToolCategory.FREQUENTLY_USED, isDark),
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
          monochrome = true,
        )
      },
      actions = {
        IconButton(
          onClick = {
            DohertyLatencyMonitor.markInteractionStart("open_history")
            onOpenHistory()
          },
          modifier = Modifier.size(AppSpacing.minTouchTarget).clip(AppShapes.pill).testTag("topbar_history_button"),
        ) {
          BadgedBox(
            badge = {
              if (uiState.historyItems.isNotEmpty()) {
                Badge(
                  containerColor = MaterialTheme.colorScheme.onSurface,
                  contentColor = MaterialTheme.colorScheme.surface,
                ) {
                  RollingNumber(
                    value = uiState.historyItems.size.coerceAtMost(99),
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.surface,
                  )
                }
              }
            }
          ) {
            Icon(
              imageVector = Icons.Rounded.DownloadDone,
              contentDescription = stringResource(R.string.cd_open_history),
              tint = MaterialTheme.colorScheme.onSurface,
            )
          }
        }
        IconButton(
          onClick = { onCycleThemeMode(themeToggleCenter) },
          modifier =
            Modifier
              .size(AppSpacing.minTouchTarget)
              .clip(AppShapes.pill)
              .onGloballyPositioned { coords ->
                val pos = coords.positionInRoot()
                themeToggleCenter = Offset(pos.x + coords.size.width / 2f, pos.y + coords.size.height / 2f)
              }
              .testTag("topbar_theme_toggle"),
        ) {
          val themeIcon =
            when (uiState.preferences.themeMode) {
              ThemeMode.DARK -> Icons.Rounded.LightMode
              ThemeMode.LIGHT -> Icons.Rounded.DarkMode
              ThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto
            }
          Icon(
            imageVector = themeIcon,
            contentDescription = stringResource(R.string.cd_toggle_theme),
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
        IconButton(
          onClick = {
            DohertyLatencyMonitor.markInteractionStart("open_settings")
            onOpenSettings()
          },
          modifier = Modifier.size(AppSpacing.minTouchTarget).clip(AppShapes.pill).testTag("topbar_settings_button"),
        ) {
          Icon(
            imageVector = Icons.Rounded.Settings,
            contentDescription = stringResource(R.string.cd_open_settings),
            tint = MaterialTheme.colorScheme.onSurface,
          )
        }
      },
      bottomBar = {
        if (uiState.preferences.showDockBar) {
          DockBar(
            items = dockItems,
            activeId = "home",
            onSelect = { id ->
              when (id) {
                "home" -> coroutineScope.launch { gridState.animateScrollToItem(0) }
                "history" -> onOpenHistory()
                "reader" -> {
                  uiState.sections
                    .flatMap { it.tools }
                    .firstOrNull { it.id == ToolIds.PDF_READER }
                    ?.let(onOpenTool)
                }
                "settings" -> onOpenSettings()
              }
            },
          )
        }
      },
    ) { innerPadding, horizontalPadding ->
      BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxWidthDp = maxWidth
        val columns =
          when (viewMode) {
            ToolViewMode.LARGE_GRID ->
              when {
                maxWidthDp >= AppSpacing.wideBreakpoint -> 6
                maxWidthDp >= AppSpacing.tabletBreakpoint -> 5
                else -> 3
              }
            ToolViewMode.SMALL_GRID ->
              when {
                maxWidthDp >= AppSpacing.wideBreakpoint -> 8
                maxWidthDp >= AppSpacing.tabletBreakpoint -> 6
                else -> 4
              }
            ToolViewMode.LIST,
            ToolViewMode.COMPACT_LIST,
            ToolViewMode.DETAILED_LIST -> if (maxWidthDp >= AppSpacing.wideBreakpoint) 2 else 1
          }

        val itemSpacing =
          when (viewMode) {
            ToolViewMode.COMPACT_LIST -> AppSpacing.sm
            ToolViewMode.SMALL_GRID -> AppSpacing.sm
            else -> AppSpacing.itemGap
          }

        val gridOuterHorizontal = if (isCarouselMode) AppSpacing.none else horizontalPadding
        val fullSpanHorizontal = if (isCarouselMode) horizontalPadding else AppSpacing.none

        LazyVerticalGrid(
          columns = GridCells.Fixed(columns),
          state = gridState,
          flingBehavior = listFlingBehavior,
          contentPadding =
            PaddingValues(
              start = gridOuterHorizontal,
              end = gridOuterHorizontal,
              top = innerPadding.calculateTopPadding() + AppSpacing.sm,
              bottom = innerPadding.calculateBottomPadding() + AppSpacing.dockHeight + AppSpacing.xxl,
            ),
          horizontalArrangement = Arrangement.spacedBy(itemSpacing),
          verticalArrangement = Arrangement.spacedBy(itemSpacing),
          modifier = Modifier.fillMaxSize().testTag("all_tools_grid"),
        ) {
          // Index 0: Hero Subtitle + Rolling Tool Count + Search + Chips + View Switcher
          item(key = "home_controls_header", span = { GridItemSpan(maxLineSpan) }) {
            Column(
              modifier = Modifier.fillMaxWidth().padding(horizontal = fullSpanHorizontal),
              verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
            ) {
              Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = stringResource(R.string.all_tools_heading),
                  style = MaterialTheme.typography.headlineMedium,
                  color = MaterialTheme.colorScheme.onBackground,
                )
                Surface(
                  shape = AppShapes.pill,
                  color = MaterialTheme.colorScheme.surfaceContainerHigh,
                  border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
                ) {
                  RollingNumber(
                    value = if (uiState.isSearching) uiState.searchResults.size else uiState.totalToolCount,
                    suffix = if (uiState.isSearching) " matches" else " tools",
                    style = MaterialTheme.typography.labelMedium,
                    color = MaterialTheme.colorScheme.onSurface,
                    modifier = Modifier.padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
                  )
                }
              }

              Text(
                text = stringResource(R.string.all_tools_subtitle),
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )

              // Frosted Glass Search Input
              OutlinedTextField(
                value = uiState.searchQuery,
                onValueChange = onSearchQueryChange,
                modifier = Modifier.fillMaxWidth().testTag("home_search_input"),
                singleLine = true,
                shape = AppShapes.input,
                placeholder = {
                  Text(
                    text = stringResource(R.string.search_tools_placeholder, uiState.totalToolCount),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                  )
                },
                leadingIcon = {
                  Icon(
                    imageVector = Icons.Rounded.Search,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                  )
                },
                trailingIcon = {
                  if (uiState.searchQuery.isNotEmpty()) {
                    IconButton(
                      onClick = { onSearchQueryChange("") },
                      modifier = Modifier.size(AppSpacing.minTouchTarget).testTag("home_search_clear"),
                    ) {
                      Icon(
                        imageVector = Icons.Rounded.Close,
                        contentDescription = stringResource(R.string.clear_search),
                        tint = MaterialTheme.colorScheme.onSurface,
                      )
                    }
                  }
                },
                colors =
                  OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    unfocusedContainerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                    focusedBorderColor = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.45f),
                    unfocusedBorderColor = MaterialTheme.colorScheme.outlineVariant,
                  ),
              )

              // Category Chips Row (monochrome styling)
              AnimatedVisibility(visible = !uiState.isSearching) {
                val chipSnap = rememberSnapFlingBehavior(lazyListState = chipRowState)
                LazyRow(
                  state = chipRowState,
                  flingBehavior = chipSnap,
                  horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                  modifier = Modifier.fillMaxWidth().testTag("category_chips_row"),
                ) {
                  items(ToolCategory.entries, key = { it.id }) { category ->
                    val selected = category == uiState.activeCategory
                    AppChip(
                      label = stringResource(ToolStrings.categoryTitleRes(category)),
                      selected = selected,
                      onClick = {
                        onSelectCategory(category)
                        val targetIndex = sectionHeaderIndices[category]
                        if (targetIndex != null) {
                          coroutineScope.launch {
                            gridState.animateScrollToItem(targetIndex)
                          }
                        }
                      },
                      modifier = Modifier.testTag("category_chip_${category.id}"),
                    )
                  }
                }
              }

              ViewModeSwitcherBar(
                currentMode = viewMode,
                onSelectMode = onSetViewMode,
                resultCount = if (uiState.isSearching) uiState.searchResults.size else null,
              )
            }
          }

          // Search Results OR Categorized Tools
          if (uiState.isSearching) {
            if (uiState.searchResults.isEmpty()) {
              item(key = "empty_search", span = { GridItemSpan(maxLineSpan) }) {
                Box(modifier = Modifier.padding(horizontal = fullSpanHorizontal, vertical = AppSpacing.lg)) {
                  EmptyState(
                    headline = stringResource(R.string.no_tools_found),
                    body = stringResource(R.string.no_tools_found_hint),
                    icon = Icons.Rounded.SearchOff,
                    actionLabel = stringResource(R.string.reset_search),
                    onAction = { onSearchQueryChange("") },
                    actionTestTag = "reset_search_button",
                  )
                }
              }
            } else {
              itemsIndexed(
                items = uiState.searchResults,
                key = { _, it -> "search_${it.id}" },
              ) { idx, tool ->
                ToolCard(
                  tool = tool,
                  displayCategory = tool.primaryCategory,
                  viewMode = viewMode,
                  isFavorite = tool.id in uiState.preferences.favorites,
                  onClick = { onOpenTool(tool) },
                  onToggleFavorite = { onToggleFavorite(tool.id) },
                  modifier =
                    Modifier
                      .animateItem()
                      .staggeredEntrance(idx),
                )
              }
            }
          } else {
            uiState.sections.forEach { section ->
              item(
                key = "section_header_${section.category.id}",
                span = { GridItemSpan(maxLineSpan) },
              ) {
                SectionHeader(
                  title = stringResource(ToolStrings.categoryTitleRes(section.category)),
                  count = section.tools.size,
                  actionLabel = if (isCarouselMode) "See all" else null,
                  onAction = if (isCarouselMode) ({ seeAllCategory = section.category }) else null,
                  actionTestTag = "see_all_${section.category.id}",
                  modifier =
                    Modifier
                      .padding(horizontal = fullSpanHorizontal)
                      .padding(top = AppSpacing.sectionGap, bottom = AppSpacing.xs)
                      .testTag("section_header_${section.category.id}"),
                )
              }

              if (isCarouselMode) {
                item(
                  key = "section_carousel_${section.category.id}",
                  span = { GridItemSpan(maxLineSpan) },
                ) {
                  val rowState = rememberLazyListState()
                  val isLongCarousel =
                    section.category == ToolCategory.CONVERT_TO_PDF ||
                      section.category == ToolCategory.CONVERT_FROM_PDF ||
                      section.category == ToolCategory.ORGANIZE
                  val carouselFling =
                    if (isLongCarousel) rememberTunedFlingBehavior(lowFriction = true)
                    else rememberSnapFlingBehavior(lazyListState = rowState)

                  LazyRow(
                    state = rowState,
                    flingBehavior = carouselFling,
                    contentPadding = PaddingValues(horizontal = horizontalPadding),
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
                    modifier = Modifier.fillMaxWidth().testTag("carousel_${section.category.id}"),
                  ) {
                    itemsIndexed(
                      items = section.tools,
                      key = { _, t -> "${section.category.id}_${t.id}" },
                    ) { idx, tool ->
                      CarouselToolTile(
                        tool = tool,
                        displayCategory = section.category,
                        isFavorite = tool.id in uiState.preferences.favorites,
                        onClick = { onOpenTool(tool) },
                        onToggleFavorite = { onToggleFavorite(tool.id) },
                        modifier = Modifier.animateItem().staggeredEntrance(idx),
                      )
                    }
                  }
                }
              } else {
                itemsIndexed(
                  items = section.tools,
                  key = { _, t -> "${section.category.id}_${t.id}" },
                ) { idx, tool ->
                  ToolCard(
                    tool = tool,
                    displayCategory = section.category,
                    viewMode = viewMode,
                    isFavorite = tool.id in uiState.preferences.favorites,
                    onClick = { onOpenTool(tool) },
                    onToggleFavorite = { onToggleFavorite(tool.id) },
                    modifier =
                      Modifier
                        .animateItem()
                        .staggeredEntrance(idx),
                  )
                }
              }

              // "Continue reading" horizontal row under Extras section
              if (section.category == ToolCategory.EXTRAS && hasContinueReading) {
                item(
                  key = "extras_continue_reading",
                  span = { GridItemSpan(maxLineSpan) },
                ) {
                  val readableStates = remember(uiState.readingStates) {
                    uiState.readingStates.filter { File(it.localPath).exists() }.take(8)
                  }
                  Column(
                    modifier = Modifier
                      .fillMaxWidth()
                      .padding(top = AppSpacing.sm)
                      .testTag("extras_continue_reading_section"),
                    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                  ) {
                    Text(
                      text = stringResource(R.string.continue_reading),
                      style = MaterialTheme.typography.titleSmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                      modifier = Modifier.padding(horizontal = fullSpanHorizontal),
                    )
                    LazyRow(
                      contentPadding = PaddingValues(horizontal = horizontalPadding),
                      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                    ) {
                      items(readableStates, key = { it.fileKey }) { state ->
                        GlassCard(
                          elevation = GlassElevation.FLAT,
                          onClick = {
                            val file = File(state.localPath)
                            if (file.exists()) {
                              openInViewer?.invoke(
                                PdfViewerOpenRequest(
                                  file = file,
                                  displayName = state.displayName,
                                  initialPage = state.lastPage,
                                  sourceUri = state.uriString,
                                )
                              )
                            }
                          },
                          modifier = Modifier.width(AppSpacing.continueCardWidth),
                        ) {
                          Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
                          ) {
                            SquircleToolGlyph(
                              icon = Icons.AutoMirrored.Rounded.MenuBook,
                              accent = categoryAccentFor(ToolCategory.EXTRAS, isDark),
                              boxSize = AppSpacing.glyphSm,
                              iconSize = AppSpacing.iconMd,
                            )
                            Column(modifier = Modifier.weight(1f)) {
                              Text(
                                text = state.displayName,
                                style = MaterialTheme.typography.titleSmall,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                              )
                              Text(
                                text = "Page ${state.lastPage + 1} of ${state.pageCount.coerceAtLeast(1)}",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                              )
                            }
                          }
                        }
                      }
                    }
                  }
                }
              }
            }
          }

          // Footer
          item(key = "home_footer", span = { GridItemSpan(maxLineSpan) }) {
            Box(modifier = Modifier.padding(horizontal = fullSpanHorizontal)) {
              HomeFooterSection(
                selectedLanguage = uiState.preferences.language,
                onSelectLanguage = onSelectLanguage,
              )
            }
          }
        }
      }
    }

    // See-all Category Grid overlay with smooth transition
    AnimatedContent(
      targetState = seeAllCategory,
      transitionSpec = {
        fadeIn(MotionSpec.enterSpec(reduceMotion)) togetherWith
          fadeOut(MotionSpec.exitSpec(reduceMotion))
      },
      label = "seeAllCategoryOverlay",
    ) { activeCat ->
      if (activeCat != null) {
        val sectionTools =
          uiState.sections.firstOrNull { it.category == activeCat }?.tools.orEmpty()
        CategoryGridOverlay(
          category = activeCat,
          tools = sectionTools,
          favorites = uiState.preferences.favorites,
          onNavigateBack = { seeAllCategory = null },
          onOpenTool = { tool ->
            seeAllCategory = null
            onOpenTool(tool)
          },
          onToggleFavorite = onToggleFavorite,
        )
      }
    }
  }
}

@Composable
private fun ViewModeSwitcherBar(
  currentMode: ToolViewMode,
  onSelectMode: (ToolViewMode) -> Unit,
  resultCount: Int?,
) {
  val modes: List<Triple<ToolViewMode, ImageVector, Int>> = remember {
    listOf(
      Triple(ToolViewMode.LARGE_GRID, Icons.Rounded.GridView, R.string.view_large_grid),
      Triple(ToolViewMode.SMALL_GRID, Icons.Rounded.Apps, R.string.view_small_grid),
      Triple(ToolViewMode.LIST, Icons.AutoMirrored.Rounded.ViewList, R.string.view_list),
      Triple(ToolViewMode.COMPACT_LIST, Icons.Rounded.ViewHeadline, R.string.view_compact_list),
      Triple(ToolViewMode.DETAILED_LIST, Icons.AutoMirrored.Rounded.ListAlt, R.string.view_detailed_list),
    )
  }

  Row(
    modifier = Modifier.fillMaxWidth(),
    verticalAlignment = Alignment.CenterVertically,
    horizontalArrangement = Arrangement.SpaceBetween,
  ) {
    if (resultCount != null) {
      RollingNumber(
        value = resultCount,
        suffix = " results",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    } else {
      Text(
        text = stringResource(R.string.view_mode_label),
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )
    }

    Surface(
      shape = AppShapes.input,
      color = MaterialTheme.colorScheme.surfaceContainer,
      border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    ) {
      Row(
        modifier = Modifier.padding(AppSpacing.xs),
        verticalAlignment = Alignment.CenterVertically,
      ) {
        modes.forEach { (mode, icon, labelRes) ->
          val selected = mode == currentMode
          IconButton(
            onClick = { onSelectMode(mode) },
            modifier =
              Modifier
                .size(AppSpacing.minTouchTarget)
                .clip(AppShapes.chip)
                .background(
                  if (selected) MaterialTheme.colorScheme.onSurface.copy(alpha = 0.14f)
                  else MaterialTheme.colorScheme.surfaceContainer
                )
                .testTag("view_mode_${mode.name.lowercase()}"),
          ) {
            Icon(
              imageVector = icon,
              contentDescription = stringResource(labelRes),
              tint =
                if (selected) MaterialTheme.colorScheme.onSurface
                else MaterialTheme.colorScheme.onSurfaceVariant,
              modifier = Modifier.size(AppSpacing.iconMd),
            )
          }
        }
      }
    }
  }
}
