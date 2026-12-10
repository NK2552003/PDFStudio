package com.pdftools.core.data.registry

import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.model.ExecutionMode
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.model.ToolDefinition
import com.pdftools.core.data.model.ToolIcon
import com.pdftools.core.data.model.ToolInputType
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Stable string IDs for all PDF Tools tools, matching the full PDF24 All Tools catalog.
 */
object ToolIds {
  // Hubs
  const val PDF_CONVERTER_HUB = "pdf_converter_hub"
  const val CONVERT_TO_PDF_HUB = "convert_to_pdf_hub"
  const val CONVERT_FROM_PDF_HUB = "convert_from_pdf_hub"

  // Create
  const val CREATE_PDF = "create_pdf"
  const val WRITE_PDF = "write_pdf"
  const val CAMERA_TO_PDF = "camera_to_pdf"
  const val STRAIGHTEN_SCANS = "straighten_scans"
  const val WEBPAGE_TO_PDF = "webpage_to_pdf"
  const val IMAGES_TO_PDF = "images_to_pdf"
  const val PHOTO_COLLAGE = "photo_collage"
  const val CREATE_CARD = "create_card"
  const val CREATE_PDF_FORM = "create_pdf_form"
  const val JOB_APPLICATION_PDF = "job_application_pdf"
  const val GENERATE_QR_CODE = "generate_qr_code"

  // Invoices
  const val CREATE_INVOICE = "create_invoice"
  const val CREATE_INVOICE_VISUAL = "create_invoice_visual"
  const val CREATE_E_INVOICE = "create_e_invoice"
  const val PDF_TO_E_INVOICE = "pdf_to_e_invoice"
  const val XML_E_INVOICE_TO_PDF = "xml_e_invoice_to_pdf"
  const val VALIDATE_E_INVOICE = "validate_e_invoice"

  // Edit
  const val EDIT_PDF = "edit_pdf"
  const val ANNOTATE_PDF = "annotate_pdf"
  const val FILL_PDF = "fill_pdf"
  const val MAKE_PDF_FILLABLE = "make_pdf_fillable"
  const val ADD_WATERMARK = "add_watermark"
  const val ADD_PAGE_NUMBERS = "add_page_numbers"
  const val ADD_HEADER_FOOTER = "add_header_footer"
  const val PDF_OVERLAY = "pdf_overlay"
  const val CROP_PDF = "crop_pdf"
  const val CHANGE_PAGE_SIZE = "change_page_size"
  const val CHANGE_PDF_INFO = "change_pdf_info"
  const val PDF_INFO = "pdf_info"

  // Organize
  const val MERGE_PDF = "merge_pdf"
  const val ASSEMBLE_PDF = "assemble_pdf"
  const val SPLIT_PDF = "split_pdf"
  const val REARRANGE_PAGES = "rearrange_pages"
  const val REMOVE_PAGES = "remove_pages"
  const val EXTRACT_PAGES = "extract_pages"
  const val ROTATE_PAGES = "rotate_pages"
  const val PAGES_PER_SHEET = "pages_per_sheet"
  const val PRINT_PDF = "print_pdf"
  const val CREATE_BOOKLET = "create_booklet"
  const val PRINT_POSTER = "print_poster"
  const val HALVE_PAGES = "halve_pages"
  const val BOOKMARK_PDF = "bookmark_pdf"
  const val EXTRACT_PDF_IMAGES = "extract_pdf_images"
  const val COPY_FROM_PDF = "copy_from_pdf"

  // Optimize & repair
  const val COMPRESS_PDF = "compress_pdf"
  const val PDF_TO_GRAYSCALE = "pdf_to_grayscale"
  const val INVERT_PDF_COLORS = "invert_pdf_colors"
  const val WEB_OPTIMIZE_PDF = "web_optimize_pdf"
  const val PDF_OCR = "pdf_ocr"
  const val REPAIR_PDF = "repair_pdf"
  const val RASTERIZE_PDF = "rasterize_pdf"
  const val FLATTEN_PDF = "flatten_pdf"
  const val PDF_TO_PDFA = "pdf_to_pdfa"

  // Security & privacy
  const val PROTECT_PDF = "protect_pdf"
  const val UNLOCK_PDF = "unlock_pdf"
  const val SIGN_PDF = "sign_pdf"
  const val REDACT_PDF = "redact_pdf"
  const val REMOVE_PDF_METADATA = "remove_pdf_metadata"
  const val GENERATE_PASSWORD = "generate_password"

  // View & check
  const val VIEW_PDF = "view_pdf"
  const val COMPARE_PDFS = "compare_pdfs"
  const val SEARCH_IN_PDFS = "search_in_pdfs"
  const val CHECK_PDFA = "check_pdfa"
  const val VERIFY_SIGNATURES = "verify_signatures"
  const val SET_VIEWER_PREFS = "set_viewer_prefs"

  // Convert to PDF
  const val WORD_TO_PDF = "word_to_pdf"
  const val POWERPOINT_TO_PDF = "powerpoint_to_pdf"
  const val EXCEL_TO_PDF = "excel_to_pdf"
  const val PUBLISHER_TO_PDF = "publisher_to_pdf"
  const val JPG_TO_PDF = "jpg_to_pdf"
  const val PNG_TO_PDF = "png_to_pdf"
  const val WEBP_TO_PDF = "webp_to_pdf"
  const val HEIC_TO_PDF = "heic_to_pdf"
  const val SVG_TO_PDF = "svg_to_pdf"
  const val TIFF_TO_PDF = "tiff_to_pdf"
  const val DOCX_TO_PDF = "docx_to_pdf"
  const val PPTX_TO_PDF = "pptx_to_pdf"
  const val XLSX_TO_PDF = "xlsx_to_pdf"
  const val DOC_TO_PDF = "doc_to_pdf"
  const val PPT_TO_PDF = "ppt_to_pdf"
  const val XLS_TO_PDF = "xls_to_pdf"
  const val ODT_TO_PDF = "odt_to_pdf"
  const val ODG_TO_PDF = "odg_to_pdf"
  const val ODS_TO_PDF = "ods_to_pdf"
  const val ODP_TO_PDF = "odp_to_pdf"
  const val TEXT_TO_PDF = "text_to_pdf"
  const val RTF_TO_PDF = "rtf_to_pdf"
  const val EPUB_TO_PDF = "epub_to_pdf"
  const val PS_TO_PDF = "ps_to_pdf"
  const val MARKDOWN_TO_PDF = "markdown_to_pdf"
  const val PUB_TO_PDF = "pub_to_pdf"
  const val UDF_TO_PDF = "udf_to_pdf"
  const val OFD_TO_PDF = "ofd_to_pdf"
  const val EML_TO_PDF = "eml_to_pdf"

