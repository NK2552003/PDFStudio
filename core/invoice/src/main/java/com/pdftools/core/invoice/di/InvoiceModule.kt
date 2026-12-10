package com.pdftools.core.invoice.di

import android.content.Context
import androidx.room.Room
import com.pdftools.core.invoice.data.BusinessProfileDao
import com.pdftools.core.invoice.data.CatalogItemDao
import com.pdftools.core.invoice.data.ClientDao
import com.pdftools.core.invoice.data.InvoiceDatabase
import com.pdftools.core.invoice.data.InvoiceRecordDao
import com.pdftools.core.invoice.data.RecurringScheduleDao
import com.pdftools.core.invoice.data.SequenceCounterDao
import com.pdftools.core.invoice.data.VisualTemplateDao
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object InvoiceModule {

  @Provides
  @Singleton
  fun provideInvoiceDatabase(@ApplicationContext context: Context): InvoiceDatabase =
    Room.databaseBuilder(context, InvoiceDatabase::class.java, "pdftools_invoices.db")
      .fallbackToDestructiveMigration()
      .build()

  @Provides fun provideBusinessProfileDao(db: InvoiceDatabase): BusinessProfileDao = db.businessProfileDao()
  @Provides fun provideClientDao(db: InvoiceDatabase): ClientDao = db.clientDao()
  @Provides fun provideCatalogItemDao(db: InvoiceDatabase): CatalogItemDao = db.catalogItemDao()
  @Provides fun provideInvoiceRecordDao(db: InvoiceDatabase): InvoiceRecordDao = db.invoiceRecordDao()
  @Provides fun provideVisualTemplateDao(db: InvoiceDatabase): VisualTemplateDao = db.visualTemplateDao()
  @Provides fun provideSequenceCounterDao(db: InvoiceDatabase): SequenceCounterDao = db.sequenceCounterDao()
  @Provides fun provideRecurringScheduleDao(db: InvoiceDatabase): RecurringScheduleDao = db.recurringScheduleDao()
}
