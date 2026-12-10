package com.pdftools.core.pdf

import android.content.Context
import android.net.Uri
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class PickedDocument(
  val uri: Uri,
  val displayName: String,
  val sizeBytes: Long,
  val mimeType: String,
)

data class ToolExecutionProgress(
  val fraction: Float,
  val statusMessage: String,
)

sealed interface ToolExecutionResult {
  data class Success(
    val outputFiles: List<File>,
    val primaryMimeType: String = "application/pdf",
    val summary: String = "",
    val beforeSizeBytes: Long = 0L,
    val afterSizeBytes: Long = 0L,
  ) : ToolExecutionResult

  data class Error(
    val message: String,
    val cause: Throwable? = null,
    val isPasswordError: Boolean = false,
    val isCorruptedFile: Boolean = false,
    val isOutOfMemory: Boolean = false,
  ) : ToolExecutionResult
}

/**
 * Contract implemented by each tool's processing engine across Phases 2–8.
 */
interface ToolHandler {
  val toolId: String

  suspend fun execute(
    inputs: List<PickedDocument>,
    options: Map<String, Any?>,
    onProgress: suspend (ToolExecutionProgress) -> Unit,
  ): ToolExecutionResult
}

/**
 * Storage Access Framework & temp-directory manager ensuring low-memory streaming
 * and automatic cleanup of temporary files.
 */
@Singleton
class PdfWorkspaceManager @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  val tempDir: File
    get() = File(context.cacheDir, "pdf_temp").apply { mkdirs() }

  val outputDir: File
    get() = File(context.filesDir, "outputs").apply { mkdirs() }

  fun inspectUri(uri: Uri): PickedDocument {
    var name = "document.pdf"
    var size = 0L
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
      val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
      val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
      if (cursor.moveToFirst()) {
        if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
        if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
      }
    }
    return PickedDocument(uri = uri, displayName = name, sizeBytes = size, mimeType = mime)
  }

  suspend fun copyUriToTempFile(uri: Uri, prefix: String = "in_", extension: String = ".pdf"): File =
    withContext(Dispatchers.IO) {
      val dest = File.createTempFile(prefix, extension, tempDir)
      context.contentResolver.openInputStream(uri)?.use { input ->
        dest.outputStream().use { output -> streamCopy(input, output) }
      } ?: error("Unable to open input stream for selected file")
      dest
    }

  suspend fun saveFileToSafUri(sourceFile: File, targetUri: Uri) =
    withContext(Dispatchers.IO) {
      sourceFile.inputStream().use { input ->
        context.contentResolver.openOutputStream(targetUri)?.use { output ->
          streamCopy(input, output)
        } ?: error("Unable to open output stream for destination")
      }
    }

  fun createOutputFile(baseName: String, extension: String = "pdf"): File {
    val sanitized = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "output" }
    val cleanExt = extension.trimStart('.')
    var candidate = File(outputDir, "$sanitized.$cleanExt")
    var counter = 1
    while (candidate.exists()) {
      candidate = File(outputDir, "${sanitized}_$counter.$cleanExt")
      counter++
    }
    return candidate
  }

  suspend fun clearTempFiles(): Long =
    withContext(Dispatchers.IO) {
      var freed = 0L
      tempDir.listFiles()?.forEach { file ->
        freed += file.length()
        file.deleteRecursively()
      }
      freed
    }

  fun calculateStorageBytes(): Pair<Long, Long> {
    val tempBytes = tempDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    val outputBytes = outputDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    return tempBytes to outputBytes
  }

  private fun streamCopy(input: InputStream, output: OutputStream) {
    val buffer = ByteArray(64 * 1024)
    var read: Int
    while (input.read(buffer).also { read = it } != -1) {
      output.write(buffer, 0, read)
    }
    output.flush()
  }
}
