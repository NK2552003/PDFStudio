package com.pdftools.feature.home

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.formatFileSize
import com.pdftools.core.ui.components.formatTimestamp
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing

data class FileDetailsInfo(
  val title: String,
  val pathOrUri: String,
  val mimeType: String,
  val sizeBytes: Long,
  val pageCount: Int,
  val timestampMillis: Long,
  val sourceLabel: String,
)

@Composable
internal fun RenameFileDialog(
  currentName: String,
  onConfirm: (String) -> Unit,
  onDismiss: () -> Unit,
) {
  var name by remember(currentName) { mutableStateOf(currentName) }
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = AppShapes.dialog,
    title = { Text(stringResource(R.string.fm_action_rename)) },
    text = {
      OutlinedTextField(
        value = name,
        onValueChange = { name = it },
        singleLine = true,
        shape = AppShapes.input,
        modifier = Modifier
          .fillMaxWidth()
          .testTag("rename_file_input"),
      )
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(name) },
        enabled = name.isNotBlank(),
        modifier = Modifier.testTag("rename_confirm_button"),
      ) {
        Text(stringResource(R.string.fm_action_rename))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.action_cancel))
      }
    },
  )
}

@Composable
internal fun FileDetailsDialog(
  info: FileDetailsInfo,
  onDismiss: () -> Unit,
) {
  AlertDialog(
    onDismissRequest = onDismiss,
    shape = AppShapes.dialog,
    title = { Text(stringResource(R.string.fm_action_details)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
        Text(info.title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.SemiBold)
        Text("Source: ${info.sourceLabel}", style = MaterialTheme.typography.bodySmall)
        Text("Type: ${info.mimeType}", style = MaterialTheme.typography.bodySmall)
        Text("Size: ${formatFileSize(info.sizeBytes)}", style = MaterialTheme.typography.bodySmall)
        if (info.pageCount > 0) {
          Text("Pages: ${info.pageCount}", style = MaterialTheme.typography.bodySmall)
        }
        Text("Modified: ${formatTimestamp(info.timestampMillis)}", style = MaterialTheme.typography.bodySmall)
        Text(
          text = "Location: ${info.pathOrUri}",
          style = MaterialTheme.typography.bodySmall,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
    },
    confirmButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.action_close))
      }
    },
  )
}

@Composable
internal fun StorageCleanupDialog(
  onComputePreview: suspend (Int) -> CleanupPreview,
  onConfirmCleanup: (deleteTemp: Boolean, deleteOldResults: Boolean, days: Int, clearIndex: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var olderThanDays by remember { mutableIntStateOf(30) }
  var deleteTemp by remember { mutableStateOf(true) }
  var deleteOldResults by remember { mutableStateOf(false) }
  var clearIndex by remember { mutableStateOf(false) }
  var preview by remember { mutableStateOf(CleanupPreview(0L, 0, 0L, 0)) }

  LaunchedEffect(olderThanDays) {
    preview = onComputePreview(olderThanDays)
  }

  val estimatedBytes = (if (deleteTemp) preview.tempCacheBytes else 0L) +
    (if (deleteOldResults) preview.oldResultBytes else 0L)

  AlertDialog(
    onDismissRequest = onDismiss,
    shape = AppShapes.dialog,
    title = { Text(stringResource(R.string.fm_cleanup_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        Text(
          text = stringResource(R.string.fm_cleanup_preview, formatFileSize(estimatedBytes)),
          style = MaterialTheme.typography.titleSmall,
          color = MaterialTheme.colorScheme.primary,
          fontWeight = FontWeight.SemiBold,
        )

        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = deleteTemp, onCheckedChange = { deleteTemp = it })
          Text(
            text = stringResource(R.string.fm_cleanup_temp_caches, formatFileSize(preview.tempCacheBytes)),
            style = MaterialTheme.typography.bodyMedium,
          )
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = deleteOldResults, onCheckedChange = { deleteOldResults = it })
          Text(
            text = stringResource(R.string.fm_cleanup_old_results, olderThanDays, preview.oldResultCount),
            style = MaterialTheme.typography.bodyMedium,
          )
        }

        Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          listOf(7, 30, 90).forEach { days ->
            AppChip(
              label = "${days}d",
              selected = olderThanDays == days,
              onClick = { olderThanDays = days },
            )
          }
        }

        Row(verticalAlignment = Alignment.CenterVertically) {
          Checkbox(checked = clearIndex, onCheckedChange = { clearIndex = it })
          Text(
            text = stringResource(R.string.fm_cleanup_search_index) + " (${preview.indexedFileCount})",
            style = MaterialTheme.typography.bodyMedium,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = {
          onConfirmCleanup(deleteTemp, deleteOldResults, olderThanDays, clearIndex)
          onDismiss()
        },
        enabled = deleteTemp || deleteOldResults || clearIndex,
        modifier = Modifier.testTag("cleanup_confirm_button"),
      ) {
        Text(stringResource(R.string.fm_cleanup_confirm))
      }
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text(stringResource(R.string.action_cancel))
      }
    },
  )
}
