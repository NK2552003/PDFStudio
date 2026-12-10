package com.pdftools.core.pdf.usecase

import com.tom_roush.pdfbox.contentstream.operator.Operator
import com.tom_roush.pdfbox.cos.COSArray
import com.tom_roush.pdfbox.cos.COSBase
import com.tom_roush.pdfbox.cos.COSName
import com.tom_roush.pdfbox.cos.COSString
import com.tom_roush.pdfbox.pdfparser.PDFStreamParser
import com.tom_roush.pdfbox.pdfwriter.ContentStreamWriter
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.common.PDStream
import com.tom_roush.pdfbox.pdmodel.graphics.image.PDImageXObject
import com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotationWidget
import com.tom_roush.pdfbox.text.PDFTextStripper
import com.tom_roush.pdfbox.text.TextPosition
import com.tom_roush.pdfbox.util.Matrix
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.security.SecureRandom
import javax.inject.Inject
import kotlin.math.ln

// ---------------------------------------------------------------------------
// 4. Redact PDF — TRUE Redaction (content-stream removal + metadata scrub)
// ---------------------------------------------------------------------------

/** Normalized [0..1] top-down UI coordinates for a redaction box on a PDF page. */
data class RedactionRect(
  val pageIndex0: Int,
  val left: Float,
  val top: Float,
  val right: Float,
  val bottom: Float,
  val matchedText: String? = null,
)

data class RedactPdfRequest(
  val inputFile: File,
  val password: String? = null,
  val redactions: List<RedactionRect>,
  val scrubMetadata: Boolean = true,
  val outputFile: File,
)

data class RedactPdfResult(
  val outputFile: File,
  val redactedRegionsCount: Int,
  val pagesAffected: Int,
)

class RedactPdfUseCase @Inject constructor() {

