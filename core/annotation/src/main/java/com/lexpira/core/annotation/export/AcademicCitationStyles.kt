package com.lexpira.core.annotation.export

import com.lexpira.core.annotation.model.SourceReference
import com.lexpira.core.document.bibliography.AuthorName
import com.lexpira.core.document.bibliography.BibliographicMetadata

/**
 * Supported academic citation and PKM export styles.
 */
enum class CitationStyleId(val label: String) {
    DEFAULT("Plain"),
    APA7("APA 7"),
    IEEE("IEEE"),
    MLA9("MLA 9"),
    CHICAGO("Chicago"),
    HARVARD("Harvard"),
    VANCOUVER("Vancouver"),
    BIBTEX("BibTeX"),
    OBSIDIAN("Obsidian"),
}

object AcademicCitationStyles {
    val all: List<CitationStyleId> = CitationStyleId.entries

    fun byId(id: CitationStyleId): CitationStyle = when (id) {
        CitationStyleId.DEFAULT -> DefaultCitationStyle
        CitationStyleId.APA7 -> Apa7CitationStyle
        CitationStyleId.IEEE -> IeeeCitationStyle
        CitationStyleId.MLA9 -> Mla9CitationStyle
        CitationStyleId.CHICAGO -> ChicagoCitationStyle
        CitationStyleId.HARVARD -> HarvardCitationStyle
        CitationStyleId.VANCOUVER -> VancouverCitationStyle
        CitationStyleId.BIBTEX -> BibTeXCitationStyle
        CitationStyleId.OBSIDIAN -> ObsidianMarkdownStyle
    }

    /** Formats a standalone bibliography reference entry (no page/quote/note wrapper). */
    fun formatReference(
        documentId: String,
        fallbackTitle: String,
        bibliography: BibliographicMetadata?,
        styleId: CitationStyleId,
    ): String {
        val ref = SourceReference(
            documentId = com.lexpira.core.document.DocumentId(documentId),
            documentTitle = bibliography?.effectiveTitle(fallbackTitle) ?: fallbackTitle,
            originalFileName = null,
            pageIndex = 0,
            quote = "",
            documentRevision = 0,
            anchorId = null,
            sourceAuthor = bibliography?.authors?.firstOrNull()?.displayFull(),
            sourceMetadataUncertain = bibliography == null,
            bibliography = bibliography,
        )
        return when (styleId) {
            CitationStyleId.DEFAULT -> "[${ref.documentTitle}]"
            CitationStyleId.APA7 -> Apa7CitationStyle.formatEntry(ref)
            CitationStyleId.IEEE -> IeeeCitationStyle.formatEntry(ref)
            CitationStyleId.MLA9 -> Mla9CitationStyle.formatEntry(ref)
            CitationStyleId.CHICAGO -> ChicagoCitationStyle.formatEntry(ref)
            CitationStyleId.HARVARD -> HarvardCitationStyle.formatEntry(ref)
            CitationStyleId.VANCOUVER -> VancouverCitationStyle.formatEntry(ref)
            CitationStyleId.BIBTEX -> BibTeXCitationStyle.formatEntry(ref, includePageNote = false)
            CitationStyleId.OBSIDIAN -> ObsidianMarkdownStyle.format(ref, null)
        }
    }

    /** Deep-link URI that opens the exact document and 1-based page in Tomevo. */
    fun tomevoDeepLink(documentId: String, oneBasedPage: Int): String =
        "tomevo://doc/$documentId#page=${oneBasedPage.coerceAtLeast(1)}"
}

// ---- Shared bibliographic extraction helpers -----------------------------------

private data class ResolvedBib(
    val title: String,
    val authors: List<AuthorName>,
    val year: Int?,
    val venue: String?,
    val volume: String?,
    val issue: String?,
    val pages: String?,
    val doi: String?,
    val arxivId: String?,
    val isbn: String?,
    val citekey: String,
    val pageOneBased: Int,
)

