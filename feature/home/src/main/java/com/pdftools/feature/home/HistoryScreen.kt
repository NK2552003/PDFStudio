package com.pdftools.feature.home

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Build
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.CleaningServices
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Compress
import androidx.compose.material.icons.rounded.DeleteOutline
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.MergeType
import androidx.compose.material.icons.rounded.MoreVert
import androidx.compose.material.icons.rounded.Print
import androidx.compose.material.icons.rounded.PushPin
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.Star
import androidx.compose.material.icons.rounded.Warning
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.core.content.FileProvider
import com.pdftools.core.data.local.HistoryEntity
import com.pdftools.core.data.local.LibraryFileEntity
import com.pdftools.core.data.local.PinnedFileEntity
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.PdfRepository
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.AppToastBanner
import com.pdftools.core.ui.components.EmptyState
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.LocalOpenInPdfViewer
import com.pdftools.core.ui.components.PdfViewerOpenRequest
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SquircleToolGlyph
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.components.formatTimestamp
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import java.io.File

private enum class FileManagerTab { RECENTS, RESULTS, FAVORITES, LIBRARY }
private enum class FileSortOrder { DATE, NAME, SIZE }

private data class ManagedFileRow(
  val key: String,
  val displayName: String,
  val subtitle: String,
  val filePath: String,
  val uriString: String,
  val mimeType: String,
  val sizeBytes: Long,
  val pageCount: Int,
  val timestampMillis: Long,
  val sourceLabel: String,
  val isAccessible: Boolean,
  val historyEntity: HistoryEntity? = null,
  val libraryEntity: LibraryFileEntity? = null,
)