  // Convert from PDF
  const val PDF_TO_WORD = "pdf_to_word"
  const val PDF_TO_POWERPOINT = "pdf_to_powerpoint"
  const val PDF_TO_EXCEL = "pdf_to_excel"
  const val PDF_TO_IMAGES = "pdf_to_images"
  const val PDF_TO_JPG = "pdf_to_jpg"
  const val PDF_TO_PNG = "pdf_to_png"
  const val PDF_TO_SVG = "pdf_to_svg"
  const val PDF_TO_TIFF = "pdf_to_tiff"
  const val PDF_TO_DOCX = "pdf_to_docx"
  const val PDF_TO_PPTX = "pdf_to_pptx"
  const val PDF_TO_XLSX = "pdf_to_xlsx"
  const val PDF_TO_ODT = "pdf_to_odt"
  const val PDF_TO_ODS = "pdf_to_ods"
  const val PDF_TO_ODP = "pdf_to_odp"
  const val PDF_TO_TEXT = "pdf_to_text"
  const val PDF_TO_RTF = "pdf_to_rtf"
  const val PDF_TO_EPUB = "pdf_to_epub"
  const val PDF_TO_HTML = "pdf_to_html"
  const val PDF_TO_MARKDOWN = "pdf_to_markdown"

  // Convert images
  const val COMPRESS_IMAGES = "compress_images"
  const val HEIC_TO_JPG = "heic_to_jpg"
  const val HEIC_TO_PNG = "heic_to_png"
  const val WEBP_TO_JPG = "webp_to_jpg"
  const val WEBP_TO_PNG = "webp_to_png"
  const val SVG_TO_JPG = "svg_to_jpg"
  const val SVG_TO_PNG = "svg_to_png"

  // Extras (adapted from Desktop)
  const val PDF_PRINTER = "pdf_printer"
  const val PDF_READER = "pdf_reader"
  const val FILE_MANAGER = "file_manager"
}

/**
 * Central data-driven registry of every tool in the application.
 * The Home screen, search, category sections, and navigation all read from here.
 */
@Singleton
class ToolRegistry @Inject constructor() {

