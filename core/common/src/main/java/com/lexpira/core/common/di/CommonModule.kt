package com.lexpira.core.common.di

import android.content.Context
import com.lexpira.core.common.audio.AndroidOfflineSpeechEngine
import com.lexpira.core.common.audio.OfflineSpeechEngine
import com.lexpira.core.common.preferences.UserPreferenceSource
import com.lexpira.core.common.preferences.UserPreferencesStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object CommonModule {

    @Provides
    @Singleton
    fun provideUserPreferencesStore(@ApplicationContext context: Context): UserPreferencesStore =
        UserPreferencesStore(context)

    @Provides
    @Singleton
    fun provideUserPreferenceSource(store: UserPreferencesStore): UserPreferenceSource = store

    @Provides
    @Singleton
    fun provideOfflineSpeechEngine(@ApplicationContext context: Context): OfflineSpeechEngine =
        AndroidOfflineSpeechEngine(context)
}