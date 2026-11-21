package com.lexpira.core.ink

import android.app.Application
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.strokes.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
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
class LassoBugFixesTest {

    private class FakeWetSurface(context: Context) : WetStrokeSurface {
        override val view: View = View(context)
        private val activeIds = mutableSetOf<InProgressStrokeId>()
        override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) = Unit
        override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) = Unit
        override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec): InProgressStrokeId =
            InProgressStrokeId().also { activeIds += it }

        override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit
        override fun addToStroke(
            event: MotionEvent,
            pointerId: Int,
            strokeId: InProgressStrokeId,
            prediction: MotionEvent?,
        ) = Unit

        override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) {
            activeIds.remove(strokeId)
        }

        override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) {
            activeIds.remove(strokeId)
        }

        override fun cancelUnfinishedStrokes() = activeIds.clear()
        override fun hasUnfinishedStrokes(): Boolean = activeIds.isNotEmpty()
    }

    private fun pointerEvent(
        action: Int,
        coords: List<Triple<Int, Float, Float>>,
        toolTypes: List<Int>,
        actionIndex: Int = 0,
        downTime: Long = 100L,
        eventTime: Long = 120L,
    ): MotionEvent {
        val props = Array(coords.size) { i ->
            MotionEvent.PointerProperties().apply {
                id = coords[i].first
                toolType = toolTypes[i]
            }
        }
        val ptrCoords = Array(coords.size) { i ->
            MotionEvent.PointerCoords().apply {
                x = coords[i].second
                y = coords[i].third
                pressure = 0.7f
            }
        }
        val packedAction = if (action == MotionEvent.ACTION_POINTER_DOWN || action == MotionEvent.ACTION_POINTER_UP) {
            action or (actionIndex shl MotionEvent.ACTION_POINTER_INDEX_SHIFT)
        } else {
            action
        }
        return MotionEvent.obtain(downTime, eventTime, packedAction, coords.size, props, ptrCoords, 0, 0, 1f, 1f, 0, 0, 0, 0)
    }

    private fun singleEvent(
        action: Int,
        x: Float,
        y: Float,
        toolType: Int = MotionEvent.TOOL_TYPE_STYLUS,
        pointerId: Int = 0,
        eventTime: Long = 120L,
    ): MotionEvent = pointerEvent(
        action = action,
        coords = listOf(Triple(pointerId, x, y)),
        toolTypes = listOf(toolType),
        eventTime = eventTime,
    )

    private fun identityBridge(pageRectLeft: Float = 0f, pageRectRight: Float = 500f): InkCoordinateBridge =
        object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float): InkPagePoint? =
                if (viewportX in pageRectLeft..pageRectRight && viewportY in 0f..700f) {
                    InkPagePoint(viewportX, viewportY)
                } else {
                    null
                }

            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float): InkPagePoint =
                InkPagePoint(pageX, pageY)

            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int? =
                if (viewportX in pageRectLeft..pageRectRight && viewportY in 0f..700f) 0 else null
        }

    private fun sampleStroke(id: String, x0: Float, y0: Float, x1: Float, y1: Float, color: Int = Color.RED): InkStroke {
        val samples = listOf(
            StylusSample(x0, y0, 0.5f, null, null, 0L, StylusSample.SampleToolType.STYLUS),
            StylusSample(x1, y1, 0.5f, null, null, 16L, StylusSample.SampleToolType.STYLUS),
        )
        return InkStroke(
            id = id,
            documentId = "doc",
            documentRevision = 0,
            pageIndex = 0,
            brushPresetId = BuiltInBrushPresets.BALLPOINT.presetId,
            style = InkStrokeStyle(color, 10f, 1f, 0f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 0,
            createdAt = 100L,
            updatedAt = 100L,
        )
    }

    private fun hasNonWhitePixelIn(bitmap: Bitmap, left: Int, top: Int, right: Int, bottom: Int): Boolean {
        for (y in top.coerceAtLeast(0)..bottom.coerceAtMost(bitmap.height - 1)) {
            for (x in left.coerceAtLeast(0)..right.coerceAtMost(bitmap.width - 1)) {
                val p = bitmap.getPixel(x, y)
                if (Color.alpha(p) > 0 && (Color.red(p) < 245 || Color.green(p) < 245 || Color.blue(p) < 245)) {
                    return true
                }
            }
        }
        return false
    }

    @Test
    fun inkOverlayDrawsLassoTrailAndAreaSelectionFrame() {
        val app: Application = RuntimeEnvironment.getApplication()
        val overlay = InkOverlayView(app, FakeWetSurface(app))
        assertFalse("InkOverlayView must not skip dispatchDraw invalidation", overlay.willNotDraw())

        overlay.coordinateBridge = identityBridge()
        overlay.pageTransformsProvider = { InkAffineTransform(1f, 1f, 0f, 0f) }
        overlay.measure(
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY),
        )
        overlay.layout(0, 0, 300, 300)

        var completedRegion: LassoRegion? = null
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) = Unit
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
            override fun onLassoCompleted(region: LassoRegion?, strokeIds: List<String>) {
                completedRegion = region
            }
        }

        overlay.setMode(InkToolStateMachine.InkMode.LASSO)
        assertTrue(overlay.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 20f, 20f)))
        assertTrue(overlay.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 120f, 20f, eventTime = 130L)))
        assertTrue(overlay.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 120f, 120f, eventTime = 140L)))

        val duringTrail = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        Canvas(duringTrail).apply {
            drawColor(Color.WHITE)
            overlay.draw(this)
        }
        assertTrue("Active lasso trail must be drawn on InkOverlayView", hasNonWhitePixelIn(duringTrail, 15, 15, 130, 130))

        assertTrue(overlay.dispatchTouchEvent(singleEvent(MotionEvent.ACTION_UP, 20f, 120f, eventTime = 150L)))
        assertNotNull(completedRegion)
        overlay.setSelectedArea(completedRegion)

        val afterSelection = Bitmap.createBitmap(300, 300, Bitmap.Config.ARGB_8888)
        Canvas(afterSelection).apply {
            drawColor(Color.WHITE)
            overlay.draw(this)
        }
        assertTrue("Selected lasso region frame must be drawn", hasNonWhitePixelIn(afterSelection, 10, 10, 135, 135))
    }

    @Test
    fun lassoAcceptsSingleFingerAndMouseWithAllowFingerDrawingFalseAndCancelsOnPinch() {
        val app: Application = RuntimeEnvironment.getApplication()
        val overlay = InkOverlayView(app, FakeWetSurface(app))
        overlay.allowFingerDrawing = false
        overlay.coordinateBridge = identityBridge()
        overlay.pageTransformsProvider = { InkAffineTransform(1f, 1f, 0f, 0f) }
        overlay.setMode(InkToolStateMachine.InkMode.LASSO)

        val completed = mutableListOf<Pair<LassoRegion?, List<String>>>()
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) = Unit
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
            override fun onLassoCompleted(region: LassoRegion?, strokeIds: List<String>) {
                completed += region to strokeIds
            }
        }

        // 1. Single-finger lasso when allowFingerDrawing = false still works.
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 10f, 10f, MotionEvent.TOOL_TYPE_FINGER)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 90f, 10f, MotionEvent.TOOL_TYPE_FINGER, eventTime = 130L)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 90f, 90f, MotionEvent.TOOL_TYPE_FINGER, eventTime = 140L)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_UP, 10f, 90f, MotionEvent.TOOL_TYPE_FINGER, eventTime = 150L)))
        assertEquals(1, completed.size)
        assertNotNull(completed[0].first)

        // 2. Mouse lasso also works cleanly.
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 30f, 30f, MotionEvent.TOOL_TYPE_MOUSE)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 130f, 30f, MotionEvent.TOOL_TYPE_MOUSE, eventTime = 230L)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 130f, 130f, MotionEvent.TOOL_TYPE_MOUSE, eventTime = 240L)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_UP, 30f, 130f, MotionEvent.TOOL_TYPE_MOUSE, eventTime = 250L)))
        assertEquals(2, completed.size)

        // 3. Second finger arriving mid-finger-lasso cancels and hands pinch/pan back to PdfView.
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 10f, 10f, MotionEvent.TOOL_TYPE_FINGER, pointerId = 0)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 80f, 10f, MotionEvent.TOOL_TYPE_FINGER, pointerId = 0, eventTime = 330L)))
        val pinchDown = pointerEvent(
            action = MotionEvent.ACTION_POINTER_DOWN,
            coords = listOf(Triple(0, 80f, 10f), Triple(1, 200f, 200f)),
            toolTypes = listOf(MotionEvent.TOOL_TYPE_FINGER, MotionEvent.TOOL_TYPE_FINGER),
            actionIndex = 1,
            eventTime = 340L,
        )
        assertFalse("Second finger should hand gesture back to PdfView", overlay.onTouchEvent(pinchDown))
        assertEquals(2, completed.size)
    }

    @Test
    fun stylusLassoSwallowsPalmAndIgnoresPalmMoves() {
        val app: Application = RuntimeEnvironment.getApplication()
        val overlay = InkOverlayView(app, FakeWetSurface(app))
        val targetStroke = sampleStroke("s-in", 40f, 40f, 60f, 60f)
        overlay.coordinateBridge = identityBridge()
        overlay.pageTransformsProvider = { InkAffineTransform(1f, 1f, 0f, 0f) }
        overlay.submitStrokes(listOf(targetStroke), mapOf(0 to InkAffineTransform(1f, 1f, 0f, 0f)))
        overlay.setMode(InkToolStateMachine.InkMode.LASSO)

        var selectedIds: List<String> = emptyList()
        var recordedRegion: LassoRegion? = null
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) = Unit
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
            override fun onLassoCompleted(region: LassoRegion?, strokeIds: List<String>) {
                recordedRegion = region
                selectedIds = strokeIds
            }
        }

        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 20f, 20f, MotionEvent.TOOL_TYPE_STYLUS, pointerId = 0)))
        // Palm lands far away at (480, 480) — must be swallowed AND must not inject points into lasso!
        val palmDown = pointerEvent(
            action = MotionEvent.ACTION_POINTER_DOWN,
            coords = listOf(Triple(0, 20f, 20f), Triple(1, 480f, 480f)),
            toolTypes = listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_FINGER),
            actionIndex = 1,
            eventTime = 130L,
        )
        assertTrue("Palm must be swallowed while stylus owns lasso", overlay.onTouchEvent(palmDown))

        val bothMove = pointerEvent(
            action = MotionEvent.ACTION_MOVE,
            coords = listOf(Triple(0, 90f, 20f), Triple(1, 495f, 495f)),
            toolTypes = listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_FINGER),
            eventTime = 140L,
        )
        assertTrue(overlay.onTouchEvent(bothMove))

        val palmUp = pointerEvent(
            action = MotionEvent.ACTION_POINTER_UP,
            coords = listOf(Triple(0, 90f, 90f), Triple(1, 495f, 495f)),
            toolTypes = listOf(MotionEvent.TOOL_TYPE_STYLUS, MotionEvent.TOOL_TYPE_FINGER),
            actionIndex = 1,
            eventTime = 150L,
        )
        assertTrue("Palm lift must remain swallowed without closing stylus lasso", overlay.onTouchEvent(palmUp))
        assertEquals(null, recordedRegion)

        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 90f, 90f, MotionEvent.TOOL_TYPE_STYLUS, pointerId = 0, eventTime = 160L)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_UP, 20f, 90f, MotionEvent.TOOL_TYPE_STYLUS, pointerId = 0, eventTime = 170L)))

        assertEquals(listOf("s-in"), selectedIds)
        val region = recordedRegion!!
        assertTrue("Palm x=495 must not pollute stylus lasso bounds (was ${region.bounds})", region.bounds.right < 120f)
    }

    @Test
    fun tapInLassoClearsSelectionAndMarginLassoResolvesPage() {
        val app: Application = RuntimeEnvironment.getApplication()
        val overlay = InkOverlayView(app, FakeWetSurface(app))
        // Page spans horizontal viewport [100..500], leaving [0..99] as horizontal margin.
        overlay.coordinateBridge = identityBridge(pageRectLeft = 100f, pageRectRight = 500f)
        overlay.pageTransformsProvider = { InkAffineTransform(1f, 1f, 0f, 0f) }
        overlay.measure(
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(600, View.MeasureSpec.EXACTLY),
        )
        overlay.layout(0, 0, 600, 600)
        overlay.setMode(InkToolStateMachine.InkMode.LASSO)

        var completedCount = 0
        var clearedCount = 0
        var lastRegion: LassoRegion? = null
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) = Unit
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
            override fun onLassoCompleted(region: LassoRegion?, strokeIds: List<String>) {
                completedCount++
                lastRegion = region
            }

            override fun onLassoCleared() {
                clearedCount++
            }
        }

        // Start in left margin (x=40), circle into page, lift.
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 40f, 100f)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 240f, 100f, eventTime = 130L)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_MOVE, 240f, 220f, eventTime = 140L)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_UP, 40f, 220f, eventTime = 150L)))
        assertEquals(1, completedCount)
        assertEquals(0, lastRegion?.pageIndex)

        overlay.setSelectedArea(lastRegion)

        // Tap outside (< 3 points) clears selection instead of starting an empty OCR region.
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_DOWN, 350f, 400f)))
        assertTrue(overlay.onTouchEvent(singleEvent(MotionEvent.ACTION_UP, 350f, 400f, eventTime = 220L)))
        assertEquals(1, completedCount)
        assertEquals(1, clearedCount)
    }

    @Test
    fun completedStrokesViewRebuildsOnMoveAndRecolorEvenWithSameTimestamp() {
        val app: Application = RuntimeEnvironment.getApplication()
        val view = CompletedStrokesView(app)
        val strokePaint = android.graphics.Paint().apply { strokeWidth = 10f; isAntiAlias = false }
        view.onDrawStrokeOverride = { canvas, domain, matrix, _ ->
            strokePaint.color = domain.style.colorArgb
            val pts = floatArrayOf(
                domain.samples.first().x, domain.samples.first().y,
                domain.samples.last().x, domain.samples.last().y,
            )
            matrix.mapPoints(pts)
            canvas.drawLine(pts[0], pts[1], pts[2], pts[3], strokePaint)
        }
        view.measure(
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
            View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY),
        )
        view.layout(0, 0, 240, 240)
        val transform = mapOf(0 to InkAffineTransform(1f, 1f, 0f, 0f))

        val initial = sampleStroke("s1", 20f, 20f, 50f, 20f, color = Color.RED)
        view.submit(listOf(initial), transform)
        val bmp1 = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        Canvas(bmp1).apply {
            drawColor(Color.WHITE)
            view.draw(this)
        }
        assertTrue("Initial stroke should draw around y=20", hasNonWhitePixelIn(bmp1, 15, 10, 55, 30))
        assertFalse("Destination y=140 should be empty initially", hasNonWhitePixelIn(bmp1, 115, 130, 155, 150))

        // Move WITHOUT advancing updatedAt (e.g. deterministic clock or sub-ms edit).
        val movedSameTs = initial.translated(100f, 120f, initial.updatedAt)
        view.submit(listOf(movedSameTs), transform)
        val bmp2 = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        Canvas(bmp2).apply {
            drawColor(Color.WHITE)
            view.draw(this)
        }
        assertFalse("Old location y=20 must clear after move", hasNonWhitePixelIn(bmp2, 15, 10, 55, 30))
        assertTrue("New location y=140 must render moved stroke", hasNonWhitePixelIn(bmp2, 115, 130, 155, 150))

        // Recolor WITHOUT advancing updatedAt.
        val recoloredSameTs = movedSameTs.withStyle(movedSameTs.style.copy(colorArgb = Color.BLUE), movedSameTs.updatedAt)
        view.submit(listOf(recoloredSameTs), transform)
        val bmp3 = Bitmap.createBitmap(240, 240, Bitmap.Config.ARGB_8888)
        Canvas(bmp3).apply {
            drawColor(Color.WHITE)
            view.draw(this)
        }
        var foundBlue = false
        for (y in 130..150) {
            for (x in 115..155) {
                val p = bmp3.getPixel(x, y)
                if (Color.blue(p) > Color.red(p) + 40) {
                    foundBlue = true
                    break
                }
            }
            if (foundBlue) break
        }
        assertTrue("Recolored stroke must repaint in blue", foundBlue)
    }
}
