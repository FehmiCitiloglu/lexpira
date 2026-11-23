package com.lexpira.core.database.entity

import androidx.room.ColumnInfo
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

/**
 * Phase 5 learning schema (Room v6).
 *
 * Strictly separates:
 * - Source vocabulary captures (`vocabulary_captures`, Phase 4)
 * - Knowledge notes (`learning_notes`, survives PDF/capture deletion)
 * - Retrieval tasks (`study_cards`, 1..N per note, independent schedules)
 * - Algorithm scheduling state (`card_scheduling_states`, versioned per card)
 * - Immutable review history (`review_events`, idempotent + rollback snapshots)
 * - Study sessions (`study_sessions`, survives process death)
 * - Non-FSRS practice attempts (`practice_attempts`, never mutates FSRS schedules)
 */

@Entity(tableName = "scheduler_presets")
data class SchedulerPresetEntity(
    @PrimaryKey val presetId: String,
    val name: String,
    /** Pinned algorithm version identifier, e.g. "FSRS-6.1.0". */
    val schedulerVersion: String,
    /** Pinned parameter set identifier, e.g. "fsrs-6.1.0-default". */
    val parametersVersion: String,
    /** JSON array of 21 validated FSRS-6 doubles. */
    val parametersJson: String,
    val desiredRetention: Double,
    val newCardsPerDay: Int,
    val maxReviewsPerDay: Int,
    val maxIntervalDays: Int,
    /** JSON array of learning step durations in seconds, e.g. [60, 600]. */
    val learningStepsSecondsJson: String,
    /** JSON array of relearning step durations in seconds, e.g. [600]. */
    val relearningStepsSecondsJson: String,
    val enableFuzzing: Boolean,
    /** DUE_DATE_ASC, OVERDUE_FIRST, NEW_FIRST, MIXED. */
    val reviewOrder: String,
    val buryNewSiblings: Boolean,
    val buryReviewSiblings: Boolean,
    /** Local hour of day (0..12) when a new study day begins (default 4 = 04:00 local). */
    val dayStartHour: Int,
    val isDefault: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "learning_decks",
    indices = [Index("documentId"), Index("archived")],
)
data class LearningDeckEntity(
    @PrimaryKey val deckId: String,
    val title: String,
    val description: String,
    val schedulerPresetId: String,
    /** Optional association with a source PDF document (not a CASCADE FK). */
    val documentId: String?,
    val academicDomain: String?,
    val archived: Boolean,
    val isDefault: Boolean,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "learning_notes",
    indices = [
        Index("sourceVocabularyCaptureId"),
        Index("normalizedLemma"),
        Index("documentId"),
        Index("lexicalSenseId"),
        Index("academicDomain"),
        Index("updatedAt"),
        Index("noteKind"),
        Index("imageExcerptId"),
        Index("sourceAnnotationId"),
    ],
)
data class LearningNoteEntity(
    @PrimaryKey val noteId: String,
    /** Optional provenance link to Phase 4 VocabularyCapture; never CASCADE deleted. */
    val sourceVocabularyCaptureId: String?,
    val lemma: String,
    val normalizedLemma: String,
    val surfaceForm: String,
    val sourceLanguage: String,
    val targetLanguage: String,
    val partOfSpeech: String?,
    /** Nullable sense identifier when backed by a dictionary pack or sense-aware capture. */
    val lexicalSenseId: String?,
    val contextualMeaning: String,
    /** JSON array of alternative meanings. */
    val alternativeMeaningsJson: String,
    /** JSON array of sense-specific synonyms. */
    val synonymsJson: String,
    /** Verbatim original sentence from the source PDF — never silently overwritten. */
    val sourceSentence: String,
    val translatedSentence: String?,
    /** JSON array of AdditionalExample (extra PDF occurrences or clearly labeled AI examples). */
    val additionalExamplesJson: String,
    val grammarNote: String?,
    val pronunciationIpa: String?,
    /** JSON object for PronunciationMetadata (voice hints, sourced audio flags). */
    val pronunciationMetadataJson: String,
    val documentId: String?,
    /** Preserved document title snapshot so deleted/revoked PDFs still show provenance. */
    val documentTitleSnapshot: String?,
    val documentRevision: Int,
    val documentAnchorId: String?,
    val pageIndex: Int,
    val academicDomain: String?,
    /** JSON array of normalized tag strings (mirrored in unified `tags` + `learning_note_tags`). */
    val tagsJson: String,
    /** JSON array of LexicalProvenance records. */
    val providerProvenanceJson: String,
    /** JSON array of field names explicitly edited by the user. */
    val userEditedFieldsJson: String,
    /** EMBEDDED_PDF_TEXT, OCR_TEXT, USER_SELECTION, MANUAL. */
    val extractionMethod: String,
    val createdAt: Long,
    val updatedAt: Long,
    val schemaVersion: Int,
    /** Phase 6 non-lexical note kind: VOCABULARY, CONCEPT_QA, PASSAGE_CLOZE, FORMULA, IMAGE_OCCLUSION. */
    @ColumnInfo(defaultValue = "'VOCABULARY'")
    val noteKind: String = "VOCABULARY",
    /** Optional explicit front prompt for conceptual, cloze passage, or formula cards. */
    val promptFront: String? = null,
    /** Optional explicit back answer for conceptual, cloze passage, or formula cards. */
    val answerBack: String? = null,
    /** Optional LaTeX formula string for FORMULA notes. */
    val formulaLatex: String? = null,
    /** Optional linked figure_excerpts.excerptId (not CASCADE — image survives source document removal). */
    val imageExcerptId: String? = null,
    /** JSON array of OcclusionRect masks normalized to [0..1] image coordinates. */
    @ColumnInfo(defaultValue = "'[]'")
    val occlusionMasksJson: String = "[]",
    /** Optional provenance link to a Research/Reader annotation (not CASCADE). */
    val sourceAnnotationId: String? = null,
)

