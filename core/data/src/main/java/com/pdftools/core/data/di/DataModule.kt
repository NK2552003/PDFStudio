package com.pdftools.core.data.di

import android.content.Context
import androidx.room.Room
import com.pdftools.core.data.local.HistoryDao
import com.pdftools.core.data.local.JobProfileDao
import com.pdftools.core.data.local.LibraryFileDao
import com.pdftools.core.data.local.PdfSearchIndexDao
import com.pdftools.core.data.local.PdfToolsDatabase
import com.pdftools.core.data.local.PinnedFileDao
import com.pdftools.core.data.local.RecentFileDao
import com.pdftools.core.data.local.TrustedCertDao
import com.pdftools.core.data.local.UserBookmarkDao
import com.pdftools.core.data.local.ViewerReadingStateDao
import com.pdftools.core.data.local.ViewerSearchHistoryDao
import com.pdftools.core.data.local.WriteDraftDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.hilt.android.qualifiers.ApplicationContext
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object DataModule {

  @Provides
  @Singleton
  fun provideDatabase(@ApplicationContext context: Context): PdfToolsDatabase {
    return Room.databaseBuilder(
      context,
      PdfToolsDatabase::class.java,
      "pdf_tools.db",
    )
      .addMigrations(PdfToolsDatabase.MIGRATION_3_4)
      .fallbackToDestructiveMigration(dropAllTables = true)
      .build()
  }

  @Provides
  fun provideHistoryDao(db: PdfToolsDatabase): HistoryDao = db.historyDao()

  @Provides
  fun provideRecentFileDao(db: PdfToolsDatabase): RecentFileDao = db.recentFileDao()

  @Provides
  fun provideWriteDraftDao(db: PdfToolsDatabase): WriteDraftDao = db.writeDraftDao()

  @Provides
  fun provideJobProfileDao(db: PdfToolsDatabase): JobProfileDao = db.jobProfileDao()

  @Provides
  fun provideViewerReadingStateDao(db: PdfToolsDatabase): ViewerReadingStateDao = db.viewerReadingStateDao()

  @Provides
  fun provideUserBookmarkDao(db: PdfToolsDatabase): UserBookmarkDao = db.userBookmarkDao()

  @Provides
  fun provideViewerSearchHistoryDao(db: PdfToolsDatabase): ViewerSearchHistoryDao = db.viewerSearchHistoryDao()

  @Provides
  fun providePdfSearchIndexDao(db: PdfToolsDatabase): PdfSearchIndexDao = db.pdfSearchIndexDao()

  @Provides
  fun provideTrustedCertDao(db: PdfToolsDatabase): TrustedCertDao = db.trustedCertDao()

  @Provides
  fun provideLibraryFileDao(db: PdfToolsDatabase): LibraryFileDao = db.libraryFileDao()

  @Provides
  fun providePinnedFileDao(db: PdfToolsDatabase): PinnedFileDao = db.pinnedFileDao()
}
