package com.lexpira.feature.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

/** Unit tests for the note title derivation rule and page display labels. */
class NoteTitlesTest {

    @Test
    fun `title is the first line trimmed`() {
        assertEquals("My insight", NoteTitles.deriveTitle("  My insight  \nbody here"))
    }

    @Test
    fun `title ignores everything after the first newline`() {
        assertEquals("First", NoteTitles.deriveTitle("First\nSecond\nThird"))
    }

    @Test
    fun `title is clipped to 80 characters`() {
        val longLine = "a".repeat(120)
        val title = NoteTitles.deriveTitle(longLine)
        assertEquals(80, title!!.length)
        assertEquals("a".repeat(80), title)
    }

    @Test
    fun `clipping trims a trailing space left at the boundary`() {
        // First 80 chars end with a space -> it must be trimmed away.
        val line = "a".repeat(79) + " bbb"
        val title = NoteTitles.deriveTitle(line)
        assertEquals("a".repeat(79), title)
    }

    @Test
    fun `exactly 80 characters are kept as-is`() {
        val line = "b".repeat(80)
        assertEquals(line, NoteTitles.deriveTitle(line))
    }

    @Test
    fun `blank body has no title`() {
        assertNull(NoteTitles.deriveTitle(""))
        assertNull(NoteTitles.deriveTitle("   \n  second line"))
        assertNull(NoteTitles.deriveTitle("\n orphan body"))
    }

    @Test
    fun `crlf first line is handled`() {
        assertEquals("Line one", NoteTitles.deriveTitle("Line one\r\nLine two"))
    }

    @Test
    fun `displayPage shifts the 0-based index by one`() {
        assertEquals("p. 1", displayPage(0))
        assertEquals("p. 42", displayPage(41))
    }
}