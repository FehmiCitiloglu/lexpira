package com.lexpira.core.security.di

import android.content.Context
import com.lexpira.core.security.AndroidKeystoreCipher
import com.lexpira.core.security.CredentialStore
import com.lexpira.core.security.KeystoreCipher
import com.lexpira.core.security.KeystoreCredentialStore
import dagger.Module
import dagger.Provides
import dagger.hilt.InstallIn
import dagger.hilt.android.qualifiers.ApplicationContext
import dagger.hilt.components.SingletonComponent
import javax.inject.Singleton

@Module
@InstallIn(SingletonComponent::class)
object SecurityModule {

    @Provides
    @Singleton
    fun provideKeystoreCipher(): KeystoreCipher = AndroidKeystoreCipher()

    @Provides
    @Singleton
    fun provideCredentialStore(
        @ApplicationContext context: Context,
        cipher: KeystoreCipher,
    ): CredentialStore = KeystoreCredentialStore(context, cipher)
}