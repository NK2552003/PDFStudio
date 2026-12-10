package com.pdftools.core.convert

import android.content.Context
import android.graphics.Bitmap
import android.graphics.pdf.PdfDocument
import android.net.http.SslError
import android.os.CancellationSignal
import android.os.Handler
import android.os.Looper
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.view.View
import android.webkit.HttpAuthHandler
import android.webkit.SslErrorHandler
import android.webkit.WebResourceError
import android.webkit.WebResourceRequest
import android.webkit.WebResourceResponse
import android.webkit.WebSettings
import android.webkit.WebView
import android.webkit.WebViewClient
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.pdf.PageSetupConfig
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import okhttp3.MediaType.Companion.toMediaTypeOrNull
import okhttp3.MultipartBody
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.RequestBody.Companion.asRequestBody
import java.io.File
import java.io.FileOutputStream
import java.net.URI
import java.util.concurrent.TimeUnit
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import kotlin.math.ceil
import kotlin.math.roundToInt

enum class WebViewportMode(val label: String) {
  MOBILE("Mobile"),
  DESKTOP("Desktop"),
}

data class WebpageToPdfOptions(
  val url: String,
  val pageSetup: PageSetupConfig = PageSetupConfig(),
  val viewportMode: WebViewportMode = WebViewportMode.DESKTOP,
  val includeBackgroundGraphics: Boolean = true,
  val waitSeconds: Int = 2,
  val removeCookieBannersAndAds: Boolean = true,
  val timeoutSeconds: Int = 35,
)

object WebpageUrlValidator {
  fun normalizeAndValidate(rawUrl: String): Result<String> {
    val trimmed = rawUrl.trim()
    if (trimmed.isEmpty()) return Result.failure(IllegalArgumentException("Enter a webpage URL."))
    val withScheme =
      if (trimmed.startsWith("http://", ignoreCase = true) || trimmed.startsWith("https://", ignoreCase = true)) {
        trimmed
      } else if (trimmed.contains("://")) {
        return Result.failure(IllegalArgumentException("Only http:// and https:// URLs are supported."))
      } else {
        "https://$trimmed"
      }
    val uri =
      runCatching { URI(withScheme) }.getOrNull()
        ?: return Result.failure(IllegalArgumentException("Invalid URL format."))
    val scheme = uri.scheme?.lowercase()
    if (scheme != "http" && scheme != "https") {
      return Result.failure(IllegalArgumentException("Only http:// and https:// URLs are supported."))
    }
    if (uri.host.isNullOrBlank() || !uri.host.contains('.')) {
      return Result.failure(IllegalArgumentException("Enter a valid domain name (e.g. https://example.com)."))
    }
    return Result.success(uri.toASCIIString())
  }
}

/**
 * Renders live URLs or HTML strings inside a WebView and prints paginated PDFs via Android's
 * PrintDocumentAdapter (never a single stretched screenshot). Handles http/https validation,
 * redirects, login-required responses (401/403), timeouts, and best-effort cookie/ad cleanup.
 */
@Singleton
class WebViewPdfPrinter @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  companion object {
    private const val DESKTOP_UA =
      "Mozilla/5.0 (X11; Linux x86_64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/126.0.0.0 Safari/537.36"

