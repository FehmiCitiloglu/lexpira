package com.lexpira.core.annotation.repository

import androidx.room.Room
import com.lexpira.core.annotation.export.BackupAnchor
import com.lexpira.core.annotation.export.BackupAnnotation
import com.lexpira.core.annotation.export.BackupCategory
import com.lexpira.core.annotation.export.BackupCollection
import com.lexpira.core.annotation.export.BackupCollectionItem
import com.lexpira.core.annotation.export.BackupComment
import com.lexpira.core.annotation.export.BackupDocument
import com.lexpira.core.annotation.export.BackupQuad
import com.lexpira.core.annotation.export.BackupRelation
import com.lexpira.core.annotation.export.BackupTag
import com.lexpira.core.annotation.export.BackupTagAssignment
import com.lexpira.core.annotation.export.BackupThread
import com.lexpira.core.annotation.export.ResearchExportBundle
import com.lexpira.core.annotation.model.AnchorId
import com.lexpira.core.annotation.model.Annotation
import com.lexpira.core.annotation.model.AnnotationId
import com.lexpira.core.annotation.model.AnnotationPayload
import com.lexpira.core.annotation.model.AnnotationType
import com.lexpira.core.annotation.model.CommentDraft
import com.lexpira.core.annotation.model.DocumentTextAnchor
import com.lexpira.core.annotation.model.ExtractionMethod
import com.lexpira.core.annotation.model.NoteType
import com.lexpira.core.annotation.model.PageGeometry
import com.lexpira.core.annotation.model.RelationType
import com.lexpira.core.annotation.model.ResearchFilter
import com.lexpira.core.annotation.model.TextQuad
import com.lexpira.core.annotation.repository.impl.DefaultAnnotationRepository
import com.lexpira.core.annotation.repository.impl.DefaultCommentThreadRepository
import com.lexpira.core.annotation.repository.impl.DefaultResearchBackupRepository
import com.lexpira.core.annotation.repository.impl.ResearchIndexer
import com.lexpira.core.annotation.repository.search.FtsResearchSearchEngine
import com.lexpira.core.common.AppResult
import com.lexpira.core.database.LexpiraDatabase
import com.lexpira.core.database.entity.DocumentEntity
import com.lexpira.core.database.entity.TagEntity
import com.lexpira.core.document.DocumentId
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

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ResearchBackupAndCommentFtsTest {

    private lateinit var db: LexpiraDatabase
    private lateinit var indexer: ResearchIndexer
    private lateinit var annotations: DefaultAnnotationRepository
    private lateinit var comments: DefaultCommentThreadRepository
    private lateinit var backupRepo: DefaultResearchBackupRepository
    private lateinit var search: FtsResearchSearchEngine

    @Before
    fun setUp() {
        db = Room.inMemoryDatabaseBuilder(RuntimeEnvironment.getApplication(), LexpiraDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        indexer = ResearchIndexer(db.researchFtsDao(), db.documentDao(), db.commentDao())
        annotations = DefaultAnnotationRepository(db, db.annotationDao(), db.tagDao(), indexer)
        comments = DefaultCommentThreadRepository(db, db.commentDao(), db.annotationDao(), db.tagDao(), indexer)
        backupRepo = DefaultResearchBackupRepository(
            db = db,
            documentDao = db.documentDao(),
            annotationDao = db.annotationDao(),
            commentDao = db.commentDao(),
            tagDao = db.tagDao(),
            collectionDao = db.collectionDao(),
            categoryDao = db.categoryDao(),
            relationDao = db.relationDao(),
            indexer = indexer,
        )
        search = FtsResearchSearchEngine(db.researchFtsDao(), db.annotationDao(), db.tagDao(), db.collectionDao())
        runBlocking {
            db.documentDao().upsert(
                DocumentEntity(
                    documentId = "doc-1",
                    title = "Neural Consolidation Monograph",
                    sourceUri = "content://doc-1",
                    storageMode = "COPIED",
                    localFileName = "doc-1.pdf",
                    sizeBytes = 2048,
                    pageCount = 24,
                    mimeType = "application/pdf",
                    contentHash = "hash-doc-1",
                    documentRevision = 1,
                    addedAt = 100L,
                    lastOpenedAt = 100L,
                )
            )
        }
    }

    @After
    fun tearDown() = db.close()

    @Test
    fun `restore recovers all entities with original ids, remaps normalized tag collisions, preserves children on repeat, and indexes comments`() = runBlocking {
        db.tagDao().insertIgnore(
            TagEntity(
                tagId = "tag-local-existing",
                name = "Methodology",
                normalizedName = "methodology",
                colorArgb = 0xFF336699,
                createdAt = 50L,
            )
        )

        val bundle = ResearchExportBundle(
            documents = listOf(BackupDocument(documentId = "doc-1", title = "Neural Consolidation Monograph", revision = 1)),
            categories = listOf(
                BackupCategory(categoryId = "cat-methods", name = "Methods", colorArgb = 0xFF228833, sortOrder = 1)
            ),
            tags = listOf(
                BackupTag(tagId = "tag-backup-collision", name = "methodology", normalizedName = "methodology", createdAt = 100L),
                BackupTag(tagId = "tag-original-keep", name = "Hippocampus", normalizedName = "hippocampus", colorArgb = 0xFFAA5500, createdAt = 100L),
            ),
            collections = listOf(
                BackupCollection(collectionId = "col-thesis", name = "Thesis Ch.2", description = "Sleep studies", createdAt = 100L)
            ),
            annotations = listOf(
                BackupAnnotation(
                    annotationId = "ann-orig-1",
                    documentId = "doc-1",
                    documentRevision = 1,
                    type = AnnotationType.PARAGRAPH_COMMENT.name,
                    colorArgb = 0xFFFFE066,
                    title = "Replay Synthesis",
                    content = "Sharp-wave ripples drive systems consolidation.",
                    payloadType = "RESEARCH_NOTE",
                    noteType = NoteType.INSIGHT.name,
                    categoryId = "cat-methods",
                    createdAt = 1000L,
                    updatedAt = 1000L,
                ),
                BackupAnnotation(
                    annotationId = "ann-orig-2",
                    documentId = "doc-1",
                    documentRevision = 1,
                    type = AnnotationType.TEXT_HIGHLIGHT.name,
                    colorArgb = 0xFFFFE066,
                    title = "Cortical Evidence",
                    content = "Supporting spindle finding.",
                    payloadType = "TEXT_MARK",
                    payloadSemantic = "IMPORTANT",
                    createdAt = 1010L,
                    updatedAt = 1010L,
                ),
            ),
            anchors = listOf(
                BackupAnchor(
                    anchorId = "anc-orig-1",
                    annotationId = "ann-orig-1",
                    documentId = "doc-1",
                    documentRevision = 1,
                    startPageIndex = 3,
                    endPageIndex = 3,
                    selectedText = "Sharp-wave ripples coordinate replay.",
                    quads = listOf(BackupQuad(3, 10f, 20f, 200f, 36f)),
                    createdAt = 1000L,
                    updatedAt = 1000L,
                )
            ),
            tagAssignments = listOf(
                BackupTagAssignment(annotationId = "ann-orig-1", tagId = "tag-backup-collision"),
                BackupTagAssignment(annotationId = "ann-orig-1", tagId = "tag-original-keep"),
            ),
            collectionItems = listOf(
                BackupCollectionItem(collectionId = "col-thesis", annotationId = "ann-orig-1")
            ),
            threads = listOf(
                BackupThread(threadId = "th-orig-1", annotationId = "ann-orig-1", rootCommentId = "cm-orig-1", createdAt = 1100L, updatedAt = 1100L)
            ),
            comments = listOf(
                BackupComment(commentId = "cm-orig-1", threadId = "th-orig-1", body = "Cross-check polysomnography cohort.", createdAt = 1100L, updatedAt = 1100L),
                BackupComment(commentId = "cm-orig-2", threadId = "th-orig-1", parentCommentId = "cm-orig-1", body = "Confirmed in Table 4.", createdAt = 1120L, updatedAt = 1120L),
            ),
            relations = listOf(
                BackupRelation(
                    relationId = "rel-orig-1",
                    fromType = "ANNOTATION",
                    fromId = "ann-orig-1",
                    relation = RelationType.SUPPORTS.name,
                    toType = "ANNOTATION",
                    toId = "ann-orig-2",
                    createdAt = 1200L,
                )
            ),
        )

        val firstOutcome = backupRepo.restore(bundle)
        assertTrue("Expected zero restore errors, got: ${firstOutcome.errors}", firstOutcome.errors.isEmpty())
        assertTrue(firstOutcome.importedCount >= 9)

        // Verify original IDs preserved for category, tag, collection, annotation, anchor, thread, comments, relation.
        assertNotNull(db.categoryDao().all().find { it.categoryId == "cat-methods" && it.name == "Methods" })
        assertNotNull(db.tagDao().byId("tag-original-keep"))
        assertNotNull(db.collectionDao().byId("col-thesis"))
        assertNotNull(db.annotationDao().byId("ann-orig-1"))
        assertEquals("anc-orig-1", db.annotationDao().anchorsFor("ann-orig-1").single().anchorId)

        // Verify tag assignments include both original tag AND remapped existing normalized tag.
        val assignedTagIds = db.tagDao().tagsFor("ann-orig-1").map { it.tagId }.toSet()
        assertEquals(setOf("tag-local-existing", "tag-original-keep"), assignedTagIds)

        // Verify collection membership, threads, comments, and relations preserved with original IDs.
        assertEquals(listOf("ann-orig-1"), db.collectionDao().annotationsIn("col-thesis").map { it.annotationId })
        assertNotNull(db.commentDao().threadById("th-orig-1"))
        assertEquals(listOf("cm-orig-1", "cm-orig-2"), db.commentDao().commentsForThread("th-orig-1").map { it.commentId })
        assertEquals(listOf("rel-orig-1"), db.relationDao().relationsFor("ANNOTATION", "ann-orig-1").map { it.relationId })

        // Verify FTS search finds restored comment body AND exposes SearchResult.title.
        val commentHit = search.search(ResearchFilter(query = "polysomnography"))
        assertEquals(1, commentHit.size)
        assertEquals(AnnotationId("ann-orig-1"), commentHit.single().annotationId)
        assertEquals("Replay Synthesis", commentHit.single().title)

        // Re-running restore must NOT trigger ON DELETE CASCADE wiping anchors, tags, comments, or collection items.
        val secondOutcome = backupRepo.restore(bundle)
        assertTrue(secondOutcome.errors.isEmpty())
        assertEquals(1, db.annotationDao().anchorsFor("ann-orig-1").size)
        assertEquals(setOf("tag-local-existing", "tag-original-keep"), db.tagDao().tagsFor("ann-orig-1").map { it.tagId }.toSet())
        assertEquals(listOf("ann-orig-1"), db.collectionDao().annotationsIn("col-thesis").map { it.annotationId })
        assertEquals(2, db.commentDao().commentsForThread("th-orig-1").size)
    }

    @Test
    fun `comment create, reply, edit, and delete stay indexed in research_fts`() = runBlocking {
        val ann = Annotation(
            id = AnnotationId("ann-fts-1"),
            documentId = DocumentId("doc-1"),
            documentRevision = 1,
            type = AnnotationType.PARAGRAPH_COMMENT,
            anchors = listOf(
                DocumentTextAnchor(
                    id = AnchorId("anc-fts-1"),
                    documentId = DocumentId("doc-1"),
                    documentRevision = 1,
                    startPageIndex = 1,
                    endPageIndex = 1,
                    selectedText = "Synaptic homeostasis hypothesis",
                    exactTextHash = "h",
                    prefixText = "",
                    suffixText = "",
                    startTextOffset = 0,
                    endTextOffset = 31,
                    pageGeometry = listOf(PageGeometry(1, listOf(TextQuad(0f, 0f, 100f, 12f)))),
                    extractionMethod = ExtractionMethod.EMBEDDED_PDF_TEXT,
                    extractionVersion = 1,
                )
            ),
            authorLocalId = "me",
            colorArgb = 0xFFFFE066,
            opacity = 1f,
            title = "Sleep Homeostasis Note",
            content = "Baseline observation.",
            payload = AnnotationPayload.ResearchNote(noteType = NoteType.INSIGHT),
            createdAt = 100L,
            updatedAt = 100L,
            deletedAt = null,
        )
        assertTrue(annotations.upsert(ann) is AppResult.Ok)

        val thread = (comments.createThread(ann.id, CommentDraft("Electroencephalogram spectral density", 200L)) as AppResult.Ok).value
        val afterCreate = search.search(ResearchFilter(query = "Electroencephalogram"))
        assertEquals(1, afterCreate.size)
        assertEquals("Sleep Homeostasis Note", afterCreate.single().title)

        val reply = (comments.reply(thread.id.value, thread.rootCommentId, "Magnetoencephalography follow-up", 250L) as AppResult.Ok).value
        assertEquals(1, search.search(ResearchFilter(query = "Magnetoencephalography")).size)

        assertTrue(comments.edit(reply.id, "Optogenetics replication", 300L) is AppResult.Ok)
        assertEquals(0, search.search(ResearchFilter(query = "Magnetoencephalography")).size)
        assertEquals(1, search.search(ResearchFilter(query = "Optogenetics")).size)

        assertTrue(comments.delete(reply.id, 350L) is AppResult.Ok)
        assertEquals(0, search.search(ResearchFilter(query = "Optogenetics")).size)
        assertEquals(1, search.search(ResearchFilter(query = "Electroencephalogram")).size)
    }

    @Test
    fun `RelationType allowsCycles is consistent for bidirectional academic relations`() {
        assertTrue(RelationType.RELATED_TO.allowsCycles)
        assertTrue(RelationType.REFERENCES.allowsCycles)
        assertTrue(RelationType.SUPPORTS.allowsCycles)
        assertTrue(RelationType.CONTRADICTS.allowsCycles)
        assertFalse(RelationType.EXPLAINS.allowsCycles)
        assertFalse(RelationType.COMMENTS_ON.allowsCycles)
        assertFalse(RelationType.DERIVED_FROM.allowsCycles)
    }
}
