package com.lexpira.feature.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the bounded text undo/redo stack. */
class EditHistoryTest {

    @Test
    fun `undo and redo walk the history`() {
        val history = EditHistory()
        history.recordEdit("a")
        history.recordEdit("ab")
        assertTrue(history.canUndo)
        assertFalse(history.canRedo)

        assertEquals("ab", history.undo("abc"))
        assertEquals("a", history.undo("ab"))
        assertNull(history.undo("a"))
    }

    @Test
    fun `redo restores the undone text`() {
        val history = EditHistory()
        history.recordEdit("one")
        history.undo("two")
        assertTrue(history.canRedo)
        assertEquals("two", history.redo("one"))
    }

    @Test
    fun `stack is bounded to the limit`() {
        val history = EditHistory(limit = 5)
        repeat(10) { history.recordEdit("v$it") }
        assertEquals(5, history.undoDepth)
    }

    @Test
    fun `default limit is 50`() {
        val history = EditHistory()
        repeat(200) { history.recordEdit("v$it") }
        assertEquals(EditHistory.MAX_ENTRIES, history.undoDepth)
    }

    @Test
    fun `recording an edit clears the redo branch`() {
        val history = EditHistory()
        history.recordEdit("a")
        history.undo("b")
        assertTrue(history.canRedo)
        history.recordEdit("b")
        assertFalse(history.canRedo)
    }

    @Test
    fun `consecutive duplicate snapshots are ignored`() {
        val history = EditHistory()
        history.recordEdit("same")
        history.recordEdit("same")
        assertEquals(1, history.undoDepth)
    }
}