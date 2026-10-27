package com.lexpira.core.ink

import com.lexpira.core.ink.InkToolStateMachine.Event
import com.lexpira.core.ink.InkToolStateMachine.InkMode
import com.lexpira.core.ink.InkToolStateMachine.State
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for the documented [InkToolStateMachine] transitions. */
class InkToolStateMachineTest {

    private fun machine(mode: InkMode) = InkToolStateMachine(mode)

    @Test
    fun initialStatePerMode() {
        assertEquals(State.READ_IDLE, machine(InkMode.READ).state)
        assertEquals(State.INK_READY, machine(InkMode.WRITE).state)
        assertEquals(State.INK_READY, machine(InkMode.ERASE).state)
        assertEquals(State.INK_READY, machine(InkMode.LASSO).state)
        assertEquals(InkMode.WRITE, machine(InkMode.WRITE).mode)
    }

    @Test
    fun readModePenDownScrollsWithoutInk() {
        val m = machine(InkMode.READ)
        assertEquals(State.READ_SCROLL, m.onEvent(Event.PenDown))
        assertFalse(m.capturesInk)
        assertEquals(State.READ_IDLE, m.onEvent(Event.PenUp))
        // Finger drag in read mode scrolls as well.
        assertEquals(State.READ_SCROLL, m.onEvent(Event.FingerDown))
        assertEquals(State.READ_IDLE, m.onEvent(Event.FingerUp))
    }

    @Test
    fun writeModePenDownDrawsAndPenUpReturnsToReady() {
        val m = machine(InkMode.WRITE)
        assertEquals(State.INK_DRAWING, m.onEvent(Event.PenDown))
        assertTrue(m.capturesInk)
        assertEquals(State.INK_READY, m.onEvent(Event.PenUp))
        assertFalse(m.capturesInk)
    }

    @Test
    fun fingerInputNeverReachesInkDrawing() {
        // From INK_READY in WRITE mode a finger drag becomes READ_SCROLL, never ink.
        val m = machine(InkMode.WRITE)
        assertEquals(State.READ_SCROLL, m.onEvent(Event.FingerDown))
        assertEquals(State.READ_IDLE, m.onEvent(Event.FingerUp))
        assertFalse(m.capturesInk)

        // Same in LASSO mode.
        val lasso = machine(InkMode.LASSO)
        assertEquals(State.READ_SCROLL, lasso.onEvent(Event.FingerDown))
        assertEquals(State.READ_IDLE, lasso.onEvent(Event.FingerUp))
        assertFalse(lasso.capturesInk)
    }

    @Test
    fun eraseModePenDownErases() {
        val m = machine(InkMode.ERASE)
        assertEquals(State.INK_ERASING, m.onEvent(Event.PenDown))
        assertTrue(m.capturesInk)
        assertEquals(State.INK_READY, m.onEvent(Event.PenUp))
        assertFalse(m.capturesInk)
    }

    @Test
    fun lassoLifecycleDrawCloseSelectTransform() {
        val m = machine(InkMode.LASSO)
        assertEquals(State.LASSO_DRAWING, m.onEvent(Event.PenDown))
        assertTrue(m.capturesInk)
        // PenUp mid-lasso keeps drawing (a lasso awaits closure).
        assertEquals(State.LASSO_DRAWING, m.onEvent(Event.PenUp))
        assertEquals(State.LASSO_SELECTED, m.onEvent(Event.LassoClosed))
        assertFalse(m.capturesInk)
        assertEquals(State.INK_TRANSFORMING, m.onEvent(Event.TransformStarted))
        assertEquals(State.LASSO_SELECTED, m.onEvent(Event.TransformEnded))
        // Re-grabbing the selection with the pen starts a new transform drag.
        assertEquals(State.INK_TRANSFORMING, m.onEvent(Event.PenDown))
    }

    @Test
    fun modeChangeResetsState() {
        val m = machine(InkMode.WRITE)
        m.onEvent(Event.PenDown)
        assertEquals(State.INK_DRAWING, m.state)

        assertEquals(State.INK_READY, m.onEvent(Event.ModeChanged(InkMode.ERASE)))
        assertEquals(InkMode.ERASE, m.mode)

        m.onEvent(Event.PenDown)
        assertEquals(State.INK_ERASING, m.state) // sanity: erasing in the new mode
        assertEquals(State.READ_IDLE, m.onEvent(Event.ModeChanged(InkMode.READ)))
        assertEquals(InkMode.READ, m.mode)
    }

