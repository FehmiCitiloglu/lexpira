package com.lexpira.core.learning.scheduler

import java.time.Duration
import java.time.Instant
import java.time.temporal.ChronoUnit
import kotlin.math.E
import kotlin.math.exp
import kotlin.math.floor
import kotlin.math.max
import kotlin.math.min
import kotlin.math.pow
import kotlin.math.roundToInt
import kotlin.math.roundToLong
import kotlin.random.Random

/**
 * Canonical FSRS-6 parameter vectors and official parameter bounds from
 * open-spaced-repetition (`fsrs-rs` / `py-fsrs` / `java-fsrs`).
 */
object Fsrs6Parameters {
    const val STABILITY_MIN: Double = 0.001
    const val INITIAL_STABILITY_MAX: Double = 100.0
    const val MIN_DIFFICULTY: Double = 1.0
    const val MAX_DIFFICULTY: Double = 10.0

    /**
     * Official FSRS-6.1.0 default 21-parameter set (Anki 25.07+, `fsrs-rs` FSRS6_DEFAULT_PARAMETERS,
     * `py-fsrs` DEFAULT_PARAMETERS).
     */
    val DEFAULT_6_1_0: List<Double> = listOf(
        0.212, 1.2931, 2.3065, 8.2956,
        6.4133, 0.8334, 3.0194, 0.001,
        1.8722, 0.1666, 0.796, 1.4835,
        0.0614, 0.2629, 1.6483, 0.6014,
        1.8729, 0.5425, 0.0912, 0.0658,
        0.1542,
    )

    /**
     * Official FSRS-6.0.0 default 21-parameter set (`java-fsrs` 1.0.0 DEFAULT_PARAMETERS).
     */
    val DEFAULT_6_0_0: List<Double> = listOf(
        0.2172, 1.1771, 3.2602, 16.1507,
        7.0114, 0.57, 2.0966, 0.0069,
        1.5261, 0.112, 1.0178, 1.849,
        0.1133, 0.3127, 2.2934, 0.2191,
        3.0004, 0.7536, 0.3332, 0.1437,
        0.2,
    )

    val LOWER_BOUNDS: List<Double> = listOf(
        STABILITY_MIN, STABILITY_MIN, STABILITY_MIN, STABILITY_MIN,
        1.0, 0.001, 0.001, 0.001,
        0.0, 0.0, 0.001, 0.001,
        0.001, 0.001, 0.0, 0.0,
        1.0, 0.0, 0.0, 0.0,
        0.1,
    )

    val UPPER_BOUNDS: List<Double> = listOf(
        INITIAL_STABILITY_MAX, INITIAL_STABILITY_MAX, INITIAL_STABILITY_MAX, INITIAL_STABILITY_MAX,
        10.0, 4.0, 4.0, 0.75,
        4.5, 0.8, 3.5, 5.0,
        0.25, 0.9, 4.0, 1.0,
        6.0, 2.0, 2.0, 0.8,
        0.8,
    )

    fun defaultsFor(version: SchedulerVersion): List<Double> = when (version) {
        SchedulerVersion.FSRS_6_1_0 -> DEFAULT_6_1_0
        SchedulerVersion.FSRS_6_0_0 -> DEFAULT_6_0_0
    }
}

/**
 * Verified, standards-conformant pure-Kotlin implementation of **FSRS-6**
 * (Free Spaced Repetition Scheduler v6, DSR three-component memory model with
 * 21 parameters including trainable power-law decay `w[20]` and same-day
 * short-term stability damping `w[17..19]`).
 *
 * Matches the canonical `open-spaced-repetition/py-fsrs` and `fsrs-rs` FSRS-6
 * specification, and corrects two defects present in `java-fsrs:1.0.0`:
 * 1. Relearning Hard at step 0 averages `relearningSteps[0..1]` rather than `learningSteps[0..1]`.
 * 2. Fuzz delta computes `max(min(intervalDays, end) - start, 0.0)` and uses `floor` for uniform day weights.
 *
 * All timestamps are UTC [Instant]s; fuzz randomness is injectable for deterministic tests.
 */
