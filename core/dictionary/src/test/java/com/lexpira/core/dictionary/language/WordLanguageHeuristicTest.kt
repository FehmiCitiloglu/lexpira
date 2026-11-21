package com.lexpira.core.dictionary.language

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WordLanguageHeuristicTest {

    @Test
    fun `Turkish diacritics immediately identify Turkish even without context`() {
        assertEquals("tr", WordLanguageHeuristic.detect("öğrenci"))
        assertEquals("tr", WordLanguageHeuristic.detect("Araştırma"))
        assertEquals("tr", WordLanguageHeuristic.detect("çözüm"))
        assertEquals("tr", WordLanguageHeuristic.detect("bank", "Öğrenci araştırma yapıyor."))
    }

    @Test
    fun `stopwords disambiguate ASCII Turkish sentences from English sentences`() {
        assertEquals("en", WordLanguageHeuristic.detect("bank", "The bank lent money to the firm."))
        assertEquals("tr", WordLanguageHeuristic.detect("kurum", "Bu kurum ile daha fazla veri."))
        assertNull(WordLanguageHeuristic.detect("bank", null))
    }

    @Test
    fun `resolveSourceLanguage overrides stale or wrong ML Kit tag when word has Turkish chars`() {
        assertEquals(
            "tr",
            WordLanguageHeuristic.resolveSourceLanguage(
                word = "gelişme",
                sentence = "The gelişme is notable.",
                mlKitDetected = "en",
            ),
        )
        assertEquals(
            "en",
            WordLanguageHeuristic.resolveSourceLanguage(
                word = "hypothesis",
                sentence = "The hypothesis holds.",
                mlKitDetected = "en",
            ),
        )
        assertEquals(
            "tr",
            WordLanguageHeuristic.resolveSourceLanguage(
                word = "durum",
                sentence = "Bu durum ve sonuç önemlidir.",
                mlKitDetected = null,
            ),
        )
    }

    @Test
    fun `detect recognizes non-EN non-TR Latin and non-Latin scripts accurately`() {
        assertEquals("de", WordLanguageHeuristic.detect("Möglichkeit"))
        assertEquals("de", WordLanguageHeuristic.detect("groß"))
        assertEquals("de", WordLanguageHeuristic.detect("Der", "Der Hund und die Katze sind im Haus."))
        assertEquals("fr", WordLanguageHeuristic.detect("être"))
        assertEquals("fr", WordLanguageHeuristic.detect("Les", "Les étudiants sont prêt pour l'examen."))
        assertEquals("es", WordLanguageHeuristic.detect("español", "¿Cómo está usted?"))
        assertEquals("ru", WordLanguageHeuristic.detect("привет"))
        assertEquals("ar", WordLanguageHeuristic.detect("مرحبا"))
        assertEquals("ja", WordLanguageHeuristic.detect("日本語です"))
        assertEquals("ko", WordLanguageHeuristic.detect("한국어"))
        assertEquals("el", WordLanguageHeuristic.detect("λόγος"))
    }

    @Test
    fun `resolveSourceLanguage keeps German even with umlauts without misdetecting as Turkish`() {
        assertEquals(
            "de",
            WordLanguageHeuristic.resolveSourceLanguage(
                word = "Möglichkeit",
                sentence = "Das ist eine gute Möglichkeit für alle.",
                mlKitDetected = "de",
            ),
        )
        assertEquals(
            "de",
            WordLanguageHeuristic.resolveSourceLanguage(
                word = "groß",
                sentence = "Der Baum ist nicht zu groß.",
                mlKitDetected = "en",
            ),
        )
    }
}