@OptIn(ExperimentalFoundationApi::class)
@Composable
fun HistoryScreen(
  uiState: HomeUiState,
  pdfRepository: PdfRepository,
  onNavigateBack: () -> Unit,
  onDeleteHistoryItem: (Long, Boolean) -> Unit,
  onRestoreHistoryItem: (HistoryEntity) -> Unit,
  onRenameHistoryItem: (HistoryEntity, String, (Boolean) -> Unit) -> Unit,
  onDeleteLibraryItem: (LibraryFileEntity, Boolean) -> Unit,
  onRenameLibraryItem: (LibraryFileEntity, String, (Boolean) -> Unit) -> Unit,
  onTogglePinFile: (PinnedFileEntity) -> Unit,
  onComputeCleanupPreview: suspend (Int) -> CleanupPreview,
  onPerformCleanup: (Boolean, Boolean, Int, Boolean, (Long) -> Unit) -> Unit,
  onClearHistory: () -> Unit,
  onClearRecentFiles: () -> Unit,
  onRefreshStorage: () -> Unit,
  onUseFilesInTool: (toolId: String, files: List<File>) -> Unit,
  onOpenUseInAnotherTool: (File) -> Unit,
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val openInViewer = LocalOpenInPdfViewer.current

  var selectedTab by remember { mutableStateOf(FileManagerTab.RESULTS) }
  var sortOrder by remember { mutableStateOf(FileSortOrder.DATE) }
  var searchQuery by remember { mutableStateOf("") }
  var selectedKeys by remember { mutableStateOf<Set<String>>(emptySet()) }
  var toastMessage by remember { mutableStateOf<String?>(null) }
  var showCleanupDialog by remember { mutableStateOf(false) }
  var renameTarget by remember { mutableStateOf<ManagedFileRow?>(null) }
  var detailsTarget by remember { mutableStateOf<FileDetailsInfo?>(null) }

  LaunchedEffect(Unit) { onRefreshStorage() }

  val pinnedKeys = remember(uiState.pinnedFiles) {
    uiState.pinnedFiles.map { it.fileKey }.toSet()
  }

  val tabItems: List<ManagedFileRow> = remember(
    selectedTab,
    uiState.recentFiles,
    uiState.readingStates,
    uiState.historyItems,
    uiState.pinnedFiles,
    uiState.libraryFiles,
    searchQuery,
    sortOrder,
  ) {
    val raw = when (selectedTab) {
      FileManagerTab.RECENTS -> {
        val fromReading = uiState.readingStates.map { state ->
          val file = File(state.localPath)
          val accessible = file.exists() || canOpenContentUri(context, state.uriString)
          ManagedFileRow(
            key = "recent_${state.fileKey}",
            displayName = state.displayName,
            subtitle = "Page ${state.lastPage + 1}/${state.pageCount.coerceAtLeast(1)} · ${formatTimestamp(state.updatedAtMillis)}",
            filePath = state.localPath,
            uriString = state.uriString,
            mimeType = "application/pdf",
            sizeBytes = if (file.exists()) file.length() else 0L,
            pageCount = state.pageCount,
            timestampMillis = state.updatedAtMillis,
            sourceLabel = "PDF Reader",
            isAccessible = accessible,
          )
        }
        val existingKeys = fromReading.map { it.uriString }.toSet()
        val fromRecents = uiState.recentFiles
          .filter { it.uriString !in existingKeys }
          .map { recent ->
            val accessible = canOpenContentUri(context, recent.uriString)
            ManagedFileRow(
              key = "recent_uri_${recent.uriString}",
              displayName = recent.displayName,
              subtitle = "${formatFileSize(recent.fileSizeBytes)} · ${formatTimestamp(recent.lastOpenedAtMillis)}",
              filePath = "",
              uriString = recent.uriString,
              mimeType = recent.mimeType,
              sizeBytes = recent.fileSizeBytes,
              pageCount = 0,
              timestampMillis = recent.lastOpenedAtMillis,
              sourceLabel = "Recent",
              isAccessible = accessible,
            )
          }
        fromReading + fromRecents
      }

      FileManagerTab.RESULTS -> uiState.historyItems.map { item ->
        val file = File(item.outputFilePath)
        val toolTitle = runCatching { context.getString(ToolStrings.toolTitleRes(item.toolId)) }
          .getOrDefault(item.toolId)
        ManagedFileRow(
          key = "result_${item.id}",
          displayName = item.outputFileName,
          subtitle = "$toolTitle · ${formatFileSize(item.fileSizeBytes)} · ${formatTimestamp(item.createdAtMillis)}",
          filePath = item.outputFilePath,
          uriString = file.toURI().toString(),
          mimeType = item.outputMimeType,
          sizeBytes = item.fileSizeBytes,
          pageCount = item.pageCount,
          timestampMillis = item.createdAtMillis,
          sourceLabel = toolTitle,
          isAccessible = file.exists(),
          historyEntity = item,
        )
      }

      FileManagerTab.FAVORITES -> uiState.pinnedFiles.map { pin ->
        val file = File(pin.filePath)
        val accessible = (pin.filePath.isNotBlank() && file.exists()) || canOpenContentUri(context, pin.uriString)
        ManagedFileRow(
          key = pin.fileKey,
          displayName = pin.displayName,
          subtitle = "${formatFileSize(pin.fileSizeBytes)} · Pinned ${formatTimestamp(pin.pinnedAtMillis)}",
          filePath = pin.filePath,
          uriString = pin.uriString,
          mimeType = pin.mimeType,
          sizeBytes = pin.fileSizeBytes,
          pageCount = pin.pageCount,
          timestampMillis = pin.pinnedAtMillis,
          sourceLabel = "Pinned favorite",
          isAccessible = accessible,
        )
      }

      FileManagerTab.LIBRARY -> uiState.libraryFiles.map { entry ->
        val file = File(entry.filePath)
        val sourceTag = if (entry.source == "PRINTER") "PDF Printer" else "Camera Scanner"
        ManagedFileRow(
          key = "library_${entry.id}",
          displayName = entry.displayName,
          subtitle = "$sourceTag (${entry.sourceApp.ifBlank { "Local" }}) · ${entry.pageCount}p · ${formatFileSize(entry.fileSizeBytes)}",
          filePath = entry.filePath,
          uriString = file.toURI().toString(),
          mimeType = entry.mimeType,
          sizeBytes = entry.fileSizeBytes,
          pageCount = entry.pageCount,
          timestampMillis = entry.createdAtMillis,
          sourceLabel = "$sourceTag · ${entry.sourceApp}",
          isAccessible = file.exists(),
          libraryEntity = entry,
        )
      }
    }

    val filtered = if (searchQuery.isBlank()) {
      raw
    } else {
      val needle = searchQuery.trim().lowercase()
      raw.filter {
        it.displayName.lowercase().contains(needle) ||
          it.subtitle.lowercase().contains(needle) ||
          it.sourceLabel.lowercase().contains(needle)
      }
    }

    when (sortOrder) {
      FileSortOrder.DATE -> filtered.sortedByDescending { it.timestampMillis }
      FileSortOrder.NAME -> filtered.sortedBy { it.displayName.lowercase() }
      FileSortOrder.SIZE -> filtered.sortedByDescending { it.sizeBytes }
    }
  }

  val selectedRows = remember(tabItems, selectedKeys) {
    tabItems.filter { it.key in selectedKeys }
  }

  fun shareFiles(files: List<File>) {
    val valid = files.filter { it.exists() }
    if (valid.isEmpty()) {
      toastMessage = "No accessible local files to share."
      return
    }
    runCatching {
      val uris = ArrayList<Uri>(valid.map { f ->
        FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", f)
      })
      val intent = if (uris.size == 1) {
        Intent(Intent.ACTION_SEND).apply {
          type = "*/*"
          putExtra(Intent.EXTRA_STREAM, uris.first())
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      } else {
        Intent(Intent.ACTION_SEND_MULTIPLE).apply {
          type = "*/*"
          putParcelableArrayListExtra(Intent.EXTRA_STREAM, uris)
          addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }
      }
      context.startActivity(Intent.createChooser(intent, "Share files"))
    }.onFailure {
      toastMessage = "Unable to share selected file(s)."
    }
  }

  if (showCleanupDialog) {
    StorageCleanupDialog(
      onComputePreview = onComputeCleanupPreview,
      onConfirmCleanup = { deleteTemp, deleteOld, days, clearIndex ->
        onPerformCleanup(deleteTemp, deleteOld, days, clearIndex) { freed ->
          toastMessage = "Freed ${formatFileSize(freed)}"
        }
      },
      onDismiss = { showCleanupDialog = false },
    )
  }

  renameTarget?.let { target ->
    RenameFileDialog(
      currentName = target.displayName,
      onConfirm = { newName ->
        target.historyEntity?.let { h ->
          onRenameHistoryItem(h, newName) { ok ->
            toastMessage = if (ok) "Renamed to $newName" else "Rename failed"
          }
        }
        target.libraryEntity?.let { l ->
          onRenameLibraryItem(l, newName) { ok ->
            toastMessage = if (ok) "Renamed to $newName" else "Rename failed"
          }
        }
        renameTarget = null
      },
      onDismiss = { renameTarget = null },
    )
  }

  detailsTarget?.let { info ->
    FileDetailsDialog(info = info, onDismiss = { detailsTarget = null })
  }

  PredictiveBackContainer(onBack = onNavigateBack, modifier = modifier) {
    ScreenScaffold(
      title = stringResource(R.string.tool_file_manager),
      largeCollapsingTitle = true,
      onNavigateBack = {
        if (selectedKeys.isNotEmpty()) selectedKeys = emptySet() else onNavigateBack()
      },
      backTestTag = "history_back_button",
      actions = {
        TextButton(
          onClick = { showCleanupDialog = true },
          modifier = Modifier.testTag("fm_cleanup_button"),
        ) {
          Icon(Icons.Rounded.CleaningServices, contentDescription = null, modifier = Modifier.size(AppSpacing.iconSm))
          Spacer(Modifier.size(AppSpacing.xs))
          Text(stringResource(R.string.fm_cleanup))
        }
      },
    ) { innerPadding, horizontalPadding ->
      Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        Column(
          modifier = Modifier.fillMaxSize().padding(horizontal = horizontalPadding),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          // Storage usage bar
          GlassCard(elevation = GlassElevation.FLAT) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.SpaceBetween,
            ) {
              Text(
                text = stringResource(
                  R.string.fm_storage_summary,
                  formatFileSize(uiState.outputsBytes),
                  formatFileSize(uiState.tempCacheBytes),
                ),
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
              )
              RollingNumber(
                value = tabItems.size,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.primary,
              )
            }
          }

          // 4-tab switcher: Recents, Results, Favorites, Library
          val tabRecents = stringResource(R.string.fm_tab_recents)
          val tabResults = stringResource(R.string.fm_tab_results)
          val tabFavorites = stringResource(R.string.fm_tab_favorites)
          val tabLibrary = stringResource(R.string.fm_tab_library)
          SegmentedControl(
            options = FileManagerTab.entries,
            selected = selectedTab,
            onSelect = {
              selectedTab = it
              selectedKeys = emptySet()
            },
            labelFor = { tab ->
              when (tab) {
                FileManagerTab.RECENTS -> tabRecents
                FileManagerTab.RESULTS -> tabResults
                FileManagerTab.FAVORITES -> tabFavorites
                FileManagerTab.LIBRARY -> tabLibrary
              }
            },
            testTagPrefix = "fm_tab",
          )

          // Search + Sort row
          OutlinedTextField(
            value = searchQuery,
            onValueChange = { searchQuery = it },
            singleLine = true,
            shape = AppShapes.input,
            placeholder = { Text(stringResource(R.string.fm_search_hint)) },
            leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
            trailingIcon = {
              if (searchQuery.isNotEmpty()) {
                IconButton(onClick = { searchQuery = "" }) {
                  Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_search))
                }
              }
            },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("fm_search_input"),
          )

          LazyRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
            items(FileSortOrder.entries) { order ->
              val labelRes = when (order) {
                FileSortOrder.DATE -> R.string.fm_sort_date
                FileSortOrder.NAME -> R.string.fm_sort_name
                FileSortOrder.SIZE -> R.string.fm_sort_size
              }
              AppChip(
                label = stringResource(labelRes),
                selected = sortOrder == order,
                onClick = { sortOrder = order },
                modifier = Modifier.testTag("fm_sort_${order.name.lowercase()}"),
              )
            }
          }

          // Multi-select action bar
          if (selectedRows.isNotEmpty()) {
            Surface(
              shape = AppShapes.card,
              color = MaterialTheme.colorScheme.secondaryContainer,
              modifier = Modifier
                .fillMaxWidth()
                .testTag("fm_multiselect_bar"),
            ) {
              Row(
                modifier = Modifier
                  .fillMaxWidth()
                  .padding(horizontal = AppSpacing.md, vertical = AppSpacing.xs),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
              ) {
                Text(
                  text = stringResource(R.string.fm_selected_count, selectedRows.size),
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.onSecondaryContainer,
                )
                Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                  val localFiles = selectedRows.mapNotNull { r ->
                    File(r.filePath).takeIf { r.filePath.isNotBlank() && it.exists() }
                  }
                  IconButton(onClick = { shareFiles(localFiles) }) {
                    Icon(Icons.Rounded.Share, contentDescription = stringResource(R.string.action_share))
                  }
                  if (localFiles.isNotEmpty()) {
                    IconButton(onClick = {
                      selectedKeys = emptySet()
                      onUseFilesInTool(ToolIds.MERGE_PDF, localFiles)
                    }) {
                      Icon(Icons.Rounded.MergeType, contentDescription = stringResource(R.string.fm_action_merge))
                    }
                    IconButton(onClick = {
                      selectedKeys = emptySet()
                      onUseFilesInTool(ToolIds.COMPRESS_PDF, localFiles)
                    }) {
                      Icon(Icons.Rounded.Compress, contentDescription = stringResource(R.string.fm_action_compress))
                    }
                  }
                  IconButton(onClick = {
                    selectedRows.forEach { row ->
                      row.historyEntity?.let { onDeleteHistoryItem(it.id, true) }
                      row.libraryEntity?.let { onDeleteLibraryItem(it, true) }
                      if (selectedTab == FileManagerTab.FAVORITES) {
                        onTogglePinFile(
                          PinnedFileEntity(
                            fileKey = row.key,
                            displayName = row.displayName,
                            filePath = row.filePath,
                            uriString = row.uriString,
                          )
                        )
                      }
                    }
                    selectedKeys = emptySet()
                    toastMessage = "Removed selected items."
                  }) {
                    Icon(
                      Icons.Rounded.DeleteOutline,
                      contentDescription = stringResource(R.string.action_delete),
                      tint = MaterialTheme.colorScheme.error,
                    )
                  }
                  IconButton(onClick = { selectedKeys = emptySet() }) {
                    Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
                  }
                }
              }
            }
          }

          // Main file list
          if (tabItems.isEmpty()) {
            Box(
              modifier = Modifier.weight(1f).fillMaxWidth(),
              contentAlignment = Alignment.Center,
            ) {
              val emptyBodyRes = when (selectedTab) {
                FileManagerTab.RECENTS -> R.string.fm_empty_recents
                FileManagerTab.RESULTS -> R.string.fm_empty_results
                FileManagerTab.FAVORITES -> R.string.fm_empty_favorites
                FileManagerTab.LIBRARY -> R.string.fm_empty_library
              }
              EmptyState(
                headline = stringResource(R.string.history_empty_title),
                body = stringResource(emptyBodyRes),
                icon = Icons.Rounded.FolderOpen,
                actionLabel = stringResource(R.string.all_tools_heading),
                onAction = onNavigateBack,
              )
            }
          } else {
            LazyColumn(
              modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .testTag("fm_list_${selectedTab.name.lowercase()}"),
              contentPadding = PaddingValues(bottom = AppSpacing.huge),
              verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              items(tabItems, key = { it.key }) { row ->
                val isSelected = row.key in selectedKeys
                val isPinned = row.key in pinnedKeys ||
                  (row.filePath.isNotBlank() && row.filePath in pinnedKeys)
                var menuExpanded by remember { mutableStateOf(false) }

                GlassCard(
                  elevation = if (isSelected) GlassElevation.RAISED else GlassElevation.FLAT,
                  modifier = Modifier
                    .fillMaxWidth()
                    .combinedClickable(
                      onClick = {
                        if (selectedKeys.isNotEmpty()) {
                          selectedKeys = if (isSelected) selectedKeys - row.key else selectedKeys + row.key
                        } else if (!row.isAccessible) {
                          toastMessage = context.getString(R.string.fm_permission_lost)
                        } else {
                          val localFile = File(row.filePath)
                          if (row.filePath.isNotBlank() && localFile.exists() &&
                            row.mimeType.equals("application/pdf", ignoreCase = true)
                          ) {
                            openInViewer?.invoke(
                              PdfViewerOpenRequest(
                                file = localFile,
                                displayName = row.displayName,
                                initialPage = 0,
                                sourceUri = row.uriString,
                              )
                            )
                          } else {
                            toastMessage = "Saved at ${row.displayName}. Use menu to share or process."
                          }
                        }
                      },
                      onLongClick = {
                        selectedKeys = if (isSelected) selectedKeys - row.key else selectedKeys + row.key
                      },
                    ),
                ) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                  ) {
                    val icon = when {
                      isSelected -> Icons.Rounded.CheckCircle
                      !row.isAccessible -> Icons.Rounded.Warning
                      selectedTab == FileManagerTab.LIBRARY -> Icons.Rounded.Print
                      selectedTab == FileManagerTab.FAVORITES -> Icons.Rounded.Star
                      else -> Icons.Rounded.Description
                    }
                    SquircleToolGlyph(
                      icon = icon,
                      accent = categoryAccentFor(
                        if (selectedTab == FileManagerTab.LIBRARY) ToolCategory.EXTRAS else ToolCategory.ORGANIZE,
                        isDark,
                      ),
                      boxSize = AppSpacing.glyphSm,
                      iconSize = AppSpacing.iconMd,
                    )
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = row.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      Text(
                        text = if (row.isAccessible) row.subtitle else stringResource(R.string.fm_permission_lost),
                        style = MaterialTheme.typography.bodySmall,
                        color = if (row.isAccessible) {
                          MaterialTheme.colorScheme.onSurfaceVariant
                        } else {
                          MaterialTheme.colorScheme.error
                        },
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                      )
                    }

                    Box {
                      IconButton(
                        onClick = { menuExpanded = true },
                        modifier = Modifier.size(AppSpacing.minTouchTarget),
                      ) {
                        Icon(Icons.Rounded.MoreVert, contentDescription = stringResource(R.string.fm_action_details))
                      }
                      DropdownMenu(
                        expanded = menuExpanded,
                        onDismissRequest = { menuExpanded = false },
                      ) {
                        val pinKey = row.filePath.ifBlank { row.uriString }
                        DropdownMenuItem(
                          text = { Text(stringResource(if (isPinned) R.string.fm_action_unpin else R.string.fm_action_pin)) },
                          leadingIcon = { Icon(Icons.Rounded.PushPin, contentDescription = null) },
                          onClick = {
                            menuExpanded = false
                            onTogglePinFile(
                              PinnedFileEntity(
                                fileKey = if (selectedTab == FileManagerTab.FAVORITES) row.key else pinKey,
                                displayName = row.displayName,
                                filePath = row.filePath,
                                uriString = row.uriString,
                                mimeType = row.mimeType,
                                fileSizeBytes = row.sizeBytes,
                                pageCount = row.pageCount,
                              )
                            )
                          },
                        )
                        val localFile = File(row.filePath)
                        if (row.filePath.isNotBlank() && localFile.exists()) {
                          DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_use_in_tool)) },
                            leadingIcon = { Icon(Icons.Rounded.Build, contentDescription = null) },
                            onClick = {
                              menuExpanded = false
                              onOpenUseInAnotherTool(localFile)
                            },
                          )
                          DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_share)) },
                            leadingIcon = { Icon(Icons.Rounded.Share, contentDescription = null) },
                            onClick = {
                              menuExpanded = false
                              shareFiles(listOf(localFile))
                            },
                          )
                        }
                        if (row.historyEntity != null || row.libraryEntity != null) {
                          DropdownMenuItem(
                            text = { Text(stringResource(R.string.fm_action_rename)) },
                            leadingIcon = { Icon(Icons.Rounded.Description, contentDescription = null) },
                            onClick = {
                              menuExpanded = false
                              renameTarget = row
                            },
                          )
                        }
                        DropdownMenuItem(
                          text = { Text(stringResource(R.string.fm_action_details)) },
                          leadingIcon = { Icon(Icons.Rounded.Info, contentDescription = null) },
                          onClick = {
                            menuExpanded = false
                            detailsTarget = FileDetailsInfo(
                              title = row.displayName,
                              pathOrUri = row.filePath.ifBlank { row.uriString },
                              mimeType = row.mimeType,
                              sizeBytes = row.sizeBytes,
                              pageCount = row.pageCount,
                              timestampMillis = row.timestampMillis,
                              sourceLabel = row.sourceLabel,
                            )
                          },
                        )
                        if (row.historyEntity != null || row.libraryEntity != null) {
                          DropdownMenuItem(
                            text = { Text(stringResource(R.string.action_delete), color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                              Icon(
                                Icons.Rounded.DeleteOutline,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.error,
                              )
                            },
                            onClick = {
                              menuExpanded = false
                              row.historyEntity?.let { onDeleteHistoryItem(it.id, true) }
                              row.libraryEntity?.let { onDeleteLibraryItem(it, true) }
                              toastMessage = "Deleted ${row.displayName}"
                            },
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

        AppToastBanner(
          message = toastMessage,
          onDismiss = { toastMessage = null },
          modifier = Modifier
            .align(Alignment.BottomCenter)
            .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
        )
      }
    }
  }
}

private fun canOpenContentUri(context: android.content.Context, uriString: String): Boolean {
  if (uriString.isBlank()) return false
  val uri = runCatching { Uri.parse(uriString) }.getOrNull() ?: return false
  if (uri.scheme == "file") {
    return uri.path?.let { File(it).exists() } == true
  }
  return runCatching {
    context.contentResolver.openAssetFileDescriptor(uri, "r")?.use { true } ?: false
  }.getOrDefault(false)
}
