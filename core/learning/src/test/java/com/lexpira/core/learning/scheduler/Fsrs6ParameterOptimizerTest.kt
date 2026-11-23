package com.lexpira.core.learning.scheduler

import com.lexpira.core.learning.domain.ReviewEvent
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Instant
import kotlin.math.pow
import kotlin.random.Random

class Fsrs6ParameterOptimizerTest {

    private val scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
    private val optimizer = Fsrs6ParameterOptimizer(scheduler)
    private val simulator = WorkloadSimulator(scheduler)

    @Test
    fun `enforces 400-review low-data guard and leaves baseline parameters untouched`() {
        val smallLog = generateSyntheticReviews(
            cardCount = 40,
            reviewsPerCard = 5, // 200 reviews < 400
            trueParameters = shiftedHarderParameters(),
            seed = 101L,
        )
        assertEquals(200, smallLog.size)

        val report = optimizer.optimize(reviews = smallLog)
        assertTrue(report.insufficientData)
        assertFalse(report.improved)
        assertEquals(Fsrs6Parameters.DEFAULT_6_1_0, report.optimizedParameters)
        assertEquals(0, report.iterationsRun)
    }

    @Test
    fun `improves LogLoss on synthetic shifted FSRS-6 review history and passes strict validation`() {
        val trueParams = shiftedHarderParameters()
        val syntheticLog = generateSyntheticReviews(
            cardCount = 120,
            reviewsPerCard = 6, // 720 reviews >= 400
            trueParameters = trueParams,
            seed = 2026L,
        )
        assertTrue(syntheticLog.size >= 400)

        val report = optimizer.optimize(
            reviews = syntheticLog,
            baselineParameters = Fsrs6Parameters.DEFAULT_6_1_0,
        )

        assertFalse(report.insufficientData)
        assertTrue(
            "Expected optimized LogLoss (${report.optimizedLogLoss}) < baseline (${report.baselineLogLoss})",
            report.improved && report.optimizedLogLoss < report.baselineLogLoss,
        )
        assertEquals(21, report.optimizedParameters.size)

        val validation = scheduler.validateConfiguration(
            SchedulerConfiguration(
                schedulerVersion = SchedulerVersion.FSRS_6_1_0,
                parameters = report.optimizedParameters,
                parametersVersion = "fsrs-6.1.0-optimized-test",
            ),
        )
        assertTrue("Optimized parameters must pass Fsrs6Scheduler validation", validation.isSuccess)
    }

    @Test
    fun `90-day workload simulator is deterministic and scales monotonically with desired retention`() {
        val now = Instant.parse("2026-11-23T08:00:00Z").toEpochMilli()
        val initialCards = (1..25).map { idx ->
            SchedulerMemoryState(
                stability = 3.0 + idx * 0.4,
                difficulty = 5.5,
                learningState = LearningState.REVIEW,
                lastReviewAtMillis = now - 2L * 86_400_000L,
                dueAtMillis = now + (idx % 5) * 86_400_000L,
                reviewCount = 3,
                updatedAtMillis = now,
            )
        }

        val lowRetention = simulator.simulate(
            existingStates = initialCards,
            configuration = SchedulerConfiguration(desiredRetention = 0.80),
            newCardsPerDay = 8,
            horizonDays = 90,
            nowMillis = now,
            seed = 777L,
        )
        val lowRetentionRepeat = simulator.simulate(
            existingStates = initialCards,
            configuration = SchedulerConfiguration(desiredRetention = 0.80),
            newCardsPerDay = 8,
            horizonDays = 90,
            nowMillis = now,
            seed = 777L,
        )
        val highRetention = simulator.simulate(
            existingStates = initialCards,
            configuration = SchedulerConfiguration(desiredRetention = 0.95),
            newCardsPerDay = 8,
            horizonDays = 90,
            nowMillis = now,
            seed = 777L,
        )

        assertEquals(90, lowRetention.dailyPoints.size)
        assertEquals(lowRetention.totalReviewsInHorizon, lowRetentionRepeat.totalReviewsInHorizon)
        assertTrue(
            "95% retention (${highRetention.totalReviewsInHorizon}) must require more reviews than 80% (${lowRetention.totalReviewsInHorizon})",
            highRetention.totalReviewsInHorizon > lowRetention.totalReviewsInHorizon,
        )
        assertTrue(
            "95% retention should retain more cards at day 90 (${highRetention.estimatedRetainedCardsAtEnd} vs ${lowRetention.estimatedRetainedCardsAtEnd})",
            highRetention.estimatedRetainedCardsAtEnd > lowRetention.estimatedRetainedCardsAtEnd,
        )
    }