    private const val CLEANUP_COOKIE_ADS_JS = """
      (function() {
        var selectors = [
          '[id*="cookie" i]', '[class*="cookie" i]', '[id*="consent" i]', '[class*="consent" i]',
          '[id*="gdpr" i]', '[class*="gdpr" i]', '[id*="onetrust" i]', '.cc-window',
          '[class*="ad-banner" i]', '[id*="google_ads" i]', 'ins.adsbygoogle', '[aria-label*="cookie" i]'
        ];
        selectors.forEach(function(sel) {
          try {
            document.querySelectorAll(sel).forEach(function(el) {
              var st = window.getComputedStyle(el);
              if (st.position === 'fixed' || st.position === 'sticky' || el.tagName === 'INS') {
                el.style.setProperty('display', 'none', 'important');
              }
            });
          } catch (e) {}
        });
        document.documentElement.style.overflow = 'auto';
        if (document.body) document.body.style.overflow = 'auto';
      })();
    """
  }

  suspend fun printUrlToPdf(
    options: WebpageToPdfOptions,
    outputFile: File,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File {
    val validUrl = WebpageUrlValidator.normalizeAndValidate(options.url).getOrThrow()
    onProgress(0.1f, "Loading webpage…")
    return withTimeout(options.timeoutSeconds.coerceIn(10, 90) * 1000L) {
      renderWebViewToPaginatedPdf(
        loadAction = { webView -> webView.loadUrl(validUrl) },
        pageSetup = options.pageSetup,
        viewportMode = options.viewportMode,
        includeBackground = options.includeBackgroundGraphics,
        waitSeconds = options.waitSeconds,
        removeBanners = options.removeCookieBannersAndAds,
        outputFile = outputFile,
        onProgress = onProgress,
      )
    }
  }

  suspend fun printHtmlToPdf(
    html: String,
    baseUrl: String? = null,
    pageSetup: PageSetupConfig = PageSetupConfig(),
    outputFile: File,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): File =
    withTimeout(30_000L) {
      renderWebViewToPaginatedPdf(
        loadAction = { webView -> webView.loadDataWithBaseURL(baseUrl, html, "text/html", "UTF-8", null) },
        pageSetup = pageSetup,
        viewportMode = WebViewportMode.DESKTOP,
        includeBackground = true,
        waitSeconds = 1,
        removeBanners = false,
        outputFile = outputFile,
        onProgress = onProgress,
      )
    }

  private suspend fun renderWebViewToPaginatedPdf(
    loadAction: (WebView) -> Unit,
    pageSetup: PageSetupConfig,
    viewportMode: WebViewportMode,
    includeBackground: Boolean,
    waitSeconds: Int,
    removeBanners: Boolean,
    outputFile: File,
    onProgress: suspend (Float, String) -> Unit,
  ): File =
    withContext(Dispatchers.Main) {
      suspendCancellableCoroutine { cont ->
        val mainHandler = Handler(Looper.getMainLooper())
        val webView = WebView(context)
        var finished = false
        var authRequiredMessage: String? = null

        fun cleanup() {
          runCatching {
            webView.stopLoading()
            webView.destroy()
          }
        }

        cont.invokeOnCancellation {
          mainHandler.post { cleanup() }
        }

        webView.settings.apply {
          javaScriptEnabled = true
          domStorageEnabled = true
          loadWithOverviewMode = true
          useWideViewPort = viewportMode == WebViewportMode.DESKTOP
          mixedContentMode = WebSettings.MIXED_CONTENT_COMPATIBILITY_MODE
          if (viewportMode == WebViewportMode.DESKTOP) {
            userAgentString = DESKTOP_UA
          }
        }
        val targetWidthPx = if (viewportMode == WebViewportMode.DESKTOP) 1200 else 412
        val targetHeightPx = 1600
        webView.measure(
          View.MeasureSpec.makeMeasureSpec(targetWidthPx, View.MeasureSpec.EXACTLY),
          View.MeasureSpec.makeMeasureSpec(targetHeightPx, View.MeasureSpec.EXACTLY),
        )
        webView.layout(0, 0, targetWidthPx, targetHeightPx)

        webView.webViewClient =
          object : WebViewClient() {
            override fun onReceivedHttpAuthRequest(view: WebView?, handler: HttpAuthHandler?, host: String?, realm: String?) {
              handler?.cancel()
              authRequiredMessage = "This page requires sign-in (HTTP authentication on $host). Public pages can be converted directly."
            }

            override fun onReceivedHttpError(view: WebView?, request: WebResourceRequest?, errorResponse: WebResourceResponse?) {
              if (request?.isForMainFrame == true) {
                val code = errorResponse?.statusCode ?: 0
                if (code == 401 || code == 403) {
                  authRequiredMessage = "This page requires login or permission (HTTP $code) and cannot be printed anonymously."
                }
              }
            }

            override fun onReceivedError(view: WebView?, request: WebResourceRequest?, error: WebResourceError?) {
              if (request?.isForMainFrame == true && !finished) {
                finished = true
                cleanup()
                if (cont.isActive) {
                  cont.resumeWithException(IllegalStateException("Failed to load page: ${error?.description ?: "network error"}"))
                }
              }
            }

            override fun onReceivedSslError(view: WebView?, handler: SslErrorHandler?, error: SslError?) {
              handler?.cancel()
              if (!finished) {
                finished = true
                cleanup()
                if (cont.isActive) {
                  cont.resumeWithException(IllegalStateException("SSL certificate error — page load aborted for security."))
                }
              }
            }

            override fun onPageFinished(view: WebView, url: String?) {
              if (finished) return
              if (authRequiredMessage != null) {
                finished = true
                cleanup()
                if (cont.isActive) cont.resumeWithException(IllegalStateException(authRequiredMessage))
                return
              }

              val delayMs = (waitSeconds.coerceIn(0, 10) * 1000L).coerceAtLeast(400L)
              mainHandler.postDelayed({
                if (finished || !cont.isActive) return@postDelayed
                if (removeBanners) {
                  view.evaluateJavascript(CLEANUP_COOKIE_ADS_JS, null)
                }
                if (!includeBackground) {
                  view.evaluateJavascript(
                    "(function(){var s=document.createElement('style');s.innerHTML='*{background-image:none!important;background-color:#fff!important;}';document.head.appendChild(s);})();",
                    null,
                  )
                }
                mainHandler.postDelayed({
                  if (finished || !cont.isActive) return@postDelayed
                  finished = true
                  try {
                    val printed = printAdapterToFile(view, pageSetup, outputFile)
                    if (!printed) {
                      renderPaginatedCanvasFallback(view, pageSetup, outputFile)
                    }
                    cleanup()
                    if (cont.isActive) cont.resume(outputFile)
                  } catch (e: Throwable) {
                    cleanup()
                    if (cont.isActive) cont.resumeWithException(e)
                  }
                }, 300L)
              }, delayMs)
            }
          }

        loadAction(webView)
      }
    }

  private fun printAdapterToFile(webView: WebView, pageSetup: PageSetupConfig, outputFile: File): Boolean {
    return runCatching {
      val rect = pageSetup.toPdRectangle()
      val widthMils = ((rect.width / 72f) * 1000f).roundToInt().coerceAtLeast(3000)
      val heightMils = ((rect.height / 72f) * 1000f).roundToInt().coerceAtLeast(3000)
      val marginTopMils = ((pageSetup.marginTopPt / 72f) * 1000f).roundToInt()
      val marginBottomMils = ((pageSetup.marginBottomPt / 72f) * 1000f).roundToInt()
      val marginLeftMils = ((pageSetup.marginLeftPt / 72f) * 1000f).roundToInt()
      val marginRightMils = ((pageSetup.marginRightPt / 72f) * 1000f).roundToInt()

      val attrs =
        PrintAttributes.Builder()
          .setMediaSize(PrintAttributes.MediaSize("CUSTOM", "Page", widthMils, heightMils))
          .setResolution(PrintAttributes.Resolution("pdf", "pdf", 300, 300))
          .setMinMargins(PrintAttributes.Margins(marginLeftMils, marginTopMils, marginRightMils, marginBottomMils))
          .build()

      val adapter = webView.createPrintDocumentAdapter("PDF_Tools_WebPage")
      val layoutCbCtor = PrintDocumentAdapter.LayoutResultCallback::class.java.getDeclaredConstructor().apply { isAccessible = true }
      val writeCbCtor = PrintDocumentAdapter.WriteResultCallback::class.java.getDeclaredConstructor().apply { isAccessible = true }
      outputFile.parentFile?.mkdirs()
      val pfd = ParcelFileDescriptor.open(outputFile, ParcelFileDescriptor.MODE_CREATE or ParcelFileDescriptor.MODE_TRUNCATE or ParcelFileDescriptor.MODE_WRITE_ONLY)
      try {
        val layoutCb = layoutCbCtor.newInstance()
        val writeCb = writeCbCtor.newInstance()
        adapter.onStart()
        adapter.onLayout(null, attrs, CancellationSignal(), layoutCb, null)
        adapter.onWrite(arrayOf(PageRange.ALL_PAGES), pfd, CancellationSignal(), writeCb)
        adapter.onFinish()
      } finally {
        runCatching { pfd.close() }
      }
      outputFile.isFile && outputFile.length() > 256L
    }.getOrDefault(false)
  }

  /**
   * Paginated fallback slicing WebView content height across exact print-sized pages (never 1 tall screenshot).
   */
  private fun renderPaginatedCanvasFallback(webView: WebView, pageSetup: PageSetupConfig, outputFile: File) {
    val rect = pageSetup.toPdRectangle()
    val pageW = rect.width.roundToInt().coerceAtLeast(300)
    val pageH = rect.height.roundToInt().coerceAtLeast(300)
    val marginL = pageSetup.marginLeftPt
    val marginT = pageSetup.marginTopPt
    val usableW = (pageW - marginL - pageSetup.marginRightPt).coerceAtLeast(100f)
    val usableH = (pageH - marginT - pageSetup.marginBottomPt).coerceAtLeast(100f)

    val viewW = webView.width.coerceAtLeast(400)
    val contentH = (webView.contentHeight * webView.scale).roundToInt().coerceAtLeast(webView.height.coerceAtLeast(600))
    val scale = usableW / viewW.toFloat()
    val sliceHeightInViewPx = (usableH / scale).roundToInt().coerceAtLeast(200)
    val totalPages = ceil(contentH.toDouble() / sliceHeightInViewPx.toDouble()).toInt().coerceIn(1, 50)

    val pdfDoc = PdfDocument()
    try {
      for (p in 0 until totalPages) {
        val pageInfo = PdfDocument.PageInfo.Builder(pageW, pageH, p + 1).create()
        val page = pdfDoc.startPage(pageInfo)
        val canvas = page.canvas
        canvas.save()
        canvas.translate(marginL, marginT)
        canvas.clipRect(0f, 0f, usableW, usableH)
        canvas.scale(scale, scale)
        canvas.translate(0f, -(p * sliceHeightInViewPx).toFloat())
        webView.draw(canvas)
        canvas.restore()
        pdfDoc.finishPage(page)
      }
      outputFile.parentFile?.mkdirs()
      FileOutputStream(outputFile).use { pdfDoc.writeTo(it) }
    } finally {
      pdfDoc.close()
    }
  }
}

