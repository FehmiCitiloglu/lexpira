package com.lexpira.core.learning.domain

import androidx.room.Room
import com.lexpira.core.ai.api.AICapability
import com.lexpira.core.ai.api.AIModel
import com.lexpira.core.ai.api.AIProvider
import com.lexpira.core.ai.api.AIProviderRegistry
import com.lexpira.core.ai.api.AIRequestRouter
import com.lexpira.core.ai.api.NoAiProvider
import com.lexpira.core.ai.domain.AiResponseCache
import com.lexpira.core.ai.domain.AiUsageRecorder
import com.lexpira.core.annotation.anchor.AnchorBuilder
import com.lexpira.core.annotation.anchor.SelectedPageSegment
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository
import com.lexpira.core.annotation.repository.impl.DefaultResearchLinkRepository
import com.lexpira.core.annotation.repository.impl.DefaultTagRepository
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.common.preferences.DefaultEnglishPreferenceSource
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.document.DocumentId
import com.lexpira.core.learning.ai.AiCardSuggestionService
import com.lexpira.core.learning.bridge.DefaultLearningCaptureBridge
import com.lexpira.core.learning.bridge.QuickCardRequest
import com.lexpira.core.learning.review.DefaultLearningSessionManager
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.RecallGrade
import com.lexpira.core.learning.scheduler.SchedulerConfiguration
import com.lexpira.core.learning.scheduler.SchedulerPreset
import com.lexpira.core.learning.templates.DefaultCardGenerationService
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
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
class UnifiedTagsAndBridgeTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler
    private lateinit var tagRepo: DefaultTagRepository
    private lateinit var annotationRepo: DefaultAnnotationRepository
    private lateinit var linkRepo: DefaultResearchLinkRepository
    private lateinit var noteRepo: RoomLearningNoteRepository
    private lateinit var cardRepo: RoomStudyCardRepository
    private lateinit var deckRepo: RoomDeckRepository
    private lateinit var templateRepo: RoomCardTemplateRepository
    private lateinit var bridge: DefaultLearningCaptureBridge
    private lateinit var sessionManager: DefaultLearningSessionManager

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FixedStudyDayClock(Instant.parse("2026-11-23T09:00:00Z"), ZoneId.of("UTC"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        val indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao())
        tagRepo = DefaultTagRepository(db.tagDao(), db.annotationDao(), indexer)
        annotationRepo = DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        linkRepo = DefaultResearchLinkRepository(db.relationDao(), db.annotationDao(), db.learningNoteDao())
        noteRepo = RoomLearningNoteRepository(db, DefaultWordNormalizer(), clock)
        cardRepo = RoomStudyCardRepository(db, clock)
        deckRepo = RoomDeckRepository(db, scheduler, clock)
        templateRepo = RoomCardTemplateRepository(db, clock)
        val settingsRepo = RoomLearningSettingsRepository(db, clock)
        val gen = DefaultCardGenerationService()
        val irRepo = RoomIncrementalReadingRepository(db, scheduler, noteRepo, cardRepo, deckRepo, templateRepo, gen, linkRepo, clock)
        val noRegistry = object : AIProviderRegistry {
            override fun providers(): List<AIProvider> = listOf(NoAiProvider)
            override fun provider(id: String): AIProvider? = if (id == NoAiProvider.providerId) NoAiProvider else null
            override suspend fun active(): AIProvider = NoAiProvider
        }
        val noRouter = object : AIRequestRouter {
            override suspend fun resolve(capability: AICapability, preferredModelId: String?): AppResult<AIModel> =
                AppResult.err(com.lexpira.core.common.AppError.FeatureUnavailable("Offline"))
        }
        val time = object : TimeProvider { override fun nowMillis(): Long = clock.nowMillis() }
        val aiService = AiCardSuggestionService(
            registry = noRegistry,
            router = noRouter,
            cache = AiResponseCache(db.aiMetadataDao(), time),
            usage = AiUsageRecorder(db.aiMetadataDao(), time),
            preferences = DefaultEnglishPreferenceSource,
            learningSettings = settingsRepo,
            time = time,
        )
        bridge = DefaultLearningCaptureBridge(
            noteRepository = noteRepo,
            cardRepository = cardRepo,
            deckRepository = deckRepo,
            templateRepository = templateRepo,
            cardGenerator = gen,
            aiSuggestionService = aiService,
            researchLinkRepository = linkRepo,
            incrementalReadingRepository = irRepo,
            clock = clock,
        )
        sessionManager = DefaultLearningSessionManager(db, deckRepo, scheduler, clock)
        db.documentDao().upsert(
            DocumentEntity("doc-u1", "Paper", "content://p", "COPIED", "p.pdf", 10, 5, "application/pdf", "h", 0, 1, 1),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `unified tag table shares single TagEntity between research notes and learning notes`() = runBlocking {
        // Research side creates tag "Machine Learning"
        val researchTag = tagRepo.create("Machine Learning", null, clock.nowMillis()).getOrNull()!!

        // Learning bridge creates card with differently cased "  machine learning " and a new tag "FSRS"
        val created = bridge.createQuickCard(
            QuickCardRequest(
                noteKind = LearningNoteKind.CONCEPT_QA,
                promptFront = "What is spaced repetition?",
                answerBack = "Reviewing material at expanding intervals before forgetting.",
                tags = listOf("  machine learning ", "FSRS"),
            ),
        ).getOrNull()!!

        val allTags = tagRepo.all()
        assertEquals(2, allTags.size)
        val noteTags = db.learningNoteTagDao().tagsForNote(created.note.id)
        assertEquals(2, noteTags.size)
        assertTrue(
            "LearningNote must reuse the exact same TagEntity id created by Research Notebook",
            noteTags.any { it.tagId == researchTag.id.value },
        )
    }

    @Test
    fun `one-click bridge links RefType LEARNING_NOTE to source research annotation and replays multi-deck preset`() = runBlocking {
        val anchor = AnchorBuilder({ "anc-bridge-1" }, { clock.nowMillis() }).build(
            DocumentId("doc-u1"),
            0,
            listOf(SelectedPageSegment(2, "Power-law decay fits human memory.", 0, 15, listOf(TextQuad(10f, 10f, 50f, 20f)), "", "")),
            ExtractionMethod.USER_SELECTED_REGION,
        )
        val ann = Annotation(
            id = AnnotationId("ann-bridge-1"),
            documentId = DocumentId("doc-u1"),
            documentRevision = 0,
            type = AnnotationType.RESEARCH_REFERENCE,
            anchors = listOf(anchor),
            authorLocalId = "local",
            colorArgb = 0xFFFFD54FL,
            opacity = 1f,
            title = "Key Insight",
            content = "Power-law decay fits human memory better than exponential decay.",
            payload = AnnotationPayload.ResearchNote(noteType = NoteType.GENERAL),
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
            deletedAt = null,
        )
        assertTrue(annotationRepo.upsert(ann) is AppResult.Ok)

        val quick = bridge.createQuickCard(
            QuickCardRequest(
                noteKind = LearningNoteKind.CONCEPT_QA,
                promptFront = "Which decay curve better models long-term forgetting?",
                answerBack = "Power-law decay.",
                documentId = "doc-u1",
                documentTitle = "Paper",
                sourceAnnotationId = ann.id.value,
                pageIndex = 2,
            ),
        ).getOrNull()!!

        // Relation exists
        val rels = linkRepo.relationsFor(RefType.LEARNING_NOTE, quick.note.id)
        assertEquals(1, rels.size)
        assertEquals(RelationType.DERIVED_FROM, rels.single().relation)
        assertEquals(ann.id.value, rels.single().toId)

        // Review the card once, then assign a custom high-retention preset with replayHistory=true
        val session = sessionManager.startSession(deckId = LearningDeck.DEFAULT_DECK_ID).getOrNull()!!
        val cardId = quick.cards.single().id
        sessionManager.submitGrade(session.id, cardId, RecallGrade.GOOD, responseDurationMs = 1200L)
        val stateBefore = cardRepo.schedulingState(cardId)!!

        val customPreset = SchedulerPreset(
            id = "preset-high-ret",
            name = "Exam 96%",
            configuration = SchedulerConfiguration(desiredRetention = 0.96),
            isDefault = false,
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
        )
        assertTrue(deckRepo.savePreset(customPreset) is AppResult.Ok)
        val replayedCount = deckRepo.assignPresetToDeck(
            deckId = LearningDeck.DEFAULT_DECK_ID,
            presetId = customPreset.id,
            replayHistory = true,
        ).getOrNull()!!

        assertEquals(1, replayedCount)
        val stateAfter = cardRepo.schedulingState(cardId)!!
        assertEquals(customPreset.id, stateAfter.schedulerPresetId)
        assertEquals(1, stateAfter.reviewCount)
        assertNotEquals(stateBefore.schedulerPresetId, stateAfter.schedulerPresetId)

        // Deleting non-default preset moves decks back to default preset cleanly
        assertTrue(deckRepo.deleteNonDefaultPreset(customPreset.id) is AppResult.Ok)
        assertEquals(SchedulerPreset.DEFAULT_PRESET_ID, deckRepo.deckById(LearningDeck.DEFAULT_DECK_ID)?.schedulerPresetId)
    }
}
