package com.lexpira.core.pdfedit.di

import com.lexpira.core.pdfedit.DefaultPdfDocumentRevisionManager
import com.lexpira.core.pdfedit.DefaultPdfEditEngine
import com.lexpira.core.pdfedit.PdfAnnotationCodec
import com.lexpira.core.pdfedit.PdfBoxAnnotationCodec
import com.lexpira.core.pdfedit.PdfBoxFormEditor
import com.lexpira.core.pdfedit.PdfBoxObjectEditor
import com.lexpira.core.pdfedit.PdfBoxOcrLayerWriter
import com.lexpira.core.pdfedit.PdfBoxPageMutator
import com.lexpira.core.pdfedit.PdfBoxSignatureInspector
import com.lexpira.core.pdfedit.PdfDocumentRevisionManager
import com.lexpira.core.pdfedit.PdfEditEngine
import com.lexpira.core.pdfedit.PdfFormEditor
import com.lexpira.core.pdfedit.PdfObjectEditor
import com.lexpira.core.pdfedit.PdfOcrLayerWriter
import com.lexpira.core.pdfedit.PdfPageMutation
import com.lexpira.core.pdfedit.PdfSignatureInspector
import com.lexpira.core.pdfedit.PdfStructuralValidator
import com.lexpira.core.pdfedit.PdfValidationService
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class PdfEditModule {

    @Binds
    @Singleton
    abstract fun bindPdfEditEngine(impl: DefaultPdfEditEngine): PdfEditEngine

    @Binds
    @Singleton
    abstract fun bindPdfPageMutation(impl: PdfBoxPageMutator): PdfPageMutation

    @Binds
    @Singleton
    abstract fun bindPdfAnnotationCodec(impl: PdfBoxAnnotationCodec): PdfAnnotationCodec

    @Binds
    @Singleton
    abstract fun bindPdfObjectEditor(impl: PdfBoxObjectEditor): PdfObjectEditor

    @Binds
    @Singleton
    abstract fun bindPdfFormEditor(impl: PdfBoxFormEditor): PdfFormEditor

    @Binds
    @Singleton
    abstract fun bindPdfOcrLayerWriter(impl: PdfBoxOcrLayerWriter): PdfOcrLayerWriter

    @Binds
    @Singleton
    abstract fun bindPdfValidationService(impl: PdfStructuralValidator): PdfValidationService

    @Binds
    @Singleton
    abstract fun bindPdfSignatureInspector(impl: PdfBoxSignatureInspector): PdfSignatureInspector

    @Binds
    @Singleton
    abstract fun bindPdfDocumentRevisionManager(impl: DefaultPdfDocumentRevisionManager): PdfDocumentRevisionManager
}
