package com.pdftools.core.convert

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.Uri
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import okhttp3.CertificatePinner
import okhttp3.HttpUrl.Companion.toHttpUrlOrNull
import okhttp3.MediaType
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.longOrNull
import okio.BufferedSink
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.io.InputStream
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.min

data class ServerUrlValidation(
  val normalizedBaseUrl: String,
  val host: String,
  val isHttps: Boolean,
  val isLocalNetwork: Boolean,
  val warning: String? = null,
)

data class ServerCapabilitiesInfo(
  val serverVersion: String,
  val authRequired: Boolean,
  val operations: List<String>,
  val maxUploadBytes: Long,
  val maxPages: Int,
  val jobTimeoutSeconds: Int,
  val jobTtlSeconds: Int,
  val maxConcurrency: Int,
) {
  fun formatHumanSummary(): String {
    val maxMb = (maxUploadBytes / (1024L * 1024L)).coerceAtLeast(1L)
    return "Connected (v$serverVersion) • ${operations.size} operations • " +
      "Max ${maxMb} MB, $maxPages pages, ${jobTimeoutSeconds}s timeout"
  }
}

data class ServerConversionOutcome(
  val jobId: String,
  val outputFile: File,
  val serverHost: String,
)

sealed class ServerConversionError(
  message: String,
  val httpStatus: Int? = null,
  val serverErrorCode: String? = null,
  cause: Throwable? = null,
) : ConversionError(message, cause) {
  class InsecureUrl(reason: String) : ServerConversionError(reason)
  class Unauthorized(reason: String) : ServerConversionError(reason, httpStatus = 401, serverErrorCode = "AUTH_INVALID")
  class PayloadTooLarge(reason: String) : ServerConversionError(reason, httpStatus = 413, serverErrorCode = "FILE_TOO_LARGE")
  class RateLimited(val retryAfterSeconds: Int, reason: String) :
    ServerConversionError(reason, httpStatus = 429, serverErrorCode = "RATE_LIMITED")
  class RejectedInput(status: Int, code: String?, reason: String) :
    ServerConversionError(reason, httpStatus = status, serverErrorCode = code)
  class ServerFailure(status: Int, code: String?, reason: String) :
    ServerConversionError(reason, httpStatus = status, serverErrorCode = code)
  class NetworkUnavailable(reason: String) : ServerConversionError(reason)
  class WaitingForWifi(val fileSizeBytes: Long) :
    ServerConversionError(
      "File is over 20 MB (${fileSizeBytes / (1024 * 1024)} MB). Waiting for Wi-Fi per your Settings."
    )
  class TimedOut(reason: String) : ServerConversionError(reason, serverErrorCode = "CONVERSION_TIMEOUT")
}

/**
 * Full Phase 9 HTTP client for the self-hosted `/v1` conversion server.
 * Supports streaming uploads from ContentResolver or File with progress,
 * bearer token auth, optional SHA-256 certificate pinning, exponential backoff retry,
 * resumable job polling, HTTP Range download resume, and DELETE cancellation.
 */
