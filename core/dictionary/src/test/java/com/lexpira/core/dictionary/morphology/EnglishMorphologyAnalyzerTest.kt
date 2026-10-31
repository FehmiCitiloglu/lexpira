package com.lexpira.core.dictionary.morphology

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/** Pure-JVM tests for [EnglishMorphologyAnalyzer] rule output and ranking. */
class EnglishMorphologyAnalyzerTest {

    private val analyzer = EnglishMorphologyAnalyzer()

    // ---- irregular forms ----------------------------------------------------

    @Test
    fun `irregular past maps to its base verb`() {
        val result = analyzer.analyze("went")
        assertEquals(listOf("go"), result.lemmaCandidates)
        assertTrue(result.tags.contains("IRREGULAR"))
    }

    @Test
    fun `irregular comparative keeps both lemmas`() {
        val result = analyzer.analyze("better")
        assertEquals(listOf("good", "well"), result.lemmaCandidates)
        assertTrue(result.ambiguous)
    }

    @Test
    fun `irregular plural maps to singular`() {
        assertEquals(listOf("mouse"), analyzer.analyze("mice").lemmaCandidates)
    }

    // ---- plural -------------------------------------------------------------

    @Test
    fun `regular plural strips s`() {
        val result = analyzer.analyze("cats")
        assertEquals(listOf("cat"), result.lemmaCandidates)
        assertTrue(result.tags.contains("PLURAL"))
    }

    @Test
    fun `sibilant plural strips es`() {
        assertEquals(listOf("box"), analyzer.analyze("boxes").lemmaCandidates)
    }

    @Test
    fun `ies plural restores y`() {
        assertEquals(listOf("study"), analyzer.analyze("studies").lemmaCandidates)
    }

    @Test
    fun `ss final words are not stripped`() {
        assertEquals(listOf("glass"), analyzer.analyze("glass").lemmaCandidates)
    }

    // ---- verbs --------------------------------------------------------------

    @Test
    fun `ing is stripped from consonant stems`() {
        val result = analyzer.analyze("walking")
        assertEquals(listOf("walk"), result.lemmaCandidates)
        assertTrue(result.tags.contains("PROGRESSIVE"))
    }

    @Test
    fun `ing on cvc stems offers silent e restoration`() {
        val result = analyzer.analyze("making")
        assertEquals(listOf("make", "mak"), result.lemmaCandidates)
        assertTrue(result.ambiguous)
    }

    @Test
    fun `doubled consonant is restored after ing`() {
        assertEquals("run", analyzer.analyze("running").lemmaCandidates.first())
    }

    @Test
    fun `doubled consonant is restored after ed`() {
        assertEquals("stop", analyzer.analyze("stopped").lemmaCandidates.first())
    }

    @Test
    fun `ied restores y`() {
        assertEquals(listOf("try"), analyzer.analyze("tried").lemmaCandidates)
    }

    @Test
    fun `ed on vc stem offers silent e restoration`() {
        assertEquals("use", analyzer.analyze("used").lemmaCandidates.first())
    }

    // ---- other inflections --------------------------------------------------

    @Test
    fun `ly is stripped from adverbs`() {
        val result = analyzer.analyze("quickly")
        assertEquals(listOf("quick"), result.lemmaCandidates)
        assertTrue(result.tags.contains("ADVERB"))
    }

    @Test
    fun `ily restores y`() {
        assertEquals(listOf("happy"), analyzer.analyze("happily").lemmaCandidates)
    }

    @Test
    fun `comparative er strips and restores doubling`() {
        assertEquals("big", analyzer.analyze("bigger").lemmaCandidates.first())
    }

    @Test
    fun `superlative on rg stems restores silent e`() {
        assertEquals("large", analyzer.analyze("largest").lemmaCandidates.first())
    }

    @Test
    fun `ness is stripped from nouns`() {
        assertEquals(listOf("kind"), analyzer.analyze("kindness").lemmaCandidates)
    }

    @Test
    fun `iness restores y`() {
        assertEquals(listOf("happy"), analyzer.analyze("happiness").lemmaCandidates)
    }

    @Test
    fun `ation offers silent e restoration`() {
        assertEquals("normalize", analyzer.analyze("normalization").lemmaCandidates.first())
    }

    // ---- identity and guards ------------------------------------------------

    @Test
    fun `base word is returned unchanged and unambiguous`() {
        val result = analyzer.analyze("cat")
        assertEquals(listOf("cat"), result.lemmaCandidates)
        assertFalse(result.ambiguous)
    }

    @Test
    fun `ing like base words are not over-stripped`() {
        assertEquals(listOf("thing"), analyzer.analyze("thing").lemmaCandidates)
    }

    @Test
    fun `non word input has no candidates`() {
        val result = analyzer.analyze("123")
        assertTrue(result.lemmaCandidates.isEmpty())
    }
}