package com.lexpira.core.ink

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Matrix
import android.graphics.Paint
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.strokes.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
@GraphicsMode(GraphicsMode.Mode.NATIVE)
class InkOverlayViewTest {

    private class FakeWetSurface(context: Context) : WetStrokeSurface {
        override val view: View = View(context)
        private var finishedListener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)? = null
        val activeIds = LinkedHashSet<InProgressStrokeId>()
        val finishedHeldIds = LinkedHashSet<InProgressStrokeId>()
        val removedFinishedCalls = mutableListOf<Set<InProgressStrokeId>>()
        val movePointerIds = mutableListOf<Int>()
        val finishPointerIds = mutableListOf<Int>()
        val cancelledIds = mutableListOf<InProgressStrokeId>()
        var lastStartedBrush: BrushSpec? = null

        override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
            finishedListener = listener
        }

        override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) {
            removedFinishedCalls += strokeIds.toSet()
            finishedHeldIds.removeAll(strokeIds)
        }

        override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId {
            lastStartedBrush = scaledBrush
            return InProgressStrokeId().also { activeIds += it }
        }

        override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
            movePointerIds += pointerId
        }

        override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
            finishPointerIds += pointerId
            if (activeIds.remove(strokeId)) {
                finishedHeldIds += strokeId
                finishedListener?.invoke(mapOf(strokeId to null))
            }
        }

        override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
            activeIds.remove(strokeId)
            finishedHeldIds.remove(strokeId)
            cancelledIds += strokeId
        }

        override fun cancelUnfinishedStrokes() {
            cancelledIds += activeIds
            activeIds.clear()
        }

        override fun hasUnfinishedStrokes(): Boolean = activeIds.isNotEmpty()
    }

    private fun makeStroke(
        id: String,
        pageIndex: Int,
        colorArgb: Int = Color.BLACK,
        thickness: Float = 4f,
        opacity: Float = 1f,
        points: List<Pair<Float, Float>> = listOf(10f to 10f, 30f to 10f),
    ): InkStroke {
        val samples = points.mapIndexed { idx, (x, y) ->
            StylusSample(x, y, 0.7f, null, null, idx * 10L, StylusSample.SampleToolType.STYLUS)
        }
        return InkStroke(
            id = id,
            documentId = "doc-1",
            documentRevision = 0,
            pageIndex = pageIndex,
            brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(colorArgb, thickness, opacity, 0.3f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 0,
            createdAt = 1L,
            updatedAt = 1L,
        )
    }

    private fun countOpaquePixels(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Int {
        var count = 0
        for (y in top until bottom) {
            for (x in left until right) {
                if (Color.alpha(bitmap.getPixel(x, y)) > 0) count++
            }
        }
        return count
    }

    private fun stylusEvent(
        action: Int,
        x: Float,
        y: Float,
        downTime: Long = 100L,
        eventTime: Long = 100L,
        pointerId: Int = 0,
        toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
        flags: Int = 0,
        buttonState: Int = 0,
    ): MotionEvent {
        val props = arrayOf(
            MotionEvent.PointerProperties().apply {
                id = pointerId
                this.toolType = toolType
            }
        )
        val coords = arrayOf(
            MotionEvent.PointerCoords().apply {
                this.x = x
                this.y = y
                pressure = 0.7f
            }
        )
        return MotionEvent.obtain(
            downTime,
            eventTime,
            action,
            1,
            props,
            coords,
            0,
            buttonState,
            1f,
            1f,
            0,
            0,
            0,
            flags,
        )
    }

    @Test
    fun `CompletedStrokesView applies page transform matrix to canvas, hides off-page strokes, and lifts dark colors`() {
        val context = RuntimeEnvironment.getApplication()
        val view = CompletedStrokesView(context)
        val stroke = makeStroke(
            id = "s1",
            pageIndex = 2,
            colorArgb = Color.BLACK,
            thickness = 6f,
            opacity = 0.5f,
            points = listOf(10f to 10f, 30f to 10f),
        )
        val transform = InkAffineTransform(scaleX = 2f, scaleY = 2f, translateX = 80f, translateY = 120f)
        val transformsApplied = mutableListOf<Matrix>()
        val paint = Paint().apply { strokeWidth = 6f; isAntiAlias = false }
        view.onDrawStrokeOverride = { canvas, domain, matrix, dark ->
            transformsApplied += Matrix(matrix)
            val color = CompletedStrokesView.contrastAdjustedColor(domain.style.colorArgb, dark)
            paint.color = CompletedStrokesView.withOpacity(color, domain.style.opacity)
            canvas.drawLine(
                domain.samples.first().x,
                domain.samples.first().y,
                domain.samples.last().x,
                domain.samples.last().y,
                paint,
            )
        }

        // Light mode draw at transformed page coordinates (100..140, 140), NOT (10..30, 10).
        view.submit(listOf(stroke), mapOf(2 to transform))
        view.layout(0, 0, 200, 200)
        val lightBitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(lightBitmap))

        assertTrue(transformsApplied.isNotEmpty())
        val values = FloatArray(9).also { transformsApplied.first().getValues(it) }
        assertEquals(2f, values[Matrix.MSCALE_X], 0.001f)
        assertEquals(80f, values[Matrix.MTRANS_X], 0.001f)
        assertEquals(120f, values[Matrix.MTRANS_Y], 0.001f)
        assertTrue(countOpaquePixels(lightBitmap, 95, 130, 145, 150) > 0)
        assertEquals(0, countOpaquePixels(lightBitmap, 0, 0, 50, 50))

        // Scrolling away (page 2 transform removed) clears the stroke cleanly.
        view.submit(listOf(stroke), emptyMap())
        val scrolledBitmap = Bitmap.createBitmap(200, 200, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(scrolledBitmap))
        assertEquals(0, countOpaquePixels(scrolledBitmap, 0, 0, 200, 200))

        // Dark appearance contrast adjustment lifts dark ink toward white while preserving opacity.
        val lifted = CompletedStrokesView.withOpacity(
            CompletedStrokesView.contrastAdjustedColor(Color.BLACK, darkAppearance = true),
            opacity = 0.5f,
        )
        assertTrue(Color.red(lifted) > 100)
        assertEquals(127, Color.alpha(lifted))
    }

    @Test
    fun `InkOverlayView removes finished strokes from wetView, anchors to active page, and routes pointerId`() {
        val context = RuntimeEnvironment.getApplication()
        val wetSurface = FakeWetSurface(context)
        val overlay = InkOverlayView(context, wetSurface)
        val committed = mutableListOf<InkStroke>()
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) {
                committed += stroke
            }

            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }

        val page2Transform = InkAffineTransform(scaleX = 2f, scaleY = 2f, translateX = 40f, translateY = 60f)
        overlay.pageTransformsProvider = { page -> if (page == 2) page2Transform else null }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                if (viewportX in 40f..500f && viewportY in 60f..500f) {
                    page2Transform.viewportToPage(InkPagePoint(viewportX, viewportY))
                } else {
                    null
                }

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                page2Transform.pageToViewport(InkPagePoint(pageX, pageY))

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? =
                if (viewportX in 40f..500f && viewportY in 60f..500f) 2 else null
        }

        // Write with non-zero pointerId (pointerIndex = 0, pointerId = 7) to verify pointerId routing.
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        val down = stylusEvent(MotionEvent.ACTION_DOWN, 140f, 160f, 100L, 100L, pointerId = 7)
        val move = stylusEvent(MotionEvent.ACTION_MOVE, 240f, 160f, 100L, 110L, pointerId = 7)
        val up = stylusEvent(MotionEvent.ACTION_UP, 240f, 160f, 100L, 120L, pointerId = 7)
        assertTrue(overlay.onTouchEvent(down))
        assertTrue(overlay.onTouchEvent(move))
        assertTrue(overlay.onTouchEvent(up))
        listOf(down, move, up).forEach { it.recycle() }

        assertEquals(listOf(7), wetSurface.movePointerIds)
        assertEquals(listOf(7), wetSurface.finishPointerIds)
        assertTrue("Wet surface must have zero finished strokes retained", wetSurface.finishedHeldIds.isEmpty())
        assertEquals(1, wetSurface.removedFinishedCalls.size)

        assertEquals(1, committed.size)
        val saved = committed.single()
        assertEquals(2, saved.pageIndex)
        assertEquals(50f, saved.samples.first().x, 0.01f) // (140 - 40) / 2
        assertEquals(50f, saved.samples.first().y, 0.01f) // (160 - 60) / 2
        assertEquals(100f, saved.samples.last().x, 0.01f) // (240 - 40) / 2
    }

    @Test
    fun `InkOverlayView rejects off-page writes, sweeps fast eraser drags, and cancels FLAG_CANCELED strokes`() {
        val context = RuntimeEnvironment.getApplication()
        val wetSurface = FakeWetSurface(context)
        val overlay = InkOverlayView(context, wetSurface)
        val erased = mutableListOf<List<String>>()
        var committedCount = 0

        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) {
                committedCount++
            }

            override fun onStrokesEraseRequested(strokeIds: List<String>) {
                erased += strokeIds
            }

            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }

        val pageTransform = InkAffineTransform(scaleX = 2f, scaleY = 2f, translateX = 0f, translateY = 0f)
        overlay.pageTransformsProvider = { page -> if (page == 2) pageTransform else null }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                if (viewportX in 0f..500f && viewportY in 0f..500f) {
                    pageTransform.viewportToPage(InkPagePoint(viewportX, viewportY))
                } else {
                    null
                }

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                pageTransform.pageToViewport(InkPagePoint(pageX, pageY))

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? =
                if (viewportX in 0f..500f && viewportY in 0f..500f) 2 else null
        }

        // Off-page touch in WRITE mode (even with allowFingerDrawing) returns false & passes through.
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        overlay.allowFingerDrawing = true
        val offPageDown = stylusEvent(MotionEvent.ACTION_DOWN, 700f, 700f, toolType = MotionEvent.TOOL_TYPE_FINGER)
        assertFalse(overlay.onTouchEvent(offPageDown))
        offPageDown.recycle()
        assertTrue(wetSurface.activeIds.isEmpty())

        // Submit a thick stroke on page 2 at x=100 (view x=200), y=50..150 (view y=100..300).
        val targetStroke = makeStroke(
            id = "page2-stroke",
            pageIndex = 2,
            thickness = 12f,
            points = listOf(100f to 50f, 100f to 150f),
        )
        overlay.submitStrokes(listOf(targetStroke), mapOf(2 to pageTransform))

        // Fast drag segment jumping directly across x=200 (100 -> 300 in one MOVE) must erase via segment sweep,
        // and immediately suppress duplicate erase callbacks on subsequent MOVE events.
        overlay.setMode(InkToolStateMachine.InkMode.ERASE)
        val eDown = stylusEvent(MotionEvent.ACTION_DOWN, 100f, 200f, 200L, 200L)
        val eMove1 = stylusEvent(MotionEvent.ACTION_MOVE, 300f, 200f, 200L, 210L)
        val eMove2 = stylusEvent(MotionEvent.ACTION_MOVE, 350f, 200f, 200L, 220L)
        val eUp = stylusEvent(MotionEvent.ACTION_UP, 350f, 200f, 200L, 230L)
        assertTrue(overlay.onTouchEvent(eDown))
        assertTrue(overlay.onTouchEvent(eMove1))
        assertTrue(overlay.onTouchEvent(eMove2))
        assertTrue(overlay.onTouchEvent(eUp))
        listOf(eDown, eMove1, eMove2, eUp).forEach { it.recycle() }

        assertEquals(listOf(listOf("page2-stroke")), erased)

        // Stylus stroke followed by UP with FLAG_CANCELED must roll back and not commit.
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        val cDown = stylusEvent(MotionEvent.ACTION_DOWN, 40f, 40f, 300L, 300L)
        val cMove = stylusEvent(MotionEvent.ACTION_MOVE, 60f, 60f, 300L, 310L)
        val cUp = stylusEvent(
            MotionEvent.ACTION_UP,
            60f,
            60f,
            300L,
            320L,
            flags = MotionEvent.FLAG_CANCELED,
        )
        assertTrue(overlay.onTouchEvent(cDown))
        assertTrue(overlay.onTouchEvent(cMove))
        assertTrue(overlay.onTouchEvent(cUp))
        listOf(cDown, cMove, cUp).forEach { it.recycle() }

        assertEquals(0, committedCount)
        assertEquals(1, wetSurface.cancelledIds.size)
        assertFalse(overlay.hasUnfinishedStrokes())
        assertTrue(wetSurface.finishedHeldIds.isEmpty())
    }

    @Test
    fun `sanitizeOrientationRadians normalizes Android negative AXIS_ORIENTATION and BuiltIn HIGHLIGHTER caps dark opacity`() {
        val twoPi = (Math.PI * 2.0).toFloat()
        val wrapped = StrokeRebuilder.sanitizeOrientationRadians(-1.2f)
        assertTrue(wrapped in 0f..twoPi)
        assertTrue(wrapped < twoPi)
        assertEquals(-1.2f + twoPi, wrapped, 0.001f)

        val wrappedPi = StrokeRebuilder.sanitizeOrientationRadians((-Math.PI).toFloat())
        assertEquals(Math.PI.toFloat(), wrappedPi, 0.001f)

        assertEquals(
            androidx.ink.strokes.StrokeInput.NO_ORIENTATION,
            StrokeRebuilder.sanitizeOrientationRadians(androidx.ink.strokes.StrokeInput.NO_ORIENTATION),
        )
        assertEquals(
            androidx.ink.strokes.StrokeInput.NO_ORIENTATION,
            StrokeRebuilder.sanitizeOrientationRadians(Float.NaN),
        )

        assertTrue(BuiltInBrushPresets.HIGHLIGHTER.opacity <= CompletedStrokesView.DARK_HIGHLIGHTER_MAX_OPACITY)
        assertTrue(BuiltInBrushPresets.HIGHLIGHTER.tipScaleX < 1.0f)
        assertTrue(BuiltInBrushPresets.HIGHLIGHTER.thickness <= 12f)
    }

    @Test
    fun `InkOverlayView clamps stylus axes, fires onTouchStrokeStarted, and commits stroke with valid orientation`() {
        val context = RuntimeEnvironment.getApplication()
        val wetSurface = FakeWetSurface(context)
        val overlay = InkOverlayView(context, wetSurface)
        val committed = mutableListOf<InkStroke>()
        var strokeStartedCallbacks = 0

        overlay.onTouchStrokeStarted = { strokeStartedCallbacks++ }
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) {
                committed += stroke
            }

            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }
        val page0 = InkAffineTransform(scaleX = 1f, scaleY = 1f, translateX = 0f, translateY = 0f)
        overlay.pageTransformsProvider = { p -> if (p == 0) page0 else null }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                if (viewportX in 0f..500f && viewportY in 0f..500f) InkPagePoint(viewportX, viewportY) else null

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                InkPagePoint(pageX, pageY)

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? =
                if (viewportX in 0f..500f && viewportY in 0f..500f) 0 else null
        }

        fun stylusAxesEvent(
            action: Int,
            x: Float,
            y: Float,
            downTime: Long,
            eventTime: Long,
            pressure: Float,
            tilt: Float,
            orientation: Float,
        ): MotionEvent {
            val props = arrayOf(
                MotionEvent.PointerProperties().apply {
                    id = 0
                    toolType = MotionEvent.TOOL_TYPE_STYLUS
                }
            )
            val coords = arrayOf(
                MotionEvent.PointerCoords().apply {
                    this.x = x
                    this.y = y
                    this.pressure = pressure
                    setAxisValue(MotionEvent.AXIS_TILT, tilt)
                    setAxisValue(MotionEvent.AXIS_ORIENTATION, orientation)
                }
            )
            return MotionEvent.obtain(downTime, eventTime, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }

        val down = stylusAxesEvent(MotionEvent.ACTION_DOWN, 20f, 30f, 100L, 100L, pressure = 1.35f, tilt = 2.4f, orientation = -1.2f)
        val move = stylusAxesEvent(MotionEvent.ACTION_MOVE, 60f, 45f, 100L, 116L, pressure = 0.8f, tilt = 0.5f, orientation = -0.5f)
        // Add batched duplicate of final point at identical timestamp to verify sample deduplication.
        val dupCoords = arrayOf(
            MotionEvent.PointerCoords().apply {
                x = 60f
                y = 45f
                pressure = 0.8f
                setAxisValue(MotionEvent.AXIS_TILT, 0.5f)
                setAxisValue(MotionEvent.AXIS_ORIENTATION, -0.5f)
            }
        )
        move.addBatch(116L, dupCoords, 0)
        val up = stylusAxesEvent(MotionEvent.ACTION_UP, 90f, 60f, 100L, 132L, pressure = 0.1f, tilt = 0.2f, orientation = 0.4f)

        assertTrue(overlay.onTouchEvent(down))
        assertTrue(overlay.onTouchEvent(move))
        assertTrue(overlay.onTouchEvent(up))
        listOf(down, move, up).forEach { it.recycle() }

        assertEquals(1, strokeStartedCallbacks)
        assertEquals(1, committed.size)
        val samples = committed.single().samples
        assertTrue(samples.size >= 3)
        val halfPi = (Math.PI / 2.0).toFloat()
        val twoPi = (Math.PI * 2.0).toFloat()
        assertEquals(1.0f, samples.first().pressure!!, 0.0001f)
        assertEquals(halfPi, samples.first().tiltRadians!!, 0.001f)
        assertTrue(samples.all { s -> (s.pressure ?: 0f) in 0f..1f })
        assertTrue(samples.all { s -> (s.tiltRadians ?: 0f) in 0f..(halfPi + 0.0001f) })
        assertTrue(samples.all { s -> val o = s.orientationRadians ?: 0f; o >= 0f && o < twoPi })
        val dupCount = samples.count { it.x == 60f && it.y == 45f && it.elapsedTimeMillis == 16L }
        assertEquals(1, dupCount)
    }

    @Test
    fun `rapid sequential stylus strokes with same pointerId before async handoff both commit without overwriting`() {
        val context = RuntimeEnvironment.getApplication()
        var finishedListener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)? = null
        val asyncSurface = object : WetStrokeSurface {
            override val view: View = View(context)
            val activeIds = LinkedHashSet<InProgressStrokeId>()
            val pendingHandoffIds = LinkedHashSet<InProgressStrokeId>()
            val removedIds = mutableListOf<Set<InProgressStrokeId>>()

            override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
                finishedListener = listener
            }

            override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) {
                removedIds += strokeIds.toSet()
                pendingHandoffIds.removeAll(strokeIds)
            }

            override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId =
                InProgressStrokeId().also { activeIds += it }

            override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit

            override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
                if (activeIds.remove(strokeId)) {
                    // Simulate InProgressStrokesView handoffDebounceTimeMs holding finished wet stroke
                    // until subsequent rapid strokes have already started on pointerId = 0.
                    pendingHandoffIds += strokeId
                }
            }

            override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
                activeIds.remove(strokeId)
            }

            override fun cancelUnfinishedStrokes() {
                activeIds.clear()
            }

            override fun hasUnfinishedStrokes(): Boolean = activeIds.isNotEmpty()

            fun flushHandoff() {
                val batch = pendingHandoffIds.associateWith { null }
                finishedListener?.invoke(batch)
            }
        }

        val overlay = InkOverlayView(context, asyncSurface)
        val committed = mutableListOf<InkStroke>()
        var seq = 0
        overlay.strokeIdFactory = { "stroke-${++seq}" }
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) {
                committed += stroke
            }

            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }
        val page0 = InkAffineTransform(scaleX = 1f, scaleY = 1f, translateX = 0f, translateY = 0f)
        overlay.pageTransformsProvider = { p -> if (p == 0) page0 else null }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                InkPagePoint(viewportX, viewportY)

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                InkPagePoint(pageX, pageY)

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? = 0
        }

        // Stroke 1: crossbar of 't' on pointerId = 0, finishes BEFORE async handoff fires.
        val s1Down = stylusEvent(MotionEvent.ACTION_DOWN, 20f, 30f, 100L, 100L)
        val s1Move = stylusEvent(MotionEvent.ACTION_MOVE, 60f, 30f, 100L, 110L)
        val s1Up = stylusEvent(MotionEvent.ACTION_UP, 60f, 30f, 100L, 120L)
        assertTrue(overlay.onTouchEvent(s1Down))
        assertTrue(overlay.onTouchEvent(s1Move))
        assertTrue(overlay.onTouchEvent(s1Up))
        listOf(s1Down, s1Move, s1Up).forEach { it.recycle() }

        // Stroke 2 starts 30ms later on the SAME pointerId = 0 before Stroke 1 hands off!
        val s2Down = stylusEvent(MotionEvent.ACTION_DOWN, 80f, 25f, 150L, 150L)
        val s2Up = stylusEvent(MotionEvent.ACTION_UP, 82f, 26f, 150L, 165L)
        assertTrue(overlay.onTouchEvent(s2Down))
        assertTrue(overlay.onTouchEvent(s2Up))
        listOf(s2Down, s2Up).forEach { it.recycle() }

        assertEquals(2, asyncSurface.pendingHandoffIds.size)
        assertEquals(0, committed.size)

        // Debounced handoff delivers both InkStrokeIds together -> BOTH must commit.
        asyncSurface.flushHandoff()
        assertEquals(listOf("stroke-1", "stroke-2"), committed.map { it.id })
        assertTrue(asyncSurface.pendingHandoffIds.isEmpty())
    }
}
