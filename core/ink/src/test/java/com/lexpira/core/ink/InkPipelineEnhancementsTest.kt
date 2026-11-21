package com.lexpira.core.ink

import android.app.Application
import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.strokes.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class InkPipelineEnhancementsTest {

    private class RecordingWetSurface(context: Context) : WetStrokeSurface {
        override val view: View = View(context)
        private var finishedListener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)? = null
        var eagerInitCalls: Int = 0
        var handoffRequests: Int = 0
        val receivedPredictions = mutableListOf<MotionEvent?>()

        override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
            finishedListener = listener
        }

        override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) = Unit

        override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId =
            InProgressStrokeId()

        override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit

        override fun addToStroke(
            event: MotionEvent,
            pointerId: Int,
            strokeId: InProgressStrokeId,
            prediction: MotionEvent?,
        ) {
            receivedPredictions += prediction
        }

        override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
            finishedListener?.invoke(mapOf(strokeId to null))
        }

        override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) = Unit
        override fun cancelUnfinishedStrokes() = Unit
        override fun hasUnfinishedStrokes(): Boolean = false
        override fun eagerInit() {
            eagerInitCalls++
        }

        override fun requestHandoff() {
            handoffRequests++
        }
    }

    private fun stylusEvent(
        action: Int,
        x: Float,
        y: Float,
        time: Long,
        pressure: Float = 0.6f,
    ): MotionEvent {
        val props = arrayOf(MotionEvent.PointerProperties().apply {
            id = 0
            toolType = MotionEvent.TOOL_TYPE_STYLUS
        })
        val coords = arrayOf(MotionEvent.PointerCoords().apply {
            this.x = x
            this.y = y
            this.pressure = pressure
        })
        return MotionEvent.obtain(0L, time, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    @Test
    fun textureBitmapStoreGeneratesAndCachesWhiteModulatedTextures() {
        val store = LexpiraTextureBitmapStore()
        val pencilA = store[LexpiraTextureBitmapStore.TEXTURE_PENCIL_GRAPHITE]
        val pencilB = store[LexpiraTextureBitmapStore.TEXTURE_PENCIL_GRAPHITE]
        val brush = store[LexpiraTextureBitmapStore.TEXTURE_BRUSH_FIBERS]

        assertNotNull(pencilA)
        assertSame(pencilA, pencilB)
        assertEquals(128, pencilA!!.width)
        assertEquals(128, pencilA.height)
        assertNotNull(brush)
        val centerAlpha = Color.alpha(pencilA.getPixel(64, 64))
        assertTrue("Expected modulated alpha in textured pencil grain, got $centerAlpha", centerAlpha in 40..248)
    }

    @Test
    fun allBuiltInBrushPresetsHaveValidUniqueSpecsAndHighlighterConstraints() {
        assertEquals(9, BuiltInBrushPresets.ALL.size)
        val ids = BuiltInBrushPresets.ALL.map { it.presetId }.toSet()
        assertEquals(9, ids.size)
        for (spec in BuiltInBrushPresets.ALL) {
            assertEquals(spec, BuiltInBrushPresets.byId(spec.presetId))
            assertTrue(spec.thickness > 0f)
            assertTrue(spec.opacity in 0f..1f)
            assertTrue(spec.pressureSensitivity in 0f..1f)
            assertTrue(spec.tiltSensitivity in 0f..1f)
        }
        assertTrue(BuiltInBrushPresets.HIGHLIGHTER.opacity <= CompletedStrokesView.DARK_HIGHLIGHTER_MAX_OPACITY)
        assertTrue(BuiltInBrushPresets.HIGHLIGHTER.tipScaleX < 1.0f)
        assertTrue(BuiltInBrushPresets.HIGHLIGHTER.thickness <= 12f)
    }

    @Test
    fun pageTransformLookupIsCachedPerStrokeAcrossHistoricalSamples() {
        val app: Application = RuntimeEnvironment.getApplication()
        val wet = RecordingWetSurface(app)
        val overlay = InkOverlayView(app, wet)
        // Initial mode is WRITE: switching WRITE -> READ flushes any pending handoff, then READ -> WRITE calls eagerInit.
        overlay.setMode(InkToolStateMachine.InkMode.READ)
        assertEquals(1, wet.handoffRequests)
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        assertEquals(1, wet.eagerInitCalls)

        var transformCalls = 0
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float) = InkPagePoint(viewportX, viewportY)
            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float) = InkPagePoint(pageX, pageY)
            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int = 0
        }
        overlay.pageTransformsProvider = {
            transformCalls++
            InkAffineTransform(scaleX = 2f, scaleY = 2f, translateX = 10f, translateY = 20f)
        }

        val down = stylusEvent(MotionEvent.ACTION_DOWN, 110f, 120f, 100L)
        overlay.dispatchTouchEvent(down)
        val callsAfterDown = transformCalls
        assertEquals(1, callsAfterDown)

        val move = stylusEvent(MotionEvent.ACTION_MOVE, 130f, 140f, 110L)
        move.addBatch(114L, 140f, 150f, 0.7f, 0f, 0)
        move.addBatch(118L, 150f, 160f, 0.8f, 0f, 0)
        overlay.dispatchTouchEvent(move)
        assertEquals(
            "Transform should not be re-queried across historical samples during MOVE",
            callsAfterDown,
            transformCalls,
        )

        overlay.dispatchTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 160f, 170f, 125L))
        // Only the final handoff submit calls transformsFor once (still <= 2 total instead of 6+ without cache).
        assertTrue(transformCalls <= 2)

        val handoffsBeforeRead = wet.handoffRequests
        overlay.setMode(InkToolStateMachine.InkMode.READ)
        assertEquals(handoffsBeforeRead + 1, wet.handoffRequests)

        down.recycle()
        move.recycle()
    }

    @Test
    fun lassoSelectionDragInvokesPageSpaceMoveCallback() {
        val app: Application = RuntimeEnvironment.getApplication()
        val wet = RecordingWetSurface(app)
        val overlay = InkOverlayView(app, wet)
        val transform = InkAffineTransform(scaleX = 2f, scaleY = 2f, translateX = 0f, translateY = 0f)
        val samples = listOf(
            StylusSample(50f, 50f, 0.5f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
            StylusSample(90f, 90f, 0.5f, null, null, 16L, StylusSample.SampleToolType.STYLUS),
        )
        val stroke = InkStroke(
            id = "s-drag",
            documentId = "doc",
            documentRevision = 0,
            pageIndex = 0,
            brushPresetId = BuiltInBrushPresets.GEL.presetId,
            style = BuiltInBrushPresets.GEL.toStyle(),
            samples = samples,
            bounds = InkPageRect(50f, 50f, 90f, 90f),
            zOrder = 0,
            createdAt = 10L,
            updatedAt = 10L,
        )
        var draggedDelta: Triple<Int, Float, Float>? = null
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) = Unit
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
            override fun onSelectionDragged(pageIndex: Int, pageDx: Float, pageDy: Float) {
                draggedDelta = Triple(pageIndex, pageDx, pageDy)
            }
        }
        overlay.setMode(InkToolStateMachine.InkMode.LASSO)
        overlay.submitStrokes(listOf(stroke), mapOf(0 to transform))
        overlay.setSelectedStrokeIds(setOf("s-drag"))

        // Center of view box: [100..180, 100..180]
        overlay.dispatchTouchEvent(stylusEvent(MotionEvent.ACTION_DOWN, 140f, 140f, 200L))
        overlay.dispatchTouchEvent(stylusEvent(MotionEvent.ACTION_MOVE, 180f, 160f, 216L))
        overlay.dispatchTouchEvent(stylusEvent(MotionEvent.ACTION_UP, 180f, 160f, 232L))

        val delta = draggedDelta
        assertNotNull(delta)
        assertEquals(0, delta!!.first)
        // scaleX = 2 -> 40 view px = 20 page units; scaleY = 2 -> 20 view px = 10 page units
        assertEquals(20f, delta.second, 0.01f)
        assertEquals(10f, delta.third, 0.01f)
    }

    @Test
    fun favoritePresetIdsPreserveToolKindAndStylusSamplesCaptureHistoricalPressure() {
        assertEquals(
            InkToolKind.PENCIL,
            BuiltInBrushPresets.forStrokePresetId("fav_pencil_1234-5678")?.kind,
        )
        assertEquals(
            InkToolKind.HIGHLIGHTER,
            BuiltInBrushPresets.forStrokePresetId("fav_highlighter_abc")?.kind,
        )

        val app: Application = RuntimeEnvironment.getApplication()
        val wet = RecordingWetSurface(app)
        val overlay = InkOverlayView(app, wet)
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float) = InkPagePoint(viewportX, viewportY)
            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float) = InkPagePoint(pageX, pageY)
            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int = 0
        }
        overlay.pageTransformsProvider = { InkAffineTransform(1f, 1f, 0f, 0f) }

        var committed: InkStroke? = null
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) {
                committed = stroke
            }
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }

        val down = stylusEvent(MotionEvent.ACTION_DOWN, 100f, 100f, 1000L, pressure = 0.12f)
        val move = stylusEvent(MotionEvent.ACTION_MOVE, 120f, 110f, 1008L, pressure = 0.38f)
        move.addBatch(1016L, 140f, 120f, 0.65f, 0f, 0)
        val up = stylusEvent(MotionEvent.ACTION_UP, 150f, 125f, 1024L, pressure = 0.08f)

        overlay.dispatchTouchEvent(down)
        overlay.dispatchTouchEvent(move)
        overlay.dispatchTouchEvent(up)

        val stroke = committed
        assertNotNull(stroke)
        assertEquals(4, stroke!!.samples.size)
        assertEquals(0.12f, stroke.samples[0].pressure!!, 0.001f)
        assertEquals(0.38f, stroke.samples[1].pressure!!, 0.001f)
        assertEquals(0.65f, stroke.samples[2].pressure!!, 0.001f)
        assertEquals(0.08f, stroke.samples[3].pressure!!, 0.001f)

        down.recycle()
        move.recycle()
        up.recycle()
    }

    @Test
    fun pageSpaceWetStartTransformDebounceFlushAndSubmittedMatchHelpersWorkAsExpected() {
        org.junit.Assert.assertEquals(420L, AndroidInProgressWetSurface.HANDOFF_DEBOUNCE_MS)
        assertTrue(
            AndroidInProgressWetSurface.isInvertibleTransform(
                InkAffineTransform(scaleX = 2f, scaleY = 2f, translateX = 10f, translateY = -5f),
            ),
        )
        org.junit.Assert.assertFalse(
            AndroidInProgressWetSurface.isInvertibleTransform(
                InkAffineTransform(scaleX = 0f, scaleY = 2f, translateX = 0f, translateY = 0f),
            ),
        )
        org.junit.Assert.assertFalse(
            AndroidInProgressWetSurface.isInvertibleTransform(
                InkAffineTransform(scaleX = Float.NaN, scaleY = 1f, translateX = 0f, translateY = 0f),
            ),
        )

        val context = org.robolectric.RuntimeEnvironment.getApplication()
        var finishedListener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)? = null
        val startedTransforms = mutableListOf<InkAffineTransform?>()
        val startedBrushes = mutableListOf<BrushSpec>()
        val activeIds = LinkedHashSet<InProgressStrokeId>()
        val pendingIds = LinkedHashSet<InProgressStrokeId>()
        var requestHandoffCalls = 0

        val wetSurface = object : WetStrokeSurface {
            override val view: android.view.View = android.view.View(context)
            override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
                finishedListener = listener
            }

            override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) {
                pendingIds.removeAll(strokeIds)
            }

            override fun requestHandoff() {
                requestHandoffCalls++
            }

            override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId =
                startStroke(event, pointerId, scaledBrush, pageToViewTransform = null)

            override fun startStroke(
                event: MotionEvent,
                pointerId: Int,
                brushSpec: BrushSpec,
                pageToViewTransform: InkAffineTransform?,
            ): InProgressStrokeId {
                startedBrushes += brushSpec
                startedTransforms += pageToViewTransform
                return InProgressStrokeId().also { activeIds += it }
            }

            override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit
            override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
                if (activeIds.remove(strokeId)) pendingIds += strokeId
            }

            override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
                activeIds.remove(strokeId)
            }

            override fun cancelUnfinishedStrokes() = activeIds.clear()
            override fun hasUnfinishedStrokes(): Boolean = activeIds.isNotEmpty()
        }

        val overlay = InkOverlayView(context, wetSurface)
        val committed = mutableListOf<InkStroke>()
        overlay.brushSpec = BuiltInBrushPresets.BALLPOINT.copy(thickness = 4f)
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) {
                committed += stroke
            }

            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }
        val page0 = InkAffineTransform(scaleX = 2.5f, scaleY = 2.5f, translateX = 10f, translateY = 20f)
        overlay.pageTransformsProvider = { p -> if (p == 0) page0 else null }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                page0.viewportToPage(InkPagePoint(viewportX, viewportY))

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                page0.pageToViewport(InkPagePoint(pageX, pageY))

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? = 0
        }

        val down = stylusPointerEvent(MotionEvent.ACTION_DOWN, 60f, 70f, 100L, 100L)
        val move = stylusPointerEvent(MotionEvent.ACTION_MOVE, 110f, 70f, 100L, 112L)
        val up = stylusPointerEvent(MotionEvent.ACTION_UP, 110f, 70f, 100L, 124L)
        assertTrue(overlay.onTouchEvent(down))
        assertTrue(overlay.onTouchEvent(move))
        assertTrue(overlay.onTouchEvent(up))
        listOf(down, move, up).forEach { it.recycle() }

        // Wet surface receives unscaled page-space thickness alongside invertible pageToViewTransform.
        assertEquals(listOf(page0), startedTransforms)
        org.junit.Assert.assertEquals(4f, startedBrushes.single().thickness, 0.001f)

        // Scrolling while a finished stroke is waiting for debounced handoff must request immediate handoff.
        val scrolled = InkAffineTransform(scaleX = 2.5f, scaleY = 2.5f, translateX = 10f, translateY = 80f)
        overlay.updateTransforms(mapOf(0 to scrolled))
        org.junit.Assert.assertEquals(1, requestHandoffCalls)

        // Deliver async handoff and inspect committed lookup helpers.
        finishedListener?.invoke(pendingIds.associateWith { null })
        org.junit.Assert.assertEquals(1, committed.size)
        overlay.submitStrokes(committed, mapOf(0 to scrolled))
        assertTrue(overlay.hasSameSubmittedStrokes(committed))
        assertTrue(overlay.hasTransformsForAll(committed))
        org.junit.Assert.assertFalse(
            overlay.hasSameSubmittedStrokes(listOf(committed.single().copy(id = "different"))),
        )

        // Idle updateTransforms with no pending finish strokes must not request extra handoffs.
        overlay.updateTransforms(mapOf(0 to page0))
        org.junit.Assert.assertEquals(1, requestHandoffCalls)
        org.junit.Assert.assertFalse(overlay.hasTransformsForAll(listOf(committed.single().copy(pageIndex = 3))))
    }

    @Test
    fun palmBeforeHoveringStylusIsSwallowedAndRejectedTouchesNeverFeedMotionPredictor() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        var finishedListener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)? = null
        val activeIds = LinkedHashSet<InProgressStrokeId>()
        val receivedPredictions = mutableListOf<MotionEvent?>()

        val wetSurface = object : WetStrokeSurface {
            override val view: android.view.View = android.view.View(context)
            override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
                finishedListener = listener
            }

            override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) = Unit
            override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId =
                InProgressStrokeId().also { activeIds += it }

            override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit
            override fun addToStroke(
                event: MotionEvent,
                pointerId: Int,
                strokeId: InProgressStrokeId,
                prediction: MotionEvent?,
            ) {
                receivedPredictions += prediction
            }

            override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
                if (activeIds.remove(strokeId)) finishedListener?.invoke(mapOf(strokeId to null))
            }

            override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
                activeIds.remove(strokeId)
            }

            override fun cancelUnfinishedStrokes() = activeIds.clear()
            override fun hasUnfinishedStrokes(): Boolean = activeIds.isNotEmpty()
        }

        val overlay = InkOverlayView(context, wetSurface)
        val recordedToolTypes = mutableListOf<Int>()
        var nextPredictionEventTime = 0L
        val fakePredictor = object : androidx.input.motionprediction.MotionEventPredictor {
            override fun record(event: MotionEvent) {
                recordedToolTypes += event.getToolType(event.actionIndex)
            }

            override fun predict(): MotionEvent? {
                val t = nextPredictionEventTime
                return MotionEvent.obtain(100L, t, MotionEvent.ACTION_MOVE, 140f, 140f, 0)
            }
        }
        InkOverlayView::class.java.getDeclaredField("motionPredictor\$delegate").apply {
            isAccessible = true
            set(overlay, lazyOf(fakePredictor))
        }

        val committed = mutableListOf<InkStroke>()
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) {
                committed += stroke
            }

            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }
        val page0 = InkAffineTransform(scaleX = 1f, scaleY = 1f, translateX = 0f, translateY = 0f)
        overlay.pageTransformsProvider = { page0 }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                InkPagePoint(viewportX, viewportY)

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                InkPagePoint(pageX, pageY)

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? = 0
        }
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        overlay.allowFingerDrawing = false

        // 1. Finger scroll touch without stylus hover passes through (false) and must NOT feed MotionEventPredictor.
        val fingerDown = stylusPointerEvent(
            action = MotionEvent.ACTION_DOWN,
            x = 50f,
            y = 50f,
            downTime = 10L,
            eventTime = 10L,
            pointerId = 0,
            toolType = MotionEvent.TOOL_TYPE_FINGER,
        )
        org.junit.Assert.assertFalse(overlay.dispatchTouchEvent(fingerDown))
        fingerDown.recycle()
        assertTrue(recordedToolTypes.isEmpty())

        // 2. Stylus hovers, then resting palm lands (ACTION_DOWN FINGER) BEFORE stylus tip touches glass.
        val hoverMove = stylusPointerEvent(
            action = MotionEvent.ACTION_HOVER_MOVE,
            x = 120f,
            y = 120f,
            downTime = 0L,
            eventTime = 50L,
            pointerId = 0,
            toolType = MotionEvent.TOOL_TYPE_STYLUS,
        )
        overlay.dispatchGenericMotionEvent(hoverMove)
        hoverMove.recycle()

        val palmDown = stylusPointerEvent(
            action = MotionEvent.ACTION_DOWN,
            x = 200f,
            y = 220f,
            downTime = 60L,
            eventTime = 60L,
            pointerId = 1,
            toolType = MotionEvent.TOOL_TYPE_FINGER,
        )
        assertTrue("Palm contacting while stylus hovers must be swallowed in WRITE mode", overlay.dispatchTouchEvent(palmDown))
        palmDown.recycle()
        assertTrue(recordedToolTypes.isEmpty())

        // 3. Stylus lands as secondary pointer while palm remains down -> stylus stroke draws and commits,
        // and multi-pointer palm+stylus events never pollute MotionEventPredictor with FINGER events.
        val multiProps = arrayOf(
            MotionEvent.PointerProperties().apply { id = 1; toolType = MotionEvent.TOOL_TYPE_FINGER },
            MotionEvent.PointerProperties().apply { id = 2; toolType = MotionEvent.TOOL_TYPE_STYLUS },
        )
        val stylusLandCoords = arrayOf(
            MotionEvent.PointerCoords().apply { x = 200f; y = 220f; pressure = 0.2f },
            MotionEvent.PointerCoords().apply { x = 120f; y = 120f; pressure = 0.7f },
        )
        val stylusPointerDown = MotionEvent.obtain(
            60L, 75L,
            MotionEvent.ACTION_POINTER_DOWN or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            2, multiProps, stylusLandCoords, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        assertTrue(overlay.dispatchTouchEvent(stylusPointerDown))
        stylusPointerDown.recycle()

        val multiMoveCoords = arrayOf(
            MotionEvent.PointerCoords().apply { x = 200f; y = 220f; pressure = 0.2f },
            MotionEvent.PointerCoords().apply { x = 135f; y = 135f; pressure = 0.7f },
        )
        val multiMove = MotionEvent.obtain(
            60L, 85L, MotionEvent.ACTION_MOVE,
            2, multiProps, multiMoveCoords, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        assertTrue(overlay.dispatchTouchEvent(multiMove))
        multiMove.recycle()

        val stylusPointerUp = MotionEvent.obtain(
            60L, 110L,
            MotionEvent.ACTION_POINTER_UP or (1 shl MotionEvent.ACTION_POINTER_INDEX_SHIFT),
            2, multiProps, multiMoveCoords, 0, 0, 1f, 1f, 0, 0, android.view.InputDevice.SOURCE_TOUCHSCREEN, 0,
        )
        assertTrue(overlay.dispatchTouchEvent(stylusPointerUp))
        stylusPointerUp.recycle()

        val palmUp = stylusPointerEvent(
            action = MotionEvent.ACTION_UP,
            x = 200f,
            y = 220f,
            downTime = 60L,
            eventTime = 120L,
            pointerId = 1,
            toolType = MotionEvent.TOOL_TYPE_FINGER,
        )
        assertTrue(overlay.dispatchTouchEvent(palmUp))
        palmUp.recycle()

        org.junit.Assert.assertEquals(1, committed.size)
        assertTrue(recordedToolTypes.none { it == MotionEvent.TOOL_TYPE_FINGER })

        // 4. Clean single-pointer stylus stroke records ONLY STYLUS events into MotionEventPredictor
        // and filters out eventTime=0 predictions while forwarding valid positive-eventTime predictions.
        receivedPredictions.clear()
        recordedToolTypes.clear()

        val stylusDown = stylusPointerEvent(MotionEvent.ACTION_DOWN, 100f, 100f, 200L, 200L)
        assertTrue(overlay.dispatchTouchEvent(stylusDown))
        stylusDown.recycle()

        nextPredictionEventTime = 0L
        val moveZeroPred = stylusPointerEvent(MotionEvent.ACTION_MOVE, 110f, 110f, 200L, 208L)
        assertTrue(overlay.dispatchTouchEvent(moveZeroPred))
        moveZeroPred.recycle()
        org.junit.Assert.assertNull(receivedPredictions.last())

        nextPredictionEventTime = 218L
        val moveValidPred = stylusPointerEvent(MotionEvent.ACTION_MOVE, 120f, 120f, 200L, 214L)
        assertTrue(overlay.dispatchTouchEvent(moveValidPred))
        moveValidPred.recycle()
        org.junit.Assert.assertNotNull(receivedPredictions.last())
        org.junit.Assert.assertEquals(218L, receivedPredictions.last()!!.eventTime)

        val stylusUp = stylusPointerEvent(MotionEvent.ACTION_UP, 120f, 120f, 200L, 222L)
        assertTrue(overlay.dispatchTouchEvent(stylusUp))
        stylusUp.recycle()

        org.junit.Assert.assertEquals(2, committed.size)
        assertTrue(recordedToolTypes.isNotEmpty())
        assertTrue(recordedToolTypes.all { it == MotionEvent.TOOL_TYPE_STYLUS })
    }

    @Test
    fun completedStrokesViewMatchesSubmittedFastPathAndDarkAppearanceToggle() {
        val context = org.robolectric.RuntimeEnvironment.getApplication()
        val view = CompletedStrokesView(context)
        val drawnOrder = mutableListOf<Pair<String, Boolean>>()
        view.onDrawStrokeOverride = { _, domain, _, dark ->
            drawnOrder += domain.id to dark
        }
        view.layout(0, 0, 200, 200)

        val s1 = InkStroke(
            id = "s1",
            documentId = "doc",
            documentRevision = 0,
            pageIndex = 0,
            brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(android.graphics.Color.BLACK, 4f, 1f, 0.3f),
            samples = listOf(
                StylusSample(10f, 10f, 0.5f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
                StylusSample(30f, 10f, 0.5f, null, null, 10L, StylusSample.SampleToolType.STYLUS),
            ),
            bounds = InkPageRect(10f, 10f, 30f, 10f),
            zOrder = 2,
            createdAt = 1L,
            updatedAt = 1L,
        )
        val s2 = s1.copy(id = "s2", zOrder = 1)
        val transform = mapOf(0 to InkAffineTransform(1f, 1f, 0f, 0f))

        view.submit(listOf(s1, s2), transform)
        assertTrue(view.matchesSubmittedStrokes(listOf(s1, s2)))
        org.junit.Assert.assertFalse(view.matchesSubmittedStrokes(listOf(s1)))

        val canvas = android.graphics.Canvas(android.graphics.Bitmap.createBitmap(200, 200, android.graphics.Bitmap.Config.ARGB_8888))
        view.draw(canvas)
        org.junit.Assert.assertEquals(listOf("s2" to false, "s1" to false), drawnOrder)

        drawnOrder.clear()
        view.darkAppearance = true
        view.draw(canvas)
        org.junit.Assert.assertEquals(listOf("s2" to true, "s1" to true), drawnOrder)
    }

    private fun stylusPointerEvent(
        action: Int,
        x: Float,
        y: Float,
        downTime: Long,
        eventTime: Long,
        pointerId: Int = 0,
        toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
    ): MotionEvent {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = pointerId
                this.toolType = toolType
            },
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                pressure = 0.7f
            },
        )
        val source = if (toolType == MotionEvent.TOOL_TYPE_STYLUS) {
            android.view.InputDevice.SOURCE_STYLUS
        } else {
            android.view.InputDevice.SOURCE_TOUCHSCREEN
        }
        return MotionEvent.obtain(downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, source, 0)
    }
}
