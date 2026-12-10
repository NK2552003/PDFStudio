package com.pdftools.feature.home

import android.content.Context
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.local.HistoryEntity
import com.pdftools.core.data.local.RecentFileEntity
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.model.ToolViewMode
import com.pdftools.core.data.preferences.UserPreferences
import com.pdftools.core.data.preferences.UserPreferencesRepository
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.data.repository.HistoryRepository
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.worker.PdfWorkCoordinator
import com.pdftools.core.ui.strings.ToolStrings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import javax.inject.Inject

@Immutable
data class ToolSection(
  val category: ToolCategory,
  val tools: List<ToolDefinition>,
)

@Immutable
data class HomeUiState(
  val preferences: UserPreferences = UserPreferences(),
  val searchQuery: String = "",
  val activeCategory: ToolCategory = ToolCategory.FREQUENTLY_USED,
  val sections: List<ToolSection> = emptyList(),
  val searchResults: List<ToolDefinition> = emptyList(),
  val totalToolCount: Int = 0,
  val historyItems: List<HistoryEntity> = emptyList(),
  val recentFiles: List<RecentFileEntity> = emptyList(),
  val tempCacheBytes: Long = 0L,
  val outputsBytes: Long = 0L,
) {
  val isSearching: Boolean
    get() = searchQuery.isNotBlank()
}

@HiltViewModel
class HomeViewModel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  private val toolRegistry: ToolRegistry,
  private val preferencesRepository: UserPreferencesRepository,
  private val historyRepository: HistoryRepository,
  val workspaceManager: PdfWorkspaceManager,
  val pdfRepository: PdfRepository,
  val workCoordinator: PdfWorkCoordinator,
) : ViewModel() {

  private val searchQueryFlow = MutableStateFlow("")
  private val activeCategoryFlow = MutableStateFlow(ToolCategory.FREQUENTLY_USED)
  private val storageSnapshotFlow = MutableStateFlow(workspaceManager.calculateStorageBytes())

  private val allTools: List<ToolDefinition> = toolRegistry.getAllTools()

  val uiState: StateFlow<HomeUiState> =
    combine(
      preferencesRepository.preferencesFlow,
      searchQueryFlow,
      activeCategoryFlow,
      historyRepository.historyFlow,
      historyRepository.recentFilesFlow,
      storageSnapshotFlow,
    ) { values ->
      val prefs = values[0] as UserPreferences
      val query = values[1] as String
      val activeCategory = values[2] as ToolCategory
      @Suppress("UNCHECKED_CAST")
      val history = values[3] as List<HistoryEntity>
      @Suppress("UNCHECKED_CAST")
      val recents = values[4] as List<RecentFileEntity>
      @Suppress("UNCHECKED_CAST")
      val storage = values[5] as Pair<Long, Long>

      val sections = buildSections(prefs)
      val filtered =
        if (query.isBlank()) {
          emptyList()
        } else {
          filterTools(query.trim())
        }

      HomeUiState(
        preferences = prefs,
        searchQuery = query,
        activeCategory = activeCategory,
        sections = sections,
        searchResults = filtered,
        totalToolCount = allTools.size,
        historyItems = history,
        recentFiles = recents,
        tempCacheBytes = storage.first,
        outputsBytes = storage.second,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = HomeUiState(
        sections = buildSections(UserPreferences()),
        totalToolCount = allTools.size,
      ),
    )

  private fun buildSections(prefs: UserPreferences): List<ToolSection> {
    return ToolCategory.entries.map { category ->
      val items =
        if (category == ToolCategory.FREQUENTLY_USED) {
          toolRegistry.buildFrequentlyUsedTools(
            favorites = prefs.favorites,
            usageCounts = prefs.usageCounts,
          )
        } else {
          toolRegistry.getToolsForCategory(category)
        }
      ToolSection(category = category, tools = items)
    }
  }

  private fun filterTools(query: String): List<ToolDefinition> {
    val needle = query.lowercase()
    return allTools.filter { tool ->
      val title = appContext.getString(ToolStrings.toolTitleRes(tool.id)).lowercase()
      val desc = appContext.getString(ToolStrings.toolDescriptionRes(tool.id)).lowercase()
      val categoryName =
        appContext.getString(ToolStrings.categoryTitleRes(tool.primaryCategory)).lowercase()
      title.contains(needle) ||
        desc.contains(needle) ||
        categoryName.contains(needle) ||
        tool.id.contains(needle) ||
        tool.searchAliases.any { it.lowercase().contains(needle) }
    }
  }

  fun onSearchQueryChange(query: String) {
    searchQueryFlow.value = query
  }

  fun onActiveCategoryChanged(category: ToolCategory) {
    activeCategoryFlow.value = category
  }

  fun onSetViewMode(mode: ToolViewMode) {
    viewModelScope.launch { preferencesRepository.setViewMode(mode) }
  }

  fun onToggleFavorite(toolId: String) {
    viewModelScope.launch { preferencesRepository.toggleFavorite(toolId) }
  }

  fun onCycleThemeMode() {
    val current = uiState.value.preferences.themeMode
    viewModelScope.launch { preferencesRepository.cycleThemeMode(current) }
  }

  fun onSetThemeMode(mode: ThemeMode) {
    viewModelScope.launch { preferencesRepository.setThemeMode(mode) }
  }

  fun onSetLanguage(language: AppLanguage) {
    viewModelScope.launch { preferencesRepository.setLanguage(language) }
  }

  fun onSetReduceMotion(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setReduceMotion(enabled) }
  }

  fun onSetUseSystemFont(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setUseSystemFont(enabled) }
  }

  fun onCompleteOnboarding() {
    viewModelScope.launch { preferencesRepository.setOnboardingCompleted(true) }
  }

  fun onToolOpened(toolId: String) {
    viewModelScope.launch { preferencesRepository.recordToolUsage(toolId) }
  }

  fun onSaveServerBaseUrl(url: String) {
    viewModelScope.launch { preferencesRepository.setServerBaseUrl(url) }
  }

  fun onSetAutoDeleteTempFiles(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setAutoDeleteTempFiles(enabled) }
  }

  fun onSetAnalyticsOptIn(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setAnalyticsOptIn(enabled) }
  }

  fun refreshStorageStats() {
    storageSnapshotFlow.value = workspaceManager.calculateStorageBytes()
  }

  fun onClearTempCache(onCleared: (Long) -> Unit = {}) {
    viewModelScope.launch {
      val freed = workspaceManager.clearTempFiles()
      storageSnapshotFlow.value = workspaceManager.calculateStorageBytes()
      onCleared(freed)
    }
  }

  fun onDeleteHistoryItem(id: Long) {
    viewModelScope.launch { historyRepository.deleteHistoryItem(id) }
  }

  fun onRestoreHistoryItem(item: HistoryEntity) {
    viewModelScope.launch {
      historyRepository.recordOutput(item)
    }
  }

  fun onClearHistory() {
    viewModelScope.launch { historyRepository.clearHistory() }
  }

  fun onClearRecentFiles() {
    viewModelScope.launch { historyRepository.clearRecentFiles() }
  }

  fun getToolById(toolId: String): ToolDefinition? = toolRegistry.getToolById(toolId)
}
