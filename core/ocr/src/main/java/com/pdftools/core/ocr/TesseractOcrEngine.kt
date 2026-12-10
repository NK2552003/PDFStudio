package com.pdftools.core.ocr

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import com.googlecode.tesseract.android.TessBaseAPI
import dagger.hilt.android.qualifiers.ApplicationContext
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import javax.inject.Inject
import javax.inject.Singleton

data class TesseractLanguagePack(
  val code: String,
  val displayName: String,
  val approxSizeMb: Float,
)

/**
 * Manages downloadable Tesseract `tessdata_fast` `.traineddata` language packs in app-private storage.
 */
@Singleton
class TesseractLanguageManager @Inject constructor(
  @ApplicationContext private val context: Context,
) {
  private val client = OkHttpClient()

  val supportedLanguages: List<TesseractLanguagePack> =
    listOf(
      TesseractLanguagePack("eng", "English", 4.1f),
      TesseractLanguagePack("deu", "German", 2.0f),
      TesseractLanguagePack("fra", "French", 1.9f),
      TesseractLanguagePack("spa", "Spanish", 2.4f),
      TesseractLanguagePack("ita", "Italian", 1.8f),
      TesseractLanguagePack("por", "Portuguese", 1.9f),
      TesseractLanguagePack("nld", "Dutch", 2.9f),
      TesseractLanguagePack("pol", "Polish", 2.5f),
      TesseractLanguagePack("rus", "Russian", 2.8f),
      TesseractLanguagePack("hin", "Hindi", 1.4f),
      TesseractLanguagePack("ara", "Arabic", 1.5f),
      TesseractLanguagePack("chi_sim", "Chinese (Simplified)", 2.4f),
      TesseractLanguagePack("jpn", "Japanese", 2.4f),
      TesseractLanguagePack("kor", "Korean", 1.7f),
    )

  /** Root directory passed to `TessBaseAPI.init(dataPath, lang)` — must contain a `tessdata/` child. */
  val tessRootDir: File
    get() = File(context.filesDir, "tesseract").apply { mkdirs() }

  val tessDataDir: File
    get() = File(tessRootDir, "tessdata").apply { mkdirs() }

  fun trainedDataFile(code: String): File = File(tessDataDir, "$code.traineddata")

  fun isInstalled(code: String): Boolean {
    val file = trainedDataFile(code)
    return file.exists() && file.length() > 10_000L
  }

  fun installedLanguageCodes(): Set<String> =
    supportedLanguages.map { it.code }.filter { isInstalled(it) }.toSet()

  fun deleteLanguage(code: String): Boolean = runCatching { trainedDataFile(code).delete() }.getOrDefault(false)

  /**
   * Downloads `<code/>.traineddata` from the official `tesseract-ocr/tessdata_fast` repository.
   */
  suspend fun downloadLanguage(
    code: String,
    onProgress: suspend (Float) -> Unit = {},
  ): Result<File> =
    withContext(Dispatchers.IO) {
      runCatching {
        val target = trainedDataFile(code)
        if (isInstalled(code)) {
          onProgress(1f)
          return@runCatching target
        }
        val tmp = File(tessDataDir, "$code.traineddata.part")
        val url = "https://github.com/tesseract-ocr/tessdata_fast/raw/main/$code.traineddata"
        val request = Request.Builder().url(url).build()
        client.newCall(request).execute().use { response ->
          if (!response.isSuccessful) {
            throw IllegalStateException("Download failed with HTTP ${response.code}")
          }
          val body = response.body ?: throw IllegalStateException("Empty response body")
          val total = body.contentLength().coerceAtLeast(1L)
          var copied = 0L
          body.byteStream().use { input ->
            FileOutputStream(tmp).use { output ->
              val buffer = ByteArray(16 * 1024)
              while (true) {
                val read = input.read(buffer)
                if (read <= 0) break
                output.write(buffer, 0, read)
                copied += read
                if (total > 0L) {
                  onProgress((copied.toFloat() / total.toFloat()).coerceIn(0f, 0.99f))
                }
              }
            }
          }
        }
        if (target.exists()) target.delete()
        if (!tmp.renameTo(target)) {
          tmp.copyTo(target, overwrite = true)
          tmp.delete()
        }
        onProgress(1f)
        target
      }
    }
}

/**
 * Offline multi-language OCR engine powered by Tesseract4Android (`TessBaseAPI`).
 */
