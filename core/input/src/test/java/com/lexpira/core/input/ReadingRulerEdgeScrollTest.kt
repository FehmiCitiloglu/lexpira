package com.lexpira.core.input

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReadingRulerEdgeScrollTest {

    @Test
    fun `bottom edge waits for dwell delay then fires gentle few-line scroll steps at repeat cadence`() {
        val controller = ReadingRulerEdgeScrollController(
            dwellDelayMs = 380L,
            repeatIntervalMs = 950L,
        )
        val vh = 1600f
        val band = 120f

        // Enter bottom edge (88% height) at t=1000ms -> primes edge, does not scroll immediately
        assertNull(controller.evaluateTick(true, true, 0.88f, vh, band, nowMs = 1000L))
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.DOWN, controller.activeEdge)

        // Before 380ms dwell -> still null
        assertNull(controller.evaluateTick(true, true, 0.88f, vh, band, nowMs = 1300L))

        // At 380ms dwell -> fires gentle downward step (~2.2 * 120 = 264px, ~16.5% viewport)
        val first = controller.evaluateTick(true, true, 0.88f, vh, band, nowMs = 1380L)
        assertNotNull(first)
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.DOWN, first!!.direction)
        assertEquals(264f, first.deltaPx, 1f)

        // Within 950ms repeat interval -> does not fire again yet
        assertNull(controller.evaluateTick(true, true, 0.88f, vh, band, nowMs = 2000L))

        // After 950ms -> fires next gentle step
        val second = controller.evaluateTick(true, true, 0.88f, vh, band, nowMs = 2330L)
        assertNotNull(second)
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.DOWN, second!!.direction)
        assertTrue(second.deltaPx > 0f)
    }

    @Test
    fun `top edge scrolls upward and middle band resets immediately`() {
        val controller = ReadingRulerEdgeScrollController()
        val vh = 1000f
        val band = 80f

        // Enter top edge (10% height)
        assertNull(controller.evaluateTick(true, true, 0.10f, vh, band, nowMs = 100L))
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.UP, controller.activeEdge)

        val step = controller.evaluateTick(true, true, 0.10f, vh, band, nowMs = 500L)
        assertNotNull(step)
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.UP, step!!.direction)
        assertTrue(step.deltaPx < 0f)

        // Move back into center reading zone -> resets edge state immediately
        assertNull(controller.evaluateTick(true, true, 0.50f, vh, band, nowMs = 600L))
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.NONE, controller.activeEdge)
    }

    @Test
    fun `lifting stylus out of hover or enabling pen mode stops edge scroll immediately`() {
        val controller = ReadingRulerEdgeScrollController()
        val vh = 1200f
        val band = 100f

        controller.evaluateTick(true, true, 0.90f, vh, band, nowMs = 1000L)
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.DOWN, controller.activeEdge)

        // Stylus leaves hover (ruler stays visually parked at 0.90f) -> must NOT runaway scroll!
        assertNull(controller.evaluateTick(enabled = true, activeInputPresent = false, centerYFraction = 0.90f, viewportHeightPx = vh, bandHeightPx = band, nowMs = 2000L))
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.NONE, controller.activeEdge)

        // Re-entering with pen mode active (enabled = false) -> inert
        assertNull(controller.evaluateTick(enabled = false, activeInputPresent = true, centerYFraction = 0.90f, viewportHeightPx = vh, bandHeightPx = band, nowMs = 2500L))
        assertNull(controller.evaluateTick(enabled = false, activeInputPresent = true, centerYFraction = 0.90f, viewportHeightPx = vh, bandHeightPx = band, nowMs = 3500L))
        assertEquals(ReadingRulerEdgeScrollController.EdgeDirection.NONE, controller.activeEdge)
    }
}
