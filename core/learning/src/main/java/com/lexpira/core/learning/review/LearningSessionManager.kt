package com.lexpira.core.learning.review

import androidx.room.withTransaction
import com.lexpira.core.common.AppError
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.learning.domain.DeckRepository
import com.lexpira.core.learning.domain.LearningEntityMappers
import com.lexpira.core.learning.domain.ReviewEvent
import com.lexpira.core.learning.domain.StudyCard
import com.lexpira.core.learning.domain.StudyCardWithDetails
import com.lexpira.core.learning.domain.StudySession
import com.lexpira.core.learning.domain.StudySessionMode
import com.lexpira.core.learning.domain.StudySessionStatus
import com.lexpira.core.learning.scheduler.IntervalPreview
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.ReviewOrder
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerInput
import com.lexpira.core.learning.scheduler.SchedulerMemoryState
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SpacedRepetitionScheduler
import com.lexpira.core.learning.scheduler.StudyDayClock
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.time.Instant
import java.util.UUID
import javax.inject.Inject
import javax.inject.Singleton

data class ReviewSubmissionResult(
    val session: StudySession,
    val reviewEvent: ReviewEvent,
    val updatedState: SchedulerMemoryState,
    val buriedSiblingIds: List<String>,
    val wasDuplicateSubmission: Boolean = false,
)

data class UndoGradeResult(
    val session: StudySession,
    val restoredCardId: String,
    val restoredState: SchedulerMemoryState,
    val unburiedSiblingIds: List<String>,
)

interface LearningSessionManager {
    fun observeOpenSession(): Flow<StudySession?>
    suspend fun getOpenSession(): StudySession?

    /**
     * Starts a durable review session with a stable session ID and ordered queue.
     * Respects daily new/review limits, suspended cards, sibling burying, and review ordering.
     */
    suspend fun startSession(
        deckId: String? = null,
        maxNewOverride: Int? = null,
        maxReviewsOverride: Int? = null,
        respectSiblingBurying: Boolean = true,
    ): AppResult<StudySession>

    suspend fun currentCard(sessionId: String): StudyCardWithDetails?

    suspend fun previewIntervalsForCurrentCard(sessionId: String): Map<RecallGrade, IntervalPreview>

    /**
     * Atomically grades a card in Room (Section 11):
     * 1. Idempotency check on [eventId] (prevents double-tap duplicate grading).
     * 2. Reads current scheduling state inside transaction.
     * 3. Validates card belongs to session / is gradable.
     * 4. Runs FSRS-6 scheduler.
     * 5. Appends immutable [ReviewEvent] with previous & resulting state snapshots.
     * 6. Updates [CardSchedulingStateEntity].
     * 7. Applies configurable sibling burying for the current local study day.
     * 8. Advances persisted [StudySessionEntity] (re-queuing short-term learning/relearning cards due soon).
     */
    suspend fun submitGrade(
        sessionId: String,
        cardId: String,
        grade: RecallGrade,
        responseDurationMs: Long? = null,
        eventId: String = UUID.randomUUID().toString(),
    ): AppResult<ReviewSubmissionResult>

    /** Atomically rolls back the most recent graded review in [sessionId]. */
    suspend fun undoLastGrade(sessionId: String): AppResult<UndoGradeResult>

    suspend fun pauseSession(sessionId: String): AppResult<StudySession>
    suspend fun resumeSession(sessionId: String): AppResult<StudySession>
    suspend fun terminateSession(sessionId: String): AppResult<StudySession>
}

