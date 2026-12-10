package com.pdftools.core.pdf

import android.content.Context
import android.os.Build
import java.io.File
import java.io.PrintWriter
import java.io.StringWriter
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Privacy-preserving local crash reporter.
 * Never logs document contents, filenames, URIs, or user personal data.
 * Only writes sanitized stack traces locally when the user explicitly opts in.
 */
class GlobalCrashHandler(
  private val context: Context,
  private val isOptInProvider: () -> Boolean,
  private val previousHandler: Thread.UncaughtExceptionHandler?,
) : Thread.UncaughtExceptionHandler {

  override fun uncaughtException(thread: Thread, throwable: Throwable) {
    if (isOptInProvider()) {
      runCatching { writeSanitizedCrashReport(thread.name, throwable) }
    }
    previousHandler?.uncaughtException(thread, throwable)
  }

  private fun writeSanitizedCrashReport(threadName: String, throwable: Throwable) {
    val dir = crashDir(context)
    val timestamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    val file = File(dir, "crash_$timestamp.txt")
    val sw = StringWriter()
    throwable.printStackTrace(PrintWriter(sw))
    val sanitizedStack = sanitizeText(sw.toString())
    val report = buildString {
      appendLine("PDF Tools Sanitized Crash Report")
      appendLine("Timestamp: $timestamp")
      appendLine("Android SDK: ${Build.VERSION.SDK_INT} (${Build.VERSION.RELEASE})")
      appendLine("ABI: ${Build.SUPPORTED_ABIS.firstOrNull().orEmpty()}")
      appendLine("Thread: $threadName")
      appendLine("---")
      appendLine(sanitizedStack)
    }
    file.writeText(report)
    // Keep only the 5 most recent reports
    dir.listFiles()?.sortedByDescending { it.lastModified() }?.drop(5)?.forEach { it.delete() }
  }

  companion object {
    private val PATH_REGEX = Regex("(/[a-zA-Z0-9._-]+)+\\.(pdf|docx|xlsx|pptx|jpg|png|txt|json|p12|pfx)", RegexOption.IGNORE_CASE)
    private val CONTENT_URI_REGEX = Regex("content://[^\\s]+")

    fun install(context: Context, isOptInProvider: () -> Boolean) {
      val current = Thread.getDefaultUncaughtExceptionHandler()
      if (current is GlobalCrashHandler) return
      Thread.setDefaultUncaughtExceptionHandler(
        GlobalCrashHandler(context.applicationContext, isOptInProvider, current)
      )
    }

    fun crashDir(context: Context): File =
      File(context.noBackupFilesDir, "crash_reports").apply { mkdirs() }

    fun sanitizeText(raw: String): String =
      raw.replace(CONTENT_URI_REGEX, "content://<redacted>")
        .replace(PATH_REGEX, "<redacted-file>")

    fun readLatestCrashSummary(context: Context): String? {
      val latest = crashDir(context).listFiles()?.maxByOrNull { it.lastModified() } ?: return null
      return runCatching { latest.readText().take(4000) }.getOrNull()
    }

    fun clearCrashReports(context: Context) {
      crashDir(context).listFiles()?.forEach { it.delete() }
    }
  }
}
