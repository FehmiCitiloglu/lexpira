package com.lexpira.core.pdf

import androidx.pdf.PdfPoint
import com.lexpira.core.ink.InkAffineTransform
import com.lexpira.core.ink.InkCoordinateBridge
import com.lexpira.core.ink.InkPagePoint

/**
 * [InkCoordinateBridge] over the engine's authoritative `PdfView` mapping
 * (`viewToPdfPoint` / `pdfToViewPoint`). Screen <-> PDF conversions go through the
 * engine, so ink anchors match text-selection and hover hit-testing exactly.
 */
class PdfViewInkBridge(
    private val readerView: PdfReaderView,
) : InkCoordinateBridge {

    override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? {
        val point = readerView.viewToPdf(viewportX, viewportY) ?: return null
        return InkPagePoint(point.x, point.y)
    }

    override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint {
        if (!readerView.isPageVisible(pageIndex)) return InkPagePoint(pageX, pageY)
        val point = readerView.pdfToView(PdfPoint(pageIndex, pageX, pageY))
            ?: return InkPagePoint(pageX, pageY)
        return InkPagePoint(point.x, point.y)
    }

    override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? =
        readerView.viewToPdf(viewportX, viewportY)?.pageNum

    /**
     * Per-page affine (page -> viewport) derived from two engine anchor points —
     * exact for the engine's per-page scale+translate layout.
     */
    fun pageTransform(pageIndex: Int): InkAffineTransform? {
        // Off-screen pages can still report uninitialized pageTops=0 in SinglePageLayoutStrategy,
        // so once the viewport reports a visible window, emit transforms only for visible pages.
        // Before the first viewport callback, allow fallback if the engine returns a valid scale.
        if (readerView.hasVisiblePageWindow() && !readerView.isPageVisible(pageIndex)) return null
        val a = readerView.pdfToView(PdfPoint(pageIndex, 0f, 0f)) ?: return null
        val b = readerView.pdfToView(PdfPoint(pageIndex, 100f, 100f)) ?: return null
        val transform = InkAffineTransform.fromAnchors(
            p1v = InkPagePoint(a.x, a.y), p1p = InkPagePoint(0f, 0f),
            p2v = InkPagePoint(b.x, b.y), p2p = InkPagePoint(100f, 100f),
        )
        return transform?.takeIf {
            it.scaleX.isFinite() && it.scaleY.isFinite() &&
                kotlin.math.abs(it.scaleX) > 0.05f && kotlin.math.abs(it.scaleY) > 0.05f
        }
    }
}