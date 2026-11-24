package com.lexpira.core.input

/**
 * Pure-Kotlin edge auto-scroll controller for the Reading Ruler overlay.
 *
 * When the reader tracks S Pen hover or drags the ruler handle down into the last lines
 * (bottom edge band) or up into the first lines (top edge band), this controller waits a short
 * dwell interval to prevent accidental triggers when crossing the edge, then emits gentle
 * multi-line smooth scroll steps at a comfortable reading cadence.
 *
 * Safety guarantees:
 * - Immediately resets and stops when `activeInputPresent` becomes `false` (e.g., stylus lifted
 *   out of hover range or ruler handle released), so a ruler parked near the bottom NEVER runs away.
 * - Immediately stops when `enabled` becomes `false` (e.g., pen/eraser annotation mode active or
 *   user toggles off edge auto-scroll).
 */
class ReadingRulerEdgeScrollController(
    private val topEdgeThreshold: Float = DEFAULT_TOP_EDGE_THRESHOLD,
    private val bottomEdgeThreshold: Float = DEFAULT_BOTTOM_EDGE_THRESHOLD,
    private val dwellDelayMs: Long = DEFAULT_DWELL_DELAY_MS,
    private val repeatIntervalMs: Long = DEFAULT_REPEAT_INTERVAL_MS,
) {
    enum class EdgeDirection(val sign: Int) {
        UP(-1),
        NONE(0),
        DOWN(1),
    }

    data class ScrollStep(
        val direction: EdgeDirection,
        val deltaPx: Float,
    )

    private var currentEdge: EdgeDirection = EdgeDirection.NONE
    private var edgeEnteredAtMs: Long = Long.MIN_VALUE
    private var lastScrollFiredAtMs: Long = Long.MIN_VALUE

    /** Active edge zone currently primed for scrolling (used for subtle visual feedback). */
    val activeEdge: EdgeDirection get() = currentEdge

    fun resolveEdgeZone(centerYFraction: Float): EdgeDirection = when {
        centerYFraction <= topEdgeThreshold -> EdgeDirection.UP
        centerYFraction >= bottomEdgeThreshold -> EdgeDirection.DOWN
        else -> EdgeDirection.NONE
    }

    /**
     * Computes a gentle ~3–4 line scroll distance proportional to the ruler's band height,
     * clamped safely to a modest fraction of the viewport height.
     */
    fun computeStepDistancePx(viewportHeightPx: Float, bandHeightPx: Float): Float {
        if (viewportHeightPx <= 1f) return 0f
        val minStep = viewportHeightPx * MIN_STEP_VIEWPORT_FRACTION
        val maxStep = viewportHeightPx * MAX_STEP_VIEWPORT_FRACTION
        val target = if (bandHeightPx > 1f) bandHeightPx * BAND_HEIGHT_MULTIPLIER else viewportHeightPx * DEFAULT_STEP_VIEWPORT_FRACTION
        return target.coerceIn(minStep, maxStep)
    }

    /**
     * Evaluates whether a gentle auto-scroll step should fire at [nowMs].
     *
     * @param enabled false when auto-scroll preference is off or pen annotation mode is active.
     * @param activeInputPresent true only while stylus hover is actively inside the viewport
     *        (with followHover on) or the user is actively dragging the ruler handle.
     */
    fun evaluateTick(
        enabled: Boolean,
        activeInputPresent: Boolean,
        centerYFraction: Float,
        viewportHeightPx: Float,
        bandHeightPx: Float,
        nowMs: Long,
    ): ScrollStep? {
        if (!enabled || !activeInputPresent || viewportHeightPx <= 1f) {
            reset()
            return null
        }

        val edge = resolveEdgeZone(centerYFraction)
        if (edge == EdgeDirection.NONE) {
            reset()
            return null
        }

        if (edge != currentEdge) {
            currentEdge = edge
            edgeEnteredAtMs = nowMs
            lastScrollFiredAtMs = Long.MIN_VALUE
            return null
        }

        val dwelledMs = nowMs - edgeEnteredAtMs
        if (dwelledMs < dwellDelayMs) {
            return null
        }

        val readyToFire = lastScrollFiredAtMs == Long.MIN_VALUE || (nowMs - lastScrollFiredAtMs) >= repeatIntervalMs
        if (!readyToFire) {
            return null
        }

        val stepPx = computeStepDistancePx(viewportHeightPx, bandHeightPx)
        if (stepPx <= 0f) return null
        lastScrollFiredAtMs = nowMs
        return ScrollStep(direction = edge, deltaPx = edge.sign * stepPx)
    }

    fun reset() {
        currentEdge = EdgeDirection.NONE
        edgeEnteredAtMs = Long.MIN_VALUE
        lastScrollFiredAtMs = Long.MIN_VALUE
    }

    companion object {
        const val DEFAULT_TOP_EDGE_THRESHOLD = 0.16f
        const val DEFAULT_BOTTOM_EDGE_THRESHOLD = 0.84f
        const val DEFAULT_DWELL_DELAY_MS = 380L
        const val DEFAULT_REPEAT_INTERVAL_MS = 950L
        private const val BAND_HEIGHT_MULTIPLIER = 2.2f
        private const val MIN_STEP_VIEWPORT_FRACTION = 0.10f
        private const val DEFAULT_STEP_VIEWPORT_FRACTION = 0.16f
        private const val MAX_STEP_VIEWPORT_FRACTION = 0.24f
    }
}