@Entity(
    tableName = "learning_card_templates",
    indices = [Index("cardType")],
)
data class CardTemplateEntity(
    @PrimaryKey val templateId: String,
    val cardType: String,
    val name: String,
    val frontTemplate: String,
    val backTemplate: String,
    val enabled: Boolean,
    val isBuiltIn: Boolean,
    val sortOrder: Int,
    val updatedAt: Long,
)

@Entity(
    tableName = "study_cards",
    indices = [
        Index("learningNoteId"),
        Index("deckId"),
        Index("siblingGroupId"),
        Index("cardType"),
        Index(value = ["deckId", "active", "suspended"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = LearningNoteEntity::class,
            parentColumns = ["noteId"],
            childColumns = ["learningNoteId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class StudyCardEntity(
    @PrimaryKey val cardId: String,
    val learningNoteId: String,
    /** WORD_RECOGNITION, REVERSE_TRANSLATION, CONTEXTUAL_CLOZE, LISTENING_RECOGNITION, MEANING_DISAMBIGUATION, SYNONYM_RECOGNITION. */
    val cardType: String,
    val templateId: String,
    val deckId: String,
    /** Shared across sibling cards generated from the same LearningNote. */
    val siblingGroupId: String,
    /** JSON configuration (e.g., cloze span start/end, accepted answers, hint mode). */
    val frontConfigJson: String,
    /** JSON configuration (e.g., show sentence translation, show synonyms). */
    val backConfigJson: String,
    val active: Boolean,
    val suspended: Boolean,
    /** ISO local study day ("YYYY-MM-DD") until which this sibling is buried, or null. */
    val buriedUntilStudyDay: String?,
    val createdAt: Long,
    val updatedAt: Long,
)

@Entity(
    tableName = "card_scheduling_states",
    indices = [
        Index("dueAt"),
        Index("learningState"),
        Index("schedulerPresetId"),
        Index(value = ["learningState", "dueAt"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = StudyCardEntity::class,
            parentColumns = ["cardId"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class CardSchedulingStateEntity(
    @PrimaryKey val cardId: String,
    val schedulerVersion: String,
    val schedulerPresetId: String,
    val stability: Double?,
    val difficulty: Double?,
    val learningStep: Int?,
    /** UTC epoch milliseconds of last graded review, or null for NEW cards. */
    val lastReviewAt: Long?,
    /** UTC epoch milliseconds when card is next due. */
    val dueAt: Long,
    /** Scheduled interval duration in milliseconds. */
    val scheduledIntervalMs: Long,
    val reviewCount: Int,
    val lapseCount: Int,
    /** NEW, LEARNING, REVIEW, RELEARNING. */
    val learningState: String,
    /** Versioned extensible JSON blob for scheduler-specific fields / migration notes. */
    val schedulerSpecificStateJson: String,
    val updatedAt: Long,
)

@Entity(
    tableName = "review_events",
    indices = [
        Index("cardId"),
        Index("sessionId"),
        Index("reviewedAt"),
        Index("studyDay"),
        Index(value = ["cardId", "reviewedAt"]),
    ],
    foreignKeys = [
        ForeignKey(
            entity = StudyCardEntity::class,
            parentColumns = ["cardId"],
            childColumns = ["cardId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class ReviewEventEntity(
    @PrimaryKey val eventId: String,
    val cardId: String,
    val sessionId: String,
    /** AGAIN, HARD, GOOD, EASY. */
    val grade: String,
    /** UTC epoch milliseconds. */
    val reviewedAt: Long,
    /** User-local study day ("YYYY-MM-DD") under configured day-boundary hour. */
    val studyDay: String,
    /** IANA zone id active at review time, e.g. "Europe/Istanbul". */
    val timeZoneId: String,
    val previousDueAt: Long,
    val newDueAt: Long,
    val schedulerVersion: String,
    val parametersVersion: String,
    val previousStateSnapshotJson: String,
    val resultingStateSnapshotJson: String,
    val responseDurationMs: Long?,
    /** True when rolled back via Undo; excluded from active replay/statistics while keeping audit log. */
    val undone: Boolean,
    val eventVersion: Int,
)

@Entity(
    tableName = "study_sessions",
    indices = [Index("status"), Index("deckId"), Index("startedAt")],
)
data class StudySessionEntity(
    @PrimaryKey val sessionId: String,
    val deckId: String?,
    val mode: String,
    /** ACTIVE, PAUSED, COMPLETED, TERMINATED. */
    val status: String,
    val studyDay: String,
    val timeZoneId: String,
    val queueCardIdsJson: String,
    val currentIndex: Int,
    val completedCardIdsJson: String,
    val newCardsLimit: Int,
    val reviewCardsLimit: Int,
    val newCardsSeen: Int,
    val reviewsCompleted: Int,
    val againCount: Int,
    val hardCount: Int,
    val goodCount: Int,
    val easyCount: Int,
    val startedAt: Long,
    val updatedAt: Long,
    val endedAt: Long?,
)

@Entity(
    tableName = "practice_attempts",
    indices = [Index("learningNoteId"), Index("cardId"), Index("mode"), Index("attemptedAt")],
    foreignKeys = [
        ForeignKey(
            entity = LearningNoteEntity::class,
            parentColumns = ["noteId"],
            childColumns = ["learningNoteId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class PracticeAttemptEntity(
    @PrimaryKey val attemptId: String,
    val cardId: String?,
    val learningNoteId: String,
    /** CONTEXT_COMPLETION, MEANING_SELECTION, REVERSE_TRANSLATION, SYNONYM_SELECTION, LISTENING_CHALLENGE, HANDWRITTEN_RECALL. */
    val mode: String,
    val userResponse: String?,
    val expectedAnswer: String,
    /** EXACT, NORMALIZED_MATCH, ALTERNATIVE_MATCH, NO_MATCH, SELF_ASSESSED. */
    val evaluatorMatch: String,
    val userAcceptedCorrect: Boolean?,
    val durationMs: Long?,
    val attemptedAt: Long,
)

@Entity(tableName = "learning_settings")
data class LearningSettingsEntity(
    @PrimaryKey val settingsId: String = "default",
    val defaultPresetId: String,
    val defaultDeckId: String,
    val gradingOnboardingSeen: Boolean,
    val remindersEnabled: Boolean,
    val reminderHour: Int,
    val reminderMinute: Int,
    val quietHoursStartHour: Int,
    val quietHoursEndHour: Int,
    val reminderFrequencyDays: Int,
    val reminderMinDueCards: Int,
    val reminderLanguage: String,
    val lastReminderSentStudyDay: String?,
    val ttsSpeechRate: Float,
    val ttsPreferredVoiceEn: String?,
    val ttsPreferredVoiceTr: String?,
    val spenStylusOnlyDefault: Boolean,
    val offlineOnlyStudyMode: Boolean,
    val updatedAt: Long,
)

/**
 * Unified tag bridge joining [LearningNoteEntity] rows with the shared Research [TagEntity] table
 * (Room v10 / Phase 6). Deleting a tag removes only the mapping row; learning notes survive.
 */
@Entity(
    tableName = "learning_note_tags",
    primaryKeys = ["noteId", "tagId"],
    indices = [Index("tagId")],
    foreignKeys = [
        ForeignKey(
            entity = LearningNoteEntity::class,
            parentColumns = ["noteId"],
            childColumns = ["noteId"],
            onDelete = ForeignKey.CASCADE,
        ),
        ForeignKey(
            entity = TagEntity::class,
            parentColumns = ["tagId"],
            childColumns = ["tagId"],
            onDelete = ForeignKey.CASCADE,
        ),
    ],
)
data class LearningNoteTagEntity(
    val noteId: String,
    val tagId: String,
)

/**
 * Incremental Reading queue item (Room v10 / Phase 6) scheduling TO_REVIEW / QUESTION notes
 * and long academic passages with priority and spaced stability/difficulty intervals.
 */
@Entity(
    tableName = "incremental_reading_items",
    indices = [
        Index("status"),
        Index("dueAt"),
        Index("documentId"),
        Index("annotationId"),
        Index(value = ["status", "dueAt"]),
    ],
)
data class IncrementalReadingItemEntity(
    @PrimaryKey val itemId: String,
    val documentId: String?,
    val documentTitleSnapshot: String,
    val annotationId: String?,
    val pageIndex: Int,
    val excerptText: String,
    /** User-adjustable priority in 1..100 (higher = earlier in queue). */
    val priority: Int,
    val stability: Double,
    val difficulty: Double,
    val dueAt: Long,
    val lastReviewedAt: Long?,
    /** ACTIVE, EXTRACTED, DONE. */
    val status: String,
    val createdAt: Long,
)
