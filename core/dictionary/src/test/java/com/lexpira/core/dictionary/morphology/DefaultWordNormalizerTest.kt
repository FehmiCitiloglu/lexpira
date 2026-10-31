package com.lexpira.core.dictionary.morphology

import com.lexpira.core.dictionary.domain.LemmaStrategy
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for [DefaultWordNormalizer] normalization and lemmatize strategies. */
class DefaultWordNormalizerTest {

    private val normalizer = DefaultWordNormalizer()

    // ---- normalize ----------------------------------------------------------

    @Test
    fun `english input is lowercased with root locale`() {
        assertEquals("kitap", normalizer.normalize("Kitap", "en"))
    }

    @Test
    fun `turkish dotted capital i maps to dotted lowercase i`() {
        assertEquals("istanbul", normalizer.normalize("İSTANBUL", "tr"))
    }

    @Test
    fun `turkish dotless capital i maps to dotless lowercase i`() {
        assertEquals("ırmak", normalizer.normalize("Irmak", "tr"))
    }

    @Test
    fun `english casing does not use turkish dotless i`() {
        assertEquals("irmak", normalizer.normalize("Irmak", "en"))
    }

    @Test
    fun `turkish mixed dotted dotless word`() {
        assertEquals("kırklareli", normalizer.normalize("KIRKLARELİ", "tr"))
    }

    @Test
    fun `edge punctuation is stripped but letters kept`() {
        assertEquals("kitap", normalizer.normalize("«Kitap».", "tr"))
    }

    @Test
    fun `internal apostrophes are preserved`() {
        assertEquals("don't", normalizer.normalize("Don't", "en"))
    }

    @Test
    fun `internal hyphens are preserved`() {
        assertEquals("self-aware", normalizer.normalize("Self-Aware", "en"))
    }

    @Test
    fun `inner whitespace collapses to single space`() {
        assertEquals("big cat", normalizer.normalize("  big \t cat  ", "en"))
    }

    @Test
    fun `nfkc composition is applied`() {
        assertEquals("fire", normalizer.normalize("\uFB01re", "en"))
    }

    // ---- lemmatize strategies ----------------------------------------------

    @Test
    fun `irregular form table hit uses FORM_TABLE with all lemmas`() {
        val result = normalizer.lemmatize("Better", "en")
        assertEquals(LemmaStrategy.FORM_TABLE, result.strategy)
        assertEquals("good", result.primary)
        assertEquals(listOf("well"), result.alternatives)
    }

    @Test
    fun `irregular verb form table hit`() {
        val result = normalizer.lemmatize("went", "en")
        assertEquals(LemmaStrategy.FORM_TABLE, result.strategy)
        assertEquals("go", result.primary)
    }

    @Test
    fun `regular english inflection uses MORPHOLOGY_RULES`() {
        val result = normalizer.lemmatize("cats", "en")
        assertEquals(LemmaStrategy.MORPHOLOGY_RULES, result.strategy)
        assertEquals("cat", result.primary)
    }

    @Test
    fun `uninflected word is IDENTITY`() {
        val result = normalizer.lemmatize("cat", "en")
        assertEquals(LemmaStrategy.IDENTITY, result.strategy)
        assertEquals("cat", result.primary)
        assertTrue(result.alternatives.isEmpty())
    }

    @Test
    fun `digits are NONE with empty candidates`() {
        val result = normalizer.lemmatize("123", "en")
        assertEquals(LemmaStrategy.NONE, result.strategy)
        assertNull(result.primary)
        assertTrue(result.alternatives.isEmpty())
    }

    @Test
    fun `empty input is NONE`() {
        val result = normalizer.lemmatize("   ", "en")
        assertEquals(LemmaStrategy.NONE, result.strategy)
        assertNull(result.primary)
    }

    @Test
    fun `turkish plural resolves through morphology rules`() {
        val result = normalizer.lemmatize("Kitaplar", "tr")
        assertEquals(LemmaStrategy.MORPHOLOGY_RULES, result.strategy)
        assertEquals("kitap", result.primary)
    }

    @Test
    fun `turkish ambiguous single suffix keeps alternatives`() {
        val result = normalizer.lemmatize("Kitabı", "tr")
        assertEquals(LemmaStrategy.MORPHOLOGY_RULES, result.strategy)
        assertTrue(result.alternatives.contains("kitap"))
    }

    @Test
    fun `regional language tags resolve to primary subtag`() {
        val result = normalizer.lemmatize("Better", "en-US")
        assertEquals(LemmaStrategy.FORM_TABLE, result.strategy)
        assertEquals("good", result.primary)
    }

    @Test
    fun `unknown language falls back to identity`() {
        val result = normalizer.lemmatize("kitap", "de")
        assertEquals(LemmaStrategy.IDENTITY, result.strategy)
        assertEquals("kitap", result.primary)
    }
}