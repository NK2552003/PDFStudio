package com.example.printer

import android.content.Intent
import android.os.CancellationSignal
import android.os.ParcelFileDescriptor
import android.print.PrintAttributes
import android.print.PrinterCapabilitiesInfo
import android.print.PrinterId
import android.print.PrinterInfo
import android.printservice.PrintJob
import android.printservice.PrintService
import android.printservice.PrinterDiscoverySession
import com.example.MainActivity
import com.pdftools.core.data.local.LibraryFileEntity
import com.pdftools.core.data.repository.LibraryRepository
import com.pdftools.core.pdf.PdfWorkspaceManager
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.io.MemoryUsageSetting
import com.tom_roush.pdfbox.pdmodel.PDDocument
import dagger.hilt.android.AndroidEntryPoint
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.io.IOException
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentHashMap
import javax.inject.Inject

/**
 * Android PrintService exposing the virtual printer "PDF Tools – Save as PDF".
 * Streams large print jobs off-thread from ParcelFileDescriptor into the private app library,
 * records source app, timestamp, and page count in Room, and opens the Printer Job Result screen.
 */
@AndroidEntryPoint
class PdfToolsPrintService : PrintService() {

  @Inject lateinit var workspaceManager: PdfWorkspaceManager
  @Inject lateinit var libraryRepository: LibraryRepository

  private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
  private val activeJobs = ConcurrentHashMap<String, Job>()

  override fun onCreate() {
    super.onCreate()
    PDFBoxResourceLoader.init(applicationContext)
  }

  override fun onDestroy() {
    activeJobs.values.forEach { it.cancel() }
    activeJobs.clear()
    serviceScope.cancel()
    super.onDestroy()
  }

  override fun onCreatePrinterDiscoverySession(): PrinterDiscoverySession {
    val printerId = generatePrinterId(VIRTUAL_PRINTER_LOCAL_ID)
    return PdfToolsDiscoverySession(printerId)
  }

  override fun onPrintJobQueued(printJob: PrintJob) {
    if (printJob.isQueued) {
      printJob.start()
    }
    val jobKey = printJob.id?.toString() ?: System.nanoTime().toString()
    val info = printJob.info
    val rawLabel = info.label?.takeIf { it.isNotBlank() } ?: defaultJobLabel()
    val sourceApp = resolveSourceAppLabel(printJob)
    val docData: ParcelFileDescriptor? = printJob.document?.data

    if (docData == null) {
      printJob.fail("No document stream received from printing app.")
      return
    }

    val coroutineJob = serviceScope.launch {
      var targetFile: File? = null
      try {
        workspaceManager.ensureDiskSpaceAvailable(8L * 1024L * 1024L)
        val outFile = workspaceManager.createLibraryFile(rawLabel, "pdf")
        targetFile = outFile

        // Stream off-thread in 64 KB chunks to support large multi-hundred-MB documents
        docData.use { pfd ->
          FileInputStream(pfd.fileDescriptor).use { input ->
            outFile.outputStream().use { output ->
              val buffer = ByteArray(64 * 1024)
              var bytesRead: Int
              while (input.read(buffer).also { bytesRead = it } != -1) {
                if (!isActive || printJob.isCancelled) {
                  throw CancellationExceptionInternal()
                }
                output.write(buffer, 0, bytesRead)
              }
              output.flush()
            }
          }
        }

        if (outFile.length() == 0L) {
          outFile.delete()
          withContext(Dispatchers.Main) {
            if (!printJob.isCancelled) {
              printJob.fail("Received an empty PDF document.")
            }
          }
          return@launch
        }

        val pageCount = runCatching {
          PDDocument.load(outFile, MemoryUsageSetting.setupTempFileOnly()).use { it.numberOfPages }
        }.getOrElse {
          info.pages?.size ?: 1
        }

        val entryId = libraryRepository.addLibraryFile(
          LibraryFileEntity(
            displayName = outFile.name,
            filePath = outFile.absolutePath,
            mimeType = "application/pdf",
            fileSizeBytes = outFile.length(),
            pageCount = pageCount,
            source = "PRINTER",
            sourceApp = sourceApp,
          )
        )

        withContext(Dispatchers.Main) {
          if (!printJob.isCancelled) {
            printJob.complete()
            launchResultScreen(
              libraryId = entryId,
              filePath = outFile.absolutePath,
              displayName = outFile.name,
              sourceApp = sourceApp,
              pageCount = pageCount,
              fileSizeBytes = outFile.length(),
            )
          }
        }
      } catch (_: CancellationExceptionInternal) {
        targetFile?.delete()
        withContext(Dispatchers.Main) {
          if (!printJob.isCancelled && !printJob.isCompleted && !printJob.isFailed) {
            printJob.cancel()
          }
        }
      } catch (io: IOException) {
        targetFile?.delete()
        val msg = if (io.message?.contains("ENOSPC", ignoreCase = true) == true ||
          io.message?.contains("storage space", ignoreCase = true) == true
        ) {
          "Not enough storage space to save printed PDF."
        } else {
          io.message ?: "Failed to read printed PDF stream."
        }
        withContext(Dispatchers.Main) {
          if (!printJob.isCancelled && !printJob.isCompleted) {
            printJob.fail(msg)
          }
        }
      } catch (t: Throwable) {
        targetFile?.delete()
        withContext(Dispatchers.Main) {
          if (!printJob.isCancelled && !printJob.isCompleted) {
            printJob.fail(t.message ?: "Unexpected error saving PDF.")
          }
        }
      } finally {
        activeJobs.remove(jobKey)
      }
    }
    activeJobs[jobKey] = coroutineJob
  }

