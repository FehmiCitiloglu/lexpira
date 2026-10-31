package com.lexpira.feature.research

/**
 * A run of snippet text that is either a search match or ordinary context.
 *
 * @property text the raw text of this run (taken verbatim from the snippet).
 * @property isMatch true when the run falls inside a match range and should be
 * highlighted.
 */
data class SnippetSegment(
    val text: String,
    val isMatch: Boolean,
)

/**
 * Pure helper for rendering [com.lexpira.core.annotation.model.SearchResult]
 * snippets with their match ranges highlighted. The Compose layer turns the
 * resulting segments into an `AnnotatedString`; no Compose types here so the
 * logic is unit-testable on a plain JVM.
 */
object SnippetHighlight {

    /**
     * Normalizes raw [ranges] against [snippet]: clamps them into the snippet,
     * drops empty or wholly out-of-bounds ranges, sorts them and merges ranges
     * that overlap or touch. [IntRange] endpoints are inclusive, matching the
     * `SearchResult.matchRanges` contract.
     */
    fun normalizeRanges(snippet: String, ranges: List<IntRange>): List<IntRange> {
        if (snippet.isEmpty()) return emptyList()
        val last = snippet.lastIndex
        val clamped = ranges.mapNotNull { r ->
            val start = r.first.coerceIn(0, last)
            val end = r.last.coerceIn(0, last)
            if (start > end) null else start..end
        }.sortedWith(compareBy({ it.first }, { it.last }))

        val merged = mutableListOf<IntRange>()
        for (range in clamped) {
            val previous = merged.lastOrNull()
            if (previous != null && range.first <= previous.last + 1) {
                merged[merged.lastIndex] = previous.first..maxOf(previous.last, range.last)
            } else {
                merged.add(range)
            }
        }
        return merged
    }

    /**
     * Splits [snippet] into ordered [SnippetSegment]s covering the whole snippet,
     * with match runs (per [normalizeRanges]) flagged. An empty snippet yields no
     * segments.
     */
    fun segments(snippet: String, ranges: List<IntRange>): List<SnippetSegment> {
        if (snippet.isEmpty()) return emptyList()
        val result = mutableListOf<SnippetSegment>()
        var cursor = 0
        for (range in normalizeRanges(snippet, ranges)) {
            if (range.first > cursor) {
                result.add(SnippetSegment(snippet.substring(cursor, range.first), isMatch = false))
            }
            result.add(SnippetSegment(snippet.substring(range.first, range.last + 1), isMatch = true))
            cursor = range.last + 1
        }
        if (cursor < snippet.length) {
            result.add(SnippetSegment(snippet.substring(cursor), isMatch = false))
        }
        return result
    }
}