package com.lexpira.core.learning.templates

import com.lexpira.core.learning.domain.NoteExtractionSource
import java.text.Normalizer
import java.util.Locale

/**
 * Span-aware Cloze Deletion Engine (Section 16).
 *
 * Guarantees:
 * - Never performs naive substring replacement (`"run"` is NEVER stripped out of `"runtime"`).
 * - Uses exact character offsets when known, or verified word-boundary / multiword / inflected matching.
 * - Handles Unicode, Turkish casing (`İ`/`i`, `I`/`ı`), punctuation, and case sensitivity.
 * - Detects multiple-occurrence ambiguity and returns [ClozeResolution.Ambiguous] so the caller
 *   requires explicit user confirmation instead of guessing.
 * - Preserves OCR uncertainty metadata when the source passage came from OCR.
 */

data class ClozeSpan(
    val startIndex: Int,
    val endIndex: Int,
    val matchedText: String,
) {
    init {
        require(startIndex >= 0 && endIndex > startIndex) { "Invalid cloze span [$startIndex, $endIndex)" }
    }
}

sealed interface ClozeResolution {
    data class Resolved(
        val span: ClozeSpan,
        val promptSentence: String,
        val ankiClozeSentence: String,
        val answerText: String,
        val alternativeAcceptedAnswers: List<String>,
        val ocrUncertain: Boolean,
    ) : ClozeResolution

    data class Ambiguous(
        val sentence: String,
        val candidateSpans: List<ClozeSpan>,
        val reason: String,
    ) : ClozeResolution

    data class Unavailable(
        val reason: String,
    ) : ClozeResolution
}

object ClozeEngine {

    const val PLACEHOLDER = "[...]"

    /**
     * Resolves a cloze deletion over [sourceSentence].
     *
     * Priority:
     * 1. Explicit [explicitStartOffset]/[explicitEndOffset] when valid.
     * 2. Exact word-boundary match of [surfaceForm] (including multiword phrases).
     * 3. Case-insensitive locale-aware word-boundary match of [surfaceForm].
     * 4. Locale-aware word-boundary match of [lemma] or inflected prefix/word-boundary form.
     *
     * If more than one non-overlapping match exists without an explicit offset, returns
     * [ClozeResolution.Ambiguous] with all candidate spans for user selection.
     */
    fun generate(
        sourceSentence: String,
        surfaceForm: String,
        lemma: String,
        language: String,
        extractionMethod: NoteExtractionSource = NoteExtractionSource.EMBEDDED_PDF_TEXT,
        explicitStartOffset: Int? = null,
        explicitEndOffset: Int? = null,
        extraAcceptedAnswers: List<String> = emptyList(),
    ): ClozeResolution {
        val sentence = sourceSentence.trim()
        val targetSurface = surfaceForm.trim()
        val targetLemma = lemma.trim()
        val ocrUncertain = extractionMethod == NoteExtractionSource.OCR_TEXT

        if (sentence.isBlank() || targetSurface.isBlank()) {
            return ClozeResolution.Unavailable("Source sentence or target word is empty.")
        }
        if (sentence.equals(targetSurface, ignoreCase = true)) {
            return ClozeResolution.Unavailable("Source sentence contains only the target word without context.")
        }

        // 1. Explicit verified offset
        if (explicitStartOffset != null && explicitEndOffset != null) {
            if (explicitStartOffset in 0 until explicitEndOffset && explicitEndOffset <= sentence.length) {
                val matched = sentence.substring(explicitStartOffset, explicitEndOffset)
                if (matched.isNotBlank()) {
                    val span = ClozeSpan(explicitStartOffset, explicitEndOffset, matched)
                    return buildResolved(sentence, span, targetSurface, targetLemma, extraAcceptedAnswers, ocrUncertain)
                }
            }
            return ClozeResolution.Unavailable("Explicit cloze span [$explicitStartOffset, $explicitEndOffset) is out of bounds.")
        }

        val locale = localeFor(language)

        // 2. Exact case-sensitive word-boundary matches of surfaceForm
        val exactSurfaceSpans = findWordBoundaryMatches(sentence, targetSurface, ignoreCase = false, locale = locale)
        if (exactSurfaceSpans.size == 1) {
            return buildResolved(sentence, exactSurfaceSpans.first(), targetSurface, targetLemma, extraAcceptedAnswers, ocrUncertain)
        }
        if (exactSurfaceSpans.size > 1) {
            return ClozeResolution.Ambiguous(
                sentence = sentence,
                candidateSpans = exactSurfaceSpans,
                reason = "Target expression appears ${exactSurfaceSpans.size} times in the sentence; select the intended occurrence.",
            )
        }

        // 3. Case-insensitive locale-aware word-boundary matches of surfaceForm
        val ciSurfaceSpans = findWordBoundaryMatches(sentence, targetSurface, ignoreCase = true, locale = locale)
        if (ciSurfaceSpans.size == 1) {
            return buildResolved(sentence, ciSurfaceSpans.first(), targetSurface, targetLemma, extraAcceptedAnswers, ocrUncertain)
        }
        if (ciSurfaceSpans.size > 1) {
            return ClozeResolution.Ambiguous(
                sentence = sentence,
                candidateSpans = ciSurfaceSpans,
                reason = "Target expression appears ${ciSurfaceSpans.size} times in the sentence; select the intended occurrence.",
            )
        }

        // 4. Case-insensitive word-boundary match of lemma (when surface form differs)
        if (targetLemma.isNotBlank() && !targetLemma.equals(targetSurface, ignoreCase = true)) {
            val lemmaSpans = findWordBoundaryMatches(sentence, targetLemma, ignoreCase = true, locale = locale)
            if (lemmaSpans.size == 1) {
                return buildResolved(sentence, lemmaSpans.first(), targetSurface, targetLemma, extraAcceptedAnswers, ocrUncertain)
            }
            if (lemmaSpans.size > 1) {
                return ClozeResolution.Ambiguous(
                    sentence = sentence,
                    candidateSpans = lemmaSpans,
                    reason = "Lemma appears ${lemmaSpans.size} times in the sentence; select the intended occurrence.",
                )
            }
        }

        // 5. Inflected single-word match (e.g., lemma "retain" matching "retaining"/"retained",
        //    but strictly at word boundaries and never matching unrelated compounds like "run" in "runtime").
        if (!targetLemma.contains(' ') && targetLemma.length >= 3) {
            val inflectedSpans = findInflectedMatches(sentence, targetLemma, language, locale)
            if (inflectedSpans.size == 1) {
                return buildResolved(sentence, inflectedSpans.first(), targetSurface, targetLemma, extraAcceptedAnswers, ocrUncertain)
            }
            if (inflectedSpans.size > 1) {
                return ClozeResolution.Ambiguous(
                    sentence = sentence,
                    candidateSpans = inflectedSpans,
                    reason = "Multiple inflected forms match '$targetLemma'; select the intended occurrence.",
                )
            }
        }

        return ClozeResolution.Unavailable(
            "Target expression '$targetSurface' could not be matched cleanly at word boundaries in the source sentence.",
        )
    }

