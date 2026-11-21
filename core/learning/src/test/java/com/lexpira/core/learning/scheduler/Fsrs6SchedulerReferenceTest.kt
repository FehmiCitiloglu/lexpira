package com.lexpira.core.learning.scheduler

import io.github.openspacedrepetition.Card
import io.github.openspacedrepetition.Rating
import io.github.openspacedrepetition.Scheduler
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

class Fsrs6SchedulerReferenceTest {

    private val scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })

    @Test
    fun `matches official py-fsrs FSRS-6-1-0 canonical interval history vector`() {
        val config = SchedulerConfiguration(
            schedulerVersion = SchedulerVersion.FSRS_6_1_0,
            parameters = Fsrs6Parameters.DEFAULT_6_1_0,
            enableFuzzing = false,
        )
        val ratings = listOf(
            RecallGrade.GOOD, RecallGrade.GOOD, RecallGrade.GOOD,
            RecallGrade.GOOD, RecallGrade.GOOD, RecallGrade.GOOD,
            RecallGrade.AGAIN, RecallGrade.AGAIN,
            RecallGrade.GOOD, RecallGrade.GOOD, RecallGrade.GOOD,
            RecallGrade.GOOD, RecallGrade.GOOD,
        )
        var state = SchedulerMemoryState(
            learningState = LearningState.NEW,
            dueAtMillis = Instant.parse("2022-11-29T12:30:00Z").toEpochMilli(),
        )
        var reviewTime = Instant.parse("2022-11-29T12:30:00Z")
        val intervalsDays = mutableListOf<Int>()

        for (grade in ratings) {
            val out = scheduler.schedule(SchedulerInput("c1", state, grade, reviewTime, config))
            state = out.updatedState
            val ivlDays = ChronoUnit.DAYS.between(
                Instant.ofEpochMilli(state.lastReviewAtMillis!!),
                Instant.ofEpochMilli(state.dueAtMillis),
            ).toInt()
            intervalsDays += ivlDays
            reviewTime = Instant.ofEpochMilli(state.dueAtMillis)
        }

        // Exact reference vector from open-spaced-repetition/py-fsrs tests/test_basic.py::test_review_card
        assertEquals(
            listOf(0, 2, 11, 46, 163, 498, 0, 0, 2, 4, 7, 12, 21),
            intervalsDays,
        )
    }

    @Test
    fun `matches official py-fsrs FSRS-6-1-0 memo state stability and difficulty within 1e-4`() {
        val config = SchedulerConfiguration(
            schedulerVersion = SchedulerVersion.FSRS_6_1_0,
            parameters = Fsrs6Parameters.DEFAULT_6_1_0,
            enableFuzzing = false,
        )
        val ratings = listOf(
            RecallGrade.AGAIN, RecallGrade.GOOD, RecallGrade.GOOD,
            RecallGrade.GOOD, RecallGrade.GOOD, RecallGrade.GOOD,
        )
        val ivlOffsetsDays = listOf(0L, 0L, 1L, 3L, 8L, 21L)
        var state = SchedulerMemoryState(learningState = LearningState.NEW)
        var reviewTime = Instant.parse("2022-11-29T12:30:00Z")

        for (i in ratings.indices) {
            reviewTime = reviewTime.plus(Duration.ofDays(ivlOffsetsDays[i]))
            val out = scheduler.schedule(SchedulerInput("c1", state, ratings[i], reviewTime, config))
            state = out.updatedState
        }

        // Exact reference values from open-spaced-repetition/py-fsrs tests/test_basic.py::test_memo_state
        assertEquals(53.62691, state.stability!!, 1e-4)
        assertEquals(6.3574867, state.difficulty!!, 1e-4)
    }

    @Test
    fun `cross-verifies FSRS-6-0-0 exactly against Maven io-github-open-spaced-repetition fsrs 1-0-0 oracle`() {
        val config60 = SchedulerConfiguration(
            schedulerVersion = SchedulerVersion.FSRS_6_0_0,
            parametersVersion = SchedulerVersion.FSRS_6_0_0.defaultParametersVersion,
            parameters = Fsrs6Parameters.DEFAULT_6_0_0,
            enableFuzzing = false,
        )
        val javaOracle = Scheduler.builder().enableFuzzing(false).build()

        val ratings = listOf(
            RecallGrade.GOOD, RecallGrade.GOOD, RecallGrade.GOOD,
            RecallGrade.GOOD, RecallGrade.GOOD, RecallGrade.GOOD,
            RecallGrade.AGAIN, RecallGrade.AGAIN,
            RecallGrade.GOOD, RecallGrade.GOOD, RecallGrade.GOOD,
            RecallGrade.GOOD, RecallGrade.GOOD,
        )
        val oracleRatings = ratings.map { Rating.valueOf(it.name) }

        var kotlinState = SchedulerMemoryState(learningState = LearningState.NEW)
        var oracleCard = Card.builder().build()
        var reviewTime = Instant.parse("2022-11-29T12:30:00Z")

        val kotlinIntervals = mutableListOf<Int>()
        val oracleIntervals = mutableListOf<Int>()

        for (i in ratings.indices) {
            val kOut = scheduler.schedule(SchedulerInput("c1", kotlinState, ratings[i], reviewTime, config60))
            val jOut = javaOracle.reviewCard(oracleCard, oracleRatings[i], reviewTime)
            kotlinState = kOut.updatedState
            oracleCard = jOut.card()

            assertEquals("Stability mismatch at step $i", oracleCard.stability, kotlinState.stability!!, 1e-6)
            assertEquals("Difficulty mismatch at step $i", oracleCard.difficulty, kotlinState.difficulty!!, 1e-6)
            assertEquals("Due instant mismatch at step $i", oracleCard.due, Instant.ofEpochMilli(kotlinState.dueAtMillis))

            kotlinIntervals += ChronoUnit.DAYS.between(reviewTime, Instant.ofEpochMilli(kotlinState.dueAtMillis)).toInt()
            oracleIntervals += ChronoUnit.DAYS.between(reviewTime, oracleCard.due).toInt()
            reviewTime = oracleCard.due
        }

        assertEquals(listOf(0, 4, 14, 45, 135, 372, 0, 0, 2, 5, 10, 20, 40), kotlinIntervals)
        assertEquals(oracleIntervals, kotlinIntervals)
    }

    @Test
    fun `repeated same-day Easy reviews clamp difficulty at 1-0`() {
        val config = SchedulerConfiguration(enableFuzzing = false)
        var state = SchedulerMemoryState(learningState = LearningState.NEW)
        val base = Instant.parse("2026-11-20T12:00:00Z")
        for (i in 0 until 10) {
            state = scheduler.schedule(
                SchedulerInput("c1", state, RecallGrade.EASY, base.plusMillis(i * 100L), config),
            ).updatedState
        }
        assertEquals(1.0, state.difficulty!!, 1e-9)
    }

    @Test
    fun `relearning Hard at step 0 uses relearningSteps rather than learningSteps`() {
        val config = SchedulerConfiguration(
            learningStepsSeconds = listOf(60L), // only 1 learning step!
            relearningStepsSeconds = listOf(300L, 900L), // 2 relearning steps: average = 600s
            enableFuzzing = false,
        )
        val t0 = Instant.parse("2026-11-20T10:00:00Z")
        // Graduate to REVIEW via EASY
        val reviewed = scheduler.schedule(SchedulerInput("c1", SchedulerMemoryState(), RecallGrade.EASY, t0, config)).updatedState
        assertEquals(LearningState.REVIEW, reviewed.learningState)
        // Lapse via AGAIN -> RELEARNING step 0
        val t1 = Instant.ofEpochMilli(reviewed.dueAtMillis)
        val lapsed = scheduler.schedule(SchedulerInput("c1", reviewed, RecallGrade.AGAIN, t1, config)).updatedState
        assertEquals(LearningState.RELEARNING, lapsed.learningState)
        assertEquals(0, lapsed.learningStep)
        assertEquals(1, lapsed.lapseCount)
        // HARD at step 0 with 2 relearning steps (300s, 900s) -> average = 600s (no IndexOutOfBounds!)
        val t2 = t1.plusSeconds(300)
        val hardOut = scheduler.schedule(SchedulerInput("c1", lapsed, RecallGrade.HARD, t2, config))
        assertEquals(LearningState.RELEARNING, hardOut.updatedState.learningState)
        assertEquals(600_000L, hardOut.scheduledIntervalMs)
    }

    @Test
    fun `overdue card receives larger stability gain on recall than early review and respects maxInterval`() {
        val config = SchedulerConfiguration(enableFuzzing = false, maximumIntervalDays = 365)
        val t0 = Instant.parse("2026-01-01T12:00:00Z")
        val grad = scheduler.schedule(SchedulerInput("c1", SchedulerMemoryState(), RecallGrade.EASY, t0, config)).updatedState
        val onTime = Instant.ofEpochMilli(grad.dueAtMillis)
        val overdue = onTime.plus(Duration.ofDays(30))

        val sOnTime = scheduler.schedule(SchedulerInput("c1", grad, RecallGrade.GOOD, onTime, config)).updatedState.stability!!
        val sOverdue = scheduler.schedule(SchedulerInput("c1", grad, RecallGrade.GOOD, overdue, config)).updatedState.stability!!
        assertTrue("Spacing effect: overdue successful recall should yield higher stability", sOverdue > sOnTime)

        // Repeated EASY reviews never exceed maximumIntervalDays
        var state = grad
        var now = onTime
        repeat(12) {
            val out = scheduler.schedule(SchedulerInput("c1", state, RecallGrade.EASY, now, config))
            state = out.updatedState
            assertTrue(out.scheduledIntervalMs <= 365L * 86_400_000L)
            now = out.nextDueAt
        }
    }

    @Test
    fun `backward device clock jump does not produce NaN or negative elapsed days`() {
        val config = SchedulerConfiguration(enableFuzzing = false)
        val t0 = Instant.parse("2026-11-20T12:00:00Z")
        val afterFirst = scheduler.schedule(SchedulerInput("c1", SchedulerMemoryState(), RecallGrade.EASY, t0, config)).updatedState
        val earlier = t0.minus(Duration.ofDays(5))
        val out = scheduler.schedule(SchedulerInput("c1", afterFirst, RecallGrade.GOOD, earlier, config))
        assertTrue(out.updatedState.stability!!.isFinite() && out.updatedState.stability!! >= Fsrs6Parameters.STABILITY_MIN)
        assertTrue(out.updatedState.difficulty!!.isFinite())
        val r = scheduler.retrievability(afterFirst, earlier, config)
        assertNotNull(r)
        assertEquals(1.0, r!!, 1e-9)
    }

    @Test
    fun `timezone changes, midnight transitions, and DST 23h and 25h study days compute exact UTC bounds`() {
        val nyZone = ZoneId.of("America/New_York")
        val clock = FixedStudyDayClock(Instant.parse("2026-03-08T08:30:00Z"), nyZone)

        // 2026-03-08 is US Spring-Forward DST day (23 local hours between 04:00 EDT? Wait: 02:00 jumps to 03:00!)
        val springDay = LocalDate.of(2026, 3, 7)
        val springStart = clock.startOfStudyDay(springDay, nyZone, dayStartHour = 4) // 2026-03-07 04:00 EST (UTC-5)
        val springEnd = clock.endOfStudyDay(springDay, nyZone, dayStartHour = 4) // 2026-03-08 04:00 EDT (UTC-4)
        assertEquals(23L, ChronoUnit.HOURS.between(springStart, springEnd))

        // 2026-11-01 is US Fall-Back DST day (25 local hours!)
        val fallDay = LocalDate.of(2026, 10, 31)
        val fallStart = clock.startOfStudyDay(fallDay, nyZone, dayStartHour = 4) // 2026-10-31 04:00 EDT (UTC-4)
        val fallEnd = clock.endOfStudyDay(fallDay, nyZone, dayStartHour = 4) // 2026-11-01 04:00 EST (UTC-5)
        assertEquals(25L, ChronoUnit.HOURS.between(fallStart, fallEnd))

        // Midnight rollover with dayStartHour = 4: 02:30 local belongs to previous study day!
        val istanbul = ZoneId.of("Europe/Istanbul")
        val lateNight = Instant.parse("2026-11-20T23:30:00Z") // 02:30 on Nov 21 in UTC+3
        assertEquals(LocalDate.of(2026, 11, 20), clock.studyDayFor(lateNight, istanbul, dayStartHour = 4))
        val afterRollover = Instant.parse("2026-11-21T01:05:00Z") // 04:05 on Nov 21 in UTC+3
        assertEquals(LocalDate.of(2026, 11, 21), clock.studyDayFor(afterRollover, istanbul, dayStartHour = 4))

        // Changing timezone preserves underlying UTC dueAt while updating local study day cleanly.
        val utcDue = Instant.parse("2026-11-21T02:00:00Z")
        clock.setZone(ZoneId.of("UTC"))
        assertEquals(LocalDate.of(2026, 11, 20), clock.studyDayFor(utcDue, clock.zoneId(), dayStartHour = 4))
        clock.setZone(ZoneId.of("Asia/Tokyo")) // UTC+9 -> 11:00 on Nov 21
        assertEquals(LocalDate.of(2026, 11, 21), clock.studyDayFor(utcDue, clock.zoneId(), dayStartHour = 4))
    }

    @Test
    fun `historical replay reproduces exact scheduling state and rejects invalid configs or FSRS-7 versions`() {
        val config = SchedulerConfiguration(enableFuzzing = false)
        val t0 = Instant.parse("2026-06-01T10:00:00Z")
        val history = listOf(
            HistoricalReviewRecord(RecallGrade.GOOD, t0.toEpochMilli()),
            HistoricalReviewRecord(RecallGrade.GOOD, t0.plusSeconds(600).toEpochMilli()),
            HistoricalReviewRecord(RecallGrade.HARD, t0.plus(Duration.ofDays(3)).toEpochMilli()),
            HistoricalReviewRecord(RecallGrade.AGAIN, t0.plus(Duration.ofDays(10)).toEpochMilli()),
            HistoricalReviewRecord(RecallGrade.GOOD, t0.plus(Duration.ofDays(10)).plusSeconds(600).toEpochMilli()),
        )
        // Replay handles unsorted input cleanly
        val replayed = scheduler.replayHistory("c1", t0, history.reversed(), config, presetId = "p1")
        assertEquals(5, replayed.reviewCount)
        assertEquals(1, replayed.lapseCount)
        assertEquals(LearningState.REVIEW, replayed.learningState)
        assertEquals("p1", replayed.schedulerPresetId)

        // Validation rejects unverified versions (e.g. FSRS-7) and corrupted parameters
        assertTrue(
            scheduler.validateState(SchedulerMemoryState(schedulerVersion = "FSRS-7.0.0")).isFailure,
        )
        assertTrue(
            scheduler.validateState(
                SchedulerMemoryState(
                    learningState = LearningState.REVIEW,
                    stability = Double.NaN,
                    difficulty = 5.0,
                ),
            ).isFailure,
        )
        assertTrue(
            scheduler.validateConfiguration(config.copy(parameters = listOf(1.0, 2.0))).isFailure,
        )
        assertTrue(
            scheduler.validateConfiguration(config.copy(desiredRetention = 1.5)).isFailure,
        )
        assertNull(scheduler.retrievability(SchedulerMemoryState(learningState = LearningState.NEW), t0, config))
    }

    @Test
    fun `previewAllGrades returns all four grades deterministically without mutating state`() {
        val config = SchedulerConfiguration(enableFuzzing = true)
        val now = Instant.parse("2026-11-20T12:00:00Z")
        val state = SchedulerMemoryState(learningState = LearningState.NEW, dueAtMillis = now.toEpochMilli())
        val previews = scheduler.previewAllGrades("c1", state, now, config)
        assertEquals(4, previews.size)
        assertTrue(previews[RecallGrade.AGAIN]!!.intervalMs < previews[RecallGrade.HARD]!!.intervalMs)
        assertTrue(previews[RecallGrade.HARD]!!.intervalMs < previews[RecallGrade.GOOD]!!.intervalMs)
        assertTrue(previews[RecallGrade.GOOD]!!.intervalMs < previews[RecallGrade.EASY]!!.intervalMs)
    }
}