    @Test
    fun cancelRestoresHomeStatePerMode() {
        val write = machine(InkMode.WRITE)
        write.onEvent(Event.PenDown)
        assertEquals(State.INK_READY, write.onEvent(Event.Cancel))

        val read = machine(InkMode.READ)
        read.onEvent(Event.PenDown)
        assertEquals(State.READ_IDLE, read.onEvent(Event.Cancel))

        val lasso = machine(InkMode.LASSO)
        lasso.onEvent(Event.PenDown)
        lasso.onEvent(Event.LassoClosed)
        assertEquals(State.INK_READY, lasso.onEvent(Event.Cancel))
    }

    @Test
    fun hoverDictionaryAllowedOnlyInReadIdle() {
        val m = machine(InkMode.READ)
        assertTrue(m.hoverDictionaryAllowed)

        // Hover word lookups leave READ_IDLE and block further hover popups.
        assertEquals(State.HOVER_WORD, m.onEvent(Event.HoverStart))
        assertFalse(m.hoverDictionaryAllowed)
        assertEquals(State.READ_IDLE, m.onEvent(Event.HoverEnd))
        assertTrue(m.hoverDictionaryAllowed)

        // Scrolling is not READ_IDLE, so no hover dictionary either.
        m.onEvent(Event.PenDown)
        assertFalse(m.hoverDictionaryAllowed)

        // Any non-READ mode is never eligible.
        assertFalse(machine(InkMode.WRITE).hoverDictionaryAllowed)
        assertFalse(machine(InkMode.LASSO).hoverDictionaryAllowed)

        // Ignored events leave the state (and eligibility) unchanged.
        val idle = machine(InkMode.READ)
        assertEquals(State.READ_IDLE, idle.onEvent(Event.PenMove))
        assertEquals(State.READ_SCROLL, idle.onEvent(Event.FingerDown))
        assertEquals(State.READ_SCROLL, idle.onEvent(Event.HoverStart))
    }

    @Test
    fun popupAndTextSelectionTransitionsOnlyInReadMode() {
        val read = machine(InkMode.READ)
        assertEquals(State.POPUP_VISIBLE, read.onEvent(Event.PopupShown))
        assertFalse(read.hoverDictionaryAllowed)
        assertEquals(State.READ_IDLE, read.onEvent(Event.PopupDismissed))
        assertTrue(read.hoverDictionaryAllowed)

        assertEquals(State.TEXT_SELECTION, read.onEvent(Event.TextSelectionStarted))
        assertEquals(State.READ_IDLE, read.onEvent(Event.TextSelectionEnded))
        // End events without a matching start are ignored.
        assertEquals(State.READ_IDLE, read.onEvent(Event.TextSelectionEnded))

        // Both starts are ignored outside READ mode.
        val write = machine(InkMode.WRITE)
        assertEquals(State.INK_READY, write.onEvent(Event.PopupShown))
        assertEquals(State.INK_READY, write.onEvent(Event.TextSelectionStarted))
    }

    @Test
    fun capturesInkAndFingerScrollSemantics() {
        val write = machine(InkMode.WRITE)
        assertFalse(write.capturesInk) // INK_READY
        assertTrue(write.fingerScrolls) // non-drawing states scroll
        write.onEvent(Event.PenDown)
        assertTrue(write.capturesInk) // INK_DRAWING
        assertFalse(write.fingerScrolls) // only INK_DRAWING swallows fingers
        write.onEvent(Event.PenUp)
        assertFalse(write.capturesInk)
        assertTrue(write.fingerScrolls)

        val erase = machine(InkMode.ERASE)
        erase.onEvent(Event.PenDown)
        assertTrue(erase.capturesInk) // INK_ERASING
        assertTrue(erase.fingerScrolls) // fingers still scroll while erasing

        val lasso = machine(InkMode.LASSO)
        lasso.onEvent(Event.PenDown)
        assertTrue(lasso.capturesInk) // LASSO_DRAWING
        lasso.onEvent(Event.LassoClosed)
        assertFalse(lasso.capturesInk) // LASSO_SELECTED

        val read = machine(InkMode.READ)
        read.onEvent(Event.PenDown)
        assertFalse(read.capturesInk) // READ_SCROLL never captures ink
        assertTrue(read.fingerScrolls) // READ mode: fingers always scroll
    }
}