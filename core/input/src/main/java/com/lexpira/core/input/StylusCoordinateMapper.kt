package com.lexpira.core.input

import com.lexpira.core.document.LinearPageGeometryMapper
import com.lexpira.core.document.PageGeometryMapper
import com.lexpira.core.document.PagePoint
import com.lexpira.core.document.PageSize
import com.lexpira.core.document.ViewportTransform

/**
 * Stylus coordinate mapping between the view (screen) space of a reader surface and
 * stable PDF page coordinates. Delegates the math to [PageGeometryMapper] so hover,
 * stroke and annotation coordinates all share one tested mapping.
 */
class StylusCoordinateMapper(
    private val geometry: PageGeometryMapper = LinearPageGeometryMapper,
) {

    /**
     * Builds the transform describing the currently visible page.
     *
     * @param zoom current zoom factor (1 = fit-base scale).
     * @param scrollX/view scroll offsets in screen pixels.
     * @param pageOriginX/Y top-left of the page in unscaled content coordinates.
     * @param baseScale points→pixels scale at zoom 1.
     */
    fun transform(
        zoom: Float,
        scrollX: Float,
        scrollY: Float,
        pageOriginX: Float,
        pageOriginY: Float,
        pageSizePoints: PageSize,
        baseScale: Float,
    ): ViewportTransform = ViewportTransform(
        zoom = zoom,
        scrollX = scrollX,
        scrollY = scrollY,
        pageOriginX = pageOriginX,
        pageOriginY = pageOriginY,
        pageWidthPoints = pageSizePoints.widthPoints,
        pageHeightPoints = pageSizePoints.heightPoints,
        baseScale = baseScale,
    )

    /** Viewport coordinates → PDF page coordinates, or null outside the page. */
    fun toPage(transform: ViewportTransform, viewportX: Float, viewportY: Float): PagePoint? =
        geometry.viewportToPage(transform, viewportX, viewportY)

    /** PDF page coordinates → viewport coordinates. */
    fun toViewport(transform: ViewportTransform, pageX: Float, pageY: Float): PagePoint =
        geometry.pageToViewport(transform, pageX, pageY)

    /** Maps a whole historical batch; unmappable points are dropped (never guessed). */
    fun toPageBatch(
        transform: ViewportTransform,
        points: List<HistoricalPoint>,
    ): List<Pair<HistoricalPoint, PagePoint>> = points.mapNotNull { p ->
        toPage(transform, p.x, p.y)?.let { p to it }
    }
}