package com.lexpira.core.dictionary.language

import java.util.Locale

/**
 * Fast, zero-dependency, offline language heuristic for English vs Turkish text.
 * Prevents single-shot or ML-Kit-disabled lookups from getting stuck on English.
 */
object WordLanguageHeuristic {

    private val TR_UNIQUE_CHARS = charArrayOf(
        'ç', 'Ç', 'ğ', 'Ğ', 'ı', 'İ', 'ö', 'Ö', 'ş', 'Ş', 'ü', 'Ü',
    )

    private val TR_STRONG_CHARS = charArrayOf('ğ', 'Ğ', 'ı', 'İ', 'ş', 'Ş')

    private val DE_UNIQUE_CHARS = charArrayOf('ä', 'Ä', 'ß')
    private val FR_UNIQUE_CHARS = charArrayOf('à', 'â', 'é', 'è', 'ê', 'ë', 'î', 'ï', 'ô', 'ù', 'û', 'œ', 'À', 'Â', 'É', 'È', 'Ê', 'Ë', 'Î', 'Ï', 'Ô', 'Ù', 'Û', 'Œ')
    private val ES_UNIQUE_CHARS = charArrayOf('ñ', 'Ñ', '¿', '¡')

    private val TR_STOPWORDS = setOf(
        "ve", "bir", "bu", "da", "de", "ile", "için", "gibi", "olarak", "olan",
        "ancak", "fakat", "veya", "ama", "kadar", "daha", "çok", "her", "mi",
        "mı", "mu", "mü", "ne", "ki", "ya", "hem", "ise", "var", "yok", "şu",
        "o", "ben", "sen", "biz", "siz", "onlar", "böyle", "şöyle", "neden",
        "nasıl", "çünkü", "göre", "karşı", "sonra", "önce", "üzere", "üzerinde",
    )

    private val EN_STOPWORDS = setOf(
        "the", "and", "of", "in", "to", "is", "are", "was", "were", "for",
        "with", "that", "this", "from", "by", "on", "as", "at", "an", "be",
        "or", "not", "which", "can", "have", "has", "had", "will", "would",
        "could", "should", "into", "between", "through", "about", "their", "these",
    )

    private val DE_STOPWORDS = setOf(
        "der", "die", "das", "und", "ist", "sind", "war", "nicht", "ein", "eine",
        "einer", "eines", "einem", "einen", "mit", "auf", "für", "sich", "von", "zu",
        "den", "dem", "des", "als", "auch", "es", "er", "sie", "wir", "ihr",
        "ich", "man", "nach", "über", "durch", "bei", "aus", "wie", "oder", "aber",
        "wenn", "werden", "wird", "im", "am", "vom", "zum", "zur", "beim", "ins",
        "ans", "kann", "können", "muss", "soll", "hat", "haben", "sehr", "noch",
        "nur", "schon", "unter", "ohne", "gegen", "zwischen",
    )

    private val FR_STOPWORDS = setOf(
        "le", "la", "les", "des", "du", "un", "une", "est", "sont", "pour",
        "dans", "avec", "sur", "par", "qui", "que", "pas", "plus", "mais",
        "nous", "vous", "ils", "elles", "cette", "ces", "son", "ses", "leur",
        "comme", "être", "avoir", "fait", "aussi", "entre", "vers", "sans",
    )

    private val ES_STOPWORDS = setOf(
        "el", "los", "las", "del", "una", "con", "por", "para", "como", "pero",
        "más", "sus", "este", "esta", "estos", "entre", "sobre", "desde",
        "todo", "todos", "hacer", "puede", "son", "fue", "está", "están",
    )

    private val IT_STOPWORDS = setOf(
        "il", "lo", "gli", "che", "con", "per", "una", "sono", "come", "dalla",
        "dello", "della", "questo", "questa", "anche", "tutto", "tutti", "più",
        "essere", "stato", "fatto", "tra", "fra", "senza", "molto",
    )

    private val TOKEN_REGEX = Regex("[\\p{L}’']+")
    private val DE_UMLAUT_MORPHOLOGY_REGEX = Regex(
        ".*(?:keit|heit|schaft|ung|lich|isch|sch|tz|ck)[\\p{L}]*$",
        RegexOption.IGNORE_CASE,
    )

