package com.lexpira.core.learning.templates

import androidx.room.Room
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.learning.domain.CardType
import com.lexpira.core.learning.domain.LearningDeck
import com.lexpira.core.learning.domain.LearningNote
import com.lexpira.core.learning.domain.LearningNoteKind
import com.lexpira.core.learning.domain.OcclusionRect
import com.lexpira.core.learning.domain.RoomCardTemplateRepository
import com.lexpira.core.learning.domain.RoomDeckRepository
import com.lexpira.core.learning.domain.RoomLearningNoteRepository
import com.lexpira.core.learning.domain.RoomStudyCardRepository
import com.lexpira.core.learning.review.DefaultLearningSessionManager
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.RecallGrade
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
class ImageOcclusionCardTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler
    private lateinit var noteRepo: RoomLearningNoteRepository
    private lateinit var cardRepo: RoomStudyCardRepository
    private lateinit var deckRepo: RoomDeckRepository
    private lateinit var templateRepo: RoomCardTemplateRepository
    private lateinit var sessionManager: DefaultLearningSessionManager
    private val generator = DefaultCardGenerationService()
    private val renderer = DefaultCardTemplateRenderer()

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FixedStudyDayClock(Instant.parse("2026-11-23T12:00:00Z"), ZoneId.of("UTC"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        noteRepo = RoomLearningNoteRepository(db, DefaultWordNormalizer(), clock)
        cardRepo = RoomStudyCardRepository(db, clock)
        deckRepo = RoomDeckRepository(db, scheduler, clock)
        templateRepo = RoomCardTemplateRepository(db, clock)
        sessionManager = DefaultLearningSessionManager(db, deckRepo, scheduler, clock)
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun sampleOcclusionNote(masks: List<OcclusionRect>): LearningNote = LearningNote(
        id = "note-io-1",
        lemma = "Neuron Anatomy",
        normalizedLemma = "neuron anatomy",
        surfaceForm = "Neuron Anatomy",
        sourceLanguage = "en",
        targetLanguage = "en",
        contextualMeaning = "Axon, Dendrite, Myelin Sheath",
        sourceSentence = "Diagram of a myelinated motor neuron.",
        createdAt = clock.nowMillis(),
        updatedAt = clock.nowMillis(),
        noteKind = LearningNoteKind.IMAGE_OCCLUSION,
        promptFront = "Identify the labeled neuron structures",
        answerBack = "Axon, Dendrite, Myelin Sheath",
        imageExcerptId = "fig-neuron-1",
        occlusionMasks = masks,
    )

    @Test
    fun `grouped and ungrouped masks generate one FSRS card per distinct mask group`() = runBlocking {
        val templates = templateRepo.ensureDefaultTemplates()
        val masks = listOf(
            OcclusionRect(id = "m1", x = 0.1f, y = 0.1f, width = 0.2f, height = 0.1f, label = "Dendrite A", groupId = "G1"),
            OcclusionRect(id = "m2", x = 0.1f, y = 0.3f, width = 0.2f, height = 0.1f, label = "Dendrite B", groupId = "G1"),
            OcclusionRect(id = "m3", x = 0.6f, y = 0.5f, width = 0.25f, height = 0.12f, label = "Axon", groupId = null),
        )
        val note = sampleOcclusionNote(masks)

        val report = generator.generateCards(
            note = note,
            deckId = LearningDeck.DEFAULT_DECK_ID,
            enabledTemplates = templates,
            requestedTypes = setOf(CardType.IMAGE_OCCLUSION_ONE),
            existingCardTypes = emptySet(),
            nowMillis = clock.nowMillis(),
        )

        assertEquals(2, report.cards.size)
        val groupKeys = report.cards.map { it.frontConfig.occlusionMaskGroupId }.toSet()
        assertEquals(setOf("G1", "m3"), groupKeys)
    }

    @Test
    fun `Hide-One vs Hide-All modes render distinct front masking flags and reveal on back`() = runBlocking {
        val templates = templateRepo.ensureDefaultTemplates()
        val masks = listOf(
            OcclusionRect(id = "m1", x = 0.1f, y = 0.1f, width = 0.2f, height = 0.1f, label = "Soma"),
            OcclusionRect(id = "m2", x = 0.5f, y = 0.5f, width = 0.2f, height = 0.1f, label = "Axon"),
        )
        val note = sampleOcclusionNote(masks)

        val hideOneCards = generator.generateCards(
            note = note,
            deckId = LearningDeck.DEFAULT_DECK_ID,
            enabledTemplates = templates,
            requestedTypes = setOf(CardType.IMAGE_OCCLUSION_ONE),
            existingCardTypes = emptySet(),
            nowMillis = clock.nowMillis(),
        ).cards
        val hideAllCards = generator.generateCards(
            note = note,
            deckId = LearningDeck.DEFAULT_DECK_ID,
            enabledTemplates = templates,
            requestedTypes = setOf(CardType.IMAGE_OCCLUSION_ALL),
            existingCardTypes = emptySet(),
            nowMillis = clock.nowMillis(),
        ).cards

        val renderedOne = renderer.render(hideOneCards.first(), note)
        assertFalse(renderedOne.front.hideOtherOcclusionMasks)
        assertFalse(renderedOne.front.revealActiveOcclusionMask)
        assertTrue(renderedOne.back.revealActiveOcclusionMask)
        assertEquals("fig-neuron-1", renderedOne.front.imageExcerptId)
        assertEquals("m1", renderedOne.front.activeOcclusionTargetId)

        val renderedAll = renderer.render(hideAllCards.first(), note)
        assertTrue(renderedAll.front.hideOtherOcclusionMasks)
        assertFalse(renderedAll.front.revealActiveOcclusionMask)
        assertTrue(renderedAll.back.revealActiveOcclusionMask)
        assertTrue(renderedAll.front.occlusionMasks.size == 2)
    }

    @Test
    fun `editing image occlusion masks adds new cards while preserving existing FSRS review history`() = runBlocking {
        val (defaultDeck, defaultPreset) = deckRepo.ensureDefaults()
        val templates = templateRepo.ensureDefaultTemplates()
        val initialMasks = listOf(
            OcclusionRect(id = "m1", x = 0.1f, y = 0.1f, width = 0.2f, height = 0.1f, label = "Soma"),
        )
        val initialNote = sampleOcclusionNote(initialMasks)
        noteRepo.upsert(initialNote)

        val initialCards = generator.generateCards(
            note = initialNote,
            deckId = defaultDeck.id,
            enabledTemplates = templates,
            requestedTypes = setOf(CardType.IMAGE_OCCLUSION_ONE),
            existingCardTypes = emptySet(),
            nowMillis = clock.nowMillis(),
        ).cards
        initialCards.forEach { cardRepo.createCardWithInitialState(it, defaultPreset.id) }
        val originalCardId = initialCards.single().id

        // Grade the first card so it accumulates FSRS-6 review history & stability.
        val session = sessionManager.startSession(deckId = defaultDeck.id).getOrNull()!!
        sessionManager.submitGrade(session.id, originalCardId, RecallGrade.GOOD, responseDurationMs = 1800L)
        val stateAfterReview = cardRepo.schedulingState(originalCardId)!!
        assertEquals(1, stateAfterReview.reviewCount)

        // Edit the note to rename mask m1 label and add a second mask m2.
        val updatedNote = initialNote.copy(
            occlusionMasks = listOf(
                OcclusionRect(id = "m1", x = 0.1f, y = 0.1f, width = 0.2f, height = 0.1f, label = "Cell Body (Soma)"),
                OcclusionRect(id = "m2", x = 0.5f, y = 0.5f, width = 0.2f, height = 0.1f, label = "Synapse"),
            ),
        )
        noteRepo.upsert(updatedNote)

        val existingKeys = cardRepo.forNote(updatedNote.id).mapNotNull { it.frontConfig.occlusionMaskGroupId }.toSet()
        val candidateCards = generator.generateCards(
            note = updatedNote,
            deckId = defaultDeck.id,
            enabledTemplates = templates,
            requestedTypes = setOf(CardType.IMAGE_OCCLUSION_ONE),
            existingCardTypes = emptySet(),
            nowMillis = clock.nowMillis(),
        ).cards.filter { it.frontConfig.occlusionMaskGroupId !in existingKeys }
        candidateCards.forEach { cardRepo.createCardWithInitialState(it, defaultPreset.id) }

        val allCards = cardRepo.forNote(updatedNote.id)
        assertEquals(2, allCards.size)
        val preservedState = cardRepo.schedulingState(originalCardId)!!
        assertEquals(1, preservedState.reviewCount)
        assertEquals(stateAfterReview.stability, preservedState.stability)
    }
}
