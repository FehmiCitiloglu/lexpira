package com.lexpira.feature.reader

import kotlin.math.floor

/**
 * Pure-Kotlin proportional scroll synchronizer for side-by-side PDF reading
 * (e.g., original paper on left + translated version on right).
 *
 * Uses an initiator suppression window so synchronizing Pane 0 → Pane 1 never
 * echoes back as a feedback loop from Pane 1 → Pane 0.
 */
class SyncScrollCoordinator(
    private val suppressionWindowMs: Long = 300L,
) {
    private var lastSourcePane: Int = -1
    private var lastDispatchTimeMs: Long = 0L

    /**
     * Converts `(pageIndex, pageOffsetFraction)` in a document of [pageCount] pages
     * into a normalized `[0f..1f]` vertical document progress fraction.
     */
    fun toDocumentFraction(pageIndex: Int, pageOffsetFraction: Float, pageCount: Int): Float {
        if (pageCount <= 0) return 0f
        val clampedPage = pageIndex.coerceIn(0, pageCount - 1)
        val clampedOffset = pageOffsetFraction.coerceIn(0f, 1f)
        return ((clampedPage + clampedOffset) / pageCount.toFloat()).coerceIn(0f, 1f)
    }

    /**
     * Maps a normalized `[0f..1f]` document progress fraction onto `(targetPageIndex, targetPageOffsetFraction)`
     * for a peer document with [targetPageCount] pages.
     */
    fun fromDocumentFraction(fraction: Float, targetPageCount: Int): Pair<Int, Float> {
        if (targetPageCount <= 0) return 0 to 0f
        val clamped = fraction.coerceIn(0f, 0.9999f)
        val scaled = clamped * targetPageCount.toFloat()
        val targetPage = floor(scaled).toInt().coerceIn(0, targetPageCount - 1)
        val targetOffset = (scaled - targetPage).coerceIn(0f, 1f)
        return targetPage to targetOffset
    }

    /**
     * Returns `true` if a scroll event originating from [sourcePane] at [nowMs] should
     * propagate to the peer pane (not suppressed by a recent peer-driven programmatic sync).
     */
    fun shouldPropagate(sourcePane: Int, nowMs: Long): Boolean {
        if (lastSourcePane != -1 && lastSourcePane != sourcePane && (nowMs - lastDispatchTimeMs) < suppressionWindowMs) {
            return false
        }
        lastSourcePane = sourcePane
        lastDispatchTimeMs = nowMs
        return true
    }

    fun reset() {
        lastSourcePane = -1
        lastDispatchTimeMs = 0L
    }
}
