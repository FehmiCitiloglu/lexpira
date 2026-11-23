package com.lexpira.core.ink

import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.ExtendedMarginPreset
import com.lexpira.core.common.preferences.ExtendedMarginSide
import com.lexpira.core.common.preferences.MarginPaperPattern

/**
 * Pure geometry for the Extended Virtual Margin strip attached to PDF pages.
 *
 * All stroke coordinates in the margin live in standard `PdfPageSpace`:
 * - Right margin: `x in [pageWidthPoints .. pageWidthPoints + marginWidthPoints]`
 * - Left margin:  `x in [-marginWidthPoints .. 0]`
 *
 * Because `InkStroke` already stores arbitrary finite `PdfPageSpace` coordinates, margin
 * drawings persist in Room `ink_strokes` with zero schema changes and remain anchored
 * across zoom, pan, and device rotations.
 */
object ExtendedMarginGeometry {

    const val DEFAULT_RULED_LINE_SPACING_PT: Float = 20f
    const val DEFAULT_DOT_SPACING_PT: Float = 16f

    /** Margin width in PDF points (`0%`, `25%`, or `40%` of [pageWidthPoints]). */
    fun marginWidthPoints(
        pageWidthPoints: Float,
        config: ExtendedMarginPref,
    ): Float {
        if (!config.isEnabled || !pageWidthPoints.isFinite() || pageWidthPoints <= 0f) return 0f
        return pageWidthPoints * config.preset.widthFraction
    }

    /**
     * Horizontal inset fraction of the viewport to reserve for the virtual margin so the
     * PDF page sits cleanly beside the margin strip at Fit-Width zoom.
     * For example, a `25%` margin reserves `0.25 / 1.25 = 20%` of the viewport width.
     */
    fun viewportReserveFraction(config: ExtendedMarginPref): Float {
        if (!config.isEnabled) return 0f
        val f = config.preset.widthFraction.coerceIn(0f, 0.8f)
        return f / (1f + f)
    }

    /** Margin rectangle in `PdfPageSpace`, or `null` when extended margin is disabled. */
    fun marginRectPageSpace(
        pageWidthPoints: Float,
        pageHeightPoints: Float,
        config: ExtendedMarginPref,
    ): InkPageRect? {
        val marginW = marginWidthPoints(pageWidthPoints, config)
        if (marginW <= 0f || !pageHeightPoints.isFinite() || pageHeightPoints <= 0f) return null
        return when (config.side) {
            ExtendedMarginSide.RIGHT -> InkPageRect(
                left = pageWidthPoints,
                top = 0f,
                right = pageWidthPoints + marginW,
                bottom = pageHeightPoints,
            )
            ExtendedMarginSide.LEFT -> InkPageRect(
                left = -marginW,
                top = 0f,
                right = 0f,
                bottom = pageHeightPoints,
            )
        }
    }

    /** Union of the PDF page `[0..pageWidth, 0..pageHeight]` and its virtual margin strip. */
    fun expandedPageBounds(
        pageWidthPoints: Float,
        pageHeightPoints: Float,
        config: ExtendedMarginPref,
    ): InkPageRect {
        val base = InkPageRect(0f, 0f, pageWidthPoints.coerceAtLeast(0f), pageHeightPoints.coerceAtLeast(0f))
        val margin = marginRectPageSpace(pageWidthPoints, pageHeightPoints, config) ?: return base
        return base.union(margin)
    }

    /** Margin rectangle projected into viewport pixels via the page's [InkAffineTransform]. */
    fun marginRectViewport(
        pageWidthPoints: Float,
        pageHeightPoints: Float,
        transform: InkAffineTransform,
        config: ExtendedMarginPref,
    ): InkPageRect? {
        val pageRect = marginRectPageSpace(pageWidthPoints, pageHeightPoints, config) ?: return null
        val tl = transform.pageToViewport(InkPagePoint(pageRect.left, pageRect.top))
        val br = transform.pageToViewport(InkPagePoint(pageRect.right, pageRect.bottom))
        return InkPageRect(
            left = minOf(tl.x, br.x),
            top = minOf(tl.y, br.y),
            right = maxOf(tl.x, br.x),
            bottom = maxOf(tl.y, br.y),
        )
    }

