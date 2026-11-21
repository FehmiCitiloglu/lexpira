package com.lexpira.core.common.i18n

import com.lexpira.core.common.preferences.AppLanguage
import java.util.Locale

/**
 * Curated catalog of supported academic and reading languages with native, English,
 * and Turkish display metadata for multi-language translation and AI context responses.
 */
data class SupportedLanguage(
    val code: String,
    val nativeName: String,
    val englishName: String,
    val turkishName: String,
    val isQuickPreset: Boolean = false,
) {
    fun localizedName(appLanguage: AppLanguage): String {
        val useTurkish = when (appLanguage) {
            AppLanguage.TURKISH -> true
            AppLanguage.ENGLISH -> false
            AppLanguage.SYSTEM -> Locale.getDefault().language.equals("tr", ignoreCase = true)
        }
        return if (useTurkish) turkishName else englishName
    }

    fun badgeCode(): String = code.uppercase(Locale.ROOT)
}

object SupportedLanguages {

    val ALL: List<SupportedLanguage> = listOf(
        SupportedLanguage("tr", "Türkçe", "Turkish", "Türkçe", isQuickPreset = true),
        SupportedLanguage("en", "English", "English", "İngilizce", isQuickPreset = true),
        SupportedLanguage("de", "Deutsch", "German", "Almanca", isQuickPreset = true),
        SupportedLanguage("fr", "Français", "French", "Fransızca", isQuickPreset = true),
        SupportedLanguage("es", "Español", "Spanish", "İspanyolca", isQuickPreset = true),
        SupportedLanguage("it", "Italiano", "Italian", "İtalyanca", isQuickPreset = true),
        SupportedLanguage("pt", "Português", "Portuguese", "Portekizce", isQuickPreset = false),
        SupportedLanguage("nl", "Nederlands", "Dutch", "Felemenkçe", isQuickPreset = false),
        SupportedLanguage("ru", "Русский", "Russian", "Rusça", isQuickPreset = true),
        SupportedLanguage("ar", "العربية", "Arabic", "Arapça", isQuickPreset = true),
        SupportedLanguage("fa", "فارسی", "Persian", "Farsça", isQuickPreset = false),
        SupportedLanguage("ja", "日本語", "Japanese", "Japonca", isQuickPreset = true),
        SupportedLanguage("zh", "中文", "Chinese", "Çince", isQuickPreset = false),
        SupportedLanguage("ko", "한국어", "Korean", "Korece", isQuickPreset = false),
        SupportedLanguage("el", "Ελληνικά", "Greek", "Yunanca", isQuickPreset = false),
        SupportedLanguage("la", "Latina", "Latin", "Latince", isQuickPreset = false),
        SupportedLanguage("pl", "Polski", "Polish", "Lehçe", isQuickPreset = false),
        SupportedLanguage("sv", "Svenska", "Swedish", "İsveççe", isQuickPreset = false),
        SupportedLanguage("no", "Norsk", "Norwegian", "Norveççe", isQuickPreset = false),
        SupportedLanguage("da", "Dansk", "Danish", "Danca", isQuickPreset = false),
        SupportedLanguage("fi", "Suomi", "Finnish", "Fince", isQuickPreset = false),
        SupportedLanguage("uk", "Українська", "Ukrainian", "Ukraynaca", isQuickPreset = false),
        SupportedLanguage("he", "עברית", "Hebrew", "İbranice", isQuickPreset = false),
        SupportedLanguage("hi", "हिन्दी", "Hindi", "Hintçe", isQuickPreset = false),
        SupportedLanguage("id", "Bahasa Indonesia", "Indonesian", "Endonezce", isQuickPreset = false),
    )

    val QUICK_PRESETS: List<SupportedLanguage> = ALL.filter { it.isQuickPreset }

    private val BY_CODE: Map<String, SupportedLanguage> = ALL.associateBy { it.code }

