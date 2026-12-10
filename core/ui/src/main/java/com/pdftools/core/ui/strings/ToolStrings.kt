package com.pdftools.core.ui.strings

import androidx.annotation.StringRes
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.ui.R

object ToolStrings {

  @StringRes
  fun categoryTitleRes(category: ToolCategory): Int =
    when (category) {
      ToolCategory.FREQUENTLY_USED -> R.string.cat_frequently_used
      ToolCategory.CREATE -> R.string.cat_create
      ToolCategory.INVOICES -> R.string.cat_invoices
      ToolCategory.EDIT -> R.string.cat_edit
      ToolCategory.ORGANIZE -> R.string.cat_organize
      ToolCategory.OPTIMIZE_REPAIR -> R.string.cat_optimize_repair
      ToolCategory.SECURITY_PRIVACY -> R.string.cat_security_privacy
      ToolCategory.VIEW_CHECK -> R.string.cat_view_check
      ToolCategory.CONVERT_TO_PDF -> R.string.cat_convert_to_pdf
      ToolCategory.CONVERT_FROM_PDF -> R.string.cat_convert_from_pdf
      ToolCategory.CONVERT_IMAGES -> R.string.cat_convert_images
      ToolCategory.EXTRAS -> R.string.cat_extras
    }

  @StringRes
  fun toolTitleRes(toolId: String): Int =
    when (toolId) {
      ToolIds.PDF_CONVERTER_HUB -> R.string.tool_pdf_converter_hub
      ToolIds.CONVERT_TO_PDF_HUB -> R.string.tool_convert_to_pdf_hub
      ToolIds.CONVERT_FROM_PDF_HUB -> R.string.tool_convert_from_pdf_hub
      ToolIds.CREATE_PDF -> R.string.tool_create_pdf
      ToolIds.WRITE_PDF -> R.string.tool_write_pdf
      ToolIds.CAMERA_TO_PDF -> R.string.tool_camera_to_pdf
      ToolIds.STRAIGHTEN_SCANS -> R.string.tool_straighten_scans
      ToolIds.WEBPAGE_TO_PDF -> R.string.tool_webpage_to_pdf
      ToolIds.IMAGES_TO_PDF -> R.string.tool_images_to_pdf
      ToolIds.PHOTO_COLLAGE -> R.string.tool_photo_collage
      ToolIds.CREATE_CARD -> R.string.tool_create_card
      ToolIds.CREATE_PDF_FORM -> R.string.tool_create_pdf_form
      ToolIds.JOB_APPLICATION_PDF -> R.string.tool_job_application_pdf
      ToolIds.GENERATE_QR_CODE -> R.string.tool_generate_qr_code
      ToolIds.CREATE_INVOICE -> R.string.tool_create_invoice
      ToolIds.CREATE_INVOICE_VISUAL -> R.string.tool_create_invoice_visual
      ToolIds.CREATE_E_INVOICE -> R.string.tool_create_e_invoice
      ToolIds.PDF_TO_E_INVOICE -> R.string.tool_pdf_to_e_invoice
      ToolIds.XML_E_INVOICE_TO_PDF -> R.string.tool_xml_e_invoice_to_pdf
      ToolIds.VALIDATE_E_INVOICE -> R.string.tool_validate_e_invoice
      ToolIds.EDIT_PDF -> R.string.tool_edit_pdf
      ToolIds.ANNOTATE_PDF -> R.string.tool_annotate_pdf
      ToolIds.FILL_PDF -> R.string.tool_fill_pdf
      ToolIds.MAKE_PDF_FILLABLE -> R.string.tool_make_pdf_fillable
      ToolIds.ADD_WATERMARK -> R.string.tool_add_watermark
      ToolIds.ADD_PAGE_NUMBERS -> R.string.tool_add_page_numbers
      ToolIds.ADD_HEADER_FOOTER -> R.string.tool_add_header_footer
      ToolIds.PDF_OVERLAY -> R.string.tool_pdf_overlay
      ToolIds.CROP_PDF -> R.string.tool_crop_pdf
      ToolIds.CHANGE_PAGE_SIZE -> R.string.tool_change_page_size
      ToolIds.CHANGE_PDF_INFO -> R.string.tool_change_pdf_info
      ToolIds.PDF_INFO -> R.string.tool_pdf_info
      ToolIds.MERGE_PDF -> R.string.tool_merge_pdf
      ToolIds.ASSEMBLE_PDF -> R.string.tool_assemble_pdf
      ToolIds.SPLIT_PDF -> R.string.tool_split_pdf
      ToolIds.REARRANGE_PAGES -> R.string.tool_rearrange_pages
      ToolIds.REMOVE_PAGES -> R.string.tool_remove_pages
      ToolIds.EXTRACT_PAGES -> R.string.tool_extract_pages
      ToolIds.ROTATE_PAGES -> R.string.tool_rotate_pages
      ToolIds.PAGES_PER_SHEET -> R.string.tool_pages_per_sheet
      ToolIds.PRINT_PDF -> R.string.tool_print_pdf
      ToolIds.CREATE_BOOKLET -> R.string.tool_create_booklet
      ToolIds.PRINT_POSTER -> R.string.tool_print_poster
      ToolIds.HALVE_PAGES -> R.string.tool_halve_pages
      ToolIds.BOOKMARK_PDF -> R.string.tool_bookmark_pdf
      ToolIds.EXTRACT_PDF_IMAGES -> R.string.tool_extract_pdf_images
      ToolIds.COPY_FROM_PDF -> R.string.tool_copy_from_pdf
      ToolIds.COMPRESS_PDF -> R.string.tool_compress_pdf
      ToolIds.PDF_TO_GRAYSCALE -> R.string.tool_pdf_to_grayscale
      ToolIds.INVERT_PDF_COLORS -> R.string.tool_invert_pdf_colors
      ToolIds.WEB_OPTIMIZE_PDF -> R.string.tool_web_optimize_pdf
      ToolIds.PDF_OCR -> R.string.tool_pdf_ocr
      ToolIds.REPAIR_PDF -> R.string.tool_repair_pdf
      ToolIds.RASTERIZE_PDF -> R.string.tool_rasterize_pdf
      ToolIds.FLATTEN_PDF -> R.string.tool_flatten_pdf
      ToolIds.PDF_TO_PDFA -> R.string.tool_pdf_to_pdfa
      ToolIds.PROTECT_PDF -> R.string.tool_protect_pdf
      ToolIds.UNLOCK_PDF -> R.string.tool_unlock_pdf
      ToolIds.SIGN_PDF -> R.string.tool_sign_pdf
      ToolIds.REDACT_PDF -> R.string.tool_redact_pdf
      ToolIds.REMOVE_PDF_METADATA -> R.string.tool_remove_pdf_metadata
      ToolIds.GENERATE_PASSWORD -> R.string.tool_generate_password
      ToolIds.VIEW_PDF -> R.string.tool_view_pdf
      ToolIds.COMPARE_PDFS -> R.string.tool_compare_pdfs
      ToolIds.SEARCH_IN_PDFS -> R.string.tool_search_in_pdfs
      ToolIds.CHECK_PDFA -> R.string.tool_check_pdfa
      ToolIds.VERIFY_SIGNATURES -> R.string.tool_verify_signatures
      ToolIds.SET_VIEWER_PREFS -> R.string.tool_set_viewer_prefs
      ToolIds.WORD_TO_PDF -> R.string.tool_word_to_pdf
      ToolIds.POWERPOINT_TO_PDF -> R.string.tool_powerpoint_to_pdf
      ToolIds.EXCEL_TO_PDF -> R.string.tool_excel_to_pdf
      ToolIds.PUBLISHER_TO_PDF -> R.string.tool_publisher_to_pdf
      ToolIds.JPG_TO_PDF -> R.string.tool_jpg_to_pdf
      ToolIds.PNG_TO_PDF -> R.string.tool_png_to_pdf
      ToolIds.WEBP_TO_PDF -> R.string.tool_webp_to_pdf
      ToolIds.HEIC_TO_PDF -> R.string.tool_heic_to_pdf
      ToolIds.SVG_TO_PDF -> R.string.tool_svg_to_pdf
      ToolIds.TIFF_TO_PDF -> R.string.tool_tiff_to_pdf
      ToolIds.DOCX_TO_PDF -> R.string.tool_docx_to_pdf
      ToolIds.PPTX_TO_PDF -> R.string.tool_pptx_to_pdf
      ToolIds.XLSX_TO_PDF -> R.string.tool_xlsx_to_pdf
      ToolIds.DOC_TO_PDF -> R.string.tool_doc_to_pdf
      ToolIds.PPT_TO_PDF -> R.string.tool_ppt_to_pdf
      ToolIds.XLS_TO_PDF -> R.string.tool_xls_to_pdf
      ToolIds.ODT_TO_PDF -> R.string.tool_odt_to_pdf
      ToolIds.ODG_TO_PDF -> R.string.tool_odg_to_pdf
      ToolIds.ODS_TO_PDF -> R.string.tool_ods_to_pdf
      ToolIds.ODP_TO_PDF -> R.string.tool_odp_to_pdf
      ToolIds.TEXT_TO_PDF -> R.string.tool_text_to_pdf
      ToolIds.RTF_TO_PDF -> R.string.tool_rtf_to_pdf
      ToolIds.EPUB_TO_PDF -> R.string.tool_epub_to_pdf
      ToolIds.PS_TO_PDF -> R.string.tool_ps_to_pdf
      ToolIds.MARKDOWN_TO_PDF -> R.string.tool_markdown_to_pdf
      ToolIds.PUB_TO_PDF -> R.string.tool_pub_to_pdf
      ToolIds.UDF_TO_PDF -> R.string.tool_udf_to_pdf
      ToolIds.OFD_TO_PDF -> R.string.tool_ofd_to_pdf
      ToolIds.EML_TO_PDF -> R.string.tool_eml_to_pdf
      ToolIds.PDF_TO_WORD -> R.string.tool_pdf_to_word
      ToolIds.PDF_TO_POWERPOINT -> R.string.tool_pdf_to_powerpoint
      ToolIds.PDF_TO_EXCEL -> R.string.tool_pdf_to_excel
      ToolIds.PDF_TO_IMAGES -> R.string.tool_pdf_to_images
      ToolIds.PDF_TO_JPG -> R.string.tool_pdf_to_jpg
      ToolIds.PDF_TO_PNG -> R.string.tool_pdf_to_png
      ToolIds.PDF_TO_SVG -> R.string.tool_pdf_to_svg
      ToolIds.PDF_TO_TIFF -> R.string.tool_pdf_to_tiff
      ToolIds.PDF_TO_DOCX -> R.string.tool_pdf_to_docx
      ToolIds.PDF_TO_PPTX -> R.string.tool_pdf_to_pptx
      ToolIds.PDF_TO_XLSX -> R.string.tool_pdf_to_xlsx
      ToolIds.PDF_TO_ODT -> R.string.tool_pdf_to_odt
      ToolIds.PDF_TO_ODS -> R.string.tool_pdf_to_ods
      ToolIds.PDF_TO_ODP -> R.string.tool_pdf_to_odp
      ToolIds.PDF_TO_TEXT -> R.string.tool_pdf_to_text
      ToolIds.PDF_TO_RTF -> R.string.tool_pdf_to_rtf
      ToolIds.PDF_TO_EPUB -> R.string.tool_pdf_to_epub
      ToolIds.PDF_TO_HTML -> R.string.tool_pdf_to_html
      ToolIds.PDF_TO_MARKDOWN -> R.string.tool_pdf_to_markdown
      ToolIds.COMPRESS_IMAGES -> R.string.tool_compress_images
      ToolIds.HEIC_TO_JPG -> R.string.tool_heic_to_jpg
      ToolIds.HEIC_TO_PNG -> R.string.tool_heic_to_png
      ToolIds.WEBP_TO_JPG -> R.string.tool_webp_to_jpg
      ToolIds.WEBP_TO_PNG -> R.string.tool_webp_to_png
      ToolIds.SVG_TO_JPG -> R.string.tool_svg_to_jpg
      ToolIds.SVG_TO_PNG -> R.string.tool_svg_to_png
      ToolIds.PDF_PRINTER -> R.string.tool_pdf_printer
      ToolIds.PDF_READER -> R.string.tool_pdf_reader
      ToolIds.FILE_MANAGER -> R.string.tool_file_manager
      else -> R.string.tool_pdf_converter_hub
    }