    /**
     * A valid FSRS-6 parameter set representing a learner with much faster forgetting than default
     * (smaller initial stabilities and steeper decay w[20]), so default weights systematically
     * overestimate retrievability and the optimizer has clear signal to fit.
     */
    private fun shiftedHarderParameters(): List<Double> = listOf(
        0.08, 0.35, 0.85, 2.5,
        7.8, 0.95, 2.8, 0.05,
        1.1, 0.25, 0.65, 1.1,
        0.09, 0.22, 1.3, 0.5,
        1.5, 0.45, 0.12, 0.08,
        0.55,
    )

    private fun generateSyntheticReviews(
        cardCount: Int,
        reviewsPerCard: Int,
        trueParameters: List<Double>,
        seed: Long,
    ): List<ReviewEvent> {
        val rng = Random(seed)
        val trueConfig = SchedulerConfiguration(
            schedulerVersion = SchedulerVersion.FSRS_6_1_0,
            parameters = trueParameters,
            learningStepsSeconds = emptyList(),
            relearningStepsSeconds = emptyList(),
            enableFuzzing = false,
            desiredRetention = 0.88,
        )
        val baseMillis = Instant.parse("2026-01-01T09:00:00Z").toEpochMilli()
        val dayMs = 86_400_000L
        val events = mutableListOf<ReviewEvent>()
        var seq = 0

        for (c in 0 until cardCount) {
            val cardId = "synth-card-$c"
            var currentTime = baseMillis + c * dayMs
            var state = SchedulerMemoryState(
                learningState = LearningState.NEW,
                dueAtMillis = currentTime,
                updatedAtMillis = currentTime,
            )

            for (rIdx in 0 until reviewsPerCard) {
                val grade = if (rIdx == 0) {
                    if (rng.nextDouble() < 0.75) RecallGrade.GOOD else RecallGrade.HARD
                } else {
                    val r = scheduler.retrievability(state, Instant.ofEpochMilli(currentTime), trueConfig) ?: 0.5
                    if (rng.nextDouble() <= r) {
                        if (rng.nextDouble() < 0.8) RecallGrade.GOOD else RecallGrade.EASY
                    } else {
                        RecallGrade.AGAIN
                    }
                }
                val before = state
                val out = scheduler.schedule(
                    SchedulerInput(
                        cardId = cardId,
                        currentState = state,
                        grade = grade,
                        reviewedAt = Instant.ofEpochMilli(currentTime),
                        configuration = trueConfig,
                    ),
                )
                state = out.updatedState
                events += ReviewEvent(
                    id = "ev-${++seq}",
                    cardId = cardId,
                    sessionId = "sess-1",
                    grade = grade,
                    reviewedAtMillis = currentTime,
                    studyDay = "2026-01-01",
                    timeZoneId = "UTC",
                    previousDueAtMillis = before.dueAtMillis,
                    newDueAtMillis = state.dueAtMillis,
                    schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
                    parametersVersion = "synth",
                    previousStateSnapshot = before,
                    resultingStateSnapshot = state,
                    responseDurationMs = 1500L,
                )
                // Advance time by a mix of 2..14 days to sample the forgetting curve broadly.
                val jumpDays = (2 + rng.nextInt(13)).toLong()
                currentTime += jumpDays * dayMs
            }
        }
        return events
    }
}