@Singleton
class ServerConversionClient(
  private val appContext: Context? = null,
  private val baseClient: OkHttpClient = defaultOkHttpClient(),
  private val pollIntervalMs: Long = 500L,
  private val maxPollDurationMs: Long = 180_000L,
  private val maxNetworkRetries: Int = 3,
  private val baseRetryDelayMs: Long = 350L,
) {
  @Inject
  constructor(@ApplicationContext context: Context) : this(appContext = context)

  companion object {
    const val WIFI_THRESHOLD_BYTES: Long = 20L * 1024L * 1024L

    fun defaultOkHttpClient(): OkHttpClient =
      OkHttpClient.Builder()
        .connectTimeout(20, TimeUnit.SECONDS)
        .readTimeout(90, TimeUnit.SECONDS)
        .writeTimeout(120, TimeUnit.SECONDS)
        .retryOnConnectionFailure(true)
        .build()

    /**
     * Enforces HTTPS for all public hosts. Permits cleartext HTTP only for local/LAN hosts
     * (localhost, 127.0.0.1, ::1, RFC1918 10/8, 172.16/12, 192.168/16, *.local) with a warning.
     */
    fun validateServerUrl(rawUrl: String): Result<ServerUrlValidation> {
      val trimmed = rawUrl.trim().trimEnd('/')
      if (trimmed.isBlank()) {
        return Result.failure(
          ConversionError.EngineUnavailable(
            engine = ConverterEngine.SERVER,
            reason = "No conversion server URL configured. Set it in Settings > Conversion server.",
          )
        )
      }
      val parsed = trimmed.toHttpUrlOrNull()
        ?: return Result.failure(
          ServerConversionError.InsecureUrl("Invalid server URL. Use https://convert.yourdomain.com")
        )
      val host = parsed.host.lowercase()
      val isHttps = parsed.isHttps
      val isLocal = isLocalOrLanHost(host)

      if (!isHttps && !isLocal) {
        return Result.failure(
          ServerConversionError.InsecureUrl(
            "HTTPS is required for public servers. Plain HTTP is allowed only on local network addresses."
          )
        )
      }
      val warning =
        if (!isHttps && isLocal) {
          "Unencrypted HTTP on local network ($host). Use HTTPS with Caddy for untrusted Wi-Fi."
        } else {
          null
        }
      return Result.success(
        ServerUrlValidation(
          normalizedBaseUrl = trimmed,
          host = host,
          isHttps = isHttps,
          isLocalNetwork = isLocal,
          warning = warning,
        )
      )
    }

    fun isLocalOrLanHost(host: String): Boolean {
      val h = host.trim().lowercase().removePrefix("[").removeSuffix("]")
      if (h == "localhost" || h == "127.0.0.1" || h == "::1" || h.endsWith(".local") || h.endsWith(".lan")) {
        return true
      }
      val octets = h.split('.')
      if (octets.size == 4) {
        val a = octets[0].toIntOrNull() ?: return false
        val b = octets[1].toIntOrNull() ?: return false
        val c = octets[2].toIntOrNull() ?: return false
        val d = octets[3].toIntOrNull() ?: return false
        if (listOf(a, b, c, d).any { it !in 0..255 }) return false
        if (a == 10 || a == 127) return true
        if (a == 192 && b == 168) return true
        if (a == 172 && b in 16..31) return true
        if (a == 100 && b in 64..127) return true // Tailscale / CGNAT
      }
      return false
    }

    fun mapToolToServerOperation(toolId: String, sourceExtension: String): String =
      when (toolId) {
        ToolIds.PS_TO_PDF -> "ps_to_pdf"
        ToolIds.OFD_TO_PDF -> "ofd_to_pdf"
        ToolIds.PUB_TO_PDF, ToolIds.PUBLISHER_TO_PDF,
        ToolIds.WORD_TO_PDF, ToolIds.DOCX_TO_PDF, ToolIds.DOC_TO_PDF,
        ToolIds.EXCEL_TO_PDF, ToolIds.XLSX_TO_PDF, ToolIds.XLS_TO_PDF,
        ToolIds.POWERPOINT_TO_PDF, ToolIds.PPTX_TO_PDF, ToolIds.PPT_TO_PDF,
        ToolIds.ODT_TO_PDF, ToolIds.ODS_TO_PDF, ToolIds.ODP_TO_PDF, ToolIds.ODG_TO_PDF,
        ToolIds.RTF_TO_PDF -> "office_to_pdf"
        ToolIds.PDF_TO_WORD, ToolIds.PDF_TO_DOCX -> "pdf_to_docx"
        ToolIds.PDF_TO_EXCEL, ToolIds.PDF_TO_XLSX -> "pdf_to_xlsx"
        ToolIds.PDF_TO_POWERPOINT, ToolIds.PDF_TO_PPTX -> "pdf_to_pptx"
        ToolIds.WEB_OPTIMIZE_PDF -> "pdf_linearize"
        ToolIds.PDF_TO_PDFA -> "pdf_to_pdfa"
        ToolIds.REPAIR_PDF -> "pdf_repair"
        else ->
          when (sourceExtension.lowercase()) {
            "ps", "eps" -> "ps_to_pdf"
            "ofd" -> "ofd_to_pdf"
            else -> "office_to_pdf"
          }
      }

    fun supportsOptionalServerUpgrade(toolId: String): Boolean =
      toolId in setOf(
        ToolIds.WORD_TO_PDF,
        ToolIds.DOCX_TO_PDF,
        ToolIds.DOC_TO_PDF,
        ToolIds.EXCEL_TO_PDF,
        ToolIds.XLSX_TO_PDF,
        ToolIds.XLS_TO_PDF,
        ToolIds.POWERPOINT_TO_PDF,
        ToolIds.PPTX_TO_PDF,
        ToolIds.PPT_TO_PDF,
        ToolIds.ODT_TO_PDF,
        ToolIds.ODS_TO_PDF,
        ToolIds.ODP_TO_PDF,
        ToolIds.ODG_TO_PDF,
        ToolIds.RTF_TO_PDF,
        ToolIds.PDF_TO_WORD,
        ToolIds.PDF_TO_DOCX,
        ToolIds.PDF_TO_EXCEL,
        ToolIds.PDF_TO_XLSX,
        ToolIds.PDF_TO_POWERPOINT,
        ToolIds.PDF_TO_PPTX,
        ToolIds.WEB_OPTIMIZE_PDF,
        ToolIds.PDF_TO_PDFA,
        ToolIds.REPAIR_PDF,
      )
  }

  private fun clientFor(host: String, certPinSha256: String): OkHttpClient {
    val normalizedPin = certPinSha256.trim()
    if (normalizedPin.isBlank()) return baseClient
    val pinValue = if (normalizedPin.startsWith("sha256/")) normalizedPin else "sha256/$normalizedPin"
    val pinner = CertificatePinner.Builder().add(host, pinValue).build()
    return baseClient.newBuilder().certificatePinner(pinner).build()
  }

  private fun authRequestBuilder(url: String, apiToken: String): Request.Builder {
    val builder = Request.Builder().url(url)
    val tok = apiToken.trim()
    if (tok.isNotEmpty()) {
      builder.header("Authorization", "Bearer $tok")
    }
    return builder
  }

  /**
   * Calls GET /v1/health and GET /v1/capabilities (with token) for Settings "Test connection".
   */
  suspend fun testConnection(
    serverBaseUrl: String,
    apiToken: String,
    certPinSha256: String = "",
  ): Result<ServerCapabilitiesInfo> =
    withContext(Dispatchers.IO) {
      val validation = validateServerUrl(serverBaseUrl).getOrElse { return@withContext Result.failure(it) }
      val client = clientFor(validation.host, certPinSha256)

      runCatching {
        val healthReq = Request.Builder().url("${validation.normalizedBaseUrl}/v1/health").get().build()
        val healthJson = client.newCall(healthReq).execute().use { resp ->
          if (!resp.isSuccessful) {
            throw mapHttpError(resp.code, resp.body?.string(), resp.header("Retry-After"))
          }
          parseJsonObject(resp.body?.string())
        }

        val capReq = authRequestBuilder("${validation.normalizedBaseUrl}/v1/capabilities", apiToken).get().build()
        val capJson = client.newCall(capReq).execute().use { resp ->
          if (!resp.isSuccessful) {
            throw mapHttpError(resp.code, resp.body?.string(), resp.header("Retry-After"))
          }
          parseJsonObject(resp.body?.string())
        }

        val ops = (capJson["operations"] as? JsonArray)
          ?.mapNotNull { (it as? JsonPrimitive)?.contentOrNull }
          .orEmpty()
        val limits = capJson["limits"] as? JsonObject ?: JsonObject(emptyMap())
        ServerCapabilitiesInfo(
          serverVersion = capJson.optString("version")
            ?: healthJson.optString("version")
            ?: "1.0",
          authRequired = healthJson.optBoolean("auth_required", true),
          operations = ops,
          maxUploadBytes = limits.optLong("max_upload_bytes", 50L * 1024L * 1024L),
          maxPages = limits.optInt("max_pages", 300),
          jobTimeoutSeconds = limits.optInt("job_timeout_seconds", 120),
          jobTtlSeconds = limits.optInt("job_ttl_seconds", 600),
          maxConcurrency = limits.optInt("max_concurrency", 2),
        )
      }
    }

  /**
   * Direct operation-level helper used by unit tests and custom callers.
   */
  suspend fun convertFile(
    serverBaseUrl: String,
    apiToken: String,
    inputFile: File,
    displayName: String,
    operation: String,
    outputFile: File,
    certPinSha256: String = "",
    optionsJson: String = "{}",
    waitForWifiOver20Mb: Boolean = false,
    existingJobId: String? = null,
    onJobIdAssigned: (String) -> Unit = {},
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): Result<ServerConversionOutcome> =
    executeServerConversion(
      serverBaseUrl = serverBaseUrl,
      apiToken = apiToken,
      operation = operation,
      inputFile = inputFile,
      inputUri = null,
      displayName = displayName,
      contentLength = inputFile.length(),
      outputFile = outputFile,
      certPinSha256 = certPinSha256,
      optionsJson = optionsJson,
      waitForWifiOver20Mb = waitForWifiOver20Mb,
      existingJobId = existingJobId,
      onJobIdAssigned = onJobIdAssigned,
      onProgress = onProgress,
      isCancelled = isCancelled,
    )

  /**
   * Streams input file (or ContentResolver URI) via `/v1/jobs`, polls until done,
   * downloads result with HTTP Range resume, and calls `DELETE /v1/jobs/{id}` on cancel.
   */
  suspend fun convertViaServer(
    serverBaseUrl: String,
    apiToken: String,
    toolId: String,
    inputFile: File? = null,
    inputUri: Uri? = null,
    displayName: String,
    contentLength: Long = inputFile?.length() ?: -1L,
    outputFile: File,
    certPinSha256: String = "",
    optionsJson: String = "{}",
    waitForWifiOver20Mb: Boolean = true,
    existingJobId: String? = null,
    onJobIdAssigned: (String) -> Unit = {},
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): Result<File> {
    val ext = displayName.substringAfterLast('.', "").lowercase()
    val operation = mapToolToServerOperation(toolId, ext)
    return executeServerConversion(
      serverBaseUrl = serverBaseUrl,
      apiToken = apiToken,
      operation = operation,
      inputFile = inputFile,
      inputUri = inputUri,
      displayName = displayName,
      contentLength = contentLength,
      outputFile = outputFile,
      certPinSha256 = certPinSha256,
      optionsJson = optionsJson,
      waitForWifiOver20Mb = waitForWifiOver20Mb,
      existingJobId = existingJobId,
      onJobIdAssigned = onJobIdAssigned,
      onProgress = onProgress,
      isCancelled = isCancelled,
    ).map { it.outputFile }
  }

  private suspend fun executeServerConversion(
    serverBaseUrl: String,
    apiToken: String,
    operation: String,
    inputFile: File?,
    inputUri: Uri?,
    displayName: String,
    contentLength: Long,
    outputFile: File,
    certPinSha256: String,
    optionsJson: String,
    waitForWifiOver20Mb: Boolean,
    existingJobId: String?,
    onJobIdAssigned: (String) -> Unit,
    onProgress: suspend (Float, String) -> Unit,
    isCancelled: () -> Boolean,
  ): Result<ServerConversionOutcome> =
    withContext(Dispatchers.IO) {
      val validation = validateServerUrl(serverBaseUrl).getOrElse { return@withContext Result.failure(it) }
      checkNetworkPolicy(contentLength, waitForWifiOver20Mb)?.let { return@withContext Result.failure(it) }

      val client = clientFor(validation.host, certPinSha256)
      var activeJobId: String? = existingJobId?.takeIf { it.isNotBlank() }

      try {
        if (activeJobId == null) {
          onProgress(0.05f, "Uploading to ${validation.host}…")
          activeJobId = executeWithRetry(isCancelled) {
            submitJob(
              client = client,
              baseUrl = validation.normalizedBaseUrl,
              apiToken = apiToken,
              operation = operation,
              optionsJson = optionsJson,
              displayName = displayName,
              contentLength = contentLength,
              inputFile = inputFile,
              inputUri = inputUri,
              isCancelled = isCancelled,
              onUploadFraction = { frac ->
                val mapped = 0.05f + (frac.coerceIn(0f, 1f) * 0.40f)
                runBlocking { onProgress(mapped, "Uploading (${(frac * 100).toInt()}%)…") }
              },
            )
          }
          onJobIdAssigned(activeJobId)
        } else {
          onProgress(0.45f, "Resuming server job on ${validation.host}…")
        }

        // Poll GET /v1/jobs/{id} until terminal state
        val startMs = System.currentTimeMillis()
        while (true) {
          if (isCancelled()) {
            sendCancelDelete(client, validation.normalizedBaseUrl, apiToken, activeJobId)
            return@withContext Result.failure(ConversionError.Cancelled("Conversion cancelled by user."))
          }
          if (System.currentTimeMillis() - startMs > maxPollDurationMs) {
            sendCancelDelete(client, validation.normalizedBaseUrl, apiToken, activeJobId)
            return@withContext Result.failure(
              ServerConversionError.TimedOut("Conversion timed out waiting for server.")
            )
          }

          val statusObj = executeWithRetry(isCancelled) {
            fetchJobStatus(client, validation.normalizedBaseUrl, apiToken, activeJobId)
          }
          val status = statusObj.optString("status").orEmpty()
          val pct = statusObj.optInt("progress", 50).coerceIn(0, 100)
          when (status) {
            "done" -> {
              onProgress(0.85f, "Downloading converted file…")
              break
            }
            "failed" -> {
              val code = statusObj.optString("error_code") ?: "CONVERSION_FAILED"
              val msg = statusObj.optString("error_message") ?: "Server conversion failed."
              return@withContext Result.failure(ServerConversionError.ServerFailure(500, code, msg))
            }
            "cancelled" -> {
              return@withContext Result.failure(ConversionError.Cancelled("Job was cancelled on server."))
            }
            else -> {
              val mapped = 0.45f + (pct / 100f) * 0.38f
              onProgress(mapped, "Converting on ${validation.host} ($pct%)…")
              delay(pollIntervalMs)
            }
          }
        }

        // Download result with HTTP Range resume support
        downloadResultWithRangeResume(
          client = client,
          baseUrl = validation.normalizedBaseUrl,
          apiToken = apiToken,
          jobId = activeJobId,
          outputFile = outputFile,
          isCancelled = isCancelled,
          onDownloadFraction = { frac ->
            val mapped = 0.85f + (frac.coerceIn(0f, 1f) * 0.14f)
            runBlocking { onProgress(mapped, "Downloading (${(frac * 100).toInt()}%)…") }
          },
        )
        onProgress(1f, "Done")
        Result.success(
          ServerConversionOutcome(
            jobId = activeJobId,
            outputFile = outputFile,
            serverHost = validation.host,
          )
        )
      } catch (ce: CancellationException) {
        activeJobId?.let { sendCancelDelete(client, validation.normalizedBaseUrl, apiToken, it) }
        Result.failure(ConversionError.Cancelled(ce.message ?: "Cancelled"))
      } catch (e: ConversionError) {
        Result.failure(e)
      } catch (e: Exception) {
        Result.failure(
          ServerConversionError.NetworkUnavailable(
            "Unable to reach conversion server (${validation.host}): ${e.message ?: e.javaClass.simpleName}"
          )
        )
      }
    }

  /**
   * Sends best-effort `DELETE /v1/jobs/{jobId}` to kill active subprocesses and wipe server temp dirs.
   */
  fun cancelRemoteJob(
    serverBaseUrl: String,
    apiToken: String,
    jobId: String,
    certPinSha256: String = "",
  ) {
    val validation = validateServerUrl(serverBaseUrl).getOrNull() ?: return
    val client = clientFor(validation.host, certPinSha256)
    sendCancelDelete(client, validation.normalizedBaseUrl, apiToken, jobId)
  }

  private fun sendCancelDelete(
    client: OkHttpClient,
    baseUrl: String,
    apiToken: String,
    jobId: String,
  ) {
    runCatching {
      val req = authRequestBuilder("$baseUrl/v1/jobs/$jobId", apiToken).delete().build()
      client.newCall(req).execute().use { }
    }
  }

  private fun submitJob(
    client: OkHttpClient,
    baseUrl: String,
    apiToken: String,
    operation: String,
    optionsJson: String,
    displayName: String,
    contentLength: Long,
    inputFile: File?,
    inputUri: Uri?,
    isCancelled: () -> Boolean,
    onUploadFraction: (Float) -> Unit,
  ): String {
    val streamOpener: () -> InputStream = {
      when {
        inputFile != null -> FileInputStream(inputFile)
        inputUri != null && appContext != null ->
          appContext.contentResolver.openInputStream(inputUri)
            ?: throw IOException("Unable to open input stream for URI.")
        else -> throw IOException("No readable input file or URI provided.")
      }
    }

    val filePartBody = StreamingProgressRequestBody(
      contentType = "application/octet-stream".toMediaType(),
      totalBytes = contentLength,
      openStream = streamOpener,
      isCancelled = isCancelled,
      onProgress = onUploadFraction,
    )

    val multipart = MultipartBody.Builder()
      .setType(MultipartBody.FORM)
      .addFormDataPart("operation", operation)
      .addFormDataPart("options", optionsJson)
      .addFormDataPart("file", displayName.ifBlank { "upload.bin" }, filePartBody)
      .build()

    val req = authRequestBuilder("$baseUrl/v1/jobs", apiToken).post(multipart).build()
    client.newCall(req).execute().use { resp ->
      val bodyText = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw mapHttpError(resp.code, bodyText, resp.header("Retry-After"))
      }
      val json = parseJsonObject(bodyText)
      val jobId = json.optString("job_id").orEmpty()
      if (jobId.isBlank()) {
        throw ServerConversionError.ServerFailure(resp.code, "MALFORMED_RESPONSE", "Server did not return a job_id.")
      }
      return jobId
    }
  }

  private fun fetchJobStatus(
    client: OkHttpClient,
    baseUrl: String,
    apiToken: String,
    jobId: String,
  ): JsonObject {
    val req = authRequestBuilder("$baseUrl/v1/jobs/$jobId", apiToken).get().build()
    client.newCall(req).execute().use { resp ->
      val bodyText = resp.body?.string().orEmpty()
      if (!resp.isSuccessful) {
        throw mapHttpError(resp.code, bodyText, resp.header("Retry-After"))
      }
      return parseJsonObject(bodyText)
    }
  }

  private suspend fun downloadResultWithRangeResume(
    client: OkHttpClient,
    baseUrl: String,
    apiToken: String,
    jobId: String,
    outputFile: File,
    isCancelled: () -> Boolean,
    onDownloadFraction: (Float) -> Unit,
  ) {
    outputFile.parentFile?.mkdirs()
    val partFile = File(outputFile.parentFile, "${outputFile.name}.part")
    if (partFile.exists()) partFile.delete()

    var attempt = 0
    var expectedTotalBytes = -1L

    while (true) {
      if (isCancelled()) {
        partFile.delete()
        sendCancelDelete(client, baseUrl, apiToken, jobId)
        throw ConversionError.Cancelled("Download cancelled by user.")
      }

      val downloadedSoFar = if (partFile.exists()) partFile.length() else 0L
      val reqBuilder = authRequestBuilder("$baseUrl/v1/jobs/$jobId/result", apiToken).get()
      if (downloadedSoFar > 0L) {
        reqBuilder.header("Range", "bytes=$downloadedSoFar-")
      }

      try {
        client.newCall(reqBuilder.build()).execute().use { resp ->
          if (!resp.isSuccessful && resp.code != 206) {
            throw mapHttpError(resp.code, resp.body?.string(), resp.header("Retry-After"))
          }
          val isResume = resp.code == 206 && downloadedSoFar > 0L
          val body = resp.body ?: throw IOException("Empty response body from server.")
          val contentLength = body.contentLength()
          if (expectedTotalBytes <= 0L && contentLength > 0L) {
            expectedTotalBytes = if (isResume) downloadedSoFar + contentLength else contentLength
          }

          var written = if (isResume) downloadedSoFar else 0L
          FileOutputStream(partFile, isResume).use { fos ->
            body.byteStream().use { ins ->
              val buf = ByteArray(32 * 1024)
              while (true) {
                if (isCancelled()) {
                  throw ConversionError.Cancelled("Download cancelled by user.")
                }
                val read = ins.read(buf)
                if (read == -1) break
                fos.write(buf, 0, read)
                written += read
                if (expectedTotalBytes > 0L) {
                  onDownloadFraction((written.toFloat() / expectedTotalBytes.toFloat()).coerceIn(0f, 1f))
                }
              }
              fos.flush()
            }
          }

          if (expectedTotalBytes > 0L && partFile.length() < expectedTotalBytes) {
            throw IOException("Truncated download: got ${partFile.length()} of $expectedTotalBytes bytes.")
          }
        }

        if (outputFile.exists()) outputFile.delete()
        if (!partFile.renameTo(outputFile)) {
          partFile.copyTo(outputFile, overwrite = true)
          partFile.delete()
        }
        onDownloadFraction(1f)
        return
      } catch (e: IOException) {
        attempt++
        if (attempt > maxNetworkRetries) {
          partFile.delete()
          throw ServerConversionError.NetworkUnavailable("Download interrupted: ${e.message}")
        }
        val backoff = min(baseRetryDelayMs * (1L shl (attempt - 1)), 4_000L)
        delay(backoff)
      } catch (e: ServerConversionError.ServerFailure) {
        attempt++
        if (attempt > maxNetworkRetries || (e.httpStatus ?: 500) < 500) {
          partFile.delete()
          throw e
        }
        val backoff = min(baseRetryDelayMs * (1L shl (attempt - 1)), 4_000L)
        delay(backoff)
      }
    }
  }

  private suspend fun <T> executeWithRetry(
    isCancelled: () -> Boolean,
    block: () -> T,
  ): T {
    var attempt = 0
    while (true) {
      if (isCancelled()) throw ConversionError.Cancelled("Cancelled by user.")
      try {
        return block()
      } catch (e: ServerConversionError.ServerFailure) {
        attempt++
        val retryable = (e.httpStatus ?: 500) in setOf(500, 502, 503, 504)
        if (!retryable || attempt > maxNetworkRetries) throw e
        delay(min(baseRetryDelayMs * (1L shl (attempt - 1)), 4_000L))
      } catch (e: IOException) {
        attempt++
        if (attempt > maxNetworkRetries) {
          throw ServerConversionError.NetworkUnavailable("Network error: ${e.message}")
        }
        delay(min(baseRetryDelayMs * (1L shl (attempt - 1)), 4_000L))
      }
    }
  }

  private fun checkNetworkPolicy(contentLength: Long, waitForWifiOver20Mb: Boolean): ServerConversionError? {
    val ctx = appContext ?: return null
    if (!waitForWifiOver20Mb || contentLength <= WIFI_THRESHOLD_BYTES) return null
    val cm = ctx.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return null
    val active = cm.activeNetwork ?: return ServerConversionError.WaitingForWifi(contentLength)
    val caps = cm.getNetworkCapabilities(active) ?: return ServerConversionError.WaitingForWifi(contentLength)
    val isUnmetered = caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED) ||
      caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
      caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
    return if (isUnmetered) null else ServerConversionError.WaitingForWifi(contentLength)
  }

  private fun mapHttpError(statusCode: Int, rawBody: String?, retryAfterHeader: String?): ServerConversionError {
    var parsedCode: String? = null
    var parsedMessage: String? = null
    if (!rawBody.isNullOrBlank()) {
      runCatching {
        val root = parseJsonObject(rawBody)
        val detail = root["detail"] as? JsonObject
        if (detail != null) {
          parsedCode = detail.optString("code")?.takeIf { it.isNotBlank() }
          parsedMessage = detail.optString("message")?.takeIf { it.isNotBlank() }
        } else {
          parsedMessage = root.optString("detail")?.takeIf { it.isNotBlank() }
            ?: root.optString("message")?.takeIf { it.isNotBlank() }
        }
      }
    }

    return when (statusCode) {
      401, 403 -> ServerConversionError.Unauthorized(
        parsedMessage ?: "Authentication failed (HTTP $statusCode). Check your API token in Settings > Conversion server."
      )
      413 -> ServerConversionError.PayloadTooLarge(
        parsedMessage ?: "File exceeds the server's maximum upload size (HTTP 413)."
      )
      429 -> {
        val retryAfter = retryAfterHeader?.trim()?.toIntOrNull()?.coerceAtLeast(1) ?: 10
        ServerConversionError.RateLimited(
          retryAfterSeconds = retryAfter,
          reason = parsedMessage ?: "Server rate limit reached (HTTP 429). Retry after ${retryAfter}s.",
        )
      }
      in 400..499 -> ServerConversionError.RejectedInput(
        status = statusCode,
        code = parsedCode,
        reason = parsedMessage ?: "Server rejected the input file (HTTP $statusCode).",
      )
      else -> ServerConversionError.ServerFailure(
        status = statusCode,
        code = parsedCode,
        reason = parsedMessage ?: "Conversion server error (HTTP $statusCode).",
      )
    }
  }

  private fun parseJsonObject(raw: String?): JsonObject =
    runCatching {
      Json.parseToJsonElement(raw.orEmpty().ifBlank { "{}" }).jsonObject
    }.getOrElse { JsonObject(emptyMap()) }

  private fun JsonObject.optString(key: String): String? =
    (this[key] as? JsonPrimitive)?.contentOrNull

  private fun JsonObject.optInt(key: String, default: Int): Int =
    (this[key] as? JsonPrimitive)?.intOrNull ?: default

  private fun JsonObject.optLong(key: String, default: Long): Long =
    (this[key] as? JsonPrimitive)?.longOrNull ?: default

  private fun JsonObject.optBoolean(key: String, default: Boolean): Boolean =
    (this[key] as? JsonPrimitive)?.booleanOrNull ?: default
}

private class StreamingProgressRequestBody(
  private val contentType: MediaType,
  private val totalBytes: Long,
  private val openStream: () -> InputStream,
  private val isCancelled: () -> Boolean,
  private val onProgress: (Float) -> Unit,
) : RequestBody() {
  override fun contentType(): MediaType = contentType
  override fun contentLength(): Long = totalBytes

  override fun writeTo(sink: BufferedSink) {
    val buffer = ByteArray(32 * 1024)
    var uploaded = 0L
    var lastReportedPct = -1
    openStream().use { ins ->
      while (true) {
        if (isCancelled()) {
          throw IOException("Upload cancelled by user.")
        }
        val read = ins.read(buffer)
        if (read == -1) break
        sink.write(buffer, 0, read)
        uploaded += read
        if (totalBytes > 0L) {
          val pct = ((uploaded * 100L) / totalBytes).toInt().coerceIn(0, 100)
          if (pct != lastReportedPct && (pct == 100 || pct - lastReportedPct >= 5)) {
            lastReportedPct = pct
            onProgress(pct / 100f)
          }
        }
      }
      sink.flush()
    }
    onProgress(1f)
  }
}