class Fsrs6Scheduler(
    private val randomUnitDouble: () -> Double = { Random.nextDouble() },
) : SpacedRepetitionScheduler {

    override val supportedVersions: Set<SchedulerVersion> = setOf(
        SchedulerVersion.FSRS_6_1_0,
        SchedulerVersion.FSRS_6_0_0,
    )

    private data class FuzzRange(val start: Double, val end: Double, val factor: Double)

    private val fuzzRanges = listOf(
        FuzzRange(2.5, 7.0, 0.15),
        FuzzRange(7.0, 20.0, 0.10),
        FuzzRange(20.0, Double.POSITIVE_INFINITY, 0.05),
    )

    override fun validateConfiguration(configuration: SchedulerConfiguration): Result<Unit> = runCatching {
        require(configuration.schedulerVersion in supportedVersions) {
            "Unsupported scheduler version: ${configuration.schedulerVersion}"
        }
        val expectedCount = configuration.schedulerVersion.parameterCount
        require(configuration.parameters.size == expectedCount) {
            "Expected $expectedCount FSRS-6 parameters, got ${configuration.parameters.size}"
        }
        configuration.parameters.forEachIndexed { idx, value ->
            require(value.isFinite()) { "Parameter w[$idx] must be finite" }
            val lo = Fsrs6Parameters.LOWER_BOUNDS[idx]
            val hi = Fsrs6Parameters.UPPER_BOUNDS[idx]
            require(value in lo..hi) { "Parameter w[$idx]=$value is out of bounds [$lo, $hi]" }
        }
        require(
            configuration.desiredRetention.isFinite() &&
                configuration.desiredRetention in SchedulerConfiguration.MIN_DESIRED_RETENTION..SchedulerConfiguration.MAX_DESIRED_RETENTION,
        ) {
            "desiredRetention=${configuration.desiredRetention} must be in " +
                "[${SchedulerConfiguration.MIN_DESIRED_RETENTION}, ${SchedulerConfiguration.MAX_DESIRED_RETENTION}]"
        }
        require(configuration.maximumIntervalDays >= 1) {
            "maximumIntervalDays must be >= 1"
        }
        require(configuration.learningStepsSeconds.all { it > 0L }) {
            "All learning steps must be positive seconds"
        }
        require(configuration.relearningStepsSeconds.all { it > 0L }) {
            "All relearning steps must be positive seconds"
        }
        require(configuration.dayStartHour in 0..12) {
            "dayStartHour must be within 0..12"
        }
    }

    override fun validateState(state: SchedulerMemoryState): Result<Unit> = runCatching {
        require(SchedulerVersion.fromIdOrNull(state.schedulerVersion) != null) {
            "Unsupported or unverified schedulerVersion '${state.schedulerVersion}'"
        }
        require(state.reviewCount >= 0 && state.lapseCount >= 0) {
            "reviewCount and lapseCount cannot be negative"
        }
        when (state.learningState) {
            LearningState.NEW -> {
                // NEW cards have no memory trace yet (or both null).
                require((state.stability == null) == (state.difficulty == null)) {
                    "NEW card must not have partial stability/difficulty"
                }
            }
            LearningState.LEARNING, LearningState.REVIEW, LearningState.RELEARNING -> {
                if (state.stability != null || state.difficulty != null) {
                    val s = requireNotNull(state.stability) { "Missing stability for active card" }
                    val d = requireNotNull(state.difficulty) { "Missing difficulty for active card" }
                    require(s.isFinite() && s >= Fsrs6Parameters.STABILITY_MIN) {
                        "Invalid stability=$s"
                    }
                    require(d.isFinite() && d in Fsrs6Parameters.MIN_DIFFICULTY..Fsrs6Parameters.MAX_DIFFICULTY) {
                        "Invalid difficulty=$d"
                    }
                }
            }
        }
        if (state.learningState == LearningState.LEARNING || state.learningState == LearningState.RELEARNING) {
            val step = state.learningStep
            require(step == null || step >= 0) { "learningStep cannot be negative" }
        }
    }

    override fun retrievability(
        state: SchedulerMemoryState,
        at: Instant,
        configuration: SchedulerConfiguration,
    ): Double? {
        val lastReview = state.lastReviewInstant ?: return null
        val stability = state.stability ?: return null
        if (!stability.isFinite() || stability < Fsrs6Parameters.STABILITY_MIN) return null
        val w = configuration.parameters
        if (w.size != 21) return null
        val decay = -w[20]
        val factor = 0.9.pow(1.0 / decay) - 1.0
        val elapsedDays = max(0L, ChronoUnit.DAYS.between(lastReview, at)).toDouble()
        return (1.0 + factor * elapsedDays / stability).pow(decay).coerceIn(0.0, 1.0)
    }

    override fun schedule(input: SchedulerInput): SchedulerOutput =
        scheduleInternal(input, applyFuzz = input.configuration.enableFuzzing)

    override fun previewAllGrades(
        cardId: String,
        currentState: SchedulerMemoryState,
        now: Instant,
        configuration: SchedulerConfiguration,
    ): Map<RecallGrade, IntervalPreview> =
        RecallGrade.entries.associateWith { grade ->
            // Previews disable random fuzz so button labels stay deterministic while viewing a card.
            val out = scheduleInternal(
                input = SchedulerInput(
                    cardId = cardId,
                    currentState = currentState,
                    grade = grade,
                    reviewedAt = now,
                    configuration = configuration,
                ),
                applyFuzz = false,
            )
            IntervalPreview(
                grade = grade,
                intervalMs = out.scheduledIntervalMs,
                nextDueAt = out.nextDueAt,
                resultingState = out.updatedState.learningState,
            )
        }

    override fun replayHistory(
        cardId: String,
        createdAt: Instant,
        reviews: List<HistoricalReviewRecord>,
        configuration: SchedulerConfiguration,
        presetId: String,
    ): SchedulerMemoryState {
        validateConfiguration(configuration).getOrThrow()
        var state = SchedulerMemoryState(
            learningState = LearningState.NEW,
            dueAtMillis = createdAt.toEpochMilli(),
            schedulerVersion = configuration.schedulerVersion.id,
            schedulerPresetId = presetId,
            updatedAtMillis = createdAt.toEpochMilli(),
        )
        val sorted = reviews.sortedBy { it.reviewedAtMillis }
        for (record in sorted) {
            val out = scheduleInternal(
                input = SchedulerInput(
                    cardId = cardId,
                    currentState = state,
                    grade = record.grade,
                    reviewedAt = Instant.ofEpochMilli(record.reviewedAtMillis),
                    configuration = configuration,
                ),
                applyFuzz = false,
            )
            state = out.updatedState.copy(schedulerPresetId = presetId)
        }
        return state
    }

    private fun scheduleInternal(input: SchedulerInput, applyFuzz: Boolean): SchedulerOutput {
        val config = input.configuration
        validateConfiguration(config).getOrThrow()
        validateState(input.currentState).getOrThrow()

        val w = config.parameters
        val decay = -w[20]
        val factor = 0.9.pow(1.0 / decay) - 1.0
        val now = input.reviewedAt
        val grade = input.grade
        val prev = input.currentState

        // Guard against backward device clock jumps by clamping elapsed days at 0.
        val daysSinceLastReview: Long? = prev.lastReviewInstant?.let { last ->
            max(0L, ChronoUnit.DAYS.between(last, now))
        }

        val currentRetrievability: Double? = if (prev.lastReviewInstant != null && prev.stability != null) {
            val elapsed = (daysSinceLastReview ?: 0L).toDouble()
            (1.0 + factor * elapsed / prev.stability).pow(decay).coerceIn(0.0, 1.0)
        } else {
            null
        }

        val effectiveState = if (prev.learningState == LearningState.NEW) LearningState.LEARNING else prev.learningState
        var nextState = effectiveState
        var nextStep: Int? = when (effectiveState) {
            LearningState.LEARNING, LearningState.RELEARNING -> prev.learningStep ?: 0
            LearningState.REVIEW -> null
            LearningState.NEW -> 0
        }
        val newStability: Double
        val newDifficulty: Double
        var nextInterval: Duration

        when (effectiveState) {
            LearningState.LEARNING, LearningState.NEW -> {
                if (prev.stability == null || prev.difficulty == null) {
                    newStability = initialStability(w, grade)
                    newDifficulty = initialDifficulty(w, grade, clamp = true)
                } else if (daysSinceLastReview != null && daysSinceLastReview < 1L) {
                    newStability = shortTermStability(w, prev.stability, grade, config.schedulerVersion)
                    newDifficulty = nextDifficulty(w, prev.difficulty, grade, config.schedulerVersion)
                } else {
                    val r = currentRetrievability ?: 0.0
                    newStability = nextStability(w, prev.difficulty, prev.stability, r, grade)
                    newDifficulty = nextDifficulty(w, prev.difficulty, grade, config.schedulerVersion)
                }

                val steps = config.learningStepsSeconds
                val step = nextStep ?: 0
                if (steps.isEmpty() || (step >= steps.size && grade != RecallGrade.AGAIN)) {
                    nextState = LearningState.REVIEW
                    nextStep = null
                    val days = nextIntervalDays(newStability, factor, decay, config)
                    nextInterval = Duration.ofDays(days.toLong())
                } else {
                    when (grade) {
                        RecallGrade.AGAIN -> {
                            nextState = LearningState.LEARNING
                            nextStep = 0
                            nextInterval = Duration.ofSeconds(steps[0])
                        }
                        RecallGrade.HARD -> {
                            nextState = LearningState.LEARNING
                            nextStep = step
                            nextInterval = when {
                                step == 0 && steps.size == 1 -> Duration.ofMillis((steps[0] * 1000.0 * 1.5).roundToLong())
                                step == 0 && steps.size >= 2 -> Duration.ofMillis(((steps[0] + steps[1]) * 1000.0 / 2.0).roundToLong())
                                else -> Duration.ofSeconds(steps[step])
                            }
                        }
                        RecallGrade.GOOD -> {
                            if (step + 1 >= steps.size) {
                                nextState = LearningState.REVIEW
                                nextStep = null
                                val days = nextIntervalDays(newStability, factor, decay, config)
                                nextInterval = Duration.ofDays(days.toLong())
                            } else {
                                nextState = LearningState.LEARNING
                                nextStep = step + 1
                                nextInterval = Duration.ofSeconds(steps[step + 1])
                            }
                        }
                        RecallGrade.EASY -> {
                            nextState = LearningState.REVIEW
                            nextStep = null
                            val days = nextIntervalDays(newStability, factor, decay, config)
                            nextInterval = Duration.ofDays(days.toLong())
                        }
                    }
                }
            }

            LearningState.REVIEW -> {
                val prevS = requireNotNull(prev.stability)
                val prevD = requireNotNull(prev.difficulty)
                newStability = if (daysSinceLastReview != null && daysSinceLastReview < 1L) {
                    shortTermStability(w, prevS, grade, config.schedulerVersion)
                } else {
                    nextStability(w, prevD, prevS, currentRetrievability ?: 0.0, grade)
                }
                newDifficulty = nextDifficulty(w, prevD, grade, config.schedulerVersion)

                when (grade) {
                    RecallGrade.AGAIN -> {
                        val relearnSteps = config.relearningStepsSeconds
                        if (relearnSteps.isEmpty()) {
                            nextState = LearningState.REVIEW
                            nextStep = null
                            val days = nextIntervalDays(newStability, factor, decay, config)
                            nextInterval = Duration.ofDays(days.toLong())
                        } else {
                            nextState = LearningState.RELEARNING
                            nextStep = 0
                            nextInterval = Duration.ofSeconds(relearnSteps[0])
                        }
                    }
                    RecallGrade.HARD, RecallGrade.GOOD, RecallGrade.EASY -> {
                        nextState = LearningState.REVIEW
                        nextStep = null
                        val days = nextIntervalDays(newStability, factor, decay, config)
                        nextInterval = Duration.ofDays(days.toLong())
                    }
                }
            }

            LearningState.RELEARNING -> {
                val prevS = requireNotNull(prev.stability)
                val prevD = requireNotNull(prev.difficulty)
                newStability = if (daysSinceLastReview != null && daysSinceLastReview < 1L) {
                    shortTermStability(w, prevS, grade, config.schedulerVersion)
                } else {
                    nextStability(w, prevD, prevS, currentRetrievability ?: 0.0, grade)
                }
                newDifficulty = nextDifficulty(w, prevD, grade, config.schedulerVersion)

                val steps = config.relearningStepsSeconds
                val step = nextStep ?: 0
                if (steps.isEmpty() || (step >= steps.size && grade != RecallGrade.AGAIN)) {
                    nextState = LearningState.REVIEW
                    nextStep = null
                    val days = nextIntervalDays(newStability, factor, decay, config)
                    nextInterval = Duration.ofDays(days.toLong())
                } else {
                    when (grade) {
                        RecallGrade.AGAIN -> {
                            nextState = LearningState.RELEARNING
                            nextStep = 0
                            nextInterval = Duration.ofSeconds(steps[0])
                        }
                        RecallGrade.HARD -> {
                            nextState = LearningState.RELEARNING
                            nextStep = step
                            nextInterval = when {
                                step == 0 && steps.size == 1 -> Duration.ofMillis((steps[0] * 1000.0 * 1.5).roundToLong())
                                step == 0 && steps.size >= 2 -> Duration.ofMillis(((steps[0] + steps[1]) * 1000.0 / 2.0).roundToLong())
                                else -> Duration.ofSeconds(steps[step])
                            }
                        }
                        RecallGrade.GOOD -> {
                            if (step + 1 >= steps.size) {
                                nextState = LearningState.REVIEW
                                nextStep = null
                                val days = nextIntervalDays(newStability, factor, decay, config)
                                nextInterval = Duration.ofDays(days.toLong())
                            } else {
                                nextState = LearningState.RELEARNING
                                nextStep = step + 1
                                nextInterval = Duration.ofSeconds(steps[step + 1])
                            }
                        }
                        RecallGrade.EASY -> {
                            nextState = LearningState.REVIEW
                            nextStep = null
                            val days = nextIntervalDays(newStability, factor, decay, config)
                            nextInterval = Duration.ofDays(days.toLong())
                        }
                    }
                }
            }
        }

        if (applyFuzz && nextState == LearningState.REVIEW) {
            nextInterval = fuzzInterval(nextInterval, config.maximumIntervalDays)
        }

        val nextDue = now.plus(nextInterval)
        val isLapse = prev.learningState == LearningState.REVIEW && grade == RecallGrade.AGAIN
        val updatedState = SchedulerMemoryState(
            stability = newStability,
            difficulty = newDifficulty,
            learningState = nextState,
            learningStep = nextStep,
            lastReviewAtMillis = now.toEpochMilli(),
            dueAtMillis = nextDue.toEpochMilli(),
            scheduledIntervalMs = nextInterval.toMillis(),
            reviewCount = prev.reviewCount + 1,
            lapseCount = prev.lapseCount + if (isLapse) 1 else 0,
            schedulerVersion = config.schedulerVersion.id,
            schedulerPresetId = prev.schedulerPresetId,
            schedulerSpecificState = prev.schedulerSpecificState + mapOf(
                "parametersVersion" to config.parametersVersion,
                "decay" to w[20].toString(),
            ),
            updatedAtMillis = now.toEpochMilli(),
        )

        return SchedulerOutput(
            updatedState = updatedState,
            nextDueAt = nextDue,
            scheduledIntervalMs = nextInterval.toMillis(),
            retrievabilityAtReview = currentRetrievability,
            schedulerVersion = config.schedulerVersion.id,
            parametersVersion = config.parametersVersion,
            metadata = mapOf(
                "elapsedDays" to (daysSinceLastReview?.toString() ?: "0"),
                "fuzzed" to (applyFuzz && nextState == LearningState.REVIEW).toString(),
            ),
        )
    }

    private fun clampStability(s: Double): Double = max(s, Fsrs6Parameters.STABILITY_MIN)

    private fun clampDifficulty(d: Double): Double =
        d.coerceIn(Fsrs6Parameters.MIN_DIFFICULTY, Fsrs6Parameters.MAX_DIFFICULTY)

    private fun initialStability(w: List<Double>, grade: RecallGrade): Double =
        clampStability(w[grade.numericValue - 1])

    private fun initialDifficulty(w: List<Double>, grade: RecallGrade, clamp: Boolean): Double {
        val raw = w[4] - E.pow(w[5] * (grade.numericValue - 1)) + 1.0
        return if (clamp) clampDifficulty(raw) else raw
    }

    private fun shortTermStability(
        w: List<Double>,
        stability: Double,
        grade: RecallGrade,
        version: SchedulerVersion,
    ): Double {
        var factor = exp(w[17] * (grade.numericValue - 3 + w[18])) * stability.pow(-w[19])
        val clampHard = version == SchedulerVersion.FSRS_6_1_0
        if (grade == RecallGrade.GOOD || grade == RecallGrade.EASY || (clampHard && grade == RecallGrade.HARD)) {
            factor = max(factor, 1.0)
        }
        return clampStability(stability * factor)
    }

    private fun nextDifficulty(
        w: List<Double>,
        difficulty: Double,
        grade: RecallGrade,
        version: SchedulerVersion,
    ): Double {
        val clampEasyTarget = version == SchedulerVersion.FSRS_6_0_0
        val arg1 = initialDifficulty(w, RecallGrade.EASY, clamp = clampEasyTarget)
        val deltaD = -w[6] * (grade.numericValue - 3)
        val damped = (10.0 - difficulty) * deltaD / 9.0
        val arg2 = difficulty + damped
        val reverted = w[7] * arg1 + (1.0 - w[7]) * arg2
        return clampDifficulty(reverted)
    }

    private fun nextForgetStability(
        w: List<Double>,
        difficulty: Double,
        stability: Double,
        retrievability: Double,
    ): Double {
        val longTerm = w[11] *
            difficulty.pow(-w[12]) *
            ((stability + 1.0).pow(w[13]) - 1.0) *
            exp((1.0 - retrievability) * w[14])
        val shortTerm = stability / exp(w[17] * w[18])
        return min(longTerm, shortTerm)
    }

    private fun nextRecallStability(
        w: List<Double>,
        difficulty: Double,
        stability: Double,
        retrievability: Double,
        grade: RecallGrade,
    ): Double {
        val hardPenalty = if (grade == RecallGrade.HARD) w[15] else 1.0
        val easyBonus = if (grade == RecallGrade.EASY) w[16] else 1.0
        return stability * (
            1.0 +
                exp(w[8]) *
                (11.0 - difficulty) *
                stability.pow(-w[9]) *
                (exp((1.0 - retrievability) * w[10]) - 1.0) *
                hardPenalty *
                easyBonus
            )
    }

    private fun nextStability(
        w: List<Double>,
        difficulty: Double,
        stability: Double,
        retrievability: Double,
        grade: RecallGrade,
    ): Double {
        val raw = if (grade == RecallGrade.AGAIN) {
            nextForgetStability(w, difficulty, stability, retrievability)
        } else {
            nextRecallStability(w, difficulty, stability, retrievability, grade)
        }
        return clampStability(raw)
    }

    private fun nextIntervalDays(
        stability: Double,
        factor: Double,
        decay: Double,
        config: SchedulerConfiguration,
    ): Int {
        val raw = (stability / factor) * (config.desiredRetention.pow(1.0 / decay) - 1.0)
        return raw.roundToInt().coerceIn(1, config.maximumIntervalDays)
    }

    private fun fuzzInterval(interval: Duration, maxIntervalDays: Int): Duration {
        val intervalDays = interval.toDays().toInt()
        if (intervalDays < 2.5) return interval
        var delta = 1.0
        for (range in fuzzRanges) {
            delta += range.factor * max(min(intervalDays.toDouble(), range.end) - range.start, 0.0)
        }
        var minIvl = (intervalDays - delta).roundToInt()
        var maxIvl = (intervalDays + delta).roundToInt()
        minIvl = max(2, minIvl)
        maxIvl = min(maxIvl, maxIntervalDays)
        minIvl = min(minIvl, maxIvl)

        val unit = randomUnitDouble().coerceIn(0.0, 0.999999999999)
        val chosen = floor(unit * (maxIvl - minIvl + 1) + minIvl).toInt().coerceAtMost(maxIntervalDays)
        return Duration.ofDays(chosen.toLong())
    }
}
