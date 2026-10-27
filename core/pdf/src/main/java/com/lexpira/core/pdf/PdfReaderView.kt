package com.lexpira.core.pdf

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PointF
import android.util.AttributeSet
import android.widget.FrameLayout
import androidx.pdf.PdfPoint
import androidx.pdf.selection.model.TextSelection
import androidx.pdf.view.PdfView
import com.lexpira.core.document.MutablePageNavigationController
import com.lexpira.core.document.ReadingAppearance

/**
 * View host for the AndroidX [PdfView] renderer, with:
 * - appearance rendering via a luminance-based duotone [ColorMatrix] layer filter,
 * - viewport → page navigation reporting,
 * - viewport↔PDF coordinate bridging for the hover-to-word spike,
 * - selection observation for the contextual explanation flow.
 *
 * Appearance limitation (documented in docs/testing/phase-1-results.md): the live
 * viewer applies the duotone matrix to the whole rendered layer, so images on the live
 * page follow the ramp instead of the pixel-level [LuminanceAwareThemeProcessor] image
 * preservation policy. The pixel-level engine is the authoritative implementation and
 * is applied where we control the bitmap pipeline.
 */
class PdfReaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private val pdfView = PdfView(context)
    private var navigation: MutablePageNavigationController? = null

    private val viewportListener = object : PdfView.OnViewportChangedListener {
        override fun onViewportChanged(
            firstVisiblePage: Int,
            visiblePageCount: Int,
            pageBounds: android.util.SparseArray<android.graphics.RectF>,
            zoom: Float,
        ) {
            navigation?.onViewportPageChanged(firstVisiblePage)
            val bounds = pageBounds.get(firstVisiblePage)
            val fraction = if (bounds != null && bounds.height() > 0f) {
                (-bounds.top / bounds.height()).coerceIn(0f, 1f)
            } else {
                0f
            }
            onViewportChanged?.invoke(firstVisiblePage, fraction, zoom)
        }
    }

    /**
     * Raw hover stream for the stylus hover-to-word spike. Hover events are forwarded
     * and then passed on to the normal dispatch so pointer icons keep working.
     */
    var onHoverEvent: ((android.view.MotionEvent) -> Unit)? = null

    /** Viewport reporting for reading-position persistence. */
    var onViewportChanged: ((pageIndex: Int, pageOffsetFraction: Float, zoom: Float) -> Unit)? = null

    /** Text selection changes (TextSelection or null) for the contextual action card. */
    var onSelectionChanged: ((TextSelection?) -> Unit)? = null

    override fun dispatchHoverEvent(event: android.view.MotionEvent): Boolean {
        onHoverEvent?.invoke(event)
        return super.dispatchHoverEvent(event)
    }

    init {
        addView(pdfView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
    }

    private val selectionListener = object : PdfView.OnSelectionChangedListener {
        override fun onSelectionChanged(newSelection: androidx.pdf.selection.Selection?) {
            onSelectionChanged?.invoke(newSelection as? TextSelection)
        }
    }

    fun bind(session: AndroidxPdfSession, navigation: MutablePageNavigationController) {
        this.navigation = navigation
        pdfView.pdfDocument = session.engineDocument
        pdfView.addOnViewportChangedListener(viewportListener)
        pdfView.addOnSelectionChangedListener(selectionListener)
        navigation.onGoToPage = { index ->
            pdfView.scrollToPage(index)
            true
        }
    }

    fun unbind() {
        runCatching { pdfView.removeOnViewportChangedListener(viewportListener) }
        runCatching { pdfView.removeOnSelectionChangedListener(selectionListener) }
        navigation?.onGoToPage = null
        navigation = null
        pdfView.pdfDocument = null
    }

    /** Applies the reading appearance to the live rendered layer. */
    fun setAppearance(appearance: ReadingAppearance) {
        val matrix = appearance.toColorMatrix()
        if (matrix == null) {
            setLayerType(LAYER_TYPE_NONE, null)
        } else {
            val paint = android.graphics.Paint().apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
            setLayerType(LAYER_TYPE_HARDWARE, paint)
        }
    }

    fun scrollToPage(pageIndex: Int) = pdfView.scrollToPage(pageIndex)

    fun setZoom(zoom: Float) {
        pdfView.zoom = zoom
    }

    val zoom: Float get() = pdfView.zoom

    val firstVisiblePage: Int get() = pdfView.firstVisiblePage

    /** Viewport coordinates → PDF point (page + coordinates), or null off-content. */
    fun viewToPdf(x: Float, y: Float): PdfPoint? = pdfView.viewToPdfPoint(x, y)

    /** PDF point → viewport coordinates. */
    fun pdfToView(point: PdfPoint): PointF? = pdfView.pdfToViewPoint(point)

    /** Current text selection, when the user selected text. */
    fun currentTextSelection(): TextSelection? = pdfView.currentSelection as? TextSelection

    fun clearSelection() = pdfView.clearCurrentSelection()

    fun addOnSelectionChangedListener(listener: PdfView.OnSelectionChangedListener) {
        pdfView.addOnSelectionChangedListener(listener)
    }

    fun removeOnSelectionChangedListener(listener: PdfView.OnSelectionChangedListener) {
        pdfView.removeOnSelectionChangedListener(listener)
    }

    /** Registers a custom item in the native text-selection menu (e.g. "Explain"). */
    fun addSelectionMenuItemPreparer(preparer: PdfView.SelectionMenuItemPreparer) {
        pdfView.addSelectionMenuItemPreparer(preparer)
    }

    fun removeSelectionMenuItemPreparer(preparer: PdfView.SelectionMenuItemPreparer) {
        pdfView.removeSelectionMenuItemPreparer(preparer)
    }

    fun addOnGestureStateChangedListener(listener: PdfView.OnGestureStateChangedListener) {
        pdfView.addOnGestureStateChangedListener(listener)
    }

    fun addOnFirstContentLoadListener(listener: PdfView.OnFirstContentLoadListener) {
        pdfView.addOnFirstContentLoadListener(listener)
    }

    fun setRequestFailedListener(listener: PdfView.EventListener) {
        pdfView.requestFailedListener = listener
    }
}