private fun SourceReference.resolved(): ResolvedBib {
    val meta = bibliography
    val title = meta?.effectiveTitle(documentTitle) ?: documentTitle
    val authors = when {
        meta != null && meta.authors.isNotEmpty() -> meta.authors
        !sourceAuthor.isNullOrBlank() -> AuthorName.parseList(sourceAuthor)
        else -> emptyList()
    }
    val citekey = meta?.effectiveCitekey(documentTitle)
        ?: BibliographicMetadata.generateCitekey(authors, meta?.publicationYear, title)
    return ResolvedBib(
        title = title.trim(),
        authors = authors,
        year = meta?.publicationYear,
        venue = meta?.venue?.trim()?.takeIf { it.isNotEmpty() },
        volume = meta?.volume?.trim()?.takeIf { it.isNotEmpty() },
        issue = meta?.issue?.trim()?.takeIf { it.isNotEmpty() },
        pages = meta?.pages?.trim()?.takeIf { it.isNotEmpty() },
        doi = meta?.doi?.trim()?.takeIf { it.isNotEmpty() },
        arxivId = meta?.arxivId?.trim()?.takeIf { it.isNotEmpty() },
        isbn = meta?.isbn?.trim()?.takeIf { it.isNotEmpty() },
        citekey = citekey,
        pageOneBased = (pageIndex + 1).coerceAtLeast(1),
    )
}

private fun appendQuoteAndNote(
    out: StringBuilder,
    quote: String,
    pageOneBased: Int,
    noteBody: String?,
) {
    val cleanQuote = quote.replace("\n", " ").replace(Regex("""\s+"""), " ").trim()
    if (cleanQuote.isNotEmpty()) {
        out.append("\n\"")
        out.append(cleanQuote)
        out.append("\" (p. ")
        out.append(pageOneBased)
        out.append(")")
    }
    val cleanNote = noteBody?.trim()
    if (!cleanNote.isNullOrEmpty()) {
        out.append("\n\n")
        out.append(cleanNote)
    }
}

private fun ensurePeriod(text: String): String =
    if (text.endsWith('.') || text.endsWith('?') || text.endsWith('!')) text else "$text."

// ---- 1. APA 7th Edition --------------------------------------------------------

object Apa7CitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatEntry(ref))
        appendQuoteAndNote(this, ref.quote, ref.resolved().pageOneBased, noteBody)
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        val yearStr = b.year?.toString() ?: "n.d."
        val authorPart = when (b.authors.size) {
            0 -> "\"${b.title.take(40)}\""
            1 -> b.authors[0].family
            2 -> "${b.authors[0].family} & ${b.authors[1].family}"
            else -> "${b.authors[0].family} et al."
        }
        return "($authorPart, $yearStr, p. ${b.pageOneBased})"
    }

    fun formatEntry(ref: SourceReference): String {
        val b = ref.resolved()
        val parts = mutableListOf<String>()
        val authorStr = formatApaAuthors(b.authors)
        val yearStr = "(${b.year?.toString() ?: "n.d."})."
        if (authorStr.isNotEmpty()) {
            parts += authorStr
            parts += yearStr
            parts += ensurePeriod(b.title)
        } else {
            parts += ensurePeriod(b.title)
            parts += yearStr
        }
        if (b.venue != null) {
            val venuePart = buildString {
                append("*").append(b.venue).append("*")
                if (b.volume != null) {
                    append(", *").append(b.volume).append("*")
                    if (b.issue != null) append("(").append(b.issue).append(")")
                }
                if (b.pages != null) {
                    append(", ").append(b.pages)
                }
                append(".")
            }
            parts += venuePart
        }
        when {
            b.doi != null -> parts += "https://doi.org/${b.doi}"
            b.arxivId != null -> parts += "https://arxiv.org/abs/${b.arxivId}"
        }
        return parts.joinToString(" ")
    }

    private fun formatApaAuthors(authors: List<AuthorName>): String {
        if (authors.isEmpty()) return ""
        fun one(a: AuthorName): String {
            val init = a.initials(withPeriods = true, withSpaces = true)
            return if (init.isEmpty()) a.family else "${a.family}, $init"
        }
        return when {
            authors.size == 1 -> ensurePeriod(one(authors[0]))
            authors.size <= 20 -> {
                val initPart = authors.dropLast(1).joinToString(", ", transform = ::one)
                "$initPart, & ${ensurePeriod(one(authors.last()))}"
            }
            else -> {
                val first19 = authors.take(19).joinToString(", ", transform = ::one)
                "$first19, ... ${ensurePeriod(one(authors.last()))}"
            }
        }
    }
}

