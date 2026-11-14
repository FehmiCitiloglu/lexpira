package com.lexpira.core.dictionary.extraction

import com.lexpira.core.document.ViewportTransform
import com.lexpira.core.input.HoverWordResolver
import com.lexpira.core.input.HoverWordResult

/**
 * Wires word targeting and context extraction into the hover-to-word pipeline
 * ([com.lexpira.core.input.HoverWordPipeline] owns hover ENTER/MOVE/EXIT decoding and
 * lifecycle-aware cancellation; this resolver only answers "what word is under this
 * screen position right now").
 *
 * Every failure path collapses to [HoverWordResult.None] — no popup rather than a
 * guessed word. The [ViewportTransform] and page index are read per lookup so a
 * scroll/zoom that lands mid-hover resolves against the CURRENT geometry.
 */
class HoverWordTargetingResolver(
    private val wordTargeter: WordTargeter,
    private val contextExtractor: ContextExtractor,
    private val transformProvider: () -> ViewportTransform,
    private val pageIndexProvider: () -> Int,
) : HoverWordResolver {

    override suspend fun resolve(viewportX: Float, viewportY: Float): HoverWordResult {
        val transform = transformProvider()
        val word = wordTargeter
            .targetAt(transform, pageIndexProvider(), viewportX, viewportY)
            .getOrNull()
            ?: return HoverWordResult.None
        val context = contextExtractor.extract(word).getOrNull()
            ?: return HoverWordResult.None
        val anchor = wordTargeter.viewportAnchor(transform, word)
        return HoverWordResult.Candidate(
            word = word.surfaceForm,
            sentence = context.sourceSentence,
            anchorX = anchor.x,
            anchorY = anchor.y,
            pageIndex = word.pageIndex, charStart = word.charStart, charEnd = word.charEnd, bounds = word.bounds,
        )
    }
}
