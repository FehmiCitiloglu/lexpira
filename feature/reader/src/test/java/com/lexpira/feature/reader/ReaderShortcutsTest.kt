package com.lexpira.feature.reader

import android.view.KeyEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ReaderShortcutsTest {
    @Test fun `plain typing and tab are not reader commands`() {
        listOf(KeyEvent.KEYCODE_F, KeyEvent.KEYCODE_Z, KeyEvent.KEYCODE_TAB, KeyEvent.KEYCODE_A).forEach {
            assertNull(ReaderShortcuts.resolve(it, false, false, false))
        }
    }

    @Test fun `control shortcuts distinguish history direction and zoom`() {
        assertEquals(ReaderCommand.OPEN_DOCUMENT, ReaderShortcuts.resolve(KeyEvent.KEYCODE_O, true, false, false))
        assertEquals(ReaderCommand.SAVE_WORKING, ReaderShortcuts.resolve(KeyEvent.KEYCODE_S, true, false, false))
        assertEquals(ReaderCommand.SAVE_AS, ReaderShortcuts.resolve(KeyEvent.KEYCODE_S, true, true, false))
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

    @Test fun `workspace allows same-document dual pane, rejects blanks, clamps split fraction, and resolves tab shortcuts`() {
        // Phase 3: same document side-by-side is explicitly supported
        assertTrue(WorkspacePolicy.acceptsSecondary("a", "a"))
        assertTrue(WorkspacePolicy.acceptsSecondary("a", "b"))
        assertFalse(WorkspacePolicy.acceptsSecondary("a", ""))
        assertFalse(WorkspacePolicy.acceptsSecondary("", "b"))

        assertFalse(WorkspacePolicy.sideBySide(800, true))
        assertTrue(WorkspacePolicy.sideBySide(1200, true))
        assertFalse(WorkspacePolicy.sideBySide(1600, false))

        assertEquals(WorkspacePolicy.MIN_SPLIT_FRACTION, WorkspacePolicy.clampSplitFraction(0.10f), 0.0001f)
        assertEquals(WorkspacePolicy.MAX_SPLIT_FRACTION, WorkspacePolicy.clampSplitFraction(0.92f), 0.0001f)
        assertEquals(0.45f, WorkspacePolicy.clampSplitFraction(0.45f), 0.0001f)
        assertEquals(WorkspacePolicy.DEFAULT_SPLIT_FRACTION, WorkspacePolicy.clampSplitFraction(Float.NaN), 0.0001f)

        assertEquals(WorkspaceCommand.SwitchTab(0), WorkspacePolicy.resolveWorkspaceShortcut(KeyEvent.KEYCODE_1, ctrl = true, shift = false, alt = false))
        assertEquals(WorkspaceCommand.SwitchTab(4), WorkspacePolicy.resolveWorkspaceShortcut(KeyEvent.KEYCODE_5, ctrl = true, shift = false, alt = false))
        assertEquals(WorkspaceCommand.CloseActiveTab, WorkspacePolicy.resolveWorkspaceShortcut(KeyEvent.KEYCODE_W, ctrl = true, shift = false, alt = false))
        assertEquals(WorkspaceCommand.ToggleActivePane, WorkspacePolicy.resolveWorkspaceShortcut(KeyEvent.KEYCODE_TAB, ctrl = true, shift = false, alt = false))
        assertNull(WorkspacePolicy.resolveWorkspaceShortcut(KeyEvent.KEYCODE_1, ctrl = false, shift = false, alt = false))
        assertNull(WorkspacePolicy.resolveWorkspaceShortcut(KeyEvent.KEYCODE_W, ctrl = true, shift = true, alt = false))
    }

    @Test fun `sync scroll maps proportional positions and suppresses feedback loops`() {
        val sync = SyncScrollCoordinator(suppressionWindowMs = 300L)

        // 10-page document halfway through page 5 -> fraction 0.55
        val f = sync.toDocumentFraction(pageIndex = 5, pageOffsetFraction = 0.5f, pageCount = 10)
        assertEquals(0.55f, f, 0.001f)

        // Map onto a 20-page translation -> page 11, offset 0.0
        val (targetPage, targetOffset) = sync.fromDocumentFraction(f, targetPageCount = 20)
        assertEquals(11, targetPage)
        assertEquals(0.0f, targetOffset, 0.02f)

        // Pane 0 drives at t=1000ms -> Pane 1 echo at t=1150ms is suppressed -> Pane 1 after window at t=1400ms propagates
        assertTrue(sync.shouldPropagate(sourcePane = 0, nowMs = 1000L))
        assertFalse(sync.shouldPropagate(sourcePane = 1, nowMs = 1150L))
        assertTrue(sync.shouldPropagate(sourcePane = 0, nowMs = 1200L))
        assertTrue(sync.shouldPropagate(sourcePane = 1, nowMs = 1550L))
    }
}
