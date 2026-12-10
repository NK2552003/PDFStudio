package com.pdftools.core.pdf

import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Handles Storage Access Framework (SAF) document writing, FileProvider sharing/opening URIs,
 * and streaming ZIP creation for multi-file outputs.
 */
@Singleton
class OutputWriter @Inject constructor(
  @ApplicationContext private val context: Context,
  private val workspaceManager: PdfWorkspaceManager,
) {
  val fileProviderAuthority: String
    get() = "${context.packageName}.fileprovider"

  fun getShareUri(file: File): Uri =
    FileProvider.getUriForFile(context, fileProviderAuthority, file)

  suspend fun saveToSafUri(sourceFile: File, targetUri: Uri): Result<Unit> =
    withContext(Dispatchers.IO) {
      runCatching {
        workspaceManager.saveFileToSafUri(sourceFile, targetUri)
      }
    }

  fun createShareIntent(file: File, mimeType: String): Intent {
    val uri = getShareUri(file)
    return Intent(Intent.ACTION_SEND).apply {
      type = mimeType
      putExtra(Intent.EXTRA_STREAM, uri)
      putExtra(Intent.EXTRA_SUBJECT, file.name)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
  }

  fun createOpenIntent(file: File, mimeType: String): Intent {
    val uri = getShareUri(file)
    return Intent(Intent.ACTION_VIEW).apply {
      setDataAndType(uri, mimeType)
      addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
    }
  }

  companion object {
    /**
     * Pure-JVM streaming ZIP helper so use-cases can bundle multi-file outputs without Android deps.
     */
    fun zipFiles(files: List<File>, destinationZip: File): File {
      destinationZip.parentFile?.mkdirs()
      val seenNames = mutableSetOf<String>()
      ZipOutputStream(BufferedOutputStream(FileOutputStream(destinationZip))).use { zos ->
        val buffer = ByteArray(64 * 1024)
        for (file in files) {
          if (!file.exists()) continue
          var entryName = file.name
          var dup = 1
          while (!seenNames.add(entryName)) {
            val dot = file.name.lastIndexOf('.')
            entryName =
              if (dot > 0) "${file.name.substring(0, dot)}_$dup${file.name.substring(dot)}"
              else "${file.name}_$dup"
            dup++
          }
          zos.putNextEntry(ZipEntry(entryName))
          file.inputStream().use { input ->
            var read: Int
            while (input.read(buffer).also { read = it } != -1) {
              zos.write(buffer, 0, read)
            }
          }
          zos.closeEntry()
        }
      }
      return destinationZip
    }
  }
}
