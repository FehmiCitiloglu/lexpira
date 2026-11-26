package com.lexpira.core.pdf

import android.content.Context
import android.graphics.ColorMatrix
import android.graphics.ColorMatrixColorFilter
import android.graphics.PointF
import android.util.AttributeSet
import android.view.ActionMode
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.PointerIcon
import android.view.View
import android.view.ViewConfiguration
import android.widget.FrameLayout
import androidx.pdf.PdfPoint
import androidx.pdf.content.ExternalLink as AndroidxExternalLink
import androidx.pdf.selection.model.TextSelection
import androidx.pdf.view.PdfView
import com.lexpira.core.common.preferences.ExtendedMarginPref
import com.lexpira.core.common.preferences.ExtendedMarginSide
import com.lexpira.core.common.preferences.ReaderLayoutMode
import com.lexpira.core.document.MutablePageNavigationController
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.ReadingAppearance
import com.lexpira.core.ink.ExtendedMarginGeometry
import kotlin.math.hypot
import kotlin.math.roundToInt

/**
 * View host for the AndroidX [PdfView] renderer, with:
 * - appearance rendering via a luminance-based duotone, multiplicative tint, or
 *   luminance-invert + 180-degree hue-preserving [ColorMatrix] layer filter,
 * - instant press-and-hold "Peek Original" filter bypass,
 * - single-page, two-page spread (`pagesPerRow = 2`), and cover-first spread layouts,
 * - horizontal pan locking for zoomed reading,
 * - real Fit Width / Fit Page / Column-Snap region focusing,
 * - external link interception via [PdfView.LinkClickListener],
 * - viewport → page navigation reporting,
 * - viewport↔PDF coordinate bridging for hover-to-word and overlays.
 */
