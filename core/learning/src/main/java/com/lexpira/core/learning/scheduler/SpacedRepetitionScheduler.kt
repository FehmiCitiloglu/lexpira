package com.lexpira.core.learning.scheduler

import kotlinx.serialization.Serializable
import java.time.Instant

/**
 * Conventional four-button spaced repetition grades (Section 10).
 *
 * Semantics:
 * - [AGAIN]: recall failed completely.
 * - [HARD]: recalled, but with significant difficulty (never a substitute for [AGAIN]).
 * - [GOOD]: recalled normally.
 * - [EASY]: recalled effortlessly.
 */
@Serializable
enum class RecallGrade(val numericValue: Int) {
    AGAIN(1),
    HARD(2),
    GOOD(3),
    EASY(4),
}

@Serializable
enum class LearningState {
    NEW,
    LEARNING,
    REVIEW,
    RELEARNING,
}

@Serializable
enum class ReviewOrder {
    DUE_DATE_ASC,
    OVERDUE_FIRST,
    NEW_FIRST,
    MIXED,
}

/**
 * Version-pinned FSRS algorithm identifiers.
 *
 * Parameters must NEVER be mixed across algorithm versions. FSRS-7 introduces an
 * additional fast-stability trace (`stability_fast`) and 34 parameters and is NOT
 * claimed or enabled here until verified.
 */
@Serializable
enum class SchedulerVersion(
    val id: String,
    val defaultParametersVersion: String,
    val parameterCount: Int,
) {
    FSRS_6_1_0(
        id = "FSRS-6.1.0",
        defaultParametersVersion = "fsrs-6.1.0-default",
        parameterCount = 21,
    ),
    FSRS_6_0_0(
        id = "FSRS-6.0.0",
        defaultParametersVersion = "fsrs-6.0.0-default",
        parameterCount = 21,
    );

    companion object {
        fun fromIdOrNull(id: String): SchedulerVersion? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
data class SchedulerConfiguration(
    val schedulerVersion: SchedulerVersion = SchedulerVersion.FSRS_6_1_0,
    val parametersVersion: String = SchedulerVersion.FSRS_6_1_0.defaultParametersVersion,
    val parameters: List<Double> = Fsrs6Parameters.DEFAULT_6_1_0,
    val desiredRetention: Double = DEFAULT_DESIRED_RETENTION,
    val learningStepsSeconds: List<Long> = DEFAULT_LEARNING_STEPS_SECONDS,
    val relearningStepsSeconds: List<Long> = DEFAULT_RELEARNING_STEPS_SECONDS,
    val maximumIntervalDays: Int = DEFAULT_MAX_INTERVAL_DAYS,
    val enableFuzzing: Boolean = true,
    val newCardsPerDay: Int = DEFAULT_NEW_CARDS_PER_DAY,
    val maxReviewsPerDay: Int = DEFAULT_MAX_REVIEWS_PER_DAY,
    val reviewOrder: ReviewOrder = ReviewOrder.DUE_DATE_ASC,
    val buryNewSiblings: Boolean = true,
    val buryReviewSiblings: Boolean = true,
    val dayStartHour: Int = DEFAULT_DAY_START_HOUR,
) {
    companion object {
        const val DEFAULT_DESIRED_RETENTION = 0.90
        const val MIN_DESIRED_RETENTION = 0.70
        const val MAX_DESIRED_RETENTION = 0.99
        const val DEFAULT_MAX_INTERVAL_DAYS = 36_500
        const val DEFAULT_NEW_CARDS_PER_DAY = 20
        const val DEFAULT_MAX_REVIEWS_PER_DAY = 200
        const val DEFAULT_DAY_START_HOUR = 4
        val DEFAULT_LEARNING_STEPS_SECONDS: List<Long> = listOf(60L, 600L)
        val DEFAULT_RELEARNING_STEPS_SECONDS: List<Long> = listOf(600L)
    }
}

@Serializable
data class SchedulerPreset(
    val id: String,
    val name: String,
    val configuration: SchedulerConfiguration = SchedulerConfiguration(),
    val isDefault: Boolean = false,
    val createdAt: Long = 0L,
    val updatedAt: Long = 0L,
) {
    companion object {
        const val DEFAULT_PRESET_ID = "preset-fsrs6-default"
    }
}

/**
 * Algorithm-isolated card memory & scheduling state persisted per [StudyCard].
 * Timestamps are always UTC epoch milliseconds.
 */
@Serializable
data class SchedulerMemoryState(
    val stability: Double? = null,
    val difficulty: Double? = null,
    val learningState: LearningState = LearningState.NEW,
    val learningStep: Int? = null,
    val lastReviewAtMillis: Long? = null,
    val dueAtMillis: Long = 0L,
    val scheduledIntervalMs: Long = 0L,
    val reviewCount: Int = 0,
    val lapseCount: Int = 0,
    val schedulerVersion: String = SchedulerVersion.FSRS_6_1_0.id,
    val schedulerPresetId: String = SchedulerPreset.DEFAULT_PRESET_ID,
    val schedulerSpecificState: Map<String, String> = emptyMap(),
    val updatedAtMillis: Long = 0L,
) {
    val lastReviewInstant: Instant? get() = lastReviewAtMillis?.let(Instant::ofEpochMilli)
    val dueInstant: Instant get() = Instant.ofEpochMilli(dueAtMillis)
}

data class SchedulerInput(
    val cardId: String,
    val currentState: SchedulerMemoryState,
    val grade: RecallGrade,
    val reviewedAt: Instant,
    val configuration: SchedulerConfiguration,
)

data class SchedulerOutput(
    val updatedState: SchedulerMemoryState,
    val nextDueAt: Instant,
    val scheduledIntervalMs: Long,
    val retrievabilityAtReview: Double?,
    val schedulerVersion: String,
    val parametersVersion: String,
    val metadata: Map<String, String> = emptyMap(),
)

data class IntervalPreview(
    val grade: RecallGrade,
    val intervalMs: Long,
    val nextDueAt: Instant,
    val resultingState: LearningState,
)

@Serializable
data class HistoricalReviewRecord(
    val grade: RecallGrade,
    val reviewedAtMillis: Long,
)

/**
 * Algorithm-neutral scheduler contract isolating FSRS internals from UI and repositories.
 */
interface SpacedRepetitionScheduler {
    val supportedVersions: Set<SchedulerVersion>

    fun validateConfiguration(configuration: SchedulerConfiguration): Result<Unit>

    fun validateState(state: SchedulerMemoryState): Result<Unit>

    fun schedule(input: SchedulerInput): SchedulerOutput

    fun previewAllGrades(
        cardId: String,
        currentState: SchedulerMemoryState,
        now: Instant,
        configuration: SchedulerConfiguration,
    ): Map<RecallGrade, IntervalPreview>

    /**
     * Model-based recall probability R(t, S) in [0, 1], or null for unreviewed NEW cards.
     * Always clearly distinguished from observed recall rates in UI and analytics.
     */
    fun retrievability(
        state: SchedulerMemoryState,
        at: Instant,
        configuration: SchedulerConfiguration,
    ): Double?

    /**
     * Deterministic replay of historical reviews under a target [configuration], used for
     * preset migration, parameter updates, and future algorithm upgrades.
     */
    fun replayHistory(
        cardId: String,
        createdAt: Instant,
        reviews: List<HistoricalReviewRecord>,
        configuration: SchedulerConfiguration,
        presetId: String = SchedulerPreset.DEFAULT_PRESET_ID,
    ): SchedulerMemoryState
}
