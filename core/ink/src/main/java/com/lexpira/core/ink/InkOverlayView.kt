package com.lexpira.core.ink

import android.annotation.SuppressLint
import android.content.Context
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import java.util.UUID

/**
 * The annotation surface: hosts androidx.ink's low-latency authoring view for wet ink
 * plus [CompletedStrokesView] for finished vector strokes, and enforces the input
 * policy (see [InkToolStateMachine]):
 *
 * - S Pen draws in WRITE, erases in ERASE, outlines selections in LASSO.
 * - Fingers never draw; they scroll/zoom the reader below. While a pen stroke is
 *   active, finger/palm contacts are swallowed entirely (no scroll, no ink) and any
 *   cancelled stroke is rolled back per the framework's cancellation signals.
 * - The eraser tool type always erases, in any mode.
 * - Hover events are never consumed here, so Read-mode hover dictionary keeps working.
 *
 * Samples are converted to PdfPageSpace at input time through [InkCoordinateBridge]
 * (exactly once, no round-trips), so strokes stay anchored under zoom/pan/rotation.
 */
class InkOverlayView private constructor(
    context: Context,
    attrs: AttributeSet?,
    private val wetSurface: WetStrokeSurface,
    private val completedView: CompletedStrokesView,
) : FrameLayout(context, attrs) {

    @JvmOverloads
    constructor(context: Context, attrs: AttributeSet? = null) : this(
        context = context,
        attrs = attrs,
        wetSurface = AndroidInProgressWetSurface(context),
        completedView = CompletedStrokesView(context),
    )

    internal constructor(
        context: Context,
        wetSurface: WetStrokeSurface,
        completedView: CompletedStrokesView = CompletedStrokesView(context),
    ) : this(context, null, wetSurface, completedView)

    interface Listener {
        fun onStrokeCommitted(stroke: InkStroke, inkRender: androidx.ink.strokes.Stroke?)
        fun onStrokesEraseRequested(strokeIds: List<String>)
        fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>)
    }

    var listener: Listener? = null
    var coordinateBridge: InkCoordinateBridge? = null
    var pageTransformsProvider: (Int) -> InkAffineTransform? = { null }

    private var mode: InkToolStateMachine.InkMode = InkToolStateMachine.InkMode.WRITE
    var brushSpec: BrushSpec = BuiltInBrushPresets.BALLPOINT
    var documentId: String = ""
    var documentRevision: Int = 0
    var eraseRadiusPx: Float = (16f * context.resources.displayMetrics.density).coerceAtLeast(26f)
    var darkAppearance: Boolean = false
        set(value) {
            field = value
            completedView.darkAppearance = value
        }

    /** Optional listener receiving unconsumed hover motion events before fallthrough. */
    var onHoverMotionEvent: ((MotionEvent) -> Unit)? = null

    /** Optional callback fired when a valid stylus/finger stroke begins on this overlay. */
    var onTouchStrokeStarted: (() -> Unit)? = null

    /** When true, single-finger drags in non-READ mode author strokes (2+ fingers still zoom/scroll). */
    var allowFingerDrawing: Boolean = false

    private var activeFingerPointerId: Int = -1

    /** Stable id generator (tests inject deterministic ids). */
    var strokeIdFactory: () -> String = { UUID.randomUUID().toString() }

    private val stateMachine = InkToolStateMachine(InkToolStateMachine.InkMode.WRITE)

    private var currentStrokes: List<InkStroke> = emptyList()
    private var submitVersion: Long = 0L
    // In-flight strokes while pen/finger is down, keyed by MotionEvent pointerId.
    private val activePointerStrokes = HashMap<Int, ActiveStroke>()
    // Already-finished strokes awaiting InProgressStrokesView's async handoff callback,
    // keyed by InProgressStrokeId so rapid subsequent strokes on pointerId=0 never evict them.
    private val pendingFinishStrokes = HashMap<InProgressStrokeId, ActiveStroke>()
    private val lassoPoints = ArrayList<InkPagePoint>(256)
    private var lassoPageIndex: Int = -1
    private var erasingPointerId: Int = -1
    private var lastErasePageIndex: Int = -1
    private var lastErasePagePoint: InkPagePoint? = null

    private class ActiveStroke(
        val inkStrokeId: InProgressStrokeId,
        val strokeId: String,
        val pageIndex: Int,
        val startTimeMillis: Long,
        val spec: BrushSpec,
        val samples: ArrayList<StylusSample>,
    )

    private val onStrokesFinished: (Map<InProgressStrokeId, androidx.ink.strokes.Stroke?>) -> Unit = { finished ->
        if (finished.isNotEmpty()) {
            val versionBefore = submitVersion
            val newlyCommitted = ArrayList<InkStroke>(finished.size)
            try {
                for ((inkId, inkStroke) in finished) {
                    val recorder = pendingFinishStrokes.remove(inkId)
                        ?: activePointerStrokes.entries.firstOrNull { it.value.inkStrokeId == inkId }?.let { entry ->
                            activePointerStrokes.remove(entry.key)
                        }
                        ?: continue
                    if (recorder.samples.isEmpty()) continue
                    val now = System.currentTimeMillis()
                    val domain = InkStroke(
                        id = recorder.strokeId,
                        documentId = documentId,
                        documentRevision = documentRevision,
                        pageIndex = recorder.pageIndex,
                        brushPresetId = recorder.spec.presetId,
                        style = recorder.spec.toStyle(),
                        samples = recorder.samples,
                        bounds = InkPageRect.of(recorder.samples.map { InkPagePoint(it.x, it.y) }),
                        zOrder = nextZOrder(),
                        createdAt = now,
                        updatedAt = now,
                    )
                    newlyCommitted += domain
                    listener?.onStrokeCommitted(domain, inkStroke)
                }
                if (newlyCommitted.isNotEmpty() && submitVersion == versionBefore) {
                    val existingIds = currentStrokes.mapTo(HashSet(currentStrokes.size)) { it.id }
                    val updated = currentStrokes + newlyCommitted.filter { it.id !in existingIds }
                    submitStrokes(updated, transformsFor(updated))
                }
            } finally {
                // Always remove handed-off strokes from wetView so they never remain
                // pinned in viewport coordinates across page changes, erase, or undo.
                wetSurface.removeFinishedStrokes(finished.keys)
            }
        }
    }

    init {
        addView(completedView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(wetSurface.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        wetSurface.setFinishedListener(onStrokesFinished)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        wetSurface.setFinishedListener(onStrokesFinished)
    }

    /** Pushes the current committed strokes (for rendering, erase hit-testing, lasso). */
    fun submitStrokes(strokes: List<InkStroke>, transforms: Map<Int, InkAffineTransform>) {
        submitVersion++
        currentStrokes = strokes
        val maxExistingZ = strokes.maxOfOrNull { it.zOrder } ?: -1
        if (maxExistingZ >= zOrderCounter) {
            zOrderCounter = maxExistingZ + 1
        }
        completedView.submit(strokes, transforms)
    }

    /** Switches tool mode (Write / Erase / Lasso / Read). */
    fun setMode(newMode: InkToolStateMachine.InkMode) {
        if (mode == newMode) return
        mode = newMode
        stateMachine.onEvent(InkToolStateMachine.Event.ModeChanged(newMode))
        if (newMode != InkToolStateMachine.InkMode.LASSO) {
            lassoPoints.clear()
            lassoPageIndex = -1
        }
        if (newMode == InkToolStateMachine.InkMode.READ) {
            cancelActiveWork()
        }
    }

    fun hasUnfinishedStrokes(): Boolean = activePointerStrokes.isNotEmpty() || wetSurface.hasUnfinishedStrokes()

    fun cancelActiveWork() {
        wetSurface.cancelUnfinishedStrokes()
        activePointerStrokes.clear()
        lassoPoints.clear()
        lassoPageIndex = -1
        erasingPointerId = -1
        activeFingerPointerId = -1
        resetEraseTracking()
        stateMachine.onEvent(InkToolStateMachine.Event.Cancel)
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        onHoverMotionEvent?.invoke(event)
        // Never consume hover: the reader's hover-to-word pipeline needs it.
        return false
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_EXIT -> {
                onHoverMotionEvent?.invoke(event)
                return false
            }
            MotionEvent.ACTION_SCROLL -> return false
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        onHoverMotionEvent?.invoke(event)
        // Never consume hover: the reader's hover-to-word pipeline needs it.
        return false
    }

    /**
     * The overlay owns raw input: child views render only and must never double-handle
     * events that we forward explicitly to the authoring surface.
     */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean = onTouchEvent(event)

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val pointerIndex = event.actionIndex
        val pointerId = event.getPointerId(pointerIndex)
        val rawToolType = event.getToolType(pointerIndex)
        val tool = toolKindOf(rawToolType)
        val isPenTool = tool == StylusSample.SampleToolType.STYLUS || rawToolType == MotionEvent.TOOL_TYPE_ERASER
        val isFingerDrawCandidate =
            allowFingerDrawing &&
                mode != InkToolStateMachine.InkMode.READ &&
                !isPenTool &&
                tool == StylusSample.SampleToolType.TOUCH

        return when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (action == MotionEvent.ACTION_DOWN) {
                    activeFingerPointerId = -1
                }
                if (isPenTool) {
                    if (activeFingerPointerId != -1) {
                        cancelActiveWork()
                    }
                    if (mode == InkToolStateMachine.InkMode.READ && isEraserTip(event, pointerIndex) && currentStrokes.isNotEmpty()) {
                        erasingPointerId = pointerId
                        beginEraseAt(event, pointerIndex)
                        true
                    } else {
                        onPenDown(event, pointerIndex, pointerId, tool)
                    }
                } else if (isFingerDrawCandidate && event.pointerCount == 1 && activePointerStrokes.isEmpty() && erasingPointerId == -1) {
                    val accepted = onPenDown(event, pointerIndex, pointerId, tool)
                    if (accepted) {
                        activeFingerPointerId = pointerId
                    }
                    accepted
                } else {
                    if (activeFingerPointerId != -1 && event.pointerCount > 1) {
                        // Second finger arrived (pinch/two-finger pan): hand gesture back to PdfView.
                        cancelActiveWork()
                    }
                    // Palm/finger: swallowed while stylus owns the gesture, otherwise
                    // left to the reader (scroll/zoom/select).
                    activePointerStrokes.isNotEmpty() || erasingPointerId != -1
                }
            }

            MotionEvent.ACTION_MOVE -> {
                var handled = false
                for (i in 0 until event.pointerCount) {
                    val t = toolKindOf(event.getToolType(i))
                    val pid = event.getPointerId(i)
                    val isStylusPtr = t == StylusSample.SampleToolType.STYLUS ||
                        event.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER
                    val ownsActiveWork = pid == activeFingerPointerId ||
                        activePointerStrokes.containsKey(pid) ||
                        erasingPointerId == pid
                    if (isStylusPtr || ownsActiveWork) {
                        onPenMove(event, i, pid, t)
                        handled = true
                    }
                }
                handled || activePointerStrokes.isNotEmpty() || erasingPointerId != -1
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val ownsPointer = isPenTool ||
                    pointerId == activeFingerPointerId ||
                    activePointerStrokes.containsKey(pointerId) ||
                    erasingPointerId == pointerId
                if (ownsPointer) {
                    if (pointerId == activeFingerPointerId) activeFingerPointerId = -1
                    if ((event.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        cancelPointerWork(event, pointerId)
                    } else {
                        onPenUp(event, pointerIndex, pointerId)
                    }
                    true
                } else {
                    activePointerStrokes.isNotEmpty() || erasingPointerId != -1
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                // Framework cancellation: roll back every in-flight stroke.
                cancelAllWorkWithEvent(event)
                true
            }

            else -> false
        }
    }

    private fun onPenDown(event: MotionEvent, pointerIndex: Int, pointerId: Int, tool: StylusSample.SampleToolType): Boolean {
        val isEraser = isEraserTip(event, pointerIndex) || mode == InkToolStateMachine.InkMode.ERASE

        return when {
            mode == InkToolStateMachine.InkMode.READ -> false

            isEraser -> {
                stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
                erasingPointerId = pointerId
                beginEraseAt(event, pointerIndex)
                true
            }

            mode == InkToolStateMachine.InkMode.LASSO -> {
                val pageIndex = coordinateBridge?.pageIndexAt(event.getX(pointerIndex), event.getY(pointerIndex))
                    ?: return false
                stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
                lassoPoints.clear()
                lassoPageIndex = pageIndex
                appendLassoPoint(event, pointerIndex)
                true
            }

            mode == InkToolStateMachine.InkMode.WRITE -> {
                val pageIndex = coordinateBridge?.pageIndexAt(event.getX(pointerIndex), event.getY(pointerIndex))
                    ?: return false
                // Rescue any stale in-flight stroke if a prior UP event was dropped by the OS.
                activePointerStrokes.remove(pointerId)?.let { stale ->
                    pendingFinishStrokes[stale.inkStrokeId] = stale
                    wetSurface.finishStroke(event, pointerId, stale.inkStrokeId)
                }
                if (tool == StylusSample.SampleToolType.STYLUS) {
                    wetSurface.view.requestUnbufferedDispatch(event)
                }
                stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
                val pageScale = pageTransformsProvider(pageIndex)?.scaleX?.takeIf { it.isFinite() && it > 0.1f } ?: 1f
                val scaledThickness = (brushSpec.thickness * pageScale).coerceIn(1f, 180f)
                val wetColor = CompletedStrokesView.contrastAdjustedColor(brushSpec.colorArgb, darkAppearance)
                val wetOpacity = if (darkAppearance && brushSpec.kind == InkToolKind.HIGHLIGHTER) {
                    brushSpec.opacity.coerceAtMost(CompletedStrokesView.DARK_HIGHLIGHTER_MAX_OPACITY)
                } else {
                    brushSpec.opacity
                }
                val scaledBrush = brushSpec.copy(
                    thickness = scaledThickness,
                    colorArgb = wetColor,
                    opacity = wetOpacity,
                )
                val inkId = wetSurface.startStroke(event, pointerId, scaledBrush)
                onTouchStrokeStarted?.invoke()
                val recorder = ActiveStroke(
                    inkStrokeId = inkId,
                    strokeId = strokeIdFactory(),
                    pageIndex = pageIndex,
                    startTimeMillis = event.eventTime,
                    spec = brushSpec,
                    samples = ArrayList(128),
                )
                recordSamples(recorder, event, pointerIndex)
                activePointerStrokes[pointerId] = recorder
                true
            }

            else -> false
        }
    }

    private fun onPenMove(event: MotionEvent, pointerIndex: Int, pointerId: Int, tool: StylusSample.SampleToolType) {
        val isEraser = isEraserTip(event, pointerIndex) || mode == InkToolStateMachine.InkMode.ERASE
        when {
            erasingPointerId == pointerId -> eraseMoveTo(event, pointerIndex)

            activePointerStrokes.containsKey(pointerId) -> {
                val recorder = activePointerStrokes[pointerId] ?: return
                wetSurface.addToStroke(event, pointerId, recorder.inkStrokeId)
                recordSamples(recorder, event, pointerIndex)
            }

            mode == InkToolStateMachine.InkMode.LASSO && lassoPageIndex >= 0 -> {
                appendLassoPoint(event, pointerIndex)
            }

            isEraser && erasingPointerId == -1 -> {
                erasingPointerId = pointerId
                beginEraseAt(event, pointerIndex)
            }
        }
    }

    private fun onPenUp(event: MotionEvent, pointerIndex: Int, pointerId: Int) {
        when {
            erasingPointerId == pointerId -> {
                eraseMoveTo(event, pointerIndex)
                erasingPointerId = -1
                resetEraseTracking()
                stateMachine.onEvent(InkToolStateMachine.Event.PenUp)
            }

            mode == InkToolStateMachine.InkMode.LASSO && lassoPageIndex >= 0 -> {
                appendLassoPoint(event, pointerIndex)
                closeLasso()
                stateMachine.onEvent(InkToolStateMachine.Event.PenUp)
            }

            else -> {
                // Move recorder into pendingFinishStrokes keyed by InProgressStrokeId BEFORE
                // calling finishStroke (both synchronous fakes and async debounced handoffs lookup there).
                val recorder = activePointerStrokes.remove(pointerId) ?: return
                recordSamples(recorder, event, pointerIndex)
                pendingFinishStrokes[recorder.inkStrokeId] = recorder
                wetSurface.finishStroke(event, pointerId, recorder.inkStrokeId)
                stateMachine.onEvent(InkToolStateMachine.Event.PenUp)
            }
        }
    }

    private fun cancelPointerWork(event: MotionEvent, pointerId: Int) {
        activePointerStrokes.remove(pointerId)?.let { recorder ->
            wetSurface.cancelStroke(recorder.inkStrokeId, event)
        }
        if (erasingPointerId == pointerId) {
            erasingPointerId = -1
            resetEraseTracking()
        }
        if (mode == InkToolStateMachine.InkMode.LASSO) {
            lassoPoints.clear()
            lassoPageIndex = -1
        }
        stateMachine.onEvent(InkToolStateMachine.Event.Cancel)
    }

    private fun cancelAllWorkWithEvent(event: MotionEvent) {
        for (recorder in activePointerStrokes.values) {
            wetSurface.cancelStroke(recorder.inkStrokeId, event)
        }
        activePointerStrokes.clear()
        lassoPoints.clear()
        lassoPageIndex = -1
        erasingPointerId = -1
        activeFingerPointerId = -1
        resetEraseTracking()
        stateMachine.onEvent(InkToolStateMachine.Event.Cancel)
    }

    private fun recordSamples(recorder: ActiveStroke, event: MotionEvent, pointerIndex: Int) {
        val start = recorder.startTimeMillis
        fun appendSample(page: InkPagePoint, rawElapsed: Long, historyIndex: Int, historical: Boolean) {
            val prev = recorder.samples.lastOrNull()
            val elapsed = rawElapsed.coerceAtLeast(prev?.elapsedTimeMillis ?: 0L)
            if (prev != null && elapsed == prev.elapsedTimeMillis && page.x == prev.x && page.y == prev.y) {
                return
            }
            recorder.samples += sampleOf(page, event, pointerIndex, elapsed, historyIndex, historical)
        }
        for (h in 0 until event.historySize) {
            val page = viewportToPageFor(
                recorder.pageIndex,
                event.getHistoricalX(pointerIndex, h),
                event.getHistoricalY(pointerIndex, h),
            ) ?: continue
            appendSample(page, event.getHistoricalEventTime(h) - start, h, historical = true)
        }
        val page = viewportToPageFor(recorder.pageIndex, event.getX(pointerIndex), event.getY(pointerIndex)) ?: return
        appendSample(page, event.eventTime - start, -1, historical = false)
    }

    private fun viewportToPageFor(pageIndex: Int, viewX: Float, viewY: Float): InkPagePoint? {
        val transform = pageTransformsProvider(pageIndex)
        if (transform != null &&
            transform.scaleX.isFinite() &&
            transform.scaleY.isFinite() &&
            transform.scaleX != 0f &&
            transform.scaleY != 0f
        ) {
            return transform.viewportToPage(InkPagePoint(viewX, viewY))
        }
        val bridge = coordinateBridge ?: return null
        val hitPage = bridge.pageIndexAt(viewX, viewY)
        return if (hitPage == null || hitPage == pageIndex) bridge.viewportToPage(viewX, viewY) else null
    }

    private fun transformsFor(strokes: List<InkStroke>): Map<Int, InkAffineTransform> =
        strokes.asSequence()
            .map { it.pageIndex }
            .distinct()
            .mapNotNull { page -> pageTransformsProvider(page)?.let { page to it } }
            .toMap()

    private fun sampleOf(
        page: InkPagePoint,
        event: MotionEvent,
        pointerIndex: Int,
        elapsed: Long,
        historyIndex: Int,
        historical: Boolean,
    ): StylusSample {
        val tool = toolKindOf(event.getToolType(pointerIndex))
        val stylusLike = tool == StylusSample.SampleToolType.STYLUS
        val halfPi = (Math.PI / 2.0).toFloat()
        val rawPressure = if (stylusLike) {
            if (historical) event.getHistoricalPressure(pointerIndex, historyIndex) else event.getPressure(pointerIndex)
        } else null
        val pressure = rawPressure?.takeIf { it.isFinite() }?.coerceIn(0f, 1f)
        // Historical axis values need API 29; below that, historical tilt/orientation
        // are recorded as unknown (null) rather than invented zeros.
        val canReadHistoricalAxes = android.os.Build.VERSION.SDK_INT >= 29
        val rawTilt = if (!stylusLike) {
            null
        } else if (historical) {
            if (canReadHistoricalAxes) event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointerIndex, historyIndex) else null
        } else {
            event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex)
        }
        val tilt = rawTilt?.takeIf { it.isFinite() }?.coerceIn(0f, halfPi)
        val rawOrientation = if (!stylusLike) {
            null
        } else if (historical) {
            if (canReadHistoricalAxes) {
                event.getHistoricalAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex, historyIndex)
            } else {
                null
            }
        } else {
            event.getAxisValue(MotionEvent.AXIS_ORIENTATION, pointerIndex)
        }
        // MotionEvent.AXIS_ORIENTATION spans [-π, π], whereas androidx.ink StrokeInput requires [0, 2π).
        val orientation = rawOrientation?.takeIf { it.isFinite() }?.let { rad ->
            val twoPi = (Math.PI * 2.0).toFloat()
            val converted = (rad + 2.5f * Math.PI.toFloat()).mod(twoPi)
            if (converted >= twoPi) 0f else converted
        }
        return StylusSample(
            x = page.x,
            y = page.y,
            pressure = pressure,
            tiltRadians = tilt,
            orientationRadians = orientation,
            elapsedTimeMillis = elapsed,
            toolType = tool,
        )
    }

    private fun appendLassoPoint(event: MotionEvent, pointerIndex: Int) {
        val targetPage = lassoPageIndex.takeIf { it >= 0 } ?: return
        for (h in 0 until event.historySize) {
            val pt = viewportToPageFor(targetPage, event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h))
                ?: continue
            if (lassoPoints.isEmpty() || lassoPoints.last() != pt) lassoPoints.add(pt)
        }
        val page = viewportToPageFor(targetPage, event.getX(pointerIndex), event.getY(pointerIndex)) ?: return
        if (lassoPoints.isEmpty() || lassoPoints.last() != page) lassoPoints.add(page)
    }

    private fun closeLasso() {
        val targetPage = lassoPageIndex
        lassoPageIndex = -1
        if (lassoPoints.size >= 3) {
            val candidates = if (targetPage >= 0) {
                currentStrokes.filter { it.pageIndex == targetPage }
            } else {
                currentStrokes
            }
            val selection = InkSelectionController().select(lassoPoints.toList(), candidates)
            listener?.onLassoSelection(lassoPoints.toList(), selection.map { it.id })
        }
        lassoPoints.clear()
    }

    private fun beginEraseAt(event: MotionEvent, pointerIndex: Int) {
        resetEraseTracking()
        eraseAt(event.getX(pointerIndex), event.getY(pointerIndex))
    }

    private fun eraseMoveTo(event: MotionEvent, pointerIndex: Int) {
        val hitSet = LinkedHashSet<String>()
        for (h in 0 until event.historySize) {
            collectEraseHitsAt(
                event.getHistoricalX(pointerIndex, h),
                event.getHistoricalY(pointerIndex, h),
                hitSet,
            )
        }
        collectEraseHitsAt(event.getX(pointerIndex), event.getY(pointerIndex), hitSet)
        commitErasedHits(hitSet)
    }

    private fun eraseAt(viewX: Float, viewY: Float) {
        val hitSet = LinkedHashSet<String>()
        collectEraseHitsAt(viewX, viewY, hitSet)
        commitErasedHits(hitSet)
    }

    private fun resetEraseTracking() {
        lastErasePageIndex = -1
        lastErasePagePoint = null
    }

    private fun collectEraseHitsAt(viewX: Float, viewY: Float, outHits: MutableSet<String>) {
        val bridge = coordinateBridge ?: return
        val pageIndex = bridge.pageIndexAt(viewX, viewY)
        if (pageIndex == null) {
            resetEraseTracking()
            return
        }
        val point = viewportToPageFor(pageIndex, viewX, viewY) ?: run {
            resetEraseTracking()
            return
        }
        val scaleX = pageTransformsProvider(pageIndex)?.scaleX?.takeIf { it.isFinite() && it > 0.01f } ?: 1f
        val baseRadiusPoints = eraseRadiusPx / scaleX
        val segStart = if (lastErasePageIndex == pageIndex) lastErasePagePoint ?: point else point
        outHits.addAll(
            StrokeEraseMatcher.findHitIds(
                strokes = currentStrokes,
                pageIndex = pageIndex,
                segStart = segStart,
                segEnd = point,
                baseRadiusPoints = baseRadiusPoints,
                alreadyErased = outHits,
            ),
        )
        lastErasePageIndex = pageIndex
        lastErasePagePoint = point
    }

    private fun commitErasedHits(hitSet: Set<String>) {
        if (hitSet.isEmpty()) return
        val hitIds = hitSet.toList()
        currentStrokes = currentStrokes.filter { it.id !in hitSet }
        completedView.submit(currentStrokes, transformsFor(currentStrokes))
        listener?.onStrokesEraseRequested(hitIds)
    }

    private fun toolKindOf(toolType: Int): StylusSample.SampleToolType = when (toolType) {
        MotionEvent.TOOL_TYPE_STYLUS,
        MotionEvent.TOOL_TYPE_ERASER,
        -> StylusSample.SampleToolType.STYLUS
        MotionEvent.TOOL_TYPE_MOUSE -> StylusSample.SampleToolType.MOUSE
        MotionEvent.TOOL_TYPE_FINGER -> StylusSample.SampleToolType.TOUCH
        else -> StylusSample.SampleToolType.UNKNOWN
    }

    private fun isEraserTip(event: MotionEvent, pointerIndex: Int): Boolean =
        event.getToolType(pointerIndex) == MotionEvent.TOOL_TYPE_ERASER ||
            (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) != 0

    /** Monotonic z-order within one document session. */
    private var zOrderCounter = 0
    private fun nextZOrder(): Int = zOrderCounter++

    override fun onDetachedFromWindow() {
        wetSurface.setFinishedListener(null)
        completedView.release()
        super.onDetachedFromWindow()
    }
}