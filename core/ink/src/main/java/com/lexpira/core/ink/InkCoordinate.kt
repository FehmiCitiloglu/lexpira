package com.lexpira.core.ink

/**
 * Coordinate spaces for the annotation system.
 *
 * - ScreenSpace: physical view pixels.
 * - ViewportSpace: overlay view pixels (the ink overlay sized to the reader surface).
 * - PdfPageSpace: PDF page points, origin at the page top-left — the engine's own
 *   page coordinate convention (verified against androidx.pdf PdfPoint/PdfRect).
 * - StrokeLocalSpace: sample coordinates relative to their stroke anchor.
 *
 * Completed strokes are persisted ONLY in PdfPageSpace with an explicit
 * [COORDINATE_SPACE_VERSION]; they are converted to view space at render time and back
 * exactly once at authoring time — never round-tripped, so no drift accumulates.
 */

const val COORDINATE_SPACE_VERSION: Int = 1

/** A point in PdfPageSpace (points). */
data class InkPagePoint(val x: Float, val y: Float)

/** A rectangle in PdfPageSpace (points), axis-aligned. */
data class InkPageRect(val left: Float, val top: Float, val right: Float, val bottom: Float) {
    val width: Float get() = right - left
    val height: Float get() = bottom - top

    fun contains(x: Float, y: Float): Boolean = x in left..right && y in top..bottom

    fun union(other: InkPageRect): InkPageRect = InkPageRect(
        minOf(left, other.left),
        minOf(top, other.top),
        maxOf(right, other.right),
        maxOf(bottom, other.bottom),
    )

    fun translated(dx: Float, dy: Float): InkPageRect =
        InkPageRect(left + dx, top + dy, right + dx, bottom + dy)

    companion object {
        fun of(points: List<InkPagePoint>): InkPageRect {
            require(points.isNotEmpty()) { "Cannot compute bounds of zero points" }
            var left = Float.MAX_VALUE
            var top = Float.MAX_VALUE
            var right = -Float.MAX_VALUE
            var bottom = -Float.MAX_VALUE
            for (p in points) {
                left = minOf(left, p.x)
                top = minOf(top, p.y)
                right = maxOf(right, p.x)
                bottom = maxOf(bottom, p.y)
            }
            return InkPageRect(left, top, right, bottom)
        }
    }
}

/**
 * Bridge between the ink overlay's view space and PdfPageSpace. Implemented against the
 * rendering engine's authoritative mapping (androidx.pdf `PdfView.viewToPdfPoint` /
 * `pdfToViewPoint`) by the reader feature; core:ink stays engine-agnostic and testable.
 */
interface InkCoordinateBridge {
    /** Viewport coordinates -> PDF page coordinates, or null when off-page. */
    fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint?

    /** PDF page coordinates -> viewport coordinates. */
    fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint

    /** The PDF page currently occupying the given viewport point. */
    fun pageIndexAt(viewportX: Float, viewportY: Float): Int?
}

/**
 * Affine map between viewport and page space for one page. Derived from two
 * anchor-point pairs of a live [InkCoordinateBridge] — exact for the scale+translate
 * relationship the engine uses per page (no per-sample bridge calls needed).
 */
data class InkAffineTransform(
    val scaleX: Float,
    val scaleY: Float,
    val translateX: Float,
    val translateY: Float,
) {
    fun pageToViewport(p: InkPagePoint): InkPagePoint =
        InkPagePoint(p.x * scaleX + translateX, p.y * scaleY + translateY)

    fun viewportToPage(p: InkPagePoint): InkPagePoint =
        InkPagePoint((p.x - translateX) / scaleX, (p.y - translateY) / scaleY)

    fun invert(): InkAffineTransform = InkAffineTransform(
        scaleX = 1f / scaleX,
        scaleY = 1f / scaleY,
        translateX = -translateX / scaleX,
        translateY = -translateY / scaleY,
    )

    companion object {
        /**
         * Derives the transform from two point pairs (p1v/p2v in viewport, p1p/p2p in
         * page space). Returns null when the anchor points are degenerate.
         */
        fun fromAnchors(
            p1v: InkPagePoint, p1p: InkPagePoint,
            p2v: InkPagePoint, p2p: InkPagePoint,
        ): InkAffineTransform? {
            val sx = (p2v.x - p1v.x) / (p2p.x - p1p.x)
            val sy = (p2v.y - p1v.y) / (p2p.y - p1p.y)
            if (!sx.isFinite() || !sy.isFinite() || sx == 0f || sy == 0f) return null
            return InkAffineTransform(
                scaleX = sx,
                scaleY = sy,
                translateX = p1v.x - p1p.x * sx,
                translateY = p1v.y - p1p.y * sy,
            )
        }
    }
}