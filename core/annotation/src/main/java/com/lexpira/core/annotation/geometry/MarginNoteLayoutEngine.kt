package com.lexpira.core.annotation.geometry

import kotlin.math.abs

/**
 * Layout engine for academic margin-note cards rendered beside a PDF page.
 *
 * The engine is pure Kotlin (no Android imports) and fully deterministic: the same
 * input always produces byte-identical output. It runs in O(n log n) (the dominant
 * cost is the stable sort; every other phase is a linear scan).
 *
 * ## Algorithm
 *
 * 1. **Order.** Cards are stably sorted by [MarginCardRequest.anchorY] ascending,
 *    ties broken by [MarginCardRequest.id] ascending, so the visual top-to-bottom
 *    reading order of the anchors is preserved. Ids are assumed unique.
 * 2. **Anchor clamping.** A card anchored above the viewport is clamped to
 *    [viewportTop]; its effective anchor is `max(anchorY, viewportTop)`.
 * 3. **Forward pack.** Each card is placed at
 *    `top = max(effectiveAnchor, previousBottom + minGap)`, i.e. at its anchor, or
 *    pushed below the previous card when that would overlap.
 * 4. **Overflow repair.** Because card bottoms are non-decreasing in placement
 *    order, the chain overflows exactly when the last card's bottom passes
 *    [viewportBottom]. In that case:
 *    a. *Gap compression*: the chain is re-packed with gaps compressed to 0
 *       (`top = max(effectiveAnchor, previousBottom)`). Cards only move up here,
 *       never above their anchors.
 *    b. *Group shift-up*: if it still overflows, the smallest suffix of the chain
 *       (the overflowing card plus as many cards above as required) is shifted up
 *       as a group with gaps compressed to 0, so the group's last card ends exactly
 *       at [viewportBottom]. The group never moves down and never overlaps the card
 *       above it (its top stays at or below that card's bottom).
 *    c. *Impossible*: if not even the whole chain fits between [viewportTop] and
 *       [viewportBottom] (total card height exceeds the viewport height), no shift
 *       is applied; the cards whose bottom passes [viewportBottom] are marked
 *      [MarginCardPlacement.isOverflowing], reported in
 *      [MarginLayoutResult.overflowIds], and [MarginLayoutResult.totalContentHeight]
 *       exposes the bottom-most extent so the UI can scroll.
 * 5. **Virtualization.** When more than [maxConcurrentVisible] cards are present,
 *    the cards whose `|anchorY - viewport center|` is smallest stay physical; the
 *    rest get [MarginCardPlacement.isVirtual] = true. Virtual cards still report
 *    their computed positions, so scrolling can materialize them in place.
 *
 * ## Invariants (tested)
 *
 * * **Non-overlap**: for cards `i < j` in placement order,
 *   `top[j] >= top[i] + height[i]`. Equivalently each card's top is at or below the
 *   previous card's bottom — gaps are compressed to zero at worst, cards NEVER
 *   overlap, and a note taller than the viewport still never overlaps its
 *   neighbours.
 * * **Gap**: when not repaired, adjacent cards keep at least [minGap] free space.
 * * **Clamp**: [MarginCardPlacement.isClamped] is true exactly when the card's final
 *   top differs from its requested [MarginCardRequest.anchorY] (moved to avoid
 *   overlap or a viewport edge).
 * * **Determinism**: identical input yields identical [MarginLayoutResult].
 */
object MarginNoteLayoutEngine {

    /**
     * One margin card to lay out.
     *
     * @property id unique card identifier (assumed unique; used for tie-breaking).
     * @property anchorY preferred top edge, in the same coordinate space as the
     *   viewport (PDF page points with origin at the page's top-left).
     * @property measuredHeight already-measured height of the card in its current
     *   expansion state; [expanded] itself does not affect layout.
     * @property expanded informational mirror of the card's UI state.
     */
    data class MarginCardRequest(
        val id: String,
        val anchorY: Float,
        val measuredHeight: Float,
        val expanded: Boolean = true,
    )

    /**
     * Final placement of one card.
     *
     * @property isVirtual true when the card is beyond the
     *   [layout]'s `maxConcurrentVisible` budget (position is still reported).
     * @property isClamped true when [top] differs from the requested anchorY.
     * @property isOverflowing true when the card's bottom passes the viewport
     *   bottom and could not be shifted inside the viewport.
     */
    data class MarginCardPlacement(
        val id: String,
        val top: Float,
        val height: Float,
        val isVirtual: Boolean,
        val isClamped: Boolean,
        val isOverflowing: Boolean,
    ) {
        /** Bottom edge of the placed card. */
        val bottom: Float get() = top + height
    }

    /**
     * Result of one layout pass.
     *
     * @property placements one placement per requested card, in anchor order.
     * @property overflowIds ids of the cards whose bottom passes the viewport
     *   bottom, in anchor order (empty when everything fits).
     * @property totalContentHeight bottom-most extent of all placements (0 when
     *   there are no cards) so the UI knows how far it must scroll.
     */
    data class MarginLayoutResult(
        val placements: List<MarginCardPlacement>,
        val overflowIds: List<String>,
        val totalContentHeight: Float,
    )

