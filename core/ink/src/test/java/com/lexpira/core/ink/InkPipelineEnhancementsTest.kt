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
}
