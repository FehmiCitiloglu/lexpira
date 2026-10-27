package com.lexpira.core.security

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult

/**
 * Abstraction over the Android Keystore so the credential store is unit-testable on the
 * JVM and so Keystore failures surface as recoverable errors instead of silently
 * degrading to insecure storage.
 */
interface KeystoreCipher {
    /** Encrypts [plaintext]; returns IV + ciphertext. */
    fun encrypt(plaintext: ByteArray): AppResult<ByteArray>

    /** Decrypts [data] previously produced by [encrypt]. */
    fun decrypt(data: ByteArray): AppResult<ByteArray>

    /** True when a usable Keystore key exists or can be created. */
    fun isAvailable(): Boolean
}

/**
 * Persists provider credentials. Values are always stored through [KeystoreCipher];
 * a plaintext fallback deliberately does not exist — when Keystore is unavailable the
 * operation fails with [AppError.Security] so the user can recover (e.g. reboot).
 */
interface CredentialStore {
    suspend fun saveApiKey(providerId: String, apiKey: String): AppResult<Unit>
    suspend fun readApiKey(providerId: String): AppResult<String>
    suspend fun hasApiKey(providerId: String): Boolean
    suspend fun deleteApiKey(providerId: String): AppResult<Unit>
    suspend fun deleteAll(): AppResult<Unit>
}