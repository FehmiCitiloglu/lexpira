package com.lexpira.core.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Matrix
import android.util.AttributeSet
import android.view.MotionEvent
import android.view.View
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.ink.authoring.InProgressStrokesView
import androidx.ink.brush.InputToolType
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
class InkOverlayView @JvmOverloads constructor(
    context: Context,
    attrs: AttributeSet? = null,
) : FrameLayout(context, attrs) {

    interface Listener {
        fun onStrokeCommitted(stroke: InkStroke, inkRender: androidx.ink.strokes.Stroke)
        fun onStrokesEraseRequested(strokeIds: List<String>)
        fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>)
    }

    private val completedView = CompletedStrokesView(context)
    private val wetView = InProgressStrokesView(context)

    var listener: Listener? = null
    var coordinateBridge: InkCoordinateBridge? = null
    var pageTransformsProvider: (Int) -> InkAffineTransform? = { null }

    private var mode: InkToolStateMachine.InkMode = InkToolStateMachine.InkMode.WRITE
    var brushSpec: BrushSpec = BuiltInBrushPresets.BALLPOINT
    var documentId: String = ""
    var documentRevision: Int = 0
    var eraseRadiusPx: Float = 26f
    var darkAppearance: Boolean = false
        set(value) {
            field = value
            completedView.darkAppearance = value
        }

    /** Optional listener receiving unconsumed hover motion events before fallthrough. */
    var onHoverMotionEvent: ((MotionEvent) -> Unit)? = null

    /** When true, single-finger drags in non-READ mode author strokes (2+ fingers still zoom/scroll). */
    var allowFingerDrawing: Boolean = false

    private var activeFingerPointerId: Int = -1

    /** Stable id generator (tests inject deterministic ids). */
    var strokeIdFactory: () -> String = { UUID.randomUUID().toString() }

    private val stateMachine = InkToolStateMachine(InkToolStateMachine.InkMode.WRITE)

    private var currentStrokes: List<InkStroke> = emptyList()
    private val activeStrokes = HashMap<Int, ActiveStroke>()
    private val lassoPoints = ArrayList<InkPagePoint>(256)
    private var erasingPointerId: Int = -1

    private class ActiveStroke(
        val inkStrokeId: InProgressStrokeId,
        val strokeId: String,
        val pageIndex: Int,
        val startTimeMillis: Long,
        val spec: BrushSpec,
        val samples: ArrayList<StylusSample>,
    )

    private val finishedListener = object : InProgressStrokesFinishedListener {
        override fun onStrokesFinished(finished: Map<InProgressStrokeId, androidx.ink.strokes.Stroke>) {
            for ((inkId, inkStroke) in finished) {
                val recorder = activeStrokes.values.firstOrNull { it.inkStrokeId == inkId } ?: continue
                activeStrokes.values.removeAll { it.inkStrokeId == inkId }
                if (recorder.samples.isEmpty()) continue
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
                    createdAt = System.currentTimeMillis(),
                    updatedAt = System.currentTimeMillis(),
                )
                listener?.onStrokeCommitted(domain, inkStroke)
            }
        }
    }

    init {
        addView(completedView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(wetView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        wetView.addFinishedStrokesListener(finishedListener)
    }

    /** Pushes the current committed strokes (for rendering, erase hit-testing, lasso). */
    fun submitStrokes(strokes: List<InkStroke>, transforms: Map<Int, InkAffineTransform>) {
        currentStrokes = strokes
        completedView.submit(strokes, transforms)
    }

    /** Switches tool mode (Write / Erase / Lasso / Read). */
    fun setMode(newMode: InkToolStateMachine.InkMode) {
        mode = newMode
        stateMachine.onEvent(InkToolStateMachine.Event.ModeChanged(newMode))
        if (newMode != InkToolStateMachine.InkMode.LASSO) lassoPoints.clear()
        if (newMode == InkToolStateMachine.InkMode.READ) {
            cancelActiveWork()
        }
    }

    fun hasUnfinishedStrokes(): Boolean = activeStrokes.isNotEmpty() || wetView.hasUnfinishedStrokes()

    fun cancelActiveWork() {
        wetView.cancelUnfinishedStrokes()
        activeStrokes.clear()
        lassoPoints.clear()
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
                    if (mode == InkToolStateMachine.InkMode.READ && isEraserTip(event, pointerIndex) && currentStrokes.isNotEmpty()) {
                        erasingPointerId = pointerId
                        eraseAt(event.getX(pointerIndex), event.getY(pointerIndex))
                        true
                    } else {
                        onPenDown(event, pointerIndex, pointerId, tool)
                    }
                } else if (isFingerDrawCandidate && event.pointerCount == 1 && activeStrokes.isEmpty() && erasingPointerId == -1) {
                    activeFingerPointerId = pointerId
                    onPenDown(event, pointerIndex, pointerId, tool)
                } else {
                    if (activeFingerPointerId != -1 && event.pointerCount > 1) {
                        // Second finger arrived (pinch/two-finger pan): hand gesture back to PdfView.
                        cancelActiveWork()
                        activeFingerPointerId = -1
                    }
                    // Palm/finger: swallowed while stylus owns the gesture, otherwise
                    // left to the reader (scroll/zoom/select).
                    activeStrokes.isNotEmpty() || erasingPointerId != -1
                }
            }

            MotionEvent.ACTION_MOVE -> {
                var handled = false
                for (i in 0 until event.pointerCount) {
                    val t = toolKindOf(event.getToolType(i))
                    val pid = event.getPointerId(i)
                    val isStylusPtr = t == StylusSample.SampleToolType.STYLUS ||
                        event.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER
                    if (isStylusPtr || (allowFingerDrawing && pid == activeFingerPointerId)) {
                        onPenMove(event, i, pid, t)
                        handled = true
                    }
                }
                handled || activeStrokes.isNotEmpty() || erasingPointerId != -1
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                if (isPenTool || (allowFingerDrawing && pointerId == activeFingerPointerId)) {
                    if (pointerId == activeFingerPointerId) activeFingerPointerId = -1
                    onPenUp(event, pointerIndex, pointerId)
                    true
                } else {
                    activeStrokes.isNotEmpty() || erasingPointerId != -1
                }
            }

            MotionEvent.ACTION_CANCEL -> {
                // Framework cancellation: roll back every in-flight stroke.
                for (recorder in activeStrokes.values) {
                    wetView.cancelStroke(recorder.inkStrokeId, event)
                }
                activeStrokes.clear()
                lassoPoints.clear()
                erasingPointerId = -1
                stateMachine.onEvent(InkToolStateMachine.Event.Cancel)
                true
            }

            else -> false
        }
    }

    private fun onPenDown(event: MotionEvent, pointerIndex: Int, pointerId: Int, tool: StylusSample.SampleToolType): Boolean {
        stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
        val isEraser = isEraserTip(event, pointerIndex) || mode == InkToolStateMachine.InkMode.ERASE

        return when {
            mode == InkToolStateMachine.InkMode.READ -> false

            isEraser -> {
                erasingPointerId = pointerId
                eraseAt(event.getX(pointerIndex), event.getY(pointerIndex))
                true
            }

            mode == InkToolStateMachine.InkMode.LASSO -> {
                lassoPoints.clear()
                appendLassoPoint(event, pointerIndex)
                true
            }

            mode == InkToolStateMachine.InkMode.WRITE -> {
                val pageIndex = coordinateBridge?.pageIndexAt(event.getX(pointerIndex), event.getY(pointerIndex)) ?: 0
                val pageScale = pageTransformsProvider(pageIndex)?.scaleX?.takeIf { it.isFinite() && it > 0.1f } ?: 1f
                val scaledBrush = brushSpec.copy(thickness = (brushSpec.thickness * pageScale).coerceIn(1f, 180f))
                val wetColorOverride = if (darkAppearance && !isLightInk(scaledBrush.colorArgb)) {
                    liftDarkWetInkColor(scaledBrush.colorArgb, scaledBrush.opacity)
                } else {
                    null
                }
                val brush = InkBrushFactory.createBrush(scaledBrush, wetColorOverride)
                val inkId = wetView.startStroke(event, pointerId, brush, Matrix(), Matrix())
                val recorder = ActiveStroke(
                    inkStrokeId = inkId,
                    strokeId = strokeIdFactory(),
                    pageIndex = pageIndex,
                    startTimeMillis = event.eventTime,
                    spec = brushSpec,
                    samples = ArrayList(128),
                )
                recordSamples(recorder, event, pointerIndex)
                activeStrokes[pointerId] = recorder
                true
            }

            else -> false
        }
    }

    private fun onPenMove(event: MotionEvent, pointerIndex: Int, pointerId: Int, tool: StylusSample.SampleToolType) {
        val isEraser = isEraserTip(event, pointerIndex) || mode == InkToolStateMachine.InkMode.ERASE
        when {
            isEraser -> {
                if (erasingPointerId == pointerId || erasingPointerId == -1) {
                    erasingPointerId = pointerId
                    eraseAt(event.getX(pointerIndex), event.getY(pointerIndex))
                }
            }

            mode == InkToolStateMachine.InkMode.LASSO -> appendLassoPoint(event, pointerIndex)

            else -> {
                val recorder = activeStrokes[pointerId] ?: return
                wetView.addToStroke(event, pointerIndex, recorder.inkStrokeId, event)
                recordSamples(recorder, event, pointerIndex)
            }
        }
    }

    private fun onPenUp(event: MotionEvent, pointerIndex: Int, pointerId: Int) {
        when {
            erasingPointerId == pointerId -> {
                erasingPointerId = -1
                stateMachine.onEvent(InkToolStateMachine.Event.PenUp)
            }

            mode == InkToolStateMachine.InkMode.LASSO -> {
                appendLassoPoint(event, pointerIndex)
                closeLasso()
                stateMachine.onEvent(InkToolStateMachine.Event.PenUp)
            }

            else -> {
                // Keep the recorder alive until InProgressStrokesView confirms the
                // finished stroke; the finished listener is the single commit path.
                val recorder = activeStrokes[pointerId] ?: return
                wetView.finishStroke(event, pointerIndex, recorder.inkStrokeId)
                recordSamples(recorder, event, pointerIndex)
                stateMachine.onEvent(InkToolStateMachine.Event.PenUp)
            }
        }
    }

    private fun recordSamples(recorder: ActiveStroke, event: MotionEvent, pointerIndex: Int) {
        val bridge = coordinateBridge ?: return
        val start = recorder.startTimeMillis
        for (h in 0 until event.historySize) {
            val page = bridge.viewportToPage(event.getHistoricalX(pointerIndex, h), event.getHistoricalY(pointerIndex, h))
                ?: continue
            recorder.samples += sampleOf(page, event, pointerIndex, event.getHistoricalEventTime(h) - start, h, historical = true)
        }
        val page = bridge.viewportToPage(event.getX(pointerIndex), event.getY(pointerIndex)) ?: return
        recorder.samples += sampleOf(page, event, pointerIndex, event.eventTime - start, -1, historical = false)
    }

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
        val pressure = if (stylusLike) {
            if (historical) event.getHistoricalPressure(pointerIndex, historyIndex) else event.getPressure(pointerIndex)
        } else null
        // Historical axis values need API 29; below that, historical tilt/orientation
        // are recorded as unknown (null) rather than invented zeros.
        val canReadHistoricalAxes = android.os.Build.VERSION.SDK_INT >= 29
        val tilt = if (!stylusLike) {
            null
        } else if (historical) {
            if (canReadHistoricalAxes) event.getHistoricalAxisValue(MotionEvent.AXIS_TILT, pointerIndex, historyIndex) else null
        } else {
            event.getAxisValue(MotionEvent.AXIS_TILT, pointerIndex)
        }
        val orientation = if (!stylusLike) {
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
        val bridge = coordinateBridge ?: return
        val page = bridge.viewportToPage(event.getX(pointerIndex), event.getY(pointerIndex)) ?: return
        if (lassoPoints.isEmpty() || lassoPoints.last() != page) lassoPoints.add(page)
    }

    private fun closeLasso() {
        if (lassoPoints.size >= 3) {
            val selection = InkSelectionController().select(lassoPoints.toList(), currentStrokes)
            listener?.onLassoSelection(lassoPoints.toList(), selection.map { it.id })
        }
        lassoPoints.clear()
    }

    private fun eraseAt(viewX: Float, viewY: Float) {
        val bridge = coordinateBridge ?: return
        val pageIndex = bridge.pageIndexAt(viewX, viewY) ?: return
        val point = bridge.viewportToPage(viewX, viewY) ?: return
        val transform = pageTransformsProvider(pageIndex) ?: return
        val radiusPoints = eraseRadiusPx / transform.scaleX
        val hit = currentStrokes.filter { it.pageIndex == pageIndex && strokeNear(it, point, radiusPoints) }
        if (hit.isNotEmpty()) {
            listener?.onStrokesEraseRequested(hit.map { it.id })
        }
    }

    /** Whole-stroke erase: distance from the point to the stroke polyline. */
    private fun strokeNear(stroke: InkStroke, point: InkPagePoint, radius: Float): Boolean {
        val expanded = InkPageRect(
            stroke.bounds.left - radius, stroke.bounds.top - radius,
            stroke.bounds.right + radius, stroke.bounds.bottom + radius,
        )
        if (!expanded.contains(point.x, point.y)) return false
        val pts = stroke.samples
        for (i in 0 until pts.size - 1) {
            if (distanceToSegment(point, InkPagePoint(pts[i].x, pts[i].y), InkPagePoint(pts[i + 1].x, pts[i + 1].y)) <= radius) {
                return true
            }
        }
        return pts.isNotEmpty() && distanceToSegment(
            point,
            InkPagePoint(pts.last().x, pts.last().y),
            InkPagePoint(pts.last().x, pts.last().y),
        ) <= radius
    }

    private fun distanceToSegment(p: InkPagePoint, a: InkPagePoint, b: InkPagePoint): Float {
        val abx = b.x - a.x
        val aby = b.y - a.y
        val apx = p.x - a.x
        val apy = p.y - a.y
        val abLenSq = abx * abx + aby * aby
        val t = if (abLenSq == 0f) 0f else ((apx * abx + apy * aby) / abLenSq).coerceIn(0f, 1f)
        val cx = a.x + t * abx
        val cy = a.y + t * aby
        val dx = p.x - cx
        val dy = p.y - cy
        return kotlin.math.sqrt(dx * dx + dy * dy)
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

    private fun isLightInk(argb: Int): Boolean {
        val r = ((argb ushr 16) and 0xFF) / 255f
        val g = ((argb ushr 8) and 0xFF) / 255f
        val b = (argb and 0xFF) / 255f
        return (0.299f * r + 0.587f * g + 0.114f * b) >= 0.25f
    }

    private fun liftDarkWetInkColor(argb: Int, opacity: Float): Int {
        val a = (opacity.coerceIn(0f, 1f) * 255f).toInt().coerceIn(0, 255)
        val r = 255 - ((argb ushr 16) and 0xFF)
        val g = 255 - ((argb ushr 8) and 0xFF)
        val b = 255 - (argb and 0xFF)
        return (a shl 24) or (r shl 16) or (g shl 8) or b
    }

    /** Monotonic z-order within one document session. */
    private var zOrderCounter = 0
    private fun nextZOrder(): Int = zOrderCounter++

    override fun onDetachedFromWindow() {
        wetView.removeFinishedStrokesListener(finishedListener)
        completedView.release()
        super.onDetachedFromWindow()
    }
}