// ---- 2. IEEE -------------------------------------------------------------------

object IeeeCitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatEntry(ref))
        appendQuoteAndNote(this, ref.quote, ref.resolved().pageOneBased, noteBody)
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        return "[${b.citekey}, p. ${b.pageOneBased}]"
    }

    fun formatEntry(ref: SourceReference): String {
        val b = ref.resolved()
        val parts = mutableListOf<String>()
        val authorStr = formatIeeeAuthors(b.authors)
        if (authorStr.isNotEmpty()) parts += "$authorStr,"
        parts += "\"${b.title},\""
        if (b.venue != null) {
            val venueBits = mutableListOf("*${b.venue}*")
            b.volume?.let { venueBits += "vol. $it" }
            b.issue?.let { venueBits += "no. $it" }
            b.pages?.let { venueBits += "pp. $it" }
            b.year?.let { venueBits += it.toString() }
            parts += "${venueBits.joinToString(", ")}."
        } else {
            val tailBits = mutableListOf<String>()
            b.pages?.let { tailBits += "pp. $it" }
            b.year?.let { tailBits += it.toString() }
            if (tailBits.isNotEmpty()) parts += "${tailBits.joinToString(", ")}."
        }
        when {
            b.doi != null -> parts += "doi: ${b.doi}."
            b.arxivId != null -> parts += "arXiv:${b.arxivId}."
        }
        return parts.joinToString(" ")
    }

    private fun formatIeeeAuthors(authors: List<AuthorName>): String {
        if (authors.isEmpty()) return ""
        fun one(a: AuthorName): String {
            val init = a.initials(withPeriods = true, withSpaces = true)
            return if (init.isEmpty()) a.family else "$init ${a.family}"
        }
        return when {
            authors.size == 1 -> one(authors[0])
            authors.size == 2 -> "${one(authors[0])} and ${one(authors[1])}"
            authors.size <= 6 -> "${authors.dropLast(1).joinToString(", ", transform = ::one)}, and ${one(authors.last())}"
            else -> "${one(authors[0])} et al."
        }
    }
}

// ---- 3. MLA 9th Edition --------------------------------------------------------

object Mla9CitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatEntry(ref))
        appendQuoteAndNote(this, ref.quote, ref.resolved().pageOneBased, noteBody)
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        val authorPart = when (b.authors.size) {
            0 -> "\"${b.title.take(36)}\""
            1 -> b.authors[0].family
            2 -> "${b.authors[0].family} and ${b.authors[1].family}"
            else -> "${b.authors[0].family} et al."
        }
        return "($authorPart ${b.pageOneBased})"
    }

    fun formatEntry(ref: SourceReference): String {
        val b = ref.resolved()
        val parts = mutableListOf<String>()
        val authorStr = formatMlaAuthors(b.authors)
        if (authorStr.isNotEmpty()) parts += ensurePeriod(authorStr)
        parts += "\"${ensurePeriod(b.title)}\""

        val containerBits = mutableListOf<String>()
        b.venue?.let { containerBits += "*$it*" }
        b.volume?.let { containerBits += "vol. $it" }
        b.issue?.let { containerBits += "no. $it" }
        b.year?.let { containerBits += it.toString() }
        b.pages?.let { containerBits += "pp. $it" }
        when {
            b.doi != null -> containerBits += "https://doi.org/${b.doi}"
            b.arxivId != null -> containerBits += "https://arxiv.org/abs/${b.arxivId}"
        }
        if (containerBits.isNotEmpty()) {
            parts += ensurePeriod(containerBits.joinToString(", "))
        }
        return parts.joinToString(" ")
    }

    private fun formatMlaAuthors(authors: List<AuthorName>): String = when (authors.size) {
        0 -> ""
        1 -> authors[0].displayLastFirst()
        2 -> "${authors[0].displayLastFirst()}, and ${authors[1].displayFull()}"
        else -> "${authors[0].displayLastFirst()}, et al"
    }
}

