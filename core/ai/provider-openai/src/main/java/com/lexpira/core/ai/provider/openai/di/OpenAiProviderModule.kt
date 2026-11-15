package com.lexpira.core.ai.provider.openai.di

import com.lexpira.core.ai.api.CustomAiProviderFactory
import com.lexpira.core.ai.provider.openai.OpenAiCustomProviderFactory
import dagger.Binds
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class OpenAiProviderModule {

    @Binds
    @Singleton
    abstract fun bindCustomAiProviderFactory(impl: OpenAiCustomProviderFactory): CustomAiProviderFactory
}