  override fun onRequestCancelPrintJob(printJob: PrintJob) {
    val jobKey = printJob.id?.toString()
    if (jobKey != null) {
      activeJobs.remove(jobKey)?.cancel()
    }
    if (!printJob.isCompleted && !printJob.isFailed && !printJob.isCancelled) {
      printJob.cancel()
    }
  }

  private fun resolveSourceAppLabel(printJob: PrintJob): String {
    val tag = runCatching { printJob.tag }.getOrNull()?.takeIf { it.isNotBlank() }
    if (tag != null) return tag
    val label = printJob.info.label?.takeIf { it.isNotBlank() }
    return if (label != null && label.contains(" - ")) {
      label.substringAfterLast(" - ").take(40)
    } else {
      "Android Print"
    }
  }

  private fun defaultJobLabel(): String {
    val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
    return "Printed_$stamp"
  }

  private fun launchResultScreen(
    libraryId: Long,
    filePath: String,
    displayName: String,
    sourceApp: String,
    pageCount: Int,
    fileSizeBytes: Long,
  ) {
    val intent = Intent(this, MainActivity::class.java).apply {
      action = MainActivity.ACTION_OPEN_PRINTER_RESULT
      flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
      putExtra(MainActivity.EXTRA_PRINTER_LIBRARY_ID, libraryId)
      putExtra(MainActivity.EXTRA_PRINTER_FILE_PATH, filePath)
      putExtra(MainActivity.EXTRA_PRINTER_DISPLAY_NAME, displayName)
      putExtra(MainActivity.EXTRA_PRINTER_SOURCE_APP, sourceApp)
      putExtra(MainActivity.EXTRA_PRINTER_PAGE_COUNT, pageCount)
      putExtra(MainActivity.EXTRA_PRINTER_FILE_SIZE, fileSizeBytes)
    }
    runCatching { startActivity(intent) }
  }

  private inner class PdfToolsDiscoverySession(
    private val printerId: PrinterId,
  ) : PrinterDiscoverySession() {

    private fun buildPrinterInfo(): PrinterInfo {
      val capabilities = PrinterCapabilitiesInfo.Builder(printerId)
        .addMediaSize(PrintAttributes.MediaSize.ISO_A4, true)
        .addMediaSize(PrintAttributes.MediaSize.NA_LETTER, false)
        .addMediaSize(PrintAttributes.MediaSize.ISO_A5, false)
        .addMediaSize(PrintAttributes.MediaSize.NA_LEGAL, false)
        .addResolution(PrintAttributes.Resolution("300dpi", "Standard (300 DPI)", 300, 300), true)
        .addResolution(PrintAttributes.Resolution("600dpi", "High (600 DPI)", 600, 600), false)
        .setColorModes(
          PrintAttributes.COLOR_MODE_COLOR or PrintAttributes.COLOR_MODE_MONOCHROME,
          PrintAttributes.COLOR_MODE_COLOR,
        )
        .setMinMargins(PrintAttributes.Margins.NO_MARGINS)
        .build()

      return PrinterInfo.Builder(printerId, VIRTUAL_PRINTER_NAME, PrinterInfo.STATUS_IDLE)
        .setDescription("Save directly into PDF Tools Library for post-processing")
        .setCapabilities(capabilities)
        .build()
    }

    override fun onStartPrinterDiscovery(priorityList: MutableList<PrinterId>) {
      addPrinters(listOf(buildPrinterInfo()))
    }

    override fun onStopPrinterDiscovery() = Unit

    override fun onValidatePrinters(printerIds: MutableList<PrinterId>) {
      if (printerId in printerIds) {
        addPrinters(listOf(buildPrinterInfo()))
      }
    }

    override fun onStartPrinterStateTracking(printerId: PrinterId) {
      if (printerId == this.printerId) {
        addPrinters(listOf(buildPrinterInfo()))
      }
    }

    override fun onStopPrinterStateTracking(printerId: PrinterId) = Unit

    override fun onDestroy() = Unit
  }

  private class CancellationExceptionInternal : Exception()

  companion object {
    const val VIRTUAL_PRINTER_LOCAL_ID = "pdf_tools_save_as_pdf"
    const val VIRTUAL_PRINTER_NAME = "PDF Tools – Save as PDF"
  }
}
