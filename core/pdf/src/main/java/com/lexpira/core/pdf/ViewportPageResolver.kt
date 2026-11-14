package com.lexpira.core.pdf

import android.graphics.RectF
import android.util.SparseArray

/** A sliver of the preceding page must not keep PgDn, OCR and the page label on
 * that page. AndroidX reports all partially visible pages in View coordinates. */
internal fun dominantVisiblePage(bounds: SparseArray<RectF>, width: Int, height: Int, fallback: Int): Int {
    var page = fallback
    var largestArea = 0f
    for (i in 0 until bounds.size()) {
        val rect = bounds.valueAt(i)
        val visibleWidth = (minOf(rect.right, width.toFloat()) - maxOf(rect.left, 0f)).coerceAtLeast(0f)
        val visibleHeight = (minOf(rect.bottom, height.toFloat()) - maxOf(rect.top, 0f)).coerceAtLeast(0f)
        val area = visibleWidth * visibleHeight
        if (area > largestArea) { largestArea = area; page = bounds.keyAt(i) }
    }
    return page
}
