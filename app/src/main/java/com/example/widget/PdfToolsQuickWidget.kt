package com.example.widget

import android.content.Context
import android.content.Intent
import androidx.compose.runtime.Composable
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.glance.GlanceId
import androidx.glance.GlanceModifier
import androidx.glance.GlanceTheme
import androidx.glance.action.clickable
import androidx.glance.appwidget.GlanceAppWidget
import androidx.glance.appwidget.GlanceAppWidgetReceiver
import androidx.glance.appwidget.action.actionStartActivity
import androidx.glance.appwidget.cornerRadius
import androidx.glance.appwidget.provideContent
import androidx.glance.background
import androidx.glance.layout.Alignment
import androidx.glance.layout.Column
import androidx.glance.layout.Row
import androidx.glance.layout.Spacer
import androidx.glance.layout.fillMaxSize
import androidx.glance.layout.fillMaxWidth
import androidx.glance.layout.height
import androidx.glance.layout.padding
import androidx.glance.layout.width
import androidx.glance.text.FontWeight
import androidx.glance.text.Text
import androidx.glance.text.TextStyle
import com.example.MainActivity
import com.pdftools.core.data.registry.ToolIds

class PdfToolsQuickWidget : GlanceAppWidget() {

  override suspend fun provideGlance(context: Context, id: GlanceId) {
    provideContent {
      GlanceTheme {
        QuickToolsWidgetContent(context)
      }
    }
  }

  @Composable
  private fun QuickToolsWidgetContent(context: Context) {
    Column(
      modifier = GlanceModifier
        .fillMaxSize()
        .background(GlanceTheme.colors.surface)
        .cornerRadius(20.dp)
        .padding(12.dp),
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = "PDF Tools",
        style = TextStyle(
          color = GlanceTheme.colors.onSurface,
          fontSize = 14.sp,
          fontWeight = FontWeight.Bold,
        ),
      )
      Spacer(GlanceModifier.height(8.dp))
      Row(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        WidgetToolTile(context, "Merge", ToolIds.MERGE_PDF, GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(8.dp))
        WidgetToolTile(context, "Scan", ToolIds.CAMERA_TO_PDF, GlanceModifier.defaultWeight())
      }
      Spacer(GlanceModifier.height(8.dp))
      Row(
        modifier = GlanceModifier.fillMaxWidth(),
        horizontalAlignment = Alignment.CenterHorizontally,
      ) {
        WidgetToolTile(context, "Compress", ToolIds.COMPRESS_PDF, GlanceModifier.defaultWeight())
        Spacer(GlanceModifier.width(8.dp))
        WidgetToolTile(context, "Sign", ToolIds.SIGN_PDF, GlanceModifier.defaultWeight())
      }
    }
  }

  @Composable
  private fun WidgetToolTile(
    context: Context,
    label: String,
    toolId: String,
    modifier: GlanceModifier,
  ) {
    val intent = Intent(context, MainActivity::class.java).apply {
      action = MainActivity.ACTION_LAUNCH_TOOL
      putExtra(MainActivity.EXTRA_LAUNCH_TOOL_ID, toolId)
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
    }
    Column(
      modifier = modifier
        .background(GlanceTheme.colors.primaryContainer)
        .cornerRadius(14.dp)
        .clickable(actionStartActivity(intent))
        .padding(horizontal = 10.dp, vertical = 10.dp),
      horizontalAlignment = Alignment.CenterHorizontally,
      verticalAlignment = Alignment.CenterVertically,
    ) {
      Text(
        text = label,
        style = TextStyle(
          color = GlanceTheme.colors.onPrimaryContainer,
          fontSize = 13.sp,
          fontWeight = FontWeight.Medium,
        ),
        maxLines = 1,
      )
    }
  }
}

class PdfToolsWidgetReceiver : GlanceAppWidgetReceiver() {
  override val glanceAppWidget: GlanceAppWidget = PdfToolsQuickWidget()
}
