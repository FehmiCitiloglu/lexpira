package com.lexpira.core.pdf

import android.view.MotionEvent
import android.view.View
import com.lexpira.core.document.ReadingAppearance
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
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
}
