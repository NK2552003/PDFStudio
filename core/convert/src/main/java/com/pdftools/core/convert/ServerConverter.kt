package com.pdftools.core.convert

import android.net.Uri
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.pdf.PdfWorkspaceManager
import java.io.File

/**
 * Converter implementation backed by the optional self-hosted `/v1` conversion server.
 * Used by ConverterRegistry for SERVER-only tools (PUB, PS, OFD), opt-in "High quality (server)",
 * and "Retry with server" fallback after an on-device failure.
 */
class ServerConverter(
  override val id: String,
  override val inputTypes: Set<MimeType>,
  override val output: MimeType,
  override val fidelityNote: String? = null,
  private val client: ServerConversionClient,
  private val workspaceManager: PdfWorkspaceManager? = null,
) : Converter {
  override val engine: ConverterEngine = ConverterEngine.SERVER

  override suspend fun convert(
    input: Uri,
    options: ConvertOptions,
    progress: (Float) -> Unit,
  ): Result<Uri> {
    val wm = workspaceManager
    val tempOutDir = wm?.outputDir ?: File(System.getProperty("java.io.tmpdir") ?: "/tmp")
    tempOutDir.mkdirs()

    val isFileUri = input.scheme.equals("file", ignoreCase = true)
    val directFile = if (isFileUri && !input.path.isNullOrBlank()) File(input.path!!) else null
    val inspected = if (directFile == null && wm != null) {
      runCatching { wm.inspectUri(input) }.getOrNull()
    } else null

    val displayName =
      directFile?.name
        ?: inspected?.displayName
        ?: "document.${inputTypes.firstOrNull()?.extension ?: "bin"}"
    val contentLen = directFile?.length() ?: inspected?.sizeBytes ?: -1L
    val outExt = output.extension
    val stem = displayName.substringBeforeLast('.').ifBlank { "converted" }
    val outFile = File(tempOutDir, "${stem}_server_${System.currentTimeMillis()}.$outExt")

    val res =
      client.convertViaServer(
        serverBaseUrl = options.serverBaseUrl,
        apiToken = options.serverApiToken,
        toolId = id,
        inputFile = directFile,
        inputUri = if (directFile == null) input else null,
        displayName = displayName,
        contentLength = contentLen,
        outputFile = outFile,
        certPinSha256 = options.serverCertPinSha256,
        waitForWifiOver20Mb = options.waitForWifiOver20Mb,
        existingJobId = options.existingServerJobId,
        onProgress = { frac, _ -> progress(frac) },
      )

    return res.map { Uri.fromFile(it) }
  }
}
