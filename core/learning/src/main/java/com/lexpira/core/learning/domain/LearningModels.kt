package com.lexpira.core.learning.domain

import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.OccurrenceExtractionMethod
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import kotlinx.serialization.Serializable

/**
 * Phase 5 Learning Domain Models.
 *
 * Strictly distinguishes:
 * - [LearningNote]: reusable lexical knowledge grounded in a specific sense and source passage.
 * - [StudyCard]: one retrieval task derived from a [LearningNote], scheduled independently.
 * - [SchedulerMemoryState]: versioned FSRS state per [StudyCard].
 * - [ReviewEvent]: immutable audit log entry per graded review.
 * - [PracticeAttempt]: non-FSRS practice attempt kept separate from scheduler state.
 */

@Serializable
enum class LearningNoteKind {
    VOCABULARY,
    CONCEPT_QA,
    PASSAGE_CLOZE,
    FORMULA,
    IMAGE_OCCLUSION,
}

/**
 * Normalized rectangular occlusion mask `[0..1]` overlaid on a figure diagram for
 * S Pen / touch Image Occlusion cards. Masks sharing the same non-blank [groupId]
 * are tested together on a single FSRS-6 study card.
 */
@Serializable
data class OcclusionRect(
    val id: String,
    val x: Float,
    val y: Float,
    val width: Float,
    val height: Float,
    val label: String = "",
    val groupId: String? = null,
) {
    /** Grouping key: non-blank groupId when grouped, otherwise this mask's own id. */
    val effectiveGroupKey: String get() = groupId?.trim()?.takeIf { it.isNotEmpty() } ?: id
}

@Serializable
enum class CardType {
    WORD_RECOGNITION,
    REVERSE_TRANSLATION,
    CONTEXTUAL_CLOZE,
    LISTENING_RECOGNITION,
    MEANING_DISAMBIGUATION,
    SYNONYM_RECOGNITION,
    CONCEPT_QA,
    MULTI_CLOZE_PASSAGE,
    FORMULA_RECALL,
    IMAGE_OCCLUSION_ONE,
    IMAGE_OCCLUSION_ALL,
}

@Serializable
enum class NoteExtractionSource {
    EMBEDDED_PDF_TEXT,
    OCR_TEXT,
    USER_SELECTION,
    MANUAL;

    companion object {
        fun fromOccurrence(method: OccurrenceExtractionMethod): NoteExtractionSource = when (method) {
            OccurrenceExtractionMethod.EMBEDDED_PDF_TEXT -> EMBEDDED_PDF_TEXT
            OccurrenceExtractionMethod.OCR_TEXT -> OCR_TEXT
            OccurrenceExtractionMethod.USER_SELECTION -> USER_SELECTION
        }
    }
}

@Serializable
data class PronunciationMetadata(
    val ipa: String? = null,
    val preferredLocaleTag: String? = null,
    val hasSourcedAudio: Boolean = false,
)

@Serializable
data class AdditionalExample(
    val id: String,
    val sentence: String,
    val translation: String? = null,
    val documentId: String? = null,
    val documentTitle: String? = null,
    val pageIndex: Int? = null,
    val provenance: LexicalProvenance,
    val createdAt: Long,
)

