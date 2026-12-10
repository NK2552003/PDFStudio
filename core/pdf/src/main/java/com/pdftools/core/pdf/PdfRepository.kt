package com.pdftools.core.pdf

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.pdf.PdfRenderer
import android.net.Uri
import android.os.ParcelFileDescriptor
import android.util.LruCache
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.encryption.InvalidPasswordException
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton

/** Typed PDF exceptions surfaced consistently across all Organize and Security workflows. */
open class PdfDocumentException(message: String, cause: Throwable? = null) : Exception(message, cause)

class PdfPasswordRequiredException(
  val fileName: String,
  message: String = "This PDF is password-protected.",
  cause: Throwable? = null,
) : PdfDocumentException(message, cause)

class PdfWrongPasswordException(
  message: String = "Incorrect password. Please try again.",
  cause: Throwable? = null,
) : PdfDocumentException(message, cause)

class PdfCorruptedException(
  message: String = "Unable to read PDF. The file may be corrupted or unsupported.",
  cause: Throwable? = null,
) : PdfDocumentException(message, cause)

data class PdfPageSizeInfo(
  val pageIndex: Int,
  val widthPt: Float,
  val heightPt: Float,
  val rotationDegrees: Int,
)

data class PdfInspectionInfo(
  val tempFile: File,
  val displayName: String,
  val sizeBytes: Long,
  val pageCount: Int,
  val isEncrypted: Boolean,
  val unlockedWithPassword: String? = null,
  val pageSizes: List<PdfPageSizeInfo> = emptyList(),
  val hasBookmarks: Boolean = false,
  val hasFormFields: Boolean = false,
)

/**
 * Central repository for opening PDFs with low-memory streaming, detecting encryption,
 * reading metadata/page counts, and rendering page thumbnails with an in-memory LRU Bitmap cache.
 */