/**
 * Luminance-based duotone mapping for the live viewer layer: pixel luminance maps onto
 * the ramp from the preset's content color to its page tint. This is a true color
 * transform of the rendered output (not a translucent overlay); see the class doc of
 * [PdfReaderView] for the documented difference from the pixel-level engine.
 */
internal fun ReadingAppearance.toColorMatrix(): ColorMatrix? {
    if (id == ReadingAppearance.ID_ORIGINAL) return null

    val t = pageTint ?: return null
    val d = darkContentColor ?: 0xFF000000.toInt()

    val tR = ((t shr 16) and 0xFF) / 255f
    val tG = ((t shr 8) and 0xFF) / 255f
    val tB = (t and 0xFF) / 255f
    val dR = ((d shr 16) and 0xFF) / 255f
    val dG = ((d shr 8) and 0xFF) / 255f
    val dB = (d and 0xFF) / 255f

    // Luminance-to-ramp: out_c = d_c + (t_c - d_c) * L (or (1 - L) when inverting).
    val sign = if (darkContentMode == ReadingAppearance.DarkContentMode.INVERT) -1f else 1f
    val base = if (darkContentMode == ReadingAppearance.DarkContentMode.INVERT) 1f else 0f

    fun row(delta: Float, offset: Float): FloatArray = floatArrayOf(
        sign * 0.299f * delta,
        sign * 0.587f * delta,
        sign * 0.114f * delta,
        0f,
        255f * offset,
    )

    val matrix = ColorMatrix(
        floatArrayOf(
            *row(tR - dR, dR + (tR - dR) * base),
            *row(tG - dG, dG + (tG - dG) * base),
            *row(tB - dB, dB + (tB - dB) * base),
            0f, 0f, 0f, 1f, 0f,
        )
    )
    return matrix
}