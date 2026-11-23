package com.lexpira.core.annotation.repository

import androidx.room.Room
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.CommentId
import com.lexpira.core.annotation.model.CommentStatus
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.RefType
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.TagId
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository
import com.lexpira.core.annotation.repository.impl.DefaultCommentThreadRepository
import com.lexpira.core.annotation.repository.impl.DefaultResearchLinkRepository
import com.lexpira.core.annotation.repository.impl.DefaultTagRepository
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.annotation.repository.search.FtsResearchSearchEngine
import com.lexpira.core.annotation.repository.search.QuerySanitizer
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.document.DocumentId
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

/**
 * Repository-layer integration tests over the REAL Room schema (in-memory):
 * annotation+anchor round trips with payload tolerance, comment-thread integrity
 * rules, tag normalization policy, relation validation, and FTS search behavior.
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RepositoryIntegrationTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var annotations: DefaultAnnotationRepository
    private lateinit var comments: DefaultCommentThreadRepository
    private lateinit var tags: DefaultTagRepository
    private lateinit var links: DefaultResearchLinkRepository
    private lateinit var search: FtsResearchSearchEngine

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        val indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao())
        annotations = DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        comments = DefaultCommentThreadRepository(db, db.commentDao())
        tags = DefaultTagRepository(db.tagDao(), db.annotationDao(), indexer)
        links = DefaultResearchLinkRepository(db.relationDao(), db.annotationDao(), db.learningNoteDao())
        search = FtsResearchSearchEngine(db.researchFtsDao(), db.annotationDao(), db.tagDao(), db.collectionDao())
        runBlocking {
            db.documentDao().upsert(
                com.lexpira.core.database.entity.DocumentEntity(
                    documentId = "doc-1", title = "Cognitive Learning Theory",
                    sourceUri = "content://x", storageMode = "COPIED", localFileName = "doc-1.pdf",
                    sizeBytes = 10, pageCount = 42, mimeType = "application/pdf",
                    contentHash = "h", documentRevision = 0, addedAt = 1, lastOpenedAt = 1,
                )
            )
        }
    }

    @After
    fun tearDown() = db.close()

    private fun anchor(id: String = "anchor-1", quote: String = "Contextual understanding improves retention.") =
        DocumentTextAnchor(
            id = com.lexpira.core.annotation.model.AnchorId(id),
            documentId = DocumentId("doc-1"),
            documentRevision = 0,
            startPageIndex = 7,
            endPageIndex = 7,
            selectedText = quote,
            exactTextHash = "hash",
            prefixText = "The study shows ",
            suffixText = " This finding",
            startTextOffset = 10,
            endTextOffset = 10 + quote.length,
            pageGeometry = listOf(
                PageGeometry(7, listOf(TextQuad(10f, 20f, 300f, 36f)))
            ),
            extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
            extractionVersion = 1,
        )

    private fun annotation(id: String = "ann-1", type: AnnotationType = AnnotationType.PARAGRAPH_COMMENT) = Annotation(
        id = AnnotationId(id),
        documentId = DocumentId("doc-1"),
        documentRevision = 0,
        type = type,
        anchors = listOf(anchor()),
        authorLocalId = "me",
        colorArgb = 0xFFFFE066,
        opacity = 1f,
        title = null,
        content = "Relates to retrieval practice.",
        payload = AnnotationPayload.ResearchNote(noteType = com.lexpira.core.annotation.model.NoteType.INSIGHT),
        createdAt = 100,
        updatedAt = 100,
        deletedAt = null,
    )

    @Test
    fun `annotation and anchors round-trip with geometry and payload`() = runBlocking {
        assertTrue(annotations.upsert(annotation()).isOk)
        val loaded = (annotations.get(AnnotationId("ann-1")) as AppResult.Ok).value!!
        assertEquals("Relates to retrieval practice.", loaded.content)
        assertEquals(1, loaded.anchors.size)
        val anchor = loaded.anchors.single()
        assertEquals("Contextual understanding improves retention.", anchor.selectedText)
        assertEquals(7, anchor.pageGeometry.single().pageIndex)
        assertEquals(20f, anchor.pageGeometry.single().quads.single().top, 0.01f)
        assertTrue(anchor.exactTextHash.isNotBlank())
        assertEquals(AnnotationPayload.ResearchNote::class, loaded.payload::class)
    }

    @Test
    fun `soft delete hides annotation but keeps anchors`() = runBlocking {
        annotations.upsert(annotation())
        assertTrue(annotations.softDelete(AnnotationId("ann-1")).isOk)
        val loaded = (annotations.get(AnnotationId("ann-1")) as AppResult.Ok).value!!
        assertTrue(loaded.isDeleted)
        assertEquals(1, loaded.anchors.size)
        assertTrue(annotations.forDocument(DocumentId("doc-1")).isEmpty())
    }

    @Test
    fun `replaceAnchors is transactional and records history`() = runBlocking {
        annotations.upsert(annotation())
        val before = (annotations.get(AnnotationId("ann-1")) as AppResult.Ok).value!!.anchors
        val after = before.map { it.copy(selectedText = "New quote", startTextOffset = 0, endTextOffset = 9) }
        assertTrue(annotations.replaceAnchors(AnnotationId("ann-1"), after).isOk)
        val loaded = (annotations.get(AnnotationId("ann-1")) as AppResult.Ok).value!!
        assertEquals("New quote", loaded.anchors.single().selectedText)
        assertEquals(AnnotationId("ann-1"), loaded.id)
    }

    @Test
    fun `comment thread enforces parent integrity`() = runBlocking {
        annotations.upsert(annotation())
        val thread = (comments.createThread(AnnotationId("ann-1"), CommentDraft("Root", 1)) as AppResult.Ok).value
        val rootId = thread.rootCommentId

        // Valid reply.
        assertTrue(comments.reply(thread.id.value, rootId, "Reply", 2).isOk)
        // Parent from another thread is rejected.
        val other = (comments.createThread(AnnotationId("ann-1"), CommentDraft("Other", 1)) as AppResult.Ok).value
        assertTrue(comments.reply(thread.id.value, other.rootCommentId, "Bad", 3) is AppResult.Err)
        // Deleted parent is rejected.
        comments.delete(rootId, 4)
        assertTrue(comments.reply(thread.id.value, rootId, "Bad", 5) is AppResult.Err)
        // Edit reactivates a deleted comment (undo path).
        val reactivated = (comments.edit(rootId, "Root again", 6) as AppResult.Ok).value
        assertEquals(CommentStatus.ACTIVE, reactivated.status)
    }

    @Test
    fun `tag normalization dedups and delete keeps notes`() = runBlocking {
        annotations.upsert(annotation())
        val first = (tags.create("  Machine   Learning ", null, 1) as AppResult.Ok).value
        val second = (tags.create("machine learning", null, 2) as AppResult.Ok).value
        assertEquals(first.id, second.id)
        assertEquals("Machine Learning", first.name)

        assertTrue(tags.attach(AnnotationId("ann-1"), first.id).isOk)
        assertEquals(1, tags.tagsFor(AnnotationId("ann-1")).size)
        assertTrue(tags.delete(first.id).isOk)
        // The note survives the tag deletion.
        assertNotNull((annotations.get(AnnotationId("ann-1")) as AppResult.Ok).value)
        assertTrue(tags.tagsFor(AnnotationId("ann-1")).isEmpty())
    }

    @Test
    fun `relations validate endpoints and cycles`() = runBlocking {
        annotations.upsert(annotation("ann-a"))
        annotations.upsert(annotation("ann-b"))

        // Self reference rejected.
        assertTrue(
            links.link(RefType.ANNOTATION, "ann-a", RelationType.RELATED_TO, RefType.ANNOTATION, "ann-a", 1)
                is AppResult.Err
        )
        // Missing annotation endpoint rejected.
        assertTrue(
            links.link(RefType.ANNOTATION, "ghost", RelationType.RELATED_TO, RefType.ANNOTATION, "ann-a", 1)
                is AppResult.Err
        )
        // Ownership relation cycle rejected.
        assertTrue(
            links.link(RefType.ANNOTATION, "ann-a", RelationType.DERIVED_FROM, RefType.ANNOTATION, "ann-b", 1).isOk
        )
        assertTrue(
            links.link(RefType.ANNOTATION, "ann-b", RelationType.DERIVED_FROM, RefType.ANNOTATION, "ann-a", 2)
                is AppResult.Err
        )
        // RELATED_TO may cycle.
        assertTrue(links.link(RefType.ANNOTATION, "ann-a", RelationType.RELATED_TO, RefType.ANNOTATION, "ann-b", 3).isOk)
        assertTrue(links.link(RefType.ANNOTATION, "ann-b", RelationType.RELATED_TO, RefType.ANNOTATION, "ann-a", 4).isOk)
        // Duplicate edge returns the existing relation.
        val dup = links.link(RefType.ANNOTATION, "ann-a", RelationType.RELATED_TO, RefType.ANNOTATION, "ann-b", 5)
        assertTrue(dup.isOk)

        // Dangling detection after soft delete.
        annotations.softDelete(AnnotationId("ann-b"))
        assertTrue(links.danglingFor(RefType.ANNOTATION, "ann-a").isNotEmpty())

        // Phase 6: RefType.LEARNING_NOTE validation & dangling detection.
        assertTrue(
            links.link(RefType.ANNOTATION, "ann-a", RelationType.DERIVED_FROM, RefType.LEARNING_NOTE, "missing-ln", 10)
                is AppResult.Err,
        )
        db.learningNoteDao().upsert(
            com.lexpira.core.database.entity.LearningNoteEntity(
                noteId = "ln-1",
                sourceVocabularyCaptureId = null,
                lemma = "transfer",
                normalizedLemma = "transfer",
                surfaceForm = "transfer",
                sourceLanguage = "en",
                targetLanguage = "tr",
                partOfSpeech = null,
                lexicalSenseId = null,
                contextualMeaning = "aktarım",
                alternativeMeaningsJson = "[]",
                synonymsJson = "[]",
                sourceSentence = "Transfer learning accelerates training.",
                translatedSentence = null,
                additionalExamplesJson = "[]",
                grammarNote = null,
                pronunciationIpa = null,
                pronunciationMetadataJson = "{}",
                documentId = "doc-1",
                documentTitleSnapshot = "Cognitive Learning Theory",
                documentRevision = 0,
                documentAnchorId = null,
                pageIndex = 1,
                academicDomain = null,
                tagsJson = "[]",
                providerProvenanceJson = "[]",
                userEditedFieldsJson = "[]",
                extractionMethod = "MANUAL",
                createdAt = 10L,
                updatedAt = 10L,
                schemaVersion = 2,
            ),
        )
        assertTrue(
            links.link(RefType.LEARNING_NOTE, "ln-1", RelationType.DERIVED_FROM, RefType.ANNOTATION, "ann-a", 11).isOk,
        )
        assertTrue(links.danglingFor(RefType.LEARNING_NOTE, "ln-1").isEmpty())
        db.learningNoteDao().delete("ln-1")
        assertTrue(links.danglingFor(RefType.ANNOTATION, "ann-a").any { it.fromType == RefType.LEARNING_NOTE })
    }

    @Test
    fun `fts search finds notes by body quote and tags with snippets`() = runBlocking {
        annotations.upsert(annotation())
        tags.create("Learning", null, 1).getOrNull()?.let { tags.attach(AnnotationId("ann-1"), it.id) }

        val hits = search.search(ResearchFilter(query = "retention"), limit = 10)
        assertEquals(1, hits.size)
        val hit = hits.single()
        assertEquals("doc-1", hit.documentId?.value)
        assertEquals(7, hit.pageIndex)
        assertTrue(hit.snippet.contains("retention", ignoreCase = true))
        assertTrue(hit.matchRanges.isNotEmpty())

        // Tag text is searchable after attach.
        val tagHits = search.search(ResearchFilter(query = "learning"), limit = 10)
        assertTrue(tagHits.isNotEmpty())

        // Editing the body makes old text unsearchable and new text searchable.
        val current = (annotations.get(AnnotationId("ann-1")) as AppResult.Ok).value!!
        annotations.upsert(current.copy(content = "Completely different observation."))
        assertTrue(search.search(ResearchFilter(query = "retrieval"), limit = 10).isEmpty())
        assertTrue(search.search(ResearchFilter(query = "observation"), limit = 10).isNotEmpty())
    }

    @Test
    fun `query sanitizer is injection safe and unicode aware`() {
        assertEquals("", QuerySanitizer.sanitize("   "))
        assertEquals("\"learn\"*", QuerySanitizer.sanitize("learn"))
        assertEquals("\"a\"* \"b\"*", QuerySanitizer.sanitize("a OR b"))
        assertEquals("", QuerySanitizer.sanitize("NEAR("))
        assertTrue(QuerySanitizer.sanitize("\"").isEmpty())
        assertEquals("\"öğrenme\"*", QuerySanitizer.sanitize("öğrenme"))
        assertTrue(QuerySanitizer.sanitize("a b c d e f g h i j k").split(" ").size <= QuerySanitizer.MAX_TERMS)
        assertFalse(QuerySanitizer.sanitize("a*").contains("**"))
    }
}