  /**
   * Searches all pages for [query] (plain text or regex) and returns exact normalized
   * [RedactionRect] bounding boxes suitable for live preview and true redaction.
   */
  suspend fun findTextMatches(
    file: File,
    query: String,
    isRegex: Boolean = false,
    ignoreCase: Boolean = true,
    password: String? = null,
  ): List<RedactionRect> =
    withContext(Dispatchers.IO) {
      if (query.isBlank()) return@withContext emptyList()
      val options = if (ignoreCase) setOf(RegexOption.IGNORE_CASE) else emptySet()
      val regex =
        if (isRegex) Regex(query, options)
        else Regex(Regex.escape(query), options)

      val found = mutableListOf<RedactionRect>()
      PdfBoxLoader.load(file, password).use { doc ->
        for (pageIdx in 0 until doc.numberOfPages) {
          val page = doc.getPage(pageIdx)
          val box = page.cropBox ?: page.mediaBox
          val pageW = box.width.coerceAtLeast(1f)
          val pageH = box.height.coerceAtLeast(1f)

          val pageChars = mutableListOf<Pair<Char, TextPosition>>()
          val stripper =
            object : PDFTextStripper() {
              override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                for (tp in textPositions) {
                  val u = tp.unicode
                  if (u.isNotEmpty()) {
                    for (ch in u) {
                      pageChars.add(ch to tp)
                    }
                  }
                }
                pageChars.add('\n' to (textPositions.lastOrNull() ?: return))
              }
            }
          stripper.startPage = pageIdx + 1
          stripper.endPage = pageIdx + 1
          stripper.getText(doc)

          val fullPageStr = buildString(pageChars.size) { pageChars.forEach { append(it.first) } }
          for (match in regex.findAll(fullPageStr)) {
            val range = match.range
            if (range.isEmpty()) continue
            var minX = Float.MAX_VALUE
            var minY = Float.MAX_VALUE
            var maxX = Float.MIN_VALUE
            var maxY = Float.MIN_VALUE
            for (i in range) {
              val (ch, tp) = pageChars[i]
              if (ch == '\n') continue
              val x0 = tp.xDirAdj
              val x1 = tp.xDirAdj + tp.widthDirAdj
              val yTop = tp.yDirAdj - tp.heightDir
              val yBot = tp.yDirAdj + tp.heightDir * 0.2f
              if (x0 < minX) minX = x0
              if (x1 > maxX) maxX = x1
              if (yTop < minY) minY = yTop
              if (yBot > maxY) maxY = yBot
            }
            if (minX < maxX && minY < maxY) {
              found.add(
                RedactionRect(
                  pageIndex0 = pageIdx,
                  left = ((minX - 1f) / pageW).coerceIn(0f, 1f),
                  top = ((minY - 1f) / pageH).coerceIn(0f, 1f),
                  right = ((maxX + 1f) / pageW).coerceIn(0f, 1f),
                  bottom = ((maxY + 1f) / pageH).coerceIn(0f, 1f),
                  matchedText = match.value,
                )
              )
            }
          }
        }
      }
      found
    }

  /**
   * Applies TRUE, irreversible redaction:
   * 1. Locates all character positions intersecting any [RedactionRect] on each affected page.
   * 2. Rewrites the page content stream to strip redacted characters from Tj/TJ/'/" text operators
   *    and drops/blacks out image XObjects (Do) overlapping redaction boxes.
   * 3. Removes annotations overlapping redaction boxes.
   * 4. Draws solid opaque black redaction bars over every redacted region.
   * 5. Scrubs Info dictionary and XMP metadata streams so redacted text cannot leak via metadata.
   */
  suspend fun execute(
    request: RedactPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): RedactPdfResult =
    withContext(Dispatchers.IO) {
      require(request.redactions.isNotEmpty()) { "Mark at least one region or text match to redact." }
      request.outputFile.parentFile?.mkdirs()

      val byPage = request.redactions.groupBy { it.pageIndex0 }
      var affectedPages = 0

      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        val totalAffected = byPage.size.coerceAtLeast(1)

        byPage.entries.forEachIndexed { entryIdx, (pageIdx, pageRedactions) ->
          if (isCancelled()) throw CancellationException("Redaction cancelled")
          if (pageIdx !in 0 until doc.numberOfPages) return@forEachIndexed
          affectedPages++

          val page = doc.getPage(pageIdx)
          val box = page.cropBox ?: page.mediaBox
          val pageW = box.width.coerceAtLeast(1f)
          val pageH = box.height.coerceAtLeast(1f)

          // Step 1: Collect exact per-character TextPosition flags on this page
          val charRedactedFlags = mutableListOf<Boolean>()
          val stripper =
            object : PDFTextStripper() {
              override fun writeString(text: String, textPositions: MutableList<TextPosition>) {
                for (tp in textPositions) {
                  val cx = ((tp.xDirAdj + tp.widthDirAdj * 0.5f) / pageW).coerceIn(0f, 1f)
                  val cy = ((tp.yDirAdj - tp.heightDir * 0.4f) / pageH).coerceIn(0f, 1f)
                  val hit =
                    pageRedactions.any { r ->
                      cx in (r.left - 0.004f)..(r.right + 0.004f) &&
                        cy in (r.top - 0.006f)..(r.bottom + 0.006f)
                    }
                  charRedactedFlags.add(hit)
                }
              }
            }
          stripper.startPage = pageIdx + 1
          stripper.endPage = pageIdx + 1
          stripper.getText(doc)

          val redactedTerms =
            pageRedactions.mapNotNull { it.matchedText?.takeIf { t -> t.isNotBlank() } }

          // Step 2: Rewrite page content stream removing redacted text glyphs & overlapping image ops
          rewritePageStreamForRedaction(
            doc = doc,
            page = page,
            box = box,
            redactions = pageRedactions,
            charRedactedFlags = charRedactedFlags,
            redactedTerms = redactedTerms,
          )

          // Step 3: Remove any interactive annotations intersecting a redaction box
          val existingAnnots = page.annotations
          if (existingAnnots.isNotEmpty()) {
            val kept =
              existingAnnots.filter { annot ->
                val ar = annot.rectangle ?: return@filter true
                val aLeft = (ar.lowerLeftX - box.lowerLeftX) / pageW
                val aRight = (ar.upperRightX - box.lowerLeftX) / pageW
                val aTop = 1f - ((ar.upperRightY - box.lowerLeftY) / pageH)
                val aBottom = 1f - ((ar.lowerLeftY - box.lowerLeftY) / pageH)
                pageRedactions.none { r ->
                  aLeft < r.right && aRight > r.left && aTop < r.bottom && aBottom > r.top
                }
              }
            page.annotations = kept
          }

          // Step 4: Paint permanent opaque black redaction bars on top
          PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
            cs.saveGraphicsState()
            cs.setNonStrokingColor(0f, 0f, 0f)
            for (r in pageRedactions) {
              val rx = box.lowerLeftX + r.left * pageW
              val rw = ((r.right - r.left) * pageW).coerceAtLeast(2f)
              val rh = ((r.bottom - r.top) * pageH).coerceAtLeast(2f)
              val ry = box.lowerLeftY + pageH - r.bottom * pageH
              cs.addRect(rx, ry, rw, rh)
              cs.fill()
            }
            cs.restoreGraphicsState()
          }

          onProgress(
            (entryIdx + 1).toFloat() / totalAffected * 0.88f,
            "Redacting page ${pageIdx + 1}...",
          )
        }

        // Step 5: Scrub Info dictionary & XMP metadata to prevent data leaks
        if (request.scrubMetadata) {
          val info = doc.documentInformation
          if (info != null) {
            val terms = request.redactions.mapNotNull { it.matchedText?.lowercase() }.filter { it.isNotBlank() }
            if (terms.isEmpty()) {
              // Strip potentially sensitive metadata fields completely
              info.author = null
              info.subject = null
              info.keywords = null
              info.creator = null
              info.producer = null
            } else {
              for (key in info.metadataKeys.toList()) {
                val value = info.getCustomMetadataValue(key) ?: continue
                if (terms.any { value.lowercase().contains(it) }) {
                  info.setCustomMetadataValue(key, null)
                }
              }
            }
          }
          doc.documentCatalog?.metadata = null
        }

        onProgress(0.94f, "Saving redacted PDF...")
        doc.save(request.outputFile)
      }

      onProgress(1f, "Redaction complete")
      RedactPdfResult(
        outputFile = request.outputFile,
        redactedRegionsCount = request.redactions.size,
        pagesAffected = affectedPages,
      )
    }

  private fun rewritePageStreamForRedaction(
    doc: PDDocument,
    page: PDPage,
    box: PDRectangle,
    redactions: List<RedactionRect>,
    charRedactedFlags: List<Boolean>,
    redactedTerms: List<String>,
  ) {
    val parser = PDFStreamParser(page)
    parser.parse()
    val tokens = parser.tokens
    val outTokens = mutableListOf<Any>()

    var charCursor = 0
    val ctmStack = ArrayDeque<Matrix>().apply { addLast(Matrix()) }
    val pendingOperands = mutableListOf<Any>()

    fun flushOperands() {
      outTokens.addAll(pendingOperands)
      pendingOperands.clear()
    }

    fun stripStringOperand(cosStr: COSString): COSString {
      val text = cosStr.string
      val sb = StringBuilder(text.length)
      for (i in text.indices) {
        val redactedByPos =
          if (charCursor < charRedactedFlags.size) {
            charRedactedFlags[charCursor++]
          } else {
            false
          }
        if (!redactedByPos) {
          sb.append(text[i])
        } else {
          sb.append(' ')
        }
      }
      var cleaned = sb.toString()
      for (term in redactedTerms) {
        if (cleaned.contains(term, ignoreCase = true)) {
          cleaned = cleaned.replace(term, " ".repeat(term.length), ignoreCase = true)
        }
      }
      return COSString(cleaned)
    }

    for (token in tokens) {
      if (token !is Operator) {
        pendingOperands.add(token)
        continue
      }

      when (token.name) {
        "q" -> {
          ctmStack.addLast(ctmStack.last().clone())
          flushOperands()
          outTokens.add(token)
        }
        "Q" -> {
          if (ctmStack.size > 1) ctmStack.removeLast()
          flushOperands()
          outTokens.add(token)
        }
        "cm" -> {
          if (pendingOperands.size >= 6) {
            val nums =
              pendingOperands.takeLast(6).mapNotNull { (it as? Number)?.toFloat() ?: (it as? com.tom_roush.pdfbox.cos.COSNumber)?.floatValue() }
            if (nums.size == 6) {
              val m = Matrix(nums[0], nums[1], nums[2], nums[3], nums[4], nums[5])
              val updated = m.multiply(ctmStack.removeLast())
              ctmStack.addLast(updated)
            }
          }
          flushOperands()
          outTokens.add(token)
        }
        "Tj", "'", "\"" -> {
          // Last operand is COSString
          if (pendingOperands.isNotEmpty() && pendingOperands.last() is COSString) {
            val original = pendingOperands.removeAt(pendingOperands.lastIndex) as COSString
            pendingOperands.add(stripStringOperand(original))
          }
          flushOperands()
          outTokens.add(token)
        }
        "TJ" -> {
          if (pendingOperands.isNotEmpty() && pendingOperands.last() is COSArray) {
            val arr = pendingOperands.removeAt(pendingOperands.lastIndex) as COSArray
            val newArr = COSArray()
            for (i in 0 until arr.size()) {
              val item: COSBase = arr[i]
              if (item is COSString) {
                newArr.add(stripStringOperand(item))
              } else {
                newArr.add(item)
              }
            }
            pendingOperands.add(newArr)
          }
          flushOperands()
          outTokens.add(token)
        }
        "Do" -> {
          val xObjName = pendingOperands.lastOrNull() as? COSName
          val xObj = xObjName?.let { runCatching { page.resources?.getXObject(it) }.getOrNull() }
          var dropImage = false
          if (xObj is PDImageXObject) {
            val ctm = ctmStack.last()
            val imgLeft = ((ctm.translateX - box.lowerLeftX) / box.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
            val imgRight = ((ctm.translateX + ctm.scaleX - box.lowerLeftX) / box.width.coerceAtLeast(1f)).coerceIn(0f, 1f)
            val imgBottomPdf = ctm.translateY
            val imgTopPdf = ctm.translateY + ctm.scaleY
            val imgTop = (1f - ((imgTopPdf - box.lowerLeftY) / box.height.coerceAtLeast(1f))).coerceIn(0f, 1f)
            val imgBottom = (1f - ((imgBottomPdf - box.lowerLeftY) / box.height.coerceAtLeast(1f))).coerceIn(0f, 1f)

            val overlaps =
              redactions.any { r ->
                val l = minOf(imgLeft, imgRight)
                val rt = maxOf(imgLeft, imgRight)
                val t = minOf(imgTop, imgBottom)
                val b = maxOf(imgTop, imgBottom)
                l < r.right && rt > r.left && t < r.bottom && b > r.top
              }
            if (overlaps) {
              // Remove underlying image object from content stream so hidden image data is destroyed
              dropImage = true
            }
          }
          if (dropImage) {
            pendingOperands.clear()
          } else {
            flushOperands()
            outTokens.add(token)
          }
        }
        else -> {
          flushOperands()
          outTokens.add(token)
        }
      }
    }
    flushOperands()

    val newStream = PDStream(doc)
    newStream.createOutputStream(COSName.FLATE_DECODE).use { os ->
      val writer = ContentStreamWriter(os)
      writer.writeTokens(outTokens)
    }
    page.setContents(newStream)
  }
}