class PdfReaderView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
    defStyleAttr: Int = 0,
) : FrameLayout(context, attrs, defStyleAttr) {

    private var lockHorizontalPanEnabled = false
    private var lockedScrollX: Int? = null
    private var allowProgrammaticHorizontalScroll = false
    private var isMultiTouchActive = false

    private inner class LockablePdfView(ctx: Context) : PdfView(ctx) {
        override fun scrollTo(x: Int, y: Int) {
            val targetX = if (
                lockHorizontalPanEnabled &&
                !allowProgrammaticHorizontalScroll &&
                !isMultiTouchActive
            ) {
                lockedScrollX ?: scrollX
            } else {
                x
            }
            super.scrollTo(targetX, y)
            if (!lockHorizontalPanEnabled || allowProgrammaticHorizontalScroll || isMultiTouchActive) {
                lockedScrollX = scrollX
            }
        }
    }

    private val pdfView = LockablePdfView(context)
    private var contentLoaded = false
    private var pendingPage: Int? = null
    private var pendingZoom: Float? = null
    private var pendingPassage: PdfPoint? = null
    private var navigation: MutablePageNavigationController? = null
    private var boundSession: AndroidxPdfSession? = null
    private var lastFirstVisiblePage = -1
    private var lastVisiblePageCount = 0
    private var activeLayoutMode: ReaderLayoutMode = ReaderLayoutMode.SINGLE_CONTINUOUS
    private var activeExtendedMargin: ExtendedMarginPref = ExtendedMarginPref()
    private val cachedPageSizesPoints = HashMap<Int, Pair<Float, Float>>()
    private var gestureState: Int = PdfView.GESTURE_STATE_IDLE
    private var peekingOriginal: Boolean = false
    private var lastKnownPageWidthPoints: Float = 612f
    private var lastKnownPageHeightPoints: Float = 792f

    @OptIn(androidx.pdf.ExperimentalPdfApi::class)
    private var activeOcrProvider: androidx.pdf.ocr.OcrProvider? = null

    /**
     * Attaches or detaches a consent-gated [androidx.pdf.ocr.OcrProvider] on the underlying
     * AndroidX `PdfView`. Passing `null` disables OCR selection/search immediately.
     */
    @OptIn(androidx.pdf.ExperimentalPdfApi::class)
    fun setOcrProvider(provider: androidx.pdf.ocr.OcrProvider?) {
        if (activeOcrProvider === provider) return
        val previous = activeOcrProvider
        activeOcrProvider = provider
        pdfView.setOcrProvider(provider)
        if (previous != null && previous !== provider) {
            runCatching { previous.close() }
        }
    }

    /** Non-experimental wrapper for attaching a [ConsentGatedPdfOcrProvider] cleanly from UI layers. */
    @OptIn(androidx.pdf.ExperimentalPdfApi::class)
    fun attachConsentGatedOcrProvider(
        isConsentGranted: () -> Boolean,
        recognizeBitmap: suspend (android.graphics.Bitmap) -> List<RecognizedOcrToken>,
    ) {
        setOcrProvider(
            ConsentGatedPdfOcrProvider(
                isConsentGranted = isConsentGranted,
                recognizeBitmap = recognizeBitmap,
            ),
        )
    }

    /** Optional callback fired on DeX / desktop mouse right-click (`BUTTON_SECONDARY`). */
    var onSecondaryClick: ((viewX: Float, viewY: Float) -> Unit)? = null

    /** Optional callback fired immediately on `ACTION_DOWN` (used to hand off hover-button scroll cleanly). */
    var onRawTouchDown: ((MotionEvent) -> Unit)? = null

    private var smoothScrollAnimator: android.animation.ValueAnimator? = null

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

    /**
     * Invoked when the user taps an embedded external URI link in the PDF.
     * Return true to consume the link (e.g. show a confirmation dialog instead of opening directly).
     */
    var onExternalLinkClicked: ((String) -> Boolean)? = null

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
            if (zoom > 0.01f) {
                for (i in 0 until pageBounds.size()) {
                    val p = pageBounds.keyAt(i)
                    val b = pageBounds.valueAt(i)
                    if (b != null && b.width() > 1f && b.height() > 1f) {
                        cachedPageSizesPoints[p] = (b.width() / zoom) to (b.height() / zoom)
                    }
                }
            }
            val bounds = pageBounds.get(activePage)
            if (bounds != null && zoom > 0.01f && bounds.width() > 1f && bounds.height() > 1f) {
                lastKnownPageWidthPoints = bounds.width() / zoom
                lastKnownPageHeightPoints = bounds.height() / zoom
            }
            val fraction = if (bounds != null && bounds.height() > 0f) {
                (-bounds.top / bounds.height()).coerceIn(0f, 1f)
            } else {
                0f
            }
            onViewportChanged?.invoke(activePage, fraction, zoom)
        }
    }

    private val gestureListener = object : PdfView.OnGestureStateChangedListener {
        override fun onGestureStateChanged(newState: Int) {
            gestureState = newState
            if (newState == PdfView.GESTURE_STATE_IDLE) {
                if (lockHorizontalPanEnabled) {
                    lockedScrollX = pdfView.scrollX
                }
                if (activeLayoutMode == ReaderLayoutMode.TWO_PAGE_COVER_FIRST) {
                    syncCoverFirstPagesPerRow(currentPageIndex)
                }
            }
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
                withProgrammaticHorizontalScroll {
                    pdfView.zoom = (pdfView.zoom * kotlin.math.exp(delta.coerceIn(-10f, 10f) * 0.12f))
                        .coerceIn(pdfView.minZoom, pdfView.maxZoom)
                }
                return true
            }
        }
        return super.dispatchGenericMotionEvent(event)
    }

    init {
        pdfView.id = R.id.pdf_reader_content
        addView(pdfView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        pdfView.setLinkClickListener(
            object : PdfView.LinkClickListener {
                override fun onLinkClicked(externalLink: AndroidxExternalLink): Boolean {
                    return onExternalLinkClicked?.invoke(externalLink.uri.toString()) == true
                }
            },
        )
        pdfView.addOnGestureStateChangedListener(gestureListener)
        pdfView.addOnFirstContentLoadListener(object : PdfView.OnFirstContentLoadListener {
            override fun onFirstContentLoad() {
                if (boundSession == null) return
                contentLoaded = true
                withProgrammaticHorizontalScroll {
                    pendingPage?.let { targetPage ->
                        if (activeLayoutMode == ReaderLayoutMode.TWO_PAGE_COVER_FIRST) {
                            applyLayoutModeInternal(activeLayoutMode, targetPage)
                        }
                        pdfView.scrollToPage(targetPage)
                    }
                    pendingZoom?.let { pdfView.zoom = it.coerceIn(pdfView.minZoom, pdfView.maxZoom) }
                    pendingPassage?.let { targetPoint ->
                        if (activeLayoutMode == ReaderLayoutMode.TWO_PAGE_COVER_FIRST) {
                            applyLayoutModeInternal(activeLayoutMode, targetPoint.pageNum)
                        }
                        pdfView.scrollToPosition(targetPoint)
                    }
                }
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

    val isBound: Boolean get() = boundSession != null

    fun isBoundTo(session: AndroidxPdfSession): Boolean = boundSession === session

    fun bind(session: AndroidxPdfSession, navigation: MutablePageNavigationController) {
        if (boundSession === session && this.navigation === navigation) return
        val sameEngineDocument = pdfView.pdfDocument === session.engineDocument
        if (!sameEngineDocument) {
            contentLoaded = false
            pendingPage = null
            pendingZoom = null
            pendingPassage = null
        }
        this.navigation?.onGoToPage = null
        this.navigation = navigation
        this.boundSession = session
        runCatching { pdfView.removeOnViewportChangedListener(viewportListener) }
        runCatching { pdfView.removeOnSelectionChangedListener(selectionListener) }
        if (!sameEngineDocument) {
            pdfView.pdfDocument = session.engineDocument
        }
        pdfView.addOnViewportChangedListener(viewportListener)
        pdfView.addOnSelectionChangedListener(selectionListener)
        navigation.onGoToPage = { index ->
            scrollToPage(index)
            true
        }
        applyLayoutModeInternal(activeLayoutMode, currentPageIndex)
    }

    fun unbind() {
        smoothScrollAnimator?.cancel()
        smoothScrollAnimator = null
        pendingPage = null
        pendingZoom = null
        pendingPassage = null
        boundSession = null
        lastAppliedAppearance = null
        peekingOriginal = false
        lastFirstVisiblePage = -1
        lastVisiblePageCount = 0
        cachedPageSizesPoints.clear()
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
        isMultiTouchActive = ev.pointerCount > 1

        if (ev.actionMasked == MotionEvent.ACTION_DOWN) {
            smoothScrollAnimator?.cancel()
            smoothScrollAnimator = null
            onRawTouchDown?.invoke(ev)
            if (
                ev.getToolType(0) == MotionEvent.TOOL_TYPE_MOUSE &&
                (ev.buttonState and MotionEvent.BUTTON_SECONDARY) != 0 &&
                onSecondaryClick != null
            ) {
                onSecondaryClick?.invoke(ev.x, ev.y)
                return true
            }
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
                isMultiTouchActive = false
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

        if (activeExtendedMargin.isEnabled && (ev.x < pdfView.left || ev.x > pdfView.right)) {
            // Forward touches on the extended margin strip into pdfView so finger scrolling
            // works seamlessly across both the page and its attached margin.
            val clampedX = ev.x.coerceIn(pdfView.left.toFloat() + 1f, (pdfView.right - 1).coerceAtLeast(pdfView.left + 1).toFloat())
            val offsetEv = MotionEvent.obtain(ev)
            try {
                offsetEv.offsetLocation(clampedX - ev.x - pdfView.left.toFloat(), -pdfView.top.toFloat())
                return pdfView.dispatchTouchEvent(offsetEv)
            } finally {
                offsetEv.recycle()
            }
        }

        return super.dispatchTouchEvent(ev)
    }

    override fun onSizeChanged(w: Int, h: Int, oldw: Int, oldh: Int) {
        super.onSizeChanged(w, h, oldw, oldh)
        if (w != oldw && activeExtendedMargin.isEnabled) {
            applyExtendedMarginLayout(w)
        }
    }

    override fun onResolvePointerIcon(event: MotionEvent, pointerIndex: Int): PointerIcon? {
        if (pointerIndex in 0 until event.pointerCount && event.getToolType(pointerIndex) == MotionEvent.TOOL_TYPE_MOUSE) {
            return runCatching { PointerIcon.getSystemIcon(context, PointerIcon.TYPE_ARROW) }.getOrNull()
        }
        return super.onResolvePointerIcon(event, pointerIndex)
    }

    /** Applies or removes horizontal space reservation for the Extended Virtual Margin strip. */
    fun setExtendedMargin(config: ExtendedMarginPref) {
        if (activeExtendedMargin == config) return
        activeExtendedMargin = config
        applyExtendedMarginLayout(width)
    }

    private fun applyExtendedMarginLayout(containerWidthPx: Int) {
        val lp = (pdfView.layoutParams as? LayoutParams) ?: LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT)
        val reservePx = if (activeExtendedMargin.isEnabled && containerWidthPx > 0) {
            (containerWidthPx * ExtendedMarginGeometry.viewportReserveFraction(activeExtendedMargin)).roundToInt()
        } else {
            0
        }
        val desiredLeft = if (activeExtendedMargin.side == ExtendedMarginSide.LEFT) reservePx else 0
        val desiredRight = if (activeExtendedMargin.side == ExtendedMarginSide.RIGHT) reservePx else 0
        if (lp.leftMargin != desiredLeft || lp.rightMargin != desiredRight) {
            lp.leftMargin = desiredLeft
            lp.rightMargin = desiredRight
            pdfView.layoutParams = lp
        }
    }

    /** AndroidX owns the viewport state format, including scroll and zoom. Keep it
     * with the pane's session while adaptive layouts temporarily remove its View. */
    fun saveViewportState() = android.util.SparseArray<android.os.Parcelable>().also {
        pdfView.saveHierarchyState(it)
    }

    fun restoreViewportState(state: android.util.SparseArray<android.os.Parcelable>) {
        withProgrammaticHorizontalScroll {
            pdfView.restoreHierarchyState(state)
        }
    }

    private var lastAppliedAppearance: ReadingAppearance? = null

    /** Applies the reading appearance to the live rendered layer. */
    fun setAppearance(appearance: ReadingAppearance) {
        if (appearance == lastAppliedAppearance && !peekingOriginal) return
        lastAppliedAppearance = appearance
        if (!peekingOriginal) {
            applyEffectiveAppearance(appearance)
        }
    }

    /** Temporarily bypasses the reading appearance filter while held ("Peek Original"). */
    fun setPeekOriginal(peeking: Boolean) {
        if (peekingOriginal == peeking) return
        peekingOriginal = peeking
        val effective = if (peeking) {
            ReadingAppearance.byId(ReadingAppearance.ID_ORIGINAL)
        } else {
            lastAppliedAppearance ?: ReadingAppearance.byId(ReadingAppearance.ID_ORIGINAL)
        }
        applyEffectiveAppearance(effective)
    }

    private fun applyEffectiveAppearance(appearance: ReadingAppearance) {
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

    // ---- Layout mode, horizontal pan lock, and real fit/column zoom ------------

    fun setLayoutMode(mode: ReaderLayoutMode, pageHint: Int = currentPageIndex) {
        if (activeLayoutMode == mode && mode != ReaderLayoutMode.TWO_PAGE_COVER_FIRST) return
        activeLayoutMode = mode
        applyLayoutModeInternal(mode, pageHint)
    }

    private fun applyLayoutModeInternal(mode: ReaderLayoutMode, pageHint: Int) {
        val desiredPagesPerRow = when (mode) {
            ReaderLayoutMode.SINGLE_CONTINUOUS -> PdfView.SINGLE_PAGE
            ReaderLayoutMode.TWO_PAGE_SPREAD -> PdfView.TWO_PAGE
            ReaderLayoutMode.TWO_PAGE_COVER_FIRST -> {
                val count = boundSession?.pageCount ?: 0
                if (pageHint <= 0 && count > 1) PdfView.SINGLE_PAGE else PdfView.TWO_PAGE
            }
        }
        if (pdfView.pagesPerRow != desiredPagesPerRow) {
            withProgrammaticHorizontalScroll {
                pdfView.pagesPerRow = desiredPagesPerRow
            }
        }
    }

    private fun syncCoverFirstPagesPerRow(pageIndex: Int) {
        if (activeLayoutMode != ReaderLayoutMode.TWO_PAGE_COVER_FIRST) return
        if (gestureState != PdfView.GESTURE_STATE_IDLE) return
        val count = boundSession?.pageCount ?: return
        if (count <= 1) return
        val desired = if (pageIndex <= 0) PdfView.SINGLE_PAGE else PdfView.TWO_PAGE
        if (pdfView.pagesPerRow != desired) {
            withProgrammaticHorizontalScroll {
                pdfView.pagesPerRow = desired
                pdfView.scrollToPage(pageIndex)
            }
        }
    }

    fun setLockHorizontalPan(locked: Boolean) {
        lockHorizontalPanEnabled = locked
        lockedScrollX = if (locked) pdfView.scrollX else null
    }

    fun fitWidth(pageWidthPoints: Float = lastKnownPageWidthPoints) {
        val targetZoom = computeFitWidthZoom(pageWidthPoints)
        setZoom(targetZoom)
    }

    fun fitPage(
        pageWidthPoints: Float = lastKnownPageWidthPoints,
        pageHeightPoints: Float = lastKnownPageHeightPoints,
    ) {
        val vw = pdfView.width.toFloat()
        val vh = pdfView.height.toFloat()
        if (vw <= 0f || vh <= 0f || pageWidthPoints <= 0f || pageHeightPoints <= 0f) {
            setZoom(1f)
            return
        }
        val zoomW = computeFitWidthZoom(pageWidthPoints)
        val zoomH = (vh / pageHeightPoints).coerceIn(pdfView.minZoom, pdfView.maxZoom)
        setZoom(minOf(zoomW, zoomH).coerceIn(pdfView.minZoom, pdfView.maxZoom))
    }

    /**
     * Zooms so [region] (in PDF points, e.g. content bounds for Smart Margin Crop or one
     * column for 2-column Column Snap) fills the viewport width, and scrolls to center it.
     */
    fun focusPageRegion(pageIndex: Int, region: PageRect) {
        val vw = pdfView.width.toFloat()
        if (vw <= 0f || region.width <= 1f) return
        val targetZoom = (vw / region.width).coerceIn(pdfView.minZoom, pdfView.maxZoom)
        withProgrammaticHorizontalScroll {
            if (contentLoaded) {
                pdfView.zoom = targetZoom
                val centerX = (region.left + region.right) / 2f
                val targetY = (region.top + minOf(region.height * 0.25f, 120f)).coerceIn(region.top, region.bottom)
                pdfView.scrollToPosition(PdfPoint(pageIndex, centerX, targetY))
                lockedScrollX = pdfView.scrollX
            } else {
                pendingZoom = targetZoom
                pendingPassage = PdfPoint(pageIndex, (region.left + region.right) / 2f, region.top)
            }
        }
    }

    /** Baseline zoom where the active page (or 2-page spread) fills the viewport width. */
    fun computeFitWidthZoom(pageWidthPoints: Float = lastKnownPageWidthPoints): Float {
        val vw = pdfView.width.toFloat()
        if (vw <= 0f || pageWidthPoints <= 0f) return 1f
        val contentWidthPts = if (pdfView.pagesPerRow == PdfView.TWO_PAGE) {
            pageWidthPoints * 2f + pdfView.horizontalPageSpacing.toFloat()
        } else {
            pageWidthPoints
        }
        return (vw / contentWidthPts.coerceAtLeast(1f)).coerceIn(pdfView.minZoom, pdfView.maxZoom)
    }

    /** Human-friendly zoom percentage where 100% corresponds to Fit Width. */
    fun displayZoomPercent(currentZoom: Float = pdfView.zoom): Int {
        val baseline = computeFitWidthZoom()
        if (!currentZoom.isFinite() || currentZoom <= 0f) return 100
        return if (baseline > 0.01f) {
            ((currentZoom / baseline) * 100f).roundToInt().coerceIn(10, 800)
        } else {
            (currentZoom * 100f).roundToInt().coerceIn(10, 800)
        }
    }

    private inline fun withProgrammaticHorizontalScroll(block: () -> Unit) {
        val prev = allowProgrammaticHorizontalScroll
        allowProgrammaticHorizontalScroll = true
        try {
            block()
        } finally {
            allowProgrammaticHorizontalScroll = prev
            if (lockHorizontalPanEnabled) {
                lockedScrollX = pdfView.scrollX
            }
        }
    }

    fun scrollToPage(pageIndex: Int) {
        smoothScrollAnimator?.cancel()
        val count = boundSession?.pageCount ?: 0
        val safePage = if (count > 0) pageIndex.coerceIn(0, count - 1) else pageIndex.coerceAtLeast(0)
        if (activeLayoutMode == ReaderLayoutMode.TWO_PAGE_COVER_FIRST) {
            applyLayoutModeInternal(activeLayoutMode, safePage)
        }
        withProgrammaticHorizontalScroll {
            if (contentLoaded) {
                pdfView.scrollToPage(safePage)
            } else {
                pendingPage = safePage
                pendingPassage = null
            }
        }
    }

    /** Immediately scrolls the PDF viewport vertically by [deltaPx] (positive = down, negative = up). */
    fun scrollVerticallyBy(deltaPx: Int) {
        if (deltaPx == 0) return
        pdfView.scrollBy(0, deltaPx)
    }

    /** Smoothly animates a vertical step scroll (used by S Pen hover side-button tap). */
    fun smoothScrollVerticallyBy(deltaPx: Int, durationMs: Long = 340L) {
        if (deltaPx == 0) return
        smoothScrollAnimator?.cancel()
        var lastVal = 0
        smoothScrollAnimator = android.animation.ValueAnimator.ofInt(0, deltaPx).apply {
            duration = durationMs.coerceIn(120L, 600L)
            interpolator = android.view.animation.DecelerateInterpolator()
            addUpdateListener { anim ->
                val cur = anim.animatedValue as Int
                val step = cur - lastVal
                if (step != 0) {
                    pdfView.scrollBy(0, step)
                    lastVal = cur
                }
            }
            start()
        }
    }

    /** Cancels any active animated step scroll cleanly. */
    fun cancelSmoothScroll() {
        smoothScrollAnimator?.cancel()
        smoothScrollAnimator = null
    }

    fun scrollToPassage(pageIndex: Int, x: Float, y: Float) {
        smoothScrollAnimator?.cancel()
        val count = boundSession?.pageCount ?: 0
        val safePage = if (count > 0) pageIndex.coerceIn(0, count - 1) else pageIndex.coerceAtLeast(0)
        if (activeLayoutMode == ReaderLayoutMode.TWO_PAGE_COVER_FIRST) {
            applyLayoutModeInternal(activeLayoutMode, safePage)
        }
        val point = PdfPoint(safePage, x, y)
        withProgrammaticHorizontalScroll {
            if (contentLoaded) {
                pdfView.scrollToPosition(point)
            } else {
                pendingPassage = point
                pendingPage = null
            }
        }
    }

    fun setZoom(zoom: Float) {
        val clamped = zoom.coerceIn(pdfView.minZoom, pdfView.maxZoom)
        withProgrammaticHorizontalScroll {
            if (contentLoaded) pdfView.zoom = clamped else pendingZoom = clamped
        }
    }

    val zoom: Float get() = pdfView.zoom

    val minZoom: Float get() = pdfView.minZoom

    val maxZoom: Float get() = pdfView.maxZoom

    val pagesPerRow: Int get() = pdfView.pagesPerRow

    val currentPageIndex: Int get() = navigation?.currentPageIndex?.value ?: pdfView.firstVisiblePage

    fun hasVisiblePageWindow(): Boolean = pdfView.visiblePagesCount > 0 || lastVisiblePageCount > 0

    fun visiblePageIndices(): List<Int> {
        val count = if (pdfView.visiblePagesCount > 0) pdfView.visiblePagesCount else lastVisiblePageCount
        val first = if (pdfView.visiblePagesCount > 0) pdfView.firstVisiblePage else lastFirstVisiblePage
        if (count <= 0 || first < 0) return emptyList()
        return (first until (first + count)).toList()
    }

    fun pageSizesSnapshot(): Map<Int, Pair<Float, Float>> = HashMap(cachedPageSizesPoints)

    fun defaultPageSizePoints(): Pair<Float, Float> = lastKnownPageWidthPoints to lastKnownPageHeightPoints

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
    fun viewToPdf(x: Float, y: Float): PdfPoint? =
        pdfView.viewToPdfPoint(x - pdfView.left, y - pdfView.top)

    /** PDF point → viewport coordinates. */
    fun pdfToView(point: PdfPoint): PointF? =
        pdfView.pdfToViewPoint(point)?.also { it.offset(pdfView.left.toFloat(), pdfView.top.toFloat()) }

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
 * Computes the live hardware-layer [ColorMatrix] for a [ReadingAppearance]:
 * - `ID_ORIGINAL` -> `null` (passthrough, zero filter overhead)
 * - `preserveHue && isDark` -> Luminance Inversion + 180-degree Hue-Preserve matrix mapped
 *   linearly into `[pageTint, darkContentColor]`, keeping charts/photos in their natural hues.
 * - `DarkContentMode.KEEP` with `pageTint` (e.g. `ID_SAGE_GREEN`) -> multiplicative paper tint
 *   `diag(tR, tG, tB)` preserving black text and colored figures while tinting white paper.
 * - `RECOLOR` / `INVERT` -> luminance duotone ramp between `darkContentColor` and `pageTint`.
 */
internal fun ReadingAppearance.toColorMatrix(): ColorMatrix? =
    toColorMatrixValues()?.let { ColorMatrix(it) }

internal fun ReadingAppearance.toColorMatrixValues(): FloatArray? {
    if (id == ReadingAppearance.ID_ORIGINAL) return null

    val t = pageTint ?: return null
    val d = darkContentColor ?: 0xFF000000.toInt()

    val tR = ((t shr 16) and 0xFF) / 255f
    val tG = ((t shr 8) and 0xFF) / 255f
    val tB = (t and 0xFF) / 255f
    val dR = ((d shr 16) and 0xFF) / 255f
    val dG = ((d shr 8) and 0xFF) / 255f
    val dB = (d and 0xFF) / 255f

    if (preserveHue && isDark) {
        // Base hue-preserving luminance invert: out_c = 1 - 2*L + in_c
        // Composed with tint/content range: final_c = t_c + (d_c - t_c) * out_c
        val wR = 0.299f
        val wG = 0.587f
        val wB = 0.114f
        val sR = dR - tR
        val sG = dG - tG
        val sB = dB - tB
        return floatArrayOf(
            sR * (1f - 2f * wR), sR * (-2f * wG), sR * (-2f * wB), 0f, 255f * (tR + sR),
            sG * (-2f * wR), sG * (1f - 2f * wG), sG * (-2f * wB), 0f, 255f * (tG + sG),
            sB * (-2f * wR), sB * (-2f * wG), sB * (1f - 2f * wB), 0f, 255f * (tB + sB),
            0f, 0f, 0f, 1f, 0f,
        )
    }

    if (darkContentMode == ReadingAppearance.DarkContentMode.KEEP) {
        return floatArrayOf(
            tR, 0f, 0f, 0f, 0f,
            0f, tG, 0f, 0f, 0f,
            0f, 0f, tB, 0f, 0f,
            0f, 0f, 0f, 1f, 0f,
        )
    }

    // Luminance-to-ramp: out_c = d_c + (t_c - d_c) * L. The preset's content/tint
    // colors encode dark-mode inversion (e.g. OLED: white page -> black).
    fun row(delta: Float, offset: Float): FloatArray = floatArrayOf(
        0.299f * delta,
        0.587f * delta,
        0.114f * delta,
        0f,
        255f * offset,
    )

    return floatArrayOf(
        *row(tR - dR, dR),
        *row(tG - dG, dG),
        *row(tB - dB, dB),
        0f, 0f, 0f, 1f, 0f,
    )
}
