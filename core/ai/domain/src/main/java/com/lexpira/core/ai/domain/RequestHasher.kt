package com.lexpira.core.ai.domain

import java.security.MessageDigest

/**
 * Deterministic request/context hashing for local caching and usage provenance.
 * Hashes cover request shape and transmitted context — never the raw prompt text,
 * so stored provenance cannot leak document content by itself.
 */
object RequestHasher {

    fun hash(vararg parts: String?): String {
        val digest = MessageDigest.getInstance("SHA-256")
        for (part in parts) {
            digest.update((part ?: "\u0000").toByteArray(Charsets.UTF_8))
            digest.update(0x1F)
        }
        return digest.digest().joinToString("") { "%02x".format(it) }
    }

    fun contextHash(selectedWord: String, sentence: String?): String =
        hash("ctx", selectedWord.trim().lowercase(), sentence?.trim())
}