// ---- 4. Chicago (Author-Date) --------------------------------------------------

object ChicagoCitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatEntry(ref))
        appendQuoteAndNote(this, ref.quote, ref.resolved().pageOneBased, noteBody)
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        val yearStr = b.year?.toString() ?: "n.d."
        val authorPart = when (b.authors.size) {
            0 -> "\"${b.title.take(36)}\""
            1 -> b.authors[0].family
            2 -> "${b.authors[0].family} and ${b.authors[1].family}"
            else -> "${b.authors[0].family} et al."
        }
        return "($authorPart $yearStr, ${b.pageOneBased})"
    }

    fun formatEntry(ref: SourceReference): String {
        val b = ref.resolved()
        val parts = mutableListOf<String>()
        val authorStr = formatChicagoAuthors(b.authors)
        if (authorStr.isNotEmpty()) parts += ensurePeriod(authorStr)
        b.year?.let { parts += "$it." }
        parts += "\"${ensurePeriod(b.title)}\""
        if (b.venue != null) {
            val venueLine = buildString {
                append("*").append(b.venue).append("*")
                if (b.volume != null) append(" ").append(b.volume)
                if (b.issue != null) append(", no. ").append(b.issue)
                if (b.pages != null) append(": ").append(b.pages)
                append(".")
            }
            parts += venueLine
        }
        when {
            b.doi != null -> parts += "https://doi.org/${b.doi}."
            b.arxivId != null -> parts += "https://arxiv.org/abs/${b.arxivId}."
        }
        return parts.joinToString(" ")
    }

    private fun formatChicagoAuthors(authors: List<AuthorName>): String = when (authors.size) {
        0 -> ""
        1 -> authors[0].displayLastFirst()
        2 -> "${authors[0].displayLastFirst()}, and ${authors[1].displayFull()}"
        else -> {
            val first = authors[0].displayLastFirst()
            val middle = authors.subList(1, authors.lastIndex).joinToString(", ") { it.displayFull() }
            val last = authors.last().displayFull()
            if (middle.isEmpty()) "$first, and $last" else "$first, $middle, and $last"
        }
    }
}

// ---- 5. Harvard ----------------------------------------------------------------

object HarvardCitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatEntry(ref))
        appendQuoteAndNote(this, ref.quote, ref.resolved().pageOneBased, noteBody)
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        val yearStr = b.year?.toString() ?: "n.d."
        val authorPart = when (b.authors.size) {
            0 -> b.title.take(36)
            1 -> b.authors[0].family
            2 -> "${b.authors[0].family} and ${b.authors[1].family}"
            else -> "${b.authors[0].family} et al."
        }
        return "($authorPart, $yearStr, p. ${b.pageOneBased})"
    }

    fun formatEntry(ref: SourceReference): String {
        val b = ref.resolved()
        val parts = mutableListOf<String>()
        val authorStr = formatHarvardAuthors(b.authors)
        if (authorStr.isNotEmpty()) parts += authorStr
        parts += "(${b.year?.toString() ?: "n.d."})"
        parts += "'${b.title}',"
        if (b.venue != null) {
            val venueLine = buildString {
                append("*").append(b.venue).append("*")
                if (b.volume != null) {
                    append(", ").append(b.volume)
                    if (b.issue != null) append("(").append(b.issue).append(")")
                }
                if (b.pages != null) append(", pp. ").append(b.pages)
                append(".")
            }
            parts += venueLine
        } else {
            parts[parts.lastIndex] = "'${b.title}'."
        }
        when {
            b.doi != null -> parts += "doi: ${b.doi}."
            b.arxivId != null -> parts += "Available at: https://arxiv.org/abs/${b.arxivId}."
        }
        return parts.joinToString(" ")
    }

    private fun formatHarvardAuthors(authors: List<AuthorName>): String {
        if (authors.isEmpty()) return ""
        fun one(a: AuthorName): String {
            val init = a.initials(withPeriods = true, withSpaces = false)
            return if (init.isEmpty()) a.family else "${a.family}, $init"
        }
        return when {
            authors.size == 1 -> one(authors[0])
            authors.size == 2 -> "${one(authors[0])} and ${one(authors[1])}"
            authors.size == 3 -> "${one(authors[0])}, ${one(authors[1])} and ${one(authors[2])}"
            else -> "${one(authors[0])} et al."
        }
    }
}

