package com.pdftools.core.data.local

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Fts4
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "processing_history")
data class HistoryEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val toolId: String,
  val outputFileName: String,
  val outputFilePath: String,
  val outputMimeType: String,
  val fileSizeBytes: Long,
  val pageCount: Int = 0,
  val createdAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "recent_files")
data class RecentFileEntity(
  @PrimaryKey val uriString: String,
  val displayName: String,
  val mimeType: String,
  val fileSizeBytes: Long,
  val lastOpenedAtMillis: Long = System.currentTimeMillis(),
  val lastReadPage: Int = 0,
)

@Entity(tableName = "write_pdf_drafts")
data class WriteDraftEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val title: String,
  val blocksJson: String,
  val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "job_application_profiles")
data class JobProfileEntity(
  @PrimaryKey val id: Int = 1,
  val fullName: String = "",
  val headline: String = "",
  val email: String = "",
  val phone: String = "",
  val location: String = "",
  val website: String = "",
  val photoUri: String? = null,
  val summary: String = "",
  val experienceJson: String = "[]",
  val educationJson: String = "[]",
  val skillsCsv: String = "",
  val languagesCsv: String = "",
  val coverLetterRecipient: String = "",
  val coverLetterBody: String = "",
  val templateId: String = "modern",
  val updatedAtMillis: Long = System.currentTimeMillis(),
)

// ── Phase 7: Viewer Reading State, Bookmarks, Search History, FTS4 Index & Trust Store ──

@Entity(tableName = "viewer_reading_state")
data class ViewerReadingStateEntity(
  @PrimaryKey val fileKey: String,
  val displayName: String,
  val uriString: String,
  val localPath: String,
  val pageCount: Int = 0,
  val lastPage: Int = 0,
  val lastZoom: Float = 1f,
  val layoutMode: String = "CONTINUOUS",
  val nightMode: String = "NORMAL",
  val trimMargins: Boolean = false,
  val updatedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(
  tableName = "viewer_user_bookmarks",
  indices = [Index(value = ["fileKey"])],
)
data class UserBookmarkEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val fileKey: String,
  val pageIndex: Int,
  val title: String,
  val note: String = "",
  val createdAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "viewer_search_history")
data class ViewerSearchHistoryEntity(
  @PrimaryKey val query: String,
  val lastUsedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "indexed_pdf_files")
