package com.pdftools.core.convert

import com.pdftools.core.data.registry.ToolIds

/**
 * Shared format detector and conversion router used by Convert to PDF, Convert from PDF,
 * and Convert Images hubs.
 */
object DocumentFormatDetector {
  fun detectExtension(fileName: String, mimeType: String): String {
    val fromName = fileName.substringAfterLast('.', "").lowercase().trim()
    if (fromName.isNotBlank() && fromName != fileName.lowercase().trim() && fromName.length <= 6) {
      return when (fromName) {
        "jpeg" -> "jpg"
        "heif" -> "heic"
        "tif" -> "tiff"
        "markdown" -> "md"
        "htm" -> "html"
        "eps" -> "ps"
        else -> fromName
      }
    }
    return when (mimeType.lowercase().substringBefore(';').trim()) {
      "application/pdf" -> "pdf"
      "image/jpeg" -> "jpg"
      "image/png" -> "png"
      "image/webp" -> "webp"
      "image/heic", "image/heif" -> "heic"
      "image/svg+xml" -> "svg"
      "image/tiff" -> "tiff"
      "image/gif" -> "gif"
      "text/plain" -> "txt"
      "text/markdown", "text/x-markdown" -> "md"
      "text/html" -> "html"
      "text/rtf", "application/rtf" -> "rtf"
      "application/epub+zip" -> "epub"
      "message/rfc822" -> "eml"
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document" -> "docx"
      "application/msword" -> "doc"
      "application/vnd.openxmlformats-officedocument.presentationml.presentation" -> "pptx"
      "application/vnd.ms-powerpoint" -> "ppt"
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" -> "xlsx"
      "application/vnd.ms-excel" -> "xls"
      "application/vnd.oasis.opendocument.text" -> "odt"
      "application/vnd.oasis.opendocument.spreadsheet" -> "ods"
      "application/vnd.oasis.opendocument.presentation" -> "odp"
      "application/vnd.oasis.opendocument.graphics" -> "odg"
      "application/x-mspublisher", "application/vnd.ms-publisher" -> "pub"
      "application/postscript" -> "ps"
      "application/ofd" -> "ofd"
      else -> "bin"
    }
  }

  /**
   * Maps any input filename/MIME type to its concrete Convert-to-PDF tool ID.
   */
  fun detectConvertToPdfToolId(fileName: String, mimeType: String): String? =
    when (detectExtension(fileName, mimeType)) {
      "docx" -> ToolIds.DOCX_TO_PDF
      "doc" -> ToolIds.DOC_TO_PDF
      "xlsx" -> ToolIds.XLSX_TO_PDF
      "xls" -> ToolIds.XLS_TO_PDF
      "pptx" -> ToolIds.PPTX_TO_PDF
      "ppt" -> ToolIds.PPT_TO_PDF
      "odt" -> ToolIds.ODT_TO_PDF
      "ods" -> ToolIds.ODS_TO_PDF
      "odp" -> ToolIds.ODP_TO_PDF
      "odg" -> ToolIds.ODG_TO_PDF
      "jpg" -> ToolIds.JPG_TO_PDF
      "png" -> ToolIds.PNG_TO_PDF
      "webp" -> ToolIds.WEBP_TO_PDF
      "heic" -> ToolIds.HEIC_TO_PDF
      "svg" -> ToolIds.SVG_TO_PDF
      "tiff" -> ToolIds.TIFF_TO_PDF
      "gif" -> ToolIds.IMAGES_TO_PDF
      "txt", "log", "csv", "json", "xml", "kt", "java", "py", "js", "ts" -> ToolIds.TEXT_TO_PDF
      "rtf" -> ToolIds.RTF_TO_PDF
      "md" -> ToolIds.MARKDOWN_TO_PDF
      "epub" -> ToolIds.EPUB_TO_PDF
      "eml" -> ToolIds.EML_TO_PDF
      "udf" -> ToolIds.UDF_TO_PDF
      "pub" -> ToolIds.PUB_TO_PDF
      "ps" -> ToolIds.PS_TO_PDF
      "ofd" -> ToolIds.OFD_TO_PDF
      "html" -> ToolIds.MARKDOWN_TO_PDF
      else -> null
    }

  fun isServerOnlyExtension(ext: String): Boolean = ext.lowercase() in setOf("pub", "ps", "eps", "ofd")

  fun formatBadgeLabel(fileName: String, mimeType: String): String =
    detectExtension(fileName, mimeType).uppercase()
}
