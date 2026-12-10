package com.pdftools.core.convert.converters

import com.pdftools.core.convert.BatchConversionOrchestrator
import com.pdftools.core.convert.MimeType
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.PdfWorkspaceManager

private const val NOTE_PDF_TO_WORD =
  "Converted on-device with PDFBox-Android + Apache POI XWPF. Headings, styles, lists, tables, images, and links are preserved; complex magazine multi-column spreads may reflow."
private const val NOTE_PDF_TO_EXCEL =
  "Detects lattice and stream tables on-device with PDFBox coordinate clustering and writes typed cells to XLSX. Complex nested tables or scans benefit from enabling OCR or the optional conversion server."
private const val NOTE_PDF_TO_PPTX =
  "Converted on-device with PDFBox-Android + Apache POI XSLF. Editable text boxes, vector rectangles, and images are placed per slide; complex vector illustrations may simplify (use Image + search layer for exact visuals)."
private const val NOTE_PDF_TO_ODT =
  "Generated on-device as spec-compliant OpenDocument (.odt) from extracted PDF headings, paragraphs, lists, tables, and images. Complex multi-column layouts may reflow."
private const val NOTE_PDF_TO_ODS =
  "Detects tables on-device via PDFBox lattice/stream analysis and writes typed cells to OpenDocument Spreadsheet (.ods). Enable OCR for scanned tables."
private const val NOTE_PDF_TO_ODP =
  "Generated on-device as OpenDocument Presentation (.odp) with positioned slide frames and images. Complex vector artwork may simplify."
private const val NOTE_PDF_TO_RTF =
  "Converted on-device to Rich Text Format (.rtf) preserving headings, styles, tables, Unicode text, and embedded images. Complex floating frames reflow linearly."
private const val NOTE_PDF_TO_HTML =
  "Exports semantic HTML5 (headings, paragraphs, tables, links, inline or zipped images). Complex absolute-positioned print layouts reflow responsively."
private const val NOTE_PDF_TO_MARKDOWN =
  "Exports clean Markdown with ATX headings, lists, GFM tables, and fenced code blocks. Visual positioning and custom typography are intentionally simplified."
private const val NOTE_PDF_TO_EPUB =
  "Builds reflowable EPUB 3 chapters with TOC and page-1 cover on-device. Fixed multi-column spreads and diagrams reflow linearly for e-readers."
private const val NOTE_PDF_TO_SVG =
  "Exports PDF vector lines, rectangles, curves, text, and embedded images to SVG on-device. Scanned pages or complex shadings fall back to an embedded raster image with a warning."
private const val NOTE_PDF_TO_PDFA =
  "Embeds XMP PDF/A metadata and sRGB output intent on-device (reusing Phase 3 PDF/A engine). Strict ISO VeraPDF validation can optionally use the conversion server."

class ConvertFromPdfHubConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.CONVERT_FROM_PDF_HUB,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.ANY,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Converts one or more PDFs on-device to Word, Excel, PowerPoint, OpenDocument, Text, RTF, HTML, Markdown, EPUB, Images, TIFF, SVG, or PDF/A.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToWordConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_WORD,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.DOCX,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_WORD,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToPowerPointConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_POWERPOINT,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.PPTX,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_PPTX,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToExcelConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_EXCEL,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.XLSX,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_EXCEL,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToImagesConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_IMAGES,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.PNG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToJpgConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_JPG,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.JPG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToPngConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_PNG,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.PNG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToSvgConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_SVG,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.SVG,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_SVG,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToTiffConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_TIFF,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.TIFF,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToDocxConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_DOCX,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.DOCX,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_WORD,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToPptxConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_PPTX,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.PPTX,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_PPTX,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToXlsxConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_XLSX,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.XLSX,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_EXCEL,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToOdtConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_ODT,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.ODT,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_ODT,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToOdsConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_ODS,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.ODS,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_ODS,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToOdpConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_ODP,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.ODP,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_ODP,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToTextConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_TEXT,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.TXT,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToRtfConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_RTF,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.RTF,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_RTF,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToEpubConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_EPUB,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.EPUB,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_EPUB,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToHtmlConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_HTML,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.HTML,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_HTML,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToMarkdownConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_MARKDOWN,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.MARKDOWN,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_MARKDOWN,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class PdfToPdfAConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.PDF_TO_PDFA,
  inputTypes = setOf(MimeType.PDF),
  output = MimeType.PDF_A,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = NOTE_PDF_TO_PDFA,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)
