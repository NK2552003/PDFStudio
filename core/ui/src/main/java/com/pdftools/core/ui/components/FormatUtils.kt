package com.pdftools.core.ui.components

import java.text.DecimalFormat
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

fun formatFileSize(bytes: Long): String {
  if (bytes <= 0L) return "0 B"
  val units = arrayOf("B", "KB", "MB", "GB")
  val digitGroups = (Math.log10(bytes.toDouble()) / Math.log10(1024.0)).toInt().coerceIn(0, 3)
  val value = bytes / Math.pow(1024.0, digitGroups.toDouble())
  return "${DecimalFormat("#,##0.#").format(value)} ${units[digitGroups]}"
}

fun formatTimestamp(millis: Long): String {
  val formatter = SimpleDateFormat("dd MMM, HH:mm", Locale.getDefault())
  return formatter.format(Date(millis))
}