    private val EXTRA_ALIASES: Map<String, String> = mapOf(
        "arabic" to "ar",
        "arapça" to "ar",
        "arapca" to "ar",
        "russian" to "ru",
        "rusça" to "ru",
        "rusca" to "ru",
        "persian" to "fa",
        "farsi" to "fa",
        "farsça" to "fa",
        "farsca" to "fa",
        "japanese" to "ja",
        "japonca" to "ja",
        "chinese" to "zh",
        "çince" to "zh",
        "cince" to "zh",
        "korean" to "ko",
        "korece" to "ko",
        "greek" to "el",
        "yunanca" to "el",
        "latin" to "la",
        "latince" to "la",
        "dutch" to "nl",
        "hollandaca" to "nl",
        "felemenkçe" to "nl",
        "felemenkce" to "nl",
        "polish" to "pl",
        "lehçe" to "pl",
        "lehce" to "pl",
        "swedish" to "sv",
        "isveççe" to "sv",
        "isvecce" to "sv",
        "norwegian" to "no",
        "norveççe" to "no",
        "norvecce" to "no",
        "danish" to "da",
        "danca" to "da",
        "finnish" to "fi",
        "fince" to "fi",
        "ukrainian" to "uk",
        "ukraynaca" to "uk",
        "hebrew" to "he",
        "ibranice" to "he",
        "hindi" to "hi",
        "hintçe" to "hi",
        "hintce" to "hi",
        "indonesian" to "id",
        "endonezce" to "id",
        "portuguese" to "pt",
        "portekizce" to "pt",
        "italian" to "it",
        "italyanca" to "it",
        "spanish" to "es",
        "ispanyolca" to "es",
        "german" to "de",
        "deutsch" to "de",
        "almanca" to "de",
        "french" to "fr",
        "français" to "fr",
        "francais" to "fr",
        "fransızca" to "fr",
        "fransizca" to "fr",
        "turkish" to "tr",
        "türkçe" to "tr",
        "turkce" to "tr",
        "english" to "en",
        "ingilizce" to "en",
    )

    fun normalizeTag(raw: String?): String? {
        val cleaned = raw?.trim()?.takeIf { it.isNotEmpty() } ?: return null
        val lower = cleaned.lowercase(Locale.ROOT)
        if (lower in setOf("auto", "otomatik", "automatic", "und")) return null
        EXTRA_ALIASES[lower]?.let { return it }
        TranslationLanguageResolver.normalizeCode(cleaned)?.let { normalized ->
            EXTRA_ALIASES[normalized]?.let { return it }
            val primary = normalized.substringBefore('-').substringBefore('_')
            if (primary.length in 2..3 && primary.all { it in 'a'..'z' }) {
                return normalized
            }
            return normalized
        }
        return null
    }

    fun find(code: String?): SupportedLanguage? {
        val norm = normalizeTag(code)?.substringBefore('-') ?: return null
        return BY_CODE[norm]
    }

    fun displayName(code: String?, appLanguage: AppLanguage = AppLanguage.SYSTEM): String {
        val norm = normalizeTag(code) ?: return when (appLanguage) {
            AppLanguage.TURKISH -> "Otomatik"
            AppLanguage.ENGLISH -> "Automatic"
            AppLanguage.SYSTEM -> if (Locale.getDefault().language.equals("tr", true)) "Otomatik" else "Automatic"
        }
        val entry = BY_CODE[norm.substringBefore('-')]
        if (entry != null) {
            val localized = entry.localizedName(appLanguage)
            return if (localized.equals(entry.nativeName, ignoreCase = true)) {
                localized
            } else {
                "${entry.nativeName} ($localized)"
            }
        }
        val localeName = Locale.forLanguageTag(norm).getDisplayLanguage(
            if (appLanguage == AppLanguage.TURKISH) Locale("tr") else Locale.ENGLISH,
        ).takeIf { it.isNotBlank() && !it.equals(norm, ignoreCase = true) }
        return localeName ?: norm.uppercase(Locale.ROOT)
    }

    fun compactLabel(code: String?, appLanguage: AppLanguage = AppLanguage.SYSTEM): String {
        val norm = normalizeTag(code) ?: return displayName(null, appLanguage)
        val entry = BY_CODE[norm.substringBefore('-')]
        return entry?.localizedName(appLanguage)
            ?: Locale.forLanguageTag(norm).getDisplayLanguage(
                if (appLanguage == AppLanguage.TURKISH) Locale("tr") else Locale.ENGLISH,
            ).takeIf { it.isNotBlank() }
            ?: norm.uppercase(Locale.ROOT)
    }

    fun promptLanguageSpec(code: String?): String {
        val norm = normalizeTag(code) ?: return "auto"
        val entry = BY_CODE[norm.substringBefore('-')]
        return if (entry != null) "${entry.englishName} (${entry.code})" else norm
    }

    fun search(query: String): List<SupportedLanguage> {
        val q = query.trim().lowercase(Locale.ROOT)
        if (q.isEmpty()) return ALL
        return ALL.filter { lang ->
            lang.code.contains(q) ||
                lang.nativeName.lowercase(Locale.ROOT).contains(q) ||
                lang.englishName.lowercase(Locale.ROOT).contains(q) ||
                lang.turkishName.lowercase(Locale.ROOT).contains(q)
        }
    }
}