// ---------------------------------------------------------------------------
// 5. Remove PDF Metadata (Inspect & selectively strip Info + XMP)
// ---------------------------------------------------------------------------

data class PdfMetadataSnapshot(
  val infoFields: Map<String, String>,
  val hasXmpMetadata: Boolean,
  val xmpPreview: String?,
)

data class RemoveMetadataRequest(
  val inputFile: File,
  val password: String? = null,
  val removeAll: Boolean = true,
  val fieldsToRemove: Set<String> = emptySet(),
  val removeXmp: Boolean = true,
  val outputFile: File,
)

class RemoveMetadataUseCase @Inject constructor() {

  suspend fun inspectMetadata(file: File, password: String? = null): PdfMetadataSnapshot =
    withContext(Dispatchers.IO) {
      PdfBoxLoader.load(file, password).use { doc ->
        val info = doc.documentInformation
        val map = linkedMapOf<String, String>()
        if (info != null) {
          info.title?.takeIf { it.isNotBlank() }?.let { map["Title"] = it }
          info.author?.takeIf { it.isNotBlank() }?.let { map["Author"] = it }
          info.subject?.takeIf { it.isNotBlank() }?.let { map["Subject"] = it }
          info.keywords?.takeIf { it.isNotBlank() }?.let { map["Keywords"] = it }
          info.creator?.takeIf { it.isNotBlank() }?.let { map["Creator"] = it }
          info.producer?.takeIf { it.isNotBlank() }?.let { map["Producer"] = it }
          info.creationDate?.let { map["CreationDate"] = it.time.toString() }
          info.modificationDate?.let { map["ModDate"] = it.time.toString() }
          for (key in info.metadataKeys) {
            if (key !in map) {
              info.getCustomMetadataValue(key)?.takeIf { it.isNotBlank() }?.let { map[key] = it }
            }
          }
        }
        val xmpStream = doc.documentCatalog?.metadata
        val xmpText =
          runCatching {
            xmpStream?.exportXMPMetadata()?.use { it.readBytes().decodeToString() }
          }.getOrNull()
        PdfMetadataSnapshot(
          infoFields = map,
          hasXmpMetadata = xmpStream != null,
          xmpPreview = xmpText?.take(800),
        )
      }
    }

