package com.pdftools.core.data.repository

import com.pdftools.core.data.local.HistoryDao
import com.pdftools.core.data.local.HistoryEntity
import com.pdftools.core.data.local.RecentFileDao
import com.pdftools.core.data.local.RecentFileEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class HistoryRepository @Inject constructor(
  private val historyDao: HistoryDao,
  private val recentFileDao: RecentFileDao,
) {
  val historyFlow: Flow<List<HistoryEntity>> = historyDao.observeAllHistory()
  val recentFilesFlow: Flow<List<RecentFileEntity>> = recentFileDao.observeRecentFiles()

  suspend fun recordOutput(entry: HistoryEntity): Long = historyDao.insert(entry)

  suspend fun renameOutput(id: Long, newName: String, newPath: String) =
    historyDao.updateNameAndPath(id, newName, newPath)

  suspend fun deleteHistoryItem(id: Long) = historyDao.deleteById(id)

  suspend fun getHistoryOlderThan(cutoffMillis: Long): List<HistoryEntity> =
    historyDao.getOlderThan(cutoffMillis)

  suspend fun deleteHistoryOlderThan(cutoffMillis: Long) =
    historyDao.deleteOlderThan(cutoffMillis)

  suspend fun clearHistory() = historyDao.clearAll()

  suspend fun recordRecentFile(file: RecentFileEntity) = recentFileDao.upsert(file)

  suspend fun updateLastReadPage(uri: String, page: Int) =
    recentFileDao.updateLastReadPage(uri, page)

  suspend fun deleteRecentFile(uri: String) = recentFileDao.deleteByUri(uri)

  suspend fun clearRecentFiles() = recentFileDao.clearAll()
}
