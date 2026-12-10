package com.pdftools.core.pdf.di

import com.pdftools.core.pdf.viewer.HybridPdfPageRenderer
import com.pdftools.core.pdf.viewer.PdfPageRenderer
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PdfRendererModule {
  @Binds
  @Singleton
  abstract fun bindPdfPageRenderer(impl: HybridPdfPageRenderer): PdfPageRenderer
}
