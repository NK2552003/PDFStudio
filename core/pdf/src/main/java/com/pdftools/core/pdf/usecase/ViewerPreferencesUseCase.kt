package com.pdftools.core.pdf.usecase

import com.tom_roush.pdfbox.cos.COSDictionary
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.pdmodel.PageLayout
import com.tom_roush.pdfbox.pdmodel.PageMode
import com.tom_roush.pdfbox.pdmodel.interactive.action.PDActionGoTo
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageFitWidthDestination
import com.tom_roush.pdfbox.pdmodel.interactive.documentnavigation.destination.PDPageXYZDestination
import com.tom_roush.pdfbox.pdmodel.interactive.viewerpreferences.PDViewerPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.serialization.Serializable
import java.io.File
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.math.roundToInt

enum class ViewerPageLayoutPref(val label: String, val pdfBoxLayout: PageLayout) {
  SINGLE_PAGE("Single page", PageLayout.SINGLE_PAGE),
  CONTINUOUS("Continuous scroll", PageLayout.ONE_COLUMN),
  TWO_UP_CONTINUOUS("Two-up continuous", PageLayout.TWO_COLUMN_LEFT),
  TWO_UP_PAGED("Two-up spread", PageLayout.TWO_PAGE_LEFT),
}

enum class ViewerPageModePref(val label: String, val pdfBoxMode: PageMode) {
  NONE("None (document only)", PageMode.USE_NONE),
  OUTLINES("Show outlines / bookmarks", PageMode.USE_OUTLINES),
  THUMBS("Show page thumbnails", PageMode.USE_THUMBS),
  ATTACHMENTS("Show attachments", PageMode.USE_ATTACHMENTS),
  FULL_SCREEN("Full screen", PageMode.FULL_SCREEN),
}

enum class ViewerInitialZoomMode(val label: String) {
  DEFAULT("Viewer default"),
  FIT_PAGE("Fit page"),
  FIT_WIDTH("Fit width"),
  CUSTOM_PERCENT("Custom %"),
}

enum class ViewerReadingDirection(val label: String) {
  L2R("Left to right (L2R)"),
  R2L("Right to left (R2L)"),
}

enum class ViewerPrintScaling(val label: String) {
  APP_DEFAULT("App default"),
  NONE("None (actual size)"),
}

enum class ViewerDuplexMode(val label: String) {
  NONE("Default"),
  SIMPLEX("Simplex (one-sided)"),
  DUPLEX_FLIP_SHORT_EDGE("Duplex (short edge)"),
  DUPLEX_FLIP_LONG_EDGE("Duplex (long edge)"),
}

@Serializable
data class PdfViewerPreferencesConfig(
  val pageLayout: ViewerPageLayoutPref = ViewerPageLayoutPref.CONTINUOUS,
  val pageMode: ViewerPageModePref = ViewerPageModePref.NONE,
  val initialZoomMode: ViewerInitialZoomMode = ViewerInitialZoomMode.DEFAULT,
  val initialZoomPercent: Int = 100,
  val openToPage1Based: Int = 1,
  val hideToolbar: Boolean = false,
  val hideMenubar: Boolean = false,
  val hideWindowUI: Boolean = false,
  val fitWindow: Boolean = false,
  val centerWindow: Boolean = false,
  val displayDocTitle: Boolean = false,
  val readingDirection: ViewerReadingDirection = ViewerReadingDirection.L2R,
  val printScaling: ViewerPrintScaling = ViewerPrintScaling.APP_DEFAULT,
  val duplex: ViewerDuplexMode = ViewerDuplexMode.NONE,
  val numCopies: Int = 1,
)

data class ViewerPrefsWriteResult(
  val outputFile: File,
  val requested: PdfViewerPreferencesConfig,
  val verified: PdfViewerPreferencesConfig,
  val roundTripMatched: Boolean,
)

/**
 * Reads, writes, and round-trip verifies PDF `ViewerPreferences`, `PageLayout`, `PageMode`,
 * and `OpenAction` dictionaries (ISO 32000-1 §12.2 & §12.3.2).
 */
@Singleton
class ViewerPreferencesUseCase @Inject constructor() {

  companion object {
    private val COS_NUM_COPIES = COSName.getPDFName("NumCopies")
  }

