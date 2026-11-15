package com.lexpira.core.ai.domain.di

import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.AIRequestRouter
import com.lexpira.core.ai.api.CustomAiProviderFactory
import com.lexpira.core.ai.domain.DefaultAIProviderRegistry
import com.lexpira.core.ai.domain.DefaultAiRequestRouter
import dagger.Binds
import dagger.BindsOptionalOf
import dagger.Module
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
abstract class AiDomainModule {

    @Binds
    @Singleton
    abstract fun bindProviderRegistry(impl: DefaultAIProviderRegistry): AIProviderRegistry

    @Binds
    @Singleton
    abstract fun bindRequestRouter(impl: DefaultAiRequestRouter): AIRequestRouter

    @BindsOptionalOf
    abstract fun bindOptionalCustomProviderFactory(): CustomAiProviderFactory
}