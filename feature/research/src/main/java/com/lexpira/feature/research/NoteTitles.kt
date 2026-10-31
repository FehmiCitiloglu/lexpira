package com.lexpira.feature.research

/**
 * Derives the display title of a research note from its body text.
 *
 * Rule (frozen, unit-tested): the title is the FIRST LINE of the body, trimmed of
 * surrounding whitespace, clipped to 80 characters; if clipping leaves a trailing
 * space it is trimmed again. A blank body — or a body whose first line is blank —
 * has no title (null). The title is recomputed from the body on every save; it is
 * never stored as an independently editable field.
 */
object NoteTitles {

    /** Maximum title length in characters. */
    const val MAX_TITLE_LENGTH: Int = 80

    /**
     * Returns the derived note title for [text], or null when there is nothing to
     * title the note with.
     *
     * @param maxLength clip length; defaults to [MAX_TITLE_LENGTH].
     */
    fun deriveTitle(text: String, maxLength: Int = MAX_TITLE_LENGTH): String? {
        require(maxLength > 0) { "maxLength must be positive" }
        val firstLine = text.lineSequence().firstOrNull()?.trim().orEmpty()
        if (firstLine.isEmpty()) return null
        val clipped = if (firstLine.length > maxLength) {
            firstLine.substring(0, maxLength).trimEnd()
        } else {
            firstLine
        }
        return clipped.ifEmpty { null }
    }
}

/**
 * Formats a 0-based internal page index for display.
 *
 * Pages are 0-based everywhere in the domain (`DocumentTextAnchor.startPageIndex`,
 * `SourceReference.pageIndex`, navigation callbacks) but users count from 1, so the
 * UI always renders `p. N+1`.
 */
fun displayPage(pageIndex: Int): String = "p. ${pageIndex + 1}"