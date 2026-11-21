package com.lexpira.core.learning.ai

import kotlinx.serialization.Serializable
import java.util.Locale

@Serializable
enum class AiCardAssistTask {
    CLEARER_DEFINITION,
    SIMPLIFY_EXPLANATION,
    CONTEXTUAL_EXAMPLE,
    CLOZE_SUGGESTION,
    MEANING_DIFFERENCE,
    GRAMMAR_NOTE,
    PLAUSIBLE_DISTRACTORS,
    PROPOSE_CARDS_FROM_NOTE,
}

@Serializable
data class AiCardAssistRequest(
    val task: AiCardAssistTask,
    val noteId: String,
    val targetWord: String,
    val lemma: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val currentMeaning: String,
    val sourceSentence: String?,
    val alternativeMeaningToCompare: String? = null,
    val researchNoteExcerpt: String? = null,
    val knownSenseId: String? = null,
)

@Serializable
data class AiCardSuggestionPayload(
    val clearerDefinition: String? = null,
    val simplifiedExplanation: String? = null,
    val exampleSentence: String? = null,
    val exampleTranslation: String? = null,
    val clozeSentence: String? = null,
    val clozeAnswer: String? = null,
    val senseDifferenceExplanation: String? = null,
    val grammarNote: String? = null,
    val distractors: List<String> = emptyList(),
    val proposedCardNotes: List<ProposedCardItem> = emptyList(),
)

@Serializable
data class ProposedCardItem(
    val word: String,
    val meaning: String,
    val exampleSentence: String? = null,
)

data class AiCardSuggestionValidationResult(
    val valid: Boolean,
    val sanitized: AiCardSuggestionPayload?,
    val issues: List<String>,
    val requiresUserConfirmation: Boolean = true,
)

/**
 * Deterministic validation gate for EVREN / AI card suggestions (Section 24).
 *
 * Enforces:
 * - Target word exists and non-empty response for the requested task.
 * - No dangerous markup, HTML tags, `<script>`, or `javascript:` URIs.
 * - No prompt-injection execution artifacts.
 * - Cloze suggestions contain a valid non-empty answer and cloze marker.
 * - Distractors contain no duplicates and do not duplicate the target word/meaning.
 * - No invented dictionary sense IDs or fake PDF anchors (payload schema has no anchor/senseId write fields).
 * - Always requires explicit user approval before persisting.
 */
object AiCardSuggestionValidator {

    private val dangerousMarkupRegex = Regex(
        "(<\\s*/?\\s*(script|iframe|object|embed|style|img|svg|a|html|body)\\b|javascript:|on\\w+\\s*=)",
        RegexOption.IGNORE_CASE,
    )
    private val promptInjectionRegex = Regex(
        "(ignore\\s+(all\\s+)?previous\\s+instructions|system\\s+prompt|jailbreak|<\\|im_start\\|>)",
        RegexOption.IGNORE_CASE,
    )
    private val controlCharRegex = Regex("[\\u0000-\\u0008\\u000B\\u000C\\u000E-\\u001F]")

