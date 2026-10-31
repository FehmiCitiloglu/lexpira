package com.lexpira.core.dictionary.morphology

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for [TurkishMorphologyAnalyzer]: harmony, chaining, ranking. */
class TurkishMorphologyAnalyzerTest {

    private val analyzer = TurkishMorphologyAnalyzer()

    // ---- nominal chains -----------------------------------------------------

    @Test
    fun `plural suffix strips to stem`() {
        val result = analyzer.analyze("kitaplar")
        assertEquals(listOf("kitap"), result.lemmaCandidates)
        assertTrue(result.tags.contains("PLURAL"))
    }

    @Test
    fun `plural plus ablative chain strips both`() {
        val result = analyzer.analyze("kitaplardan")
        assertEquals("kitap", result.lemmaCandidates.first())
    }

    @Test
    fun `genitive after vowel strips buffer n`() {
        val result = analyzer.analyze("masanın")
        assertEquals("masa", result.lemmaCandidates.first())
    }

    @Test
    fun `possessive singular restores devoiced stem`() {
        val result = analyzer.analyze("kitabı")
        assertEquals("kitabı", result.lemmaCandidates.first())
        assertTrue(result.lemmaCandidates.contains("kitap"))
        assertTrue(result.lemmaCandidates.contains("kitab"))
    }

    @Test
    fun `possessive suffix on vowel stem strips solid suffix`() {
        val result = analyzer.analyze("masası")
        assertEquals("masa", result.lemmaCandidates.first())
    }

    @Test
    fun `plural plus ablative of short noun`() {
        assertEquals("ev", analyzer.analyze("evlerden").lemmaCandidates.first())
    }

    @Test
    fun `long nominal chain reaches the root`() {
        val result = analyzer.analyze("kalemlerimizden")
        assertEquals("kalem", result.lemmaCandidates.first())
        assertTrue(result.lemmaCandidates.contains("kalemler"))
    }

    // ---- verbal chains ------------------------------------------------------

    @Test
    fun `past tense suffix strips to verb stem`() {
        val result = analyzer.analyze("geldi")
        assertEquals("gel", result.lemmaCandidates.first())
        assertTrue(result.tags.contains("PAST"))
    }

    @Test
    fun `past after vowel final stem`() {
        assertEquals("oku", analyzer.analyze("okudu").lemmaCandidates.first())
    }

    @Test
    fun `doubled consonant stem is not split`() {
        assertEquals("anlat", analyzer.analyze("anlattı").lemmaCandidates.first())
    }

    @Test
    fun `progressive plus personal ending resolves to stem`() {
        val result = analyzer.analyze("geliyorum")
        assertEquals("gel", result.lemmaCandidates.first())
        assertTrue(result.lemmaCandidates.contains("geli"))
        assertTrue(result.ambiguous)
    }

    @Test
    fun `vowel final verb stem keeps oku`() {
        val result = analyzer.analyze("okuyorum")
        assertEquals("oku", result.lemmaCandidates.first())
        assertTrue(result.lemmaCandidates.contains("okuyor"))
    }

    @Test
    fun `verbal noun suffix on plural form keeps both readings`() {
        val result = analyzer.analyze("denemeler")
        assertTrue(result.lemmaCandidates.contains("deneme"))
        assertTrue(result.lemmaCandidates.contains("dene"))
        assertTrue(result.ambiguous)
    }

    // ---- guards -------------------------------------------------------------

    @Test
    fun `harmony violation is rejected`() {
        val result = analyzer.analyze("kitapler")
        assertEquals(listOf("kitapler"), result.lemmaCandidates)
        assertFalse(result.ambiguous)
    }

    @Test
    fun `base word is identity analysis`() {
        val result = analyzer.analyze("bilgisayar")
        assertEquals(listOf("bilgisayar"), result.lemmaCandidates)
        assertFalse(result.ambiguous)
    }

    @Test
    fun `fragile single char suffix keeps surface form first`() {
        val result = analyzer.analyze("kalem")
        assertEquals("kalem", result.lemmaCandidates.first())
        assertTrue(result.lemmaCandidates.contains("kale"))
    }

    @Test
    fun `non word input has no candidates`() {
        assertTrue(analyzer.analyze("123").lemmaCandidates.isEmpty())
    }

    // ---- proper noun apostrophe --------------------------------------------

    @Test
    fun `locative after apostrophe resolves to base`() {
        val result = analyzer.analyze("ankara'da")
        assertEquals(listOf("ankara"), result.lemmaCandidates)
        assertTrue(result.tags.contains("LOCATIVE"))
    }

    @Test
    fun `dative after apostrophe resolves to base`() {
        val result = analyzer.analyze("istanbul'a")
        assertEquals(listOf("istanbul"), result.lemmaCandidates)
        assertTrue(result.tags.contains("DATIVE"))
    }
}