    /** Renders a cloze prompt string from a previously stored or manually edited span. */
    fun renderPrompt(sentence: String, startOffset: Int, endOffset: Int, placeholder: String = PLACEHOLDER): String {
        val safeStart = startOffset.coerceIn(0, sentence.length)
        val safeEnd = endOffset.coerceIn(safeStart, sentence.length)
        return sentence.substring(0, safeStart) + placeholder + sentence.substring(safeEnd)
    }

    /** Renders Anki standard `{{c1::answer}}` syntax (with optional hint `{{c1::answer::hint}}`). */
    fun renderAnkiCloze(
        sentence: String,
        startOffset: Int,
        endOffset: Int,
        hint: String? = null,
    ): String {
        val safeStart = startOffset.coerceIn(0, sentence.length)
        val safeEnd = endOffset.coerceIn(safeStart, sentence.length)
        val answer = sentence.substring(safeStart, safeEnd)
            .replace("}}", "} }")
            .replace("::", ": :")
        val cleanHint = hint?.trim()?.takeIf { it.isNotEmpty() }
            ?.replace("}}", "} }")
            ?.replace("::", ": :")
        val clozeTag = if (cleanHint != null) "{{c1::$answer::$cleanHint}}" else "{{c1::$answer}}"
        return sentence.substring(0, safeStart) + clozeTag + sentence.substring(safeEnd)
    }

    private fun buildResolved(
        sentence: String,
        span: ClozeSpan,
        surfaceForm: String,
        lemma: String,
        extraAcceptedAnswers: List<String>,
        ocrUncertain: Boolean,
    ): ClozeResolution.Resolved {
        val alternatives = buildList {
            add(span.matchedText)
            if (surfaceForm.isNotBlank()) add(surfaceForm)
            if (lemma.isNotBlank()) add(lemma)
            addAll(extraAcceptedAnswers)
        }.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase(Locale.ROOT) }