  suspend fun execute(
    request: RemoveMetadataRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      request.outputFile.parentFile?.mkdirs()
      onProgress(0.25f, "Reading PDF metadata...")

      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        if (isCancelled()) throw CancellationException("Remove metadata cancelled")
        val info = doc.documentInformation
        if (request.removeAll) {
          val keys = info?.metadataKeys?.toList().orEmpty()
          keys.forEach { key -> info?.setCustomMetadataValue(key, null) }
          info?.title = null
          info?.author = null
          info?.subject = null
          info?.keywords = null
          info?.creator = null
          info?.producer = null
          info?.creationDate = null
          info?.modificationDate = null
          doc.documentCatalog?.metadata = null
        } else {
          for (field in request.fieldsToRemove) {
            when (field) {
              "Title" -> info?.title = null
              "Author" -> info?.author = null
              "Subject" -> info?.subject = null
              "Keywords" -> info?.keywords = null
              "Creator" -> info?.creator = null
              "Producer" -> info?.producer = null
              "CreationDate" -> info?.creationDate = null
              "ModDate" -> info?.modificationDate = null
              else -> info?.setCustomMetadataValue(field, null)
            }
          }
          if (request.removeXmp) {
            doc.documentCatalog?.metadata = null
          }
        }
        onProgress(0.8f, "Saving cleaned PDF...")
        doc.save(request.outputFile)
      }

