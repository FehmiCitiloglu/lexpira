package com.lexpira.core.pdfedit

import androidx.room.Room
import com.lexpira.core.common.TimeProvider
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.AnnotationEntity
import com.lexpira.core.database.entity.CardSchedulingStateEntity
import com.lexpira.core.database.entity.DocumentBookmarkEntity
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.IncrementalReadingItemEntity
import com.lexpira.core.database.entity.InkStrokeEntity
import com.lexpira.core.database.entity.LearningNoteEntity
import com.lexpira.core.database.entity.ReadingPositionEntity
import com.lexpira.core.database.entity.StudyCardEntity
import com.lexpira.core.database.entity.TextAnchorEntity
import com.lexpira.core.database.entity.VocabularyCaptureEntity
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.RuntimeEnvironment
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class AnchorRemapperTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var remapper: AnchorRemapper

    @Before
    fun setUp() {
        val ctx = RuntimeEnvironment.getApplication()
        db = Room.inMemoryDatabaseBuilder(ctx, LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        remapper = AnchorRemapper(db, object : TimeProvider { override fun nowMillis(): Long = 9000L })
    }

    @After
    fun tearDown() {
        db.close()
    }

    @Test
    fun `reordering pages deterministically remaps highlights, ink, bookmarks, vocab and FSRS notes`() = runBlocking {
        seedRichAcademicDocument("doc-1")

        val oldIds = listOf(
            DocumentPageIdentity("doc-1", "rev-0", "pg-A", currentPageIndex = 0),
            DocumentPageIdentity("doc-1", "rev-0", "pg-B", currentPageIndex = 1),
            DocumentPageIdentity("doc-1", "rev-0", "pg-C", currentPageIndex = 2),
        )
        // Reorder: [C, A, B] -> old 0 -> 1, old 1 -> 2, old 2 -> 0
        val newIds = listOf(
            DocumentPageIdentity("doc-1", "rev-1", "pg-C", currentPageIndex = 0),
            DocumentPageIdentity("doc-1", "rev-1", "pg-A", currentPageIndex = 1),
            DocumentPageIdentity("doc-1", "rev-1", "pg-B", currentPageIndex = 2),
        )

        val plan = remapper.computeRemapPlan(oldIds, newIds)
        assertEquals(mapOf(0 to 1, 1 to 2, 2 to 0), plan.oldToNewIndex)
        assertTrue(plan.deletedOldIndices.isEmpty())

        val summary = remapper.remapDocumentData("doc-1", newDocumentRevision = 1, newPageCount = 3, plan = plan)
        assertEquals(2, summary.remappedAnchors)
        assertEquals(0, summary.orphanedAnchorsPreserved)
        assertEquals(1, summary.remappedInkStrokes)
        assertEquals(1, summary.remappedBookmarks)
        assertEquals(1, summary.remappedVocabularyCaptures)
        assertEquals(1, summary.remappedLearningNotes)
        assertEquals(1, summary.remappedIncrementalItems)

        // Anchor originally on page 1 moved to page 2 (including geometry JSON!)
        val anchor1 = db.annotationDao().anchorById("anc-p1")!!
        assertEquals(2, anchor1.startPageIndex)
        assertEquals(2, anchor1.endPageIndex)
        assertTrue(anchor1.pageGeometryJson.contains("\"pageIndex\":2"))

        // Anchor originally on page 2 moved to page 0
        val anchor2 = db.annotationDao().anchorById("anc-p2")!!
        assertEquals(0, anchor2.startPageIndex)

        // Ink stroke on page 1 moved to page 2
        assertEquals(2, db.inkStrokeDao().byId("stroke-p1")?.pageIndex)

        // Bookmark on page 2 moved to page 0
        assertEquals(0, db.documentBookmarkDao().byId("bm-p2")?.pageIndex)

        // Vocabulary capture & FSRS learning note + study card + scheduling state survive intact!
        assertEquals(2, db.vocabularyDao().byId("cap-p1")?.pageIndex)
        assertEquals(2, db.learningNoteDao().byId("ln-p1")?.pageIndex)
        assertNotNull("FSRS study card must survive page reorder", db.studyCardDao().byId("card-p1"))
        assertEquals(12.5, db.cardSchedulingStateDao().byCardId("card-p1")?.stability ?: 0.0, 0.001)

        // Incremental reading item on page 2 moved to page 0
        assertEquals(0, db.incrementalReadingDao().all().first().pageIndex)
    }

    @Test
    fun `deleting a page warns via impact analysis and preserves research quotes, vocabulary, and FSRS cards as orphaned`() =
        runBlocking {
            seedRichAcademicDocument("doc-1")

            // Impact preview before deleting page 1
            val impact = remapper.analyzeDeletionImpact("doc-1", setOf(1))
            assertEquals(1, impact.affectedTextAnnotationsCount)
            assertEquals(1, impact.affectedInkStrokesCount)
            assertEquals(0, impact.affectedBookmarksCount)
            assertEquals(1, impact.affectedVocabularyCapturesCount)
            assertEquals(1, impact.affectedLearningNotesCount)

            val oldIds = listOf(
                DocumentPageIdentity("doc-1", "rev-0", "pg-A", currentPageIndex = 0),
                DocumentPageIdentity("doc-1", "rev-0", "pg-B", currentPageIndex = 1),
                DocumentPageIdentity("doc-1", "rev-0", "pg-C", currentPageIndex = 2),
            )
            // Delete pg-B (old index 1); pg-C shifts from 2 -> 1
            val newIds = listOf(
                DocumentPageIdentity("doc-1", "rev-1", "pg-A", currentPageIndex = 0),
                DocumentPageIdentity("doc-1", "rev-1", "pg-C", currentPageIndex = 1),
                DocumentPageIdentity("doc-1", "rev-1", "pg-B", currentPageIndex = -1, deleted = true),
            )

            val plan = remapper.computeRemapPlan(oldIds, newIds)
            assertEquals(setOf(1), plan.deletedOldIndices)
            val summary = remapper.remapDocumentData("doc-1", newDocumentRevision = 1, newPageCount = 2, plan = plan)
            assertEquals(1, summary.orphanedAnchorsPreserved)
            assertEquals(1, summary.orphanedVocabularyCapturesPreserved)
            assertEquals(1, summary.orphanedLearningNotesPreserved)

            // CRITICAL DATA SAFETY CHECK: research note, verbatim quote, vocab capture & FSRS note STILL EXIST!
            val preservedAnn = db.annotationDao().withAnchors("ann-p1")
            assertNotNull("Annotation must NEVER be deleted on page deletion", preservedAnn)
            val orphanedAnchor = preservedAnn!!.anchors.first()
            assertEquals(-1, orphanedAnchor.startPageIndex)
            assertEquals("Attention is all you need", orphanedAnchor.selectedText)

            val preservedCap = db.vocabularyDao().byId("cap-p1")
            assertNotNull("Vocabulary capture must NEVER be deleted on page deletion", preservedCap)
            assertEquals(-1, preservedCap!!.pageIndex)
            assertEquals("Attention is all you need.", preservedCap.sourceSentence)

            val preservedFsrs = db.learningNoteDao().byId("ln-p1")
            assertNotNull("FSRS learning note must NEVER be deleted on page deletion", preservedFsrs)
            assertEquals(-1, preservedFsrs!!.pageIndex)
            assertEquals("attention", preservedFsrs.lemma)
            assertNotNull("FSRS study card must NEVER be cascade-deleted on page deletion", db.studyCardDao().byId("card-p1"))
            assertEquals(12.5, db.cardSchedulingStateDao().byCardId("card-p1")?.stability ?: 0.0, 0.001)

            // Surviving page 2 anchor shifted cleanly to page 1
            assertEquals(1, db.annotationDao().anchorById("anc-p2")?.startPageIndex)
            assertEquals(1, db.documentBookmarkDao().byId("bm-p2")?.pageIndex)
        }

    private suspend fun seedRichAcademicDocument(docId: String) {
        db.documentDao().upsert(
            DocumentEntity(
                documentId = docId,
                title = "Transformer Paper",
                sourceUri = "file:///tmp/t.pdf",
                storageMode = "COPIED",
                localFileName = "t.pdf",
                sizeBytes = 1024L,
                pageCount = 3,
                mimeType = "application/pdf",
                contentHash = "sha-orig",
                documentRevision = 0,
                addedAt = 1000L,
                lastOpenedAt = 2000L,
            ),
        )
        db.readingPositionDao().upsert(ReadingPositionEntity(docId, 1, 0.3f, 1.0f, 2000L))

        db.annotationDao().upsertAnnotation(
            AnnotationEntity(
                annotationId = "ann-p1",
                documentId = docId,
                documentRevision = 0,
                type = "TEXT_HIGHLIGHT",
                authorLocalId = "local",
                colorArgb = 0xFFFFEB3B,
                opacity = 0.5f,
                title = "Core claim",
                content = "Key mechanism",
                payloadJson = """{"type":"none"}""",
                createdAt = 1000L,
                updatedAt = 1000L,
                deletedAt = null,
                annotationVersion = 1,
            ),
        )
        db.annotationDao().insertAnchors(
            listOf(
                TextAnchorEntity(
                    anchorId = "anc-p1",
                    annotationId = "ann-p1",
                    documentId = docId,
                    documentRevision = 0,
                    ordinal = 0,
                    startPageIndex = 1,
                    endPageIndex = 1,
                    selectedText = "Attention is all you need",
                    exactTextHash = "h1",
                    prefixText = "We propose ",
                    suffixText = " for sequence modeling.",
                    startTextOffset = 10,
                    endTextOffset = 35,
                    pageGeometryJson = """[{"pageIndex":1,"quads":[{"left":10,"top":20,"right":120,"bottom":34}]}]""",
                    extractionMethod = "EMBEDDED_PDF_TEXT",
                    extractionVersion = 1,
                    anchorVersion = 1,
                    createdAt = 1000L,
                    updatedAt = 1000L,
                ),
            ),
        )
        db.annotationDao().upsertAnnotation(
            AnnotationEntity(
                annotationId = "ann-p2",
                documentId = docId,
                documentRevision = 0,
                type = "MARGIN_NOTE",
                authorLocalId = "local",
                colorArgb = 0xFF93C5FD,
                opacity = 1f,
                title = "Page 2 note",
                content = "Check appendix",
                payloadJson = """{"type":"none"}""",
                createdAt = 1100L,
                updatedAt = 1100L,
                deletedAt = null,
                annotationVersion = 1,
            ),
        )
        db.annotationDao().insertAnchors(
            listOf(
                TextAnchorEntity(
                    anchorId = "anc-p2",
                    annotationId = "ann-p2",
                    documentId = docId,
                    documentRevision = 0,
                    ordinal = 0,
                    startPageIndex = 2,
                    endPageIndex = 2,
                    selectedText = "Multi-head attention",
                    exactTextHash = "h2",
                    prefixText = "",
                    suffixText = "",
                    startTextOffset = 0,
                    endTextOffset = 20,
                    pageGeometryJson = """[{"pageIndex":2,"quads":[{"left":20,"top":40,"right":160,"bottom":54}]}]""",
                    extractionMethod = "EMBEDDED_PDF_TEXT",
                    extractionVersion = 1,
                    anchorVersion = 1,
                    createdAt = 1100L,
                    updatedAt = 1100L,
                ),
            ),
        )
        db.inkStrokeDao().upsertAll(
            listOf(
                InkStrokeEntity(
                    strokeId = "stroke-p1",
                    documentId = docId,
                    documentRevision = 0,
                    pageIndex = 1,
                    brushPresetId = "builtin_ballpoint",
                    colorArgb = 0xFF1D4ED8.toInt(),
                    baseThickness = 2f,
                    opacity = 1f,
                    pressureSensitivity = 0.5f,
                    coordinateSpaceVersion = 1,
                    samplesBlob = ByteArray(16),
                    boundsLeft = 10f,
                    boundsTop = 10f,
                    boundsRight = 50f,
                    boundsBottom = 50f,
                    zOrder = 1,
                    createdAt = 1000L,
                    updatedAt = 1000L,
                    brushFamilyBlob = null,
                ),
            ),
        )
        db.documentBookmarkDao().upsert(
            DocumentBookmarkEntity("bm-p2", docId, 2, 0f, "Results", 0xFF2563EB.toInt(), 1000L, 1000L),
        )
        db.vocabularyDao().insert(
            VocabularyCaptureEntity(
                captureId = "cap-p1",
                surfaceForm = "Attention",
                lemma = "attention",
                normalizedLemma = "attention",
                sourceLanguage = "en",
                targetLanguage = "tr",
                selectedSenseId = "s1",
                contextualMeaning = "dikkat mekanizması",
                sourceSentence = "Attention is all you need.",
                translatedSentence = "Tek ihtiyacınız dikkat.",
                documentId = docId,
                documentRevision = 0,
                pageIndex = 1,
                documentAnchorId = "anc-p1",
                alternativeMeaningsJson = "[]",
                selectedSynonymsJson = "[]",
                pronunciationIpa = null,
                provenanceJson = "[]",
                savedAt = 1000L,
                schemaVersion = 1,
            ),
        )
        db.learningNoteDao().upsert(
            LearningNoteEntity(
                noteId = "ln-p1",
                sourceVocabularyCaptureId = "cap-p1",
                lemma = "attention",
                normalizedLemma = "attention",
                surfaceForm = "Attention",
                sourceLanguage = "en",
                targetLanguage = "tr",
                partOfSpeech = "NOUN",
                lexicalSenseId = "s1",
                contextualMeaning = "dikkat mekanizması",
                alternativeMeaningsJson = "[]",
                synonymsJson = "[]",
                sourceSentence = "Attention is all you need.",
                translatedSentence = "Tek ihtiyacınız dikkat.",
                additionalExamplesJson = "[]",
                grammarNote = null,
                pronunciationIpa = null,
                pronunciationMetadataJson = "{}",
                documentId = docId,
                documentTitleSnapshot = "Transformer Paper",
                documentRevision = 0,
                documentAnchorId = "anc-p1",
                pageIndex = 1,
                academicDomain = "COMPUTER_SCIENCE",
                tagsJson = "[]",
                providerProvenanceJson = "[]",
                userEditedFieldsJson = "[]",
                extractionMethod = "EMBEDDED_PDF_TEXT",
                createdAt = 1000L,
                updatedAt = 1000L,
                schemaVersion = 2,
                noteKind = "VOCABULARY",
                promptFront = null,
                answerBack = null,
                formulaLatex = null,
                imageExcerptId = null,
                occlusionMasksJson = "[]",
                sourceAnnotationId = "ann-p1",
            ),
        )
        db.studyCardDao().upsert(
            StudyCardEntity(
                cardId = "card-p1",
                learningNoteId = "ln-p1",
                cardType = "WORD_RECOGNITION",
                templateId = "tpl-default",
                deckId = "deck-default",
                siblingGroupId = "sg-1",
                frontConfigJson = "{}",
                backConfigJson = "{}",
                active = true,
                suspended = false,
                buriedUntilStudyDay = null,
                createdAt = 1000L,
                updatedAt = 1000L,
            ),
        )
        db.cardSchedulingStateDao().upsert(
            CardSchedulingStateEntity(
                cardId = "card-p1",
                schedulerVersion = "fsrs-6",
                schedulerPresetId = "preset-default",
                stability = 12.5,
                difficulty = 4.2,
                learningStep = null,
                lastReviewAt = 1500L,
                dueAt = 99999L,
                scheduledIntervalMs = 86_400_000L,
                reviewCount = 3,
                lapseCount = 0,
                learningState = "REVIEW",
                schedulerSpecificStateJson = "{}",
                updatedAt = 1500L,
            ),
        )
        db.incrementalReadingDao().upsert(
            IncrementalReadingItemEntity(
                itemId = "ir-p2",
                documentId = docId,
                documentTitleSnapshot = "Transformer Paper",
                annotationId = "ann-p2",
                pageIndex = 2,
                excerptText = "Multi-head attention allows attending to different subspaces.",
                priority = 80,
                stability = 1.0,
                difficulty = 5.0,
                dueAt = 5000L,
                lastReviewedAt = null,
                status = "ACTIVE",
                createdAt = 1000L,
            ),
        )
    }
}
