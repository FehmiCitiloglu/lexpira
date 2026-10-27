package com.lexpira.core.document

/**
 * Default, dependency-free [PageGeometryMapper]: linear mapping between viewport and
 * PDF page coordinates. Covered by JVM unit tests (see core/document/src/test).
 */
object LinearPageGeometryMapper : PageGeometryMapper {

    override fun viewportToPage(transform: ViewportTransform, viewportX: Float, viewportY: Float): PagePoint? {
        val scale = transform.baseScale * transform.zoom
        if (scale <= 0f) return null
        val pageX = (viewportX + transform.scrollX - transform.pageOriginX) / scale
        val pageY = (viewportY + transform.scrollY - transform.pageOriginY) / scale
        if (pageX < 0f || pageY < 0f || pageX > transform.pageWidthPoints || pageY > transform.pageHeightPoints) {
            return null
        }
        return PagePoint(pageX, pageY)
    }

    override fun pageToViewport(transform: ViewportTransform, pageX: Float, pageY: Float): PagePoint {
        val scale = transform.baseScale * transform.zoom
        val viewportX = pageX * scale + transform.pageOriginX - transform.scrollX
        val viewportY = pageY * scale + transform.pageOriginY - transform.scrollY
        return PagePoint(viewportX, viewportY)
    }
}