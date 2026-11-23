package com.lexpira.core.common.text

import org.junit.Assert.assertEquals
import org.junit.Test

class PdfTextCleanerTest {

    @Test
    fun `cleans Lean Startup screenshot passage with broken fi ligature and line wraps`() {
        val raw = """
            Startups have a similar engine that I call the engine of
            growth.
            The markets and customers for startups are diverse: a toy
            company,
            a consulting )rm, and a manufacturing plant may not seem
            like
            they have much in common, but, as we’ll see, they operate
            with the
            same engine of growth.
        """.trimIndent()

        val expected = "Startups have a similar engine that I call the engine of growth. " +
            "The markets and customers for startups are diverse: a toy company, " +
            "a consulting firm, and a manufacturing plant may not seem like " +
            "they have much in common, but, as we’ll see, they operate with the " +
            "same engine of growth."

        assertEquals(expected, PdfTextCleaner.cleanExtractedText(raw))
    }

    @Test
    fun `repairs unicode ligatures soft hyphens and zero width chars`() {
        val raw = "e\uFB03cient \uFB01nance\u00AD\nwork\uFB02ow\u200B & \uFB00\uFB04\uFB05\uFB06 \u0132\u0133"
        val cleaned = PdfTextCleaner.cleanExtractedText(raw)
        assertEquals("efficient financeworkflow & fffflstst IJij", cleaned)
    }

    @Test
    fun `repairs broken fi ffi and fl ligatures encoded as parentheses`() {
        val raw = "The )rst o)ce must de)ne e)cient work(ow, re(ect on )nance, and resolve con(ict."
        val cleaned = PdfTextCleaner.cleanExtractedText(raw)
        assertEquals(
            "The first office must define efficient workflow, reflect on finance, and resolve conflict.",
            cleaned,
        )
    }

    @Test
    fun `preserves legitimate parentheses math expressions list markers and inner parens`() {
        val raw = "(our customers) 1) item, item(s), f(x), (sub)section, (see Figure 2 :) and (a consulting )rm)."
        val cleaned = PdfTextCleaner.cleanExtractedText(raw)
        assertEquals(
            "(our customers) 1) item, item(s), f(x), (sub)section, (see Figure 2 :) and (a consulting firm).",
            cleaned,
        )
    }

    @Test
    fun `heals syllable hyphenations while keeping intentional compound hyphens and paragraph breaks`() {
        val raw = """
            Modern manufac-
            turing and fast-
            paced teams need self-
            awareness.

            • First bullet
            • Second bullet
        """.trimIndent()

        val expected = "Modern manufacturing and fast-paced teams need self-awareness.\n\n• First bullet\n• Second bullet"
        assertEquals(expected, PdfTextCleaner.cleanExtractedText(raw, preserveParagraphBreaks = true))
    }

    @Test
    fun `joinSegments repairs cross-segment hyphenation and ligatures`() {
        val segments = listOf("entre-", "preneurs in the )rst", "o)ce")
        assertEquals("entrepreneurs in the first office", PdfTextCleaner.joinSegments(segments))
    }

    @Test
    fun `locateMatchRange matches across paragraph breaks and ligatures`() {
        val page = "Growth engines matter.\n\nA consulting firm\nand a plant operate the same way."
        val hit = PdfTextCleaner.locateMatchRange(
            haystack = page,
            query = "A consulting firm and a plant",
        )
        assertEquals("A consulting firm\nand a plant", page.substring(hit!!.first, hit.last + 1))
    }

    @Test
    fun `cleanForReadAloud strips page numbers running headers and numeric citations`() {
        val raw = """
            Journal of Neural Reading
            - 14 -
            Dr. Smith et al. measured 3.14 seconds in Fig. 2 [12, 13].
            Next, consider e.g. rapid skimming [4-6]!
            Page 14 of 28
        """.trimIndent()

        val cleaned = PdfTextCleaner.cleanForReadAloud(
            raw = raw,
            stripCitations = true,
            headerFooterLines = setOf("Journal of Neural Reading"),
        )
        assertEquals(
            "Dr. Smith et al. measured 3.14 seconds in Fig. 2. Next, consider e.g. rapid skimming!",
            cleaned,
        )

        val keptCitations = PdfTextCleaner.cleanForReadAloud(
            raw = raw,
            stripCitations = false,
            headerFooterLines = setOf("Journal of Neural Reading"),
        )
        assertEquals(
            "Dr. Smith et al. measured 3.14 seconds in Fig. 2 [12, 13]. Next, consider e.g. rapid skimming [4-6]!",
            keptCitations,
        )
    }

    @Test
    fun `splitSentencesForReadAloud preserves abbreviations decimals and paragraph breaks`() {
        val text = "Dr. Smith et al. measured 3.14 seconds in Fig. 2. Next, consider e.g. rapid skimming!\n\nSecond paragraph starts here."
        val sentences = PdfTextCleaner.splitSentencesForReadAloud(text)
        assertEquals(
            listOf(
                "Dr. Smith et al. measured 3.14 seconds in Fig. 2.",
                "Next, consider e.g. rapid skimming!",
                "Second paragraph starts here.",
            ),
            sentences.map { it.text },
        )
    }
}