    fun validate(
        request: AiCardAssistRequest,
        raw: AiCardSuggestionPayload,
    ): AiCardSuggestionValidationResult {
        val issues = mutableListOf<String>()
        if (request.targetWord.isBlank()) {
            return AiCardSuggestionValidationResult(false, null, listOf("Target word is missing."))
        }

        val allStrings = buildList {
            raw.clearerDefinition?.let(::add)
            raw.simplifiedExplanation?.let(::add)
            raw.exampleSentence?.let(::add)
            raw.exampleTranslation?.let(::add)
            raw.clozeSentence?.let(::add)
            raw.clozeAnswer?.let(::add)
            raw.senseDifferenceExplanation?.let(::add)
            raw.grammarNote?.let(::add)
            addAll(raw.distractors)
            raw.proposedCardNotes.forEach {
                add(it.word)
                add(it.meaning)
                it.exampleSentence?.let(::add)
            }
        }

        for (text in allStrings) {
            if (dangerousMarkupRegex.containsMatchIn(text)) {
                issues += "Suggestion contained unsafe HTML/script markup and was rejected."
            }
            if (promptInjectionRegex.containsMatchIn(text)) {
                issues += "Suggestion contained suspected prompt-injection output and was rejected."
            }
            if (controlCharRegex.containsMatchIn(text)) {
                issues += "Suggestion contained invalid control characters."
            }
        }
        if (issues.isNotEmpty()) {
            return AiCardSuggestionValidationResult(false, null, issues.distinct())
        }

        val cleanDistractors = raw.distractors
            .map { it.trim().take(120) }
            .filter { candidate ->
                candidate.isNotEmpty() &&
                    !candidate.equals(request.targetWord.trim(), ignoreCase = true) &&
                    !candidate.equals(request.currentMeaning.trim(), ignoreCase = true)
            }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(5)

        val cleanClozeAnswer = raw.clozeAnswer?.trim()?.take(120)?.takeIf { it.isNotEmpty() }
        val cleanClozeSentence = raw.clozeSentence?.trim()?.take(600)?.takeIf { it.isNotEmpty() }
        if (request.task == AiCardAssistTask.CLOZE_SUGGESTION) {
            if (cleanClozeSentence == null || cleanClozeAnswer == null) {
                issues += "Cloze suggestion must include both a cloze sentence and a valid answer."
            } else if (!cleanClozeSentence.contains("[...]") && !cleanClozeSentence.contains("{{c1::")) {
                issues += "Cloze sentence must contain a '[...]' or '{{c1::...}}' blank."
            }
        }

        if (request.task == AiCardAssistTask.CONTEXTUAL_EXAMPLE) {
            val ex = raw.exampleSentence?.trim().orEmpty()
            if (ex.isBlank()) {
                issues += "Example sentence is empty."
            } else {
                val containsTarget = ex.contains(request.targetWord.trim(), ignoreCase = true) ||
                    ex.contains(request.lemma.trim(), ignoreCase = true)
                if (!containsTarget) {
                    issues += "Generated example does not appear to contain '${request.targetWord}' or '${request.lemma}'."
                }
            }
        }

        if (request.task == AiCardAssistTask.PLAUSIBLE_DISTRACTORS && cleanDistractors.isEmpty()) {
            issues += "No valid non-duplicate distractors were produced."
        }

        if (request.task == AiCardAssistTask.CLEARER_DEFINITION && raw.clearerDefinition.isNullOrBlank()) {
            issues += "Clearer definition is empty."
        }

        if (request.task == AiCardAssistTask.SIMPLIFY_EXPLANATION && raw.simplifiedExplanation.isNullOrBlank()) {
            issues += "Simplified explanation is empty."
        }

        if (request.task == AiCardAssistTask.MEANING_DIFFERENCE && raw.senseDifferenceExplanation.isNullOrBlank()) {
            issues += "Sense difference explanation is empty."
        }

        if (request.task == AiCardAssistTask.GRAMMAR_NOTE && raw.grammarNote.isNullOrBlank()) {
            issues += "Grammar note is empty."
        }

        val cleanProposed = raw.proposedCardNotes
            .map {
                ProposedCardItem(
                    word = it.word.trim().take(120),
                    meaning = it.meaning.trim().take(300),
                    exampleSentence = it.exampleSentence?.trim()?.take(400)?.takeIf { s -> s.isNotEmpty() },
                )
            }
            .filter { it.word.isNotEmpty() && it.meaning.isNotEmpty() }
            .distinctBy { "${it.word.lowercase(Locale.ROOT)}|${it.meaning.lowercase(Locale.ROOT)}" }
            .take(8)

        if (request.task == AiCardAssistTask.PROPOSE_CARDS_FROM_NOTE && cleanProposed.isEmpty()) {
            issues += "No valid study cards were proposed."
        }

        val sanitized = AiCardSuggestionPayload(
            clearerDefinition = raw.clearerDefinition?.trim()?.take(400)?.takeIf { it.isNotEmpty() },
            simplifiedExplanation = raw.simplifiedExplanation?.trim()?.take(600)?.takeIf { it.isNotEmpty() },
            exampleSentence = raw.exampleSentence?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
            exampleTranslation = raw.exampleTranslation?.trim()?.take(500)?.takeIf { it.isNotEmpty() },
            clozeSentence = cleanClozeSentence,
            clozeAnswer = cleanClozeAnswer,
            senseDifferenceExplanation = raw.senseDifferenceExplanation?.trim()?.take(800)?.takeIf { it.isNotEmpty() },
            grammarNote = raw.grammarNote?.trim()?.take(600)?.takeIf { it.isNotEmpty() },
            distractors = cleanDistractors,
            proposedCardNotes = cleanProposed,
        )

        return AiCardSuggestionValidationResult(
            valid = issues.isEmpty(),
            sanitized = if (issues.isEmpty()) sanitized else null,
            issues = issues,
            requiresUserConfirmation = true,
        )
    }
}