@Serializable
data class LearningNote(
    val id: String,
    val sourceVocabularyCaptureId: String? = null,
    val lemma: String,
    val normalizedLemma: String,
    val surfaceForm: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val partOfSpeech: PartOfSpeech? = null,
    val lexicalSenseId: String? = null,
    val contextualMeaning: String,
    val alternativeMeanings: List<String> = emptyList(),
    val synonyms: List<String> = emptyList(),
    /** Verbatim original source sentence; never silently overwritten. */
    val sourceSentence: String,
    val translatedSentence: String? = null,
    val additionalExamples: List<AdditionalExample> = emptyList(),
    val grammarNote: String? = null,
    val pronunciationMetadata: PronunciationMetadata = PronunciationMetadata(),
    val documentId: String? = null,
    /** Snapshot of the source PDF title preserved even if the PDF is deleted or revoked. */
    val documentTitleSnapshot: String? = null,
    val documentRevision: Int = 0,
    val documentAnchorId: String? = null,
    val pageIndex: Int = 0,
    val academicDomain: AcademicDomain? = null,
    val tags: List<String> = emptyList(),
    val providerProvenance: List<LexicalProvenance> = emptyList(),
    val userEditedFields: Set<String> = emptySet(),
    val extractionMethod: NoteExtractionSource = NoteExtractionSource.EMBEDDED_PDF_TEXT,
    val createdAt: Long,
    val updatedAt: Long,
    val schemaVersion: Int = CURRENT_SCHEMA_VERSION,
    val noteKind: LearningNoteKind = LearningNoteKind.VOCABULARY,
    val promptFront: String? = null,
    val answerBack: String? = null,
    val formulaLatex: String? = null,
    val imageExcerptId: String? = null,
    val occlusionMasks: List<OcclusionRect> = emptyList(),
    val sourceAnnotationId: String? = null,
) {
    companion object {
        const val CURRENT_SCHEMA_VERSION = 2
    }
}

@Serializable
data class CardFrontConfig(
    val clozeStartOffset: Int? = null,
    val clozeEndOffset: Int? = null,
    val clozeTargetText: String? = null,
    val acceptedAnswers: List<String> = emptyList(),
    val customDistractors: List<String> = emptyList(),
    val showContextHint: Boolean = true,
    val showIpa: Boolean = true,
    val ocrUncertain: Boolean = false,
    /** Active 1-based cloze deletion index (`{{c1::...}}`, `{{c2::...}}`) for [CardType.MULTI_CLOZE_PASSAGE]. */
    val clozeIndex: Int? = null,
    /** Target mask id or groupId for [CardType.IMAGE_OCCLUSION_ONE] / [CardType.IMAGE_OCCLUSION_ALL]. */
    val occlusionMaskGroupId: String? = null,
)

@Serializable
data class CardBackConfig(
    val showAlternativeMeanings: Boolean = true,
    val showSourceSentence: Boolean = true,
    val showTranslatedSentence: Boolean = true,
    val showSynonyms: Boolean = true,
    val showGrammarNote: Boolean = true,
)

@Serializable
data class StudyCard(
    val id: String,
    val learningNoteId: String,
    val cardType: CardType,
    val templateId: String,
    val deckId: String,
    val siblingGroupId: String,
    val frontConfig: CardFrontConfig = CardFrontConfig(),
    val backConfig: CardBackConfig = CardBackConfig(),
    val active: Boolean = true,
    val suspended: Boolean = false,
    val buriedUntilStudyDay: String? = null,
    val createdAt: Long,
    val updatedAt: Long,
)

@Serializable
data class CardTemplate(
    val id: String,
    val cardType: CardType,
    val name: String,
    val frontTemplate: String,
    val backTemplate: String,
    val enabled: Boolean = true,
    val isBuiltIn: Boolean = true,
    val sortOrder: Int = 0,
    val updatedAt: Long = 0L,
)

@Serializable
data class LearningDeck(
    val id: String,
    val title: String,
    val description: String = "",
    val schedulerPresetId: String = SchedulerPreset.DEFAULT_PRESET_ID,
    val documentId: String? = null,
    val academicDomain: AcademicDomain? = null,
    val archived: Boolean = false,
    val isDefault: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    companion object {
        const val DEFAULT_DECK_ID = "deck-academic-default"
    }
}

@Serializable
data class ReviewEvent(
    val id: String,
    val cardId: String,
    val sessionId: String,
    val grade: RecallGrade,
    val reviewedAtMillis: Long,
    val studyDay: String,
    val timeZoneId: String,
    val previousDueAtMillis: Long,
    val newDueAtMillis: Long,
    val schedulerVersion: String,
    val parametersVersion: String,
    val previousStateSnapshot: SchedulerMemoryState,
    val resultingStateSnapshot: SchedulerMemoryState,
    val responseDurationMs: Long? = null,
    val undone: Boolean = false,
    val eventVersion: Int = CURRENT_EVENT_VERSION,
) {
    companion object {
        const val CURRENT_EVENT_VERSION = 1
    }
}

