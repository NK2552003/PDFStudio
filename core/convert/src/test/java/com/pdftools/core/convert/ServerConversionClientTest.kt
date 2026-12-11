package com.pdftools.core.convert

import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import kotlinx.coroutines.runBlocking
import okhttp3.OkHttpClient
import okhttp3.mockwebserver.Dispatcher
import okhttp3.mockwebserver.MockResponse
import okhttp3.mockwebserver.MockWebServer
import okhttp3.mockwebserver.RecordedRequest
import okhttp3.mockwebserver.SocketPolicy
import okio.Buffer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertArrayEquals
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import java.io.File
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger

class ServerConversionClientTest {

  private lateinit var server: MockWebServer
  private lateinit var tempDir: File
  private lateinit var client: ServerConversionClient

  @BeforeEach
  fun setUp() {
    server = MockWebServer()
    server.start()
    tempDir = File(System.getProperty("java.io.tmpdir"), "pdftools_srv_test_${System.nanoTime()}").apply {
      mkdirs()
    }
    client = ServerConversionClient(
      appContext = null,
      baseClient = OkHttpClient.Builder()
        .connectTimeout(5, TimeUnit.SECONDS)
        .readTimeout(5, TimeUnit.SECONDS)
        .writeTimeout(5, TimeUnit.SECONDS)
        .build(),
      pollIntervalMs = 20L,
      maxPollDurationMs = 1_500L,
      maxNetworkRetries = 3,
      baseRetryDelayMs = 25L,
    )
  }

  @AfterEach
  fun tearDown() {
    runCatching { server.shutdown() }
    runCatching { tempDir.deleteRecursively() }
  }

  private fun baseUrl(): String = server.url("").toString().trimEnd('/')

  private fun createSampleInput(name: String = "sample.ps", bytes: ByteArray = "%!PS-Adobe-3.0\nshowpage\n".toByteArray()): File =
    File(tempDir, name).apply { writeBytes(bytes) }

  private fun samplePdfBytes(): ByteArray =
    ("%PDF-1.4\n1 0 obj<<>>endobj\n" + "0123456789ABCDEF".repeat(256) + "\n%%EOF\n").toByteArray()

  @Test
  fun validateServerUrl_enforcesHttpsForPublicAndWarnsForLanHttp() {
    val publicHttp = ServerConversionClient.validateServerUrl("http://convert.example.com")
    assertTrue(publicHttp.isFailure, "Public HTTP must be rejected")
    assertTrue(publicHttp.exceptionOrNull() is ServerConversionError.InsecureUrl)

    val publicHttps = ServerConversionClient.validateServerUrl("https://convert.example.com/")
    assertTrue(publicHttps.isSuccess)
    assertEquals("convert.example.com", publicHttps.getOrThrow().host)
    assertEquals(null, publicHttps.getOrThrow().warning)

    val lanHttp = ServerConversionClient.validateServerUrl("http://192.168.1.42:8080")
    assertTrue(lanHttp.isSuccess, "LAN HTTP allowed with warning")
    assertTrue(lanHttp.getOrThrow().isLocalNetwork)
    assertNotNull(lanHttp.getOrThrow().warning)

    val loopback = ServerConversionClient.validateServerUrl("http://127.0.0.1:8080")
    assertTrue(loopback.isSuccess)
    assertTrue(loopback.getOrThrow().isLocalNetwork)
  }

