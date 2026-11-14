package com.lexpira.feature.reader

import android.view.KeyEvent
import org.junit.Assert.*
import org.junit.Test

class ReaderShortcutsTest {
    @Test fun `plain typing and tab are not reader commands`() {
        listOf(KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_A).forEach {
            assertNull(ReaderShortcuts.resolve(it, false, false, false))
        }
    }
    @Test fun `control shortcuts distinguish history direction and zoom`() {
        assertEquals(ReaderCommand.UNDO, ReaderShortcuts.resolve(KeyEvent.KEYCODE_Z, true, false, false))
        assertEquals(ReaderCommand.REDO, ReaderShortcuts.resolve(KeyEvent.KEYCODE_Z, true, true, false))
        assertEquals(ReaderCommand.REDO, ReaderShortcuts.resolve(KeyEvent.KEYCODE_Y, true, false, false))
        assertEquals(ReaderCommand.SEARCH, ReaderShortcuts.resolve(KeyEvent.KEYCODE_F, true, false, false))
        assertEquals(ReaderCommand.ZOOM_IN, ReaderShortcuts.resolve(KeyEvent.KEYCODE_EQUALS, true, true, false))
        assertEquals(ReaderCommand.FIT_PAGE, ReaderShortcuts.resolve(KeyEvent.KEYCODE_0, true, false, false))
    }
    @Test fun `alt system chords are not consumed and page commands need no modifier`() {
        assertNull(ReaderShortcuts.resolve(KeyEvent.KEYCODE_F, true, false, true))
        assertEquals(ReaderCommand.NEXT_PAGE, ReaderShortcuts.resolve(KeyEvent.KEYCODE_PAGE_DOWN, false, false, false))
        assertEquals(ReaderCommand.ESCAPE, ReaderShortcuts.resolve(KeyEvent.KEYCODE_ESCAPE, false, false, false))
    }
    @Test fun `workspace refuses duplicate documents and adapts to narrow windows`() {
        assertFalse(WorkspacePolicy.acceptsSecondary("a", "a")); assertFalse(WorkspacePolicy.acceptsSecondary("a", ""))
        assertTrue(WorkspacePolicy.acceptsSecondary("a", "b"))
        assertFalse(WorkspacePolicy.sideBySide(800, true)); assertTrue(WorkspacePolicy.sideBySide(1200, true))
        assertFalse(WorkspacePolicy.sideBySide(1600, false))
    }
}
