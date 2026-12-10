package com.pdftools.core.data.repository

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
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Repository for Phase 7 Viewer state, user bookmarks, search history, FTS4 full-text index,
 * and user-imported X.509 trusted certificates.
 */
@Singleton
class ViewerDataRepository @Inject constructor(
  private val readingStateDao: ViewerReadingStateDao,
  private val bookmarkDao: UserBookmarkDao,
  private val searchHistoryDao: ViewerSearchHistoryDao,
  private val searchIndexDao: PdfSearchIndexDao,
  private val trustedCertDao: TrustedCertDao,
  private val recentFileDao: RecentFileDao,
) {
  val recentReadingStates: Flow<List<ViewerReadingStateEntity>> = readingStateDao.observeRecentReadingStates()
  val searchHistory: Flow<List<ViewerSearchHistoryEntity>> = searchHistoryDao.observeRecentQueries()
  val indexedFiles: Flow<List<IndexedPdfFileEntity>> = searchIndexDao.observeIndexedFiles()
  val trustedCertificates: Flow<List<TrustedCertEntity>> = trustedCertDao.observeAll()

  suspend fun getReadingState(fileKey: String): ViewerReadingStateEntity? =
    readingStateDao.getByFileKey(fileKey)

  suspend fun saveReadingState(state: ViewerReadingStateEntity) {
    readingStateDao.upsert(state)
    recentFileDao.upsert(
      RecentFileEntity(
        uriString = state.uriString.ifBlank { state.localPath },
        displayName = state.displayName,
        mimeType = "application/pdf",
        fileSizeBytes = java.io.File(state.localPath).takeIf { it.exists() }?.length() ?: 0L,
        lastOpenedAtMillis = state.updatedAtMillis,
        lastReadPage = state.lastPage,
      )
    )
  }

  suspend fun deleteReadingState(fileKey: String) {
    readingStateDao.deleteByFileKey(fileKey)
    bookmarkDao.deleteForFile(fileKey)
  }

  fun observeBookmarks(fileKey: String): Flow<List<UserBookmarkEntity>> =
    bookmarkDao.observeForFile(fileKey)

  suspend fun addOrUpdateBookmark(bookmark: UserBookmarkEntity): Long =
    bookmarkDao.upsert(bookmark)

  suspend fun deleteBookmark(id: Long) = bookmarkDao.deleteById(id)

  suspend fun recordSearchQuery(query: String) {
    val trimmed = query.trim()
    if (trimmed.isNotEmpty()) {
      searchHistoryDao.upsert(ViewerSearchHistoryEntity(query = trimmed))
    }
  }

  suspend fun clearSearchHistory() = searchHistoryDao.clearAll()

  // ── Full-Text Search (FTS4) Index ─────────────────────────────────────────────────────

  suspend fun getIndexedFile(fileKey: String): IndexedPdfFileEntity? =
    searchIndexDao.getIndexedFile(fileKey)

  suspend fun getAllIndexedFiles(): List<IndexedPdfFileEntity> =
    searchIndexDao.getAllIndexedFiles()

  suspend fun replaceFileIndex(file: IndexedPdfFileEntity, pages: List<IndexedPdfPageEntity>) {
    searchIndexDao.deletePagesForFile(file.fileKey)
    searchIndexDao.upsertFile(file)
    if (pages.isNotEmpty()) {
      searchIndexDao.insertPages(pages)
    }
  }

  suspend fun searchFtsPages(ftsQuery: String): List<IndexedPdfPageEntity> =
    runCatching { searchIndexDao.searchFts(ftsQuery) }.getOrElse { searchIndexDao.getAllPages() }

  suspend fun getAllIndexedPages(): List<IndexedPdfPageEntity> =
    searchIndexDao.getAllPages()

  suspend fun getTotalIndexedPageCount(): Int =
    searchIndexDao.getTotalIndexedPageCount()

  suspend fun clearSearchIndex() {
    searchIndexDao.clearAllPages()
    searchIndexDao.clearAllFiles()
  }

  // ── User Trust Store for Signature Verification ───────────────────────────────────────

  suspend fun getAllTrustedCertificates(): List<TrustedCertEntity> = trustedCertDao.getAll()

  suspend fun addTrustedCertificate(cert: TrustedCertEntity) = trustedCertDao.upsert(cert)

  suspend fun removeTrustedCertificate(fingerprint: String) = trustedCertDao.deleteByFingerprint(fingerprint)
}