  @Test
  fun testConnection_readsHealthAndCapabilitiesWithBearerToken() = runBlocking {
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""{"status":"ok","version":"1.0.0","auth_required":true}"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody(
          """{
            "version":"1.0.0",
            "operations":["office_to_pdf","ps_to_pdf","ofd_to_pdf","pdf_to_docx"],
            "limits":{
              "max_upload_bytes":52428800,
              "max_pages":300,
              "job_timeout_seconds":120,
              "job_ttl_seconds":600,
              "max_concurrency":2
            }
          }"""
        ),
    )

    val res = client.testConnection(baseUrl(), apiToken = "super-secret-token-12345")
    assertTrue(res.isSuccess, "Expected success, got: ${res.exceptionOrNull()}")
    val caps = res.getOrThrow()
    assertEquals("1.0.0", caps.serverVersion)
    assertEquals(4, caps.operations.size)
    assertEquals(300, caps.maxPages)

    val req1 = server.takeRequest()
    assertEquals("/v1/health", req1.path)
    val req2 = server.takeRequest()
    assertEquals("/v1/capabilities", req2.path)
    assertEquals("Bearer super-secret-token-12345", req2.getHeader("Authorization"))
  }

  @Test
  fun convertFile_happyPath_streamsUploadReportsProgressAndDownloadsResult() = runBlocking {
    val pdfBytes = samplePdfBytes()
    server.enqueue(
      MockResponse()
        .setResponseCode(202)
        .setBody("""{"job_id":"job-ok-1","status":"queued","progress":5}"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""{"job_id":"job-ok-1","status":"running","progress":60}"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .setBody("""{"job_id":"job-ok-1","status":"done","progress":100,"output_size_bytes":${pdfBytes.size}}"""),
    )
    server.enqueue(
      MockResponse()
        .setResponseCode(200)
        .addHeader("Content-Type", "application/pdf")
        .setBody(Buffer().write(pdfBytes)),
    )

    val input = createSampleInput("poster.ps")
    val output = File(tempDir, "poster.pdf")
    val progressLog = mutableListOf<Float>()

    val res = client.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "token-0123456789abcdef",
      inputFile = input,
      displayName = "poster.ps",
      operation = "ps_to_pdf",
      outputFile = output,
      onProgress = { frac, _ -> progressLog.add(frac) },
      isCancelled = { false },
    )

    assertTrue(res.isSuccess, "Expected conversion success: ${res.exceptionOrNull()}")
    val outcome = res.getOrThrow()
    assertEquals("job-ok-1", outcome.jobId)
    assertTrue(output.exists())
    assertArrayEquals(pdfBytes, output.readBytes())
    assertTrue(progressLog.size >= 3, "Progress callbacks should be emitted")
    assertTrue(progressLog.last() >= 0.99f, "Progress should reach near completion")

    val postReq = server.takeRequest()
    assertEquals("POST", postReq.method)
    assertEquals("/v1/jobs", postReq.path)
    assertEquals("Bearer token-0123456789abcdef", postReq.getHeader("Authorization"))
  }

  @Test
  fun convertFile_cancel_sendsDeleteToServer() = runBlocking {
    val cancelled = AtomicBoolean(false)
    val deleteCalled = AtomicBoolean(false)

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        return when {
          request.method == "POST" && request.path == "/v1/jobs" ->
            MockResponse().setResponseCode(202).setBody("""{"job_id":"job-cancel-9","status":"queued","progress":5}""")
          request.method == "GET" && request.path == "/v1/jobs/job-cancel-9" -> {
            cancelled.set(true)
            MockResponse().setResponseCode(200).setBody("""{"job_id":"job-cancel-9","status":"running","progress":25}""")
          }
          request.method == "DELETE" && request.path == "/v1/jobs/job-cancel-9" -> {
            deleteCalled.set(true)
            MockResponse().setResponseCode(204)
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val res = client.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "token-0123456789abcdef",
      inputFile = createSampleInput(),
      displayName = "sample.ps",
      operation = "ps_to_pdf",
      outputFile = File(tempDir, "cancel.pdf"),
      onProgress = { _, _ -> },
      isCancelled = { cancelled.get() },
    )

    assertTrue(res.isFailure)
    assertTrue(res.exceptionOrNull() is ConversionError.Cancelled)
    assertTrue(deleteCalled.get(), "DELETE /v1/jobs/{id} must be called on cancellation")
  }

  @Test
  fun convertFile_timeout_returnsTimedOutAndDeletesJob() = runBlocking {
    val deleteCalled = AtomicBoolean(false)
    val shortTimeoutClient = ServerConversionClient(
      appContext = null,
      baseClient = OkHttpClient(),
      pollIntervalMs = 20L,
      maxPollDurationMs = 120L,
      maxNetworkRetries = 1,
      baseRetryDelayMs = 10L,
    )

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        return when {
          request.method == "POST" && request.path == "/v1/jobs" ->
            MockResponse().setResponseCode(202).setBody("""{"job_id":"job-slow-1","status":"queued","progress":5}""")
          request.method == "GET" && request.path == "/v1/jobs/job-slow-1" ->
            MockResponse().setResponseCode(200).setBody("""{"job_id":"job-slow-1","status":"running","progress":30}""")
          request.method == "DELETE" && request.path == "/v1/jobs/job-slow-1" -> {
            deleteCalled.set(true)
            MockResponse().setResponseCode(204)
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val res = shortTimeoutClient.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "token-0123456789abcdef",
      inputFile = createSampleInput(),
      displayName = "slow.ps",
      operation = "ps_to_pdf",
      outputFile = File(tempDir, "timeout.pdf"),
      onProgress = { _, _ -> },
      isCancelled = { false },
    )

    assertTrue(res.isFailure)
    assertTrue(res.exceptionOrNull() is ServerConversionError.TimedOut)
    assertTrue(deleteCalled.get(), "DELETE should clean up timed-out server job")
  }

  @Test
  fun convertFile_401_413_429_mapToSpecificTypedErrors() = runBlocking {
    // 401 Unauthorized
    server.enqueue(MockResponse().setResponseCode(401).setBody("""{"detail":{"code":"AUTH_INVALID","message":"Bad token"}}"""))
    val r401 = client.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "wrong",
      inputFile = createSampleInput(),
      displayName = "a.ps",
      operation = "ps_to_pdf",
      outputFile = File(tempDir, "401.pdf"),
      onProgress = { _, _ -> },
      isCancelled = { false },
    )
    assertTrue(r401.exceptionOrNull() is ServerConversionError.Unauthorized)

    // 413 Payload Too Large
    server.enqueue(MockResponse().setResponseCode(413).setBody("""{"detail":{"code":"FILE_TOO_LARGE","message":"Max 50 MB"}}"""))
    val r413 = client.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "token-0123456789abcdef",
      inputFile = createSampleInput(),
      displayName = "huge.ps",
      operation = "ps_to_pdf",
      outputFile = File(tempDir, "413.pdf"),
      onProgress = { _, _ -> },
      isCancelled = { false },
    )
    assertTrue(r413.exceptionOrNull() is ServerConversionError.PayloadTooLarge)

    // 429 Rate Limited with Retry-After
    server.enqueue(
      MockResponse()
        .setResponseCode(429)
        .addHeader("Retry-After", "17")
        .setBody("""{"detail":{"code":"RATE_LIMITED","message":"Too many requests"}}"""),
    )
    val r429 = client.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "token-0123456789abcdef",
      inputFile = createSampleInput(),
      displayName = "burst.ps",
      operation = "ps_to_pdf",
      outputFile = File(tempDir, "429.pdf"),
      onProgress = { _, _ -> },
      isCancelled = { false },
    )
    val err429 = r429.exceptionOrNull() as? ServerConversionError.RateLimited
    assertNotNull(err429, "Expected RateLimited error")
    assertEquals(17, err429!!.retryAfterSeconds)
  }

  @Test
  fun convertFile_partialDownloadResumesWithHttpRange206() = runBlocking {
    val fullPdf = samplePdfBytes()
    val downloadAttempts = AtomicInteger(0)
    var observedRangeHeader: String? = null

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        return when {
          request.method == "POST" && request.path == "/v1/jobs" ->
            MockResponse().setResponseCode(202).setBody("""{"job_id":"job-range-1","status":"done","progress":100}""")
          request.method == "GET" && request.path == "/v1/jobs/job-range-1" ->
            MockResponse().setResponseCode(200).setBody("""{"job_id":"job-range-1","status":"done","progress":100,"output_size_bytes":${fullPdf.size}}""")
          request.method == "GET" && request.path == "/v1/jobs/job-range-1/result" -> {
            val attempt = downloadAttempts.incrementAndGet()
            if (attempt == 1) {
              // MockWebServer disconnects midway through the response body
              MockResponse()
                .setResponseCode(200)
                .setBody(Buffer().write(fullPdf))
                .setSocketPolicy(SocketPolicy.DISCONNECT_DURING_RESPONSE_BODY)
            } else {
              val range = request.getHeader("Range")
              observedRangeHeader = range
              val offset = range?.removePrefix("bytes=")?.substringBefore('-')?.toIntOrNull() ?: 0
              val remaining = fullPdf.copyOfRange(offset, fullPdf.size)
              MockResponse()
                .setResponseCode(206)
                .setHeader("Content-Range", "bytes $offset-${fullPdf.size - 1}/${fullPdf.size}")
                .setBody(Buffer().write(remaining))
            }
          }
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val outFile = File(tempDir, "resumed.pdf")
    val res = client.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "token-0123456789abcdef",
      inputFile = createSampleInput(),
      displayName = "resume.ps",
      operation = "ps_to_pdf",
      outputFile = outFile,
      onProgress = { _, _ -> },
      isCancelled = { false },
    )

    assertTrue(res.isSuccess, "Range resume should succeed: ${res.exceptionOrNull()}")
    assertNotNull(observedRangeHeader, "Client must send Range header on resume")
    assertTrue(observedRangeHeader!!.startsWith("bytes="), "Range header must specify byte offset: $observedRangeHeader")
    assertArrayEquals(fullPdf, outFile.readBytes(), "Reassembled PDF must match byte-for-byte")
  }

  @Test
  fun convertFile_serverRestartMidJob_retriesPollAndCompletes() = runBlocking {
    val pdfBytes = samplePdfBytes()
    val pollCount = AtomicInteger(0)

    server.dispatcher = object : Dispatcher() {
      override fun dispatch(request: RecordedRequest): MockResponse {
        return when {
          request.method == "POST" && request.path == "/v1/jobs" ->
            MockResponse().setResponseCode(202).setBody("""{"job_id":"job-restart-7","status":"queued","progress":5}""")
          request.method == "GET" && request.path == "/v1/jobs/job-restart-7" -> {
            val n = pollCount.incrementAndGet()
            if (n == 1) {
              MockResponse().setResponseCode(503).setBody("""{"detail":"restarting"}""")
            } else {
              MockResponse().setResponseCode(200).setBody("""{"job_id":"job-restart-7","status":"done","progress":100}""")
            }
          }
          request.method == "GET" && request.path == "/v1/jobs/job-restart-7/result" ->
            MockResponse().setResponseCode(200).setBody(Buffer().write(pdfBytes))
          else -> MockResponse().setResponseCode(404)
        }
      }
    }

    val outFile = File(tempDir, "after_restart.pdf")
    val res = client.convertFile(
      serverBaseUrl = baseUrl(),
      apiToken = "token-0123456789abcdef",
      inputFile = createSampleInput(),
      displayName = "restart.ps",
      operation = "ps_to_pdf",
      outputFile = outFile,
      onProgress = { _, _ -> },
      isCancelled = { false },
    )

    assertTrue(res.isSuccess, "Client should recover from transient 503 restart: ${res.exceptionOrNull()}")
    assertTrue(pollCount.get() >= 2)
    assertArrayEquals(pdfBytes, outFile.readBytes())
  }

  @Test
  fun converterRegistry_routesServerOnlyAndHighQualityOptInToServerConverter() {
    val registry = ConverterRegistry(client)
    val pubConv = registry.resolveForExecution(ToolIds.PUB_TO_PDF, preferHighQualityServer = false)
    assertEquals(ConverterEngine.SERVER, pubConv?.engine)
    assertTrue(pubConv is ServerConverter)

    val psConv = registry.resolveForExecution(ToolIds.PS_TO_PDF, preferHighQualityServer = false)
    assertEquals(ConverterEngine.SERVER, psConv?.engine)

    val ofdConv = registry.resolveForExecution(ToolIds.OFD_TO_PDF, preferHighQualityServer = false)
    assertEquals(ConverterEngine.SERVER, ofdConv?.engine)

    // Default DOCX remains on-device unless user explicitly opts into High quality (server)
    val docxDefault = registry.resolveForExecution(ToolIds.DOCX_TO_PDF, preferHighQualityServer = false)
    assertEquals(ConverterEngine.ON_DEVICE, docxDefault?.engine)
    assertFalse(docxDefault is ServerConverter)

    val docxServer = registry.resolveForExecution(ToolIds.DOCX_TO_PDF, preferHighQualityServer = true)
    assertEquals(ConverterEngine.SERVER, docxServer?.engine)
    assertTrue(docxServer is ServerConverter)
  }
}
