package com.lexpira.core.ink

/**
 * Closed lasso polygon captured in PDF page coordinates on a single page.
 */
data class LassoRegion(
    val pageIndex: Int,
    val bounds: InkPageRect,
    val points: List<InkPagePoint>,
) {
    /** Returns a copy of this region translated by `(dx, dy)` in PDF page points. */
    fun translated(dx: Float, dy: Float): LassoRegion = LassoRegion(
        pageIndex = pageIndex,
        bounds = InkPageRect(
            left = bounds.left + dx,
            top = bounds.top + dy,
            right = bounds.right + dx,
            bottom = bounds.bottom + dy,
        ),
        points = points.map { InkPagePoint(it.x + dx, it.y + dy) },
    )

    companion object {
        /** Builds a normalized [LassoRegion] from [points], or `null` if fewer than 3 points exist. */
        fun fromPoints(pageIndex: Int, points: List<InkPagePoint>): LassoRegion? {
            if (points.size < 3 || pageIndex < 0) return null
            var left = Float.POSITIVE_INFINITY
            var top = Float.POSITIVE_INFINITY
            var right = Float.NEGATIVE_INFINITY
            var bottom = Float.NEGATIVE_INFINITY
            for (pt in points) {
                if (pt.x < left) left = pt.x
                if (pt.x > right) right = pt.x
                if (pt.y < top) top = pt.y
                if (pt.y > bottom) bottom = pt.y
            }
            if (!left.isFinite() || !top.isFinite() || !right.isFinite() || !bottom.isFinite()) {
                return null
            }
            return LassoRegion(
                pageIndex = pageIndex,
                bounds = InkPageRect(left = left, top = top, right = right, bottom = bottom),
                points = points,
            )
        }
    }
}
