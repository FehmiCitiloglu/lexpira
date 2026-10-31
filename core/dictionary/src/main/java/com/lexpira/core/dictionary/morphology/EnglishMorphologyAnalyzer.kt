package com.lexpira.core.dictionary.morphology

import com.lexpira.core.dictionary.domain.MorphAnalysis
import com.lexpira.core.dictionary.domain.MorphologyAnalyzer
import java.util.Locale

/**
 * Rule-based English [MorphologyAnalyzer] (spec §8). Single-suffix English
 * inflection stripping with silent-e restoration, consonant doubling and
 * i->y restoration. Irregular forms come from [EnglishIrregularForms].
 *
 * Heuristic by contract: every plausible analysis is preserved in
 * [MorphAnalysis.lemmaCandidates] and [MorphAnalysis.ambiguous] is set whenever
 * more than one distinct candidate exists. Rules are tried in priority order
 * and only the first matching rule applies. When no rule matches, the form is
 * returned as its own candidate (identity analysis).
 */
class EnglishMorphologyAnalyzer : MorphologyAnalyzer {

    override val language: String = "en"

    private data class Rule(val tag: String, val apply: (String) -> List<String>?)

    private val rules: List<Rule> = listOf(
        Rule("POSSESSIVE") { w ->
            when {
                w.endsWith("'s") && w.length > 3 -> listOf(w.dropLast(2))
                w.endsWith("'") && w.length > 2 && w.dropLast(1).endsWith("s") -> listOf(w.dropLast(1))
                else -> null
            }
        },
        Rule("PLURAL") { w ->
            when {
                w.endsWith("ies") && w.length > 4 -> listOf(w.dropLast(3) + "y")
                w.endsWithAny("ses", "xes", "zes", "ches", "shes") && w.length > 4 -> listOf(w.dropLast(2))
                w.endsWith("s") && !w.endsWithAny("ss", "is", "us", "ous", "sis", "ics") && w.length > 3 ->
                    listOf(w.dropLast(1))
                else -> null
            }
        },
        Rule("NOUN") { w ->
            when {
                w.endsWith("iness") && w.length > 6 -> listOf(w.dropLast(5) + "y")
                w.endsWith("ness") && w.length > 5 -> baseVariants(w.dropLast(4))
                w.endsWith("ment") && w.length > 6 -> baseVariants(w.dropLast(4))
                w.endsWith("ful") && w.length > 4 -> baseVariants(w.dropLast(3))
                w.endsWith("less") && w.length > 5 -> baseVariants(w.dropLast(4))
                else -> null
            }
        },
        Rule("ADVERB") { w ->
            when {
                w.endsWith("ily") && w.length > 4 -> listOf(w.dropLast(3) + "y")
                w.endsWith("ly") && w.length > 4 -> lyVariants(w.dropLast(2))
                else -> null
            }
        },
        Rule("PAST") { w ->
            when {
                w.endsWith("ied") && w.length > 4 -> listOf(w.dropLast(3) + "y")
                w.endsWith("ed") && w.length > 3 -> baseVariants(w.dropLast(2))
                else -> null
            }
        },
        Rule("PROGRESSIVE") { w ->
            when {
                w.endsWith("eeing") && w.length > 6 -> listOf(w.dropLast(4) + "e")
                w.endsWith("ing") && w.length > 4 -> baseVariants(w.dropLast(3))
                else -> null
            }
        },
        Rule("COMPARATIVE") { w ->
            when {
                w.endsWith("ier") && w.length > 4 -> listOf(w.dropLast(3) + "y")
                w.endsWith("er") && w.length > 3 -> baseVariants(w.dropLast(2))
                else -> null
            }
        },
        Rule("SUPERLATIVE") { w ->
            when {
                w.endsWith("iest") && w.length > 5 -> listOf(w.dropLast(4) + "y")
                w.endsWith("est") && w.length > 4 -> baseVariants(w.dropLast(3))
                else -> null
            }
        },
        Rule("DERIVED") { w ->
            if (w.endsWith("ation") && w.length > 6) baseVariants(w.dropLast(5)) else null
        },
    )

    override fun analyze(surfaceForm: String): MorphAnalysis {
        val word = surfaceForm.trim().lowercase(Locale.ROOT)
        if (!isWordLike(word)) return MorphAnalysis(emptyList(), emptyList(), false)
        EnglishIrregularForms.TABLE[word]?.let { table ->
            return MorphAnalysis(table, listOf("IRREGULAR"), table.size > 1)
        }
        val matched = rules.firstNotNullOfOrNull { rule -> rule.apply(word)?.let { rule.tag to it } }
            ?: return MorphAnalysis(listOf(word), emptyList(), false)
        val stems = matched.second.distinct()
        return MorphAnalysis(stems, listOf(matched.first), stems.size > 1)
    }

    /**
     * Stem variants after stripping a suffix, best-first: de-doubled consonant
     * ("running" -> run), silent-e restoration for CVC / vowel-vowel-consonant
     * stems ("making" -> make), otherwise the plain stem.
     */
    private fun baseVariants(stem: String): List<String>? {
        if (stem.length < 2 || !stem.any { Character.isLetter(it) } || !stem.any { isVowel(it) }) return null
        val last = stem.last()
        val out = mutableListOf<String>()
        when {
            stem.length >= 3 && isConsonant(last) && last == stem[stem.length - 2] -> {
                out += stem.dropLast(1)
                out += stem
            }
            stem.length >= 3 && isCvc(stem) && last !in "wxy" -> {
                out += stem + "e"
                out += stem
            }
            stem.length == 2 && isVowel(stem[0]) && isConsonant(last) -> {
                out += stem + "e"
                out += stem
            }
            stem.endsWith("rg") -> {
                out += stem + "e"
                out += stem
            }
            stem.length >= 4 && isConsonant(last) && isVowel(stem[stem.length - 2]) &&
                isVowel(stem[stem.length - 3]) -> {
                out += stem + "e"
                out += stem
            }
            else -> out += stem
        }
        return out
    }

    private fun lyVariants(stem: String): List<String>? {
        if (stem.length < 2 || !stem.any { isVowel(it) }) return null
        return when {
            stem.last() == 'i' -> listOf(stem.dropLast(1) + "y")
            stem.last() in "aeiou" -> listOf(stem + "e", stem)
            else -> listOf(stem)
        }
    }

    private fun isVowel(c: Char): Boolean = c.lowercaseChar() in "aeiou"

    private fun isConsonant(c: Char): Boolean = Character.isLetter(c) && !isVowel(c)

    private fun isCvc(word: String): Boolean =
        word.length >= 3 && isConsonant(word[word.length - 3]) &&
            isVowel(word[word.length - 2]) && isConsonant(word[word.length - 1])

    private fun String.endsWithAny(vararg suffixes: String): Boolean = suffixes.any { endsWith(it) }

    private fun isWordLike(text: String): Boolean {
        if (text.isEmpty()) return false
        return text.all { Character.isLetter(it) || it == '\'' || it == '\u2019' || it == '-' }
    }
}