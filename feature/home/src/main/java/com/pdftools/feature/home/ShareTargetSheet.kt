package com.pdftools.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.SquircleToolGlyph
import com.pdftools.core.ui.icon.toImageVector
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor
import java.io.File

data class IncomingSharedItem(
  val file: File,
  val displayName: String,
  val mimeType: String,
  val sourceUri: String,
)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun ShareTargetSheet(
  items: List<IncomingSharedItem>,
  favorites: Set<String>,
  usageCounts: Map<String, Int>,
  onOpenInReader: (IncomingSharedItem) -> Unit,
  onSelectTool: (ToolDefinition) -> Unit,
  onDismiss: () -> Unit,
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)
  var query by remember { mutableStateOf("") }

  val toolRegistry = remember { ToolRegistry() }
  val matchingTools = remember(items, favorites, usageCounts) {
    toolRegistry.getToolsForSharedFiles(
      mimeTypes = items.map { it.mimeType },
      fileNames = items.map { it.displayName },
      favorites = favorites,
      usageCounts = usageCounts,
    )
  }

  val filteredTools = remember(matchingTools, query) {
    if (query.isBlank()) {
      matchingTools
    } else {
      val needle = query.trim().lowercase()
      matchingTools.filter { tool ->
        val title = context.getString(ToolStrings.toolTitleRes(tool.id)).lowercase()
        title.contains(needle) || tool.searchAliases.any { it.lowercase().contains(needle) }
      }
    }
  }

  val firstPdf = remember(items) {
    items.firstOrNull {
      it.mimeType.equals("application/pdf", ignoreCase = true) ||
        it.displayName.endsWith(".pdf", ignoreCase = true)
    }
  }

  ModalBottomSheet(
    onDismissRequest = onDismiss,
    sheetState = sheetState,
    shape = AppShapes.sheet,
    modifier = Modifier.testTag("share_target_sheet"),
  ) {
    Column(
      modifier = Modifier
        .fillMaxWidth()
        .padding(horizontal = AppSpacing.screenHorizontalPhone)
        .padding(bottom = AppSpacing.xl),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
    ) {
      Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
      ) {
        Column(modifier = Modifier.weight(1f)) {
          Text(
            text = stringResource(R.string.share_sheet_title),
            style = MaterialTheme.typography.titleLarge,
            fontWeight = FontWeight.SemiBold,
          )
          Text(
            text = stringResource(R.string.share_sheet_files_count, items.size) +
              items.firstOrNull()?.let { " · ${it.displayName}" }.orEmpty(),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
          )
        }
        IconButton(onClick = onDismiss, modifier = Modifier.size(AppSpacing.minTouchTarget)) {
          Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.action_close))
        }
      }

      if (firstPdf != null) {
        Button(
          onClick = { onOpenInReader(firstPdf) },
          modifier = Modifier
            .fillMaxWidth()
            .testTag("share_sheet_open_reader_button"),
          shape = AppShapes.button,
        ) {
          Icon(Icons.AutoMirrored.Rounded.MenuBook, contentDescription = null)
          Spacer(Modifier.size(AppSpacing.sm))
          Text(stringResource(R.string.share_sheet_open_reader))
        }
      }

      OutlinedTextField(
        value = query,
        onValueChange = { query = it },
        modifier = Modifier
          .fillMaxWidth()
          .testTag("share_sheet_search_input"),
        singleLine = true,
        shape = AppShapes.input,
        placeholder = { Text(stringResource(R.string.fm_search_hint)) },
        leadingIcon = { Icon(Icons.Rounded.Search, contentDescription = null) },
        trailingIcon = {
          if (query.isNotEmpty()) {
            IconButton(onClick = { query = "" }) {
              Icon(Icons.Rounded.Close, contentDescription = stringResource(R.string.clear_search))
            }
          }
        },
      )

      LazyColumn(
        modifier = Modifier
          .fillMaxWidth()
          .weight(1f, fill = false),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        items(filteredTools, key = { it.id }) { tool ->
          val accent = categoryAccentFor(tool.primaryCategory, isDark)
          GlassCard(
            elevation = GlassElevation.FLAT,
            onClick = { onSelectTool(tool) },
            modifier = Modifier
              .fillMaxWidth()
              .testTag("share_tool_${tool.id}"),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
            ) {
              SquircleToolGlyph(
                icon = tool.icon.toImageVector(),
                accent = accent,
                boxSize = AppSpacing.glyphSm,
                iconSize = AppSpacing.iconMd,
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(
                  text = stringResource(ToolStrings.toolTitleRes(tool.id)),
                  style = MaterialTheme.typography.titleSmall,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
                Text(
                  text = stringResource(ToolStrings.toolDescriptionRes(tool.id)),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  maxLines = 1,
                  overflow = TextOverflow.Ellipsis,
                )
              }
            }
          }
        }
        item { Spacer(Modifier.height(AppSpacing.lg)) }
      }
    }
  }
}
