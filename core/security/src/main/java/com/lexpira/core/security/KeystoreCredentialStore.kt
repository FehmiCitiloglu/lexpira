package com.lexpira.core.security

import android.content.Context
import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import kotlinx.coroutines.flow.first
import java.util.Base64

private val Context.credentialDataStore: DataStore<Preferences> by preferencesDataStore(name = "lexpira_credentials")

/**
 * Stores API keys as Keystore-encrypted blobs in a dedicated DataStore.
 *
 * Security properties:
 * - The plaintext key exists only in memory during save/read and during request signing.
 * - The stored value is AES-GCM ciphertext produced by [KeystoreCipher]; when the
 *   Keystore is unavailable every write/read fails with [AppError.Security] instead of
 *   falling back to plaintext.
 * - Values never appear in logs (see [com.lexpira.core.common.SafeLogger]).
 * - allowBackup=false in the manifest keeps this DataStore out of cloud backups.
 */
class KeystoreCredentialStore(
    private val context: Context,
    private val cipher: KeystoreCipher,
) : CredentialStore {

    override suspend fun saveApiKey(providerId: String, apiKey: String): AppResult<Unit> {
        if (apiKey.isBlank()) return AppResult.Err(AppError.Security("API key must not be blank"))
        if (!cipher.isAvailable()) {
            return AppResult.Err(AppError.Security("Android Keystore unavailable; credentials were not stored"))
        }
        return when (val encrypted = cipher.encrypt(apiKey.toByteArray(Charsets.UTF_8))) {
            is AppResult.Ok -> {
                val encoded = Base64.getEncoder().encodeToString(encrypted.value)
                context.credentialDataStore.edit { prefs ->
                    prefs[keyFor(providerId)] = encoded
                }
                AppResult.Ok(Unit)
            }
            is AppResult.Err -> encrypted
        }
    }

    override suspend fun readApiKey(providerId: String): AppResult<String> {
        val encoded = context.credentialDataStore.data.first()[keyFor(providerId)]
            ?: return AppResult.Err(AppError.NotFound("No credential stored for provider $providerId"))

        if (!cipher.isAvailable()) {
            return AppResult.Err(AppError.Security("Android Keystore unavailable; stored credentials cannot be read"))
        }
        val bytes = try {
            Base64.getDecoder().decode(encoded)
        } catch (e: IllegalArgumentException) {
            return AppResult.Err(AppError.Security("Stored credential is corrupt", e))
        }
        return when (val decrypted = cipher.decrypt(bytes)) {
            is AppResult.Ok -> AppResult.Ok(String(decrypted.value, Charsets.UTF_8))
            is AppResult.Err -> decrypted
        }
    }

    override suspend fun hasApiKey(providerId: String): Boolean {
        return context.credentialDataStore.data.first().contains(keyFor(providerId))
    }

    override suspend fun deleteApiKey(providerId: String): AppResult<Unit> {
        context.credentialDataStore.edit { it.remove(keyFor(providerId)) }
        return AppResult.Ok(Unit)
    }

    override suspend fun deleteAll(): AppResult<Unit> {
        context.credentialDataStore.edit { it.clear() }
        return AppResult.Ok(Unit)
    }

    private fun keyFor(providerId: String) = stringPreferencesKey("api_key_$providerId")
}