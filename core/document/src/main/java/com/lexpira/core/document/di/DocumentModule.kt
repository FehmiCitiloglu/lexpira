package com.lexpira.core.document.di

import com.lexpira.core.common.SystemTimeProvider
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.document.DefaultDocumentRepository
import com.lexpira.core.document.DocumentRepository
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class DocumentModule {

    @Binds
    @Singleton
    abstract fun bindDocumentRepository(impl: DefaultDocumentRepository): DocumentRepository

    @Binds
    @Singleton
    abstract fun bindTimeProvider(impl: SystemTimeProvider): TimeProvider
}