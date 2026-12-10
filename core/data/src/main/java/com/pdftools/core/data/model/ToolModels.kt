package com.pdftools.core.data.model

import kotlinx.serialization.Serializable

/**
 * Matches the PDF24 "All Tools" categories in exact display order,
 * with Desktop adapted as Extras for Android.
 */
@Serializable
enum class ToolCategory(val id: String, val sortOrder: Int) {
  FREQUENTLY_USED("frequently_used", 0),
  CREATE("create", 1),
  INVOICES("invoices", 2),
  EDIT("edit", 3),
  ORGANIZE("organize", 4),
  OPTIMIZE_REPAIR("optimize_repair", 5),
  SECURITY_PRIVACY("security_privacy", 6),
  VIEW_CHECK("view_check", 7),
  CONVERT_TO_PDF("convert_to_pdf", 8),
  CONVERT_FROM_PDF("convert_from_pdf", 9),
  CONVERT_IMAGES("convert_images", 10),
  EXTRAS("extras", 11),
}

/**
 * Selects where a converter or tool executes.
 * ON_DEVICE is the default wherever an Android-compatible library exists.
 */
@Serializable
enum class ConverterEngine {
  ON_DEVICE,
  SERVER,
  COMMERCIAL_SDK,
}

/**
 * Legacy execution-mode descriptor retained alongside ConverterEngine for non-converter tools.
 */
@Serializable
enum class ExecutionMode {
  ON_DEVICE,
  SERVER_OPTIONAL,
  SERVER_REQUIRED,
}

/**
 * Logical input categories mapped to SAF MIME types.
 */
@Serializable
enum class ToolInputType(val mimeTypes: List<String>) {
  PDF(listOf("application/pdf")),
  IMAGE_ANY(listOf("image/*")),
  IMAGE_JPG(listOf("image/jpeg")),
  IMAGE_PNG(listOf("image/png")),
  IMAGE_WEBP(listOf("image/webp")),
  IMAGE_HEIC(listOf("image/heic", "image/heif", "image/*")),
  IMAGE_SVG(listOf("image/svg+xml", "*/*")),
  IMAGE_TIFF(listOf("image/tiff", "image/*")),
  OFFICE_WORD(
    listOf(
      "application/vnd.openxmlformats-officedocument.wordprocessingml.document",
      "application/msword",
      "*/*",
    )
  ),
  OFFICE_POWERPOINT(
    listOf(
      "application/vnd.openxmlformats-officedocument.presentationml.presentation",
      "application/vnd.ms-powerpoint",
      "*/*",
    )
  ),
  OFFICE_EXCEL(
    listOf(
      "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet",
      "application/vnd.ms-excel",
      "*/*",
    )
  ),
  OFFICE_OPENDOC(
    listOf(
      "application/vnd.oasis.opendocument.text",
      "application/vnd.oasis.opendocument.spreadsheet",
      "application/vnd.oasis.opendocument.presentation",
      "application/vnd.oasis.opendocument.graphics",
      "*/*",
    )
  ),
  TEXT_MARKUP(listOf("text/plain", "text/markdown", "text/rtf", "application/rtf", "*/*")),
  XML(listOf("application/xml", "text/xml", "*/*")),
  EMAIL(listOf("message/rfc822", "*/*")),
  EBOOK(listOf("application/epub+zip", "*/*")),
  ANY_FILE(listOf("*/*")),
  NONE(emptyList()),
}

/**
 * Semantic icon identifiers mapped to Material Symbols in :core:ui.
 */
@Serializable
enum class ToolIcon {
  MERGE,
  SPLIT,
  COMPRESS,
  EDIT,
  SIGN,
  CREATE_PDF,
  WRITE_PDF,
  CAMERA_SCAN,
  STRAIGHTEN,
  WEBPAGE,
  IMAGES_TO_PDF,
  COLLAGE,
  CARD,
  FORM,
  JOB_APPLICATION,
  QR_CODE,
  INVOICE,
  INVOICE_VISUAL,
  E_INVOICE,
  PDF_TO_EINVOICE,
  XML_TO_PDF,
  VALIDATE_EINVOICE,
  ANNOTATE,
  FILL_FORM,
  MAKE_FILLABLE,
  WATERMARK,
  PAGE_NUMBERS,
  HEADER_FOOTER,
  OVERLAY,
  CROP,
  PAGE_SIZE,
  EDIT_INFO,
  PDF_INFO,
  ASSEMBLE,
  REARRANGE,
  REMOVE_PAGES,
  EXTRACT_PAGES,
  ROTATE,
  PAGES_PER_SHEET,
  PRINT,
  BOOKLET,
  POSTER,
  HALVE,
  BOOKMARK,
  EXTRACT_IMAGES,
  COPY_TEXT,
  GRAYSCALE,
  INVERT_COLORS,
  WEB_OPTIMIZE,
  OCR,
  REPAIR,
  RASTERIZE,
  FLATTEN,
  PDF_A,
  PROTECT,
  UNLOCK,
  REDACT,
  REMOVE_METADATA,
  PASSWORD_GEN,
  VIEW_PDF,
  COMPARE,
  SEARCH_PDF,
  CHECK_PDFA,
  VERIFY_SIGN,
  VIEWER_PREFS,
  CONVERTER_HUB,
  CONVERT_TO_PDF,
  CONVERT_FROM_PDF,
  WORD,
  POWERPOINT,
  EXCEL,
  PUBLISHER,
  IMAGE_FILE,
  TEXT_FILE,
  CODE_MARKUP,
  EMAIL_FILE,
  EBOOK_FILE,
  CONVERT_IMAGE,
  PRINTER_SERVICE,
  READER,
  FILE_MANAGER,
}

@Serializable
enum class ThemeMode {
  DARK,
  LIGHT,
  SYSTEM,
}

@Serializable
enum class ToolViewMode {
  LARGE_GRID,
  SMALL_GRID,
  LIST,
  COMPACT_LIST,
  DETAILED_LIST,
}

@Serializable
enum class AppLanguage(val tag: String, val nativeLabel: String) {
  ENGLISH("en", "English"),
  HINDI("hi", "हिन्दी"),
}

/**
 * Central metadata definition for every tool in PDF Tools.
 */
data class ToolDefinition(
  val id: String,
  val primaryCategory: ToolCategory,
  val additionalCategories: Set<ToolCategory> = emptySet(),
  val icon: ToolIcon,
  val inputTypes: List<ToolInputType>,
  val allowMultiFile: Boolean = false,
  val supportsReorder: Boolean = false,
  val executionMode: ExecutionMode = ExecutionMode.ON_DEVICE,
  val engine: ConverterEngine = ConverterEngine.ON_DEVICE,
  val fidelityNote: String? = null,
  val isFrequentlyUsedDefault: Boolean = false,
  val implemented: Boolean = false,
  val handlerKey: String = id,
  val searchAliases: List<String> = emptyList(),
) {
  val usesServerBadge: Boolean
    get() = engine == ConverterEngine.SERVER

  val canUseServer: Boolean
    get() = engine == ConverterEngine.SERVER || executionMode != ExecutionMode.ON_DEVICE

  val allCategories: Set<ToolCategory>
    get() = setOf(primaryCategory) + additionalCategories

  val acceptedMimeTypes: Array<String>
    get() = inputTypes.flatMap { it.mimeTypes }.distinct().toTypedArray()
}
