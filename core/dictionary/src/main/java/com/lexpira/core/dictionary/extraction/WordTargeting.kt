package com.lexpira.core.dictionary.extraction

import com.lexpira.core.common.AppResult
import com.lexpira.core.document.PageGeometryMapper
import com.lexpira.core.document.PagePoint
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.TextSelectionProvider
import com.lexpira.core.document.ViewportTransform
import com.lexpira.core.document.WordHit

/**
 * Word targeting: viewport (screen) coordinates → PDF page coordinates → a validated
 * word hit. This is the first half of the lookup pipeline (the second half is
 * [ContextExtractor]); together they turn a stylus hover or a tap into a
 * [com.lexpira.core.dictionary.domain.WordOccurrence].
 *
 * Targeting is deliberately conservative, following the same rule as
 * [com.lexpira.core.input.HoverWordPipeline]: when geometry cannot determine a word
 * reliably the resolver yields `null` (→ `HoverWordResult.None`, no popup) and the
 * caller must NOT guess.
 */

/**
 * A word the user pointed at, validated and ready for context extraction and lookup.
 * [surfaceForm] is the engine's source text for the word, preserved VERBATIM — never
 * trimmed, case-folded or normalized (normalization only happens at lookup time).
 * [charStart]/[charEnd] index into the page's extracted text
 * ([TextSelectionProvider.pageText]); [charEnd] is exclusive.
 */
data class TargetedWord(
    val pageIndex: Int,
    val surfaceForm: String,
    val charStart: Int,
    val charEnd: Int,
    /** Word bounds in PDF page points (origin at the page's top-left). */
    val bounds: PageRect,
    /** Sentence reported by the engine, when it already knew one. */
    val sentence: String?,
)

/**
 * Resolves the word under a screen position. Pure orchestration over the engine's
 * [PageGeometryMapper] and [TextSelectionProvider]; no state is kept between calls,
 * so a scroll/zoom change is picked up through the [ViewportTransform] the caller
 * passes per request.
 */
class WordTargeter(
    private val geometry: PageGeometryMapper,
    private val text: TextSelectionProvider,
) {

    /**
     * Word under the given viewport coordinates on [pageIndex], or `null` when the
     * position is outside the page or no word can be determined reliably.
     * Engine failures are propagated as [AppResult.Err], never swallowed.
     */
    suspend fun targetAt(
        transform: ViewportTransform,
        pageIndex: Int,
        viewportX: Float,
        viewportY: Float,
    ): AppResult<TargetedWord?> {
        val pagePoint = geometry.viewportToPage(transform, viewportX, viewportY)
            ?: return AppResult.ok(null)
        return when (val hit = text.wordAt(pageIndex, pagePoint.x, pagePoint.y)) {
            is AppResult.Err -> hit
            is AppResult.Ok -> AppResult.ok(validate(hit.value))
        }
    }

    /**
     * Popup anchor in viewport coordinates: the word's top center, so the popup opens
     * at the word rather than at the raw pointer position.
     */
    fun viewportAnchor(transform: ViewportTransform, word: TargetedWord): PagePoint =
        geometry.pageToViewport(
            transform,
            (word.bounds.left + word.bounds.right) / 2f,
            word.bounds.top,
        )

    companion object {
        /**
         * Validates an engine hit. Returns `null` for anything unreliable — blank or
         * punctuation-only "words", broken offsets, empty ranges. A silently wrong
         * target means a silently wrong dictionary lookup, so nothing is repaired here.
         */
        fun validate(hit: WordHit?): TargetedWord? {
            if (hit == null) return null
            if (hit.charStart < 0) return null
            if (hit.charEnd <= hit.charStart) return null
            if (hit.word.isBlank()) return null
            if (hit.word.none { it.isLetterOrDigit() }) return null
            return TargetedWord(
                pageIndex = hit.pageIndex,
                surfaceForm = hit.word,
                charStart = hit.charStart,
                charEnd = hit.charEnd,
                bounds = hit.bounds,
                sentence = hit.sentence?.trim()?.takeIf { it.isNotEmpty() },
            )
        }
    }
}