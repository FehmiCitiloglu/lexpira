package com.lexpira.core.annotation.anchor

import java.security.MessageDigest

/**
 * Quote fingerprinting. [exactHash] is over the exact selected bytes (fast identity
 * check); [normalizedHash] is over the match-normalized form (survives re-flow, OCR
 * whitespace noise and ligature differences). Both return lowercase hex SHA-256.
 */
object TextFingerprint {

    fun exactHash(text: String): String = sha256Hex(text.toByteArray(Charsets.UTF_8))

    fun normalizedHash(text: String): String =
        sha256Hex(TextNormalizer.normalizeForMatch(text).toByteArray(Charsets.UTF_8))

    private fun sha256Hex(bytes: ByteArray): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(bytes)
        return digest.joinToString("") { "%02x".format(it) }
    }
}