  suspend fun readPreferences(
    file: File,
    password: String? = null,
  ): PdfViewerPreferencesConfig =
    withContext(Dispatchers.IO) {
      PdfBoxLoader.load(file, password).use { doc ->
        val catalog = doc.documentCatalog
        val layout =
          when (runCatching { catalog.pageLayout }.getOrNull()) {
            PageLayout.SINGLE_PAGE -> ViewerPageLayoutPref.SINGLE_PAGE
            PageLayout.ONE_COLUMN -> ViewerPageLayoutPref.CONTINUOUS
            PageLayout.TWO_COLUMN_LEFT, PageLayout.TWO_COLUMN_RIGHT -> ViewerPageLayoutPref.TWO_UP_CONTINUOUS
            PageLayout.TWO_PAGE_LEFT, PageLayout.TWO_PAGE_RIGHT -> ViewerPageLayoutPref.TWO_UP_PAGED
            else -> ViewerPageLayoutPref.CONTINUOUS
          }

        val mode =
          when (runCatching { catalog.pageMode }.getOrNull()) {
            PageMode.USE_OUTLINES -> ViewerPageModePref.OUTLINES
            PageMode.USE_THUMBS -> ViewerPageModePref.THUMBS
            PageMode.USE_ATTACHMENTS -> ViewerPageModePref.ATTACHMENTS
            PageMode.FULL_SCREEN -> ViewerPageModePref.FULL_SCREEN
            else -> ViewerPageModePref.NONE
          }

        var openPage1 = 1
        var zoomMode = ViewerInitialZoomMode.DEFAULT
        var zoomPercent = 100

        val openAction = runCatching { catalog.openAction }.getOrNull()
        val dest: PDPageDestination? =
          when (openAction) {
            is PDPageDestination -> openAction
            is PDActionGoTo -> openAction.destination as? PDPageDestination
            else -> null
          }
        if (dest != null) {
          val idx =
            when {
              dest.page != null -> doc.pages.indexOf(dest.page)
              else -> dest.retrievePageNumber()
            }
          if (idx in 0 until doc.numberOfPages) {
            openPage1 = idx + 1
          }
          when (dest) {
            is PDPageFitDestination -> zoomMode = ViewerInitialZoomMode.FIT_PAGE
            is PDPageFitWidthDestination -> zoomMode = ViewerInitialZoomMode.FIT_WIDTH
            is PDPageXYZDestination -> {
              if (dest.zoom > 0.01f) {
                zoomMode = ViewerInitialZoomMode.CUSTOM_PERCENT
                zoomPercent = (dest.zoom * 100f).roundToInt().coerceIn(25, 400)
              }
            }
          }
        }

        val vp = catalog.viewerPreferences
        val vpDict = vp?.cosObject
        val direction =
          if (vp?.readingDirection == PDViewerPreferences.READING_DIRECTION.R2L.toString()) {
            ViewerReadingDirection.R2L
          } else {
            ViewerReadingDirection.L2R
          }
        val printScaling =
          if (vp?.printScaling == PDViewerPreferences.PRINT_SCALING.None.toString()) {
            ViewerPrintScaling.NONE
          } else {
            ViewerPrintScaling.APP_DEFAULT
          }
        val duplex =
          when (vp?.duplex) {
            PDViewerPreferences.DUPLEX.Simplex.toString() -> ViewerDuplexMode.SIMPLEX
            PDViewerPreferences.DUPLEX.DuplexFlipShortEdge.toString() -> ViewerDuplexMode.DUPLEX_FLIP_SHORT_EDGE
            PDViewerPreferences.DUPLEX.DuplexFlipLongEdge.toString() -> ViewerDuplexMode.DUPLEX_FLIP_LONG_EDGE
            else -> ViewerDuplexMode.NONE
          }
        val numCopies = vpDict?.getInt(COS_NUM_COPIES, 1)?.coerceIn(1, 99) ?: 1

        PdfViewerPreferencesConfig(
          pageLayout = layout,
          pageMode = mode,
          initialZoomMode = zoomMode,
          initialZoomPercent = zoomPercent,
          openToPage1Based = openPage1,
          hideToolbar = vp?.hideToolbar() == true,
          hideMenubar = vp?.hideMenubar() == true,
          hideWindowUI = vp?.hideWindowUI() == true,
          fitWindow = vp?.fitWindow() == true,
          centerWindow = vp?.centerWindow() == true,
          displayDocTitle = vp?.displayDocTitle() == true,
          readingDirection = direction,
          printScaling = printScaling,
          duplex = duplex,
          numCopies = numCopies,
        )
      }
    }

