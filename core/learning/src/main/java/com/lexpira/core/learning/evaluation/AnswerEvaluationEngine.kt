package com.lexpira.core.learning.evaluation

import com.lexpira.core.learning.domain.AnswerMatchKind
import java.text.Normalizer
import java.util.Locale

/**
 * Deterministic answer evaluation engine strictly separated from FSRS recall grading (Section 22).
 *
 * Rules:
 * - Explains the exact matching rule used (`EXACT`, `NORMALIZED_MATCH`, `ALTERNATIVE_MATCH`, `NO_MATCH`).
 * - Never forces an automatic FSRS grade or silently awards `EASY` from string equality.
 * - Always allows the user to override / accept synonyms or self-rate recall honestly.
 */
data class AnswerEvaluationResult(
    val matchKind: AnswerMatchKind,
    val matchedTarget: String?,
    val matchingRuleExplanation: String,
    val normalizedInput: String,
    val normalizedExpected: String,
) {
    val isDetectedMatch: Boolean
        get() = matchKind == AnswerMatchKind.EXACT ||
            matchKind == AnswerMatchKind.NORMALIZED_MATCH ||
            matchKind == AnswerMatchKind.ALTERNATIVE_MATCH
}

interface AnswerEvaluationEngine {
    fun evaluate(
        userInput: String,
        primaryExpected: String,
        acceptedAlternatives: List<String> = emptyList(),
        language: String = "en",
    ): AnswerEvaluationResult
}

class DefaultAnswerEvaluationEngine : AnswerEvaluationEngine {

    private val punctuationRegex = Regex("[\\p{Punct}“”‘’«»—–…]+")
    private val whitespaceRegex = Regex("\\s+")
    private val combiningMarksRegex = Regex("\\p{InCombiningDiacriticalMarks}+")

    override fun evaluate(
        userInput: String,
        primaryExpected: String,
        acceptedAlternatives: List<String>,
        language: String,
    ): AnswerEvaluationResult {
        val rawIn = userInput.trim()
        val rawExp = primaryExpected.trim()
        val locale = localeFor(language)
        val normIn = normalize(rawIn, locale, stripDiacritics = false)
        val normExp = normalize(rawExp, locale, stripDiacritics = false)

        if (rawIn.isEmpty()) {
            return AnswerEvaluationResult(
                matchKind = AnswerMatchKind.NO_MATCH,
                matchedTarget = null,
                matchingRuleExplanation = "No typed response entered. Self-assess your recall after revealing.",
                normalizedInput = normIn,
                normalizedExpected = normExp,
            )
        }

        if (rawIn == rawExp) {
            return AnswerEvaluationResult(
                matchKind = AnswerMatchKind.EXACT,
                matchedTarget = rawExp,
                matchingRuleExplanation = "Exact character-for-character match with primary answer.",
                normalizedInput = normIn,
                normalizedExpected = normExp,
            )
        }

        if (normIn.isNotEmpty() && normIn == normExp) {
            return AnswerEvaluationResult(
                matchKind = AnswerMatchKind.NORMALIZED_MATCH,
                matchedTarget = rawExp,
                matchingRuleExplanation = "Matched after Unicode/case/punctuation normalization (${locale.language.uppercase(Locale.ROOT)} rules).",
                normalizedInput = normIn,
                normalizedExpected = normExp,
            )
        }

        val asciiIn = normalize(rawIn, locale, stripDiacritics = true)
        val asciiExp = normalize(rawExp, locale, stripDiacritics = true)
        if (asciiIn.isNotEmpty() && asciiIn == asciiExp) {
            return AnswerEvaluationResult(
                matchKind = AnswerMatchKind.NORMALIZED_MATCH,
                matchedTarget = rawExp,
                matchingRuleExplanation = "Matched primary answer ignoring diacritics; check spelling carefully.",
                normalizedInput = normIn,
                normalizedExpected = normExp,
            )
        }

        for (alt in acceptedAlternatives) {
            val cleanAlt = alt.trim()
            if (cleanAlt.isEmpty()) continue
            val normAlt = normalize(cleanAlt, locale, stripDiacritics = false)
            if (cleanAlt == rawIn || (normIn.isNotEmpty() && normIn == normAlt)) {
                return AnswerEvaluationResult(
                    matchKind = AnswerMatchKind.ALTERNATIVE_MATCH,
                    matchedTarget = cleanAlt,
                    matchingRuleExplanation = "Matched accepted alternative form '$cleanAlt'.",
                    normalizedInput = normIn,
                    normalizedExpected = normExp,
                )
            }
        }

        return AnswerEvaluationResult(
            matchKind = AnswerMatchKind.NO_MATCH,
            matchedTarget = null,
            matchingRuleExplanation = "Did not match expected text or recorded alternatives. If you entered a valid synonym, you can mark it correct.",
            normalizedInput = normIn,
            normalizedExpected = normExp,
        )
    }

    internal fun normalize(text: String, locale: Locale, stripDiacritics: Boolean): String {
        val nfkc = Normalizer.normalize(text.trim(), Normalizer.Form.NFKC)
        val lowered = nfkc.lowercase(locale)
        val noPunct = punctuationRegex.replace(lowered, " ")
        val folded = if (stripDiacritics) {
            val decomposed = Normalizer.normalize(noPunct, Normalizer.Form.NFD)
            combiningMarksRegex.replace(decomposed, "").replace('ı', 'i')
        } else {
            noPunct
        }
        return whitespaceRegex.replace(folded, " ").trim()
    }

    private fun localeFor(language: String): Locale = when (language.lowercase(Locale.ROOT).substringBefore('-')) {
        "tr" -> Locale.forLanguageTag("tr-TR")
        else -> Locale.ENGLISH
    }
}
