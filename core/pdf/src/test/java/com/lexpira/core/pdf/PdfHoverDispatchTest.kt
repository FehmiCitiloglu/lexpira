package com.lexpira.core.pdf

import android.view.ActionMode
import android.view.Menu
import android.view.MenuItem
import android.view.MotionEvent
import android.view.View
import com.lexpira.core.document.ReadingAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PdfHoverDispatchTest {

    @Test
    fun `hover events arriving via dispatchGenericMotionEvent reach onHoverEvent and deduplicate`() {
        val view = PdfReaderView(RuntimeEnvironment.getApplication())
        val received = mutableListOf<Pair<Int, Float>>()
        view.onHoverEvent = { event ->
            received += event.actionMasked to event.x
        }

        val hoverMove = MotionEvent.obtain(
            100L,
            200L,
            MotionEvent.ACTION_HOVER_MOVE,
            1,
            arrayOf(MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_STYLUS
            }),
            arrayOf(MotionEvent.PointerCoords().apply {
                x = 120f
                y = 240f
            }),
            0,
            0,
            1f,
            1f,
            0,
            0,
            0,
            0,
        )

        view.dispatchGenericMotionEvent(hoverMove)
        // Duplicate delivery from overlay forwarding must not double-fire
        view.handleExternalHoverEvent(hoverMove)
        assertEquals(listOf(MotionEvent.ACTION_HOVER_MOVE to 120f), received)

        val nextMove = MotionEvent.obtain(
            100L,
            216L,
            MotionEvent.ACTION_HOVER_MOVE,
            1,
            arrayOf(MotionEvent.PointerProperties().apply {
                id = 0
                toolType = MotionEvent.TOOL_TYPE_STYLUS
            }),
            arrayOf(MotionEvent.PointerCoords().apply {
                x = 155f
                y = 260f
            }),
            0,
            0,
            1f,
            1f,
            0,
            0,
            0,
            0,
        )
        view.handleExternalHoverEvent(nextMove)
        assertEquals(2, received.size)
        assertEquals(155f, received.last().second)

        hoverMove.recycle()
        nextMove.recycle()
    }

    @Test
    fun `setAppearance applies hardware filter layer for dark and eye-care themes`() {
        val view = PdfReaderView(RuntimeEnvironment.getApplication())
        val pdfChild = view.getChildAt(0)
        assertNotNull(pdfChild)

        view.setAppearance(ReadingAppearance.byId(ReadingAppearance.ID_OLED_DARK))
        assertEquals(View.LAYER_TYPE_NONE, view.layerType)
        assertEquals(View.LAYER_TYPE_HARDWARE, pdfChild.layerType)

        view.setAppearance(ReadingAppearance.byId(ReadingAppearance.ID_FOREST_DARK))
        assertEquals(View.LAYER_TYPE_HARDWARE, pdfChild.layerType)

        view.setAppearance(ReadingAppearance.byId(ReadingAppearance.ID_ORIGINAL))
        assertEquals(View.LAYER_TYPE_NONE, pdfChild.layerType)
    }

    @Test
    fun `startActionModeForChild suppresses native floating selection menu when enabled`() {
        val view = PdfReaderView(RuntimeEnvironment.getApplication())
        val child = view.getChildAt(0)
        assertNotNull(child)

        val callback = object : ActionMode.Callback {
            override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean = true
            override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean = false
            override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean = false
            override fun onDestroyActionMode(mode: ActionMode) = Unit
        }

        view.suppressNativeSelectionMenu = true
        assertNull(view.startActionModeForChild(child, callback, ActionMode.TYPE_FLOATING))
        assertNull(view.startActionModeForChild(child, callback))
    }

    @Test
    fun `setAppearance is idempotent for identical appearance and unbind resets cache`() {
        val view = PdfReaderView(RuntimeEnvironment.getApplication())
        val pdfChild = view.getChildAt(0)
        assertNotNull(pdfChild)
        val layerPaintField = View::class.java.getDeclaredField("mLayerPaint").apply {
            isAccessible = true
        }

        val oledDark = ReadingAppearance.byId(ReadingAppearance.ID_OLED_DARK)
        view.setAppearance(oledDark)
        val firstPaint = layerPaintField.get(pdfChild)
        assertNotNull(firstPaint)

        // Calling setAppearance again with the same ReadingAppearance must short-circuit
        // without reallocating Paint or resetting the hardware layer.
        view.setAppearance(ReadingAppearance.byId(ReadingAppearance.ID_OLED_DARK))
        val secondPaint = layerPaintField.get(pdfChild)
        org.junit.Assert.assertSame(firstPaint, secondPaint)

        // unbind() must clear lastAppliedAppearance so dark appearance reapplies afterward.
        view.unbind()
        view.setAppearance(oledDark)
        val paintAfterUnbind = layerPaintField.get(pdfChild)
        assertNotNull(paintAfterUnbind)
        org.junit.Assert.assertNotSame(firstPaint, paintAfterUnbind)
    }

    @Test
    fun `resolveWordWithLocalTolerance snaps small hover parallax offset and stays null in whitespace`() =
        kotlinx.coroutines.test.runTest {
            val wordRect = com.lexpira.core.document.PageRect(left = 100f, top = 200f, right = 150f, bottom = 212f)
            val hit = com.lexpira.core.document.WordHit(
                pageIndex = 0,
                word = "quantum",
                bounds = wordRect,
                charStart = 0,
                charEnd = 7,
                sentence = null,
            )

            // 1. Hover 3pt above lowercase word bounding box (exact point misses, local micro-probe finds word).
            val snapped = resolveWordWithLocalTolerance(pageX = 120f, pageY = 197f) { x, y ->
                if (x in wordRect.left..wordRect.right && y in wordRect.top..wordRect.bottom) hit else null
            }
            assertEquals("quantum", snapped?.word)

            // 2. Hover far in empty margin (>8pt away) must strictly return null even if probe somehow returned a distant word.
            val distantMiss = resolveWordWithLocalTolerance(pageX = 120f, pageY = 175f) { _, _ -> hit }
            assertNull(distantMiss)
        }
}
