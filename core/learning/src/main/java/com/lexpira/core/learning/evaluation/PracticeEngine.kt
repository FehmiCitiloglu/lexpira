package com.lexpira.core.learning.evaluation

import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.learning.domain.AnswerMatchKind
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.PracticeAttempt
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.scheduler.StudyDayClock
import com.lexpira.core.learning.templates.ClozeEngine
import com.lexpira.core.learning.templates.ClozeResolution
import java.util.Locale
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton
import kotlin.random.Random

/**
 * Non-FSRS Practice & Quiz Engine (Section 21).
 *
 * Strictly isolated from FSRS scheduling:
 * - Persists attempts ONLY to `practice_attempts`.
 * - NEVER mutates `card_scheduling_states` or appends `review_events`.
 * - Builds credible multiple-choice distractors from real saved vocabulary, avoiding
 *   duplicate correct answers, known synonyms of the target sense, or obvious POS mismatches.
 * - Produces post-answer explanations grounded strictly in saved note data (never fabricated).
 */

data class PracticeChoice(
    val id: String,
    val label: String,
    val isCorrect: Boolean,
)

data class PracticeQuestion(
    val id: String,
    val mode: PracticeMode,
    val note: LearningNote,
    val promptTitle: String,
    val promptBody: String,
    val contextSentence: String? = null,
    val expectedAnswer: String,
    val acceptedAlternatives: List<String> = emptyList(),
    val choices: List<PracticeChoice> = emptyList(),
    val explanation: String,
    val requiresAudio: Boolean = false,
    val requiresHandwriting: Boolean = false,
)

