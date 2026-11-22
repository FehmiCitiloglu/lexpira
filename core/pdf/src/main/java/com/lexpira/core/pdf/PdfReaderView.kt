package com.lexpira.core.pdf

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PointF
import android.util.AttributeSet
import android.view.ActionMode
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.pdf.PdfPoint
import androidx.pdf.selection.model.TextSelection
import androidx.pdf.view.PdfView
import com.lexpira.core.document.MutablePageNavigationController
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.ReadingAppearance
import kotlin.math.hypot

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
    private var contentLoaded = false
    private var pendingPage: Int? = null
    private var pendingZoom: Float? = null
    private var pendingPassage: PdfPoint? = null
    private var navigation: MutablePageNavigationController? = null
    private var boundSession: AndroidxPdfSession? = null
    private var lastFirstVisiblePage = -1
    private var lastVisiblePageCount = 0

    /**
     * Suppresses AndroidX PdfView's native floating ActionMode ("Copy | Select all")
     * so only Lexpira's custom selection toolbar appears cleanly without overlap.
     */
    var suppressNativeSelectionMenu: Boolean = true

    /** Whether Lexpira currently holds an active selection overlay above the page. */
    var hasActiveSelection: Boolean = false

    /** Invoked on a clean single tap on the PDF page while [hasActiveSelection] is true. */
    var onSingleTapDismissSelection: (() -> Unit)? = null

    /**
     * Invoked on a clean single tap on the PDF surface when there is no active selection.
     * Receives the tapped [PdfPoint] (or null in page gutters); return true if handled.
     */
    var onSingleTapPdf: ((PdfPoint?) -> Boolean)? = null

    /** Live drag-selection callback (long-press-and-drag or S Pen barrel-button drag). */
    var onRangeSelectionDrag: ((anchorPage: Int, anchorPoint: PointF, focusPage: Int, focusPoint: PointF) -> Unit)? = null

    /** Invoked when a live range-selection drag finishes (`ACTION_UP` / `ACTION_CANCEL`). */
    var onRangeSelectionDragEnded: (() -> Unit)? = null

    private var expectNativeClearToNull = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop.toFloat()
    private var activeTouchPointerId = MotionEvent.INVALID_POINTER_ID
    private var touchDownX = 0f
    private var touchDownY = 0f
    private var movedBeyondSlop = false
    private var longPressDragAnchor: PdfPoint? = null
    private var isDirectRangeDragging = false

    private val tapDismissDetector = GestureDetector(
        context,
        object : GestureDetector.SimpleOnGestureListener() {
            override fun onSingleTapConfirmed(e: MotionEvent): Boolean {
                if (hasActiveSelection && !isDirectRangeDragging) {
                    onSingleTapDismissSelection?.invoke()
                    return false
                }
                if (!isDirectRangeDragging && onSingleTapPdf != null) {
                    return onSingleTapPdf?.invoke(viewToPdf(e.x, e.y)) == true
                }
                return false
            }
        },
    ).apply { setIsLongpressEnabled(false) }

    private val viewportListener = object : PdfView.OnViewportChangedListener {
        override fun onViewportChanged(
            firstVisiblePage: Int,
            visiblePageCount: Int,
            pageBounds: android.util.SparseArray<android.graphics.RectF>,
            zoom: Float,
        ) {
            lastFirstVisiblePage = firstVisiblePage
            lastVisiblePageCount = visiblePageCount
            val activePage = dominantVisiblePage(pageBounds, pdfView.width, pdfView.height, firstVisiblePage)
            navigation?.onViewportPageChanged(activePage)
            val bounds = pageBounds.get(activePage)
            val fraction = if (bounds != null && bounds.height() > 0f) {
                (-bounds.top / bounds.height()).coerceIn(0f, 1f)
            } else {
                0f
            }
            onViewportChanged?.invoke(activePage, fraction, zoom)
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

    private var lastForwardedHoverTime = Long.MIN_VALUE
    private var lastForwardedHoverAction = -1
    private var lastForwardedHoverX = Float.NaN
    private var lastForwardedHoverY = Float.NaN

    /** Allows an overlay view above the reader to forward unconsumed hover motion events. */
    fun handleExternalHoverEvent(event: android.view.MotionEvent) {
        forwardHoverIfNeeded(event)
    }

    private fun forwardHoverIfNeeded(event: android.view.MotionEvent) {
        when (event.actionMasked) {
            android.view.MotionEvent.ACTION_HOVER_ENTER,
            android.view.MotionEvent.ACTION_HOVER_MOVE,
            android.view.MotionEvent.ACTION_HOVER_EXIT -> {
                if (
                    event.eventTime != lastForwardedHoverTime ||
                    event.actionMasked != lastForwardedHoverAction ||
                    event.x != lastForwardedHoverX ||
                    event.y != lastForwardedHoverY
                ) {
                    lastForwardedHoverTime = event.eventTime
                    lastForwardedHoverAction = event.actionMasked
                    lastForwardedHoverX = event.x
                    lastForwardedHoverY = event.y
                    onHoverEvent?.invoke(event)
                }
            }
        }
    }

    override fun dispatchHoverEvent(event: android.view.MotionEvent): Boolean {
        forwardHoverIfNeeded(event)
        return super.dispatchHoverEvent(event)
    }
    override fun dispatchGenericMotionEvent(event: android.view.MotionEvent): Boolean {
        forwardHoverIfNeeded(event)
        if (event.action == android.view.MotionEvent.ACTION_SCROLL && event.metaState and android.view.KeyEvent.META_CTRL_ON != 0) {
            val delta = event.getAxisValue(android.view.MotionEvent.AXIS_VSCROLL)
            if (delta.isFinite() && delta != 0f) {
                pdfView.zoom = (pdfView.zoom * kotlin.math.exp(delta.coerceIn(-10f, 10f) * 0.12f)).coerceIn(0.25f, 8f)
                return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    init {
        pdfView.id = R.id.pdf_reader_content
        addView(pdfView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pdfView.addOnFirstContentLoadListener(object : PdfView.OnFirstContentLoadListener {
            override fun onFirstContentLoad() {
                contentLoaded = true
                pendingPage?.let { pdfView.scrollToPage(it) }
                pendingZoom?.let { pdfView.zoom = it }
                pendingPassage?.let { pdfView.scrollToPosition(it) }
                pendingPage = null
                pendingZoom = null
                pendingPassage = null
            }
        })
    }

    private val selectionListener = object : PdfView.OnSelectionChangedListener {
        override fun onSelectionChanged(newSelection: androidx.pdf.selection.Selection?) {
            if (newSelection == null && expectNativeClearToNull) {
                expectNativeClearToNull = false
                return
            }
            expectNativeClearToNull = false
            val textSel = newSelection as? TextSelection
            if (textSel != null &&
                activeTouchPointerId != MotionEvent.INVALID_POINTER_ID &&
                !movedBeyondSlop
            ) {
                val first = textSel.bounds.firstOrNull()
                if (first != null) {
                    longPressDragAnchor = PdfPoint(
                        first.pageNum,
                        (first.left + first.right) / 2f,
                        (first.top + first.bottom) / 2f,
                    )
                }
            }
            onSelectionChanged?.invoke(textSel)
        }
    }

    fun bind(session: AndroidxPdfSession, navigation: MutablePageNavigationController) {
        contentLoaded = false
        this.navigation = navigation
        this.boundSession = session
        pdfView.pdfDocument = session.engineDocument
        pdfView.addOnViewportChangedListener(viewportListener)
        pdfView.addOnSelectionChangedListener(selectionListener)
        navigation.onGoToPage = { index ->
            scrollToPage(index)
            true
        }
    }

    fun unbind() {
        contentLoaded = false
        pendingPage = null
        pendingZoom = null
        pendingPassage = null
        boundSession = null
        lastAppliedAppearance = null
        lastFirstVisiblePage = -1
        lastVisiblePageCount = 0
        runCatching { pdfView.removeOnViewportChangedListener(viewportListener) }
        runCatching { pdfView.removeOnSelectionChangedListener(selectionListener) }
        navigation?.onGoToPage = null
        navigation = null
        pdfView.pdfDocument = null
    }

    override fun startActionModeForChild(
        originalView: View?,
        callback: ActionMode.Callback?,
        type: Int,
    ): ActionMode? {
        if (suppressNativeSelectionMenu) return null
        return super.startActionModeForChild(originalView, callback, type)
    }

    override fun dispatchTouchEvent(ev: MotionEvent): Boolean {
        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            isDirectRangeDragging = false
            longPressDragAnchor = null
            movedBeyondSlop = false
            activeTouchPointerId = ev.getPointerId(0)
            touchDownX = ev.x
            touchDownY = ev.y

            val isStylusBarrelDrag = ev.getToolType(0) == MotionEvent.TOOL_TYPE_STYLUS &&
                (ev.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0 &&
                onRangeSelectionDrag != null
            if (isStylusBarrelDrag) {
                val pdfPt = viewToPdf(ev.x, ev.y)
                if (pdfPt != null) {
                    longPressDragAnchor = pdfPt
                    isDirectRangeDragging = true
                    onRangeSelectionDrag?.invoke(
                        pdfPt.pageNum,
                        PointF(pdfPt.x, pdfPt.y),
                        pdfPt.pageNum,
                        PointF(pdfPt.x, pdfPt.y),
                    )
                    return true
                }
            }
        }

        if (ev.pointerCount > 1 && !isDirectRangeDragging) {
            activeTouchPointerId = MotionEvent.INVALID_POINTER_ID
            longPressDragAnchor = null
        }

        if (!isDirectRangeDragging) {
            tapDismissDetector.onTouchEvent(ev)
        }

        when (ev.actionMasked) {
            MotionEvent.ACTION_MOVE -> {
                val idx = ev.findPointerIndex(activeTouchPointerId)
                if (idx >= 0) {
                    val x = ev.getX(idx)
                    val y = ev.getY(idx)
                    if (!movedBeyondSlop && hypot(x - touchDownX, y - touchDownY) > touchSlop) {
                        movedBeyondSlop = true
                        val anchor = longPressDragAnchor
                        if (anchor != null && onRangeSelectionDrag != null && !isDirectRangeDragging) {
                            // User kept holding after long-press and started dragging: cancel PdfView scroll.
                            val cancelEvent = MotionEvent.obtain(ev).apply { action = MotionEvent.ACTION_CANCEL }
                            super.dispatchTouchEvent(cancelEvent)
                            cancelEvent.recycle()
                            isDirectRangeDragging = true
                        }
                    }
                    if (isDirectRangeDragging) {
                        val anchor = longPressDragAnchor
                        val focus = viewToPdf(x, y)
                        if (anchor != null && focus != null) {
                            onRangeSelectionDrag?.invoke(
                                anchor.pageNum,
                                PointF(anchor.x, anchor.y),
                                focus.pageNum,
                                PointF(focus.x, focus.y),
                            )
                        }
                        return true
                    }
                }
            }

            MotionEvent.ACTION_UP,
            MotionEvent.ACTION_CANCEL -> {
                val wasDragging = isDirectRangeDragging
                activeTouchPointerId = MotionEvent.INVALID_POINTER_ID
                longPressDragAnchor = null
                movedBeyondSlop = false
                isDirectRangeDragging = false
                if (wasDragging) {
                    onRangeSelectionDragEnded?.invoke()
                    return true
                }
            }
        }

        return super.dispatchTouchEvent(ev)
    }

    /** AndroidX owns the viewport state format, including scroll and zoom. Keep it
     * with the pane's session while adaptive layouts temporarily remove its View. */
    fun saveViewportState() = android.util.SparseArray<android.os.Parcelable>().also {
        pdfView.saveHierarchyState(it)
    }

    fun restoreViewportState(state: android.util.SparseArray<android.os.Parcelable>) {
        pdfView.restoreHierarchyState(state)
    }

    private var lastAppliedAppearance: ReadingAppearance? = null

    /** Applies the reading appearance to the live rendered layer. */
    fun setAppearance(appearance: ReadingAppearance) {
        if (appearance == lastAppliedAppearance) return
        lastAppliedAppearance = appearance
        val gutterColor = appearance.pageTint ?: 0xFFF2F4F8.toInt()
        setBackgroundColor(gutterColor)
        if (layerType != LAYER_TYPE_NONE) {
            setLayerType(LAYER_TYPE_NONE, null)
        }
        val matrix = appearance.toColorMatrix()
        if (matrix == null) {
            pdfView.setLayerType(LAYER_TYPE_NONE, null)
        } else {
            val paint = android.graphics.Paint().apply {
                colorFilter = ColorMatrixColorFilter(matrix)
            }
            pdfView.setLayerType(LAYER_TYPE_HARDWARE, paint)
        }
    }

    fun scrollToPage(pageIndex: Int) {
        if (contentLoaded) pdfView.scrollToPage(pageIndex) else pendingPage = pageIndex
    }
    fun scrollToPassage(pageIndex: Int, x: Float, y: Float) {
        val point = PdfPoint(pageIndex, x, y)
        if (contentLoaded) pdfView.scrollToPosition(point) else pendingPassage = point
    }

    fun setZoom(zoom: Float) {
        if (contentLoaded) pdfView.zoom = zoom else pendingZoom = zoom
    }

    val zoom: Float get() = pdfView.zoom

    val currentPageIndex: Int get() = navigation?.currentPageIndex?.value ?: pdfView.firstVisiblePage

    fun hasVisiblePageWindow(): Boolean = pdfView.visiblePagesCount > 0 || lastVisiblePageCount > 0

    fun isPageVisible(pageIndex: Int): Boolean {
        if (pageIndex < 0) return false
        val count = pdfView.visiblePagesCount
        if (count > 0) {
            val first = pdfView.firstVisiblePage
            return pageIndex in first until (first + count)
        }
        return lastVisiblePageCount > 0 &&
            pageIndex in lastFirstVisiblePage until (lastFirstVisiblePage + lastVisiblePageCount)
    }

    /** Viewport coordinates → PDF point (page + coordinates), or null off-content. */
    fun viewToPdf(x: Float, y: Float): PdfPoint? = pdfView.viewToPdfPoint(x, y)

    /** PDF point → viewport coordinates. */
    fun pdfToView(point: PdfPoint): PointF? = pdfView.pdfToViewPoint(point)

    /** Current text selection, when the user selected text. */
    fun currentTextSelection(): TextSelection? = pdfView.currentSelection as? TextSelection

    fun clearSelection() = pdfView.clearCurrentSelection()

    /**
     * Clears AndroidX [PdfView]'s internal selection highlight/state without triggering a
     * spurious clear in Lexpira's selection state (used when Lexpira owns the rendered
     * selection overlay and drag handles).
     */
    fun clearNativeSelectionVisual() {
        if (pdfView.currentSelection != null) {
            expectNativeClearToNull = true
            pdfView.clearCurrentSelection()
        }
    }

    suspend fun selectTextRange(
        anchorPage: Int,
        anchorPoint: PointF,
        focusPage: Int,
        focusPoint: PointF,
    ): ResolvedSelectionResult? {
        val doc = boundSession?.takeUnless { it.isClosed }?.engineDocument ?: return null
        return SelectionRangeResolver.selectBetweenPoints(doc, anchorPage, anchorPoint, focusPage, focusPoint)
    }

    suspend fun expandTextSelection(
        currentText: String,
        currentPageIndex: Int,
        currentQuads: List<PageRect>,
        mode: SelectionExpandMode,
    ): ResolvedSelectionResult? {
        val doc = boundSession?.takeUnless { it.isClosed }?.engineDocument ?: return null
        return SelectionRangeResolver.expandSelection(doc, currentText, currentPageIndex, currentQuads, mode)
    }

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

    // Luminance-to-ramp: out_c = d_c + (t_c - d_c) * L. The preset's content/tint
    // colors encode dark-mode inversion (e.g. OLED: white page -> black).
    fun row(delta: Float, offset: Float): FloatArray = floatArrayOf(
        0.299f * delta,
        0.587f * delta,
        0.114f * delta,
        0f,
        255f * offset,
    )

    return ColorMatrix(
        floatArrayOf(
            *row(tR - dR, dR),
            *row(tG - dG, dG),
            *row(tB - dB, dB),
            0f, 0f, 0f, 1f, 0f,
        )
    )
}
