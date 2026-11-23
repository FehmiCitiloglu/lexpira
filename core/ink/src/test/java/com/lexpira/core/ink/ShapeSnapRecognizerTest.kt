package com.lexpira.core.ink

import android.content.Context
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.strokes.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.sin

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ShapeSnapRecognizerTest {

    private fun sample(x: Float, y: Float, t: Long): StylusSample = StylusSample(
        x = x,
        y = y,
        pressure = 0.6f,
        tiltRadians = 0.25f,
        orientationRadians = 0.5f,
        elapsedTimeMillis = t,
        toolType = StylusSample.SampleToolType.STYLUS,
    )

    @Test
    fun `isHoldTriggered enforces 400ms duration and under 6px movement`() {
        assertFalse(ShapeSnapRecognizer.isHoldTriggered(100f, 100f, 1000L, 101f, 101f, 1399L))
        assertTrue(ShapeSnapRecognizer.isHoldTriggered(100f, 100f, 1000L, 102f, 103f, 1400L))
        assertFalse(ShapeSnapRecognizer.isHoldTriggered(100f, 100f, 1000L, 106f, 100f, 1500L))
        assertFalse(ShapeSnapRecognizer.isHoldTriggered(100f, 100f, 1000L, 104.5f, 104.5f, 1500L))
    }

    @Test
    fun `recognizes near-horizontal line and snaps to exact horizontal`() {
        val raw = (0..20).map { i ->
            val x = 40f + i * 8f
            val y = 120f + sin(i * 0.6f) * 1.4f + i * 0.15f // slight tremor + <2° slope
            sample(x, y, i * 10L)
        } + List(6) { idx -> sample(200f + (idx % 2) * 0.4f, 123f, 220L + idx * 80L) } // trailing dwell jitter

        val snapped = ShapeSnapRecognizer.recognize(raw)
        assertNotNull(snapped)
        assertEquals(SnappedShapeKind.LINE, snapped!!.kind)
        assertTrue(snapped.samples.size >= 10)
        // Cardinal snap aligns start and end Y to horizontal.
        assertEquals(snapped.samples.first().y, snapped.samples.last().y, 0.01f)
        // Monotonic timestamps for StrokeRebuilder / StrokeCodec compatibility.
        for (i in 1 until snapped.samples.size) {
            assertTrue(snapped.samples[i].elapsedTimeMillis >= snapped.samples[i - 1].elapsedTimeMillis)
        }
    }

    @Test
    fun `recognizes single-stroke arrow with backward barb`() {
        val pts = mutableListOf<StylusSample>()
        var t = 0L
        // Straight shaft from (50, 100) to (210, 100)
        for (i in 0..16) {
            pts += sample(50f + i * 10f, 100f + (i % 2) * 0.5f, t)
            t += 10L
        }
        // Sharp backward barb from tip (210, 100) to (182, 82)
        for (i in 1..6) {
            val f = i / 6f
            pts += sample(210f - 28f * f, 100f - 18f * f, t)
            t += 10L
        }

        val snapped = ShapeSnapRecognizer.recognize(pts)
        assertNotNull(snapped)
        assertEquals(SnappedShapeKind.ARROW, snapped!!.kind)
        assertTrue("Arrow polyline should include symmetric barbs", snapped.samples.size >= 16)
        assertTrue(snapped.samples.any { it.y < 95f })
        assertTrue(snapped.samples.any { it.y > 105f })
    }

    @Test
    fun `recognizes closed rectangle without confusing it with an ellipse`() {
        val raw = mutableListOf<StylusSample>()
        var t = 0L
        fun addEdge(x0: Float, y0: Float, x1: Float, y1: Float) {
            for (i in 0 until 12) {
                val f = i / 12f
                raw += sample(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, t)
                t += 8L
            }
        }
        addEdge(40f, 50f, 200f, 50f)
        addEdge(200f, 50f, 200f, 150f)
        addEdge(200f, 150f, 40f, 150f)
        addEdge(40f, 150f, 42f, 52f)

        val snapped = ShapeSnapRecognizer.recognize(raw)
        assertNotNull(snapped)
        assertEquals(SnappedShapeKind.RECTANGLE, snapped!!.kind)
        val bounds = InkPageRect.of(snapped.samples.map { InkPagePoint(it.x, it.y) })
        assertEquals(40f, bounds.left, 2f)
        assertEquals(200f, bounds.right, 2f)
        assertEquals(50f, bounds.top, 2f)
        assertEquals(150f, bounds.bottom, 2f)
    }

    @Test
    fun `recognizes circle and elongated ellipse accurately`() {
        val circleRaw = (0..48).map { i ->
            val theta = 2.0 * PI * i / 48.0
            sample(
                x = 150f + (cos(theta) * 52.0).toFloat(),
                y = 150f + (sin(theta) * 50.0).toFloat(),
                t = i * 8L,
            )
        }
        val circleSnap = ShapeSnapRecognizer.recognize(circleRaw)
        assertNotNull(circleSnap)
        assertEquals(SnappedShapeKind.CIRCLE, circleSnap!!.kind)
        val circleBounds = InkPageRect.of(circleSnap.samples.map { InkPagePoint(it.x, it.y) })
        assertEquals(circleBounds.width, circleBounds.height, 1.5f)

        val ellipseRaw = (0..48).map { i ->
            val theta = 2.0 * PI * i / 48.0
            sample(
                x = 200f + (cos(theta) * 90.0).toFloat(),
                y = 200f + (sin(theta) * 40.0).toFloat(),
                t = i * 8L,
            )
        }
        val ellipseSnap = ShapeSnapRecognizer.recognize(ellipseRaw)
        assertNotNull(ellipseSnap)
        assertEquals(SnappedShapeKind.ELLIPSE, ellipseSnap!!.kind)
        val eBounds = InkPageRect.of(ellipseSnap.samples.map { InkPagePoint(it.x, it.y) })
        assertTrue(eBounds.width > eBounds.height * 1.8f)
    }

    @Test
    fun `recognizes left and right vertical academic margin brackets`() {
        fun buildBracket(serifDx: Float): List<StylusSample> {
            val raw = mutableListOf<StylusSample>()
            var t = 0L
            val spineX = 100f
            fun seg(x0: Float, y0: Float, x1: Float, y1: Float, steps: Int) {
                for (i in 0..steps) {
                    val f = i.toFloat() / steps
                    raw += sample(x0 + (x1 - x0) * f, y0 + (y1 - y0) * f, t)
                    t += 8L
                }
            }
            seg(spineX + serifDx, 40f, spineX, 40f, 5)
            seg(spineX, 40f, spineX, 180f, 16)
            seg(spineX, 180f, spineX + serifDx, 180f, 5)
            return raw
        }

        val leftBracket = ShapeSnapRecognizer.recognize(buildBracket(serifDx = 18f))
        assertNotNull(leftBracket)
        assertEquals(SnappedShapeKind.LEFT_BRACKET, leftBracket!!.kind)

        val rightBracket = ShapeSnapRecognizer.recognize(buildBracket(serifDx = -18f))
        assertNotNull(rightBracket)
        assertEquals(SnappedShapeKind.RIGHT_BRACKET, rightBracket!!.kind)
    }

    @Test
    fun `does not falsely snap freehand handwriting waves`() {
        val cursive = (0..40).map { i ->
            val x = 30f + i * 4f
            val y = 100f + sin(i * 0.9f) * 24f + cos(i * 0.35f) * 14f
            sample(x, y, i * 10L)
        }
        assertNull(ShapeSnapRecognizer.recognize(cursive))
    }

    @Test
    fun `straightenHighlighterPoint locks horizontal line and adapts to vertical drags`() {
        val anchor = InkPagePoint(50f, 120f)
        val (hPt, hAxis) = ShapeSnapRecognizer.straightenHighlighterPoint(anchor, InkPagePoint(140f, 127f), null)
        assertEquals(ShapeSnapRecognizer.StraightAxis.HORIZONTAL, hAxis)
        assertEquals(140f, hPt.x, 0.01f)
        assertEquals(120f, hPt.y, 0.01f)

        val (vPt, vAxis) = ShapeSnapRecognizer.straightenHighlighterPoint(anchor, InkPagePoint(53f, 220f), null)
        assertEquals(ShapeSnapRecognizer.StraightAxis.VERTICAL, vAxis)
        assertEquals(50f, vPt.x, 0.01f)
        assertEquals(220f, vPt.y, 0.01f)
    }

    @Test
    fun `InkOverlayView commits Hold-to-Snap line and Straight-Line Highlighter strokes`() {
        val context: Context = RuntimeEnvironment.getApplication()
        var finishedListener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)? = null
        val cancelled = mutableListOf<InProgressStrokeId>()
        val wet = object : WetStrokeSurface {
            override val view: View = View(context)
            override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) {
                finishedListener = listener
            }
            override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) = Unit
            override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId =
                InProgressStrokeId()
            override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit
            override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
                finishedListener?.invoke(mapOf(strokeId to null))
            }
            override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
                cancelled += strokeId
            }
            override fun cancelUnfinishedStrokes() = Unit
            override fun hasUnfinishedStrokes(): Boolean = false
        }

        val overlay = InkOverlayView(context, wet)
        val committed = mutableListOf<InkStroke>()
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) { committed += stroke }
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }
        val t0 = InkAffineTransform(1f, 1f, 0f, 0f)
        overlay.pageTransformsProvider = { t0 }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float) = InkPagePoint(viewportX, viewportY)
            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float) = InkPagePoint(pageX, pageY)
            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int = 0
        }

        fun stylusEv(action: Int, x: Float, y: Float, time: Long): MotionEvent {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.6f })
            return MotionEvent.obtain(100L, time, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }

        // 1. Hold-to-Snap straight line after 450ms pause at end
        overlay.holdToSnapEnabled = true
        overlay.setMode(InkToolStateMachine.InkMode.WRITE)
        val events = listOf(
            stylusEv(MotionEvent.ACTION_DOWN, 50f, 100f, 100L),
            stylusEv(MotionEvent.ACTION_MOVE, 100f, 102f, 120L),
            stylusEv(MotionEvent.ACTION_MOVE, 150f, 99f, 140L),
            stylusEv(MotionEvent.ACTION_MOVE, 210f, 101f, 160L),
            stylusEv(MotionEvent.ACTION_MOVE, 211f, 101f, 600L), // held still 440ms (<6px)
            stylusEv(MotionEvent.ACTION_UP, 211f, 101f, 620L),
        )
        events.forEach {
            overlay.dispatchTouchEvent(it)
            it.recycle()
        }
        assertEquals(1, cancelled.size)
        assertEquals(1, committed.size)
        val snappedStroke = committed[0]
        assertTrue(abs(snappedStroke.samples.first().y - snappedStroke.samples.last().y) < 0.05f)

        // 2. Straight-Line Highlighter Lock flattens vertical hand tremor completely
        overlay.brushSpec = BuiltInBrushPresets.HIGHLIGHTER
        overlay.straightHighlighterEnabled = true
        val hiEvents = listOf(
            stylusEv(MotionEvent.ACTION_DOWN, 60f, 240f, 1000L),
            stylusEv(MotionEvent.ACTION_MOVE, 110f, 252f, 1016L),
            stylusEv(MotionEvent.ACTION_MOVE, 180f, 229f, 1032L),
            stylusEv(MotionEvent.ACTION_UP, 220f, 248f, 1048L),
        )
        hiEvents.forEach {
            overlay.dispatchTouchEvent(it)
            it.recycle()
        }
        assertEquals(2, committed.size)
        val straightHi = committed[1]
        assertTrue(straightHi.samples.all { abs(it.y - 240f) < 0.05f })
    }
}
