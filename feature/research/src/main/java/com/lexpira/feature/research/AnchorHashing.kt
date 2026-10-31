package com.lexpira.feature.research

import java.security.MessageDigest

/**
 * Content hashing for [com.lexpira.core.annotation.model.DocumentTextAnchor.exactTextHash].
 *
 * The hash is the lowercase hexadecimal SHA-256 of the quote's UTF-8 bytes,
 * computed with [MessageDigest]. It is deterministic and pure JVM — no Android
 * APIs — so anchoring code and tests agree byte-for-byte.
 */
object AnchorHashing {

    /** Returns the lowercase hex SHA-256 of [text]'s UTF-8 bytes. */
    fun sha256Hex(text: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(text.toByteArray(Charsets.UTF_8))
        val builder = StringBuilder(digest.size * 2)
        for (byte in digest) {
            builder.append(String.format("%02x", byte))
        }
        return builder.toString()
    }
}