package com.pdftools.feature.viewcheck

import android.content.Intent
import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.DeleteSweep
import androidx.compose.material.icons.rounded.Description
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.TableView
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withStyle
import androidx.hilt.navigation.compose.hiltViewModel
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.usecase.MultiPdfSearchOptions
import com.pdftools.core.pdf.usecase.SearchFileResultGroup
import com.pdftools.core.pdf.usecase.SearchQueryMode
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.EmptyState
import com.pdftools.core.ui.components.ErrorState
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.LocalOpenInPdfViewer
import com.pdftools.core.ui.components.PdfViewerOpenRequest
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.ToolIconBox
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.BrandAmberStar
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import kotlinx.coroutines.launch
import java.io.File

/**
 * Tool 3: Search in PDFs (`ToolIds.SEARCH_IN_PDFS`).
 * Supports picking multiple PDFs or an entire SAF folder (`OpenDocumentTree`),
 * Room FTS4 background indexing via WorkManager, Exact/All/Any/Regex + Case/Whole-word/OCR options,
 * grouped highlighted snippets tapping straight into the PDF viewer at that page & term,
 * Clear Index, and CSV/TXT export.
 */
@Composable
fun SearchInPdfsScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  viewModel: ViewCheckViewModel = hiltViewModel(),
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)
  val openInViewer = LocalOpenInPdfViewer.current
  val scope = rememberCoroutineScope()
  val progress by viewModel.workProgress.collectAsStateWithLifecycle()
  val summary by viewModel.searchSummary.collectAsStateWithLifecycle()

  var selectedFiles by remember { mutableStateOf<List<PickedLocalPdf>>(emptyList()) }
  var query by remember { mutableStateOf("") }
  var queryMode by remember { mutableStateOf(SearchQueryMode.ALL_WORDS) }
  var caseSensitive by remember { mutableStateOf(false) }
  var wholeWord by remember { mutableStateOf(false) }
  var includeScannedOcr by remember { mutableStateOf(false) }
  var folderScanNote by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(Unit) {
    viewModel.consumePendingHandoffFile()?.let { handoff ->
      selectedFiles = listOf(handoff)
    }
  }

  val pickMultipleLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris: List<Uri> ->
      if (uris.isNotEmpty()) {
        scope.launch {
          val copied = uris.mapNotNull { uri -> viewModel.copyPickedUri(uri, prefix = "srch_").getOrNull() }
          selectedFiles = (selectedFiles + copied).distinctBy { it.uriString }
        }
      }
    }

  val pickFolderLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocumentTree()) { treeUri: Uri? ->
      if (treeUri != null) {
        scope.launch {
          folderScanNote = "Scanning folder for PDFs…"
          val found = viewModel.collectPdfsFromTreeUri(treeUri)
          selectedFiles = (selectedFiles + found).distinctBy { it.uriString }
          folderScanNote = "Added ${found.size} PDF(s) from folder"
        }
      }
    }

  fun launchSearch() {
    if (query.trim().isEmpty()) return
    viewModel.runMultiPdfSearch(
      files = selectedFiles,
      options =
        MultiPdfSearchOptions(
          query = query.trim(),
          mode = queryMode,
          caseSensitive = caseSensitive,
          wholeWord = wholeWord,
          includeScannedOcr = includeScannedOcr,
        ),
    )
  }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = "Search in PDFs",
      subtitle = "Multi-file Room FTS4 full-text search",
      leadingGlyph = {
        ToolIconBox(
          tool = tool,
          accentCategory = tool.primaryCategory,
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
        )
      },
      onNavigateBack = onNavigateBack,
      actions = {
        FavoriteStarButton(
          toolTitle = "Search in PDFs",
          isFavorite = isFavorite,
          onToggleFavorite = onToggleFavorite,
        )
      },
    ) { innerPadding, horizontalPadding ->
      LazyColumn(
        contentPadding =
          PaddingValues(
            start = horizontalPadding,
            end = horizontalPadding,
            top = innerPadding.calculateTopPadding() + AppSpacing.md,
            bottom = innerPadding.calculateBottomPadding() + AppSpacing.xxl,
          ),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
        modifier = Modifier.fillMaxSize().testTag("search_in_pdfs_screen"),
      ) {
        item(key = "controls") {
          GlassCard(elevation = GlassElevation.RAISED, contentPadding = PaddingValues(AppSpacing.lg), modifier = Modifier.fillMaxWidth()) {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                TonalButton(
                  text = "Add PDFs (${selectedFiles.size})",
                  icon = Icons.Rounded.FolderOpen,
                  onClick = { pickMultipleLauncher.launch(arrayOf("application/pdf")) },
                  modifier = Modifier.weight(1f).testTag("search_pick_files"),
                )
                TonalButton(
                  text = "Add folder",
                  icon = Icons.Rounded.CreateNewFolder,
                  onClick = { pickFolderLauncher.launch(null) },
                  modifier = Modifier.weight(1f).testTag("search_pick_folder"),
                )
              }

              folderScanNote?.let { note ->
                Text(note, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
              }

              OutlinedTextField(
                value = query,
                onValueChange = { query = it },
                label = { Text("Search query") },
                placeholder = { Text("Word, phrase, or regex…") },
                singleLine = true,
                shape = AppShapes.input,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                keyboardActions = KeyboardActions(onSearch = { launchSearch() }),
                modifier = Modifier.fillMaxWidth().testTag("search_query_input"),
              )

              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                SearchQueryMode.entries.take(2).forEach { m ->
                  AppChip(label = m.label, selected = queryMode == m, onClick = { queryMode = m })
                }
              }
              Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
                SearchQueryMode.entries.drop(2).forEach { m ->
                  AppChip(label = m.label, selected = queryMode == m, onClick = { queryMode = m })
                }
              }

              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Case-sensitive", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = caseSensitive, onCheckedChange = { caseSensitive = it })
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("Whole word only", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = wholeWord, onCheckedChange = { wholeWord = it })
              }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text("OCR scanned pages (slower)", style = MaterialTheme.typography.bodyMedium)
                Switch(checked = includeScannedOcr, onCheckedChange = { includeScannedOcr = it })
              }

              if (progress.isRunning) {
                LinearProgressIndicator(progress = { progress.fraction.coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                Text(progress.statusMessage, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                TonalButton(text = "Cancel indexing", onClick = { viewModel.cancelActiveWork() }, modifier = Modifier.fillMaxWidth())
              } else {
                PrimaryButton(
                  text = "Index & search",
                  icon = Icons.Rounded.Search,
                  categoryAccent = accent,
                  enabled = query.isNotBlank(),
                  onClick = ::launchSearch,
                  modifier = Modifier.fillMaxWidth().testTag("search_run_button"),
                )
                TonalButton(
                  text = "Clear stored search index",
                  icon = Icons.Rounded.DeleteSweep,
                  onClick = { viewModel.clearSearchIndex() },
                  modifier = Modifier.fillMaxWidth().testTag("search_clear_index"),
                )
              }
            }
          }
        }

        progress.errorMessage?.let { err ->
          item(key = "error") {
            ErrorState(headline = "Search failed", cause = err, retryLabel = "Retry", onRetry = ::launchSearch)
          }
        }

        val res = summary
        if (res != null) {
          item(key = "summary_header") {
            Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
              SectionHeader(
                title = "${res.totalMatches} match(es) in ${res.totalFilesMatched} file(s)",
                accent = accent,
                count = res.indexedFileCount,
              )
              if (res.totalMatches > 0) {
                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                  TonalButton(
                    text = "Export CSV",
                    icon = Icons.Rounded.TableView,
                    onClick = {
                      viewModel.exportSearchResults(asCsv = true) { f, mime ->
                        val share = viewModel.outputWriter.createShareIntent(f, mime)
                        runCatching { context.startActivity(Intent.createChooser(share, "Export Search CSV")) }
                      }
                    },
                    modifier = Modifier.weight(1f),
                  )
                  TonalButton(
                    text = "Export TXT",
                    icon = Icons.Rounded.Description,
                    onClick = {
                      viewModel.exportSearchResults(asCsv = false) { f, mime ->
                        val share = viewModel.outputWriter.createShareIntent(f, mime)
                        runCatching { context.startActivity(Intent.createChooser(share, "Export Search TXT")) }
                      }
                    },
                    modifier = Modifier.weight(1f),
                  )
                }
              }
            }
          }

          if (res.groups.isEmpty()) {
            item(key = "empty_results") {
              EmptyState(
                headline = "No matches found",
                body = "Searched ${res.indexedPageCount} indexed page(s) across ${res.indexedFileCount} PDF(s).",
                icon = Icons.Rounded.Search,
              )
            }
          } else {
            items(res.groups, key = { it.fileKey }) { group ->
              SearchResultGroupCard(
                group = group,
                searchQuery = res.query,
                onOpenMatch = { localPath, displayName, pageIdx ->
                  val f = File(localPath)
                  if (f.exists()) {
                    openInViewer?.invoke(
                      PdfViewerOpenRequest(
                        file = f,
                        displayName = displayName,
                        initialPage = pageIdx,
                        initialSearchQuery = res.query,
                        sourceUri = group.uriString.ifBlank { localPath },
                      )
                    )
                  } else {
                    viewModel.showToast("File is no longer available in local cache.")
                  }
                },
              )
            }
          }
        }
      }
    }
  }
}

