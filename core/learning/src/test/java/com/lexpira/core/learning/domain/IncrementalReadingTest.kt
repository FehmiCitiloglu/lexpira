package com.lexpira.core.learning.domain

import androidx.room.Room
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
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.dictionary.morphology.DefaultWordNormalizer
import com.lexpira.core.document.DocumentId
import com.lexpira.core.learning.scheduler.FixedStudyDayClock
import com.lexpira.core.learning.scheduler.Fsrs6Scheduler
import com.lexpira.core.learning.scheduler.RecallGrade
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class IncrementalReadingTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var clock: FixedStudyDayClock
    private lateinit var scheduler: Fsrs6Scheduler
    private lateinit var annotationRepo: DefaultAnnotationRepository
    private lateinit var linkRepo: DefaultResearchLinkRepository
    private lateinit var noteRepo: RoomLearningNoteRepository
    private lateinit var cardRepo: RoomStudyCardRepository
    private lateinit var deckRepo: RoomDeckRepository
    private lateinit var templateRepo: RoomCardTemplateRepository
    private lateinit var irRepo: RoomIncrementalReadingRepository

    @Before
    fun setUp() = runBlocking {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        clock = FixedStudyDayClock(Instant.parse("2026-11-23T10:00:00Z"), ZoneId.of("UTC"))
        scheduler = Fsrs6Scheduler(randomUnitDouble = { 0.5 })
        val indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao())
        annotationRepo = DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        linkRepo = DefaultResearchLinkRepository(db.relationDao(), db.annotationDao(), db.learningNoteDao())
        noteRepo = RoomLearningNoteRepository(db, DefaultWordNormalizer(), clock)
        cardRepo = RoomStudyCardRepository(db, clock)
        deckRepo = RoomDeckRepository(db, scheduler, clock)
        templateRepo = RoomCardTemplateRepository(db, clock)
        irRepo = RoomIncrementalReadingRepository(
            db = db,
            scheduler = scheduler,
            noteRepository = noteRepo,
            cardRepository = cardRepo,
            deckRepository = deckRepo,
            templateRepository = templateRepo,
            cardGenerator = DefaultCardGenerationService(),
            researchLinkRepository = linkRepo,
            clock = clock,
        )
        db.documentDao().upsert(
            DocumentEntity("doc-1", "Attention Is All You Need", "content://p", "COPIED", "p.pdf", 100, 15, "application/pdf", "h1", 0, 1, 1),
        )
    }

    @After
    fun tearDown() {
        db.close()
    }

    private fun researchAnnotation(id: String, noteType: NoteType, content: String): Annotation {
        val anchor = AnchorBuilder({ "anc-$id" }, { clock.nowMillis() }).build(
            DocumentId("doc-1"),
            0,
            listOf(SelectedPageSegment(0, content, 0, content.length.coerceAtMost(20), listOf(TextQuad(10f, 10f, 50f, 20f)), "", "")),
            ExtractionMethod.USER_SELECTED_REGION,
        )
        return Annotation(
            id = AnnotationId(id),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            type = AnnotationType.RESEARCH_REFERENCE,
            anchors = listOf(anchor),
            authorLocalId = "local",
            colorArgb = 0xFFFFD54FL,
            opacity = 1f,
            title = "Note $id",
            content = content,
            payload = AnnotationPayload.ResearchNote(noteType = noteType),
            createdAt = clock.nowMillis(),
            updatedAt = clock.nowMillis(),
            deletedAt = null,
        )
    }

    @Test
    fun `syncs TO_REVIEW and QUESTION notes only and deduplicates repeated syncs`() = runBlocking {
        assertTrue(annotationRepo.upsert(researchAnnotation("ann-review", NoteType.TO_REVIEW, "Revisit multi-head scaling factor")) is AppResult.Ok)
        assertTrue(annotationRepo.upsert(researchAnnotation("ann-question", NoteType.QUESTION, "Why divide by sqrt(d_k)?")) is AppResult.Ok)
        assertTrue(annotationRepo.upsert(researchAnnotation("ann-summary", NoteType.SUMMARY, "Transformer uses self-attention.")) is AppResult.Ok)

        val firstSync = irRepo.syncFromResearchAnnotations().getOrNull()!!
        assertEquals(2, firstSync)

        val secondSync = irRepo.syncFromResearchAnnotations().getOrNull()!!
        assertEquals(0, secondSync)

        val queued = irRepo.all()
        assertEquals(2, queued.size)
        assertTrue(queued.any { it.annotationId == "ann-review" })
        assertTrue(queued.any { it.annotationId == "ann-question" })
    }

    @Test
    fun `priority modulates FSRS-6 incremental reading intervals`() = runBlocking {
        val high = irRepo.addPassage("doc-1", "Paper", null, 1, "Urgent theorem proof", priority = 95).getOrNull()!!
        val low = irRepo.addPassage("doc-1", "Paper", null, 2, "Background historical footnote", priority = 15).getOrNull()!!

        val highNext = irRepo.reviewItem(high.id, RecallGrade.GOOD).getOrNull()!!
        val lowNext = irRepo.reviewItem(low.id, RecallGrade.GOOD).getOrNull()!!

        assertTrue(
            "High-priority passage (${highNext.dueAtMillis}) should become due sooner than low-priority (${lowNext.dueAtMillis})",
            highNext.dueAtMillis < lowNext.dueAtMillis,
        )
        assertEquals(clock.nowMillis(), highNext.lastReviewedAtMillis)
        assertEquals(clock.nowMillis(), lowNext.lastReviewedAtMillis)
    }

    @Test
    fun `extracting sub-quote and converting to flashcard links RefType LEARNING_NOTE to source annotation`() = runBlocking {
        assertTrue(
            annotationRepo.upsert(
                researchAnnotation("ann-q1", NoteType.QUESTION, "Scaled dot-product attention prevents vanishing softmax gradients."),
            ) is AppResult.Ok,
        )
        irRepo.syncFromResearchAnnotations()
        val parent = irRepo.all().single()

        val child = irRepo.extractSubExcerpt(
            parentItemId = parent.id,
            subExcerptText = "Scaling by 1/sqrt(d_k) prevents softmax saturation.",
            markParentExtracted = true,
        ).getOrNull()!!

        assertEquals(IncrementalReadingStatus.EXTRACTED, irRepo.byId(parent.id)?.status)
        assertEquals(IncrementalReadingStatus.ACTIVE, child.status)

        val converted = irRepo.convertToFlashcard(
            itemId = child.id,
            promptFront = "Why scale attention dot products by 1/sqrt(d_k)?",
            answerBack = "To prevent large magnitudes from pushing softmax into regions with tiny gradients.",
            noteKind = LearningNoteKind.CONCEPT_QA,
            markItemDone = true,
        )
        assertTrue(converted is AppResult.Ok)
        val (note, cards) = (converted as AppResult.Ok).value
        assertEquals(1, cards.size)
        assertEquals(CardType.CONCEPT_QA, cards.single().cardType)
        assertEquals("ann-q1", note.sourceAnnotationId)
        assertEquals(IncrementalReadingStatus.DONE, irRepo.byId(child.id)?.status)

        // Verify RefType.LEARNING_NOTE -> RefType.ANNOTATION relation exists!
        val relations = linkRepo.relationsFor(RefType.LEARNING_NOTE, note.id)
        assertEquals(1, relations.size)
        assertEquals(RelationType.DERIVED_FROM, relations.single().relation)
        assertEquals(RefType.ANNOTATION, relations.single().toType)
        assertEquals("ann-q1", relations.single().toId)

        // Reopen transitions DONE back to ACTIVE.
        irRepo.reopen(child.id)
        assertEquals(IncrementalReadingStatus.ACTIVE, irRepo.byId(child.id)?.status)
    }
}
