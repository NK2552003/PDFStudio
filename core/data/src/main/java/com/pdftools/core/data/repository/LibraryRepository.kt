package com.pdftools.core.data.repository

import com.pdftools.core.data.local.LibraryFileDao
import com.pdftools.core.data.local.LibraryFileEntity
import com.pdftools.core.data.local.PinnedFileDao
import com.pdftools.core.data.local.PinnedFileEntity
import kotlinx.coroutines.flow.Flow
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class LibraryRepository @Inject constructor(
  private val libraryFileDao: LibraryFileDao,
  private val pinnedFileDao: PinnedFileDao,
) {
  val libraryFilesFlow: Flow<List<LibraryFileEntity>> = libraryFileDao.observeAll()
  val pinnedFilesFlow: Flow<List<PinnedFileEntity>> = pinnedFileDao.observeAll()

  suspend fun addLibraryFile(entry: LibraryFileEntity): Long = libraryFileDao.insert(entry)

  suspend fun getLibraryFileById(id: Long): LibraryFileEntity? = libraryFileDao.getById(id)

  suspend fun renameLibraryFile(id: Long, newName: String, newPath: String) =
    libraryFileDao.updateNameAndPath(id, newName, newPath)

  suspend fun deleteLibraryFile(id: Long) = libraryFileDao.deleteById(id)

  suspend fun getLibraryFilesOlderThan(cutoffMillis: Long): List<LibraryFileEntity> =
    libraryFileDao.getOlderThan(cutoffMillis)

  suspend fun deleteLibraryFilesOlderThan(cutoffMillis: Long) =
    libraryFileDao.deleteOlderThan(cutoffMillis)

  suspend fun clearLibrary() = libraryFileDao.clearAll()

  suspend fun getAllPinned(): List<PinnedFileEntity> = pinnedFileDao.getAll()

  suspend fun isPinned(fileKey: String): Boolean = pinnedFileDao.isPinned(fileKey)

  suspend fun togglePin(entry: PinnedFileEntity): Boolean {
    return if (pinnedFileDao.isPinned(entry.fileKey)) {
      pinnedFileDao.deleteByKey(entry.fileKey)
      false
    } else {
      pinnedFileDao.upsert(entry)
      true
    }
  }

  suspend fun upsertPin(entry: PinnedFileEntity) = pinnedFileDao.upsert(entry)

  suspend fun unpin(fileKey: String) = pinnedFileDao.deleteByKey(fileKey)

  suspend fun clearPins() = pinnedFileDao.clearAll()
}
