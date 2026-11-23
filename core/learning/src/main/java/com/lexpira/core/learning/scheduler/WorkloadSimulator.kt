package com.lexpira.core.learning.scheduler

import java.time.Instant
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * Projected workload for a single day inside a 90-day FSRS-6 forecast.
 */
data class SimulatedDayWorkload(
    val dayOffset: Int,
    val dueReviews: Int,
    val newCardsIntroduced: Int,
) {
    val totalReviews: Int get() = dueReviews + newCardsIntroduced
}

/**
 * Deterministic 90-day FSRS-6 daily workload forecast for a candidate retention target.
 */
data class WorkloadSimulationResult(
    val desiredRetention: Double,
    val horizonDays: Int,
    val newCardsPerDay: Int,
    val dailyPoints: List<SimulatedDayWorkload>,
    val averageDailyReviews: Double,
    val peakDailyReviews: Int,
    val totalReviewsInHorizon: Int,
    val estimatedRetainedCardsAtEnd: Int,
)

/**
 * Deterministic 90-day FSRS-6 workload simulator (Phase 6.4).
 *
 * Lets the learner sweep desired retention (`75%..97%`) and daily new-card pace to visualize
 * projected daily review burden vs. long-term retained knowledge before committing a preset.
 */
class WorkloadSimulator(
    private val scheduler: SpacedRepetitionScheduler = Fsrs6Scheduler(),
) {
    private data class SimCard(
        val id: String,
        var state: SchedulerMemoryState,
    )

    fun simulate(
        existingStates: List<SchedulerMemoryState>,
        configuration: SchedulerConfiguration,
        newCardsPerDay: Int = 10,
        maxReviewsPerDay: Int = 500,
        horizonDays: Int = DEFAULT_HORIZON_DAYS,
        nowMillis: Long,
        seed: Long = DEFAULT_SEED,
    ): WorkloadSimulationResult {
        val clampedHorizon = horizonDays.coerceIn(7, 365)
        val clampedRetention = configuration.desiredRetention.coerceIn(0.75, 0.97)
        val simConfig = configuration.copy(
            desiredRetention = clampedRetention,
            // Simulate day-level retention dynamics cleanly without intra-day step loops.
            learningStepsSeconds = emptyList(),
            relearningStepsSeconds = emptyList(),
            enableFuzzing = false,
        )
        val rng = Random(seed)

        val cards = existingStates.mapIndexed { idx, st ->
            SimCard(id = "sim-existing-$idx", state = st)
        }.toMutableList()
        var nextSyntheticId = 0

        val points = ArrayList<SimulatedDayWorkload>(clampedHorizon)

        for (day in 0 until clampedHorizon) {
            val dayStartMillis = nowMillis + day * DAY_MS
            val dayEndMillis = dayStartMillis + DAY_MS - 1L
            val dayInstant = Instant.ofEpochMilli(dayStartMillis)

            // 1. Existing due review cards
            val dueReviewCards = cards.filter {
                it.state.learningState != LearningState.NEW && it.state.dueAtMillis <= dayEndMillis
            }.sortedBy { it.state.dueAtMillis }

            var dueCount = 0
            for (card in dueReviewCards) {
                if (dueCount >= maxReviewsPerDay) break
                val r = scheduler.retrievability(card.state, dayInstant, simConfig) ?: clampedRetention
                val grade = sampleRecallGrade(r, rng)
                val out = scheduler.schedule(
                    SchedulerInput(
                        cardId = card.id,
                        currentState = card.state,
                        grade = grade,
                        reviewedAt = dayInstant,
                        configuration = simConfig,
                    ),
                )
                card.state = out.updatedState
                dueCount++
            }

            // 2. Introduce up to newCardsPerDay (from existing NEW queue first, then future intake)
            val newPool = cards.filter { it.state.learningState == LearningState.NEW }
            var introduced = 0
            val newQuota = newCardsPerDay.coerceAtLeast(0)
            for (card in newPool) {
                if (introduced >= newQuota) break
                val grade = sampleNewCardGrade(rng)
                val out = scheduler.schedule(
                    SchedulerInput(
                        cardId = card.id,
                        currentState = card.state,
                        grade = grade,
                        reviewedAt = dayInstant,
                        configuration = simConfig,
                    ),
                )
                card.state = out.updatedState
                introduced++
            }
            while (introduced < newQuota) {
                val id = "sim-new-${nextSyntheticId++}"
                val initial = SchedulerMemoryState(
                    learningState = LearningState.NEW,
                    dueAtMillis = dayStartMillis,
                    schedulerVersion = simConfig.schedulerVersion.id,
                    updatedAtMillis = dayStartMillis,
                )
                val grade = sampleNewCardGrade(rng)
                val out = scheduler.schedule(
                    SchedulerInput(
                        cardId = id,
                        currentState = initial,
                        grade = grade,
                        reviewedAt = dayInstant,
                        configuration = simConfig,
                    ),
                )
                cards += SimCard(id = id, state = out.updatedState)
                introduced++
            }

            points += SimulatedDayWorkload(
                dayOffset = day,
                dueReviews = dueCount,
                newCardsIntroduced = introduced,
            )
        }

        val endInstant = Instant.ofEpochMilli(nowMillis + clampedHorizon * DAY_MS)
        val retainedExpected = cards.sumOf { card ->
            if (card.state.learningState == LearningState.NEW) 0.0
            else scheduler.retrievability(card.state, endInstant, simConfig) ?: 0.0
        }
        val total = points.sumOf { it.totalReviews }
        val peak = points.maxOfOrNull { it.totalReviews } ?: 0
        val avg = if (points.isEmpty()) 0.0 else total.toDouble() / points.size

        return WorkloadSimulationResult(
            desiredRetention = clampedRetention,
            horizonDays = clampedHorizon,
            newCardsPerDay = newCardsPerDay,
            dailyPoints = points,
            averageDailyReviews = avg,
            peakDailyReviews = peak,
            totalReviewsInHorizon = total,
            estimatedRetainedCardsAtEnd = retainedExpected.roundToInt(),
        )
    }

    private fun sampleRecallGrade(retrievability: Double, rng: Random): RecallGrade {
        val u = rng.nextDouble()
        if (u > retrievability) return RecallGrade.AGAIN
        val cond = if (retrievability > 1e-6) u / retrievability else 0.5
        return when {
            cond < 0.14 -> RecallGrade.HARD
            cond < 0.86 -> RecallGrade.GOOD
            else -> RecallGrade.EASY
        }
    }

    private fun sampleNewCardGrade(rng: Random): RecallGrade {
        val u = rng.nextDouble()
        return when {
            u < 0.15 -> RecallGrade.AGAIN
            u < 0.30 -> RecallGrade.HARD
            u < 0.85 -> RecallGrade.GOOD
            else -> RecallGrade.EASY
        }
    }

    companion object {
        const val DEFAULT_HORIZON_DAYS = 90
        const val DEFAULT_SEED = 42_061L
        private const val DAY_MS = 86_400_000L
    }
}