      onProgress(1f, "Metadata removed")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 6. Flatten PDF (AcroForm fields & annotations baked into page content)
// ---------------------------------------------------------------------------

data class FlattenPdfRequest(
  val inputFile: File,
  val password: String? = null,
  val flattenFormFields: Boolean = true,
  val flattenAnnotations: Boolean = true,
  val outputFile: File,
)

class FlattenPdfUseCase @Inject constructor() {
  suspend fun execute(
    request: FlattenPdfRequest,
    onProgress: suspend (Float, String) -> Unit = { _, _ -> },
    isCancelled: () -> Boolean = { false },
  ): File =
    withContext(Dispatchers.IO) {
      require(request.flattenFormFields || request.flattenAnnotations) {
        "Select at least form fields or annotations to flatten."
      }
      request.outputFile.parentFile?.mkdirs()

      PdfBoxLoader.load(request.inputFile, request.password).use { doc ->
        if (isCancelled()) throw CancellationException("Flatten cancelled")

        if (request.flattenFormFields) {
          onProgress(0.35f, "Flattening interactive form fields...")
          val acroForm = doc.documentCatalog?.acroForm
          if (acroForm != null && acroForm.fields.isNotEmpty()) {
            runCatching { acroForm.flatten() }.onFailure {
              // Fallback if an appearance stream is missing on a malformed form
              acroForm.fields.clear()
              doc.documentCatalog.acroForm = null
            }
          }
        }

        if (request.flattenAnnotations) {
          val total = doc.numberOfPages.coerceAtLeast(1)
          for (i in 0 until doc.numberOfPages) {
            if (isCancelled()) throw CancellationException("Flatten cancelled")
            val page = doc.getPage(i)
            val annots = page.annotations.toList()
            val toKeep = mutableListOf<com.tom_roush.pdfbox.pdmodel.interactive.annotation.PDAnnotation>()

            for (annot in annots) {
              if (!request.flattenFormFields && annot is PDAnnotationWidget) {
                toKeep.add(annot)
                continue
              }
              // Bake normal appearance stream onto the page if present
              val apStream = annot.normalAppearanceStream
              val rect: PDRectangle? = annot.rectangle
              if (apStream != null && rect != null && rect.width > 0f && rect.height > 0f) {
                runCatching {
                  PDPageContentStream(doc, page, PDPageContentStream.AppendMode.APPEND, true, true).use { cs ->
                    cs.saveGraphicsState()
                    val bbox = apStream.bBox ?: PDRectangle(rect.width, rect.height)
                    val sx = rect.width / bbox.width.coerceAtLeast(1f)
                    val sy = rect.height / bbox.height.coerceAtLeast(1f)
                    cs.transform(
                      Matrix(
                        sx,
                        0f,
                        0f,
                        sy,
                        rect.lowerLeftX - bbox.lowerLeftX * sx,
                        rect.lowerLeftY - bbox.lowerLeftY * sy,
                      )
                    )
                    cs.drawForm(apStream)
                    cs.restoreGraphicsState()
                  }
                }
              }
            }
            page.annotations = toKeep
            onProgress(0.4f + ((i + 1).toFloat() / total) * 0.5f, "Flattening page ${i + 1}/$total...")
          }
        }

        doc.save(request.outputFile)
      }

      onProgress(1f, "PDF flattened")
      request.outputFile
    }
}

// ---------------------------------------------------------------------------
// 7. Generate Password (SecureRandom only, strength meter, passphrase mode)
// ---------------------------------------------------------------------------

enum class PasswordStrengthLevel(val label: String, val scoreFraction: Float) {
  WEAK("Weak", 0.25f),
  FAIR("Fair", 0.50f),
  STRONG("Strong", 0.78f),
  VERY_STRONG("Very strong", 1.0f),
}

data class PasswordGenerationConfig(
  val length: Int = 20, // 8..128
  val includeUppercase: Boolean = true,
  val includeLowercase: Boolean = true,
  val includeDigits: Boolean = true,
  val includeSymbols: Boolean = true,
  val excludeAmbiguous: Boolean = true,
  val passphraseMode: Boolean = false,
  val wordCount: Int = 5, // 3..10
  val wordSeparator: String = "-",
  val capitalizeWords: Boolean = true,
  val includeNumberInPassphrase: Boolean = true,
)

data class GeneratedPasswordResult(
  val value: String,
  val entropyBits: Double,
  val strength: PasswordStrengthLevel,
)

class PasswordGeneratorUseCase @Inject constructor() {
  private val secureRandom = SecureRandom()

