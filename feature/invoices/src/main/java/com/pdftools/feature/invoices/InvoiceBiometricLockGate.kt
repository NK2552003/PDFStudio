package com.pdftools.feature.invoices

import android.content.Context
import android.content.ContextWrapper
import androidx.biometric.BiometricManager
import androidx.biometric.BiometricPrompt
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Fingerprint
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.style.TextAlign
import androidx.core.content.ContextCompat
import androidx.fragment.app.FragmentActivity
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.components.PrimaryButton
import com.pdftools.core.ui.components.ScreenScaffold
import com.pdftools.core.ui.components.TonalButton
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation

/**
 * Optional biometric / device-credential lock gate protecting the offline Invoice Vault.
 * When disabled in preferences, renders [content] immediately with zero friction.
 */
@Composable
fun InvoiceBiometricLockGate(
  lockEnabled: Boolean,
  onNavigateBack: () -> Unit,
  content: @Composable () -> Unit,
) {
  if (!lockEnabled) {
    content()
    return
  }

  val context = LocalContext.current
  var unlocked by rememberSaveable { mutableStateOf(false) }
  var statusMessage by remember { mutableStateOf<String?>(null) }

  fun launchPrompt() {
    val activity = context.findFragmentActivity()
    if (activity == null) {
      statusMessage = "Biometric prompt unavailable in this window."
      return
    }
    val authenticators = BiometricManager.Authenticators.BIOMETRIC_STRONG or BiometricManager.Authenticators.DEVICE_CREDENTIAL
    val canAuth = BiometricManager.from(context).canAuthenticate(authenticators)
    if (canAuth != BiometricManager.BIOMETRIC_SUCCESS) {
      statusMessage = "No screen lock or biometric enrolled on this device — unlocking."
      unlocked = true
      return
    }
    val executor = ContextCompat.getMainExecutor(context)
    val prompt = BiometricPrompt(
      activity,
      executor,
      object : BiometricPrompt.AuthenticationCallback() {
        override fun onAuthenticationSucceeded(result: BiometricPrompt.AuthenticationResult) {
          unlocked = true
          statusMessage = null
        }

        override fun onAuthenticationError(errorCode: Int, errString: CharSequence) {
          statusMessage = errString.toString()
        }

        override fun onAuthenticationFailed() {
          statusMessage = "Authentication not recognized. Try again."
        }
      },
    )
    val info = BiometricPrompt.PromptInfo.Builder()
      .setTitle("Unlock Invoices")
      .setSubtitle("Verify your identity to access stored invoices and client profiles")
      .setAllowedAuthenticators(authenticators)
      .build()
    prompt.authenticate(info)
  }

  LaunchedEffect(lockEnabled) {
    if (lockEnabled && !unlocked) {
      launchPrompt()
    }
  }

  if (unlocked) {
    content()
  } else {
    ScreenScaffold(
      title = "Invoice Vault Locked",
      onNavigateBack = onNavigateBack,
    ) { padding, horizontalPadding ->
      Column(
        modifier = Modifier
          .fillMaxSize()
          .padding(padding)
          .padding(horizontal = horizontalPadding),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        GlassCard(
          elevation = GlassElevation.RAISED,
          modifier = Modifier.fillMaxWidth(),
        ) {
          Column(
            modifier = Modifier.fillMaxWidth(),
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.spacedBy(AppSpacing.md),
          ) {
            Icon(
              imageVector = Icons.Rounded.Lock,
              contentDescription = "Locked invoices",
              tint = MaterialTheme.colorScheme.primary,
              modifier = Modifier.size(AppSpacing.glyphMd),
            )
            Text(
              text = "Protected Offline Invoice Vault",
              style = MaterialTheme.typography.titleLarge,
              color = MaterialTheme.colorScheme.onSurface,
              textAlign = TextAlign.Center,
            )
            Text(
              text = statusMessage ?: "All client records, tax IDs, and invoices stay strictly on this device.",
              style = MaterialTheme.typography.bodyMedium,
              color = MaterialTheme.colorScheme.onSurfaceVariant,
              textAlign = TextAlign.Center,
            )
            PrimaryButton(
              text = "Unlock with Biometrics",
              icon = Icons.Rounded.Fingerprint,
              onClick = { launchPrompt() },
              modifier = Modifier.fillMaxWidth().testTag("unlock_invoice_vault_button"),
            )
            TonalButton(
              text = "Go Back",
              onClick = onNavigateBack,
              modifier = Modifier.fillMaxWidth(),
            )
          }
        }
      }
    }
  }
}

private tailrec fun Context.findFragmentActivity(): FragmentActivity? =
  when (this) {
    is FragmentActivity -> this
    is ContextWrapper -> baseContext.findFragmentActivity()
    else -> null
  }