@Singleton
class DefaultLearningSessionManager @Inject constructor(
    private val db: LexpiraDatabase,
    private val decks: DeckRepository,
    private val scheduler: SpacedRepetitionScheduler,
    private val clock: StudyDayClock,
) : LearningSessionManager {

    override fun observeOpenSession(): Flow<StudySession?> =
        db.studySessionDao().observeLatestOpen().map { it?.let(LearningEntityMappers::toDomain) }

    override suspend fun getOpenSession(): StudySession? =
        db.studySessionDao().latestOpen()?.let(LearningEntityMappers::toDomain)

    override suspend fun startSession(
        deckId: String?,
        maxNewOverride: Int?,
        maxReviewsOverride: Int?,
        respectSiblingBurying: Boolean,
    ): AppResult<StudySession> = try {
        val (defaultDeck, defaultPreset) = decks.ensureDefaults()
        val selectedDeck = deckId?.let { decks.deckById(it) }
        val preset = selectedDeck?.schedulerPresetId?.let { decks.presetById(it) } ?: defaultPreset
        val config = preset.configuration
        val nowInstant = clock.nowInstant()
        val nowMillis = nowInstant.toEpochMilli()
        val zone = clock.zoneId()
        val studyDay = clock.studyDayFor(nowInstant, zone, config.dayStartHour).toString()

        val allCards = if (deckId != null) {
            db.studyCardDao().forDeck(deckId)
        } else {
            db.studyCardDao().all()
        }.map(LearningEntityMappers::toDomain)

        val statesById = db.cardSchedulingStateDao().all()
            .associate { it.cardId to LearningEntityMappers.toDomain(it) }

        val eventsToday = if (deckId != null) {
            db.reviewEventDao().forStudyDayAndDeckActive(studyDay, deckId)
        } else {
            db.reviewEventDao().forStudyDayActive(studyDay)
        }
        val completedToday = eventsToday.size
        val newIntroducedToday = eventsToday
            .asSequence()
            .filter { LearningEntityMappers.toDomain(it).previousStateSnapshot.learningState == LearningState.NEW }
            .map { it.cardId }
            .distinct()
            .count()
        val newLimit = (maxNewOverride ?: (config.newCardsPerDay - newIntroducedToday).coerceAtLeast(0))
            .coerceAtLeast(0)
        val reviewLimit = (maxReviewsOverride ?: (config.maxReviewsPerDay - completedToday).coerceAtLeast(0))
            .coerceAtLeast(0)

        val eligible = allCards.filter { card ->
            card.active &&
                !card.suspended &&
                (!respectSiblingBurying || card.buriedUntilStudyDay == null || card.buriedUntilStudyDay < studyDay)
        }

        val learningAndRelearning = mutableListOf<Pair<StudyCard, SchedulerMemoryState>>()
        val dueReviews = mutableListOf<Pair<StudyCard, SchedulerMemoryState>>()
        val newCards = mutableListOf<Pair<StudyCard, SchedulerMemoryState>>()

        for (card in eligible) {
            val st = statesById[card.id] ?: SchedulerMemoryState(
                learningState = LearningState.NEW,
                dueAtMillis = card.createdAt,
                schedulerPresetId = selectedDeck?.schedulerPresetId ?: defaultDeck.schedulerPresetId,
            )
            when (st.learningState) {
                LearningState.LEARNING, LearningState.RELEARNING -> {
                    if (st.dueAtMillis <= nowMillis) learningAndRelearning += card to st
                }
                LearningState.REVIEW -> {
                    if (st.dueAtMillis <= nowMillis) dueReviews += card to st
                }
                LearningState.NEW -> {
                    newCards += card to st
                }
            }
        }

        val orderedLearning = learningAndRelearning.sortedBy { it.second.dueAtMillis }
        val orderedDue = when (config.reviewOrder) {
            ReviewOrder.DUE_DATE_ASC -> dueReviews.sortedBy { it.second.dueAtMillis }
            ReviewOrder.OVERDUE_FIRST -> dueReviews.sortedWith(
                compareByDescending<Pair<StudyCard, SchedulerMemoryState>> { overdueRatio(it.second, nowMillis) }
                    .thenBy { it.second.dueAtMillis }
            )
            ReviewOrder.NEW_FIRST, ReviewOrder.MIXED -> dueReviews.sortedBy { it.second.dueAtMillis }
        }.take(reviewLimit)
        val orderedNew = newCards.sortedBy { it.first.createdAt }.take(newLimit)

        val combined = when (config.reviewOrder) {
            ReviewOrder.NEW_FIRST -> orderedLearning + orderedNew + orderedDue
            ReviewOrder.MIXED -> interleave(orderedLearning + orderedDue, orderedNew)
            ReviewOrder.DUE_DATE_ASC, ReviewOrder.OVERDUE_FIRST -> orderedLearning + orderedDue + orderedNew
        }

        // Prevent same-session sibling spoilers up front when sibling burying is enabled.
        val queue = mutableListOf<String>()
        val seenNewSiblings = mutableSetOf<String>()
        val seenReviewSiblings = mutableSetOf<String>()
        for ((card, st) in combined) {
            if (respectSiblingBurying) {
                val isNew = st.learningState == LearningState.NEW
                if (isNew && config.buryNewSiblings && !seenNewSiblings.add(card.siblingGroupId)) continue
                if (!isNew && config.buryReviewSiblings && !seenReviewSiblings.add(card.siblingGroupId)) continue
            }
            queue += card.id
        }

        val session = StudySession(
            id = UUID.randomUUID().toString(),
            deckId = deckId,
            mode = StudySessionMode.SCHEDULED_REVIEW,
            status = if (queue.isEmpty()) StudySessionStatus.COMPLETED else StudySessionStatus.ACTIVE,
            studyDay = studyDay,
            timeZoneId = zone.id,
            queueCardIds = queue,
            currentIndex = 0,
            completedCardIds = emptyList(),
            newCardsLimit = newLimit,
            reviewCardsLimit = reviewLimit,
            startedAt = nowMillis,
            updatedAt = nowMillis,
            endedAt = if (queue.isEmpty()) nowMillis else null,
        )
        db.studySessionDao().upsert(LearningEntityMappers.toEntity(session))
        AppResult.ok(session)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not start study session", e))
    }

    override suspend fun currentCard(sessionId: String): StudyCardWithDetails? {
        val session = db.studySessionDao().byId(sessionId)?.let(LearningEntityMappers::toDomain) ?: return null
        if (session.status == StudySessionStatus.COMPLETED || session.status == StudySessionStatus.TERMINATED) {
            return null
        }
        val cardId = session.currentCardId ?: return null
        val card = db.studyCardDao().byId(cardId)?.let(LearningEntityMappers::toDomain) ?: return null
        val note = db.learningNoteDao().byId(card.learningNoteId)?.let(LearningEntityMappers::toDomain) ?: return null
        val state = db.cardSchedulingStateDao().byCardId(cardId)?.let(LearningEntityMappers::toDomain)
            ?: SchedulerMemoryState(dueAtMillis = card.createdAt)
        val deck = db.learningDeckDao().byId(card.deckId)?.let(LearningEntityMappers::toDomain)
        return StudyCardWithDetails(card, note, state, deck)
    }

    override suspend fun previewIntervalsForCurrentCard(sessionId: String): Map<RecallGrade, IntervalPreview> {
        val details = currentCard(sessionId) ?: return emptyMap()
        val preset = resolvePresetForCard(details.card, details.schedulingState)
        return scheduler.previewAllGrades(
            cardId = details.card.id,
            currentState = details.schedulingState,
            now = clock.nowInstant(),
            configuration = preset.configuration,
        )
    }

    override suspend fun submitGrade(
        sessionId: String,
        cardId: String,
        grade: RecallGrade,
        responseDurationMs: Long?,
        eventId: String,
    ): AppResult<ReviewSubmissionResult> = try {
        val result = db.withTransaction {
            val sessionEntity = db.studySessionDao().byId(sessionId)
                ?: error("Study session not found")
            val session = LearningEntityMappers.toDomain(sessionEntity)

            // Idempotency guard: if this exact eventId was already committed (e.g., rapid double-tap), return cleanly.
            val existingEvent = db.reviewEventDao().byId(eventId)?.let(LearningEntityMappers::toDomain)
            if (existingEvent != null) {
                return@withTransaction ReviewSubmissionResult(
                    session = session,
                    reviewEvent = existingEvent,
                    updatedState = existingEvent.resultingStateSnapshot,
                    buriedSiblingIds = emptyList(),
                    wasDuplicateSubmission = true,
                )
            }

            require(session.status == StudySessionStatus.ACTIVE || session.status == StudySessionStatus.PAUSED) {
                "Session is not active (${session.status})"
            }
            val expectedCardId = session.currentCardId
            require(expectedCardId == cardId) {
                "Card $cardId is not the active card in session $sessionId (expected $expectedCardId)"
            }

            val cardEntity = db.studyCardDao().byId(cardId) ?: error("Study card not found")
            val card = LearningEntityMappers.toDomain(cardEntity)
            val prevState = db.cardSchedulingStateDao().byCardId(cardId)?.let(LearningEntityMappers::toDomain)
                ?: SchedulerMemoryState(
                    learningState = LearningState.NEW,
                    dueAtMillis = card.createdAt,
                    schedulerPresetId = SchedulerPreset.DEFAULT_PRESET_ID,
                )

            val preset = resolvePresetForCard(card, prevState)
            val config = preset.configuration
            val nowInstant = clock.nowInstant()
            val nowMillis = nowInstant.toEpochMilli()
            val zone = clock.zoneId()
            val studyDay = clock.studyDayFor(nowInstant, zone, config.dayStartHour).toString()

            val output = scheduler.schedule(
                SchedulerInput(
                    cardId = cardId,
                    currentState = prevState,
                    grade = grade,
                    reviewedAt = nowInstant,
                    configuration = config,
                ),
            )
            val updatedState = output.updatedState.copy(schedulerPresetId = preset.id)

            // Bury eligible siblings for today's study day when configured.
            val siblings = db.studyCardDao().siblingsOf(card.siblingGroupId, card.id)
                .map(LearningEntityMappers::toDomain)
            val siblingIdsToBury = mutableListOf<String>()
            if (siblings.isNotEmpty() && (config.buryNewSiblings || config.buryReviewSiblings)) {
                val sibStates = db.cardSchedulingStateDao().byCardIds(siblings.map { it.id })
                    .associate { it.cardId to LearningEntityMappers.toDomain(it) }
                for (sib in siblings) {
                    if (sib.suspended || !sib.active) continue
                    val sibState = sibStates[sib.id]?.learningState ?: LearningState.NEW
                    val shouldBury = (sibState == LearningState.NEW && config.buryNewSiblings) ||
                        (sibState != LearningState.NEW && config.buryReviewSiblings)
                    if (shouldBury && sib.buriedUntilStudyDay != studyDay) {
                        siblingIdsToBury += sib.id
                    }
                }
                if (siblingIdsToBury.isNotEmpty()) {
                    db.studyCardDao().setBuriedUntil(siblingIdsToBury, studyDay, nowMillis)
                }
            }

            // Record buried siblings inside resultingStateSnapshot metadata so Undo can restore them cleanly.
            val snapshotState = if (siblingIdsToBury.isNotEmpty()) {
                updatedState.copy(
                    schedulerSpecificState = updatedState.schedulerSpecificState +
                        ("buriedSiblingsOnEvent" to siblingIdsToBury.joinToString(",")),
                )
            } else {
                updatedState
            }

            val reviewEvent = ReviewEvent(
                id = eventId,
                cardId = cardId,
                sessionId = sessionId,
                grade = grade,
                reviewedAtMillis = nowMillis,
                studyDay = studyDay,
                timeZoneId = zone.id,
                previousDueAtMillis = prevState.dueAtMillis,
                newDueAtMillis = output.nextDueAt.toEpochMilli(),
                schedulerVersion = output.schedulerVersion,
                parametersVersion = output.parametersVersion,
                previousStateSnapshot = prevState,
                resultingStateSnapshot = snapshotState,
                responseDurationMs = responseDurationMs?.coerceAtLeast(0L),
                undone = false,
            )

            db.reviewEventDao().insert(LearningEntityMappers.toEntity(reviewEvent))
            db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(cardId, updatedState))

            // Update queue: remove newly buried siblings ahead in queue, and re-queue cards
            // remaining in short-term LEARNING/RELEARNING (e.g. Again / 1m / 10m step) at end of queue.
            val nextQueue = session.queueCardIds.toMutableList()
            val nextIndex = session.currentIndex + 1
            if (siblingIdsToBury.isNotEmpty() && nextIndex < nextQueue.size) {
                val burySet = siblingIdsToBury.toSet()
                val tail = nextQueue.subList(nextIndex, nextQueue.size)
                tail.removeAll { it in burySet }
            }
            val reQueueShortTerm = (updatedState.learningState == LearningState.LEARNING ||
                updatedState.learningState == LearningState.RELEARNING) &&
                output.scheduledIntervalMs <= SHORT_TERM_REQUEUE_WINDOW_MS
            if (reQueueShortTerm) {
                nextQueue.add(cardId)
            }

            val isFinished = nextIndex >= nextQueue.size
            val updatedSession = session.copy(
                status = if (isFinished) StudySessionStatus.COMPLETED else StudySessionStatus.ACTIVE,
                queueCardIds = nextQueue,
                currentIndex = nextIndex,
                completedCardIds = session.completedCardIds + cardId,
                newCardsSeen = session.newCardsSeen + if (prevState.learningState == LearningState.NEW) 1 else 0,
                reviewsCompleted = session.reviewsCompleted + 1,
                againCount = session.againCount + if (grade == RecallGrade.AGAIN) 1 else 0,
                hardCount = session.hardCount + if (grade == RecallGrade.HARD) 1 else 0,
                goodCount = session.goodCount + if (grade == RecallGrade.GOOD) 1 else 0,
                easyCount = session.easyCount + if (grade == RecallGrade.EASY) 1 else 0,
                updatedAt = nowMillis,
                endedAt = if (isFinished) nowMillis else null,
            )
            db.studySessionDao().upsert(LearningEntityMappers.toEntity(updatedSession))

            ReviewSubmissionResult(
                session = updatedSession,
                reviewEvent = reviewEvent,
                updatedState = updatedState,
                buriedSiblingIds = siblingIdsToBury,
                wasDuplicateSubmission = false,
            )
        }
        AppResult.ok(result)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not record review grade", e))
    }

    override suspend fun undoLastGrade(sessionId: String): AppResult<UndoGradeResult> = try {
        val result = db.withTransaction {
            val sessionEntity = db.studySessionDao().byId(sessionId)
                ?: error("Study session not found")
            val session = LearningEntityMappers.toDomain(sessionEntity)
            val lastEventEntity = db.reviewEventDao().latestForSession(sessionId)
                ?: error("No graded review to undo in this session")
            val lastEvent = LearningEntityMappers.toDomain(lastEventEntity)
            val nowMillis = clock.nowMillis()

            // Restore exact pre-review scheduling snapshot.
            val restoredState = lastEvent.previousStateSnapshot.copy(updatedAtMillis = nowMillis)
            db.cardSchedulingStateDao().upsert(LearningEntityMappers.toEntity(lastEvent.cardId, restoredState))
            db.reviewEventDao().markUndone(lastEvent.id)

            // Unbury any siblings buried specifically by that review event.
            val buriedList = lastEvent.resultingStateSnapshot.schedulerSpecificState["buriedSiblingsOnEvent"]
                ?.split(",")
                ?.map { it.trim() }
                ?.filter { it.isNotEmpty() }
                .orEmpty()
            if (buriedList.isNotEmpty()) {
                db.studyCardDao().setBuriedUntil(buriedList, null, nowMillis)
            }

            // Rewind session pointer back to the undone card and drop any trailing re-queue copy of it.
            val newQueue = session.queueCardIds.toMutableList()
            val rewoundIndex = (session.currentIndex - 1).coerceAtLeast(0)
            if (newQueue.size > rewoundIndex + 1 && newQueue.last() == lastEvent.cardId) {
                newQueue.removeAt(newQueue.lastIndex)
            }
            if (newQueue.getOrNull(rewoundIndex) != lastEvent.cardId) {
                newQueue.add(rewoundIndex.coerceAtMost(newQueue.size), lastEvent.cardId)
            }

            val updatedSession = session.copy(
                status = StudySessionStatus.ACTIVE,
                queueCardIds = newQueue,
                currentIndex = rewoundIndex,
                completedCardIds = session.completedCardIds.dropLast(1),
                newCardsSeen = (session.newCardsSeen - if (lastEvent.previousStateSnapshot.learningState == LearningState.NEW) 1 else 0).coerceAtLeast(0),
                reviewsCompleted = (session.reviewsCompleted - 1).coerceAtLeast(0),
                againCount = (session.againCount - if (lastEvent.grade == RecallGrade.AGAIN) 1 else 0).coerceAtLeast(0),
                hardCount = (session.hardCount - if (lastEvent.grade == RecallGrade.HARD) 1 else 0).coerceAtLeast(0),
                goodCount = (session.goodCount - if (lastEvent.grade == RecallGrade.GOOD) 1 else 0).coerceAtLeast(0),
                easyCount = (session.easyCount - if (lastEvent.grade == RecallGrade.EASY) 1 else 0).coerceAtLeast(0),
                updatedAt = nowMillis,
                endedAt = null,
            )
            db.studySessionDao().upsert(LearningEntityMappers.toEntity(updatedSession))

            UndoGradeResult(
                session = updatedSession,
                restoredCardId = lastEvent.cardId,
                restoredState = restoredState,
                unburiedSiblingIds = buriedList,
            )
        }
        AppResult.ok(result)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not undo last review", e))
    }

    override suspend fun pauseSession(sessionId: String): AppResult<StudySession> = updateStatus(sessionId, StudySessionStatus.PAUSED)

    override suspend fun resumeSession(sessionId: String): AppResult<StudySession> = updateStatus(sessionId, StudySessionStatus.ACTIVE)

    override suspend fun terminateSession(sessionId: String): AppResult<StudySession> = updateStatus(sessionId, StudySessionStatus.TERMINATED)

    private suspend fun updateStatus(sessionId: String, status: StudySessionStatus): AppResult<StudySession> = try {
        val entity = db.studySessionDao().byId(sessionId) ?: error("Session not found")
        val now = clock.nowMillis()
        val updated = LearningEntityMappers.toDomain(entity).copy(
            status = status,
            updatedAt = now,
            endedAt = if (status == StudySessionStatus.TERMINATED || status == StudySessionStatus.COMPLETED) now else null,
        )
        db.studySessionDao().upsert(LearningEntityMappers.toEntity(updated))
        AppResult.ok(updated)
    } catch (e: CancellationException) {
        throw e
    } catch (e: Exception) {
        AppResult.err(AppError.Storage("Could not update session status", e))
    }

    private suspend fun resolvePresetForCard(card: StudyCard, state: SchedulerMemoryState): SchedulerPreset {
        decks.presetById(state.schedulerPresetId)?.let { return it }
        decks.deckById(card.deckId)?.schedulerPresetId?.let { decks.presetById(it) }?.let { return it }
        return decks.ensureDefaults().second
    }

    private fun <T> interleave(primary: List<T>, secondary: List<T>): List<T> {
        if (secondary.isEmpty()) return primary
        if (primary.isEmpty()) return secondary
        val result = ArrayList<T>(primary.size + secondary.size)
        val step = (primary.size / secondary.size).coerceAtLeast(1)
        var pIdx = 0
        var sIdx = 0
        while (pIdx < primary.size || sIdx < secondary.size) {
            repeat(step) {
                if (pIdx < primary.size) result += primary[pIdx++]
            }
            if (sIdx < secondary.size) result += secondary[sIdx++]
        }
        return result
    }

    private fun overdueRatio(state: SchedulerMemoryState, nowMillis: Long): Double {
        val scheduledMs = state.scheduledIntervalMs.coerceAtLeast(ONE_DAY_MS)
        val lastReview = state.lastReviewAtMillis ?: (state.dueAtMillis - scheduledMs)
        val elapsedMs = (nowMillis - lastReview).coerceAtLeast(0L)
        return elapsedMs.toDouble() / scheduledMs.toDouble()
    }

    companion object {
        /** Learning/relearning cards due within 20 minutes are re-queued inside the current session. */
        const val SHORT_TERM_REQUEUE_WINDOW_MS: Long = 20 * 60 * 1000L
        private const val ONE_DAY_MS: Long = 24L * 60 * 60 * 1000L
    }
}
