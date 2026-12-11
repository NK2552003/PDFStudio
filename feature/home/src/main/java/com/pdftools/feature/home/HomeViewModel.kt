package com.pdftools.feature.home

import android.content.Context
import android.os.Build
import androidx.compose.runtime.Immutable
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.pdftools.core.data.local.HistoryEntity
import com.pdftools.core.data.local.LibraryFileEntity
import com.pdftools.core.data.local.PdfSearchIndexDao
import com.pdftools.core.data.local.PinnedFileEntity
import com.pdftools.core.data.local.RecentFileEntity
import com.pdftools.core.data.local.ViewerReadingStateDao
import com.pdftools.core.data.local.ViewerReadingStateEntity
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.data.model.ThemeMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.model.ToolViewMode
import com.pdftools.core.convert.ServerConversionClient
import com.pdftools.core.data.preferences.UserPreferences
import com.pdftools.core.data.preferences.UserPreferencesRepository
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.data.repository.HistoryRepository
import com.pdftools.core.data.repository.LibraryRepository
import com.pdftools.core.data.security.ServerCredentialsStore
import com.pdftools.core.invoice.data.InvoiceRepository
import com.pdftools.core.pdf.GlobalCrashHandler
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.pdftools.core.pdf.worker.PdfWorkCoordinator
import com.pdftools.core.ui.strings.ToolStrings
import dagger.hilt.android.lifecycle.HiltViewModel
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject

@Immutable
data class ToolSection(
  val category: ToolCategory,
  val tools: List<ToolDefinition>,
)

@Immutable
data class CleanupPreview(
  val tempCacheBytes: Long,
  val oldResultCount: Int,
  val oldResultBytes: Long,
  val indexedFileCount: Int,
) {
  val totalBytes: Long get() = tempCacheBytes + oldResultBytes
}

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
  val libraryFiles: List<LibraryFileEntity> = emptyList(),
  val pinnedFiles: List<PinnedFileEntity> = emptyList(),
  val readingStates: List<ViewerReadingStateEntity> = emptyList(),
  val indexedFileCount: Int = 0,
  val tempCacheBytes: Long = 0L,
  val outputsBytes: Long = 0L,
  val hasServerApiToken: Boolean = false,
) {
  val isSearching: Boolean
    get() = searchQuery.isNotBlank()
}

