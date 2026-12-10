package com.pdftools.core.convert.converters

import com.pdftools.core.convert.BatchConversionOrchestrator
import com.pdftools.core.convert.MimeType
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.pdf.PdfWorkspaceManager

class CompressImagesConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.COMPRESS_IMAGES,
  inputTypes = setOf(MimeType.JPG, MimeType.PNG, MimeType.WEBP, MimeType.HEIC),
  output = MimeType.JPG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class HeicToJpgConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.HEIC_TO_JPG,
  inputTypes = setOf(MimeType.HEIC),
  output = MimeType.JPG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class HeicToPngConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.HEIC_TO_PNG,
  inputTypes = setOf(MimeType.HEIC),
  output = MimeType.PNG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class WebpToJpgConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.WEBP_TO_JPG,
  inputTypes = setOf(MimeType.WEBP),
  output = MimeType.JPG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class WebpToPngConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.WEBP_TO_PNG,
  inputTypes = setOf(MimeType.WEBP),
  output = MimeType.PNG,
  engine = ConverterEngine.ON_DEVICE,
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class SvgToJpgConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.SVG_TO_JPG,
  inputTypes = setOf(MimeType.SVG),
  output = MimeType.JPG,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Rasterized on-device with AndroidSVG onto an opaque background color.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)

class SvgToPngConverter(
  orchestrator: BatchConversionOrchestrator = BatchConversionOrchestrator(),
  workspaceManager: PdfWorkspaceManager? = null,
) : BaseRealConverter(
  id = ToolIds.SVG_TO_PNG,
  inputTypes = setOf(MimeType.SVG),
  output = MimeType.PNG,
  engine = ConverterEngine.ON_DEVICE,
  fidelityNote = "Rasterized on-device with AndroidSVG preserving alpha transparency.",
  orchestrator = orchestrator,
  workspaceManager = workspaceManager,
)
