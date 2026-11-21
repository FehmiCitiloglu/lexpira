package com.lexpira.core.learning.review

import androidx.room.Room
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.dictionary.domain.LexicalProvenance
import com.lexpira.core.dictionary.domain.Pronunciation
import com.lexpira.core.dictionary.domain.SenseId
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DefaultLearningRepository
import com.lexpira.core.learning.domain.DuplicateMatchReason
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.RoomReviewHistoryRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.domain.StudySessionStatus
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LearningSessionAndDataTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler
    private lateinit var vocabRepo: RoomVocabularyCaptureRepository
    private lateinit var noteRepo: RoomLearningNoteRepository
    private lateinit var cardRepo: RoomStudyCardRepository
    private lateinit var historyRepo: RoomReviewHistoryRepository
    private lateinit var deckRepo: RoomDeckRepository
    private lateinit var templateRepo: RoomCardTemplateRepository
    private lateinit var settingsRepo: RoomLearningSettingsRepository
    private lateinit var learningRepo: DefaultLearningRepository
    private lateinit var sessionManager: DefaultLearningSessionManager

    @Before
    fun setUp() {
        val context = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(context, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FixedStudyDayClock(Instant.parse("2026-11-20T12:00:00Z"), ZoneId.of("Europe/Istanbul"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        val normalizer = DefaultWordNormalizer()
        vocabRepo = RoomVocabularyCaptureRepository(db, normalizer, ResearchIndexer(db.researchFtsDao(), db.documentDao()))
        noteRepo = RoomLearningNoteRepository(db, normalizer, clock)
        cardRepo = RoomStudyCardRepository(db, clock)
        historyRepo = RoomReviewHistoryRepository(db)
        deckRepo = RoomDeckRepository(db, scheduler, clock)
        templateRepo = RoomCardTemplateRepository(db, clock)
        settingsRepo = RoomLearningSettingsRepository(db, clock)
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

    private suspend fun seedDocument(id: String = "doc-1", title: String = "Memory Systems Paper") {
        db.documentDao().upsert(
            DocumentEntity(
                documentId = id,
                title = title,
                sourceUri = "content://paper/$id",
                storageMode = "COPIED",
                localFileName = "$id.pdf",
                sizeBytes = 1024,
                pageCount = 12,
                mimeType = "application/pdf",
                contentHash = "sha-$id",
                documentRevision = 1,
                addedAt = 1000L,
                lastOpenedAt = 1000L,
            ),
        )
    }

    private fun sampleCapture(
        id: String,
        word: String = "bank",
        lemma: String = "bank",
        senseId: String? = "sense-finance",
        meaning: String = "banka (finansal kurum)",
        sentence: String = "The central bank adjusted interest rates.",
        docId: String = "doc-1",
    ) = VocabularyCapture(
        id = id,
        surfaceForm = word,
        lemma = lemma,
        sourceLanguage = "en",
        targetLanguage = "tr",
        selectedSenseId = senseId?.let(::SenseId),
        contextualMeaning = meaning,
        sourceSentence = sentence,
        translatedSentence = "Merkez bankası faiz oranlarını ayarladı.",
        documentId = docId,
        documentRevision = 1,
        pageIndex = 3,
        documentAnchorId = null,
        alternativeMeanings = listOf("nehir kıyısı"),
        selectedSynonyms = listOf("depository"),
        pronunciation = Pronunciation("/bæŋk/"),
        providerProvenance = listOf(LexicalProvenance.UserAuthored(clock.nowMillis())),
        savedAt = clock.nowMillis(),
    )

    @Test
    fun `vocabulary capture converts cleanly and survives deletion of source PDF and capture`() = runBlocking {
        seedDocument("doc-1", "Cognitive Science Review")
        val cap = sampleCapture("cap-ret", "retention", "retention", "s-ret", "akılda tutma", "Repeated exposure improves retention.")
        vocabRepo.save(cap)

        val unmigrated = learningRepo.unmigratedCaptures()
        assertEquals(1, unmigrated.size)

        val res = learningRepo.convertCaptureToNoteAndCards(cap) as AppResult.Ok
        val (note, cards) = res.value
        assertEquals("Cognitive Science Review", note.documentTitleSnapshot)
        assertEquals("Repeated exposure improves retention.", note.sourceSentence)
        assertTrue(cards.size >= 3) // Recognition, Reverse, Cloze, etc.
        assertEquals(0, learningRepo.unmigratedCaptures().size)

        // Delete original PDF and capture — learning note & cards MUST survive!
        db.documentDao().delete("doc-1")
        vocabRepo.delete("cap-ret")

        val survivingNote = noteRepo.byId(note.id)
        assertNotNull(survivingNote)
        assertEquals("Cognitive Science Review", survivingNote!!.documentTitleSnapshot)
        assertEquals("Repeated exposure improves retention.", survivingNote.sourceSentence)
        assertEquals(cards.size, cardRepo.forNote(note.id).size)
    }

    @Test
    fun `multiple senses remain separate, duplicate detector identifies reasons, and merge preserves review history`() = runBlocking {
        seedDocument()
        val capFinance = sampleCapture("cap-fin", "bank", "bank", "sense-finance", "finansal kurum", "The bank raised rates.")
        val capRiver = sampleCapture("cap-riv", "bank", "bank", "sense-river", "nehir kıyısı", "We sat on the river bank.")
        vocabRepo.save(capFinance)
        vocabRepo.save(capRiver)

        val (noteFin, cardsFin) = (learningRepo.convertCaptureToNoteAndCards(capFinance) as AppResult.Ok).value
        val (noteRiv, cardsRiv) = (learningRepo.convertCaptureToNoteAndCards(capRiver) as AppResult.Ok).value

        // Two separate senses must never auto-merge
        assertEquals(2, noteRepo.byNormalizedLemma("bank").size)

        // Duplicate detection reports SAME_LEMMA_DIFFERENT_SENSE
        val dupes = noteRepo.detectDuplicates(noteFin)
        assertEquals(1, dupes.size)
        assertTrue(DuplicateMatchReason.SAME_LEMMA_DIFFERENT_SENSE in dupes.first().reasons)

        // Grade a card on noteRiv so it has real FSRS review history before merging
        val session = (sessionManager.startSession(respectSiblingBurying = false) as AppResult.Ok).value
        // Advance until we grade at least one card belonging to noteRiv
        var gradedRivCardId: String? = null
        var activeSession = session
        while (activeSession.currentCardId != null) {
            val cid = activeSession.currentCardId!!
            val submit = (sessionManager.submitGrade(activeSession.id, cid, RecallGrade.EASY, 900L) as AppResult.Ok).value
            activeSession = submit.session
            if (cardsRiv.any { it.id == cid }) {
                gradedRivCardId = cid
                break
            }
        }
        assertNotNull(gradedRivCardId)
        val eventsBefore = historyRepo.eventsForCard(gradedRivCardId!!).size
        assertEquals(1, eventsBefore)

        // Intentionally merge noteRiv into noteFin -> cards & review history preserved, sentence appended as AdditionalExample!
        val mergeRes = (noteRepo.mergeNotes(noteRiv.id, noteFin.id) as AppResult.Ok).value
        assertEquals(cardsRiv.size, mergeRes.movedCardIds.size)
        assertEquals(1, mergeRes.preservedReviewEventCount)
        assertEquals(1, mergeRes.addedExamplesCount)
        assertNull(noteRepo.byId(noteRiv.id))
        assertEquals(cardsFin.size + cardsRiv.size, cardRepo.forNote(noteFin.id).size)
        assertEquals(1, historyRepo.eventsForCard(gradedRivCardId).size)
        assertEquals("The bank raised rates.", noteRepo.byId(noteFin.id)!!.sourceSentence)
        assertTrue(noteRepo.byId(noteFin.id)!!.additionalExamples.any { it.sentence == "We sat on the river bank." })
    }

    @Test
    fun `transactional grading is idempotent, undo restores exact FSRS snapshot, and siblings are buried for today`() = runBlocking {
        seedDocument()
        val cap = sampleCapture(
            "cap-1", "retention", "retention", "s-1", "akılda tutma",
            "Repeated exposure improves retention.",
        )
        vocabRepo.save(cap)
        val (note, cards) = (learningRepo.convertCaptureToNoteAndCards(
            cap,
            selectedCardTypes = setOf(CardType.WORD_RECOGNITION, CardType.CONTEXTUAL_CLOZE),
        ) as AppResult.Ok).value
        assertEquals(2, cards.size)

        // With sibling burying enabled, only 1 sibling enters today's queue!
        val session = (sessionManager.startSession(respectSiblingBurying = true) as AppResult.Ok).value
        assertEquals(1, session.queueCardIds.size)
        val activeCardId = session.currentCardId!!
        val siblingCardId = cards.first { it.id != activeCardId }.id

        val eventId = "fixed-idempotent-event-1"
        val firstSubmit = (sessionManager.submitGrade(session.id, activeCardId, RecallGrade.EASY, 1200L, eventId) as AppResult.Ok).value
        assertFalse(firstSubmit.wasDuplicateSubmission)
        assertEquals(LearningState.REVIEW, firstSubmit.updatedState.learningState)
        assertTrue(siblingCardId in firstSubmit.buriedSiblingIds)
        assertEquals(StudySessionStatus.COMPLETED, firstSubmit.session.status)

        // Duplicate tap with same eventId must NOT double-grade!
        val dupSubmit = (sessionManager.submitGrade(session.id, activeCardId, RecallGrade.EASY, 1200L, eventId) as AppResult.Ok).value
        assertTrue(dupSubmit.wasDuplicateSubmission)
        assertEquals(1, historyRepo.eventsForCard(activeCardId).size)

        // Sibling is buried for current study day
        val buriedSib = cardRepo.byId(siblingCardId)!!
        assertEquals(clock.studyDayFor().toString(), buriedSib.buriedUntilStudyDay)

        // Undo rolls back scheduling state to NEW, unburies sibling, and re-activates session!
        val undoRes = (sessionManager.undoLastGrade(session.id) as AppResult.Ok).value
        assertEquals(activeCardId, undoRes.restoredCardId)
        assertEquals(LearningState.NEW, undoRes.restoredState.learningState)
        assertNull(undoRes.restoredState.stability)
        assertEquals(0, historyRepo.eventsForCard(activeCardId).size)
        assertNull(cardRepo.byId(siblingCardId)!!.buriedUntilStudyDay)
        assertEquals(StudySessionStatus.ACTIVE, undoRes.session.status)
        assertEquals(activeCardId, undoRes.session.currentCardId)
    }

    @Test
    fun `suspended cards are excluded, session pauses and terminates without auto-grading, and deck delete preserves notes`() = runBlocking {
        seedDocument()
        val (_, defaultPreset) = deckRepo.ensureDefaults()
        val customDeck = LearningDeck(
            id = "deck-ml",
            title = "Machine Learning",
            schedulerPresetId = defaultPreset.id,
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        deckRepo.saveDeck(customDeck)

        val cap1 = sampleCapture("cap-a", "gradient", "gradient", "s-g", "gradyan", "The gradient converged quickly.")
        val cap2 = sampleCapture("cap-b", "entropy", "entropy", "s-e", "entropi", "Cross entropy measures divergence.")
        vocabRepo.save(cap1)
        vocabRepo.save(cap2)

        val (_, cards1) = (learningRepo.convertCaptureToNoteAndCards(cap1, customDeck.id, setOf(CardType.WORD_RECOGNITION)) as AppResult.Ok).value
        val (_, cards2) = (learningRepo.convertCaptureToNoteAndCards(cap2, customDeck.id, setOf(CardType.WORD_RECOGNITION)) as AppResult.Ok).value

        // Suspend card1
        cardRepo.setSuspended(cards1.first().id, true)
        val session = (sessionManager.startSession(deckId = customDeck.id) as AppResult.Ok).value
        assertEquals(listOf(cards2.first().id), session.queueCardIds)

        // Pause and resume persist across reload without grading
        val paused = (sessionManager.pauseSession(session.id) as AppResult.Ok).value
        assertEquals(StudySessionStatus.PAUSED, paused.status)
        assertEquals(session.id, sessionManager.getOpenSession()?.id)

        val resumed = (sessionManager.resumeSession(session.id) as AppResult.Ok).value
        assertEquals(StudySessionStatus.ACTIVE, resumed.status)

        val terminated = (sessionManager.terminateSession(session.id) as AppResult.Ok).value
        assertEquals(StudySessionStatus.TERMINATED, terminated.status)
        assertEquals(0, historyRepo.allActiveEvents().size) // Never auto-graded on terminate!

        // Deleting customDeck moves both cards safely to default deck and preserves notes
        val moved = (deckRepo.deleteDeckPreservingNotes(customDeck.id) as AppResult.Ok).value
        assertEquals(2, moved)
        assertNull(deckRepo.deckById(customDeck.id))
        assertEquals(LearningDeck.DEFAULT_DECK_ID, cardRepo.byId(cards1.first().id)!!.deckId)
        assertEquals(LearningDeck.DEFAULT_DECK_ID, cardRepo.byId(cards2.first().id)!!.deckId)
        assertEquals(2, noteRepo.all().size)

        // Assigning a higher-retention preset with replay succeeds cleanly
        val strictPreset = SchedulerPreset(
            id = "preset-95",
            name = "High Retention 95%",
            configuration = SchedulerConfiguration(desiredRetention = 0.95, enableFuzzing = false),
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        deckRepo.savePreset(strictPreset)
        val replayed = (deckRepo.assignPresetToDeck(LearningDeck.DEFAULT_DECK_ID, strictPreset.id, replayHistory = true) as AppResult.Ok).value
        assertEquals(2, replayed)
        assertEquals(strictPreset.id, cardRepo.schedulingState(cards2.first().id)!!.schedulerPresetId)
    }
}
