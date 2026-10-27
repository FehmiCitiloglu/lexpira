package com.lexpira.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class StylusGestureControllerTest {

    private val controller = StylusGestureController(
        hoverDwellMillis = 100L,
        wordLookupDebounceMillis = 50L,
        palmRejectionWindowMillis = 500L,
    )

    private fun event(
        type: StylusEvent.Type,
        tool: StylusToolKind = StylusToolKind.STYLUS,
        time: Long = 0L,
        x: Float = 10f,
        y: Float = 20f,
        cancelled: Boolean = false,
        historical: List<HistoricalPoint> = emptyList(),
    ) = StylusEvent(
        type = type,
        x = x,
        y = y,
        eventTimeMillis = time,
        toolKind = tool,
        historical = historical,
        cancelled = cancelled,
    )

    @Test
    fun `hover session starts moves and ends`() {
        val start = controller.onEvent(event(StylusEvent.Type.HOVER_ENTER, time = 0))
        assertTrue(start.single() is StylusGestureController.Effect.HoverSessionStarted)

        val move = controller.onEvent(event(StylusEvent.Type.HOVER_MOVE, time = 10))
        val effect = move.single() as StylusGestureController.Effect.HoverMoved
        assertFalse("before dwell no word lookup", effect.wordLookupEligible)

        val dwell = controller.onEvent(event(StylusEvent.Type.HOVER_MOVE, time = 150))
        val dwellEffect = dwell.single() as StylusGestureController.Effect.HoverMoved
        assertTrue("after dwell the word lookup is due", dwellEffect.wordLookupEligible)

        val end = controller.onEvent(event(StylusEvent.Type.HOVER_EXIT, time = 200))
        val endEffect = end.single() as StylusGestureController.Effect.HoverSessionEnded
        assertEquals(StylusGestureController.EndReason.EXIT, endEffect.reason)
    }

    @Test
    fun `word lookup is debounced`() {
        controller.onEvent(event(StylusEvent.Type.HOVER_ENTER, time = 0))
        val first = controller.onEvent(event(StylusEvent.Type.HOVER_MOVE, time = 120))
            .single() as StylusGestureController.Effect.HoverMoved
        assertTrue(first.wordLookupEligible)

        val tooSoon = controller.onEvent(event(StylusEvent.Type.HOVER_MOVE, time = 140))
            .single() as StylusGestureController.Effect.HoverMoved
        assertFalse(tooSoon.wordLookupEligible)

        val later = controller.onEvent(event(StylusEvent.Type.HOVER_MOVE, time = 180))
            .single() as StylusGestureController.Effect.HoverMoved
        assertTrue(later.wordLookupEligible)
    }

    @Test
    fun `pen down ends hover and starts a stroke`() {
        controller.onEvent(event(StylusEvent.Type.HOVER_ENTER, time = 0))
        val effects = controller.onEvent(event(StylusEvent.Type.DOWN, time = 10))
        assertEquals(2, effects.size)
        val hoverEnd = effects[0] as StylusGestureController.Effect.HoverSessionEnded
        assertEquals(StylusGestureController.EndReason.PEN_DOWN, hoverEnd.reason)
        assertTrue(effects[1] is StylusGestureController.Effect.StrokeStarted)
    }

    @Test
    fun `cancellation ends the stroke as cancelled and resets state`() {
        controller.onEvent(event(StylusEvent.Type.DOWN, time = 0))
        val effects = controller.onEvent(event(StylusEvent.Type.CANCEL, time = 10))
        val strokeEnd = effects.single() as StylusGestureController.Effect.StrokeEnded
        assertTrue(strokeEnd.cancelled)
        assertFalse(controller.isStrokeActive)
    }

    @Test
    fun `cancellation flag on a move event also cancels`() {
        controller.onEvent(event(StylusEvent.Type.DOWN, time = 0))
        val effects = controller.onEvent(event(StylusEvent.Type.MOVE, time = 5, cancelled = true))
        assertTrue(effects.single() is StylusGestureController.Effect.StrokeEnded)
    }

    @Test
    fun `finger input is rejected while the pen owns the interaction`() {
        controller.onEvent(event(StylusEvent.Type.DOWN, tool = StylusToolKind.STYLUS, time = 0))
        val effects = controller.onEvent(event(StylusEvent.Type.MOVE, tool = StylusToolKind.FINGER, time = 100))
        assertTrue(effects.single() is StylusGestureController.Effect.InputRejected)
    }

    @Test
    fun `finger input is processed again after the palm rejection window`() {
        controller.onEvent(event(StylusEvent.Type.DOWN, tool = StylusToolKind.STYLUS, time = 0))
        controller.onEvent(event(StylusEvent.Type.UP, tool = StylusToolKind.STYLUS, time = 10))
        val later = controller.onEvent(event(StylusEvent.Type.DOWN, tool = StylusToolKind.FINGER, time = 5_000))
        assertTrue(later.single() is StylusGestureController.Effect.StrokeStarted)
    }

    @Test
    fun `historical points are forwarded with move events`() {
        controller.onEvent(event(StylusEvent.Type.DOWN, time = 0))
        val points = listOf(HistoricalPoint(1f, 1f, 0.5f, 2L), HistoricalPoint(2f, 2f, 0.6f, 3L))
        val effects = controller.onEvent(event(StylusEvent.Type.MOVE, time = 5, historical = points))
        val progress = effects.single() as StylusGestureController.Effect.StrokeProgress
        assertEquals(2, progress.points.size)
    }

    @Test
    fun `up ends the stroke without cancellation`() {
        controller.onEvent(event(StylusEvent.Type.DOWN, time = 0))
        val effects = controller.onEvent(event(StylusEvent.Type.UP, time = 5))
        val end = effects.last() as StylusGestureController.Effect.StrokeEnded
        assertFalse(end.cancelled)
    }

    @Test
    fun `reset clears hover and stroke`() {
        controller.onEvent(event(StylusEvent.Type.HOVER_ENTER, time = 0))
        val downEffects = controller.onEvent(event(StylusEvent.Type.DOWN, time = 5))
        // Pen-down already ended the hover session.
        assertEquals(2, downEffects.size)
        val effects = controller.reset()
        val strokeEnd = effects.single() as StylusGestureController.Effect.StrokeEnded
        assertTrue(strokeEnd.cancelled)
        assertFalse(controller.isHovering)
        assertFalse(controller.isStrokeActive)
    }
}
