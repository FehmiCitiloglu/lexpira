package com.lexpira.core.learning.evaluation

import androidx.room.Room
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.dictionary.domain.AcademicDomain
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import com.lexpira.core.learning.domain.AnswerMatchKind
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DefaultLearningRepository
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningSettings
import com.lexpira.core.learning.domain.PracticeMode
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.reminders.StudyReminderPolicy
import com.lexpira.core.learning.review.DefaultLearningSessionManager
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.statistics.DefaultLearningStatisticsRepository
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import kotlin.random.Random

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class PracticeEvaluationAnalyticsReminderTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler
    private lateinit var evaluator: DefaultAnswerEvaluationEngine
    private lateinit var practiceEngine: PracticeEngine
    private lateinit var statsRepo: DefaultLearningStatisticsRepository
    private lateinit var learningRepo: DefaultLearningRepository
    private lateinit var cardRepo: RoomStudyCardRepository
    private lateinit var sessionManager: DefaultLearningSessionManager
    private lateinit var vocabRepo: RoomVocabularyCaptureRepository

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FixedStudyDayClock(Instant.parse("2026-11-20T14:00:00Z"), ZoneId.of("Europe/Istanbul"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        evaluator = DefaultAnswerEvaluationEngine()
        practiceEngine = PracticeEngine(db, evaluator, clock)
        statsRepo = DefaultLearningStatisticsRepository(db, scheduler, clock)
        val normalizer = DefaultWordNormalizer()
        vocabRepo = RoomVocabularyCaptureRepository(db, normalizer, ResearchIndexer(db.researchFtsDao(), db.documentDao()))
        val noteRepo = RoomLearningNoteRepository(db, normalizer, clock)
        cardRepo = RoomStudyCardRepository(db, clock)
        val deckRepo = RoomDeckRepository(db, scheduler, clock)
        val templateRepo = RoomCardTemplateRepository(db, clock)
        val settingsRepo = RoomLearningSettingsRepository(db, clock)
        learningRepo = DefaultLearningRepository(
            db, vocabRepo, noteRepo, cardRepo, deckRepo, templateRepo,
            settingsRepo, DefaultCardGenerationService(), normalizer, clock,
        )
        sessionManager = DefaultLearningSessionManager(db, deckRepo, scheduler, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `answer evaluator distinguishes exact, normalized, diacritic, alternative, and no-match with explanations`() {
        val exact = evaluator.evaluate("retention", "retention", emptyList(), "en")
        assertEquals(AnswerMatchKind.EXACT, exact.matchKind)
        assertTrue(exact.isDetectedMatch)

        val normalized = evaluator.evaluate("  Retention! ", "retention", emptyList(), "en")
        assertEquals(AnswerMatchKind.NORMALIZED_MATCH, normalized.matchKind)
        assertTrue(normalized.matchingRuleExplanation.isNotBlank())

        val turkishDiacritic = evaluator.evaluate("akilda tutma", "akılda tutma", emptyList(), "tr")
        assertEquals(AnswerMatchKind.NORMALIZED_MATCH, turkishDiacritic.matchKind)

        val alt = evaluator.evaluate("memory preservation", "akılda tutma", listOf("memory preservation"), "en")
        assertEquals(AnswerMatchKind.ALTERNATIVE_MATCH, alt.matchKind)

        val miss = evaluator.evaluate("forgetting", "retention", listOf("memory"), "en")
        assertEquals(AnswerMatchKind.NO_MATCH, miss.matchKind)
        assertFalse(miss.isDetectedMatch)
    }

    @Test
    fun `practice engine builds credible distractors and NEVER mutates FSRS scheduling state`() = runBlocking {
        val notes = listOf(
            sampleNote("n1", "retention", "akılda tutma", "Repeated exposure improves retention.", listOf("recall", "preservation")),
            sampleNote("n2", "inference", "çıkarım", "Statistical inference requires unbiased samples.", listOf("deduction")),
            sampleNote("n3", "convergence", "yakınsama", "Gradient descent guarantees local convergence.", listOf("stability")),
            sampleNote("n4", "bias", "yanlılık", "Selection bias distorts observational studies.", listOf("skew")),
        )
        val cap = VocabularyCapture(
            id = "c1", surfaceForm = "retention", lemma = "retention",
            sourceLanguage = "en", targetLanguage = "tr", selectedSenseId = null,
            contextualMeaning = "akılda tutma", sourceSentence = "Repeated exposure improves retention.",
            translatedSentence = null, documentId = "d1", documentRevision = 0, pageIndex = 0,
            documentAnchorId = null, alternativeMeanings = emptyList(), selectedSynonyms = listOf("recall"),
            pronunciation = null, providerProvenance = emptyList(), savedAt = clock.nowMillis(),
        )
        vocabRepo.save(cap)
        val (savedNote, savedCards) = (learningRepo.convertCaptureToNoteAndCards(cap, selectedCardTypes = setOf(CardType.WORD_RECOGNITION)) as AppResult.Ok).value
        val cardId = savedCards.first().id
        val stateBefore = cardRepo.schedulingState(cardId)!!
        assertEquals(LearningState.NEW, stateBefore.learningState)

        // Generate multiple-choice meaning selection questions and verify distractors are distinct and non-synonymous
        val pool = listOf(savedNote) + notes.drop(1)
        val meaningQs = practiceEngine.generateQuestions(PracticeMode.MEANING_SELECTION, pool, maxQuestions = 4, random = Random(7))
        assertEquals(4, meaningQs.size)
        for (q in meaningQs) {
            assertEquals(1, q.choices.count { it.isCorrect })
            assertEquals(q.choices.size, q.choices.map { it.label.lowercase() }.distinct().size)
            assertTrue(q.explanation.contains(q.note.contextualMeaning))
        }

        val synQs = practiceEngine.generateQuestions(PracticeMode.SYNONYM_SELECTION, pool, maxQuestions = 4, random = Random(7))
        assertTrue(synQs.isNotEmpty())
        val firstSynQ = synQs.first()
        assertEquals(1, firstSynQ.choices.count { it.isCorrect })

        // Record a practice attempt for savedNote and verify FSRS scheduling state & review_events are COMPLETELY UNTOUCHED!
        val qForSaved = meaningQs.first { it.note.id == savedNote.id }
        practiceEngine.recordAttempt(qForSaved, "akılda tutma", AnswerMatchKind.EXACT, true, 900L, cardId)

        val stateAfter = cardRepo.schedulingState(cardId)!!
        assertEquals(stateBefore, stateAfter)
        assertEquals(0, db.reviewEventDao().allActive().size)
        assertEquals(1, db.practiceAttemptDao().count())
    }

    @Test
    fun `analytics separates inventory counts, observed recall rate, FSRS retrievability estimate, and practice counts`() = runBlocking {
        val cap = VocabularyCapture(
            id = "cap-stat", surfaceForm = "hypothesis", lemma = "hypothesis",
            sourceLanguage = "en", targetLanguage = "tr", selectedSenseId = null,
            contextualMeaning = "hipotez", sourceSentence = "The null hypothesis was rejected.",
            translatedSentence = null, documentId = "d1", documentRevision = 0, pageIndex = 1,
            documentAnchorId = null, alternativeMeanings = emptyList(), selectedSynonyms = emptyList(),
            pronunciation = null, providerProvenance = emptyList(), savedAt = clock.nowMillis(),
        )
        vocabRepo.save(cap)
        val (_, cards) = (learningRepo.convertCaptureToNoteAndCards(cap, selectedCardTypes = setOf(CardType.WORD_RECOGNITION)) as AppResult.Ok).value
        val session = (sessionManager.startSession() as AppResult.Ok).value
        sessionManager.submitGrade(session.id, cards.first().id, RecallGrade.EASY, 1000L)

        val snap = statsRepo.computeAnalytics()
        assertEquals(1, snap.totalLearningNotes)
        assertEquals(1, snap.totalActiveCards)
        assertEquals(1, snap.totalCompletedReviews)
        assertEquals(1, snap.reviewsToday)
        assertEquals(1.0, snap.observedRecallSuccessRate!!, 1e-6)
        assertTrue("Sample of 1 review MUST be flagged as sample-size limited", snap.isSampleSizeLimited)
        assertNotNull(snap.meanEstimatedRetrievability)
        assertTrue(snap.meanEstimatedRetrievability!! in 0.0..1.0)
        assertEquals(14, snap.upcomingWorkload14Days.size)
        assertEquals(0, snap.totalPracticeAttempts)
    }

    @Test
    fun `study reminder policy respects quiet hours, min due cards, deduplication, and neutral EN TR copy`() {
        val settings = LearningSettings(
            remindersEnabled = true,
            quietHoursStartHour = 22,
            quietHoursEndHour = 8,
            reminderMinDueCards = 5,
            lastReminderSentStudyDay = "2026-11-19",
        )
        // Quiet hours wrap across midnight
        assertTrue(StudyReminderPolicy.isInQuietHours(23, 22, 8))
        assertTrue(StudyReminderPolicy.isInQuietHours(3, 22, 8))
        assertFalse(StudyReminderPolicy.isInQuietHours(19, 22, 8))

        // Blocked during quiet hours
        assertFalse(StudyReminderPolicy.shouldSendReminder(settings, dueCardCount = 8, localHour = 23, currentStudyDay = "2026-11-20"))
        // Blocked below minDueCards
        assertFalse(StudyReminderPolicy.shouldSendReminder(settings, dueCardCount = 3, localHour = 19, currentStudyDay = "2026-11-20"))
        // Allowed when above threshold, outside quiet hours, new study day
        assertTrue(StudyReminderPolicy.shouldSendReminder(settings, dueCardCount = 8, localHour = 19, currentStudyDay = "2026-11-20"))
        // Blocked if already sent today
        assertFalse(StudyReminderPolicy.shouldSendReminder(settings.copy(lastReminderSentStudyDay = "2026-11-20"), dueCardCount = 8, localHour = 19, currentStudyDay = "2026-11-20"))

        val (_, bodyEn) = StudyReminderPolicy.formatMessage(8, "en")
        assertEquals("8 cards are ready for review.", bodyEn)
        val (_, bodyTr) = StudyReminderPolicy.formatMessage(8, "tr")
        assertEquals("8 kart tekrar için hazır.", bodyTr)
    }

    private fun sampleNote(
        id: String,
        word: String,
        meaning: String,
        sentence: String,
        synonyms: List<String>,
    ) = LearningNote(
        id = id,
        lemma = word,
        normalizedLemma = word,
        surfaceForm = word,
        sourceLanguage = "en",
        targetLanguage = "tr",
        partOfSpeech = PartOfSpeech.NOUN,
        contextualMeaning = meaning,
        synonyms = synonyms,
        sourceSentence = sentence,
        academicDomain = AcademicDomain.COMPUTER_SCIENCE,
        createdAt = 1000L,
        updatedAt = 1000L,
    )
}
