package com.pdftools.core.pdf

import android.content.Context
import android.os.Bundle
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PageRange
import android.print.PrintAttributes
import android.print.PrintDocumentAdapter
import android.print.PrintDocumentInfo
import android.print.PrintManager
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import java.io.File
import java.io.FileOutputStream

/**
 * Android PrintManager adapter streaming pages from a local PDF file with support for
 * system-selected page ranges, copies, and duplex mode.
 */
class PdfFilePrintDocumentAdapter(
  private val pdfFile: File,
  private val jobName: String,
  private val password: String? = null,
) : PrintDocumentAdapter() {

  private var totalPages: Int = PrintDocumentInfo.PAGE_COUNT_UNKNOWN

  override fun onLayout(
    oldAttributes: PrintAttributes?,
    newAttributes: PrintAttributes?,
    cancellationSignal: CancellationSignal?,
    callback: LayoutResultCallback,
    extras: Bundle?,
  ) {
    if (cancellationSignal?.isCanceled == true) {
      callback.onLayoutCancelled()
      return
    }
    try {
      totalPages =
        PDDocument.load(pdfFile, password ?: "", MemoryUsageSetting.setupTempFileOnly()).use { doc ->
          doc.numberOfPages
        }
      val info =
        PrintDocumentInfo.Builder(jobName)
          .setContentType(PrintDocumentInfo.CONTENT_TYPE_DOCUMENT)
          .setPageCount(totalPages)
          .build()
      callback.onLayoutFinished(info, true)
    } catch (e: Exception) {
      callback.onLayoutFailed(e.message ?: "Unable to prepare PDF for printing.")
    }
  }

  override fun onWrite(
    pages: Array<out PageRange>?,
    destination: ParcelFileDescriptor,
    cancellationSignal: CancellationSignal?,
    callback: WriteResultCallback,
  ) {
    if (cancellationSignal?.isCanceled == true) {
      callback.onWriteCancelled()
      return
    }
    try {
      val requestedAll =
        pages.isNullOrEmpty() || pages.any { it == PageRange.ALL_PAGES }

      if (requestedAll && password.isNullOrEmpty()) {
        pdfFile.inputStream().use { input ->
          FileOutputStream(destination.fileDescriptor).use { output ->
            val buf = ByteArray(64 * 1024)
            var read: Int
            while (input.read(buf).also { read = it } != -1) {
              if (cancellationSignal?.isCanceled == true) {
                callback.onWriteCancelled()
                return
              }
              output.write(buf, 0, read)
            }
          }
        }
        callback.onWriteFinished(arrayOf(PageRange.ALL_PAGES))
        return
      }

      // Filter requested page ranges into a clean decrypted PDF stream
      PDDocument.load(pdfFile, password ?: "", MemoryUsageSetting.setupTempFileOnly()).use { src ->
        val selectedIndices =
          if (requestedAll) {
            (0 until src.numberOfPages).toList()
          } else {
            val set = linkedSetOf<Int>()
            pages?.forEach { range ->
              val start = range.start.coerceAtLeast(0)
              val end = range.end.coerceAtMost(src.numberOfPages - 1)
              for (i in start..end) set.add(i)
            }
            set.toList()
          }

        PDDocument().use { outDoc ->
          for (idx in selectedIndices) {
            if (cancellationSignal?.isCanceled == true) {
              callback.onWriteCancelled()
              return
            }
            outDoc.importPage(src.getPage(idx))
          }
          FileOutputStream(destination.fileDescriptor).use { outStream ->
            outDoc.save(outStream)
          }
        }
      }

      callback.onWriteFinished(pages ?: arrayOf(PageRange.ALL_PAGES))
    } catch (e: Exception) {
      callback.onWriteFailed(e.message ?: "Failed to write PDF to print spooler.")
    }
  }

  companion object {
    fun printFile(
      context: Context,
      pdfFile: File,
      jobName: String,
      password: String? = null,
      duplexMode: Int = PrintAttributes.DUPLEX_MODE_NONE,
    ) {
      val printManager = context.getSystemService(Context.PRINT_SERVICE) as? PrintManager ?: return
      val attributes =
        PrintAttributes.Builder()
          .setColorMode(PrintAttributes.COLOR_MODE_COLOR)
          .setDuplexMode(duplexMode)
          .build()
      printManager.print(jobName, PdfFilePrintDocumentAdapter(pdfFile, jobName, password), attributes)
    }
  }
}
