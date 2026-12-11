package com.pdftools.feature.convert

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.CloudQueue
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.MenuBook
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.stringResource
import com.pdftools.core.convert.ServerConversionClient
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

/**
 * Explicit pre-upload consent prompt shown whenever a file is about to leave the device
 * to a user-configured conversion server (unless the user disabled prompts or trusted this host).
 */
@Composable
internal fun ServerConsentDialog(
  serverHost: String,
  onConfirm: (dontAskAgainForHost: Boolean) -> Unit,
  onDismiss: () -> Unit,
) {
  var dontAskAgain by remember(serverHost) { mutableStateOf(false) }

  AlertDialog(
    onDismissRequest = onDismiss,
    shape = AppShapes.dialog,
    icon = { Icon(Icons.Rounded.CloudUpload, contentDescription = null) },
    title = { Text(stringResource(R.string.server_consent_title)) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
        Text(
          text = stringResource(R.string.server_consent_body, serverHost),
          style = MaterialTheme.typography.bodySmall,
        )
        Row(
          verticalAlignment = Alignment.CenterVertically,
          horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
          modifier = Modifier.fillMaxWidth(),
        ) {
          Checkbox(
            checked = dontAskAgain,
            onCheckedChange = { dontAskAgain = it },
            modifier = Modifier.testTag("server_consent_dont_ask_checkbox"),
          )
          Text(
            text = stringResource(R.string.server_consent_dont_ask_again, serverHost),
            style = MaterialTheme.typography.bodySmall,
          )
        }
      }
    },
    confirmButton = {
      Button(
        onClick = { onConfirm(dontAskAgain) },
        modifier = Modifier.testTag("server_consent_confirm_button"),
      ) {
        Text(stringResource(R.string.server_consent_send))
      }
    },
    dismissButton = {
      TextButton(
        onClick = onDismiss,
        modifier = Modifier.testTag("server_consent_cancel_button"),
      ) {
        Text(stringResource(R.string.action_cancel))
      }
    },
  )
}

/**
 * Setup guidance card shown when a SERVER-only tool (PUB, PS, OFD) is opened without a
 * configured conversion server. Offers Settings, a self-hosting summary, or hiding the tool.
 */
@Composable
internal fun ServerSetupRequiredCard(
  formatLabel: String,
  fidelityNote: String?,
  onOpenSettings: () -> Unit,
  onHideToolFromHome: () -> Unit,
) {
  var showGuideDialog by remember { mutableStateOf(false) }

  if (showGuideDialog) {
    AlertDialog(
      onDismissRequest = { showGuideDialog = false },
      shape = AppShapes.dialog,
      icon = { Icon(Icons.Rounded.MenuBook, contentDescription = null) },
      title = { Text(stringResource(R.string.server_setup_guide)) },
      text = {
        Column(
          modifier = Modifier.verticalScroll(rememberScrollState()),
          verticalArrangement = Arrangement.spacedBy(AppSpacing.sm),
        ) {
          Text(
            text = "Run your own private conversion server in 3 minutes (see server/README.md in the repository):\n\n" +
              "1. Copy server/.env.example to server/.env and generate a 32-byte random API token:\n" +
              "   openssl rand -hex 32\n\n" +
              "2. Point a domain (e.g. convert.yourdomain.com) to your VPS and set SERVER_DOMAIN in server/.env.\n\n" +
              "3. Start the hardened Docker + Caddy stack:\n" +
              "   docker compose -f server/docker-compose.yml up -d\n\n" +
              "4. Enter https://convert.yourdomain.com and your API token in Settings > Conversion server, then tap Test connection.\n\n" +
              "Zero third-party clouds, read-only container with no internet egress, and immediate post-download file deletion.",
            style = MaterialTheme.typography.bodySmall,
          )
        }
      },
      confirmButton = {
        Button(onClick = {
          showGuideDialog = false
          onOpenSettings()
        }) {
          Text(stringResource(R.string.server_setup_open_settings))
        }
      },
      dismissButton = {
        TextButton(onClick = { showGuideDialog = false }) {
          Text(stringResource(R.string.action_close))
        }
      },
    )
  }

  GlassCard(
    elevation = GlassElevation.RAISED,
    borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.45f),
    contentPadding = PaddingValues(AppSpacing.lg),
    modifier = Modifier.fillMaxWidth().testTag("server_required_card"),
  ) {
    Row(
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Icon(Icons.Rounded.CloudQueue, contentDescription = null, tint = MaterialTheme.colorScheme.error)
      Text(stringResource(R.string.server_setup_title), style = MaterialTheme.typography.titleMedium)
    }
    Text(
      text = fidelityNote ?: stringResource(R.string.server_setup_body, formatLabel),
      style = MaterialTheme.typography.bodySmall,
      color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
    TonalButton(
      text = stringResource(R.string.server_setup_open_settings),
      icon = Icons.Rounded.Settings,
      onClick = onOpenSettings,
      modifier = Modifier.fillMaxWidth().testTag("server_open_settings_button"),
    )
    Row(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      TextButton(
        onClick = { showGuideDialog = true },
        modifier = Modifier.testTag("server_setup_guide_button"),
      ) {
        Icon(Icons.Rounded.MenuBook, contentDescription = null)
        Text(stringResource(R.string.server_setup_guide))
      }
      TextButton(
        onClick = onHideToolFromHome,
        modifier = Modifier.testTag("server_setup_hide_tool_button"),
      ) {
        Icon(Icons.Rounded.VisibilityOff, contentDescription = null)
        Text(stringResource(R.string.server_setup_hide_tool))
      }
    }
  }
}

/**
 * Opt-in "High quality (server)" toggle card shown for Office, ODF, RTF, PDF->Office,
 * and PDF/A tools ONLY when the user has already configured a conversion server URL.
 */
@Composable
internal fun HighQualityServerOptionCard(
  toolId: String,
  serverBaseUrl: String,
  checked: Boolean,
  onCheckedChange: (Boolean) -> Unit,
) {
  if (serverBaseUrl.isBlank() || !ServerConversionClient.supportsOptionalServerUpgrade(toolId)) {
    return
  }
  val host = remember(serverBaseUrl) {
    ServerConversionClient.validateServerUrl(serverBaseUrl).getOrNull()?.host
      ?: serverBaseUrl.removePrefix("https://").removePrefix("http://").substringBefore('/')
  }
  GlassCard(
    elevation = GlassElevation.FLAT,
    contentPadding = PaddingValues(AppSpacing.md),
    modifier = Modifier.fillMaxWidth().testTag("high_quality_server_card"),
  ) {
    Row(
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
    ) {
      Icon(
        imageVector = Icons.Rounded.AutoAwesome,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
      )
      Text(
        text = "Optional server upgrade",
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.primary,
      )
    }
    SwitchRow(
      title = stringResource(R.string.server_high_quality_toggle),
      subtitle = stringResource(R.string.server_high_quality_desc, host),
      checked = checked,
      onCheckedChange = onCheckedChange,
      switchTestTag = "high_quality_server_switch",
    )
  }
}