@HiltViewModel
class HomeViewModel @Inject constructor(
  @ApplicationContext private val appContext: Context,
  private val toolRegistry: ToolRegistry,
  private val preferencesRepository: UserPreferencesRepository,
  private val serverCredentialsStore: ServerCredentialsStore,
  private val serverConversionClient: ServerConversionClient,
  private val historyRepository: HistoryRepository,
  private val libraryRepository: LibraryRepository,
  private val viewerReadingStateDao: ViewerReadingStateDao,
  private val pdfSearchIndexDao: PdfSearchIndexDao,
  private val invoiceRepository: InvoiceRepository,
  val workspaceManager: PdfWorkspaceManager,
  val pdfRepository: PdfRepository,
  val workCoordinator: PdfWorkCoordinator,
) : ViewModel() {

  private val searchQueryFlow = MutableStateFlow("")
  private val activeCategoryFlow = MutableStateFlow(ToolCategory.FREQUENTLY_USED)
  private val storageSnapshotFlow = MutableStateFlow(workspaceManager.calculateStorageBytes())
  private val hasServerTokenFlow = MutableStateFlow(serverCredentialsStore.hasApiToken())

  private val allTools: List<ToolDefinition> = toolRegistry.getAllTools()

  private val libraryBundleFlow = combine(
    libraryRepository.libraryFilesFlow,
    libraryRepository.pinnedFilesFlow,
    viewerReadingStateDao.observeRecentReadingStates(),
    pdfSearchIndexDao.observeIndexedFiles(),
  ) { library, pinned, readingStates, indexed ->
    LibraryBundle(library, pinned, readingStates, indexed.size)
  }

  private data class LibraryBundle(
    val library: List<LibraryFileEntity>,
    val pinned: List<PinnedFileEntity>,
    val readingStates: List<ViewerReadingStateEntity>,
    val indexedCount: Int,
  )

  val uiState: StateFlow<HomeUiState> =
    combine(
      preferencesRepository.preferencesFlow,
      searchQueryFlow,
      activeCategoryFlow,
      historyRepository.historyFlow,
      historyRepository.recentFilesFlow,
      storageSnapshotFlow,
      libraryBundleFlow,
      hasServerTokenFlow,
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
      val bundle = values[6] as LibraryBundle
      val hasToken = values[7] as Boolean

      val sections = buildSections(prefs)
      val filtered =
        if (query.isBlank()) {
          emptyList()
        } else {
          filterTools(query.trim(), prefs.disabledToolIds)
        }

      HomeUiState(
        preferences = prefs,
        searchQuery = query,
        activeCategory = activeCategory,
        sections = sections,
        searchResults = filtered,
        totalToolCount = allTools.count { it.id !in prefs.disabledToolIds },
        historyItems = history,
        recentFiles = recents,
        libraryFiles = bundle.library,
        pinnedFiles = bundle.pinned,
        readingStates = bundle.readingStates,
        indexedFileCount = bundle.indexedCount,
        tempCacheBytes = storage.first,
        outputsBytes = storage.second,
        hasServerApiToken = hasToken,
      )
    }.stateIn(
      scope = viewModelScope,
      started = SharingStarted.WhileSubscribed(5_000),
      initialValue = HomeUiState(
        sections = buildSections(UserPreferences()),
        totalToolCount = allTools.size,
        hasServerApiToken = serverCredentialsStore.hasApiToken(),
      ),
    )

  private fun buildSections(prefs: UserPreferences): List<ToolSection> {
    val hidden = prefs.disabledToolIds
    return ToolCategory.entries.map { category ->
      val items =
        if (category == ToolCategory.FREQUENTLY_USED) {
          toolRegistry.buildFrequentlyUsedTools(
            favorites = prefs.favorites,
            usageCounts = prefs.usageCounts,
          )
        } else {
          toolRegistry.getToolsForCategory(category)
        }.filter { it.id !in hidden }
      ToolSection(category = category, tools = items)
    }
  }

  private fun filterTools(query: String, hiddenIds: Set<String>): List<ToolDefinition> {
    val needle = query.lowercase()
    return allTools.filter { tool ->
      if (tool.id in hiddenIds) return@filter false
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

  fun onSetShowDockBar(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setShowDockBar(enabled) }
  }

  fun onCompleteOnboarding() {
    viewModelScope.launch { preferencesRepository.setOnboardingCompleted(true) }
  }

  fun onToolOpened(toolId: String) {
    viewModelScope.launch { preferencesRepository.recordToolUsage(toolId) }
  }

  fun onSaveServerConfig(
    url: String,
    tokenDraft: String,
    certPinSha256: String,
    onResult: (Boolean, String) -> Unit = { _, _ -> },
  ) {
    val cleanedUrl = url.trim().trimEnd('/')
    if (cleanedUrl.isNotEmpty()) {
      val validation = ServerConversionClient.validateServerUrl(cleanedUrl)
      if (validation.isFailure) {
        onResult(false, validation.exceptionOrNull()?.message ?: "Invalid server URL.")
        return
      }
    }
    viewModelScope.launch {
      preferencesRepository.setServerBaseUrl(cleanedUrl)
      preferencesRepository.setServerCertPinSha256(certPinSha256)
      if (tokenDraft.isNotBlank()) {
        withContext(Dispatchers.IO) { serverCredentialsStore.saveApiToken(tokenDraft) }
        hasServerTokenFlow.value = serverCredentialsStore.hasApiToken()
      }
      val warning = cleanedUrl.takeIf { it.isNotEmpty() }
        ?.let { ServerConversionClient.validateServerUrl(it).getOrNull()?.warning }
      onResult(
        true,
        warning ?: if (cleanedUrl.isEmpty()) "Conversion server cleared (100% on-device mode)." else "Server settings saved securely.",
      )
    }
  }

  fun onSaveServerBaseUrl(url: String) {
    onSaveServerConfig(url, tokenDraft = "", certPinSha256 = uiState.value.preferences.serverCertPinSha256)
  }

  fun onClearServerApiToken() {
    viewModelScope.launch(Dispatchers.IO) {
      serverCredentialsStore.clearApiToken()
      hasServerTokenFlow.value = false
    }
  }

  fun onSetServerAskBeforeSending(enabled: Boolean) {
    viewModelScope.launch {
      preferencesRepository.setServerAskBeforeSending(enabled)
      if (enabled) {
        preferencesRepository.clearConsentedServerHosts()
      }
    }
  }

  fun onSetServerWaitForWifiOver20Mb(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setServerWaitForWifiOver20Mb(enabled) }
  }

  fun onRestoreHiddenTools() {
    viewModelScope.launch {
      uiState.value.preferences.disabledToolIds.forEach { toolId ->
        preferencesRepository.setToolDisabled(toolId, disabled = false)
      }
    }
  }

  fun onSetAutoDeleteTempFiles(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setAutoDeleteTempFiles(enabled) }
  }

  fun onSetAnalyticsOptIn(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setAnalyticsOptIn(enabled) }
  }

  fun onSetCrashReportsOptIn(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setCrashReportsOptIn(enabled) }
  }

  fun onSetAppLockEnabled(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setAppLockEnabled(enabled) }
  }

  fun onSetInvoiceAppLockEnabled(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setInvoiceAppLockEnabled(enabled) }
  }

  fun onSetAppLockTimeoutSeconds(seconds: Int) {
    viewModelScope.launch { preferencesRepository.setAppLockTimeoutSeconds(seconds) }
  }

  fun onSetDefaultOutputFolder(uriString: String, label: String) {
    viewModelScope.launch { preferencesRepository.setDefaultOutputFolder(uriString, label) }
  }

  fun onSetDefaultPageSize(size: String) {
    viewModelScope.launch { preferencesRepository.setDefaultPageSize(size) }
  }

  fun onSetDefaultImageQuality(quality: Int) {
    viewModelScope.launch { preferencesRepository.setDefaultImageQuality(quality) }
  }

  fun onSetKeepOriginalDates(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setKeepOriginalDates(enabled) }
  }

  fun onSetMaxParallelJobs(maxJobs: Int) {
    viewModelScope.launch { preferencesRepository.setMaxParallelJobs(maxJobs) }
  }

  fun onSetBatterySaverMode(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setBatterySaverMode(enabled) }
  }

  fun onSetDefaultOcrLanguage(lang: String) {
    viewModelScope.launch { preferencesRepository.setDefaultOcrLanguage(lang) }
  }

  fun onSetDefaultOcrEngine(engine: String) {
    viewModelScope.launch { preferencesRepository.setDefaultOcrEngine(engine) }
  }

  fun onSetNotificationsEnabled(enabled: Boolean) {
    viewModelScope.launch { preferencesRepository.setNotificationsEnabled(enabled) }
  }

  fun refreshStorageStats() {
    viewModelScope.launch(Dispatchers.IO) {
      storageSnapshotFlow.value = workspaceManager.calculateStorageBytes()
    }
  }

  fun onClearTempCache(onCleared: (Long) -> Unit = {}) {
    viewModelScope.launch {
      val freed = workspaceManager.clearTempFiles()
      storageSnapshotFlow.value = workspaceManager.calculateStorageBytes()
      onCleared(freed)
    }
  }

  fun onDeleteHistoryItem(id: Long, deleteFile: Boolean = false) {
    viewModelScope.launch(Dispatchers.IO) {
      if (deleteFile) {
        uiState.value.historyItems.firstOrNull { it.id == id }?.let {
          runCatching { File(it.outputFilePath).delete() }
        }
      }
      historyRepository.deleteHistoryItem(id)
      storageSnapshotFlow.value = workspaceManager.calculateStorageBytes()
    }
  }

  fun onRenameHistoryItem(item: HistoryEntity, newNameRaw: String, onDone: (Boolean) -> Unit = {}) {
    viewModelScope.launch(Dispatchers.IO) {
      val cleanName = newNameRaw.trim().ifBlank { item.outputFileName }
      val currentFile = File(item.outputFilePath)
      val ok = if (currentFile.exists()) {
        val target = File(currentFile.parentFile, cleanName)
        if (currentFile.renameTo(target)) {
          historyRepository.renameOutput(item.id, target.name, target.absolutePath)
          true
        } else {
          false
        }
      } else {
        historyRepository.renameOutput(item.id, cleanName, item.outputFilePath)
        true
      }
      withContext(Dispatchers.Main) { onDone(ok) }
    }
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
    viewModelScope.launch {
      historyRepository.clearRecentFiles()
      viewerReadingStateDao.clearAll()
    }
  }

  fun onDeleteLibraryItem(item: LibraryFileEntity, deleteFile: Boolean = true) {
    viewModelScope.launch(Dispatchers.IO) {
      if (deleteFile) {
        runCatching { File(item.filePath).delete() }
      }
      libraryRepository.deleteLibraryFile(item.id)
      storageSnapshotFlow.value = workspaceManager.calculateStorageBytes()
    }
  }

  fun onRenameLibraryItem(item: LibraryFileEntity, newNameRaw: String, onDone: (Boolean) -> Unit = {}) {
    viewModelScope.launch(Dispatchers.IO) {
      val cleanName = newNameRaw.trim().ifBlank { item.displayName }
      val currentFile = File(item.filePath)
      val ok = if (currentFile.exists()) {
        val target = File(currentFile.parentFile, cleanName)
        if (currentFile.renameTo(target)) {
          libraryRepository.renameLibraryFile(item.id, target.name, target.absolutePath)
          true
        } else {
          false
        }
      } else {
        libraryRepository.renameLibraryFile(item.id, cleanName, item.filePath)
        true
      }
      withContext(Dispatchers.Main) { onDone(ok) }
    }
  }

  fun onTogglePinFile(entry: PinnedFileEntity) {
    viewModelScope.launch {
      libraryRepository.togglePin(entry)
    }
  }

  fun onClearSearchIndex(onDone: () -> Unit = {}) {
    viewModelScope.launch(Dispatchers.IO) {
      pdfSearchIndexDao.clearAllPages()
      pdfSearchIndexDao.clearAllFiles()
      withContext(Dispatchers.Main) { onDone() }
    }
  }

  suspend fun computeCleanupPreview(olderThanDays: Int): CleanupPreview = withContext(Dispatchers.IO) {
    val cutoff = System.currentTimeMillis() - olderThanDays * 24L * 60L * 60L * 1000L
    val oldHistory = historyRepository.getHistoryOlderThan(cutoff)
    val oldBytes = oldHistory.sumOf {
      val f = File(it.outputFilePath)
      if (f.exists()) f.length() else it.fileSizeBytes
    }
    val (tempBytes, _) = workspaceManager.calculateStorageBytes()
    CleanupPreview(
      tempCacheBytes = tempBytes,
      oldResultCount = oldHistory.size,
      oldResultBytes = oldBytes,
      indexedFileCount = uiState.value.indexedFileCount,
    )
  }

  fun performCleanup(
    deleteTemp: Boolean,
    deleteOldResults: Boolean,
    olderThanDays: Int,
    clearSearchIndex: Boolean,
    onDone: (Long) -> Unit,
  ) {
    viewModelScope.launch(Dispatchers.IO) {
      var freed = 0L
      if (deleteTemp) {
        freed += workspaceManager.clearTempFiles()
      }
      if (deleteOldResults) {
        val cutoff = System.currentTimeMillis() - olderThanDays * 24L * 60L * 60L * 1000L
        val oldItems = historyRepository.getHistoryOlderThan(cutoff)
        oldItems.forEach { item ->
          val file = File(item.outputFilePath)
          if (file.exists()) {
            freed += file.length()
            file.delete()
          }
        }
        historyRepository.deleteHistoryOlderThan(cutoff)
      }
      if (clearSearchIndex) {
        pdfSearchIndexDao.clearAllPages()
        pdfSearchIndexDao.clearAllFiles()
      }
      storageSnapshotFlow.value = workspaceManager.calculateStorageBytes()
      withContext(Dispatchers.Main) { onDone(freed) }
    }
  }

  fun testServerConnection(
    baseUrl: String,
    tokenDraft: String = "",
    certPinDraft: String = "",
    onResult: (Boolean, String) -> Unit,
  ) {
    viewModelScope.launch(Dispatchers.IO) {
      val tokenToUse = tokenDraft.trim().ifBlank { serverCredentialsStore.readApiToken() }
      val pinToUse = certPinDraft.trim().ifBlank { uiState.value.preferences.serverCertPinSha256 }
      val outcome = serverConversionClient.testConnection(
        serverBaseUrl = baseUrl,
        apiToken = tokenToUse,
        certPinSha256 = pinToUse,
      )
      val (ok, message) = outcome.fold(
        onSuccess = { caps ->
          val urlWarning = ServerConversionClient.validateServerUrl(baseUrl).getOrNull()?.warning
          val suffix = if (urlWarning != null) "\n⚠ $urlWarning" else ""
          true to "${caps.formatHumanSummary()}$suffix"
        },
        onFailure = { err ->
          false to (err.message ?: "Connection failed.")
        },
      )
      withContext(Dispatchers.Main) { onResult(ok, message) }
    }
  }

  suspend fun exportFullBackupJson(): String = withContext(Dispatchers.IO) {
    val invoiceBackup = runCatching { invoiceRepository.exportBackupJson() }.getOrNull()
    preferencesRepository.exportSettingsBackupJson(invoicesBackupJson = invoiceBackup)
  }

  suspend fun importFullBackupJson(rawJson: String): Result<String> = withContext(Dispatchers.IO) {
    runCatching {
      val bundle = preferencesRepository.importSettingsBackupJson(rawJson)
      val invoiceSummary = bundle.invoicesBackupJson?.let { invJson ->
        runCatching { invoiceRepository.importBackupJson(invJson, replaceExisting = false) }.getOrNull()
      }
      if (invoiceSummary != null) {
        "Restored settings, favorites, and invoice data (${invoiceSummary.invoicesImported} invoices, ${invoiceSummary.clientsImported} clients)."
      } else {
        "Restored settings and favorites."
      }
    }
  }

  fun buildSanitizedDiagnostics(): String {
    val prefs = uiState.value.preferences
    val latestCrash = GlobalCrashHandler.readLatestCrashSummary(appContext)
    return buildString {
      appendLine("PDF Tools Diagnostics (no document names or personal data)")
      appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})")
      appendLine("Device ABI: ${Build.SUPPORTED_ABIS.joinToString()}")
      appendLine("Theme: ${prefs.themeMode} | Language: ${prefs.language.tag}")
      appendLine("OCR Engine: ${prefs.defaultOcrEngine} | Lang: ${prefs.defaultOcrLanguage}")
      appendLine("Server configured: ${prefs.serverBaseUrl.isNotBlank()}")
      appendLine("Registered tools: ${uiState.value.totalToolCount}")
      appendLine("History items: ${uiState.value.historyItems.size} | Library items: ${uiState.value.libraryFiles.size}")
      if (!latestCrash.isNullOrBlank()) {
        appendLine()
        appendLine("--- Latest sanitized crash log ---")
        appendLine(latestCrash)
      }
    }
  }

  fun getToolById(toolId: String): ToolDefinition? = toolRegistry.getToolById(toolId)
}
