package com.lexpira.core.ai.domain.di

import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.AIRequestRouter
import com.lexpira.core.ai.api.CustomAiProviderFactory
import com.lexpira.core.ai.api.TaskRouter
import com.lexpira.core.ai.domain.DefaultAIProviderRegistry
import com.lexpira.core.ai.domain.DefaultAiRequestRouter
import com.lexpira.core.ai.domain.HttpWebLexicalLookupClient
import com.lexpira.core.ai.domain.TaskBasedAiRouter
import com.lexpira.core.ai.domain.WebLexicalLookupClient
import com.lexpira.core.ai.domain.rag.DefaultEmbeddingEngine
import com.lexpira.core.ai.domain.rag.EmbeddingEngine
import com.lexpira.core.ai.domain.rag.RoomExactVectorIndex
import com.lexpira.core.ai.domain.rag.VectorIndex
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

    @Binds
    @Singleton
    abstract fun bindTaskRouter(impl: TaskBasedAiRouter): TaskRouter

    @Binds
    @Singleton
    abstract fun bindVectorIndex(impl: RoomExactVectorIndex): VectorIndex

    @Binds
    @Singleton
    abstract fun bindEmbeddingEngine(impl: DefaultEmbeddingEngine): EmbeddingEngine

    @Binds
    @Singleton
    abstract fun bindWebLexicalLookupClient(impl: HttpWebLexicalLookupClient): WebLexicalLookupClient

    @BindsOptionalOf
    abstract fun bindOptionalCustomProviderFactory(): CustomAiProviderFactory
}