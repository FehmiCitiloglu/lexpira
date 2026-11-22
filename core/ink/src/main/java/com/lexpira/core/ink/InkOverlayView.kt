package com.lexpira.core.ink

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Canvas
import android.graphics.DashPathEffect
import android.graphics.Paint
import android.graphics.Path
import android.graphics.RectF
import android.util.AttributeSet
import android.view.MotionEvent
import android.widget.FrameLayout
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.authoring.InProgressStrokesFinishedListener
import androidx.input.motionprediction.MotionEventPredictor
import java.util.UUID
import kotlin.math.hypot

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
        fun onStrokesCommitted(
            strokes: List<InkStroke>,
            inkRenders: Map<String, androidx.ink.strokes.Stroke> = emptyMap(),
        ) {
            for (stroke in strokes) {
                onStrokeCommitted(stroke, inkRenders[stroke.id])
            }
        }
        fun onStrokesEraseRequested(strokeIds: List<String>)
        fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>)
        fun onLassoCompleted(region: LassoRegion?, strokeIds: List<String>) {
            onLassoSelection(region?.points.orEmpty(), strokeIds)
        }
        fun onLassoCleared() {}
        fun onSelectionDragged(pageIndex: Int, pageDx: Float, pageDy: Float) {}
        fun onSelectionResized(pageIndex: Int, scale: Float) {}
    }

    var listener: Listener? = null
    var coordinateBridge: InkCoordinateBridge? = null
    var pageTransformsProvider: (Int) -> InkAffineTransform? = { null }
    var onSelectionScreenBoundsChanged: ((RectF?) -> Unit)? = null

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
    private val density = context.resources.displayMetrics.density.coerceAtLeast(1f)
    private val motionPredictor: MotionEventPredictor? by lazy(LazyThreadSafetyMode.NONE) {
        runCatching { MotionEventPredictor.newInstance(this) }.getOrNull()
    }
    private var predictorTrackingStream: Boolean = false
    private var predictorPointerId: Int = MotionEvent.INVALID_POINTER_ID
    private var stylusHoverActive: Boolean = false
    private var lastStylusActivityTimeMs: Long = Long.MIN_VALUE
    private val swallowedPalmPointerIds = HashSet<Int>()

    private var currentStrokes: List<InkStroke> = emptyList()
    private var pageTransformsSnapshot: Map<Int, InkAffineTransform> = emptyMap()
    private var selectedStrokeIds: Set<String> = emptySet()
    // In-flight strokes while pen/finger is down, keyed by MotionEvent pointerId.
    private val activePointerStrokes = HashMap<Int, ActiveStroke>()
    // Already-finished strokes awaiting InProgressStrokesView's async handoff callback,
    // keyed by InProgressStrokeId so rapid subsequent strokes on pointerId=0 never evict them.
    private val pendingFinishStrokes = HashMap<InProgressStrokeId, ActiveStroke>()
    private val lassoPoints = ArrayList<InkPagePoint>(256)
    private val lassoScreenPoints = ArrayList<InkPagePoint>(256)
    private var lassoPageIndex: Int = -1
    private var lassoPointerId: Int = -1
    private var lassoTransform: InkAffineTransform? = null
    private var selectedArea: LassoRegion? = null
    private val areaScreenPoints = ArrayList<InkPagePoint>(256)
    private var erasingPointerId: Int = -1
    private var lastErasePageIndex: Int = -1
    private var lastErasePagePoint: InkPagePoint? = null
    private var eraserCursorViewPos: InkPagePoint? = null
    private var isDraggingSelection = false
    private var dragSelectionPointerId: Int = -1
    private var dragSelectionPageIndex: Int = -1
    private var dragStartViewX: Float = 0f
    private var dragStartViewY: Float = 0f
    private var dragCurrentDx: Float = 0f
    private var dragCurrentDy: Float = 0f
    private var isResizingSelection = false
    private var resizeSelectionPointerId: Int = -1
    private var resizeInitialRadius: Float = 1f
    private var resizeCurrentScale: Float = 1f
    private val selectionBaseViewRect = RectF()
    private val selectionDrawRect = RectF()
    private val lassoPath = Path()
    private val lassoFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x162563EB
    }
    private val lassoHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 5f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xB3FFFFFF.toInt()
    }
    private val lassoPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 2.2f * density
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
        color = 0xFF1D4ED8.toInt()
        pathEffect = DashPathEffect(floatArrayOf(9f * density, 6f * density), 0f)
    }
    private val lassoChordPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.4f * density
        strokeCap = Paint.Cap.ROUND
        color = 0x801D4ED8.toInt()
        pathEffect = DashPathEffect(floatArrayOf(5f * density, 5f * density), 0f)
    }
    private val selectionBoxHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 4f * density
        color = 0xCCFFFFFF.toInt()
    }
    private val selectionBoxPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = 0xFF1D4ED8.toInt()
        pathEffect = DashPathEffect(floatArrayOf(7f * density, 5f * density), 0f)
    }
    private val selectionHandleFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0xFFFFFFFF.toInt()
    }
    private val selectionHandleStrokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = 0xFF1D4ED8.toInt()
    }
    private val eraserCursorHaloPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 3.5f * density
        color = 0xD0FFFFFF.toInt()
    }
    private val eraserCursorPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
        strokeWidth = 1.8f * density
        color = 0xFFDC2626.toInt()
    }
    private val eraserCursorFillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = 0x1FDC2626
    }

    private class ActiveStroke(
        val inkStrokeId: InProgressStrokeId,
        val strokeId: String,
        val pageIndex: Int,
        val startTimeMillis: Long,
        val spec: BrushSpec,
        val samples: ArrayList<StylusSample>,
        var cachedTransform: InkAffineTransform? = null,
        val startedInPageSpace: Boolean = false,
    )

    private val onStrokesFinished: (Map<InProgressStrokeId, androidx.ink.strokes.Stroke?>) -> Unit = { finished ->
        if (finished.isNotEmpty()) {
            val newlyCommitted = ArrayList<InkStroke>(finished.size)
            val handedOffRenders = HashMap<String, androidx.ink.strokes.Stroke>(finished.size)
            try {
                for ((inkId, inkStroke) in finished) {
                    val recorder = pendingFinishStrokes.remove(inkId)
                        ?: activePointerStrokes.entries.firstOrNull { it.value.inkStrokeId == inkId }?.let { entry ->
                            activePointerStrokes.remove(entry.key)
                        }
                        ?: continue
                    if (recorder.samples.isEmpty()) continue
                    val domain = buildDomainStroke(recorder)
                    if (inkStroke != null && recorder.startedInPageSpace) {
                        completedView.cacheHandedOffStroke(domain, inkStroke)
                    }
                    if (inkStroke != null) {
                        handedOffRenders[domain.id] = inkStroke
                    }
                    newlyCommitted += domain
                }
                if (newlyCommitted.isNotEmpty()) {
                    // Submit to CompletedStrokesView synchronously BEFORE notifying the ViewModel or
                    // removing from wetView so the dry layer owns the exact same HWUI frame with no flicker.
                    val existingIds = currentStrokes.mapTo(HashSet(currentStrokes.size)) { it.id }
                    val appended = newlyCommitted.filter { it.id !in existingIds }
                    if (appended.isNotEmpty()) {
                        val updated = currentStrokes + appended
                        submitStrokes(updated, transformsFor(updated))
                    }
                    listener?.onStrokesCommitted(newlyCommitted, handedOffRenders)
                }
            } finally {
                // Always remove handed-off strokes from wetView so they never remain
                // pinned in viewport coordinates across page changes, erase, or undo.
                wetSurface.removeFinishedStrokes(finished.keys)
            }
        }
    }

    private fun buildDomainStroke(recorder: ActiveStroke): InkStroke {
        val now = System.currentTimeMillis()
        return InkStroke(
            id = recorder.strokeId,
            documentId = documentId,
            documentRevision = documentRevision,
            pageIndex = recorder.pageIndex,
            brushPresetId = recorder.spec.presetId,
            style = recorder.spec.toStyle(),
            samples = recorder.samples,
            bounds = boundsOfSamples(recorder.samples),
            zOrder = nextZOrder(),
            createdAt = now,
            updatedAt = now,
        )
    }

    private fun commitRecoveredStroke(stale: ActiveStroke) {
        if (stale.samples.isEmpty()) return
        val domain = buildDomainStroke(stale)
        if (currentStrokes.none { it.id == domain.id }) {
            val updated = currentStrokes + domain
            submitStrokes(updated, transformsFor(updated))
        }
        listener?.onStrokesCommitted(listOf(domain))
    }

    init {
        setWillNotDraw(false)
        addView(completedView, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        addView(wetSurface.view, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        wetSurface.setFinishedListener(onStrokesFinished)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        wetSurface.setFinishedListener(onStrokesFinished)
        wetSurface.eagerInit()
    }

    /** Pushes the current committed strokes (for rendering, erase hit-testing, lasso). */
    fun submitStrokes(strokes: List<InkStroke>, transforms: Map<Int, InkAffineTransform>) {
        currentStrokes = strokes
        pageTransformsSnapshot = transforms
        val maxExistingZ = strokes.maxOfOrNull { it.zOrder } ?: -1
        if (maxExistingZ >= zOrderCounter) {
            zOrderCounter = maxExistingZ + 1
        }
        completedView.submit(strokes, transforms)
        recomputeSelectionScreenBounds()
        if (selectedStrokeIds.isNotEmpty() || selectedArea != null) {
            invalidate()
        }
    }

    /** Returns true when [strokes] already matches the strokes submitted on this overlay. */
    fun hasSameSubmittedStrokes(strokes: List<InkStroke>): Boolean =
        completedView.matchesSubmittedStrokes(strokes)

    /** Returns true when [pageTransformsSnapshot] covers every page referenced by [strokes]. */
    fun hasTransformsForAll(strokes: List<InkStroke>): Boolean {
        for (i in strokes.indices) {
            if (!pageTransformsSnapshot.containsKey(strokes[i].pageIndex)) return false
        }
        return true
    }

    /** Fast pan/zoom/scroll path updating only page transforms without re-sorting strokes. */
    fun updateTransforms(transforms: Map<Int, InkAffineTransform>) {
        if (transforms == pageTransformsSnapshot) return
        if (activePointerStrokes.isEmpty() && pendingFinishStrokes.isNotEmpty()) {
            // Ensure debounced finished strokes hand off immediately before the page scrolls away.
            wetSurface.requestHandoff()
        }
        pageTransformsSnapshot = transforms
        completedView.updateTransforms(transforms)
        recomputeSelectionScreenBounds()
        if (lassoPageIndex >= 0) {
            val activeT = transforms[lassoPageIndex] ?: pageTransformsProvider(lassoPageIndex)
            if (activeT != null) {
                lassoTransform = activeT
                mapPolygonToScreen(lassoPoints, activeT, lassoScreenPoints)
            }
        }
        if (selectedStrokeIds.isNotEmpty() || selectedArea != null || lassoPageIndex >= 0) {
            invalidate()
        }
    }

    /** Updates the highlighted lasso selection box and clears stale drag previews. */
    fun setSelectedStrokeIds(strokeIds: Set<String>) {
        if (selectedStrokeIds == strokeIds && !isDraggingSelection) return
        selectedStrokeIds = strokeIds
        isDraggingSelection = false
        dragSelectionPointerId = -1
        dragSelectionPageIndex = -1
        dragCurrentDx = 0f
        dragCurrentDy = 0f
        completedView.setDragPreviewOffset(emptySet(), 0f, 0f)
        recomputeSelectionScreenBounds()
        invalidate()
    }

    /** Updates the active circled PDF/annotation area selection rendered by [drawSelectionFrame]. */
    fun setSelectedArea(region: LassoRegion?) {
        if (selectedArea == region && !isDraggingSelection) return
        selectedArea = region
        recomputeSelectionScreenBounds()
        invalidate()
    }

    /** Switches tool mode (Write / Erase / Lasso / Read). */
    fun setMode(newMode: InkToolStateMachine.InkMode) {
        if (mode == newMode) return
        val previousMode = mode
        mode = newMode
        stateMachine.onEvent(InkToolStateMachine.Event.ModeChanged(newMode))
        if (previousMode == InkToolStateMachine.InkMode.WRITE && newMode != InkToolStateMachine.InkMode.WRITE) {
            wetSurface.requestHandoff()
        }
        if (newMode != InkToolStateMachine.InkMode.READ) {
            wetSurface.eagerInit()
        }
        if (newMode != InkToolStateMachine.InkMode.LASSO) {
            resetLassoCapture()
            selectedArea = null
            areaScreenPoints.clear()
            endSelectionDragPreview()
            recomputeSelectionScreenBounds()
        }
        if (newMode != InkToolStateMachine.InkMode.ERASE && eraserCursorViewPos != null) {
            eraserCursorViewPos = null
            invalidate()
        }
        if (newMode == InkToolStateMachine.InkMode.READ) {
            cancelActiveWork()
        }
    }

    fun hasUnfinishedStrokes(): Boolean = activePointerStrokes.isNotEmpty() || wetSurface.hasUnfinishedStrokes()

    /**
     * True only while a pointer is actively touching/editing on the overlay.
     * Excludes the post-lift async wet->dry handoff debounce window so hover-to-translate
     * resumes immediately after lifting the S Pen.
     */
    fun isActivelyDrawing(): Boolean =
        activePointerStrokes.isNotEmpty() ||
            erasingPointerId != -1 ||
            lassoPointerId != -1 ||
            isDraggingSelection ||
            isResizingSelection

    fun cancelActiveWork() {
        wetSurface.cancelUnfinishedStrokes()
        activePointerStrokes.clear()
        predictorTrackingStream = false
        predictorPointerId = MotionEvent.INVALID_POINTER_ID
        swallowedPalmPointerIds.clear()
        resetLassoCapture()
        endSelectionDragPreview()
        endSelectionResizePreview()
        erasingPointerId = -1
        activeFingerPointerId = -1
        if (eraserCursorViewPos != null) {
            eraserCursorViewPos = null
        }
        resetEraseTracking()
        invalidate()
        stateMachine.onEvent(InkToolStateMachine.Event.Cancel)
    }

    private fun isWithinStylusPalmGrace(eventTimeMs: Long): Boolean {
        if (stylusHoverActive) return true
        val last = lastStylusActivityTimeMs
        if (last == Long.MIN_VALUE) return false
        val delta = eventTimeMs - last
        return delta in 0L..PALM_REJECTION_GRACE_MS
    }

    private fun updateStylusHoverState(event: MotionEvent) {
        if (event.pointerCount <= 0) return
        val rawTool = event.getToolType(0)
        if (rawTool != MotionEvent.TOOL_TYPE_STYLUS && rawTool != MotionEvent.TOOL_TYPE_ERASER) return
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> {
                stylusHoverActive = true
                lastStylusActivityTimeMs = event.eventTime
            }
            MotionEvent.ACTION_HOVER_EXIT -> stylusHoverActive = false
        }
    }

    override fun dispatchHoverEvent(event: MotionEvent): Boolean {
        updateStylusHoverState(event)
        onHoverMotionEvent?.invoke(event)
        updateEraserHoverCursor(event)
        // Never consume hover: the reader's hover-to-word pipeline needs it.
        return false
    }

    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE,
            MotionEvent.ACTION_HOVER_EXIT -> {
                updateStylusHoverState(event)
                onHoverMotionEvent?.invoke(event)
                updateEraserHoverCursor(event)
                return false
            }
            MotionEvent.ACTION_SCROLL -> return false
        }
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onHoverEvent(event: MotionEvent): Boolean {
        updateStylusHoverState(event)
        onHoverMotionEvent?.invoke(event)
        updateEraserHoverCursor(event)
        // Never consume hover: the reader's hover-to-word pipeline needs it.
        return false
    }

    /**
     * Feeds only eligible writing gesture streams into [MotionEventPredictor] so rejected
     * palm/scroll finger events never flip device prediction state or break stream continuity.
     */
    private fun recordMotionPredictionIfEligible(event: MotionEvent) {
        val action = event.actionMasked
        if (action == MotionEvent.ACTION_DOWN) {
            val idx = event.actionIndex
            val rawTool = event.getToolType(idx)
            val isStylusWrite = rawTool == MotionEvent.TOOL_TYPE_STYLUS &&
                (event.buttonState and MotionEvent.BUTTON_STYLUS_PRIMARY) == 0
            val isAllowedDirectWrite = allowFingerDrawing &&
                (rawTool == MotionEvent.TOOL_TYPE_FINGER || rawTool == MotionEvent.TOOL_TYPE_MOUSE)
            predictorTrackingStream = mode == InkToolStateMachine.InkMode.WRITE &&
                event.pointerCount == 1 &&
                (isStylusWrite || isAllowedDirectWrite)
            predictorPointerId = if (predictorTrackingStream) event.getPointerId(idx) else MotionEvent.INVALID_POINTER_ID
            if (predictorTrackingStream) {
                runCatching { motionPredictor?.record(event) }
            }
            return
        }
        if (!predictorTrackingStream) return
        if (action == MotionEvent.ACTION_UP || action == MotionEvent.ACTION_CANCEL) {
            val shouldRecordEnd = event.pointerCount == 1 &&
                event.getPointerId(event.actionIndex) == predictorPointerId &&
                (event.getToolType(event.actionIndex) != MotionEvent.TOOL_TYPE_FINGER || allowFingerDrawing)
            predictorTrackingStream = false
            predictorPointerId = MotionEvent.INVALID_POINTER_ID
            if (shouldRecordEnd) {
                runCatching { motionPredictor?.record(event) }
            }
            return
        }
        // Any multi-pointer transition (e.g. resting palm touching during stroke) breaks single-pointer
        // prediction continuity; stop tracking for the rest of this stroke so predictions never jump.
        if (
            mode != InkToolStateMachine.InkMode.WRITE ||
            event.pointerCount != 1 ||
            activePointerStrokes.size > 1 ||
            action == MotionEvent.ACTION_POINTER_DOWN ||
            action == MotionEvent.ACTION_POINTER_UP ||
            event.findPointerIndex(predictorPointerId) < 0
        ) {
            predictorTrackingStream = false
            predictorPointerId = MotionEvent.INVALID_POINTER_ID
            return
        }
        val actionTool = event.getToolType(event.actionIndex)
        if (actionTool == MotionEvent.TOOL_TYPE_FINGER && !allowFingerDrawing) {
            predictorTrackingStream = false
            predictorPointerId = MotionEvent.INVALID_POINTER_ID
            return
        }
        runCatching { motionPredictor?.record(event) }
    }

    /**
     * The overlay owns raw input: child views render only and must never double-handle
     * events that we forward explicitly to the authoring surface.
     */
    override fun dispatchTouchEvent(event: MotionEvent): Boolean {
        recordMotionPredictionIfEligible(event)
        return onTouchEvent(event)
    }

    @SuppressLint("ClickableViewAccessibility")
    override fun onTouchEvent(event: MotionEvent): Boolean {
        val action = event.actionMasked
        val pointerIndex = event.actionIndex
        val pointerId = event.getPointerId(pointerIndex)
        val rawToolType = event.getToolType(pointerIndex)
        val tool = toolKindOf(rawToolType)
        val isPenTool = tool == StylusSample.SampleToolType.STYLUS || rawToolType == MotionEvent.TOOL_TYPE_ERASER
        if (isPenTool) {
            lastStylusActivityTimeMs = event.eventTime
            if (action == MotionEvent.ACTION_DOWN) {
                stylusHoverActive = false
            }
        }
        val isLassoTouchOrMouse =
            mode == InkToolStateMachine.InkMode.LASSO &&
                (tool == StylusSample.SampleToolType.TOUCH || tool == StylusSample.SampleToolType.MOUSE)
        val isDirectDrawCandidate =
            mode != InkToolStateMachine.InkMode.READ &&
                !isPenTool &&
                ((tool == StylusSample.SampleToolType.TOUCH && allowFingerDrawing) ||
                    tool == StylusSample.SampleToolType.MOUSE ||
                    isLassoTouchOrMouse)

        return when (action) {
            MotionEvent.ACTION_DOWN, MotionEvent.ACTION_POINTER_DOWN -> {
                if (action == MotionEvent.ACTION_DOWN) {
                    activeFingerPointerId = -1
                    swallowedPalmPointerIds.clear()
                    if (lassoPointerId != -1 || lassoPageIndex >= 0) {
                        resetLassoCapture()
                    }
                }
                val vx = event.getX(pointerIndex)
                val vy = event.getY(pointerIndex)
                val canManipulateSelection = mode == InkToolStateMachine.InkMode.LASSO &&
                    selectedStrokeIds.isNotEmpty() &&
                    event.pointerCount == 1 &&
                    !selectionBaseViewRect.isEmpty
                val hitCornerHandle = canManipulateSelection && hitResizeHandle(vx, vy)
                val hitSelectionBox = canManipulateSelection && selectionBaseViewRect.contains(vx, vy)
                if (isPenTool) {
                    if (activeFingerPointerId != -1) {
                        cancelActiveWork()
                    }
                    if (mode == InkToolStateMachine.InkMode.READ && isEraserTip(event, pointerIndex) && currentStrokes.isNotEmpty()) {
                        erasingPointerId = pointerId
                        beginEraseAt(event, pointerIndex)
                        true
                    } else if (hitCornerHandle && !isEraserTip(event, pointerIndex)) {
                        startSelectionResize(pointerId, vx, vy)
                        true
                    } else if (hitSelectionBox && !isEraserTip(event, pointerIndex)) {
                        startSelectionDrag(pointerId, vx, vy)
                        true
                    } else {
                        onPenDown(event, pointerIndex, pointerId, tool)
                    }
                } else if (hitCornerHandle && activePointerStrokes.isEmpty() && erasingPointerId == -1) {
                    startSelectionResize(pointerId, vx, vy)
                    true
                } else if (hitSelectionBox && activePointerStrokes.isEmpty() && erasingPointerId == -1) {
                    startSelectionDrag(pointerId, vx, vy)
                    true
                } else if (
                    isDirectDrawCandidate &&
                    event.pointerCount == 1 &&
                    activePointerStrokes.isEmpty() &&
                    erasingPointerId == -1 &&
                    lassoPointerId == -1
                ) {
                    val accepted = onPenDown(event, pointerIndex, pointerId, tool)
                    if (accepted && tool == StylusSample.SampleToolType.TOUCH) {
                        activeFingerPointerId = pointerId
                    }
                    accepted
                } else {
                    if ((activeFingerPointerId != -1 || dragSelectionPointerId != -1 || resizeSelectionPointerId != -1) && event.pointerCount > 1) {
                        // Second finger arrived (pinch/two-finger pan): hand gesture back to PdfView.
                        cancelActiveWork()
                    }
                    val shouldSwallowPalm = mode != InkToolStateMachine.InkMode.READ &&
                        !allowFingerDrawing &&
                        tool == StylusSample.SampleToolType.TOUCH &&
                        (
                            (action == MotionEvent.ACTION_DOWN && isWithinStylusPalmGrace(event.eventTime)) ||
                                (action == MotionEvent.ACTION_POINTER_DOWN && (
                                    swallowedPalmPointerIds.isNotEmpty() ||
                                        isActivelyDrawing() ||
                                        isWithinStylusPalmGrace(event.eventTime)
                                    ))
                            )
                    if (shouldSwallowPalm) {
                        // Palm contacts resting/shifting right before or between fast strokes stay owned
                        // here so the parent ViewGroup never locks the upcoming stylus pointer to PdfView.
                        swallowedPalmPointerIds.add(pointerId)
                        return true
                    }
                    // Palm/finger: swallowed while stylus/active lasso owns the gesture, otherwise
                    // left to the reader (scroll/zoom/select).
                    isActivelyDrawing() || swallowedPalmPointerIds.isNotEmpty()
                }
            }

            MotionEvent.ACTION_MOVE -> {
                var handled = false
                for (i in 0 until event.pointerCount) {
                    val t = toolKindOf(event.getToolType(i))
                    val pid = event.getPointerId(i)
                    val isStylusPtr = t == StylusSample.SampleToolType.STYLUS ||
                        event.getToolType(i) == MotionEvent.TOOL_TYPE_ERASER
                    if (isStylusPtr) {
                        lastStylusActivityTimeMs = event.eventTime
                    }
                    val ownsActiveWork = pid == activeFingerPointerId ||
                        pid == dragSelectionPointerId ||
                        pid == resizeSelectionPointerId ||
                        pid == lassoPointerId ||
                        activePointerStrokes.containsKey(pid) ||
                        erasingPointerId == pid
                    if (isStylusPtr || ownsActiveWork) {
                        onPenMove(event, i, pid, t)
                        handled = true
                    }
                }
                handled || isActivelyDrawing() || swallowedPalmPointerIds.isNotEmpty()
            }

            MotionEvent.ACTION_UP, MotionEvent.ACTION_POINTER_UP -> {
                val ownsPointer = isPenTool ||
                    pointerId == activeFingerPointerId ||
                    pointerId == dragSelectionPointerId ||
                    pointerId == resizeSelectionPointerId ||
                    pointerId == lassoPointerId ||
                    activePointerStrokes.containsKey(pointerId) ||
                    erasingPointerId == pointerId
                if (swallowedPalmPointerIds.remove(pointerId)) {
                    if (action == MotionEvent.ACTION_UP) {
                        swallowedPalmPointerIds.clear()
                        stylusHoverActive = false
                    }
                    return true
                }
                if (ownsPointer) {
                    if (pointerId == activeFingerPointerId) activeFingerPointerId = -1
                    if ((event.flags and MotionEvent.FLAG_CANCELED) != 0) {
                        cancelPointerWork(event, pointerId)
                    } else {
                        onPenUp(event, pointerIndex, pointerId)
                    }
                    if (action == MotionEvent.ACTION_UP) {
                        swallowedPalmPointerIds.clear()
                    }
                    true
                } else {
                    val stillOwned = isActivelyDrawing() || swallowedPalmPointerIds.isNotEmpty()
                    if (action == MotionEvent.ACTION_UP) {
                        swallowedPalmPointerIds.clear()
                    }
                    stillOwned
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
                val vx = event.getX(pointerIndex)
                val vy = event.getY(pointerIndex)
                val pageIndex = coordinateBridge?.pageIndexAt(vx, vy)
                    ?: if (width > 0) coordinateBridge?.pageIndexAt(width * 0.5f, vy) else null
                if (pageIndex == null) return false
                onTouchStrokeStarted?.invoke()
                stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
                lassoPoints.clear()
                lassoScreenPoints.clear()
                lassoPageIndex = pageIndex
                lassoPointerId = pointerId
                lassoTransform = pageTransformsProvider(pageIndex)
                appendLassoPoint(event, pointerIndex)
                true
            }

            mode == InkToolStateMachine.InkMode.WRITE -> {
                val vx = event.getX(pointerIndex)
                val vy = event.getY(pointerIndex)
                val pageIndex = coordinateBridge?.pageIndexAt(vx, vy)
                    ?: if (tool == StylusSample.SampleToolType.STYLUS && width > 0) {
                        coordinateBridge?.pageIndexAt(width * 0.5f, vy)
                    } else {
                        null
                    }
                    ?: return (tool == StylusSample.SampleToolType.STYLUS)
                // Rescue any stale in-flight stroke if a prior UP event was dropped by the OS,
                // without injecting the brand-new stroke's coordinates/downTime into wetView.
                activePointerStrokes.remove(pointerId)?.let { stale ->
                    wetSurface.cancelStroke(stale.inkStrokeId, null)
                    commitRecoveredStroke(stale)
                }
                if (tool == StylusSample.SampleToolType.STYLUS ||
                    (allowFingerDrawing && tool == StylusSample.SampleToolType.TOUCH)
                ) {
                    requestUnbufferedDispatch(event)
                    wetSurface.view.requestUnbufferedDispatch(event)
                }
                stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
                val initialTransform = pageTransformsProvider(pageIndex)
                val canAuthorInPageSpace = initialTransform != null &&
                    AndroidInProgressWetSurface.isInvertibleTransform(initialTransform)
                val wetColor = CompletedStrokesView.contrastAdjustedColor(brushSpec.colorArgb, darkAppearance)
                val wetOpacity = if (darkAppearance && brushSpec.kind == InkToolKind.HIGHLIGHTER) {
                    brushSpec.opacity.coerceAtMost(CompletedStrokesView.DARK_HIGHLIGHTER_MAX_OPACITY)
                } else {
                    brushSpec.opacity
                }
                val wetSpec = if (canAuthorInPageSpace) {
                    brushSpec.copy(
                        colorArgb = wetColor,
                        opacity = wetOpacity,
                    )
                } else {
                    val pageScale = initialTransform?.scaleX?.takeIf { it.isFinite() && it > 0.1f } ?: 1f
                    val scaledThickness = (brushSpec.thickness * pageScale).coerceIn(1f, 180f)
                    brushSpec.copy(
                        thickness = scaledThickness,
                        colorArgb = wetColor,
                        opacity = wetOpacity,
                    )
                }
                val inkId = wetSurface.startStroke(
                    event = event,
                    pointerId = pointerId,
                    brushSpec = wetSpec,
                    pageToViewTransform = if (canAuthorInPageSpace) initialTransform else null,
                )
                onTouchStrokeStarted?.invoke()
                val recorder = ActiveStroke(
                    inkStrokeId = inkId,
                    strokeId = strokeIdFactory(),
                    pageIndex = pageIndex,
                    startTimeMillis = event.eventTime,
                    spec = brushSpec,
                    samples = ArrayList(128),
                    cachedTransform = initialTransform,
                    startedInPageSpace = canAuthorInPageSpace,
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
            isResizingSelection && resizeSelectionPointerId == pointerId -> {
                updateSelectionResize(event.getX(pointerIndex), event.getY(pointerIndex))
            }

            isDraggingSelection && dragSelectionPointerId == pointerId -> {
                updateSelectionDrag(event.getX(pointerIndex), event.getY(pointerIndex))
            }

            erasingPointerId == pointerId -> eraseMoveTo(event, pointerIndex)

            activePointerStrokes.containsKey(pointerId) -> {
                val recorder = activePointerStrokes[pointerId] ?: return
                val predicted = if (predictorTrackingStream && event.pointerCount == 1 && pointerId == predictorPointerId) {
                    runCatching {
                        motionPredictor?.predict()?.let { candidate ->
                            val valid = candidate.eventTime > event.eventTime &&
                                candidate.actionMasked == MotionEvent.ACTION_MOVE &&
                                candidate.findPointerIndex(pointerId) >= 0
                            if (valid) {
                                candidate
                            } else {
                                candidate.recycle()
                                null
                            }
                        }
                    }.getOrNull()
                } else {
                    null
                }
                recordSamples(recorder, event, pointerIndex)
                wetSurface.addToStroke(event, pointerId, recorder.inkStrokeId, predicted)
            }

            mode == InkToolStateMachine.InkMode.LASSO && lassoPageIndex >= 0 && lassoPointerId == pointerId -> {
                appendLassoPoint(event, pointerIndex)
            }

            isEraser && erasingPointerId == -1 -> {
                erasingPointerId = pointerId
                beginEraseAt(event, pointerIndex)
            }

            !isEraser &&
                mode == InkToolStateMachine.InkMode.WRITE &&
                tool == StylusSample.SampleToolType.STYLUS &&
                coordinateBridge?.pageIndexAt(event.getX(pointerIndex), event.getY(pointerIndex)) != null -> {
                // Mid-stroke recovery when a fast stylus stroke started in an outer gutter and slid onto the page.
                onPenDown(event, pointerIndex, pointerId, tool)
            }
        }
    }

    private fun onPenUp(event: MotionEvent, pointerIndex: Int, pointerId: Int) {
        when {
            isResizingSelection && resizeSelectionPointerId == pointerId -> {
                finishSelectionResize()
                stateMachine.onEvent(InkToolStateMachine.Event.TransformEnded)
            }

            isDraggingSelection && dragSelectionPointerId == pointerId -> {
                finishSelectionDrag()
                stateMachine.onEvent(InkToolStateMachine.Event.TransformEnded)
            }

            erasingPointerId == pointerId -> {
                eraseMoveTo(event, pointerIndex)
                erasingPointerId = -1
                eraserCursorViewPos = null
                resetEraseTracking()
                invalidate()
                stateMachine.onEvent(InkToolStateMachine.Event.PenUp)
            }

            mode == InkToolStateMachine.InkMode.LASSO && lassoPageIndex >= 0 && lassoPointerId == pointerId -> {
                appendLassoPoint(event, pointerIndex)
                closeLasso()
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
        swallowedPalmPointerIds.remove(pointerId)
        if (predictorPointerId == pointerId) {
            predictorTrackingStream = false
            predictorPointerId = MotionEvent.INVALID_POINTER_ID
        }
        if (dragSelectionPointerId == pointerId) {
            endSelectionDragPreview()
        }
        if (resizeSelectionPointerId == pointerId) {
            endSelectionResizePreview()
        }
        if (erasingPointerId == pointerId) {
            erasingPointerId = -1
            eraserCursorViewPos = null
            resetEraseTracking()
        }
        if (lassoPointerId == pointerId) {
            resetLassoCapture()
        }
        invalidate()
        stateMachine.onEvent(InkToolStateMachine.Event.Cancel)
    }

    private fun cancelAllWorkWithEvent(event: MotionEvent) {
        for (recorder in activePointerStrokes.values) {
            wetSurface.cancelStroke(recorder.inkStrokeId, event)
        }
        activePointerStrokes.clear()
        predictorTrackingStream = false
        predictorPointerId = MotionEvent.INVALID_POINTER_ID
        swallowedPalmPointerIds.clear()
        resetLassoCapture()
        endSelectionDragPreview()
        endSelectionResizePreview()
        erasingPointerId = -1
        activeFingerPointerId = -1
        eraserCursorViewPos = null
        resetEraseTracking()
        invalidate()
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
        val t = recorder.cachedTransform ?: pageTransformsProvider(recorder.pageIndex)?.also {
            recorder.cachedTransform = it
        }
        for (h in 0 until event.historySize) {
            val vx = event.getHistoricalX(pointerIndex, h)
            val vy = event.getHistoricalY(pointerIndex, h)
            val page = if (t != null) {
                InkPagePoint((vx - t.translateX) / t.scaleX, (vy - t.translateY) / t.scaleY)
            } else {
                viewportToPageFor(recorder.pageIndex, vx, vy) ?: continue
            }
            appendSample(page, event.getHistoricalEventTime(h) - start, h, historical = true)
        }
        val curVx = event.getX(pointerIndex)
        val curVy = event.getY(pointerIndex)
        val page = if (t != null) {
            InkPagePoint((curVx - t.translateX) / t.scaleX, (curVy - t.translateY) / t.scaleY)
        } else {
            viewportToPageFor(recorder.pageIndex, curVx, curVy) ?: return
        }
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
            .mapNotNull { page ->
                val resolved = pageTransformsSnapshot[page] ?: pageTransformsProvider(page)
                resolved?.let { page to it }
            }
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
        val t = lassoTransform ?: pageTransformsProvider(targetPage)?.also { lassoTransform = it }
        var added = false
        for (h in 0 until event.historySize) {
            val vx = event.getHistoricalX(pointerIndex, h)
            val vy = event.getHistoricalY(pointerIndex, h)
            val pt = if (t != null) {
                InkPagePoint((vx - t.translateX) / t.scaleX, (vy - t.translateY) / t.scaleY)
            } else {
                viewportToPageFor(targetPage, vx, vy) ?: continue
            }
            if (lassoPoints.isEmpty() || lassoPoints.last() != pt) {
                lassoPoints.add(pt)
                lassoScreenPoints.add(InkPagePoint(vx, vy))
                added = true
            }
        }
        val vx = event.getX(pointerIndex)
        val vy = event.getY(pointerIndex)
        val page = if (t != null) {
            InkPagePoint((vx - t.translateX) / t.scaleX, (vy - t.translateY) / t.scaleY)
        } else {
            viewportToPageFor(targetPage, vx, vy) ?: return
        }
        if (lassoPoints.isEmpty() || lassoPoints.last() != page) {
            lassoPoints.add(page)
            lassoScreenPoints.add(InkPagePoint(vx, vy))
            added = true
        }
        if (added) invalidate()
    }

    private fun resetLassoCapture() {
        lassoPoints.clear()
        lassoScreenPoints.clear()
        lassoPageIndex = -1
        lassoPointerId = -1
        lassoTransform = null
    }

    private fun mapPolygonToScreen(
        points: List<InkPagePoint>,
        transform: InkAffineTransform,
        out: MutableList<InkPagePoint>,
    ) {
        out.clear()
        for (i in points.indices) {
            val pt = points[i]
            out.add(InkPagePoint(pt.x * transform.scaleX + transform.translateX, pt.y * transform.scaleY + transform.translateY))
        }
    }

    private fun screenPolygonSpan(): Float {
        if (lassoScreenPoints.size < 2) return 0f
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in lassoScreenPoints.indices) {
            val p = lassoScreenPoints[i]
            if (p.x < minX) minX = p.x
            if (p.x > maxX) maxX = p.x
            if (p.y < minY) minY = p.y
            if (p.y > maxY) maxY = p.y
        }
        return hypot(maxX - minX, maxY - minY)
    }

    private fun closeLasso() {
        val targetPage = lassoPageIndex
        val screenSpan = screenPolygonSpan()
        val pts = lassoPoints.toList()
        resetLassoCapture()
        val minSpanPx = 6f * density
        if (pts.size >= 3 && screenSpan >= minSpanPx) {
            val candidates = if (targetPage >= 0) {
                currentStrokes.filter { it.pageIndex == targetPage }
            } else {
                currentStrokes
            }
            val selection = InkSelectionController().select(pts, candidates)
            val region = LassoRegion.fromPoints(targetPage, pts)
            stateMachine.onEvent(InkToolStateMachine.Event.LassoClosed)
            listener?.onLassoCompleted(region, selection.map { it.id })
        } else {
            stateMachine.onEvent(InkToolStateMachine.Event.Cancel)
            if (selectedStrokeIds.isNotEmpty() || selectedArea != null) {
                listener?.onLassoCleared()
            }
        }
        invalidate()
    }

    private fun beginEraseAt(event: MotionEvent, pointerIndex: Int) {
        resetEraseTracking()
        val vx = event.getX(pointerIndex)
        val vy = event.getY(pointerIndex)
        eraserCursorViewPos = InkPagePoint(vx, vy)
        eraseAt(vx, vy)
        invalidate()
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
        val vx = event.getX(pointerIndex)
        val vy = event.getY(pointerIndex)
        eraserCursorViewPos = InkPagePoint(vx, vy)
        collectEraseHitsAt(vx, vy, hitSet)
        commitErasedHits(hitSet)
        invalidate()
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

    override fun dispatchDraw(canvas: Canvas) {
        super.dispatchDraw(canvas)
        drawSelectionFrame(canvas)
        drawLassoTrail(canvas)
        drawEraserCursor(canvas)
    }

    private fun applyLassoThemeColors() {
        if (darkAppearance) {
            lassoPaint.color = 0xFF60A5FA.toInt()
            lassoHaloPaint.color = 0x800F172A.toInt()
            lassoFillPaint.color = 0x2260A5FA
            lassoChordPaint.color = 0x8060A5FA.toInt()
            selectionBoxPaint.color = 0xFF60A5FA.toInt()
            selectionBoxHaloPaint.color = 0x990F172A.toInt()
            selectionHandleStrokePaint.color = 0xFF60A5FA.toInt()
        } else {
            lassoPaint.color = 0xFF1D4ED8.toInt()
            lassoHaloPaint.color = 0xB3FFFFFF.toInt()
            lassoFillPaint.color = 0x162563EB
            lassoChordPaint.color = 0x801D4ED8.toInt()
            selectionBoxPaint.color = 0xFF1D4ED8.toInt()
            selectionBoxHaloPaint.color = 0xCCFFFFFF.toInt()
            selectionHandleStrokePaint.color = 0xFF1D4ED8.toInt()
        }
    }

    private fun drawLassoTrail(canvas: Canvas) {
        if (lassoScreenPoints.size < 2) return
        lassoPath.rewind()
        lassoPath.moveTo(lassoScreenPoints[0].x, lassoScreenPoints[0].y)
        for (i in 1 until lassoScreenPoints.size) {
            lassoPath.lineTo(lassoScreenPoints[i].x, lassoScreenPoints[i].y)
        }
        applyLassoThemeColors()
        canvas.drawPath(lassoPath, lassoFillPaint)
        canvas.drawPath(lassoPath, lassoHaloPaint)
        canvas.drawPath(lassoPath, lassoPaint)
        if (lassoScreenPoints.size >= 3) {
            val first = lassoScreenPoints[0]
            val last = lassoScreenPoints[lassoScreenPoints.size - 1]
            canvas.drawLine(last.x, last.y, first.x, first.y, lassoChordPaint)
        }
    }

    private fun drawSelectionFrame(canvas: Canvas) {
        val hasStrokes = selectedStrokeIds.isNotEmpty()
        val hasArea = selectedArea != null
        if ((!hasStrokes && !hasArea) || selectionBaseViewRect.isEmpty) return
        applyLassoThemeColors()
        if (isResizingSelection && resizeCurrentScale != 1f) {
            val cx = selectionBaseViewRect.centerX()
            val cy = selectionBaseViewRect.centerY()
            val halfW = selectionBaseViewRect.width() * 0.5f * resizeCurrentScale
            val halfH = selectionBaseViewRect.height() * 0.5f * resizeCurrentScale
            selectionDrawRect.set(cx - halfW, cy - halfH, cx + halfW, cy + halfH)
        } else {
            selectionDrawRect.set(selectionBaseViewRect)
            selectionDrawRect.offset(dragCurrentDx, dragCurrentDy)
        }
        val cornerRadius = 10f * density
        if (!hasStrokes && areaScreenPoints.size >= 3) {
            lassoPath.rewind()
            lassoPath.moveTo(areaScreenPoints[0].x, areaScreenPoints[0].y)
            for (idx in 1 until areaScreenPoints.size) {
                lassoPath.lineTo(areaScreenPoints[idx].x, areaScreenPoints[idx].y)
            }
            lassoPath.close()
            canvas.drawPath(lassoPath, lassoFillPaint)
        }
        canvas.drawRoundRect(selectionDrawRect, cornerRadius, cornerRadius, selectionBoxHaloPaint)
        canvas.drawRoundRect(selectionDrawRect, cornerRadius, cornerRadius, selectionBoxPaint)
        if (!hasStrokes) return
        val handleRadius = 4.2f * density
        val corners = floatArrayOf(
            selectionDrawRect.left, selectionDrawRect.top,
            selectionDrawRect.right, selectionDrawRect.top,
            selectionDrawRect.right, selectionDrawRect.bottom,
            selectionDrawRect.left, selectionDrawRect.bottom,
        )
        var i = 0
        while (i < corners.size) {
            canvas.drawCircle(corners[i], corners[i + 1], handleRadius, selectionHandleFillPaint)
            canvas.drawCircle(corners[i], corners[i + 1], handleRadius, selectionHandleStrokePaint)
            i += 2
        }
    }

    private fun drawEraserCursor(canvas: Canvas) {
        val pos = eraserCursorViewPos ?: return
        val r = eraseRadiusPx
        canvas.drawCircle(pos.x, pos.y, r, eraserCursorFillPaint)
        canvas.drawCircle(pos.x, pos.y, r, eraserCursorHaloPaint)
        canvas.drawCircle(pos.x, pos.y, r, eraserCursorPaint)
    }

    private fun updateEraserHoverCursor(event: MotionEvent) {
        val shouldShow = mode == InkToolStateMachine.InkMode.ERASE ||
            (event.pointerCount > 0 && isEraserTip(event, 0))
        if (!shouldShow) {
            if (eraserCursorViewPos != null) {
                eraserCursorViewPos = null
                invalidate()
            }
            return
        }
        when (event.actionMasked) {
            MotionEvent.ACTION_HOVER_ENTER,
            MotionEvent.ACTION_HOVER_MOVE -> {
                eraserCursorViewPos = InkPagePoint(event.x, event.y)
                invalidate()
            }
            MotionEvent.ACTION_HOVER_EXIT -> {
                if (erasingPointerId == -1 && eraserCursorViewPos != null) {
                    eraserCursorViewPos = null
                    invalidate()
                }
            }
        }
    }

    private fun recomputeSelectionScreenBounds() {
        if (selectedStrokeIds.isEmpty()) {
            val area = selectedArea
            val areaTransform = area?.let {
                pageTransformsSnapshot[it.pageIndex] ?: pageTransformsProvider(it.pageIndex)
            }
            if (area != null && areaTransform != null) {
                mapPolygonToScreen(area.points, areaTransform, areaScreenPoints)
                val pad = 6f * density
                selectionBaseViewRect.set(
                    area.bounds.left * areaTransform.scaleX + areaTransform.translateX - pad,
                    area.bounds.top * areaTransform.scaleY + areaTransform.translateY - pad,
                    area.bounds.right * areaTransform.scaleX + areaTransform.translateX + pad,
                    area.bounds.bottom * areaTransform.scaleY + areaTransform.translateY + pad,
                )
                dragSelectionPageIndex = -1
                onSelectionScreenBoundsChanged?.invoke(RectF(selectionBaseViewRect))
                return
            }
            areaScreenPoints.clear()
            if (!selectionBaseViewRect.isEmpty) {
                selectionBaseViewRect.setEmpty()
                dragSelectionPageIndex = -1
                onSelectionScreenBoundsChanged?.invoke(null)
            }
            return
        }
        areaScreenPoints.clear()
        var pageIndex = -1
        var minL = Float.POSITIVE_INFINITY
        var minT = Float.POSITIVE_INFINITY
        var maxR = Float.NEGATIVE_INFINITY
        var maxB = Float.NEGATIVE_INFINITY
        var maxPad = 0f
        for (stroke in currentStrokes) {
            if (stroke.id !in selectedStrokeIds) continue
            if (pageIndex == -1) pageIndex = stroke.pageIndex
            if (stroke.pageIndex != pageIndex) continue
            if (stroke.bounds.left < minL) minL = stroke.bounds.left
            if (stroke.bounds.top < minT) minT = stroke.bounds.top
            if (stroke.bounds.right > maxR) maxR = stroke.bounds.right
            if (stroke.bounds.bottom > maxB) maxB = stroke.bounds.bottom
            if (stroke.style.baseThickness > maxPad) maxPad = stroke.style.baseThickness
        }
        val t = if (pageIndex >= 0) pageTransformsSnapshot[pageIndex] ?: pageTransformsProvider(pageIndex) else null
        if (t == null || minL == Float.POSITIVE_INFINITY) {
            selectionBaseViewRect.setEmpty()
            dragSelectionPageIndex = -1
            onSelectionScreenBoundsChanged?.invoke(null)
            return
        }
        dragSelectionPageIndex = pageIndex
        val viewPad = (maxPad * t.scaleX * 0.5f + 10f * density).coerceAtLeast(10f * density)
        selectionBaseViewRect.set(
            minL * t.scaleX + t.translateX - viewPad,
            minT * t.scaleY + t.translateY - viewPad,
            maxR * t.scaleX + t.translateX + viewPad,
            maxB * t.scaleY + t.translateY + viewPad,
        )
        onSelectionScreenBoundsChanged?.invoke(RectF(selectionBaseViewRect))
    }

    private fun hitResizeHandle(vx: Float, vy: Float): Boolean {
        val hitRadius = 22f * density
        val corners = floatArrayOf(
            selectionBaseViewRect.left, selectionBaseViewRect.top,
            selectionBaseViewRect.right, selectionBaseViewRect.top,
            selectionBaseViewRect.right, selectionBaseViewRect.bottom,
            selectionBaseViewRect.left, selectionBaseViewRect.bottom,
        )
        var i = 0
        while (i < corners.size) {
            if (hypot(vx - corners[i], vy - corners[i + 1]) <= hitRadius) return true
            i += 2
        }
        return false
    }

    private fun startSelectionResize(pointerId: Int, vx: Float, vy: Float) {
        isResizingSelection = true
        resizeSelectionPointerId = pointerId
        val cx = selectionBaseViewRect.centerX()
        val cy = selectionBaseViewRect.centerY()
        resizeInitialRadius = hypot(vx - cx, vy - cy).coerceAtLeast(16f * density)
        resizeCurrentScale = 1f
        stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
        invalidate()
    }

    private fun updateSelectionResize(vx: Float, vy: Float) {
        val cx = selectionBaseViewRect.centerX()
        val cy = selectionBaseViewRect.centerY()
        val currentRadius = hypot(vx - cx, vy - cy)
        resizeCurrentScale = (currentRadius / resizeInitialRadius).coerceIn(0.25f, 4.0f)
        invalidate()
    }

    private fun finishSelectionResize() {
        val scale = resizeCurrentScale
        val pageIndex = dragSelectionPageIndex
        endSelectionResizePreview()
        if (pageIndex >= 0 && kotlin.math.abs(scale - 1f) > 0.02f) {
            listener?.onSelectionResized(pageIndex, scale)
        }
    }

    private fun endSelectionResizePreview() {
        isResizingSelection = false
        resizeSelectionPointerId = -1
        resizeInitialRadius = 1f
        resizeCurrentScale = 1f
        invalidate()
    }

    private fun startSelectionDrag(pointerId: Int, vx: Float, vy: Float) {
        isDraggingSelection = true
        dragSelectionPointerId = pointerId
        dragStartViewX = vx
        dragStartViewY = vy
        dragCurrentDx = 0f
        dragCurrentDy = 0f
        stateMachine.onEvent(InkToolStateMachine.Event.PenDown)
    }

    private fun updateSelectionDrag(vx: Float, vy: Float) {
        dragCurrentDx = vx - dragStartViewX
        dragCurrentDy = vy - dragStartViewY
        completedView.setDragPreviewOffset(selectedStrokeIds, dragCurrentDx, dragCurrentDy)
        invalidate()
    }

    private fun finishSelectionDrag() {
        val movedDx = dragCurrentDx
        val movedDy = dragCurrentDy
        val pageIndex = dragSelectionPageIndex
        endSelectionDragPreview()
        if (pageIndex >= 0 && hypot(movedDx, movedDy) > 3f) {
            val scaleX = pageTransformsSnapshot[pageIndex]?.scaleX
                ?: pageTransformsProvider(pageIndex)?.scaleX
                ?: 1f
            val scaleY = pageTransformsSnapshot[pageIndex]?.scaleY
                ?: pageTransformsProvider(pageIndex)?.scaleY
                ?: scaleX
            if (scaleX > 0.01f && scaleY > 0.01f) {
                listener?.onSelectionDragged(pageIndex, movedDx / scaleX, movedDy / scaleY)
            }
        }
    }

    private fun endSelectionDragPreview() {
        isDraggingSelection = false
        dragSelectionPointerId = -1
        dragCurrentDx = 0f
        dragCurrentDy = 0f
        completedView.setDragPreviewOffset(emptySet(), 0f, 0f)
        invalidate()
    }

    private fun boundsOfSamples(samples: List<StylusSample>): InkPageRect {
        if (samples.isEmpty()) return InkPageRect(0f, 0f, 0f, 0f)
        var minX = Float.POSITIVE_INFINITY
        var minY = Float.POSITIVE_INFINITY
        var maxX = Float.NEGATIVE_INFINITY
        var maxY = Float.NEGATIVE_INFINITY
        for (i in samples.indices) {
            val s = samples[i]
            if (s.x < minX) minX = s.x
            if (s.y < minY) minY = s.y
            if (s.x > maxX) maxX = s.x
            if (s.y > maxY) maxY = s.y
        }
        return InkPageRect(minX, minY, maxX, maxY)
    }

    override fun onDetachedFromWindow() {
        wetSurface.setFinishedListener(null)
        endSelectionDragPreview()
        endSelectionResizePreview()
        eraserCursorViewPos = null
        completedView.release()
        super.onDetachedFromWindow()
    }

    internal companion object {
        internal const val PALM_REJECTION_GRACE_MS = 500L
    }
}