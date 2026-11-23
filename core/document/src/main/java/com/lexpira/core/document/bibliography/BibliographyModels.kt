package com.lexpira.core.document.bibliography

import com.lexpira.core.document.DocumentId
import kotlinx.serialization.Serializable
import java.text.Normalizer
import java.util.Locale

@Serializable
data class AuthorName(
    val family: String,
    val given: String = "",
) {
    fun displayFull(): String =
        if (given.isBlank()) family.trim() else "${given.trim()} ${family.trim()}".trim()

    fun displayLastFirst(): String =
        if (given.isBlank()) family.trim() else "${family.trim()}, ${given.trim()}"

    /** Dot-terminated initials, e.g. `"J. R."` for `"John Ronald"`. */
    fun initials(withPeriods: Boolean = true, withSpaces: Boolean = true): String {
        val parts = given.trim()
            .split(Regex("""[\s-]+"""))
            .map { it.trim().trimEnd('.') }
            .filter { it.isNotEmpty() }
        if (parts.isEmpty()) return ""
        val separator = if (withSpaces) " " else ""
        return parts.joinToString(separator) { part ->
            val ch = part.first().uppercaseChar()
            if (withPeriods) "$ch." else ch.toString()
        }
    }

    companion object {
        fun parse(raw: String): AuthorName? {
            val cleaned = raw.trim().replace(Regex("""\s+"""), " ")
            if (cleaned.isEmpty()) return null
            val commaIdx = cleaned.indexOf(',')
            return if (commaIdx >= 0) {
                val family = cleaned.substring(0, commaIdx).trim()
                val given = cleaned.substring(commaIdx + 1).trim()
                if (family.isEmpty() && given.isEmpty()) null else AuthorName(family = family.ifEmpty { given }, given = if (family.isEmpty()) "" else given)
            } else {
                val tokens = cleaned.split(' ').filter { it.isNotBlank() }
                when (tokens.size) {
                    0 -> null
                    1 -> AuthorName(family = tokens[0], given = "")
                    else -> {
                        // Preserve multi-word noble/surname particles (von, van, de, del, da, di, la, le, al-)
                        var familyStart = tokens.lastIndex
                        while (familyStart > 1 && tokens[familyStart - 1].lowercase(Locale.ROOT) in SURNAME_PARTICLES) {
                            familyStart--
                        }
                        AuthorName(
                            family = tokens.subList(familyStart, tokens.size).joinToString(" "),
                            given = tokens.subList(0, familyStart).joinToString(" "),
                        )
                    }
                }
            }
        }

        fun parseList(raw: String): List<AuthorName> {
            val trimmed = raw.trim()
            if (trimmed.isEmpty()) return emptyList()
            val segments = when {
                ';' in trimmed -> trimmed.split(';')
                Regex("""\s+and\s+""", RegexOption.IGNORE_CASE).containsMatchIn(trimmed) ->
                    trimmed.split(Regex("""\s+and\s+""", RegexOption.IGNORE_CASE))
                " & " in trimmed -> trimmed.split(" & ")
                else -> {
                    // Distinguish "Last, First" (single author with 1 comma) from "First Last, Second Author"
                    val commaParts = trimmed.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    if (commaParts.size == 2 && !commaParts[0].contains(' ')) {
                        listOf(trimmed)
                    } else if (commaParts.size > 1 && commaParts.all { it.contains(' ') }) {
                        commaParts
                    } else {
                        listOf(trimmed)
                    }
                }
            }
            return segments.mapNotNull(::parse)
        }

        private val SURNAME_PARTICLES = setOf(
            "von", "van", "de", "del", "della", "da", "di", "du", "la", "le", "dos", "das", "ben", "bin", "al", "el",
        )
    }
}

enum class ReadingStatus {
    TO_READ,
    READING,
    COMPLETED,
}

enum class MetadataSource {
    USER,
    PDF_INFO,
    CROSSREF,
    ARXIV,
    OPENALEX,
    BIBTEX,
}