  @StringRes
  fun toolDescriptionRes(toolId: String): Int =
    when (toolId) {
      ToolIds.PDF_CONVERTER_HUB -> R.string.desc_pdf_converter_hub
      ToolIds.CONVERT_TO_PDF_HUB -> R.string.desc_convert_to_pdf_hub
      ToolIds.CONVERT_FROM_PDF_HUB -> R.string.desc_convert_from_pdf_hub
      ToolIds.CREATE_PDF -> R.string.desc_create_pdf
      ToolIds.WRITE_PDF -> R.string.desc_write_pdf
      ToolIds.CAMERA_TO_PDF -> R.string.desc_camera_to_pdf
      ToolIds.STRAIGHTEN_SCANS -> R.string.desc_straighten_scans
      ToolIds.WEBPAGE_TO_PDF -> R.string.desc_webpage_to_pdf
      ToolIds.IMAGES_TO_PDF -> R.string.desc_images_to_pdf
      ToolIds.PHOTO_COLLAGE -> R.string.desc_photo_collage
      ToolIds.CREATE_CARD -> R.string.desc_create_card
      ToolIds.CREATE_PDF_FORM -> R.string.desc_create_pdf_form
      ToolIds.JOB_APPLICATION_PDF -> R.string.desc_job_application_pdf
      ToolIds.GENERATE_QR_CODE -> R.string.desc_generate_qr_code
      ToolIds.CREATE_INVOICE -> R.string.desc_create_invoice
      ToolIds.CREATE_INVOICE_VISUAL -> R.string.desc_create_invoice_visual
      ToolIds.CREATE_E_INVOICE -> R.string.desc_create_e_invoice
      ToolIds.PDF_TO_E_INVOICE -> R.string.desc_pdf_to_e_invoice
      ToolIds.XML_E_INVOICE_TO_PDF -> R.string.desc_xml_e_invoice_to_pdf
      ToolIds.VALIDATE_E_INVOICE -> R.string.desc_validate_e_invoice
      ToolIds.EDIT_PDF -> R.string.desc_edit_pdf
      ToolIds.ANNOTATE_PDF -> R.string.desc_annotate_pdf
      ToolIds.FILL_PDF -> R.string.desc_fill_pdf
      ToolIds.MAKE_PDF_FILLABLE -> R.string.desc_make_pdf_fillable
      ToolIds.ADD_WATERMARK -> R.string.desc_add_watermark
      ToolIds.ADD_PAGE_NUMBERS -> R.string.desc_add_page_numbers
      ToolIds.ADD_HEADER_FOOTER -> R.string.desc_add_header_footer
      ToolIds.PDF_OVERLAY -> R.string.desc_pdf_overlay
      ToolIds.CROP_PDF -> R.string.desc_crop_pdf
      ToolIds.CHANGE_PAGE_SIZE -> R.string.desc_change_page_size
      ToolIds.CHANGE_PDF_INFO -> R.string.desc_change_pdf_info
      ToolIds.PDF_INFO -> R.string.desc_pdf_info
      ToolIds.MERGE_PDF -> R.string.desc_merge_pdf
      ToolIds.ASSEMBLE_PDF -> R.string.desc_assemble_pdf
      ToolIds.SPLIT_PDF -> R.string.desc_split_pdf
      ToolIds.REARRANGE_PAGES -> R.string.desc_rearrange_pages
      ToolIds.REMOVE_PAGES -> R.string.desc_remove_pages
      ToolIds.EXTRACT_PAGES -> R.string.desc_extract_pages
      ToolIds.ROTATE_PAGES -> R.string.desc_rotate_pages
      ToolIds.PAGES_PER_SHEET -> R.string.desc_pages_per_sheet
      ToolIds.PRINT_PDF -> R.string.desc_print_pdf
      ToolIds.CREATE_BOOKLET -> R.string.desc_create_booklet
      ToolIds.PRINT_POSTER -> R.string.desc_print_poster
      ToolIds.HALVE_PAGES -> R.string.desc_halve_pages
      ToolIds.BOOKMARK_PDF -> R.string.desc_bookmark_pdf
      ToolIds.EXTRACT_PDF_IMAGES -> R.string.desc_extract_pdf_images
      ToolIds.COPY_FROM_PDF -> R.string.desc_copy_from_pdf
      ToolIds.COMPRESS_PDF -> R.string.desc_compress_pdf
      ToolIds.PDF_TO_GRAYSCALE -> R.string.desc_pdf_to_grayscale
      ToolIds.INVERT_PDF_COLORS -> R.string.desc_invert_pdf_colors
      ToolIds.WEB_OPTIMIZE_PDF -> R.string.desc_web_optimize_pdf
      ToolIds.PDF_OCR -> R.string.desc_pdf_ocr
      ToolIds.REPAIR_PDF -> R.string.desc_repair_pdf
      ToolIds.RASTERIZE_PDF -> R.string.desc_rasterize_pdf
      ToolIds.FLATTEN_PDF -> R.string.desc_flatten_pdf
      ToolIds.PDF_TO_PDFA -> R.string.desc_pdf_to_pdfa
      ToolIds.PROTECT_PDF -> R.string.desc_protect_pdf
      ToolIds.UNLOCK_PDF -> R.string.desc_unlock_pdf
      ToolIds.SIGN_PDF -> R.string.desc_sign_pdf
      ToolIds.REDACT_PDF -> R.string.desc_redact_pdf
      ToolIds.REMOVE_PDF_METADATA -> R.string.desc_remove_pdf_metadata
      ToolIds.GENERATE_PASSWORD -> R.string.desc_generate_password
      ToolIds.VIEW_PDF -> R.string.desc_view_pdf
      ToolIds.COMPARE_PDFS -> R.string.desc_compare_pdfs
      ToolIds.SEARCH_IN_PDFS -> R.string.desc_search_in_pdfs
      ToolIds.CHECK_PDFA -> R.string.desc_check_pdfa
      ToolIds.VERIFY_SIGNATURES -> R.string.desc_verify_signatures
      ToolIds.SET_VIEWER_PREFS -> R.string.desc_set_viewer_prefs
      ToolIds.WORD_TO_PDF,
      ToolIds.DOCX_TO_PDF,
      ToolIds.DOC_TO_PDF -> R.string.desc_office_to_pdf
      ToolIds.POWERPOINT_TO_PDF,
      ToolIds.PPTX_TO_PDF,
      ToolIds.PPT_TO_PDF -> R.string.desc_slides_to_pdf
      ToolIds.EXCEL_TO_PDF,
      ToolIds.XLSX_TO_PDF,
      ToolIds.XLS_TO_PDF -> R.string.desc_sheets_to_pdf
      ToolIds.PUBLISHER_TO_PDF,
      ToolIds.PUB_TO_PDF -> R.string.desc_publisher_to_pdf
      ToolIds.JPG_TO_PDF,
      ToolIds.PNG_TO_PDF,
      ToolIds.WEBP_TO_PDF,
      ToolIds.HEIC_TO_PDF,
      ToolIds.SVG_TO_PDF,
      ToolIds.TIFF_TO_PDF -> R.string.desc_image_format_to_pdf
      ToolIds.ODT_TO_PDF,
      ToolIds.ODG_TO_PDF,
      ToolIds.ODS_TO_PDF,
      ToolIds.ODP_TO_PDF -> R.string.desc_opendoc_to_pdf
      ToolIds.TEXT_TO_PDF,
      ToolIds.RTF_TO_PDF,
      ToolIds.MARKDOWN_TO_PDF -> R.string.desc_text_to_pdf
      ToolIds.EPUB_TO_PDF -> R.string.desc_epub_to_pdf
      ToolIds.PS_TO_PDF -> R.string.desc_ps_to_pdf
      ToolIds.UDF_TO_PDF,
      ToolIds.OFD_TO_PDF -> R.string.desc_fixed_doc_to_pdf
      ToolIds.EML_TO_PDF -> R.string.desc_eml_to_pdf
      ToolIds.PDF_TO_WORD,
      ToolIds.PDF_TO_DOCX,
      ToolIds.PDF_TO_ODT -> R.string.desc_pdf_to_word
      ToolIds.PDF_TO_POWERPOINT,
      ToolIds.PDF_TO_PPTX,
      ToolIds.PDF_TO_ODP -> R.string.desc_pdf_to_slides
      ToolIds.PDF_TO_EXCEL,
      ToolIds.PDF_TO_XLSX,
      ToolIds.PDF_TO_ODS -> R.string.desc_pdf_to_excel
      ToolIds.PDF_TO_IMAGES,
      ToolIds.PDF_TO_JPG,
      ToolIds.PDF_TO_PNG,
      ToolIds.PDF_TO_SVG,
      ToolIds.PDF_TO_TIFF -> R.string.desc_pdf_to_images
      ToolIds.PDF_TO_TEXT,
      ToolIds.PDF_TO_RTF,
      ToolIds.PDF_TO_HTML,
      ToolIds.PDF_TO_MARKDOWN -> R.string.desc_pdf_to_text
      ToolIds.PDF_TO_EPUB -> R.string.desc_pdf_to_epub
      ToolIds.COMPRESS_IMAGES -> R.string.desc_compress_images
      ToolIds.HEIC_TO_JPG,
      ToolIds.HEIC_TO_PNG,
      ToolIds.WEBP_TO_JPG,
      ToolIds.WEBP_TO_PNG,
      ToolIds.SVG_TO_JPG,
      ToolIds.SVG_TO_PNG -> R.string.desc_convert_images
      ToolIds.PDF_PRINTER -> R.string.desc_pdf_printer
      ToolIds.PDF_READER -> R.string.desc_pdf_reader
      ToolIds.FILE_MANAGER -> R.string.desc_file_manager
      else -> R.string.desc_pdf_converter_hub
    }
}
