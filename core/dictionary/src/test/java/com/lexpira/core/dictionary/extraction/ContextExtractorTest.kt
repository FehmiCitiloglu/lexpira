package com.lexpira.core.dictionary.extraction

import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.dictionary.domain.WordOccurrence
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class ContextExtractorTest {

    private val pageText = "The quantum state evolves unitarily. Measurement collapses it."

    private fun targeted(
        word: String,
        text: String,
        sentence: String? = null,
    ): TargetedWord {
        val start = text.indexOf(word)
        require(start >= 0) { "fixture word not in text" }
        return TargetedWord(
            pageIndex = 0,
            surfaceForm = word,
            charStart = start,
            charEnd = start + word.length,
            bounds = com.lexpira.core.document.PageRect(10f, 20f, 30f, 40f),
            sentence = sentence,
        )
    }

    @Test
    fun `engine sentence is preferred`() = runTest {
        val word = targeted("collapses", pageText, sentence = "Engine-provided sentence.")
        val extractor = ContextExtractor(FakeTextSelectionProvider(texts = mapOf(0 to pageText)))

        val context = extractor.extract(word).getOrNull()

        assertEquals("Engine-provided sentence.", context!!.sourceSentence)
    }

    @Test
    fun `provider sentence is used when the engine had none`() = runTest {
        val provider = FakeTextSelectionProvider(
            texts = mapOf(0 to pageText),
            sentence = AppResult.ok("Sentence from hit-test."),
        )
        val extractor = ContextExtractor(provider)

        val context = extractor.extract(targeted("collapses", pageText)).getOrNull()

        assertEquals("Sentence from hit-test.", context!!.sourceSentence)
    }

    @Test
    fun `sentence is recovered from page text when nobody reports one`() = runTest {
        val provider = FakeTextSelectionProvider(texts = mapOf(0 to pageText))
        val extractor = ContextExtractor(provider)

        val context = extractor.extract(targeted("collapses", pageText)).getOrNull()

        assertEquals("Measurement collapses it.", context!!.sourceSentence)
    }

    @Test
    fun `surface form is the last-resort sentence`() = runTest {
        val provider = FakeTextSelectionProvider(texts = mapOf(0 to ""))
        val extractor = ContextExtractor(provider)

        val context = extractor.extract(targeted("quantum", pageText)).getOrNull()

        assertEquals("quantum", context!!.sourceSentence)
        assertNull(context.paragraphContext)
    }

    @Test
    fun `prefix and suffix windows are capped`() {
        val text = "a".repeat(100) + "MARKER" + "a".repeat(100)
        val word = targeted("MARKER", text)
        val extractor = ContextExtractor(FakeTextSelectionProvider())

        val context = extractor.extractFrom(text, word, engineSentence = "s")

        assertEquals(DocumentTextAnchor.CONTEXT_CHARS, context.prefixText.length)
        assertEquals(DocumentTextAnchor.CONTEXT_CHARS, context.suffixText.length)
    }

    @Test
    fun `paragraph window is capped at the occurrence budget`() {
        val text = "word ".repeat(200)
        val word = targeted("word", text)
        val extractor = ContextExtractor(FakeTextSelectionProvider())

        val context = extractor.extractFrom(text, word, engineSentence = "s")

        val paragraph = context.paragraphContext
        assertNotNull(paragraph)
        assertTrue(paragraph!!.length <= WordOccurrence.PARAGRAPH_CONTEXT_CHARS)
        assertTrue(paragraph.contains("word"))
    }

    @Test
    fun `paragraph window is clipped at the page start`() {
        val word = targeted("Hello", "Hello world.")
        val extractor = ContextExtractor(FakeTextSelectionProvider())

        val context = extractor.extractFrom("Hello world.", word, engineSentence = null)

        assertEquals("Hello world.", context.sourceSentence)
        assertEquals("Hello world.", context.paragraphContext)
    }

    @Test
    fun `page text failure propagates as error`() = runTest {
        val provider = FakeTextSelectionProvider(textError = AppError.Storage("no page"))
        val extractor = ContextExtractor(provider)

        val result = extractor.extract(targeted("quantum", pageText))

        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `sentence scanning treats newlines as boundaries`() {
        val text = "line one\nline two"
        val start = text.indexOf("two")

        assertEquals("line two", TextWindows.sentenceAt(text, start, start + 3))
    }

    @Test
    fun `window around alternates growth and stays inside the budget`() {
        val text = "abcdefghij"
        val window = TextWindows.windowAround(text, 4, 6, 4)

        assertEquals(4, window!!.length)
        assertTrue(window.contains("ef"))
    }

    @Test
    fun `blank text or empty range yields no window`() {
        assertNull(TextWindows.windowAround("", 0, 2, 10))
        assertNull(TextWindows.windowAround("abc", 1, 1, 10))
        assertNull(TextWindows.windowAround("abc", 0, 3, 0))
    }
}