data class IndexedPdfFileEntity(
  @PrimaryKey val fileKey: String,
  val displayName: String,
  val uriString: String,
  val localPath: String,
  val fileSizeBytes: Long,
  val lastModifiedMillis: Long,
  val pageCount: Int,
  val indexedWithOcr: Boolean = false,
  val indexedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(
  tableName = "indexed_pdf_pages",
  indices = [Index(value = ["fileKey", "pageIndex"], unique = true)],
)
data class IndexedPdfPageEntity(
  @PrimaryKey(autoGenerate = true)
  @ColumnInfo(name = "rowid")
  val rowId: Long = 0L,
  val fileKey: String,
  val displayName: String,
  val pageIndex: Int,
  val pageText: String,
)

@Fts4(contentEntity = IndexedPdfPageEntity::class)
@Entity(tableName = "indexed_pdf_pages_fts")
data class IndexedPdfPageFtsEntity(
  val displayName: String,
  val pageText: String,
)

@Entity(tableName = "trusted_certificates")
data class TrustedCertEntity(
  @PrimaryKey val sha256Fingerprint: String,
  val subjectName: String,
  val issuerName: String,
  val pemBase64: String,
  val addedAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "library_files")
data class LibraryFileEntity(
  @PrimaryKey(autoGenerate = true) val id: Long = 0L,
  val displayName: String,
  val filePath: String,
  val mimeType: String = "application/pdf",
  val fileSizeBytes: Long = 0L,
  val pageCount: Int = 0,
  val source: String = "PRINTER",
  val sourceApp: String = "",
  val createdAtMillis: Long = System.currentTimeMillis(),
)

@Entity(tableName = "pinned_files")
data class PinnedFileEntity(
  @PrimaryKey val fileKey: String,
  val displayName: String,
  val filePath: String,
  val uriString: String,
  val mimeType: String = "application/pdf",
  val fileSizeBytes: Long = 0L,
  val pageCount: Int = 0,
  val pinnedAtMillis: Long = System.currentTimeMillis(),
)

// ── DAOs ────────────────────────────────────────────────────────────────────────────────

@Dao
interface HistoryDao {
  @Query("SELECT * FROM processing_history ORDER BY createdAtMillis DESC")
  fun observeAllHistory(): Flow<List<HistoryEntity>>

  @Query("SELECT * FROM processing_history WHERE createdAtMillis < :cutoffMillis")
  suspend fun getOlderThan(cutoffMillis: Long): List<HistoryEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insert(entry: HistoryEntity): Long

  @Query("UPDATE processing_history SET outputFileName = :newName, outputFilePath = :newPath WHERE id = :id")
  suspend fun updateNameAndPath(id: Long, newName: String, newPath: String)

  @Query("DELETE FROM processing_history WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("DELETE FROM processing_history WHERE createdAtMillis < :cutoffMillis")
  suspend fun deleteOlderThan(cutoffMillis: Long)

  @Query("DELETE FROM processing_history")
  suspend fun clearAll()
}

@Dao
interface LibraryFileDao {
  @Query("SELECT * FROM library_files ORDER BY createdAtMillis DESC")
  fun observeAll(): Flow<List<LibraryFileEntity>>

  @Query("SELECT * FROM library_files WHERE id = :id LIMIT 1")
  suspend fun getById(id: Long): LibraryFileEntity?

  @Query("SELECT * FROM library_files WHERE createdAtMillis < :cutoffMillis")
  suspend fun getOlderThan(cutoffMillis: Long): List<LibraryFileEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insert(entry: LibraryFileEntity): Long

  @Query("UPDATE library_files SET displayName = :newName, filePath = :newPath WHERE id = :id")
  suspend fun updateNameAndPath(id: Long, newName: String, newPath: String)

  @Query("DELETE FROM library_files WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("DELETE FROM library_files WHERE createdAtMillis < :cutoffMillis")
  suspend fun deleteOlderThan(cutoffMillis: Long)

  @Query("DELETE FROM library_files")
  suspend fun clearAll()
}

@Dao
interface PinnedFileDao {
  @Query("SELECT * FROM pinned_files ORDER BY pinnedAtMillis DESC")
  fun observeAll(): Flow<List<PinnedFileEntity>>

  @Query("SELECT * FROM pinned_files")
  suspend fun getAll(): List<PinnedFileEntity>

  @Query("SELECT EXISTS(SELECT 1 FROM pinned_files WHERE fileKey = :fileKey)")
  suspend fun isPinned(fileKey: String): Boolean

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entry: PinnedFileEntity)

  @Query("DELETE FROM pinned_files WHERE fileKey = :fileKey")
  suspend fun deleteByKey(fileKey: String)

  @Query("DELETE FROM pinned_files")
  suspend fun clearAll()
}

@Dao
interface RecentFileDao {
  @Query("SELECT * FROM recent_files ORDER BY lastOpenedAtMillis DESC LIMIT 50")
  fun observeRecentFiles(): Flow<List<RecentFileEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(file: RecentFileEntity)

  @Query("UPDATE recent_files SET lastReadPage = :page, lastOpenedAtMillis = :timestamp WHERE uriString = :uri")
  suspend fun updateLastReadPage(uri: String, page: Int, timestamp: Long = System.currentTimeMillis())

  @Query("DELETE FROM recent_files WHERE uriString = :uri")
  suspend fun deleteByUri(uri: String)

  @Query("DELETE FROM recent_files")
  suspend fun clearAll()
}

@Dao
interface WriteDraftDao {
  @Query("SELECT * FROM write_pdf_drafts ORDER BY updatedAtMillis DESC")
  fun observeDrafts(): Flow<List<WriteDraftEntity>>

  @Query("SELECT * FROM write_pdf_drafts WHERE id = :id LIMIT 1")
  suspend fun getById(id: Long): WriteDraftEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(draft: WriteDraftEntity): Long

  @Query("DELETE FROM write_pdf_drafts WHERE id = :id")
  suspend fun deleteById(id: Long)
}

@Dao
interface JobProfileDao {
  @Query("SELECT * FROM job_application_profiles WHERE id = 1 LIMIT 1")
  fun observePrimaryProfile(): Flow<JobProfileEntity?>

  @Query("SELECT * FROM job_application_profiles WHERE id = 1 LIMIT 1")
  suspend fun getPrimaryProfile(): JobProfileEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(profile: JobProfileEntity)
}

@Dao
interface ViewerReadingStateDao {
  @Query("SELECT * FROM viewer_reading_state ORDER BY updatedAtMillis DESC LIMIT 50")
  fun observeRecentReadingStates(): Flow<List<ViewerReadingStateEntity>>

  @Query("SELECT * FROM viewer_reading_state WHERE fileKey = :fileKey LIMIT 1")
  suspend fun getByFileKey(fileKey: String): ViewerReadingStateEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(state: ViewerReadingStateEntity)

  @Query("DELETE FROM viewer_reading_state WHERE fileKey = :fileKey")
  suspend fun deleteByFileKey(fileKey: String)

  @Query("DELETE FROM viewer_reading_state")
  suspend fun clearAll()
}

@Dao
interface UserBookmarkDao {
  @Query("SELECT * FROM viewer_user_bookmarks WHERE fileKey = :fileKey ORDER BY pageIndex ASC, createdAtMillis ASC")
  fun observeForFile(fileKey: String): Flow<List<UserBookmarkEntity>>

  @Query("SELECT * FROM viewer_user_bookmarks WHERE fileKey = :fileKey ORDER BY pageIndex ASC")
  suspend fun getForFile(fileKey: String): List<UserBookmarkEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(bookmark: UserBookmarkEntity): Long

  @Query("DELETE FROM viewer_user_bookmarks WHERE id = :id")
  suspend fun deleteById(id: Long)

  @Query("DELETE FROM viewer_user_bookmarks WHERE fileKey = :fileKey")
  suspend fun deleteForFile(fileKey: String)
}

@Dao
interface ViewerSearchHistoryDao {
  @Query("SELECT * FROM viewer_search_history ORDER BY lastUsedAtMillis DESC LIMIT 20")
  fun observeRecentQueries(): Flow<List<ViewerSearchHistoryEntity>>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(entry: ViewerSearchHistoryEntity)

  @Query("DELETE FROM viewer_search_history")
  suspend fun clearAll()
}

@Dao
interface PdfSearchIndexDao {
  @Query("SELECT * FROM indexed_pdf_files ORDER BY indexedAtMillis DESC")
  fun observeIndexedFiles(): Flow<List<IndexedPdfFileEntity>>

  @Query("SELECT * FROM indexed_pdf_files")
  suspend fun getAllIndexedFiles(): List<IndexedPdfFileEntity>

  @Query("SELECT * FROM indexed_pdf_files WHERE fileKey = :fileKey LIMIT 1")
  suspend fun getIndexedFile(fileKey: String): IndexedPdfFileEntity?

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsertFile(file: IndexedPdfFileEntity)

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun insertPages(pages: List<IndexedPdfPageEntity>)

  @Query("DELETE FROM indexed_pdf_pages WHERE fileKey = :fileKey")
  suspend fun deletePagesForFile(fileKey: String)

  @Query("DELETE FROM indexed_pdf_files WHERE fileKey = :fileKey")
  suspend fun deleteFile(fileKey: String)

  @Query("DELETE FROM indexed_pdf_pages")
  suspend fun clearAllPages()

  @Query("DELETE FROM indexed_pdf_files")
  suspend fun clearAllFiles()

  @Query(
    """
    SELECT p.* FROM indexed_pdf_pages p
    JOIN indexed_pdf_pages_fts fts ON p.rowid = fts.rowid
    WHERE indexed_pdf_pages_fts MATCH :ftsQuery
    ORDER BY p.displayName ASC, p.pageIndex ASC
    """
  )
  suspend fun searchFts(ftsQuery: String): List<IndexedPdfPageEntity>

  @Query("SELECT * FROM indexed_pdf_pages ORDER BY displayName ASC, pageIndex ASC")
  suspend fun getAllPages(): List<IndexedPdfPageEntity>

  @Query("SELECT COUNT(*) FROM indexed_pdf_pages")
  suspend fun getTotalIndexedPageCount(): Int
}

@Dao
interface TrustedCertDao {
  @Query("SELECT * FROM trusted_certificates ORDER BY addedAtMillis DESC")
  fun observeAll(): Flow<List<TrustedCertEntity>>

  @Query("SELECT * FROM trusted_certificates")
  suspend fun getAll(): List<TrustedCertEntity>

  @Insert(onConflict = OnConflictStrategy.REPLACE)
  suspend fun upsert(cert: TrustedCertEntity)

  @Query("DELETE FROM trusted_certificates WHERE sha256Fingerprint = :fingerprint")
  suspend fun deleteByFingerprint(fingerprint: String)
}

@Database(
  entities = [
    HistoryEntity::class,
    RecentFileEntity::class,
    WriteDraftEntity::class,
    JobProfileEntity::class,
    ViewerReadingStateEntity::class,
    UserBookmarkEntity::class,
    ViewerSearchHistoryEntity::class,
    IndexedPdfFileEntity::class,
    IndexedPdfPageEntity::class,
    IndexedPdfPageFtsEntity::class,
    TrustedCertEntity::class,
    LibraryFileEntity::class,
    PinnedFileEntity::class,
  ],
  version = 4,
  exportSchema = false,
)
abstract class PdfToolsDatabase : RoomDatabase() {
  abstract fun historyDao(): HistoryDao
  abstract fun recentFileDao(): RecentFileDao
  abstract fun writeDraftDao(): WriteDraftDao
  abstract fun jobProfileDao(): JobProfileDao
  abstract fun viewerReadingStateDao(): ViewerReadingStateDao
  abstract fun userBookmarkDao(): UserBookmarkDao
  abstract fun viewerSearchHistoryDao(): ViewerSearchHistoryDao
  abstract fun pdfSearchIndexDao(): PdfSearchIndexDao
  abstract fun trustedCertDao(): TrustedCertDao
  abstract fun libraryFileDao(): LibraryFileDao
  abstract fun pinnedFileDao(): PinnedFileDao

  companion object {
    val MIGRATION_3_4 = object : Migration(3, 4) {
      override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `library_files` (
            `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
            `displayName` TEXT NOT NULL,
            `filePath` TEXT NOT NULL,
            `mimeType` TEXT NOT NULL,
            `fileSizeBytes` INTEGER NOT NULL,
            `pageCount` INTEGER NOT NULL,
            `source` TEXT NOT NULL,
            `sourceApp` TEXT NOT NULL,
            `createdAtMillis` INTEGER NOT NULL
          )
          """.trimIndent()
        )
        db.execSQL(
          """
          CREATE TABLE IF NOT EXISTS `pinned_files` (
            `fileKey` TEXT NOT NULL,
            `displayName` TEXT NOT NULL,
            `filePath` TEXT NOT NULL,
            `uriString` TEXT NOT NULL,
            `mimeType` TEXT NOT NULL,
            `fileSizeBytes` INTEGER NOT NULL,
            `pageCount` INTEGER NOT NULL,
            `pinnedAtMillis` INTEGER NOT NULL,
            PRIMARY KEY(`fileKey`)
          )
          """.trimIndent()
        )
      }
    }
  }
}
