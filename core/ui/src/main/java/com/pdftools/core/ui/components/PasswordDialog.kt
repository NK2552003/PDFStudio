package com.pdftools.core.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.pdftools.core.ui.motion.shakeOnError
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme

/**
 * Frosted-glass 28dp password dialog with controlled exaggeration:
 * plays a 6dp horizontal damped shake whenever [errorMessage] signals a wrong password.
 */
@Composable
fun PasswordDialog(
  fileName: String,
  errorMessage: String? = null,
  onConfirm: (password: String) -> Unit,
  onDismiss: () -> Unit,
) {
  val isDark = LocalIsDarkTheme.current
  var password by remember(fileName) { mutableStateOf("") }
  var visible by remember { mutableStateOf(false) }
  var errorEpoch by remember { mutableIntStateOf(0) }
  val shakeKey = remember(errorMessage, errorEpoch) {
    if (!errorMessage.isNullOrBlank()) "$errorMessage#$errorEpoch" else null
  }

  AlertDialog(
    onDismissRequest = onDismiss,
    shape = AppShapes.dialog,
    containerColor =
      MaterialTheme.colorScheme.surfaceContainerHigh.copy(
        alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
      ),
    icon = {
      Icon(
        imageVector = Icons.Rounded.Lock,
        contentDescription = null,
        tint = MaterialTheme.colorScheme.primary,
        modifier = Modifier.size(AppSpacing.iconLg),
      )
    },
    title = { Text("Password required", style = MaterialTheme.typography.headlineSmall) },
    text = {
      Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.md)) {
        Text(
          text = "\"$fileName\" is encrypted. Enter its password to open it.",
          style = MaterialTheme.typography.bodyMedium,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        OutlinedTextField(
          value = password,
          onValueChange = { password = it },
          label = { Text("PDF password") },
          shape = AppShapes.input,
          singleLine = true,
          isError = !errorMessage.isNullOrBlank(),
          visualTransformation = if (visible) VisualTransformation.None else PasswordVisualTransformation(),
          trailingIcon = {
            IconButton(
              onClick = { visible = !visible },
              modifier = Modifier.size(AppSpacing.minTouchTarget),
            ) {
              Icon(
                imageVector = if (visible) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
                contentDescription = if (visible) "Hide password" else "Show password",
              )
            }
          },
          supportingText =
            if (!errorMessage.isNullOrBlank()) {
              { Text(errorMessage, color = MaterialTheme.colorScheme.error) }
            } else {
              null
            },
          modifier = Modifier.fillMaxWidth().testTag("password_dialog_input"),
        )
      }
    },
    confirmButton = {
      PrimaryButton(
        text = "Unlock",
        onClick = {
          errorEpoch += 1
          onConfirm(password)
        },
        enabled = password.isNotEmpty(),
        modifier = Modifier.testTag("password_dialog_confirm"),
      )
    },
    dismissButton = {
      TextButton(onClick = onDismiss) {
        Text("Cancel")
      }
    },
    modifier = Modifier.shakeOnError(shakeKey),
  )
}
