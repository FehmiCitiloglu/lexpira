package com.lexpira.feature.research

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** Unit tests for the markdown-lite line classifier. */
class MarkdownLiteTest {

    @Test
    fun `hash heading is level 1 with marker stripped`() {
        val line = MarkdownLite.classify("# Title")
        assertEquals(LineKind.HEADING_1, line.kind)
        assertEquals("Title", line.displayText)
        assertEquals("# Title", line.sourceText)
    }

    @Test
    fun `double hash heading is level 2`() {
        val line = MarkdownLite.classify("## Subtitle")
        assertEquals(LineKind.HEADING_2, line.kind)
        assertEquals("Subtitle", line.displayText)
    }

    @Test
    fun `heading without space is plain text`() {
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("#Title").kind)
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("##Joined").kind)
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("#").kind)
    }

    @Test
    fun `three hash markers are not recognised`() {
        val line = MarkdownLite.classify("### Too deep")
        assertEquals(LineKind.PLAIN, line.kind)
        assertEquals("### Too deep", line.displayText)
    }

    @Test
    fun `dash bullet is classified with marker stripped`() {
        val line = MarkdownLite.classify("- item")
        assertEquals(LineKind.BULLET, line.kind)
        assertEquals("item", line.displayText)
    }

    @Test
    fun `bare dash and dash without space are plain`() {
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("-").kind)
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("-item").kind)
    }

    @Test
    fun `numbered list item is classified`() {
        val line = MarkdownLite.classify("1. first")
        assertEquals(LineKind.NUMBERED, line.kind)
        assertEquals("first", line.displayText)
        assertEquals(LineKind.NUMBERED, MarkdownLite.classify("99. last").kind)
    }

    @Test
    fun `numbered marker requires dot space and at most three digits`() {
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("1.first").kind)
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("1234. too wide").kind)
    }

    @Test
    fun `block quote is classified with marker stripped`() {
        val quote = MarkdownLite.classify("> quoted words")
        assertEquals(LineKind.QUOTE, quote.kind)
        assertEquals("quoted words", quote.displayText)
        assertEquals(LineKind.QUOTE, MarkdownLite.classify(">").kind)
        assertEquals("", MarkdownLite.classify(">").displayText)
    }

    @Test
    fun `quote glued to text is plain`() {
        assertEquals(LineKind.PLAIN, MarkdownLite.classify(">joined").kind)
    }

    @Test
    fun `plain line is verbatim`() {
        val line = MarkdownLite.classify("just some text")
        assertEquals(LineKind.PLAIN, line.kind)
        assertEquals("just some text", line.displayText)
    }

    @Test
    fun `indented markers are still recognised`() {
        assertEquals(LineKind.BULLET, MarkdownLite.classify("   - indented").kind)
        assertEquals(LineKind.HEADING_2, MarkdownLite.classify("  ## Sub").kind)
    }

    @Test
    fun `classifyAll splits lines and handles crlf`() {
        val lines = MarkdownLite.classifyAll("# One\r\n- Two\n> Three")
        assertEquals(3, lines.size)
        assertEquals(LineKind.HEADING_1, lines[0].kind)
        assertEquals(LineKind.BULLET, lines[1].kind)
        assertEquals(LineKind.QUOTE, lines[2].kind)
    }

    @Test
    fun `empty text is a single plain empty line`() {
        val lines = MarkdownLite.classifyAll("")
        assertEquals(1, lines.size)
        assertEquals(LineKind.PLAIN, lines[0].kind)
        assertEquals("", lines[0].displayText)
    }

    @Test
    fun `blank line is plain`() {
        assertEquals(LineKind.PLAIN, MarkdownLite.classify("   ").kind)
    }

    @Test
    fun `classification never mutates the source text`() {
        val source = "   -   padded item   "
        assertEquals(source, MarkdownLite.classify(source).sourceText)
        assertTrue(MarkdownLite.classify(source).displayText == "padded item   ".trimStart())
    }
}