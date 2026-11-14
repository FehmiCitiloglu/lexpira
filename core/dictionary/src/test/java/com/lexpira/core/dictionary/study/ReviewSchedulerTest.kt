package com.lexpira.core.dictionary.study

import com.lexpira.core.database.entity.VocabularyReviewEntity
import org.junit.Assert.*
import org.junit.Test

class ReviewSchedulerTest {
    @Test fun `good advances one day then six days then growing interval`() {
        val one = ReviewScheduler.next(VocabularyReviewEntity("a", 0), RecallGrade.GOOD, 100)
        val two = ReviewScheduler.next(one, RecallGrade.GOOD, one.dueAt)
        val three = ReviewScheduler.next(two, RecallGrade.GOOD, two.dueAt)
        assertEquals(1, one.intervalDays); assertEquals(6, two.intervalDays); assertTrue(three.intervalDays > 6)
        assertEquals(100 + ReviewScheduler.DAY, one.dueAt)
    }
    @Test fun `again resets successful repetitions and returns in ten minutes`() {
        val next = ReviewScheduler.next(VocabularyReviewEntity("a", 0, 20, 4, 2.5, 2), RecallGrade.AGAIN, 500)
        assertEquals(0, next.repetitions); assertEquals(3, next.lapses); assertEquals(600_500, next.dueAt)
        assertEquals(0, next.intervalDays)
    }
    @Test fun `hard and easy have different future schedules`() {
        val previous = VocabularyReviewEntity("a", 0, 10, 3)
        val hard = ReviewScheduler.next(previous, RecallGrade.HARD, 0)
        val easy = ReviewScheduler.next(previous, RecallGrade.EASY, 0)
        assertTrue(easy.dueAt > hard.dueAt); assertTrue(hard.dueAt > 0)
    }
    @Test fun `ease and interval remain bounded under repeated reviews`() {
        var state = VocabularyReviewEntity("a", 0)
        repeat(100) { state = ReviewScheduler.next(state, RecallGrade.AGAIN, state.dueAt) }
        assertEquals(1.3, state.ease, 0.001)
        repeat(100) { state = ReviewScheduler.next(state, RecallGrade.EASY, state.dueAt) }
        assertEquals(3.0, state.ease, 0.001); assertEquals(3650, state.intervalDays)
    }
}