/**
 * HTTP client for the optional self-hosted conversion server (used by PUB, PS, OFD,
 * and "Retry with server" fallback when a server URL is configured in Settings).
 */
@Singleton
class ServerConversionClient @Inject constructor() {
  private val httpClient: OkHttpClient =
    OkHttpClient.Builder()
      .connectTimeout(25, TimeUnit.SECONDS)
      .readTimeout(120, TimeUnit.SECONDS)
      .writeTimeout(120, TimeUnit.SECONDS)
      .build()

  suspend fun convertViaServer(
    serverBaseUrl: String,
    toolId: String,
    inputFile: File,
    outputExtension: String,
    outputFile: File,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): Result<File> =
    withContext(Dispatchers.IO) {
      val trimmedBase = serverBaseUrl.trim().trimEnd('/')
      if (trimmedBase.isBlank()) {
        return@withContext Result.failure(
          ConversionError.EngineUnavailable(
            engine = ConverterEngine.SERVER,
            reason = "This format needs the optional conversion server. Configure your server URL in Settings.",
          )
        )
      }
      if (!trimmedBase.startsWith("http://", true) && !trimmedBase.startsWith("https://", true)) {
        return@withContext Result.failure(
          ConversionError.EngineUnavailable(
            engine = ConverterEngine.SERVER,
            reason = "Server URL must start with http:// or https://.",
          )
        )
      }

      runCatching {
        onProgress(0.2f, "Uploading to conversion server…")
        val mediaType = "application/octet-stream".toMediaTypeOrNull()
        val body =
          MultipartBody.Builder()
            .setType(MultipartBody.FORM)
            .addFormDataPart("toolId", toolId)
            .addFormDataPart("targetExtension", outputExtension)
            .addFormDataPart("file", inputFile.name, inputFile.asRequestBody(mediaType))
            .build()
        val request =
          Request.Builder()
            .url("$trimmedBase/api/v1/convert")
            .post(body)
            .build()

        onProgress(0.55f, "Converting on server…")
        httpClient.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            error("Conversion server returned HTTP ${response.code}: ${response.message}")
          }
          val respBody = response.body ?: error("Conversion server returned an empty response.")
          outputFile.parentFile?.mkdirs()
          respBody.byteStream().use { input ->
            FileOutputStream(outputFile).use { out ->
              input.copyTo(out)
            }
          }
        }
        onProgress(1f, "Done")
        outputFile
      }
    }
}
