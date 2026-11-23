package com.lexpira.feature.reader

import android.view.KeyEvent
import com.lexpira.core.document.PageRect
import com.lexpira.core.document.PageTextBlock
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class NavigationHistoryStackTest {

    @Test
    fun `records explicit jumps and non-adjacent jumps while ignoring single-page scrolls`() {
        val stack = NavigationHistoryStack()
        assertFalse(stack.canGoBack)

        // Single-page implicit scroll is ignored
        assertFalse(stack.recordJump(fromPage = 3, fromOffset = 0.2f, toPage = 4, explicitJump = false))
        assertFalse(stack.canGoBack)

        // Non-adjacent jump (>= 2 pages) is recorded
        assertTrue(stack.recordJump(fromPage = 3, fromOffset = 0.25f, toPage = 10, reason = NavJumpReason.NON_ADJACENT_SCROLL, explicitJump = false))
        assertTrue(stack.canGoBack)
        assertEquals(3, stack.latestBackTarget?.pageIndex)
        assertEquals(0.25f, stack.latestBackTarget?.offsetFraction ?: -1f, 0.001f)

        // Explicit 1-page TOC/link jump is recorded
        assertTrue(stack.recordJump(fromPage = 10, fromOffset = 0.5f, toPage = 11, reason = NavJumpReason.TOC, explicitJump = true))
        assertEquals(10, stack.latestBackTarget?.pageIndex)
        assertEquals(2, stack.backDepth)
    }

    @Test
    fun `back and forward navigation round-trip preserves order and clears forward on new jump`() {
        val stack = NavigationHistoryStack()
        stack.recordJump(fromPage = 1, fromOffset = 0.1f, toPage = 8, reason = NavJumpReason.INTERNAL_LINK)
        stack.recordJump(fromPage = 8, fromOffset = 0.4f, toPage = 20, reason = NavJumpReason.SEARCH)

        val back1 = stack.goBack(currentPage = 20, currentOffset = 0.6f)
        assertEquals(8, back1?.pageIndex)
        assertTrue(stack.canGoForward)

        val back2 = stack.goBack(currentPage = 8, currentOffset = 0.4f)
        assertEquals(1, back2?.pageIndex)
        assertFalse(stack.canGoBack)

        val fwd1 = stack.goForward(currentPage = 1, currentOffset = 0.1f)
        assertEquals(8, fwd1?.pageIndex)
        assertTrue(stack.canGoForward)

        // New jump clears forward history
        stack.recordJump(fromPage = 8, fromOffset = 0.4f, toPage = 30, reason = NavJumpReason.GO_TO_PAGE)
        assertFalse(stack.canGoForward)
        assertEquals(8, stack.latestBackTarget?.pageIndex)
    }

    @Test
    fun `respects bounded maxSize capacity`() {
        val stack = NavigationHistoryStack(maxSize = 3)
        for (i in 0 until 6) {
            stack.recordJump(fromPage = i, fromOffset = 0f, toPage = i + 5)
        }
        assertEquals(3, stack.backDepth)
        assertEquals(5, stack.goBack(currentPage = 10)?.pageIndex)
        assertEquals(4, stack.goBack(currentPage = 5)?.pageIndex)
        assertEquals(3, stack.goBack(currentPage = 4)?.pageIndex)
        assertNull(stack.goBack(currentPage = 3))
    }

    @Test
    fun `phase 2 keyboard shortcuts resolve GoTo, Bookmark, and Alt back-forward`() {
        assertEquals(ReaderCommand.GO_TO_PAGE, ReaderShortcuts.resolve(KeyEvent.KEYCODE_G, ctrl = true, shift = false, alt = false))
        assertEquals(ReaderCommand.TOGGLE_BOOKMARK, ReaderShortcuts.resolve(KeyEvent.KEYCODE_B, ctrl = true, shift = false, alt = false))
        assertEquals(ReaderCommand.NAVIGATE_BACK, ReaderShortcuts.resolve(KeyEvent.KEYCODE_DPAD_LEFT, ctrl = false, shift = false, alt = true))
        assertEquals(ReaderCommand.NAVIGATE_FORWARD, ReaderShortcuts.resolve(KeyEvent.KEYCODE_DPAD_RIGHT, ctrl = false, shift = false, alt = true))
        // Ctrl+Alt combos remain ignored
        assertNull(ReaderShortcuts.resolve(KeyEvent.KEYCODE_DPAD_LEFT, ctrl = true, shift = false, alt = true))
    }

    @Test
    fun `page layout analyzer computes smart margin crop and detects two-column academic pages`() {
        val pageW = 612f
        val pageH = 792f
        val twoColBlocks = listOf(
            // Full-width title near top (inside header zone)
            PageTextBlock("Paper Title", listOf(PageRect(72f, 40f, 540f, 60f))),
            // Left column lines
            PageTextBlock("Left 1", listOf(PageRect(60f, 120f, 290f, 134f))),
            PageTextBlock("Left 2", listOf(PageRect(60f, 140f, 288f, 154f))),
            PageTextBlock("Left 3", listOf(PageRect(60f, 160f, 292f, 174f))),
            // Right column lines (clear gutter around x = 292..320)
            PageTextBlock("Right 1", listOf(PageRect(322f, 120f, 552f, 134f))),
            PageTextBlock("Right 2", listOf(PageRect(322f, 140f, 550f, 154f))),
            PageTextBlock("Right 3", listOf(PageRect(322f, 160f, 548f, 174f))),
        )
        val analysis = PageLayoutAnalyzer.analyze(pageW, pageH, twoColBlocks)
        assertNotNull(analysis.contentBounds)
        assertTrue(analysis.isTwoColumn)
        assertNotNull(analysis.leftColumnBounds)
        assertNotNull(analysis.rightColumnBounds)
        assertTrue(analysis.leftColumnBounds!!.right <= analysis.rightColumnBounds!!.left + 1f)
        // Content bounds trim outer margins compared to full 612pt width
        assertTrue(analysis.contentBounds!!.left >= 45f)
        assertTrue(analysis.contentBounds!!.right <= 565f)
    }

    @Test
    fun `page layout analyzer reports single column when lines span the page midpoint`() {
        val singleColBlocks = listOf(
            PageTextBlock("Line 1", listOf(PageRect(72f, 120f, 540f, 136f))),
            PageTextBlock("Line 2", listOf(PageRect(72f, 144f, 530f, 160f))),
            PageTextBlock("Line 3", listOf(PageRect(72f, 168f, 520f, 184f))),
        )
        val analysis = PageLayoutAnalyzer.analyze(612f, 792f, singleColBlocks)
        assertNotNull(analysis.contentBounds)
        assertFalse(analysis.isTwoColumn)
        assertNull(analysis.leftColumnBounds)
        assertNull(analysis.rightColumnBounds)
    }
}