        return ClozeResolution.Resolved(
            span = span,
            promptSentence = renderPrompt(sentence, span.startIndex, span.endIndex),
            ankiClozeSentence = renderAnkiCloze(sentence, span.startIndex, span.endIndex),
            answerText = span.matchedText,
            alternativeAcceptedAnswers = alternatives,
            ocrUncertain = ocrUncertain,
        )
    }

    private fun findWordBoundaryMatches(
        sentence: String,
        target: String,
        ignoreCase: Boolean,
        locale: Locale,
    ): List<ClozeSpan> {
        if (target.isEmpty()) return emptyList()
        val normSentence = Normalizer.normalize(sentence, Normalizer.Form.NFC)
        val normTarget = Normalizer.normalize(target, Normalizer.Form.NFC)
        val searchHaystack = if (ignoreCase) normSentence.lowercase(locale) else normSentence
        val searchNeedle = if (ignoreCase) normTarget.lowercase(locale) else normTarget

        // Ensure index mapping stays exact when Unicode lowercasing preserves length;
        // fall back to token-by-token matching if casing changes string length (e.g. Turkish İ).
        if (searchHaystack.length != sentence.length) {
            return findTokenizedPhraseMatches(sentence, target, ignoreCase, locale)
        }

        val matches = mutableListOf<ClozeSpan>()
        var index = 0
        while (index <= searchHaystack.length - searchNeedle.length) {
            val found = searchHaystack.indexOf(searchNeedle, startIndex = index)
            if (found < 0) break
            val end = found + searchNeedle.length
            val leftOk = found == 0 || !isWordChar(sentence[found - 1])
            val rightOk = end == sentence.length || !isWordChar(sentence[end])
            if (leftOk && rightOk) {
                matches += ClozeSpan(found, end, sentence.substring(found, end))
                index = end
            } else {
                index = found + 1
            }
        }
        return matches
    }

    private fun findTokenizedPhraseMatches(
        sentence: String,
        target: String,
        ignoreCase: Boolean,
        locale: Locale,
    ): List<ClozeSpan> {
        val wordRegex = Regex("[\\p{L}\\p{Nd}]+(?:['’-][\\p{L}\\p{Nd}]+)*")
        val targetTokens = wordRegex.findAll(target).map {
            if (ignoreCase) it.value.lowercase(locale) else it.value
        }.toList()
        if (targetTokens.isEmpty()) return emptyList()

        val sentenceTokens = wordRegex.findAll(sentence).toList()
        val matches = mutableListOf<ClozeSpan>()
        var i = 0
        while (i <= sentenceTokens.size - targetTokens.size) {
            var allMatch = true
            for (j in targetTokens.indices) {
                val candidateVal = sentenceTokens[i + j].value
                val normalized = if (ignoreCase) candidateVal.lowercase(locale) else candidateVal
                if (normalized != targetTokens[j]) {
                    allMatch = false
                    break
                }
            }
            if (allMatch) {
                val start = sentenceTokens[i].range.first
                val end = sentenceTokens[i + targetTokens.size - 1].range.last + 1
                matches += ClozeSpan(start, end, sentence.substring(start, end))
                i += targetTokens.size
            } else {
                i++
            }
        }
        return matches
    }

    private fun findInflectedMatches(
        sentence: String,
        lemma: String,
        language: String,
        locale: Locale,
    ): List<ClozeSpan> {
        val lowerLemma = lemma.lowercase(locale)
        val allowedForms = buildInflectedFormSet(lowerLemma, language)
        val wordRegex = Regex("[\\p{L}]+")
        val matches = mutableListOf<ClozeSpan>()
        for (token in wordRegex.findAll(sentence)) {
            val lowerTok = token.value.lowercase(locale)
            if (lowerTok in allowedForms) {
                matches += ClozeSpan(token.range.first, token.range.last + 1, token.value)
            } else if (language.lowercase(Locale.ROOT).startsWith("tr") &&
                lowerLemma.length >= 4 &&
                lowerTok.startsWith(lowerLemma) &&
                lowerTok.length <= lowerLemma.length + 6
            ) {
                // Agglutinative Turkish suffixation on stems >= 4 chars.
                matches += ClozeSpan(token.range.first, token.range.last + 1, token.value)
            }
        }
        return matches
    }

    private fun buildInflectedFormSet(lowerLemma: String, language: String): Set<String> {
        val forms = mutableSetOf(lowerLemma)
        if (!language.lowercase(Locale.ROOT).startsWith("en")) return forms
        forms += "${lowerLemma}s"
        forms += "${lowerLemma}es"
        forms += "${lowerLemma}ed"
        forms += "${lowerLemma}d"
        forms += "${lowerLemma}ing"
        forms += "${lowerLemma}er"
        forms += "${lowerLemma}est"
        if (lowerLemma.endsWith("e") && lowerLemma.length > 2) {
            val stem = lowerLemma.dropLast(1)
            forms += "${stem}ing"
            forms += "${stem}ed"
            forms += "${stem}er"
            forms += "${stem}est"
        }
        if (lowerLemma.endsWith("y") && lowerLemma.length > 2) {
            val stem = lowerLemma.dropLast(1)
            forms += "${stem}ies"
            forms += "${stem}ied"
            forms += "${stem}ier"
            forms += "${stem}iest"
        }
        // Double final consonant for short CVC words like "stop" -> "stopped"/"stopping"
        val last = lowerLemma.last()
        if (lowerLemma.length >= 3 && last !in setOf('a', 'e', 'i', 'o', 'u', 'w', 'x', 'y')) {
            forms += "$lowerLemma${last}ed"
            forms += "$lowerLemma${last}ing"
            forms += "$lowerLemma${last}er"
        }
        return forms
    }

    private fun isWordChar(c: Char): Boolean = c.isLetterOrDigit() || c == '_'

    private fun localeFor(language: String): Locale = when (language.lowercase(Locale.ROOT).substringBefore('-')) {
        "tr" -> Locale.forLanguageTag("tr-TR")
        else -> Locale.ENGLISH
    }

    // ---- Phase 6: Multi-Cloze Passage Engine (`{{c1::answer}}`, `{{c2::answer::hint}}`) ----

    private val MULTI_CLOZE_REGEX = Regex("""\{\{c(\d+)::((?:(?!::|\}\}).)+)(?:::((?:(?!\}\}).)*))?\}\}""")

    data class MultiClozeDeletion(
        val index: Int,
        val answer: String,
        val hint: String?,
        val range: IntRange,
    )

    data class RenderedMultiCloze(
        val clozeIndex: Int,
        val frontPrompt: String,
        val backFullPassage: String,
        val answers: List<String>,
        val hints: List<String>,
    )

    /** Extracts all `{{cN::answer}}` / `{{cN::answer::hint}}` deletions in document order. */
    fun parseMultiCloze(passage: String): List<MultiClozeDeletion> =
        MULTI_CLOZE_REGEX.findAll(passage).mapNotNull { match ->
            val idx = match.groupValues[1].toIntOrNull()?.takeIf { it >= 1 } ?: return@mapNotNull null
            val answer = match.groupValues[2].trim()
            if (answer.isEmpty()) return@mapNotNull null
            val hint = match.groupValues.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
            MultiClozeDeletion(
                index = idx,
                answer = answer,
                hint = hint,
                range = match.range,
            )
        }.toList()

    /** Distinct 1-based cloze indices sorted ascending (each index yields one sibling FSRS card). */
    fun distinctMultiClozeIndices(passage: String): List<Int> =
        parseMultiCloze(passage).map { it.index }.distinct().sorted()

    /**
     * Renders front & back for [activeIndex] in a multi-cloze passage:
     * - Deletions with `index == activeIndex` become `[hint]` or `[...]` on the front,
     *   and are highlighted on the back.
     * - Deletions with `index != activeIndex` are shown as plain answer text on both faces.
     */
    fun renderMultiCloze(passage: String, activeIndex: Int): RenderedMultiCloze {
        val deletions = parseMultiCloze(passage)
        val activeAnswers = mutableListOf<String>()
        val activeHints = mutableListOf<String>()

        val front = MULTI_CLOZE_REGEX.replace(passage) { match ->
            val idx = match.groupValues[1].toIntOrNull()
            val answer = match.groupValues[2].trim()
            val hint = match.groupValues.getOrNull(3)?.trim()?.takeIf { it.isNotEmpty() }
            if (idx == activeIndex) {
                activeAnswers += answer
                if (hint != null) activeHints += hint
                if (hint != null) "[$hint]" else PLACEHOLDER
            } else {
                answer
            }
        }

        val back = MULTI_CLOZE_REGEX.replace(passage) { match ->
            val idx = match.groupValues[1].toIntOrNull()
            val answer = match.groupValues[2].trim()
            if (idx == activeIndex) "[$answer]" else answer
        }

        return RenderedMultiCloze(
            clozeIndex = activeIndex,
            frontPrompt = front,
            backFullPassage = back,
            answers = activeAnswers.ifEmpty { deletions.filter { it.index == activeIndex }.map { it.answer } },
            hints = activeHints,
        )
    }

    /** Strips all `{{cN::answer::hint}}` markup to recover plain readable passage text. */
    fun stripMultiClozeMarkup(passage: String): String =
        MULTI_CLOZE_REGEX.replace(passage) { match -> match.groupValues[2].trim() }
}
