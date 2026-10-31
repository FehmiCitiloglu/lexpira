package com.lexpira.core.annotation.export

import com.lexpira.core.annotation.model.SourceReference

/**
 * Citation output for the "copy citation" action.
 *
 * IMPORTANT: this is deliberately NOT APA, MLA or Chicago compliant — it is a stable
 * plain-text source reference. The [CitationStyle] interface exists so real style
 * formatters can be added later without touching call sites.
 */
interface CitationStyle {
    fun format(ref: SourceReference, noteBody: String?): String
    fun formatShort(ref: SourceReference): String
}

/** The built-in plain-text style: `[Document title, p. N]` + quote + note. */
object DefaultCitationStyle : CitationStyle {

    override fun format(ref: SourceReference, noteBody: String?): String = buildString {
        append(formatShort(ref))
        if (ref.quote.isNotBlank()) {
            append("\n")
            append("\"")
            append(ref.quote.replace("\n", " "))
            append("\"")
        }
        if (!noteBody.isNullOrBlank()) {
            append("\n\n")
            append("Research note:")
            append("\n")
            append(noteBody)
        }
    }

    /** Human page numbers: stored page indexes are 0-based, citations show 1-based. */
    override fun formatShort(ref: SourceReference): String =
        "[${ref.documentTitle}, p. ${ref.pageIndex + 1}]"
}

/** Default entry point; swap [style] when real style formatters land (Phase 5+). */
object CitationFormatter {
    fun formatCitation(ref: SourceReference, noteBody: String?, style: CitationStyle = DefaultCitationStyle): String =
        style.format(ref, noteBody)

    fun formatShort(ref: SourceReference, style: CitationStyle = DefaultCitationStyle): String =
        style.formatShort(ref)
}