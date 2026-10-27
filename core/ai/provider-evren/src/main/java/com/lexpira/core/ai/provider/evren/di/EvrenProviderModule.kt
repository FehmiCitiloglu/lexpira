package com.lexpira.core.ai.provider.evren.di

import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.provider.evren.EvrenProvider
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.components.SingletonComponent
import dagger.multibindings.IntoSet
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object EvrenProviderModule {

    @Provides
    @Singleton
    @IntoSet
    fun provideEvrenProvider(provider: EvrenProvider): AIProvider = provider
}