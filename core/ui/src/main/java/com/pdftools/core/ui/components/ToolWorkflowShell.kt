package com.pdftools.core.ui.components

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.UploadFile
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.model.ToolInputType
import com.pdftools.core.ui.R
import com.pdftools.core.ui.motion.LocalReduceMotion
import com.pdftools.core.ui.motion.MotionSpec
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.staggeredEntrance
import com.pdftools.core.ui.motion.toolSharedContainer
import com.pdftools.core.ui.motion.toolSharedTile
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme
import com.pdftools.core.ui.theme.categoryAccentFor

data class SelectedFileItem(
  val uri: Uri,
  val displayName: String,
  val sizeBytes: Long,
)

/**
 * Shared 4-step workflow shell (Pick files -> Options -> Process -> Result) used across tools.
 * Uses Android Storage Access Framework (no broad storage permissions), macOS glass panels,
 * frosted FilePickerBottomSheet, shared element morphing, and Predictive Back.
 */
@Composable
fun ToolWorkflowScaffold(
  tool: ToolDefinition,
  isFavorite: Boolean,
  serverBaseUrl: String,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onOpenSettings: () -> Unit,
  optionsContent: @Composable (selectedFiles: List<SelectedFileItem>, onStart: () -> Unit) -> Unit = { _, _ -> },
  modifier: Modifier = Modifier,
) {
  val context = LocalContext.current
  val isDark = LocalIsDarkTheme.current
  val reduceMotion = LocalReduceMotion.current
  val recentFiles = LocalRecentFiles.current
  val accent = categoryAccentFor(tool.primaryCategory, isDark)

  val title = stringResource(ToolStrings.toolTitleRes(tool.id))
  val description = stringResource(ToolStrings.toolDescriptionRes(tool.id))
  val categoryTitle = stringResource(ToolStrings.categoryTitleRes(tool.primaryCategory))
  val requiresFiles = tool.inputTypes.none { it == ToolInputType.NONE }

  var currentStep by remember(tool.id) { mutableIntStateOf(if (requiresFiles) 0 else 1) }
  var showFilePickerSheet by remember { mutableStateOf(false) }
  val selectedFiles = remember(tool.id) { mutableStateListOf<SelectedFileItem>() }

  fun inspectAndAdd(uris: List<Uri>) {
    uris.forEach { uri ->
      var name = uri.lastPathSegment ?: "document"
      var size = 0L
      runCatching {
        context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
          val nameIdx = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
          val sizeIdx = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
          if (cursor.moveToFirst()) {
            if (nameIdx >= 0) name = cursor.getString(nameIdx) ?: name
            if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) size = cursor.getLong(sizeIdx)
          }
        }
      }
      if (!tool.allowMultiFile) selectedFiles.clear()
      selectedFiles.add(SelectedFileItem(uri, name, size))
    }
  }

  val multiFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenMultipleDocuments()) { uris ->
      if (uris.isNotEmpty()) inspectAndAdd(uris)
    }

  val singleFileLauncher =
    rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
      if (uri != null) inspectAndAdd(listOf(uri))
    }

  val launchPicker = {
    val mimeTypes = tool.acceptedMimeTypes.ifEmpty { arrayOf("*/*") }
    if (tool.allowMultiFile) {
      multiFileLauncher.launch(mimeTypes)
    } else {
      singleFileLauncher.launch(mimeTypes)
    }
  }

  if (showFilePickerSheet) {
    FilePickerBottomSheet(
      selectedFiles = selectedFiles,
      recentFiles = recentFiles,
      allowMultiFile = tool.allowMultiFile,
      supportsReorder = tool.supportsReorder,
      onBrowseDevice = {
        showFilePickerSheet = false
        launchPicker()
      },
      onPickRecentUri = { uri ->
        inspectAndAdd(listOf(uri))
        if (!tool.allowMultiFile) showFilePickerSheet = false
      },
      onRemoveFile = { idx ->
        if (idx in selectedFiles.indices) selectedFiles.removeAt(idx)
      },
      onMoveFile = { from, to ->
        if (from in selectedFiles.indices && to in selectedFiles.indices) {
          val item = selectedFiles.removeAt(from)
          selectedFiles.add(to, item)
        }
      },
      onContinue = { currentStep = 1 },
      onDismiss = { showFilePickerSheet = false },
    )
  }

  PredictiveBackContainer(onBack = onNavigateBack) {
    ScreenScaffold(
      title = title,
      subtitle = categoryTitle,
      leadingGlyph = {
        ToolIconBox(
          tool = tool,
          accentCategory = tool.primaryCategory,
          boxSize = AppSpacing.glyphSm,
          iconSize = AppSpacing.iconMd,
          modifier = Modifier.toolSharedTile(tool.id),
        )
      },
      onNavigateBack = onNavigateBack,
      backContentDescription = stringResource(R.string.cd_back),
      backTestTag = "tool_back_button",
      actions = {
        FavoriteStarButton(
          toolTitle = title,
          isFavorite = isFavorite,
          onToggleFavorite = onToggleFavorite,
          modifier = Modifier.testTag("tool_screen_favorite"),
        )
      },
      bottomBar = {
        if (currentStep == 0 && requiresFiles && selectedFiles.isNotEmpty()) {
          StickyBottomActionBar {
            PrimaryButton(
              text = stringResource(R.string.action_continue_options),
              onClick = { currentStep = 1 },
              categoryAccent = accent,
              modifier = Modifier.fillMaxWidth().testTag("continue_options_button"),
            )
          }
        }
      },
      modifier = modifier.toolSharedContainer(tool.id),
    ) { innerPadding, horizontalPadding ->
      Column(
        modifier =
          Modifier
            .fillMaxSize()
            .padding(innerPadding)
            .padding(horizontal = horizontalPadding, vertical = AppSpacing.md),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
      ) {
        WorkflowStepBar(currentStep = currentStep, accent = accent)

        if (tool.usesServerBadge && serverBaseUrl.isBlank()) {
          GlassCard(
            elevation = GlassElevation.FLAT,
            borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.4f),
            contentPadding = PaddingValues(AppSpacing.md),
            modifier = Modifier.fillMaxWidth(),
          ) {
            Row(
              modifier = Modifier.fillMaxWidth(),
              verticalAlignment = Alignment.CenterVertically,
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
            ) {
              Icon(
                imageVector = Icons.Rounded.CloudQueue,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(AppSpacing.iconLg),
              )
              Text(
                text = stringResource(R.string.server_warning_banner),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.weight(1f),
              )
              IconButton(
                onClick = onOpenSettings,
                modifier = Modifier.size(AppSpacing.minTouchTarget),
              ) {
                Icon(
                  imageVector = Icons.Rounded.Settings,
                  contentDescription = stringResource(R.string.cd_open_settings),
                  tint = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }
        }

        AnimatedContent(
          targetState = currentStep == 0 && requiresFiles,
          transitionSpec = {
            fadeIn(MotionSpec.enterSpec(reduceMotion)) togetherWith
              fadeOut(MotionSpec.exitSpec(reduceMotion))
          },
          modifier = Modifier.weight(1f).fillMaxWidth(),
          label = "workflowShellStep",
        ) { isPickStep ->
          Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
          ) {
            if (isPickStep) {
              GlassCard(
                elevation = GlassElevation.RAISED,
                borderColor = accent.iconTint.copy(alpha = 0.25f),
                contentPadding = PaddingValues(AppSpacing.xl),
                modifier = Modifier.fillMaxWidth().staggeredEntrance(0),
              ) {
                Column(
                  modifier = Modifier.fillMaxWidth(),
                  horizontalAlignment = Alignment.CenterHorizontally,
                  verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
                ) {
                  ToolIconBox(
                    tool = tool,
                    accentCategory = tool.primaryCategory,
                    boxSize = AppSpacing.glyphLg,
                    iconSize = AppSpacing.iconXl,
                  )
                  Text(
                    text = description,
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center,
                  )
                  if (selectedFiles.isEmpty()) {
                    PrimaryButton(
                      text = stringResource(R.string.action_pick_files),
                      icon = Icons.Rounded.UploadFile,
                      onClick = {
                        if (recentFiles.isNotEmpty()) showFilePickerSheet = true else launchPicker()
                      },
                      categoryAccent = accent,
                      modifier = Modifier.fillMaxWidth().testTag("pick_files_button"),
                    )
                  } else {
                    TonalButton(
                      text = stringResource(R.string.action_add_more_files),
                      icon = Icons.Rounded.UploadFile,
                      onClick = launchPicker,
                      modifier = Modifier.fillMaxWidth().testTag("pick_files_button"),
                    )
                  }
                }
              }

              if (selectedFiles.isEmpty()) {
                Text(
                  text = stringResource(R.string.no_files_picked_hint),
                  style = MaterialTheme.typography.bodySmall,
                  color = MaterialTheme.colorScheme.onSurfaceVariant,
                  textAlign = TextAlign.Center,
                  modifier = Modifier.fillMaxWidth(),
                )
              } else {
                SectionHeader(
                  title = "Selected documents",
                  accent = accent,
                  count = selectedFiles.size,
                )
                if (tool.supportsReorder && selectedFiles.size > 1) {
                  ReorderableList(
                    items = selectedFiles,
                    keySelector = { it.uri.toString() + it.displayName },
                    onMove = { from, to ->
                      val item = selectedFiles.removeAt(from)
                      selectedFiles.add(to, item)
                    },
                    onRemove = { idx -> selectedFiles.removeAt(idx) },
                  ) { _, file ->
                    Column(modifier = Modifier.weight(1f)) {
                      Text(
                        text = file.displayName,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                      )
                      RollingNumber(
                        text = formatFileSize(file.sizeBytes),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                      )
                    }
                  }
                } else {
                  Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                    selectedFiles.forEachIndexed { idx, file ->
                      FilePill(
                        displayName = file.displayName,
                        sizeBytes = file.sizeBytes,
                        onRemove = { selectedFiles.removeAt(idx) },
                        modifier = Modifier.staggeredEntrance(idx),
                      )
                    }
                  }
                }
              }
            } else {
              GlassCard(
                elevation = GlassElevation.RAISED,
                borderColor = accent.iconTint.copy(alpha = 0.25f),
                contentPadding = PaddingValues(AppSpacing.xl),
                modifier = Modifier.fillMaxWidth(),
              ) {
                Row(
                  verticalAlignment = Alignment.CenterVertically,
                  horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                ) {
                  ToolIconBox(
                    tool = tool,
                    accentCategory = tool.primaryCategory,
                    boxSize = AppSpacing.glyphMd,
                    iconSize = AppSpacing.iconLg,
                  )
                  Column(modifier = Modifier.weight(1f)) {
                    Text(text = title, style = MaterialTheme.typography.headlineSmall)
                    Text(
                      text = description,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }

                if (selectedFiles.isNotEmpty()) {
                  Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                  ) {
                    Text(
                      text = "Files ready",
                      style = MaterialTheme.typography.labelLarge,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    RollingNumber(
                      value = selectedFiles.size,
                      style = MaterialTheme.typography.labelLarge,
                      color = accent.iconTint,
                    )
                  }
                }

                tool.fidelityNote?.let { note ->
                  GlassCard(
                    elevation = GlassElevation.FLAT,
                    borderColor = accent.iconTint.copy(alpha = 0.35f),
                    contentPadding = PaddingValues(AppSpacing.md),
                    modifier = Modifier.fillMaxWidth().testTag("tool_fidelity_note"),
                  ) {
                    Text(
                      text = stringResource(R.string.fidelity_note_title),
                      style = MaterialTheme.typography.labelLarge,
                      color = accent.iconTint,
                    )
                    Text(
                      text = note,
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }

                optionsContent(selectedFiles) { currentStep = 2 }

                GlassCard(
                  elevation = GlassElevation.FLAT,
                  contentPadding = PaddingValues(AppSpacing.md),
                  modifier = Modifier.fillMaxWidth(),
                ) {
                  Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
                  ) {
                    Icon(
                      imageVector = Icons.Rounded.FolderOpen,
                      contentDescription = null,
                      tint = accent.iconTint,
                      modifier = Modifier.size(AppSpacing.iconMd),
                    )
                    Text(
                      text = stringResource(R.string.tool_phase_ready_notice),
                      style = MaterialTheme.typography.bodySmall,
                      color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                  }
                }

                if (requiresFiles) {
                  TonalButton(
                    text = stringResource(R.string.step_pick_files),
                    icon = Icons.Rounded.Add,
                    onClick = { currentStep = 0 },
                    modifier = Modifier.fillMaxWidth(),
                  )
                }
              }
            }
            Spacer(modifier = Modifier.height(AppSpacing.xl))
          }
        }
      }
    }
  }
}
