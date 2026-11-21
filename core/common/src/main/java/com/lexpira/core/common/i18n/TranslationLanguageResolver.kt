package com.lexpira.core.common.i18n

import com.lexpira.core.common.preferences.AppLanguage
import java.util.Locale

/**
 * Shared language code normalization and target language resolution for translation
 * across reader hover, dictionary actions, and AI requests.
 */
object TranslationLanguageResolver {

    private val LANGUAGE_ALIASES = mapOf(
        "tr" to "tr",
        "tur" to "tr",
        "turkish" to "tr",
        "türkçe" to "tr",
        "turkce" to "tr",
        "en" to "en",
        "eng" to "en",
        "english" to "en",
        "ingilizce" to "en",
        "de" to "de",
        "deu" to "de",
        "ger" to "de",
        "german" to "de",
        "almanca" to "de",
        "deutsch" to "de",
        "fr" to "fr",
        "fra" to "fr",
        "french" to "fr",
        "fransızca" to "fr",
        "fransizca" to "fr",
        "es" to "es",
        "spa" to "es",
        "spanish" to "es",
        "ispanyolca" to "es",
        "ar" to "ar",
        "ara" to "ar",
        "arabic" to "ar",
        "arapça" to "ar",
        "arapca" to "ar",
        "ru" to "ru",
        "rus" to "ru",
        "russian" to "ru",
        "rusça" to "ru",
        "rusca" to "ru",
        "ja" to "ja",
        "jpn" to "ja",
        "japanese" to "ja",
        "japonca" to "ja",
        "zh" to "zh",
        "zho" to "zh",
        "chi" to "zh",
        "chinese" to "zh",
        "çince" to "zh",
        "cince" to "zh",
    )

    /** Normalizes free-form language names or BCP-47 tags into lowercase ISO codes when known. */
    fun normalizeCode(raw: String?): String? {
        val clean = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = clean.lowercase(Locale.ROOT)
        LANGUAGE_ALIASES[lower]?.let { return it }
        val primary = lower.substringBefore('-').substringBefore('_')
        LANGUAGE_ALIASES[primary]?.let { return it }
        return if (primary.length in 2..3 && primary.all { it in 'a'..'z' }) primary else lower
    }

    /**
     * Resolves the target translation language for AI contextual translation.
     *
     * Explicit user preference ([responseLanguage]) takes precedence. Otherwise maps
     * Turkish sources to English and non-Turkish sources to Turkish (or falls back cleanly
     * based on app study defaults).
     */
    fun resolveTargetLanguage(
        sourceLanguage: String,
        responseLanguage: String?,
        @Suppress("UNUSED_PARAMETER") appLanguage: AppLanguage = AppLanguage.SYSTEM,
    ): String {
        val normalizedSource = SupportedLanguages.normalizeTag(sourceLanguage)
            ?: normalizeCode(sourceLanguage)
            ?: "en"
        SupportedLanguages.normalizeTag(responseLanguage)?.let { return it }
        normalizeCode(responseLanguage)?.let { return it }
        return if (normalizedSource == "tr") "en" else "tr"
    }

    /**
     * Resolves the target language for word, hover, dictionary, and selected-context
     * translations, prioritizing explicit [translationTargetLanguage], then optional
     * [fallbackResponseLanguage], and finally EN↔TR smart pair fallback.
     */
    fun resolveTranslationTargetLanguage(
        sourceLanguage: String?,
        translationTargetLanguage: String?,
        fallbackResponseLanguage: String? = null,
        @Suppress("UNUSED_PARAMETER") appLanguage: AppLanguage = AppLanguage.SYSTEM,
    ): String {
        SupportedLanguages.normalizeTag(translationTargetLanguage)?.let { return it }
        SupportedLanguages.normalizeTag(fallbackResponseLanguage)?.let { return it }
        val normalizedSource = SupportedLanguages.normalizeTag(sourceLanguage)
        return if (normalizedSource == "tr") "en" else "tr"
    }

    /**
     * Resolves the output language for AI Context explanations and summaries.
     * Returning `null` lets the model answer in the same language as the selected text.
     */
    fun resolveExplanationLanguage(
        responseLanguage: String?,
    ): String? = SupportedLanguages.normalizeTag(responseLanguage)

    /**
     * Resolves a supported target code for local dictionaries and ML Kit on-device
     * translation. Uses [resolveOfflinePairTarget] when no explicit target is chosen.
     */
    fun resolveOfflinePairTarget(sourceLanguage: String): String {
        val normalized = SupportedLanguages.normalizeTag(sourceLanguage)
            ?: normalizeCode(sourceLanguage)
            ?: "en"
        return if (normalized == "tr") "en" else "tr"
    }

    fun resolveOfflineTargetLanguage(
        sourceLanguage: String,
        preferredTargetLanguage: String?,
    ): String {
        val normalizedSource = SupportedLanguages.normalizeTag(sourceLanguage) ?: "en"
        val preferred = SupportedLanguages.normalizeTag(preferredTargetLanguage)
        if (preferred != null && !preferred.equals(normalizedSource, ignoreCase = true)) {
            return preferred
        }
        return resolveOfflinePairTarget(normalizedSource)
    }
}
