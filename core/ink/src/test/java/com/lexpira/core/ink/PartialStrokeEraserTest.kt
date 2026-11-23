package com.lexpira.core.ink

import android.content.Context
import android.graphics.Color
import android.view.MotionEvent
import android.view.View
import androidx.ink.authoring.InProgressStrokeId
import androidx.ink.strokes.Stroke
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PartialStrokeEraserTest {

    private fun lineStroke(
        id: String,
        x0: Float,
        x1: Float,
        y: Float = 100f,
        steps: Int = 20,
        presetId: String = BuiltInBrushPresets.BALLPOINT.presetId,
        thickness: Float = 2f,
    ): InkStroke {
        val samples = (0..steps).map { i ->
            val f = i.toFloat() / steps.toFloat()
            StylusSample(
                x = x0 + (x1 - x0) * f,
                y = y,
                pressure = 0.5f,
                tiltRadians = null,
                orientationRadians = null,
                elapsedTimeMillis = i * 5L,
                toolType = StylusSample.SampleToolType.STYLUS,
            )
        }
        return InkStroke(
            id = id,
            documentId = "doc-1",
            documentRevision = 0,
            pageIndex = 0,
            brushPresetId = presetId,
            style = InkStrokeStyle(Color.BLACK, thickness, 1f, 0.3f),
            samples = samples,
            bounds = InkPageRect.of(samples.map { InkPagePoint(it.x, it.y) }),
            zOrder = 1,
            createdAt = 10L,
            updatedAt = 10L,
        )
    }

    @Test
    fun `splits stroke cleanly into two fragments around eraser crossing`() {
        val stroke = lineStroke(id = "s-orig", x0 = 0f, x1 = 200f, y = 100f)
        var seq = 0
        val result = PartialStrokeEraser.eraseSegment(
            strokes = listOf(stroke),
            pageIndex = 0,
            segStart = InkPagePoint(100f, 80f),
            segEnd = InkPagePoint(100f, 120f),
            baseRadiusPoints = 10f,
            highlighterOnly = false,
            updatedAt = 500L,
            newId = { "frag-${++seq}" },
        )

        assertTrue(result.hasChanges)
        assertEquals(listOf("s-orig"), result.removed.map { it.id })
        assertEquals(2, result.added.size)

        val left = result.added[0]
        val right = result.added[1]
        assertTrue("Left fragment should end near x=89 (got ${left.bounds.right})", left.bounds.right in 85f..92f)
        assertTrue("Right fragment should start near x=111 (got ${right.bounds.left})", right.bounds.left in 108f..115f)
        assertEquals(0f, left.bounds.left, 0.5f)
        assertEquals(200f, right.bounds.right, 0.5f)
    }

    @Test
    fun `splits sparse two-point straight stroke precisely at eraser boundary`() {
        val sparse = lineStroke(id = "sparse", x0 = 0f, x1 = 200f, y = 50f, steps = 1)
        var seq = 0
        val result = PartialStrokeEraser.eraseSegment(
            strokes = listOf(sparse),
            pageIndex = 0,
            segStart = InkPagePoint(100f, 50f),
            segEnd = InkPagePoint(100f, 50f),
            baseRadiusPoints = 12f,
            updatedAt = 600L,
            newId = { "sp-${++seq}" },
        )

        assertEquals(1, result.removed.size)
        assertEquals(2, result.added.size)
        assertTrue(result.added[0].bounds.right < 90f)
        assertTrue(result.added[1].bounds.left > 110f)
    }

    @Test
    fun `erasing entire short stroke leaves zero fragments`() {
        val short = lineStroke(id = "short", x0 = 95f, x1 = 105f, y = 100f, steps = 4)
        val result = PartialStrokeEraser.eraseSegment(
            strokes = listOf(short),
            pageIndex = 0,
            segStart = InkPagePoint(100f, 100f),
            segEnd = InkPagePoint(100f, 100f),
            baseRadiusPoints = 15f,
            updatedAt = 700L,
            newId = { "unused" },
        )
        assertEquals(listOf("short"), result.removed.map { it.id })
        assertTrue(result.added.isEmpty())
    }

    @Test
    fun `highlighterOnly filter leaves pen strokes intact while erasing built-in and favorite highlighters`() {
        val pen = lineStroke(id = "pen", x0 = 0f, x1 = 200f, y = 100f, presetId = BuiltInBrushPresets.BALLPOINT.presetId)
        val hiBuiltIn = lineStroke(id = "hi-1", x0 = 0f, x1 = 200f, y = 100f, presetId = BuiltInBrushPresets.HIGHLIGHTER.presetId)
        val hiFav = lineStroke(id = "hi-fav", x0 = 0f, x1 = 200f, y = 100f, presetId = "fav_highlighter_custom1")

        var seq = 0
        val result = PartialStrokeEraser.eraseSegment(
            strokes = listOf(pen, hiBuiltIn, hiFav),
            pageIndex = 0,
            segStart = InkPagePoint(100f, 90f),
            segEnd = InkPagePoint(100f, 110f),
            baseRadiusPoints = 10f,
            highlighterOnly = true,
            updatedAt = 800L,
            newId = { "hf-${++seq}" },
        )

        assertEquals(setOf("hi-1", "hi-fav"), result.removed.map { it.id }.toSet())
        assertEquals(4, result.added.size)
        assertFalse(result.removed.any { it.id == "pen" })
    }

    @Test
    fun `composite command integrates cleanly with InkHistoryManager undo and redo`() {
        val store = InMemoryInkStrokeStore()
        val history = InkHistoryManager()
        val orig = lineStroke(id = "orig-1", x0 = 0f, x1 = 200f, y = 100f)
        history.execute(InkCommand.AddStroke(orig), store)
        assertEquals(1, store.allStrokes().size)

        var seq = 0
        val split = PartialStrokeEraser.eraseSegment(
            strokes = store.allStrokes(),
            pageIndex = 0,
            segStart = InkPagePoint(100f, 90f),
            segEnd = InkPagePoint(100f, 110f),
            baseRadiusPoints = 10f,
            updatedAt = 900L,
            newId = { "part-${++seq}" },
        )
        val cmd = split.toCompositeCommand()!!
        history.execute(cmd, store)

        assertNull(store.stroke("orig-1"))
        assertEquals(setOf("part-1", "part-2"), store.allStrokes().map { it.id }.toSet())

        // Single undo restores the original stroke and removes both split fragments atomically.
        history.undo(store)
        assertEquals(listOf("orig-1"), store.allStrokes().map { it.id })
        assertEquals(orig.samples, store.stroke("orig-1")!!.samples)

        // Single redo re-applies the split cleanly.
        history.redo(store)
        assertNull(store.stroke("orig-1"))
        assertEquals(setOf("part-1", "part-2"), store.allStrokes().map { it.id }.toSet())
    }

    @Test
    fun `InkOverlayView partial erase commits one atomic callback on lift and rolls back on cancel`() {
        val context: Context = RuntimeEnvironment.getApplication()
        val wet = object : WetStrokeSurface {
            override val view: View = View(context)
            override fun setFinishedListener(listener: ((Map<InProgressStrokeId, Stroke?>) -> Unit)?) = Unit
            override fun removeFinishedStrokes(strokeIds: Set<InProgressStrokeId>) = Unit
            override fun startStroke(event: MotionEvent, pointerId: Int, scaledBrush: BrushSpec) = InProgressStrokeId()
            override fun addToStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit
            override fun finishStroke(event: MotionEvent, pointerId: Int, strokeId: InProgressStrokeId) = Unit
            override fun cancelStroke(strokeId: InProgressStrokeId, event: MotionEvent?) = Unit
            override fun cancelUnfinishedStrokes() = Unit
            override fun hasUnfinishedStrokes(): Boolean = false
        }
        val overlay = InkOverlayView(context, wet)
        val t0 = InkAffineTransform(1f, 1f, 0f, 0f)
        overlay.pageTransformsProvider = { t0 }
        overlay.coordinateBridge = object : InkCoordinateBridge {
            override fun viewportToPage(viewportX: Float, viewportY: Float) = InkPagePoint(viewportX, viewportY)
            override fun pageToViewport(pageIndex: Int, pageX: Float, pageY: Float) = InkPagePoint(pageX, pageY)
            override fun pageIndexAt(viewportX: Float, viewportY: Float): Int = 0
        }
        overlay.eraserMode = EraserMode.PARTIAL
        overlay.setEraserDiameterDp(16f)
        overlay.setMode(InkToolStateMachine.InkMode.ERASE)

        val callbacks = mutableListOf<Pair<List<InkStroke>, List<InkStroke>>>()
        overlay.listener = object : InkOverlayView.Listener {
            override fun onStrokeCommitted(stroke: InkStroke, inkRender: Stroke?) = Unit
            override fun onStrokesEraseRequested(strokeIds: List<String>) = Unit
            override fun onPartialEraseCommitted(removedOriginals: List<InkStroke>, addedFragments: List<InkStroke>) {
                callbacks += removedOriginals to addedFragments
            }
            override fun onLassoSelection(lassoPagePoints: List<InkPagePoint>, strokeIds: List<String>) = Unit
        }

        val initial = lineStroke(id = "s-line", x0 = 20f, x1 = 220f, y = 100f)
        overlay.submitStrokes(listOf(initial), mapOf(0 to t0))

        fun ev(action: Int, x: Float, y: Float, time: Long): MotionEvent {
            val props = arrayOf(MotionEvent.PointerProperties().apply { id = 0; toolType = MotionEvent.TOOL_TYPE_STYLUS })
            val coords = arrayOf(MotionEvent.PointerCoords().apply { this.x = x; this.y = y; pressure = 0.5f })
            return MotionEvent.obtain(100L, time, action, 1, props, coords, 0, 0, 1f, 1f, 0, 0, 0, 0)
        }

        // First drag gets cancelled -> must emit zero callbacks and restore original stroke.
        listOf(
            ev(MotionEvent.ACTION_DOWN, 120f, 80f, 100L),
            ev(MotionEvent.ACTION_MOVE, 120f, 120f, 116L),
            ev(MotionEvent.ACTION_CANCEL, 120f, 120f, 124L),
        ).forEach { overlay.dispatchTouchEvent(it); it.recycle() }
        assertTrue(callbacks.isEmpty())
        assertTrue(overlay.hasSameSubmittedStrokes(listOf(initial)))

        // Second drag lifts cleanly -> emits ONE atomic callback with original removed + 2 fragments added.
        listOf(
            ev(MotionEvent.ACTION_DOWN, 120f, 80f, 200L),
            ev(MotionEvent.ACTION_MOVE, 120f, 100f, 210L),
            ev(MotionEvent.ACTION_MOVE, 120f, 120f, 220L),
            ev(MotionEvent.ACTION_UP, 120f, 125f, 230L),
        ).forEach { overlay.dispatchTouchEvent(it); it.recycle() }
        assertEquals(1, callbacks.size)
        assertEquals(listOf("s-line"), callbacks[0].first.map { it.id })
        assertEquals(2, callbacks[0].second.size)
    }
}
