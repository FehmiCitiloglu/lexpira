package com.lexpira.core.dictionary.morphology

import com.lexpira.core.dictionary.domain.MorphAnalysis
import com.lexpira.core.dictionary.domain.MorphologyAnalyzer
import java.util.Locale

/**
 * Rule-based Turkish [MorphologyAnalyzer] (spec §8). Turkish-only suffix
 * analysis with vowel harmony validation, buffer consonant/vowel allomorphs
 * and consonant-voicing restoration — never English suffix stripping.
 *
 * Heuristic by contract: every phonologically plausible analysis chain is
 * preserved in [MorphAnalysis.lemmaCandidates] (best-first) and
 * [MorphAnalysis.ambiguous] is set whenever more than one distinct candidate
 * exists. Ranking: chains whose innermost suffix is a solid (multi-char)
 * suffix first, then deeper chains, then longer chains. When every analysis
 * hinged on a bare single-char suffix (e.g. "kedi", "kitabı") the untouched
 * surface form ranks first because it cannot be distinguished from a base word
 * without a lexicon — the plausible lemma is still returned in the candidates.
 *
 * Nominal and verbal suffix chains never mix; stems must keep at least one
 * vowel and reach minimum length (2 nominal, 3 verbal).
 */
class TurkishMorphologyAnalyzer : MorphologyAnalyzer {

    override val language: String = "tr"

    private enum class Kind { NOMINAL, VERBAL }
    private enum class After { ANY, VOWEL, CONSONANT }
    private enum class Harmony { NONE, TWO, FOUR }

    private data class Suffix(
        val form: String,
        val tag: String,
        val kind: Kind,
        val after: After,
        val harmony: Harmony,
    )

    private data class Analysis(
        val stem: String,
        val tags: List<String>,
        val suffixCount: Int,
        val weight: Int,
        val priority: Int,
        /** True when the innermost stripped suffix is a bare single-char suffix (fragile). */
        val innerFragile: Boolean,
    )

