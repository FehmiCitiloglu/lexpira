package com.lexpira.core.learning.review

import androidx.room.Room
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.CardSchedulingStateEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.dictionary.domain.PartOfSpeech
import com.lexpira.core.dictionary.domain.VocabularyCapture
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.dictionary.repository.RoomVocabularyCaptureRepository
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.DefaultLearningRepository
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.NoteExtractionSource
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomLearningSettingsRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.LearningState
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.ReviewOrder
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.scheduler.SchedulerVersion
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config
import java.time.Instant
import java.time.ZoneId
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class LearningPhase1FixesTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler
    private lateinit var vocabRepo: RoomVocabularyCaptureRepository
    private lateinit var noteRepo: RoomLearningNoteRepository
    private lateinit var cardRepo: RoomStudyCardRepository
    private lateinit var deckRepo: RoomDeckRepository
    private lateinit var templateRepo: RoomCardTemplateRepository
    private lateinit var settingsRepo: RoomLearningSettingsRepository
    private lateinit var learningRepo: DefaultLearningRepository
    private lateinit var sessionManager: DefaultLearningSessionManager

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FixedStudyDayClock(Instant.parse("2026-11-20T12:00:00Z"), ZoneId.of("UTC"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        val normalizer = DefaultWordNormalizer()
        vocabRepo = RoomVocabularyCaptureRepository(db, normalizer, ResearchIndexer(db.researchFtsDao(), db.documentDao()))
        noteRepo = RoomLearningNoteRepository(db, normalizer, clock)
        cardRepo = RoomStudyCardRepository(db, clock)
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
    fun tearDown() = db.close()

    private suspend fun seedDocument(id: String = "doc-1") {
        db.documentDao().upsert(
            DocumentEntity(
                documentId = id,
                title = "Cognitive Neuroscience",
                sourceUri = "content://paper/$id",
                storageMode = "COPIED",
                localFileName = "$id.pdf",
                sizeBytes = 2048,
                pageCount = 20,
                mimeType = "application/pdf",
                contentHash = "sha-$id",
                documentRevision = 1,
                addedAt = 1000L,
                lastOpenedAt = 1000L,
            )
        )
    }

    private suspend fun seedWordCard(
        id: String,
        word: String,
        deckId: String,
        anchorId: String? = null,
        pos: PartOfSpeech? = null,
    ): String {
        val capture = VocabularyCapture(
            id = "cap-$id",
            surfaceForm = word,
            lemma = word,
            sourceLanguage = "en",
            targetLanguage = "tr",
            selectedSenseId = null,
            contextualMeaning = "anlam-$word",
            sourceSentence = "The $word appeared in the text.",
            translatedSentence = "Metinde $word göründü.",
            documentId = "doc-1",
            documentRevision = 1,
            pageIndex = 1,
            documentAnchorId = anchorId,
            alternativeMeanings = emptyList(),
            selectedSynonyms = emptyList(),
            pronunciation = null,
            providerProvenance = emptyList(),
            savedAt = clock.nowMillis(),
            partOfSpeech = pos,
        )
        vocabRepo.save(capture)
        val res = learningRepo.convertCaptureToNoteAndCards(
            capture = capture,
            deckId = deckId,
            selectedCardTypes = setOf(CardType.WORD_RECOGNITION),
        ) as AppResult.Ok
        return res.value.second.single().id
    }

    @Test
    fun `daily newCardsPerDay cap subtracts new cards already reviewed earlier on the same studyDay and is deck-scoped`() = runBlocking {
        seedDocument()
        val presetA = SchedulerPreset(
            id = "preset-cap-2",
            name = "Cap 2 New",
            configuration = SchedulerConfiguration(
                newCardsPerDay = 2,
                maxReviewsPerDay = 50,
            ),
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        deckRepo.savePreset(presetA)
        val deckA = LearningDeck(
            id = "deck-a",
            title = "Deck A",
            schedulerPresetId = presetA.id,
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        val deckB = LearningDeck(
            id = "deck-b",
            title = "Deck B",
            schedulerPresetId = presetA.id,
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        deckRepo.saveDeck(deckA)
        deckRepo.saveDeck(deckB)

        val a1 = seedWordCard("a1", "alpha", deckA.id)
        seedWordCard("a2", "beta", deckA.id)
        seedWordCard("a3", "gamma", deckA.id)
        val b1 = seedWordCard("b1", "delta", deckB.id)
        seedWordCard("b2", "epsilon", deckB.id)
        seedWordCard("b3", "zeta", deckB.id)

        // Session 1 in Deck A: review 1 new card with EASY so it graduates out of NEW, then terminate session.
        val s1 = (sessionManager.startSession(deckId = deckA.id) as AppResult.Ok).value
        assertEquals(2, s1.queueCardIds.size)
        val firstCardId = s1.queueCardIds.first()
        assertTrue(sessionManager.submitGrade(s1.id, firstCardId, RecallGrade.EASY) is AppResult.Ok)
        assertTrue(sessionManager.terminateSession(s1.id) is AppResult.Ok)

        // Deck B is independent: its session should still get full 2 new cards (deck-scoped!).
        val sB = (sessionManager.startSession(deckId = deckB.id) as AppResult.Ok).value
        assertEquals(2, sB.queueCardIds.size)
        assertTrue(sessionManager.submitGrade(sB.id, b1, RecallGrade.EASY) is AppResult.Ok)
        assertTrue(sessionManager.terminateSession(sB.id) is AppResult.Ok)

        // Session 2 in Deck A on the SAME studyDay: only 1 new card should remain under Deck A's cap of 2!
        val s2 = (sessionManager.startSession(deckId = deckA.id) as AppResult.Ok).value
        assertEquals(1, s2.queueCardIds.size)
        assertTrue(firstCardId !in s2.queueCardIds)
        assertTrue(sessionManager.submitGrade(s2.id, s2.queueCardIds.single(), RecallGrade.EASY) is AppResult.Ok)
        assertTrue(sessionManager.terminateSession(s2.id) is AppResult.Ok)

        // Session 3 in Deck A on the SAME studyDay: 0 new cards left (cap of 2 exhausted).
        val s3 = (sessionManager.startSession(deckId = deckA.id) as AppResult.Ok).value
        assertEquals(0, s3.queueCardIds.size)
        assertTrue(a1.isNotBlank())
    }

    @Test
    fun `ReviewOrder OVERDUE_FIRST ranks by relative overdue ratio instead of raw dueAtMillis`() = runBlocking {
        seedDocument()
        val preset = SchedulerPreset(
            id = "preset-overdue",
            name = "Overdue Ratio",
            configuration = SchedulerConfiguration(
                reviewOrder = ReviewOrder.OVERDUE_FIRST,
                newCardsPerDay = 10,
                maxReviewsPerDay = 50,
            ),
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        deckRepo.savePreset(preset)
        val deck = LearningDeck(
            id = "deck-overdue",
            title = "Overdue Deck",
            schedulerPresetId = preset.id,
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        deckRepo.saveDeck(deck)

        val shortIntervalCardId = seedWordCard("short", "synapse", deck.id)
        val longIntervalCardId = seedWordCard("long", "cortex", deck.id)

        val now = clock.nowMillis()
        val dayMs = TimeUnit.DAYS.toMillis(1)

        // Long-interval card: 30-day interval, overdue by 3 days (earlier dueAt, ratio = 3/30 = 0.10).
        db.cardSchedulingStateDao().upsert(
            CardSchedulingStateEntity(
                cardId = longIntervalCardId,
                schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
                schedulerPresetId = preset.id,
                stability = 30.0,
                difficulty = 5.0,
                learningStep = null,
                lastReviewAt = now - 33 * dayMs,
                dueAt = now - 3 * dayMs,
                scheduledIntervalMs = 30 * dayMs,
                reviewCount = 5,
                lapseCount = 0,
                learningState = LearningState.REVIEW.name,
                schedulerSpecificStateJson = "{}",
                updatedAt = now,
            )
        )
        // Short-interval card: 1-day interval, overdue by 2 days (later dueAt, ratio = 2/1 = 2.00!).
        db.cardSchedulingStateDao().upsert(
            CardSchedulingStateEntity(
                cardId = shortIntervalCardId,
                schedulerVersion = SchedulerVersion.FSRS_6_1_0.id,
                schedulerPresetId = preset.id,
                stability = 1.0,
                difficulty = 5.0,
                learningStep = null,
                lastReviewAt = now - 3 * dayMs,
                dueAt = now - 2 * dayMs,
                scheduledIntervalMs = 1 * dayMs,
                reviewCount = 2,
                lapseCount = 0,
                learningState = LearningState.REVIEW.name,
                schedulerSpecificStateJson = "{}",
                updatedAt = now,
            )
        )

        val session = (sessionManager.startSession(deckId = deck.id) as AppResult.Ok).value
        assertEquals(listOf(shortIntervalCardId, longIntervalCardId), session.queueCardIds)
    }

    @Test
    fun `convertCaptureToNoteAndCards preserves OCR_TEXT anchor extractionMethod and partOfSpeech`() = runBlocking {
        seedDocument()
        val (defaultDeck, _) = deckRepo.ensureDefaults()
        db.annotationDao().insertAnnotationIgnore(
            AnnotationEntity(
                annotationId = "ann-ocr-1",
                documentId = "doc-1",
                documentRevision = 1,
                type = "RESEARCH_REFERENCE",
                authorLocalId = "local",
                colorArgb = 0xFFFFE066,
                opacity = 1f,
                title = null,
                content = null,
                payloadJson = "{}",
                createdAt = 1000L,
                updatedAt = 1000L,
                deletedAt = null,
                annotationVersion = 1,
            )
        )
        db.annotationDao().insertAnchors(
            listOf(
                TextAnchorEntity(
                    anchorId = "anchor-ocr-1",
                    annotationId = "ann-ocr-1",
                    ordinal = 0,
                    documentId = "doc-1",
                    documentRevision = 1,
                    startPageIndex = 2,
                    endPageIndex = 2,
                    selectedText = "oscillation",
                    exactTextHash = "hash-osc",
                    prefixText = "theta ",
                    suffixText = " drives",
                    startTextOffset = 6,
                    endTextOffset = 17,
                    pageGeometryJson = "[]",
                    extractionMethod = "OCR_TEXT",
                    extractionVersion = 1,
                    anchorVersion = 1,
                    createdAt = 1000L,
                    updatedAt = 1000L,
                )
            )
        )

        val capture = VocabularyCapture(
            id = "cap-ocr-osc",
            surfaceForm = "oscillation",
            lemma = "oscillation",
            sourceLanguage = "en",
            targetLanguage = "tr",
            selectedSenseId = null,
            contextualMeaning = "salınım",
            sourceSentence = "Theta oscillation drives memory encoding.",
            translatedSentence = "Teta salınımı bellek kodlamasını yönlendirir.",
            documentId = "doc-1",
            documentRevision = 1,
            pageIndex = 2,
            documentAnchorId = "anchor-ocr-1",
            alternativeMeanings = emptyList(),
            selectedSynonyms = emptyList(),
            pronunciation = null,
            providerProvenance = emptyList(),
            savedAt = clock.nowMillis(),
            partOfSpeech = PartOfSpeech.NOUN,
        )
        vocabRepo.save(capture)

        val converted = learningRepo.convertCaptureToNoteAndCards(
            capture = capture,
            deckId = defaultDeck.id,
            selectedCardTypes = setOf(CardType.WORD_RECOGNITION),
        ) as AppResult.Ok

        val note = converted.value.first
        assertEquals(NoteExtractionSource.OCR_TEXT, note.extractionMethod)
        assertEquals(PartOfSpeech.NOUN, note.partOfSpeech)
    }
}