@Composable
private fun SearchResultGroupCard(
  group: SearchFileResultGroup,
  searchQuery: String,
  onOpenMatch: (localPath: String, displayName: String, pageIdx: Int) -> Unit,
) {
  Surface(
    shape = AppShapes.card,
    color = MaterialTheme.colorScheme.surfaceContainerLow,
    border = BorderStroke(AppSpacing.hairline, MaterialTheme.colorScheme.outlineVariant),
    modifier = Modifier.fillMaxWidth(),
  ) {
    Column(
      modifier = Modifier.fillMaxWidth().padding(AppSpacing.lg),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
        Text(
          text = group.displayName,
          style = MaterialTheme.typography.titleSmall,
          maxLines = 1,
          overflow = TextOverflow.Ellipsis,
          modifier = Modifier.weight(1f),
        )
        Text(
          text = "${group.totalMatches} hit(s)",
          style = MaterialTheme.typography.labelMedium,
          color = MaterialTheme.colorScheme.primary,
        )
      }
      HorizontalDivider()
      group.pageMatches.forEach { m ->
        Column(
          modifier =
            Modifier
              .fillMaxWidth()
              .clip(AppShapes.input)
              .clickable { onOpenMatch(m.localPath, m.displayName, m.pageIndex) }
              .padding(vertical = AppSpacing.xs, horizontal = AppSpacing.xs),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
        ) {
          Text(
            text = "Page ${m.pageIndex + 1}  •  ${m.matchCountOnPage} match(es) — tap to open",
            style = MaterialTheme.typography.labelMedium,
            color = MaterialTheme.colorScheme.primary,
          )
          val snippetAnnotated =
            buildAnnotatedString {
              val s = m.snippet
              val start = m.highlightStart.coerceIn(0, s.length)
              val end = m.highlightEnd.coerceIn(start, s.length)
              append(s.substring(0, start))
              withStyle(SpanStyle(color = BrandAmberStar, fontWeight = FontWeight.Bold)) {
                append(s.substring(start, end))
              }
              append(s.substring(end))
            }
          Text(
            text = snippetAnnotated,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }
  }
}
