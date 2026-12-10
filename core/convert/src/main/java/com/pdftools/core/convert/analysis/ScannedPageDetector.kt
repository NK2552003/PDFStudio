package com.pdftools.core.convert.analysis

import kotlin.math.max
import kotlin.math.min

enum class PageContentType {
  TEXT,
  SCANNED,
  MIXED,
}

data class PageClassification(
  val pageIndex: Int,
  val contentType: PageContentType,
  val textAreaRatio: Float,
  val imageAreaRatio: Float,
  val characterCount: Int,
  val brokenToUnicode: Boolean,
  val shouldRunOcr: Boolean,
  val reason: String,
)

/**
 * Classifies each analyzed PDF page as TEXT, SCANNED, or MIXED by comparing text coverage
 * against embedded image coverage, and triggers OCR automatically when a page is scanned
 * or has a broken ToUnicode CMap.
 */
object ScannedPageDetector {

  fun classify(
    analysis: PdfPageAnalysis,
    ocrEnabled: Boolean = true,
  ): PageClassification {
    val pageArea = max(1f, analysis.widthPt * analysis.heightPt)

    val textArea =
      analysis.textRuns.sumOf { run ->
        (run.width.coerceAtLeast(0f) * run.height.coerceAtLeast(0f)).toDouble()
      }.toFloat()
    val textRatio = (textArea / pageArea).coerceIn(0f, 1f)

    // Measure union-approximated image coverage (clamped to page bounds)
    val imageArea =
      analysis.embeddedImages.sumOf { img ->
        val w = min(img.width, analysis.widthPt).coerceAtLeast(0f)
        val h = min(img.height, analysis.heightPt).coerceAtLeast(0f)
        (w * h).toDouble()
      }.toFloat()
    val imageRatio = (imageArea / pageArea).coerceIn(0f, 1f)

    val charCount = analysis.rawText.count { !it.isWhitespace() }

    if (analysis.hasBrokenToUnicode) {
      return PageClassification(
        pageIndex = analysis.pageIndex,
        contentType = PageContentType.SCANNED,
        textAreaRatio = textRatio,
        imageAreaRatio = imageRatio,
        characterCount = charCount,
        brokenToUnicode = true,
        shouldRunOcr = true, // Always fall back to OCR on broken ToUnicode maps when possible
        reason = "Page ${analysis.pageIndex + 1} has a broken ToUnicode font map; OCR fallback recommended.",
      )
    }

    val type =
      when {
        // Scanned page: large image covering >= 45% of page and very little selectable text
        imageRatio >= 0.45f && charCount < 25 -> PageContentType.SCANNED
        // Empty text layer with any image present -> scanned
        charCount == 0 && analysis.embeddedImages.isNotEmpty() -> PageContentType.SCANNED
        // Mixed page: significant image area alongside real text
        imageRatio >= 0.25f && charCount >= 25 -> PageContentType.MIXED
        // Text-dominant page
        else -> PageContentType.TEXT
      }

    val shouldOcr =
      when (type) {
        PageContentType.SCANNED -> ocrEnabled
        PageContentType.MIXED -> ocrEnabled && charCount < 40 && imageRatio >= 0.55f
        PageContentType.TEXT -> false
      }

    val reason =
      when (type) {
        PageContentType.SCANNED -> "Page ${analysis.pageIndex + 1} appears scanned (image coverage ${(imageRatio * 100).toInt()}%, $charCount chars)."
        PageContentType.MIXED -> "Page ${analysis.pageIndex + 1} contains both text and large imagery."
        PageContentType.TEXT -> "Page ${analysis.pageIndex + 1} has an embedded text layer ($charCount chars)."
      }

    return PageClassification(
      pageIndex = analysis.pageIndex,
      contentType = type,
      textAreaRatio = textRatio,
      imageAreaRatio = imageRatio,
      characterCount = charCount,
      brokenToUnicode = false,
      shouldRunOcr = shouldOcr,
      reason = reason,
    )
  }
}
