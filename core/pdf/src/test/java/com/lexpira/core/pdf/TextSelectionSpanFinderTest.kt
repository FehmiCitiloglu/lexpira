package com.lexpira.core.pdf

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test

class TextSelectionSpanFinderTest {

    private val samplePage = """
        "How do you apply the fifty-year-old ideas of Lean to the fast-paced, high-uncertainty world of startups? This book provides a 1.5x better and practical answer. It is sure to become a management classic."
        —Don Reinertsen, author, The Principles of Product Development Flow

        "What would happen if businesses were built from the ground up to learn what their customers really wanted? The Lean Startup is the foundation for reimagining almost everything about how work works. Don't let the word startup in the title confuse you. This is a cookbook for entrepreneurs in organizations of all sizes."
    """.trimIndent()

    @Test
    fun `expandNextWord advances one word at a time and stops safely at EOF`() {
        val text = "reimagining almost everything about how"
        val startRange = TextSelectionSpanFinder.locateOccurrence(text, "reimagining")
        assertNotNull(startRange)

        val twoWords = TextSelectionSpanFinder.expandNextWord(text, startRange!!.start, startRange.end)
        assertEquals("reimagining almost", text.substring(twoWords.start, twoWords.end))

        val threeWords = TextSelectionSpanFinder.expandNextWord(text, twoWords.start, twoWords.end)
        assertEquals("reimagining almost everything", text.substring(threeWords.start, threeWords.end))

        val eofStart = text.indexOf("how")
        val atEnd = TextSelectionSpanFinder.expandNextWord(text, eofStart, text.length)
        assertEquals("how", text.substring(atEnd.start, atEnd.end))
    }

    @Test
    fun `expandSentence captures complete sentence across line breaks without splitting decimals`() {
        val multilinePage = """
            "How do you apply the fifty-year-old ideas of Lean to the fast-
            paced world? This book provides a 1.5x answer to modern teams."
            It continues cleanly.
        """.trimIndent()

        val target = TextSelectionSpanFinder.locateOccurrence(multilinePage, "answer")!!
        val sentenceRange = TextSelectionSpanFinder.expandSentence(multilinePage, target.start, target.end)
        val sentence = multilinePage.substring(sentenceRange.start, sentenceRange.end)
        assertEquals("""This book provides a 1.5x answer to modern teams."""", sentence)

        val secondTarget = TextSelectionSpanFinder.locateOccurrence(samplePage, "everything")!!
        val secondSentence = TextSelectionSpanFinder.expandSentence(samplePage, secondTarget.start, secondTarget.end)
        assertEquals(
            "The Lean Startup is the foundation for reimagining almost everything about how work works.",
            samplePage.substring(secondSentence.start, secondSentence.end),
        )
    }

    @Test
    fun `expandParagraph isolates current paragraph from preceding attribution and neighbors`() {
        val everything = TextSelectionSpanFinder.locateOccurrence(samplePage, "everything")!!
        val paragraphRange = TextSelectionSpanFinder.expandParagraph(samplePage, everything.start, everything.end)
        val paragraph = samplePage.substring(paragraphRange.start, paragraphRange.end)

        assertTrue(paragraph.startsWith("\"What would happen if businesses"))
        assertTrue(paragraph.endsWith("organizations of all sizes.\""))
        assertTrue(!paragraph.contains("Don Reinertsen"))

        val singleLineParaText = "First short ending line.\nSecond paragraph starts here and wraps nicely\nacross two lines."
        val hit = TextSelectionSpanFinder.locateOccurrence(singleLineParaText, "nicely")!!
        val shortBoundaryPara = TextSelectionSpanFinder.expandParagraph(singleLineParaText, hit.start, hit.end)
        assertEquals(
            "Second paragraph starts here and wraps nicely\nacross two lines.",
            singleLineParaText.substring(shortBoundaryPara.start, shortBoundaryPara.end),
        )
    }

    @Test
    fun `locateOccurrence disambiguates duplicate words and tolerates line breaks`() {
        val text = "work is hard when work stacks up over work."
        val secondIdx = text.indexOf("work", startIndex = 10)
        val picked = TextSelectionSpanFinder.locateOccurrence(
            pageText = text,
            query = "work",
            preferredCharIndex = secondIdx + 2,
        )
        assertEquals(TextSelectionSpanFinder.TextRange(secondIdx, secondIdx + 4), picked)

        val wrappedText = "foundation for\nreimagining almost everything"
        val normalizedHit = TextSelectionSpanFinder.locateOccurrence(
            pageText = wrappedText,
            query = "foundation for reimagining",
        )
        assertNotNull(normalizedHit)
        assertEquals("foundation for\nreimagining", wrappedText.substring(normalizedHit!!.start, normalizedHit.end))
    }

    @Test
    fun `extractSearchEdgeNeedles trims quotes and yields clean multi-word anchors`() {
        val secondTarget = TextSelectionSpanFinder.locateOccurrence(samplePage, "everything")!!
        val sentenceRange = TextSelectionSpanFinder.expandSentence(samplePage, secondTarget.start, secondTarget.end)
        val needles = TextSelectionSpanFinder.extractSearchEdgeNeedles(samplePage, sentenceRange)
        assertNotNull(needles)
        assertEquals("The Lean", needles!!.first)
        assertEquals("work works", needles.second)
    }

    @Test
    fun `locateOccurrence matches cleaned ligature text against raw broken PDF page text`() {
        val rawPage = "The markets are diverse: a toy company,\na consulting )rm, and an e\uFB03cient plant."
        val hit = TextSelectionSpanFinder.locateOccurrence(
            pageText = rawPage,
            query = "a consulting firm, and an efficient plant.",
        )
        assertNotNull(hit)
        assertEquals("a consulting )rm, and an e\uFB03cient plant.", rawPage.substring(hit!!.start, hit.end))
    }
}
