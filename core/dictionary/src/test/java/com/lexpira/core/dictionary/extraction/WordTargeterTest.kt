package com.lexpira.core.dictionary.extraction

import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.document.PagePoint
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class WordTargeterTest {

    @Test
    fun `viewport position resolves to the word under it`() = runTest {
        val hit = wordHit("quantum", pageIndex = 2, charStart = 5, charEnd = 12, sentence = "The quantum state.")
        val provider = FakeTextSelectionProvider(wordHit = AppResult.ok(hit))
        val targeter = WordTargeter(FakeGeometryMapper(), provider)

        val result = targeter.targetAt(testTransform(), pageIndex = 2, viewportX = 15f, viewportY = 25f)

        val word = result.getOrNull()
        assertNotNull(word)
        assertEquals("quantum", word!!.surfaceForm)
        assertEquals(2, word.pageIndex)
        assertEquals(5, word.charStart)
        assertEquals(12, word.charEnd)
        assertEquals(10f, word.bounds.left, 0.0001f)
        assertEquals("The quantum state.", word.sentence)
    }

    @Test
    fun `position outside the page targets nothing`() = runTest {
        val provider = FakeTextSelectionProvider(wordHit = AppResult.ok(wordHit("quantum")))
        val targeter = WordTargeter(FakeGeometryMapper(toPage = { _, _ -> null }), provider)

        val result = targeter.targetAt(testTransform(), pageIndex = 0, viewportX = -5f, viewportY = 10f)

        assertTrue(result.isOk)
        assertNull(result.getOrNull())
        assertEquals(0, provider.wordAtCalls)
    }

    @Test
    fun `missing word hit targets nothing`() = runTest {
        val provider = FakeTextSelectionProvider(wordHit = AppResult.ok(null))
        val targeter = WordTargeter(FakeGeometryMapper(), provider)

        val result = targeter.targetAt(testTransform(), pageIndex = 0, viewportX = 1f, viewportY = 1f)

        assertTrue(result.isOk)
        assertNull(result.getOrNull())
    }

    @Test
    fun `engine failure propagates as error and is never guessed around`() = runTest {
        val provider = FakeTextSelectionProvider(
            wordHit = AppResult.err(AppError.DocumentCorrupted("broken page")),
        )
        val targeter = WordTargeter(FakeGeometryMapper(), provider)

        val result = targeter.targetAt(testTransform(), pageIndex = 0, viewportX = 1f, viewportY = 1f)

        assertTrue(result is AppResult.Err)
    }

    @Test
    fun `punctuation-only target is rejected`() {
        assertNull(WordTargeter.validate(wordHit("\u2014")))
        assertNull(WordTargeter.validate(wordHit("...")))
        assertNull(WordTargeter.validate(wordHit("\u201c\u201d")))
    }

    @Test
    fun `blank word or broken offsets are rejected`() {
        assertNull(WordTargeter.validate(null))
        assertNull(WordTargeter.validate(wordHit("   ")))
        assertNull(WordTargeter.validate(wordHit("word", charStart = 7, charEnd = 7)))
        assertNull(WordTargeter.validate(wordHit("word", charStart = 9, charEnd = 4)))
        assertNull(WordTargeter.validate(wordHit("word", charStart = -1, charEnd = 3)))
    }

    @Test
    fun `viewport anchor is the word top center`() {
        val targeter = WordTargeter(
            FakeGeometryMapper(toViewport = { x, y -> PagePoint(x, y) }),
            FakeTextSelectionProvider(),
        )
        val word = WordTargeter.validate(wordHit("word"))!!

        val anchor = targeter.viewportAnchor(testTransform(), word)

        assertEquals(20f, anchor.x, 0.0001f)
        assertEquals(20f, anchor.y, 0.0001f)
    }
}