class TesseractOcrEngine @Inject constructor(
  private val languageManager: TesseractLanguageManager,
) : OcrEngine {

  override suspend fun recognizePage(
    pageIndex: Int,
    imageBytes: ByteArray,
    languageTag: String,
  ): OcrPageResult =
    withContext(Dispatchers.Default) {
      val lang = languageTag.ifBlank { "eng" }
      if (!languageManager.isInstalled(lang)) {
        throw IllegalStateException(
          "Tesseract language pack '$lang' is not installed. Download it from the OCR options screen first."
        )
      }
      val bitmap =
        BitmapFactory.decodeByteArray(imageBytes, 0, imageBytes.size)
          ?: return@withContext OcrPageResult(pageIndex, "", emptyList())
      try {
        recognizeBitmap(pageIndex, bitmap, lang)
      } finally {
        bitmap.recycle()
      }
    }

  override suspend fun recognize(
    bitmap: Bitmap,
    languages: List<String>,
    pageIndex: Int,
  ): OcrPageResult =
    withContext(Dispatchers.Default) {
      val lang = languages.firstOrNull { it.isNotBlank() } ?: "eng"
      if (!languageManager.isInstalled(lang)) {
        throw IllegalStateException(
          "Tesseract language pack '$lang' is not installed. Download it from the OCR options screen first."
        )
      }
      recognizeBitmap(pageIndex, bitmap, lang)
    }

  fun recognizeBitmap(pageIndex: Int, bitmap: Bitmap, languageCode: String): OcrPageResult {
    val tess = TessBaseAPI()
    try {
      val initialized = tess.init(languageManager.tessRootDir.absolutePath, languageCode)
      if (!initialized) {
        throw IllegalStateException("Failed to initialize Tesseract for language '$languageCode'.")
      }
      tess.setImage(bitmap)
      val fullText = tess.utF8Text.orEmpty().trim()
      val words = mutableListOf<OcrWordBox>()
      val lines = mutableListOf<OcrLineBox>()
      val blocks = mutableListOf<OcrBlockBox>()
      val width = bitmap.width.coerceAtLeast(1).toFloat()
      val height = bitmap.height.coerceAtLeast(1).toFloat()

      val iterator = tess.resultIterator
      if (iterator != null) {
        iterator.begin()
        val wordLevel = TessBaseAPI.PageIteratorLevel.RIL_WORD
        do {
          val wordText = iterator.getUTF8Text(wordLevel)?.trim().orEmpty()
          val rect = iterator.getBoundingRect(wordLevel)
          val conf = (runCatching { iterator.confidence(wordLevel) }.getOrDefault(85f) / 100f).coerceIn(0f, 1f)
          if (wordText.isNotEmpty() && rect != null) {
            words.add(
              OcrWordBox(
                text = wordText,
                left = (rect.left / width).coerceIn(0f, 1f),
                top = (rect.top / height).coerceIn(0f, 1f),
                right = (rect.right / width).coerceIn(0f, 1f),
                bottom = (rect.bottom / height).coerceIn(0f, 1f),
                confidence = conf,
              )
            )
          }
        } while (iterator.next(wordLevel))

        iterator.begin()
        val lineLevel = TessBaseAPI.PageIteratorLevel.RIL_TEXTLINE
        do {
          val lineText = iterator.getUTF8Text(lineLevel)?.trim().orEmpty()
          val rect = iterator.getBoundingRect(lineLevel)
          val conf = (runCatching { iterator.confidence(lineLevel) }.getOrDefault(85f) / 100f).coerceIn(0f, 1f)
          if (lineText.isNotEmpty() && rect != null) {
            val l = (rect.left / width).coerceIn(0f, 1f)
            val t = (rect.top / height).coerceIn(0f, 1f)
            val r = (rect.right / width).coerceIn(0f, 1f)
            val b = (rect.bottom / height).coerceIn(0f, 1f)
            val lineWords =
              words.filter { w ->
                val cy = (w.top + w.bottom) * 0.5f
                cy in (t - 0.01f)..(b + 0.01f)
              }
            lines.add(OcrLineBox(lineText, l, t, r, b, lineWords, conf))
          }
        } while (iterator.next(lineLevel))

        iterator.begin()
        val blockLevel = TessBaseAPI.PageIteratorLevel.RIL_BLOCK
        do {
          val blockText = iterator.getUTF8Text(blockLevel)?.trim().orEmpty()
          val rect = iterator.getBoundingRect(blockLevel)
          val conf = (runCatching { iterator.confidence(blockLevel) }.getOrDefault(85f) / 100f).coerceIn(0f, 1f)
          if (blockText.isNotEmpty() && rect != null) {
            val l = (rect.left / width).coerceIn(0f, 1f)
            val t = (rect.top / height).coerceIn(0f, 1f)
            val r = (rect.right / width).coerceIn(0f, 1f)
            val b = (rect.bottom / height).coerceIn(0f, 1f)
            val blockLines =
              lines.filter { ln ->
                val cy = (ln.top + ln.bottom) * 0.5f
                cy in (t - 0.01f)..(b + 0.01f)
              }
            blocks.add(OcrBlockBox(blockText, l, t, r, b, blockLines, conf))
          }
        } while (iterator.next(blockLevel))
        iterator.delete()
      }

      return OcrPageResult(
        pageIndex = pageIndex,
        fullText = fullText,
        words = words,
        lines = lines,
        blocks = blocks,
      )
    } finally {
      runCatching { tess.recycle() }
    }
  }
}
