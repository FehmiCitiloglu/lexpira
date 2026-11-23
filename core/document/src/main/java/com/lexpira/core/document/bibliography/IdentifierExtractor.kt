package com.lexpira.core.document.bibliography

import com.lexpira.core.document.PdfCatalogMetadata
import java.util.Locale

/**
 * 100% offline identifier and bibliographic cue extractor.
 *
 * Inspects PDF `/Info` + XMP metadata (from `PdfCatalogParser`) and the first 2 pages
 * of extracted PDF text to discover DOI, arXiv ID, ISBN, title, authors, and year
 * without any network access.
 */
object IdentifierExtractor {

    private val DOI_REGEX = Regex(
        """(?i)(?:doi\s*[:=]\s*|https?://(?:dx\.)?doi\.org/)?(10\.\d{4,9}/[^\s"'<>\]\}]+)""",
    )

    private val ARXIV_MODERN_REGEX = Regex(
        """(?i)(?:arXiv\s*[:\s]\s*|arxiv\.org/(?:abs|pdf)/)(\d{4}\.\d{4,5}(?:v\d+)?)""",
    )

    private val ARXIV_LEGACY_REGEX = Regex(
        """(?i)(?:arXiv\s*[:\s]\s*|arxiv\.org/(?:abs|pdf)/)([a-z-]+(?:\.[A-Z]{2})?/\d{7}(?:v\d+)?)""",
    )

    private val ISBN_LABELED_REGEX = Regex(
        """(?i)ISBN(?:-1[03])?\s*[:#]?\s*([0-9Xx][0-9Xx\-\s]{8,20}[0-9Xx])""",
    )

    private val ISBN_13_UNLABELED_REGEX = Regex(
        """(?<!\d)(97[89][-\s]?(?:\d[-\s]?){9}\d)(?!\d)""",
    )

    private val YEAR_REGEX = Regex("""\b(19\d{2}|20\d{2})\b""")

    fun extract(
        firstPagesText: List<String>,
        catalogMetadata: PdfCatalogMetadata? = null,
    ): ExtractedIdentifiers {
        val xmp = catalogMetadata?.xmpRaw.orEmpty()
        val infoCorpus = listOfNotNull(
            catalogMetadata?.title,
            catalogMetadata?.subject,
            catalogMetadata?.keywords,
            catalogMetadata?.author,
        ).joinToString("\n")
        val pagesCorpus = firstPagesText.take(2).joinToString("\n\n")

        val doi = extractDoiFromXmp(xmp)
            ?: extractDoi(infoCorpus)
            ?: extractDoi(pagesCorpus)

        val arxivId = extractArxiv(xmp)
            ?: extractArxiv(infoCorpus)
            ?: extractArxiv(pagesCorpus)

        val isbn = extractIsbn(xmp)
            ?: extractIsbn(infoCorpus)
            ?: extractIsbn(pagesCorpus)

        val title = extractXmpTag(xmp, "dc:title")?.takeIf { isUsefulTitle(it) }
            ?: catalogMetadata?.title?.trim()?.takeIf { isUsefulTitle(it) }

        val xmpAuthors = extractXmpAuthors(xmp)
        val infoAuthors = catalogMetadata?.author?.let(AuthorName::parseList).orEmpty()
        val authors = if (xmpAuthors.isNotEmpty()) xmpAuthors else infoAuthors

        val year = extractYearFromXmp(xmp)
            ?: inferYearFromArxiv(arxivId)
            ?: extractYearFromText(pagesCorpus)

        val venue = extractXmpTag(xmp, "prism:publicationName")
            ?: extractXmpTag(xmp, "prism:journal")

        val abstractText = extractXmpTag(xmp, "dc:description")

        return ExtractedIdentifiers(
            doi = doi,
            arxivId = arxivId,
            isbn = isbn,
            suggestedTitle = title,
            suggestedAuthors = authors,
            suggestedYear = year,
            suggestedVenue = venue,
            suggestedAbstract = abstractText,
        )
    }

    fun extractDoi(text: String): String? {
        if (text.isBlank()) return null
        val match = DOI_REGEX.find(text) ?: return null
        return cleanDoi(match.groupValues[1])
    }

    fun extractArxiv(text: String): String? {
        if (text.isBlank()) return null
        ARXIV_MODERN_REGEX.find(text)?.let { m ->
            return m.groupValues[1].trim().trimEnd('.', ',', ';', ')')
        }
        ARXIV_LEGACY_REGEX.find(text)?.let { m ->
            return m.groupValues[1].trim().trimEnd('.', ',', ';', ')')
        }
        return null
    }

    fun extractIsbn(text: String): String? {
        if (text.isBlank()) return null
        for (match in ISBN_LABELED_REGEX.findAll(text)) {
            val normalized = normalizeAndValidateIsbn(match.groupValues[1])
            if (normalized != null) return normalized
        }
        for (match in ISBN_13_UNLABELED_REGEX.findAll(text)) {
            val normalized = normalizeAndValidateIsbn(match.groupValues[1])
            if (normalized != null) return normalized
        }
        return null
    }

    fun cleanDoi(raw: String): String? {
        var s = raw.trim()
            .removePrefix("https://doi.org/")
            .removePrefix("http://doi.org/")
            .removePrefix("https://dx.doi.org/")
            .removePrefix("http://dx.doi.org/")
            .removePrefix("doi:")
            .removePrefix("DOI:")
            .trim()
        while (s.isNotEmpty() && s.last() in charArrayOf('.', ',', ';', ':', ']', '}', '"', '\'')) {
            s = s.dropLast(1)
        }
        // Strip unmatched trailing ')' while preserving balanced parens in valid DOIs like S0140-6736(19)31146-8
        while (s.endsWith(')') && s.count { it == ')' } > s.count { it == '(' }) {
            s = s.dropLast(1)
        }
        return s.takeIf { it.startsWith("10.") && it.contains('/') && it.length >= 7 }
    }

