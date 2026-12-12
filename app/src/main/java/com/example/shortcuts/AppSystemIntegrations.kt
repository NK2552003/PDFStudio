package com.example.shortcuts

import android.annotation.SuppressLint
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import android.service.quicksettings.Tile
import android.service.quicksettings.TileService
import androidx.core.content.pm.ShortcutInfoCompat
import androidx.core.content.pm.ShortcutManagerCompat
import androidx.core.graphics.drawable.IconCompat
import com.example.MainActivity
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry

/**
 * Quick Settings Tile opening Scan to PDF directly from the Android notification shade.
 */
class ScanToPdfTileService : TileService() {

  override fun onStartListening() {
    super.onStartListening()
    qsTile?.apply {
      state = Tile.STATE_INACTIVE
      label = "Scan to PDF"
      updateTile()
    }
  }

  @SuppressLint("StartActivityAndCollapseDeprecated")
  override fun onClick() {
    super.onClick()
    val intent = Intent(this, MainActivity::class.java).apply {
      action = MainActivity.ACTION_LAUNCH_TOOL
      putExtra(MainActivity.EXTRA_LAUNCH_TOOL_ID, ToolIds.CAMERA_TO_PDF)
      addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP)
    }
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
      val pending = PendingIntent.getActivity(
        this,
        701,
        intent,
        PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
      )
      startActivityAndCollapse(pending)
    } else {
      @Suppress("DEPRECATION")
      startActivityAndCollapse(intent)
    }
  }
}

/**
 * Maintains up to 2 dynamic launcher shortcuts reflecting the user's most-used tools
 * (excluding the 4 static shortcuts: Merge, Scan, Compress, Sign).
 */
object DynamicShortcutManager {
  private val STATIC_SHORTCUT_TOOL_IDS = setOf(
    ToolIds.MERGE_PDF,
    ToolIds.CAMERA_TO_PDF,
    ToolIds.COMPRESS_PDF,
    ToolIds.SIGN_PDF,
  )

  fun refreshDynamicShortcuts(
    context: Context,
    usageCounts: Map<String, Int>,
    favorites: Set<String>,
  ) {
    runCatching {
      val topTools = ToolRegistry().buildFrequentlyUsedTools(favorites, usageCounts)
        .filter { it.id !in STATIC_SHORTCUT_TOOL_IDS && it.implemented }
        .take(2)

      val shortcuts = topTools.mapIndexed { idx, tool ->
        val label = tool.id
          .split('_')
          .joinToString(" ") { part ->
            if (part.equals("pdf", ignoreCase = true) || part.equals("ocr", ignoreCase = true)) {
              part.uppercase()
            } else {
              part.replaceFirstChar { it.uppercase() }
            }
          }
        val intent = Intent(context, MainActivity::class.java).apply {
          action = MainActivity.ACTION_LAUNCH_TOOL
          putExtra(MainActivity.EXTRA_LAUNCH_TOOL_ID, tool.id)
        }
        ShortcutInfoCompat.Builder(context, "dynamic_tool_${tool.id}")
          .setShortLabel(label.take(18))
          .setLongLabel(label)
          .setIcon(IconCompat.createWithResource(context, android.R.drawable.ic_menu_edit))
          .setIntent(intent)
          .setRank(idx)
          .build()
      }

      ShortcutManagerCompat.setDynamicShortcuts(context, shortcuts)
    }
  }
}