    private val nominalSuffixes: List<Suffix> = listOf(
        // plural
        Suffix("lar", "PLURAL", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("ler", "PLURAL", Kind.NOMINAL, After.ANY, Harmony.TWO),
        // possessives
        Suffix("larımız", "POSS_1PL", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("larınız", "POSS_2PL", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("ımız", "POSS_1PL", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("imiz", "POSS_1PL", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("umuz", "POSS_1PL", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("ümüz", "POSS_1PL", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("mız", "POSS_1PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("miz", "POSS_1PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("muz", "POSS_1PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("müz", "POSS_1PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("nız", "POSS_2PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("niz", "POSS_2PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("nuz", "POSS_2PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("nüz", "POSS_2PL", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("ları", "POSS_3PL", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("leri", "POSS_3PL", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("ım", "POSS_1SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("im", "POSS_1SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("um", "POSS_1SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("üm", "POSS_1SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("m", "POSS_1SG", Kind.NOMINAL, After.VOWEL, Harmony.NONE),
        Suffix("ın", "POSS_2SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("in", "POSS_2SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("un", "POSS_2SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("ün", "POSS_2SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("n", "POSS_2SG", Kind.NOMINAL, After.VOWEL, Harmony.NONE),
        Suffix("sı", "POSS_3SG", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("si", "POSS_3SG", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("su", "POSS_3SG", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("sü", "POSS_3SG", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("ı", "POSS_3SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("i", "POSS_3SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("u", "POSS_3SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("ü", "POSS_3SG", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        // case
        Suffix("nın", "GENITIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("nin", "GENITIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("nun", "GENITIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("nün", "GENITIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("ın", "GENITIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("in", "GENITIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("un", "GENITIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("ün", "GENITIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("yı", "ACCUSATIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("yi", "ACCUSATIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("yu", "ACCUSATIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("yü", "ACCUSATIVE", Kind.NOMINAL, After.VOWEL, Harmony.FOUR),
        Suffix("ı", "ACCUSATIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("i", "ACCUSATIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("u", "ACCUSATIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("ü", "ACCUSATIVE", Kind.NOMINAL, After.CONSONANT, Harmony.FOUR),
        Suffix("ya", "DATIVE", Kind.NOMINAL, After.VOWEL, Harmony.TWO),
        Suffix("ye", "DATIVE", Kind.NOMINAL, After.VOWEL, Harmony.TWO),
        Suffix("a", "DATIVE", Kind.NOMINAL, After.CONSONANT, Harmony.TWO),
        Suffix("e", "DATIVE", Kind.NOMINAL, After.CONSONANT, Harmony.TWO),
        Suffix("da", "LOCATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("de", "LOCATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("ta", "LOCATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("te", "LOCATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("dan", "ABLATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("den", "ABLATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("tan", "ABLATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("ten", "ABLATIVE", Kind.NOMINAL, After.ANY, Harmony.TWO),
        Suffix("yla", "INSTRUMENTAL", Kind.NOMINAL, After.VOWEL, Harmony.TWO),
        Suffix("yle", "INSTRUMENTAL", Kind.NOMINAL, After.VOWEL, Harmony.TWO),
        Suffix("la", "INSTRUMENTAL", Kind.NOMINAL, After.CONSONANT, Harmony.TWO),
        Suffix("le", "INSTRUMENTAL", Kind.NOMINAL, After.CONSONANT, Harmony.TWO),
    )

    private val verbalSuffixes: List<Suffix> = listOf(
        // personal endings (outermost)
        Suffix("sınız", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("siniz", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("sunuz", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("sünüz", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("yız", "PERSONAL_1PL", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("yiz", "PERSONAL_1PL", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("yuz", "PERSONAL_1PL", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("yüz", "PERSONAL_1PL", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("ız", "PERSONAL_1PL", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("iz", "PERSONAL_1PL", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("uz", "PERSONAL_1PL", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("üz", "PERSONAL_1PL", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("nız", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("niz", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("nuz", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("nüz", "PERSONAL_2PL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("sın", "PERSONAL_2SG", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("sin", "PERSONAL_2SG", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("sun", "PERSONAL_2SG", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("sün", "PERSONAL_2SG", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("lar", "PERSONAL_3PL", Kind.VERBAL, After.ANY, Harmony.TWO),
        Suffix("ler", "PERSONAL_3PL", Kind.VERBAL, After.ANY, Harmony.TWO),
        Suffix("ım", "PERSONAL_1SG", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("im", "PERSONAL_1SG", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("um", "PERSONAL_1SG", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("üm", "PERSONAL_1SG", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("yım", "PERSONAL_1SG", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("yim", "PERSONAL_1SG", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("yum", "PERSONAL_1SG", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("yüm", "PERSONAL_1SG", Kind.VERBAL, After.VOWEL, Harmony.FOUR),
        Suffix("n", "PERSONAL_2SG", Kind.VERBAL, After.VOWEL, Harmony.NONE),
        Suffix("k", "PERSONAL_1PL", Kind.VERBAL, After.VOWEL, Harmony.NONE),
        // tense / mood / nominalization
        Suffix("yor", "PROGRESSIVE", Kind.VERBAL, After.VOWEL, Harmony.NONE),
        Suffix("ıyor", "PROGRESSIVE", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("iyor", "PROGRESSIVE", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("uyor", "PROGRESSIVE", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("üyor", "PROGRESSIVE", Kind.VERBAL, After.CONSONANT, Harmony.FOUR),
        Suffix("dı", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("di", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("du", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("dü", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("tı", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("ti", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("tu", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("tü", "PAST", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("mış", "EVIDENTIAL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("miş", "EVIDENTIAL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("muş", "EVIDENTIAL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("müş", "EVIDENTIAL", Kind.VERBAL, After.ANY, Harmony.FOUR),
        Suffix("yecek", "FUTURE", Kind.VERBAL, After.VOWEL, Harmony.TWO),
        Suffix("yacak", "FUTURE", Kind.VERBAL, After.VOWEL, Harmony.TWO),
        Suffix("ecek", "FUTURE", Kind.VERBAL, After.CONSONANT, Harmony.TWO),
        Suffix("acak", "FUTURE", Kind.VERBAL, After.CONSONANT, Harmony.TWO),
        Suffix("mak", "INFINITIVE", Kind.VERBAL, After.ANY, Harmony.TWO),
        Suffix("mek", "INFINITIVE", Kind.VERBAL, After.ANY, Harmony.TWO),
        Suffix("ma", "VERBAL_NOUN", Kind.VERBAL, After.ANY, Harmony.TWO),
        Suffix("me", "VERBAL_NOUN", Kind.VERBAL, After.ANY, Harmony.TWO),
    )

    private val allSuffixes: List<Suffix> = nominalSuffixes + verbalSuffixes

    override fun analyze(surfaceForm: String): MorphAnalysis {
        val word = surfaceForm.trim().lowercase(TURKISH)
        if (!isWordLike(word)) return MorphAnalysis(emptyList(), emptyList(), false)
        analyzeApostrophe(word)?.let { return it }

        val nodes = mutableListOf<Analysis>()
        strip(word, null, emptyList(), 0, 0, nodes, innerFragile = false)
        if (nodes.isEmpty()) return MorphAnalysis(listOf(word), emptyList(), false)

        val sorted = nodes.sortedWith(
            compareBy<Analysis> { it.innerFragile }
                .thenByDescending { it.suffixCount }
                .thenByDescending { it.weight }
                .thenBy { it.priority },
        )
        val stems = buildList {
            if (nodes.all { it.innerFragile }) add(word)
            sorted.mapTo(this) { it.stem }
        }.distinct()
        return MorphAnalysis(stems, sorted.first().tags, stems.size > 1)
    }

    private fun strip(
        word: String,
        chainKind: Kind?,
        tags: List<String>,
        count: Int,
        weight: Int,
        out: MutableList<Analysis>,
        innerFragile: Boolean,
        depth: Int = 0,
    ) {
        if (depth >= MAX_DEPTH) return
        for (suffix in allSuffixes) {
            if (chainKind != null && suffix.kind != chainKind) continue
            if (!word.endsWith(suffix.form)) continue
            val stem = word.dropLast(suffix.form.length)
            if (!isValidStem(stem, suffix.kind)) continue
            if (!afterOk(stem, suffix.after)) continue
            if (!harmonyOk(stem, suffix)) continue
            strip(
                stem, suffix.kind, tags + suffix.tag, count + 1, weight + suffix.form.length,
                out, suffix.form.length == 1, depth + 1,
            )
        }
        if (tags.isNotEmpty()) {
            if (tags.any { it == "ACCUSATIVE" || it.startsWith("POSS") }) {
                devoice(word)?.let { out += Analysis(it, tags, count, weight, 0, innerFragile) }
            }
            out += Analysis(word, tags, count, weight, 1, innerFragile)
        }
    }

    /** Proper-noun suffixes after an apostrophe ("Ankara'da", "İstanbul'a"). */
    private fun analyzeApostrophe(word: String): MorphAnalysis? {
        val index = word.indexOfLast { it == '\'' || it == '\u2019' }
        if (index <= 0 || index == word.length - 1) return null
        val base = word.substring(0, index).trim('\'', '\u2019')
        val tail = word.substring(index + 1)
        if (base.isEmpty() || !isWordLike(base)) return null
        val suffix = allSuffixes.firstOrNull { it.form == tail && harmonyOk(base, it) }
            ?: return MorphAnalysis(listOf(word), emptyList(), false)
        return MorphAnalysis(listOf(base), listOf(suffix.tag), false)
    }

    private fun isValidStem(stem: String, kind: Kind): Boolean {
        val min = if (kind == Kind.NOMINAL) MIN_NOMINAL_STEM else MIN_VERBAL_STEM
        return stem.length >= min && stem.any { it in VOWELS }
    }

    private fun afterOk(stem: String, after: After): Boolean = when (after) {
        After.ANY -> true
        After.VOWEL -> stem.last() in VOWELS
        After.CONSONANT -> Character.isLetter(stem.last()) && stem.last() !in VOWELS
    }

    private fun harmonyOk(stem: String, suffix: Suffix): Boolean {
        if (suffix.harmony == Harmony.NONE) return true
        val stemVowel = stem.lastOrNull { it in VOWELS } ?: return false
        val suffixVowel = suffix.form.firstOrNull { it in VOWELS } ?: return true
        return when (suffix.harmony) {
            Harmony.TWO -> isBack(stemVowel) == isBack(suffixVowel)
            Harmony.FOUR -> isBack(stemVowel) == isBack(suffixVowel) &&
                isRounded(stemVowel) == isRounded(suffixVowel)
            Harmony.NONE -> true
        }
    }

    private fun devoice(stem: String): String? {
        val last = stem.last()
        val replacement = DEVOICING[last] ?: return null
        return stem.dropLast(1) + replacement
    }

    private fun isWordLike(text: String): Boolean {
        if (text.isEmpty()) return false
        return text.all { Character.isLetter(it) || it == '\'' || it == '\u2019' || it == '-' }
    }

    private fun isBack(v: Char): Boolean = v in "aıou"
    private fun isRounded(v: Char): Boolean = v in "oöuü"

    companion object {
        private const val MAX_DEPTH = 6
        private const val MIN_NOMINAL_STEM = 2
        private const val MIN_VERBAL_STEM = 3
        private const val VOWELS = "aeıioöuü"
        private val TURKISH: Locale = Locale.forLanguageTag("tr")
        private val DEVOICING: Map<Char, Char> = mapOf(
            'b' to 'p', 'c' to 'ç', 'd' to 't', 'g' to 'k', 'ğ' to 'k',
        )
    }
}