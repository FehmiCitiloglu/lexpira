package com.lexpira.core.security.di

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.preferencesDataStore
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
    ): CredentialStore = KeystoreCredentialStore(context.credentialDataStore, cipher)
}

private val Context.credentialDataStore: DataStore<Preferences> by preferencesDataStore(name = "lexpira_credentials")