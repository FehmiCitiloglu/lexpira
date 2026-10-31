package com.lexpira.core.annotation.anchor

import java.text.Normalizer
import java.util.Locale

/**
 * Text normalization for anchor matching. Two variants:
 *
 * - [normalizeForMatch]: aggressive, meaning-preserving normalization used to compare
 *   quotes across re-flowed/OCR'd documents: NFKC, ligature folding, soft-hyphen
 *   removal, hyphenated line-break joining, casefold (Locale.ROOT — device-independent,
 *   see TagNormalizer for the Turkish-casing rationale), whitespace collapse.
 * - [normalizeWithMap]: same normalization but returns a map from normalized character
 *   offsets back to ORIGINAL text offsets, so matches found in normalized space can be
 *   projected onto real page text for geometry extraction.
 *
 * Limitation (documented): per-character NFKC does not compose multi-char sequences;
 * it is intentionally conservative — it can only make matching harder, never produce
 * a false re-anchor.
 */
object TextNormalizer {

    private val LIGATURES = mapOf(
        '\uFB00' to "ff", // ﬀ
        '\uFB01' to "fi", // ﬁ
        '\uFB02' to "fl", // ﬂ
        '\uFB03' to "ffi", // ﬃ
        '\uFB04' to "ffl", // ﬄ
    )

    /** Aggressive comparison form. Identity: normalizeForMatch(a) == normalizeForMatch(b). */
    fun normalizeForMatch(text: String): String = normalizeWithMap(text).first

    /** Trimmed + whitespace-collapsed form WITHOUT case folding (display-ish). */
    fun collapseWhitespace(text: String): String =
        text.trim().replace(Regex("\\s+"), " ")

    /** True when the two strings differ only in ways matching ignores. */
    fun isTrivialDifference(a: String, b: String): Boolean =
        normalizeForMatch(a) == normalizeForMatch(b)

    /**
     * Normalizes [text] and returns (normalized, map) where map[i] is the index in
     * [text] of the character normalized[i] came from. Removed characters produce no
     * entries; expanded characters (ligatures) all map to their source index.
     */
    internal fun normalizeWithMap(text: String): Pair<String, IntArray> {
        val out = StringBuilder(text.length)
        val map = ArrayList<Int>(text.length)
        var i = 0
        while (i < text.length) {
            val c = text[i]
            when {
                c == '\u00AD' -> i++ // soft hyphen: drop
                c == '-' && isHyphenatedLineBreak(text, i) -> {
                    // "hyphen-\nated" / "hyphen- \nated" -> "hyphenated"
                    i = skipHyphenBreak(text, i)
                }
                c.isWhitespace() -> {
                    // Collapse whitespace runs to a single space.
                    out.append(' ')
                    map.add(i)
                    while (i < text.length && text[i].isWhitespace()) i++
                }
                else -> {
                    val replacement = LIGATURES[c]
                    if (replacement != null) {
                        replacement.forEach { rc ->
                            out.append(rc)
                            map.add(i)
                        }
                    } else {
                        // Per-character NFKC + casefold (Locale.ROOT).
                        val normalizedChar = Normalizer.normalize(c.toString(), Normalizer.Form.NFKC)
                            .lowercase(Locale.ROOT)
                        if (normalizedChar.isEmpty()) {
                            // Character normalizes away entirely.
                        } else {
                            normalizedChar.forEach { nc ->
                                out.append(nc)
                                map.add(i)
                            }
                        }
                    }
                    i++
                }
            }
        }
        return out.toString() to map.toIntArray()
    }

    private fun isHyphenatedLineBreak(text: String, hyphenIndex: Int): Boolean {
        var j = hyphenIndex + 1
        if (j < text.length && text[j] == ' ') j++
        return j < text.length && text[j] == '\n'
    }

    private fun skipHyphenBreak(text: String, hyphenIndex: Int): Int {
        var j = hyphenIndex + 1
        if (j < text.length && text[j] == ' ') j++
        if (j < text.length && text[j] == '\n') j++
        return j
    }
}