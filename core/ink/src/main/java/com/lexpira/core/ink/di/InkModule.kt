package com.lexpira.core.ink.di

import com.lexpira.core.ink.DefaultInkRepository
import com.lexpira.core.ink.InkRepository
import com.lexpira.core.ink.InkSelectionController
import dagger.Binds
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class InkModule {

    @Binds
    @Singleton
    abstract fun bindInkRepository(impl: DefaultInkRepository): InkRepository

    companion object {
        @Provides
        fun provideSelectionController(): InkSelectionController = InkSelectionController()
    }
}