  suspend fun writeAndVerify(
    inputFile: File,
    outputFile: File,
    config: PdfViewerPreferencesConfig,
    password: String? = null,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
  ): ViewerPrefsWriteResult =
    withContext(Dispatchers.IO) {
      onProgress(0.15f, "Opening PDF…")
      PdfBoxLoader.load(inputFile, password).use { doc ->
        if (doc.isEncrypted) doc.isAllSecurityToBeRemoved = true
        val catalog = doc.documentCatalog
        val pageCount = doc.numberOfPages.coerceAtLeast(1)
        val clampedPageIdx = (config.openToPage1Based - 1).coerceIn(0, pageCount - 1)
        val clampedCopies = config.numCopies.coerceIn(1, 99)

        onProgress(0.45f, "Writing ViewerPreferences & OpenAction…")
        catalog.pageLayout = config.pageLayout.pdfBoxLayout
        catalog.pageMode = config.pageMode.pdfBoxMode

        val vp = PDViewerPreferences(COSDictionary()).apply {
          setHideToolbar(config.hideToolbar)
          setHideMenubar(config.hideMenubar)
          setHideWindowUI(config.hideWindowUI)
          setFitWindow(config.fitWindow)
          setCenterWindow(config.centerWindow)
          setDisplayDocTitle(config.displayDocTitle)
          setReadingDirection(
            if (config.readingDirection == ViewerReadingDirection.R2L) {
              PDViewerPreferences.READING_DIRECTION.R2L
            } else {
              PDViewerPreferences.READING_DIRECTION.L2R
            }
          )
          setPrintScaling(
            if (config.printScaling == ViewerPrintScaling.NONE) {
              PDViewerPreferences.PRINT_SCALING.None
            } else {
              PDViewerPreferences.PRINT_SCALING.AppDefault
            }
          )
          when (config.duplex) {
            ViewerDuplexMode.NONE -> Unit
            ViewerDuplexMode.SIMPLEX -> setDuplex(PDViewerPreferences.DUPLEX.Simplex)
            ViewerDuplexMode.DUPLEX_FLIP_SHORT_EDGE -> setDuplex(PDViewerPreferences.DUPLEX.DuplexFlipShortEdge)
            ViewerDuplexMode.DUPLEX_FLIP_LONG_EDGE -> setDuplex(PDViewerPreferences.DUPLEX.DuplexFlipLongEdge)
          }
        }
        if (clampedCopies > 1) {
          vp.cosObject.setInt(COS_NUM_COPIES, clampedCopies)
        } else {
          vp.cosObject.removeItem(COS_NUM_COPIES)
        }
        catalog.viewerPreferences = vp

        val targetPage = doc.getPage(clampedPageIdx)
        val dest: PDPageDestination =
          when (config.initialZoomMode) {
            ViewerInitialZoomMode.FIT_PAGE -> PDPageFitDestination().apply { page = targetPage }
            ViewerInitialZoomMode.FIT_WIDTH -> PDPageFitWidthDestination().apply { page = targetPage }
            ViewerInitialZoomMode.CUSTOM_PERCENT ->
              PDPageXYZDestination().apply {
                page = targetPage
                zoom = config.initialZoomPercent.coerceIn(25, 400) / 100f
              }
            ViewerInitialZoomMode.DEFAULT ->
              PDPageXYZDestination().apply {
                page = targetPage
                zoom = 0f
              }
          }
        catalog.openAction = PDActionGoTo().apply { destination = dest }

        onProgress(0.75f, "Saving updated PDF…")
        outputFile.parentFile?.mkdirs()
        doc.save(outputFile)
      }

      onProgress(0.90f, "Verifying saved ViewerPreferences…")
      val verified = readPreferences(outputFile, password = null)
      val normalizedReq =
        config.copy(
          openToPage1Based = config.openToPage1Based.coerceAtLeast(1),
          numCopies = config.numCopies.coerceIn(1, 99),
          initialZoomPercent =
            if (config.initialZoomMode == ViewerInitialZoomMode.CUSTOM_PERCENT) {
              config.initialZoomPercent.coerceIn(25, 400)
            } else {
              100
            },
        )
      val matched = verified == normalizedReq
      onProgress(1f, if (matched) "Verified preferences match" else "Saved preferences")
      ViewerPrefsWriteResult(
        outputFile = outputFile,
        requested = normalizedReq,
        verified = verified,
        roundTripMatched = matched,
      )
    }
}
