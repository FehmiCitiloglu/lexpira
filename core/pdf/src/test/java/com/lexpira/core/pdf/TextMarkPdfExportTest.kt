package com.lexpira.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/**
 * Pure mapping tests for text-mark PDF export: per-line quads are never merged into
 * one rectangle, underline/strikeout approximations thicken the right strips, and
 * colors/pagination are preserved exactly.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class TextMarkPdfExportTest {

    private val q1 = TextMarkPdfExportService.MarkQuad(10f, 100f, 300f, 116f)
    private val q2 = TextMarkPdfExportService.MarkQuad(10f, 120f, 250f, 136f)

    private fun mark(type: TextMarkPdfExportService.TextMarkType) = TextMarkPdfExportService.TextMark(
        annotationId = "ann-1",
        pageIndex = 3,
        type = type,
        colorArgb = 0xFFFFE066,
        quads = listOf(q1, q2),
    )

    @Test
    fun `highlight keeps one rect per line never a giant rectangle`() {
        val rects = mark(TextMarkPdfExportService.TextMarkType.HIGHLIGHT).toRects()
        assertEquals(2, rects.size)
        assertEquals(10f, rects[0].left, 0.01f)
        assertEquals(100f, rects[0].top, 0.01f)
        assertEquals(300f, rects[0].right, 0.01f)
        assertEquals(116f, rects[0].bottom, 0.01f)
        // Second line is its own rect (NOT merged into the first).
        assertEquals(120f, rects[1].top, 0.01f)
    }

    @Test
    fun `underline thins each line quad to its bottom strip`() {
        val rects = mark(TextMarkPdfExportService.TextMarkType.UNDERLINE).toRects()
        assertEquals(2, rects.size)
        // 16pt line -> 4pt strip at the bottom.
        assertEquals(112f, rects[0].top, 0.01f)
        assertEquals(116f, rects[0].bottom, 0.01f)
        assertEquals(10f, rects[0].left, 0.01f)
    }

    @Test
    fun `strikethrough thins each line quad to its center strip`() {
        val rects = mark(TextMarkPdfExportService.TextMarkType.STRIKETHROUGH).toRects()
        assertEquals(2, rects.size)
        val mid = (100f + 116f) / 2f
        assertEquals(mid - 2f, rects[0].top, 0.01f)
        assertEquals(mid + 2f, rects[0].bottom, 0.01f)
    }

    @Test
    fun `mapping preserves page and color through the mark payload`() {
        val m = mark(TextMarkPdfExportService.TextMarkType.HIGHLIGHT)
        assertEquals(3, m.pageIndex)
        assertEquals(0xFFFFE066, m.colorArgb)
        assertTrue(m.toRects().isNotEmpty())
    }
}