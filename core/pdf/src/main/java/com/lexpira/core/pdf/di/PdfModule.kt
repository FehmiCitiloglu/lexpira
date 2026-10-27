package com.lexpira.core.pdf.di

import com.lexpira.core.document.DocumentEngine
import com.lexpira.core.document.DocumentMetadataReader
import com.lexpira.core.document.ReadingThemeProcessor
import com.lexpira.core.pdf.AndroidxPdfEngine
import com.lexpira.core.pdf.AndroidxPdfMetadataReader
import com.lexpira.core.pdf.LuminanceAwareThemeProcessor
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PdfModule {

    @Binds
    @Singleton
    abstract fun bindDocumentEngine(impl: AndroidxPdfEngine): DocumentEngine

    @Binds
    @Singleton
    abstract fun bindMetadataReader(impl: AndroidxPdfMetadataReader): DocumentMetadataReader

    @Binds
    @Singleton
    abstract fun bindThemeProcessor(impl: LuminanceAwareThemeProcessor): ReadingThemeProcessor
}