package com.pdftools.feature.home

import androidx.annotation.StringRes
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Translate
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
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
import com.pdftools.core.data.model.AppLanguage
import com.pdftools.core.ui.R
import com.pdftools.core.ui.components.AppChip
import com.pdftools.core.ui.components.GlassCard
import com.pdftools.core.ui.theme.AppShapes
import com.pdftools.core.ui.theme.AppSpacing
import com.pdftools.core.ui.theme.GlassElevation
import com.pdftools.core.ui.theme.LocalIsDarkTheme

private data class FooterLinkSpec(
  val key: String,
  @StringRes val labelRes: Int,
  @StringRes val bodyRes: Int,
)

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun HomeFooterSection(
  selectedLanguage: AppLanguage,
  onSelectLanguage: (AppLanguage) -> Unit,
  modifier: Modifier = Modifier,
) {
  val isDark = LocalIsDarkTheme.current
  val footerLinks = remember {
    listOf(
      FooterLinkSpec("about", R.string.footer_about, R.string.footer_about_body),
      FooterLinkSpec("faq", R.string.footer_faq, R.string.footer_faq_body),
      FooterLinkSpec("help", R.string.footer_help, R.string.footer_help_body),
      FooterLinkSpec("contact", R.string.footer_contact, R.string.footer_contact_body),
      FooterLinkSpec("legal", R.string.footer_legal, R.string.footer_legal_body),
      FooterLinkSpec("terms", R.string.footer_terms, R.string.footer_terms_body),
      FooterLinkSpec("privacy", R.string.footer_privacy, R.string.footer_privacy_body),
    )
  }

  var activeDialog by remember { mutableStateOf<FooterLinkSpec?>(null) }

  Column(
    modifier = modifier.fillMaxWidth().padding(top = AppSpacing.xl, bottom = AppSpacing.huge + AppSpacing.xl),
    verticalArrangement = Arrangement.spacedBy(AppSpacing.lg),
  ) {
    // Tip GlassCard
    GlassCard(
      elevation = GlassElevation.RAISED,
      borderColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
      modifier = Modifier.fillMaxWidth().testTag("home_tip_card"),
    ) {
      Row(
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.md),
        verticalAlignment = Alignment.Top,
      ) {
        Icon(
          imageVector = Icons.Rounded.Lightbulb,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.primary,
          modifier = Modifier.size(AppSpacing.iconLg),
        )
        Column(verticalArrangement = Arrangement.spacedBy(AppSpacing.xs)) {
          Text(
            text = stringResource(R.string.tip_card_title),
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurface,
          )
          Text(
            text = stringResource(R.string.tip_card_body),
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    HorizontalDivider(color = MaterialTheme.colorScheme.outlineVariant)

    // Language Selector
    Row(
      modifier = Modifier.fillMaxWidth(),
      verticalAlignment = Alignment.CenterVertically,
      horizontalArrangement = Arrangement.SpaceBetween,
    ) {
      Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm),
      ) {
        Icon(
          imageVector = Icons.Rounded.Translate,
          contentDescription = null,
          tint = MaterialTheme.colorScheme.onSurfaceVariant,
          modifier = Modifier.size(AppSpacing.iconMd),
        )
        Text(
          text = stringResource(R.string.footer_language),
          style = MaterialTheme.typography.labelLarge,
          color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
      }
      Row(horizontalArrangement = Arrangement.spacedBy(AppSpacing.sm)) {
        AppLanguage.entries.forEach { lang ->
          AppChip(
            label = lang.nativeLabel,
            selected = lang == selectedLanguage,
            onClick = { onSelectLanguage(lang) },
            modifier = Modifier.testTag("footer_lang_${lang.tag}"),
          )
        }
      }
    }

    // Footer Links
    FlowRow(
      modifier = Modifier.fillMaxWidth(),
      horizontalArrangement = Arrangement.spacedBy(AppSpacing.xs),
      verticalArrangement = Arrangement.spacedBy(AppSpacing.xs),
    ) {
      footerLinks.forEach { link ->
        TextButton(
          onClick = { activeDialog = link },
          modifier = Modifier.testTag("footer_link_${link.key}"),
        ) {
          Text(
            text = stringResource(link.labelRes),
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
          )
        }
      }
    }

    Spacer(modifier = Modifier.height(AppSpacing.xs))
  }

  activeDialog?.let { spec ->
    AlertDialog(
      onDismissRequest = { activeDialog = null },
      shape = AppShapes.dialog,
      containerColor =
        MaterialTheme.colorScheme.surfaceContainerHigh.copy(
          alpha = if (isDark) GlassElevation.FLOATING.darkGlassAlpha else GlassElevation.FLOATING.lightGlassAlpha,
        ),
      title = { Text(text = stringResource(spec.labelRes), style = MaterialTheme.typography.headlineSmall) },
      text = {
        Text(
          text = stringResource(spec.bodyRes),
          style = MaterialTheme.typography.bodyMedium,
        )
      },
      confirmButton = {
        TextButton(onClick = { activeDialog = null }) {
          Text(text = stringResource(R.string.action_close))
        }
      },
    )
  }
}
