package com.lexpira.core.learning.statistics

import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.learning.domain.DailyWorkloadPoint
import com.lexpira.core.learning.domain.DifficultCardSummary
import com.lexpira.core.learning.domain.LearningAnalyticsSnapshot
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.domain.LearningStatisticsRepository
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import java.time.Instant
import javax.inject.Inject
import javax.inject.Singleton

/**
 * Honest, evidence-grounded Learning Analytics implementation (Section 26).
 *
 * Explicitly separates:
 * 1. Inventory counts (saved notes / cards by state — never claimed to equal mastery).
 * 2. Observed review outcomes (completed reviews, grade counts, observed recall success
 *    with [LearningAnalyticsSnapshot.isSampleSizeLimited] when < 20 reviews).
 * 3. Model-based estimates (FSRS retrievability R(t, S) across reviewed active cards —
 *    never presented as a measured test score).
 * 4. Separate non-FSRS practice activity counts.
 */
@Singleton
class DefaultLearningStatisticsRepository @Inject constructor(
    private val db: LexpiraDatabase,
    private val scheduler: SpacedRepetitionScheduler,
    private val clock: StudyDayClock,
) : LearningStatisticsRepository {

    override suspend fun computeAnalytics(deckId: String?): LearningAnalyticsSnapshot {
        val notes = db.learningNoteDao().all().map(LearningEntityMappers::toDomain)
        val cards = db.studyCardDao().all().map(LearningEntityMappers::toDomain)
        val states = db.cardSchedulingStateDao().all()
            .associate { it.cardId to LearningEntityMappers.toDomain(it) }
        val events = db.reviewEventDao().allActive().map(LearningEntityMappers::toDomain)
        val presets = db.schedulerPresetDao().all()
            .associate { it.presetId to LearningEntityMappers.toDomain(it) }
        val practice = db.practiceAttemptDao().recent(10_000).map(LearningEntityMappers::toDomain)
        return aggregate(deckId, notes, cards, states, events, presets, practice)
    }

    override fun observeAnalytics(deckId: String?): Flow<LearningAnalyticsSnapshot> = combine(
        db.learningNoteDao().observeAll(),
        db.studyCardDao().observeAll(),
        db.cardSchedulingStateDao().observeAll(),
        db.reviewEventDao().observeActive(),
        db.practiceAttemptDao().observeAll(),
    ) { noteRows, cardRows, stateRows, eventRows, practiceRows ->
        val presets = db.schedulerPresetDao().all()
            .associate { it.presetId to LearningEntityMappers.toDomain(it) }
        aggregate(
            deckId = deckId,
            notes = noteRows.map(LearningEntityMappers::toDomain),
            cards = cardRows.map(LearningEntityMappers::toDomain),
            states = stateRows.associate { it.cardId to LearningEntityMappers.toDomain(it) },
            events = eventRows.map(LearningEntityMappers::toDomain),
            presets = presets,
            practice = practiceRows.map(LearningEntityMappers::toDomain),
        )
    }

    private fun aggregate(
        deckId: String?,
        notes: List<com.lexpira.core.learning.domain.LearningNote>,
        cards: List<com.lexpira.core.learning.domain.StudyCard>,
        states: Map<String, com.lexpira.core.learning.scheduler.SchedulerMemoryState>,
        events: List<com.lexpira.core.learning.domain.ReviewEvent>,
        presets: Map<String, com.lexpira.core.learning.scheduler.SchedulerPreset>,
        practice: List<com.lexpira.core.learning.domain.PracticeAttempt>,
    ): LearningAnalyticsSnapshot {
        val nowInstant = clock.nowInstant()
        val nowMillis = nowInstant.toEpochMilli()
        val zone = clock.zoneId()
        val defaultConfig = presets.values.firstOrNull { it.isDefault }?.configuration ?: SchedulerConfiguration()
        val today = clock.studyDayFor(nowInstant, zone, defaultConfig.dayStartHour)
        val todayStr = today.toString()

        val filteredCards = if (deckId != null) cards.filter { it.deckId == deckId } else cards
        val cardIds = filteredCards.mapTo(HashSet(filteredCards.size)) { it.id }
        val noteIds = filteredCards.mapTo(HashSet(filteredCards.size)) { it.learningNoteId }
        val filteredNotes = if (deckId != null) notes.filter { it.id in noteIds } else notes
        val notesById = filteredNotes.associateBy { it.id }
        val filteredEvents = if (deckId != null) events.filter { it.cardId in cardIds } else events
        val filteredPractice = if (deckId != null) practice.filter { it.learningNoteId in noteIds } else practice

        var activeCount = 0
        var suspendedCount = 0
        var newCount = 0
        var learningCount = 0
        var dueReviewCount = 0
        var relearningCount = 0
        var reviewStateCount = 0

        var retrievabilitySum = 0.0
        var reviewedActiveCount = 0
        val workloadBuckets = LinkedHashMap<String, Int>(14)
        for (offset in 0 until 14) {
            workloadBuckets[today.plusDays(offset.toLong()).toString()] = 0
        }

        val difficultyEntries = mutableListOf<DifficultCardSummary>()

        for (card in filteredCards) {
            if (card.suspended) {
                suspendedCount++
                continue
            }
            if (!card.active) continue
            activeCount++

            val state = states[card.id]
            val lState = state?.learningState ?: LearningState.NEW
            val dueAt = state?.dueAtMillis ?: card.createdAt
            when (lState) {
                LearningState.NEW -> newCount++
                LearningState.LEARNING -> if (dueAt <= nowMillis) learningCount++
                LearningState.RELEARNING -> if (dueAt <= nowMillis) relearningCount++
                LearningState.REVIEW -> {
                    reviewStateCount++
                    if (dueAt <= nowMillis) dueReviewCount++
                }
            }

            // Upcoming 14-day workload forecast for non-NEW cards
            if (state != null && lState != LearningState.NEW) {
                val cfg = presets[state.schedulerPresetId]?.configuration ?: defaultConfig
                val dueDay = clock.studyDayFor(Instant.ofEpochMilli(state.dueAtMillis), zone, cfg.dayStartHour)
                val bucketKey = if (dueDay.isBefore(today)) todayStr else dueDay.toString()
                if (bucketKey in workloadBuckets) {
                    workloadBuckets[bucketKey] = (workloadBuckets[bucketKey] ?: 0) + 1
                }

                // Model-based FSRS retrievability estimate
                val r = scheduler.retrievability(state, nowInstant, cfg)
                if (r != null && r.isFinite()) {
                    retrievabilitySum += r
                    reviewedActiveCount++
                }

                val d = state.difficulty
                val s = state.stability
                val note = notesById[card.learningNoteId]
                if (d != null && s != null && note != null && state.reviewCount > 0) {
                    difficultyEntries += DifficultCardSummary(
                        cardId = card.id,
                        noteId = note.id,
                        word = note.surfaceForm,
                        contextualMeaning = note.contextualMeaning,
                        cardType = card.cardType,
                        difficulty = d,
                        stability = s,
                        lapseCount = state.lapseCount,
                        reviewCount = state.reviewCount,
                    )
                }
            }
        }

        val gradeDist = RecallGrade.entries.associateWith { grade ->
            filteredEvents.count { it.grade == grade }
        }
        val totalReviews = filteredEvents.size
        val reviewsToday = filteredEvents.count { it.studyDay == todayStr }
        val nonAgainCount = totalReviews - (gradeDist[RecallGrade.AGAIN] ?: 0)
        val observedSuccessRate = if (totalReviews > 0) nonAgainCount.toDouble() / totalReviews.toDouble() else null
        val meanRetrievability = if (reviewedActiveCount > 0) retrievabilitySum / reviewedActiveCount else null

        val notesByDomain = filteredNotes
            .groupingBy { it.academicDomain?.name ?: "UNASSIGNED" }
            .eachCount()
        val notesByDocument = filteredNotes
            .groupingBy { it.documentTitleSnapshot?.takeIf { t -> t.isNotBlank() } ?: it.documentId ?: "Manual / No Document" }
            .eachCount()

        val practiceByMode = PracticeMode.entries.associateWith { mode ->
            filteredPractice.count { it.mode == mode }
        }

        return LearningAnalyticsSnapshot(
            generatedAtMillis = nowMillis,
            studyDay = todayStr,
            totalLearningNotes = filteredNotes.size,
            totalActiveCards = activeCount,
            totalSuspendedCards = suspendedCount,
            newCardsCount = newCount,
            learningCardsCount = learningCount,
            dueReviewCardsCount = dueReviewCount,
            relearningCardsCount = relearningCount,
            reviewStateCardsCount = reviewStateCount,
            totalCompletedReviews = totalReviews,
            reviewsToday = reviewsToday,
            gradeDistribution = gradeDist,
            observedRecallSuccessRate = observedSuccessRate,
            isSampleSizeLimited = totalReviews < MIN_STABLE_SAMPLE_SIZE,
            meanEstimatedRetrievability = meanRetrievability,
            reviewedActiveCardsCount = reviewedActiveCount,
            upcomingWorkload14Days = workloadBuckets.map { (day, count) -> DailyWorkloadPoint(day, count) },
            hardestCards = difficultyEntries.sortedByDescending { it.difficulty }.take(10),
            frequentLapseCards = difficultyEntries.filter { it.lapseCount > 0 }
                .sortedWith(compareByDescending<DifficultCardSummary> { it.lapseCount }.thenByDescending { it.difficulty })
                .take(10),
            notesByDomain = notesByDomain,
            notesByDocument = notesByDocument,
            totalPracticeAttempts = filteredPractice.size,
            practiceAttemptsByMode = practiceByMode,
        )
    }

    companion object {
        const val MIN_STABLE_SAMPLE_SIZE = 20
    }
}
