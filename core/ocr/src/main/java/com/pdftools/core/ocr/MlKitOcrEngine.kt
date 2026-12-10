package com.pdftools.core.ocr

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.google.mlkit.vision.common.InputImage
import com.google.mlkit.vision.text.TextRecognition
import com.google.mlkit.vision.text.latin.TextRecognizerOptions
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException

/**
 * On-device ML Kit Text Recognition implementation of [OcrEngine].
 * Returns structured blocks, lines, and words with normalized bounding boxes and confidences.
 */
class MlKitOcrEngine : OcrEngine {

  override suspend fun recognizePage(
    pageIndex: Int,
    imageBytes: ByteArray,
    languageTag: String,
  ): OcrPageResult =
    withContext(Dispatchers.Default) {
      val bitmap =
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
          ?: return@withContext OcrPageResult(pageIndex, "", emptyList())
      try {
        recognizeBitmap(pageIndex, bitmap)
      } finally {
        bitmap.recycle()
      }
    }

  override suspend fun recognize(
    bitmap: Bitmap,
    languages: List<String>,
    pageIndex: Int,
  ): OcrPageResult = recognizeBitmap(pageIndex, bitmap)

  suspend fun recognizeBitmap(pageIndex: Int, bitmap: Bitmap): OcrPageResult =
    suspendCancellableCoroutine { cont ->
      val recognizer = TextRecognition.getClient(TextRecognizerOptions.DEFAULT_OPTIONS)
      val image = InputImage.fromBitmap(bitmap, 0)
      val w = bitmap.width.coerceAtLeast(1).toFloat()
      val h = bitmap.height.coerceAtLeast(1).toFloat()

      recognizer
        .process(image)
        .addOnSuccessListener { visionText ->
          val allWords = mutableListOf<OcrWordBox>()
          val allLines = mutableListOf<OcrLineBox>()
          val allBlocks = mutableListOf<OcrBlockBox>()

          for (block in visionText.textBlocks) {
            val blockLines = mutableListOf<OcrLineBox>()
            for (line in block.lines) {
              val lineWords = mutableListOf<OcrWordBox>()
              for (element in line.elements) {
                val rect = element.boundingBox ?: continue
                val wordConf = runCatching { element.confidence }.getOrDefault(0.9f).coerceIn(0f, 1f)
                val word =
                  OcrWordBox(
                    text = element.text,
                    left = (rect.left / w).coerceIn(0f, 1f),
                    top = (rect.top / h).coerceIn(0f, 1f),
                    right = (rect.right / w).coerceIn(0f, 1f),
                    bottom = (rect.bottom / h).coerceIn(0f, 1f),
                    confidence = wordConf,
                  )
                lineWords.add(word)
                allWords.add(word)
              }
              val lr = line.boundingBox
              val lineConf =
                runCatching { line.confidence }.getOrNull()?.coerceIn(0f, 1f)
                  ?: if (lineWords.isEmpty()) 0.9f else lineWords.map { it.confidence }.average().toFloat()
              val lineBox =
                OcrLineBox(
                  text = line.text,
                  left = ((lr?.left ?: 0) / w).coerceIn(0f, 1f),
                  top = ((lr?.top ?: 0) / h).coerceIn(0f, 1f),
                  right = ((lr?.right ?: w.toInt()) / w).coerceIn(0f, 1f),
                  bottom = ((lr?.bottom ?: h.toInt()) / h).coerceIn(0f, 1f),
                  words = lineWords,
                  confidence = lineConf,
                )
              blockLines.add(lineBox)
              allLines.add(lineBox)
            }
            val br = block.boundingBox
            val blockConf = if (blockLines.isEmpty()) 0.9f else blockLines.map { it.confidence }.average().toFloat()
            allBlocks.add(
              OcrBlockBox(
                text = block.text,
                left = ((br?.left ?: 0) / w).coerceIn(0f, 1f),
                top = ((br?.top ?: 0) / h).coerceIn(0f, 1f),
                right = ((br?.right ?: w.toInt()) / w).coerceIn(0f, 1f),
                bottom = ((br?.bottom ?: h.toInt()) / h).coerceIn(0f, 1f),
                lines = blockLines,
                confidence = blockConf,
              )
            )
          }

          recognizer.close()
          if (cont.isActive) {
            cont.resume(
              OcrPageResult(
                pageIndex = pageIndex,
                fullText = visionText.text,
                words = allWords,
                lines = allLines,
                blocks = allBlocks,
              )
            )
          }
        }
        .addOnFailureListener { ex ->
          recognizer.close()
          if (cont.isActive) cont.resumeWithException(ex)
        }
      cont.invokeOnCancellation { recognizer.close() }
    }
}
