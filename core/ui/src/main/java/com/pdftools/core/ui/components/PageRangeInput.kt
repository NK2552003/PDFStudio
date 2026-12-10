package com.pdftools.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import com.pdftools.core.pdf.PageRangeParser
import com.pdftools.core.pdf.PageRangeResult
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing

/**
 * Reusable page-range text field with live [PageRangeParser] validation,
 * 14dp tokenized shape, and accessible 48dp preset [AppChip] controls.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
fun PageRangeInput(
  value: String,
  onValueChange: (String) -> Unit,
  pageCount: Int,
  modifier: Modifier = Modifier,
  label: String = "Page range (e.g. 1-3, 5, 8-)",
  allowEmptyAsAll: Boolean = false,
  showPresets: Boolean = true,
) {
  val validation =
    remember(value, pageCount, allowEmptyAsAll) {
      if (value.isBlank() && allowEmptyAsAll) {
        PageRangeResult.Valid((1..pageCount.coerceAtLeast(1)).toList(), listOf(1..pageCount.coerceAtLeast(1)))
      } else {
        PageRangeParser.parse(value, pageCount.coerceAtLeast(1))
      }
    }

  val isError = value.isNotBlank() && validation is PageRangeResult.Invalid

  Column(
    modifier = modifier.fillMaxWidth(),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
  ) {
    OutlinedTextField(
      value = value,
      onValueChange = onValueChange,
      label = { Text(label) },
      placeholder = { Text("1-$pageCount") },
      singleLine = true,
      shape = AppShapes.input,
      isError = isError,
      supportingText = {
        when {
          value.isBlank() && allowEmptyAsAll ->
            Text("All $pageCount pages will be included.")
          validation is PageRangeResult.Valid ->
            RollingNumber(
              text = "${validation.pages.size} of $pageCount page(s) selected",
              style = MaterialTheme.typography.bodySmall,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
          validation is PageRangeResult.Invalid ->
            Text(validation.message, color = MaterialTheme.colorScheme.error)
        }
      },
      modifier = Modifier.fillMaxWidth().testTag("page_range_input"),
    )

    if (showPresets && pageCount > 1) {
      val mid = pageCount / 2
      FlowRow(
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      ) {
        val presets = listOf(
          "All" to "1-$pageCount",
          "Odd" to "odd",
          "Even" to "even",
          "First half" to "1-$mid",
          "Second half" to "${mid + 1}-$pageCount",
        )
        presets.forEach { (chipLabel, expr) ->
          AppChip(
            label = chipLabel,
            selected = value.trim().equals(expr, ignoreCase = true),
            onClick = { onValueChange(expr) },
          )
        }
      }
    }
  }
}
