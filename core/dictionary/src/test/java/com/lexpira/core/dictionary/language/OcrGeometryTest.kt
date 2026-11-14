package com.lexpira.core.dictionary.language

import org.junit.Assert.*
import org.junit.Test

class OcrGeometryTest {
    @Test fun `bitmap bounds scale into PDF points without assuming display density`() {
        val word = ocrWordFromPixels("bank", 10, 100, 200, 180, 240, 1200, 1600, 600f, 800f)
        assertEquals(50f, word.left); assertEquals(100f, word.top); assertEquals(90f, word.right)
        assertEquals(14, word.end)
        assertEquals(word, OcrPage("", listOf(word)).wordAt(60f, 110f))
        assertNull(OcrPage("", listOf(word)).wordAt(60f, 500f))
    }
    @Test fun `bounds are clipped to the rendered page`() {
        val word = ocrWordFromPixels("a", 0, -10, -20, 1400, 1800, 1200, 1600, 600f, 800f)
        assertEquals(0f, word.left); assertEquals(600f, word.right); assertEquals(800f, word.bottom)
    }
    @Test fun `English is the built in pivot and only Turkish must be downloaded`() {
        assertEquals(setOf("tr"), requiredTranslationModels("en", "tr"))
        assertEquals(setOf("tr"), requiredTranslationModels("tr", "en"))
        assertTrue(requiredTranslationModels("en", "en").isEmpty())
    }
}
