package com.example

import android.content.Context
import android.content.res.AssetManager
import com.pdftools.core.data.local.IndexedPdfFileEntity
import com.pdftools.core.data.local.IndexedPdfPageEntity
import com.pdftools.core.data.local.PdfSearchIndexDao
import com.pdftools.core.data.local.RecentFileDao
import com.pdftools.core.data.local.RecentFileEntity
import com.pdftools.core.data.local.TrustedCertDao
import com.pdftools.core.data.local.TrustedCertEntity
import com.pdftools.core.data.local.UserBookmarkDao
import com.pdftools.core.data.local.UserBookmarkEntity
import com.pdftools.core.data.local.ViewerReadingStateDao
import com.pdftools.core.data.local.ViewerReadingStateEntity
import com.pdftools.core.data.local.ViewerSearchHistoryDao
import com.pdftools.core.data.local.ViewerSearchHistoryEntity
import com.pdftools.core.data.model.ConverterEngine
import com.pdftools.core.data.model.ToolCategory
import com.pdftools.core.data.registry.ToolIds
import com.pdftools.core.data.registry.ToolRegistry
import com.pdftools.core.data.repository.ViewerDataRepository
import com.pdftools.core.pdf.usecase.IndexablePdfSource
import com.pdftools.core.pdf.usecase.MultiPdfSearchOptions
import com.pdftools.core.pdf.usecase.PdfViewerPreferencesConfig
import com.pdftools.core.pdf.usecase.SearchInPdfsUseCase
import com.pdftools.core.pdf.usecase.SearchQueryMode
import com.pdftools.core.pdf.usecase.ViewerPageLayoutPref
import com.pdftools.core.pdf.usecase.ViewerPageModePref
import com.pdftools.core.pdf.usecase.ViewerPreferencesUseCase
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import com.tom_roush.pdfbox.android.PDFBoxResourceLoader
import com.tom_roush.pdfbox.pdmodel.PDDocument
import com.tom_roush.pdfbox.pdmodel.PDPage
import com.tom_roush.pdfbox.pdmodel.PDPageContentStream
import com.tom_roush.pdfbox.pdmodel.common.PDRectangle
import com.tom_roush.pdfbox.pdmodel.font.PDType1Font
import io.mockk.every
import io.mockk.mockk
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.test.runTest
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNotNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.BeforeAll
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.ByteArrayInputStream
import java.io.File
import java.io.FileNotFoundException
import java.util.zip.ZipFile

/**
 * Phase 7 end-to-end CUJ tests (deterministic JUnit 5 JVM suite):
 * 1. ToolRegistry verification: all 6 VIEW_CHECK tools + PDF_READER are implemented & ON_DEVICE
 * 2. Viewer persistence: reading state (last page, zoom, night mode), user bookmarks, trusted certs
 * 3. Multi-PDF indexed search CUJ across 3 real PDFs + snippet highlighting + CSV/TXT export + Clear Index
 * 4. ViewerPreferences write + reopen verification CUJ
 */
class Phase7EndToEndFlowTest {

  @TempDir
  lateinit var workDir: File

  private lateinit var viewerRepo: ViewerDataRepository

