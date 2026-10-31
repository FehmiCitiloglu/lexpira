package com.lexpira.feature.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for snippet match-range normalization and segment splitting. */
class SnippetHighlightTest {

    @Test
    fun `empty snippet yields nothing`() {
        assertTrue(SnippetHighlight.normalizeRanges("", listOf(0..5)).isEmpty())
        assertTrue(SnippetHighlight.segments("", listOf(0..5)).isEmpty())
    }

    @Test
    fun `out of bounds ranges are clamped`() {
        val result = SnippetHighlight.normalizeRanges("abcdef", listOf(-5..2, 4..99))
        assertEquals(listOf(0..2, 4..5), result)
    }

    @Test
    fun `empty and inverted ranges are dropped`() {
        val result = SnippetHighlight.normalizeRanges("abcdef", listOf(3..1, 5..0, 1..2))
        assertEquals(listOf(1..2), result)
    }

    @Test
    fun `overlapping and touching ranges are merged`() {
        val result = SnippetHighlight.normalizeRanges("abcdefghij", listOf(0..3, 3..5, 7..8))
        assertEquals(listOf(0..5, 7..8), result)
    }

    @Test
    fun `unsorted ranges are sorted before merging`() {
        val result = SnippetHighlight.normalizeRanges("abcdefghij", listOf(7..8, 0..1, 3..4))
        assertEquals(listOf(0..1, 3..4, 7..8), result)
    }

    @Test
    fun `segments cover the whole snippet with matches flagged`() {
        val segments = SnippetHighlight.segments("hello brave world", listOf(6..10))
        assertEquals(3, segments.size)
        assertEquals(SnippetSegment("hello ", isMatch = false), segments[0])
        assertEquals(SnippetSegment("brave", isMatch = true), segments[1])
        assertEquals(SnippetSegment(" world", isMatch = false), segments[2])
        assertEquals(
            "hello brave world",
            segments.joinToString("") { it.text },
        )
    }

    @Test
    fun `match at the very start and end leaves no empty segments`() {
        val segments = SnippetHighlight.segments("abcd", listOf(0..0, 3..3))
        assertEquals(listOf(true, false, true), segments.map { it.isMatch })
        assertEquals("abcd", segments.joinToString("") { it.text })
    }
}