  private val tools: List<ToolDefinition> = listOf(
    // --- Frequently Used Hub ---
    ToolDefinition(
      id = ToolIds.PDF_CONVERTER_HUB,
      primaryCategory = ToolCategory.FREQUENTLY_USED,
      icon = ToolIcon.CONVERTER_HUB,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("convert", "converter", "hub", "format"),
    ),

    // --- Create (11 tools) ---
    ToolDefinition(
      id = ToolIds.CREATE_PDF,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.CREATE_PDF,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      supportsReorder = true,
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("new pdf", "make pdf", "blank"),
    ),
    ToolDefinition(
      id = ToolIds.WRITE_PDF,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.WRITE_PDF,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      searchAliases = listOf("rich text", "editor", "compose", "type"),
    ),
    ToolDefinition(
      id = ToolIds.CAMERA_TO_PDF,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.CAMERA_SCAN,
      inputTypes = listOf(ToolInputType.NONE),
      supportsReorder = true,
      implemented = true,
      searchAliases = listOf("scan", "scanner", "photo", "capture", "camera"),
    ),
    ToolDefinition(
      id = ToolIds.STRAIGHTEN_SCANS,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.STRAIGHTEN,
      inputTypes = listOf(ToolInputType.IMAGE_ANY, ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("deskew", "perspective", "crop scan", "enhance"),
    ),
    ToolDefinition(
      id = ToolIds.WEBPAGE_TO_PDF,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.WEBPAGE,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      searchAliases = listOf("url", "website", "html", "web"),
    ),
    ToolDefinition(
      id = ToolIds.IMAGES_TO_PDF,
      primaryCategory = ToolCategory.CREATE,
      additionalCategories = setOf(ToolCategory.CONVERT_TO_PDF),
      icon = ToolIcon.IMAGES_TO_PDF,
      inputTypes = listOf(ToolInputType.IMAGE_ANY),
      allowMultiFile = true,
      supportsReorder = true,
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("photos to pdf", "picture", "gallery"),
    ),
    ToolDefinition(
      id = ToolIds.PHOTO_COLLAGE,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.COLLAGE,
      inputTypes = listOf(ToolInputType.IMAGE_ANY),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      searchAliases = listOf("grid", "photos", "layout"),
    ),
    ToolDefinition(
      id = ToolIds.CREATE_CARD,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.CARD,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      searchAliases = listOf("business card", "greeting card", "template"),
    ),
    ToolDefinition(
      id = ToolIds.CREATE_PDF_FORM,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.FORM,
      inputTypes = listOf(ToolInputType.PDF, ToolInputType.NONE),
      implemented = true,
      searchAliases = listOf("acroform", "checkbox", "radio", "dropdown", "fields"),
    ),
    ToolDefinition(
      id = ToolIds.JOB_APPLICATION_PDF,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.JOB_APPLICATION,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      searchAliases = listOf("cv", "resume", "cover letter", "career"),
    ),
    ToolDefinition(
      id = ToolIds.GENERATE_QR_CODE,
      primaryCategory = ToolCategory.CREATE,
      icon = ToolIcon.QR_CODE,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      searchAliases = listOf("qr", "wifi", "vcard", "barcode"),
    ),

    // --- Invoices (6 tools) ---
    ToolDefinition(
      id = ToolIds.CREATE_INVOICE,
      primaryCategory = ToolCategory.INVOICES,
      icon = ToolIcon.INVOICE,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      engine = ConverterEngine.ON_DEVICE,
      searchAliases = listOf("billing", "receipt", "tax", "vat", "gst", "gstin", "upi", "proforma", "quotation", "client"),
    ),
    ToolDefinition(
      id = ToolIds.CREATE_INVOICE_VISUAL,
      primaryCategory = ToolCategory.INVOICES,
      icon = ToolIcon.INVOICE_VISUAL,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      engine = ConverterEngine.ON_DEVICE,
      searchAliases = listOf("drag drop", "layout", "designer", "template"),
    ),
    ToolDefinition(
      id = ToolIds.CREATE_E_INVOICE,
      primaryCategory = ToolCategory.INVOICES,
      icon = ToolIcon.E_INVOICE,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      engine = ConverterEngine.ON_DEVICE,
      fidelityNote = "Generates ZUGFeRD 2.x / Factur-X 1.0 CII XML embedded in PDF/A-3b on-device; validate externally if full Schematron/veraPDF certification is mandated.",
      searchAliases = listOf("zugferd", "factur-x", "xrechnung", "en 16931", "pdf/a-3"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_E_INVOICE,
      primaryCategory = ToolCategory.INVOICES,
      icon = ToolIcon.PDF_TO_EINVOICE,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      engine = ConverterEngine.ON_DEVICE,
      fidelityNote = "Extracts invoice fields from text or OCR with confidence flags for your review; unreadable fields are left blank and never guessed.",
      searchAliases = listOf("embed xml", "zugferd", "factur-x", "ocr"),
    ),
    ToolDefinition(
      id = ToolIds.XML_E_INVOICE_TO_PDF,
      primaryCategory = ToolCategory.INVOICES,
      icon = ToolIcon.XML_TO_PDF,
      inputTypes = listOf(ToolInputType.XML, ToolInputType.PDF),
      implemented = true,
      engine = ConverterEngine.ON_DEVICE,
      fidelityNote = "Parses CII (ZUGFeRD/Factur-X/XRechnung) and UBL 2.1 (XRechnung/PEPPOL BIS 3.0) XML or hybrid PDF/A-3 into a clean invoice PDF.",
      searchAliases = listOf("xrechnung", "ubl", "cii", "peppol", "xml"),
    ),
    ToolDefinition(
      id = ToolIds.VALIDATE_E_INVOICE,
      primaryCategory = ToolCategory.INVOICES,
      icon = ToolIcon.VALIDATE_EINVOICE,
      inputTypes = listOf(ToolInputType.PDF, ToolInputType.XML),
      implemented = true,
      engine = ConverterEngine.ON_DEVICE,
      fidelityNote = "Core rules checked on-device (CII/UBL structure, EN 16931 math, XRechnung & PEPPOL checks). Configure a server URL in Settings for full Schematron/veraPDF.",
      searchAliases = listOf("en 16931", "schema", "check invoice", "xrechnung", "peppol"),
    ),

    // --- Edit (12 tools) ---
    ToolDefinition(
      id = ToolIds.EDIT_PDF,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.EDIT,
      inputTypes = listOf(ToolInputType.PDF),
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("text", "shapes", "whiteout", "draw"),
    ),
    ToolDefinition(
      id = ToolIds.ANNOTATE_PDF,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.ANNOTATE,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("highlight", "underline", "strikeout", "stamp", "notes"),
    ),
    ToolDefinition(
      id = ToolIds.FILL_PDF,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.FILL_FORM,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("acroform", "form", "input"),
    ),
    ToolDefinition(
      id = ToolIds.MAKE_PDF_FILLABLE,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.MAKE_FILLABLE,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("detect fields", "interactive form"),
    ),
    ToolDefinition(
      id = ToolIds.ADD_WATERMARK,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.WATERMARK,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("stamp", "logo", "confidential", "opacity"),
    ),
    ToolDefinition(
      id = ToolIds.ADD_PAGE_NUMBERS,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.PAGE_NUMBERS,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("numbering", "pagination", "bates"),
    ),
    ToolDefinition(
      id = ToolIds.ADD_HEADER_FOOTER,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.HEADER_FOOTER,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("header", "footer", "margin text"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_OVERLAY,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.OVERLAY,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("underlay", "letterhead", "background"),
    ),
    ToolDefinition(
      id = ToolIds.CROP_PDF,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.CROP,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("trim", "margins", "cut"),
    ),
    ToolDefinition(
      id = ToolIds.CHANGE_PAGE_SIZE,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.PAGE_SIZE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("a4", "letter", "legal", "resize", "scale"),
    ),
    ToolDefinition(
      id = ToolIds.CHANGE_PDF_INFO,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.EDIT_INFO,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("metadata", "title", "author", "subject", "keywords"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_INFO,
      primaryCategory = ToolCategory.EDIT,
      icon = ToolIcon.PDF_INFO,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("properties", "fonts", "dimensions", "encryption"),
    ),

    // --- Organize (15 tools) ---
    ToolDefinition(
      id = ToolIds.MERGE_PDF,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.MERGE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      supportsReorder = true,
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("combine", "join", "concat"),
    ),
    ToolDefinition(
      id = ToolIds.ASSEMBLE_PDF,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.ASSEMBLE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      searchAliases = listOf("pick pages", "mix", "compile"),
    ),
    ToolDefinition(
      id = ToolIds.SPLIT_PDF,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.SPLIT,
      inputTypes = listOf(ToolInputType.PDF),
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("divide", "separate", "cut pages"),
    ),
    ToolDefinition(
      id = ToolIds.REARRANGE_PAGES,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.REARRANGE,
      inputTypes = listOf(ToolInputType.PDF),
      supportsReorder = true,
      implemented = true,
      searchAliases = listOf("sort", "reorder", "organize pages"),
    ),
    ToolDefinition(
      id = ToolIds.REMOVE_PAGES,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.REMOVE_PAGES,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("delete pages", "drop pages"),
    ),
    ToolDefinition(
      id = ToolIds.EXTRACT_PAGES,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.EXTRACT_PAGES,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("export pages", "pull pages"),
    ),
    ToolDefinition(
      id = ToolIds.ROTATE_PAGES,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.ROTATE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("turn", "orientation", "90", "180", "270"),
    ),
    ToolDefinition(
      id = ToolIds.PAGES_PER_SHEET,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.PAGES_PER_SHEET,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("n-up", "nup", "multiple pages", "handout"),
    ),
    ToolDefinition(
      id = ToolIds.PRINT_PDF,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.PRINT,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("printer", "duplex", "copies"),
    ),
    ToolDefinition(
      id = ToolIds.CREATE_BOOKLET,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.BOOKLET,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("imposition", "fold", "brochure", "saddle stitch"),
    ),
    ToolDefinition(
      id = ToolIds.PRINT_POSTER,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.POSTER,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("tile", "banner", "crop marks"),
    ),
    ToolDefinition(
      id = ToolIds.HALVE_PAGES,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.HALVE,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("split half", "two-up split", "book scan"),
    ),
    ToolDefinition(
      id = ToolIds.BOOKMARK_PDF,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.BOOKMARK,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("outline", "toc", "table of contents"),
    ),
    ToolDefinition(
      id = ToolIds.EXTRACT_PDF_IMAGES,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.EXTRACT_IMAGES,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("embedded images", "export photos"),
    ),
    ToolDefinition(
      id = ToolIds.COPY_FROM_PDF,
      primaryCategory = ToolCategory.ORGANIZE,
      icon = ToolIcon.COPY_TEXT,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("copy text", "select text", "extract text"),
    ),

    // --- Optimize & repair (9 tools) ---
    ToolDefinition(
      id = ToolIds.COMPRESS_PDF,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      icon = ToolIcon.COMPRESS,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("shrink", "reduce size", "dpi", "smaller"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_GRAYSCALE,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      icon = ToolIcon.GRAYSCALE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("black and white", "monochrome", "bw"),
    ),
    ToolDefinition(
      id = ToolIds.INVERT_PDF_COLORS,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      icon = ToolIcon.INVERT_COLORS,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("dark mode pdf", "negative"),
    ),
    ToolDefinition(
      id = ToolIds.WEB_OPTIMIZE_PDF,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      icon = ToolIcon.WEB_OPTIMIZE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      executionMode = ExecutionMode.SERVER_OPTIONAL,
      implemented = true,
      searchAliases = listOf("linearize", "fast web view"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_OCR,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      icon = ToolIcon.OCR,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("text recognition", "searchable pdf", "scan text"),
    ),
    ToolDefinition(
      id = ToolIds.REPAIR_PDF,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      icon = ToolIcon.REPAIR,
      inputTypes = listOf(ToolInputType.PDF),
      executionMode = ExecutionMode.SERVER_OPTIONAL,
      implemented = true,
      searchAliases = listOf("fix", "corrupt", "recover", "xref"),
    ),
    ToolDefinition(
      id = ToolIds.RASTERIZE_PDF,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      icon = ToolIcon.RASTERIZE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("images", "non-selectable", "bitmap"),
    ),
    ToolDefinition(
      id = ToolIds.FLATTEN_PDF,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      additionalCategories = setOf(ToolCategory.SECURITY_PRIVACY),
      icon = ToolIcon.FLATTEN,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("bake", "annotations", "forms", "lock layers"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_PDFA,
      primaryCategory = ToolCategory.OPTIMIZE_REPAIR,
      additionalCategories = setOf(ToolCategory.CONVERT_FROM_PDF),
      icon = ToolIcon.PDF_A,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      executionMode = ExecutionMode.SERVER_OPTIONAL,
      implemented = true,
      searchAliases = listOf("archival", "pdfa", "1b", "2b", "3b", "iso"),
    ),

    // --- Security & privacy (7 tools — includes Flatten PDF via additionalCategories) ---
    ToolDefinition(
      id = ToolIds.PROTECT_PDF,
      primaryCategory = ToolCategory.SECURITY_PRIVACY,
      icon = ToolIcon.PROTECT,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("encrypt", "password", "lock", "aes-256"),
    ),
    ToolDefinition(
      id = ToolIds.UNLOCK_PDF,
      primaryCategory = ToolCategory.SECURITY_PRIVACY,
      icon = ToolIcon.UNLOCK,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("decrypt", "remove password"),
    ),
    ToolDefinition(
      id = ToolIds.SIGN_PDF,
      primaryCategory = ToolCategory.SECURITY_PRIVACY,
      icon = ToolIcon.SIGN,
      inputTypes = listOf(ToolInputType.PDF),
      isFrequentlyUsedDefault = true,
      implemented = true,
      searchAliases = listOf("signature", "certificate", "pkcs12", "p12", "pfx"),
    ),
    ToolDefinition(
      id = ToolIds.REDACT_PDF,
      primaryCategory = ToolCategory.SECURITY_PRIVACY,
      icon = ToolIcon.REDACT,
      inputTypes = listOf(ToolInputType.PDF),
      implemented = true,
      searchAliases = listOf("censor", "blackout", "remove sensitive", "privacy"),
    ),
    ToolDefinition(
      id = ToolIds.REMOVE_PDF_METADATA,
      primaryCategory = ToolCategory.SECURITY_PRIVACY,
      icon = ToolIcon.REMOVE_METADATA,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      searchAliases = listOf("strip", "exif", "xmp", "clean info"),
    ),
    ToolDefinition(
      id = ToolIds.GENERATE_PASSWORD,
      primaryCategory = ToolCategory.SECURITY_PRIVACY,
      icon = ToolIcon.PASSWORD_GEN,
      inputTypes = listOf(ToolInputType.NONE),
      implemented = true,
      searchAliases = listOf("random password", "strong password", "passphrase"),
    ),

    // --- View & check (6 tools — all Phase 7 on-device implementations) ---
    ToolDefinition(
      id = ToolIds.VIEW_PDF,
      primaryCategory = ToolCategory.VIEW_CHECK,
      icon = ToolIcon.VIEW_PDF,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      searchAliases = listOf("open", "viewer", "preview", "view as pdf"),
    ),
    ToolDefinition(
      id = ToolIds.COMPARE_PDFS,
      primaryCategory = ToolCategory.VIEW_CHECK,
      icon = ToolIcon.COMPARE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      searchAliases = listOf("diff", "side by side", "overlay diff", "swipe"),
    ),
    ToolDefinition(
      id = ToolIds.SEARCH_IN_PDFS,
      primaryCategory = ToolCategory.VIEW_CHECK,
      icon = ToolIcon.SEARCH_PDF,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      searchAliases = listOf("find", "grep", "multi-file search", "fts", "folder"),
    ),
    ToolDefinition(
      id = ToolIds.CHECK_PDFA,
      primaryCategory = ToolCategory.VIEW_CHECK,
      icon = ToolIcon.CHECK_PDFA,
      inputTypes = listOf(ToolInputType.PDF),
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      fidelityNote = "Core ISO 19005-1/2/3 archival rules checked on-device (not full desktop veraPDF certification).",
      searchAliases = listOf("validate pdfa", "verapdf", "compliance", "archival"),
    ),
    ToolDefinition(
      id = ToolIds.VERIFY_SIGNATURES,
      primaryCategory = ToolCategory.VIEW_CHECK,
      icon = ToolIcon.VERIFY_SIGN,
      inputTypes = listOf(ToolInputType.PDF),
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      fidelityNote = "Trust depends on Android's system CA store plus your imported certificates; online CRL/OCSP check is opt-in.",
      searchAliases = listOf("certificate", "timestamp", "chain", "trust", "pkcs7", "cades"),
    ),
    ToolDefinition(
      id = ToolIds.SET_VIEWER_PREFS,
      primaryCategory = ToolCategory.VIEW_CHECK,
      icon = ToolIcon.VIEWER_PREFS,
      inputTypes = listOf(ToolInputType.PDF),
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      searchAliases = listOf("initial zoom", "fullscreen", "open page", "toolbar", "duplex"),
    ),

    // --- Convert to PDF (31 entries including hub & shared Images to PDF) ---
    ToolDefinition(
      id = ToolIds.CONVERT_TO_PDF_HUB,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.CONVERT_TO_PDF,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Auto-detects file type and converts on-device (routes PS, PUB, and OFD to your optional conversion server).",
      searchAliases = listOf("auto detect", "any to pdf"),
    ),
    ToolDefinition(
      id = ToolIds.WORD_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.WORD,
      inputTypes = listOf(ToolInputType.OFFICE_WORD),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI + PDFBox conversion. Complex floating frames or custom desktop fonts may shift slightly.",
      searchAliases = listOf("doc", "docx", "ms word"),
    ),
    ToolDefinition(
      id = ToolIds.POWERPOINT_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.POWERPOINT,
      inputTypes = listOf(ToolInputType.OFFICE_POWERPOINT),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI slide conversion. Animations and SmartArt effects simplify to static text/shapes.",
      searchAliases = listOf("ppt", "pptx", "slides"),
    ),
    ToolDefinition(
      id = ToolIds.EXCEL_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.EXCEL,
      inputTypes = listOf(ToolInputType.OFFICE_EXCEL),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI spreadsheet conversion. Cell values and tables are preserved; complex pivot charts simplify.",
      searchAliases = listOf("xls", "xlsx", "spreadsheet"),
    ),
    ToolDefinition(
      id = ToolIds.PUBLISHER_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.PUBLISHER,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      implemented = true,
      executionMode = ExecutionMode.SERVER_REQUIRED,
      engine = com.pdftools.core.data.model.ConverterEngine.SERVER,
      fidelityNote = "Microsoft Publisher (.pub) requires LibreOffice on your self-hosted conversion server.",
      searchAliases = listOf("pub", "microsoft publisher"),
    ),
    ToolDefinition(
      id = ToolIds.JPG_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.IMAGE_JPG),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("jpeg"),
    ),
    ToolDefinition(
      id = ToolIds.PNG_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.IMAGE_PNG),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
    ),
    ToolDefinition(
      id = ToolIds.WEBP_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.IMAGE_WEBP),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
    ),
    ToolDefinition(
      id = ToolIds.HEIC_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.IMAGE_HEIC),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("heif", "iphone photo"),
    ),
    ToolDefinition(
      id = ToolIds.SVG_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.IMAGE_SVG),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Rendered on-device with AndroidSVG; external web fonts or scripted SVG animations are omitted.",
      searchAliases = listOf("vector"),
    ),
    ToolDefinition(
      id = ToolIds.TIFF_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.IMAGE_TIFF),
      allowMultiFile = true,
      supportsReorder = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("tif"),
    ),
    ToolDefinition(
      id = ToolIds.DOCX_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.WORD,
      inputTypes = listOf(ToolInputType.OFFICE_WORD),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI XWPF conversion. Paragraphs, styles, and tables are preserved; floating text boxes may shift.",
    ),
    ToolDefinition(
      id = ToolIds.PPTX_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.POWERPOINT,
      inputTypes = listOf(ToolInputType.OFFICE_POWERPOINT),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI XSLF conversion. Slide text and images are preserved; complex transitions/SmartArt simplify.",
    ),
    ToolDefinition(
      id = ToolIds.XLSX_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.EXCEL,
      inputTypes = listOf(ToolInputType.OFFICE_EXCEL),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI XSSF conversion. Worksheets paginate cleanly; complex pivot charts simplify.",
    ),
    ToolDefinition(
      id = ToolIds.DOC_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.WORD,
      inputTypes = listOf(ToolInputType.OFFICE_WORD),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI HWPF conversion for legacy Word 97–2003 documents; complex visual layouts may simplify.",
    ),
    ToolDefinition(
      id = ToolIds.PPT_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.POWERPOINT,
      inputTypes = listOf(ToolInputType.OFFICE_POWERPOINT),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI HSLF conversion for legacy PowerPoint slides; vector effects may simplify.",
    ),
    ToolDefinition(
      id = ToolIds.XLS_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.EXCEL,
      inputTypes = listOf(ToolInputType.OFFICE_EXCEL),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device Apache POI HSSF conversion for legacy Excel 97–2003 workbooks.",
    ),
    ToolDefinition(
      id = ToolIds.ODT_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.OFFICE_OPENDOC),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device lightweight ODF XML parser; preserves headings, paragraphs, and tables.",
      searchAliases = listOf("libreoffice", "openoffice"),
    ),
    ToolDefinition(
      id = ToolIds.ODG_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.OFFICE_OPENDOC),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device lightweight ODF XML parser; extracts page text and basic shapes (complex vector diagrams simplify).",
    ),
    ToolDefinition(
      id = ToolIds.ODS_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.EXCEL,
      inputTypes = listOf(ToolInputType.OFFICE_OPENDOC),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device lightweight ODF XML parser; exports spreadsheet cells and tables to paginated PDF.",
    ),
    ToolDefinition(
      id = ToolIds.ODP_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.POWERPOINT,
      inputTypes = listOf(ToolInputType.OFFICE_OPENDOC),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device lightweight ODF XML parser; preserves slide text frames cleanly.",
    ),
    ToolDefinition(
      id = ToolIds.TEXT_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.TEXT_MARKUP),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("txt", "plain text"),
    ),
    ToolDefinition(
      id = ToolIds.RTF_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.TEXT_MARKUP),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Converted on-device; embedded OLE objects in legacy RTF files are omitted.",
      searchAliases = listOf("rich text format"),
    ),
    ToolDefinition(
      id = ToolIds.EPUB_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.EBOOK_FILE,
      inputTypes = listOf(ToolInputType.EBOOK),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Converted on-device via built-in EPUB reader + jsoup. DRM-protected ebooks are not supported.",
      searchAliases = listOf("ebook"),
    ),
    ToolDefinition(
      id = ToolIds.PS_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.CODE_MARKUP,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      implemented = true,
      executionMode = ExecutionMode.SERVER_REQUIRED,
      engine = com.pdftools.core.data.model.ConverterEngine.SERVER,
      fidelityNote = "PostScript (.ps/.eps) requires Ghostscript on your self-hosted conversion server.",
      searchAliases = listOf("postscript", "eps", "ghostscript"),
    ),
    ToolDefinition(
      id = ToolIds.MARKDOWN_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.CODE_MARKUP,
      inputTypes = listOf(ToolInputType.TEXT_MARKUP),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("md", "commonmark"),
    ),
    ToolDefinition(
      id = ToolIds.PUB_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.PUBLISHER,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      implemented = true,
      executionMode = ExecutionMode.SERVER_REQUIRED,
      engine = com.pdftools.core.data.model.ConverterEngine.SERVER,
      fidelityNote = "Microsoft Publisher (.pub) requires LibreOffice on your self-hosted conversion server.",
    ),
    ToolDefinition(
      id = ToolIds.UDF_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      implemented = true,
      executionMode = ExecutionMode.ON_DEVICE,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Parsed on-device from UYAP UDF ZIP+XML (content.xml). Paragraphs and tables are preserved; proprietary desktop headers may simplify.",
      searchAliases = listOf("uyap"),
    ),
    ToolDefinition(
      id = ToolIds.OFD_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.ANY_FILE),
      allowMultiFile = true,
      implemented = true,
      executionMode = ExecutionMode.SERVER_REQUIRED,
      engine = com.pdftools.core.data.model.ConverterEngine.SERVER,
      fidelityNote = "OFDRW depends on desktop java.awt/javax.imageio unavailable on Android; routed to your self-hosted server.",
      searchAliases = listOf("open fixed-layout document"),
    ),
    ToolDefinition(
      id = ToolIds.EML_TO_PDF,
      primaryCategory = ToolCategory.CONVERT_TO_PDF,
      icon = ToolIcon.EMAIL_FILE,
      inputTypes = listOf(ToolInputType.EMAIL),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Parsed on-device with Android JavaMail + jsoup, rendering headers, HTML/text body, and attachment summary.",
      searchAliases = listOf("email", "mail", "message"),
    ),

    // --- Convert from PDF (21 entries including hub & shared PDF to PDF/A) ---
    ToolDefinition(
      id = ToolIds.CONVERT_FROM_PDF_HUB,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.CONVERT_FROM_PDF,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Converts one or more PDFs on-device to Word, Excel, PowerPoint, OpenDocument, Text, RTF, HTML, Markdown, EPUB, Images, TIFF, SVG, or PDF/A.",
      searchAliases = listOf("export pdf", "convert pdf to"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_WORD,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.WORD,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Extracted on-device with PDFBox-Android + Apache POI XWPF. Complex multi-column magazine layouts may reflow.",
      searchAliases = listOf("docx", "doc"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_POWERPOINT,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.POWERPOINT,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Converted on-device with PDFBox-Android + Apache POI XSLF. Editable text boxes and slide snapshots are created; complex artwork may simplify.",
      searchAliases = listOf("pptx", "slides"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_EXCEL,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.EXCEL,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device lattice and stream PDFBox table detector + Apache POI XSSF. Enable OCR for scanned tables.",
      searchAliases = listOf("xlsx", "tables", "spreadsheet"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_IMAGES,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      isFrequentlyUsedDefault = true,
      searchAliases = listOf("pictures", "pages to images"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_JPG,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("jpeg"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_PNG,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_SVG,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Exports PDF vector paths, text, and images as SVG on-device; scanned pages or complex shadings embed a raster fallback with a warning.",
      searchAliases = listOf("vector"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_TIFF,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.IMAGE_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("tif"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_DOCX,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.WORD,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Extracted on-device with PDFBox-Android + Apache POI XWPF. Complex multi-column magazine layouts may reflow.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_PPTX,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.POWERPOINT,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Converted on-device with PDFBox-Android + Apache POI XSLF. Complex vector artwork may simplify.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_XLSX,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.EXCEL,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device lattice and stream PDFBox table detector + Apache POI XSSF. Enable OCR for scanned tables.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_ODT,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Generated on-device via spec-compliant ODF writer from extracted PDF headings, paragraphs, lists, tables, and images.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_ODS,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.EXCEL,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "On-device lattice and stream PDFBox table detector exporting typed cells to OpenDocument Spreadsheet.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_ODP,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.POWERPOINT,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Generated on-device from PDF pages into OpenDocument Presentation slides.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_TEXT,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("txt"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_RTF,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.TEXT_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Converted on-device to Rich Text Format preserving styles, tables, Unicode, and images; floating frames reflow linearly.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_EPUB,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.EBOOK_FILE,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Builds reflowable EPUB 3 chapters with TOC and cover on-device; fixed multi-column diagrams reflow linearly.",
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_HTML,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.CODE_MARKUP,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Exports semantic HTML5 with inline or zipped images; complex fixed-print layouts reflow responsively.",
      searchAliases = listOf("webpage"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_TO_MARKDOWN,
      primaryCategory = ToolCategory.CONVERT_FROM_PDF,
      icon = ToolIcon.CODE_MARKUP,
      inputTypes = listOf(ToolInputType.PDF),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Exports ATX headings, lists, GFM tables, and fenced code blocks; visual positioning is simplified.",
      searchAliases = listOf("md"),
    ),

    // --- Convert images (7 tools) ---
    ToolDefinition(
      id = ToolIds.COMPRESS_IMAGES,
      primaryCategory = ToolCategory.CONVERT_IMAGES,
      icon = ToolIcon.CONVERT_IMAGE,
      inputTypes = listOf(ToolInputType.IMAGE_ANY),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      searchAliases = listOf("shrink image", "resize", "optimize photo"),
    ),
    ToolDefinition(
      id = ToolIds.HEIC_TO_JPG,
      primaryCategory = ToolCategory.CONVERT_IMAGES,
      icon = ToolIcon.CONVERT_IMAGE,
      inputTypes = listOf(ToolInputType.IMAGE_HEIC),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
    ),
    ToolDefinition(
      id = ToolIds.HEIC_TO_PNG,
      primaryCategory = ToolCategory.CONVERT_IMAGES,
      icon = ToolIcon.CONVERT_IMAGE,
      inputTypes = listOf(ToolInputType.IMAGE_HEIC),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
    ),
    ToolDefinition(
      id = ToolIds.WEBP_TO_JPG,
      primaryCategory = ToolCategory.CONVERT_IMAGES,
      icon = ToolIcon.CONVERT_IMAGE,
      inputTypes = listOf(ToolInputType.IMAGE_WEBP),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
    ),
    ToolDefinition(
      id = ToolIds.WEBP_TO_PNG,
      primaryCategory = ToolCategory.CONVERT_IMAGES,
      icon = ToolIcon.CONVERT_IMAGE,
      inputTypes = listOf(ToolInputType.IMAGE_WEBP),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
    ),
    ToolDefinition(
      id = ToolIds.SVG_TO_JPG,
      primaryCategory = ToolCategory.CONVERT_IMAGES,
      icon = ToolIcon.CONVERT_IMAGE,
      inputTypes = listOf(ToolInputType.IMAGE_SVG),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Rasterized on-device with AndroidSVG onto an opaque background.",
    ),
    ToolDefinition(
      id = ToolIds.SVG_TO_PNG,
      primaryCategory = ToolCategory.CONVERT_IMAGES,
      icon = ToolIcon.CONVERT_IMAGE,
      inputTypes = listOf(ToolInputType.IMAGE_SVG),
      allowMultiFile = true,
      implemented = true,
      engine = com.pdftools.core.data.model.ConverterEngine.ON_DEVICE,
      fidelityNote = "Rasterized on-device with AndroidSVG preserving alpha transparency.",
    ),

    // --- Extras (3 tools, replacing Desktop) ---
    ToolDefinition(
      id = ToolIds.PDF_PRINTER,
      primaryCategory = ToolCategory.EXTRAS,
      icon = ToolIcon.PRINTER_SERVICE,
      inputTypes = listOf(ToolInputType.NONE),
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      searchAliases = listOf("print service", "virtual printer", "save as pdf"),
    ),
    ToolDefinition(
      id = ToolIds.PDF_READER,
      primaryCategory = ToolCategory.EXTRAS,
      icon = ToolIcon.READER,
      inputTypes = listOf(ToolInputType.PDF),
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      searchAliases = listOf("night mode", "read", "bookmarks", "continue reading"),
    ),
    ToolDefinition(
      id = ToolIds.FILE_MANAGER,
      primaryCategory = ToolCategory.EXTRAS,
      icon = ToolIcon.FILE_MANAGER,
      inputTypes = listOf(ToolInputType.NONE),
      engine = ConverterEngine.ON_DEVICE,
      implemented = true,
      searchAliases = listOf("recent", "history", "storage", "clean up"),
    ),
  )

  private val byId: Map<String, ToolDefinition> = tools.associateBy { it.id }

  fun getAllTools(): List<ToolDefinition> = tools

  fun getToolById(id: String): ToolDefinition? = byId[id]

  /**
   * Returns tools for a regular category (excluding FREQUENTLY_USED which is dynamic).
   */
  fun getToolsForCategory(category: ToolCategory): List<ToolDefinition> {
    if (category == ToolCategory.FREQUENTLY_USED) {
      return getDefaultFrequentlyUsedTools()
    }
    return tools.filter { category in it.allCategories }
  }

  /**
   * Returns the 9 canonical PDF24 Frequently Used tools in exact order:
   * Merge PDF, Split PDF, Compress PDF, Edit PDF, Sign PDF, Create PDF,
   * PDF Converter, Images to PDF, PDF to Images.
   */
  fun getDefaultFrequentlyUsedTools(): List<ToolDefinition> {
    val defaultOrder = listOf(
      ToolIds.MERGE_PDF,
      ToolIds.SPLIT_PDF,
      ToolIds.COMPRESS_PDF,
      ToolIds.EDIT_PDF,
      ToolIds.SIGN_PDF,
      ToolIds.CREATE_PDF,
      ToolIds.PDF_CONVERTER_HUB,
      ToolIds.IMAGES_TO_PDF,
      ToolIds.PDF_TO_IMAGES,
    )
    return defaultOrder.mapNotNull { byId[it] }
  }

  /**
   * Builds the dynamic "Frequently used" list:
   * 1. User favorites first (in order of usage count desc, then registry order)
   * 2. Most-used non-favorite tools (usageCount > 0)
   * 3. Canonical defaults to fill up to at least 9 tools.
   */
  fun buildFrequentlyUsedTools(
    favorites: Set<String>,
    usageCounts: Map<String, Int>,
  ): List<ToolDefinition> {
    val favoriteTools =
      favorites
        .mapNotNull { byId[it] }
        .sortedByDescending { usageCounts[it.id] ?: 0 }

    val topUsedNonFavorites =
      usageCounts.entries
        .filter { (id, count) -> count > 0 && id !in favorites }
        .sortedByDescending { it.value }
        .mapNotNull { byId[it.key] }

    val defaults = getDefaultFrequentlyUsedTools()

    val combined = LinkedHashMap<String, ToolDefinition>()
    favoriteTools.forEach { combined[it.id] = it }
    topUsedNonFavorites.take(6).forEach { combined.putIfAbsent(it.id, it) }
    defaults.forEach {
      if (combined.size < maxOf(9, favoriteTools.size + 4)) {
        combined.putIfAbsent(it.id, it)
      }
    }
    // Always ensure at least the canonical defaults appear if few favorites/uses exist
    if (combined.size < 9) {
      defaults.forEach { combined.putIfAbsent(it.id, it) }
    }
    return combined.values.toList()
  }

  /**
   * Filters registered tools that can accept one or more incoming shared files
   * (MIME types / extensions), sorting Frequently Used & favorites to the top.
   */
  fun getToolsForSharedFiles(
    mimeTypes: List<String>,
    fileNames: List<String> = emptyList(),
    favorites: Set<String> = emptySet(),
    usageCounts: Map<String, Int> = emptyMap(),
  ): List<ToolDefinition> {
    val detectedTypes = detectInputTypes(mimeTypes, fileNames)
    val isMulti = maxOf(mimeTypes.size, fileNames.size) > 1
    val frequentIds = buildFrequentlyUsedTools(favorites, usageCounts).map { it.id }
    val frequentRank = frequentIds.withIndex().associate { it.value to it.index }

    val matching = tools.filter { tool ->
      if (!tool.implemented) return@filter false
      if (tool.inputTypes.contains(ToolInputType.NONE)) return@filter false
      if (ToolInputType.ANY_FILE in tool.inputTypes) return@filter true
      tool.inputTypes.any { accepted ->
        accepted in detectedTypes ||
          (accepted == ToolInputType.IMAGE_ANY && detectedTypes.any { it.isImageType() })
      }
    }

    return matching.sortedWith(
      compareBy<ToolDefinition>(
        { if (isMulti && !it.allowMultiFile) 1 else 0 },
        { if (it.id in favorites) 0 else 1 },
        { frequentRank[it.id] ?: Int.MAX_VALUE },
        { -(usageCounts[it.id] ?: 0) },
      )
    )
  }

  private fun ToolInputType.isImageType(): Boolean = when (this) {
    ToolInputType.IMAGE_ANY,
    ToolInputType.IMAGE_JPG,
    ToolInputType.IMAGE_PNG,
    ToolInputType.IMAGE_WEBP,
    ToolInputType.IMAGE_HEIC,
    ToolInputType.IMAGE_SVG,
    ToolInputType.IMAGE_TIFF -> true
    else -> false
  }

  private fun detectInputTypes(
    mimeTypes: List<String>,
    fileNames: List<String>,
  ): Set<ToolInputType> {
    val result = linkedSetOf<ToolInputType>()
    val normalizedMimes = mimeTypes.map { it.lowercase().trim() }
    val extensions = fileNames.mapNotNull { name ->
      name.substringAfterLast('.', "").lowercase().takeIf { it.isNotBlank() }
    }

    normalizedMimes.forEach { mime ->
      when {
        mime == "application/pdf" -> result += ToolInputType.PDF
        mime == "image/jpeg" || mime == "image/jpg" -> {
          result += ToolInputType.IMAGE_JPG
          result += ToolInputType.IMAGE_ANY
        }
        mime == "image/png" -> {
          result += ToolInputType.IMAGE_PNG
          result += ToolInputType.IMAGE_ANY
        }
        mime == "image/webp" -> {
          result += ToolInputType.IMAGE_WEBP
          result += ToolInputType.IMAGE_ANY
        }
        mime == "image/heic" || mime == "image/heif" -> {
          result += ToolInputType.IMAGE_HEIC
          result += ToolInputType.IMAGE_ANY
        }
        mime == "image/svg+xml" -> {
          result += ToolInputType.IMAGE_SVG
          result += ToolInputType.IMAGE_ANY
        }
        mime == "image/tiff" -> {
          result += ToolInputType.IMAGE_TIFF
          result += ToolInputType.IMAGE_ANY
        }
        mime.startsWith("image/") -> result += ToolInputType.IMAGE_ANY
        mime == "application/vnd.openxmlformats-officedocument.wordprocessingml.document" ||
          mime == "application/msword" -> result += ToolInputType.OFFICE_WORD
        mime == "application/vnd.openxmlformats-officedocument.presentationml.presentation" ||
          mime == "application/vnd.ms-powerpoint" -> result += ToolInputType.OFFICE_POWERPOINT
        mime == "application/vnd.openxmlformats-officedocument.spreadsheetml.sheet" ||
          mime == "application/vnd.ms-excel" -> result += ToolInputType.OFFICE_EXCEL
        mime.startsWith("application/vnd.oasis.opendocument.") -> result += ToolInputType.OFFICE_OPENDOC
        mime == "text/markdown" || mime == "text/x-markdown" ||
          mime == "application/rtf" || mime == "text/rtf" ||
          mime == "text/html" || mime == "text/plain" -> result += ToolInputType.TEXT_MARKUP
        mime == "application/xml" || mime == "text/xml" -> result += ToolInputType.XML
        mime == "application/epub+zip" -> result += ToolInputType.EBOOK
        mime == "message/rfc822" -> result += ToolInputType.EMAIL
        mime == "application/postscript" ||
          mime == "application/x-mspublisher" ||
          mime == "application/zip" -> result += ToolInputType.ANY_FILE
      }
    }

    extensions.forEach { ext ->
      when (ext) {
        "pdf" -> result += ToolInputType.PDF
        "jpg", "jpeg" -> { result += ToolInputType.IMAGE_JPG; result += ToolInputType.IMAGE_ANY }
        "png" -> { result += ToolInputType.IMAGE_PNG; result += ToolInputType.IMAGE_ANY }
        "webp" -> { result += ToolInputType.IMAGE_WEBP; result += ToolInputType.IMAGE_ANY }
        "heic", "heif" -> { result += ToolInputType.IMAGE_HEIC; result += ToolInputType.IMAGE_ANY }
        "svg" -> { result += ToolInputType.IMAGE_SVG; result += ToolInputType.IMAGE_ANY }
        "tif", "tiff" -> { result += ToolInputType.IMAGE_TIFF; result += ToolInputType.IMAGE_ANY }
        "docx", "doc" -> result += ToolInputType.OFFICE_WORD
        "pptx", "ppt" -> result += ToolInputType.OFFICE_POWERPOINT
        "xlsx", "xls" -> result += ToolInputType.OFFICE_EXCEL
        "odt", "ods", "odp", "odg" -> result += ToolInputType.OFFICE_OPENDOC
        "md", "markdown", "rtf", "html", "htm", "txt", "csv", "log" -> result += ToolInputType.TEXT_MARKUP
        "xml" -> { result += ToolInputType.XML; result += ToolInputType.TEXT_MARKUP }
        "epub" -> result += ToolInputType.EBOOK
        "eml" -> result += ToolInputType.EMAIL
        "ps", "pub", "udf", "ofd", "zip" -> result += ToolInputType.ANY_FILE
      }
    }

    if (result.isEmpty()) {
      result += ToolInputType.ANY_FILE
    }
    return result
  }
}
