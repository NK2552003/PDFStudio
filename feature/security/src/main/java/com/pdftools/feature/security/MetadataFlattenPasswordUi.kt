package com.pdftools.feature.security

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.LayersClear
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Timer
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.pdf.usecase.GeneratedPasswordResult
import com.pdftools.core.pdf.usecase.PasswordGenerationConfig
import com.pdftools.core.pdf.usecase.PasswordStrengthLevel
import com.pdftools.core.pdf.usecase.PdfMetadataSnapshot
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.AppToastBanner
import com.pdftools.core.ui.components.FavoriteStarButton
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SegmentedControl
import com.pdftools.core.ui.components.SliderRow
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.components.ToolIconBox
import com.pdftools.core.ui.motion.PredictiveBackContainer
import com.pdftools.core.ui.motion.changeHighlight
import com.pdftools.core.ui.motion.toolSharedContainer
import com.pdftools.core.ui.motion.toolSharedTile
import com.pdftools.core.ui.strings.ToolStrings
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import kotlinx.coroutines.delay

// ---------------------------------------------------------------------------
// 5. Remove PDF Metadata (Info dictionary + XMP selector)
// ---------------------------------------------------------------------------

@Composable
internal fun RemoveMetadataOptionsUi(
  snapshot: PdfMetadataSnapshot?,
  viewModel: SecurityViewModel,
) {
  var removeAll by remember { mutableStateOf(true) }
  var selectedFields by remember(snapshot) {
    mutableStateOf(snapshot?.infoFields?.keys?.toSet() ?: emptySet())
  }
  var removeXmp by remember { mutableStateOf(true) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      SwitchRow(
        title = "Remove all metadata",
        subtitle = "Strips all Info dictionary fields and XMP XML stream",
        checked = removeAll,
        onCheckedChange = { removeAll = it },
      )
    }

    if (snapshot == null) {
      Text("Inspecting metadata…", style = MaterialTheme.typography.bodySmall)
    } else {
      GlassCard(elevation = GlassElevation.FLAT) {
        SectionHeader(title = "Info Dictionary", count = snapshot.infoFields.size)
        if (snapshot.infoFields.isEmpty()) {
          Text(
            "No Info dictionary fields found.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        } else {
          snapshot.infoFields.forEach { (key, value) ->
            Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.fillMaxWidth()) {
              Checkbox(
                checked = removeAll || key in selectedFields,
                enabled = !removeAll,
                onCheckedChange = { checked ->
                  selectedFields = if (checked) selectedFields + key else selectedFields - key
                },
              )
              Column(modifier = Modifier.weight(1f)) {
                Text(key, style = MaterialTheme.typography.labelLarge)
                Text(value, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
              }
            }
          }
        }
      }

      GlassCard(elevation = GlassElevation.FLAT) {
        Row(
          modifier = Modifier.fillMaxWidth(),
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.SpaceBetween,
        ) {
          Text(
            if (snapshot.hasXmpMetadata) "XMP Metadata stream present" else "No XMP stream found",
            style = MaterialTheme.typography.titleSmall,
          )
          Checkbox(
            checked = removeAll || removeXmp,
            enabled = !removeAll && snapshot.hasXmpMetadata,
            onCheckedChange = { removeXmp = it },
          )
        }
        if (!snapshot.xmpPreview.isNullOrBlank()) {
          Text(
            text = snapshot.xmpPreview!!.take(260),
            style = MaterialTheme.typography.bodySmall,
            fontFamily = FontFamily.Monospace,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    PrimaryButton(
      text = if (removeAll) "Strip all metadata" else "Remove selected fields",
      onClick = { viewModel.runRemoveMetadata(removeAll, selectedFields, removeXmp) },
      enabled = removeAll || selectedFields.isNotEmpty() || removeXmp,
      modifier = Modifier.fillMaxWidth().testTag("execute_remove_metadata_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 6. Flatten PDF (AcroForm fields + Annotations)
// ---------------------------------------------------------------------------

@Composable
internal fun FlattenPdfOptionsUi(doc: LoadedSecurityDoc, viewModel: SecurityViewModel) {
  var flattenForms by remember { mutableStateOf(true) }
  var flattenAnnotations by remember { mutableStateOf(true) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      SectionHeader(title = "Flatten layers")
      Text(
        text = "${doc.displayName} — bakes interactive layers into static page graphics so they cannot be edited or moved.",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      SwitchRow(
        title = "Flatten form fields (AcroForm)",
        subtitle = "Locks text inputs, checkboxes, dropdowns, and radio buttons",
        checked = flattenForms,
        onCheckedChange = { flattenForms = it },
      )
      SwitchRow(
        title = "Flatten annotations & markups",
        subtitle = "Bakes highlights, notes, ink drawings, and stamps into page graphics",
        checked = flattenAnnotations,
        onCheckedChange = { flattenAnnotations = it },
      )
    }

    PrimaryButton(
      text = "Flatten PDF",
      icon = Icons.Rounded.LayersClear,
      onClick = { viewModel.runFlatten(flattenForms, flattenAnnotations) },
      enabled = flattenForms || flattenAnnotations,
      modifier = Modifier.fillMaxWidth().testTag("execute_flatten_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 7. Generate Password (SecureRandom, 8–128, passphrase, 60s clipboard clear)
// ---------------------------------------------------------------------------

private enum class PasswordGenMode(val label: String) {
  CHARACTERS("Random characters"),
  PASSPHRASE("Passphrase"),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GeneratePasswordScreen(
  tool: ToolDefinition,
  isFavorite: Boolean,
  generatedResult: GeneratedPasswordResult?,
  onNavigateBack: () -> Unit,
  onToggleFavorite: () -> Unit,
  onGenerate: (PasswordGenerationConfig) -> Unit,
) {
  val context = LocalContext.current
  val title = stringResource(ToolStrings.toolTitleRes(tool.id))
  val categoryTitle = stringResource(ToolStrings.categoryTitleRes(tool.primaryCategory))

  var config by remember { mutableStateOf(PasswordGenerationConfig()) }
  var clipboardCountdownSec by remember { mutableIntStateOf(0) }
  var toastMessage by remember { mutableStateOf<String?>(null) }

  LaunchedEffect(toastMessage) {
    if (toastMessage != null) {
      delay(3000L)
      toastMessage = null
    }
  }

  LaunchedEffect(clipboardCountdownSec) {
    if (clipboardCountdownSec > 0) {
      delay(1000L)
      val next = clipboardCountdownSec - 1
      clipboardCountdownSec = next
      if (next == 0) {
        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
          cm.clearPrimaryClip()
        } else {
          cm.setPrimaryClip(ClipData.newPlainText("", ""))
        }
        toastMessage = "Clipboard auto-cleared for security"
      }
    }
  }

  fun updateAndRegenerate(next: PasswordGenerationConfig) {
    config = next
    onGenerate(next)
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
        FavoriteStarButton(toolTitle = title, isFavorite = isFavorite, onToggleFavorite = onToggleFavorite)
      },
      modifier = Modifier.toolSharedContainer(tool.id),
    ) { innerPadding, horizontalPadding ->
      Box(modifier = Modifier.fillMaxSize().padding(innerPadding)) {
        Column(
          modifier =
            Modifier
              .fillMaxSize()
              .padding(horizontal = horizontalPadding, vertical = AppSpacing.md)
              .verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
        ) {
          val result = generatedResult
          GlassCard(
            elevation = GlassElevation.RAISED,
            borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.42f),
            contentPadding = PaddingValues(AppSpacing.lg),
            modifier =
              Modifier
                .fillMaxWidth()
                .changeHighlight(result?.value, MaterialTheme.colorScheme.primary)
                .testTag("generated_password_card"),
          ) {
            Text(
              text = result?.value.orEmpty(),
              style = MaterialTheme.typography.titleLarge,
              fontFamily = FontFamily.Monospace,
              fontWeight = FontWeight.Bold,
              modifier = Modifier.testTag("generated_password_text"),
            )
            if (result != null) {
              val strengthColor =
                when (result.strength) {
                  PasswordStrengthLevel.WEAK -> MaterialTheme.colorScheme.error
                  PasswordStrengthLevel.FAIR -> MaterialTheme.colorScheme.tertiary
                  else -> MaterialTheme.colorScheme.primary
                }
              Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Text("${result.strength.label} (SecureRandom)", style = MaterialTheme.typography.labelLarge, color = strengthColor)
                RollingNumber(
                  value = result.entropyBits.toInt(),
                  suffix = " bits",
                  style = MaterialTheme.typography.labelLarge,
                  color = strengthColor,
                )
              }
              LinearProgressIndicator(
                progress = { result.strength.scoreFraction },
                color = strengthColor,
                modifier = Modifier.fillMaxWidth().height(AppSpacing.xs).clip(AppShapes.pill),
              )
            }

            Row(
              modifier = Modifier.fillMaxWidth(),
              horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
            ) {
              PrimaryButton(
                text = "Copy (60s clear)",
                icon = Icons.Rounded.ContentCopy,
                onClick = {
                  val pwd = result?.value ?: return@PrimaryButton
                  val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                  val clip = ClipData.newPlainText("Generated Password", pwd)
                  cm.setPrimaryClip(clip)
                  clipboardCountdownSec = 60
                  toastMessage = "Copied! Clipboard will auto-clear in 60s."
                },
                modifier = Modifier.weight(1f).testTag("copy_password_button"),
              )
              TonalButton(
                text = "New",
                icon = Icons.Rounded.Refresh,
                onClick = { onGenerate(config) },
                modifier = Modifier.testTag("regenerate_password_button"),
              )
            }

            if (clipboardCountdownSec > 0) {
              Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
              ) {
                Icon(Icons.Rounded.Timer, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                Text("Auto-clears in", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                RollingNumber(
                  value = clipboardCountdownSec,
                  suffix = "s",
                  style = MaterialTheme.typography.labelLarge,
                  color = MaterialTheme.colorScheme.primary,
                )
              }
            }
          }

          SegmentedControl(
            options = PasswordGenMode.entries,
            selected = if (config.passphraseMode) PasswordGenMode.PASSPHRASE else PasswordGenMode.CHARACTERS,
            onSelect = { mode ->
              updateAndRegenerate(config.copy(passphraseMode = mode == PasswordGenMode.PASSPHRASE))
            },
            labelFor = { it.label },
            testTagPrefix = "pwd_gen_mode",
          )

          GlassCard(elevation = GlassElevation.FLAT) {
            if (!config.passphraseMode) {
              SliderRow(
                label = "Length",
                value = config.length.toFloat(),
                valueRange = 8f..128f,
                onValueChange = { updateAndRegenerate(config.copy(length = it.toInt().coerceIn(8, 128))) },
                valueLabel = "${config.length} chars",
              )
              SwitchRow("Uppercase (A–Z)", config.includeUppercase, onCheckedChange = {
                updateAndRegenerate(config.copy(includeUppercase = it))
              })
              SwitchRow("Lowercase (a–z)", config.includeLowercase, onCheckedChange = {
                updateAndRegenerate(config.copy(includeLowercase = it))
              })
              SwitchRow("Digits (0–9)", config.includeDigits, onCheckedChange = {
                updateAndRegenerate(config.copy(includeDigits = it))
              })
              SwitchRow("Symbols (!@#\$%…)", config.includeSymbols, onCheckedChange = {
                updateAndRegenerate(config.copy(includeSymbols = it))
              })
              SwitchRow("Exclude ambiguous (I, l, 1, O, 0, o)", config.excludeAmbiguous, onCheckedChange = {
                updateAndRegenerate(config.copy(excludeAmbiguous = it))
              })
            } else {
              SliderRow(
                label = "Word count",
                value = config.wordCount.toFloat(),
                valueRange = 3f..10f,
                steps = 6,
                onValueChange = { updateAndRegenerate(config.copy(wordCount = it.toInt().coerceIn(3, 10))) },
                valueLabel = "${config.wordCount} words",
              )
              FlowRow(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
                listOf("-", ".", "_", " ").forEach { sep ->
                  AppChip(
                    label = if (sep == " ") "Space" else "Sep '$sep'",
                    selected = config.wordSeparator == sep,
                    onClick = { updateAndRegenerate(config.copy(wordSeparator = sep)) },
                  )
                }
              }
              SwitchRow("Capitalize words", config.capitalizeWords, onCheckedChange = {
                updateAndRegenerate(config.copy(capitalizeWords = it))
              })
              SwitchRow("Include a number", config.includeNumberInPassphrase, onCheckedChange = {
                updateAndRegenerate(config.copy(includeNumberInPassphrase = it))
              })
            }
          }
        }

        AppToastBanner(
          message = toastMessage,
          onDismiss = { toastMessage = null },
          modifier =
            Modifier
              .align(Alignment.BottomCenter)
              .padding(horizontal = horizontalPadding, vertical = AppSpacing.lg),
        )
      }
    }
  }
}