    /**
     * Infers the likely ISO-639-1 language code from word and optional context cues,
     * or returns `null` when short ASCII text is ambiguous.
     */
    fun detect(word: String, sentence: String? = null): String? {
        detectByScriptOrStrongMarker(word)?.let { return it }
        if (word.any { it in TR_STRONG_CHARS }) {
            return "tr"
        }

        val combined = listOfNotNull(word.takeIf { it.isNotBlank() }, sentence?.takeIf { it.isNotBlank() })
            .joinToString(" ")
        if (combined.isBlank()) return null

        detectByScriptOrStrongMarker(combined)?.let { return it }

        val strongTrChars = combined.count { it in TR_STRONG_CHARS }
        val trExclusiveDiacritics = combined.count { it == 'ç' || it == 'Ç' }
        val trExtendedChars = combined.count { it in TR_UNIQUE_CHARS }
        val deMarkerChars = combined.count { it in DE_UNIQUE_CHARS }
        val deUmlautMorphologyBoost = if (
            strongTrChars == 0 &&
            trExclusiveDiacritics == 0 &&
            word.any { it in setOf('ä', 'Ä', 'ö', 'Ö', 'ü', 'Ü') } &&
            DE_UMLAUT_MORPHOLOGY_REGEX.matches(word.trim())
        ) {
            1
        } else {
            0
        }
        val frMarkerChars = combined.count { it in FR_UNIQUE_CHARS }
        val esMarkerChars = combined.count { it in ES_UNIQUE_CHARS }

        val tokens = TOKEN_REGEX.findAll(combined)
            .map { it.value.lowercase(Locale.forLanguageTag("tr-TR")) }
            .toList()
        val trHits = tokens.count { it in TR_STOPWORDS }
        val enHits = tokens.count { it in EN_STOPWORDS }
        val deHits = tokens.count { it in DE_STOPWORDS }
        val frHits = tokens.count { it in FR_STOPWORDS }
        val esHits = tokens.count { it in ES_STOPWORDS }
        val itHits = tokens.count { it in IT_STOPWORDS }

        val deScore = (deMarkerChars * 3) + (deUmlautMorphologyBoost * 3) + (deHits * 2)
        val frScore = (frMarkerChars * 3) + (frHits * 2)
        val esScore = (esMarkerChars * 3) + (esHits * 2)
        val itScore = itHits * 2
        // 'ö' and 'ü' are shared with German; only boost them strongly for Turkish when German markers/stopwords don't dominate.
        val trSharedBoost = if (deScore > 0) strongTrChars + trExclusiveDiacritics else trExtendedChars
        val trScore = (strongTrChars * 3) + (trSharedBoost * 2) + (trHits * 2)
        val enScore = enHits * 2

        val scored = listOf(
            "tr" to trScore,
            "en" to enScore,
            "de" to deScore,
            "fr" to frScore,
            "es" to esScore,
            "it" to itScore,
        ).sortedByDescending { it.second }

        val top = scored.first()
        val runnerUp = scored.getOrNull(1)
        if (top.second > 0 && top.second > (runnerUp?.second ?: 0)) {
            return top.first
        }

        // Single-word fallback: avoid claiming 'tr' for bare 'ö'/'ü' (common in German/Nordic); require 'ç' + 'ö'/'ü' or strong cues.
        val hasTrCedillaCombo = word.any { it == 'ç' || it == 'Ç' } && word.any { it in setOf('ö', 'Ö', 'ü', 'Ü') }
        if (sentence.isNullOrBlank() && hasTrCedillaCombo && deScore == 0 && frScore == 0) {
            return "tr"
        }
        return null
    }

    /**
     * Combines optional ML Kit language identification with [WordLanguageHeuristic].
     * Unambiguous script / Turkish-specific characters (`ğ`, `ı`, `İ`, `ş`) in the target word override sentence-level guesses.
     */
    fun resolveSourceLanguage(
        word: String,
        sentence: String?,
        mlKitDetected: String?,
    ): String {
        if (word.any { it in TR_STRONG_CHARS }) return "tr"
        detectByScriptOrStrongMarker(word)?.let { return it }
        val cleanMlKit = mlKitDetected?.trim()
            ?.let { com.lexpira.core.common.i18n.SupportedLanguages.normalizeTag(it) ?: it.lowercase(Locale.ROOT) }
            ?.takeIf { it.isNotBlank() && it != "und" }
        if (cleanMlKit != null) return cleanMlKit
        detect(word, sentence)?.let { return it }
        if (word.any { it in TR_UNIQUE_CHARS }) return "tr"
        return "en"
    }

    private fun detectByScriptOrStrongMarker(text: String): String? {
        if (text.isBlank()) return null
        if ('ß' in text) return "de"
        if ('ñ' in text || '¿' in text || '¡' in text) return "es"
        var hasHiraganaOrKatakana = false
        var hasHangul = false
        var hasCjk = false
        var hasArabic = false
        var hasCyrillic = false
        var hasGreek = false
        var hasHebrew = false
        for (ch in text) {
            val block = Character.UnicodeBlock.of(ch) ?: continue
            when (block) {
                Character.UnicodeBlock.HIRAGANA, Character.UnicodeBlock.KATAKANA -> hasHiraganaOrKatakana = true
                Character.UnicodeBlock.HANGUL_SYLLABLES, Character.UnicodeBlock.HANGUL_JAMO -> hasHangul = true
                Character.UnicodeBlock.CJK_UNIFIED_IDEOGRAPHS -> hasCjk = true
                Character.UnicodeBlock.ARABIC -> hasArabic = true
                Character.UnicodeBlock.CYRILLIC -> hasCyrillic = true
                Character.UnicodeBlock.GREEK -> hasGreek = true
                Character.UnicodeBlock.HEBREW -> hasHebrew = true
                else -> Unit
            }
        }
        return when {
            hasHiraganaOrKatakana -> "ja"
            hasHangul -> "ko"
            hasCjk -> "zh"
            hasArabic -> "ar"
            hasCyrillic -> "ru"
            hasGreek -> "el"
            hasHebrew -> "he"
            else -> null
        }
    }
}
