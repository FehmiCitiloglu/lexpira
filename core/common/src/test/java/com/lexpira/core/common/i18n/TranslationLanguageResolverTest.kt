package com.lexpira.core.common.i18n

import com.lexpira.core.common.preferences.AppLanguage
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class TranslationLanguageResolverTest {

    @Test
    fun `normalizeCode maps Turkish English German and BCP-47 tags consistently`() {
        assertEquals("tr", TranslationLanguageResolver.normalizeCode("Turkish"))
        assertEquals("tr", TranslationLanguageResolver.normalizeCode("Türkçe"))
        assertEquals("tr", TranslationLanguageResolver.normalizeCode("tr-TR"))
        assertEquals("en", TranslationLanguageResolver.normalizeCode("English"))
        assertEquals("en", TranslationLanguageResolver.normalizeCode("en_US"))
        assertEquals("de", TranslationLanguageResolver.normalizeCode("Deutsch"))
        assertEquals("fr", TranslationLanguageResolver.normalizeCode("Fransızca"))
        assertNull(TranslationLanguageResolver.normalizeCode("   "))
        assertNull(TranslationLanguageResolver.normalizeCode(null))
    }

    @Test
    fun `resolveTargetLanguage honors explicit user preference and defaults EN to TR and TR to EN`() {
        assertEquals(
            "de",
            TranslationLanguageResolver.resolveTargetLanguage("en", "German", AppLanguage.TURKISH),
        )
        assertEquals(
            "tr",
            TranslationLanguageResolver.resolveTargetLanguage("en", null, AppLanguage.ENGLISH),
        )
        assertEquals(
            "en",
            TranslationLanguageResolver.resolveTargetLanguage("tr-TR", " ", AppLanguage.TURKISH),
        )
        assertEquals(
            "tr",
            TranslationLanguageResolver.resolveTargetLanguage("de", null, AppLanguage.TURKISH),
        )
    }

    @Test
    fun `resolveOfflinePairTarget maps tr to en and non-tr to tr`() {
        assertEquals("en", TranslationLanguageResolver.resolveOfflinePairTarget("tr"))
        assertEquals("en", TranslationLanguageResolver.resolveOfflinePairTarget("Turkish"))
        assertEquals("tr", TranslationLanguageResolver.resolveOfflinePairTarget("en"))
        assertEquals("tr", TranslationLanguageResolver.resolveOfflinePairTarget("de"))
    }

    @Test
    fun `SupportedLanguages normalizes aliases auto tags and searches by name`() {
        assertEquals(null, SupportedLanguages.normalizeTag(null))
        assertEquals(null, SupportedLanguages.normalizeTag("auto"))
        assertEquals(null, SupportedLanguages.normalizeTag("Otomatik"))
        assertEquals(null, SupportedLanguages.normalizeTag("und"))
        assertEquals("de", SupportedLanguages.normalizeTag("almanca"))
        assertEquals("de", SupportedLanguages.normalizeTag("de-DE"))
        assertEquals("pt", SupportedLanguages.normalizeTag("pt-BR"))
        assertEquals("yue", SupportedLanguages.normalizeTag("yue-HK"))
        assertEquals("grc", SupportedLanguages.normalizeTag("grc"))

        assertEquals("German (de)", SupportedLanguages.promptLanguageSpec("de"))
        assertEquals("auto", SupportedLanguages.promptLanguageSpec(null))

        org.junit.Assert.assertTrue(SupportedLanguages.displayName("de", AppLanguage.ENGLISH).contains("German"))
        org.junit.Assert.assertTrue(SupportedLanguages.displayName("de", AppLanguage.TURKISH).contains("Almanca"))
        org.junit.Assert.assertTrue(SupportedLanguages.compactLabel("fr", AppLanguage.ENGLISH).isNotBlank())
        org.junit.Assert.assertTrue(SupportedLanguages.search("fran").any { it.code == "fr" })
    }

    @Test
    fun `resolveTranslationTargetLanguage honors explicit target fallback and auto flip`() {
        assertEquals(
            "fr",
            TranslationLanguageResolver.resolveTranslationTargetLanguage(
                sourceLanguage = "de",
                translationTargetLanguage = "fr",
                fallbackResponseLanguage = "es",
                appLanguage = AppLanguage.TURKISH,
            ),
        )
        assertEquals(
            "es",
            TranslationLanguageResolver.resolveTranslationTargetLanguage(
                sourceLanguage = "de",
                translationTargetLanguage = "auto",
                fallbackResponseLanguage = "es",
                appLanguage = AppLanguage.TURKISH,
            ),
        )
        assertEquals(
            "en",
            TranslationLanguageResolver.resolveTranslationTargetLanguage(
                sourceLanguage = "tr",
                translationTargetLanguage = null,
                fallbackResponseLanguage = null,
                appLanguage = AppLanguage.TURKISH,
            ),
        )
        assertEquals(
            "tr",
            TranslationLanguageResolver.resolveTranslationTargetLanguage(
                sourceLanguage = "ja",
                translationTargetLanguage = null,
                fallbackResponseLanguage = null,
                appLanguage = AppLanguage.TURKISH,
            ),
        )
    }

    @Test
    fun `resolveExplanationLanguage and resolveOfflineTargetLanguage handle auto and explicit tags`() {
        assertEquals(null, TranslationLanguageResolver.resolveExplanationLanguage(null))
        assertEquals(null, TranslationLanguageResolver.resolveExplanationLanguage("auto"))
        assertEquals("de", TranslationLanguageResolver.resolveExplanationLanguage("almanca"))

        assertEquals("fr", TranslationLanguageResolver.resolveOfflineTargetLanguage("de", "fr"))
        assertEquals("en", TranslationLanguageResolver.resolveOfflineTargetLanguage("tr", null))
        assertEquals("tr", TranslationLanguageResolver.resolveOfflineTargetLanguage("de", "auto"))
    }
}
