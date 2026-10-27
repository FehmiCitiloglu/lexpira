package com.lexpira.core.security

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.PreferenceDataStoreFactory
import androidx.datastore.preferences.core.Preferences
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import java.io.File
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

class KeystoreCredentialStoreTest {

    private lateinit var tempFile: File
    private lateinit var dataStore: DataStore<Preferences>

    /** Simple reversible cipher stand-in; the store must not care how crypto works. */
    private class FakeCipher(private val available: Boolean) : KeystoreCipher {
        var encryptCalls = 0
            private set

        override fun isAvailable(): Boolean = available

        override fun encrypt(plaintext: ByteArray): AppResult<ByteArray> {
            encryptCalls++
            if (!available) return AppResult.Err(AppError.Security("keystore unavailable"))
            return AppResult.Ok(ByteArray(1 + plaintext.size) { i ->
                if (i == 0) 7 else (plaintext[i - 1] + 3).toByte()
            })
        }

        override fun decrypt(data: ByteArray): AppResult<ByteArray> {
            if (!available) return AppResult.Err(AppError.Security("keystore unavailable"))
            require(data[0] == 7.toByte()) { "bad blob" }
            return AppResult.Ok(ByteArray(data.size - 1) { i -> (data[i + 1] - 3).toByte() })
        }
    }

    @Before
    fun setUp() {
        tempFile = File.createTempFile("lexpira-creds", ".preferences_pb").apply { delete() }
        dataStore = PreferenceDataStoreFactory.create(
            scope = CoroutineScope(Dispatchers.Unconfined),
            produceFile = { tempFile },
        )
    }

    @After
    fun tearDown() {
        tempFile.delete()
    }

    @Test
    fun `save and read returns the key without storing plaintext on disk`() = runBlocking {
        val cipher = FakeCipher(available = true)
        val store = KeystoreCredentialStore(dataStore, cipher)
        assertTrue(store.saveApiKey("evren", "evren_llm_secret_123") is AppResult.Ok)

        val read = store.readApiKey("evren")
        assertEquals("evren_llm_secret_123", (read as AppResult.Ok).value)

        val rawBytes = tempFile.readBytes().decodeToString()
        assertFalse("plaintext must never hit disk", rawBytes.contains("evren_llm_secret_123"))
    }

    @Test
    fun `key removal deletes the credential`() = runBlocking {
        val store = KeystoreCredentialStore(dataStore, FakeCipher(true))
        store.saveApiKey("evren", "secret-key")
        assertTrue(store.hasApiKey("evren"))

        store.deleteApiKey("evren")
        assertFalse(store.hasApiKey("evren"))
        assertTrue(store.readApiKey("evren") is AppResult.Err)
    }

    @Test
    fun `keystore failure never silently stores credentials`() = runBlocking {
        val cipher = FakeCipher(available = false)
        val store = KeystoreCredentialStore(dataStore, cipher)
        val result = store.saveApiKey("evren", "secret-key")
        assertTrue(result is AppResult.Err)
        assertTrue((result as AppResult.Err).error is AppError.Security)
        assertFalse(store.hasApiKey("evren"))
    }

    @Test
    fun `blank keys are rejected`() = runBlocking {
        val store = KeystoreCredentialStore(dataStore, FakeCipher(true))
        assertTrue(store.saveApiKey("evren", "  ") is AppResult.Err)
    }

    @Test
    fun `deleteAll clears every credential`() = runBlocking {
        val store = KeystoreCredentialStore(dataStore, FakeCipher(true))
        store.saveApiKey("evren", "a")
        store.saveApiKey("other", "b")
        store.deleteAll()
        assertFalse(store.hasApiKey("evren"))
        assertFalse(store.hasApiKey("other"))
    }
}