  companion object {
    @JvmStatic
    @BeforeAll
    fun initPdfBoxAssets() {
      val roots = listOfNotNull(
        System.getenv("GRADLE_USER_HOME")?.let { File(it, "caches/modules-2/files-2.1/com.tom-roush/pdfbox-android") },
        File("/opt/gradle/.gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
        File(System.getProperty("user.home"), ".gradle/caches/modules-2/files-2.1/com.tom-roush/pdfbox-android"),
      )
      val aarFile = roots.firstOrNull { it.isDirectory }
        ?.walkTopDown()
        ?.firstOrNull { it.isFile && it.extension == "aar" }
      val unpackedDir = File("build/intermediates/assets/debug/mergeDebugAssets")
      val assetManager = mockk<AssetManager>()
      every { assetManager.open(any()) } answers {
        val path = firstArg<String>()
        val unpacked = File(unpackedDir, path)
        when {
          unpacked.isFile -> unpacked.inputStream()
          aarFile != null -> {
            val zip = ZipFile(aarFile)
            val entry = zip.getEntry("assets/$path")
              ?: run {
                zip.close()
                throw FileNotFoundException("Asset not found in AAR: $path")
              }
            val bytes = zip.getInputStream(entry).use { it.readBytes() }
            zip.close()
            ByteArrayInputStream(bytes)
          }
          else -> throw FileNotFoundException("Missing PDFBox asset: $path")
        }
      }
      val context = mockk<Context>(relaxed = true)
      every { context.assets } returns assetManager
      every { context.applicationContext } returns context
      PDFBoxResourceLoader.init(context)
    }
  }

  @BeforeEach
  fun setUp() {
    viewerRepo =
      ViewerDataRepository(
        readingStateDao = InMemoryViewerReadingStateDao(),
        bookmarkDao = InMemoryUserBookmarkDao(),
        searchHistoryDao = InMemoryViewerSearchHistoryDao(),
        searchIndexDao = InMemoryPdfSearchIndexDao(),
        trustedCertDao = InMemoryTrustedCertDao(),
        recentFileDao = InMemoryRecentFileDao(),
      )
  }

  private fun writePdf(name: String, pages: List<String>): File {
    val file = File(workDir, name)
    PDDocument().use { doc ->
      pages.forEach { text ->
        val p = PDPage(PDRectangle.A4)
        doc.addPage(p)
        PDPageContentStream(doc, p).use { cs ->
          cs.beginText()
          cs.setFont(PDType1Font.HELVETICA, 12f)
          cs.newLineAtOffset(72f, 720f)
          cs.showText(text)
          cs.endText()
        }
      }
      doc.save(file)
    }
    return file
  }

  @Test
  fun `all 6 view-check tools and pdf reader are implemented and on-device`() {
    val registry = ToolRegistry()
    val viewCheckTools = registry.getToolsForCategory(ToolCategory.VIEW_CHECK)
    assertEquals(6, viewCheckTools.size)

    val requiredIds = listOf(
      ToolIds.VIEW_PDF,
      ToolIds.COMPARE_PDFS,
      ToolIds.SEARCH_IN_PDFS,
      ToolIds.CHECK_PDFA,
      ToolIds.VERIFY_SIGNATURES,
      ToolIds.SET_VIEWER_PREFS,
      ToolIds.PDF_READER,
    )
    requiredIds.forEach { id ->
      val tool = registry.getToolById(id)
      assertNotNull(tool, "Missing tool $id")
      assertTrue(tool!!.implemented, "Tool $id must be implemented")
      assertEquals(ConverterEngine.ON_DEVICE, tool.engine, "Tool $id must default to ON_DEVICE")
    }
    assertNotNull(registry.getToolById(ToolIds.CHECK_PDFA)?.fidelityNote)
    assertNotNull(registry.getToolById(ToolIds.VERIFY_SIGNATURES)?.fidelityNote)
  }

  @Test
  fun `viewer reading state bookmarks and trusted certs persist cleanly`() = runTest {
    val key = "content://docs/annual_report.pdf"
    viewerRepo.saveReadingState(
      ViewerReadingStateEntity(
        fileKey = key,
        displayName = "annual_report.pdf",
        uriString = key,
        localPath = File(workDir, "annual_report.pdf").absolutePath,
        pageCount = 42,
        lastPage = 17,
        lastZoom = 1.85f,
        layoutMode = "PAGED_HORIZONTAL",
        nightMode = "SEPIA",
        trimMargins = true,
      )
    )

    val restored = viewerRepo.getReadingState(key)
    assertNotNull(restored)
    assertEquals(17, restored!!.lastPage)
    assertEquals(1.85f, restored.lastZoom, 0.01f)
    assertEquals("SEPIA", restored.nightMode)
    assertTrue(restored.trimMargins)

    viewerRepo.addOrUpdateBookmark(
      UserBookmarkEntity(fileKey = key, pageIndex = 17, title = "Key Metric", note = "Review Q4 margin")
    )
    val bookmarks = viewerRepo.observeBookmarks(key).first()
    assertEquals(1, bookmarks.size)
    assertEquals("Key Metric", bookmarks.first().title)

    viewerRepo.addTrustedCertificate(
      TrustedCertEntity(
        sha256Fingerprint = "AABBCCDD",
        subjectName = "CN=Corp Root CA",
        issuerName = "CN=Corp Root CA",
        pemBase64 = "MIIB...",
      )
    )
    assertEquals(1, viewerRepo.getAllTrustedCertificates().size)
  }

  @Test
  fun `multi-pdf indexed search across 3 PDFs returns grouped snippets and exports CSV and TXT`() = runTest {
    val pdf1 = writePdf("q1_report.pdf", listOf("Q1 financial overview", "Quarterly telemetry reached record velocity"))
    val pdf2 = writePdf("q2_report.pdf", listOf("Q2 operations handbook", "All servers nominal"))
    val pdf3 = writePdf("q3_report.pdf", listOf("Q3 telemetry metrics and audit findings"))

    val searchUseCase =
      SearchInPdfsUseCase(
        viewerDataRepository = viewerRepo,
        pageRenderer = mockk<PdfPageRenderer>(relaxed = true),
      )

    val sources = listOf(pdf1, pdf2, pdf3).map { f ->
      IndexablePdfSource(
        fileKey = f.absolutePath,
        displayName = f.name,
        uriString = f.absolutePath,
        localFile = f,
      )
    }

    val summary =
      searchUseCase.indexAndSearch(
        sources = sources,
        options = MultiPdfSearchOptions(query = "telemetry", mode = SearchQueryMode.ALL_WORDS),
      )

    assertEquals(3, summary.indexedFileCount)
    assertEquals(2, summary.totalFilesMatched)
    assertEquals(2, summary.totalMatches)
    assertTrue(summary.groups.any { it.displayName == "q1_report.pdf" && it.pageMatches.first().pageIndex == 1 })
    assertTrue(summary.groups.any { it.displayName == "q3_report.pdf" && it.pageMatches.first().pageIndex == 0 })

    val csvFile = searchUseCase.exportResultsAsCsv(summary, File(workDir, "results.csv"))
    val txtFile = searchUseCase.exportResultsAsText(summary, File(workDir, "results.txt"))
    assertTrue(csvFile.exists() && csvFile.readText().contains("q1_report.pdf"))
    assertTrue(txtFile.exists() && txtFile.readText().contains("q3_report.pdf"))

    searchUseCase.clearIndex()
    val afterClear = searchUseCase.searchExistingIndex(MultiPdfSearchOptions("telemetry"))
    assertEquals(0, afterClear.indexedFileCount)
  }

  @Test
  fun `viewer preferences tool writes flags and reopens cleanly`() = runTest {
    val input = writePdf("prefs_source.pdf", listOf("Page 1", "Page 2", "Page 3"))
    val output = File(workDir, "prefs_out.pdf")
    val useCase = ViewerPreferencesUseCase()

    val desired = PdfViewerPreferencesConfig(
      pageLayout = ViewerPageLayoutPref.TWO_UP_PAGED,
      pageMode = ViewerPageModePref.OUTLINES,
      hideToolbar = true,
      fitWindow = true,
      displayDocTitle = true,
      openToPage1Based = 2,
    )
    val res = useCase.writeAndVerify(input, output, desired)
    assertTrue(res.roundTripMatched)
    assertEquals(ViewerPageLayoutPref.TWO_UP_PAGED, res.verified.pageLayout)
    assertEquals(ViewerPageModePref.OUTLINES, res.verified.pageMode)
    assertEquals(2, res.verified.openToPage1Based)
  }
}

// ── Deterministic in-memory DAO implementations for offline JVM CUJ verification ──────────

private class InMemoryViewerReadingStateDao : ViewerReadingStateDao {
  private val state = MutableStateFlow<Map<String, ViewerReadingStateEntity>>(emptyMap())
  override fun observeRecentReadingStates(): Flow<List<ViewerReadingStateEntity>> =
    state.map { it.values.sortedByDescending { e -> e.updatedAtMillis } }
  override suspend fun getByFileKey(fileKey: String): ViewerReadingStateEntity? = state.value[fileKey]
  override suspend fun upsert(state: ViewerReadingStateEntity) {
    this.state.value = this.state.value + (state.fileKey to state)
  }
  override suspend fun deleteByFileKey(fileKey: String) {
    state.value = state.value - fileKey
  }
  override suspend fun clearAll() {
    state.value = emptyMap()
  }
}

private class InMemoryUserBookmarkDao : UserBookmarkDao {
  private val items = MutableStateFlow<List<UserBookmarkEntity>>(emptyList())
  private var nextId = 1L
  override fun observeForFile(fileKey: String): Flow<List<UserBookmarkEntity>> =
    items.map { list -> list.filter { it.fileKey == fileKey }.sortedBy { it.pageIndex } }
  override suspend fun getForFile(fileKey: String): List<UserBookmarkEntity> =
    items.value.filter { it.fileKey == fileKey }.sortedBy { it.pageIndex }
  override suspend fun upsert(bookmark: UserBookmarkEntity): Long {
    val id = if (bookmark.id == 0L) nextId++ else bookmark.id
    val saved = bookmark.copy(id = id)
    items.value = items.value.filterNot { it.id == id } + saved
    return id
  }
  override suspend fun deleteById(id: Long) {
    items.value = items.value.filterNot { it.id == id }
  }
  override suspend fun deleteForFile(fileKey: String) {
    items.value = items.value.filterNot { it.fileKey == fileKey }
  }
}

private class InMemoryViewerSearchHistoryDao : ViewerSearchHistoryDao {
  private val items = MutableStateFlow<Map<String, ViewerSearchHistoryEntity>>(emptyMap())
  override fun observeRecentQueries(): Flow<List<ViewerSearchHistoryEntity>> =
    items.map { it.values.sortedByDescending { e -> e.lastUsedAtMillis } }
  override suspend fun upsert(entry: ViewerSearchHistoryEntity) {
    items.value = items.value + (entry.query to entry)
  }
  override suspend fun clearAll() {
    items.value = emptyMap()
  }
}

private class InMemoryPdfSearchIndexDao : PdfSearchIndexDao {
  private val files = MutableStateFlow<Map<String, IndexedPdfFileEntity>>(emptyMap())
  private val pages = MutableStateFlow<List<IndexedPdfPageEntity>>(emptyList())
  private var nextRowId = 1L
  override fun observeIndexedFiles(): Flow<List<IndexedPdfFileEntity>> =
    files.map { it.values.sortedByDescending { e -> e.indexedAtMillis } }
  override suspend fun getAllIndexedFiles(): List<IndexedPdfFileEntity> = files.value.values.toList()
  override suspend fun getIndexedFile(fileKey: String): IndexedPdfFileEntity? = files.value[fileKey]
  override suspend fun upsertFile(file: IndexedPdfFileEntity) {
    files.value = files.value + (file.fileKey to file)
  }
  override suspend fun insertPages(pages: List<IndexedPdfPageEntity>) {
    val withIds = pages.map { if (it.rowId == 0L) it.copy(rowId = nextRowId++) else it }
    this.pages.value = this.pages.value + withIds
  }
  override suspend fun deletePagesForFile(fileKey: String) {
    pages.value = pages.value.filterNot { it.fileKey == fileKey }
  }
  override suspend fun deleteFile(fileKey: String) {
    files.value = files.value - fileKey
  }
  override suspend fun clearAllPages() {
    pages.value = emptyList()
  }
  override suspend fun clearAllFiles() {
    files.value = emptyMap()
  }
  override suspend fun searchFts(ftsQuery: String): List<IndexedPdfPageEntity> {
    val tokens = ftsQuery.replace("\"", "").replace("*", "").split(Regex("\\s+")).filter { it.isNotBlank() && it != "OR" }
    val isOr = ftsQuery.contains(" OR ")
    return pages.value.filter { page ->
      val hay = page.pageText.lowercase()
      if (isOr) tokens.any { hay.contains(it.lowercase()) }
      else tokens.all { hay.contains(it.lowercase()) }
    }.sortedWith(compareBy({ it.displayName }, { it.pageIndex }))
  }
  override suspend fun getAllPages(): List<IndexedPdfPageEntity> =
    pages.value.sortedWith(compareBy({ it.displayName }, { it.pageIndex }))
  override suspend fun getTotalIndexedPageCount(): Int = pages.value.size
}

private class InMemoryTrustedCertDao : TrustedCertDao {
  private val items = MutableStateFlow<Map<String, TrustedCertEntity>>(emptyMap())
  override fun observeAll(): Flow<List<TrustedCertEntity>> =
    items.map { it.values.sortedByDescending { e -> e.addedAtMillis } }
  override suspend fun getAll(): List<TrustedCertEntity> = items.value.values.toList()
  override suspend fun upsert(cert: TrustedCertEntity) {
    items.value = items.value + (cert.sha256Fingerprint to cert)
  }
  override suspend fun deleteByFingerprint(fingerprint: String) {
    items.value = items.value - fingerprint
  }
}

private class InMemoryRecentFileDao : RecentFileDao {
  private val items = MutableStateFlow<Map<String, RecentFileEntity>>(emptyMap())
  override fun observeRecentFiles(): Flow<List<RecentFileEntity>> =
    items.map { it.values.sortedByDescending { e -> e.lastOpenedAtMillis } }
  override suspend fun upsert(file: RecentFileEntity) {
    items.value = items.value + (file.uriString to file)
  }
  override suspend fun updateLastReadPage(uri: String, page: Int, timestamp: Long) {
    val cur = items.value[uri] ?: return
    items.value = items.value + (uri to cur.copy(lastReadPage = page, lastOpenedAtMillis = timestamp))
  }
  override suspend fun deleteByUri(uri: String) {
    items.value = items.value - uri
  }
  override suspend fun clearAll() {
    items.value = emptyMap()
  }
}