  companion object {
    private const val UPPER = "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
    private const val LOWER = "abcdefghijklmnopqrstuvwxyz"
    private const val DIGITS = "0123456789"
    private const val SYMBOLS = "!@#\$%^&*()-_=+[]{};:,.<>?"
    private val AMBIGUOUS = setOf('I', 'l', '1', 'O', '0', 'o')

    // Built-in EFF-inspired memorable word list for offline SecureRandom passphrases
    private val WORD_LIST = listOf(
      "acorn", "albatross", "amber", "anchor", "apricot", "arch", "atlas", "aurora",
      "bamboo", "beacon", "berry", "bison", "blaze", "boulder", "breeze", "bridge",
      "cactus", "canyon", "cargo", "cascade", "cedar", "celestial", "chalk", "cinder",
      "citadel", "clover", "cobalt", "comet", "compass", "condor", "coral", "crane",
      "crater", "crimson", "crystal", "cypress", "dagger", "delta", "desert", "dolphin",
      "dragon", "drift", "dune", "eagle", "echo", "eclipse", "ember", "emerald",
      "falcon", "feather", "fern", "fjord", "flint", "forest", "fossil", "fountain",
      "galaxy", "garnet", "geyser", "glacier", "granite", "griffin", "grove", "harbor",
      "harvest", "hawk", "hazel", "helium", "heron", "horizon", "hummingbird", "indigo",
      "island", "ivory", "jade", "jaguar", "jasper", "juniper", "kestrel", "keystone",
      "lagoon", "lantern", "larch", "laurel", "leopard", "lichen", "lilac", "lotus",
      "lynx", "magnet", "magpie", "mango", "maple", "marble", "meadow", "mercury",
      "meteor", "mineral", "mirage", "monarch", "monolith", "monsoon", "moss", "nebula",
      "nectar", "nickel", "nova", "oak", "oasis", "obsidian", "ocelot", "olive",
      "onyx", "opal", "orbit", "orchid", "oriole", "osprey", "otter", "owl",
      "paladin", "panther", "papyrus", "paragon", "pebble", "pelican", "pendulum", "peony",
      "peregrine", "phantom", "phoenix", "pine", "pioneer", "planet", "platinum", "plover",
      "polar", "poplar", "prairie", "prism", "pulsar", "puma", "quartz", "quasar",
      "quiver", "radish", "rainbow", "rapids", "raven", "redwood", "reef", "ridge",
      "river", "robin", "rocket", "ruby", "saffron", "sage", "salmon", "sapphire",
      "saturn", "scarlet", "schooner", "sequoia", "serpent", "shadow", "sherpa", "shimmer",
      "sierra", "silver", "skylark", "slate", "solstice", "sparrow", "spectrum", "sphinx",
      "spruce", "starlight", "stella", "stone", "storm", "summit", "sunflower", "sunrise",
      "swift", "sycamore", "talisman", "tangerine", "tempest", "terrace", "thistle", "thunder",
      "tiger", "timber", "titan", "topaz", "tornado", "toucan", "trident", "tundra",
      "turquoise", "twilight", "umber", "unicorn", "valley", "vanguard", "velvet", "verbena",
      "vertex", "vesper", "violet", "viper", "volcano", "vortex", "voyager", "walnut",
      "waterfall", "whisper", "wildfire", "willow", "windward", "wisteria", "wolf", "wren",
      "xenon", "yarrow", "yucca", "zenith", "zephyr", "zircon",
    )

    fun evaluateStrength(password: String): Pair<Double, PasswordStrengthLevel> {
      if (password.isEmpty()) return 0.0 to PasswordStrengthLevel.WEAK
      var pool = 0
      if (password.any { it.isLowerCase() }) pool += 26
      if (password.any { it.isUpperCase() }) pool += 26
      if (password.any { it.isDigit() }) pool += 10
      if (password.any { !it.isLetterOrDigit() }) pool += 28
      val bits = password.length * (ln(pool.coerceAtLeast(1).toDouble()) / ln(2.0))
      val level =
        when {
          bits < 40.0 -> PasswordStrengthLevel.WEAK
          bits < 60.0 -> PasswordStrengthLevel.FAIR
          bits < 85.0 -> PasswordStrengthLevel.STRONG
          else -> PasswordStrengthLevel.VERY_STRONG
        }
      return bits to level
    }
  }