    fun normalizeAndValidateIsbn(raw: String): String? {
        val digits = raw.uppercase(Locale.ROOT).replace(Regex("""[^0-9X]"""), "")
        return when (digits.length) {
            13 -> if (isValidIsbn13(digits)) digits else null
            10 -> if (isValidIsbn10(digits)) digits else null
            else -> null
        }
    }

    internal fun isValidIsbn13(digits: String): Boolean {
        if (digits.length != 13 || !digits.all { it.isDigit() }) return false
        if (!digits.startsWith("978") && !digits.startsWith("979")) return false
        var sum = 0
        for (i in 0 until 12) {
            val d = digits[i] - '0'
            sum += if (i % 2 == 0) d else d * 3
        }
        val check = (10 - (sum % 10)) % 10
        return check == (digits[12] - '0')
    }

    internal fun isValidIsbn10(digits: String): Boolean {
        if (digits.length != 10) return false
        var sum = 0
        for (i in 0 until 9) {
            if (!digits[i].isDigit()) return false
            sum += (digits[i] - '0') * (10 - i)
        }
        val last = when (digits[9]) {
            'X' -> 10
            in '0'..'9' -> digits[9] - '0'
            else -> return false
        }
        sum += last
        return sum % 11 == 0
    }

    private fun extractDoiFromXmp(xmp: String): String? {
        if (xmp.isBlank()) return null
        val tags = listOf("prism:doi", "pdfx:doi", "dc:identifier")
        for (tag in tags) {
            val value = extractXmpTag(xmp, tag) ?: continue
            extractDoi(value)?.let { return it }
        }
        // Also check attribute form: prism:doi="10.xxxx/..."
        val attrRegex = Regex("""(?i)(?:prism|pdfx):doi\s*=\s*["']([^"']+)["']""")
        attrRegex.find(xmp)?.let { m ->
            cleanDoi(m.groupValues[1])?.let { return it }
        }
        return extractDoi(xmp)
    }

    private fun extractXmpAuthors(xmp: String): List<AuthorName> {
        if (xmp.isBlank()) return emptyList()
        val creatorBlock = Regex("""(?is)<dc:creator\b[^>]*>(.*?)</dc:creator>""").find(xmp)?.groupValues?.get(1)
            ?: return emptyList()
        val items = Regex("""(?is)<rdf:li\b[^>]*>(.*?)</rdf:li>""")
            .findAll(creatorBlock)
            .map { unescapeXml(it.groupValues[1]).trim() }
            .filter { it.isNotEmpty() }
            .toList()
        if (items.isNotEmpty()) {
            return items.mapNotNull(AuthorName::parse)
        }
        return AuthorName.parseList(unescapeXml(stripXmlTags(creatorBlock)))
    }

    private fun extractXmpTag(xmp: String, tag: String): String? {
        if (xmp.isBlank()) return null
        val escapedTag = Regex.escape(tag)
        val block = Regex("""(?is)<$escapedTag\b[^>]*>(.*?)</$escapedTag>""").find(xmp)?.groupValues?.get(1)
            ?: return null
        val liMatch = Regex("""(?is)<rdf:li\b[^>]*>(.*?)</rdf:li>""").find(block)?.groupValues?.get(1)
        val raw = liMatch ?: stripXmlTags(block)
        return unescapeXml(raw).replace(Regex("""\s+"""), " ").trim().takeIf { it.isNotEmpty() }
    }

    private fun extractYearFromXmp(xmp: String): Int? {
        if (xmp.isBlank()) return null
        val tags = listOf("prism:coverDate", "dc:date", "xmp:CreateDate", "pdf:CreationDate")
        for (tag in tags) {
            val value = extractXmpTag(xmp, tag) ?: continue
            YEAR_REGEX.find(value)?.groupValues?.get(1)?.toIntOrNull()?.let { y ->
                if (y in 1900..2099) return y
            }
        }
        return null
    }

    private fun inferYearFromArxiv(arxivId: String?): Int? {
        val id = arxivId ?: return null
        val m = Regex("""^(\d{2})(\d{2})\.\d{4,5}""").find(id) ?: return null
        val yy = m.groupValues[1].toIntOrNull() ?: return null
        val mm = m.groupValues[2].toIntOrNull() ?: return null
        if (mm !in 1..12) return null
        return 2000 + yy
    }

    private fun extractYearFromText(text: String): Int? {
        if (text.isBlank()) return null
        // Look near top header or copyright notice first
        val header = text.take(1500)
        val years = YEAR_REGEX.findAll(header)
            .mapNotNull { it.groupValues[1].toIntOrNull() }
            .filter { it in 1950..2035 }
            .toList()
        return years.firstOrNull()
    }

    private fun isUsefulTitle(candidate: String): Boolean {
        if (candidate.length < 3) return false
        val lower = candidate.lowercase(Locale.ROOT)
        if (lower.endsWith(".pdf") || lower.endsWith(".dvi") || lower.endsWith(".tex")) return false
        if (lower.startsWith("microsoft word") || lower == "untitled" || lower == "document") return false
        return true
    }

    private fun stripXmlTags(input: String): String = input.replace(Regex("""<[^>]+>"""), " ")

    private fun unescapeXml(input: String): String = input
        .replace("&amp;", "&")
        .replace("&lt;", "<")
        .replace("&gt;", ">")
        .replace("&quot;", "\"")
        .replace("&apos;", "'")
}
