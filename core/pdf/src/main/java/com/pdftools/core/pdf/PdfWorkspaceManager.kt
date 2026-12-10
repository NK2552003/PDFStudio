package com.pdftools.core.pdf

import android.content.Context
import android.net.Uri
import android.os.StatFs
import android.provider.OpenableColumns
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.io.IOException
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
    val isDiskFull: Boolean = false,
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
 * Storage Access Framework & temp-directory manager ensuring low-memory streaming,
 * private noBackupFilesDir scratch storage, and automatic cleanup of temporary files.
 */
@Singleton
class PdfWorkspaceManager @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  /** Private temp dir excluded from cloud backup. */
  val tempDir: File
    get() = File(context.noBackupFilesDir, "pdf_temp").apply { mkdirs() }

  /** Legacy cache temp dir cleaned alongside [tempDir]. */
  val legacyCacheTempDir: File
    get() = File(context.cacheDir, "pdf_temp")

  val outputDir: File
    get() = File(context.filesDir, "outputs").apply { mkdirs() }

  /** Dedicated app library directory for PDF Printer & Camera Scanner documents. */
  val libraryDir: File
    get() = File(context.filesDir, "library").apply { mkdirs() }

  /** Directory for files staged via FileProvider for sharing. */
  val sharedDir: File
    get() = File(context.cacheDir, "shared").apply { mkdirs() }

  fun inspectUri(uri: Uri): PickedDocument {
    var name = "document.pdf"
    var size = 0L
    val mime = context.contentResolver.getType(uri) ?: "application/octet-stream"
    runCatching {
      context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val nameIndex = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        val sizeIndex = cursor.getColumnIndex(OpenableColumns.SIZE)
        if (cursor.moveToFirst()) {
          if (nameIndex >= 0) name = cursor.getString(nameIndex) ?: name
          if (sizeIndex >= 0 && !cursor.isNull(sizeIndex)) size = cursor.getLong(sizeIndex)
        }
      }
    }
    return PickedDocument(uri = uri, displayName = name, sizeBytes = size, mimeType = mime)
  }

  /**
   * Verifies available internal storage space before large operations.
   * Throws [IOException] with a clear message if free space is critically low.
   */
  fun ensureDiskSpaceAvailable(requiredBytes: Long = 16L * 1024L * 1024L) {
    val stat = runCatching { StatFs(context.filesDir.absolutePath) }.getOrNull() ?: return
    val available = stat.availableBytes
    if (available < requiredBytes) {
      throw IOException("ENOSPC: Not enough free storage space to complete this operation.")
    }
  }

  suspend fun copyUriToTempFile(uri: Uri, prefix: String = "in_", extension: String = ".pdf"): File =
    withContext(Dispatchers.IO) {
      ensureDiskSpaceAvailable(8L * 1024L * 1024L)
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

  fun createLibraryFile(baseName: String, extension: String = "pdf"): File {
    val sanitized = baseName.replace(Regex("[^a-zA-Z0-9._-]"), "_").ifBlank { "printed_document" }
    val cleanExt = extension.trimStart('.')
    var candidate = File(libraryDir, "$sanitized.$cleanExt")
    var counter = 1
    while (candidate.exists()) {
      candidate = File(libraryDir, "${sanitized}_$counter.$cleanExt")
      counter++
    }
    return candidate
  }

  /**
   * Ensures a file is inside one of the FileProvider-exported paths (outputs, library, or shared).
   */
  suspend fun ensureShareableFile(sourceFile: File): File =
    withContext(Dispatchers.IO) {
      val canonical = sourceFile.canonicalPath
      if (canonical.startsWith(outputDir.canonicalPath) ||
        canonical.startsWith(libraryDir.canonicalPath) ||
        canonical.startsWith(sharedDir.canonicalPath)
      ) {
        return@withContext sourceFile
      }
      val target = File(sharedDir, sourceFile.name)
      sourceFile.inputStream().use { input ->
        target.outputStream().use { output -> streamCopy(input, output) }
      }
      target
    }

  suspend fun clearTempFiles(): Long =
    withContext(Dispatchers.IO) {
      var freed = 0L
      listOf(tempDir, legacyCacheTempDir, sharedDir).forEach { dir ->
        if (dir.exists()) {
          dir.listFiles()?.forEach { file ->
            freed += file.walkTopDown().filter { it.isFile }.sumOf { it.length() }
            file.deleteRecursively()
          }
        }
      }
      freed
    }

  fun calculateStorageBytes(): Pair<Long, Long> {
    val tempBytes =
      tempDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } +
        (if (legacyCacheTempDir.exists()) legacyCacheTempDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } else 0L) +
        sharedDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
    val outputBytes =
      outputDir.walkTopDown().filter { it.isFile }.sumOf { it.length() } +
        libraryDir.walkTopDown().filter { it.isFile }.sumOf { it.length() }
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