  fun generate(config: PasswordGenerationConfig): GeneratedPasswordResult {
    return if (config.passphraseMode) {
      generatePassphrase(config)
    } else {
      generateCharacters(config)
    }
  }

  private fun generateCharacters(config: PasswordGenerationConfig): GeneratedPasswordResult {
    val length = config.length.coerceIn(8, 128)
    fun filterChars(raw: String): String =
      if (config.excludeAmbiguous) raw.filterNot { it in AMBIGUOUS } else raw

    val pools = mutableListOf<String>()
    if (config.includeUppercase) pools.add(filterChars(UPPER))
    if (config.includeLowercase) pools.add(filterChars(LOWER))
    if (config.includeDigits) pools.add(filterChars(DIGITS))
    if (config.includeSymbols) pools.add(filterChars(SYMBOLS))
    if (pools.isEmpty()) {
      pools.add(filterChars(LOWER))
      pools.add(filterChars(DIGITS))
    }

    val combined = pools.joinToString("")
    val chars = CharArray(length)
    // Guarantee at least one character from each enabled pool
    pools.forEachIndexed { idx, pool ->
      if (idx < length) {
        chars[idx] = pool[secureRandom.nextInt(pool.length)]
      }
    }
    for (i in pools.size until length) {
      chars[i] = combined[secureRandom.nextInt(combined.length)]
    }
    // Fisher-Yates shuffle with SecureRandom
    for (i in length - 1 downTo 1) {
      val j = secureRandom.nextInt(i + 1)
      val tmp = chars[i]
      chars[i] = chars[j]
      chars[j] = tmp
    }

    val value = String(chars)
    val bits = length * (ln(combined.length.toDouble()) / ln(2.0))
    val (_, level) = evaluateStrength(value)
    return GeneratedPasswordResult(value = value, entropyBits = bits, strength = level)
  }

  private fun generatePassphrase(config: PasswordGenerationConfig): GeneratedPasswordResult {
    val count = config.wordCount.coerceIn(3, 10)
    val words =
      (0 until count).map {
        val raw = WORD_LIST[secureRandom.nextInt(WORD_LIST.size)]
        if (config.capitalizeWords) raw.replaceFirstChar { c -> c.uppercaseChar() } else raw
      }.toMutableList()
    if (config.includeNumberInPassphrase) {
      val num = 10 + secureRandom.nextInt(90)
      val target = secureRandom.nextInt(words.size)
      words[target] = "${words[target]}$num"
    }
    val value = words.joinToString(config.wordSeparator)
    val bitsPerWord = ln(WORD_LIST.size.toDouble()) / ln(2.0)
    val bits = count * bitsPerWord + if (config.includeNumberInPassphrase) 6.5 else 0.0
    val level =
      when {
        bits < 40.0 -> PasswordStrengthLevel.WEAK
        bits < 55.0 -> PasswordStrengthLevel.FAIR
        bits < 75.0 -> PasswordStrengthLevel.STRONG
        else -> PasswordStrengthLevel.VERY_STRONG
      }
    return GeneratedPasswordResult(value = value, entropyBits = bits, strength = level)
  }
}