@Singleton
class PdfRepository @Inject constructor(
  @ApplicationContext private val context: Context,
  private val workspaceManager: PdfWorkspaceManager,
) {
  private val renderMutex = Mutex()

  // Keep up to 1/8th of available VM heap (capped at 32 MB) for page thumbnails.
  private val maxCacheKb = ((Runtime.getRuntime().maxMemory() / 1024L) / 8L).toInt().coerceIn(4096, 32768)

  private val thumbnailCache =
    object : LruCache<String, Bitmap>(maxCacheKb) {
      override fun sizeOf(key: String, value: Bitmap): Int = (value.byteCount / 1024).coerceAtLeast(1)
    }

  /**
   * Copies [uri] into temp storage and inspects page count, encryption, and page sizes.
   * Throws [PdfPasswordRequiredException] if encrypted and [password] is null,
   * [PdfWrongPasswordException] if [password] fails, or [PdfCorruptedException] if invalid.
   */
  suspend fun inspectUri(
    uri: Uri,
    displayName: String? = null,
    password: String? = null,
  ): PdfInspectionInfo =
    withContext(Dispatchers.IO) {
      val picked = workspaceManager.inspectUri(uri)
      val name = displayName ?: picked.displayName
      val tempFile = workspaceManager.copyUriToTempFile(uri, prefix = "inspect_", extension = ".pdf")
      inspectFile(tempFile, name, password)
    }

  /**
   * Inspects an already-local [file] using low-memory temp-file streaming.
   */
  suspend fun inspectFile(
    file: File,
    displayName: String = file.name,
    password: String? = null,
  ): PdfInspectionInfo =
    withContext(Dispatchers.IO) {
      if (!file.exists() || file.length() == 0L) {
        throw PdfCorruptedException("Selected PDF file is empty or missing.")
      }
      val doc =
        try {
          if (password != null) {
            PDDocument.load(file, password, MemoryUsageSetting.setupTempFileOnly())
          } else {
            PDDocument.load(file, MemoryUsageSetting.setupTempFileOnly())
          }
        } catch (e: InvalidPasswordException) {
          if (password == null) {
            throw PdfPasswordRequiredException(displayName, cause = e)
          } else {
            throw PdfWrongPasswordException(cause = e)
          }
        } catch (e: Exception) {
          throw PdfCorruptedException("Could not open $displayName: ${e.message ?: "invalid PDF"}", e)
        }

      doc.use { pd ->
        val encrypted = pd.isEncrypted
        val count = pd.numberOfPages
        val sizes =
          (0 until count).map { idx ->
            val page = pd.getPage(idx)
            val box = page.cropBox ?: page.mediaBox
            PdfPageSizeInfo(
              pageIndex = idx,
              widthPt = box.width,
              heightPt = box.height,
              rotationDegrees = page.rotation,
            )
          }
        val hasOutline = pd.documentCatalog?.documentOutline?.firstChild != null
        val hasForms = (pd.documentCatalog?.acroForm?.fields?.isNotEmpty() == true)
        PdfInspectionInfo(
          tempFile = file,
          displayName = displayName,
          sizeBytes = file.length(),
          pageCount = count,
          isEncrypted = encrypted,
          unlockedWithPassword = if (encrypted) password else null,
          pageSizes = sizes,
          hasBookmarks = hasOutline,
          hasFormFields = hasForms,
        )
      }
    }

  /**
   * Ensures a local PDF file is decrypted into a temp file if [password] was supplied so Android's
   * native [PdfRenderer] (which does not accept passwords) can render thumbnails cleanly.
   */
  suspend fun prepareRenderableFile(sourceFile: File, password: String?): File =
    withContext(Dispatchers.IO) {
      if (password.isNullOrEmpty()) return@withContext sourceFile
      val decrypted = File.createTempFile("render_dec_", ".pdf", workspaceManager.tempDir)
      PDDocument.load(sourceFile, password, MemoryUsageSetting.setupTempFileOnly()).use { doc ->
        doc.isAllSecurityToBeRemoved = true
        doc.save(decrypted)
      }
      decrypted
    }

  /**
   * Renders [pageIndex] (0-based) of [file] at [targetWidthPx] using Android [PdfRenderer] with
   * LRU caching and white page background. Returns null if the file cannot be rendered.
   */
  suspend fun renderPageThumbnail(
    file: File,
    pageIndex: Int,
    targetWidthPx: Int = 260,
    rotationOverrideDegrees: Int = 0,
  ): Bitmap? {
    val cacheKey = "${file.absolutePath}:${file.lastModified()}:$pageIndex:$targetWidthPx:$rotationOverrideDegrees"
    thumbnailCache.get(cacheKey)?.let { if (!it.isRecycled) return it }

    return withContext(Dispatchers.IO) {
      renderMutex.withLock {
        thumbnailCache.get(cacheKey)?.let { if (!it.isRecycled) return@withLock it }
        runCatching {
          ParcelFileDescriptor.open(file, ParcelFileDescriptor.MODE_READ_ONLY).use { pfd ->
            PdfRenderer(pfd).use { renderer ->
              if (pageIndex !in 0 until renderer.pageCount) return@use null
              renderer.openPage(pageIndex).use { page ->
                val aspect = if (page.width > 0) page.height.toFloat() / page.width.toFloat() else 1.414f
                val w = targetWidthPx.coerceIn(64, 1600)
                val h = (w * aspect).toInt().coerceIn(64, 2400)
                val bitmap = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                Canvas(bitmap).drawColor(Color.WHITE)
                page.render(bitmap, null, null, PdfRenderer.Page.RENDER_MODE_FOR_DISPLAY)
                val finalBmp =
                  if (rotationOverrideDegrees % 360 != 0) {
                    val matrix = android.graphics.Matrix().apply {
                      postRotate(rotationOverrideDegrees.toFloat())
                    }
                    Bitmap.createBitmap(bitmap, 0, 0, bitmap.width, bitmap.height, matrix, true).also {
                      if (it !== bitmap) bitmap.recycle()
                    }
                  } else {
                    bitmap
                  }
                thumbnailCache.put(cacheKey, finalBmp)
                finalBmp
              }
            }
          }
        }.getOrNull()
      }
    }
  }

  fun clearThumbnailCache() {
    thumbnailCache.evictAll()
  }
}
