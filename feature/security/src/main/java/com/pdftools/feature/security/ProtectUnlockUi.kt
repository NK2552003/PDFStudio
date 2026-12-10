package com.pdftools.feature.security

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.Visibility
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import com.pdftools.core.pdf.usecase.PasswordGeneratorUseCase
import com.pdftools.core.pdf.usecase.PasswordStrengthLevel
import com.pdftools.core.pdf.usecase.PdfPermissionsSpec
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.RollingNumber
import com.pdftools.core.ui.components.SectionHeader
import com.pdftools.core.ui.components.SwitchRow
import com.pdftools.core.ui.motion.shakeOnError
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

// ---------------------------------------------------------------------------
// 1. Protect PDF (AES-256, user & owner passwords, permissions, strength meter)
// ---------------------------------------------------------------------------

@Composable
internal fun ProtectPdfOptionsUi(doc: LoadedSecurityDoc, viewModel: SecurityViewModel) {
  var userPassword by remember { mutableStateOf("") }
  var confirmPassword by remember { mutableStateOf("") }
  var ownerPassword by remember { mutableStateOf("") }
  var showPasswords by remember { mutableStateOf(false) }

  var allowPrint by remember { mutableStateOf(true) }
  var allowCopy by remember { mutableStateOf(false) }
  var allowEdit by remember { mutableStateOf(false) }
  var allowAnnotate by remember { mutableStateOf(false) }
  var allowFillForms by remember { mutableStateOf(true) }

  val (entropyBits, strength) = remember(userPassword) {
    PasswordGeneratorUseCase.evaluateStrength(userPassword)
  }
  val passwordsMismatch = confirmPassword.isNotEmpty() && userPassword != confirmPassword
  val canSubmit = (userPassword.isNotEmpty() || ownerPassword.isNotEmpty()) && userPassword == confirmPassword

  val strengthColor =
    when (strength) {
      PasswordStrengthLevel.WEAK -> MaterialTheme.colorScheme.error
      PasswordStrengthLevel.FAIR -> MaterialTheme.colorScheme.tertiary
      PasswordStrengthLevel.STRONG,
      PasswordStrengthLevel.VERY_STRONG -> MaterialTheme.colorScheme.primary
    }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(elevation = GlassElevation.FLAT) {
      SectionHeader(title = "AES-256 encryption")
      Text(
        text = doc.displayName,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      OutlinedTextField(
        value = userPassword,
        onValueChange = { userPassword = it },
        label = { Text("User password (required to open)") },
        singleLine = true,
        shape = AppShapes.input,
        visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
          IconButton(
            onClick = { showPasswords = !showPasswords },
            modifier = Modifier.size(AppSpacing.minTouchTarget),
          ) {
            Icon(
              imageVector = if (showPasswords) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
              contentDescription = "Toggle password visibility",
            )
          }
        },
        modifier = Modifier.fillMaxWidth().testTag("protect_user_password"),
      )

      if (userPassword.isNotEmpty()) {
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text("Strength: ${strength.label}", style = MaterialTheme.typography.labelLarge, color = strengthColor)
            RollingNumber(
              value = entropyBits.toInt(),
              suffix = " bits",
              style = MaterialTheme.typography.labelMedium,
              color = strengthColor,
            )
          }
          LinearProgressIndicator(
            progress = { strength.scoreFraction },
            color = strengthColor,
            modifier = Modifier.fillMaxWidth().height(AppSpacing.xs).clip(AppShapes.pill),
          )
        }
      }

      OutlinedTextField(
        value = confirmPassword,
        onValueChange = { confirmPassword = it },
        label = { Text("Confirm user password") },
        singleLine = true,
        shape = AppShapes.input,
        isError = passwordsMismatch,
        supportingText =
          if (passwordsMismatch) {
            { Text("Passwords do not match.", color = MaterialTheme.colorScheme.error) }
          } else null,
        visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().testTag("protect_confirm_password"),
      )

      OutlinedTextField(
        value = ownerPassword,
        onValueChange = { ownerPassword = it },
        label = { Text("Owner / permissions password (optional)") },
        supportingText = { Text("Defaults to user password if left blank.") },
        singleLine = true,
        shape = AppShapes.input,
        visualTransformation = if (showPasswords) VisualTransformation.None else PasswordVisualTransformation(),
        modifier = Modifier.fillMaxWidth().testTag("protect_owner_password"),
      )
    }

    GlassCard(elevation = GlassElevation.FLAT) {
      SectionHeader(title = "Document permissions")
      SwitchRow("Allow printing", allowPrint, onCheckedChange = { allowPrint = it })
      SwitchRow("Allow copying text & images", allowCopy, onCheckedChange = { allowCopy = it })
      SwitchRow("Allow editing / assembling", allowEdit, onCheckedChange = { allowEdit = it })
      SwitchRow("Allow annotations & comments", allowAnnotate, onCheckedChange = { allowAnnotate = it })
      SwitchRow("Allow filling form fields", allowFillForms, onCheckedChange = { allowFillForms = it })
    }

    PrimaryButton(
      text = "Encrypt PDF (AES-256)",
      icon = Icons.Rounded.Lock,
      onClick = {
        viewModel.runProtect(
          userPassword = userPassword,
          ownerPassword = ownerPassword,
          permissions =
            PdfPermissionsSpec(
              allowPrint = allowPrint,
              allowCopy = allowCopy,
              allowEdit = allowEdit,
              allowAnnotate = allowAnnotate,
              allowFillForms = allowFillForms,
            ),
        )
      },
      enabled = canSubmit,
      modifier = Modifier.fillMaxWidth().testTag("execute_protect_button"),
    )
  }
}