    /**
     * Lays out [cards] beside a PDF page viewport.
     *
     * @param cards the cards to place; order is irrelevant, the engine sorts.
     * @param viewportTop top edge of the visible viewport.
     * @param viewportBottom bottom edge of the visible viewport; must be >= [viewportTop].
     * @param minGap minimum free space between adjacent cards (coerced to >= 0);
     *   compressed toward 0 only when the chain would otherwise overflow.
     * @param maxConcurrentVisible how many cards stay physical (>= 1); the rest
     *   are virtualized, keeping the cards nearest the viewport center.
     */
    fun layout(
        cards: List<MarginCardRequest>,
        viewportTop: Float,
        viewportBottom: Float,
        minGap: Float = 8f,
        maxConcurrentVisible: Int = 24,
    ): MarginLayoutResult {
        require(viewportBottom >= viewportTop) {
            "viewportBottom ($viewportBottom) must be >= viewportTop ($viewportTop)"
        }
        require(maxConcurrentVisible >= 1) {
            "maxConcurrentVisible ($maxConcurrentVisible) must be >= 1"
        }
        if (cards.isEmpty()) {
            return MarginLayoutResult(placements = emptyList(), overflowIds = emptyList(), totalContentHeight = 0f)
        }

        val gap = minGap.coerceAtLeast(0f)
        val n = cards.size

        // 1. Stable deterministic order: anchorY asc, then id asc.
        val ordered = cards.sortedWith(compareBy({ it.anchorY }, { it.id }))

        val ids = Array(n) { ordered[it].id }
        val anchorYs = FloatArray(n) { ordered[it].anchorY }
        // 2. Clamp anchors above the viewport; heights are coerced to >= 0.
        val anchors = FloatArray(n) { maxOf(ordered[it].anchorY, viewportTop) }
        val heights = FloatArray(n) { ordered[it].measuredHeight.coerceAtLeast(0f) }

        // 3. Forward pack with minGap.
        val tops = FloatArray(n)
        tops[0] = anchors[0]
        for (i in 1 until n) {
            tops[i] = maxOf(anchors[i], tops[i - 1] + heights[i - 1] + gap)
        }

        // 4. Overflow repair. Bottoms are non-decreasing in chain order, so only
        //    the last bottom has to be checked against the viewport bottom.
        if (tops[n - 1] + heights[n - 1] > viewportBottom) {
            // 4a. Gap compression: re-pack with zero gaps (cards move up at most to
            //     their anchors, never above them).
            tops[0] = anchors[0]
            for (i in 1 until n) {
                tops[i] = maxOf(anchors[i], tops[i - 1] + heights[i - 1])
            }
        }
        if (tops[n - 1] + heights[n - 1] > viewportBottom) {
            // 4b. Shift the smallest suffix up as a gap-0 group ending exactly at
            //     viewportBottom. Scanning from the bottom, the first suffix whose
            //     packed top clears the card above (and viewportTop) is the largest
            //     valid suffix; the fit margin grows monotonically as the suffix
            //     grows, so this greedy scan is correct. When even the whole chain
            //     cannot fit (4c), no card moves and overflow is reported.
            var suffixHeight = 0f
            var chosen = -1
            for (j in n - 1 downTo 0) {
                suffixHeight += heights[j]
                val packedTop = viewportBottom - suffixHeight
                val lowerBound =
                    if (j == 0) viewportTop else maxOf(tops[j - 1] + heights[j - 1], viewportTop)
                if (packedTop >= lowerBound) {
                    chosen = j
                    break
                }
            }
            if (chosen >= 0) {
                // suffixHeight is exactly the height of the chosen suffix because
                // the scan breaks at the first success.
                var top = viewportBottom - suffixHeight
                for (k in chosen until n) {
                    tops[k] = top
                    top += heights[k]
                }
            }
        }

        // 5. Virtualization: keep the maxConcurrentVisible cards nearest the
        //    viewport center physical, deterministic ties broken by id.
        val center = (viewportTop + viewportBottom) / 2f
        val physical = HashSet<String>()
        if (n <= maxConcurrentVisible) {
            for (i in 0 until n) physical.add(ids[i])
        } else {
            val byDistance = (0 until n).sortedWith(
                compareBy({ abs(anchorYs[it] - center) }, { ids[it] })
            )
            for (i in 0 until maxConcurrentVisible) physical.add(ids[byDistance[i]])
        }

        val placements = ArrayList<MarginCardPlacement>(n)
        val overflowIds = ArrayList<String>()
        var totalContentHeight = 0f
        for (i in 0 until n) {
            val bottom = tops[i] + heights[i]
            val overflowing = bottom > viewportBottom
            if (overflowing) overflowIds.add(ids[i])
            if (bottom > totalContentHeight) totalContentHeight = bottom
            placements.add(
                MarginCardPlacement(
                    id = ids[i],
                    top = tops[i],
                    height = heights[i],
                    isVirtual = ids[i] !in physical,
                    isClamped = tops[i] != anchorYs[i],
                    isOverflowing = overflowing,
                )
            )
        }
        return MarginLayoutResult(
            placements = placements,
            overflowIds = overflowIds,
            totalContentHeight = totalContentHeight,
        )
    }

}