// ---- 6. Vancouver --------------------------------------------------------------

object VancouverCitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatEntry(ref))
        appendQuoteAndNote(this, ref.quote, ref.resolved().pageOneBased, noteBody)
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        val authorPart = b.authors.firstOrNull()?.family ?: b.title.take(32)
        val yearPart = b.year?.let { " $it" }.orEmpty()
        return "($authorPart$yearPart, p. ${b.pageOneBased})"
    }

    fun formatEntry(ref: SourceReference): String {
        val b = ref.resolved()
        val parts = mutableListOf<String>()
        val authorStr = formatVancouverAuthors(b.authors)
        if (authorStr.isNotEmpty()) parts += ensurePeriod(authorStr)
        parts += ensurePeriod(b.title)
        if (b.venue != null) {
            val tail = buildString {
                append(ensurePeriod(b.venue))
                val metaBits = buildString {
                    b.year?.let { append(it) }
                    if (b.volume != null) {
                        if (isNotEmpty()) append(";")
                        append(b.volume)
                        if (b.issue != null) append("(").append(b.issue).append(")")
                    }
                    if (b.pages != null) {
                        if (isNotEmpty()) append(":")
                        append(b.pages)
                    }
                }
                if (metaBits.isNotEmpty()) {
                    append(" ").append(metaBits).append(".")
                }
            }
            parts += tail
        } else if (b.year != null) {
            parts += "${b.year}."
        }
        when {
            b.doi != null -> parts += "doi:${b.doi}."
            b.arxivId != null -> parts += "arXiv:${b.arxivId}."
        }
        return parts.joinToString(" ")
    }

    private fun formatVancouverAuthors(authors: List<AuthorName>): String {
        if (authors.isEmpty()) return ""
        fun one(a: AuthorName): String {
            val init = a.initials(withPeriods = false, withSpaces = false)
            return if (init.isEmpty()) a.family else "${a.family} $init"
        }
        return if (authors.size <= 6) {
            authors.joinToString(", ", transform = ::one)
        } else {
            "${authors.take(6).joinToString(", ", transform = ::one)}, et al"
        }
    }
}

// ---- 7. BibTeX -----------------------------------------------------------------

object BibTeXCitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatEntry(ref, includePageNote = true))
        val cleanQuote = ref.quote.replace("\n", " ").trim()
        if (cleanQuote.isNotEmpty()) {
            append("\n% Quote (p. ").append(ref.resolved().pageOneBased).append("): ").append(cleanQuote)
        }
        noteBody?.trim()?.takeIf { it.isNotEmpty() }?.let { body ->
            body.lineSequence().forEach { line ->
                append("\n% ").append(line)
            }
        }
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        return "\\cite[p.~${b.pageOneBased}]{${b.citekey}}"
    }

    private val CONFERENCE_VENUE_REGEX = Regex(
        """\b(proceedings|proc\.|conference|conf\.|symposium|workshop|neurips|nips|icml|iclr|cvpr|iccv|eccv|acl|emnlp|naacl|kdd|sigir|chi|aaai|ijcai)\b""",
        RegexOption.IGNORE_CASE,
    )

    fun formatEntry(ref: SourceReference, includePageNote: Boolean = true): String {
        val b = ref.resolved()
        val entryType = when {
            b.isbn != null -> "book"
            b.venue != null && CONFERENCE_VENUE_REGEX.containsMatchIn(b.venue) -> "inproceedings"
            b.venue != null || b.doi != null -> "article"
            else -> "misc"
        }
        val lines = mutableListOf<String>()
        lines += "@$entryType{${b.citekey},"
        if (b.authors.isNotEmpty()) {
            lines += "  author = {${b.authors.joinToString(" and ") { it.displayLastFirst() }}},"
        }
        lines += "  title = {${b.title}},"
        b.year?.let { lines += "  year = {$it}," }
        b.venue?.let {
            val field = when (entryType) {
                "inproceedings" -> "booktitle"
                "book" -> "publisher"
                else -> "journal"
            }
            lines += "  $field = {$it},"
        }
        b.volume?.let { lines += "  volume = {$it}," }
        b.issue?.let { lines += "  number = {$it}," }
        b.pages?.let { lines += "  pages = {$it}," }
        b.doi?.let { lines += "  doi = {$it}," }
        b.arxivId?.let {
            lines += "  eprint = {$it},"
            lines += "  archivePrefix = {arXiv},"
        }
        b.isbn?.let { lines += "  isbn = {$it}," }
        if (includePageNote) {
            lines += "  note = {Cited p. ${b.pageOneBased}},"
        }
        if (lines.size > 1) {
            lines[lines.lastIndex] = lines.last().removeSuffix(",")
        }
        lines += "}"
        return lines.joinToString("\n")
    }
}

// ---- 8. Obsidian / Logseq Markdown ---------------------------------------------

object ObsidianMarkdownStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String {
        val b = ref.resolved()
        val deepLink = AcademicCitationStyles.tomevoDeepLink(ref.documentId.value, b.pageOneBased)
        return buildString {
            appendLine("---")
            appendLine("title: \"${escapeYaml(b.title)}\"")
            appendLine("citekey: \"${escapeYaml(b.citekey)}\"")
            if (b.authors.isNotEmpty()) {
                appendLine("authors:")
                b.authors.forEach { author ->
                    appendLine("  - \"${escapeYaml(author.displayFull())}\"")
                }
            }
            b.year?.let { appendLine("year: $it") }
            b.venue?.let { appendLine("venue: \"${escapeYaml(it)}\"") }
            b.doi?.let { appendLine("doi: \"${escapeYaml(it)}\"") }
            b.arxivId?.let { appendLine("arxiv: \"${escapeYaml(it)}\"") }
            appendLine("page: ${b.pageOneBased}")
            appendLine("source: \"$deepLink\"")
            if (ref.tags.isNotEmpty()) {
                appendLine("tags:")
                ref.tags.forEach { tag ->
                    appendLine("  - ${tag.trim().replace(' ', '-')}")
                }
            }
            appendLine("---")
            appendLine()
            appendLine("# [[${b.title}]]")
            appendLine()
            appendLine("- Reference: [[${b.citekey}]] · [Open in Tomevo (p. ${b.pageOneBased})]($deepLink)")
            val cleanQuote = ref.quote.replace("\n", " ").replace(Regex("""\s+"""), " ").trim()
            if (cleanQuote.isNotEmpty()) {
                appendLine()
                appendLine("> $cleanQuote")
            }
            noteBody?.trim()?.takeIf { it.isNotEmpty() }?.let { body ->
                appendLine()
                appendLine(body)
            }
        }.trimEnd()
    }

    override fun formatShort(ref: SourceReference): String {
        val b = ref.resolved()
        val deepLink = AcademicCitationStyles.tomevoDeepLink(ref.documentId.value, b.pageOneBased)
        return "[[${b.title}]] ([p. ${b.pageOneBased}]($deepLink))"
    }

    private fun escapeYaml(value: String): String =
        value.replace("\\", "\\\\").replace("\"", "\\\"").replace("\n", " ")
}