data class BibliographicMetadata(
    val documentId: DocumentId,
    val displayTitle: String? = null,
    val authors: List<AuthorName> = emptyList(),
    val publicationYear: Int? = null,
    val venue: String? = null,
    val volume: String? = null,
    val issue: String? = null,
    val pages: String? = null,
    val doi: String? = null,
    val arxivId: String? = null,
    val isbn: String? = null,
    val citekey: String? = null,
    val abstractText: String? = null,
    val readingStatus: ReadingStatus = ReadingStatus.TO_READ,
    val pinned: Boolean = false,
    val domainHint: String? = null,
    val metadataSource: MetadataSource = MetadataSource.PDF_INFO,
    val updatedAt: Long = 0L,
) {
    fun effectiveTitle(fallbackTitle: String): String =
        displayTitle?.trim()?.takeIf { it.isNotEmpty() } ?: fallbackTitle

    fun effectiveCitekey(fallbackTitle: String): String {
        val explicit = citekey?.trim()?.removePrefix("@")?.takeIf { it.isNotEmpty() }
        if (explicit != null) return explicit
        return generateCitekey(authors, publicationYear, effectiveTitle(fallbackTitle))
    }

    fun authorsShortSummary(): String = when (authors.size) {
        0 -> ""
        1 -> authors[0].family
        2 -> "${authors[0].family} & ${authors[1].family}"
        else -> "${authors[0].family} et al."
    }

    companion object {
        private val STOP_WORDS = setOf(
            "a", "an", "the", "of", "on", "in", "to", "for", "and", "or", "with", "from", "by", "at", "as", "into",
            "via", "using", "towards", "toward", "study", "analysis",
        )

        fun generateCitekey(
            authors: List<AuthorName>,
            year: Int?,
            title: String,
        ): String {
            val authorSlug = authors.firstOrNull()?.family
                ?.let(::asciiSlug)
                ?.ifEmpty { null }
                ?: "doc"
            val yearSlug = year?.toString() ?: "nd"
            val titleWord = title
                .split(Regex("""[^A-Za-z0-9\p{L}]+"""))
                .map(::asciiSlug)
                .firstOrNull { it.length >= 2 && it !in STOP_WORDS }
                ?: title.split(Regex("""\s+""")).firstOrNull()?.let(::asciiSlug)?.ifEmpty { null }
                ?: "paper"
            return "$authorSlug$yearSlug$titleWord"
        }

        private fun asciiSlug(raw: String): String {
            val normalized = Normalizer.normalize(raw, Normalizer.Form.NFD)
                .replace(Regex("""\p{InCombiningDiacriticalMarks}+"""), "")
            return normalized.lowercase(Locale.ROOT).replace(Regex("""[^a-z0-9]"""), "")
        }
    }
}

data class LibraryShelf(
    val shelfId: String,
    val name: String,
    val description: String? = null,
    val colorArgb: Int? = null,
    val sortOrder: Int = 0,
    val createdAt: Long = 0L,
)

data class ReadingSessionRecord(
    val sessionId: String,
    val documentId: String,
    val startedAt: Long,
    val endedAt: Long,
    val durationMs: Long,
    val pagesRead: Int,
    val startPage: Int,
    val endPage: Int,
)

data class DocumentReadingStats(
    val documentId: String,
    val totalDurationMs: Long,
    val totalPagesRead: Int,
    val sessionCount: Int,
    val averageMsPerPage: Long?,
    val estimatedRemainingMs: Long?,
)

data class ExtractedIdentifiers(
    val doi: String? = null,
    val arxivId: String? = null,
    val isbn: String? = null,
    val suggestedTitle: String? = null,
    val suggestedAuthors: List<AuthorName> = emptyList(),
    val suggestedYear: Int? = null,
    val suggestedVenue: String? = null,
    val suggestedAbstract: String? = null,
) {
    val hasAnyIdentifier: Boolean get() = !doi.isNullOrBlank() || !arxivId.isNullOrBlank() || !isbn.isNullOrBlank()
}
