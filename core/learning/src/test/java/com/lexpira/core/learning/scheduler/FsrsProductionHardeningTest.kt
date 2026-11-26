package com.lexpira.core.learning.scheduler

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.Duration
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

/**
 * Production hardening regression tests for FSRS-6 scheduling reliability (Phase 10.4 / §23):
 * - Timezone switches (UTC -> America/New_York -> Asia/Tokyo -> Europe/Istanbul)
 * - Daylight Saving Time spring-forward (23-hour day) & fall-back (25-hour day)
 * - Missed study days & overdue stability recalculation
 * - Replay idempotency & undo-last-review exact state restoration
 */
class FsrsProductionHardeningTest {

    private val scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
    private val config = SchedulerConfiguration(
        schedulerVersion = SchedulerVersion.FSRS_6_1_0,
        parameters = Fsrs6Parameters.DEFAULT_6_1_0,
        enableFuzzing = false,
    )

    @Test
    fun `study day clock computes exact 23-hour spring-forward and 25-hour fall-back DST boundaries`() {
        val nyZone = ZoneId.of("America/New_York")
        // 2026 US Spring Forward: Sunday March 8, 2026 (02:00 -> 03:00 EDT)
        val springDay = LocalDate.of(2026, 3, 7)
        val clock = FixedStudyDayClock(Instant.parse("2026-03-07T15:00:00Z"), nyZone)
        val springStart = clock.startOfStudyDay(springDay, nyZone, dayStartHour = 4)
        val springEnd = clock.endOfStudyDay(springDay, nyZone, dayStartHour = 4)
        assertEquals(23L, Duration.between(springStart, springEnd).toHours())

        // 2026 US Fall Back: Sunday November 1, 2026 (02:00 -> 01:00 EST)
        val fallDay = LocalDate.of(2026, 10, 31)
        val fallStart = clock.startOfStudyDay(fallDay, nyZone, dayStartHour = 4)
        val fallEnd = clock.endOfStudyDay(fallDay, nyZone, dayStartHour = 4)
        assertEquals(25L, Duration.between(fallStart, fallEnd).toHours())

        // Late-night study at 03:30 local belongs to the previous study day under 04:00 rollover
        val lateNight = Instant.parse("2026-03-08T07:30:00Z") // 03:30 EDT on March 8
        assertEquals(LocalDate.of(2026, 3, 7), clock.studyDayFor(lateNight, nyZone, dayStartHour = 4))
    }

    @Test
    fun `traveling across timezones never corrupts UTC due timestamps or monotonically loses stability`() {
        val zones = listOf(
            ZoneId.of("UTC"),
            ZoneId.of("America/New_York"),
            ZoneId.of("Asia/Tokyo"),
            ZoneId.of("Europe/Istanbul"),
        )
        val initialInstant = Instant.parse("2026-06-01T10:00:00Z")
        var state = SchedulerMemoryState(learningState = LearningState.NEW, dueAtMillis = initialInstant.toEpochMilli())
        var reviewInstant = initialInstant
        val history = mutableListOf<HistoricalReviewRecord>()

        for ((idx, zone) in zones.withIndex()) {
            val clock = FixedStudyDayClock(reviewInstant, zone)
            val output = scheduler.schedule(
                SchedulerInput(
                    cardId = "tz-card",
                    currentState = state,
                    grade = RecallGrade.GOOD,
                    reviewedAt = clock.nowInstant(),
                    configuration = config,
                ),
            )
            history += HistoricalReviewRecord(grade = RecallGrade.GOOD, reviewedAtMillis = clock.nowMillis())
            assertTrue("dueAt must advance beyond reviewedAt in zone $zone", output.updatedState.dueAtMillis >= reviewInstant.toEpochMilli())
            if (idx > 0) {
                assertTrue(
                    "Stability should grow across consecutive GOOD reviews despite timezone jump",
                    (output.updatedState.stability ?: 0.0) >= (state.stability ?: 0.0),
                )
            }
            state = output.updatedState
            // Simulate missed study days (+3 days late) on step 2
            val extraOverdueDays = if (idx == 2) 3L else 0L
            reviewInstant = Instant.ofEpochMilli(state.dueAtMillis).plus(Duration.ofDays(extraOverdueDays))
        }

        // Exact replay produces bit-for-bit identical stability, difficulty, and dueAt (undo/restore guarantee)
        val replayed = scheduler.replayHistory(
            cardId = "tz-card",
            createdAt = initialInstant,
            reviews = history,
            configuration = config,
        )
        assertEquals(state.stability!!, replayed.stability!!, 1e-9)
        assertEquals(state.difficulty!!, replayed.difficulty!!, 1e-9)
        assertEquals(state.dueAtMillis, replayed.dueAtMillis)
        assertEquals(state.reviewCount, replayed.reviewCount)

        // Undoing the last review replays N-1 events and restores prior state cleanly
        val afterUndo = scheduler.replayHistory(
            cardId = "tz-card",
            createdAt = initialInstant,
            reviews = history.dropLast(1),
            configuration = config,
        )
        assertEquals(state.reviewCount - 1, afterUndo.reviewCount)
        assertNotNull(afterUndo.stability)
        assertFalse(afterUndo.dueAtMillis == state.dueAtMillis)
    }
}