@Serializable
enum class StudySessionMode {
    SCHEDULED_REVIEW,
    CUSTOM_PRACTICE,
}

@Serializable
enum class StudySessionStatus {
    ACTIVE,
    PAUSED,
    COMPLETED,
    TERMINATED,
}

@Serializable
data class StudySession(
    val id: String,
    val deckId: String? = null,
    val mode: StudySessionMode = StudySessionMode.SCHEDULED_REVIEW,
    val status: StudySessionStatus = StudySessionStatus.ACTIVE,
    val studyDay: String,
    val timeZoneId: String,
    val queueCardIds: List<String>,
    val currentIndex: Int = 0,
    val completedCardIds: List<String> = emptyList(),
    val newCardsLimit: Int,
    val reviewCardsLimit: Int,
    val newCardsSeen: Int = 0,
    val reviewsCompleted: Int = 0,
    val againCount: Int = 0,
    val hardCount: Int = 0,
    val goodCount: Int = 0,
    val easyCount: Int = 0,
    val startedAt: Long,
    val updatedAt: Long,
    val endedAt: Long? = null,
) {
    val currentCardId: String? get() = queueCardIds.getOrNull(currentIndex)
    val remainingCount: Int get() = (queueCardIds.size - currentIndex).coerceAtLeast(0)
    val totalCount: Int get() = queueCardIds.size
}

@Serializable
enum class PracticeMode {
    CONTEXT_COMPLETION,
    MEANING_SELECTION,
    REVERSE_TRANSLATION,
    SYNONYM_SELECTION,
    LISTENING_CHALLENGE,
    HANDWRITTEN_RECALL,
}

@Serializable
enum class AnswerMatchKind {
    EXACT,
    NORMALIZED_MATCH,
    ALTERNATIVE_MATCH,
    NO_MATCH,
    SELF_ASSESSED,
}

@Serializable
data class PracticeAttempt(
    val id: String,
    val cardId: String? = null,
    val learningNoteId: String,
    val mode: PracticeMode,
    val userResponse: String? = null,
    val expectedAnswer: String,
    val evaluatorMatch: AnswerMatchKind,
    val userAcceptedCorrect: Boolean? = null,
    val durationMs: Long? = null,
    val attemptedAt: Long,
)

@Serializable
data class LearningSettings(
    val defaultPresetId: String = SchedulerPreset.DEFAULT_PRESET_ID,
    val defaultDeckId: String = LearningDeck.DEFAULT_DECK_ID,
    val gradingOnboardingSeen: Boolean = false,
    val remindersEnabled: Boolean = false,
    val reminderHour: Int = 19,
    val reminderMinute: Int = 0,
    val quietHoursStartHour: Int = 22,
    val quietHoursEndHour: Int = 8,
    val reminderFrequencyDays: Int = 1,
    val reminderMinDueCards: Int = 1,
    val reminderLanguage: String = "en",
    val lastReminderSentStudyDay: String? = null,
    val ttsSpeechRate: Float = 1.0f,
    val ttsPreferredVoiceEn: String? = null,
    val ttsPreferredVoiceTr: String? = null,
    val spenStylusOnlyDefault: Boolean = true,
    val offlineOnlyStudyMode: Boolean = false,
    val updatedAt: Long = 0L,
)

/** Composite view model record joining a card with its note, scheduling state, and deck. */
data class StudyCardWithDetails(
    val card: StudyCard,
    val note: LearningNote,
    val schedulingState: SchedulerMemoryState,
    val deck: LearningDeck?,
)

@Serializable
enum class DuplicateMatchReason {
    SAME_LEMMA_AND_SENSE,
    SAME_LEMMA_SAME_MEANING,
    SAME_LEMMA_DIFFERENT_SENSE,
    SAME_SOURCE_CONTEXT,
}