    /** Returns true when `(pageX, pageY)` lies inside either the PDF page or its virtual margin. */
    fun isPointInExpandedPage(
        pageX: Float,
        pageY: Float,
        pageWidthPoints: Float,
        pageHeightPoints: Float,
        config: ExtendedMarginPref,
    ): Boolean = expandedPageBounds(pageWidthPoints, pageHeightPoints, config).contains(pageX, pageY)

    /**
     * Resolves which visible page's extended virtual margin contains the viewport point
     * `(viewportX, viewportY)` when `PdfView.viewToPdfPoint` returns null outside the page.
     */
    fun pageIndexAtViewportMargin(
        viewportX: Float,
        viewportY: Float,
        visibleTransforms: Map<Int, InkAffineTransform>,
        pageSizesPoints: Map<Int, Pair<Float, Float>>,
        config: ExtendedMarginPref,
    ): Int? {
        if (!config.isEnabled || visibleTransforms.isEmpty()) return null
        for ((pageIndex, transform) in visibleTransforms) {
            val (pw, ph) = pageSizesPoints[pageIndex] ?: continue
            val rect = marginRectViewport(pw, ph, transform, config) ?: continue
            if (rect.contains(viewportX, viewportY)) return pageIndex
        }
        return null
    }

    /**
     * Horizontal translation (in PDF points) needed when exporting a widened PDF canvas so
     * both the original page and any left/right margin strokes land in `[0..expandedWidth]`.
     */
    fun exportPageOffsetX(
        pageWidthPoints: Float,
        config: ExtendedMarginPref,
    ): Float {
        if (!config.isEnabled) return 0f
        return when (config.side) {
            ExtendedMarginSide.RIGHT -> 0f
            ExtendedMarginSide.LEFT -> marginWidthPoints(pageWidthPoints, config)
        }
    }

    /** Total exported page width in PDF points when extended margin inclusion is enabled. */
    fun exportExpandedPageWidth(
        pageWidthPoints: Float,
        config: ExtendedMarginPref,
    ): Float = pageWidthPoints + marginWidthPoints(pageWidthPoints, config)

    /** Returns true if any stroke on the page extends outside `[0..pageWidthPoints]` horizontally. */
    fun hasOverflowMarginStrokes(
        strokes: List<InkStroke>,
        pageWidthPoints: Float,
    ): Boolean = strokes.any { stroke ->
        stroke.bounds.left < -1f || stroke.bounds.right > pageWidthPoints + 1f
    }

    /**
     * Infers a safe export [ExtendedMarginPref] when the user asks to include extended margins:
     * uses [configured] if enabled, otherwise inspects [strokes] to see if left/right margin
     * strokes already exist on the document.
     */
    fun effectiveExportConfig(
        configured: ExtendedMarginPref,
        strokes: List<InkStroke>,
        defaultPageWidthPoints: Float = 612f,
    ): ExtendedMarginPref {
        if (configured.isEnabled) return configured
        var maxLeftOverflow = 0f
        var maxRightOverflow = 0f
        for (stroke in strokes) {
            if (stroke.bounds.left < 0f) {
                maxLeftOverflow = maxOf(maxLeftOverflow, -stroke.bounds.left)
            }
            if (stroke.bounds.right > defaultPageWidthPoints) {
                maxRightOverflow = maxOf(maxRightOverflow, stroke.bounds.right - defaultPageWidthPoints)
            }
        }
        val maxOverflow = maxOf(maxLeftOverflow, maxRightOverflow)
        if (maxOverflow <= 1f) return configured
        val side = if (maxLeftOverflow > maxRightOverflow) ExtendedMarginSide.LEFT else ExtendedMarginSide.RIGHT
        val fraction = maxOverflow / defaultPageWidthPoints.coerceAtLeast(1f)
        val preset = if (fraction > ExtendedMarginPreset.MEDIUM.widthFraction) {
            ExtendedMarginPreset.WIDE
        } else {
            ExtendedMarginPreset.MEDIUM
        }
        return ExtendedMarginPref(preset = preset, side = side, pattern = MarginPaperPattern.RULED)
    }
}
