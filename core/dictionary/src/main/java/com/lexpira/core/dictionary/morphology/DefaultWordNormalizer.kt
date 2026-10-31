package com.lexpira.core.dictionary.morphology

import com.lexpira.core.dictionary.domain.LemmaCandidates
import com.lexpira.core.dictionary.domain.LemmaStrategy
import com.lexpira.core.dictionary.domain.MorphologyAnalyzer
import com.lexpira.core.dictionary.domain.WordNormalizer
import java.text.Normalizer as TextNormalizer
import java.util.Locale

/**
 * Rule-based [WordNormalizer] (spec §8). Surface forms are never mutated by
 * callers; this produces lookup keys and lemma CANDIDATES only.
 *
 * Strategy mapping (contract clarification):
 * - [LemmaStrategy.FORM_TABLE]: an explicit form table matched (pack-backed or
 *   the built-in [EnglishIrregularForms]); authoritative, best-first.
 * - [LemmaStrategy.MORPHOLOGY_RULES]: language rules produced candidates; the
 *   primary is the best-ranked rule output, every other analysis is preserved
 *   in [LemmaCandidates.alternatives].
 * - [LemmaStrategy.IDENTITY]: no transformation applies — the normalized form
 *   is its own lemma (primary == normalized form, no alternatives).
 * - [LemmaStrategy.NONE]: no strategy matched for a non-word input (empty,
 *   digits, symbols); candidates are empty and the surface form is used as-is.
 *
 * Casing is locale-correct: Turkish (tr) maps "I"->"ı" and "İ"->"i"; all other
 * languages lower-case with [Locale.ROOT].
 */
class DefaultWordNormalizer(
    private val analyzers: Map<String, MorphologyAnalyzer> = defaultAnalyzers(),
    private val formTables: Map<String, Map<String, List<String>>> = defaultFormTables(),
) : WordNormalizer {

    override fun normalize(surfaceForm: String, language: String): String {
        val nfkc = TextNormalizer.normalize(surfaceForm, TextNormalizer.Form.NFKC)
        val collapsed = WHITESPACE.replace(nfkc.trim(), " ")
        val trimmed = trimEdgePunctuation(collapsed.trim())
        return trimmed.lowercase(localeFor(language))
    }

    override fun lemmatize(surfaceForm: String, language: String): LemmaCandidates {
        val normalized = normalize(surfaceForm, language)
        if (normalized.isEmpty()) {
            return LemmaCandidates(null, emptyList(), LemmaStrategy.NONE)
        }
        val lang = primaryTag(language)
        val tableHit = formTables[lang]?.get(normalized)
        if (tableHit != null && tableHit.isNotEmpty()) {
            return LemmaCandidates(tableHit.first(), tableHit.drop(1), LemmaStrategy.FORM_TABLE)
        }
        val analysis = analyzers[lang]?.analyze(normalized)
        val candidates = analysis?.lemmaCandidates.orEmpty()
        return when {
            candidates.isEmpty() ->
                if (isWordLike(normalized)) {
                    LemmaCandidates(normalized, emptyList(), LemmaStrategy.IDENTITY)
                } else {
                    LemmaCandidates(null, emptyList(), LemmaStrategy.NONE)
                }
            candidates == listOf(normalized) ->
                LemmaCandidates(normalized, emptyList(), LemmaStrategy.IDENTITY)
            else ->
                LemmaCandidates(candidates.first(), candidates.drop(1), LemmaStrategy.MORPHOLOGY_RULES)
        }
    }

    private fun trimEdgePunctuation(text: String): String {
        var start = 0
        var end = text.length
        while (start < end && isEdgePunctuation(text[start])) start++
        while (end > start && isEdgePunctuation(text[end - 1])) end--
        return text.substring(start, end)
    }

    private fun isEdgePunctuation(c: Char): Boolean {
        if (c == '\'' || c == '\u2019' || c == '-') return false
        return Character.getType(c) in PUNCTUATION_TYPES
    }

    private fun isWordLike(text: String): Boolean {
        if (text.isEmpty()) return false
        return text.all { c ->
            Character.isLetter(c) || Character.getType(c) == Character.NON_SPACING_MARK.toInt() ||
                c == '\'' || c == '\u2019' || c == '-' || c == ' '
        }
    }

    companion object {
        private val WHITESPACE = Regex("\\s+")

        /** Character type codes (Java constants are Byte; getType returns Int). */
        private val PUNCTUATION_TYPES: Set<Int> = setOf(
            Character.CONNECTOR_PUNCTUATION.toInt(),
            Character.DASH_PUNCTUATION.toInt(),
            Character.START_PUNCTUATION.toInt(),
            Character.END_PUNCTUATION.toInt(),
            Character.OTHER_PUNCTUATION.toInt(),
            Character.INITIAL_QUOTE_PUNCTUATION.toInt(),
            Character.FINAL_QUOTE_PUNCTUATION.toInt(),
            Character.MATH_SYMBOL.toInt(),
            Character.CURRENCY_SYMBOL.toInt(),
            Character.MODIFIER_SYMBOL.toInt(),
            Character.OTHER_SYMBOL.toInt(),
        )

        /** Language tag -> analyzer ("en-US" resolves to "en"). */
        fun defaultAnalyzers(): Map<String, MorphologyAnalyzer> = mapOf(
            "en" to EnglishMorphologyAnalyzer(),
            "tr" to TurkishMorphologyAnalyzer(),
        )

        /** Language tag -> explicit form tables (packs may extend these). */
        fun defaultFormTables(): Map<String, Map<String, List<String>>> = mapOf(
            "en" to EnglishIrregularForms.TABLE,
            "tr" to emptyMap(),
        )

        /** Primary subtag, lower-cased: "tr-TR" -> "tr". */
        fun primaryTag(language: String): String =
            language.trim().lowercase(Locale.ROOT).substringBefore('-').substringBefore('_')

        private fun localeFor(language: String): Locale = when (primaryTag(language)) {
            "tr" -> Locale.forLanguageTag("tr")
            else -> Locale.ROOT
        }
    }
}