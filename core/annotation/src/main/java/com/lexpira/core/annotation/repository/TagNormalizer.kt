package com.lexpira.core.annotation.repository

import java.text.Normalizer
import java.util.Locale

/**
 * Tag normalization policy (dedup contract): NFKC -> trim -> collapse inner
 * whitespace runs to a single space -> lowercase with [Locale.ROOT].
 *
 * Locale.ROOT is deliberate: device-default Turkish casing would map "I" to "ı",
 * making the same tag normalize differently on different devices. Locale.ROOT keeps
 * keys stable across devices; display names preserve the user's casing.
 */
object TagNormalizer {
    fun normalize(name: String): String {
        val collapsed = collapse(name)
        return Normalizer.normalize(collapsed, Normalizer.Form.NFKC)
            .lowercase(Locale.ROOT)
    }

    /** Trimmed + whitespace-collapsed display form (case preserved). */
    fun displayName(name: String): String = collapse(name)

    private fun collapse(name: String): String =
        name.trim().replace(Regex("\\s+"), " ")
}