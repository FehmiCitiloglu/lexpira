package com.lexpira.core.annotation.repository.search

/**
 * Converts raw user input into a SAFE FTS4 MATCH expression. User text can never
 * inject FTS operators (AND, OR, NOT, NEAR, asterisks, quotes, parentheses): every
 * term is extracted as Unicode letters/digits and emitted as a quoted prefix term.
 */
object QuerySanitizer {

    const val MAX_TERMS = 8

    /** FTS operator words are dropped as standalone terms (they are never operators). */
    private val RESERVED = setOf("AND", "OR", "NOT", "NEAR")

    /**
     * Returns the MATCH expression, or an empty string for blank/unusable input.
     * Terms are matched as prefixes: `"learn"*` matches learning/learns.
     */
    fun sanitize(raw: String): String {
        val terms = raw.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() && it.uppercase() !in RESERVED }
            .take(MAX_TERMS)
        if (terms.isEmpty()) return ""
        return terms.joinToString(" ") { term ->
            // Double quotes neutralize operators; the trailing * is prefix matching.
            "\"" + term.replace("\"", "") + "\"*"
        }
    }

    /** Terms used for snippet highlighting (same extraction as [sanitize]). */
    fun terms(raw: String): List<String> =
        raw.split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.isNotBlank() && it.uppercase() !in RESERVED }
            .take(MAX_TERMS)
}