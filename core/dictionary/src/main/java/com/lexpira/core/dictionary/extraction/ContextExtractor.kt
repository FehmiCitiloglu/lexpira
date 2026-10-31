package com.lexpira.core.dictionary.extraction

import com.lexpira.core.common.AppResult
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.document.TextSelectionProvider
import com.lexpira.core.dictionary.domain.WordOccurrence

/**
 * Context extraction: the sentence and paragraph window around a [TargetedWord],
 * plus the prefix/suffix windows the Phase 3 anchor machinery needs for
 * disambiguation. All windows are taken from the page's extracted text and are
 * clipped to it — context is never invented across page or document boundaries.
 */

/**
 * Everything the lookup/AI layers may read about where a word sits.
 * [sourceSentence] is the smallest readable unit (never blank); [paragraphContext]
 * is a window of at most [WordOccurrence.PARAGRAPH_CONTEXT_CHARS] characters around
 * the sentence; [prefixText]/[suffixText] are windows of at most
 * [DocumentTextAnchor.CONTEXT_CHARS] characters on each side of the word.
 */
data class OccurrenceContext(
    val sourceSentence: String,
    val paragraphContext: String?,
    val prefixText: String,
    val suffixText: String,
)

/**
 * Extracts [OccurrenceContext] for a targeted word. Sentence resolution order:
 * the engine's own [TargetedWord.sentence], then
 * [TextSelectionProvider.sentenceContaining], then deterministic local sentence
 * boundary scanning of the page text, and finally the surface form itself (a word
 * alone is still a truthful "sentence"; a fabricated one would not be).
 */
class ContextExtractor(
    private val text: TextSelectionProvider,
) {

    /** Fetches the page text and extracts context for [word]. */
    suspend fun extract(word: TargetedWord): AppResult<OccurrenceContext> {
        val pageResult = text.pageText(word.pageIndex)
        val pageText = when (pageResult) {
            is AppResult.Ok -> pageResult.value
            is AppResult.Err -> return pageResult
        }
        var sentence = word.sentence
        if (sentence == null) {
            val found = text.sentenceContaining(word.pageIndex, word.charStart)
            sentence = when (found) {
                is AppResult.Ok -> found.value?.trim()?.takeIf { it.isNotEmpty() }
                is AppResult.Err -> return found
            }
        }
        return AppResult.ok(extractFrom(pageText, word, sentence))
    }

    /**
     * Pure extraction over an already-fetched page text. [engineSentence] is used
     * when non-blank; otherwise the sentence is recovered from [pageText].
     */
    fun extractFrom(
        pageText: String,
        word: TargetedWord,
        engineSentence: String? = word.sentence,
    ): OccurrenceContext {
        val range = usableRange(pageText, word)
        val sentenceFromPage = range?.let { TextWindows.sentenceAt(pageText, it.first, it.second) }
        val sourceSentence = engineSentence?.trim()?.takeIf { it.isNotEmpty() }
            ?: sentenceFromPage?.takeIf { it.isNotEmpty() }
            ?: word.surfaceForm

        val paragraphContext = range?.let { wordRange ->
            val sentenceRange = TextWindows.rangeOfSentence(pageText, wordRange.first, wordRange.second)
            TextWindows.windowAround(
                pageText,
                sentenceRange.first,
                sentenceRange.second,
                WordOccurrence.PARAGRAPH_CONTEXT_CHARS,
            ) ?: TextWindows.windowAround(
                pageText,
                wordRange.first,
                wordRange.second,
                WordOccurrence.PARAGRAPH_CONTEXT_CHARS,
            )
        }

        val prefixText = range?.let {
            pageText.substring((it.first - DocumentTextAnchor.CONTEXT_CHARS).coerceAtLeast(0), it.first)
        } ?: ""
        val suffixText = range?.let {
            pageText.substring(it.second, (it.second + DocumentTextAnchor.CONTEXT_CHARS).coerceAtMost(pageText.length))
        } ?: ""

        return OccurrenceContext(
            sourceSentence = sourceSentence,
            paragraphContext = paragraphContext,
            prefixText = prefixText,
            suffixText = suffixText,
        )
    }

    /** The word's character range within [pageText], or null when it does not fit. */
    private fun usableRange(pageText: String, word: TargetedWord): Pair<Int, Int>? {
        if (word.charStart < 0) return null
        if (word.charEnd <= word.charStart) return null
        if (word.charEnd > pageText.length) return null
        return word.charStart to word.charEnd
    }
}