data class DuplicateCandidate(
    val existingNote: LearningNote,
    val reasons: Set<DuplicateMatchReason>,
    val existingCardTypes: Set<CardType>,
    val existingDeckIds: Set<String>,
)

enum class DuplicateResolutionAction {
    REUSE_EXISTING_NOTE,
    ADD_EXAMPLE_TO_EXISTING,
    CREATE_NEW_SENSE,
    ADD_TO_DIFFERENT_DECK,
    KEEP_AS_SEPARATE_NOTE,
}

data class MergeNotesResult(
    val targetNote: LearningNote,
    val movedCardIds: List<String>,
    val preservedReviewEventCount: Int,
    val addedExamplesCount: Int,
)

/** Summary of deck state for Decks tab and selectors. */
data class DeckSummary(
    val deck: LearningDeck,
    val totalCards: Int,
    val activeCards: Int,
    val suspendedCards: Int,
    val newCards: Int,
    val learningCards: Int,
    val dueReviewCards: Int,
    val relearningCards: Int,
) {
    val dueNowCount: Int get() = learningCards + dueReviewCards + relearningCards
}

data class DailyWorkloadPoint(
    val studyDay: String,
    val dueCardsCount: Int,
)

data class DifficultCardSummary(
    val cardId: String,
    val noteId: String,
    val word: String,
    val contextualMeaning: String,
    val cardType: CardType,
    val difficulty: Double,
    val stability: Double,
    val lapseCount: Int,
    val reviewCount: Int,
)

/**
 * Learning analytics snapshot explicitly separating inventory counts, observed review
 * outcomes, FSRS model-based estimates, and separate practice activity (Section 26).
 */
data class LearningAnalyticsSnapshot(
    val generatedAtMillis: Long,
    val studyDay: String,
    // Inventory counts (never presented as mastery)
    val totalLearningNotes: Int,
    val totalActiveCards: Int,
    val totalSuspendedCards: Int,
    val newCardsCount: Int,
    val learningCardsCount: Int,
    val dueReviewCardsCount: Int,
    val relearningCardsCount: Int,
    val reviewStateCardsCount: Int,
    // Observed review outcomes
    val totalCompletedReviews: Int,
    val reviewsToday: Int,
    val gradeDistribution: Map<RecallGrade, Int>,
    /** Observed non-Again fraction across completed reviews, null if 0 reviews. */
    val observedRecallSuccessRate: Double?,
    /** True when totalCompletedReviews < 20 so UI displays an explicit uncertainty disclaimer. */
    val isSampleSizeLimited: Boolean,
    // Model-based FSRS estimates (never presented as directly measured test scores)
    val meanEstimatedRetrievability: Double?,
    val reviewedActiveCardsCount: Int,
    // Upcoming due workload (14 days)
    val upcomingWorkload14Days: List<DailyWorkloadPoint>,
    // Attention lists
    val hardestCards: List<DifficultCardSummary>,
    val frequentLapseCards: List<DifficultCardSummary>,
    // Breakdowns
    val notesByDomain: Map<String, Int>,
    val notesByDocument: Map<String, Int>,
    // Separate non-FSRS practice activity
    val totalPracticeAttempts: Int,
    val practiceAttemptsByMode: Map<PracticeMode, Int>,
)

/** Card learning filter states for My Vocabulary. */
enum class LearningStatusFilter {
    ALL,
    NEW,
    LEARNING,
    DUE,
    REVIEW,
    SUSPENDED,
}

@Serializable
enum class IncrementalReadingStatus {
    ACTIVE,
    EXTRACTED,
    DONE,
}

@Serializable
data class IncrementalReadingItem(
    val id: String,
    val documentId: String? = null,
    val documentTitleSnapshot: String = "",
    val annotationId: String? = null,
    val pageIndex: Int = 0,
    val excerptText: String,
    val priority: Int = 50,
    val stability: Double = 1.0,
    val difficulty: Double = 5.0,
    val dueAtMillis: Long,
    val lastReviewedAtMillis: Long? = null,
    val status: IncrementalReadingStatus = IncrementalReadingStatus.ACTIVE,
    val createdAtMillis: Long,
)
