package com.lexpira.core.security

import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import java.security.KeyStore
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

/**
 * AES-256-GCM implementation backed by the Android Keystore. The key never leaves
 * secure hardware (StrongBox/TEE where available); only IV + ciphertext are persisted.
 *
 * Layout of produced blobs: [1 byte version][12 byte IV][ciphertext...].
 */
class AndroidKeystoreCipher(
    private val keyAlias: String = DEFAULT_ALIAS,
) : KeystoreCipher {

    override fun isAvailable(): Boolean = try {
        getOrCreateKey()
        true
    } catch (e: Exception) {
        false
    }

    override fun encrypt(plaintext: ByteArray): AppResult<ByteArray> = try {
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, getOrCreateKey())
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext)
        val out = ByteArray(1 + iv.size + ciphertext.size)
        out[0] = VERSION
        System.arraycopy(iv, 0, out, 1, iv.size)
        System.arraycopy(ciphertext, 0, out, 1 + iv.size, ciphertext.size)
        AppResult.Ok(out)
    } catch (e: Exception) {
        AppResult.Err(AppError.Security("Keystore encryption failed", e))
    }

    override fun decrypt(data: ByteArray): AppResult<ByteArray> = try {
        require(data.size > 1 + IV_SIZE) { "Encrypted blob too short" }
        require(data[0] == VERSION) { "Unsupported blob version" }
        val iv = data.copyOfRange(1, 1 + IV_SIZE)
        val ciphertext = data.copyOfRange(1 + IV_SIZE, data.size)
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.DECRYPT_MODE, getOrCreateKey(), GCMParameterSpec(TAG_BITS, iv))
        AppResult.Ok(cipher.doFinal(ciphertext))
    } catch (e: Exception) {
        AppResult.Err(AppError.Security("Keystore decryption failed", e))
    }

    private fun getOrCreateKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existing = keyStore.getKey(keyAlias, null) as? SecretKey
        if (existing != null) return existing

        val generator = KeyGenerator.getInstance(KeyProperties.KEY_ALGORITHM_AES, ANDROID_KEYSTORE)
        val spec = KeyGenParameterSpec.Builder(
            keyAlias,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT,
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()
        generator.init(spec)
        return generator.generateKey()
    }

    companion object {
        const val DEFAULT_ALIAS = "lexpira_credentials_v1"
        private const val ANDROID_KEYSTORE = "AndroidKeyStore"
        private const val TRANSFORMATION = "AES/GCM/NoPadding"
        private const val IV_SIZE = 12
        private const val TAG_BITS = 128
        private const val VERSION: Byte = 1
    }
}