/**
 * Deterministic text windowing over an extracted page's text. Pure functions shared
 * by the context extractor and its tests; no locale-dependent casing, no regex.
 */
object TextWindows {

    /** Characters that can terminate a sentence (also hard line breaks). */
    private const val TERMINATORS = ".!?\u2026"

    /** Quotes/brackets a terminator may be followed by inside the same sentence. */
    private fun isClosingPunctuation(c: Char): Boolean =
        c == '"' || c == '\'' || c == '\u2019' || c == ')' || c == ']'

    /** True when a sentence ends at [index] (the terminator is part of the sentence). */
    fun isSentenceBoundary(text: String, index: Int): Boolean {
        val c = text[index]
        return when {
            c == '\n' || c == '\r' -> true
            c in TERMINATORS -> {
                val next = text.getOrNull(index + 1)
                next == null || next.isWhitespace() || isClosingPunctuation(next)
            }
            else -> false
        }
    }

    /**
     * The sentence containing [charStart] (exclusive [charEnd]), as a trimmed string.
     * Empty string when [text] is blank around the position.
     */
    fun sentenceAt(text: String, charStart: Int, charEnd: Int): String {
        val range = rangeOfSentence(text, charStart, charEnd)
        return text.substring(range.first, range.second).trim()
    }

    /**
     * `start until end`-style pair delimiting the sentence containing the given
     * range; end is exclusive. Clamped to [text]; a blank text yields `0 to 0`.
     */
    fun rangeOfSentence(text: String, charStart: Int, charEnd: Int): Pair<Int, Int> {
        if (text.isEmpty()) return 0 to 0
        val from = charStart.coerceIn(0, text.length)
        val to = charEnd.coerceIn(from, text.length)

        var left = 0
        for (i in (from - 1) downTo 0) {
            if (isSentenceBoundary(text, i)) {
                left = i + 1
                break
            }
        }
        while (left < from && text[left].isWhitespace()) left++

        var right = text.length
        for (i in to until text.length) {
            if (isSentenceBoundary(text, i)) {
                right = i + 1
                break
            }
        }
        return left to right
    }

    /**
     * A window of at most [maxChars] characters around `[start, end)`, grown
     * alternately left/right and clipped to the text. Returns null when the text is
     * blank, the range is empty, or the window would be empty after trimming.
     */
    fun windowAround(text: String, start: Int, end: Int, maxChars: Int): String? {
        if (text.isBlank() || maxChars <= 0) return null
        var from = start.coerceIn(0, text.length)
        var to = end.coerceIn(from, text.length)
        if (to == from) return null

        // A range larger than the budget is shrunk around its own middle first.
        if (to - from > maxChars) {
            val mid = from + (to - from) / 2
            from = (mid - maxChars / 2).coerceAtLeast(0)
            to = (from + maxChars).coerceAtMost(text.length)
            from = (to - maxChars).coerceAtLeast(0)
        }

        var left = from
        var right = to
        var expandLeft = true
        while (right - left < maxChars && (left > 0 || right < text.length)) {
            when {
                expandLeft && left > 0 -> left--
                right < text.length -> right++
                left > 0 -> left--
            }
            expandLeft = !expandLeft
        }
        return text.substring(left, right).trim().takeIf { it.isNotEmpty() }
    }
}