@Singleton
class PracticeEngine @Inject constructor(
    private val db: LexpiraDatabase,
    private val evaluator: AnswerEvaluationEngine,
    private val clock: StudyDayClock,
) {

    fun generateQuestions(
        mode: PracticeMode,
        notes: List<LearningNote>,
        maxQuestions: Int = 10,
        random: Random = Random.Default,
    ): List<PracticeQuestion> {
        if (notes.isEmpty()) return emptyList()
        val shuffled = notes.shuffled(random)
        val questions = mutableListOf<PracticeQuestion>()

        for (note in shuffled) {
            if (questions.size >= maxQuestions) break
            val q = buildQuestion(mode, note, notes, random) ?: continue
            questions += q
        }
        return questions
    }

    fun evaluateTypedResponse(
        question: PracticeQuestion,
        userResponse: String,
    ): AnswerEvaluationResult {
        val evalLang = when (question.mode) {
            PracticeMode.MEANING_SELECTION -> question.note.targetLanguage
            else -> question.note.sourceLanguage
        }
        return evaluator.evaluate(
            userInput = userResponse,
            primaryExpected = question.expectedAnswer,
            acceptedAlternatives = question.acceptedAlternatives,
            language = evalLang,
        )
    }

    /**
     * Records a practice attempt strictly in `practice_attempts` — NEVER touches FSRS state.
     */
    suspend fun recordAttempt(
        question: PracticeQuestion,
        userResponse: String?,
        matchKind: AnswerMatchKind,
        userAcceptedCorrect: Boolean?,
        durationMs: Long? = null,
        cardId: String? = null,
    ): PracticeAttempt {
        val attempt = PracticeAttempt(
            id = UUID.randomUUID().toString(),
            cardId = cardId,
            learningNoteId = question.note.id,
            mode = question.mode,
            userResponse = userResponse,
            expectedAnswer = question.expectedAnswer,
            evaluatorMatch = matchKind,
            userAcceptedCorrect = userAcceptedCorrect,
            durationMs = durationMs?.coerceAtLeast(0L),
            attemptedAt = clock.nowMillis(),
        )
        db.practiceAttemptDao().upsert(LearningEntityMappers.toEntity(attempt))
        return attempt
    }

    private fun buildQuestion(
        mode: PracticeMode,
        note: LearningNote,
        pool: List<LearningNote>,
        random: Random,
    ): PracticeQuestion? = when (mode) {
        PracticeMode.CONTEXT_COMPLETION -> {
            val cloze = ClozeEngine.generate(
                sourceSentence = note.sourceSentence,
                surfaceForm = note.surfaceForm,
                lemma = note.lemma,
                language = note.sourceLanguage,
                extractionMethod = note.extractionMethod,
            )
            if (cloze !is ClozeResolution.Resolved) null
            else {
                val distractors = selectWordDistractors(note, pool, count = 3, random = random)
                val choices = if (distractors.size >= 2) {
                    (listOf(PracticeChoice("correct", cloze.answerText, true)) +
                        distractors.mapIndexed { idx, d -> PracticeChoice("d-$idx", d, false) }).shuffled(random)
                } else {
                    emptyList()
                }
                PracticeQuestion(
                    id = "prac-${note.id}-cloze",
                    mode = mode,
                    note = note,
                    promptTitle = "Complete the passage",
                    promptBody = cloze.promptSentence,
                    contextSentence = "Contextual meaning: ${note.contextualMeaning}",
                    expectedAnswer = cloze.answerText,
                    acceptedAlternatives = cloze.alternativeAcceptedAnswers,
                    choices = choices,
                    explanation = buildVerifiedExplanation(note),
                )
            }
        }

        PracticeMode.MEANING_SELECTION -> {
            val distractors = selectMeaningDistractors(note, pool, count = 3, random = random)
            if (distractors.isEmpty()) null
            else {
                val choices = (listOf(PracticeChoice("correct", note.contextualMeaning, true)) +
                    distractors.mapIndexed { idx, d -> PracticeChoice("d-$idx", d, false) }).shuffled(random)
                PracticeQuestion(
                    id = "prac-${note.id}-meaning",
                    mode = mode,
                    note = note,
                    promptTitle = "Choose the contextual meaning of '${note.surfaceForm}'",
                    promptBody = note.surfaceForm,
                    contextSentence = note.sourceSentence.takeIf { it.isNotBlank() && it != note.surfaceForm },
                    expectedAnswer = note.contextualMeaning,
                    choices = choices,
                    explanation = buildVerifiedExplanation(note),
                )
            }
        }

        PracticeMode.REVERSE_TRANSLATION -> {
            if (note.contextualMeaning.equals(note.surfaceForm, ignoreCase = true)) null
            else PracticeQuestion(
                id = "prac-${note.id}-reverse",
                mode = mode,
                note = note,
                promptTitle = "Recall the ${note.sourceLanguage.uppercase(Locale.ROOT)} expression",
                promptBody = note.contextualMeaning,
                contextSentence = note.translatedSentence,
                expectedAnswer = note.surfaceForm,
                acceptedAlternatives = listOf(note.surfaceForm, note.lemma).distinct(),
                explanation = buildVerifiedExplanation(note),
            )
        }

        PracticeMode.SYNONYM_SELECTION -> {
            val validSyn = note.synonyms.firstOrNull {
                it.isNotBlank() && !it.equals(note.surfaceForm, ignoreCase = true)
            } ?: return null
            val distractors = selectSynonymDistractors(note, validSyn, pool, count = 3, random = random)
            if (distractors.isEmpty()) null
            else {
                val choices = (listOf(PracticeChoice("correct", validSyn, true)) +
                    distractors.mapIndexed { idx, d -> PracticeChoice("d-$idx", d, false) }).shuffled(random)
                PracticeQuestion(
                    id = "prac-${note.id}-syn",
                    mode = mode,
                    note = note,
                    promptTitle = "Select a sense-specific synonym for '${note.surfaceForm}'",
                    promptBody = "${note.surfaceForm} — ${note.contextualMeaning}",
                    contextSentence = note.sourceSentence.takeIf { it != note.surfaceForm },
                    expectedAnswer = validSyn,
                    acceptedAlternatives = note.synonyms,
                    choices = choices,
                    explanation = buildVerifiedExplanation(note),
                )
            }
        }

        PracticeMode.LISTENING_CHALLENGE -> {
            PracticeQuestion(
                id = "prac-${note.id}-listen",
                mode = mode,
                note = note,
                promptTitle = "Listening Challenge",
                promptBody = "Listen to the spoken word and type what you hear.",
                contextSentence = note.translatedSentence,
                expectedAnswer = note.surfaceForm,
                acceptedAlternatives = listOf(note.surfaceForm, note.lemma).distinct(),
                explanation = buildVerifiedExplanation(note),
                requiresAudio = true,
            )
        }

        PracticeMode.HANDWRITTEN_RECALL -> {
            PracticeQuestion(
                id = "prac-${note.id}-handwrite",
                mode = mode,
                note = note,
                promptTitle = "Handwritten Recall (S Pen)",
                promptBody = "Write the meaning of '${note.surfaceForm}' in context.",
                contextSentence = note.sourceSentence.takeIf { it != note.surfaceForm },
                expectedAnswer = note.contextualMeaning,
                acceptedAlternatives = note.alternativeMeanings,
                explanation = buildVerifiedExplanation(note),
                requiresHandwriting = true,
            )
        }
    }

    private fun selectMeaningDistractors(
        target: LearningNote,
        pool: List<LearningNote>,
        count: Int,
        random: Random,
    ): List<String> {
        val forbidden = buildSet {
            add(target.contextualMeaning.trim().lowercase(Locale.ROOT))
            target.synonyms.forEach { add(it.trim().lowercase(Locale.ROOT)) }
        }
        val candidates = mutableListOf<String>()

        // Prefer other senses of the same word first (high-value disambiguation distractors).
        target.alternativeMeanings.forEach { alt ->
            val key = alt.trim().lowercase(Locale.ROOT)
            if (alt.isNotBlank() && key !in forbidden) candidates += alt.trim()
        }

        // Next prefer same language pair and same POS when available.
        val samePos = pool.filter {
            it.id != target.id &&
                it.targetLanguage.equals(target.targetLanguage, ignoreCase = true) &&
                (target.partOfSpeech == null || it.partOfSpeech == target.partOfSpeech)
        }.shuffled(random)
        val fallback = pool.filter {
            it.id != target.id &&
                it.targetLanguage.equals(target.targetLanguage, ignoreCase = true)
        }.shuffled(random)

        for (other in samePos + fallback) {
            val meaning = other.contextualMeaning.trim()
            val key = meaning.lowercase(Locale.ROOT)
            if (meaning.isNotEmpty() && key !in forbidden && candidates.none { it.equals(meaning, ignoreCase = true) }) {
                candidates += meaning
            }
            if (candidates.size >= count) break
        }
        return candidates.take(count)
    }

    private fun selectWordDistractors(
        target: LearningNote,
        pool: List<LearningNote>,
        count: Int,
        random: Random,
    ): List<String> {
        val forbidden = buildSet {
            add(target.surfaceForm.trim().lowercase(Locale.ROOT))
            add(target.lemma.trim().lowercase(Locale.ROOT))
            target.synonyms.forEach { add(it.trim().lowercase(Locale.ROOT)) }
        }
        val samePos = pool.filter {
            it.id != target.id &&
                it.sourceLanguage.equals(target.sourceLanguage, ignoreCase = true) &&
                (target.partOfSpeech == null || it.partOfSpeech == target.partOfSpeech)
        }.shuffled(random)
        val fallback = pool.filter {
            it.id != target.id &&
                it.sourceLanguage.equals(target.sourceLanguage, ignoreCase = true)
        }.shuffled(random)

        val result = mutableListOf<String>()
        for (other in samePos + fallback) {
            val candidate = other.surfaceForm.trim()
            val key = candidate.lowercase(Locale.ROOT)
            if (candidate.isNotEmpty() && key !in forbidden && result.none { it.equals(candidate, ignoreCase = true) }) {
                result += candidate
            }
            if (result.size >= count) break
        }
        return result
    }

    private fun selectSynonymDistractors(
        target: LearningNote,
        correctSynonym: String,
        pool: List<LearningNote>,
        count: Int,
        random: Random,
    ): List<String> {
        val forbidden = buildSet {
            add(target.surfaceForm.trim().lowercase(Locale.ROOT))
            add(target.lemma.trim().lowercase(Locale.ROOT))
            add(correctSynonym.trim().lowercase(Locale.ROOT))
            target.synonyms.forEach { add(it.trim().lowercase(Locale.ROOT)) }
        }
        return pool
            .filter {
                it.id != target.id &&
                    it.sourceLanguage.equals(target.sourceLanguage, ignoreCase = true) &&
                    !it.contextualMeaning.equals(target.contextualMeaning, ignoreCase = true)
            }
            .shuffled(random)
            .map { it.lemma.trim() }
            .filter { it.isNotEmpty() && it.lowercase(Locale.ROOT) !in forbidden }
            .distinctBy { it.lowercase(Locale.ROOT) }
            .take(count)
    }

    private fun buildVerifiedExplanation(note: LearningNote): String = buildString {
        append("${note.surfaceForm}: ${note.contextualMeaning}")
        if (note.sourceSentence.isNotBlank() && note.sourceSentence != note.surfaceForm) {
            append("\nSource: \"${note.sourceSentence}\"")
        }
        note.translatedSentence?.takeIf { it.isNotBlank() }?.let {
            append("\nTranslation: $it")
        }
        note.documentTitleSnapshot?.takeIf { it.isNotBlank() }?.let {
            append("\nDocument: $it (p. ${note.pageIndex + 1})")
        }
    }
}