// ---------------------------------------------------------------------------
// 2. Unlock PDF (decrypt & save unprotected copy with wrong-password shake)
// ---------------------------------------------------------------------------

@Composable
internal fun UnlockPdfOptionsUi(
  doc: LoadedSecurityDoc,
  unlockError: String?,
  viewModel: SecurityViewModel,
) {
  var password by remember { mutableStateOf("") }
  var showPassword by remember { mutableStateOf(false) }

  Column(
    modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState()),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    GlassCard(
      elevation = GlassElevation.FLAT,
      modifier = Modifier.fillMaxWidth().shakeOnError(unlockError),
    ) {
      SectionHeader(title = "Unlock PDF")
      Text(
        text = doc.displayName,
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
      )

      if (!doc.isEncrypted) {
        GlassCard(
          elevation = GlassElevation.FLAT,
          borderColor = MaterialTheme.colorScheme.secondary.copy(alpha = 0.35f),
          contentPadding = PaddingValues(AppSpacing.md),
        ) {
          Text(
            text = "This PDF does not require a user password to open. You can still enter an owner password to strip permissions.",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }

      if (!unlockError.isNullOrBlank()) {
        GlassCard(
          elevation = GlassElevation.FLAT,
          borderColor = MaterialTheme.colorScheme.error.copy(alpha = 0.55f),
          contentPadding = PaddingValues(AppSpacing.md),
          modifier = Modifier.fillMaxWidth().testTag("unlock_error_banner"),
        ) {
          Text(
            text = unlockError,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.error,
          )
        }
      }

      OutlinedTextField(
        value = password,
        onValueChange = { password = it },
        label = { Text("PDF password") },
        singleLine = true,
        shape = AppShapes.input,
        isError = !unlockError.isNullOrBlank(),
        visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
        trailingIcon = {
          IconButton(
            onClick = { showPassword = !showPassword },
            modifier = Modifier.size(AppSpacing.minTouchTarget),
          ) {
            Icon(
              imageVector = if (showPassword) Icons.Rounded.VisibilityOff else Icons.Rounded.Visibility,
              contentDescription = "Toggle password visibility",
            )
          }
        },
        modifier = Modifier.fillMaxWidth().testTag("unlock_password_input"),
      )
    }

    PrimaryButton(
      text = "Decrypt & save unlocked PDF",
      icon = Icons.Rounded.LockOpen,
      onClick = { viewModel.runUnlock(password) },
      enabled = password.isNotEmpty() || !doc.isEncrypted,
      modifier = Modifier.fillMaxWidth().testTag("execute_unlock_button"),
    )
  }
}
